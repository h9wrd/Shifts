package com.weeklyevents.i18n;

import com.weeklyevents.ShiftsPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class MessageManager {
    private static final int CURRENT_MESSAGE_VERSION = 49;
    private static final long DEFAULT_PERSISTENT_ACTIONBAR_PAUSE_MS = 2800L;
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final ShiftsPlugin plugin;
    private final Map<UUID, Long> persistentActionBarMuteUntil = new ConcurrentHashMap<>();
    private YamlConfiguration enMessages;
    private YamlConfiguration zhMessages;

    public MessageManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        saveDefaultResourceIfMissing("messages_en.yml");
        saveDefaultResourceIfMissing("messages_zh.yml");
        this.enMessages = loadMerged("messages_en.yml");
        this.zhMessages = loadMerged("messages_zh.yml");
    }

    private void saveDefaultResourceIfMissing(String name) {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) {
            plugin.saveResource(name, false);
            return;
        }
        YamlConfiguration existing = YamlConfiguration.loadConfiguration(file);
        if (existing.getInt("message-version", 1) < CURRENT_MESSAGE_VERSION) {
            File backup = new File(plugin.getDataFolder(), name + ".v1.bak");
            try {
                Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to backup " + name + ": " + e.getMessage());
            }
            plugin.saveResource(name, true);
            plugin.getLogger().info("Updated " + name + " to message-version " + CURRENT_MESSAGE_VERSION
                    + " (backup saved as " + backup.getName() + ").");
        }
    }

    private YamlConfiguration loadMerged(String name) {
        File file = new File(plugin.getDataFolder(), name);
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        try (InputStream stream = plugin.getResource(name)) {
            if (stream != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                config.setDefaults(defaults);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to load default resource " + name + ": " + e.getMessage());
        }
        return config;
    }

    public String resolveLanguage(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            return plugin.getConfigManager().getDefaultLanguage();
        }
        return resolveLanguage(player);
    }

    public String resolveLanguage(Player player) {
        if (player == null) {
            return plugin.getConfigManager().getDefaultLanguage();
        }
        String override = plugin.getDataManager().getPlayerLanguage(player.getUniqueId());
        if ("zh".equalsIgnoreCase(override) || "en".equalsIgnoreCase(override)) {
            return override.toLowerCase(Locale.ROOT);
        }
        return detectClientLanguage(player);
    }

    /**
     * Resolves a player's preferred language by UUID (works for offline players too).
     * Order: live online player -> saved /e lang override -> last detected client locale -> "en".
     */
    public String resolveLanguageForUuid(UUID uuid) {
        String known = getKnownLanguageForUuid(uuid);
        return known != null ? known : "en";
    }

    /**
     * Returns "en" or "zh" if known for this UUID (online, /e lang override, or cached client locale),
     * or null if no preference has been recorded yet.
     */
    public String getKnownLanguageForUuid(UUID uuid) {
        if (uuid == null) {
            return null;
        }
        Player online = Bukkit.getPlayer(uuid);
        if (online != null && online.isOnline()) {
            return resolveLanguage(online);
        }
        String override = plugin.getDataManager().getPlayerLanguage(uuid);
        if ("zh".equalsIgnoreCase(override) || "en".equalsIgnoreCase(override)) {
            return override.toLowerCase(Locale.ROOT);
        }
        String detected = plugin.getDataManager().getPlayerDetectedLanguage(uuid);
        if ("zh".equalsIgnoreCase(detected) || "en".equalsIgnoreCase(detected)) {
            return detected.toLowerCase(Locale.ROOT);
        }
        return null;
    }

    public String detectClientLanguage(Player player) {
        if (player == null) {
            return plugin.getConfigManager().getDefaultLanguage();
        }
        Locale locale = player.locale();
        if (locale != null) {
            String langCode = locale.getLanguage().toLowerCase(Locale.ROOT);
            String tag = locale.toString().toLowerCase(Locale.ROOT);
            if (langCode.equals("zh") || langCode.equals("lzh")
                    || tag.startsWith("zh") || tag.startsWith("lzh")) {
                return "zh";
            }
        }
        return "en";
    }

    private YamlConfiguration getBundle(String lang) {
        return "zh".equalsIgnoreCase(lang) ? zhMessages : enMessages;
    }

    public String getRaw(String lang, String path) {
        YamlConfiguration bundle = getBundle(lang);
        String val = bundle.getString(path);
        if (val == null) {
            val = enMessages.getString(path, path);
        }
        return val;
    }

    public List<String> getRawList(String lang, String path) {
        YamlConfiguration bundle = getBundle(lang);
        List<String> list = bundle.getStringList(path);
        if (list.isEmpty()) {
            list = enMessages.getStringList(path);
        }
        return list;
    }

    public Component get(CommandSender sender, String path, String... replacements) {
        return getForLang(resolveLanguage(sender), path, replacements);
    }

    public Component getForLang(String lang, String path, String... replacements) {
        String raw = applyReplacements(getRaw(lang, path), replacements);
        return MINI.deserialize(raw);
    }

    public String getPlain(CommandSender sender, String path, String... replacements) {
        return getPlainForLang(resolveLanguage(sender), path, replacements);
    }

    public String getPlainForLang(String lang, String path, String... replacements) {
        String raw = applyReplacements(getRaw(lang, path), replacements);
        return MINI.stripTags(raw);
    }

    public String getLegacyForLang(String lang, String path, String... replacements) {
        return LEGACY.serialize(getForLang(lang, path, replacements));
    }

    public List<Component> getList(CommandSender sender, String path, String... replacements) {
        String lang = resolveLanguage(sender);
        List<String> lines = getRawList(lang, path);
        List<Component> result = new ArrayList<>(lines.size());
        for (String line : lines) {
            result.add(MINI.deserialize(applyReplacements(line, replacements)));
        }
        return result;
    }

    public void send(CommandSender sender, String path, String... replacements) {
        sender.sendMessage(get(sender, path, replacements));
    }

    public void sendActionBar(Player player, String path, String... replacements) {
        if (player == null) {
            return;
        }
        pausePersistentActionBar(player, DEFAULT_PERSISTENT_ACTIONBAR_PAUSE_MS);
        player.sendActionBar(get(player, path, replacements));
    }

    public void pausePersistentActionBar(Player player, long durationMs) {
        if (player == null || durationMs <= 0L) {
            return;
        }
        long until = System.currentTimeMillis() + durationMs;
        persistentActionBarMuteUntil.merge(player.getUniqueId(), until, Math::max);
    }

    public boolean isPersistentActionBarPaused(UUID uuid) {
        if (uuid == null) {
            return false;
        }
        Long until = persistentActionBarMuteUntil.get(uuid);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until) {
            persistentActionBarMuteUntil.remove(uuid, until);
            return false;
        }
        return true;
    }

    public void clearPersistentActionBarMute(UUID uuid) {
        if (uuid != null) {
            persistentActionBarMuteUntil.remove(uuid);
        }
    }

    public void sendPersistentActionBar(Player player, Component component) {
        if (player == null || component == null) {
            return;
        }
        if (isPersistentActionBarPaused(player.getUniqueId())) {
            return;
        }
        player.sendActionBar(component);
    }

    public void broadcast(String path, String... replacements) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(get(player, path, replacements));
        }
        Bukkit.getConsoleSender().sendMessage(getForLang(plugin.getConfigManager().getDefaultLanguage(), path, replacements));
    }

    public String formatDuration(String lang, long millis) {
        if (millis <= 0) {
            return getPlainForLang(lang, "common.time-secs", "{s}", "0");
        }
        long totalSeconds = millis / 1000L;
        long days = totalSeconds / 86400L;
        long hours = (totalSeconds % 86400L) / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;

        if (days > 0) {
            return getPlainForLang(lang, "common.time-days-hours", "{d}", String.valueOf(days), "{h}", String.valueOf(hours));
        }
        if (hours > 0) {
            return getPlainForLang(lang, "common.time-hours-mins", "{h}", String.valueOf(hours), "{m}", String.valueOf(minutes));
        }
        if (minutes > 0) {
            return getPlainForLang(lang, "common.time-mins-secs", "{m}", String.valueOf(minutes), "{s}", String.valueOf(seconds));
        }
        return getPlainForLang(lang, "common.time-secs", "{s}", String.valueOf(seconds));
    }

    public String applyReplacements(String input, String... replacements) {
        if (input == null) {
            return "";
        }
        String result = input;
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            result = result.replace(replacements[i], replacements[i + 1]);
        }
        return result;
    }

    public Component parse(String miniMessage) {
        return MINI.deserialize(miniMessage);
    }

    public String escapeTags(String text) {
        return text == null ? "" : MINI.escapeTags(text);
    }
}
