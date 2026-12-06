package com.weeklyevents.events.handlers;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.model.EventType;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.UUID;

public class LifestealHandler implements Listener {
    private static final double BASE_HEALTH = 20.0;

    private final ShiftsPlugin plugin;
    private final NamespacedKey modifierKey;

    public LifestealHandler(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.modifierKey = new NamespacedKey(plugin, "lifesteal_modifier");
    }

    public void applySavedModifier(Player player) {
        double mod = plugin.getDataManager().getLifestealModifier(player.getUniqueId());
        mod = clampModifier(mod);
        AttributeInstance attr = player.getAttribute(Attribute.MAX_HEALTH);
        if (attr == null) {
            return;
        }
        attr.removeModifier(modifierKey);
        if (Math.abs(mod) > 0.0001) {
            attr.addModifier(new AttributeModifier(
                    modifierKey,
                    mod,
                    AttributeModifier.Operation.ADD_NUMBER
            ));
        }
        double max = attr.getValue();
        if (player.getHealth() > max) {
            player.setHealth(max);
        }
    }

    public double getModifier(UUID uuid) {
        return clampModifier(plugin.getDataManager().getLifestealModifier(uuid));
    }

    public double getTargetMaxHealth(UUID uuid) {
        return BASE_HEALTH + getModifier(uuid);
    }

    public void setTargetMaxHealth(UUID uuid, double targetHealth) {
        double cap = plugin.getConfigManager().getLifestealMaxHealthCap();
        double floor = plugin.getConfigManager().getLifestealMinHealthFloor();
        double clamped = Math.max(floor, Math.min(cap, targetHealth));
        double mod = clamped - BASE_HEALTH;
        plugin.getDataManager().setLifestealModifier(uuid, mod);
        plugin.getDataManager().save();

        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            applySavedModifier(online);
        }
    }

    public void reset(UUID uuid) {
        plugin.getDataManager().setLifestealModifier(uuid, 0.0);
        plugin.getDataManager().save();
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            applySavedModifier(online);
        }
    }

    public double recoverHearts(UUID uuid, double heartsToRecover) {
        double current = getTargetMaxHealth(uuid);
        double cap = plugin.getConfigManager().getLifestealMaxHealthCap();
        double target = Math.min(cap, current + Math.max(0.5, heartsToRecover) * 2.0);
        setTargetMaxHealth(uuid, target);
        return getTargetMaxHealth(uuid);
    }

    private double clampModifier(double mod) {
        double maxMod = plugin.getConfigManager().getLifestealMaxHealthCap() - BASE_HEALTH;
        double minMod = plugin.getConfigManager().getLifestealMinHealthFloor() - BASE_HEALTH;
        return Math.max(minMod, Math.min(maxMod, mod));
    }

    private String formatHearts(double health) {
        double hearts = health / 2.0;
        if (Math.abs(hearts - Math.rint(hearts)) < 0.01) {
            return String.valueOf((int) Math.rint(hearts));
        }
        return String.format("%.1f", hearts);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (!plugin.getEventManager().isEventActive(EventType.LIFESTEAL)) {
            return;
        }
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }

        double delta = plugin.getConfigManager().getLifestealHealthDelta();
        double cap = plugin.getConfigManager().getLifestealMaxHealthCap();
        double floor = plugin.getConfigManager().getLifestealMinHealthFloor();

        double victimCurrent = getTargetMaxHealth(victim.getUniqueId());
        double killerCurrent = getTargetMaxHealth(killer.getUniqueId());

        if (victimCurrent <= floor + 0.001) {
            plugin.getMessageManager().send(killer, "lifesteal.floor-reached");
            return;
        }
        if (killerCurrent >= cap - 0.001) {
            plugin.getMessageManager().send(killer, "lifesteal.cap-reached");
            return;
        }

        double newVictimHealth = Math.max(floor, victimCurrent - delta);
        double newKillerHealth = Math.min(cap, killerCurrent + delta);

        plugin.getDataManager().setLifestealModifier(victim.getUniqueId(), newVictimHealth - BASE_HEALTH);
        plugin.getDataManager().setLifestealModifier(killer.getUniqueId(), newKillerHealth - BASE_HEALTH);
        applySavedModifier(killer);

        plugin.getMessageManager().send(victim, "lifesteal.lost",
                "{hearts}", formatHearts(newVictimHealth));
        plugin.getMessageManager().send(killer, "lifesteal.gained",
                "{hearts}", formatHearts(newKillerHealth));

        plugin.getDataManager().save();
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        applySavedModifier(event.getPlayer());
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                applySavedModifier(player);
            }
        }, 1L);
    }
}
