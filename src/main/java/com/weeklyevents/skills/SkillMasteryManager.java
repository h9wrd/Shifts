package com.weeklyevents.skills;

import com.gmail.nossr50.api.ExperienceAPI;
import com.gmail.nossr50.datatypes.skills.PrimarySkillType;
import com.gmail.nossr50.events.experience.McMMOPlayerLevelUpEvent;
import com.gmail.nossr50.events.skills.abilities.McMMOPlayerAbilityActivateEvent;
import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoPartyHelper;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Clean Semi-Vanilla PvP Kill Finishers & Super-Ability FX hooked into mcMMO.
 * - Zero continuous background tasks (0.000 ms/tick idle overhead)
 * - PvP-only Kill Finishers (no mob-farm spam)
 * - 100% private self-only Right-Click previews
 * - Client-side FX Visibility toggle hides all particles/sounds for low-end PCs
 */
public class SkillMasteryManager implements Listener {

    public enum KillFinisher {
        LIGHTNING_SMITE(
                "lightning", 200, Material.TRIDENT, "#38bdf8",
                "⚡ Lightning Smite", "⚡ 天雷降罚",
                "Calls down a visual thunderbolt & expanding electric shockwave ring!",
                "PvP 击杀玩家时降下无伤天雷，脚下炸开青色电弧冲击环！"
        ),
        SAKURA_TORNADO(
                "sakura", 450, Material.CHERRY_LEAVES, "#f9a8d4",
                "🌸 Sakura Tornado", "🌸 樱散归尘",
                "Dissolves defeated opponents into a rising spiral tornado of cherry petals!",
                "击败对手时化作漫天飞舞的立体樱花龙卷直冲云霄！"
        ),
        VOID_IMPLOSION(
                "void", 800, Material.CRYING_OBSIDIAN, "#c084fc",
                "🌀 Void Implosion", "🌀 虚空坍缩",
                "Pulls purple void energy inward, then detonates in a Sonic Boom wave!",
                "紫黑虚空能量向内坍缩聚能，随后伴随音爆冲击向四周炸裂！"
        ),
        METEOR_STRIKE(
                "meteor", 1200, Material.FIRE_CHARGE, "#fb923c",
                "☄ Meteor Strike", "☄ 星陨天降",
                "A blazing meteor streaks down from the sky and erupts in fiery embers!",
                "一颗烈焰流星从天际划落直击目标，绽放炙热火环！"
        ),
        SOUL_ASCENSION(
                "ascension", 2000, Material.TOTEM_OF_UNDYING, "#fde047",
                "👑 Soul Ascension", "👑 圣光飞升",
                "Shoots a celestial golden spiral pillar skyward with heavenly chimes!",
                "金色圣光双螺旋光柱直贯天穹，伴随神圣钟鸣！"
        );

        private final String id;
        private final int requiredPower;
        private final Material icon;
        private final String colorHex;
        private final String nameEn;
        private final String nameZh;
        private final String descEn;
        private final String descZh;

        KillFinisher(String id, int requiredPower, Material icon, String colorHex,
                     String nameEn, String nameZh, String descEn, String descZh) {
            this.id = id;
            this.requiredPower = requiredPower;
            this.icon = icon;
            this.colorHex = colorHex;
            this.nameEn = nameEn;
            this.nameZh = nameZh;
            this.descEn = descEn;
            this.descZh = descZh;
        }

        public String id() { return id; }
        public int requiredPower() { return requiredPower; }
        public Material icon() { return icon; }
        public String colorHex() { return colorHex; }
        public String displayName(boolean zh) { return zh ? nameZh : nameEn; }
        public String description(boolean zh) { return zh ? descZh : descEn; }

        public static KillFinisher fromId(String raw) {
            if (raw == null || raw.isBlank()) return null;
            for (KillFinisher t : values()) {
                if (t.id.equalsIgnoreCase(raw.trim())) {
                    return t;
                }
            }
            return null;
        }
    }

