package com.weeklyevents.hooks;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.i18n.MessageManager;
import com.weeklyevents.model.EventType;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class DiscordWebhookService {
    private static final int COLOR_SHIFT_STARTED = 0x38BDF8; // Sky Blue
    private static final int COLOR_SHIFT_ENDED = 0xF59E0B;   // Amber Gold
    private static final int COLOR_GRACE_STARTED = 0x4ADE80; // Mint Green
    private static final int COLOR_GRACE_ENDED = 0xF87171;   // Coral Red
    private static final int COLOR_END_UNLOCKED = 0xA855F7;  // Ender Purple
    private static final int COLOR_BAN = 0xEF4444;           // ShiftGuard Ban Red
    private static final int COLOR_ADMIN_ALERT = 0xF97316;   // ShiftGuard Silent Detection Orange
    private static final int COLOR_AGE_GATE = 0xEAB308;      // ShiftGuard Age Gate Amber
    private static final long ADMIN_ALERT_DEDUPE_MS = 30_000L;
    private static final long AGE_GATE_DEDUPE_MS = 300_000L;

    private final ShiftsPlugin plugin;
    private final HttpClient httpClient;
    private final Map<String, Long> recentAdminAlerts = new ConcurrentHashMap<>();

    public DiscordWebhookService(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    public void sendShiftStarted(Collection<EventType> events, long endTimeMillis) {
        if (!isReady() || events == null || events.isEmpty()) {
            return;
        }
        MessageManager msg = plugin.getMessageManager();
        String enNames = plugin.getEventManager().formatEventList("en", events);
        String zhNames = plugin.getEventManager().formatEventList("zh", events);
        long remaining = Math.max(0L, endTimeMillis - System.currentTimeMillis());
        String enDuration = msg.formatDuration("en", remaining);
        String zhDuration = msg.formatDuration("zh", remaining);
        long endSec = endTimeMillis / 1000L;

        StringBuilder desc = new StringBuilder();
        for (EventType type : events) {
            if (!desc.isEmpty()) {
                desc.append("\n\n");
            }
            String enName = msg.getPlainForLang("en", type.getNameKey());
            String zhName = msg.getPlainForLang("zh", type.getNameKey());
            String enDesc = msg.getPlainForLang("en", type.getDescriptionKey());
            String zhDesc = msg.getPlainForLang("zh", type.getDescriptionKey());
            desc.append("**").append(enName).append(" · ").append(zhName).append("**\n")
                    .append(enDesc).append('\n')
                    .append(zhDesc);
        }

        List<EmbedField> fields = List.of(
                new EmbedField("Shift(s) / 当前活动", enNames + "\n" + zhNames, true),
                new EmbedField("Duration / 持续时间", enDuration + "\n" + zhDuration, true),
                new EmbedField("Ends / 结束时间", "<t:" + endSec + ":F> (<t:" + endSec + ":R>)", false)
        );

        sendEmbed(
                "✦ Daily Shift Started | 每日活动已开启",
                desc.toString(),
                COLOR_SHIFT_STARTED,
                fields
        );
    }

    public void sendShiftEnded(Collection<EventType> events, long nextShiftEpochSeconds) {
        if (!isReady() || events == null || events.isEmpty()) {
            return;
        }
        String enNames = plugin.getEventManager().formatEventList("en", events);
        String zhNames = plugin.getEventManager().formatEventList("zh", events);
        List<EmbedField> fields = new ArrayList<>();
        fields.add(new EmbedField("Ended Shift(s) / 已结束活动", enNames + "\n" + zhNames, true));
        if (nextShiftEpochSeconds > 0L) {
            fields.add(new EmbedField("Next Shift / 下次开启",
                    "<t:" + nextShiftEpochSeconds + ":F> (<t:" + nextShiftEpochSeconds + ":R>)", true));
        }

        sendEmbed(
                "✦ Daily Shift Ended | 每日活动已结束",
                "The current daily shift has concluded.\n当前每日活动已落幕。",
                COLOR_SHIFT_ENDED,
                fields
        );
    }

    public void sendGraceStarted(int durationHours, long endTimeMillis) {
        if (!isReady()) {
            return;
        }
        long endSec = endTimeMillis / 1000L;
        List<EmbedField> fields = List.of(
                new EmbedField("Duration / 持续时间", durationHours + "h / " + durationHours + " 小时", true),
                new EmbedField("Ends / 结束时间", "<t:" + endSec + ":F> (<t:" + endSec + ":R>)", true),
                new EmbedField(
                        "Active Rules / 生效规则",
                        "• Overworld KeepInventory: **Enabled** · 主世界死亡不掉落：**开启**\n"
                                + "• PvP Combat: **Disabled** · 玩家 PvP：**禁止**\n"
                                + "• Fire & Lava Immunity: **Active** · 火焰与岩浆免疫：**开启**\n"
                                + "• Nether Portal: **Locked** · 地狱传送门：**锁定**",
                        false
                )
        );

        sendEmbed(
                "🛡 Grace Period Started | 新手保护期已开启",
                "Grace Period is now active on the server.\n新手保护期现已开启。",
                COLOR_GRACE_STARTED,
                fields
        );
    }

    public void sendGraceEnded() {
        if (!isReady()) {
            return;
        }
        List<EmbedField> fields = List.of(
                new EmbedField("Overworld KeepInventory / 主世界保留背包", "Disabled (false) / 已关闭", true),
                new EmbedField("PvP Combat / 玩家 PvP", "Enabled / 已开启", true),
                new EmbedField("Nether Portal / 地狱传送门", "Unlocked / 已解锁", true),
                new EmbedField("Fire & Lava Immunity / 火焰岩浆免疫", "Removed / 已移除", true)
        );

        sendEmbed(
                "⚔ Grace Period Ended | 新手保护期已结束",
                "Grace Period has ended — normal survival rules are now in effect! (The End unlocks separately on its scheduled date.)\n新手保护期已结束，现已恢复正常生存规则！（末地将按独立排期开放。）",
                COLOR_GRACE_ENDED,
                fields
        );
    }

    public void sendEndUnlocked() {
        if (!isReady()) {
            return;
        }
        List<EmbedField> fields = List.of(
                new EmbedField("The End / 末地维度", "Unlocked / 已开放", true),
                new EmbedField("Portals / 末地传送门", "Active / 可进入", true)
        );

        sendEmbed(
                "🐉 The End Dimension Unlocked! | 末地维度现已开放！",
                "The End portals are now open — good luck facing the Ender Dragon!\n末地传送门现已全面解锁，祝各位冒险者征战末影龙顺利！",
                COLOR_END_UNLOCKED,
                fields
        );
    }

    public void sendBanAnnouncement(String playerName, String reason) {
        if (!plugin.getConfigManager().isBanWebhookEnabled()) {
            return;
        }
        String banUrl = plugin.getConfigManager().getBanWebhookUrl();
        if (banUrl == null || banUrl.isBlank()) {
            return;
        }
        String safeName = (playerName == null || playerName.isBlank()) ? "Unknown" : playerName.trim();
        String safeReason = (reason == null || reason.isBlank()) ? "Cheating" : reason.trim();
        String urlSafeName = safeName.replaceAll("[^A-Za-z0-9_]", "");
        String thumb = urlSafeName.isEmpty() ? null : "https://mc-heads.net/avatar/" + urlSafeName + "/128";

        List<EmbedField> fields = List.of(
                new EmbedField("Player / 玩家", "`" + safeName + "`", true),
                new EmbedField("Reason / 原因", safeReason, true),
                new EmbedField("Action / 处罚", "Banned / 已封禁", true)
        );

        sendEmbedTo(
                banUrl,
                "ShiftGuard",
                null,
                null,
                "🛡 Player Banned | 玩家已被封禁",
                "**" + safeName + "** was banned by **ShiftGuard**.\n**" + safeName + "** 已被 **ShiftGuard** 封禁。",
                COLOR_BAN,
                fields,
                thumb,
                "ShiftGuard • Anti-Cheat Enforcement | 反作弊封禁公告"
        );
    }

    public void sendAdminClientAlert(String playerName, String detection) {
        if (!plugin.getConfigManager().isAdminAlertWebhookEnabled()) {
            return;
        }
        String alertUrl = plugin.getConfigManager().getAdminAlertWebhookUrl();
        if (alertUrl == null || alertUrl.isBlank()) {
            return;
        }
        String safeName = (playerName == null || playerName.isBlank()) ? "Unknown" : playerName.trim();
        String safeDetection = (detection == null || detection.isBlank()) ? "Disallowed Client/Mod" : detection.trim();

        // Prevent duplicate pings if multiple channels/probes fire for the same check within 30s
        long now = System.currentTimeMillis();
        String dedupeKey = safeName.toLowerCase(Locale.ROOT) + "|" + safeDetection.toLowerCase(Locale.ROOT);
        Long prev = recentAdminAlerts.put(dedupeKey, now);
        if (prev != null && (now - prev) < ADMIN_ALERT_DEDUPE_MS) {
            return;
        }
        if (recentAdminAlerts.size() > 256) {
            recentAdminAlerts.entrySet().removeIf(e -> (now - e.getValue()) > ADMIN_ALERT_DEDUPE_MS * 4);
        }

        String roleId = plugin.getConfigManager().getAdminAlertPingRoleId();
        String cleanRoleId = (roleId == null) ? "" : roleId.replaceAll("[^0-9]", "");
        String content = cleanRoleId.isEmpty()
                ? "🚨 **Silent Client Detection** — `" + safeName + "` flagged for **" + safeDetection + "**"
                : "<@&" + cleanRoleId + "> 🚨 **Silent Client Detection** — `" + safeName + "` flagged for **" + safeDetection + "**";

        String urlSafeName = safeName.replaceAll("[^A-Za-z0-9_]", "");
        String thumb = urlSafeName.isEmpty() ? null : "https://mc-heads.net/avatar/" + urlSafeName + "/128";

        List<EmbedField> fields = new ArrayList<>();
        fields.add(new EmbedField("Player", "`" + safeName + "`", true));
        fields.add(new EmbedField("Detected Client / Mod", "**" + safeDetection + "**", true));
        fields.add(new EmbedField("Action Taken", "Silent Notify Only (No Kick)", true));

        Player online = Bukkit.getPlayerExact(safeName);
        if (online != null && online.isOnline()) {
            Location loc = online.getLocation();
            String worldName = loc.getWorld() != null ? loc.getWorld().getName() : "unknown";
            fields.add(new EmbedField(
                    "Live Info",
                    "Ping: `" + online.getPing() + "ms` | World: `" + worldName + "` (`"
                            + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ() + "`)",
                    false
            ));
            fields.add(new EmbedField("UUID", "`" + online.getUniqueId() + "`", false));
        }

        fields.add(new EmbedField(
                "Quick Commands",
                "`/vulcan ban " + safeName + "` · `/jday add " + safeName + "` · `/hs check " + safeName + "`",
                false
        ));

        sendEmbedTo(
                alertUrl,
                "ShiftGuard · HackedServer",
                content,
                cleanRoleId.isEmpty() ? null : cleanRoleId,
                "🚨 Silent Client/Mod Detection",
                "**`" + safeName + "`** triggered a client/mod detection (**" + safeDetection + "**).\nThe player was **NOT kicked** so you can review and ban cleanly.",
                COLOR_ADMIN_ALERT,
                fields,
                thumb,
                "ShiftGuard • Silent Client Monitor (Admin Only)"
        );
    }

    public void sendDiscordAgeBlockedAlert(String playerName, UUID uuid, String discordId,
                                           long createdMs, long ageMs, int minDays) {
        if (!plugin.getConfigManager().isAdminAlertWebhookEnabled()) {
            return;
        }
        String alertUrl = plugin.getConfigManager().getAdminAlertWebhookUrl();
        if (alertUrl == null || alertUrl.isBlank()) {
            return;
        }
        String safeName = (playerName == null || playerName.isBlank()) ? "Unknown" : playerName.trim();
        String safeUuid = uuid != null ? uuid.toString() : "unknown";
        String safeDiscordId = (discordId == null || discordId.isBlank()) ? "unknown" : discordId.trim();

        long now = System.currentTimeMillis();
        String dedupeKey = "agegate|" + safeUuid.toLowerCase(Locale.ROOT);
        Long prev = recentAdminAlerts.put(dedupeKey, now);
        if (prev != null && (now - prev) < AGE_GATE_DEDUPE_MS) {
            return;
        }
        if (recentAdminAlerts.size() > 256) {
            recentAdminAlerts.entrySet().removeIf(e -> (now - e.getValue()) > AGE_GATE_DEDUPE_MS * 2);
        }

        String roleId = plugin.getConfigManager().getAdminAlertPingRoleId();
        String cleanRoleId = (roleId == null) ? "" : roleId.replaceAll("[^0-9]", "");
        String ageLabel = com.weeklyevents.security.DiscordAgeGateListener.formatAgeEn(ageMs);
        String content = cleanRoleId.isEmpty()
                ? "🛡️ **New Discord Account Blocked** — `" + safeName + "` (Discord age: **" + ageLabel + "**, min: " + minDays + "d)"
                : "<@&" + cleanRoleId + "> 🛡️ **New Discord Account Blocked** — `" + safeName + "` (Discord age: **" + ageLabel + "**, min: " + minDays + "d)";

        String urlSafeName = safeName.replaceAll("[^A-Za-z0-9_]", "");
        String thumb = urlSafeName.isEmpty() ? null : "https://mc-heads.net/avatar/" + urlSafeName + "/128";
        long createdSec = createdMs / 1000L;

        List<EmbedField> fields = List.of(
                new EmbedField("Minecraft Player", "`" + safeName + "`\n`" + safeUuid + "`", true),
                new EmbedField("Linked Discord", "<@" + safeDiscordId + ">\n`" + safeDiscordId + "`", true),
                new EmbedField("Discord Created", "<t:" + createdSec + ":F>\n(<t:" + createdSec + ":R> · min **" + minDays + " days**)", false),
                new EmbedField("Admin Actions",
                        "Allow real new player: `/e admin discordage bypass add " + safeName + "`\n"
                                + "Ban suspected alt: `/ban " + safeName + " [ShiftGuard] Ban Evasion`",
                        false)
        );

        sendEmbedTo(
                alertUrl,
                "ShiftGuard · Age Gate",
                content,
                cleanRoleId.isEmpty() ? null : cleanRoleId,
                "🛡️ Login Blocked — New Discord Account",
                "**`" + safeName + "`** was blocked from joining because their linked Discord account is only **"
                        + ageLabel + "** old (minimum required: **" + minDays + " days**).",
                COLOR_AGE_GATE,
                fields,
                thumb,
                "ShiftGuard • Discord Account Age Gate (Admin Only)"
        );
    }

    private boolean isReady() {
        if (!plugin.getConfigManager().isDiscordEnabled()) {
            return false;
        }
        String url = plugin.getConfigManager().getDiscordWebhookUrl();
        return url != null && !url.isBlank();
    }

    private void sendEmbed(String title, String description, int color, List<EmbedField> fields) {
        sendEmbedTo(
                plugin.getConfigManager().getDiscordWebhookUrl(),
                "Shifts",
                null,
                null,
                title,
                description,
                color,
                fields,
                null,
                "Shifts • Server Notification | 服务器通知"
        );
    }

    private void sendEmbedTo(String webhookUrl, String username, String content, String pingRoleId,
                             String title, String description,
                             int color, List<EmbedField> fields, String thumbnailUrl, String footerText) {
        if (webhookUrl == null || webhookUrl.isBlank()) {
            return;
        }

        URI uri;
        try {
            uri = URI.create(webhookUrl.trim());
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Invalid Discord webhook URL: " + e.getMessage());
            return;
        }

        String json = buildPayloadJson(username, content, pingRoleId, title, description, color, fields, thumbnailUrl, footerText);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("User-Agent", "Shifts-Plugin")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();

        httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenAccept(response -> {
                    int status = response.statusCode();
                    if (status < 200 || status >= 300) {
                        plugin.getLogger().warning("Discord webhook returned HTTP " + status + ": " + response.body());
                    }
                })
                .exceptionally(ex -> {
                    plugin.getLogger().warning("Failed to send Discord webhook: " + ex.getMessage());
                    return null;
                });
    }

    private String buildPayloadJson(String username, String content, String pingRoleId,
                                    String title, String description, int color,
                                    List<EmbedField> fields, String thumbnailUrl, String footerText) {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        sb.append("\"username\":\"").append(escapeJson(username)).append("\",");
        if (content != null && !content.isBlank()) {
            sb.append("\"content\":\"").append(escapeJson(content)).append("\",");
        }
        if (pingRoleId != null && !pingRoleId.isBlank()) {
            sb.append("\"allowed_mentions\":{\"roles\":[\"").append(escapeJson(pingRoleId)).append("\"]},");
        }
        sb.append("\"embeds\":[{");
        sb.append("\"title\":\"").append(escapeJson(title)).append("\",");
        sb.append("\"description\":\"").append(escapeJson(description)).append("\",");
        sb.append("\"color\":").append(color).append(',');
        if (thumbnailUrl != null && !thumbnailUrl.isBlank()) {
            sb.append("\"thumbnail\":{\"url\":\"").append(escapeJson(thumbnailUrl)).append("\"},");
        }
        sb.append("\"fields\":[");
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            EmbedField f = fields.get(i);
            sb.append('{')
                    .append("\"name\":\"").append(escapeJson(f.name())).append("\",")
                    .append("\"value\":\"").append(escapeJson(f.value())).append("\",")
                    .append("\"inline\":").append(f.inline())
                    .append('}');
        }
        sb.append("],");
        sb.append("\"footer\":{\"text\":\"").append(escapeJson(footerText)).append("\"},");
        sb.append("\"timestamp\":\"").append(Instant.now().toString()).append('"');
        sb.append("}]}");
        return sb.toString();
    }

    private String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private record EmbedField(String name, String value, boolean inline) {
    }
}
