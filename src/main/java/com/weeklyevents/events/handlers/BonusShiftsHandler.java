package com.weeklyevents.events.handlers;

import com.destroystokyo.paper.event.block.AnvilDamagedEvent;
import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.model.EventType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BrewingStartEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Handles all bonus Weekend Shift events:
 * - RUSH (Speed I + Haste I)
 * - DOUBLE_XP (2x Vanilla XP)
 * - FEATHER_LEAP (Jump Boost II + No Fall Damage)
 * - MOB_LOOT (50% chance for 2x Hostile Mob Loot)
 * - AUTO_SMELT (Molten Touch: auto-smelt raw metal ores & ancient debris + smelting XP)
 * - LUCKY_FISHING (2x faster bites + 25% bonus treasure catch)
 * - BOUNTIFUL_HARVEST (2x mature crop drops + free auto-replant + 50% twin baby animals & 2x breed XP)
 * - HERO_DEALS (Permanent Hero of the Village III discounts)
 * - OCEAN_BLESSING (Permanent Conduit Power + Dolphin's Grace)
 * - TREASURE_HUNTER (Permanent Luck II + bonus dungeon/structure chest loot + 2x Death Token chest chance)
 * - ENDLESS_FEAST (No hunger drain + 2x faster furnace/smoker/blast-furnace smelting)
 * - BLOOD_MOON (Stronger hostile mobs that drop 2x mob XP + 25% rare bounty loot)
 * - TIMBER (Timber Rush: felling natural trees with an axe + auto-replant)
 * - VEIN_MINER (Vein Surge: chain-mining connected natural ore veins, synergistic with Fortune/Auto-Smelt/Double Drop)
 * - MASTER_FORGE (Master Forging: 50% cheaper Anvils, no "Too Expensive!" cap, unbreakable Anvils, 50% Lapis & ~50% XP refund on Enchanting)
 * - SPAWNER_HEIST (Spawner Heist: Silk Touch Diamond/Netherite Pickaxe picks up & relocates Mob Spawners with 0 XP exploit)
 * - SKY_GLIDER (Skyborne Wings: 0 Elytra durability loss, 50% free Firework boosts, no wall-crash damage)
 * - MAGNET (Magnetic Aura: mined blocks & mob drops pull directly into inventory + 50% durability save on all gear)
 */
public class BonusShiftsHandler implements Listener {
    private static final long FEEDBACK_COOLDOWN_MS = 1200L;

    private static final EnumSet<Material> AUTO_SMELT_ORES = EnumSet.of(
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE,
            Material.ANCIENT_DEBRIS
    );

    private static final EnumSet<Material> VEIN_ORES = EnumSet.of(
            Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.NETHER_GOLD_ORE,
            Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE,
            Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE,
            Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE,
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.NETHER_QUARTZ_ORE,
            Material.ANCIENT_DEBRIS
    );

    private static final EnumSet<Material> HARVEST_CROPS = EnumSet.of(
            Material.WHEAT,
            Material.CARROTS,
            Material.POTATOES,
            Material.BEETROOTS,
            Material.NETHER_WART,
            Material.COCOA
    );

    private static final EnumSet<Material> SAPLING_SOILS = EnumSet.of(
            Material.DIRT, Material.GRASS_BLOCK, Material.PODZOL,
            Material.COARSE_DIRT, Material.ROOTED_DIRT, Material.MOSS_BLOCK,
            Material.MUD, Material.MUDDY_MANGROVE_ROOTS
    );

    private static final EnumSet<EntityType> DISALLOWED_SPAWNER_TYPES = EnumSet.of(
            EntityType.PLAYER,
            EntityType.ENDER_DRAGON,
            EntityType.WITHER,
            EntityType.WARDEN,
            EntityType.ELDER_GUARDIAN,
            EntityType.GIANT,
            EntityType.ILLUSIONER
    );

    private final ShiftsPlugin plugin;
    private final NamespacedKey spawnerTypeKey;
    private final Map<UUID, Long> feedbackCooldowns = new ConcurrentHashMap<>();
    private final Set<UUID> activeChainPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> extendingPotionPlayers = ConcurrentHashMap.newKeySet();
    private BukkitTask potionSyncTask;

    public BonusShiftsHandler(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.spawnerTypeKey = new NamespacedKey(plugin, "captured_spawner_type");
    }

    public void initialize() {
        syncAllOnlinePlayers();
        if (potionSyncTask != null) {
            potionSyncTask.cancel();
        }
        potionSyncTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (hasAnyPotionShiftActive()) {
                syncAllOnlinePlayers();
            }
        }, 60L, 60L);
    }

    public void shutdown() {
        if (potionSyncTask != null) {
            potionSyncTask.cancel();
            potionSyncTask = null;
        }
        feedbackCooldowns.clear();
        activeChainPlayers.clear();
        extendingPotionPlayers.clear();
    }

    private boolean hasAnyPotionShiftActive() {
        var em = plugin.getEventManager();
        return em.isEventActive(EventType.RUSH)
                || em.isEventActive(EventType.FEATHER_LEAP)
                || em.isEventActive(EventType.HERO_DEALS)
                || em.isEventActive(EventType.OCEAN_BLESSING)
                || em.isEventActive(EventType.TREASURE_HUNTER)
                || em.isEventActive(EventType.FLAMEWALKER)
                || em.isEventActive(EventType.SPELUNKER)
                || em.isEventActive(EventType.SOUL_MEND);
    }

    public void syncAllOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            syncPlayer(player);
        }
    }

    public void syncPlayer(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        var em = plugin.getEventManager();
        var cfg = plugin.getConfigManager();

        // RUSH: Speed
        if (em.isEventActive(EventType.RUSH)) {
            ensureInfiniteEffect(player, PotionEffectType.SPEED, cfg.getRushSpeedAmplifier());
        } else {
            stripInfiniteEffect(player, PotionEffectType.SPEED);
        }

        // Combined HASTE from RUSH (Haste I everywhere) & SPELUNKER (Haste II underground/Nether)
        int targetHaste = -1;
        if (em.isEventActive(EventType.RUSH)) {
            targetHaste = Math.max(targetHaste, cfg.getRushHasteAmplifier());
        }
        if (em.isEventActive(EventType.SPELUNKER)) {
            boolean underground = player.getWorld().getEnvironment() == World.Environment.NETHER
                    || player.getLocation().getBlockY() < cfg.getSpelunkerUndergroundY();
            if (underground) {
                targetHaste = Math.max(targetHaste, 1);
            }
        }
        if (targetHaste >= 0) {
            ensureInfiniteEffect(player, PotionEffectType.HASTE, targetHaste);
        } else {
            stripInfiniteEffect(player, PotionEffectType.HASTE);
        }

        // FEATHER_LEAP: Jump Boost
        if (em.isEventActive(EventType.FEATHER_LEAP)) {
            ensureInfiniteEffect(player, PotionEffectType.JUMP_BOOST, cfg.getFeatherLeapJumpAmplifier());
        } else {
            stripInfiniteEffect(player, PotionEffectType.JUMP_BOOST);
        }

        // HERO_DEALS: Hero of the Village
        if (em.isEventActive(EventType.HERO_DEALS)) {
            ensureInfiniteEffect(player, PotionEffectType.HERO_OF_THE_VILLAGE, cfg.getHeroDealsAmplifier());
        } else {
            stripInfiniteEffect(player, PotionEffectType.HERO_OF_THE_VILLAGE);
        }

        // OCEAN_BLESSING: Conduit Power + Dolphin's Grace
        if (em.isEventActive(EventType.OCEAN_BLESSING)) {
            ensureInfiniteEffect(player, PotionEffectType.CONDUIT_POWER, 0);
            ensureInfiniteEffect(player, PotionEffectType.DOLPHINS_GRACE, 0);
        } else {
            stripInfiniteEffect(player, PotionEffectType.CONDUIT_POWER);
            stripInfiniteEffect(player, PotionEffectType.DOLPHINS_GRACE);
        }

        // TREASURE_HUNTER: Luck
        if (em.isEventActive(EventType.TREASURE_HUNTER)) {
            ensureInfiniteEffect(player, PotionEffectType.LUCK, cfg.getTreasureHunterLuckAmplifier());
        } else {
            stripInfiniteEffect(player, PotionEffectType.LUCK);
        }

        // FLAMEWALKER: Fire Resistance (preserve Grace Period's fire resistance when Grace is active)
        if (em.isEventActive(EventType.FLAMEWALKER)) {
            ensureInfiniteEffect(player, PotionEffectType.FIRE_RESISTANCE, 0);
        } else if (plugin.getGracePeriodManager() == null || !plugin.getGracePeriodManager().isActive()) {
            stripInfiniteEffect(player, PotionEffectType.FIRE_RESISTANCE);
        }

        // SPELUNKER: Night Vision
        if (em.isEventActive(EventType.SPELUNKER)) {
            ensureInfiniteEffect(player, PotionEffectType.NIGHT_VISION, 0);
        } else {
            stripInfiniteEffect(player, PotionEffectType.NIGHT_VISION);
        }

        // Cleanup any lingering infinite Strength previously leaked by Blood Moon creeper clouds
        // (no legitimate vanilla survival source grants duration=-1 Strength)
        stripInfiniteEffect(player, PotionEffectType.STRENGTH);

        // SOUL_MEND: Passive Regeneration I while well-fed (short ambient pulse so player's own Regen II is untouched)
        if (em.isEventActive(EventType.SOUL_MEND) && player.getFoodLevel() >= 18) {
            PotionEffect existingRegen = player.getPotionEffect(PotionEffectType.REGENERATION);
            if (existingRegen == null || (existingRegen.getAmplifier() == 0 && existingRegen.getDuration() < 90)) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 0, true, false, true));
            }
        }
    }

    private void ensureInfiniteEffect(Player player, PotionEffectType type, int targetAmp) {
        PotionEffect existing = player.getPotionEffect(type);
        if (existing != null) {
            if (existing.isInfinite() && existing.getAmplifier() == targetAmp) {
                return;
            }
            if (!existing.isInfinite() && existing.getAmplifier() > targetAmp) {
                return;
            }
            if (existing.isInfinite() && existing.getAmplifier() != targetAmp) {
                player.removePotionEffect(type);
            }
        }
        player.addPotionEffect(new PotionEffect(
                type,
                PotionEffect.INFINITE_DURATION,
                targetAmp,
                true,
                false,
                true
        ));
    }

    private void stripInfiniteEffect(Player player, PotionEffectType type) {
        PotionEffect existing = player.getPotionEffect(type);
        if (existing != null && existing.isInfinite()) {
            player.removePotionEffect(type);
        }
    }

    private boolean canSendFeedback(UUID uuid) {
        long now = System.currentTimeMillis();
        Long last = feedbackCooldowns.get(uuid);
        if (last != null && now - last < FEEDBACK_COOLDOWN_MS) {
            return false;
        }
        feedbackCooldowns.put(uuid, now);
        return true;
    }

    private boolean isEnemyClaimedChunk(Player player, Block block) {
        var cam = plugin.getSecurityCameraManager().getCameraForChunk(block.getLocation());
        if (cam == null) {
            return false;
        }
        if (cam.getOwnerUuid().equals(player.getUniqueId())) {
            return false;
        }
        String party = McMmoPartyHelper.getPartyName(player);
        return !cam.isSameParty(party);
    }

    private void deliverDrop(Player player, Location fallbackLoc, ItemStack stack) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
            return;
        }
        if (plugin.getEventManager().isEventActive(EventType.MAGNET)) {
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
            for (ItemStack extra : overflow.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), extra);
            }
        } else {
            fallbackLoc.getWorld().dropItemNaturally(fallbackLoc, stack);
        }
    }

    /**
     * Applies 1 point of durability wear honoring Unbreaking and Magnetic Aura's 50% durability save.
     * Returns false if the tool has reached 1 remaining durability (stops chain-breaking safely before shattering).
     */
    private boolean consumeToolDurabilitySafely(Player player, ItemStack tool) {
        if (tool == null || tool.getType().getMaxDurability() <= 0) {
            return true;
        }
        ItemMeta meta = tool.getItemMeta();
        if (!(meta instanceof Damageable dmg) || meta.isUnbreakable()) {
            return true;
        }
        int maxDur = tool.getType().getMaxDurability();
        if (dmg.getDamage() >= maxDur - 1) {
            return false;
        }
        if (plugin.getEventManager().isEventActive(EventType.MAGNET)
                && ThreadLocalRandom.current().nextDouble() < plugin.getConfigManager().getMagnetDurabilitySaveChance()) {
            return true;
        }
        int unbreaking = tool.getEnchantmentLevel(Enchantment.UNBREAKING);
        if (unbreaking > 0 && ThreadLocalRandom.current().nextInt(unbreaking + 1) != 0) {
            return true;
        }
        dmg.setDamage(dmg.getDamage() + 1);
        tool.setItemMeta(meta);
        return dmg.getDamage() < maxDur - 1;
    }

    // --- Potion Lifecycle Listeners ---

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        syncPlayer(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        feedbackCooldowns.remove(event.getPlayer().getUniqueId());
        activeChainPlayers.remove(event.getPlayer().getUniqueId());
        extendingPotionPlayers.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                syncPlayer(player);
            }
        }, 1L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMilkConsume(PlayerItemConsumeEvent event) {
        if (event.getItem().getType() != Material.MILK_BUCKET || !hasAnyPotionShiftActive()) {
            return;
        }
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                syncPlayer(player);
            }
        }, 1L);
    }

    // --- FEATHER_LEAP, BUILDER & SKY_GLIDER: Fall / Wall-Crash Damage Immunity ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL) {
            if ((plugin.getEventManager().isEventActive(EventType.FEATHER_LEAP)
                    && plugin.getConfigManager().isFeatherLeapNoFallDamage())
                    || plugin.getEventManager().isEventActive(EventType.BUILDER)) {
                event.setCancelled(true);
                return;
            }
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FLY_INTO_WALL
                && plugin.getEventManager().isEventActive(EventType.SKY_GLIDER)) {
            event.setCancelled(true);
        }
    }

    // --- SKY_GLIDER & MAGNET: Durability Protection & 50% Free Firework Boosts ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerItemDamage(PlayerItemDamageEvent event) {
        if (event.getDamage() <= 0) {
            return;
        }
        ItemStack item = event.getItem();
        if (item.getType() == Material.ELYTRA && plugin.getEventManager().isEventActive(EventType.SKY_GLIDER)) {
            event.setCancelled(true);
            return;
        }
        if (plugin.getEventManager().isEventActive(EventType.MAGNET)) {
            double saveChance = plugin.getConfigManager().getMagnetDurabilitySaveChance();
            if (saveChance > 0.0 && ThreadLocalRandom.current().nextDouble() < saveChance) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onElytraBoost(PlayerElytraBoostEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.SKY_GLIDER)) {
            return;
        }
        double chance = plugin.getConfigManager().getSkyGliderFreeRocketChance();
        if (chance > 0.0 && ThreadLocalRandom.current().nextDouble() < chance) {
            event.setShouldConsume(false);
            Player player = event.getPlayer();
            if (canSendFeedback(player.getUniqueId())) {
                player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.55f, 1.5f);
                plugin.getMessageManager().sendActionBar(player, "skyglider.free-rocket");
            }
        }
    }

    // --- MASTER_FORGE: 50% Cheaper Anvils, No "Too Expensive!" Cap, Unbreakable Anvils, 50% Lapis + ~50% XP Refund ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.MASTER_FORGE)) {
            return;
        }
        ItemStack result = event.getResult();
        if (result == null || result.getType().isAir()) {
            return;
        }
        AnvilView view = event.getView();
        view.setMaximumRepairCost(200);
        int baseCost = view.getRepairCost();
        if (baseCost > 0) {
            double mult = plugin.getConfigManager().getMasterForgeAnvilDiscount();
            int maxCost = plugin.getConfigManager().getMasterForgeMaxAnvilCost();
            int discounted = Math.min(maxCost, Math.max(1, (int) Math.floor(baseCost * mult)));
            view.setRepairCost(discounted);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnvilDamaged(AnvilDamagedEvent event) {
        if (plugin.getEventManager().isEventActive(EventType.MASTER_FORGE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchantItem(EnchantItemEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.MASTER_FORGE)) {
            return;
        }
        Player player = event.getEnchanter();
        if (player.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        int spentCost = event.whichButton() + 1; // 1, 2, or 3 levels & lapis
        int levelRefund = Math.max(1, (spentCost + 1) / 2); // 1->1, 2->1, 3->2
        // Exact 50% average Lapis refund: 1 -> 0 or 1 (50%), 2 -> 1 (always), 3 -> 1 or 2 (50%)
        int lapisRefund = (spentCost / 2)
                + ((spentCost % 2 == 1 && ThreadLocalRandom.current().nextBoolean()) ? 1 : 0);
        Inventory enchantInv = event.getInventory();

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            player.giveExpLevels(levelRefund);

            // Refund 50% Lapis back into the enchanting table slot (or inventory if closed/full)
            if (lapisRefund > 0) {
                ItemStack lapisSlot = enchantInv.getItem(1);
                if (lapisSlot != null && lapisSlot.getType() == Material.LAPIS_LAZULI
                        && lapisSlot.getAmount() + lapisRefund <= lapisSlot.getMaxStackSize()) {
                    lapisSlot.setAmount(lapisSlot.getAmount() + lapisRefund);
                    enchantInv.setItem(1, lapisSlot);
                } else if (lapisSlot == null || lapisSlot.getType().isAir()) {
                    enchantInv.setItem(1, new ItemStack(Material.LAPIS_LAZULI, lapisRefund));
                } else {
                    Map<Integer, ItemStack> overflow = player.getInventory().addItem(new ItemStack(Material.LAPIS_LAZULI, lapisRefund));
                    for (ItemStack extra : overflow.values()) {
                        player.getWorld().dropItemNaturally(player.getLocation(), extra);
                    }
                }
            }
            player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.7f, 1.35f);
            if (lapisRefund > 0) {
                plugin.getMessageManager().sendActionBar(player, "masterforge.enchant-refund",
                        "{lapis}", String.valueOf(lapisRefund),
                        "{xp}", String.valueOf(levelRefund));
            } else {
                plugin.getMessageManager().sendActionBar(player, "masterforge.enchant-refund-xp",
                        "{xp}", String.valueOf(levelRefund));
            }
        });
    }

    // --- SPAWNER_HEIST (Silk Touch Spawners), TIMBER (Tree Felling), VEIN_MINER (Ore Vein Chaining) ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreakSpecialShifts(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL) {
            return;
        }
        Block block = event.getBlock();
        Material type = block.getType();
        ItemStack tool = player.getInventory().getItemInMainHand();

        // 1. SPAWNER_HEIST: Silk Touch Diamond/Netherite Pickaxe captures Mob Spawner
        if (type == Material.SPAWNER && plugin.getEventManager().isEventActive(EventType.SPAWNER_HEIST)) {
            if (tool != null
                    && (tool.getType() == Material.DIAMOND_PICKAXE || tool.getType() == Material.NETHERITE_PICKAXE)
                    && tool.containsEnchantment(Enchantment.SILK_TOUCH)
                    && block.getState() instanceof CreatureSpawner spawner) {
                EntityType mobType = spawner.getSpawnedType() != null ? spawner.getSpawnedType() : EntityType.PIG;
                if (!DISALLOWED_SPAWNER_TYPES.contains(mobType)) {
                    event.setExpToDrop(0); // Anti-XP-farm exploit
                    event.setDropItems(false);
                    String lang = plugin.getMessageManager().resolveLanguage(player);
                    ItemStack captured = createCapturedSpawnerItem(mobType, lang);
                    Location dropLoc = block.getLocation().toCenterLocation();
                    deliverDrop(player, dropLoc, captured);
                    dropLoc.getWorld().spawnParticle(Particle.ENCHANT, dropLoc, 24, 0.4, 0.4, 0.4, 0.1);
                    player.playSound(dropLoc, Sound.BLOCK_END_PORTAL_FRAME_FILL, 0.8f, 1.35f);
                    plugin.getMessageManager().sendActionBar(player, "spawnerheist.captured",
                            "{mob}", formatEntityName(mobType));
                    return;
                }
            }
        }

        // Prevent recursive triggering from chained breaks
        if (activeChainPlayers.contains(player.getUniqueId())) {
            return;
        }
        if (player.isSneaking() || tool == null) {
            return;
        }

        // 2. TIMBER: Axe felling connected natural trees
        if (plugin.getEventManager().isEventActive(EventType.TIMBER)
                && isAxe(tool.getType())
                && isNaturalTreeLog(type)) {
            handleTimberFell(player, block, type, tool);
            return;
        }

        // 3. VEIN_MINER: Pickaxe chaining connected natural ores
        if (plugin.getEventManager().isEventActive(EventType.VEIN_MINER)
                && isPickaxe(tool.getType())
                && VEIN_ORES.contains(type)
                && !plugin.getDoubleDropHandler().isPlacedOre(block)) {
            handleVeinMine(player, block, type, tool);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCapturedSpawnerPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (item.getType() != Material.SPAWNER) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        String rawType = meta.getPersistentDataContainer().get(spawnerTypeKey, PersistentDataType.STRING);
        if (rawType == null || rawType.isBlank()) {
            return;
        }
        EntityType mobType;
        try {
            mobType = EntityType.valueOf(rawType);
        } catch (IllegalArgumentException e) {
            return;
        }
        if (DISALLOWED_SPAWNER_TYPES.contains(mobType) || !mobType.isAlive()) {
            return;
        }
        Block placed = event.getBlockPlaced();
        if (placed.getState() instanceof CreatureSpawner spawner) {
            spawner.setSpawnedType(mobType);
            spawner.update(true, false);
            Location center = placed.getLocation().toCenterLocation();
            center.getWorld().spawnParticle(Particle.FLAME, center, 16, 0.35, 0.35, 0.35, 0.03);
            event.getPlayer().playSound(center, Sound.BLOCK_BEACON_ACTIVATE, 0.55f, 1.4f);
            plugin.getMessageManager().sendActionBar(event.getPlayer(), "spawnerheist.placed",
                    "{mob}", formatEntityName(mobType));
        }
    }

    private ItemStack createCapturedSpawnerItem(EntityType mobType, String lang) {
        ItemStack item = new ItemStack(Material.SPAWNER, 1);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            String mobName = formatEntityName(mobType);
            meta.getPersistentDataContainer().set(spawnerTypeKey, PersistentDataType.STRING, mobType.name());
            Component name = plugin.getMessageManager().getForLang(lang, "spawnerheist.item-name", "{mob}", mobName)
                    .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
            meta.displayName(name);
            List<Component> lore = new ArrayList<>();
            for (String rawLine : plugin.getMessageManager().getRawList(lang, "spawnerheist.item-lore")) {
                lore.add(plugin.getMessageManager().parse(rawLine.replace("{mob}", mobName))
                        .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            }
            meta.lore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    private static String formatEntityName(EntityType type) {
        String[] parts = type.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            if (!p.isEmpty()) {
                sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
            }
        }
        return sb.toString();
    }

    private void handleTimberFell(Player player, Block origin, Material logType, ItemStack tool) {
        int maxLogs = plugin.getConfigManager().getTimberMaxLogs();
        String family = logFamily(logType);
        Set<Block> visited = new LinkedHashSet<>();
        ArrayDeque<Block> queue = new ArrayDeque<>();
        visited.add(origin);
        queue.add(origin);

        boolean foundLeaves = false;
        List<Block> extraLogs = new ArrayList<>();

        while (!queue.isEmpty() && extraLogs.size() < maxLogs) {
            Block current = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) { // Trees grow upward/sideways (protects floor beams below)
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        Block neighbor = current.getRelative(dx, dy, dz);
                        Material nType = neighbor.getType();
                        if (!foundLeaves && isTreeFoliage(nType)) {
                            foundLeaves = true;
                        }
                        if (visited.contains(neighbor)) {
                            continue;
                        }
                        if (isNaturalTreeLog(nType) && logFamily(nType).equals(family)) {
                            if (isEnemyClaimedChunk(player, neighbor)) {
                                continue;
                            }
                            visited.add(neighbor);
                            extraLogs.add(neighbor);
                            queue.add(neighbor);
                            if (extraLogs.size() >= maxLogs) {
                                break;
                            }
                        }
                    }
                    if (extraLogs.size() >= maxLogs) break;
                }
                if (extraLogs.size() >= maxLogs) break;
            }
        }

        // Only fell genuine trees (must have leaves/wart blocks attached — protects wooden cabins!)
        if (!foundLeaves || extraLogs.isEmpty()) {
            return;
        }

        activeChainPlayers.add(player.getUniqueId());
        int felled = 0;
        try {
            for (Block target : extraLogs) {
                if (!consumeToolDurabilitySafely(player, tool)) {
                    break;
                }
                Collection<ItemStack> drops = target.getDrops(tool, player);
                Location center = target.getLocation().toCenterLocation();
                target.setType(Material.AIR, true);
                for (ItemStack drop : drops) {
                    deliverDrop(player, center, drop);
                }
                felled++;
            }
        } finally {
            activeChainPlayers.remove(player.getUniqueId());
        }

        if (felled > 0) {
            // Auto-replant sapling/fungus on the origin trunk base if valid soil underneath
            Material sapling = saplingForLog(logType);
            if (sapling != null) {
                Block below = origin.getRelative(BlockFace.DOWN);
                if (canPlantSaplingOn(sapling, below.getType())) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (origin.getType().isAir() && canPlantSaplingOn(sapling, origin.getRelative(BlockFace.DOWN).getType())) {
                            origin.setType(sapling, false);
                        }
                    });
                }
            }
            Location center = origin.getLocation().toCenterLocation();
            center.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, center, 8, 0.4, 0.5, 0.4, 0.02);
            if (canSendFeedback(player.getUniqueId())) {
                player.playSound(center, Sound.BLOCK_WOOD_BREAK, 0.8f, 0.95f);
                plugin.getMessageManager().sendActionBar(player, "timber.actionbar",
                        "{count}", String.valueOf(felled + 1));
            }
        }
    }

    private void handleVeinMine(Player player, Block origin, Material oreType, ItemStack tool) {
        int maxBlocks = plugin.getConfigManager().getVeinMinerMaxBlocks();
        String family = oreFamily(oreType);
        Set<Block> visited = new LinkedHashSet<>();
        ArrayDeque<Block> queue = new ArrayDeque<>();
        visited.add(origin);
        queue.add(origin);

        List<Block> extraOres = new ArrayList<>();
        while (!queue.isEmpty() && extraOres.size() < maxBlocks) {
            Block current = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        Block neighbor = current.getRelative(dx, dy, dz);
                        if (visited.contains(neighbor)) {
                            continue;
                        }
                        Material nType = neighbor.getType();
                        if (!VEIN_ORES.contains(nType) || !oreFamily(nType).equals(family)) {
                            continue;
                        }
                        if (plugin.getDoubleDropHandler().isPlacedOre(neighbor) || isEnemyClaimedChunk(player, neighbor)) {
                            continue;
                        }
                        visited.add(neighbor);
                        extraOres.add(neighbor);
                        queue.add(neighbor);
                        if (extraOres.size() >= maxBlocks) {
                            break;
                        }
                    }
                    if (extraOres.size() >= maxBlocks) break;
                }
                if (extraOres.size() >= maxBlocks) break;
            }
        }

        if (extraOres.isEmpty()) {
            return;
        }

        boolean silkTouch = tool.containsEnchantment(Enchantment.SILK_TOUCH);
        boolean autoSmeltActive = plugin.getEventManager().isEventActive(EventType.AUTO_SMELT) && !silkTouch;
        boolean autoSmeltDebris = plugin.getConfigManager().isAutoSmeltIncludeAncientDebris();
        boolean doubleDropActive = plugin.getEventManager().isEventActive(EventType.DOUBLE_DROP);
        double doubleDropChance = plugin.getConfigManager().getDoubleDropChance();
        boolean doubleDropDebris = plugin.getConfigManager().isDoubleDropIncludeAncientDebris();

        activeChainPlayers.add(player.getUniqueId());
        int mined = 0;
        int totalXp = 0;
        try {
            for (Block target : extraOres) {
                if (!consumeToolDurabilitySafely(player, tool)) {
                    break;
                }
                Material bType = target.getType();
                Collection<ItemStack> drops = target.getDrops(tool, player);
                if (drops.isEmpty()) {
                    continue; // Pickaxe tier cannot harvest this ore
                }
                Location center = target.getLocation().toCenterLocation();
                target.setType(Material.AIR, true);

                List<ItemStack> finalDrops = new ArrayList<>();
                boolean smeltThis = autoSmeltActive && AUTO_SMELT_ORES.contains(bType)
                        && (bType != Material.ANCIENT_DEBRIS || autoSmeltDebris);
                for (ItemStack raw : drops) {
                    ItemStack processed = raw.clone();
                    if (smeltThis) {
                        Material smelted = smeltResult(processed.getType());
                        if (smelted != null) {
                            totalXp += (smelted == Material.NETHERITE_SCRAP ? 2 : 1) * processed.getAmount();
                            processed = new ItemStack(smelted, processed.getAmount());
                        }
                    }
                    finalDrops.add(processed);
                }

                boolean canDouble = doubleDropActive && (bType != Material.ANCIENT_DEBRIS || doubleDropDebris);
                if (canDouble && ThreadLocalRandom.current().nextDouble() < doubleDropChance) {
                    List<ItemStack> extras = new ArrayList<>(finalDrops.size());
                    for (ItemStack s : finalDrops) {
                        extras.add(s.clone());
                    }
                    finalDrops.addAll(extras);
                }

                for (ItemStack drop : finalDrops) {
                    deliverDrop(player, center, drop);
                }
                if (!silkTouch) {
                    totalXp += vanillaOreXp(bType);
                }
                mined++;
            }
        } finally {
            activeChainPlayers.remove(player.getUniqueId());
        }

        if (mined > 0) {
            Location center = origin.getLocation().toCenterLocation();
            World world = center.getWorld();
            if (world != null && totalXp > 0) {
                int clampedXp = Math.min(120, totalXp);
                world.spawn(center, ExperienceOrb.class, orb -> orb.setExperience(clampedXp));
            }
            if (world != null) {
                world.spawnParticle(Particle.CRIT, center, 10, 0.35, 0.35, 0.35, 0.04);
            }
            if (canSendFeedback(player.getUniqueId())) {
                player.playSound(center, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 0.7f, 1.3f);
                plugin.getMessageManager().sendActionBar(player, "veinminer.actionbar",
                        "{count}", String.valueOf(mined + 1));
            }
        }
    }

    private static boolean isAxe(Material mat) {
        return mat.name().endsWith("_AXE");
    }

    private static boolean isPickaxe(Material mat) {
        return mat.name().endsWith("_PICKAXE");
    }

    private static boolean isNaturalTreeLog(Material mat) {
        if (!Tag.LOGS.isTagged(mat)) {
            return false;
        }
        String name = mat.name();
        return !name.startsWith("STRIPPED_");
    }

    private static boolean isTreeFoliage(Material mat) {
        return Tag.LEAVES.isTagged(mat)
                || mat == Material.NETHER_WART_BLOCK
                || mat == Material.WARPED_WART_BLOCK
                || mat == Material.MANGROVE_ROOTS;
    }

    private static String logFamily(Material mat) {
        String name = mat.name();
        return name.replace("_LOG", "").replace("_WOOD", "").replace("_STEM", "").replace("_HYPHAE", "");
    }

    private static Material saplingForLog(Material logType) {
        return switch (logFamily(logType)) {
            case "OAK" -> Material.OAK_SAPLING;
            case "SPRUCE" -> Material.SPRUCE_SAPLING;
            case "BIRCH" -> Material.BIRCH_SAPLING;
            case "JUNGLE" -> Material.JUNGLE_SAPLING;
            case "ACACIA" -> Material.ACACIA_SAPLING;
            case "DARK_OAK" -> Material.DARK_OAK_SAPLING;
            case "MANGROVE" -> Material.MANGROVE_PROPAGULE;
            case "CHERRY" -> Material.CHERRY_SAPLING;
            case "CRIMSON" -> Material.CRIMSON_FUNGUS;
            case "WARPED" -> Material.WARPED_FUNGUS;
            case "PALE_OAK" -> Material.matchMaterial("PALE_OAK_SAPLING");
            default -> null;
        };
    }

    private static boolean canPlantSaplingOn(Material sapling, Material soil) {
        if (sapling == Material.CRIMSON_FUNGUS) {
            return soil == Material.CRIMSON_NYLIUM || soil == Material.NETHERRACK;
        }
        if (sapling == Material.WARPED_FUNGUS) {
            return soil == Material.WARPED_NYLIUM || soil == Material.NETHERRACK;
        }
        return SAPLING_SOILS.contains(soil);
    }

    private static String oreFamily(Material mat) {
        return switch (mat) {
            case COAL_ORE, DEEPSLATE_COAL_ORE -> "COAL";
            case IRON_ORE, DEEPSLATE_IRON_ORE -> "IRON";
            case COPPER_ORE, DEEPSLATE_COPPER_ORE -> "COPPER";
            case GOLD_ORE, DEEPSLATE_GOLD_ORE, NETHER_GOLD_ORE -> "GOLD";
            case REDSTONE_ORE, DEEPSLATE_REDSTONE_ORE -> "REDSTONE";
            case EMERALD_ORE, DEEPSLATE_EMERALD_ORE -> "EMERALD";
            case LAPIS_ORE, DEEPSLATE_LAPIS_ORE -> "LAPIS";
            case DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE -> "DIAMOND";
            case NETHER_QUARTZ_ORE -> "QUARTZ";
            case ANCIENT_DEBRIS -> "DEBRIS";
            default -> mat.name();
        };
    }

    private static Material smeltResult(Material raw) {
        return switch (raw) {
            case RAW_IRON -> Material.IRON_INGOT;
            case RAW_GOLD -> Material.GOLD_INGOT;
            case RAW_COPPER -> Material.COPPER_INGOT;
            case ANCIENT_DEBRIS -> Material.NETHERITE_SCRAP;
            default -> null;
        };
    }

    private static int vanillaOreXp(Material ore) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        return switch (ore) {
            case COAL_ORE, DEEPSLATE_COAL_ORE -> rng.nextInt(0, 3);
            case REDSTONE_ORE, DEEPSLATE_REDSTONE_ORE -> rng.nextInt(1, 6);
            case LAPIS_ORE, DEEPSLATE_LAPIS_ORE, NETHER_QUARTZ_ORE -> rng.nextInt(2, 6);
            case DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE, EMERALD_ORE, DEEPSLATE_EMERALD_ORE -> rng.nextInt(3, 8);
            case NETHER_GOLD_ORE -> rng.nextInt(0, 2);
            default -> 0;
        };
    }

    // --- DOUBLE_XP: 2x Vanilla XP Gains ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerExpChange(PlayerExpChangeEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.DOUBLE_XP)) {
            return;
        }
        int base = event.getAmount();
        if (base <= 0) {
            return;
        }
        double mult = plugin.getConfigManager().getDoubleXpMultiplier();
        if (mult <= 1.0) {
            return;
        }
        event.setAmount(Math.max(base, (int) Math.round(base * mult)));
    }

    // --- AUTO_SMELT: Molten Touch (runs at NORMAL before DoubleDropHandler's HIGH for dual-event synergy!) ---

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockDropAutoSmelt(BlockDropItemEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.AUTO_SMELT)) {
            return;
        }
        Material blockType = event.getBlockState().getType();
        if (!AUTO_SMELT_ORES.contains(blockType)) {
            return;
        }
        if (blockType == Material.ANCIENT_DEBRIS && !plugin.getConfigManager().isAutoSmeltIncludeAncientDebris()) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack tool = player.getInventory().getItemInMainHand();
        if (tool != null && tool.containsEnchantment(Enchantment.SILK_TOUCH)) {
            return;
        }

        int totalSmelted = 0;
        int xpReward = 0;
        for (Item itemEntity : event.getItems()) {
            ItemStack stack = itemEntity.getItemStack();
            Material smelted = smeltResult(stack.getType());
            if (smelted != null && stack.getAmount() > 0) {
                itemEntity.setItemStack(new ItemStack(smelted, stack.getAmount()));
                totalSmelted += stack.getAmount();
                xpReward += (smelted == Material.NETHERITE_SCRAP ? 2 : 1) * stack.getAmount();
            }
        }
        if (totalSmelted <= 0) {
            return;
        }

        Location dropLoc = event.getBlock().getLocation().toCenterLocation();
        World world = dropLoc.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.FLAME, dropLoc, 6, 0.25, 0.25, 0.25, 0.02);
            int clampedXp = Math.min(8, Math.max(1, xpReward));
            world.spawn(dropLoc, ExperienceOrb.class, orb -> orb.setExperience(clampedXp));
        }
        if (canSendFeedback(player.getUniqueId())) {
            player.playSound(dropLoc, Sound.BLOCK_FIRE_EXTINGUISH, 0.35f, 1.55f);
            plugin.getMessageManager().sendActionBar(player, "autosmelt.actionbar");
        }
    }

    // --- BOUNTIFUL_HARVEST: 2x Mature Crops + Free Auto-Replant + Twin Baby Animals ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockDropHarvest(BlockDropItemEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.BOUNTIFUL_HARVEST)) {
            return;
        }
        BlockState state = event.getBlockState();
        Material cropType = state.getType();
        if (!HARVEST_CROPS.contains(cropType)) {
            return;
        }
        BlockData data = state.getBlockData();
        if (!(data instanceof org.bukkit.block.data.Ageable ageable) || ageable.getAge() < ageable.getMaximumAge()) {
            return;
        }

        Block block = event.getBlock();
        Location dropLoc = block.getLocation().toCenterLocation();
        World world = block.getWorld();
        Player player = event.getPlayer();
        for (Item itemEntity : event.getItems()) {
            ItemStack extra = itemEntity.getItemStack().clone();
            if (extra.getType() != Material.AIR && extra.getAmount() > 0) {
                deliverDrop(player, dropLoc, extra);
            }
        }

        // Schedule free auto-replant at age 0 (preserves Cocoa facing direction)
        BlockData replantData = data.clone();
        ((org.bukkit.block.data.Ageable) replantData).setAge(0);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!block.getType().isAir()) {
                return;
            }
            if (canReplantCrop(block, cropType, replantData)) {
                block.setBlockData(replantData, false);
            }
        });

        world.spawnParticle(Particle.HAPPY_VILLAGER, dropLoc, 8, 0.3, 0.25, 0.3, 0.02);
        if (canSendFeedback(player.getUniqueId())) {
            player.playSound(dropLoc, Sound.ITEM_CROP_PLANT, 0.7f, 1.25f);
            plugin.getMessageManager().sendActionBar(player, "harvest.actionbar");
        }
    }

    // --- MAGNET: Pull all mined block drops directly into inventory (runs HIGHEST after Auto-Smelt / Double Drop / Harvest!) ---

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDropMagnet(BlockDropItemEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.MAGNET)) {
            return;
        }
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        Iterator<Item> it = event.getItems().iterator();
        while (it.hasNext()) {
            Item itemEntity = it.next();
            ItemStack stack = itemEntity.getItemStack();
            if (stack.getType().isAir() || stack.getAmount() <= 0) {
                continue;
            }
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
            if (overflow.isEmpty()) {
                it.remove();
            } else {
                itemEntity.setItemStack(overflow.values().iterator().next());
            }
        }
    }

    private static boolean canReplantCrop(Block block, Material cropType, BlockData replantData) {
        if (cropType == Material.NETHER_WART) {
            return block.getRelative(BlockFace.DOWN).getType() == Material.SOUL_SAND;
        }
        if (cropType == Material.COCOA && replantData instanceof Directional dir) {
            Material attached = block.getRelative(dir.getFacing()).getType();
            return attached == Material.JUNGLE_LOG
                    || attached == Material.STRIPPED_JUNGLE_LOG
                    || attached == Material.JUNGLE_WOOD
                    || attached == Material.STRIPPED_JUNGLE_WOOD;
        }
        return block.getRelative(BlockFace.DOWN).getType() == Material.FARMLAND;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityBreed(EntityBreedEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.BOUNTIFUL_HARVEST)) {
            return;
        }
        if (event.getExperience() > 0) {
            event.setExperience(event.getExperience() * 2);
        }
        LivingEntity child = event.getEntity();
        if (!(child instanceof org.bukkit.entity.Ageable)) {
            return;
        }
        double twinChance = plugin.getConfigManager().getHarvestTwinChance();
        if (twinChance <= 0.0 || ThreadLocalRandom.current().nextDouble() >= twinChance) {
            return;
        }

        Location loc = child.getLocation();
        Entity spawned = loc.getWorld().spawnEntity(loc, child.getType());
        if (spawned instanceof org.bukkit.entity.Ageable twin) {
            twin.setBaby();
            if (twin instanceof Tameable twinTame && child instanceof Tameable origTame && origTame.isTamed()) {
                twinTame.setOwner(origTame.getOwner());
            }
            if (twin instanceof Sheep twinSheep && child instanceof Sheep origSheep && origSheep.getColor() != null) {
                twinSheep.setColor(origSheep.getColor());
            }
        }
        loc.getWorld().spawnParticle(Particle.HEART, loc.clone().add(0, 0.7, 0), 8, 0.35, 0.35, 0.35, 0.02);
        if (event.getBreeder() instanceof Player breeder) {
            breeder.playSound(loc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.45f);
            plugin.getMessageManager().sendActionBar(breeder, "harvest.twin-actionbar");
        }
    }

    // --- LUCKY_FISHING: 2x Faster Bites + 25% Bonus Treasure ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerFish(PlayerFishEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.LUCKY_FISHING)) {
            return;
        }
        if (event.getState() == PlayerFishEvent.State.FISHING) {
            FishHook hook = event.getHook();
            int newMin = Math.max(20, hook.getMinWaitTime() / 2);
            int newMax = Math.max(newMin + 20, hook.getMaxWaitTime() / 2);
            hook.setMinWaitTime(newMin);
            hook.setMaxWaitTime(newMax);
            return;
        }
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) {
            return;
        }
        double chance = plugin.getConfigManager().getLuckyFishingBonusChance();
        if (chance <= 0.0 || ThreadLocalRandom.current().nextDouble() >= chance) {
            return;
        }

        Player player = event.getPlayer();
        ItemStack bonus = rollFishingTreasure();
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(bonus);
        for (ItemStack extra : overflow.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), extra);
        }
        player.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, player.getLocation().add(0, 1.0, 0), 12, 0.4, 0.4, 0.4, 0.02);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.65f, 1.45f);
        plugin.getMessageManager().sendActionBar(player, "fishing.actionbar");
    }

    // --- TREASURE_HUNTER: Bonus Treasure in Natural Structure Chests ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLootGenerate(LootGenerateEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.TREASURE_HUNTER)) {
            return;
        }
        if (!(event.getEntity() instanceof Player player) || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        String keyPath = event.getLootTable().getKey().getKey().toLowerCase(Locale.ROOT);
        if (keyPath.equals("chests/spawn_bonus_chest")
                || keyPath.startsWith("entities/")
                || keyPath.startsWith("gameplay/")
                || keyPath.startsWith("spawners/")
                || keyPath.startsWith("archaeology/")) {
            return;
        }
        boolean isStructureChest = event.getInventoryHolder() != null
                || keyPath.startsWith("chests/")
                || keyPath.contains("chest");
        if (!isStructureChest) {
            return;
        }

        int bonusRolls = ThreadLocalRandom.current().nextInt(1, 3); // 1 or 2 bonus treasure stacks
        for (int i = 0; i < bonusRolls; i++) {
            event.getLoot().add(rollStructureTreasure());
        }
        player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.85f, 1.3f);
        plugin.getMessageManager().sendActionBar(player, "treasure.actionbar");
    }

    // --- ENDLESS_FEAST: Zero Hunger Drain + 2x Furnace Smelting Speed ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.ENDLESS_FEAST)) {
            return;
        }
        if (event.getEntity() instanceof Player player && event.getFoodLevel() < player.getFoodLevel()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFurnaceStartSmelt(FurnaceStartSmeltEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.ENDLESS_FEAST)) {
            return;
        }
        int baseTime = event.getTotalCookTime();
        if (baseTime > 1) {
            event.setTotalCookTime(Math.max(1, baseTime / 2));
        }
    }

    // --- BLOOD_MOON: Stronger Hostile Mobs with 2x Mob XP + Rare Bounty Drops ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.BLOOD_MOON)) {
            return;
        }
        LivingEntity entity = event.getEntity();
        // Skip Creepers: in vanilla MC, exploding Creepers spawn a lingering AreaEffectCloud
        // carrying all their active potion effects (which would leak infinite Strength/Speed to players!)
        if (entity instanceof Boss || entity instanceof Creeper || !isEligibleHostileMob(entity)) {
            return;
        }
        entity.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, 0, true, false, false));
        entity.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, PotionEffect.INFINITE_DURATION, 0, true, false, false));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCreeperExplodeBloodMoonCleanup(EntityExplodeEvent event) {
        if (event.getEntity() instanceof Creeper creeper) {
            PotionEffect spd = creeper.getPotionEffect(PotionEffectType.SPEED);
            if (spd != null && spd.isInfinite() && !spd.hasIcon()) {
                creeper.removePotionEffect(PotionEffectType.SPEED);
            }
            PotionEffect str = creeper.getPotionEffect(PotionEffectType.STRENGTH);
            if (str != null && str.isInfinite() && !str.hasIcon()) {
                creeper.removePotionEffect(PotionEffectType.STRENGTH);
            }
        }
    }

    // --- MOB_LOOT (50% 2x Hostile Drops) & BLOOD_MOON (2x Mob XP + 25% Bounty Loot) ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityDeath(EntityDeathEvent event) {
        boolean mobLootActive = plugin.getEventManager().isEventActive(EventType.MOB_LOOT);
        boolean bloodMoonActive = plugin.getEventManager().isEventActive(EventType.BLOOD_MOON);
        if (!mobLootActive && !bloodMoonActive) {
            return;
        }
        LivingEntity entity = event.getEntity();
        if (entity instanceof Player || entity instanceof Boss || !isEligibleHostileMob(entity)) {
            return;
        }
        Player killer = entity.getKiller();
        if (killer == null) {
            return;
        }

        if (bloodMoonActive) {
            if (event.getDroppedExp() > 0) {
                event.setDroppedExp(event.getDroppedExp() * 2);
            }
            double bountyChance = plugin.getConfigManager().getBloodMoonBountyChance();
            if (bountyChance > 0.0 && ThreadLocalRandom.current().nextDouble() < bountyChance) {
                event.getDrops().add(rollBloodMoonBounty());
                entity.getWorld().spawnParticle(Particle.CRIMSON_SPORE, entity.getLocation().add(0, 0.9, 0), 14, 0.35, 0.35, 0.35, 0.02);
                if (canSendFeedback(killer.getUniqueId())) {
                    killer.playSound(entity.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.75f, 1.15f);
                    plugin.getMessageManager().sendActionBar(killer, "bloodmoon.actionbar");
                }
            }
        }

        if (mobLootActive) {
            List<ItemStack> drops = event.getDrops();
            if (drops.isEmpty()) {
                return;
            }
            double chance = plugin.getConfigManager().getMobLootDoubleChance();
            if (chance <= 0.0 || ThreadLocalRandom.current().nextDouble() >= chance) {
                return;
            }
            List<ItemStack> bonus = new ArrayList<>(drops.size());
            for (ItemStack drop : drops) {
                if (drop != null && drop.getType() != Material.AIR && drop.getAmount() > 0) {
                    bonus.add(drop.clone());
                }
            }
            if (!bonus.isEmpty()) {
                drops.addAll(bonus);
                entity.getWorld().spawnParticle(Particle.CRIT, entity.getLocation().add(0, 0.8, 0), 10, 0.35, 0.35, 0.35, 0.05);
                if (canSendFeedback(killer.getUniqueId())) {
                    killer.playSound(entity.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.35f);
                    plugin.getMessageManager().sendActionBar(killer, "mobloot.actionbar");
                }
            }
        }
    }

    // --- MAGNET: Pull non-player mob drops directly into killer's inventory (runs HIGHEST after MOB_LOOT/BLOOD_MOON) ---

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityDeathMagnet(EntityDeathEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.MAGNET)) {
            return;
        }
        LivingEntity entity = event.getEntity();
        if (entity instanceof Player) {
            return;
        }
        Player killer = entity.getKiller();
        if (killer == null || !killer.isOnline() || killer.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        List<ItemStack> drops = event.getDrops();
        if (drops.isEmpty()) {
            return;
        }
        List<ItemStack> remaining = new ArrayList<>();
        for (ItemStack drop : drops) {
            if (drop == null || drop.getType().isAir() || drop.getAmount() <= 0) {
                continue;
            }
            Map<Integer, ItemStack> overflow = killer.getInventory().addItem(drop);
            remaining.addAll(overflow.values());
        }
        drops.clear();
        drops.addAll(remaining);
    }

    // --- FLAMEWALKER: Piglin Truce + 50% Bonus Nether Mob Drops ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiglinTargetFlamewalker(EntityTargetLivingEntityEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.FLAMEWALKER)) {
            return;
        }
        if (event.getEntity() instanceof Piglin
                && event.getTarget() instanceof Player
                && event.getReason() == EntityTargetEvent.TargetReason.CLOSEST_PLAYER) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onNetherMobDeathFlamewalker(EntityDeathEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.FLAMEWALKER)) {
            return;
        }
        LivingEntity entity = event.getEntity();
        Player killer = entity.getKiller();
        if (killer == null) {
            return;
        }
        double chance = plugin.getConfigManager().getFlamewalkerBonusDropChance();
        if (chance <= 0.0 || ThreadLocalRandom.current().nextDouble() >= chance) {
            return;
        }
        ItemStack bonus = switch (entity.getType()) {
            case BLAZE -> new ItemStack(Material.BLAZE_ROD, 1);
            case GHAST -> new ItemStack(Material.GHAST_TEAR, 1);
            case MAGMA_CUBE -> new ItemStack(Material.MAGMA_CREAM, 1);
            case WITHER_SKELETON -> ThreadLocalRandom.current().nextDouble() < 0.06
                    ? new ItemStack(Material.WITHER_SKELETON_SKULL, 1)
                    : new ItemStack(Material.COAL, 2);
            default -> null;
        };
        if (bonus != null) {
            event.getDrops().add(bonus);
            entity.getWorld().spawnParticle(Particle.FLAME, entity.getLocation().add(0, 0.8, 0), 10, 0.3, 0.3, 0.3, 0.03);
            if (canSendFeedback(killer.getUniqueId())) {
                killer.playSound(entity.getLocation(), Sound.ITEM_FIRECHARGE_USE, 0.45f, 1.35f);
                plugin.getMessageManager().sendActionBar(killer, "flamewalker.actionbar");
            }
        }
    }

    // --- SPELUNKER: Anti-Creeper Block Grief + 50% Less Creeper Blast Damage ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreeperExplodeSpelunker(EntityExplodeEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.SPELUNKER)) {
            return;
        }
        if (event.getEntity() instanceof Creeper) {
            event.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreeperDamageSpelunker(EntityDamageByEntityEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.SPELUNKER)) {
            return;
        }
        if (event.getDamager() instanceof Creeper && event.getEntity() instanceof Player) {
            event.setDamage(event.getDamage() * 0.5);
        }
    }

    // --- BUILDER: Silk-Free Glass/Ice/Lanterns + 20% Free Safe Building Block Refund ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFragileBlockBreakBuilder(BlockBreakEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.BUILDER)) {
            return;
        }
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL) {
            return;
        }
        Block block = event.getBlock();
        Material type = block.getType();
        if (!isSilkFreeBuilderBlock(type)) {
            return;
        }
        ItemStack tool = player.getInventory().getItemInMainHand();
        if (tool != null && tool.containsEnchantment(Enchantment.SILK_TOUCH)) {
            return;
        }
        if (isEnemyClaimedChunk(player, block)) {
            return;
        }
        event.setDropItems(false);
        event.setExpToDrop(0);
        deliverDrop(player, block.getLocation().toCenterLocation(), new ItemStack(type, 1));
        if (type == Material.ICE) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (block.getType() == Material.WATER) {
                    block.setType(Material.AIR, false);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlaceBuilder(BlockPlaceEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.BUILDER)) {
            return;
        }
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL) {
            return;
        }
        Block block = event.getBlockPlaced();
        Material placedType = block.getType();
        if (!isSafeBuildingMaterial(placedType) || isEnemyClaimedChunk(player, block)) {
            return;
        }
        double chance = plugin.getConfigManager().getBuilderFreeBlockChance();
        if (chance <= 0.0 || ThreadLocalRandom.current().nextDouble() >= chance) {
            return;
        }
        EquipmentSlot hand = event.getHand();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            ItemStack current = hand == EquipmentSlot.OFF_HAND
                    ? player.getInventory().getItemInOffHand()
                    : player.getInventory().getItemInMainHand();
            if (current == null || current.getType().isAir()) {
                ItemStack refund = new ItemStack(placedType, 1);
                if (hand == EquipmentSlot.OFF_HAND) {
                    player.getInventory().setItemInOffHand(refund);
                } else {
                    player.getInventory().setItemInMainHand(refund);
                }
            } else if (current.getType() == placedType && current.getAmount() < current.getMaxStackSize()) {
                current.setAmount(current.getAmount() + 1);
            } else {
                player.getInventory().addItem(new ItemStack(placedType, 1));
            }
            if (canSendFeedback(player.getUniqueId())) {
                player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.35f, 1.6f);
                plugin.getMessageManager().sendActionBar(player, "builder.free-block");
            }
        });
    }

    private static boolean isSilkFreeBuilderBlock(Material mat) {
        if (mat == Material.GLASS || mat == Material.GLASS_PANE || mat == Material.TINTED_GLASS
                || mat == Material.ICE || mat == Material.PACKED_ICE || mat == Material.BLUE_ICE
                || mat == Material.SEA_LANTERN || mat == Material.GLOWSTONE || mat == Material.BOOKSHELF) {
            return true;
        }
        String name = mat.name();
        return name.endsWith("_STAINED_GLASS") || name.endsWith("_STAINED_GLASS_PANE");
    }

    private static boolean isSafeBuildingMaterial(Material mat) {
        if (mat == null || !mat.isBlock() || mat.isAir()) {
            return false;
        }
        // Explicitly never refund mineral/ore/value/container/explosive blocks
        String n = mat.name();
        if (n.contains("ORE") || n.contains("DIAMOND") || n.contains("EMERALD") || n.contains("NETHERITE")
                || n.contains("GOLD") || n.contains("IRON") || n.contains("COPPER") || n.contains("LAPIS")
                || n.contains("REDSTONE") || n.contains("COAL") || n.contains("AMETHYST") || n.contains("OBSIDIAN")
                || n.contains("DEBRIS") || n.contains("BEACON") || n.contains("SHULKER") || n.contains("CHEST")
                || n.contains("TNT") || n.contains("SPAWNER") || n.contains("ANVIL") || n.contains("ENCHANT")) {
            return false;
        }
        if (Tag.PLANKS.isTagged(mat) || Tag.LOGS.isTagged(mat) || Tag.SLABS.isTagged(mat)
                || Tag.STAIRS.isTagged(mat) || Tag.WALLS.isTagged(mat) || Tag.FENCES.isTagged(mat)
                || Tag.FENCE_GATES.isTagged(mat) || Tag.WOOL.isTagged(mat) || Tag.TERRACOTTA.isTagged(mat)) {
            return true;
        }
        if (n.endsWith("_CONCRETE") || n.endsWith("_CONCRETE_POWDER")
                || n.endsWith("_STAINED_GLASS") || n.endsWith("_STAINED_GLASS_PANE")
                || n.endsWith("_BRICKS") || n.endsWith("_TILES") || n.endsWith("_WOOD") || n.endsWith("_HYPHAE")) {
            return true;
        }
        return switch (mat) {
            case STONE, COBBLESTONE, MOSSY_COBBLESTONE, SMOOTH_STONE, BRICKS, PACKED_MUD,
                    DEEPSLATE, COBBLED_DEEPSLATE, POLISHED_DEEPSLATE,
                    GRANITE, POLISHED_GRANITE, DIORITE, POLISHED_DIORITE, ANDESITE, POLISHED_ANDESITE,
                    TUFF, POLISHED_TUFF, CALCITE, DRIPSTONE_BLOCK,
                    BLACKSTONE, POLISHED_BLACKSTONE, BASALT, POLISHED_BASALT, SMOOTH_BASALT,
                    SANDSTONE, SMOOTH_SANDSTONE, CUT_SANDSTONE, CHISELED_SANDSTONE,
                    RED_SANDSTONE, SMOOTH_RED_SANDSTONE, CUT_RED_SANDSTONE, CHISELED_RED_SANDSTONE,
                    END_STONE, PURPUR_BLOCK, PURPUR_PILLAR,
                    PRISMARINE, DARK_PRISMARINE,
                    QUARTZ_BLOCK, SMOOTH_QUARTZ, QUARTZ_PILLAR, CHISELED_QUARTZ_BLOCK,
                    GLASS, GLASS_PANE, TINTED_GLASS, SCAFFOLDING, LADDER,
                    TORCH, SOUL_TORCH, LANTERN, SOUL_LANTERN, DIRT, GRASS_BLOCK, WHITE_WOOL -> true;
            default -> false;
        };
    }

    // --- ALCHEMIST: 2x Brewing Speed + +50% Potion Duration + 35% Free Potion Drink ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onBrewingStartAlchemist(BrewingStartEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.ALCHEMIST)) {
            return;
        }
        int base = event.getRecipeBrewTime();
        if (base > 1) {
            int faster = Math.max(1, base / 2);
            event.setRecipeBrewTime(faster);
            event.setBrewingTime(faster);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPotionEffectAlchemist(EntityPotionEffectEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.ALCHEMIST)) {
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        EntityPotionEffectEvent.Cause cause = event.getCause();
        if (cause != EntityPotionEffectEvent.Cause.POTION_DRINK
                && cause != EntityPotionEffectEvent.Cause.POTION_SPLASH) {
            return;
        }
        PotionEffect incoming = event.getNewEffect();
        if (incoming == null || incoming.isInfinite() || incoming.getType().isInstant()
                || !isBeneficialPotion(incoming.getType())) {
            return;
        }
        UUID id = player.getUniqueId();
        if (!extendingPotionPlayers.add(id)) {
            return;
        }
        try {
            double mult = plugin.getConfigManager().getAlchemistDurationMultiplier();
            if (mult <= 1.0) {
                return;
            }
            int extendedTicks = Math.max(incoming.getDuration(), (int) Math.round(incoming.getDuration() * mult));
            event.setCancelled(true);
            player.addPotionEffect(new PotionEffect(
                    incoming.getType(),
                    extendedTicks,
                    incoming.getAmplifier(),
                    incoming.isAmbient(),
                    incoming.hasParticles(),
                    incoming.hasIcon()
            ));
        } finally {
            extendingPotionPlayers.remove(id);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPotionDrinkAlchemist(PlayerItemConsumeEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.ALCHEMIST)) {
            return;
        }
        if (event.getItem().getType() != Material.POTION) {
            return;
        }
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL) {
            return;
        }
        double chance = plugin.getConfigManager().getAlchemistFreeDrinkChance();
        if (chance <= 0.0 || ThreadLocalRandom.current().nextDouble() >= chance) {
            return;
        }
        ItemStack potionClone = event.getItem().clone();
        potionClone.setAmount(1);
        EquipmentSlot hand = event.getHand();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            ItemStack current = hand == EquipmentSlot.OFF_HAND
                    ? player.getInventory().getItemInOffHand()
                    : player.getInventory().getItemInMainHand();
            if (current != null && current.getType() == Material.GLASS_BOTTLE && current.getAmount() == 1) {
                if (hand == EquipmentSlot.OFF_HAND) {
                    player.getInventory().setItemInOffHand(potionClone);
                } else {
                    player.getInventory().setItemInMainHand(potionClone);
                }
            } else {
                player.getInventory().addItem(potionClone);
            }
            player.playSound(player.getLocation(), Sound.BLOCK_BREWING_STAND_BREW, 0.7f, 1.35f);
            plugin.getMessageManager().sendActionBar(player, "alchemist.free-sip");
        });
    }

    private static boolean isBeneficialPotion(PotionEffectType type) {
        return type.equals(PotionEffectType.SPEED)
                || type.equals(PotionEffectType.HASTE)
                || type.equals(PotionEffectType.STRENGTH)
                || type.equals(PotionEffectType.JUMP_BOOST)
                || type.equals(PotionEffectType.REGENERATION)
                || type.equals(PotionEffectType.RESISTANCE)
                || type.equals(PotionEffectType.FIRE_RESISTANCE)
                || type.equals(PotionEffectType.WATER_BREATHING)
                || type.equals(PotionEffectType.INVISIBILITY)
                || type.equals(PotionEffectType.NIGHT_VISION)
                || type.equals(PotionEffectType.HEALTH_BOOST)
                || type.equals(PotionEffectType.ABSORPTION)
                || type.equals(PotionEffectType.SATURATION)
                || type.equals(PotionEffectType.LUCK)
                || type.equals(PotionEffectType.SLOW_FALLING)
                || type.equals(PotionEffectType.CONDUIT_POWER)
                || type.equals(PotionEffectType.DOLPHINS_GRACE);
    }

    // --- SHARPSHOOTER: Free Arrows (Anti-Dupe) + +25% PvE Ranged Damage + Mob Glow ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityShootBowSharpshooter(EntityShootBowEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.SHARPSHOOTER)) {
            return;
        }
        if (!(event.getEntity() instanceof Player player) || player.getGameMode() != GameMode.SURVIVAL) {
            return;
        }
        ItemStack consumable = event.getConsumable();
        if (consumable == null) {
            return;
        }
        Material ammoType = consumable.getType();
        boolean refund = false;
        if (ammoType == Material.ARROW) {
            refund = true;
        } else if (ammoType == Material.TIPPED_ARROW || ammoType == Material.SPECTRAL_ARROW) {
            double saveChance = plugin.getConfigManager().getSharpshooterTippedSaveChance();
            refund = saveChance > 0.0 && ThreadLocalRandom.current().nextDouble() < saveChance;
        }
        if (!refund) {
            return;
        }
        // Prevent arrow farming off the ground
        if (event.getProjectile() instanceof AbstractArrow arrow) {
            arrow.setPickupStatus(AbstractArrow.PickupStatus.CREATIVE_ONLY);
        }
        ItemStack bow = event.getBow();
        if (bow != null && bow.getType() == Material.CROSSBOW) {
            ItemStack returned = consumable.clone();
            returned.setAmount(1);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.getInventory().addItem(returned);
                }
            });
        } else {
            event.setConsumeItem(false);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.updateInventory();
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRangedDamageSharpshooter(EntityDamageByEntityEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.SHARPSHOOTER)) {
            return;
        }
        if (!(event.getDamager() instanceof AbstractArrow arrow)
                || !(arrow.getShooter() instanceof Player)
                || !(event.getEntity() instanceof LivingEntity target)
                || target instanceof Player) {
            return;
        }
        double mult = plugin.getConfigManager().getSharpshooterPveDamageMultiplier();
        if (mult > 1.0) {
            event.setDamage(event.getDamage() * mult);
        }
        target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 100, 0, true, false, false));
    }

    // --- SOUL_MEND: Keep 100% XP Levels on Death + Mob Kills Repair Gear ---

    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerDeathSoulMend(PlayerDeathEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.SOUL_MEND)) {
            return;
        }
        event.setKeepLevel(true);
        event.setDroppedExp(0);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMobKillRepairSoulMend(EntityDeathEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.SOUL_MEND)) {
            return;
        }
        LivingEntity entity = event.getEntity();
        if (entity instanceof Player || !isEligibleHostileMob(entity)) {
            return;
        }
        Player killer = entity.getKiller();
        if (killer == null || !killer.isOnline()) {
            return;
        }
        int repair = plugin.getConfigManager().getSoulMendRepairAmount();
        boolean repairedAny = false;
        var inv = killer.getInventory();
        for (ItemStack armor : inv.getArmorContents()) {
            if (repairItemDurability(armor, repair)) {
                repairedAny = true;
            }
        }
        if (repairItemDurability(inv.getItemInMainHand(), repair)) {
            repairedAny = true;
        }
        if (repairItemDurability(inv.getItemInOffHand(), repair)) {
            repairedAny = true;
        }
        if (repairedAny && canSendFeedback(killer.getUniqueId())) {
            killer.playSound(killer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45f, 1.7f);
            plugin.getMessageManager().sendActionBar(killer, "soulmend.repaired");
        }
    }

    private static boolean repairItemDurability(ItemStack item, int amount) {
        if (item == null || item.getType().isAir() || item.getType().getMaxDurability() <= 0) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (!(meta instanceof Damageable dmg) || dmg.getDamage() <= 0) {
            return false;
        }
        dmg.setDamage(Math.max(0, dmg.getDamage() - amount));
        item.setItemMeta(meta);
        return true;
    }

    // --- Curated Bonus Loot Rollers ---

    private ItemStack rollFishingTreasure() {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int roll = rng.nextInt(100);
        if (roll < 20) return new ItemStack(Material.EMERALD, rng.nextInt(2, 6));
        if (roll < 35) return new ItemStack(Material.EXPERIENCE_BOTTLE, rng.nextInt(3, 7));
        if (roll < 48) return new ItemStack(Material.DIAMOND, rng.nextInt(1, 3));
        if (roll < 60) return new ItemStack(Material.GOLDEN_APPLE, 1);
        if (roll < 72) return new ItemStack(Material.NAUTILUS_SHELL, 1);
        if (roll < 82) return new ItemStack(Material.NAME_TAG, 1);
        if (roll < 92) return createRandomEnchantedBook(rng);
        if (roll < 98) return new ItemStack(Material.HEART_OF_THE_SEA, 1);
        return new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 1);
    }

    private ItemStack rollStructureTreasure() {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int roll = rng.nextInt(100);
        if (roll < 22) return new ItemStack(Material.EMERALD, rng.nextInt(3, 8));
        if (roll < 40) return new ItemStack(Material.DIAMOND, rng.nextInt(1, 4));
        if (roll < 55) return new ItemStack(Material.EXPERIENCE_BOTTLE, rng.nextInt(4, 10));
        if (roll < 68) return new ItemStack(Material.GOLDEN_APPLE, rng.nextInt(1, 3));
        if (roll < 78) return new ItemStack(Material.ENDER_PEARL, rng.nextInt(2, 5));
        if (roll < 88) return createRandomEnchantedBook(rng);
        if (roll < 94) return new ItemStack(Material.ECHO_SHARD, rng.nextInt(1, 3));
        if (roll < 98) return new ItemStack(Material.NETHERITE_SCRAP, 1);
        return new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 1);
    }

    private ItemStack rollBloodMoonBounty() {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int roll = rng.nextInt(100);
        if (roll < 26) return new ItemStack(Material.EMERALD, rng.nextInt(1, 4));
        if (roll < 48) return new ItemStack(Material.GOLD_INGOT, rng.nextInt(2, 5));
        if (roll < 66) return new ItemStack(Material.EXPERIENCE_BOTTLE, rng.nextInt(2, 5));
        if (roll < 80) return new ItemStack(Material.ENDER_PEARL, rng.nextInt(1, 3));
        if (roll < 90) return new ItemStack(Material.GOLDEN_APPLE, 1);
        if (roll < 96) return new ItemStack(Material.DIAMOND, 1);
        return createRandomEnchantedBook(rng);
    }

    private ItemStack createRandomEnchantedBook(ThreadLocalRandom rng) {
        ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
        if (book.getItemMeta() instanceof EnchantmentStorageMeta meta) {
            int pick = rng.nextInt(10);
            switch (pick) {
                case 0 -> meta.addStoredEnchant(Enchantment.MENDING, 1, true);
                case 1 -> meta.addStoredEnchant(Enchantment.UNBREAKING, 3, true);
                case 2 -> meta.addStoredEnchant(Enchantment.EFFICIENCY, 4, true);
                case 3 -> meta.addStoredEnchant(Enchantment.FORTUNE, 3, true);
                case 4 -> meta.addStoredEnchant(Enchantment.LOOTING, 3, true);
                case 5 -> meta.addStoredEnchant(Enchantment.SHARPNESS, 4, true);
                case 6 -> meta.addStoredEnchant(Enchantment.PROTECTION, 4, true);
                case 7 -> meta.addStoredEnchant(Enchantment.FEATHER_FALLING, 4, true);
                case 8 -> meta.addStoredEnchant(Enchantment.SILK_TOUCH, 1, true);
                default -> meta.addStoredEnchant(Enchantment.AQUA_AFFINITY, 1, true);
            }
            book.setItemMeta(meta);
        }
        return book;
    }

    private static boolean isEligibleHostileMob(LivingEntity entity) {
        return entity instanceof Monster
                || entity instanceof Slime
                || entity instanceof Ghast
                || entity instanceof Phantom
                || entity instanceof Shulker
                || entity instanceof Hoglin;
    }
}
