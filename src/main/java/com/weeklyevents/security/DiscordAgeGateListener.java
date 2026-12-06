package com.weeklyevents.security;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.config.ConfigManager;
import github.scarsz.discordsrv.DiscordSRV;
import github.scarsz.discordsrv.objects.managers.AccountLinkManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Blocks players whose linked Discord account is younger than the configured
 * minimum age (derived directly from the Discord Snowflake ID — zero API calls).
 * Runs at EventPriority.LOW so vanilla bans and DiscordSRV's LOWEST linking
 * check run first.
 */
public class DiscordAgeGateListener implements Listener {
    public static final long DISCORD_EPOCH_MS = 1420070400000L;
    private static final long MS_PER_DAY = 86_400_000L;
    private static final long MS_PER_HOUR = 3_600_000L;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ShiftsPlugin plugin;
    private volatile GateConfigSnapshot snapshot;

    public DiscordAgeGateListener(ShiftsPlugin plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    public void reloadConfig() {
        ConfigManager cfg = plugin.getConfigManager();
        Set<String> bypass = new HashSet<>();
        for (String entry : cfg.getDiscordAgeGateBypassPlayers()) {
            if (entry != null && !entry.isBlank()) {
                bypass.add(entry.trim().toLowerCase(Locale.ROOT));
            }
        }
        this.snapshot = new GateConfigSnapshot(
                cfg.isDiscordAgeGateEnabled(),
                cfg.getDiscordAgeGateMinDays(),
                cfg.isDiscordAgeGateWhitelistedBypass(),
                cfg.isDiscordAgeGateAlertWebhook(),
                Set.copyOf(bypass),
                cfg.getTimezone(),
                cfg.getServerName()
        );
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onAsyncPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        GateConfigSnapshot snap = this.snapshot;
        if (!snap.enabled()) {
            return;
        }

        UUID uuid = event.getUniqueId();
        String playerName = event.getName();
        if (isBypassed(snap, uuid, playerName)) {
            return;
        }

        String discordId = resolveLinkedDiscordId(uuid);
        if (discordId == null || discordId.isBlank()) {
            // Not linked (or bypassed DiscordSRV link check) — let DiscordSRV handle link enforcement.
            return;
        }

        long createdMs = parseSnowflakeCreatedMs(discordId);
        if (createdMs <= 0L) {
            return;
        }

        long nowMs = System.currentTimeMillis();
        long ageMs = Math.max(0L, nowMs - createdMs);
        long minAgeMs = snap.minAgeDays() * MS_PER_DAY;
        if (ageMs >= minAgeMs) {
            return;
        }

        String ageEn = formatAgeEn(ageMs);
        String ageZh = formatAgeZh(ageMs);
        String createdFormatted = Instant.ofEpochMilli(createdMs).atZone(snap.zone()).format(DATE_FMT);

        String kickLegacy =
                "§b§l✦ §6§l" + snap.serverName() + " §b§l✦\n"
                        + "§8§m                                  §r\n\n"
                        + "§c§l✖ Discord Account Too New §8| §c§lDiscord 账号注册时间过短\n\n"
                        + "§7Your linked Discord account must be at least §e§l" + snap.minAgeDays() + " days §7old to join.\n"
                        + "§8你绑定的 Discord 账号需注册满 §e§l" + snap.minAgeDays() + " 天 §8才能加入服务器。\n\n"
                        + "§7Account Age §8» §c" + ageEn + " §8(" + createdFormatted + ")\n"
                        + "§8当前账号年龄 » §c" + ageZh + "\n\n"
                        + "§8§m                                  §r\n"
                        + "§aReal new player? §7DM staff in Discord for manual approval!\n"
                        + "§8如果你是正常新玩家，请在 Discord 私信管理员申请白名单放行！";

        Component kickComponent = LegacyComponentSerializer.legacySection().deserialize(kickLegacy);
        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, kickComponent);

        plugin.getLogger().warning("[ShiftGuard] Blocked " + playerName + " (" + uuid
                + ") — linked Discord " + discordId + " is only " + ageEn
                + " old (created " + createdFormatted + ", min " + snap.minAgeDays() + "d).");

        if (snap.alertWebhook()) {
            plugin.getDiscordWebhookService().sendDiscordAgeBlockedAlert(
                    playerName, uuid, discordId, createdMs, ageMs, snap.minAgeDays()
            );
        }
    }

