package com.weeklyevents.combat;

import com.weeklyevents.ShiftsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.RespawnAnchor;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class CombatRestrictionListener implements Listener {
    private static final long CRYSTAL_TRACK_TTL_MS = 5000L;
    private static final long BLOCK_DETONATION_TTL_MS = 500L;
    private static final double BLOCK_BLAST_RANGE_SQ = 144.0; // 12 blocks

    private final ShiftsPlugin plugin;
    private final Map<UUID, Long> noticeCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, CrystalDetonator> crystalDetonators = new ConcurrentHashMap<>();
    private final List<BlockDetonation> anchorDetonations = new CopyOnWriteArrayList<>();

    public CombatRestrictionListener(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        Entity victimEntity = event.getEntity();

        // Track who triggered an End Crystal so subsequent explosion damage can be checked for PvP
        if (victimEntity instanceof EnderCrystal crystal && plugin.getConfigManager().isDisableCpvp()) {
            UUID detonatorId = resolveCrystalDetonator(event.getDamager());
            if (detonatorId != null) {
                long now = System.currentTimeMillis();
                pruneExpiredCrystals(now);
                crystalDetonators.put(crystal.getUniqueId(), new CrystalDetonator(detonatorId, now));
            }
            return;
        }

        if (!(victimEntity instanceof Player victim)) {
            return;
        }

        // Check End Crystal PvP
        if (event.getDamager() instanceof EnderCrystal crystal && plugin.getConfigManager().isDisableCpvp()) {
            long now = System.currentTimeMillis();
            CrystalDetonator det = crystalDetonators.get(crystal.getUniqueId());
            if (det != null && now - det.timestampMs() <= CRYSTAL_TRACK_TTL_MS
                    && !det.playerUuid().equals(victim.getUniqueId())) {
                event.setCancelled(true);
                Player attacker = Bukkit.getPlayer(det.playerUuid());
                if (attacker != null) {
                    sendThrottledNotice(attacker, "combat.cpvp-disabled");
                }
                return;
            }
        }

        // Check Mace PvP
        if (!plugin.getConfigManager().isDisableMacePvp()) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        if (attacker.getInventory().getItemInMainHand().getType() != Material.MACE) {
            return;
        }

        event.setCancelled(true);
        attacker.playSound(attacker.getLocation(), Sound.ITEM_SHIELD_BLOCK, 0.9f, 1.0f);
        sendThrottledNotice(attacker, "combat.mace-pvp-disabled");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnchorInteract(PlayerInteractEvent event) {
        if (!plugin.getConfigManager().isDisableAnchorPvp()) {
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }

        Block block = event.getClickedBlock();
        if (block.getType() != Material.RESPAWN_ANCHOR
                || block.getWorld().getEnvironment() == World.Environment.NETHER) {
            return;
        }

        if (block.getBlockData() instanceof RespawnAnchor anchor && anchor.getCharges() > 0) {
            Player player = event.getPlayer();
            boolean mainGlow = player.getInventory().getItemInMainHand().getType() == Material.GLOWSTONE;
            boolean offGlow = player.getInventory().getItemInOffHand().getType() == Material.GLOWSTONE;
            boolean isCharging = anchor.getCharges() < anchor.getMaximumCharges() && (mainGlow || offGlow);
            boolean sneakingWithItem = player.isSneaking()
                    && (!player.getInventory().getItemInMainHand().getType().isAir()
                    || !player.getInventory().getItemInOffHand().getType().isAir());

            if (!isCharging && !sneakingWithItem) {
                event.setCancelled(true);
                player.playSound(player.getLocation(), Sound.ITEM_SHIELD_BLOCK, 0.9f, 1.0f);
                sendThrottledNotice(player, "combat.anchor-pvp-disabled");
                long now = System.currentTimeMillis();
                pruneExpiredAnchorDetonations(now);
                anchorDetonations.add(new BlockDetonation(
                        block.getWorld().getUID(),
                        block.getX() + 0.5,
                        block.getY() + 0.5,
                        block.getZ() + 0.5,
                        player.getUniqueId(),
                        now
                ));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnchorBlockExplode(BlockExplodeEvent event) {
        if (!plugin.getConfigManager().isDisableAnchorPvp()) {
            return;
        }
        if (event.getBlock().getWorld().getEnvironment() == World.Environment.NETHER) {
            return;
        }
        if (event.getBlock().getType() == Material.RESPAWN_ANCHOR
                || event.getExplodedBlockState().getType() == Material.RESPAWN_ANCHOR) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplosionDamage(EntityDamageEvent event) {
        if (!plugin.getConfigManager().isDisableAnchorPvp()) {
            return;
        }
        if (event.getCause() != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            return;
        }
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }

        long now = System.currentTimeMillis();
        Location loc = victim.getLocation();
        UUID worldId = loc.getWorld() != null ? loc.getWorld().getUID() : null;
        if (worldId == null) {
            return;
        }

        for (int i = anchorDetonations.size() - 1; i >= 0; i--) {
            BlockDetonation det = anchorDetonations.get(i);
            if (now - det.timestampMs() > BLOCK_DETONATION_TTL_MS) {
                continue;
            }
            if (!det.worldId().equals(worldId)) {
                continue;
            }
            double dx = loc.getX() - det.x();
            double dy = loc.getY() - det.y();
            double dz = loc.getZ() - det.z();
            if (dx * dx + dy * dy + dz * dz <= BLOCK_BLAST_RANGE_SQ) {
                if (!det.playerUuid().equals(victim.getUniqueId())) {
                    event.setCancelled(true);
                    Player attacker = Bukkit.getPlayer(det.playerUuid());
                    if (attacker != null) {
                        sendThrottledNotice(attacker, "combat.anchor-pvp-disabled");
                    }
                }
                return;
            }
        }
    }

    private UUID resolveCrystalDetonator(Entity damager) {
        if (damager instanceof Player player) {
            return player.getUniqueId();
        }
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player player) {
            return player.getUniqueId();
        }
        if (damager instanceof EnderCrystal chained) {
            CrystalDetonator det = crystalDetonators.get(chained.getUniqueId());
            if (det != null && System.currentTimeMillis() - det.timestampMs() <= CRYSTAL_TRACK_TTL_MS) {
                return det.playerUuid();
            }
        }
        return null;
    }

    private void pruneExpiredCrystals(long now) {
        Iterator<Map.Entry<UUID, CrystalDetonator>> it = crystalDetonators.entrySet().iterator();
        while (it.hasNext()) {
            if (now - it.next().getValue().timestampMs() > CRYSTAL_TRACK_TTL_MS) {
                it.remove();
            }
        }
    }

    private void pruneExpiredAnchorDetonations(long now) {
        anchorDetonations.removeIf(det -> now - det.timestampMs() > BLOCK_DETONATION_TTL_MS);
    }

    private void sendThrottledNotice(Player player, String messageKey) {
        long now = System.currentTimeMillis();
        long cooldown = plugin.getConfigManager().getMaceNoticeCooldownMs();
        Long last = noticeCooldowns.get(player.getUniqueId());
        if (last == null || now - last >= cooldown) {
            noticeCooldowns.put(player.getUniqueId(), now);
            plugin.getMessageManager().sendActionBar(player, messageKey);
        }
    }

    private record CrystalDetonator(UUID playerUuid, long timestampMs) {
    }

    private record BlockDetonation(UUID worldId, double x, double y, double z, UUID playerUuid, long timestampMs) {
    }
}
