package com.weeklyevents.events;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.model.EventType;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class RouletteAnimation implements Listener {
    private static final int[] STEP_PHASES = {
            // 2-tick phase (20 steps = 40 ticks)
            2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2,
            // 3-tick phase (15 steps = 45 ticks)
            3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3,
            // 5-tick phase (10 steps = 50 ticks)
            5, 5, 5, 5, 5, 5, 5, 5, 5, 5,
            // 8-tick phase (6 steps = 48 ticks)
            8, 8, 8, 8, 8, 8,
            // 14-tick phase (3 steps = 42 ticks)
            14, 14, 14,
            // 20-tick phase (2 steps = 40 ticks)
            20, 20,
            // 28-tick phase (1 step = 28 ticks)
            28
    };

    private final ShiftsPlugin plugin;
    private final NamespacedKey fireworkKey;
    private final Map<UUID, BossBar> upperBars = new ConcurrentHashMap<>();
    private final Map<UUID, BossBar> lowerBars = new ConcurrentHashMap<>();

    private volatile boolean running = false;
    private BukkitTask activeTask;
    private BukkitTask cleanupTask;
    private List<EventType> candidates = List.of();
    private List<EventType> winners = List.of();
    private int currentStep = 0;

    public RouletteAnimation(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.fireworkKey = new NamespacedKey(plugin, "roulette_firework");
    }

    public boolean isRunning() {
        return running;
    }

    public void cancel() {
        if (activeTask != null) {
            activeTask.cancel();
            activeTask = null;
        }
        if (cleanupTask != null) {
            cleanupTask.cancel();
            cleanupTask = null;
        }
        clearAllBars();
        running = false;
    }

    public void start(List<EventType> candidatePool, List<EventType> chosenWinners, int durationHours,
                      Consumer<List<EventType>> onComplete) {
        startWithMillis(candidatePool, chosenWinners, (long) Math.max(1, durationHours) * 3_600_000L, onComplete);
    }

    public void startWithMillis(List<EventType> candidatePool, List<EventType> chosenWinners, long durationMillis,
                                Consumer<List<EventType>> onComplete) {
        startWithMillis(candidatePool, chosenWinners, durationMillis, false, onComplete);
    }

    public void startWithMillis(List<EventType> candidatePool, List<EventType> chosenWinners, long durationMillis,
                                boolean debugMode, Consumer<List<EventType>> onComplete) {
        if (running) {
            return;
        }
        this.running = true;
        this.candidates = candidatePool.isEmpty() ? Arrays.asList(EventType.values()) : new ArrayList<>(candidatePool);
        this.winners = new ArrayList<>(chosenWinners);
        this.currentStep = 0;

        for (Player player : Bukkit.getOnlinePlayers()) {
            attachBarsToPlayer(player);
        }

        scheduleNextStep(0, durationMillis, debugMode, onComplete);
    }

    private void scheduleNextStep(int stepIndex, long durationMillis, boolean debugMode, Consumer<List<EventType>> onComplete) {
        if (!running) {
            return;
        }

        if (stepIndex >= STEP_PHASES.length) {
            finishLanding(durationMillis, debugMode, onComplete);
            return;
        }

        this.currentStep = stepIndex;
        int delayTicks = STEP_PHASES[stepIndex];

        // Ensure the final step displays the actual winning event(s)
        boolean isFinal = (stepIndex == STEP_PHASES.length - 1);
        EventType displayedSingle = candidates.get(stepIndex % candidates.size());
        float progress = Math.min(1.0f, (float) (stepIndex + 1) / STEP_PHASES.length);

        for (Player player : Bukkit.getOnlinePlayers()) {
            BossBar upper = upperBars.get(player.getUniqueId());
            BossBar lower = lowerBars.get(player.getUniqueId());
            if (lower == null) {
                continue;
            }
            String lang = plugin.getMessageManager().resolveLanguage(player);
            if (upper != null) {
                upper.name(plugin.getMessageManager().getForLang(lang, "events.roulette-upper"));
            }
            String displayText = isFinal
                    ? formatEventNames(lang, winners)
                    : plugin.getMessageManager().getPlainForLang(lang, displayedSingle.getNameKey());

            lower.name(plugin.getMessageManager().getForLang(lang, "events.roulette-lower", "{event}", displayText));
            lower.progress(progress);
            if (isFinal) {
                lower.color(BossBar.Color.GREEN);
            }

            if (delayTicks >= 14) {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.9f, isFinal ? 1.5f : 1.1f);
            } else {
                float pitch = 0.6f + (1.0f * ((float) stepIndex / Math.max(1, STEP_PHASES.length - 6)));
                pitch = Math.min(1.6f, Math.max(0.6f, pitch));
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, pitch);
            }
        }

        activeTask = Bukkit.getScheduler().runTaskLater(plugin,
                () -> scheduleNextStep(stepIndex + 1, durationMillis, debugMode, onComplete),
                delayTicks);
    }

    private void finishLanding(long durationMillis, boolean debugMode, Consumer<List<EventType>> onComplete) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            String lang = plugin.getMessageManager().resolveLanguage(player);
            String eventNames = formatEventNames(lang, winners);

            BossBar upper = upperBars.get(player.getUniqueId());
            if (upper != null) {
                upper.name(plugin.getMessageManager().getForLang(lang, "events.roulette-upper"));
            }
            BossBar lower = lowerBars.get(player.getUniqueId());
            if (lower != null) {
                lower.name(plugin.getMessageManager().getForLang(lang, "events.roulette-lower", "{event}", eventNames));
                lower.color(BossBar.Color.GREEN);
                lower.progress(1.0f);
            }

            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.2f);

            Component titleComp = plugin.getMessageManager().getForLang(
                    lang, "events.roulette-landed-title", "{events}", eventNames);
            Component subtitleComp;
            if (durationMillis >= 3_600_000L) {
                long hours = Math.max(1L, Math.round(durationMillis / 3_600_000.0));
                subtitleComp = plugin.getMessageManager().getForLang(
                        lang, "events.roulette-landed-subtitle", "{hours}", String.valueOf(hours));
            } else {
                String shortDur = plugin.getMessageManager().formatDuration(lang, durationMillis);
                if (debugMode) {
                    subtitleComp = plugin.getMessageManager().parse(
                            "zh".equalsIgnoreCase(lang)
                                    ? "<#cbd5e1>测试调度活动持续 <white>" + shortDur + "</white></#cbd5e1>"
                                    : "<#cbd5e1>Debug scheduled shift for <white>" + shortDur + "</white></#cbd5e1>"
                    );
                } else {
                    subtitleComp = plugin.getMessageManager().parse(
                            "zh".equalsIgnoreCase(lang)
                                    ? "<#cbd5e1>当前每日活动将持续 <white>" + shortDur + "</white></#cbd5e1>"
                                    : "<#cbd5e1>Current daily event for <white>" + shortDur + "</white></#cbd5e1>"
                    );
                }
            }
            player.showTitle(Title.title(titleComp, subtitleComp,
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(800))));

            spawnCelebrationFirework(player.getLocation());
        }

        onComplete.accept(winners);

        cleanupTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            clearAllBars();
            running = false;
            cleanupTask = null;
        }, 60L);
    }

    private void spawnCelebrationFirework(Location loc) {
        World world = loc.getWorld();
        if (world == null) {
            return;
        }
        world.spawn(loc.clone().add(0, 1.5, 0), Firework.class, fw -> {
            fw.getPersistentDataContainer().set(fireworkKey, PersistentDataType.BYTE, (byte) 1);
            FireworkMeta meta = fw.getFireworkMeta();
            meta.setPower(1);
            meta.addEffect(FireworkEffect.builder()
                    .with(FireworkEffect.Type.STAR)
                    .withColor(Color.AQUA, Color.YELLOW, Color.LIME)
                    .withFade(Color.WHITE)
                    .trail(true)
                    .build());
            fw.setFireworkMeta(meta);
        });
    }

    public void refreshLanguage(Player player) {
        if (!running || player == null || !player.isOnline()) {
            return;
        }
        BossBar upper = upperBars.get(player.getUniqueId());
        if (upper != null) {
            String lang = plugin.getMessageManager().resolveLanguage(player);
            upper.name(plugin.getMessageManager().getForLang(lang, "events.roulette-upper"));
        }
    }

    private void attachBarsToPlayer(Player player) {
        String lang = plugin.getMessageManager().resolveLanguage(player);
        BossBar upper = BossBar.bossBar(
                plugin.getMessageManager().getForLang(lang, "events.roulette-upper"),
                1.0f,
                BossBar.Color.YELLOW,
                BossBar.Overlay.PROGRESS
        );
        BossBar lower = BossBar.bossBar(
                plugin.getMessageManager().getForLang(lang, "events.roulette-lower", "{event}", "..."),
                0.0f,
                BossBar.Color.BLUE,
                BossBar.Overlay.PROGRESS
        );
        upperBars.put(player.getUniqueId(), upper);
        lowerBars.put(player.getUniqueId(), lower);
        player.showBossBar(upper);
        player.showBossBar(lower);
    }

    private void detachBarsFromPlayer(Player player) {
        BossBar upper = upperBars.remove(player.getUniqueId());
        if (upper != null) {
            player.hideBossBar(upper);
        }
        BossBar lower = lowerBars.remove(player.getUniqueId());
        if (lower != null) {
            player.hideBossBar(lower);
        }
    }

    private void clearAllBars() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            detachBarsFromPlayer(player);
        }
        upperBars.clear();
        lowerBars.clear();
    }

    private String formatEventNames(String lang, List<EventType> types) {
        String sep = plugin.getMessageManager().getPlainForLang(lang, "events.dual-separator");
        List<String> names = new ArrayList<>(types.size());
        for (EventType type : types) {
            names.add(plugin.getMessageManager().getPlainForLang(lang, type.getNameKey()));
        }
        return String.join(sep, names);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (running) {
            attachBarsToPlayer(event.getPlayer());
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        detachBarsFromPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFireworkDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Firework fw
                && fw.getPersistentDataContainer().has(fireworkKey, PersistentDataType.BYTE)) {
            event.setCancelled(true);
        }
    }
}