    public String resolveLinkedDiscordId(UUID uuid) {
        if (uuid == null) {
            return null;
        }
        // Primary: DiscordSRV AccountLinkManager (in-memory, fast, thread-safe)
        try {
            Plugin dsrvPlugin = Bukkit.getPluginManager().getPlugin("DiscordSRV");
            if (dsrvPlugin != null && dsrvPlugin.isEnabled()) {
                DiscordSRV srv = DiscordSRV.getPlugin();
                if (srv != null) {
                    AccountLinkManager alm = srv.getAccountLinkManager();
                    if (alm != null) {
                        String id = alm.getDiscordId(uuid);
                        if (id != null && !id.isBlank()) {
                            return id.trim();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        // Fallback: read plugins/DiscordSRV/accounts.aof directly
        try {
            File pluginsDir = plugin.getDataFolder().getParentFile();
            if (pluginsDir == null) {
                return null;
            }
            File aof = new File(new File(pluginsDir, "DiscordSRV"), "accounts.aof");
            if (!aof.isFile()) {
                return null;
            }
            String targetUuid = uuid.toString();
            List<String> lines = Files.readAllLines(aof.toPath(), StandardCharsets.UTF_8);
            // Scan from the end so the latest link wins if aof has appended updates
            for (int i = lines.size() - 1; i >= 0; i--) {
                String line = lines.get(i).trim();
                if (line.isEmpty() || !line.contains(targetUuid)) {
                    continue;
                }
                String[] parts = line.split("\\s+");
                if (parts.length >= 2 && parts[1].equalsIgnoreCase(targetUuid)) {
                    return parts[0].trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static long parseSnowflakeCreatedMs(String discordId) {
        if (discordId == null || discordId.isBlank()) {
            return -1L;
        }
        try {
            long id = Long.parseUnsignedLong(discordId.trim());
            long offset = id >>> 22;
            if (offset <= 0L) {
                return -1L;
            }
            return offset + DISCORD_EPOCH_MS;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    public static String formatAgeEn(long ageMs) {
        if (ageMs < MS_PER_HOUR) {
            long mins = Math.max(1L, ageMs / 60_000L);
            return mins + (mins == 1L ? " minute" : " minutes");
        }
        if (ageMs < MS_PER_DAY) {
            double hrs = ageMs / (double) MS_PER_HOUR;
            return String.format(Locale.ROOT, "%.1f hours", hrs);
        }
        double days = ageMs / (double) MS_PER_DAY;
        return String.format(Locale.ROOT, "%.1f days", days);
    }

    public static String formatAgeZh(long ageMs) {
        if (ageMs < MS_PER_HOUR) {
            long mins = Math.max(1L, ageMs / 60_000L);
            return mins + " 分钟";
        }
        if (ageMs < MS_PER_DAY) {
            double hrs = ageMs / (double) MS_PER_HOUR;
            return String.format(Locale.ROOT, "%.1f 小时", hrs);
        }
        double days = ageMs / (double) MS_PER_DAY;
        return String.format(Locale.ROOT, "%.1f 天", days);
    }

    private boolean isBypassed(GateConfigSnapshot snap, UUID uuid, String playerName) {
        if (playerName != null && snap.bypassEntries().contains(playerName.toLowerCase(Locale.ROOT))) {
            return true;
        }
        if (uuid != null && snap.bypassEntries().contains(uuid.toString().toLowerCase(Locale.ROOT))) {
            return true;
        }
        if (snap.whitelistedBypass() && uuid != null) {
            try {
                for (OfflinePlayer wp : Bukkit.getWhitelistedPlayers()) {
                    if (uuid.equals(wp.getUniqueId())) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private record GateConfigSnapshot(
            boolean enabled,
            int minAgeDays,
            boolean whitelistedBypass,
            boolean alertWebhook,
            Set<String> bypassEntries,
            ZoneId zone,
            String serverName
    ) {}
}
