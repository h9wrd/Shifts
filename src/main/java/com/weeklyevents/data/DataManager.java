package com.weeklyevents.data;

import com.weeklyevents.ShiftsPlugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class DataManager {
    private final ShiftsPlugin plugin;
    private final File dataFile;
    private YamlConfiguration data;

    public DataManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "data.yml");
        load();
    }

    public synchronized void load() {
        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdirs();
        }
        if (!dataFile.exists()) {
            try {
                dataFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().severe("Failed to create data.yml: " + e.getMessage());
            }
        }
        this.data = YamlConfiguration.loadConfiguration(dataFile);
    }

    public synchronized void save() {
        try {
            data.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save data.yml: " + e.getMessage());
        }
    }

    public synchronized YamlConfiguration getRaw() {
        return data;
    }

    // --- Grace Period ---
    public synchronized boolean isGraceInitialized() {
        return data.getBoolean("grace-period.initialized", false);
    }

    public synchronized void setGraceInitialized(boolean initialized) {
        data.set("grace-period.initialized", initialized);
    }

    public synchronized boolean isGraceActive() {
        return data.getBoolean("grace-period.active", false);
    }

    public synchronized void setGraceActive(boolean active) {
        data.set("grace-period.active", active);
    }

    public synchronized long getGraceStartTime() {
        return data.getLong("grace-period.start-time", 0L);
    }

    public synchronized void setGraceStartTime(long startTime) {
        data.set("grace-period.start-time", startTime);
    }

    public synchronized int getGraceDurationHours() {
        return data.getInt("grace-period.duration-hours", 72);
    }

    public synchronized void setGraceDurationHours(int durationHours) {
        data.set("grace-period.duration-hours", durationHours);
    }

    public synchronized long getGraceRemainingMillis() {
        return data.getLong("grace-period.remaining-ms", -1L);
    }

    public synchronized void setGraceRemainingMillis(long remainingMs) {
        data.set("grace-period.remaining-ms", Math.max(0L, remainingMs));
    }

    public synchronized boolean isGraceOverworldKeepInvDisabledSynced() {
        return data.getBoolean("grace-period.overworld-keepinv-disabled-synced", false);
    }

    public synchronized void setGraceOverworldKeepInvDisabledSynced(boolean synced) {
        data.set("grace-period.overworld-keepinv-disabled-synced", synced);
    }

    public synchronized Boolean getPreviousKeepInventory(String worldName) {
        String path = "grace-period.previous-keep-inventory." + worldName;
        if (!data.contains(path)) {
            return null;
        }
        return data.getBoolean(path);
    }

    public synchronized void setPreviousKeepInventory(String worldName, boolean value) {
        data.set("grace-period.previous-keep-inventory." + worldName, value);
    }

    public synchronized void clearPreviousKeepInventory(String worldName) {
        data.set("grace-period.previous-keep-inventory." + worldName, null);
    }

    public synchronized Map<String, Boolean> getAllPreviousKeepInventory() {
        Map<String, Boolean> map = new HashMap<>();
        ConfigurationSection section = data.getConfigurationSection("grace-period.previous-keep-inventory");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                map.put(key, section.getBoolean(key));
            }
        }
        return map;
    }

    // --- Events ---
    public synchronized List<String> getActiveEventIds() {
        return new ArrayList<>(data.getStringList("events.active-ids"));
    }

    public synchronized void setActiveEventIds(List<String> ids) {
        data.set("events.active-ids", ids);
    }

    public synchronized List<String> getPreviousEventIds() {
        return new ArrayList<>(data.getStringList("events.previous-ids"));
    }

    public synchronized void setPreviousEventIds(List<String> ids) {
        data.set("events.previous-ids", ids);
    }

    public synchronized long getEventStartTime() {
        return data.getLong("events.start-time", 0L);
    }

    public synchronized void setEventStartTime(long startTime) {
        data.set("events.start-time", startTime);
    }

    public synchronized long getEventEndTime() {
        return data.getLong("events.end-time", 0L);
    }

    public synchronized void setEventEndTime(long endTime) {
        data.set("events.end-time", endTime);
    }

    public synchronized long getEventRemainingMillis() {
        return data.getLong("events.remaining-ms", -1L);
    }

    public synchronized void setEventRemainingMillis(long remainingMs) {
        data.set("events.remaining-ms", Math.max(0L, remainingMs));
    }

    public synchronized boolean isEventScheduled() {
        return data.getBoolean("events.scheduled", false);
    }

    public synchronized void setEventScheduled(boolean scheduled) {
        data.set("events.scheduled", scheduled);
    }

    public synchronized long getLastDailyTriggerKey() {
        return data.getLong("events.last-daily-trigger-key", 0L);
    }

    public synchronized void setLastDailyTriggerKey(long key) {
        data.set("events.last-daily-trigger-key", key);
    }

    // --- Lifesteal ---
    public synchronized double getLifestealModifier(UUID uuid) {
        return data.getDouble("lifesteal.health-modifiers." + uuid.toString(), 0.0);
    }

    public synchronized void setLifestealModifier(UUID uuid, double modifier) {
        data.set("lifesteal.health-modifiers." + uuid.toString(), modifier);
    }

    public synchronized Map<UUID, Double> getAllLifestealModifiers() {
        Map<UUID, Double> map = new HashMap<>();
        ConfigurationSection section = data.getConfigurationSection("lifesteal.health-modifiers");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                try {
                    map.put(UUID.fromString(key), section.getDouble(key));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return map;
    }

    // --- Double Drop Placed Ores ---
    public synchronized Set<String> getPlacedOres() {
        return new HashSet<>(data.getStringList("double-drop.placed-ores"));
    }

    public synchronized void setPlacedOres(Collection<String> ores) {
        data.set("double-drop.placed-ores", new ArrayList<>(ores));
    }

    // --- Player Languages ---
    public synchronized String getPlayerLanguage(UUID uuid) {
        return data.getString("players.languages." + uuid.toString(), null);
    }

    public synchronized void setPlayerLanguage(UUID uuid, String lang) {
        data.set("players.languages." + uuid.toString(), lang);
    }

    public synchronized String getPlayerDetectedLanguage(UUID uuid) {
        return data.getString("players.detected-languages." + uuid.toString(), null);
    }

    public synchronized void setPlayerDetectedLanguage(UUID uuid, String lang) {
        data.set("players.detected-languages." + uuid.toString(), lang);
    }

    public synchronized boolean hasReceivedStarterBook(UUID uuid) {
        return data.getBoolean("players.starter-book-given." + uuid.toString(), false);
    }

    public synchronized void setReceivedStarterBook(UUID uuid, boolean received) {
        data.set("players.starter-book-given." + uuid.toString(), received);
    }

    // --- Security Cameras ---
    public static String toGroupKey(String partyName) {
        if (partyName == null) {
            return "";
        }
        String lower = partyName.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_') {
                sb.append(c);
            } else {
                sb.append('~').append(Integer.toHexString(c)).append('~');
            }
        }
        return sb.toString();
    }

    public synchronized int getNextSecurityCameraId() {
        return Math.max(1, data.getInt("security-cameras.next-id", 1));
    }

    public synchronized void setNextSecurityCameraId(int nextId) {
        data.set("security-cameras.next-id", nextId);
    }

    public synchronized ConfigurationSection getSecurityCamerasSection() {
        return data.getConfigurationSection("security-cameras.items");
    }

    public synchronized void clearSecurityCamerasSection() {
        data.set("security-cameras.items", null);
    }

    public synchronized void saveSecurityCamera(String id, UUID ownerUuid, String ownerName, String partyName,
                                                String world, int x, int y, int z, int tier, long createdAt) {
        saveSecurityCamera(id, ownerUuid, ownerName, partyName, world, x, y, z, tier, createdAt, true, false, null);
    }

    public synchronized void saveSecurityCamera(String id, UUID ownerUuid, String ownerName, String partyName,
                                                String world, int x, int y, int z, int tier, long createdAt,
                                                boolean alertsEnabled, boolean hideEntryNotice) {
        saveSecurityCamera(id, ownerUuid, ownerName, partyName, world, x, y, z, tier, createdAt,
                alertsEnabled, hideEntryNotice, null);
    }

    public synchronized void saveSecurityCamera(String id, UUID ownerUuid, String ownerName, String partyName,
                                                String world, int x, int y, int z, int tier, long createdAt,
                                                boolean alertsEnabled, boolean hideEntryNotice, String customName) {
        String base = "security-cameras.items." + id;
        data.set(base + ".owner", ownerUuid.toString());
        data.set(base + ".owner-name", ownerName);
        data.set(base + ".party", partyName);
        data.set(base + ".world", world);
        data.set(base + ".x", x);
        data.set(base + ".y", y);
        data.set(base + ".z", z);
        data.set(base + ".tier", Math.max(1, Math.min(4, tier)));
        data.set(base + ".created-at", createdAt);
        data.set(base + ".alerts-enabled", alertsEnabled);
        data.set(base + ".hide-entry-notice", hideEntryNotice);
        data.set(base + ".name", (customName != null && !customName.isBlank()) ? customName : null);
    }

    public synchronized void setSecurityCameraLogs(String id, List<String> logs) {
        String base = "security-cameras.items." + id + ".logs";
        if (logs == null || logs.isEmpty()) {
            data.set(base, null);
        } else {
            data.set(base, new ArrayList<>(logs));
        }
    }

    public synchronized void removeSecurityCamera(String id) {
        data.set("security-cameras.items." + id, null);
    }

    // --- Group-scoped Security Camera Settings (survive party leader transfer) ---
    public synchronized String getGroupCameraWebhookUrl(String partyName) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return null;
        }
        return data.getString("security-cameras.groups." + key + ".webhook-url", null);
    }

    public synchronized void setGroupCameraWebhookUrl(String partyName, String url) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return;
        }
        String base = "security-cameras.groups." + key;
        data.set(base + ".display-name", partyName);
        data.set(base + ".webhook-url", url);
    }

    public synchronized String getGroupCameraNotifyMode(String partyName) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return "dm";
        }
        return data.getString("security-cameras.groups." + key + ".notify-mode", "both");
    }

    public synchronized void setGroupCameraNotifyMode(String partyName, String mode) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return;
        }
        String base = "security-cameras.groups." + key;
        data.set(base + ".display-name", partyName);
        data.set(base + ".notify-mode", mode);
    }

    public synchronized boolean isGroupCameraIgnoreAllies(String partyName, boolean defaultValue) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return defaultValue;
        }
        return data.getBoolean("security-cameras.groups." + key + ".ignore-allies", defaultValue);
    }

    public synchronized void setGroupCameraIgnoreAllies(String partyName, boolean ignoreAllies) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return;
        }
        String base = "security-cameras.groups." + key;
        data.set(base + ".display-name", partyName);
        data.set(base + ".ignore-allies", ignoreAllies);
    }

    public synchronized long getGroupLastActivity(String partyName) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return 0L;
        }
        return data.getLong("security-cameras.groups." + key + ".last-activity", 0L);
    }

    public synchronized void setGroupLastActivity(String partyName, long epochMs) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return;
        }
        String base = "security-cameras.groups." + key;
        data.set(base + ".display-name", partyName);
        data.set(base + ".last-activity", epochMs);
    }

    public synchronized int getGroupDecayReminderLevel(String partyName) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return 0;
        }
        return data.getInt("security-cameras.groups." + key + ".decay-reminder-level", 0);
    }

    public synchronized void setGroupDecayReminderLevel(String partyName, int level) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return;
        }
        String base = "security-cameras.groups." + key;
        data.set(base + ".display-name", partyName);
        data.set(base + ".decay-reminder-level", level);
    }

    // --- Player Last Seen (for 14d claim decay) ---
    public synchronized long getPlayerLastSeen(UUID uuid) {
        return data.getLong("security-cameras.last-seen." + uuid.toString(), 0L);
    }

    public synchronized void setPlayerLastSeen(UUID uuid, long epochMs) {
        data.set("security-cameras.last-seen." + uuid.toString(), epochMs);
    }

    // --- Newbie Protection ---
    public synchronized boolean hasNewbieRecord(UUID uuid) {
        return data.contains("newbie-protection.players." + uuid.toString());
    }

    public synchronized long getNewbieRemainingMs(UUID uuid) {
        return Math.max(0L, data.getLong("newbie-protection.players." + uuid.toString() + ".remaining-ms", 0L));
    }

    public synchronized long getNewbieTotalDurationMs(UUID uuid, long fallbackMs) {
        return Math.max(1L, data.getLong("newbie-protection.players." + uuid.toString() + ".total-duration-ms", fallbackMs));
    }

    public synchronized boolean isNewbieDisabledByPlayer(UUID uuid) {
        return data.getBoolean("newbie-protection.players." + uuid.toString() + ".disabled-by-player", false);
    }

    public synchronized void setNewbieRecord(UUID uuid, long remainingMs, long totalDurationMs, boolean disabledByPlayer) {
        String base = "newbie-protection.players." + uuid.toString();
        data.set(base + ".remaining-ms", Math.max(0L, remainingMs));
        data.set(base + ".total-duration-ms", Math.max(1L, totalDurationMs));
        data.set(base + ".disabled-by-player", disabledByPlayer);
    }

    // --- Scheduled End Dimension Unlock ---
    public synchronized boolean isEndUnlockAnnounced() {
        return data.getBoolean("end-unlock.announced", false);
    }

    public synchronized void setEndUnlockAnnounced(boolean announced) {
        data.set("end-unlock.announced", announced);
    }

    public synchronized String getEndUnlockOverride() {
        return data.getString("end-unlock.override", "none");
    }

    public synchronized void setEndUnlockOverride(String override) {
        data.set("end-unlock.override", override == null ? "none" : override);
    }

    // --- Party Tag Colors (persisted by group key so they survive leader transfers) ---
    public synchronized String getPartyTagColor(String partyName) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return null;
        }
        return data.getString("parties." + key + ".tag-color", null);
    }

    public synchronized void setPartyTagColor(String partyName, String colorSpec) {
        String key = toGroupKey(partyName);
        if (key.isEmpty()) {
            return;
        }
        String base = "parties." + key;
        if (colorSpec == null || colorSpec.isBlank()) {
            data.set(base + ".tag-color", null);
        } else {
            data.set(base + ".display-name", partyName);
            data.set(base + ".tag-color", colorSpec.trim());
        }
    }

    // --- Skill Mastery & Cosmetic Auras ---
    public synchronized String getPlayerAura(UUID uuid) {
        if (uuid == null) return null;
        return data.getString("skill-mastery.players." + uuid + ".aura", null);
    }

    public synchronized void setPlayerAura(UUID uuid, String auraId) {
        if (uuid == null) return;
        data.set("skill-mastery.players." + uuid + ".aura", (auraId == null || auraId.isBlank()) ? null : auraId.trim());
    }

    public synchronized boolean isPlayerMasteryFxEnabled(UUID uuid) {
        if (uuid == null) return true;
        return data.getBoolean("skill-mastery.players." + uuid + ".fx-enabled", true);
    }

    public synchronized void setPlayerMasteryFxEnabled(UUID uuid, boolean enabled) {
        if (uuid == null) return;
        data.set("skill-mastery.players." + uuid + ".fx-enabled", enabled);
    }

    public synchronized String getPlayerFinisher(UUID uuid) {
        if (uuid == null) return null;
        return data.getString("skill-mastery.players." + uuid + ".finisher", null);
    }

    public synchronized void setPlayerFinisher(UUID uuid, String finisherId) {
        if (uuid == null) return;
        data.set("skill-mastery.players." + uuid + ".finisher", (finisherId == null || finisherId.isBlank()) ? null : finisherId.trim());
    }

    public synchronized String getPlayerTrail(UUID uuid) {
        if (uuid == null) return null;
        return data.getString("skill-mastery.players." + uuid + ".trail", null);
    }

    public synchronized void setPlayerTrail(UUID uuid, String trailId) {
        if (uuid == null) return;
        data.set("skill-mastery.players." + uuid + ".trail", (trailId == null || trailId.isBlank()) ? null : trailId.trim());
    }
}
