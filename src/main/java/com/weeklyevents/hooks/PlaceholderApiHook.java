package com.weeklyevents.hooks;

import com.weeklyevents.ShiftsPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class PlaceholderApiHook extends PlaceholderExpansion {
    private final ShiftsPlugin plugin;
    private final PlaceholderResolver resolver;
    private final String identifier;

    public PlaceholderApiHook(ShiftsPlugin plugin, PlaceholderResolver resolver, String identifier) {
        this.plugin = plugin;
        this.resolver = resolver;
        this.identifier = identifier;
    }

    @Override
    public @NotNull String getIdentifier() {
        return identifier;
    }

    @Override
    public @NotNull String getAuthor() {
        return "Shifts";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        return resolver.resolve(player, params);
    }
}