    private static final double FINISHER_VIEW_RANGE = 32.0;
    private static final double FX_VIEW_RANGE = 24.0;

    // Cached DustOptions (zero per-tick allocations)
    private static final Particle.DustOptions DUST_FIN_ELECTRIC = new Particle.DustOptions(Color.fromRGB(56, 189, 248), 1.5f);
    private static final Particle.DustOptions DUST_FIN_GOLD = new Particle.DustOptions(Color.fromRGB(253, 224, 71), 1.3f);
    private static final Particle.DustOptions DUST_FIN_PINK = new Particle.DustOptions(Color.fromRGB(249, 168, 212), 1.25f);
    private static final Particle.DustOptions DUST_FIN_WHITE = new Particle.DustOptions(Color.fromRGB(255, 241, 242), 1.1f);
    private static final Particle.DustOptions DUST_FIN_VIOLET = new Particle.DustOptions(Color.fromRGB(168, 85, 247), 1.4f);
    private static final Particle.DustOptions DUST_FIN_DARK = new Particle.DustOptions(Color.fromRGB(88, 28, 135), 1.6f);
    private static final Particle.DustOptions DUST_FIN_MAGMA = new Particle.DustOptions(Color.fromRGB(251, 146, 60), 1.8f);
    private static final Particle.DustOptions DUST_FIN_RED = new Particle.DustOptions(Color.fromRGB(239, 68, 68), 1.5f);
    private static final Particle.DustOptions DUST_FIN_ASCEND_GOLD = new Particle.DustOptions(Color.fromRGB(254, 240, 138), 1.45f);
    private static final Particle.DustOptions DUST_FIN_ASCEND_WHITE = new Particle.DustOptions(Color.fromRGB(255, 255, 255), 1.25f);

    private final ShiftsPlugin plugin;
    private final Map<String, Long> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> levelFxThrottle = new ConcurrentHashMap<>();
    private final Set<UUID> testUnlockAll = ConcurrentHashMap.newKeySet();

    public SkillMasteryManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public void initialize() {
        if (McMmoPartyHelper.isMcMmoEnabled()) {
            Bukkit.getPluginManager().registerEvents(new McMmoEventBridge(), plugin);
        }
    }

    public void shutdown() {
        cooldowns.clear();
        levelFxThrottle.clear();
    }

    public boolean isEnabled() {
        return plugin.getConfigManager().isSkillMasteryEnabled() && McMmoPartyHelper.isMcMmoEnabled();
    }

    public boolean isTestUnlocked(UUID uuid) {
        return uuid != null && testUnlockAll.contains(uuid);
    }

    public boolean toggleTestUnlockAll(UUID uuid) {
        if (uuid == null) return false;
        if (testUnlockAll.contains(uuid)) {
            testUnlockAll.remove(uuid);
            return false;
        }
        testUnlockAll.add(uuid);
        return true;
    }

