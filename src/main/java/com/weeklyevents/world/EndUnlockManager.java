package com.weeklyevents.world;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.data.DataManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.scheduler.BukkitTask;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages the independent scheduled unlock of The End dimension (e.g. Friday, December 4, 2026),
 * completely decoupled from the initial Grace Period (which only locks The Nether).
 */
public class EndUnlockManager implements Listener {
    private static final DateTimeFormatter EN_DATE_FMT = DateTimeFormatter.ofPattern("EEE, MMM d HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter ZH_DATE_FMT = DateTimeFormatter.ofPattern("M月d日 (E) HH:mm", Locale.SIMPLIFIED_CHINESE);

    private final ShiftsPlugin plugin;
    private final Map<UUID, Long> feedbackCooldowns = new ConcurrentHashMap<>();
    private BukkitTask monitorTask;

    public EndUnlockManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public void initialize() {
        checkUnlockTransition();
        startMonitorTask();
        if (isEndLocked()) {
            long rem = getRemainingMillis();
            plugin.getLogger().info("The End is locked until "
                    + plugin.getConfigManager().getEndUnlockAtRaw()
                    + " (" + plugin.getConfigManager().getTimezone() + "; "
                    + (rem > 0L ? plugin.getMessageManager().formatDuration("en", rem) + " remaining" : "manual lock")
                    + ").");
        } else {
            plugin.getLogger().info("The End dimension is unlocked.");
        }
    }

    public void reload() {
        DataManager data = plugin.getDataManager();
        if (isEndLocked() && data.isEndUnlockAnnounced()) {
            data.setEndUnlockAnnounced(false);
            data.save();
        }
        checkUnlockTransition();
    }

    public void shutdown() {
        if (monitorTask != null) {
            monitorTask.cancel();
            monitorTask = null;
        }
    }

    private void startMonitorTask() {
        if (monitorTask != null) {
            monitorTask.cancel();
        }
        monitorTask = Bukkit.getScheduler().runTaskTimer(plugin, this::checkUnlockTransition, 100L, 100L);
    }

    private synchronized void checkUnlockTransition() {
        if (!plugin.getConfigManager().isEndUnlockEnabled()) {
            return;
        }
        DataManager data = plugin.getDataManager();
        if (isEndLocked()) {
            return;
        }
        if (!data.isEndUnlockAnnounced()) {
            data.setEndUnlockAnnounced(true);
            data.save();
            broadcastUnlock();
        }
    }

    public boolean isEndLocked() {
        if (!plugin.getConfigManager().isEndUnlockEnabled()) {
            return false;
        }
        String override = plugin.getDataManager().getEndUnlockOverride();
        if ("unlocked".equalsIgnoreCase(override)) {
            return false;
        }
        if ("locked".equalsIgnoreCase(override)) {
            return true;
        }
        return System.currentTimeMillis() < getUnlockEpochMs();
    }

    public boolean isManuallyLocked() {
        return "locked".equalsIgnoreCase(plugin.getDataManager().getEndUnlockOverride());
    }

    public boolean isManuallyUnlocked() {
        return "unlocked".equalsIgnoreCase(plugin.getDataManager().getEndUnlockOverride());
    }

    public long getUnlockEpochMs() {
        return plugin.getConfigManager().getEndUnlockEpochMillis();
    }

    public long getRemainingMillis() {
        if (!isEndLocked()) {
            return 0L;
        }
        return Math.max(0L, getUnlockEpochMs() - System.currentTimeMillis());
    }

    public String formatUnlockDate(String lang) {
        ZonedDateTime target = plugin.getConfigManager().getEndUnlockZonedDateTime();
        return "zh".equalsIgnoreCase(lang) ? target.format(ZH_DATE_FMT) : target.format(EN_DATE_FMT);
    }

    public String formatRemainingOrState(String lang) {
        if (!isEndLocked()) {
            return plugin.getMessageManager().getPlainForLang(lang, "end.unlocked-short");
        }
        long rem = getRemainingMillis();
        if (rem > 0L) {
            return plugin.getMessageManager().formatDuration(lang, rem);
        }
        return plugin.getMessageManager().getPlainForLang(lang, "end.locked-short");
    }

    public synchronized void forceUnlock(boolean broadcast) {
        DataManager data = plugin.getDataManager();
        boolean wasLocked = isEndLocked();
        data.setEndUnlockOverride("unlocked");
        data.setEndUnlockAnnounced(true);
        data.save();
        if (broadcast && wasLocked) {
            broadcastUnlock();
        }
        plugin.getLogger().info("The End dimension was force-unlocked by an administrator.");
    }

    public synchronized void forceLock() {
        DataManager data = plugin.getDataManager();
        data.setEndUnlockOverride("locked");
        data.setEndUnlockAnnounced(false);
        data.save();
        plugin.getLogger().info("The End dimension was manually locked by an administrator.");
    }

    public synchronized void resetSchedule() {
        DataManager data = plugin.getDataManager();
        data.setEndUnlockOverride("none");
        if (System.currentTimeMillis() < getUnlockEpochMs()) {
            data.setEndUnlockAnnounced(false);
        }
        data.save();
        checkUnlockTransition();
        plugin.getLogger().info("The End unlock schedule was reset to config ("
                + plugin.getConfigManager().getEndUnlockAtRaw() + ").");
    }

    private void broadcastUnlock() {
        plugin.getMessageManager().broadcast("end.unlocked");
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.85f, 1.0f);
            player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.45f, 1.15f);
        }
        if (plugin.getDiscordWebhookService() != null) {
            plugin.getDiscordWebhookService().sendEndUnlocked();
        }
        plugin.getLogger().info("The End dimension has unlocked!");
    }

    private void sendThrottledBlockedActionBar(Player player) {
        if (player == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = feedbackCooldowns.get(player.getUniqueId());
        if (last != null && now - last < 1500L) {
            return;
        }
        feedbackCooldowns.put(player.getUniqueId(), now);
        String lang = plugin.getMessageManager().resolveLanguage(player);
        long rem = getRemainingMillis();
        if (rem > 0L) {
            plugin.getMessageManager().sendActionBar(player, "end.portal-blocked",
                    "{date}", formatUnlockDate(lang),
                    "{time}", plugin.getMessageManager().formatDuration(lang, rem));
        } else {
            plugin.getMessageManager().sendActionBar(player, "end.portal-blocked-manual");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent event) {
        if (!isEndLocked()) {
            return;
        }
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        World targetWorld = event.getTo() != null ? event.getTo().getWorld() : null;
        boolean targetEnd = targetWorld != null && targetWorld.getEnvironment() == World.Environment.THE_END;
        boolean causeEnd = cause == PlayerTeleportEvent.TeleportCause.END_PORTAL
                || cause == PlayerTeleportEvent.TeleportCause.END_GATEWAY;

        if (targetEnd || causeEnd) {
            event.setCancelled(true);
            sendThrottledBlockedActionBar(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (!isEndLocked()) {
            return;
        }
        Location to = event.getTo();
        World targetWorld = to != null ? to.getWorld() : null;
        if (targetWorld == null || targetWorld.getEnvironment() != World.Environment.THE_END) {
            return;
        }
        Player player = event.getPlayer();
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND
                && player.hasPermission("shifts.admin")) {
            return;
        }
        event.setCancelled(true);
        sendThrottledBlockedActionBar(player);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPortalEnter(EntityPortalEnterEvent event) {
        if (!isEndLocked()) {
            return;
        }
        Material blockType = event.getLocation().getBlock().getType();
        if (blockType != Material.END_PORTAL && blockType != Material.END_GATEWAY) {
            return;
        }
        if (event.getEntity() instanceof EnderPearl pearl) {
            if (pearl.getShooter() instanceof Player shooter) {
                sendThrottledBlockedActionBar(shooter);
            }
            pearl.remove();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        if (!isEndLocked()) {
            return;
        }
        World targetWorld = event.getTo() != null ? event.getTo().getWorld() : null;
        Material fromType = event.getFrom().getBlock().getType();
        boolean targetEnd = (targetWorld != null && targetWorld.getEnvironment() == World.Environment.THE_END)
                || (targetWorld == null && (fromType == Material.END_PORTAL || fromType == Material.END_GATEWAY));
        if (!targetEnd) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof EnderPearl pearl) {
            event.setCancelled(true);
            if (pearl.getShooter() instanceof Player shooter) {
                sendThrottledBlockedActionBar(shooter);
            }
            pearl.remove();
            return;
        }
        for (Entity passenger : entity.getPassengers()) {
            if (passenger instanceof Player rider) {
                event.setCancelled(true);
                sendThrottledBlockedActionBar(rider);
                return;
            }
        }
    }
}
