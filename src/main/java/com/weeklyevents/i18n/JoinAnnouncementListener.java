package com.weeklyevents.i18n;

import com.weeklyevents.ShiftsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLocaleChangeEvent;

import java.util.ArrayList;
import java.util.List;

public class JoinAnnouncementListener implements Listener {
    private final ShiftsPlugin plugin;

    public JoinAnnouncementListener(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        boolean firstJoin = !player.hasPlayedBefore();
        // Delay 10 ticks so the client locale settings packet is processed before resolving language
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            sendJoinAnnouncement(player);
            if (firstJoin) {
                plugin.getStarterGuideBookManager().giveOnFirstJoin(player);
            }
        }, 10L);

        // Remind players without Simple Voice Chat before the 10s force_voice_chat timeout (and for bypass users)
        if (isVoiceChatPluginEnabled()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                if (!hasVoiceChatModInstalled(player)) {
                    plugin.getMessageManager().send(player, "join.voicechat-recommended");
                }
            }, 140L);
        }
    }

    private boolean isVoiceChatPluginEnabled() {
        return Bukkit.getPluginManager().isPluginEnabled("voicechat");
    }

    private boolean hasVoiceChatModInstalled(Player player) {
        try {
            Class<?> implClass = Class.forName("de.maxhenkel.voicechat.plugins.impl.VoicechatServerApiImpl");
            Object api = implClass.getMethod("instance").invoke(null);
            if (api == null) {
                return true;
            }
            Object conn = api.getClass().getMethod("getConnectionOf", java.util.UUID.class)
                    .invoke(api, player.getUniqueId());
            if (conn == null) {
                return false;
            }
            Object installed = conn.getClass().getMethod("isInstalled").invoke(conn);
            return Boolean.TRUE.equals(installed);
        } catch (Throwable ignored) {
            return true;
        }
    }

    @EventHandler
    public void onPlayerLocaleChange(PlayerLocaleChangeEvent event) {
        Player player = event.getPlayer();
        // If player is on Auto language, refresh live BossBars, holograms & Starter Guide Book immediately
        if (plugin.getDataManager().getPlayerLanguage(player.getUniqueId()) != null) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            plugin.getEventManager().getRouletteAnimation().refreshLanguage(player);
            plugin.getSecurityCameraManager().refreshHologramVisibilityForPlayer(player);
            plugin.getStarterGuideBookManager().refreshBookInInventory(player);
        });
    }

    public void sendJoinAnnouncement(Player player) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);

        List<String> lines = new ArrayList<>();
        lines.add(msg.getRaw(lang, "join.header"));

        if (plugin.getGracePeriodManager().isActive()) {
            String graceTime = msg.formatDuration(lang, plugin.getGracePeriodManager().getRemainingMillis());
            lines.add(msg.getRaw(lang, "join.line-grace").replace("{time}", graceTime));
        }

        if (plugin.getEndUnlockManager() != null && plugin.getEndUnlockManager().isEndLocked()) {
            long endRem = plugin.getEndUnlockManager().getRemainingMillis();
            if (endRem > 0L) {
                lines.add(msg.getRaw(lang, "join.line-end-locked")
                        .replace("{time}", msg.formatDuration(lang, endRem))
                        .replace("{date}", plugin.getEndUnlockManager().formatUnlockDate(lang)));
            }
        }

        if (plugin.getEventManager().hasActiveEvents()) {
            String eventNames = plugin.getEventManager().formatActiveEvents(lang);
            String eventTime = msg.formatDuration(lang, plugin.getEventManager().getRemainingMillis());
            lines.add(msg.getRaw(lang, "join.line-weekend-event")
                    .replace("{events}", eventNames)
                    .replace("{time}", eventTime));
        } else {
            lines.add(msg.getRaw(lang, "join.line-weekend-none"));
        }

        player.sendMessage(msg.parse(String.join("\n", lines)));
    }
}
