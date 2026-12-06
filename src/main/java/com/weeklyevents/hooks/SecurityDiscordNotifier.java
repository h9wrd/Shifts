package com.weeklyevents.hooks;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.security.SecurityCameraManager.AlertType;
import github.scarsz.discordsrv.DiscordSRV;
import github.scarsz.discordsrv.dependencies.jda.api.JDA;
import github.scarsz.discordsrv.objects.managers.AccountLinkManager;
import org.bukkit.Bukkit;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

public class SecurityDiscordNotifier {
    private static final int MAX_DISCORD_CONTENT_LENGTH = 1950;
    private static final String FOOTER_EN = "-# This alert was sent because you or your party members set up a camera. You may disable these alerts within sPhone.";
    private static final String FOOTER_ZH = "-# 此警报因你或你的队伍成员放置了监控而发送。你可以在 sPhone 内关闭这些警报。";

    private final ShiftsPlugin plugin;
    private final HttpClient httpClient;

    public SecurityDiscordNotifier(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    public boolean isLinked(UUID playerUuid) {
        if (playerUuid == null || !isDiscordSrvReady()) {
            return false;
        }
        try {
            AccountLinkManager alm = DiscordSRV.getPlugin().getAccountLinkManager();
            if (alm == null) {
                return false;
            }
            String discordId = alm.getDiscordId(playerUuid);
            return discordId != null && !discordId.isBlank();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean hasGroupWebhook(String partyName) {
        String url = plugin.getDataManager().getGroupCameraWebhookUrl(partyName);
        return url != null && !url.isBlank();
    }

    public boolean isAnyGroupAlertChannelConfigured(String partyName, Collection<UUID> memberUuids) {
        if (hasGroupWebhook(partyName)) {
            return true;
        }
        if (memberUuids != null) {
            for (UUID uuid : memberUuids) {
                if (isLinked(uuid)) {
                    return true;
                }
            }
        }
        return false;
    }

    public void sendGroupSecurityAlert(String partyName, Collection<UUID> memberUuids,
                                       String cameraId, String world,
                                       int camX, int camY, int camZ,
                                       String actorName, AlertType type, String detail,
                                       int eventX, int eventY, int eventZ) {
        sendGroupSecurityAlert(partyName, memberUuids, cameraId, null, world, camX, camY, camZ,
                actorName, type, detail, eventX, eventY, eventZ);
    }

    public void sendGroupSecurityAlert(String partyName, Collection<UUID> memberUuids,
                                       String cameraId, String cameraName, String world,
                                       int camX, int camY, int camZ,
                                       String actorName, AlertType type, String detail,
                                       int eventX, int eventY, int eventZ) {
        long epochSec = Instant.now().getEpochSecond();
        dispatchLocalizedToGroup(partyName, memberUuids, lang -> {
            AlertContent content = buildAlertContent(lang, partyName, cameraId, cameraName, actorName, type, detail);
            return buildAlertMarkdownMessage(lang, content, partyName, cameraId, cameraName, world,
                    camX, camY, camZ, actorName, eventX, eventY, eventZ, epochSec);
        });
    }

    public void sendGroupTestAlert(String partyName, Collection<UUID> memberUuids, String triggeredByName) {
        String webhookUrl = plugin.getDataManager().getGroupCameraWebhookUrl(partyName);
        String mode = plugin.getDataManager().getGroupCameraNotifyMode(partyName);
        boolean hasHook = webhookUrl != null && !webhookUrl.isBlank();
        String effectiveMode = hasHook ? mode : "dm";
        long epochSec = Instant.now().getEpochSecond();

        String safeActor = sanitizeDiscordText(triggeredByName);
        String safeParty = sanitizeDiscordText(partyName);
        String safeMode = sanitizeInlineCode(effectiveMode);

        dispatchLocalizedToGroup(partyName, memberUuids, lang -> {
            boolean zh = isZh(lang);
            AlertContent content = zh
                    ? new AlertContent(
                            "✅ 监控警报测试",
                            "✅ 队伍监控测试警报",
                            "由 **" + safeActor + "** 触发的队伍 **" + safeParty + "** 监控测试（模式: `" + safeMode + "`）。"
                    )
                    : new AlertContent(
                            "✅ Camera alert test",
                            "✅ Group Security Camera Test",
                            "Test alert triggered by **" + safeActor + "** for group **" + safeParty
                                    + "** (mode: `" + safeMode + "`)."
                    );
            return buildAlertMarkdownMessage(lang, content, partyName, "TEST", null, "world",
                    0, 64, 0, triggeredByName, 0, 64, 0, epochSec);
        });
    }

    public void sendDecayReminder(String partyName, Collection<UUID> memberUuids,
                                  int reminderNumber, int cameraCount, long remainingMs) {
        long decayAtSec = Instant.now().plusMillis(remainingMs).getEpochSecond();
        String safeParty = sanitizeDiscordText(partyName);
        boolean isFinal = reminderNumber >= 2;

        dispatchLocalizedToGroup(partyName, memberUuids, lang -> {
            boolean zh = isZh(lang);
            String formattedTime = plugin.getMessageManager().formatDuration(zh ? "zh" : "en", remainingMs);
            AlertContent content = zh
                    ? new AlertContent(
                            isFinal ? "⚠️ 领地即将过期清除！" : "⏳ 领地维护过期提醒",
                            isFinal ? "🚨 领地过期最终提醒 (2/2)" : "⏳ 领地即将过期提醒 (1/2)",
                            "队伍 **" + safeParty + "** 当前有 **" + cameraCount
                                    + "** 个监控领地，若无成员上线，将在 **" + formattedTime + "** 后自动失效清除。"
                    )
                    : new AlertContent(
                            isFinal ? "⚠️ Your base claims are about to expire!" : "⏳ Claim decay notice",
                            isFinal ? "🚨 Final Claim Decay Warning (2/2)" : "⏳ Claim Decay Reminder (1/2)",
                            "Group **" + safeParty + "** has **" + cameraCount
                                    + "** active camera claim(s) that will decay in **" + formattedTime
                                    + "** unless a group member logs in."
                    );
            return buildDecayMarkdownMessage(lang, content, partyName, cameraCount, decayAtSec);
        });
    }

    private void dispatchLocalizedToGroup(String partyName, Collection<UUID> memberUuids,
                                          Function<String, String> messageRenderer) {
        String webhookUrl = plugin.getDataManager().getGroupCameraWebhookUrl(partyName);
        String mode = plugin.getDataManager().getGroupCameraNotifyMode(partyName);
        boolean hasHook = webhookUrl != null && !webhookUrl.isBlank();

        boolean sendDm = !hasHook || "dm".equalsIgnoreCase(mode) || "both".equalsIgnoreCase(mode);
        boolean sendWebhook = hasHook && ("webhook".equalsIgnoreCase(mode) || "both".equalsIgnoreCase(mode));
        if (!sendDm && !sendWebhook) {
            return;
        }

        if (sendDm && isDiscordSrvReady()) {
            try {
                sendLocalizedDmToMembers(memberUuids, messageRenderer);
            } catch (Throwable t) {
                plugin.getLogger().warning("DiscordSRV group DM alert failed: " + t.getMessage());
            }
        }
        if (sendWebhook) {
            try {
                String webhookLang = resolveWebhookLanguage(memberUuids);
                String markdown = messageRenderer.apply(webhookLang);
                sendRawWebhookJson(webhookUrl, buildWebhookTextJson(markdown));
            } catch (Throwable t) {
                plugin.getLogger().warning("Camera Discord webhook failed: " + t.getMessage());
            }
        }
    }

    private String resolveWebhookLanguage(Collection<UUID> memberUuids) {
        if (memberUuids == null || memberUuids.isEmpty()) {
            return "en";
        }
        int knownZh = 0;
        int knownEn = 0;
        for (UUID uuid : memberUuids) {
            String lang = plugin.getMessageManager().getKnownLanguageForUuid(uuid);
            if ("zh".equalsIgnoreCase(lang)) {
                knownZh++;
            } else if ("en".equalsIgnoreCase(lang)) {
                knownEn++;
            }
        }
        // Use Chinese only if every known-language group member uses Chinese; otherwise default to English.
        return (knownZh > 0 && knownEn == 0) ? "zh" : "en";
    }

    private void sendLocalizedDmToMembers(Collection<UUID> memberUuids, Function<String, String> messageRenderer) {
        if (memberUuids == null || memberUuids.isEmpty() || !isDiscordSrvReady()) {
            return;
        }
        try {
            DiscordSRV srv = DiscordSRV.getPlugin();
            AccountLinkManager alm = srv.getAccountLinkManager();
            JDA jda = srv.getJda();
            if (alm == null || jda == null) {
                return;
            }
            Set<String> sentDiscordIds = new HashSet<>();
            String cachedEn = null;
            String cachedZh = null;
            for (UUID memberUuid : memberUuids) {
                if (memberUuid == null) {
                    continue;
                }
                String discordId = alm.getDiscordId(memberUuid);
                if (discordId == null || discordId.isBlank() || !sentDiscordIds.add(discordId)) {
                    continue;
                }
                String memberLang = plugin.getMessageManager().resolveLanguageForUuid(memberUuid);
                String messageContent;
                if (isZh(memberLang)) {
                    if (cachedZh == null) {
                        cachedZh = messageRenderer.apply("zh");
                    }
                    messageContent = cachedZh;
                } else {
                    if (cachedEn == null) {
                        cachedEn = messageRenderer.apply("en");
                    }
                    messageContent = cachedEn;
                }
                if (messageContent == null || messageContent.isBlank()) {
                    continue;
                }
                final String finalMsg = messageContent;
                jda.retrieveUserById(discordId).queue(
                        user -> user.openPrivateChannel().queue(
                                channel -> channel.sendMessage(finalMsg).queue(
                                        null,
                                        err -> plugin.getLogger().fine("Could not DM Discord user "
                                                + discordId + ": " + err.getMessage())
                                ),
                                err -> plugin.getLogger().fine("Could not open DM channel with "
                                        + discordId + ": " + err.getMessage())
                        ),
                        err -> plugin.getLogger().fine("Could not retrieve Discord user "
                                + discordId + ": " + err.getMessage())
                );
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("DiscordSRV group DM alert failed: " + t.getMessage());
        }
    }

    private void sendRawWebhookJson(String webhookUrl, String json) {
        URI uri;
        try {
            uri = URI.create(webhookUrl.trim());
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Invalid group camera webhook URL: " + e.getMessage());
            return;
        }

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("User-Agent", "Shifts-Camera")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();

        httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenAccept(response -> {
                    int status = response.statusCode();
                    if (status < 200 || status >= 300) {
                        plugin.getLogger().warning("Camera Discord webhook returned HTTP " + status + ": " + response.body());
                    }
                })
                .exceptionally(ex -> {
                    plugin.getLogger().warning("Failed to send camera Discord webhook: " + ex.getMessage());
                    return null;
                });
    }

    private boolean isDiscordSrvReady() {
        return Bukkit.getPluginManager().isPluginEnabled("DiscordSRV") && DiscordSRV.isReady;
    }

    private static boolean isZh(String lang) {
        return "zh".equalsIgnoreCase(lang);
    }

    private AlertContent buildAlertContent(String lang, String partyName, String cameraId, String cameraName,
                                           String actorName, AlertType type, String detail) {
        boolean zh = isZh(lang);
        boolean hasCustomName = cameraName != null && !cameraName.isBlank();
        String safeName = hasCustomName ? sanitizeDiscordText(cameraName) : null;
        String safeActor = sanitizeDiscordText(actorName);
        String safeParty = sanitizeDiscordText(partyName);
        String safeDetail = sanitizeDiscordText(detail);
        String camTitleRef = hasCustomName ? (safeName + " (#" + cameraId + ")") : ("#" + cameraId);

        String raidBannerEn = "⚠️ Your base is being raided!";
        String raidBannerZh = "⚠️ 你的基地正在遭受入侵！";

        return switch (type) {
            case ENTRY -> zh
                    ? new AlertContent(
                            "⚠️ 检测到外人进入你的基地！",
                            "👁 领地闯入警报",
                            hasCustomName
                                    ? "**" + safeActor + "** 进入了 **" + safeName + "**（队伍 **" + safeParty + "**）。"
                                    : "**" + safeActor + "** 进入了队伍 **" + safeParty + "** 的监控领地。"
                    )
                    : new AlertContent(
                            "⚠️ Intruder spotted at your base!",
                            "👁 Claim Intrusion Alert",
                            hasCustomName
                                    ? "**" + safeActor + "** entered **" + safeName + "** (group **" + safeParty + "**)."
                                    : "**" + safeActor + "** entered group **" + safeParty + "**'s claimed chunk."
                    );
            case BREAK -> zh
                    ? new AlertContent(
                            raidBannerZh,
                            "⛏ 领地方块被破坏",
                            hasCustomName
                                    ? "**" + safeActor + "** 在 **" + safeName + "** 破坏了 **" + safeDetail + "**。"
                                    : "**" + safeActor + "** 在监控领地内破坏了 **" + safeDetail + "**。"
                    )
                    : new AlertContent(
                            raidBannerEn,
                            "⛏ Block Broken in Claim",
                            hasCustomName
                                    ? "**" + safeActor + "** broke **" + safeDetail + "** at **" + safeName + "**."
                                    : "**" + safeActor + "** broke **" + safeDetail + "** inside your claimed chunk."
                    );
            case PLACE -> zh
                    ? new AlertContent(
                            raidBannerZh,
                            "🧱 领地内放置方块",
                            hasCustomName
                                    ? "**" + safeActor + "** 在 **" + safeName + "** 放置/倾倒了 **" + safeDetail + "**。"
                                    : "**" + safeActor + "** 在监控领地内放置/倾倒了 **" + safeDetail + "**。"
                    )
                    : new AlertContent(
                            raidBannerEn,
                            "🧱 Block Placed in Claim",
                            hasCustomName
                                    ? "**" + safeActor + "** placed **" + safeDetail + "** at **" + safeName + "**."
                                    : "**" + safeActor + "** placed **" + safeDetail + "** inside your claimed chunk."
                    );
            case CONTAINER -> {
                boolean lockedAttempt = detail != null && detail.endsWith("[LOCKED]");
                if (lockedAttempt) {
                    String target = sanitizeDiscordText(detail.substring(0, detail.length() - "[LOCKED]".length()).trim());
                    yield zh
                            ? new AlertContent(
                                    raidBannerZh,
                                    "🔒 领地上锁方块被尝试开启",
                                    hasCustomName
                                            ? "**" + safeActor + "** 尝试开启 **" + safeName + "** 已上锁的 **" + target + "**。"
                                            : "**" + safeActor + "** 尝试开启监控领地内已上锁的 **" + target + "**。"
                            )
                            : new AlertContent(
                                    raidBannerEn,
                                    "🔒 Locked Block Tampered",
                                    hasCustomName
                                            ? "**" + safeActor + "** tried to open locked **" + target + "** at **" + safeName + "**."
                                            : "**" + safeActor + "** tried to open locked **" + target + "** inside your claimed chunk."
                            );
                }
                yield zh
                        ? new AlertContent(
                                raidBannerZh,
                                "📦 领地容器被打开",
                                hasCustomName
                                        ? "**" + safeActor + "** 在 **" + safeName + "** 打开了 **" + safeDetail + "**。"
                                        : "**" + safeActor + "** 在监控领地内打开了 **" + safeDetail + "**。"
                        )
                        : new AlertContent(
                                raidBannerEn,
                                "📦 Container Opened in Claim",
                                hasCustomName
                                        ? "**" + safeActor + "** opened **" + safeDetail + "** at **" + safeName + "**."
                                        : "**" + safeActor + "** opened **" + safeDetail + "** inside your claimed chunk."
                        );
            }
            case EXPLOSION -> zh
                    ? new AlertContent(
                            raidBannerZh,
                            "💥 领地内发生爆炸",
                            hasCustomName
                                    ? "**" + safeActor + "** 在 **" + safeName + "** 触发了爆炸（**" + safeDetail + "**）！"
                                    : "**" + safeActor + "** 在监控领地内触发了爆炸（**" + safeDetail + "**）！"
                    )
                    : new AlertContent(
                            raidBannerEn,
                            "💥 Explosion in Claim",
                            hasCustomName
                                    ? "**" + safeActor + "** triggered an explosion (**" + safeDetail + "**) at **" + safeName + "**!"
                                    : "**" + safeActor + "** triggered an explosion (**" + safeDetail + "**) in your claimed chunk!"
                    );
            case CAMERA_DAMAGED -> zh
                    ? new AlertContent(
                            raidBannerZh,
                            "⚠️ 监控正在遭受攻击",
                            "**" + safeActor + "** 正在破坏监控摄像头 **" + camTitleRef + "**（" + safeDetail + "）！"
                    )
                    : new AlertContent(
                            raidBannerEn,
                            "⚠️ Security Camera Under Attack",
                            "**" + safeActor + "** is attacking Security Camera **" + camTitleRef + "** (" + safeDetail + ")!"
                    );
            case CAMERA_BROKEN -> zh
                    ? new AlertContent(
                            raidBannerZh,
                            "🚨 监控摄像头已被破坏",
                            "**" + safeActor + "** 破坏了监控摄像头 **" + safeDetail + "**，该区块领地已失效！"
                    )
                    : new AlertContent(
                            raidBannerEn,
                            "🚨 Security Camera Destroyed",
                            "**" + safeActor + "** destroyed Security Camera **" + safeDetail + "**! Chunk claim lost."
                    );
            case CAMERA_REMOVED -> zh
                    ? new AlertContent(
                            "🔧 基地监控变动通知",
                            "🔧 成员移除了监控",
                            "队伍成员 **" + safeActor + "** 拆除了监控摄像头 **" + safeDetail + "**。"
                    )
                    : new AlertContent(
                            "🔧 Base security update",
                            "🔧 Security Camera Removed by Member",
                            "Group member **" + safeActor + "** removed Security Camera **" + safeDetail + "**."
                    );
            case CAMERA_LEFT_GROUP -> zh
                    ? new AlertContent(
                            "⚠️ 基地监控失效警报",
                            "🚪 成员退队导致监控失效",
                            "**" + safeActor + "** 离开了队伍 **" + safeParty + "**，其放置的监控 **" + safeDetail + "** 已自动失效损毁。"
                    )
                    : new AlertContent(
                            "⚠️ Base security alert",
                            "🚪 Camera Broken (Member Left Group)",
                            "**" + safeActor + "** left group **" + safeParty + "**, breaking Security Camera **" + safeDetail + "**."
                    );
            case CAMERA_DECAYED -> zh
                    ? new AlertContent(
                            "⏳ 领地维护过期提醒",
                            "⌛ 监控领地因长期未上线已失效",
                            "队伍 **" + safeParty + "** 因全员长期未上线，监控领地 **" + safeDetail + "** 已自动清除。"
                    )
                    : new AlertContent(
                            "⏳ Claim decay notice",
                            "⌛ Claim Decayed (Inactivity)",
                            "Security Camera **" + safeDetail + "** for group **" + safeParty
                                    + "** decayed after prolonged group inactivity."
                    );
        };
    }

    private String formatCameraField(boolean zh, String cameraId, String cameraName, int camX, int camY, int camZ) {
        int chunkX = camX >> 4;
        int chunkZ = camZ >> 4;
        String coordsSpoiler = zh
                ? "(||`" + camX + ", " + camY + ", " + camZ + "` • 区块 `" + chunkX + ", " + chunkZ + "`||)"
                : "(||`" + camX + ", " + camY + ", " + camZ + "` • Chunk `" + chunkX + ", " + chunkZ + "`||)";
        if (cameraName != null && !cameraName.isBlank()) {
            return "**" + sanitizeDiscordText(cameraName) + "** (#" + cameraId + ") " + coordsSpoiler;
        }
        return "**#" + cameraId + "** " + coordsSpoiler;
    }

    private String sanitizeDiscordText(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(input.length() + 8);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '\\', '*', '_', '`', '~', '|' -> sb.append('\\').append(c);
                case '@' -> sb.append("@\u200B");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private String sanitizeInlineCode(String input) {
        if (input == null) {
            return "";
        }
        return input.replace("`", "'").replace("|", "/").replace("@", "@\u200B").replace("\r", " ").replace("\n", " ");
    }

    private String buildAlertMarkdownMessage(String lang, AlertContent content, String partyName, String cameraId,
                                             String cameraName, String world, int camX, int camY, int camZ,
                                             String actorName, int eventX, int eventY, int eventZ, long epochSec) {
        boolean zh = isZh(lang);
        String camField = formatCameraField(zh, cameraId, cameraName, camX, camY, camZ);
        String groupLabel = zh ? "队伍" : "Group";
        String actorLabel = zh ? "触发者" : "Actor";
        String camLabel = zh ? "监控" : "Camera";
        String locLabel = zh ? "事发位置" : "Location";
        String footer = zh ? FOOTER_ZH : FOOTER_EN;

        String msg = "## " + content.banner() + "\n"
                + "### " + content.title() + "\n"
                + content.description() + "\n\n"
                + "> **" + groupLabel + ":** `" + sanitizeInlineCode(partyName) + "` • **" + actorLabel + ":** `"
                + sanitizeInlineCode(actorName) + "`\n"
                + "> **" + camLabel + ":** " + camField + "\n"
                + "> **" + locLabel + ":** `" + sanitizeInlineCode(world) + "` (||`" + eventX + ", " + eventY + ", " + eventZ
                + "`||) • <t:" + epochSec + ":R> (<t:" + epochSec + ":f>)\n"
                + footer;
        return clampDiscordContent(msg);
    }

    private String buildDecayMarkdownMessage(String lang, AlertContent content, String partyName,
                                             int cameraCount, long decayAtSec) {
        boolean zh = isZh(lang);
        String groupLabel = zh ? "队伍" : "Group";
        String claimsLabel = zh ? "领地数" : "Active Claims";
        String expiresLabel = zh ? "预计过期时间" : "Expires";
        String footer = zh ? FOOTER_ZH : FOOTER_EN;

        String msg = "## " + content.banner() + "\n"
                + "### " + content.title() + "\n"
                + content.description() + "\n\n"
                + "> **" + groupLabel + ":** `" + sanitizeInlineCode(partyName) + "` • **" + claimsLabel + ":** `" + cameraCount + "`\n"
                + "> **" + expiresLabel + ":** <t:" + decayAtSec + ":F> (<t:" + decayAtSec + ":R>)\n"
                + footer;
        return clampDiscordContent(msg);
    }

    private String clampDiscordContent(String content) {
        if (content == null || content.length() <= MAX_DISCORD_CONTENT_LENGTH) {
            return content == null ? "" : content;
        }
        return content.substring(0, MAX_DISCORD_CONTENT_LENGTH - 1) + "…";
    }

    private String buildWebhookTextJson(String markdownContent) {
        return "{"
                + "\"username\":\"Shifts • Security\","
                + "\"allowed_mentions\":{\"parse\":[]},"
                + "\"content\":\"" + escapeJson(clampDiscordContent(markdownContent)) + "\""
                + "}";
    }

    private String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private record AlertContent(String banner, String title, String description) {
    }
}
