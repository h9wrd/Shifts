package com.weeklyevents.protection;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.data.DataManager;
import com.weeklyevents.grace.GracePeriodManager;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class NewbieProtectionManager implements Listener {
    private static final long JOIN_GREETING_DELAY_TICKS = 12L;
    private static final long AUTOSAVE_INTERVAL_MS = 30_000L;
    private static final long FEEDBACK_COOLDOWN_MS = 1_500L;

    private final ShiftsPlugin plugin;
    private final Map<UUID, ActiveState> activePlayers = new ConcurrentHashMap<>();
    private final Map<UUID, BossBar> activeBars = new ConcurrentHashMap<>();
    private final Map<UUID, Long> feedbackCooldowns = new ConcurrentHashMap<>();
    private BukkitTask tickTask;
    private long lastTickAtMs;
    private long lastSaveAtMs;

    private static final class ActiveState {
        long remainingMs;
        long totalDurationMs;

        ActiveState(long remainingMs, long totalDurationMs) {
            this.remainingMs = remainingMs;
            this.totalDurationMs = Math.max(1L, totalDurationMs);
        }
    }

    public NewbieProtectionManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public void initialize() {
        long now = System.currentTimeMillis();
        this.lastTickAtMs = now;
        this.lastSaveAtMs = now;

        for (Player player : Bukkit.getOnlinePlayers()) {
            loadOnlinePlayerState(player);
        }
        startTickTask();
    }

    public void shutdown() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        flushAllActiveToData();
        plugin.getDataManager().save();
        clearAllBars();
        activePlayers.clear();
        feedbackCooldowns.clear();
    }

    private void startTickTask() {
        if (tickTask != null) {
            tickTask.cancel();
        }
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        long elapsed = Math.max(0L, Math.min(5_000L, now - lastTickAtMs));
        lastTickAtMs = now;

        if (!plugin.getConfigManager().isNewbieProtectionEnabled()) {
            if (!activeBars.isEmpty()) {
                clearAllBars();
            }
            return;
        }

        boolean anyFinished = false;
        Iterator<Map.Entry<UUID, ActiveState>> it = activePlayers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ActiveState> entry = it.next();
            UUID uuid = entry.getKey();
            ActiveState state = entry.getValue();
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                continue;
            }

            state.remainingMs = Math.max(0L, state.remainingMs - elapsed);
            if (state.remainingMs <= 0L) {
                it.remove();
                hideBar(player);
                plugin.getDataManager().setNewbieRecord(uuid, 0L, state.totalDurationMs, false);
                plugin.getMessageManager().send(player, "newbie.expired");
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.0f);
                anyFinished = true;
            } else {
                updateBar(player, state);
            }
        }

        if (anyFinished || (now - lastSaveAtMs >= AUTOSAVE_INTERVAL_MS && !activePlayers.isEmpty())) {
            flushAllActiveToData();
            plugin.getDataManager().save();
            lastSaveAtMs = now;
        }
    }

    private void flushAllActiveToData() {
        DataManager data = plugin.getDataManager();
        for (Map.Entry<UUID, ActiveState> entry : activePlayers.entrySet()) {
            ActiveState state = entry.getValue();
            data.setNewbieRecord(entry.getKey(), state.remainingMs, state.totalDurationMs, false);
        }
    }

    private void loadOnlinePlayerState(Player player) {
        if (!plugin.getConfigManager().isNewbieProtectionEnabled()) {
            return;
        }
        UUID uuid = player.getUniqueId();
        DataManager data = plugin.getDataManager();
        if (!data.hasNewbieRecord(uuid)) {
            return;
        }
        long remaining = data.getNewbieRemainingMs(uuid);
        if (remaining <= 0L) {
            return;
        }
        long total = data.getNewbieTotalDurationMs(uuid, plugin.getConfigManager().getNewbieProtectionDurationMs());
        ActiveState state = new ActiveState(remaining, total);
        activePlayers.put(uuid, state);
        updateBar(player, state);
    }

    public boolean isProtected(UUID uuid) {
        if (!plugin.getConfigManager().isNewbieProtectionEnabled()) {
            return false;
        }
        ActiveState state = activePlayers.get(uuid);
        return state != null && state.remainingMs > 0L;
    }

    public long getRemainingMs(UUID uuid) {
        ActiveState state = activePlayers.get(uuid);
        if (state != null) {
            return Math.max(0L, state.remainingMs);
        }
        return plugin.getDataManager().getNewbieRemainingMs(uuid);
    }

    public int getActiveCount() {
        return activePlayers.size();
    }

    public boolean disableForPlayer(Player player) {
        if (!terminateProtection(player, true)) {
            return false;
        }
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
        return true;
    }

    public boolean forfeitByTampering(Player player) {
        if (player == null || !isProtected(player.getUniqueId())) {
            return false;
        }
        if (!terminateProtection(player, true)) {
            return false;
        }
        plugin.getMessageManager().send(player, "newbie.forfeited-tampering");
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.8f, 0.9f);
        return true;
    }

    private boolean terminateProtection(Player player, boolean disabledByPlayer) {
        UUID uuid = player.getUniqueId();
        ActiveState removed = activePlayers.remove(uuid);
        long existingRemaining = plugin.getDataManager().getNewbieRemainingMs(uuid);
        if (removed == null && existingRemaining <= 0L) {
            return false;
        }

        long total = removed != null
                ? removed.totalDurationMs
                : plugin.getDataManager().getNewbieTotalDurationMs(uuid, plugin.getConfigManager().getNewbieProtectionDurationMs());
        plugin.getDataManager().setNewbieRecord(uuid, 0L, total, disabledByPlayer);
        plugin.getDataManager().save();
        hideBar(player);
        return true;
    }

    public void grantProtection(UUID uuid, long durationMs) {
        long safeDuration = Math.max(60_000L, durationMs);
        plugin.getDataManager().setNewbieRecord(uuid, safeDuration, safeDuration, false);
        plugin.getDataManager().save();

        Player online = Bukkit.getPlayer(uuid);
        if (online != null && online.isOnline()) {
            ActiveState state = new ActiveState(safeDuration, safeDuration);
            activePlayers.put(uuid, state);
            updateBar(online, state);
            sendActivatedNotice(online, safeDuration);
        }
    }

    public void clearProtection(UUID uuid) {
        activePlayers.remove(uuid);
        long total = plugin.getDataManager().getNewbieTotalDurationMs(uuid, plugin.getConfigManager().getNewbieProtectionDurationMs());
        plugin.getDataManager().setNewbieRecord(uuid, 0L, total, false);
        plugin.getDataManager().save();
        Player online = Bukkit.getPlayer(uuid);
        if (online != null && online.isOnline()) {
            hideBar(online);
        }
    }

    private void sendActivatedNotice(Player player, long durationMs) {
        String lang = plugin.getMessageManager().resolveLanguage(player);
        String formatted = plugin.getMessageManager().formatDuration(lang, durationMs);
        plugin.getMessageManager().send(player, "newbie.activated", "{time}", formatted);
    }

    private void updateBar(Player player, ActiveState state) {
        String lang = plugin.getMessageManager().resolveLanguage(player);
        String formattedTime = plugin.getMessageManager().formatDuration(lang, state.remainingMs);
        Component title = plugin.getMessageManager().getForLang(lang, "newbie.bossbar", "{time}", formattedTime);
        float progress = Math.max(0.0f, Math.min(1.0f, (float) state.remainingMs / (float) state.totalDurationMs));

        BossBar bar = activeBars.get(player.getUniqueId());
        if (bar == null) {
            bar = BossBar.bossBar(title, progress, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
            activeBars.put(player.getUniqueId(), bar);
            player.showBossBar(bar);
        } else {
            bar.name(title);
            bar.progress(progress);
        }
    }

    private void hideBar(Player player) {
        BossBar bar = activeBars.remove(player.getUniqueId());
        if (bar != null) {
            player.hideBossBar(bar);
        }
    }

    private void clearAllBars() {
        for (Map.Entry<UUID, BossBar> entry : activeBars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && player.isOnline()) {
                player.hideBossBar(entry.getValue());
            }
        }
        activeBars.clear();
    }

    private void sendThrottledActionBar(Player recipient, String messageKey, String... replacements) {
        long now = System.currentTimeMillis();
        Long last = feedbackCooldowns.get(recipient.getUniqueId());
        if (last != null && now - last < FEEDBACK_COOLDOWN_MS) {
            return;
        }
        feedbackCooldowns.put(recipient.getUniqueId(), now);
        plugin.getMessageManager().sendActionBar(recipient, messageKey, replacements);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!plugin.getConfigManager().isNewbieProtectionEnabled()) {
            hideBar(player);
            return;
        }

        UUID uuid = player.getUniqueId();
        DataManager data = plugin.getDataManager();

        boolean firstGrant = false;
        long durationMs = plugin.getConfigManager().getNewbieProtectionDurationMs();

        if (!data.hasNewbieRecord(uuid)) {
            if (player.hasPlayedBefore()) {
                // Existing veteran before feature rollout: mark as already past newbie protection
                data.setNewbieRecord(uuid, 0L, durationMs, false);
                data.save();
                return;
            }
            data.setNewbieRecord(uuid, durationMs, durationMs, false);
            data.save();
            firstGrant = true;
        }

        long remaining = data.getNewbieRemainingMs(uuid);
        if (remaining <= 0L) {
            return;
        }

        long total = data.getNewbieTotalDurationMs(uuid, durationMs);
        ActiveState state = new ActiveState(remaining, total);
        activePlayers.put(uuid, state);

        boolean notify = firstGrant;
        // Wait 12 ticks so client locale resolves and greeting prints cleanly first
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            ActiveState current = activePlayers.get(uuid);
            if (current != null && current.remainingMs > 0L) {
                updateBar(player, current);
                if (notify) {
                    sendActivatedNotice(player, current.remainingMs);
                }
            }
        }, JOIN_GREETING_DELAY_TICKS);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        hideBar(player);
        feedbackCooldowns.remove(uuid);

        ActiveState state = activePlayers.remove(uuid);
        if (state != null) {
            plugin.getDataManager().setNewbieRecord(uuid, state.remainingMs, state.totalDurationMs, false);
            plugin.getDataManager().save();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!plugin.getConfigManager().isNewbieProtectionEnabled()
                || !plugin.getConfigManager().isNewbieProtectionDisablePvp()) {
            return;
        }
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = GracePeriodManager.resolvePlayerAttacker(event.getDamager());
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }

        if (isProtected(victim.getUniqueId())) {
            event.setCancelled(true);
            String lang = plugin.getMessageManager().resolveLanguage(attacker);
            String formatted = plugin.getMessageManager().formatDuration(lang, getRemainingMs(victim.getUniqueId()));
            sendThrottledActionBar(attacker, "newbie.pvp-blocked-target",
                    "{player}", victim.getName(),
                    "{time}", formatted);
            return;
        }

        if (isProtected(attacker.getUniqueId())) {
            event.setCancelled(true);
            String lang = plugin.getMessageManager().resolveLanguage(attacker);
            String formatted = plugin.getMessageManager().formatDuration(lang, getRemainingMs(attacker.getUniqueId()));
            sendThrottledActionBar(attacker, "newbie.pvp-blocked-self",
                    "{time}", formatted);
        }
    }
}
