package com.weeklyevents.config;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.model.EventType;
import com.weeklyevents.party.PartyStyleManager.PartyLevelTier;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class ConfigManager {
    private static final DateTimeFormatter END_UNLOCK_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter END_UNLOCK_SEC_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String DEFAULT_END_UNLOCK_AT = "2026-12-04 22:00";

    private final ShiftsPlugin plugin;

    public ConfigManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        plugin.reloadConfig();
    }

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    public ZoneId getTimezone() {
        String raw = cfg().getString("timezone", "Asia/Shanghai");
        try {
            return ZoneId.of(raw);
        } catch (Exception e) {
            plugin.getLogger().warning("Invalid timezone '" + raw + "', falling back to Asia/Shanghai.");
            return ZoneId.of("Asia/Shanghai");
        }
    }

    public String getDefaultLanguage() {
        String lang = cfg().getString("default-language", "en");
        return "zh".equalsIgnoreCase(lang) ? "zh" : "en";
    }

    public boolean isGracePeriodEnabled() {
        return cfg().getBoolean("grace-period.enabled", true);
    }

    public int getGracePeriodDurationHours() {
        return Math.max(1, cfg().getInt("grace-period.duration-hours", 72));
    }

    public boolean isGraceDisablePvp() {
        return cfg().getBoolean("grace-period.disable-pvp", true);
    }

    public boolean isGraceFireResistance() {
        return cfg().getBoolean("grace-period.fire-resistance", true);
    }

    public boolean isGraceLockDimensions() {
        return cfg().getBoolean("grace-period.lock-dimensions", true);
    }

    public boolean isGraceOverworldKeepInventory() {
        return cfg().getBoolean("grace-period.overworld-keep-inventory", true);
    }

    public boolean isEndUnlockEnabled() {
        return cfg().getBoolean("end-unlock.enabled", true);
    }

    public String getEndUnlockAtRaw() {
        return cfg().getString("end-unlock.unlock-at", DEFAULT_END_UNLOCK_AT);
    }

    public ZonedDateTime getEndUnlockZonedDateTime() {
        ZoneId zone = getTimezone();
        String raw = getEndUnlockAtRaw();
        if (raw != null && !raw.isBlank()) {
            String trimmed = raw.trim();
            try {
                if (trimmed.length() == 16) {
                    return LocalDateTime.parse(trimmed, END_UNLOCK_FMT).atZone(zone);
                }
                if (trimmed.length() == 19 && trimmed.contains(" ")) {
                    return LocalDateTime.parse(trimmed, END_UNLOCK_SEC_FMT).atZone(zone);
                }
                return LocalDateTime.parse(trimmed).atZone(zone);
            } catch (DateTimeParseException e) {
                plugin.getLogger().warning("Invalid end-unlock.unlock-at '" + raw
                        + "' (expected yyyy-MM-dd HH:mm), falling back to " + DEFAULT_END_UNLOCK_AT + ".");
            }
        }
        return LocalDateTime.parse(DEFAULT_END_UNLOCK_AT, END_UNLOCK_FMT).atZone(zone);
    }

    public long getEndUnlockEpochMillis() {
        return getEndUnlockZonedDateTime().toInstant().toEpochMilli();
    }

    public boolean isPhoneVoiceRemindersEnabled() {
        return cfg().getBoolean("phone.voice-reminders.enabled", true);
    }

    public long getPhoneVoiceReminderCooldownMs() {
        return Math.max(10L, cfg().getLong("phone.voice-reminders.cooldown-seconds", 60L)) * 1000L;
    }

    public long getPhoneVoiceSilentMicThresholdMs() {
        return Math.max(5L, cfg().getLong("phone.voice-reminders.silent-mic-seconds", 20L)) * 1000L;
    }

    public double getPhoneVoiceProximityRange() {
        return Math.max(4.0, cfg().getDouble("phone.voice-reminders.proximity-range", 36.0));
    }

    public int getEventDurationHours() {
        return Math.max(1, cfg().getInt("events.duration-hours", 24));
    }

    public double getDualEventChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.dual-event-chance", 0.70)));
    }

    public double getTripleEventChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.triple-event-chance", 0.30)));
    }

    public int getCheckIntervalSeconds() {
        return Math.max(5, cfg().getInt("events.check-interval-seconds", 30));
    }

    public boolean isEventEnabled(EventType type) {
        return switch (type) {
            case LIFESTEAL -> cfg().getBoolean("events.lifesteal.enabled", true);
            case VILLAGER -> cfg().getBoolean("events.villager.enabled", true);
            case DOUBLE_DROP -> cfg().getBoolean("events.double-drop.enabled", true);
            case RUSH -> cfg().getBoolean("events.rush.enabled", true);
            case DOUBLE_XP -> cfg().getBoolean("events.double-xp.enabled", true);
            case FEATHER_LEAP -> cfg().getBoolean("events.feather-leap.enabled", true);
            case MOB_LOOT -> cfg().getBoolean("events.mob-loot.enabled", true);
            case AUTO_SMELT -> cfg().getBoolean("events.auto-smelt.enabled", true);
            case LUCKY_FISHING -> cfg().getBoolean("events.lucky-fishing.enabled", true);
            case BOUNTIFUL_HARVEST -> cfg().getBoolean("events.bountiful-harvest.enabled", true);
            case HERO_DEALS -> cfg().getBoolean("events.hero-deals.enabled", true);
            case OCEAN_BLESSING -> cfg().getBoolean("events.ocean-blessing.enabled", true);
            case TREASURE_HUNTER -> cfg().getBoolean("events.treasure-hunter.enabled", true);
            case ENDLESS_FEAST -> cfg().getBoolean("events.endless-feast.enabled", true);
            case BLOOD_MOON -> cfg().getBoolean("events.blood-moon.enabled", true);
            case TIMBER -> cfg().getBoolean("events.timber.enabled", true);
            case VEIN_MINER -> cfg().getBoolean("events.vein-miner.enabled", true);
            case MASTER_FORGE -> cfg().getBoolean("events.master-forge.enabled", true);
            case SPAWNER_HEIST -> cfg().getBoolean("events.spawner-heist.enabled", true);
            case SKY_GLIDER -> cfg().getBoolean("events.sky-glider.enabled", true);
            case MAGNET -> cfg().getBoolean("events.magnet.enabled", true);
            case MCMMO_SURGE -> cfg().getBoolean("events.mcmmo-surge.enabled", true);
            case FLAMEWALKER -> cfg().getBoolean("events.flamewalker.enabled", true);
            case SPELUNKER -> cfg().getBoolean("events.spelunker.enabled", true);
            case BUILDER -> cfg().getBoolean("events.builder.enabled", true);
            case ALCHEMIST -> cfg().getBoolean("events.alchemist.enabled", true);
            case SHARPSHOOTER -> cfg().getBoolean("events.sharpshooter.enabled", true);
            case SOUL_MEND -> cfg().getBoolean("events.soul-mend.enabled", true);
        };
    }

    public double getLifestealHealthDelta() {
        return cfg().getDouble("events.lifesteal.health-delta", 2.0);
    }

    public double getLifestealMaxHealthCap() {
        return cfg().getDouble("events.lifesteal.max-health-cap", 40.0);
    }

    public double getLifestealMinHealthFloor() {
        return cfg().getDouble("events.lifesteal.min-health-floor", 14.0);
    }

    public double getDoubleDropChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.double-drop.chance", 0.30)));
    }

    public boolean isDoubleDropIncludeAncientDebris() {
        return cfg().getBoolean("events.double-drop.include-ancient-debris", true);
    }

    public int getRushSpeedAmplifier() {
        return Math.max(0, Math.min(5, cfg().getInt("events.rush.speed-amplifier", 0)));
    }

    public int getRushHasteAmplifier() {
        return Math.max(0, Math.min(5, cfg().getInt("events.rush.haste-amplifier", 0)));
    }

    public double getDoubleXpMultiplier() {
        return Math.max(1.0, Math.min(10.0, cfg().getDouble("events.double-xp.multiplier", 2.0)));
    }

    public int getFeatherLeapJumpAmplifier() {
        return Math.max(0, Math.min(5, cfg().getInt("events.feather-leap.jump-amplifier", 1)));
    }

    public boolean isFeatherLeapNoFallDamage() {
        return cfg().getBoolean("events.feather-leap.no-fall-damage", true);
    }

    public double getMobLootDoubleChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.mob-loot.double-chance", 0.50)));
    }

    public boolean isAutoSmeltIncludeAncientDebris() {
        return cfg().getBoolean("events.auto-smelt.include-ancient-debris", true);
    }

    public double getLuckyFishingBonusChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.lucky-fishing.bonus-treasure-chance", 0.25)));
    }

    public double getHarvestTwinChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.bountiful-harvest.twin-baby-chance", 0.50)));
    }

    public int getHeroDealsAmplifier() {
        return Math.max(0, Math.min(5, cfg().getInt("events.hero-deals.hero-amplifier", 2)));
    }

    public int getTreasureHunterLuckAmplifier() {
        return Math.max(0, Math.min(5, cfg().getInt("events.treasure-hunter.luck-amplifier", 1)));
    }

    public double getTreasureHunterTokenMultiplier() {
        return Math.max(1.0, Math.min(10.0, cfg().getDouble("events.treasure-hunter.token-drop-multiplier", 2.0)));
    }

    public double getBloodMoonBountyChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.blood-moon.bounty-chance", 0.25)));
    }

    public int getTimberMaxLogs() {
        return Math.max(8, Math.min(128, cfg().getInt("events.timber.max-logs", 64)));
    }

    public int getVeinMinerMaxBlocks() {
        return Math.max(4, Math.min(64, cfg().getInt("events.vein-miner.max-blocks", 24)));
    }

    public double getMasterForgeAnvilDiscount() {
        return Math.min(0.9, Math.max(0.1, cfg().getDouble("events.master-forge.anvil-cost-multiplier", 0.50)));
    }

    public int getMasterForgeMaxAnvilCost() {
        return Math.max(10, Math.min(39, cfg().getInt("events.master-forge.max-anvil-cost", 35)));
    }

    public double getSkyGliderFreeRocketChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.sky-glider.free-rocket-chance", 0.50)));
    }

    public double getMagnetDurabilitySaveChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.magnet.durability-save-chance", 0.50)));
    }

    public double getMcMmoSurgeMultiplier() {
        return Math.max(1.0, Math.min(10.0, cfg().getDouble("events.mcmmo-surge.multiplier", 2.0)));
    }

    public double getFlamewalkerBonusDropChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.flamewalker.bonus-drop-chance", 0.50)));
    }

    public int getSpelunkerUndergroundY() {
        return cfg().getInt("events.spelunker.underground-y", 50);
    }

    public double getBuilderFreeBlockChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.builder.free-block-chance", 0.20)));
    }

    public double getAlchemistDurationMultiplier() {
        return Math.max(1.0, Math.min(5.0, cfg().getDouble("events.alchemist.duration-multiplier", 1.50)));
    }

    public double getAlchemistFreeDrinkChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.alchemist.free-drink-chance", 0.35)));
    }

    public double getSharpshooterPveDamageMultiplier() {
        return Math.max(1.0, Math.min(5.0, cfg().getDouble("events.sharpshooter.pve-damage-multiplier", 1.25)));
    }

    public double getSharpshooterTippedSaveChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("events.sharpshooter.tipped-save-chance", 0.50)));
    }

    public int getSoulMendRepairAmount() {
        return Math.max(1, Math.min(50, cfg().getInt("events.soul-mend.repair-amount", 3)));
    }

    public boolean isDisableMacePvp() {
        return cfg().getBoolean("combat.disable-mace-pvp", true);
    }

    public boolean isDisableCpvp() {
        return cfg().getBoolean("combat.disable-cpvp", true);
    }

    public boolean isDisableAnchorPvp() {
        return cfg().getBoolean("combat.disable-anchor-pvp", true);
    }

    public long getMaceNoticeCooldownMs() {
        return Math.max(0L, cfg().getLong("combat.mace-notice-cooldown-ms", 1500L));
    }

    public boolean isChatPartyPrefixEnabled() {
        return cfg().getBoolean("chat.party-prefix-enabled", true);
    }

    public boolean isTablistPartyTagEnabled() {
        return cfg().getBoolean("chat.tablist-party-tag-enabled", true);
    }

    public boolean isPartyBenefitsEnabled() {
        return cfg().getBoolean("party-benefits.enabled", true);
    }

    public int getPartyCustomHexUnlockLevel() {
        return Math.max(1, cfg().getInt("party-benefits.custom-hex-unlock-level", 20));
    }

    public List<PartyLevelTier> getPartyBenefitTiers() {
        ConfigurationSection sec = cfg().getConfigurationSection("party-benefits.levels");
        List<PartyLevelTier> tiers = new ArrayList<>();
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                try {
                    int lvl = Integer.parseInt(key.trim());
                    ConfigurationSection entry = sec.getConfigurationSection(key);
                    if (entry == null || lvl < 1) {
                        continue;
                    }
                    int perPlayer = Math.max(1, entry.getInt("max-per-player", getSecurityCameraMaxPerPlayer()));
                    int perGroup = Math.max(perPlayer, entry.getInt("max-per-group", getSecurityCameraMaxPerGroup()));
                    tiers.add(new PartyLevelTier(lvl, perPlayer, perGroup));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (tiers.isEmpty()) {
            tiers.add(new PartyLevelTier(1, 5, 30));
            tiers.add(new PartyLevelTier(5, 6, 45));
            tiers.add(new PartyLevelTier(8, 6, 55));
            tiers.add(new PartyLevelTier(10, 7, 70));
            tiers.add(new PartyLevelTier(15, 8, 90));
            tiers.add(new PartyLevelTier(20, 9, 120));
            tiers.add(new PartyLevelTier(30, 10, 160));
            tiers.add(new PartyLevelTier(40, 12, 200));
            tiers.add(new PartyLevelTier(50, 14, 235));
            tiers.add(new PartyLevelTier(65, 16, 265));
            tiers.add(new PartyLevelTier(80, 20, 300));
        } else {
            tiers.sort(Comparator.comparingInt(PartyLevelTier::level));
        }
        return List.copyOf(tiers);
    }

    public boolean isDiscordEnabled() {
        return cfg().getBoolean("discord.enabled", true);
    }

    public String getDiscordWebhookUrl() {
        return cfg().getString("discord.webhook-url", "");
    }

    public boolean isBanWebhookEnabled() {
        return cfg().getBoolean("discord.ban-webhook-enabled", true);
    }

    public String getBanWebhookUrl() {
        return cfg().getString("discord.ban-webhook-url", "");
    }

    public boolean isAdminAlertWebhookEnabled() {
        return cfg().getBoolean("discord.admin-alert-webhook-enabled", true);
    }

    public String getAdminAlertWebhookUrl() {
        return cfg().getString("discord.admin-alert-webhook-url", "");
    }

    public String getAdminAlertPingRoleId() {
        return cfg().getString("discord.admin-alert-ping-role-id", "");
    }

    public boolean isDiscordAgeGateEnabled() {
        return cfg().getBoolean("discord.age-gate.enabled", true);
    }

    public int getDiscordAgeGateMinDays() {
        return Math.max(1, cfg().getInt("discord.age-gate.min-account-age-days", 30));
    }

    public boolean isDiscordAgeGateWhitelistedBypass() {
        return cfg().getBoolean("discord.age-gate.whitelisted-bypass", true);
    }

    public boolean isDiscordAgeGateAlertWebhook() {
        return cfg().getBoolean("discord.age-gate.alert-admin-webhook", true);
    }

    public List<String> getDiscordAgeGateBypassPlayers() {
        List<String> raw = cfg().getStringList("discord.age-gate.bypass-players");
        List<String> cleaned = new ArrayList<>();
        for (String s : raw) {
            if (s != null && !s.isBlank()) {
                cleaned.add(s.trim());
            }
        }
        return cleaned;
    }

    public boolean addDiscordAgeGateBypass(String entry) {
        if (entry == null || entry.isBlank()) {
            return false;
        }
        String trimmed = entry.trim();
        List<String> list = new ArrayList<>(getDiscordAgeGateBypassPlayers());
        for (String existing : list) {
            if (existing.equalsIgnoreCase(trimmed)) {
                return false;
            }
        }
        list.add(trimmed);
        cfg().set("discord.age-gate.bypass-players", list);
        plugin.saveConfig();
        return true;
    }

    public boolean removeDiscordAgeGateBypass(String entry) {
        if (entry == null || entry.isBlank()) {
            return false;
        }
        String trimmed = entry.trim();
        List<String> list = new ArrayList<>(getDiscordAgeGateBypassPlayers());
        boolean removed = list.removeIf(existing -> existing.equalsIgnoreCase(trimmed));
        if (removed) {
            cfg().set("discord.age-gate.bypass-players", list);
            plugin.saveConfig();
        }
        return removed;
    }

    public boolean isSecurityCameraEnabled() {
        return cfg().getBoolean("security-camera.enabled", true);
    }

    public int getSecurityCameraMaxPerPlayer() {
        return Math.max(1, cfg().getInt("security-camera.max-per-player", 5));
    }

    public int getSecurityCameraMaxPerGroup() {
        return Math.max(1, cfg().getInt("security-camera.max-per-group", 30));
    }

    public int getSecurityCameraMinGroupChunkBuffer() {
        return Math.max(0, cfg().getInt("security-camera.min-group-chunk-buffer", 3));
    }

    public boolean isSecurityCameraRequireAdjacentChunk() {
        return cfg().getBoolean("security-camera.require-adjacent-chunk", true);
    }

    public double getSecurityCameraExplosionHitDamage() {
        return Math.max(0.1, cfg().getDouble("security-camera.explosion.hit-damage", 1.5));
    }

    public int getSecurityCameraExplosionMaxBlocks() {
        return Math.max(0, cfg().getInt("security-camera.explosion.max-blocks", 6));
    }

    public double getSecurityCameraExplosionMaxRadius() {
        return Math.max(0.0, cfg().getDouble("security-camera.explosion.max-radius", 2.5));
    }

    public long getSecurityCameraExplosionBlockCooldownMs() {
        return Math.max(0L, Math.round(cfg().getDouble("security-camera.explosion.block-cooldown-seconds", 2.5) * 1000.0));
    }

    public boolean isSecurityCameraFireBlockCompletely() {
        return cfg().getBoolean("security-camera.fire.block-completely", false);
    }

    public double getSecurityCameraFireHitDamage() {
        return Math.max(0.1, cfg().getDouble("security-camera.fire.hit-damage", 1.0));
    }

    public long getSecurityCameraFireBurnCooldownMs() {
        return Math.max(0L, Math.round(cfg().getDouble("security-camera.fire.burn-cooldown-seconds", 5.0) * 1000.0));
    }

    public double getSecurityCameraFireSpreadChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("security-camera.fire.spread-chance", 0.20)));
    }

    public boolean isSecurityCameraBlockOutsiderLava() {
        return cfg().getBoolean("security-camera.liquids.block-outsider-lava", true);
    }

    public boolean isSecurityCameraBlockCrossBorderFlow() {
        return cfg().getBoolean("security-camera.liquids.block-cross-border-flow", true);
    }

    public boolean isSecurityCameraBlockOutsiderLavacast() {
        return cfg().getBoolean("security-camera.liquids.block-outsider-lavacast", true);
    }

    public int getSecurityCameraSoftHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.soft-hits", 4));
    }

    public int getSecurityCameraMasonryHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.masonry-hits", 8));
    }

    public int getSecurityCameraHeavyHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.heavy-hits", 12));
    }

    public int getSecurityCameraContainerHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.container-hits", 14));
    }

    public int getSecurityCameraGateHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.gate-hits", 16));
    }

    public int getSecurityCameraBunkerHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.bunker-hits", 4));
    }

    public int getSecurityCameraDoorHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.door-hits", 28));
    }

    public int getSecurityCameraMetalDoorHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.metal-door-hits", 32));
    }

    public int getSecurityCameraMaxBlockHits() {
        return Math.max(1, cfg().getInt("security-camera.durability.max-block-hits", 80));
    }

    public long getSecurityCameraRegenDelayMs() {
        return Math.max(0L, cfg().getLong("security-camera.durability.regen.delay-seconds", 90L)) * 1000L;
    }

    public double getSecurityCameraRegenHitsPerMinute() {
        return Math.max(0.0, cfg().getDouble("security-camera.durability.regen.hits-per-minute", 3.0));
    }

    public long getSecurityCameraCameraRegenDelayMs() {
        return Math.max(0L, cfg().getLong("security-camera.durability.regen.camera-delay-seconds", 90L)) * 1000L;
    }

    public double getSecurityCameraCameraRegenHpPerMinute() {
        return Math.max(0.0, cfg().getDouble("security-camera.durability.regen.camera-hp-per-minute", 2.0));
    }

    public boolean isSecurityCameraLockContainers() {
        return cfg().getBoolean("security-camera.locks.lock-containers", true);
    }

    public boolean isSecurityCameraLockDoors() {
        return cfg().getBoolean("security-camera.locks.lock-doors", true);
    }

    public boolean isSecurityCameraLockSwitches() {
        return cfg().getBoolean("security-camera.locks.lock-switches", true);
    }

    public boolean isSecurityCameraBlockHopperSiphon() {
        return cfg().getBoolean("security-camera.locks.block-hopper-siphon", true);
    }

    public boolean isSecurityCameraProtectDoorSupportBlock() {
        return cfg().getBoolean("security-camera.locks.protect-door-support-block", true);
    }

    public boolean isSecurityCameraAntiDoorSpam() {
        return cfg().getBoolean("security-camera.locks.anti-door-spam", true);
    }

    public int getSecurityCameraMaxConnectedDoors() {
        return Math.max(0, cfg().getInt("security-camera.locks.max-connected-doors", 2));
    }

    public boolean isSecurityCameraDefensesEnabled() {
        return cfg().getBoolean("security-camera.defenses.enabled", true);
    }

    public long getSecurityCameraDefenseCooldownMs() {
        return Math.max(10L, cfg().getLong("security-camera.defenses.per-chunk-cooldown-seconds", 600L)) * 1000L;
    }

    public int getSecurityCameraDefenseLv2GlowingSeconds() {
        return Math.max(0, cfg().getInt("security-camera.defenses.level-2.glowing-seconds", 12));
    }

    public int getSecurityCameraDefenseLv3BlindnessSeconds() {
        return Math.max(0, cfg().getInt("security-camera.defenses.level-3.blindness-seconds", 5));
    }

    public int getSecurityCameraDefenseLv3MiningFatigueSeconds() {
        return Math.max(0, cfg().getInt("security-camera.defenses.level-3.mining-fatigue-seconds", 12));
    }

    public int getSecurityCameraDefenseLv3MiningFatigueAmplifier() {
        return Math.max(0, Math.min(4, cfg().getInt("security-camera.defenses.level-3.mining-fatigue-amplifier", 0)));
    }

    public int getSecurityCameraDefenseLv3GlowingSeconds() {
        return Math.max(0, cfg().getInt("security-camera.defenses.level-3.glowing-seconds", 15));
    }

    public int getSecurityCameraDefenseLv4BlindnessSeconds() {
        return Math.max(0, cfg().getInt("security-camera.defenses.level-4.blindness-seconds", 7));
    }

    public int getSecurityCameraDefenseLv4MiningFatigueSeconds() {
        return Math.max(0, cfg().getInt("security-camera.defenses.level-4.mining-fatigue-seconds", 15));
    }

    public int getSecurityCameraDefenseLv4MiningFatigueAmplifier() {
        return Math.max(0, Math.min(4, cfg().getInt("security-camera.defenses.level-4.mining-fatigue-amplifier", 1)));
    }

    public int getSecurityCameraDefenseLv4SlownessSeconds() {
        return Math.max(0, cfg().getInt("security-camera.defenses.level-4.slowness-seconds", 6));
    }

    public int getSecurityCameraDefenseLv4SlownessAmplifier() {
        return Math.max(0, Math.min(4, cfg().getInt("security-camera.defenses.level-4.slowness-amplifier", 0)));
    }

    public int getSecurityCameraDefenseLv4GlowingSeconds() {
        return Math.max(0, cfg().getInt("security-camera.defenses.level-4.glowing-seconds", 20));
    }

    public boolean isSecurityCameraDefenseLv4AlarmSiren() {
        return cfg().getBoolean("security-camera.defenses.level-4.alarm-siren", true);
    }

    public double getSecurityCameraDefenseLv4AlarmSirenRadius() {
        return Math.max(4.0, Math.min(64.0, cfg().getDouble("security-camera.defenses.level-4.alarm-siren-radius", 20.0)));
    }

    public long getSecurityCameraDefenseLv4AlarmSirenCooldownMs() {
        return Math.max(3L, cfg().getLong("security-camera.defenses.level-4.alarm-siren-cooldown-seconds", 15L)) * 1000L;
    }

    public double getSecurityCameraTierMultiplier(int tier) {
        int clamped = Math.max(1, Math.min(4, tier));
        double fallback = switch (clamped) {
            case 2 -> 1.5;
            case 3 -> 2.0;
            case 4 -> 2.5;
            default -> 1.0;
        };
        return Math.max(1.0, cfg().getDouble("security-camera.tiers.level-" + clamped + ".multiplier", fallback));
    }

    public int getSecurityCameraTierHp(int tier) {
        int clamped = Math.max(1, Math.min(4, tier));
        int fallback = switch (clamped) {
            case 2 -> 8;
            case 3 -> 12;
            case 4 -> 16;
            default -> 5;
        };
        return Math.max(1, cfg().getInt("security-camera.tiers.level-" + clamped + ".camera-hp", fallback));
    }

    public Material getSecurityCameraTierCostMaterial(int targetTier) {
        int clamped = Math.max(2, Math.min(4, targetTier));
        Material fallback = switch (clamped) {
            case 2 -> Material.IRON_BLOCK;
            case 3 -> Material.DIAMOND_BLOCK;
            default -> Material.NETHERITE_INGOT;
        };
        String raw = cfg().getString("security-camera.tiers.level-" + clamped + ".cost-material", fallback.name());
        Material parsed = raw != null ? Material.matchMaterial(raw) : null;
        return parsed != null ? parsed : fallback;
    }

    public int getSecurityCameraTierCostAmount(int targetTier) {
        int clamped = Math.max(2, Math.min(4, targetTier));
        int fallback = switch (clamped) {
            case 2 -> 4;
            case 3 -> 2;
            default -> 1;
        };
        return Math.max(1, cfg().getInt("security-camera.tiers.level-" + clamped + ".cost-amount", fallback));
    }

    public Material getSecurityCameraTierExtraCostMaterial(int targetTier) {
        int clamped = Math.max(2, Math.min(4, targetTier));
        Material fallback = switch (clamped) {
            case 2 -> Material.GLOW_INK_SAC;
            case 3 -> Material.SCULK_SENSOR;
            default -> Material.ECHO_SHARD;
        };
        String path = "security-camera.tiers.level-" + clamped + ".extra-cost-material";
        if (!cfg().contains(path)) {
            return fallback;
        }
        String raw = cfg().getString(path, "");
        if (raw == null || raw.isBlank() || raw.equalsIgnoreCase("NONE") || raw.equalsIgnoreCase("AIR")) {
            return null;
        }
        Material parsed = Material.matchMaterial(raw.trim());
        return parsed != null && !parsed.isAir() ? parsed : null;
    }

    public int getSecurityCameraTierExtraCostAmount(int targetTier) {
        int clamped = Math.max(2, Math.min(4, targetTier));
        if (getSecurityCameraTierExtraCostMaterial(clamped) == null) {
            return 0;
        }
        int fallback = switch (clamped) {
            case 2 -> 4;
            case 3 -> 2;
            default -> 1;
        };
        return Math.max(0, cfg().getInt("security-camera.tiers.level-" + clamped + ".extra-cost-amount", fallback));
    }

    public boolean isSecurityCameraIgnoreMcmmoAllies() {
        return cfg().getBoolean("security-camera.ignore-mcmmo-allies", true);
    }

    public long getSecurityCameraEntryCooldownMs() {
        return Math.max(5L, cfg().getLong("security-camera.entry-cooldown-seconds", 120L)) * 1000L;
    }

    public long getSecurityCameraActionCooldownMs() {
        return Math.max(5L, cfg().getLong("security-camera.action-cooldown-seconds", 25L)) * 1000L;
    }

    public boolean isSecurityCameraNotifyEntry() {
        return cfg().getBoolean("security-camera.notify-entry", true);
    }

    public boolean isSecurityCameraNotifyBreak() {
        return cfg().getBoolean("security-camera.notify-break", true);
    }

    public boolean isSecurityCameraNotifyPlace() {
        return cfg().getBoolean("security-camera.notify-place", true);
    }

    public boolean isSecurityCameraNotifyContainer() {
        return cfg().getBoolean("security-camera.notify-container", true);
    }

    public boolean isSecurityCameraDecayEnabled() {
        return cfg().getBoolean("security-camera.decay.enabled", true);
    }

    public long getSecurityCameraDecayInactiveMs() {
        return Math.max(1L, cfg().getLong("security-camera.decay.inactive-days", 14L)) * 86_400_000L;
    }

    public long getSecurityCameraDecayFirstReminderMs() {
        return Math.max(1L, cfg().getLong("security-camera.decay.first-reminder-days", 10L)) * 86_400_000L;
    }

    public long getSecurityCameraDecaySecondReminderMs() {
        return Math.max(1L, cfg().getLong("security-camera.decay.second-reminder-days", 13L)) * 86_400_000L;
    }

    public boolean isNewbieProtectionEnabled() {
        return cfg().getBoolean("newbie-protection.enabled", true);
    }

    public int getNewbieProtectionDurationMinutes() {
        return Math.max(1, cfg().getInt("newbie-protection.duration-minutes", 30));
    }

    public long getNewbieProtectionDurationMs() {
        return getNewbieProtectionDurationMinutes() * 60_000L;
    }

    public boolean isNewbieProtectionDisablePvp() {
        return cfg().getBoolean("newbie-protection.disable-pvp", true);
    }

    public boolean isDeathTokenChestDropEnabled() {
        return cfg().getBoolean("death-token.chest-drop-enabled", true);
    }

    public double getDeathTokenChestDropChance() {
        return Math.min(1.0, Math.max(0.0, cfg().getDouble("death-token.chest-drop-chance", 0.0067)));
    }

    public boolean isDisableLocatorBar() {
        return cfg().getBoolean("world.disable-locator-bar", true);
    }

    public boolean isSkillMasteryEnabled() {
        return cfg().getBoolean("skill-mastery.enabled", true);
    }

    public String getServerName() {
        String raw = cfg().getString("links.server-name", "Shifts");
        return (raw == null || raw.isBlank()) ? "Shifts" : raw.trim();
    }

    public String getMapUrl() {
        String raw = cfg().getString("links.map-url", "https://map.example.com");
        return (raw == null || raw.isBlank()) ? "https://map.example.com" : raw.trim();
    }

    public String getDiscordInviteUrl() {
        String raw = cfg().getString("links.discord-url", "https://discord.example.com");
        return (raw == null || raw.isBlank()) ? "https://discord.example.com" : raw.trim();
    }

    public String getMapDisplayHost() {
        return stripUrlScheme(getMapUrl());
    }

    public String getDiscordDisplayHost() {
        return stripUrlScheme(getDiscordInviteUrl());
    }

    private static String stripUrlScheme(String url) {
        if (url == null) {
            return "";
        }
        String stripped = url.trim().replaceFirst("^https?://", "");
        while (stripped.endsWith("/")) {
            stripped = stripped.substring(0, stripped.length() - 1);
        }
        return stripped;
    }
}
