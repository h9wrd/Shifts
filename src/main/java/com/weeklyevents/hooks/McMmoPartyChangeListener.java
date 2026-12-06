package com.weeklyevents.hooks;

import com.gmail.nossr50.datatypes.experience.XPGainReason;
import com.gmail.nossr50.datatypes.party.Party;
import com.gmail.nossr50.events.experience.McMMOPlayerXpGainEvent;
import com.gmail.nossr50.events.party.McMMOPartyChangeEvent;
import com.gmail.nossr50.events.party.McMMOPartyLevelUpEvent;
import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.model.EventType;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class McMmoPartyChangeListener implements Listener {
    private final ShiftsPlugin plugin;
    private final Map<UUID, String> cachedPartyNames = new ConcurrentHashMap<>();

    public McMmoPartyChangeListener(ShiftsPlugin plugin) {
        this.plugin = plugin;
        for (Player online : Bukkit.getOnlinePlayers()) {
            refreshCachedParty(online);
        }
    }

    private void refreshCachedParty(Player player) {
        if (player == null) {
            return;
        }
        String name = McMmoPartyHelper.getPartyName(player);
        if (name != null && !name.isBlank()) {
            cachedPartyNames.put(player.getUniqueId(), name);
        } else {
            cachedPartyNames.remove(player.getUniqueId());
        }
        if (plugin.getPartyStyleManager() != null) {
            plugin.getPartyStyleManager().applyTablistDisplayName(player);
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                refreshCachedParty(player);
            }
        }, 5L);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        cachedPartyNames.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        if (!plugin.getConfigManager().isChatPartyPrefixEnabled()) {
            return;
        }
        Player player = event.getPlayer();
        String partyName = cachedPartyNames.get(player.getUniqueId());
        if (partyName == null || partyName.isBlank()) {
            return;
        }

        // Renders party tag using the party's chosen color/gradient safely (escaping MiniMessage tags).
        Component prefix = plugin.getPartyStyleManager().buildChatPrefixComponent(partyName);

        ChatRenderer previous = event.renderer();
        event.renderer((source, sourceDisplayName, message, viewer) ->
                Component.empty()
                        .append(prefix)
                        .append(previous.render(source, sourceDisplayName, message, viewer)));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPartyRestrictedCommand(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        if (!raw.startsWith("/")) {
            return;
        }
        String[] parts = raw.substring(1).trim().split("\\s+");
        if (parts.length == 0) {
            return;
        }
        String root = parts[0].toLowerCase(Locale.ROOT);
        int colonIdx = root.indexOf(':');
        if (colonIdx >= 0) {
            root = root.substring(colonIdx + 1);
        }

        Player player = event.getPlayer();
        boolean zh = "zh".equalsIgnoreCase(plugin.getMessageManager().resolveLanguage(player));

        // Block /ptp and /party teleport (or /party tp)
        if (root.equals("ptp")
                || (root.equals("party") && parts.length >= 2
                && (parts[1].equalsIgnoreCase("teleport") || parts[1].equalsIgnoreCase("tp")))) {
            event.setCancelled(true);
            player.sendMessage(plugin.getMessageManager().parse(zh
                    ? "<#fca5a5>✦ 本服务器已禁用 mcMMO 队友传送功能。</#fca5a5>"
                    : "<#fca5a5>✦ mcMMO Party Teleport is disabled on this server.</#fca5a5>"));
            return;
        }

        // Block /party disband
        if (root.equals("party") && parts.length >= 2 && parts[1].equalsIgnoreCase("disband")) {
            event.setCancelled(true);
            player.sendMessage(plugin.getMessageManager().parse(zh
                    ? "<#fca5a5>✦ 本服务器已禁用解散队伍功能。如需离开请用 <white>/party quit</white> 或用 <white>/party owner</white> 转让队长。</#fca5a5>"
                    : "<#fca5a5>✦ Disbanding parties is disabled on this server. Use <white>/party quit</white> to leave or <white>/party owner</white> to transfer leadership.</#fca5a5>"));
            return;
        }

        // Refresh cached party names & party locator bar next tick after any /party command
        if (root.equals("party")) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    refreshCachedParty(online);
                }
                if (plugin.getPartyLocatorManager() != null) {
                    plugin.getPartyLocatorManager().refreshAllSoon();
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPartyChange(McMMOPartyChangeEvent event) {
        Player player = event.getPlayer();
        String oldParty = event.getOldParty();
        String newParty = event.getNewParty();
        if (player != null) {
            var uuid = player.getUniqueId();
            if (newParty != null && !newParty.isBlank()) {
                cachedPartyNames.put(uuid, newParty);
            } else {
                cachedPartyNames.remove(uuid);
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    refreshCachedParty(player);
                }
                if (plugin.getPartyLocatorManager() != null) {
                    plugin.getPartyLocatorManager().refreshAllSoon();
                }
            });
        }
        if (oldParty == null || oldParty.isBlank()) {
            return;
        }
        if (newParty != null && oldParty.equalsIgnoreCase(newParty)) {
            return;
        }
        if (player == null) {
            return;
        }
        var uuid = player.getUniqueId();
        String name = player.getName();
        // Run next tick after mcMMO finishes mutating its party roster
        Bukkit.getScheduler().runTask(plugin, () ->
                plugin.getSecurityCameraManager().handleMemberLeftParty(uuid, name, oldParty));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPartyLevelUp(McMMOPartyLevelUpEvent event) {
        Party party = event.getParty();
        if (party == null || party.getName() == null) {
            return;
        }
        String partyName = party.getName();
        int levelsChanged = Math.max(1, event.getLevelsChanged());
        // Run next tick so party.getLevel() reflects the finalized post-level-up value
        Bukkit.getScheduler().runTask(plugin, () -> {
            int newLevel = McMmoPartyHelper.getPartyLevel(partyName);
            int oldLevel = Math.max(1, newLevel - levelsChanged);
            if (plugin.getPartyStyleManager() != null) {
                plugin.getPartyStyleManager().handlePartyLevelUp(partyName, oldLevel, newLevel);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMcMmoXpGain(McMMOPlayerXpGainEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.MCMMO_SURGE)) {
            return;
        }
        float rawXp = event.getRawXpGained();
        if (rawXp <= 0f) {
            return;
        }
        XPGainReason reason = event.getXpGainReason();
        if (reason == XPGainReason.COMMAND || reason == XPGainReason.UNKNOWN) {
            return;
        }
        double mult = plugin.getConfigManager().getMcMmoSurgeMultiplier();
        if (mult <= 1.0) {
            return;
        }
        event.setRawXpGained((float) (rawXp * mult));
    }
}
