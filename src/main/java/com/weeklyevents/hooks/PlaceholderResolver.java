package com.weeklyevents.hooks;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.i18n.MessageManager;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

public class PlaceholderResolver {
    private final ShiftsPlugin plugin;

    public PlaceholderResolver(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public String resolve(OfflinePlayer offlinePlayer, String identifier) {
        String lang = plugin.getConfigManager().getDefaultLanguage();
        if (offlinePlayer instanceof Player online) {
            lang = plugin.getMessageManager().resolveLanguage(online);
        } else if (offlinePlayer != null) {
            String saved = plugin.getDataManager().getPlayerLanguage(offlinePlayer.getUniqueId());
            if ("zh".equalsIgnoreCase(saved) || "en".equalsIgnoreCase(saved)) {
                lang = saved.toLowerCase();
            }
        }

        MessageManager msg = plugin.getMessageManager();
        return switch (identifier.toLowerCase()) {
            case "current_event" -> plugin.getEventManager().hasActiveEvents()
                    ? plugin.getEventManager().formatActiveEvents(lang)
                    : msg.getPlainForLang(lang, "common.none");
            case "status" -> plugin.getEventManager().hasActiveEvents()
                    ? msg.getPlainForLang(lang, "common.active")
                    : msg.getPlainForLang(lang, "common.inactive");
            case "time_remaining" -> plugin.getEventManager().hasActiveEvents()
                    ? msg.formatDuration(lang, plugin.getEventManager().getRemainingMillis())
                    : msg.getPlainForLang(lang, "common.none");
            case "grace_remaining" -> plugin.getGracePeriodManager().isActive()
                    ? msg.formatDuration(lang, plugin.getGracePeriodManager().getRemainingMillis())
                    : msg.getPlainForLang(lang, "common.none");
            case "grace_active" -> String.valueOf(plugin.getGracePeriodManager().isActive());
            case "end_remaining" -> plugin.getEndUnlockManager().formatRemainingOrState(lang);
            case "end_locked" -> String.valueOf(plugin.getEndUnlockManager().isEndLocked());
            case "end_status" -> {
                var endMgr = plugin.getEndUnlockManager();
                if (!endMgr.isEndLocked()) {
                    yield msg.getPlainForLang(lang, "end.unlocked-short");
                }
                long rem = endMgr.getRemainingMillis();
                yield rem > 0L
                        ? msg.getPlainForLang(lang, "end.status-locked", "{time}", msg.formatDuration(lang, rem))
                        : msg.getPlainForLang(lang, "end.locked-short");
            }
            case "end_date" -> plugin.getEndUnlockManager().formatUnlockDate(lang);
            case "newbie_active" -> offlinePlayer != null
                    ? String.valueOf(plugin.getNewbieProtectionManager().isProtected(offlinePlayer.getUniqueId()))
                    : "false";
            case "newbie_remaining" -> offlinePlayer != null
                    && plugin.getNewbieProtectionManager().isProtected(offlinePlayer.getUniqueId())
                    ? msg.formatDuration(lang, plugin.getNewbieProtectionManager().getRemainingMs(offlinePlayer.getUniqueId()))
                    : msg.getPlainForLang(lang, "common.none");
            case "party" -> {
                String p = resolvePartyName(offlinePlayer);
                yield p != null ? p : "";
            }
            case "party_prefix" -> {
                String p = resolvePartyName(offlinePlayer);
                yield p != null ? "[" + p + "] " : "";
            }
            case "party_tag" -> {
                String p = resolvePartyName(offlinePlayer);
                yield p != null ? plugin.getPartyStyleManager().buildLegacyColoredTag(p) : "";
            }
            case "party_prefix_colored" -> {
                String p = resolvePartyName(offlinePlayer);
                yield p != null ? plugin.getPartyStyleManager().buildLegacyColoredPrefix(p) : "";
            }
            case "party_tag_mm" -> {
                String p = resolvePartyName(offlinePlayer);
                yield p != null ? plugin.getPartyStyleManager().formatMiniMessageTag(p) : "";
            }
            case "party_color" -> {
                String p = resolvePartyName(offlinePlayer);
                yield p != null ? plugin.getPartyStyleManager().getPrimaryHexForParty(p) : "";
            }
            case "party_level" -> {
                String p = resolvePartyName(offlinePlayer);
                yield p != null ? String.valueOf(plugin.getPartyStyleManager().getPartyLevel(p)) : "0";
            }
            case "party_max_player_cams" -> {
                String p = resolvePartyName(offlinePlayer);
                yield String.valueOf(plugin.getPartyStyleManager().getMaxCamerasPerPlayer(p));
            }
            case "party_max_group_cams" -> {
                String p = resolvePartyName(offlinePlayer);
                yield String.valueOf(plugin.getPartyStyleManager().getMaxCamerasPerGroup(p));
            }
            case "territory" -> offlinePlayer instanceof Player online
                    ? plugin.getSecurityCameraManager().getVisibleTerritoryPlain(online)
                    : "";
            default -> null;
        };
    }

    private String resolvePartyName(OfflinePlayer offlinePlayer) {
        if (offlinePlayer == null) {
            return null;
        }
        if (offlinePlayer instanceof Player online) {
            return McMmoPartyHelper.getPartyName(online);
        }
        var party = McMmoPartyHelper.getPartyOfMember(offlinePlayer.getUniqueId());
        return party != null ? party.getName() : null;
    }
}
