package com.weeklyevents.grace;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.data.DataManager;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class GracePeriodManager implements Listener {
    private static final long MILLIS_PER_HOUR = 3_600_000L;

    private final ShiftsPlugin plugin;
    private final Map<UUID, Long> feedbackCooldowns = new ConcurrentHashMap<>();
    private BukkitTask monitorTask;
    private volatile long activeRemainingBaselineMs = 0L;
    private volatile long sessionResumeEpochMs = 0L;
    private int checkpointTicks = 0;

    public GracePeriodManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public void initialize() {
        DataManager data = plugin.getDataManager();

        if (!plugin.getConfigManager().isGracePeriodEnabled()) {
            if (data.isGraceActive()) {
                endGracePeriod(false);
            } else if (data.isGraceInitialized()
                    && plugin.getConfigManager().isGraceOverworldKeepInventory()
                    && !data.isGraceOverworldKeepInvDisabledSynced()) {
                disableOverworldKeepInventory();
                data.save();
            }
            return;
        }

        if (!data.isGraceInitialized()) {
            int hours = plugin.getConfigManager().getGracePeriodDurationHours();
            plugin.getLogger().info("Grace Period armed (" + hours + "h server active time): waiting for the first player to join.");
        } else if (data.isGraceActive()) {
            long savedRem = data.getGraceRemainingMillis();
            if (savedRem < 0L) {
                // Legacy migration from wall-clock start-time
                savedRem = Math.max(0L, (data.getGraceStartTime() + (long) data.getGraceDurationHours() * MILLIS_PER_HOUR)
                        - System.currentTimeMillis());
                data.setGraceRemainingMillis(savedRem);
                data.save();
            }
            this.activeRemainingBaselineMs = savedRem;
            this.sessionResumeEpochMs = System.currentTimeMillis();
            if (savedRem <= 0L) {
                endGracePeriod(true);
            } else {
                applyWorldKeepInventory();
                applyFireResistanceToOnline();
                plugin.getLogger().info("Resumed Grace Period (" +
                        plugin.getMessageManager().formatDuration("en", savedRem) + " server active time remaining).");
            }
        } else if (plugin.getConfigManager().isGraceOverworldKeepInventory()
                && !data.isGraceOverworldKeepInvDisabledSynced()) {
            disableOverworldKeepInventory();
            data.save();
        }

        startMonitorTask();
    }

    public boolean isPendingFirstJoin() {
        return plugin.getConfigManager().isGracePeriodEnabled()
                && !plugin.getDataManager().isGraceInitialized();
    }

    private synchronized void startFirstJoinGracePeriod(Player firstPlayer) {
        DataManager data = plugin.getDataManager();
        if (!plugin.getConfigManager().isGracePeriodEnabled() || data.isGraceInitialized()) {
            return;
        }
        long now = System.currentTimeMillis();
        int hours = plugin.getConfigManager().getGracePeriodDurationHours();
        long totalMs = (long) hours * MILLIS_PER_HOUR;
        this.activeRemainingBaselineMs = totalMs;
        this.sessionResumeEpochMs = now;
        data.setGraceInitialized(true);
        data.setGraceActive(true);
        data.setGraceStartTime(now);
        data.setGraceDurationHours(hours);
        data.setGraceRemainingMillis(totalMs);
        data.setGraceOverworldKeepInvDisabledSynced(false);
        data.save();

        applyWorldKeepInventory();
        applyFireResistanceToOnline();
        if (firstPlayer != null && firstPlayer.isOnline() && plugin.getConfigManager().isGraceFireResistance()) {
            applyFireResistance(firstPlayer);
        }
        // Delay broadcast 15 ticks so the first joining player's client locale packet is processed first
        Bukkit.getScheduler().runTaskLater(plugin, () ->
                plugin.getMessageManager().broadcast("grace.started", "{hours}", String.valueOf(hours)), 15L);
        plugin.getDiscordWebhookService().sendGraceStarted(hours, getEndTime());
        plugin.getLogger().info("First player joined (" + (firstPlayer != null ? firstPlayer.getName() : "unknown")
                + "): started " + hours + "h server-active Grace Period.");
    }

    private synchronized void checkpointActiveTime(boolean saveToDisk) {
        if (!plugin.getDataManager().isGraceActive()) {
            return;
        }
        long remaining = getRemainingMillis();
        this.activeRemainingBaselineMs = remaining;
        this.sessionResumeEpochMs = System.currentTimeMillis();
        plugin.getDataManager().setGraceRemainingMillis(remaining);
        if (saveToDisk) {
            plugin.getDataManager().save();
        }
    }

    private void startMonitorTask() {
        if (monitorTask != null) {
            monitorTask.cancel();
        }
        checkpointTicks = 0;
        monitorTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!plugin.getDataManager().isGraceActive()) {
                return;
            }
            if (getRemainingMillis() <= 0L) {
                endGracePeriod(true);
                return;
            }
            checkpointTicks++;
            if (checkpointTicks >= 6) { // Persist server-active uptime checkpoint every 30s
                checkpointTicks = 0;
                checkpointActiveTime(true);
            }
            if (plugin.getConfigManager().isGraceFireResistance()) {
                applyFireResistanceToOnline();
            }
        }, 100L, 100L);
    }

    public void shutdown() {
        checkpointActiveTime(true);
        if (monitorTask != null) {
            monitorTask.cancel();
            monitorTask = null;
        }
    }

    public boolean isActive() {
        DataManager data = plugin.getDataManager();
        if (!data.isGraceActive()) {
            return false;
        }
        return getRemainingMillis() > 0L;
    }

    public long getStartTime() {
        return plugin.getDataManager().getGraceStartTime();
    }

    public int getDurationHours() {
        return plugin.getDataManager().getGraceDurationHours();
    }

    public long getEndTime() {
        return System.currentTimeMillis() + getRemainingMillis();
    }

    public long getRemainingMillis() {
        if (!plugin.getDataManager().isGraceActive()) {
            return 0L;
        }
        if (sessionResumeEpochMs <= 0L) {
            return Math.max(0L, activeRemainingBaselineMs);
        }
        long elapsed = Math.max(0L, System.currentTimeMillis() - sessionResumeEpochMs);
        return Math.max(0L, activeRemainingBaselineMs - elapsed);
    }

    public synchronized void startGracePeriod(int hours) {
        int clamped = Math.max(1, hours);
        long now = System.currentTimeMillis();
        long totalMs = (long) clamped * MILLIS_PER_HOUR;
        this.activeRemainingBaselineMs = totalMs;
        this.sessionResumeEpochMs = now;

        DataManager data = plugin.getDataManager();
        data.setGraceInitialized(true);
        data.setGraceActive(true);
        data.setGraceStartTime(now);
        data.setGraceDurationHours(clamped);
        data.setGraceRemainingMillis(totalMs);
        data.setGraceOverworldKeepInvDisabledSynced(false);
        data.save();

        applyWorldKeepInventory();
        applyFireResistanceToOnline();
        plugin.getMessageManager().broadcast("grace.started", "{hours}", String.valueOf(clamped));
        plugin.getDiscordWebhookService().sendGraceStarted(clamped, getEndTime());
    }

    public synchronized void setDurationHours(int hours) {
        int clamped = Math.max(1, hours);
        DataManager data = plugin.getDataManager();
        long oldTotalMs = (long) Math.max(1, data.getGraceDurationHours()) * MILLIS_PER_HOUR;
        long elapsedActiveMs = data.isGraceActive() ? Math.max(0L, oldTotalMs - getRemainingMillis()) : 0L;
        long newTotalMs = (long) clamped * MILLIS_PER_HOUR;
        long newRemainingMs = Math.max(0L, newTotalMs - elapsedActiveMs);

        data.setGraceDurationHours(clamped);
        if (data.isGraceActive()) {
            this.activeRemainingBaselineMs = newRemainingMs;
            this.sessionResumeEpochMs = System.currentTimeMillis();
            data.setGraceRemainingMillis(newRemainingMs);
            if (newRemainingMs <= 0L) {
                endGracePeriod(true);
                return;
            }
        }
        data.save();
    }

    public synchronized void endGracePeriod(boolean broadcast) {
        DataManager data = plugin.getDataManager();
        if (!data.isGraceActive()) {
            return;
        }
        this.activeRemainingBaselineMs = 0L;
        this.sessionResumeEpochMs = 0L;
        data.setGraceActive(false);
        data.setGraceRemainingMillis(0L);
        disableOverworldKeepInventory();
        stripFireResistanceFromOnline();
        data.save();

        if (broadcast) {
            plugin.getMessageManager().broadcast("grace.ended");
            plugin.getDiscordWebhookService().sendGraceEnded();
        }
        plugin.getLogger().info("Grace Period has ended.");
    }

    private void applyWorldKeepInventory() {
        if (!plugin.getConfigManager().isGraceOverworldKeepInventory()) {
            return;
        }
        DataManager data = plugin.getDataManager();
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() == World.Environment.NORMAL) {
                if (data.getPreviousKeepInventory(world.getName()) == null) {
                    Boolean current = world.getGameRuleValue(GameRule.KEEP_INVENTORY);
                    data.setPreviousKeepInventory(world.getName(), current != null && current);
                }
                world.setGameRule(GameRule.KEEP_INVENTORY, true);
            } else if (world.getEnvironment() == World.Environment.NETHER
                    || world.getEnvironment() == World.Environment.THE_END) {
                world.setGameRule(GameRule.KEEP_INVENTORY, false);
            }
        }
        data.save();
    }

    private void disableOverworldKeepInventory() {
        DataManager data = plugin.getDataManager();
        if (plugin.getConfigManager().isGraceOverworldKeepInventory()) {
            for (World world : Bukkit.getWorlds()) {
                if (world.getEnvironment() == World.Environment.NORMAL) {
                    world.setGameRule(GameRule.KEEP_INVENTORY, false);
                }
            }
        }
        Map<String, Boolean> saved = data.getAllPreviousKeepInventory();
        for (String worldName : saved.keySet()) {
            World world = Bukkit.getWorld(worldName);
            if (world != null && world.getEnvironment() == World.Environment.NORMAL) {
                world.setGameRule(GameRule.KEEP_INVENTORY, false);
            }
            data.clearPreviousKeepInventory(worldName);
        }
        data.setGraceOverworldKeepInvDisabledSynced(true);
    }

    private void applyFireResistanceToOnline() {
        if (!plugin.getConfigManager().isGraceFireResistance()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            applyFireResistance(player);
        }
    }

    private void applyFireResistance(Player player) {
        PotionEffect existing = player.getPotionEffect(PotionEffectType.FIRE_RESISTANCE);
        if (existing != null && existing.isInfinite()) {
            return;
        }
        player.addPotionEffect(new PotionEffect(
                PotionEffectType.FIRE_RESISTANCE,
                PotionEffect.INFINITE_DURATION,
                0,
                false,
                false,
                true
        ));
    }

    private void stripFireResistanceFromOnline() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            stripGraceFireResistance(player);
        }
    }

    private void stripGraceFireResistance(Player player) {
        PotionEffect existing = player.getPotionEffect(PotionEffectType.FIRE_RESISTANCE);
        if (existing != null && existing.isInfinite()) {
            player.removePotionEffect(PotionEffectType.FIRE_RESISTANCE);
        }
    }

    private void sendThrottledActionBar(Player player, String messageKey) {
        long now = System.currentTimeMillis();
        Long last = feedbackCooldowns.get(player.getUniqueId());
        if (last != null && now - last < 1500L) {
            return;
        }
        feedbackCooldowns.put(player.getUniqueId(), now);
        String lang = plugin.getMessageManager().resolveLanguage(player);
        String formattedTime = plugin.getMessageManager().formatDuration(lang, getRemainingMillis());
        plugin.getMessageManager().sendActionBar(player, messageKey, "{time}", formattedTime);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (plugin.getDataManager().isGraceActive() && getRemainingMillis() <= 0L) {
            endGracePeriod(true);
            if (plugin.getConfigManager().isGraceOverworldKeepInventory()
                    && event.getEntity().getWorld().getEnvironment() == World.Environment.NORMAL) {
                event.setKeepInventory(false);
                event.setKeepLevel(false);
            }
            return;
        }
        if (!isActive() || !plugin.getConfigManager().isGraceOverworldKeepInventory()) {
            return;
        }
        Player player = event.getEntity();
        World.Environment env = player.getWorld().getEnvironment();
        if (env == World.Environment.NORMAL) {
            event.setKeepInventory(true);
            event.getDrops().clear();
            event.setKeepLevel(true);
            event.setDroppedExp(0);
            String lang = plugin.getMessageManager().resolveLanguage(player);
            String remaining = plugin.getMessageManager().formatDuration(lang, getRemainingMillis());
            plugin.getMessageManager().send(player, "grace.inventory-saved", "{time}", remaining);
        } else if (env == World.Environment.NETHER || env == World.Environment.THE_END) {
            event.setKeepInventory(false);
            event.setKeepLevel(false);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!isActive() || !plugin.getConfigManager().isGraceDisablePvp()) {
            return;
        }
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = resolvePlayerAttacker(event.getDamager());
        if (attacker != null && !attacker.getUniqueId().equals(victim.getUniqueId())) {
            event.setCancelled(true);
            sendThrottledActionBar(attacker, "grace.pvp-blocked");
        }
    }

    public static Player resolvePlayerAttacker(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile) {
            ProjectileSource shooter = projectile.getShooter();
            if (shooter instanceof Player player) {
                return player;
            }
        }
        if (damager instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player player) {
            return player;
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player player) {
            return player;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent event) {
        if (!isActive() || !plugin.getConfigManager().isGraceLockDimensions()) {
            return;
        }
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        World targetWorld = event.getTo() != null ? event.getTo().getWorld() : null;
        boolean targetRestricted = targetWorld != null && targetWorld.getEnvironment() == World.Environment.NETHER;
        boolean causeRestricted = cause == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL;

        if (targetRestricted || causeRestricted) {
            event.setCancelled(true);
            sendThrottledActionBar(event.getPlayer(), "grace.portal-blocked");
        }
    }

    /**
     * Blocks MC 1.21+ Ender Pearl cross-dimension portal travel (and any non-admin cross-dimension teleport)
     * into The Nether while Grace Period is active (The End is governed independently by EndUnlockManager).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (!isActive() || !plugin.getConfigManager().isGraceLockDimensions()) {
            return;
        }
        Location to = event.getTo();
        World targetWorld = to != null ? to.getWorld() : null;
        if (targetWorld == null) {
            return;
        }
        if (targetWorld.getEnvironment() != World.Environment.NETHER) {
            return;
        }
        Player player = event.getPlayer();
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND
                && player.hasPermission("shifts.admin")) {
            return;
        }
        event.setCancelled(true);
        sendThrottledActionBar(player, "grace.portal-blocked");
    }

    /**
     * Intercepts Ender Pearls touching Nether portal blocks before they can trigger cross-dimension portal transfer
     * or generate a destination portal in the Nether during Grace Period.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPortalEnter(EntityPortalEnterEvent event) {
        if (!isActive() || !plugin.getConfigManager().isGraceLockDimensions()) {
            return;
        }
        if (event.getLocation().getBlock().getType() != Material.NETHER_PORTAL) {
            return;
        }
        if (event.getEntity() instanceof EnderPearl pearl) {
            if (pearl.getShooter() instanceof Player shooter) {
                sendThrottledActionBar(shooter, "grace.portal-blocked");
            }
            pearl.remove();
        }
    }

    /**
     * Prevents Ender Pearls and player-ridden vehicles/mounts from crossing portals into The Nether during Grace Period.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        if (!isActive() || !plugin.getConfigManager().isGraceLockDimensions()) {
            return;
        }
        World targetWorld = event.getTo() != null ? event.getTo().getWorld() : null;
        boolean targetRestricted = (targetWorld != null && targetWorld.getEnvironment() == World.Environment.NETHER)
                || (targetWorld == null && event.getFrom().getBlock().getType() == Material.NETHER_PORTAL);
        if (!targetRestricted) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof EnderPearl pearl) {
            event.setCancelled(true);
            if (pearl.getShooter() instanceof Player shooter) {
                sendThrottledActionBar(shooter, "grace.portal-blocked");
            }
            pearl.remove();
            return;
        }
        for (Entity passenger : entity.getPassengers()) {
            if (passenger instanceof Player rider) {
                event.setCancelled(true);
                sendThrottledActionBar(rider, "grace.portal-blocked");
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (isPendingFirstJoin()) {
            startFirstJoinGracePeriod(player);
        }
        if (isActive()) {
            if (plugin.getConfigManager().isGraceFireResistance()) {
                applyFireResistance(player);
            }
        } else {
            stripGraceFireResistance(player);
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (!isActive() || !plugin.getConfigManager().isGraceFireResistance()) {
            return;
        }
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && isActive()) {
                applyFireResistance(player);
            }
        }, 1L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMilkConsume(PlayerItemConsumeEvent event) {
        if (!isActive() || !plugin.getConfigManager().isGraceFireResistance()) {
            return;
        }
        if (event.getItem().getType() == Material.MILK_BUCKET) {
            Player player = event.getPlayer();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && isActive()) {
                    applyFireResistance(player);
                }
            }, 1L);
        }
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        World world = event.getWorld();
        DataManager data = plugin.getDataManager();
        if (isActive() && plugin.getConfigManager().isGraceOverworldKeepInventory()) {
            if (world.getEnvironment() == World.Environment.NORMAL) {
                if (data.getPreviousKeepInventory(world.getName()) == null) {
                    Boolean current = world.getGameRuleValue(GameRule.KEEP_INVENTORY);
                    data.setPreviousKeepInventory(world.getName(), current != null && current);
                    data.save();
                }
                world.setGameRule(GameRule.KEEP_INVENTORY, true);
            } else if (world.getEnvironment() == World.Environment.NETHER
                    || world.getEnvironment() == World.Environment.THE_END) {
                world.setGameRule(GameRule.KEEP_INVENTORY, false);
            }
        } else if (!isActive() && plugin.getConfigManager().isGraceOverworldKeepInventory()
                && data.isGraceInitialized()) {
            if (world.getEnvironment() == World.Environment.NORMAL
                    && data.getPreviousKeepInventory(world.getName()) != null) {
                world.setGameRule(GameRule.KEEP_INVENTORY, false);
                data.clearPreviousKeepInventory(world.getName());
                data.save();
            }
        }
    }
}
