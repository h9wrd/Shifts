package com.weeklyevents.world;

import com.weeklyevents.ShiftsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Enforces configured server-wide world gamerules (such as disabling the 1.21.6+ / 26.x
 * player Locator Bar across Overworld, Nether, and The End) on boot, world load, and reload.
 */
public class WorldRuleEnforcer implements Listener {
    private final ShiftsPlugin plugin;

    public WorldRuleEnforcer(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public void applyAllLoadedWorlds() {
        if (!plugin.getConfigManager().isDisableLocatorBar()) {
            return;
        }
        GameRule<Boolean> locatorBarRule = resolveLocatorBarGameRule();
        if (locatorBarRule == null) {
            plugin.getLogger().warning("Could not find locator_bar gamerule on this server version; skipping locator bar enforcement.");
            return;
        }
        List<String> updated = new ArrayList<>();
        for (World world : Bukkit.getWorlds()) {
            if (applyToWorld(world, locatorBarRule)) {
                updated.add(world.getName());
            }
        }
        if (!updated.isEmpty()) {
            plugin.getLogger().info("Disabled locator_bar gamerule in world(s): " + String.join(", ", updated));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldLoad(WorldLoadEvent event) {
        if (!plugin.getConfigManager().isDisableLocatorBar()) {
            return;
        }
        GameRule<Boolean> locatorBarRule = resolveLocatorBarGameRule();
        if (locatorBarRule == null) {
            return;
        }
        World world = event.getWorld();
        if (applyToWorld(world, locatorBarRule)) {
            plugin.getLogger().info("Disabled locator_bar gamerule in loaded world: " + world.getName());
        }
    }

    private boolean applyToWorld(World world, GameRule<Boolean> locatorBarRule) {
        if (world == null || locatorBarRule == null) {
            return false;
        }
        World.Environment env = world.getEnvironment();
        if (env != World.Environment.NORMAL
                && env != World.Environment.NETHER
                && env != World.Environment.THE_END) {
            return false;
        }
        Boolean current = world.getGameRuleValue(locatorBarRule);
        if (Boolean.FALSE.equals(current)) {
            return false;
        }
        return world.setGameRule(locatorBarRule, false);
    }

    @SuppressWarnings("unchecked")
    private GameRule<Boolean> resolveLocatorBarGameRule() {
        // 1. Paper 1.21.11+ / 26.3 registry key ("locator_bar")
        try {
            GameRule<?> rule = GameRule.getByName("locator_bar");
            if (rule != null && rule.getType() == Boolean.class) {
                return (GameRule<Boolean>) rule;
            }
        } catch (Throwable ignored) {
        }
        // 2. Direct field reflection on org.bukkit.GameRule.LOCATOR_BAR (Paper 1.21.6+)
        try {
            Object fieldVal = GameRule.class.getField("LOCATOR_BAR").get(null);
            if (fieldVal instanceof GameRule<?> gr && gr.getType() == Boolean.class) {
                return (GameRule<Boolean>) gr;
            }
        } catch (Throwable ignored) {
        }
        // 3. Minecraft 1.21.6–1.21.10 camelCase gamerule name ("locatorBar")
        try {
            GameRule<?> rule = GameRule.getByName("locatorBar");
            if (rule != null && rule.getType() == Boolean.class) {
                return (GameRule<Boolean>) rule;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
