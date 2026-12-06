package com.weeklyevents.hooks;

import com.weeklyevents.ShiftsPlugin;
import me.neznamy.tab.api.TabAPI;
import me.neznamy.tab.api.TabPlayer;
import me.neznamy.tab.api.event.EventBus;
import me.neznamy.tab.api.event.plugin.TabLoadEvent;
import me.neznamy.tab.api.placeholder.PlaceholderManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public class TabApiHook {
    private final ShiftsPlugin plugin;
    private final PlaceholderResolver resolver;

    public TabApiHook(ShiftsPlugin plugin, PlaceholderResolver resolver) {
        this.plugin = plugin;
        this.resolver = resolver;
    }

    public void register() {
        try {
            registerPlaceholders();
            EventBus eventBus = TabAPI.getInstance().getEventBus();
            if (eventBus != null) {
                eventBus.register(TabLoadEvent.class, event -> registerPlaceholders());
            }
            plugin.getLogger().info("Hooked into NEZNAMY TAB API.");
        } catch (Throwable t) {
            plugin.getLogger().warning("Failed to hook into TAB API: " + t.getMessage());
        }
    }

    private void registerPlaceholders() {
        PlaceholderManager pm = TabAPI.getInstance().getPlaceholderManager();
        if (pm == null) {
            return;
        }
        registerPrefixed(pm, "shifts");
    }

    private void registerPrefixed(PlaceholderManager pm, String prefix) {
        pm.registerPlayerPlaceholder("%" + prefix + "_current_event%", 1000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "current_event"));
        pm.registerPlayerPlaceholder("%" + prefix + "_status%", 1000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "status"));
        pm.registerPlayerPlaceholder("%" + prefix + "_time_remaining%", 1000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "time_remaining"));
        pm.registerPlayerPlaceholder("%" + prefix + "_grace_remaining%", 1000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "grace_remaining"));
        pm.registerPlayerPlaceholder("%" + prefix + "_grace_active%", 1000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "grace_active"));
        pm.registerPlayerPlaceholder("%" + prefix + "_end_remaining%", 1000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "end_remaining"));
        pm.registerPlayerPlaceholder("%" + prefix + "_end_locked%", 1000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "end_locked"));
        pm.registerPlayerPlaceholder("%" + prefix + "_end_status%", 1000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "end_status"));
        pm.registerPlayerPlaceholder("%" + prefix + "_end_date%", 5000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "end_date"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party%", 2000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party_prefix%", 2000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party_prefix"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party_tag%", 2000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party_tag"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party_prefix_colored%", 2000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party_prefix_colored"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party_tag_mm%", 2000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party_tag_mm"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party_color%", 2000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party_color"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party_level%", 2000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party_level"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party_max_player_cams%", 5000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party_max_player_cams"));
        pm.registerPlayerPlaceholder("%" + prefix + "_party_max_group_cams%", 5000,
                tabPlayer -> resolveForTabPlayer(tabPlayer, "party_max_group_cams"));
    }

    private String resolveForTabPlayer(TabPlayer tabPlayer, String key) {
        Player player = tabPlayer != null ? Bukkit.getPlayer(tabPlayer.getUniqueId()) : null;
        String value = resolver.resolve(player, key);
        return value != null ? value : "";
    }
}