    public int getPowerLevel(Player player) {
        if (player == null || !McMmoPartyHelper.isMcMmoEnabled()) return 0;
        try {
            return ExperienceAPI.getPowerLevel(player);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private boolean canSkipPreviewCooldown(Player player) {
        return player != null && (isTestUnlocked(player.getUniqueId())
                || player.hasPermission("shifts.admin"));
    }

    public boolean isFinisherUnlocked(Player player, KillFinisher finisher) {
        return player != null && finisher != null && (isTestUnlocked(player.getUniqueId()) || getPowerLevel(player) >= finisher.requiredPower());
    }

    public KillFinisher getSelectedFinisher(UUID uuid) {
        return uuid == null ? null : KillFinisher.fromId(plugin.getDataManager().getPlayerFinisher(uuid));
    }

    public void setSelectedFinisher(UUID uuid, KillFinisher finisher) {
        if (uuid == null) return;
        plugin.getDataManager().setPlayerFinisher(uuid, finisher != null ? finisher.id() : null);
        plugin.getDataManager().save();
    }

    public boolean isMasteryFxEnabled(UUID uuid) {
        return uuid == null || plugin.getDataManager().isPlayerMasteryFxEnabled(uuid);
    }

    public boolean toggleMasteryFx(UUID uuid) {
        boolean next = !isMasteryFxEnabled(uuid);
        plugin.getDataManager().setPlayerMasteryFxEnabled(uuid, next);
        plugin.getDataManager().save();
        return next;
    }

    // ==================== PRIVATE LIVE PREVIEW ====================

    public boolean previewFinisher(Player player, KillFinisher finisher) {
        if (player == null || finisher == null) return false;
        boolean zh = isZh(player);
        if (!canSkipPreviewCooldown(player) && isOnCooldown(player.getUniqueId(), "preview_finisher", 8_000L)) {
            player.sendActionBar(plugin.getMessageManager().parse(zh
                    ? "<#fca5a5>✦ 预览冷却中，请稍候几秒再试！</#fca5a5>"
                    : "<#fca5a5>✦ Preview cooling down — wait a few seconds!</#fca5a5>"));
            return false;
        }
        markCooldown(player.getUniqueId(), "preview_finisher");
        Location front = player.getLocation().add(player.getLocation().getDirection().setY(0).normalize().multiply(4.0));
        front.setY(player.getLocation().getY());
        playKillFinisher(finisher, front, player); // Private self-only preview!
        player.sendActionBar(plugin.getMessageManager().parse(zh
                ? "<" + finisher.colorHex() + "><bold>✦ 终结技预览: " + finisher.displayName(true) + "</bold></" + finisher.colorHex()
                + "> <#cbd5e1>(仅自己可见 • 总等级 Lv." + finisher.requiredPower() + " 解锁)</#cbd5e1>"
                : "<" + finisher.colorHex() + "><bold>✦ Previewing " + finisher.displayName(false) + "</bold></" + finisher.colorHex()
                + "> <#cbd5e1>(Only visible to you • Unlocks at Power Lv." + finisher.requiredPower() + ")</#cbd5e1>"));
        return true;
    }

    // ==================== LEVEL-UP & ABILITY ANIMATIONS ====================

    private final class McMmoEventBridge implements Listener {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onSkillLevelUp(McMMOPlayerLevelUpEvent event) {
            if (!isEnabled()) return;
            Player player = event.getPlayer();
            if (player == null || !player.isOnline()) return;

            PrimarySkillType skill = event.getSkill();
            if (skill == null) return;
            int levelsGained = Math.max(1, event.getLevelsGained());
            String skillKey = skill.name();

            int newPower = getPowerLevel(player);
            int oldPower = Math.max(0, newPower - levelsGained);

            KillFinisher unlockedFinisher = null;
            for (KillFinisher f : KillFinisher.values()) {
                if (oldPower < f.requiredPower() && newPower >= f.requiredPower()) {
                    unlockedFinisher = f;
                }
            }

            if (unlockedFinisher != null) {
                notifyFinisherUnlock(player, unlockedFinisher);
            }
            playStandardLevelSparkle(player, skillKey);
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onAbilityActivate(McMMOPlayerAbilityActivateEvent event) {
            if (!isEnabled()) return;
            Player player = event.getPlayer();
            if (player == null || !player.isOnline() || !isMasteryFxEnabled(player.getUniqueId())) return;
            PrimarySkillType skill = event.getSkill();
            String skillKey = skill != null ? skill.name() : "SWORDS";
            playAbilityActivationBurst(player, skillKey);
        }
    }

    public void playStandardLevelSparkle(Player player, String skillKey) {
        if (!isMasteryFxEnabled(player.getUniqueId())) return;
        long now = System.currentTimeMillis();
        Long last = levelFxThrottle.get(player.getUniqueId());
        if (last != null && now - last < 1500L) return;
        levelFxThrottle.put(player.getUniqueId(), now);

        Location loc = player.getLocation();
        List<Player> viewers = resolveFxViewers(loc, FX_VIEW_RANGE, null);
        if (viewers.isEmpty()) return;
        Particle.DustOptions dust = new Particle.DustOptions(resolveSkillColor(skillKey), 1.15f);

        for (int i = 0; i < 14; i++) {
            double angle = (Math.PI * 2.0 * i) / 14.0;
            emitParticle(viewers, Particle.DUST, loc.getX() + Math.cos(angle) * 0.8, loc.getY() + 0.3 + (i % 3) * 0.35, loc.getZ() + Math.sin(angle) * 0.8, 1, 0, 0, 0, 0, dust);
        }
        emitParticle(viewers, Particle.END_ROD, loc.getX(), loc.getY() + 1.1, loc.getZ(), 7, 0.45, 0.45, 0.45, 0.04);
        player.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.65f, 1.45f);
    }

    public void notifyFinisherUnlock(Player player, KillFinisher unlockedFinisher) {
        if (player == null || !player.isOnline() || unlockedFinisher == null) return;
        boolean zh = isZh(player);
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.2f);
        player.sendActionBar(plugin.getMessageManager().parse(zh
                ? "<#fb923c>✦ 解锁 PvP 终结技: <bold>" + unlockedFinisher.displayName(true) + "</bold>（在 sPhone 技能中装备）</#fb923c>"
                : "<#fb923c>✦ Unlocked PvP Finisher: <bold>" + unlockedFinisher.displayName(false) + "</bold> (equip in sPhone Skills)</#fb923c>"));
    }

    public void playAbilityActivationBurst(Player player, String skillKey) {
        Location origin = player.getLocation();
        if (origin.getWorld() == null) return;
        Particle.DustOptions dust = new Particle.DustOptions(resolveSkillColor(skillKey), 1.45f);

        String upper = skillKey != null ? skillKey.toUpperCase(Locale.ROOT) : "SWORDS";
        List<Player> initialViewers = resolveFxViewers(origin, FX_VIEW_RANGE, null);
        switch (upper) {
            case "MINING" -> emitSound(initialViewers, origin, Sound.BLOCK_BEACON_ACTIVATE, 0.65f, 1.55f);
            case "WOODCUTTING", "HERBALISM" -> emitSound(initialViewers, origin, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.85f, 1.25f);
            default -> emitSound(initialViewers, origin, Sound.ENTITY_BREEZE_WIND_BURST, 0.65f, 1.2f);
        }

        final int[] step = {0};
        final BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline() || step[0] >= 10) {
                if (task[0] != null) task[0].cancel();
                return;
            }
            Location loc = player.getLocation();
            List<Player> viewers = resolveFxViewers(loc, FX_VIEW_RANGE, null);
            if (!viewers.isEmpty()) {
                double r = 0.65 + step[0] * 0.28;
                for (int i = 0; i < 22; i++) {
                    double a = (Math.PI * 2.0 * i) / 22.0 + step[0] * 0.12;
                    emitParticle(viewers, Particle.DUST, loc.getX() + Math.cos(a) * r, loc.getY() + 0.2, loc.getZ() + Math.sin(a) * r, 1, 0.03, 0.03, 0.03, 0, dust);
                }
                if (step[0] == 2) {
                    if (upper.equals("MINING")) {
                        emitParticle(viewers, Particle.ELECTRIC_SPARK, loc.getX(), loc.getY() + 1.0, loc.getZ(), 24, 0.9, 0.6, 0.9, 0.1);
                    } else if (upper.equals("WOODCUTTING") || upper.equals("HERBALISM")) {
                        emitParticle(viewers, Particle.CHERRY_LEAVES, loc.getX(), loc.getY() + 1.3, loc.getZ(), 22, 0.9, 0.6, 0.9, 0.06);
                    } else {
                        emitParticle(viewers, Particle.SOUL_FIRE_FLAME, loc.getX(), loc.getY() + 1.0, loc.getZ(), 20, 0.8, 0.5, 0.8, 0.07);
                    }
                }
            }
            step[0]++;
        }, 0L, 1L);
    }

    // ==================== ANIMATED PVP KILL FINISHERS ====================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        if (!isEnabled()) return;
        // PvP-only: ignore all mob/PvE kills
        if (!(event.getEntity() instanceof Player victim)) return;
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim) || !killer.isOnline()) return;
        if (!isMasteryFxEnabled(killer.getUniqueId())) return;

        KillFinisher finisher = getSelectedFinisher(killer.getUniqueId());
        if (finisher == null || !isFinisherUnlocked(killer, finisher)) return;
        if (isOnCooldown(killer.getUniqueId(), "finisher", 2500L)) return;
        markCooldown(killer.getUniqueId(), "finisher");

        playKillFinisher(finisher, victim.getLocation(), null);
    }

    public void playKillFinisher(KillFinisher finisher, Location baseLoc) {
        playKillFinisher(finisher, baseLoc, null);
    }

    public void playKillFinisher(KillFinisher finisher, Location baseLoc, Player onlyViewer) {
        if (finisher == null || baseLoc == null || baseLoc.getWorld() == null) return;
        Location target = baseLoc.clone();
        World world = target.getWorld();
        List<Player> initialViewers = resolveFxViewers(target, FINISHER_VIEW_RANGE, onlyViewer);
        if (initialViewers.isEmpty()) return;

        switch (finisher) {
            case LIGHTNING_SMITE -> {
                if (onlyViewer == null) {
                    world.strikeLightningEffect(target); // Purely visual, zero damage & zero fire!
                } else {
                    emitSound(initialViewers, target, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.7f, 1.15f);
                    emitSound(initialViewers, target, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.85f, 1.25f);
                    for (int seg = 0; seg <= 20; seg++) {
                        double y = target.getY() + seg * 0.55;
                        double zig = (seg % 2 == 0 ? 1 : -1) * 0.16;
                        emitParticle(initialViewers, Particle.END_ROD, target.getX() + zig, y, target.getZ() - zig, 2, 0.04, 0.08, 0.04, 0.01);
                        emitParticle(initialViewers, Particle.DUST, target.getX() + zig, y, target.getZ() - zig, 2, 0.06, 0.06, 0.06, 0, DUST_FIN_ELECTRIC);
                    }
                }
                final int[] step = {0};
                final BukkitTask[] t = new BukkitTask[1];
                t[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                    if (step[0] >= 12) {
                        if (t[0] != null) t[0].cancel();
                        return;
                    }
                    List<Player> viewers = resolveFxViewers(target, FINISHER_VIEW_RANGE, onlyViewer);
                    if (!viewers.isEmpty()) {
                        double r = 0.5 + step[0] * 0.32;
                        for (int i = 0; i < 20; i++) {
                            double a = (Math.PI * 2.0 * i) / 20.0;
                            emitParticle(viewers, Particle.DUST, target.getX() + Math.cos(a) * r, target.getY() + 0.15, target.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0, i % 2 == 0 ? DUST_FIN_ELECTRIC : DUST_FIN_GOLD);
                        }
                        emitParticle(viewers, Particle.ELECTRIC_SPARK, target.getX(), target.getY() + 1.0, target.getZ(), 10, 0.7, 0.8, 0.7, 0.12);
                    }
                    step[0]++;
                }, 0L, 1L);
            }
            case SAKURA_TORNADO -> {
                emitSound(initialViewers, target, Sound.BLOCK_CHERRY_LEAVES_BREAK, 0.9f, 1.35f);
                emitSound(initialViewers, target, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.75f, 1.5f);
                final int[] step = {0};
                final BukkitTask[] t = new BukkitTask[1];
                t[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                    if (step[0] >= 20) {
                        if (t[0] != null) t[0].cancel();
                        return;
                    }
                    List<Player> viewers = resolveFxViewers(target, FINISHER_VIEW_RANGE, onlyViewer);
                    if (!viewers.isEmpty()) {
                        double h = step[0] * 0.22;
                        double r = 0.35 + step[0] * 0.08;
                        for (int arm = 0; arm < 3; arm++) {
                            double a = step[0] * 0.65 + arm * (Math.PI * 2.0 / 3.0);
                            double x = target.getX() + Math.cos(a) * r;
                            double z = target.getZ() + Math.sin(a) * r;
                            emitParticle(viewers, Particle.DUST, x, target.getY() + h, z, 1, 0.04, 0.04, 0.04, 0, arm == 0 ? DUST_FIN_WHITE : DUST_FIN_PINK);
                            emitParticle(viewers, Particle.CHERRY_LEAVES, x, target.getY() + h + 0.2, z, 2, 0.15, 0.15, 0.15, 0.03);
                        }
                    }
                    step[0]++;
                }, 0L, 1L);
            }
            case VOID_IMPLOSION -> {
                Location center = target.clone().add(0, 1.0, 0);
                emitSound(initialViewers, center, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.8f, 1.4f);
                final int[] step = {0};
                final BukkitTask[] t = new BukkitTask[1];
                t[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                    if (step[0] >= 18) {
                        if (t[0] != null) t[0].cancel();
                        return;
                    }
                    List<Player> viewers = resolveFxViewers(center, FINISHER_VIEW_RANGE, onlyViewer);
                    if (!viewers.isEmpty()) {
                        if (step[0] < 10) {
                            double r = 2.6 - step[0] * 0.24;
                            for (int i = 0; i < 14; i++) {
                                double a = (Math.PI * 2.0 * i) / 14.0 + step[0] * 0.3;
                                double dy = Math.sin(a * 2 + step[0]) * (r * 0.35);
                                emitParticle(viewers, Particle.DUST, center.getX() + Math.cos(a) * r, center.getY() + dy, center.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0, i % 2 == 0 ? DUST_FIN_VIOLET : DUST_FIN_DARK);
                            }
                        } else if (step[0] == 10) {
                            emitParticle(viewers, Particle.SONIC_BOOM, center.getX(), center.getY(), center.getZ(), 1, 0, 0, 0, 0);
                            emitParticle(viewers, Particle.PORTAL, center.getX(), center.getY(), center.getZ(), 45, 0.4, 0.4, 0.4, 0.6);
                            emitParticle(viewers, Particle.WITCH, center.getX(), center.getY(), center.getZ(), 25, 0.6, 0.6, 0.6, 0.15);
                            emitSound(viewers, center, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.45f, 1.35f);
                        } else {
                            double r = (step[0] - 10) * 0.42;
                            for (int i = 0; i < 18; i++) {
                                double a = (Math.PI * 2.0 * i) / 18.0;
                                emitParticle(viewers, Particle.DUST, center.getX() + Math.cos(a) * r, center.getY(), center.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0, DUST_FIN_VIOLET);
                            }
                        }
                    }
                    step[0]++;
                }, 0L, 1L);
            }
            case METEOR_STRIKE -> {
                Location start = target.clone().add(3.6, 10.5, -2.4);
                Vector delta = target.toVector().subtract(start.toVector()).multiply(1.0 / 9.0);
                emitSound(initialViewers, target, Sound.ENTITY_BLAZE_SHOOT, 0.9f, 0.7f);
                final int[] step = {0};
                final BukkitTask[] t = new BukkitTask[1];
                t[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                    if (step[0] >= 17) {
                        if (t[0] != null) t[0].cancel();
                        return;
                    }
                    List<Player> viewers = resolveFxViewers(target, FINISHER_VIEW_RANGE, onlyViewer);
                    if (!viewers.isEmpty()) {
                        if (step[0] <= 9) {
                            Location cur = start.clone().add(delta.clone().multiply(step[0]));
                            emitParticle(viewers, Particle.FLAME, cur.getX(), cur.getY(), cur.getZ(), 10, 0.25, 0.25, 0.25, 0.03);
                            emitParticle(viewers, Particle.DUST, cur.getX(), cur.getY(), cur.getZ(), 8, 0.3, 0.3, 0.3, 0, DUST_FIN_MAGMA);
                            emitParticle(viewers, Particle.CAMPFIRE_COSY_SMOKE, cur.getX(), cur.getY(), cur.getZ(), 2, 0.15, 0.15, 0.15, 0.02);
                            if (step[0] == 9) {
                                emitParticle(viewers, Particle.EXPLOSION_EMITTER, target.getX(), target.getY() + 0.5, target.getZ(), 1, 0, 0, 0, 0);
                                emitParticle(viewers, Particle.LAVA, target.getX(), target.getY() + 0.6, target.getZ(), 18, 0.6, 0.4, 0.6, 0.1);
                                emitSound(viewers, target, Sound.ENTITY_GENERIC_EXPLODE, 0.65f, 1.15f);
                            }
                        } else {
                            double r = (step[0] - 8) * 0.38;
                            for (int i = 0; i < 20; i++) {
                                double a = (Math.PI * 2.0 * i) / 20.0;
                                emitParticle(viewers, Particle.DUST, target.getX() + Math.cos(a) * r, target.getY() + 0.15, target.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0, i % 2 == 0 ? DUST_FIN_MAGMA : DUST_FIN_RED);
                            }
                        }
                    }
                    step[0]++;
                }, 0L, 1L);
            }
            case SOUL_ASCENSION -> {
                emitSound(initialViewers, target, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.45f);
                final int[] step = {0};
                final BukkitTask[] t = new BukkitTask[1];
                t[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                    if (step[0] >= 22) {
                        if (t[0] != null) t[0].cancel();
                        return;
                    }
                    List<Player> viewers = resolveFxViewers(target, FINISHER_VIEW_RANGE, onlyViewer);
                    if (!viewers.isEmpty()) {
                        double y = target.getY() + step[0] * 0.45;
                        double r = 0.85 * (1.0 - step[0] / 30.0);
                        double a1 = step[0] * 0.7;
                        double a2 = a1 + Math.PI;
                        emitParticle(viewers, Particle.DUST, target.getX() + Math.cos(a1) * r, y, target.getZ() + Math.sin(a1) * r, 2, 0.03, 0.03, 0.03, 0, DUST_FIN_ASCEND_GOLD);
                        emitParticle(viewers, Particle.DUST, target.getX() + Math.cos(a2) * r, y, target.getZ() + Math.sin(a2) * r, 2, 0.03, 0.03, 0.03, 0, DUST_FIN_ASCEND_WHITE);
                        emitParticle(viewers, Particle.END_ROD, target.getX(), y, target.getZ(), 2, 0.12, 0.12, 0.12, 0.02);
                        if (step[0] == 18) {
                            emitParticle(viewers, Particle.TOTEM_OF_UNDYING, target.getX(), y, target.getZ(), 28, 0.6, 0.4, 0.6, 0.18);
                        }
                    }
                    step[0]++;
                }, 0L, 1L);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        levelFxThrottle.remove(event.getPlayer().getUniqueId());
    }

    // ==================== VIEWER FILTERING & HELPERS ====================

    private List<Player> resolveFxViewers(Location origin, double range, Player onlyViewer) {
        if (origin == null || origin.getWorld() == null) return Collections.emptyList();
        World world = origin.getWorld();
        if (onlyViewer != null) {
            return (onlyViewer.isOnline() && world.equals(onlyViewer.getWorld()))
                    ? List.of(onlyViewer) : Collections.emptyList();
        }
        double rangeSq = range * range;
        List<Player> viewers = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (!p.isOnline() || !isMasteryFxEnabled(p.getUniqueId())) continue;
            if (p.getLocation().distanceSquared(origin) <= rangeSq) {
                viewers.add(p);
            }
        }
        return viewers;
    }

    private void emitParticle(List<Player> viewers, Particle particle,
                              double x, double y, double z, int count,
                              double ox, double oy, double oz, double extra) {
        for (int i = 0, size = viewers.size(); i < size; i++) {
            viewers.get(i).spawnParticle(particle, x, y, z, count, ox, oy, oz, extra);
        }
    }

    private <T> void emitParticle(List<Player> viewers, Particle particle,
                                  double x, double y, double z, int count,
                                  double ox, double oy, double oz, double extra, T data) {
        for (int i = 0, size = viewers.size(); i < size; i++) {
            viewers.get(i).spawnParticle(particle, x, y, z, count, ox, oy, oz, extra, data);
        }
    }

    private void emitSound(List<Player> viewers, Location loc, Sound sound, float volume, float pitch) {
        for (int i = 0, size = viewers.size(); i < size; i++) {
            viewers.get(i).playSound(loc, sound, volume, pitch);
        }
    }

    private boolean isOnCooldown(UUID uuid, String key, long cooldownMs) {
        Long last = cooldowns.get(uuid + ":" + key);
        return last != null && (System.currentTimeMillis() - last) < cooldownMs;
    }

    private void markCooldown(UUID uuid, String key) {
        cooldowns.put(uuid + ":" + key, System.currentTimeMillis());
    }

    private boolean isZh(Player player) {
        return "zh".equalsIgnoreCase(plugin.getMessageManager().resolveLanguage(player));
    }

    public static Color resolveSkillColor(String skillKey) {
        if (skillKey == null) return Color.fromRGB(251, 191, 36);
        return switch (skillKey.toUpperCase(Locale.ROOT)) {
            case "MINING", "SMELTING" -> Color.fromRGB(56, 189, 248);
            case "WOODCUTTING", "HERBALISM" -> Color.fromRGB(74, 222, 128);
            case "SWORDS", "AXES", "MACES", "SPEARS", "UNARMED" -> Color.fromRGB(248, 113, 113);
            case "ARCHERY", "CROSSBOWS", "TRIDENTS", "ACROBATICS" -> Color.fromRGB(125, 211, 252);
            case "FISHING", "EXCAVATION", "TAMING" -> Color.fromRGB(251, 191, 36);
            default -> Color.fromRGB(192, 132, 252);
        };
    }

    private String formatSkillName(String skillKey, boolean zh) {
        if (skillKey == null) return zh ? "技能" : "Skill";
        return switch (skillKey.toUpperCase(Locale.ROOT)) {
            case "MINING" -> zh ? "挖矿" : "Mining";
            case "WOODCUTTING" -> zh ? "伐木" : "Woodcutting";
            case "HERBALISM" -> zh ? "草药学" : "Herbalism";
            case "EXCAVATION" -> zh ? "挖掘" : "Excavation";
            case "FISHING" -> zh ? "钓鱼" : "Fishing";
            case "SWORDS" -> zh ? "剑术" : "Swords";
            case "AXES" -> zh ? "斧术" : "Axes";
            case "SPEARS" -> zh ? "长矛" : "Spears";
            case "ARCHERY" -> zh ? "箭术" : "Archery";
            case "CROSSBOWS" -> zh ? "弩术" : "Crossbows";
            case "TRIDENTS" -> zh ? "三叉戟" : "Tridents";
            case "MACES" -> zh ? "重锤" : "Maces";
            case "UNARMED" -> zh ? "空手" : "Unarmed";
            case "ACROBATICS" -> zh ? "杂技" : "Acrobatics";
            case "TAMING" -> zh ? "驯兽" : "Taming";
            case "REPAIR" -> zh ? "修理" : "Repair";
            case "ALCHEMY" -> zh ? "炼金" : "Alchemy";
            case "SALVAGE" -> zh ? "分解" : "Salvage";
            case "SMELTING" -> zh ? "熔炼" : "Smelting";
            default -> skillKey;
        };
    }
}
