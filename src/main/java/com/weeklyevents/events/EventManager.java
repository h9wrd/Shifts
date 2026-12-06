package com.weeklyevents.events;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.data.DataManager;
import com.weeklyevents.model.EventType;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class EventManager {
    private static final long MILLIS_PER_HOUR = 3_600_000L;
    private static final long CHECKPOINT_INTERVAL_MS = 30_000L;

    public static final class DebugScheduleConfig {
        private final long anchorEpochMs;
        private final long intervalMs;
        private final long durationMs;
        private long lastTriggeredCycle = Long.MIN_VALUE;
        private long lastTriggeredEpochMs = 0L;
        private int triggerCount = 0;

        public DebugScheduleConfig(long anchorEpochMs, long intervalMs, long durationMs) {
            this.anchorEpochMs = anchorEpochMs;
            this.intervalMs = intervalMs;
            this.durationMs = durationMs;
        }

        public long getAnchorEpochMs() { return anchorEpochMs; }
        public long getIntervalMs() { return intervalMs; }
        public long getDurationMs() { return durationMs; }
        public long getLastTriggeredCycle() { return lastTriggeredCycle; }
        public long getLastTriggeredEpochMs() { return lastTriggeredEpochMs; }
        public int getTriggerCount() { return triggerCount; }

        public long getNextTriggerEpochMs(long nowMs) {
            if (nowMs < anchorEpochMs) {
                return anchorEpochMs;
            }
            long currentCycle = (nowMs - anchorEpochMs) / intervalMs;
            if (lastTriggeredCycle < currentCycle) {
                long cycleStart = anchorEpochMs + currentCycle * intervalMs;
                if (nowMs < cycleStart + durationMs) {
                    return cycleStart;
                }
            }
            return anchorEpochMs + (currentCycle + 1L) * intervalMs;
        }
    }

    private final ShiftsPlugin plugin;
    private final RouletteAnimation rouletteAnimation;
    private final Set<EventType> activeEvents = EnumSet.noneOf(EventType.class);
    private BukkitTask schedulerTask;

    // Server active-uptime tracking for manual shifts & wall-clock end tracking for scheduled daily shifts
    private volatile long activeRemainingBaselineMs = 0L;
    private volatile long sessionResumeEpochMs = 0L;
    private volatile long lastCheckpointEpochMs = 0L;
    private volatile boolean activeShiftIsDebug = false;
    private volatile boolean activeShiftIsScheduled = false;
    private volatile long activeScheduledEndEpochMs = 0L;

    // In-memory admin debug schedule override (never persisted across restarts)
    private volatile DebugScheduleConfig debugSchedule = null;

    public EventManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.rouletteAnimation = new RouletteAnimation(plugin);
    }

    public RouletteAnimation getRouletteAnimation() {
        return rouletteAnimation;
    }

    public void initialize() {
        DataManager data = plugin.getDataManager();
        activeEvents.clear();
        activeShiftIsDebug = false;
        activeShiftIsScheduled = false;
        activeScheduledEndEpochMs = 0L;

        List<String> savedIds = data.getActiveEventIds();
        long now = System.currentTimeMillis();

        if (!savedIds.isEmpty()) {
            boolean savedScheduled = data.isEventScheduled();
            long savedEnd = data.getEventEndTime();
            long savedRem;
            if (savedScheduled && savedEnd > 0L) {
                savedRem = Math.max(0L, savedEnd - now);
            } else {
                savedRem = data.getEventRemainingMillis();
                if (savedRem < 0L) {
                    // Legacy migration from wall-clock end-time
                    savedRem = Math.max(0L, savedEnd - now);
                    data.setEventRemainingMillis(savedRem);
                    data.save();
                }
            }
            if (savedRem > 0L) {
                for (String id : savedIds) {
                    EventType.fromId(id).ifPresent(activeEvents::add);
                }
                this.activeShiftIsScheduled = savedScheduled && savedEnd > 0L;
                this.activeScheduledEndEpochMs = this.activeShiftIsScheduled ? savedEnd : 0L;
                this.activeRemainingBaselineMs = savedRem;
                this.sessionResumeEpochMs = now;
                this.lastCheckpointEpochMs = now;
                plugin.getLogger().info("Resumed active event(s): " + savedIds + " (" +
                        plugin.getMessageManager().formatDuration("en", savedRem)
                        + (this.activeShiftIsScheduled ? " remaining until daily reset)." : " server active time remaining)."));
            } else {
                plugin.getLogger().info("Previously active event(s) had 0 remaining time; running cleanup.");
                cleanupExpiredAfterReboot(savedIds);
            }
        }

        startScheduler();
    }

    private void cleanupExpiredAfterReboot(List<String> expiredIds) {
        this.activeRemainingBaselineMs = 0L;
        this.sessionResumeEpochMs = 0L;
        this.activeShiftIsScheduled = false;
        this.activeScheduledEndEpochMs = 0L;
        DataManager data = plugin.getDataManager();
        data.setPreviousEventIds(expiredIds);
        data.setActiveEventIds(List.of());
        data.setEventStartTime(0L);
        data.setEventEndTime(0L);
        data.setEventRemainingMillis(0L);
        data.setEventScheduled(false);
        data.save();

        if (plugin.getBonusShiftsHandler() != null) {
            plugin.getBonusShiftsHandler().syncAllOnlinePlayers();
        }

        Set<EventType> expired = EnumSet.noneOf(EventType.class);
        for (String id : expiredIds) {
            EventType.fromId(id).ifPresent(expired::add);
        }
        if (!expired.isEmpty()) {
            plugin.getDiscordWebhookService().sendShiftEnded(
                    expired, getNextScheduledTrigger().toInstant().getEpochSecond());
        }
    }

    public void shutdown() {
        checkpointActiveTime(true);
        if (schedulerTask != null) {
            schedulerTask.cancel();
            schedulerTask = null;
        }
        rouletteAnimation.cancel();
    }

    private synchronized void checkpointActiveTime(boolean saveToDisk) {
        if (activeEvents.isEmpty() || activeShiftIsDebug) {
            return;
        }
        long remaining = getRemainingMillis();
        long now = System.currentTimeMillis();
        this.activeRemainingBaselineMs = remaining;
        this.sessionResumeEpochMs = now;
        this.lastCheckpointEpochMs = now;
        DataManager data = plugin.getDataManager();
        data.setEventRemainingMillis(remaining);
        if (activeShiftIsScheduled && activeScheduledEndEpochMs > 0L) {
            data.setEventEndTime(activeScheduledEndEpochMs);
        } else {
            data.setEventEndTime(now + remaining);
        }
        if (saveToDisk) {
            data.save();
        }
    }

    private void startScheduler() {
        if (schedulerTask != null) {
            schedulerTask.cancel();
        }
        // Tick every 0.5s (10 ticks) in debug schedule mode for sub-second accuracy; otherwise configured interval (min 5s)
        long periodTicks = debugSchedule != null
                ? 10L
                : Math.max(100L, plugin.getConfigManager().getCheckIntervalSeconds() * 20L);
        long initialDelay = debugSchedule != null ? 1L : 100L;
        schedulerTask = Bukkit.getScheduler().runTaskTimer(plugin, this::safeTickScheduler, initialDelay, periodTicks);
    }

    public void reloadScheduler() {
        startScheduler();
    }

    // --- Admin Debug Schedule Controls ---

    public DebugScheduleConfig getDebugSchedule() {
        return debugSchedule;
    }

    public boolean isDebugScheduleActive() {
        return debugSchedule != null;
    }

    /**
     * Starts an in-memory admin debug schedule. Stops any currently active event or roulette so the
     * test schedule is never silently blocked by a running 48h shift.
     *
     * @return formatted name of any active event that was cleared, or null if none was active.
     */
    public String startDebugSchedule(long anchorEpochMs, long intervalSeconds, long durationSeconds) {
        String clearedEvent = null;
        if (rouletteAnimation.isRunning()) {
            rouletteAnimation.cancel();
        }
        if (!activeEvents.isEmpty()) {
            clearedEvent = formatActiveEvents("en");
            stopActiveEvents(false);
        }

        long clampedIntervalMs = Math.max(20L, Math.min(86_400L, intervalSeconds)) * 1000L;
        long clampedDurationMs = Math.max(10_000L, Math.min(clampedIntervalMs, durationSeconds * 1000L));
        this.debugSchedule = new DebugScheduleConfig(anchorEpochMs, clampedIntervalMs, clampedDurationMs);
        startScheduler();
        plugin.getLogger().info("[DebugSchedule] Armed: anchor=" + Instant.ofEpochMilli(anchorEpochMs)
                .atZone(plugin.getConfigManager().getTimezone())
                + ", interval=" + (clampedIntervalMs / 1000L) + "s, duration=" + (clampedDurationMs / 1000L) + "s"
                + (clearedEvent != null ? " (cleared active event: " + clearedEvent + ")" : ""));
        return clearedEvent;
    }

    public void stopDebugSchedule() {
        this.debugSchedule = null;
        if (rouletteAnimation.isRunning()) {
            rouletteAnimation.cancel();
        }
        if (activeShiftIsDebug && !activeEvents.isEmpty()) {
            stopActiveEvents(false);
        }
        startScheduler();
        plugin.getLogger().info("[DebugSchedule] Stopped — restored normal production schedule.");
    }

    private void safeTickScheduler() {
        try {
            tickScheduler();
        } catch (Throwable t) {
            plugin.getLogger().severe("Error in EventManager scheduler tick: " + t.getMessage());
            t.printStackTrace();
        }
    }

    private void tickScheduler() {
        long now = System.currentTimeMillis();
        DebugScheduleConfig dbg = this.debugSchedule;

        // 1. Check active event expiration (based on server active uptime)
        if (!activeEvents.isEmpty()) {
            if (getRemainingMillis() <= 0L) {
                stopActiveEvents(true);
                // Fall through so a due debug cycle can trigger immediately on the same tick
            } else {
                if (!activeShiftIsDebug && (now - lastCheckpointEpochMs) >= CHECKPOINT_INTERVAL_MS) {
                    checkpointActiveTime(true);
                }
                // In debug schedule mode, if the next cycle's exact start time has arrived while a previous
                // debug shift is still active (e.g., durationSec close to intervalSec + roulette time),
                // end the previous debug shift cleanly so the new cycle triggers on time.
                if (dbg != null && activeShiftIsDebug && now >= dbg.anchorEpochMs) {
                    long cycleIndex = (now - dbg.anchorEpochMs) / dbg.intervalMs;
                    if (dbg.lastTriggeredCycle < cycleIndex) {
                        plugin.getLogger().info("[DebugSchedule] Next cycle #" + (cycleIndex + 1L)
                                + " arrived — ending previous debug shift cleanly.");
                        stopActiveEvents(true);
                    } else {
                        return;
                    }
                } else {
                    return;
                }
            }
        }

        if (rouletteAnimation.isRunning()) {
            return;
        }

        // 2. Admin Debug Schedule Override (tests exact scheduled trigger & expiry pipeline per minute/interval)
        if (dbg != null) {
            if (now < dbg.anchorEpochMs) {
                return;
            }
            long cycleIndex = (now - dbg.anchorEpochMs) / dbg.intervalMs;
            long cycleStart = dbg.anchorEpochMs + cycleIndex * dbg.intervalMs;
            long cycleWindowEnd = cycleStart + dbg.durationMs;
            if (now >= cycleStart && now < cycleWindowEnd && dbg.lastTriggeredCycle < cycleIndex) {
                dbg.lastTriggeredCycle = cycleIndex;
                dbg.lastTriggeredEpochMs = now;
                dbg.triggerCount++;
                int online = Bukkit.getOnlinePlayers().size();
                plugin.getLogger().info("[DebugSchedule] Triggering cycle #" + dbg.triggerCount
                        + " (index " + cycleIndex + ", online=" + online
                        + ", duration=" + (dbg.durationMs / 1000L) + "s)");
                triggerScheduledShift(dbg.durationMs, 0L, true);
            }
            return;
        }

        // 3. Do not start scheduled daily events before the first player has ever joined (e.g. during Chunky pregen).
        //    Once Grace Period is active (first player joined), Daily Shifts ARE allowed to run alongside Grace!
        if (plugin.getGracePeriodManager().isPendingFirstJoin()) {
            return;
        }

        // 4. Production schedule: Daily at 00:00 -> next day 00:00 (24h wall-clock cycle in configured timezone)
        ZoneId zone = plugin.getConfigManager().getTimezone();
        ZonedDateTime nowZoned = ZonedDateTime.now(zone);
        ZonedDateTime todayStart = getMostRecentDayStart(nowZoned);
        int durationHours = plugin.getConfigManager().getEventDurationHours();
        ZonedDateTime windowEnd = todayStart.plusHours(durationHours);

        if (!nowZoned.isBefore(todayStart) && nowZoned.isBefore(windowEnd)) {
            long triggerKey = todayStart.toInstant().toEpochMilli();
            if (plugin.getDataManager().getLastDailyTriggerKey() != triggerKey) {
                long remainingWindowMs = windowEnd.toInstant().toEpochMilli() - now;
                if (remainingWindowMs >= 60_000L) {
                    long maxDurationMs = (long) durationHours * MILLIS_PER_HOUR;
                    long durationMs = Math.min(remainingWindowMs, maxDurationMs);
                    triggerScheduledShift(durationMs, triggerKey, false);
                }
            }
        }
    }

    public ZonedDateTime getMostRecentDayStart(ZonedDateTime nowZoned) {
        LocalDate today = nowZoned.toLocalDate();
        return today.atTime(0, 0).atZone(nowZoned.getZone());
    }

    public ZonedDateTime getNextScheduledTrigger() {
        DebugScheduleConfig dbg = this.debugSchedule;
        ZoneId zone = plugin.getConfigManager().getTimezone();
        if (dbg != null) {
            return Instant.ofEpochMilli(dbg.getNextTriggerEpochMs(System.currentTimeMillis())).atZone(zone);
        }
        ZonedDateTime nowZoned = ZonedDateTime.now(zone);
        return getMostRecentDayStart(nowZoned).plusDays(1);
    }

    public boolean isEventActive(EventType type) {
        return activeEvents.contains(type);
    }

    public boolean hasActiveEvents() {
        return !activeEvents.isEmpty();
    }

    public Set<EventType> getActiveEvents() {
        return Collections.unmodifiableSet(activeEvents);
    }

    public long getRemainingMillis() {
        if (activeEvents.isEmpty()) {
            return 0L;
        }
        if (activeShiftIsScheduled && activeScheduledEndEpochMs > 0L) {
            return Math.max(0L, activeScheduledEndEpochMs - System.currentTimeMillis());
        }
        if (sessionResumeEpochMs <= 0L) {
            return Math.max(0L, activeRemainingBaselineMs);
        }
        long elapsed = Math.max(0L, System.currentTimeMillis() - sessionResumeEpochMs);
        return Math.max(0L, activeRemainingBaselineMs - elapsed);
    }

    public void triggerManualRouletteSpin() {
        long durationMs = (long) plugin.getConfigManager().getEventDurationHours() * MILLIS_PER_HOUR;
        triggerRouletteSpin(durationMs, 0L, false);
    }

    private void triggerScheduledShift(long durationMillis, long triggerKey, boolean debugMode) {
        List<EventType> enabledPool = getEnabledPool();
        if (enabledPool.isEmpty()) {
            plugin.getLogger().warning("No events are enabled in config.yml; skipping scheduled shift.");
            return;
        }
        // If 0 players are online, activate immediately so the shift persists & announces right away
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            List<EventType> rolled = rollEvents(enabledPool);
            activateEventsForDuration(rolled, durationMillis, triggerKey, debugMode);
            return;
        }
        triggerRouletteSpin(durationMillis, triggerKey, debugMode);
    }

    private void triggerRouletteSpin(long durationMillis, long scheduledTriggerKey, boolean debugMode) {
        List<EventType> enabledPool = getEnabledPool();
        if (enabledPool.isEmpty()) {
            plugin.getLogger().warning("No events are enabled in config.yml; skipping roulette spin.");
            return;
        }

        List<EventType> rolled = rollEvents(enabledPool);
        rouletteAnimation.startWithMillis(enabledPool, rolled, durationMillis, debugMode,
                winners -> activateEventsForDuration(winners, durationMillis, scheduledTriggerKey, debugMode));
    }

    public List<EventType> getEnabledPool() {
        List<EventType> pool = new ArrayList<>();
        for (EventType type : EventType.values()) {
            if (plugin.getConfigManager().isEventEnabled(type)) {
                pool.add(type);
            }
        }
        return pool;
    }

    private List<EventType> rollEvents(List<EventType> enabledPool) {
        List<String> previousIds = plugin.getDataManager().getPreviousEventIds();
        Set<EventType> previousSet = EnumSet.noneOf(EventType.class);
        for (String id : previousIds) {
            EventType.fromId(id).ifPresent(previousSet::add);
        }

        boolean graceActive = plugin.getGracePeriodManager().isActive();
        List<EventType> candidates = new ArrayList<>();
        for (EventType type : enabledPool) {
            if (previousSet.contains(type)) {
                continue;
            }
            // Skip PvP-only Lifesteal during Grace Period since PvP is disabled
            if (graceActive && type == EventType.LIFESTEAL) {
                continue;
            }
            candidates.add(type);
        }
        if (candidates.isEmpty()) {
            for (EventType type : enabledPool) {
                if (!graceActive || type != EventType.LIFESTEAL) {
                    candidates.add(type);
                }
            }
        }
        if (candidates.isEmpty()) {
            candidates.addAll(enabledPool);
        }

        Collections.shuffle(candidates);
        double tripleChance = plugin.getConfigManager().getTripleEventChance();
        double dualChance = plugin.getConfigManager().getDualEventChance();
        double roll = ThreadLocalRandom.current().nextDouble();

        int targetCount;
        if (roll < tripleChance) {
            targetCount = 3;
        } else if (tripleChance + dualChance >= 1.0 - 1e-9 || roll < tripleChance + dualChance) {
            targetCount = 2;
        } else {
            targetCount = 1;
        }
        int count = Math.min(targetCount, candidates.size());

        List<EventType> selected = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            selected.add(candidates.get(i));
        }
        return selected;
    }

    public void activateEvents(List<EventType> toActivate, long endTimeMillis) {
        long durationMs = Math.max(1000L, endTimeMillis - System.currentTimeMillis());
        activateEventsForDuration(toActivate, durationMs, 0L, false);
    }

    private void activateEventsForDuration(List<EventType> toActivate, long durationMillis,
                                           long scheduledTriggerKey, boolean debugMode) {
        if (!activeEvents.isEmpty()) {
            stopActiveEvents(false);
        }

        activeEvents.clear();
        activeEvents.addAll(toActivate);
        activeShiftIsDebug = debugMode;

        List<String> ids = new ArrayList<>(toActivate.size());
        for (EventType type : toActivate) {
            ids.add(type.getId());
        }

        long now = System.currentTimeMillis();
        boolean isScheduledDaily = !debugMode && scheduledTriggerKey > 0L;
        long projectedEnd;
        long clampedDuration;
        if (isScheduledDaily) {
            ZoneId zone = plugin.getConfigManager().getTimezone();
            int durationHours = plugin.getConfigManager().getEventDurationHours();
            projectedEnd = Instant.ofEpochMilli(scheduledTriggerKey)
                    .atZone(zone)
                    .plusHours(durationHours)
                    .toInstant()
                    .toEpochMilli();
            clampedDuration = Math.max(1000L, projectedEnd - now);
        } else {
            clampedDuration = Math.max(1000L, durationMillis);
            projectedEnd = now + clampedDuration;
        }

        this.activeShiftIsScheduled = isScheduledDaily;
        this.activeScheduledEndEpochMs = isScheduledDaily ? projectedEnd : 0L;
        this.activeRemainingBaselineMs = clampedDuration;
        this.sessionResumeEpochMs = now;
        this.lastCheckpointEpochMs = now;

        if (!debugMode) {
            DataManager data = plugin.getDataManager();
            data.setActiveEventIds(ids);
            data.setEventStartTime(now);
            data.setEventEndTime(projectedEnd);
            data.setEventRemainingMillis(clampedDuration);
            data.setEventScheduled(isScheduledDaily);
            if (scheduledTriggerKey > 0L) {
                data.setLastDailyTriggerKey(scheduledTriggerKey);
            }
            data.save();
        }

        if (plugin.getBonusShiftsHandler() != null) {
            plugin.getBonusShiftsHandler().syncAllOnlinePlayers();
        }

        broadcastActivation();
        if (!debugMode) {
            plugin.getDiscordWebhookService().sendShiftStarted(activeEvents, projectedEnd);
        }
    }

    public void forceActivateEvents(List<EventType> toActivate, int durationHours) {
        long durationMs = (long) Math.max(1, durationHours) * MILLIS_PER_HOUR;
        activateEventsForDuration(toActivate, durationMs, 0L, false);
    }

    public void stopActiveEvents(boolean broadcast) {
        if (activeEvents.isEmpty()) {
            return;
        }
        boolean wasDebug = activeShiftIsDebug;
        Set<EventType> ending = EnumSet.copyOf(activeEvents);
        List<String> endedIds = new ArrayList<>(ending.size());
        for (EventType type : ending) {
            endedIds.add(type.getId());
        }

        activeEvents.clear();
        activeShiftIsDebug = false;
        activeShiftIsScheduled = false;
        activeScheduledEndEpochMs = 0L;
        this.activeRemainingBaselineMs = 0L;
        this.sessionResumeEpochMs = 0L;

        DataManager data = plugin.getDataManager();
        data.setPreviousEventIds(endedIds);
        if (!wasDebug) {
            data.setActiveEventIds(List.of());
            data.setEventStartTime(0L);
            data.setEventEndTime(0L);
            data.setEventRemainingMillis(0L);
            data.setEventScheduled(false);
        }
        data.save();

        if (plugin.getBonusShiftsHandler() != null) {
            plugin.getBonusShiftsHandler().syncAllOnlinePlayers();
        }

        if (broadcast) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                String lang = plugin.getMessageManager().resolveLanguage(player);
                player.sendMessage(plugin.getMessageManager().getForLang(lang, "events.ended-broadcast",
                        "{events}", formatEventList(lang, ending)));
            }
            String defLang = plugin.getConfigManager().getDefaultLanguage();
            Bukkit.getConsoleSender().sendMessage(plugin.getMessageManager().getForLang(
                    defLang, "events.ended-broadcast",
                    "{events}", formatEventList(defLang, ending)));
            if (!wasDebug) {
                plugin.getDiscordWebhookService().sendShiftEnded(
                        ending, getNextScheduledTrigger().toInstant().getEpochSecond());
            }
        }
    }

    private void broadcastActivation() {
        long remaining = getRemainingMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            String lang = plugin.getMessageManager().resolveLanguage(player);
            player.sendMessage(plugin.getMessageManager().getForLang(lang, "events.activated-broadcast",
                    "{events}", formatEventList(lang, activeEvents),
                    "{time}", plugin.getMessageManager().formatDuration(lang, remaining)));
        }
        String defLang = plugin.getConfigManager().getDefaultLanguage();
        Bukkit.getConsoleSender().sendMessage(plugin.getMessageManager().getForLang(
                defLang, "events.activated-broadcast",
                "{events}", formatEventList(defLang, activeEvents),
                "{time}", plugin.getMessageManager().formatDuration(defLang, remaining)));
    }

    public String formatEventList(String lang, Collection<EventType> types) {
        if (types == null || types.isEmpty()) {
            return plugin.getMessageManager().getPlainForLang(lang, "common.none");
        }
        String sep = plugin.getMessageManager().getPlainForLang(lang, "events.dual-separator");
        List<String> names = new ArrayList<>(types.size());
        for (EventType type : types) {
            names.add(plugin.getMessageManager().getPlainForLang(lang, type.getNameKey()));
        }
        return String.join(sep, names);
    }

    public String formatActiveEvents(String lang) {
        return formatEventList(lang, activeEvents);
    }

    public Instant getEndInstant() {
        return Instant.ofEpochMilli(System.currentTimeMillis() + getRemainingMillis());
    }
}
