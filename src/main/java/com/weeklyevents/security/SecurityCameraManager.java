package com.weeklyevents.security;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.data.DataManager;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.hooks.SecurityDiscordNotifier;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.ExplosionResult;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Door;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.AbstractWindCharge;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Display;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.BlockProjectileSource;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class SecurityCameraManager implements Listener {

    public enum AlertType {
        ENTRY,
        BREAK,
        PLACE,
        CONTAINER,
        EXPLOSION,
        CAMERA_DAMAGED,
        CAMERA_BROKEN,
        CAMERA_REMOVED,
        CAMERA_LEFT_GROUP,
        CAMERA_DECAYED
    }

    public record CameraLogEntry(long timestamp, AlertType type, String actorName, String detail, int x, int y, int z) {
        private static String sanitize(String value) {
            return value == null ? "" : value.replace("|", "/").replace("\n", " ").replace("\r", " ");
        }

        public String serialize() {
            return timestamp + "|" + type.name() + "|" + sanitize(actorName) + "|"
                    + x + "|" + y + "|" + z + "|" + sanitize(detail);
        }

        public static CameraLogEntry deserialize(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            String[] parts = raw.split("\\|", 7);
            if (parts.length < 6) {
                return null;
            }
            try {
                long ts = Long.parseLong(parts[0]);
                AlertType type = AlertType.valueOf(parts[1]);
                String actor = parts[2];
                int x = Integer.parseInt(parts[3]);
                int y = Integer.parseInt(parts[4]);
                int z = Integer.parseInt(parts[5]);
                String detail = parts.length >= 7 ? parts[6] : "";
                return new CameraLogEntry(ts, type, actor, detail, x, y, z);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }

    public static final class CameraRecord {
        private final String id;
        private final UUID ownerUuid;
        private final String ownerName;
        private final String partyName;
        private final String partyKey;
        private final String world;
        private final int x;
        private final int y;
        private final int z;
        private int tier;
        private final long createdAt;
        private boolean alertsEnabled;
        private boolean hideEntryNotice;
        private String customName;
        private final List<CameraLogEntry> recentLogs = new ArrayList<>();

        public CameraRecord(String id, UUID ownerUuid, String ownerName, String partyName,
                            String world, int x, int y, int z, int tier, long createdAt) {
            this(id, ownerUuid, ownerName, partyName, world, x, y, z, tier, createdAt, true, false, null);
        }

        public CameraRecord(String id, UUID ownerUuid, String ownerName, String partyName,
                            String world, int x, int y, int z, int tier, long createdAt,
                            boolean alertsEnabled, boolean hideEntryNotice) {
            this(id, ownerUuid, ownerName, partyName, world, x, y, z, tier, createdAt,
                    alertsEnabled, hideEntryNotice, null);
        }

        public CameraRecord(String id, UUID ownerUuid, String ownerName, String partyName,
                            String world, int x, int y, int z, int tier, long createdAt,
                            boolean alertsEnabled, boolean hideEntryNotice, String customName) {
            this.id = id;
            this.ownerUuid = ownerUuid;
            this.ownerName = ownerName;
            this.partyName = partyName;
            this.partyKey = DataManager.toGroupKey(partyName);
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.tier = Math.max(1, Math.min(4, tier));
            this.createdAt = createdAt;
            this.alertsEnabled = alertsEnabled;
            this.hideEntryNotice = hideEntryNotice;
            this.customName = sanitizeCameraName(customName);
        }

        public String getId() { return id; }
        public UUID getOwnerUuid() { return ownerUuid; }
        public String getOwnerName() { return ownerName; }
        public String getPartyName() { return partyName; }
        public String getPartyKey() { return partyKey; }
        public String getWorld() { return world; }
        public int getX() { return x; }
        public int getY() { return y; }
        public int getZ() { return z; }
        public int getChunkX() { return x >> 4; }
        public int getChunkZ() { return z >> 4; }
        public int getTier() { return tier; }
        public void setTier(int tier) { this.tier = Math.max(1, Math.min(4, tier)); }
        public long getCreatedAt() { return createdAt; }
        public boolean isAlertsEnabled() { return alertsEnabled; }
        public void setAlertsEnabled(boolean alertsEnabled) { this.alertsEnabled = alertsEnabled; }
        public boolean isHideEntryNotice() { return hideEntryNotice; }
        public void setHideEntryNotice(boolean hideEntryNotice) { this.hideEntryNotice = hideEntryNotice; }
        public String getCustomName() { return customName; }
        public void setCustomName(String customName) { this.customName = sanitizeCameraName(customName); }
        public boolean hasCustomName() { return customName != null && !customName.isBlank(); }

        /** Returns the custom name if set, otherwise default "#id". */
        public String getDisplayName() {
            return hasCustomName() ? customName : "#" + id;
        }

        /** Returns "CustomName (#id)" if named, otherwise default "#id". */
        public String getDisplayLabel() {
            return hasCustomName() ? customName + " (#" + id + ")" : "#" + id;
        }

        public List<CameraLogEntry> getRecentLogs() {
            return Collections.unmodifiableList(recentLogs);
        }

        public void setRecentLogs(List<CameraLogEntry> entries) {
            recentLogs.clear();
            if (entries != null) {
                int limit = Math.min(entries.size(), MAX_CAMERA_LOGS);
                for (int i = 0; i < limit; i++) {
                    recentLogs.add(entries.get(i));
                }
            }
        }

        public void addLogEntry(CameraLogEntry entry) {
            if (entry == null) {
                return;
            }
            recentLogs.add(0, entry);
            while (recentLogs.size() > MAX_CAMERA_LOGS) {
                recentLogs.remove(recentLogs.size() - 1);
            }
        }

        public void clearRecentLogs() {
            recentLogs.clear();
        }

        public boolean isSameParty(String otherPartyName) {
            return otherPartyName != null && partyKey.equals(DataManager.toGroupKey(otherPartyName));
        }

        public Location toLocation() {
            World w = Bukkit.getWorld(world);
            return w != null ? new Location(w, x, y, z) : null;
        }
    }

    private record ExplosionTrigger(UUID playerUuid, String playerName, long timestamp, boolean guessed) {
        boolean isExpired() {
            return System.currentTimeMillis() - timestamp > TRIGGER_TTL_MS;
        }

        boolean isExpiredForEntity() {
            return System.currentTimeMillis() - timestamp > ENTITY_TRIGGER_TTL_MS;
        }
    }

    private record RecentRedstoneAction(UUID playerUuid, String playerName,
                                        String world, int x, int y, int z, long timestamp) {
        boolean isExpired(long now) {
            return now - timestamp > REDSTONE_ACTION_TTL_MS;
        }
    }

    private record DeviceOwner(UUID playerUuid, String playerName) {
    }

    private record HitTracker(int hits, long lastHitAt) {
    }

    private enum BlockDamageOutcome {
        BROKEN,
        UNLOCKED,
        DAMAGED,
        COOLDOWN
    }

    private enum BlockDamageSource {
        MANUAL,
        EXPLOSION,
        FIRE
    }

    private static final long CONTAINER_UNLOCK_BREAK_COOLDOWN_MS = 5_000L;

    private record BlockHitState(double hits, long lastHitAt, long lastExplosionAt, long lastFireAt, long unlockedAt) {
    }

    private record OutsiderPlacedBlock(String partyKey, long placedAt) {
    }

    private record HologramPair(TextDisplay en, TextDisplay zh) {
        boolean isValid() {
            return en != null && en.isValid() && zh != null && zh.isValid();
        }

        void remove() {
            if (en != null && en.isValid()) en.remove();
            if (zh != null && zh.isValid()) zh.remove();
        }
    }

    private record DamageHologram(TextDisplay display, String worldName, int x, int y, int z,
                                  String chunkKey, long expiresAt) {
    }

    private record DamagedBlockCandidate(Block block, int requiredHits, double distSq) {
    }

    private record PendingRename(String cameraId, long expiresAt) {
    }

    public static final int MAX_CAMERA_NAME_LENGTH = 24;
    private static final long RENAME_PROMPT_TTL_MS = 30_000L;
    private static final long TRIGGER_TTL_MS = 15_000L;
    private static final long ENTITY_TRIGGER_TTL_MS = 60_000L;
    private static final long REDSTONE_ACTION_TTL_MS = 15_000L;
    private static final long BLOCK_HIT_TTL_MS = 10 * 60_000L;
    private static final long CAMERA_DAMAGE_TTL_MS = 5 * 60_000L;
    private static final long FEEDBACK_COOLDOWN_MS = 1_500L;
    private static final long DAMAGE_HOLOGRAM_TTL_MS = 4_000L;
    private static final int MAX_DAMAGE_HOLOGRAMS_GLOBAL = 48;
    private static final int MAX_DAMAGE_HOLOGRAMS_PER_EXPLOSION = 12;
    private static final double DAMAGE_HOLOGRAM_PLAYER_RANGE_SQ = 24.0 * 24.0;
    private static final double HOLOGRAM_MAX_DIST_SQ = 6.5 * 6.5;
    private static final int REDSTONE_SEARCH_RADIUS_SQ = 24 * 24;
    private static final int MAX_DEVICE_OWNERS = 2000;
    private static final long OUTSIDER_PLACED_TTL_MS = 2 * 60 * 60_000L;
    private static final int MAX_OUTSIDER_PLACED_BLOCKS = 4096;
    private static final long OUTSIDER_WATER_CHUNK_TTL_MS = 2 * 60_000L;
    private static final int MAX_CAMERA_LOGS = 27;
    private static final long TERRITORY_HUD_INTERVAL_TICKS = 25L;
    private static final DateTimeFormatter LOG_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final ShiftsPlugin plugin;
    private final SecurityDiscordNotifier discordNotifier;
    private final NamespacedKey cameraFlagKey;
    private final NamespacedKey cameraTierKey;
    private final NamespacedKey cameraNameKey;
    private final NamespacedKey cameraHologramKey;
    private final NamespacedKey damageHologramKey;
    private final NamespacedKey recipeKey;

    private final Map<String, CameraRecord> camerasById = new LinkedHashMap<>();
    private final Map<String, CameraRecord> camerasByCoord = new HashMap<>();
    private final Map<String, CameraRecord> camerasByChunk = new HashMap<>();
    private final Map<String, HologramPair> cameraHolograms = new HashMap<>();
    private final Map<String, DamageHologram> blockDamageHolograms = new HashMap<>();
    private final Map<UUID, Map<String, String>> playerVisibleHolograms = new HashMap<>();

    private final Map<UUID, String> playerLastChunk = new ConcurrentHashMap<>();
    private final Map<String, Long> alertCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> feedbackCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, PendingRename> pendingRenames = new ConcurrentHashMap<>();
    private final Map<String, BlockHitState> blockHitTracker = new ConcurrentHashMap<>();
    private final Map<String, HitTracker> cameraDamageTracker = new ConcurrentHashMap<>();

    private final Map<UUID, ExplosionTrigger> entityExplosionTriggers = new ConcurrentHashMap<>();
    private final Map<String, ExplosionTrigger> blockExplosionTriggers = new ConcurrentHashMap<>();
    private final Map<String, RecentRedstoneAction> recentRedstoneActions = new ConcurrentHashMap<>();
    private final Map<String, DeviceOwner> placedDeviceOwners = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, DeviceOwner> eldest) {
                    return size() > MAX_DEVICE_OWNERS;
                }
            }
    );
    private final Map<String, OutsiderPlacedBlock> outsiderPlacedBlocks = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, OutsiderPlacedBlock> eldest) {
                    return size() > MAX_OUTSIDER_PLACED_BLOCKS;
                }
            }
    );
    private final Map<String, Long> recentOutsiderWaterChunks = new ConcurrentHashMap<>();
    private final Map<String, Long> intruderTrapCooldowns = new ConcurrentHashMap<>();
    private final Map<String, Long> lv4SirenCooldowns = new ConcurrentHashMap<>();

    private BukkitTask maintenanceTask;
    private BukkitTask hologramVisibilityTask;
    private BukkitTask territoryHudTask;
    private volatile boolean logsDirty = false;

    public SecurityCameraManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.discordNotifier = new SecurityDiscordNotifier(plugin);
        this.cameraFlagKey = new NamespacedKey(plugin, "security_camera");
        this.cameraTierKey = new NamespacedKey(plugin, "security_camera_tier");
        this.cameraNameKey = new NamespacedKey(plugin, "security_camera_name");
        this.cameraHologramKey = new NamespacedKey(plugin, "security_camera_hologram");
        this.damageHologramKey = new NamespacedKey(plugin, "security_camera_damage_hologram");
        this.recipeKey = new NamespacedKey(plugin, "security_camera_recipe");
    }

    public SecurityDiscordNotifier getDiscordNotifier() {
        return discordNotifier;
    }

    public void initialize() {
        loadFromData();
        registerRecipe();
        for (Player online : Bukkit.getOnlinePlayers()) {
            recordPlayerActivity(online);
        }
        sweepLoadedStrayHolograms();
        refreshAllHolograms();
        startMaintenanceTask();
    }

    public void shutdown() {
        if (maintenanceTask != null) {
            maintenanceTask.cancel();
            maintenanceTask = null;
        }
        if (hologramVisibilityTask != null) {
            hologramVisibilityTask.cancel();
            hologramVisibilityTask = null;
        }
        if (territoryHudTask != null) {
            territoryHudTask.cancel();
            territoryHudTask = null;
        }
        removeAllHolograms();
        for (Player online : Bukkit.getOnlinePlayers()) {
            recordPlayerActivity(online);
        }
        saveToData();
    }

    private void startMaintenanceTask() {
        if (maintenanceTask != null) {
            maintenanceTask.cancel();
        }
        if (hologramVisibilityTask != null) {
            hologramVisibilityTask.cancel();
        }
        if (territoryHudTask != null) {
            territoryHudTask.cancel();
        }
        // Maintenance runs every 60 seconds
        maintenanceTask = Bukkit.getScheduler().runTaskTimer(plugin, this::runMaintenanceCycle, 1200L, 1200L);
        // Hologram proximity + occlusion + per-player language runs every 0.5 seconds (10 ticks)
        hologramVisibilityTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateAllHologramVisibility, 10L, 10L);
        // Persistent Territory / Wilderness actionbar HUD refreshes every 1.25s (25 ticks) so it stays fixed
        territoryHudTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateAllTerritoryHuds, 10L, TERRITORY_HUD_INTERVAL_TICKS);
    }

    private void runMaintenanceCycle() {
        long now = System.currentTimeMillis();
        boolean dirty = false;

        for (Player online : Bukkit.getOnlinePlayers()) {
            recordPlayerActivity(online);
            dirty = true;
        }

        // Prune fully regenerated or expired in-memory trackers
        blockHitTracker.values().removeIf(h -> getEffectiveBlockDamageHits(h, now) <= 1e-6);
        cameraDamageTracker.entrySet().removeIf(e -> computeEffectiveCameraDamageHits(e.getValue(), now) <= 0);
        recentRedstoneActions.values().removeIf(a -> a.isExpired(now));
        entityExplosionTriggers.values().removeIf(ExplosionTrigger::isExpiredForEntity);
        blockExplosionTriggers.values().removeIf(ExplosionTrigger::isExpired);
        synchronized (outsiderPlacedBlocks) {
            outsiderPlacedBlocks.values().removeIf(e -> now - e.placedAt() > OUTSIDER_PLACED_TTL_MS);
        }
        recentOutsiderWaterChunks.values().removeIf(exp -> now >= exp);
        intruderTrapCooldowns.values().removeIf(exp -> now >= exp);
        long sirenRetentionMs = Math.max(60_000L, plugin.getConfigManager().getSecurityCameraDefenseLv4AlarmSirenCooldownMs());
        lv4SirenCooldowns.values().removeIf(ts -> now - ts > sirenRetentionMs);

        // Audit mcMMO party membership (catches offline kicks / disbanded parties)
        if (McMmoPartyHelper.isMcMmoEnabled() && !camerasById.isEmpty()) {
            List<CameraRecord> orphaned = new ArrayList<>();
            for (CameraRecord cam : camerasById.values()) {
                if (!McMmoPartyHelper.isMemberOfParty(cam.getOwnerUuid(), cam.getPartyName())) {
                    orphaned.add(cam);
                }
            }
            for (CameraRecord cam : orphaned) {
                breakCameraForLeavingMember(cam, cam.getOwnerName());
                dirty = true;
            }
        }

        // Audit 2-week inactivity decay + 2 Discord reminders per group
        if (plugin.getConfigManager().isSecurityCameraDecayEnabled() && !camerasById.isEmpty()) {
            if (auditGroupDecay(now)) {
                dirty = true;
            }
        }

        // Keep loaded camera holograms restored and up to date (e.g. HP recovery or config reload)
        refreshAllHolograms();

        if (logsDirty) {
            logsDirty = false;
            dirty = true;
        }

        if (dirty) {
            plugin.getDataManager().save();
        }
    }

    private boolean auditGroupDecay(long now) {
        Map<String, List<CameraRecord>> byGroup = new LinkedHashMap<>();
        for (CameraRecord cam : camerasById.values()) {
            byGroup.computeIfAbsent(cam.getPartyKey(), ignored -> new ArrayList<>()).add(cam);
        }

        long inactiveLimitMs = plugin.getConfigManager().getSecurityCameraDecayInactiveMs();
        long firstReminderMs = plugin.getConfigManager().getSecurityCameraDecayFirstReminderMs();
        long secondReminderMs = plugin.getConfigManager().getSecurityCameraDecaySecondReminderMs();
        DataManager data = plugin.getDataManager();
        boolean changed = false;

        for (List<CameraRecord> groupCams : byGroup.values()) {
            if (groupCams.isEmpty()) {
                continue;
            }
            String partyName = groupCams.get(0).getPartyName();
            Set<UUID> members = resolveGroupRecipients(partyName, groupCams);

            // If any member is online right now, refresh activity & reset reminders
            boolean anyOnline = false;
            long latestSeen = data.getGroupLastActivity(partyName);
            for (UUID uuid : members) {
                Player online = Bukkit.getPlayer(uuid);
                if (online != null && online.isOnline()) {
                    anyOnline = true;
                    latestSeen = now;
                    break;
                }
                latestSeen = Math.max(latestSeen, data.getPlayerLastSeen(uuid));
            }
            if (anyOnline) {
                data.setGroupLastActivity(partyName, now);
                if (data.getGroupDecayReminderLevel(partyName) != 0) {
                    data.setGroupDecayReminderLevel(partyName, 0);
                }
                changed = true;
                continue;
            }
            if (latestSeen <= 0L) {
                // First time seeing legacy/migrated group: initialize baseline to now
                data.setGroupLastActivity(partyName, now);
                changed = true;
                continue;
            }

            long inactiveFor = Math.max(0L, now - latestSeen);
            if (inactiveFor >= inactiveLimitMs) {
                for (CameraRecord cam : new ArrayList<>(groupCams)) {
                    clearCameraBlockIfLoaded(cam, false);
                    unregisterCamera(cam);
                }
                CameraRecord sample = groupCams.get(0);
                Location sampleLoc = sample.toLocation();
                int ex = sampleLoc != null ? sampleLoc.getBlockX() : sample.getX();
                int ey = sampleLoc != null ? sampleLoc.getBlockY() : sample.getY();
                int ez = sampleLoc != null ? sampleLoc.getBlockZ() : sample.getZ();
                String decayDetail = groupCams.size() == 1
                        ? sample.getDisplayLabel()
                        : groupCams.size() + " claim(s)";
                discordNotifier.sendGroupSecurityAlert(
                        partyName, members,
                        sample.getId(), groupCams.size() == 1 ? sample.getCustomName() : null,
                        sample.getWorld(),
                        sample.getX(), sample.getY(), sample.getZ(),
                        "Inactivity Decay", AlertType.CAMERA_DECAYED,
                        decayDetail, ex, ey, ez
                );
                data.setGroupDecayReminderLevel(partyName, 0);
                changed = true;
            } else {
                int reminderLevel = data.getGroupDecayReminderLevel(partyName);
                long remainingMs = Math.max(60_000L, inactiveLimitMs - inactiveFor);
                if (inactiveFor >= secondReminderMs && reminderLevel < 2) {
                    data.setGroupDecayReminderLevel(partyName, 2);
                    discordNotifier.sendDecayReminder(partyName, members, 2, groupCams.size(), remainingMs);
                    changed = true;
                } else if (inactiveFor >= firstReminderMs && reminderLevel < 1) {
                    data.setGroupDecayReminderLevel(partyName, 1);
                    discordNotifier.sendDecayReminder(partyName, members, 1, groupCams.size(), remainingMs);
                    changed = true;
                }
            }
        }
        return changed;
    }

    public void loadFromData() {
        camerasById.clear();
        camerasByCoord.clear();
        camerasByChunk.clear();
        ConfigurationSection section = plugin.getDataManager().getSecurityCamerasSection();
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) {
                continue;
            }
            String ownerRaw = entry.getString("owner");
            String ownerName = entry.getString("owner-name", "Unknown");
            String partyName = entry.getString("party");
            String world = entry.getString("world");
            int x = entry.getInt("x");
            int y = entry.getInt("y");
            int z = entry.getInt("z");
            int tier = entry.getInt("tier", 1);
            long createdAt = entry.getLong("created-at", System.currentTimeMillis());
            boolean alertsEnabled = entry.getBoolean("alerts-enabled", true);
            boolean hideEntryNotice = entry.getBoolean("hide-entry-notice", false);
            String customName = sanitizeCameraName(entry.getString("name", null));
            if (ownerRaw == null || world == null) {
                continue;
            }
            try {
                UUID ownerUuid = UUID.fromString(ownerRaw);
                if (partyName == null || partyName.isBlank()) {
                    var party = McMmoPartyHelper.getPartyOfMember(ownerUuid);
                    partyName = party != null ? party.getName() : ownerName;
                }
                CameraRecord record = new CameraRecord(
                        id, ownerUuid, ownerName, partyName, world, x, y, z, tier, createdAt,
                        alertsEnabled, hideEntryNotice, customName
                );
                List<String> rawLogs = entry.getStringList("logs");
                if (!rawLogs.isEmpty()) {
                    List<CameraLogEntry> parsedLogs = new ArrayList<>(Math.min(rawLogs.size(), MAX_CAMERA_LOGS));
                    for (String raw : rawLogs) {
                        CameraLogEntry logEntry = CameraLogEntry.deserialize(raw);
                        if (logEntry != null) {
                            parsedLogs.add(logEntry);
                            if (parsedLogs.size() >= MAX_CAMERA_LOGS) {
                                break;
                            }
                        }
                    }
                    record.setRecentLogs(parsedLogs);
                }
                registerInMemory(record);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void saveToData() {
        plugin.getDataManager().clearSecurityCamerasSection();
        for (CameraRecord cam : camerasById.values()) {
            saveCameraRecord(cam);
        }
        logsDirty = false;
        plugin.getDataManager().save();
    }

    private void saveCameraRecord(CameraRecord cam) {
        plugin.getDataManager().saveSecurityCamera(
                cam.getId(), cam.getOwnerUuid(), cam.getOwnerName(), cam.getPartyName(),
                cam.getWorld(), cam.getX(), cam.getY(), cam.getZ(), cam.getTier(), cam.getCreatedAt(),
                cam.isAlertsEnabled(), cam.isHideEntryNotice(), cam.getCustomName()
        );
        plugin.getDataManager().setSecurityCameraLogs(cam.getId(), serializeCameraLogs(cam));
    }

    private List<String> serializeCameraLogs(CameraRecord cam) {
        List<CameraLogEntry> entries = cam.getRecentLogs();
        if (entries.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>(entries.size());
        for (CameraLogEntry entry : entries) {
            out.add(entry.serialize());
        }
        return out;
    }

    private void recordCameraLog(CameraRecord cam, AlertType type, String actorName, String detail, int x, int y, int z) {
        if (cam == null || type == null || !isLoggableAlertType(type)) {
            return;
        }
        cam.addLogEntry(new CameraLogEntry(
                System.currentTimeMillis(),
                type,
                actorName != null ? actorName : "Unknown",
                detail != null ? detail : "",
                x, y, z
        ));
        plugin.getDataManager().setSecurityCameraLogs(cam.getId(), serializeCameraLogs(cam));
        logsDirty = true;
    }

    private static boolean isLoggableAlertType(AlertType type) {
        return switch (type) {
            case ENTRY, BREAK, PLACE, CONTAINER, EXPLOSION, CAMERA_DAMAGED -> true;
            case CAMERA_BROKEN, CAMERA_REMOVED, CAMERA_LEFT_GROUP, CAMERA_DECAYED -> false;
        };
    }

    private void registerInMemory(CameraRecord record) {
        camerasById.put(record.getId(), record);
        camerasByCoord.put(coordKey(record.getWorld(), record.getX(), record.getY(), record.getZ()), record);
        camerasByChunk.put(chunkKey(record.getWorld(), record.getChunkX(), record.getChunkZ()), record);
    }

    private void unregisterCamera(CameraRecord cam) {
        closeCameraGuisFor(cam.getId());
        pendingRenames.values().removeIf(pr -> cam.getId().equals(pr.cameraId()));
        removeCameraHologram(cam);
        camerasById.remove(cam.getId());
        camerasByCoord.remove(coordKey(cam.getWorld(), cam.getX(), cam.getY(), cam.getZ()));
        camerasByChunk.remove(chunkKey(cam.getWorld(), cam.getChunkX(), cam.getChunkZ()));
        cameraDamageTracker.remove(cam.getId());
        String camSuffix = ":" + cam.getId();
        intruderTrapCooldowns.keySet().removeIf(k -> k.endsWith(camSuffix));
        lv4SirenCooldowns.remove(cam.getId());
        plugin.getDataManager().removeSecurityCamera(cam.getId());
        refreshTerritoryHudForChunk(cam.getWorld(), cam.getChunkX(), cam.getChunkZ());
    }

    // --- Floating TextDisplay Holograms (Per-Player EN/ZH, Close-Range, Block-Occluded) ---

    public void refreshAllHolograms() {
        for (CameraRecord cam : camerasById.values()) {
            updateCameraHologram(cam);
        }
        updateAllHologramVisibility();
    }

    public void updateCameraHologram(CameraRecord cam) {
        if (cam == null) {
            return;
        }
        HologramPair pair = ensureCameraHologramPair(cam);
        if (pair == null) {
            return;
        }
        pair.en().text(buildHologramText(cam, "en"));
        pair.zh().text(buildHologramText(cam, "zh"));
    }

    private HologramPair ensureCameraHologramPair(CameraRecord cam) {
        World world = Bukkit.getWorld(cam.getWorld());
        if (world == null || !world.isChunkLoaded(cam.getChunkX(), cam.getChunkZ())) {
            return null;
        }

        HologramPair pair = cameraHolograms.get(cam.getId());
        if (pair == null || !pair.isValid()) {
            if (pair != null) {
                pair.remove();
            }
            removeStrayHologramsForId(world.getChunkAt(cam.getChunkX(), cam.getChunkZ()), cam.getId());
            Location holoLoc = new Location(world, cam.getX() + 0.5, cam.getY() + 1.12, cam.getZ() + 0.5);
            TextDisplay en = spawnCompactDisplay(world, holoLoc, cam.getId());
            TextDisplay zh = spawnCompactDisplay(world, holoLoc, cam.getId());
            en.text(buildHologramText(cam, "en"));
            zh.text(buildHologramText(cam, "zh"));
            pair = new HologramPair(en, zh);
            cameraHolograms.put(cam.getId(), pair);
            // Reset per-player cache for this camera so viewers receive the new entity handles
            for (Map<String, String> shown : playerVisibleHolograms.values()) {
                shown.remove(cam.getId());
            }
        }
        return pair;
    }

    private TextDisplay spawnCompactDisplay(World world, Location loc, String camId) {
        Transformation compactScale = new Transformation(
                new Vector3f(0f, 0f, 0f),
                new AxisAngle4f(),
                new Vector3f(0.55f, 0.55f, 0.55f),
                new AxisAngle4f()
        );
        return world.spawn(loc, TextDisplay.class, td -> {
            td.setVisibleByDefault(false);
            td.setBillboard(Display.Billboard.CENTER);
            td.setAlignment(TextDisplay.TextAlignment.CENTER);
            td.setTransformation(compactScale);
            td.setLineWidth(180);
            td.setShadowed(true);
            td.setSeeThrough(false);
            td.setDefaultBackground(false);
            td.setBackgroundColor(Color.fromARGB(130, 15, 23, 42));
            td.setBrightness(new Display.Brightness(15, 15));
            td.setViewRange(0.18f);
            td.setInvulnerable(true);
            td.setPersistent(false);
            td.getPersistentDataContainer().set(cameraHologramKey, PersistentDataType.STRING, camId);
        });
    }

    public void updateAllHologramVisibility() {
        pruneExpiredDamageHolograms(System.currentTimeMillis());
        if (camerasById.isEmpty()) {
            playerVisibleHolograms.clear();
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            refreshHologramVisibilityForPlayer(player);
        }
    }

    public void refreshHologramVisibilityForPlayer(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Location loc = player.getLocation();
        World world = loc.getWorld();
        if (world == null) {
            return;
        }

        UUID uuid = player.getUniqueId();
        Map<String, String> prevShown = playerVisibleHolograms.computeIfAbsent(uuid, ignored -> new HashMap<>());
        Map<String, String> nowShown = new HashMap<>();

        String playerLang = plugin.getMessageManager().resolveLanguage(player);
        String worldName = world.getName();
        int pcx = loc.getBlockX() >> 4;
        int pcz = loc.getBlockZ() >> 4;

        // Check only the 3x3 chunks surrounding the player (at most 9 O(1) lookups)
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                CameraRecord cam = camerasByChunk.get(chunkKey(worldName, pcx + dx, pcz + dz));
                if (cam == null) {
                    continue;
                }
                if (!canPlayerSeeHologram(player, cam)) {
                    continue;
                }
                HologramPair pair = ensureCameraHologramPair(cam);
                if (pair == null) {
                    continue;
                }
                String prevLang = prevShown.get(cam.getId());
                if (!playerLang.equals(prevLang)) {
                    if ("zh".equals(playerLang)) {
                        player.hideEntity(plugin, pair.en());
                        player.showEntity(plugin, pair.zh());
                    } else {
                        player.hideEntity(plugin, pair.zh());
                        player.showEntity(plugin, pair.en());
                    }
                }
                nowShown.put(cam.getId(), playerLang);
            }
        }

        // Hide any previously shown camera holograms that are now out of range or occluded
        for (String prevCamId : prevShown.keySet()) {
            if (!nowShown.containsKey(prevCamId)) {
                HologramPair pair = cameraHolograms.get(prevCamId);
                if (pair != null) {
                    if (pair.en() != null && pair.en().isValid()) player.hideEntity(plugin, pair.en());
                    if (pair.zh() != null && pair.zh().isValid()) player.hideEntity(plugin, pair.zh());
                }
            }
        }
        prevShown.clear();
        prevShown.putAll(nowShown);
    }

    private boolean canPlayerSeeHologram(Player player, CameraRecord cam) {
        Location eye = player.getEyeLocation();
        World world = eye.getWorld();
        if (world == null || !world.getName().equals(cam.getWorld())) {
            return false;
        }
        double cx = cam.getX() + 0.5;
        double cy = cam.getY() + 0.5;
        double cz = cam.getZ() + 0.5;
        double dx = cx - eye.getX();
        double dy = cy - eye.getY();
        double dz = cz - eye.getZ();
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq > HOLOGRAM_MAX_DIST_SQ) {
            return false;
        }

        // If a non-passable block is placed directly above the camera, hide the hologram
        Block above = world.getBlockAt(cam.getX(), cam.getY() + 1, cam.getZ());
        if (!above.isPassable()) {
            return false;
        }

        // Raytrace from player's eyes to upper camera face to ensure no walls/blocks cover it
        double targetY = cam.getY() + 0.85;
        Vector toCam = new Vector(cx - eye.getX(), targetY - eye.getY(), cz - eye.getZ());
        double dist = toCam.length();
        if (dist < 0.1) {
            return true;
        }
        RayTraceResult hit = world.rayTraceBlocks(eye, toCam.normalize(), dist, FluidCollisionMode.NEVER, true);
        if (hit != null && hit.getHitBlock() != null) {
            Block hitBlock = hit.getHitBlock();
            return hitBlock.getX() == cam.getX()
                    && hitBlock.getY() == cam.getY()
                    && hitBlock.getZ() == cam.getZ();
        }
        return true;
    }

    private Component buildHologramText(CameraRecord cam, String lang) {
        var msg = plugin.getMessageManager();

        int maxHp = plugin.getConfigManager().getSecurityCameraTierHp(cam.getTier());
        int damageDone = getEffectiveCameraDamageHits(cam.getId(), System.currentTimeMillis());
        boolean underAttack = damageDone > 0;
        int currentHp = Math.max(1, maxHp - damageDone);
        String multStr = formatMultiplier(getEffectiveChunkMultiplier(cam));

        String statusKey;
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            statusKey = "camera.hologram-status-inactive";
        } else if (underAttack) {
            statusKey = "camera.hologram-status-attack";
        } else {
            statusKey = "camera.hologram-status-active";
        }
        String statusRaw = msg.getRaw(lang, statusKey);

        Component line1 = msg.getForLang(lang, "camera.hologram-header",
                "{id}", cam.getId(),
                "{camera}", formatSafeDisplayName(cam),
                "{tier}", String.valueOf(cam.getTier()),
                "{status}", statusRaw);

        Component line2 = msg.getForLang(lang, "camera.hologram-stats",
                "{hp}", String.valueOf(currentHp),
                "{max_hp}", String.valueOf(maxHp),
                "{mult}", multStr);

        Component line3;
        if (cam.getTier() < 4) {
            int nextTier = cam.getTier() + 1;
            Material costMat = plugin.getConfigManager().getSecurityCameraTierCostMaterial(nextTier);
            int costAmt = plugin.getConfigManager().getSecurityCameraTierCostAmount(nextTier);
            String costSummary = formatUpgradeCostSummary(nextTier, lang);
            line3 = msg.getForLang(lang, "camera.hologram-upgrade",
                    "{next_tier}", String.valueOf(nextTier),
                    "{cost}", costSummary,
                    "{amount}", String.valueOf(costAmt),
                    "{material}", formatMaterialName(costMat, lang));
        } else {
            line3 = msg.getForLang(lang, "camera.hologram-max-tier");
        }

        return Component.empty()
                .append(line1).append(Component.newline())
                .append(line2).append(Component.newline())
                .append(line3);
    }

    private void removeCameraHologram(CameraRecord cam) {
        if (cam == null) {
            return;
        }
        HologramPair cached = cameraHolograms.remove(cam.getId());
        if (cached != null) {
            cached.remove();
        }
        for (Map<String, String> shown : playerVisibleHolograms.values()) {
            shown.remove(cam.getId());
        }
        World world = Bukkit.getWorld(cam.getWorld());
        if (world != null && world.isChunkLoaded(cam.getChunkX(), cam.getChunkZ())) {
            removeStrayHologramsForId(world.getChunkAt(cam.getChunkX(), cam.getChunkZ()), cam.getId());
        }
    }

    private void removeAllHolograms() {
        for (HologramPair pair : cameraHolograms.values()) {
            if (pair != null) {
                pair.remove();
            }
        }
        cameraHolograms.clear();
        playerVisibleHolograms.clear();
        for (DamageHologram holo : blockDamageHolograms.values()) {
            if (holo != null && holo.display() != null && holo.display().isValid()) {
                holo.display().remove();
            }
        }
        blockDamageHolograms.clear();
        sweepLoadedStrayHolograms();
    }

    private void sweepLoadedStrayHolograms() {
        for (World world : Bukkit.getWorlds()) {
            for (TextDisplay td : world.getEntitiesByClass(TextDisplay.class)) {
                PersistentDataContainer pdc = td.getPersistentDataContainer();
                if (pdc.has(cameraHologramKey, PersistentDataType.STRING)
                        || pdc.has(damageHologramKey, PersistentDataType.STRING)) {
                    td.remove();
                }
            }
        }
    }

    private void removeStrayHologramsForId(Chunk chunk, String camId) {
        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof TextDisplay td) {
                PersistentDataContainer pdc = td.getPersistentDataContainer();
                String tagged = pdc.get(cameraHologramKey, PersistentDataType.STRING);
                if (tagged != null && (camId == null || tagged.equals(camId))) {
                    td.remove();
                } else if (camId == null && pdc.has(damageHologramKey, PersistentDataType.STRING)) {
                    td.remove();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        removeStrayHologramsForId(chunk, null);
        CameraRecord cam = camerasByChunk.get(chunkKey(chunk.getWorld().getName(), chunk.getX(), chunk.getZ()));
        if (cam != null) {
            updateCameraHologram(cam);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        String cKey = chunkKey(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
        CameraRecord cam = camerasByChunk.get(cKey);
        if (cam != null) {
            HologramPair cached = cameraHolograms.remove(cam.getId());
            if (cached != null) {
                cached.remove();
            }
            for (Map<String, String> shown : playerVisibleHolograms.values()) {
                shown.remove(cam.getId());
            }
        }
        removeDamageHologramsInChunk(cKey);
    }

    // --- Temporary Block-Damage Holograms (Optimized Entity-Capped Display) ---

    private boolean showBlockDamageHologram(Block block, double hitsDone, int requiredHits,
                                            Location reference, boolean playerGuaranteedNearby) {
        if (block == null || requiredHits < 1) {
            return false;
        }
        double remaining = Math.max(0.05, Math.round((requiredHits - hitsDone) * 10.0) / 10.0);
        return showBlockStatusHologram(block, buildBlockDamageText(remaining, requiredHits), reference, playerGuaranteedNearby);
    }

    private boolean showContainerUnlockedHologram(Block block, Location reference, boolean playerGuaranteedNearby) {
        if (block == null) {
            return false;
        }
        Component text = plugin.getMessageManager().parse("<#4ade80>🔓 UNLOCKED</#4ade80> <#94a3b8>(1 hit)</#94a3b8>");
        return showBlockStatusHologram(block, text, reference, playerGuaranteedNearby);
    }

    private boolean showBlockStatusHologram(Block block, Component text,
                                            Location reference, boolean playerGuaranteedNearby) {
        if (block == null || text == null) {
            return false;
        }
        String key = coordKey(block);
        long now = System.currentTimeMillis();
        long expiresAt = now + DAMAGE_HOLOGRAM_TTL_MS;

        DamageHologram existing = blockDamageHolograms.get(key);
        if (existing != null && existing.display() != null && existing.display().isValid()) {
            existing.display().text(text);
            blockDamageHolograms.put(key, new DamageHologram(
                    existing.display(), existing.worldName(), existing.x(), existing.y(), existing.z(),
                    existing.chunkKey(), expiresAt));
            return true;
        }

        World world = block.getWorld();
        if (!playerGuaranteedNearby && !hasNearbyPlayer(world,
                block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5, DAMAGE_HOLOGRAM_PLAYER_RANGE_SQ)) {
            return false;
        }

        Location holoLoc = computeDamageHologramLocation(block, reference);
        if (holoLoc == null) {
            return false;
        }

        if (blockDamageHolograms.size() >= MAX_DAMAGE_HOLOGRAMS_GLOBAL) {
            pruneExpiredDamageHolograms(now);
            if (blockDamageHolograms.size() >= MAX_DAMAGE_HOLOGRAMS_GLOBAL) {
                evictSoonestExpiringDamageHologram();
            }
        }

        Transformation tinyScale = new Transformation(
                new Vector3f(0f, 0f, 0f),
                new AxisAngle4f(),
                new Vector3f(0.45f, 0.45f, 0.45f),
                new AxisAngle4f()
        );
        TextDisplay td = world.spawn(holoLoc, TextDisplay.class, display -> {
            display.setBillboard(Display.Billboard.CENTER);
            display.setAlignment(TextDisplay.TextAlignment.CENTER);
            display.setTransformation(tinyScale);
            display.setLineWidth(140);
            display.setShadowed(true);
            display.setSeeThrough(false);
            display.setDefaultBackground(false);
            display.setBackgroundColor(Color.fromARGB(120, 15, 23, 42));
            display.setBrightness(new Display.Brightness(15, 15));
            display.setViewRange(0.20f);
            display.setInvulnerable(true);
            display.setPersistent(false);
            display.text(text);
            display.getPersistentDataContainer().set(damageHologramKey, PersistentDataType.STRING, "1");
        });

        String cKey = chunkKey(world.getName(), block.getX() >> 4, block.getZ() >> 4);
        blockDamageHolograms.put(key, new DamageHologram(
                td, world.getName(), block.getX(), block.getY(), block.getZ(), cKey, expiresAt));
        return true;
    }

    private void showExplosionDamageHolograms(List<DamagedBlockCandidate> candidates, Location center) {
        if (candidates == null || candidates.isEmpty() || center == null || center.getWorld() == null) {
            return;
        }
        if (!hasNearbyPlayer(center.getWorld(), center.getX(), center.getY(), center.getZ(),
                DAMAGE_HOLOGRAM_PLAYER_RANGE_SQ)) {
            return;
        }

        // Prioritize blocks that already have an active hologram (free reuse), then closest to blast center
        candidates.sort((a, b) -> {
            boolean aHas = blockDamageHolograms.containsKey(coordKey(a.block()));
            boolean bHas = blockDamageHolograms.containsKey(coordKey(b.block()));
            if (aHas != bHas) {
                return aHas ? -1 : 1;
            }
            return Double.compare(a.distSq(), b.distSq());
        });

        int shown = 0;
        for (DamagedBlockCandidate candidate : candidates) {
            if (shown >= MAX_DAMAGE_HOLOGRAMS_PER_EXPLOSION) {
                break;
            }
            Block block = candidate.block();
            if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                    || block.getType().isAir()) {
                continue;
            }
            BlockHitState latest = blockHitTracker.get(coordKey(block));
            if (latest == null) {
                continue;
            }
            boolean unlocked = isUnlockBeforeBreakContainer(block)
                    && latest.hits() + 1e-6 >= candidate.requiredHits();
            boolean ok = unlocked
                    ? showContainerUnlockedHologram(block, center, true)
                    : showBlockDamageHologram(block, latest.hits(), candidate.requiredHits(), center, true);
            if (ok) {
                shown++;
            }
        }
    }

    private Location computeDamageHologramLocation(Block block, Location reference) {
        World world = block.getWorld();
        double cx = block.getX() + 0.5;
        double cy = block.getY() + 0.5;
        double cz = block.getZ() + 0.5;

        // Prefer directly above the block if clear
        if (block.getRelative(BlockFace.UP).isPassable()) {
            return new Location(world, cx, block.getY() + 1.06, cz);
        }

        // Otherwise offset cleanly onto the exposed face nearest the player/explosion
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.DOWN};
        double dx = (reference != null && reference.getWorld() == world) ? reference.getX() - cx : 0.0;
        double dy = (reference != null && reference.getWorld() == world) ? reference.getY() - cy : 0.0;
        double dz = (reference != null && reference.getWorld() == world) ? reference.getZ() - cz : 0.0;

        BlockFace bestFace = null;
        double bestDot = Double.NEGATIVE_INFINITY;
        for (BlockFace face : faces) {
            if (!block.getRelative(face).isPassable()) {
                continue;
            }
            double dot = face.getModX() * dx + face.getModY() * dy + face.getModZ() * dz;
            if (bestFace == null || dot > bestDot) {
                bestFace = face;
                bestDot = dot;
            }
        }
        if (bestFace == null) {
            return null;
        }
        double offsetY = bestFace == BlockFace.DOWN ? -0.62 : 0.08;
        return new Location(world,
                cx + bestFace.getModX() * 0.62,
                cy + offsetY,
                cz + bestFace.getModZ() * 0.62);
    }

    private Component buildBlockDamageText(double remaining, int max) {
        int clampedMax = Math.max(1, max);
        double clampedRem = Math.max(0.0, Math.min(remaining, clampedMax));
        double ratio = clampedRem / clampedMax;
        String barColor = ratio > 0.60 ? "#86efac" : (ratio > 0.30 ? "#fde68a" : "#fca5a5");

        int segments = Math.min(clampedMax * 2, 6);
        int filled = clampedRem <= 1e-4 ? 0 : Math.max(1, (int) Math.round(ratio * segments));
        if (clampedRem + 1e-4 < clampedMax && filled == segments && segments > 1) {
            filled = segments - 1;
        }

        StringBuilder sb = new StringBuilder(64);
        sb.append('<').append(barColor).append('>');
        for (int i = 0; i < filled; i++) {
            sb.append('■');
        }
        sb.append("</").append(barColor).append('>');
        if (filled < segments) {
            sb.append("<#475569>");
            for (int i = filled; i < segments; i++) {
                sb.append('□');
            }
            sb.append("</#475569>");
        }
        sb.append(" <white>").append(formatHp(clampedRem)).append('/').append(clampedMax).append("</white>");
        return plugin.getMessageManager().parse(sb.toString());
    }

    private static String formatHp(double value) {
        double rounded = Math.round(value * 10.0) / 10.0;
        if (Math.abs(rounded - Math.rint(rounded)) < 1e-4) {
            return String.valueOf((long) Math.rint(rounded));
        }
        return String.format(Locale.US, "%.1f", rounded);
    }

    private boolean hasNearbyPlayer(World world, double x, double y, double z, double rangeSq) {
        if (world == null) {
            return false;
        }
        for (Player player : world.getPlayers()) {
            Location loc = player.getLocation();
            double dx = loc.getX() - x;
            double dy = loc.getY() - y;
            double dz = loc.getZ() - z;
            if (dx * dx + dy * dy + dz * dz <= rangeSq) {
                return true;
            }
        }
        return false;
    }

    private void removeBlockDamageHologram(String key) {
        DamageHologram holo = blockDamageHolograms.remove(key);
        if (holo != null && holo.display() != null && holo.display().isValid()) {
            holo.display().remove();
        }
    }

    private void removeDamageHologramsInChunk(String cKey) {
        if (blockDamageHolograms.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<String, DamageHologram>> it = blockDamageHolograms.entrySet().iterator();
        while (it.hasNext()) {
            DamageHologram holo = it.next().getValue();
            if (holo.chunkKey().equals(cKey)) {
                if (holo.display() != null && holo.display().isValid()) {
                    holo.display().remove();
                }
                it.remove();
            }
        }
    }

    private void pruneExpiredDamageHolograms(long now) {
        if (blockDamageHolograms.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<String, DamageHologram>> it = blockDamageHolograms.entrySet().iterator();
        while (it.hasNext()) {
            DamageHologram holo = it.next().getValue();
            TextDisplay td = holo.display();
            boolean expired = now >= holo.expiresAt() || td == null || !td.isValid();
            if (!expired) {
                World world = Bukkit.getWorld(holo.worldName());
                if (world == null || !world.isChunkLoaded(holo.x() >> 4, holo.z() >> 4)
                        || world.getBlockAt(holo.x(), holo.y(), holo.z()).getType().isAir()) {
                    expired = true;
                }
            }
            if (expired) {
                if (td != null && td.isValid()) {
                    td.remove();
                }
                it.remove();
            }
        }
    }

    private void evictSoonestExpiringDamageHologram() {
        String oldestKey = null;
        long soonestExpiry = Long.MAX_VALUE;
        for (Map.Entry<String, DamageHologram> entry : blockDamageHolograms.entrySet()) {
            if (entry.getValue().expiresAt() < soonestExpiry) {
                soonestExpiry = entry.getValue().expiresAt();
                oldestKey = entry.getKey();
            }
        }
        if (oldestKey != null) {
            removeBlockDamageHologram(oldestKey);
        }
    }

    public void registerRecipe() {
        Bukkit.removeRecipe(recipeKey);
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        ItemStack result = createCameraItem(plugin.getConfigManager().getDefaultLanguage());
        ShapedRecipe recipe = new ShapedRecipe(recipeKey, result);
        recipe.shape("IRI", "GOG", "ICI");
        recipe.setIngredient('I', Material.IRON_INGOT);
        recipe.setIngredient('R', Material.REDSTONE);
        recipe.setIngredient('G', Material.GLASS_PANE);
        recipe.setIngredient('O', Material.AMETHYST_SHARD);
        recipe.setIngredient('C', Material.COPPER_INGOT);
        Bukkit.addRecipe(recipe);
    }

    public ItemStack createCameraItem(String lang) {
        return createCameraItem(lang, 1, null);
    }

    public ItemStack createCameraItem(String lang, int tier) {
        return createCameraItem(lang, tier, null);
    }

    public ItemStack createCameraItem(String lang, int tier, String customName) {
        int clampedTier = Math.max(1, Math.min(4, tier));
        String cleanName = sanitizeCameraName(customName);
        ItemStack item = new ItemStack(Material.CRYING_OBSIDIAN);
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(16);
        meta.setEnchantmentGlintOverride(true);
        Component display = plugin.getMessageManager().getForLang(lang, "camera.item-name");
        if (cleanName != null) {
            display = display.append(plugin.getMessageManager().parse(
                    " <#475569>—</#475569> <#7dd3fc>" + plugin.getMessageManager().escapeTags(cleanName) + "</#7dd3fc>"));
        }
        if (clampedTier > 1) {
            display = display.append(plugin.getMessageManager().parse(" <#fde68a>[Lv." + clampedTier + "]</#fde68a>"));
        }
        meta.displayName(display);

        List<String> rawLore = plugin.getMessageManager().getRawList(lang, "camera.item-lore");
        String hits = String.valueOf(plugin.getConfigManager().getSecurityCameraTierHp(clampedTier));
        String mult = formatMultiplier(plugin.getConfigManager().getSecurityCameraTierMultiplier(clampedTier));
        var style = plugin.getPartyStyleManager();
        String maxPlayer = style != null && style.getHighestMaxPerPlayer() > style.getBaseMaxPerPlayer()
                ? style.getBaseMaxPerPlayer() + "-" + style.getHighestMaxPerPlayer()
                : String.valueOf(plugin.getConfigManager().getSecurityCameraMaxPerPlayer());
        String maxGroup = style != null && style.getHighestMaxPerGroup() > style.getBaseMaxPerGroup()
                ? style.getBaseMaxPerGroup() + "-" + style.getHighestMaxPerGroup()
                : String.valueOf(plugin.getConfigManager().getSecurityCameraMaxPerGroup());
        List<Component> lore = rawLore.stream()
                .map(line -> plugin.getMessageManager().parse(line
                        .replace("{tier}", String.valueOf(clampedTier))
                        .replace("{hits}", hits)
                        .replace("{mult}", mult)
                        .replace("{max_player}", maxPlayer)
                        .replace("{max_group}", maxGroup)))
                .toList();
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(cameraFlagKey, PersistentDataType.BYTE, (byte) 1);
        pdc.set(cameraTierKey, PersistentDataType.INTEGER, clampedTier);
        if (cleanName != null) {
            pdc.set(cameraNameKey, PersistentDataType.STRING, cleanName);
        }
        item.setItemMeta(meta);
        return item;
    }

    private int getCameraItemTier(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return 1;
        }
        Integer tier = item.getItemMeta().getPersistentDataContainer().get(cameraTierKey, PersistentDataType.INTEGER);
        return tier != null ? Math.max(1, Math.min(4, tier)) : 1;
    }

    private String getCameraItemName(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return sanitizeCameraName(item.getItemMeta().getPersistentDataContainer().get(cameraNameKey, PersistentDataType.STRING));
    }

    public static String sanitizeCameraName(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(raw.length());
        boolean prevSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '§') {
                // Skip legacy color formatting code if present
                if (i + 1 < raw.length()) {
                    i++;
                }
                continue;
            }
            if (c < 0x20 || c == 0x7F) {
                c = ' ';
            }
            if (Character.isWhitespace(c)) {
                if (!prevSpace && sb.length() > 0) {
                    sb.append(' ');
                    prevSpace = true;
                }
            } else {
                sb.append(c);
                prevSpace = false;
            }
        }
        String trimmed = sb.toString().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public String formatSafeDisplayName(CameraRecord cam) {
        return cam == null ? "" : plugin.getMessageManager().escapeTags(cam.getDisplayName());
    }

    public String formatSafeDisplayLabel(CameraRecord cam) {
        return cam == null ? "" : plugin.getMessageManager().escapeTags(cam.getDisplayLabel());
    }

    public boolean isResetKeyword(String input) {
        if (input == null) {
            return true;
        }
        String trimmed = input.trim();
        return trimmed.isEmpty()
                || trimmed.equalsIgnoreCase("reset")
                || trimmed.equalsIgnoreCase("clear")
                || trimmed.equalsIgnoreCase("default")
                || trimmed.equals("重置")
                || trimmed.equals("默认");
    }

    public boolean renameCamera(Player actor, CameraRecord cam, String rawInput) {
        if (actor == null || cam == null) {
            return false;
        }
        if (!isGroupMember(cam, actor.getUniqueId())) {
            plugin.getMessageManager().send(actor, "camera.rename-not-member");
            actor.playSound(actor.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (camerasById.get(cam.getId()) != cam) {
            return false;
        }

        if (isResetKeyword(rawInput)) {
            cam.setCustomName(null);
            saveCameraRecord(cam);
            plugin.getDataManager().save();
            updateCameraHologram(cam);
            refreshTerritoryHudForChunk(cam.getWorld(), cam.getChunkX(), cam.getChunkZ());
            actor.playSound(actor.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 0.95f);
            plugin.getMessageManager().send(actor, "camera.rename-reset", "{id}", cam.getId());
            return true;
        }

        String sanitized = sanitizeCameraName(rawInput);
        if (sanitized == null) {
            plugin.getMessageManager().send(actor, "camera.rename-invalid");
            actor.playSound(actor.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (sanitized.length() > MAX_CAMERA_NAME_LENGTH) {
            plugin.getMessageManager().send(actor, "camera.rename-too-long",
                    "{max}", String.valueOf(MAX_CAMERA_NAME_LENGTH));
            actor.playSound(actor.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }

        cam.setCustomName(sanitized);
        saveCameraRecord(cam);
        plugin.getDataManager().save();
        updateCameraHologram(cam);
        refreshTerritoryHudForChunk(cam.getWorld(), cam.getChunkX(), cam.getChunkZ());
        actor.playSound(actor.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.85f, 1.35f);
        plugin.getMessageManager().send(actor, "camera.renamed",
                "{id}", cam.getId(),
                "{name}", plugin.getMessageManager().escapeTags(sanitized));
        return true;
    }

    public void beginChatRename(Player player, CameraRecord cam) {
        if (player == null || cam == null) {
            return;
        }
        if (!isGroupMember(cam, player.getUniqueId())) {
            sendThrottledActionBar(player, "camera.rename-not-member");
            return;
        }
        pendingRenames.put(player.getUniqueId(), new PendingRename(cam.getId(), System.currentTimeMillis() + RENAME_PROMPT_TTL_MS));
        player.closeInventory();
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.25f);
        plugin.getMessageManager().send(player, "camera.rename-prompt",
                "{id}", cam.getId(),
                "{camera}", formatSafeDisplayName(cam),
                "{max}", String.valueOf(MAX_CAMERA_NAME_LENGTH));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCameraRenameChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        PendingRename pending = pendingRenames.remove(player.getUniqueId());
        if (pending == null) {
            return;
        }
        if (System.currentTimeMillis() > pending.expiresAt()) {
            return;
        }
        event.setCancelled(true);
        String input = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            CameraRecord cam = camerasById.get(pending.cameraId());
            if (cam == null) {
                plugin.getMessageManager().send(player, "camera.not-found", "{id}", pending.cameraId());
                return;
            }
            if (input.equalsIgnoreCase("cancel") || input.equals("取消")) {
                plugin.getMessageManager().send(player, "camera.rename-cancelled");
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.9f);
                openCameraGui(player, cam, false);
                return;
            }
            if (renameCamera(player, cam, input)) {
                openCameraGui(player, cam, false);
            }
        });
    }

    private static String formatMultiplier(double mult) {
        if (Math.abs(mult - Math.rint(mult)) < 0.01) {
            return String.valueOf((int) Math.rint(mult));
        }
        return String.format(Locale.ROOT, "%.1f", mult);
    }

    public boolean isCameraItem(ItemStack item) {
        if (item == null || !isCameraBlockMaterial(item.getType()) || !item.hasItemMeta()) {
            return false;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        Byte flag = pdc.get(cameraFlagKey, PersistentDataType.BYTE);
        return flag != null && flag == (byte) 1;
    }

    private static boolean isCameraBlockMaterial(Material mat) {
        return mat == Material.CRYING_OBSIDIAN || mat == Material.SOUL_LANTERN;
    }

    private static boolean isDiamondOrBetterPickaxe(ItemStack item) {
        if (item == null) {
            return false;
        }
        Material mat = item.getType();
        return mat == Material.DIAMOND_PICKAXE || mat == Material.NETHERITE_PICKAXE;
    }

    public List<CameraRecord> getCamerasPlacedBy(UUID ownerUuid) {
        List<CameraRecord> list = new ArrayList<>();
        for (CameraRecord cam : camerasById.values()) {
            if (cam.getOwnerUuid().equals(ownerUuid)) {
                list.add(cam);
            }
        }
        return list;
    }

    public List<CameraRecord> getCamerasForParty(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return Collections.emptyList();
        }
        String key = DataManager.toGroupKey(partyName);
        List<CameraRecord> list = new ArrayList<>();
        for (CameraRecord cam : camerasById.values()) {
            if (cam.getPartyKey().equals(key)) {
                list.add(cam);
            }
        }
        return list;
    }

    public int getTotalCameraCount() {
        return camerasById.size();
    }

    public CameraRecord getCameraForChunk(Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return null;
        }
        return camerasByChunk.get(chunkKey(loc.getWorld().getName(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4));
    }

    public CameraRecord getCameraForChunk(Block block) {
        if (block == null) {
            return null;
        }
        return camerasByChunk.get(chunkKey(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4));
    }

    public CameraRecord getCameraById(String id) {
        if (id == null) {
            return null;
        }
        return camerasById.get(id);
    }

    public boolean removeCameraById(Player requester, String id) {
        CameraRecord cam = camerasById.get(id);
        if (cam == null) {
            return false;
        }
        boolean isPlacer = cam.getOwnerUuid().equals(requester.getUniqueId());
        boolean isLeader = McMmoPartyHelper.isPartyLeader(requester.getUniqueId(), cam.getPartyName());
        if (!isPlacer && !isLeader) {
            return false;
        }
        Location loc = cam.toLocation();
        if (loc != null && loc.getWorld() != null) {
            loc.getWorld().getChunkAt(cam.getChunkX(), cam.getChunkZ());
        }
        clearCameraBlockIfLoaded(cam, false);
        unregisterCamera(cam);
        plugin.getDataManager().save();

        dispatchGroupAlert(
                cam,
                requester.getName(),
                AlertType.CAMERA_REMOVED,
                cam.getDisplayLabel() + " (/e cam remove)",
                loc != null ? loc : requester.getLocation(),
                null
        );
        return true;
    }

    public void handleMemberLeftParty(UUID memberUuid, String memberName, String oldPartyName) {
        if (memberUuid == null || oldPartyName == null || oldPartyName.isBlank()) {
            return;
        }
        String oldKey = DataManager.toGroupKey(oldPartyName);
        List<CameraRecord> toBreak = new ArrayList<>();
        for (CameraRecord cam : camerasById.values()) {
            if (cam.getOwnerUuid().equals(memberUuid) && cam.getPartyKey().equals(oldKey)) {
                toBreak.add(cam);
            }
        }
        if (toBreak.isEmpty()) {
            return;
        }
        for (CameraRecord cam : toBreak) {
            breakCameraForLeavingMember(cam, memberName);
        }
        plugin.getDataManager().save();
    }

    private void breakCameraForLeavingMember(CameraRecord cam, String memberName) {
        clearCameraBlockIfLoaded(cam, true);
        unregisterCamera(cam);

        Location loc = cam.toLocation();
        Set<UUID> recipients = new LinkedHashSet<>(McMmoPartyHelper.getPartyMemberUuids(cam.getPartyName()));
        recipients.add(cam.getOwnerUuid());
        dispatchGroupAlert(
                cam,
                memberName != null ? memberName : cam.getOwnerName(),
                AlertType.CAMERA_LEFT_GROUP,
                cam.getDisplayLabel(),
                loc,
                recipients
        );
    }

    private void clearCameraBlockIfLoaded(CameraRecord cam, boolean dropCameraItem) {
        World world = Bukkit.getWorld(cam.getWorld());
        if (world == null || !world.isChunkLoaded(cam.getChunkX(), cam.getChunkZ())) {
            return;
        }
        Block block = world.getBlockAt(cam.getX(), cam.getY(), cam.getZ());
        if (isCameraBlockMaterial(block.getType())) {
            block.setType(Material.AIR);
            if (dropCameraItem) {
                world.dropItemNaturally(
                        block.getLocation().add(0.5, 0.5, 0.5),
                        createCameraItem(plugin.getConfigManager().getDefaultLanguage())
                );
            }
        }
    }

    // --- Group Activity, Material Durability & Camera Upgrades ---

    private void recordPlayerActivity(Player player) {
        long now = System.currentTimeMillis();
        DataManager data = plugin.getDataManager();
        data.setPlayerLastSeen(player.getUniqueId(), now);
        data.setPlayerDetectedLanguage(player.getUniqueId(), plugin.getMessageManager().detectClientLanguage(player));
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName != null) {
            data.setGroupLastActivity(partyName, now);
            if (data.getGroupDecayReminderLevel(partyName) != 0) {
                data.setGroupDecayReminderLevel(partyName, 0);
            }
        }
    }

    public double getEffectiveChunkMultiplier(CameraRecord cam) {
        return plugin.getConfigManager().getSecurityCameraTierMultiplier(cam.getTier());
    }

    public int getRequiredBlockHits(CameraRecord cam, Material mat) {
        if (cam == null || mat == null || mat.isAir()) {
            return 1;
        }
        boolean specialProtected = isLockableDoorOrGateMaterial(mat) || isLockableContainerMaterial(mat);
        if (!specialProtected && (!mat.isSolid() || mat.getHardness() <= 0.0f)) {
            return 1;
        }
        int baseHits = getMaterialBaseHits(mat);
        double scaled = baseHits * getEffectiveChunkMultiplier(cam);
        int maxHits = plugin.getConfigManager().getSecurityCameraMaxBlockHits();
        return Math.max(1, Math.min(maxHits, (int) Math.ceil(scaled - 1e-6)));
    }

    private int getEffectiveRequiredBlockHits(CameraRecord cam, Block block) {
        if (cam == null || block == null) {
            return 1;
        }
        Block canonical = getCanonicalProtectedBlock(block);
        int required;
        if (isLockableDoorOrGateMaterial(canonical.getType()) && isDoorSpamCluster(canonical, cam)) {
            required = getRequiredBlockHits(cam, Material.STONE_BRICKS);
        } else {
            required = getRequiredBlockHits(cam, canonical.getType());
        }
        if (isSupportingProtectedDoor(canonical, cam)) {
            Block above = canonical.getRelative(BlockFace.UP);
            CameraRecord aboveClaim = getCameraForChunk(above);
            if (aboveClaim != null) {
                int doorHits = isDoorSpamCluster(above, aboveClaim)
                        ? getRequiredBlockHits(aboveClaim, Material.STONE_BRICKS)
                        : getRequiredBlockHits(aboveClaim, above.getType());
                required = Math.max(required, doorHits);
            }
        }
        return required;
    }

    /**
     * Prevents "door-wall" and "trapdoor-cube" spam by detecting connected clusters of 3+
     * touching claimed doors/trapdoors/gates (single & normal double doors keep full armor).
     * Ignores outsider-placed blocks so raiders cannot place trapdoors to nerf a base's door.
     */
    private boolean isDoorSpamCluster(Block block, CameraRecord claim) {
        if (block == null || claim == null
                || !plugin.getConfigManager().isSecurityCameraAntiDoorSpam()) {
            return false;
        }
        int maxCluster = plugin.getConfigManager().getSecurityCameraMaxConnectedDoors();
        if (maxCluster <= 0) {
            return false;
        }
        Block start = getCanonicalProtectedBlock(block);
        if (!isLockableDoorOrGateMaterial(start.getType())) {
            return false;
        }

        Set<String> visited = new HashSet<>(8);
        ArrayDeque<Block> queue = new ArrayDeque<>(8);
        visited.add(coordKey(start));
        queue.add(start);

        while (!queue.isEmpty() && visited.size() <= maxCluster) {
            Block current = queue.poll();
            boolean isTwoTall = current.getBlockData() instanceof Door;
            int minDy = -1;
            int maxDy = isTwoTall ? 2 : 1;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = minDy; dy <= maxDy; dy++) {
                        if (dx == 0 && dz == 0 && (dy == 0 || (isTwoTall && dy == 1))) {
                            continue;
                        }
                        Block neighbor = current.getRelative(dx, dy, dz);
                        if (!isLockableDoorOrGateMaterial(neighbor.getType())) {
                            continue;
                        }
                        Block neighborCanon = getCanonicalProtectedBlock(neighbor);
                        String nKey = coordKey(neighborCanon);
                        if (visited.contains(nKey)) {
                            continue;
                        }
                        CameraRecord neighborClaim = getCameraForChunk(neighborCanon);
                        if (neighborClaim == null
                                || !neighborClaim.isSameParty(claim.getPartyName())
                                || isOutsiderPlacedInClaim(neighborCanon, neighborClaim)) {
                            continue;
                        }
                        visited.add(nKey);
                        if (visited.size() > maxCluster) {
                            return true;
                        }
                        queue.add(neighborCanon);
                    }
                }
            }
        }
        return false;
    }

    private Block findDoubleChestPartner(Block block) {
        if (block == null) {
            return null;
        }
        Material type = block.getType();
        if (type != Material.CHEST && type != Material.TRAPPED_CHEST) {
            return null;
        }
        if (!(block.getBlockData() instanceof org.bukkit.block.data.type.Chest chestData)
                || chestData.getType() == org.bukkit.block.data.type.Chest.Type.SINGLE) {
            return null;
        }
        if (block.getState() instanceof org.bukkit.block.Chest chestState
                && chestState.getInventory().getHolder() instanceof org.bukkit.block.DoubleChest dc) {
            if (dc.getLeftSide() instanceof org.bukkit.block.Chest left
                    && dc.getRightSide() instanceof org.bukkit.block.Chest right) {
                Block lb = left.getBlock();
                Block rb = right.getBlock();
                if (lb.equals(block)) {
                    return rb;
                }
                if (rb.equals(block)) {
                    return lb;
                }
            }
        }
        return null;
    }

    private Block getCanonicalProtectedBlock(Block block) {
        if (block == null) {
            return null;
        }
        if (block.getBlockData() instanceof Door door && door.getHalf() == Bisected.Half.TOP) {
            Block below = block.getRelative(BlockFace.DOWN);
            if (below.getType() == block.getType()) {
                return below;
            }
        }
        Block chestPartner = findDoubleChestPartner(block);
        if (chestPartner != null) {
            if (chestPartner.getX() < block.getX()
                    || (chestPartner.getX() == block.getX() && chestPartner.getZ() < block.getZ())
                    || (chestPartner.getX() == block.getX() && chestPartner.getZ() == block.getZ()
                        && chestPartner.getY() < block.getY())) {
                return chestPartner;
            }
        }
        return block;
    }

    private boolean isSupportingProtectedDoor(Block block, CameraRecord claim) {
        if (block == null || claim == null
                || !plugin.getConfigManager().isSecurityCameraProtectDoorSupportBlock()) {
            return false;
        }
        Block above = block.getRelative(BlockFace.UP);
        if (!isDoorMaterial(above.getType()) || !(above.getBlockData() instanceof Door door)
                || door.getHalf() != Bisected.Half.BOTTOM) {
            return false;
        }
        CameraRecord aboveClaim = getCameraForChunk(above);
        return aboveClaim != null
                && aboveClaim.isSameParty(claim.getPartyName())
                && !isOutsiderPlacedInClaim(above, aboveClaim);
    }

    private void clearProtectedBlockTracking(Block block) {
        if (block == null) {
            return;
        }
        String rawKey = coordKey(block);
        outsiderPlacedBlocks.remove(rawKey);
        blockHitTracker.remove(rawKey);
        removeBlockDamageHologram(rawKey);

        Block canonical = getCanonicalProtectedBlock(block);
        if (!canonical.equals(block)) {
            String canonKey = coordKey(canonical);
            outsiderPlacedBlocks.remove(canonKey);
            blockHitTracker.remove(canonKey);
            removeBlockDamageHologram(canonKey);
        } else if (block.getBlockData() instanceof Door) {
            Block above = block.getRelative(BlockFace.UP);
            if (above.getType() == block.getType()) {
                String topKey = coordKey(above);
                outsiderPlacedBlocks.remove(topKey);
                blockHitTracker.remove(topKey);
                removeBlockDamageHologram(topKey);
            }
        }
    }

    private static boolean isMetalDoorMaterial(Material mat) {
        if (mat == null) {
            return false;
        }
        String name = mat.name();
        return mat == Material.IRON_DOOR
                || mat == Material.IRON_TRAPDOOR
                || name.endsWith("COPPER_DOOR")
                || name.endsWith("COPPER_TRAPDOOR");
    }

    private static boolean isDoorMaterial(Material mat) {
        if (mat == null) {
            return false;
        }
        return isMetalDoorMaterial(mat) || mat.name().endsWith("_DOOR");
    }

    private static boolean isGateOrTrapdoorMaterial(Material mat) {
        if (mat == null || isDoorMaterial(mat)) {
            return false;
        }
        String name = mat.name();
        return name.endsWith("_TRAPDOOR") || name.endsWith("_FENCE_GATE");
    }

    private static boolean isLockableDoorOrGateMaterial(Material mat) {
        return isDoorMaterial(mat) || isGateOrTrapdoorMaterial(mat);
    }

    private static boolean isLockableContainerMaterial(Material mat) {
        if (mat == null || mat == Material.ENDER_CHEST) {
            return false;
        }
        String name = mat.name();
        return mat == Material.CHEST
                || mat == Material.TRAPPED_CHEST
                || mat == Material.BARREL
                || mat == Material.FURNACE
                || mat == Material.BLAST_FURNACE
                || mat == Material.SMOKER
                || mat == Material.HOPPER
                || mat == Material.DISPENSER
                || mat == Material.DROPPER
                || mat == Material.BREWING_STAND
                || mat == Material.CRAFTER
                || mat == Material.DECORATED_POT
                || mat == Material.CHISELED_BOOKSHELF
                || name.endsWith("SHULKER_BOX");
    }

    private static boolean isLockableContainer(Block block) {
        if (block == null) {
            return false;
        }
        Material mat = block.getType();
        if (mat == Material.ENDER_CHEST) {
            return false;
        }
        return isLockableContainerMaterial(mat) || block.getState() instanceof Container;
    }

    private boolean isUnlockBeforeBreakContainer(Block block) {
        return block != null
                && plugin.getConfigManager().isSecurityCameraLockContainers()
                && isLockableContainer(block);
    }

    private boolean isContainerUnlocked(Block block, CameraRecord claim, long now) {
        if (block == null || claim == null || !isUnlockBeforeBreakContainer(block)) {
            return false;
        }
        Block canonical = getCanonicalProtectedBlock(block);
        BlockHitState state = blockHitTracker.get(coordKey(canonical));
        if (state == null) {
            return false;
        }
        int requiredHits = getEffectiveRequiredBlockHits(claim, canonical);
        double effectiveHits = getEffectiveBlockDamageHits(state, now);
        return effectiveHits + 1e-6 >= requiredHits;
    }

    private void touchContainerUnlockActivity(Block block, long now) {
        if (block == null) {
            return;
        }
        Block canonical = getCanonicalProtectedBlock(block);
        String key = coordKey(canonical);
        BlockHitState prev = blockHitTracker.get(key);
        if (prev == null) {
            return;
        }
        double effectiveHits = getEffectiveBlockDamageHits(prev, now);
        if (effectiveHits > 1e-6) {
            blockHitTracker.put(key, new BlockHitState(
                    effectiveHits, now, prev.lastExplosionAt(), prev.lastFireAt(), prev.unlockedAt()));
        }
    }

    private void preserveUnlockedPartnerOnChestBreak(Block brokenBlock, Block chestPartner, int requiredHits, long now) {
        if (brokenBlock == null) {
            return;
        }
        String brokenKey = coordKey(brokenBlock);
        outsiderPlacedBlocks.remove(brokenKey);
        blockHitTracker.remove(brokenKey);
        removeBlockDamageHologram(brokenKey);
        if (chestPartner != null) {
            String partnerKey = coordKey(chestPartner);
            blockHitTracker.put(partnerKey, new BlockHitState(requiredHits, now, 0L, 0L, 0L));
            removeBlockDamageHologram(partnerKey);
        }
    }

    private static boolean isLockableSwitchMaterial(Material mat) {
        if (mat == null) {
            return false;
        }
        String name = mat.name();
        return mat == Material.LEVER
                || mat == Material.TRIPWIRE
                || mat == Material.TRIPWIRE_HOOK
                || name.endsWith("_BUTTON")
                || name.endsWith("_PRESSURE_PLATE");
    }

    private int getMaterialBaseHits(Material mat) {
        String name = mat.name();
        // Tier 5b: Iron & Copper armored doors/trapdoors (strongest breach targets)
        if (isMetalDoorMaterial(mat)) {
            return plugin.getConfigManager().getSecurityCameraMetalDoorHits();
        }
        // Tier 5a: Wooden doors (still take longer to break than obsidian!)
        if (isDoorMaterial(mat)) {
            return plugin.getConfigManager().getSecurityCameraDoorHits();
        }
        // Tier 4: Endgame bunker materials
        if (mat == Material.OBSIDIAN
                || mat == Material.CRYING_OBSIDIAN
                || mat == Material.ANCIENT_DEBRIS
                || mat == Material.NETHERITE_BLOCK
                || mat == Material.REINFORCED_DEEPSLATE
                || mat == Material.RESPAWN_ANCHOR
                || mat == Material.ENCHANTING_TABLE
                || mat == Material.ENDER_CHEST
                || mat == Material.LODESTONE) {
            return plugin.getConfigManager().getSecurityCameraBunkerHits();
        }
        // Tier 3b: Reinforced wooden trapdoors & fence gates
        if (isGateOrTrapdoorMaterial(mat)) {
            return plugin.getConfigManager().getSecurityCameraGateHits();
        }
        // Tier 3a: Locked storage & utility containers (chests, furnaces, shulkers, barrels, etc.)
        if (isLockableContainerMaterial(mat)) {
            return plugin.getConfigManager().getSecurityCameraContainerHits();
        }
        // Tier 3: Heavy fortification blocks
        if (name.contains("DEEPSLATE")
                || name.contains("BLACKSTONE")
                || name.contains("BASALT")
                || name.contains("END_STONE")
                || name.contains("ANVIL")
                || mat == Material.IRON_BLOCK
                || mat == Material.GOLD_BLOCK
                || mat == Material.DIAMOND_BLOCK
                || mat == Material.EMERALD_BLOCK
                || mat == Material.RAW_IRON_BLOCK
                || mat == Material.RAW_GOLD_BLOCK
                || mat == Material.IRON_BARS
                || mat == Material.CHAIN
                || mat == Material.PISTON
                || mat == Material.STICKY_PISTON
                || mat == Material.OBSERVER
                || mat == Material.BEACON
                || mat == Material.SPAWNER) {
            return plugin.getConfigManager().getSecurityCameraHeavyHits();
        }
        // Tier 2: Standard masonry
        if (name.contains("STONE")
                || name.contains("BRICK")
                || name.contains("COPPER")
                || name.contains("TERRACOTTA")
                || (name.endsWith("_CONCRETE") && !name.contains("POWDER"))
                || name.contains("PRISMARINE")
                || name.contains("QUARTZ")
                || name.contains("GRANITE")
                || name.contains("DIORITE")
                || name.contains("ANDESITE")
                || name.contains("TUFF")
                || name.contains("CALCITE")
                || name.contains("AMETHYST")
                || name.contains("PURPUR")
                || name.contains("DRIPSTONE")
                || mat == Material.PACKED_MUD) {
            return plugin.getConfigManager().getSecurityCameraMasonryHits();
        }
        // Tier 1: Soft / easy blocks (wood, dirt, glass, wool, etc.)
        return plugin.getConfigManager().getSecurityCameraSoftHits();
    }

    public boolean tryUpgradeCamera(Player actor, CameraRecord cam) {
        if (actor == null || cam == null) {
            return false;
        }
        if (!isGroupMember(cam, actor.getUniqueId())) {
            sendThrottledActionBar(actor, "camera.upgrade-not-member");
            return false;
        }
        int currentTier = cam.getTier();
        if (currentTier >= 4) {
            sendThrottledActionBar(actor, "camera.upgrade-max",
                    "{id}", cam.getId(),
                    "{camera}", formatSafeDisplayLabel(cam));
            return false;
        }
        int nextTier = currentTier + 1;
        Material costMat = plugin.getConfigManager().getSecurityCameraTierCostMaterial(nextTier);
        int costAmt = plugin.getConfigManager().getSecurityCameraTierCostAmount(nextTier);
        Material extraMat = plugin.getConfigManager().getSecurityCameraTierExtraCostMaterial(nextTier);
        int extraAmt = plugin.getConfigManager().getSecurityCameraTierExtraCostAmount(nextTier);
        boolean hasExtra = extraMat != null && extraAmt > 0;

        if (actor.getGameMode() != GameMode.CREATIVE) {
            boolean enough;
            if (hasExtra && extraMat == costMat) {
                enough = countMaterial(actor, costMat) >= (costAmt + extraAmt);
            } else {
                enough = countMaterial(actor, costMat) >= costAmt
                        && (!hasExtra || countMaterial(actor, extraMat) >= extraAmt);
            }
            if (!enough) {
                String lang = plugin.getMessageManager().resolveLanguage(actor);
                sendThrottledActionBar(actor, "camera.upgrade-need-items",
                        "{tier}", String.valueOf(nextTier),
                        "{cost}", formatUpgradeCostSummary(nextTier, lang),
                        "{amount}", String.valueOf(costAmt),
                        "{material}", formatMaterialName(costMat, lang));
                return false;
            }
            actor.getInventory().removeItem(new ItemStack(costMat, costAmt));
            if (hasExtra) {
                actor.getInventory().removeItem(new ItemStack(extraMat, extraAmt));
            }
        }

        cam.setTier(nextTier);
        cameraDamageTracker.remove(cam.getId());
        saveCameraRecord(cam);
        plugin.getDataManager().save();
        updateCameraHologram(cam);

        Location loc = cam.toLocation();
        if (loc != null && loc.getWorld() != null) {
            loc.getWorld().playSound(loc, Sound.BLOCK_BEACON_POWER_SELECT, 0.9f, 1.2f);
            loc.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, loc.clone().add(0.5, 0.7, 0.5), 18, 0.4, 0.4, 0.4, 0.05);
        }

        int newHp = plugin.getConfigManager().getSecurityCameraTierHp(nextTier);
        String multStr = formatMultiplier(plugin.getConfigManager().getSecurityCameraTierMultiplier(nextTier));
        String camLabel = formatSafeDisplayLabel(cam);
        plugin.getMessageManager().sendActionBar(actor, "camera.upgraded",
                "{id}", cam.getId(),
                "{camera}", camLabel,
                "{group}", cam.getPartyName(),
                "{player}", actor.getName(),
                "{tier}", String.valueOf(nextTier),
                "{hp}", String.valueOf(newHp),
                "{mult}", multStr);
        for (Player member : collectOnlineRecipients(cam.getPartyName(), List.of(cam.getOwnerUuid()))) {
            if (!member.getUniqueId().equals(actor.getUniqueId())) {
                plugin.getMessageManager().sendActionBar(member, "camera.upgraded",
                        "{id}", cam.getId(),
                        "{camera}", camLabel,
                        "{group}", cam.getPartyName(),
                        "{player}", actor.getName(),
                        "{tier}", String.valueOf(nextTier),
                        "{hp}", String.valueOf(newHp),
                        "{mult}", multStr);
                member.playSound(member.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.3f);
            }
        }
        return true;
    }

    private String formatUpgradeCostSummary(int targetTier, String lang) {
        Material costMat = plugin.getConfigManager().getSecurityCameraTierCostMaterial(targetTier);
        int costAmt = plugin.getConfigManager().getSecurityCameraTierCostAmount(targetTier);
        Material extraMat = plugin.getConfigManager().getSecurityCameraTierExtraCostMaterial(targetTier);
        int extraAmt = plugin.getConfigManager().getSecurityCameraTierExtraCostAmount(targetTier);
        String primary = costAmt + "x " + formatMaterialName(costMat, lang);
        if (extraMat != null && extraAmt > 0) {
            return primary + " + " + extraAmt + "x " + formatMaterialName(extraMat, lang);
        }
        return primary;
    }

    private static String formatMaterialName(Material mat, String lang) {
        if ("zh".equalsIgnoreCase(lang)) {
            return switch (mat) {
                case IRON_BLOCK -> "铁块";
                case IRON_INGOT -> "铁锭";
                case GOLD_BLOCK -> "金块";
                case GOLD_INGOT -> "金锭";
                case DIAMOND_BLOCK -> "钻石块";
                case DIAMOND -> "钻石";
                case EMERALD_BLOCK -> "绿宝石块";
                case EMERALD -> "绿宝石";
                case COPPER_BLOCK -> "铜块";
                case COPPER_INGOT -> "铜锭";
                case OBSIDIAN -> "黑曜石";
                case CRYING_OBSIDIAN -> "哭泣的黑曜石";
                case NETHERITE_INGOT -> "下界合金锭";
                case NETHERITE_BLOCK -> "下界合金块";
                case AMETHYST_SHARD -> "紫水晶碎片";
                case AMETHYST_BLOCK -> "紫水晶块";
                case GLOW_INK_SAC -> "荧光墨囊";
                case SCULK_SENSOR -> "幽匿感测体";
                case CALIBRATED_SCULK_SENSOR -> "校频幽匿感测体";
                case ECHO_SHARD -> "回响碎片";
                case HEART_OF_THE_SEA -> "海洋之心";
                case PRISMARINE_CRYSTALS -> "海晶砂粒";
                case PRISMARINE_SHARD -> "海晶碎片";
                case NAUTILUS_SHELL -> "鹦鹉螺壳";
                case TURTLE_SCUTE -> "海龟鳞甲";
                case BREEZE_ROD -> "旋风棒";
                case TRIAL_KEY -> "试炼钥匙";
                case OMINOUS_TRIAL_KEY -> "不祥试炼钥匙";
                case HEAVY_CORE -> "沉重核心";
                case SPYGLASS -> "望远镜";
                case HONEYCOMB -> "蜜脾";
                case SPONGE -> "海绵";
                default -> formatMaterialName(mat, "en");
            };
        }
        String[] parts = mat.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
        }
        return sb.toString();
    }

    private boolean isGroupMember(CameraRecord cam, UUID actorUuid) {
        if (cam == null || actorUuid == null) {
            return false;
        }
        if (McMmoPartyHelper.isMcMmoEnabled()) {
            return McMmoPartyHelper.isMemberOfParty(actorUuid, cam.getPartyName());
        }
        return cam.getOwnerUuid().equals(actorUuid);
    }

    private boolean isGroupAlly(CameraRecord cam, UUID actorUuid) {
        if (cam == null || actorUuid == null || !McMmoPartyHelper.isMcMmoEnabled()) {
            return false;
        }
        return McMmoPartyHelper.isAlliedWithParty(actorUuid, cam.getPartyName());
    }

    private boolean bypassesClaimProtection(CameraRecord cam, UUID actorUuid) {
        return isGroupMember(cam, actorUuid) || isGroupAlly(cam, actorUuid);
    }

    private boolean shouldAlertActor(CameraRecord cam, UUID actorUuid) {
        if (actorUuid == null) {
            return true;
        }
        if (isGroupMember(cam, actorUuid)) {
            return false;
        }
        if (isGroupAlly(cam, actorUuid)) {
            boolean ignoreAllies = plugin.getDataManager().isGroupCameraIgnoreAllies(
                    cam.getPartyName(),
                    plugin.getConfigManager().isSecurityCameraIgnoreMcmmoAllies()
            );
            return !ignoreAllies;
        }
        return true;
    }

    private Set<UUID> resolveGroupRecipients(String partyName, Collection<CameraRecord> fallbackCams) {
        Set<UUID> members = new LinkedHashSet<>(McMmoPartyHelper.getPartyMemberUuids(partyName));
        if (members.isEmpty() && fallbackCams != null) {
            for (CameraRecord cam : fallbackCams) {
                members.add(cam.getOwnerUuid());
            }
        }
        return members;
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

    private String coordKey(String world, int x, int y, int z) {
        return world + ":" + x + "," + y + "," + z;
    }

    private String coordKey(Block block) {
        return coordKey(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    private String chunkKey(String world, int cx, int cz) {
        return world + ":" + cx + "," + cz;
    }

    private String chunkKey(Location loc) {
        return chunkKey(loc.getWorld().getName(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4);
    }

    private boolean isOurRecipe(Recipe recipe) {
        return recipe instanceof ShapedRecipe shaped && shaped.getKey().equals(recipeKey);
    }

    // --- Crafting & Anvil Protection ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        for (ItemStack matrixItem : inv.getMatrix()) {
            if (isCameraItem(matrixItem)) {
                inv.setResult(null);
                return;
            }
        }
        if (isOurRecipe(event.getRecipe())) {
            String lang = plugin.getConfigManager().getDefaultLanguage();
            for (HumanEntity viewer : event.getViewers()) {
                if (viewer instanceof Player player) {
                    lang = plugin.getMessageManager().resolveLanguage(player);
                    break;
                }
            }
            inv.setResult(createCameraItem(lang));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (isCameraItem(event.getInventory().getFirstItem())
                || isCameraItem(event.getInventory().getSecondItem())) {
            event.setResult(null);
        }
    }

    // --- Placement & Chunk Claim Validation ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlockPlaced();

        if (isCameraItem(event.getItemInHand())) {
            handleCameraPlace(event, player, block);
            return;
        }

        if (isExplosiveOrRedstoneDevice(block.getType())) {
            recordDeviceOwner(block, player);
        }
        if (isRedstonePowerSource(block.getType())) {
            recordRedstoneAction(block.getLocation(), player);
        }

        // If a block is placed directly above a camera, immediately hide occluded holograms
        if (camerasByCoord.containsKey(coordKey(block.getWorld().getName(), block.getX(), block.getY() - 1, block.getZ()))) {
            Bukkit.getScheduler().runTask(plugin, this::updateAllHologramVisibility);
        }

        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }

        // Prevent outsiders from placing a chest adjacent to a claimed locked chest (even across chunk borders)
        Material placedType = block.getType();
        if (plugin.getConfigManager().isSecurityCameraLockContainers()
                && (placedType == Material.CHEST || placedType == Material.TRAPPED_CHEST)
                && player.getGameMode() != GameMode.CREATIVE) {
            BlockFace[] horizontals = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
            for (BlockFace face : horizontals) {
                Block neighbor = block.getRelative(face);
                if (neighbor.getType() != placedType) {
                    continue;
                }
                CameraRecord neighborClaim = getCameraForChunk(neighbor);
                if (neighborClaim != null
                        && !bypassesClaimProtection(neighborClaim, player.getUniqueId())
                        && !isOutsiderPlacedInClaim(neighbor, neighborClaim)) {
                    event.setCancelled(true);
                    player.playSound(block.getLocation(), Sound.BLOCK_CHEST_LOCKED, 0.7f, 1.0f);
                    sendThrottledActionBar(player, "camera.chest-merge-blocked", "{group}", neighborClaim.getPartyName());
                    return;
                }
            }
        }

        CameraRecord claim = getCameraForChunk(block);
        if (claim == null) {
            return;
        }

        String placedKey = coordKey(block);
        blockHitTracker.remove(placedKey);
        removeBlockDamageHologram(placedKey);

        if (!bypassesClaimProtection(claim, player.getUniqueId())) {
            markOutsiderPlaced(block, claim);
            plugin.getNewbieProtectionManager().forfeitByTampering(player);
            maybeTriggerIntruderTrap(player, claim, true);
        } else {
            outsiderPlacedBlocks.remove(placedKey);
            if (isLockableDoorOrGateMaterial(placedType) && isDoorSpamCluster(block, claim)) {
                int maxDoors = plugin.getConfigManager().getSecurityCameraMaxConnectedDoors();
                int reducedHits = getRequiredBlockHits(claim, Material.STONE_BRICKS);
                sendThrottledActionBar(player, "camera.door-spam-warning",
                        "{max}", String.valueOf(maxDoors),
                        "{hits}", String.valueOf(reducedHits));
            }
        }

        if (plugin.getConfigManager().isSecurityCameraNotifyPlace()
                && shouldAlertActor(claim, player.getUniqueId())) {
            triggerActionAlert(claim, player, AlertType.PLACE, block.getType().name(), block.getLocation());
        }
    }

    private void markOutsiderPlaced(Block block, CameraRecord claim) {
        long now = System.currentTimeMillis();
        outsiderPlacedBlocks.put(coordKey(block), new OutsiderPlacedBlock(claim.getPartyKey(), now));
        if (block.getBlockData() instanceof org.bukkit.block.data.Bisected) {
            Block above = block.getRelative(BlockFace.UP);
            if (above.getType() == block.getType()) {
                outsiderPlacedBlocks.put(coordKey(above), new OutsiderPlacedBlock(claim.getPartyKey(), now));
            }
        }
    }

    private boolean isOutsiderPlacedInClaim(Block block, CameraRecord claim) {
        if (block == null || claim == null) {
            return false;
        }
        String key = coordKey(block);
        OutsiderPlacedBlock entry = outsiderPlacedBlocks.get(key);
        if (entry == null) {
            return false;
        }
        if (System.currentTimeMillis() - entry.placedAt() > OUTSIDER_PLACED_TTL_MS) {
            outsiderPlacedBlocks.remove(key);
            return false;
        }
        return entry.partyKey().equals(claim.getPartyKey());
    }

    private void handleCameraPlace(BlockPlaceEvent event, Player player, Block block) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            event.setCancelled(true);
            plugin.getMessageManager().send(player, "camera.disabled");
            return;
        }

        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            event.setCancelled(true);
            plugin.getMessageManager().send(player, "camera.need-party");
            return;
        }

        String worldName = block.getWorld().getName();
        int cx = block.getX() >> 4;
        int cz = block.getZ() >> 4;
        String cKey = chunkKey(worldName, cx, cz);

        if (camerasByChunk.containsKey(cKey) || camerasByCoord.containsKey(coordKey(block))) {
            event.setCancelled(true);
            plugin.getMessageManager().send(player, "camera.chunk-already-claimed");
            return;
        }

        var style = plugin.getPartyStyleManager();
        int partyLevel = style.getPartyLevel(partyName);
        int maxPerPlayer = style.getMaxCamerasPerPlayer(partyName);
        List<CameraRecord> playerOwned = getCamerasPlacedBy(player.getUniqueId());
        if (playerOwned.size() >= maxPerPlayer) {
            event.setCancelled(true);
            plugin.getMessageManager().send(player, "camera.limit-reached", "{max}", String.valueOf(maxPerPlayer));
            var nextTier = style.getNextTier(partyLevel);
            if (nextTier != null) {
                plugin.getMessageManager().send(player, "camera.limit-next-tier",
                        "{current_level}", String.valueOf(partyLevel),
                        "{next_level}", String.valueOf(nextTier.level()),
                        "{next_player}", String.valueOf(nextTier.maxPerPlayer()),
                        "{next_group}", String.valueOf(nextTier.maxPerGroup()));
            }
            return;
        }

        int maxPerGroup = style.getMaxCamerasPerGroup(partyName);
        List<CameraRecord> groupOwned = getCamerasForParty(partyName);
        if (groupOwned.size() >= maxPerGroup) {
            event.setCancelled(true);
            plugin.getMessageManager().send(player, "camera.group-limit-reached", "{max}", String.valueOf(maxPerGroup));
            var nextTier = style.getNextTier(partyLevel);
            if (nextTier != null) {
                plugin.getMessageManager().send(player, "camera.limit-next-tier",
                        "{current_level}", String.valueOf(partyLevel),
                        "{next_level}", String.valueOf(nextTier.level()),
                        "{next_player}", String.valueOf(nextTier.maxPerPlayer()),
                        "{next_group}", String.valueOf(nextTier.maxPerGroup()));
            }
            return;
        }

        int minBuffer = plugin.getConfigManager().getSecurityCameraMinGroupChunkBuffer();
        if (minBuffer > 0) {
            for (CameraRecord other : camerasById.values()) {
                if (!other.getWorld().equals(worldName) || other.isSameParty(partyName)) {
                    continue;
                }
                int dist = Math.max(Math.abs(cx - other.getChunkX()), Math.abs(cz - other.getChunkZ()));
                if (dist < minBuffer) {
                    event.setCancelled(true);
                    plugin.getMessageManager().send(player, "camera.too-close-other-group",
                            "{buffer}", String.valueOf(minBuffer));
                    return;
                }
            }
        }

        if (plugin.getConfigManager().isSecurityCameraRequireAdjacentChunk()) {
            boolean hasExistingInWorld = false;
            boolean hasAdjacent = false;
            for (CameraRecord existing : groupOwned) {
                if (!existing.getWorld().equals(worldName)) {
                    continue;
                }
                hasExistingInWorld = true;
                int manhattan = Math.abs(cx - existing.getChunkX()) + Math.abs(cz - existing.getChunkZ());
                if (manhattan == 1) {
                    hasAdjacent = true;
                    break;
                }
            }
            if (hasExistingInWorld && !hasAdjacent) {
                event.setCancelled(true);
                plugin.getMessageManager().send(player, "camera.must-be-adjacent");
                return;
            }
        }

        int nextNum = plugin.getDataManager().getNextSecurityCameraId();
        String id = String.valueOf(nextNum);
        plugin.getDataManager().setNextSecurityCameraId(nextNum + 1);

        long now = System.currentTimeMillis();
        int itemTier = getCameraItemTier(event.getItemInHand());
        String itemName = getCameraItemName(event.getItemInHand());
        CameraRecord record = new CameraRecord(
                id,
                player.getUniqueId(),
                player.getName(),
                partyName,
                worldName,
                block.getX(),
                block.getY(),
                block.getZ(),
                itemTier,
                now,
                true,
                false,
                itemName
        );
        registerInMemory(record);
        saveCameraRecord(record);
        plugin.getDataManager().setGroupLastActivity(partyName, now);
        plugin.getDataManager().setGroupDecayReminderLevel(partyName, 0);
        plugin.getDataManager().save();
        updateCameraHologram(record);
        updateAllHologramVisibility();
        refreshTerritoryHudForChunk(worldName, cx, cz);

        player.playSound(block.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1.35f);
        plugin.getMessageManager().sendActionBar(
                player,
                "camera.placed",
                "{id}", id,
                "{camera}", formatSafeDisplayLabel(record),
                "{group}", partyName,
                "{count}", String.valueOf(playerOwned.size() + 1),
                "{max}", String.valueOf(maxPerPlayer),
                "{group_count}", String.valueOf(groupOwned.size() + 1),
                "{group_max}", String.valueOf(maxPerGroup),
                "{cx}", String.valueOf(cx),
                "{cz}", String.valueOf(cz)
        );

        Set<UUID> groupMembers = resolveGroupRecipients(partyName, List.of(record));
        if (!discordNotifier.isAnyGroupAlertChannelConfigured(partyName, groupMembers)) {
            plugin.getMessageManager().send(player, "camera.not-linked-warning");
        }
    }

    // --- Block Breaking, Multi-Hit Camera, 24/7 Material-Tiered Durability ---

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Player actor = event.getPlayer();

        CameraRecord directCamera = camerasByCoord.get(coordKey(block));
        if (directCamera != null) {
            handleCameraBreak(event, directCamera, block, actor);
            return;
        }

        Material brokenType = block.getType();
        if (isRedstoneTriggerBlock(brokenType) || isRedstonePowerSource(brokenType)) {
            recordRedstoneAction(block.getLocation(), actor);
        }
        placedDeviceOwners.remove(coordKey(block));

        if (camerasByCoord.containsKey(coordKey(block.getWorld().getName(), block.getX(), block.getY() - 1, block.getZ()))) {
            Bukkit.getScheduler().runTask(plugin, this::updateAllHologramVisibility);
        }

        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        CameraRecord claim = getCameraForChunk(block);
        if (claim == null) {
            return;
        }

        if (!bypassesClaimProtection(claim, actor.getUniqueId())) {
            Block damageTarget = getCanonicalProtectedBlock(block);
            String damageKey = coordKey(damageTarget);
            boolean supportsDoor = isSupportingProtectedDoor(damageTarget, claim);
            if (!supportsDoor && isOutsiderPlacedInClaim(damageTarget, claim)) {
                // Blocks placed by outsiders inside someone else's claim do NOT inherit claim durability
                clearProtectedBlockTracking(block);
                return;
            }

            plugin.getNewbieProtectionManager().forfeitByTampering(actor);
            maybeTriggerIntruderTrap(actor, claim, true);
            maybePlayLv4AlarmSiren(claim, block.getLocation());

            if (plugin.getConfigManager().isSecurityCameraNotifyBreak()
                    && shouldAlertActor(claim, actor.getUniqueId())) {
                triggerActionAlert(claim, actor, AlertType.BREAK, brokenType.name(), block.getLocation());
            }

            boolean unlockBeforeBreak = isUnlockBeforeBreakContainer(damageTarget);
            Block chestPartner = unlockBeforeBreak ? findDoubleChestPartner(block) : null;
            int requiredHits = getEffectiveRequiredBlockHits(claim, damageTarget);
            if ((requiredHits > 1 || unlockBeforeBreak) && actor.getGameMode() != GameMode.CREATIVE) {
                long now = System.currentTimeMillis();
                BlockDamageOutcome outcome = applyBlockDamage(
                        damageTarget, requiredHits, 1.0, BlockDamageSource.MANUAL, now, unlockBeforeBreak);
                if (outcome == BlockDamageOutcome.UNLOCKED) {
                    event.setCancelled(true);
                    showContainerUnlockedHologram(damageTarget, actor.getEyeLocation(), true);
                    block.getWorld().playSound(block.getLocation(), Sound.BLOCK_IRON_DOOR_OPEN, 0.85f, 1.15f);
                    block.getWorld().playSound(block.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.7f, 1.1f);
                    block.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
                            block.getLocation().add(0.5, 0.85, 0.5), 6, 0.25, 0.15, 0.25, 0.02);
                    plugin.getMessageManager().sendActionBar(actor, "camera.container-unlocked");
                    if (plugin.getConfigManager().isSecurityCameraNotifyContainer()
                            && shouldAlertActor(claim, actor.getUniqueId())) {
                        triggerActionAlert(claim, actor, AlertType.CONTAINER,
                                brokenType.name() + " [LOCK BROKEN]", block.getLocation());
                    }
                    return;
                }
                if (outcome == BlockDamageOutcome.COOLDOWN) {
                    event.setCancelled(true);
                    BlockHitState state = blockHitTracker.get(damageKey);
                    long remSec = 1L;
                    if (state != null && state.unlockedAt() > 0L) {
                        long remMs = Math.max(0L, CONTAINER_UNLOCK_BREAK_COOLDOWN_MS - (now - state.unlockedAt()));
                        remSec = Math.max(1L, (remMs + 999L) / 1000L);
                    }
                    showContainerUnlockedHologram(damageTarget, actor.getEyeLocation(), true);
                    sendThrottledActionBar(actor, "camera.container-unlock-cooldown",
                            "{sec}", String.valueOf(remSec));
                    return;
                }
                if (outcome != BlockDamageOutcome.BROKEN) {
                    event.setCancelled(true);
                    BlockHitState state = blockHitTracker.get(damageKey);
                    double hitsDone = state != null ? state.hits() : 1.0;
                    showBlockDamageHologram(damageTarget, hitsDone, requiredHits, actor.getEyeLocation(), true);
                    Sound hitSound = (isLockableDoorOrGateMaterial(brokenType) || supportsDoor)
                            ? Sound.BLOCK_ANVIL_LAND
                            : (isLockableContainerMaterial(brokenType) ? Sound.ITEM_SHIELD_BLOCK : Sound.BLOCK_DEEPSLATE_HIT);
                    float hitVol = hitSound == Sound.BLOCK_ANVIL_LAND ? 0.35f : 0.8f;
                    float hitPitch = hitSound == Sound.BLOCK_ANVIL_LAND ? 1.55f : 0.85f;
                    block.getWorld().playSound(block.getLocation(), hitSound, hitVol, hitPitch);
                    plugin.getMessageManager().sendActionBar(actor, "camera.block-reinforced",
                            "{hits}", formatHp(hitsDone),
                            "{max}", String.valueOf(requiredHits));
                    return;
                }
                if (chestPartner != null) {
                    preserveUnlockedPartnerOnChestBreak(block, chestPartner, requiredHits, now);
                    return;
                }
            }
            clearProtectedBlockTracking(block);
            return;
        }

        // Member/ally breaking normal block: clear any leftover raid damage state & hologram
        clearProtectedBlockTracking(block);

        // Ally breaking normal block: no protection restriction, but alert if group chose not to ignore allies
        if (plugin.getConfigManager().isSecurityCameraNotifyBreak()
                && shouldAlertActor(claim, actor.getUniqueId())) {
            triggerActionAlert(claim, actor, AlertType.BREAK, brokenType.name(), block.getLocation());
        }
    }

    private void handleCameraBreak(BlockBreakEvent event, CameraRecord cam, Block block, Player actor) {
        boolean isMember = isGroupMember(cam, actor.getUniqueId());
        boolean isAlly = isGroupAlly(cam, actor.getUniqueId());

        // Require Diamond or Netherite pickaxe (except Creative)
        if (actor.getGameMode() != GameMode.CREATIVE
                && !isDiamondOrBetterPickaxe(actor.getInventory().getItemInMainHand())) {
            event.setCancelled(true);
            sendThrottledActionBar(actor, "camera.need-diamond-pickaxe");
            return;
        }

        // Non-members must break through multi-hit camera durability; alert group on 1st hit!
        if (!isMember && actor.getGameMode() != GameMode.CREATIVE) {
            if (!isAlly) {
                plugin.getNewbieProtectionManager().forfeitByTampering(actor);
                maybeTriggerIntruderTrap(actor, cam, true);
                maybePlayLv4AlarmSiren(cam, block.getLocation());
            }
            int maxHits = plugin.getConfigManager().getSecurityCameraTierHp(cam.getTier());
            if (maxHits > 1) {
                long now = System.currentTimeMillis();
                int prevDamage = getEffectiveCameraDamageHits(cam.getId(), now);
                int hitsDone = prevDamage + 1;
                if (hitsDone < maxHits) {
                    event.setCancelled(true);
                    cameraDamageTracker.put(cam.getId(), new HitTracker(hitsDone, now));
                    updateCameraHologram(cam);
                    int remaining = maxHits - hitsDone;
                    block.getWorld().playSound(block.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.55f, 1.4f);
                    plugin.getMessageManager().sendActionBar(actor, "camera.damaged-attacker",
                            "{hp}", String.valueOf(remaining),
                            "{max}", String.valueOf(maxHits));
                    if (prevDamage == 0 || canTriggerCooldown(cam.getPartyKey(), actor.getUniqueId(),
                            AlertType.CAMERA_DAMAGED, plugin.getConfigManager().getSecurityCameraActionCooldownMs())) {
                        dispatchGroupAlert(cam, actor.getName(), AlertType.CAMERA_DAMAGED,
                                remaining + "/" + maxHits + " HP left", block.getLocation(), null);
                    }
                    return;
                }
            }
        }

        // Camera actually breaks!
        unregisterCamera(cam);
        plugin.getDataManager().save();

        if (event.isDropItems() && actor.getGameMode() != GameMode.CREATIVE) {
            event.setDropItems(false);
            String lang = plugin.getMessageManager().resolveLanguage(actor);
            // Group members keep upgraded tier & custom name when relocating; raiders only recover base Lv.1 camera
            int dropTier = isMember ? cam.getTier() : 1;
            String dropName = isMember ? cam.getCustomName() : null;
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                    createCameraItem(lang, dropTier, dropName));
        }

        if (isMember) {
            plugin.getMessageManager().sendActionBar(actor, "camera.picked-up",
                    "{id}", cam.getId(),
                    "{camera}", formatSafeDisplayLabel(cam));
            dispatchGroupAlert(cam, actor.getName(), AlertType.CAMERA_REMOVED,
                    cam.getDisplayLabel(), block.getLocation(), null);
        } else {
            dispatchGroupAlert(cam, actor.getName(), AlertType.CAMERA_BROKEN,
                    cam.getDisplayLabel(), block.getLocation(), null);
        }
    }

    /**
     * Computes remaining damage on a block after gradual regeneration (lazy calculation, zero tick overhead).
     */
    private double getEffectiveBlockDamageHits(BlockHitState state, long now) {
        if (state == null || state.hits() <= 1e-6) {
            return 0.0;
        }
        long elapsed = Math.max(0L, now - state.lastHitAt());
        long delayMs = plugin.getConfigManager().getSecurityCameraRegenDelayMs();
        if (elapsed <= delayMs) {
            return state.hits();
        }
        double ratePerMin = plugin.getConfigManager().getSecurityCameraRegenHitsPerMinute();
        if (ratePerMin <= 0.0) {
            return elapsed <= BLOCK_HIT_TTL_MS ? state.hits() : 0.0;
        }
        double healed = ((elapsed - delayMs) / 60_000.0) * ratePerMin;
        // Snap regen to clean 0.5-hit steps so HP displays crisply without fractional noise
        double healedSteps = Math.floor(healed * 2.0) / 2.0;
        return Math.max(0.0, state.hits() - healedSteps);
    }

    private int computeEffectiveCameraDamageHits(HitTracker state, long now) {
        if (state == null || state.hits() <= 0) {
            return 0;
        }
        long elapsed = Math.max(0L, now - state.lastHitAt());
        long delayMs = plugin.getConfigManager().getSecurityCameraCameraRegenDelayMs();
        if (elapsed <= delayMs) {
            return state.hits();
        }
        double ratePerMin = plugin.getConfigManager().getSecurityCameraCameraRegenHpPerMinute();
        if (ratePerMin <= 0.0) {
            return elapsed <= CAMERA_DAMAGE_TTL_MS ? state.hits() : 0;
        }
        int healed = (int) Math.floor(((elapsed - delayMs) / 60_000.0) * ratePerMin);
        return Math.max(0, state.hits() - healed);
    }

    private int getEffectiveCameraDamageHits(String camId, long now) {
        if (camId == null) {
            return 0;
        }
        HitTracker state = cameraDamageTracker.get(camId);
        if (state == null) {
            return 0;
        }
        int effective = computeEffectiveCameraDamageHits(state, now);
        if (effective <= 0) {
            cameraDamageTracker.remove(camId);
        }
        return effective;
    }

    /**
     * Applies durability damage to a claimed block with source-specific per-block cooldowns
     * (e.g. 2.5s explosion cooldown, 5s fire burn cooldown) and gradual regeneration.
     */
    private BlockDamageOutcome applyBlockDamage(Block block, int requiredHits, double damage,
                                                BlockDamageSource source, long now, boolean unlockBeforeBreak) {
        String key = coordKey(block);
        BlockHitState prev = blockHitTracker.get(key);
        double effectivePrevHits = getEffectiveBlockDamageHits(prev, now);
        boolean active = prev != null && effectivePrevHits > 1e-6;

        if (active) {
            if (source == BlockDamageSource.EXPLOSION) {
                long cd = plugin.getConfigManager().getSecurityCameraExplosionBlockCooldownMs();
                if (cd > 0L && prev.lastExplosionAt() > 0L && (now - prev.lastExplosionAt()) < cd) {
                    return BlockDamageOutcome.COOLDOWN;
                }
            } else if (source == BlockDamageSource.FIRE) {
                long cd = plugin.getConfigManager().getSecurityCameraFireBurnCooldownMs();
                if (cd > 0L && prev.lastFireAt() > 0L && (now - prev.lastFireAt()) < cd) {
                    return BlockDamageOutcome.COOLDOWN;
                }
            }
        }

        double baseHits = active ? effectivePrevHits : 0.0;
        long lastExp = (source == BlockDamageSource.EXPLOSION) ? now : (active ? prev.lastExplosionAt() : 0L);
        long lastFire = (source == BlockDamageSource.FIRE) ? now : (active ? prev.lastFireAt() : 0L);

        if (unlockBeforeBreak) {
            // Already unlocked -> 1 more hit breaks the container after 5s post-unlock safety cooldown
            if (baseHits + 1e-6 >= requiredHits) {
                if (prev != null && prev.unlockedAt() > 0L
                        && (now - prev.unlockedAt()) < CONTAINER_UNLOCK_BREAK_COOLDOWN_MS) {
                    return BlockDamageOutcome.COOLDOWN;
                }
                blockHitTracker.remove(key);
                removeBlockDamageHologram(key);
                return BlockDamageOutcome.BROKEN;
            }
            double newHits = baseHits + damage;
            // Reaching durability cap unlocks the container instead of breaking it
            if (newHits + 1e-6 >= requiredHits) {
                blockHitTracker.put(key, new BlockHitState(requiredHits, now, lastExp, lastFire, now));
                return BlockDamageOutcome.UNLOCKED;
            }
            blockHitTracker.put(key, new BlockHitState(newHits, now, lastExp, lastFire, 0L));
            return BlockDamageOutcome.DAMAGED;
        }

        double newHits = baseHits + damage;
        if (newHits + 1e-6 >= requiredHits) {
            blockHitTracker.remove(key);
            removeBlockDamageHologram(key);
            return BlockDamageOutcome.BROKEN;
        }

        blockHitTracker.put(key, new BlockHitState(newHits, now, lastExp, lastFire, 0L));
        return BlockDamageOutcome.DAMAGED;
    }

    // --- Explosions & Indirect Cannon / Redstone Attribution ---

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTntPrime(TNTPrimeEvent event) {
        ExplosionTrigger resolved = extractShooterTrigger(event.getPrimingEntity());
        if (resolved == null) {
            resolved = resolveIndirectTrigger(event.getBlock(), event.getPrimingBlock());
        }
        if (resolved != null) {
            blockExplosionTriggers.put(coordKey(event.getBlock()), resolved);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockDispense(BlockDispenseEvent event) {
        Material mat = event.getItem().getType();
        if (mat != Material.TNT && mat != Material.TNT_MINECART && mat != Material.FIRE_CHARGE) {
            return;
        }
        Block dispenser = event.getBlock();
        ExplosionTrigger trigger = resolveIndirectTrigger(dispenser, null);
        if (trigger == null) {
            return;
        }
        blockExplosionTriggers.put(coordKey(dispenser), trigger);
        if (dispenser.getBlockData() instanceof Directional dir) {
            Block target = dispenser.getRelative(dir.getFacing());
            blockExplosionTriggers.put(coordKey(target), trigger);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPistonExtend(BlockPistonExtendEvent event) {
        Block piston = event.getBlock();
        BlockFace dir = event.getDirection();

        if (isPistonBlockedByClaim(piston, event.getBlocks())) {
            event.setCancelled(true);
            return;
        }

        DeviceOwner owner = findDeviceOwnerNear(piston, 2);
        if (owner == null) {
            return;
        }
        long now = System.currentTimeMillis();
        recentRedstoneActions.put(
                coordKey(piston),
                new RecentRedstoneAction(owner.playerUuid(), owner.playerName(),
                        piston.getWorld().getName(), piston.getX(), piston.getY(), piston.getZ(), now)
        );
        for (Block moved : event.getBlocks()) {
            Block dest = moved.getRelative(dir);
            placedDeviceOwners.put(coordKey(dest), owner);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPistonRetract(BlockPistonRetractEvent event) {
        if (isPistonBlockedByClaim(event.getBlock(), event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    private boolean isPistonBlockedByClaim(Block piston, List<Block> movedBlocks) {
        if (movedBlocks == null || movedBlocks.isEmpty()) {
            return false;
        }
        CameraRecord pistonClaim = getCameraForChunk(piston);
        DeviceOwner pistonOwner = placedDeviceOwners.get(coordKey(piston));
        if (pistonOwner == null) {
            pistonOwner = findDeviceOwnerNear(piston, 2);
        }
        for (Block moved : movedBlocks) {
            if (camerasByCoord.containsKey(coordKey(moved))) {
                return true;
            }
            if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
                continue;
            }
            CameraRecord targetClaim = getCameraForChunk(moved);
            if (targetClaim == null) {
                continue;
            }
            Block canonical = getCanonicalProtectedBlock(moved);
            boolean supportsDoor = isSupportingProtectedDoor(canonical, targetClaim);
            boolean protectedPiece = supportsDoor
                    || (!isOutsiderPlacedInClaim(canonical, targetClaim)
                        && (isLockableContainer(canonical) || isLockableDoorOrGateMaterial(canonical.getType())));
            if (!protectedPiece) {
                continue;
            }
            boolean trustedPiston = pistonClaim != null
                    && pistonClaim.isSameParty(targetClaim.getPartyName())
                    && !isOutsiderPlacedInClaim(piston, pistonClaim)
                    && (pistonOwner == null || bypassesClaimProtection(targetClaim, pistonOwner.playerUuid()));
            if (!trustedPiston) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntitySpawn(EntitySpawnEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof TNTPrimed) && !(entity instanceof ExplosiveMinecart)) {
            return;
        }
        ExplosionTrigger resolved = extractShooterTrigger(entity);
        if (resolved == null) {
            resolved = findNearbyBlockTrigger(event.getLocation());
        }
        if (resolved == null && entity.getLocation().getWorld() != null) {
            resolved = resolveIndirectTrigger(entity.getLocation().getBlock(), null);
        }
        if (resolved != null) {
            entityExplosionTriggers.put(
                    entity.getUniqueId(),
                    new ExplosionTrigger(resolved.playerUuid(), resolved.playerName(),
                            System.currentTimeMillis(), resolved.guessed())
            );
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosionEntityInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Creeper creeper) {
            ItemStack item = event.getPlayer().getInventory().getItem(event.getHand());
            if (item.getType() == Material.FLINT_AND_STEEL || item.getType() == Material.FIRE_CHARGE) {
                Player p = event.getPlayer();
                entityExplosionTriggers.put(
                        creeper.getUniqueId(),
                        new ExplosionTrigger(p.getUniqueId(), p.getName(), System.currentTimeMillis(), false)
                );
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosionEntityDamage(EntityDamageByEntityEvent event) {
        var victim = event.getEntity();
        if (!(victim instanceof EnderCrystal) && !(victim instanceof ExplosiveMinecart)) {
            return;
        }
        Player attacker = null;
        if (event.getDamager() instanceof Player p) {
            attacker = p;
        } else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            attacker = p;
        }
        if (attacker != null) {
            entityExplosionTriggers.put(
                    victim.getUniqueId(),
                    new ExplosionTrigger(attacker.getUniqueId(), attacker.getName(), System.currentTimeMillis(), false)
            );
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        Player sourcePlayer = null;
        ExplosionTrigger tracked = null;
        var entity = event.getEntity();
        ExplosionTrigger direct = extractShooterTrigger(entity);

        // Wind Charges trigger doors/gates/buttons/switches without breaking blocks — block outsider triggers
        // and never let wind charges deal explosion durability damage to claimed blocks.
        if (entity instanceof AbstractWindCharge || event.getExplosionResult() == ExplosionResult.TRIGGER_BLOCK) {
            if (!camerasById.isEmpty() && plugin.getConfigManager().isSecurityCameraEnabled()) {
                UUID shooterUuid = direct != null ? direct.playerUuid() : null;
                Iterator<Block> it = event.blockList().iterator();
                while (it.hasNext()) {
                    Block b = it.next();
                    if (camerasByCoord.containsKey(coordKey(b))) {
                        it.remove();
                        continue;
                    }
                    CameraRecord claim = getCameraForChunk(b);
                    if (claim == null) {
                        continue;
                    }
                    if (shooterUuid != null && bypassesClaimProtection(claim, shooterUuid)) {
                        continue;
                    }
                    Block canon = getCanonicalProtectedBlock(b);
                    if (isOutsiderPlacedInClaim(canon, claim)) {
                        continue;
                    }
                    Material t = b.getType();
                    if ((plugin.getConfigManager().isSecurityCameraLockDoors() && isLockableDoorOrGateMaterial(t))
                            || (plugin.getConfigManager().isSecurityCameraLockSwitches() && isLockableSwitchMaterial(t))
                            || (plugin.getConfigManager().isSecurityCameraLockContainers() && isLockableContainerMaterial(t))) {
                        it.remove();
                    }
                }
            }
            return;
        }

        if (direct != null) {
            tracked = direct;
            sourcePlayer = Bukkit.getPlayer(direct.playerUuid());
        } else {
            ExplosionTrigger entityTrig = entityExplosionTriggers.get(entity.getUniqueId());
            if (entityTrig != null && !entityTrig.isExpiredForEntity()) {
                tracked = entityTrig;
                sourcePlayer = Bukkit.getPlayer(entityTrig.playerUuid());
            } else if (entity instanceof Creeper creeper && creeper.getTarget() instanceof Player p) {
                sourcePlayer = p;
                tracked = new ExplosionTrigger(p.getUniqueId(), p.getName(), System.currentTimeMillis(), true);
            } else {
                ExplosionTrigger blockTrig = findNearbyBlockTrigger(event.getLocation());
                if (blockTrig != null) {
                    tracked = blockTrig;
                    sourcePlayer = Bukkit.getPlayer(blockTrig.playerUuid());
                } else {
                    ExplosionTrigger fallbackTrig = resolveIndirectTrigger(event.getLocation().getBlock(), null);
                    if (fallbackTrig != null) {
                        tracked = fallbackTrig;
                        sourcePlayer = Bukkit.getPlayer(fallbackTrig.playerUuid());
                    }
                }
            }
        }
        String label = entity.getType().name();
        handleExplosion(event.getLocation(), event.blockList(), sourcePlayer, tracked, label);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (camerasByChunk.isEmpty()
                || !plugin.getConfigManager().isSecurityCameraEnabled()
                || !plugin.getConfigManager().isSecurityCameraLockContainers()) {
            return;
        }
        Block block = event.getBlock();
        if (block.getType() != Material.DECORATED_POT || !event.getTo().isAir()) {
            return;
        }
        CameraRecord claim = getCameraForChunk(block);
        if (claim == null || isOutsiderPlacedInClaim(block, claim)) {
            return;
        }
        ExplosionTrigger shooter = extractShooterTrigger(event.getEntity());
        if (shooter != null && bypassesClaimProtection(claim, shooter.playerUuid())) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        String label = event.getExplodedBlockState() != null
                ? event.getExplodedBlockState().getType().name()
                : "BLOCK_EXPLOSION";
        ExplosionTrigger tracked = findNearbyBlockTrigger(event.getBlock().getLocation());
        Player sourcePlayer = tracked != null ? Bukkit.getPlayer(tracked.playerUuid()) : null;
        handleExplosion(event.getBlock().getLocation(), event.blockList(), sourcePlayer, tracked, label);
    }

    private void handleExplosion(Location center, List<Block> blocks, Player sourcePlayer,
                                 ExplosionTrigger tracked, String sourceLabel) {
        if (camerasById.isEmpty()) {
            return;
        }
        boolean guessed = tracked != null && tracked.guessed();
        String baseActorName = sourcePlayer != null
                ? sourcePlayer.getName()
                : (tracked != null ? tracked.playerName() : null);
        String actorDisplay = baseActorName != null
                ? (guessed ? baseActorName + " (guessed)" : baseActorName)
                : sourceLabel;
        UUID actorUuid = sourcePlayer != null
                ? sourcePlayer.getUniqueId()
                : (tracked != null ? tracked.playerUuid() : null);

        Map<String, CameraRecord> hitClaimByParty = new LinkedHashMap<>();
        Map<String, Integer> hitCountByParty = new HashMap<>();
        Map<String, Location> hitLocByParty = new HashMap<>();
        boolean untrustedTamper = false;

        double maxRadius = plugin.getConfigManager().getSecurityCameraExplosionMaxRadius();
        double maxRadiusSq = maxRadius * maxRadius;
        int maxBlocks = plugin.getConfigManager().getSecurityCameraExplosionMaxBlocks();
        double explosionDamage = plugin.getConfigManager().getSecurityCameraExplosionHitDamage();
        long now = System.currentTimeMillis();

        record ClaimExplosionTarget(Block block, CameraRecord claim, double distSq) {
        }
        Map<String, ClaimExplosionTarget> untrustedClaimByCanonKey = new LinkedHashMap<>();

        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block b = it.next();
            String bKey = coordKey(b);
            // Never let explosions destroy a camera block (requires diamond pickaxe)
            if (camerasByCoord.containsKey(bKey)) {
                it.remove();
                continue;
            }
            CameraRecord claim = getCameraForChunk(b);
            if (claim == null) {
                continue;
            }
            boolean bypass = actorUuid != null && bypassesClaimProtection(claim, actorUuid);
            if (bypass) {
                clearProtectedBlockTracking(b);
                if (shouldAlertActor(claim, actorUuid)) {
                    String pKey = claim.getPartyKey();
                    hitClaimByParty.putIfAbsent(pKey, claim);
                    hitCountByParty.merge(pKey, 1, Integer::sum);
                    hitLocByParty.putIfAbsent(pKey, b.getLocation());
                }
                continue;
            }
            Block canon = getCanonicalProtectedBlock(b);
            boolean supportsDoor = isSupportingProtectedDoor(canon, claim);
            if (!supportsDoor && isOutsiderPlacedInClaim(canon, claim)) {
                clearProtectedBlockTracking(b);
                continue;
            }

            // Untrusted explosion inside a claim: protect by default, then apply focused breach cap,
            // per-block blast cooldown, and half-hit damage to the closest blocks within radius.
            it.remove();
            untrustedTamper = true;

            double dx = (b.getX() + 0.5) - center.getX();
            double dy = (b.getY() + 0.5) - center.getY();
            double dz = (b.getZ() + 0.5) - center.getZ();
            double distSq = dx * dx + dy * dy + dz * dz;
            if (maxRadius <= 0.0 || distSq <= maxRadiusSq) {
                String canonKey = coordKey(canon);
                ClaimExplosionTarget existing = untrustedClaimByCanonKey.get(canonKey);
                if (existing == null || distSq < existing.distSq()) {
                    untrustedClaimByCanonKey.put(canonKey, new ClaimExplosionTarget(canon, claim, distSq));
                }
            }
        }

        List<ClaimExplosionTarget> untrustedClaimBlocks = new ArrayList<>(untrustedClaimByCanonKey.values());
        List<DamagedBlockCandidate> damagedSurvivors = null;
        if (!untrustedClaimBlocks.isEmpty() && maxBlocks > 0) {
            untrustedClaimBlocks.sort(Comparator.comparingDouble(ClaimExplosionTarget::distSq));
            int limit = Math.min(maxBlocks, untrustedClaimBlocks.size());
            for (int i = 0; i < limit; i++) {
                ClaimExplosionTarget target = untrustedClaimBlocks.get(i);
                Block b = target.block();
                CameraRecord claim = target.claim();
                boolean unlockBeforeBreak = isUnlockBeforeBreakContainer(b);
                Block chestPartner = unlockBeforeBreak ? findDoubleChestPartner(b) : null;
                int requiredHits = getEffectiveRequiredBlockHits(claim, b);
                BlockDamageOutcome outcome = applyBlockDamage(
                        b, requiredHits, explosionDamage, BlockDamageSource.EXPLOSION, now, unlockBeforeBreak);
                maybePlayLv4AlarmSiren(claim, b.getLocation());

                if (outcome == BlockDamageOutcome.BROKEN) {
                    if (chestPartner != null) {
                        preserveUnlockedPartnerOnChestBreak(b, chestPartner, requiredHits, now);
                    } else {
                        clearProtectedBlockTracking(b);
                    }
                    blocks.add(b);
                } else {
                    if (outcome == BlockDamageOutcome.UNLOCKED) {
                        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_IRON_DOOR_OPEN, 0.85f, 1.15f);
                        b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
                                b.getLocation().add(0.5, 0.85, 0.5), 6, 0.25, 0.15, 0.25, 0.02);
                    }
                    if (damagedSurvivors == null) {
                        damagedSurvivors = new ArrayList<>();
                    }
                    damagedSurvivors.add(new DamagedBlockCandidate(b, requiredHits, target.distSq()));
                }

                if (outcome != BlockDamageOutcome.COOLDOWN && shouldAlertActor(claim, actorUuid)) {
                    String pKey = claim.getPartyKey();
                    hitClaimByParty.putIfAbsent(pKey, claim);
                    hitCountByParty.merge(pKey, 1, Integer::sum);
                    hitLocByParty.putIfAbsent(pKey, b.getLocation());
                }
            }
        }

        if (damagedSurvivors != null && !damagedSurvivors.isEmpty()) {
            List<DamagedBlockCandidate> survivorsSnapshot = damagedSurvivors;
            Location blastCenter = center.clone();
            // Run 1 tick later so blocks destroyed by this blast are already air when picking exposed faces
            Bukkit.getScheduler().runTask(plugin, () -> showExplosionDamageHolograms(survivorsSnapshot, blastCenter));
        }

        // Also check explosion center even if 0 blocks were broken (e.g. water/obsidian blast inside claim)
        CameraRecord centerClaim = getCameraForChunk(center);
        if (centerClaim != null && shouldAlertActor(centerClaim, actorUuid)
                && !hitClaimByParty.containsKey(centerClaim.getPartyKey())) {
            hitClaimByParty.put(centerClaim.getPartyKey(), centerClaim);
            hitCountByParty.put(centerClaim.getPartyKey(), 0);
            hitLocByParty.put(centerClaim.getPartyKey(), center);
        }

        if (untrustedTamper && !guessed && actorUuid != null) {
            Player actorPlayer = Bukkit.getPlayer(actorUuid);
            if (actorPlayer != null) {
                plugin.getNewbieProtectionManager().forfeitByTampering(actorPlayer);
            }
        }

        if (!plugin.getConfigManager().isSecurityCameraEnabled()
                || !plugin.getConfigManager().isSecurityCameraNotifyBreak()) {
            return;
        }

        long cooldownMs = plugin.getConfigManager().getSecurityCameraActionCooldownMs();
        UUID actorKey = actorUuid != null ? actorUuid : new UUID(0L, 0L);
        for (Map.Entry<String, CameraRecord> entry : hitClaimByParty.entrySet()) {
            CameraRecord cam = entry.getValue();
            if (canTriggerCooldown(cam.getPartyKey(), actorKey, AlertType.EXPLOSION, cooldownMs)) {
                int count = hitCountByParty.getOrDefault(entry.getKey(), 0);
                String detail = sourceLabel + " (" + count + " blocks)";
                dispatchGroupAlert(cam, actorDisplay, AlertType.EXPLOSION, detail,
                        hitLocByParty.getOrDefault(entry.getKey(), center), null);
            }
        }
    }

    // --- Buckets, Containers, Inspection, Movement & Session ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        Player actor = event.getPlayer();
        Block block = event.getBlock();
        CameraRecord claim = getCameraForChunk(block);
        if (claim == null) {
            return;
        }

        Material bucket = event.getBucket();
        if (!bypassesClaimProtection(claim, actor.getUniqueId())) {
            plugin.getNewbieProtectionManager().forfeitByTampering(actor);

            if (bucket == Material.LAVA_BUCKET
                    && plugin.getConfigManager().isSecurityCameraBlockOutsiderLava()) {
                event.setCancelled(true);
                sendThrottledActionBar(actor, "camera.lava-blocked");
            } else if (isWaterBucket(bucket)
                    && plugin.getConfigManager().isSecurityCameraBlockOutsiderLavacast()) {
                String cKey = chunkKey(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4);
                recentOutsiderWaterChunks.put(cKey, System.currentTimeMillis() + OUTSIDER_WATER_CHUNK_TTL_MS);
            }
        }

        if (plugin.getConfigManager().isSecurityCameraNotifyPlace()
                && shouldAlertActor(claim, actor.getUniqueId())) {
            triggerActionAlert(claim, actor, AlertType.PLACE, bucket.name(), block.getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLiquidDispense(BlockDispenseEvent event) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        Material mat = event.getItem().getType();
        boolean isLava = mat == Material.LAVA_BUCKET;
        boolean isWater = isWaterBucket(mat);
        if (!isLava && !isWater) {
            return;
        }

        Block dispenser = event.getBlock();
        if (!(dispenser.getBlockData() instanceof Directional dir)) {
            return;
        }
        Block target = dispenser.getRelative(dir.getFacing());
        CameraRecord targetClaim = getCameraForChunk(target);
        if (targetClaim == null) {
            return;
        }

        CameraRecord dispenserClaim = getCameraForChunk(dispenser);
        boolean crossingBorder = dispenserClaim == null
                || !dispenserClaim.isSameParty(targetClaim.getPartyName());

        // Block dispensers outside a claim from pouring lava or water across the chunk border into the claim
        if (crossingBorder && plugin.getConfigManager().isSecurityCameraBlockCrossBorderFlow()) {
            event.setCancelled(true);
            return;
        }

        // Block outsider-placed dispensers inside a claim from dumping lava
        if (isLava && plugin.getConfigManager().isSecurityCameraBlockOutsiderLava()) {
            if (isOutsiderPlacedInClaim(dispenser, targetClaim)) {
                event.setCancelled(true);
                return;
            }
            DeviceOwner owner = placedDeviceOwners.get(coordKey(dispenser));
            if (owner != null && !bypassesClaimProtection(targetClaim, owner.playerUuid())) {
                event.setCancelled(true);
            }
        } else if (isWater && plugin.getConfigManager().isSecurityCameraBlockOutsiderLavacast()) {
            boolean outsiderDispenser = isOutsiderPlacedInClaim(dispenser, targetClaim);
            if (!outsiderDispenser) {
                DeviceOwner owner = placedDeviceOwners.get(coordKey(dispenser));
                outsiderDispenser = owner != null && !bypassesClaimProtection(targetClaim, owner.playerUuid());
            }
            if (outsiderDispenser) {
                String cKey = chunkKey(target.getWorld().getName(), target.getX() >> 4, target.getZ() >> 4);
                recentOutsiderWaterChunks.put(cKey, System.currentTimeMillis() + OUTSIDER_WATER_CHUNK_TTL_MS);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockFromTo(BlockFromToEvent event) {
        if (camerasByChunk.isEmpty()
                || !plugin.getConfigManager().isSecurityCameraEnabled()
                || !plugin.getConfigManager().isSecurityCameraBlockCrossBorderFlow()) {
            return;
        }
        Block from = event.getBlock();
        if (!from.isLiquid()) {
            return;
        }
        Block to = event.getToBlock();
        int fromCx = from.getX() >> 4;
        int fromCz = from.getZ() >> 4;
        int toCx = to.getX() >> 4;
        int toCz = to.getZ() >> 4;
        // Fast path: 99% of liquid flow stays inside the same chunk
        if (fromCx == toCx && fromCz == toCz) {
            return;
        }

        String worldName = to.getWorld().getName();
        CameraRecord toClaim = camerasByChunk.get(chunkKey(worldName, toCx, toCz));
        if (toClaim == null) {
            return;
        }
        CameraRecord fromClaim = camerasByChunk.get(chunkKey(worldName, fromCx, fromCz));
        if (fromClaim == null || !fromClaim.isSameParty(toClaim.getPartyName())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockForm(BlockFormEvent event) {
        if (recentOutsiderWaterChunks.isEmpty()
                || !plugin.getConfigManager().isSecurityCameraEnabled()
                || !plugin.getConfigManager().isSecurityCameraBlockOutsiderLavacast()) {
            return;
        }
        Material formed = event.getNewState().getType();
        if (formed != Material.COBBLESTONE
                && formed != Material.STONE
                && formed != Material.OBSIDIAN
                && formed != Material.BASALT) {
            return;
        }
        Block block = event.getBlock();
        CameraRecord claim = getCameraForChunk(block);
        if (claim == null) {
            return;
        }
        if (hasRecentOutsiderWater(block, claim)) {
            event.setCancelled(true);
        }
    }

    private boolean hasRecentOutsiderWater(Block block, CameraRecord claim) {
        String worldName = block.getWorld().getName();
        int cx = block.getX() >> 4;
        int cz = block.getZ() >> 4;
        long now = System.currentTimeMillis();

        int[][] offsets = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] off : offsets) {
            String key = chunkKey(worldName, cx + off[0], cz + off[1]);
            Long exp = recentOutsiderWaterChunks.get(key);
            if (exp == null) {
                continue;
            }
            if (now >= exp) {
                recentOutsiderWaterChunks.remove(key);
                continue;
            }
            CameraRecord neighborClaim = camerasByChunk.get(key);
            if (neighborClaim != null && neighborClaim.isSameParty(claim.getPartyName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWaterBucket(Material mat) {
        return mat == Material.WATER_BUCKET
                || mat == Material.COD_BUCKET
                || mat == Material.SALMON_BUCKET
                || mat == Material.PUFFERFISH_BUCKET
                || mat == Material.TROPICAL_FISH_BUCKET
                || mat == Material.AXOLOTL_BUCKET
                || mat == Material.TADPOLE_BUCKET;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        Player actor = event.getPlayer();
        if (block == null) {
            return;
        }
        Material clickedType = block.getType();
        if (event.getAction() == Action.PHYSICAL) {
            if (plugin.getConfigManager().isSecurityCameraEnabled()
                    && plugin.getConfigManager().isSecurityCameraLockSwitches()
                    && isLockableSwitchMaterial(clickedType)
                    && actor.getGameMode() != GameMode.CREATIVE) {
                CameraRecord claim = getCameraForChunk(block);
                if (claim != null
                        && !bypassesClaimProtection(claim, actor.getUniqueId())
                        && !isOutsiderPlacedInClaim(block, claim)) {
                    event.setCancelled(true);
                    sendThrottledActionBar(actor, "camera.switch-locked", "{group}", claim.getPartyName());
                    return;
                }
            }
            if (isRedstoneTriggerBlock(clickedType)) {
                recordRedstoneAction(block.getLocation(), actor);
            }
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        boolean mainHand = event.getHand() == EquipmentSlot.HAND;
        if (mainHand) {
            if (isRedstoneTriggerBlock(clickedType) || clickedType == Material.DISPENSER || clickedType == Material.DROPPER) {
                recordRedstoneAction(block.getLocation(), actor);
            }
            if (clickedType == Material.RESPAWN_ANCHOR || clickedType.name().endsWith("_BED")) {
                blockExplosionTriggers.put(
                        coordKey(block),
                        new ExplosionTrigger(actor.getUniqueId(), actor.getName(), System.currentTimeMillis(), false)
                );
            }
            CameraRecord directCam = camerasByCoord.get(coordKey(block));
            if (directCam != null) {
                if (isGroupMember(directCam, actor.getUniqueId()) && actor.isSneaking()) {
                    event.setCancelled(true);
                    openCameraGui(actor, directCam);
                    return;
                }
                // Refresh floating nametag hologram on right-click (no chat inspect spam)
                updateCameraHologram(directCam);
                return;
            }
        }

        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        CameraRecord claim = getCameraForChunk(block);
        if (claim == null) {
            return;
        }

        boolean bypass = bypassesClaimProtection(claim, actor.getUniqueId());
        boolean creative = actor.getGameMode() == GameMode.CREATIVE;

        // 1. Containers (chests, barrels, shulkers, furnaces, hoppers, dispensers, crafters, pots, etc.)
        if (isLockableContainer(block)) {
            Block canonical = getCanonicalProtectedBlock(block);
            if (!bypass && !creative
                    && plugin.getConfigManager().isSecurityCameraLockContainers()
                    && !isOutsiderPlacedInClaim(canonical, claim)) {
                long now = System.currentTimeMillis();
                if (isContainerUnlocked(canonical, claim, now)) {
                    boolean sneakPlacing = actor.isSneaking() && event.isBlockInHand();
                    if (!sneakPlacing) {
                        touchContainerUnlockActivity(canonical, now);
                        if (mainHand) {
                            plugin.getNewbieProtectionManager().forfeitByTampering(actor);
                            if (plugin.getConfigManager().isSecurityCameraNotifyContainer()
                                    && shouldAlertActor(claim, actor.getUniqueId())) {
                                triggerActionAlert(claim, actor, AlertType.CONTAINER,
                                        clickedType.name() + " [UNLOCKED]", block.getLocation());
                            }
                        }
                    }
                    return;
                }
                if (actor.isSneaking() && event.isBlockInHand()) {
                    event.setUseInteractedBlock(Event.Result.DENY);
                    return;
                }
                event.setCancelled(true);
                if (mainHand) {
                    plugin.getNewbieProtectionManager().forfeitByTampering(actor);
                    maybeTriggerIntruderTrap(actor, claim, true);
                    maybePlayLv4AlarmSiren(claim, block.getLocation());
                    int requiredHits = getEffectiveRequiredBlockHits(claim, canonical);
                    double hitsDone = getEffectiveBlockDamageHits(blockHitTracker.get(coordKey(canonical)), now);
                    double remainingHits = Math.max(0.5, Math.round((requiredHits - hitsDone) * 10.0) / 10.0);
                    block.getWorld().playSound(block.getLocation(), Sound.BLOCK_CHEST_LOCKED, 0.7f, 1.05f);
                    block.getWorld().spawnParticle(Particle.SMOKE, block.getLocation().add(0.5, 0.9, 0.5), 4, 0.2, 0.1, 0.2, 0.01);
                    sendThrottledActionBar(actor, "camera.container-locked",
                            "{group}", claim.getPartyName(),
                            "{hits}", formatHp(remainingHits));
                    if (plugin.getConfigManager().isSecurityCameraNotifyContainer()
                            && shouldAlertActor(claim, actor.getUniqueId())) {
                        triggerActionAlert(claim, actor, AlertType.CONTAINER, clickedType.name() + " [LOCKED]", block.getLocation());
                    }
                }
                return;
            }
            if (mainHand) {
                if (!bypass) {
                    plugin.getNewbieProtectionManager().forfeitByTampering(actor);
                }
                if (plugin.getConfigManager().isSecurityCameraNotifyContainer()
                        && shouldAlertActor(claim, actor.getUniqueId())) {
                    triggerActionAlert(claim, actor, AlertType.CONTAINER, clickedType.name(), block.getLocation());
                }
            }
            return;
        }

        // 2. Doors, Trapdoors & Fence Gates (locked to outsiders, raidable with armored durability)
        if (plugin.getConfigManager().isSecurityCameraLockDoors()
                && isLockableDoorOrGateMaterial(clickedType)) {
            Block canonical = getCanonicalProtectedBlock(block);
            if (!bypass && !creative && !isOutsiderPlacedInClaim(canonical, claim)) {
                if (actor.isSneaking() && event.isBlockInHand()) {
                    event.setUseInteractedBlock(Event.Result.DENY);
                    return;
                }
                event.setCancelled(true);
                if (mainHand) {
                    plugin.getNewbieProtectionManager().forfeitByTampering(actor);
                    maybeTriggerIntruderTrap(actor, claim, true);
                    maybePlayLv4AlarmSiren(claim, block.getLocation());
                    int requiredHits = getEffectiveRequiredBlockHits(claim, canonical);
                    block.getWorld().playSound(block.getLocation(), Sound.BLOCK_IRON_DOOR_CLOSE, 0.75f, 0.9f);
                    sendThrottledActionBar(actor, "camera.door-locked",
                            "{group}", claim.getPartyName(),
                            "{hits}", String.valueOf(requiredHits));
                    if (plugin.getConfigManager().isSecurityCameraNotifyContainer()
                            && shouldAlertActor(claim, actor.getUniqueId())) {
                        triggerActionAlert(claim, actor, AlertType.CONTAINER, clickedType.name() + " [LOCKED]", block.getLocation());
                    }
                }
                return;
            }
            return;
        }

        // 3. Buttons, Levers & Switches (prevents outsiders clicking a base's iron-door button/lever)
        if (plugin.getConfigManager().isSecurityCameraLockSwitches()
                && isLockableSwitchMaterial(clickedType)) {
            if (!bypass && !creative && !isOutsiderPlacedInClaim(block, claim)) {
                if (actor.isSneaking() && event.isBlockInHand()) {
                    event.setUseInteractedBlock(Event.Result.DENY);
                    return;
                }
                event.setCancelled(true);
                if (mainHand) {
                    plugin.getNewbieProtectionManager().forfeitByTampering(actor);
                    maybeTriggerIntruderTrap(actor, claim, true);
                    block.getWorld().playSound(block.getLocation(), Sound.BLOCK_WOODEN_BUTTON_CLICK_OFF, 0.7f, 0.8f);
                    sendThrottledActionBar(actor, "camera.switch-locked", "{group}", claim.getPartyName());
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockRedstone(BlockRedstoneEvent event) {
        if (camerasByChunk.isEmpty()
                || event.getNewCurrent() <= 0
                || !plugin.getConfigManager().isSecurityCameraEnabled()
                || !plugin.getConfigManager().isSecurityCameraLockDoors()) {
            return;
        }
        Block block = event.getBlock();
        if (!isLockableDoorOrGateMaterial(block.getType())) {
            return;
        }
        CameraRecord claim = getCameraForChunk(block);
        if (claim == null) {
            return;
        }
        Block canonical = getCanonicalProtectedBlock(block);
        if (isOutsiderPlacedInClaim(canonical, claim)) {
            return;
        }
        if (isPoweredByOutsiderRedstone(canonical, claim)) {
            event.setNewCurrent(0);
        }
    }

    private boolean isPoweredByOutsiderRedstone(Block canonicalDoor, CameraRecord claim) {
        BlockFace[] dirs = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};
        List<Block> checkCenters = new ArrayList<>(2);
        checkCenters.add(canonicalDoor);
        if (canonicalDoor.getBlockData() instanceof Door) {
            Block top = canonicalDoor.getRelative(BlockFace.UP);
            if (top.getType() == canonicalDoor.getType()) {
                checkCenters.add(top);
            }
        }

        for (Block center : checkCenters) {
            for (BlockFace face : dirs) {
                Block adj = center.getRelative(face);
                if (adj.getBlockPower() <= 0 && !isRedstonePowerSource(adj.getType()) && adj.getType() != Material.REDSTONE_WIRE) {
                    continue;
                }
                CameraRecord adjClaim = getCameraForChunk(adj);
                if (adjClaim != null && isOutsiderPlacedInClaim(adj, adjClaim)) {
                    return true;
                }
                DeviceOwner owner = placedDeviceOwners.get(coordKey(adj));
                if (owner != null && !bypassesClaimProtection(claim, owner.playerUuid())) {
                    return true;
                }
            }
        }

        long now = System.currentTimeMillis();
        String worldName = canonicalDoor.getWorld().getName();
        int bx = canonicalDoor.getX();
        int by = canonicalDoor.getY();
        int bz = canonicalDoor.getZ();
        for (RecentRedstoneAction action : recentRedstoneActions.values()) {
            if (now - action.timestamp() > 3_000L || !worldName.equals(action.world())) {
                continue;
            }
            long dx = action.x() - bx;
            long dy = action.y() - by;
            long dz = action.z() - bz;
            if (dx * dx + dy * dy + dz * dz <= 25L && !bypassesClaimProtection(claim, action.playerUuid())) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryMoveItem(InventoryMoveItemEvent event) {
        if (camerasByChunk.isEmpty()
                || !plugin.getConfigManager().isSecurityCameraEnabled()
                || !plugin.getConfigManager().isSecurityCameraBlockHopperSiphon()) {
            return;
        }
        InventoryHolder srcHolder = event.getSource().getHolder(false);
        Block srcBlock = null;
        if (srcHolder instanceof BlockState state) {
            srcBlock = state.getBlock();
        } else if (srcHolder instanceof DoubleChest dc) {
            Location loc = dc.getLocation();
            if (loc != null) {
                srcBlock = loc.getBlock();
            }
        }
        if (srcBlock == null) {
            return;
        }

        CameraRecord srcClaim = getCameraForChunk(srcBlock);
        if (srcClaim == null || isOutsiderPlacedInClaim(srcBlock, srcClaim)) {
            return;
        }

        InventoryHolder dstHolder = event.getDestination().getHolder(false);
        if (dstHolder instanceof HopperMinecart || dstHolder instanceof StorageMinecart || dstHolder instanceof Entity) {
            event.setCancelled(true);
            return;
        }
        if (dstHolder instanceof BlockState dstState) {
            Block dstBlock = dstState.getBlock();
            if (isOutsiderPlacedInClaim(dstBlock, srcClaim)) {
                event.setCancelled(true);
                return;
            }
            CameraRecord dstClaim = getCameraForChunk(dstBlock);
            if (dstClaim == null || !dstClaim.isSameParty(srcClaim.getPartyName())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        Block block = event.getBlock();
        String bKey = coordKey(block);
        if (camerasByCoord.containsKey(bKey)) {
            event.setCancelled(true);
            return;
        }
        CameraRecord claim = getCameraForChunk(block);
        if (claim == null) {
            return;
        }
        if (plugin.getConfigManager().isSecurityCameraFireBlockCompletely()) {
            event.setCancelled(true);
            return;
        }
        Block damageTarget = getCanonicalProtectedBlock(block);
        boolean supportsDoor = isSupportingProtectedDoor(damageTarget, claim);
        if (!supportsDoor && isOutsiderPlacedInClaim(damageTarget, claim)) {
            clearProtectedBlockTracking(block);
            return;
        }

        boolean unlockBeforeBreak = isUnlockBeforeBreakContainer(damageTarget);
        Block chestPartner = unlockBeforeBreak ? findDoubleChestPartner(block) : null;
        int requiredHits = getEffectiveRequiredBlockHits(claim, damageTarget);
        double fireDamage = plugin.getConfigManager().getSecurityCameraFireHitDamage();
        long now = System.currentTimeMillis();
        BlockDamageOutcome outcome = applyBlockDamage(
                damageTarget, requiredHits, fireDamage, BlockDamageSource.FIRE, now, unlockBeforeBreak);

        if (outcome != BlockDamageOutcome.BROKEN) {
            event.setCancelled(true);
            Location fireRef = event.getIgnitingBlock() != null
                    ? event.getIgnitingBlock().getLocation().add(0.5, 0.5, 0.5)
                    : damageTarget.getLocation().add(0.5, 1.0, 0.5);
            if (outcome == BlockDamageOutcome.UNLOCKED) {
                showContainerUnlockedHologram(damageTarget, fireRef, false);
                block.getWorld().playSound(block.getLocation(), Sound.BLOCK_IRON_DOOR_OPEN, 0.8f, 1.15f);
            } else if (outcome == BlockDamageOutcome.DAMAGED) {
                BlockHitState state = blockHitTracker.get(coordKey(damageTarget));
                if (state != null) {
                    showBlockDamageHologram(damageTarget, state.hits(), requiredHits, fireRef, false);
                }
            }
        } else {
            if (chestPartner != null) {
                preserveUnlockedPartnerOnChestBreak(block, chestPartner, requiredHits, now);
            } else {
                clearProtectedBlockTracking(block);
            }
        }

        if (outcome != BlockDamageOutcome.COOLDOWN
                && plugin.getConfigManager().isSecurityCameraNotifyBreak()) {
            UUID fireKey = new UUID(0L, 1L);
            if (canTriggerCooldown(claim.getPartyKey(), fireKey, AlertType.BREAK,
                    plugin.getConfigManager().getSecurityCameraActionCooldownMs())) {
                dispatchGroupAlert(claim, "FIRE", AlertType.BREAK,
                        "FIRE (" + block.getType().name() + ")", block.getLocation(), null);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockIgnite(BlockIgniteEvent event) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        Block block = event.getBlock();
        CameraRecord claim = getCameraForChunk(block);
        if (claim == null) {
            return;
        }
        boolean blockAllFire = plugin.getConfigManager().isSecurityCameraFireBlockCompletely();
        Player actor = event.getPlayer();
        if (actor != null) {
            if (!bypassesClaimProtection(claim, actor.getUniqueId())) {
                plugin.getNewbieProtectionManager().forfeitByTampering(actor);
                if (blockAllFire) {
                    event.setCancelled(true);
                    sendThrottledActionBar(actor, "camera.fire-blocked");
                }
                if (plugin.getConfigManager().isSecurityCameraNotifyPlace()
                        && shouldAlertActor(claim, actor.getUniqueId())) {
                    triggerActionAlert(claim, actor, AlertType.PLACE, "FIRE", block.getLocation());
                }
            }
            return;
        }

        BlockIgniteEvent.IgniteCause cause = event.getCause();
        if (blockAllFire) {
            if (cause == BlockIgniteEvent.IgniteCause.SPREAD
                    || cause == BlockIgniteEvent.IgniteCause.LAVA
                    || cause == BlockIgniteEvent.IgniteCause.FIREBALL
                    || cause == BlockIgniteEvent.IgniteCause.EXPLOSION
                    || cause == BlockIgniteEvent.IgniteCause.ARROW
                    || cause == BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL) {
                event.setCancelled(true);
            }
            return;
        }

        // Nerfed fire raiding: slow down fire spread & lava ignition by 80% inside claims
        if (cause == BlockIgniteEvent.IgniteCause.SPREAD || cause == BlockIgniteEvent.IgniteCause.LAVA) {
            double spreadChance = plugin.getConfigManager().getSecurityCameraFireSpreadChance();
            if (spreadChance <= 0.0
                    || java.util.concurrent.ThreadLocalRandom.current().nextDouble() >= spreadChance) {
                event.setCancelled(true);
            }
        }
    }

    // --- Persistent Territory / Wilderness ActionBar HUD ---

    private void updateAllTerritoryHuds() {
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            sendTerritoryHud(online);
        }
    }

    private void refreshTerritoryHudForChunk(String worldName, int cx, int cz) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled() || worldName == null) {
            return;
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            Location loc = online.getLocation();
            if (loc.getWorld() != null
                    && worldName.equals(loc.getWorld().getName())
                    && (loc.getBlockX() >> 4) == cx
                    && (loc.getBlockZ() >> 4) == cz) {
                sendTerritoryHud(online);
            }
        }
    }

    private CameraRecord getVisibleClaimFor(Player player, CameraRecord claim) {
        if (claim == null || player == null) {
            return null;
        }
        // Lv.4 Stealth claims appear as Wilderness to outsiders
        if (!isGroupMember(claim, player.getUniqueId())
                && claim.getTier() >= 4
                && claim.isHideEntryNotice()) {
            return null;
        }
        return claim;
    }

    public void sendTerritoryHud(Player player) {
        if (player == null || !player.isOnline() || !plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        if (plugin.getMessageManager().isPersistentActionBarPaused(player.getUniqueId())) {
            return;
        }
        CameraRecord visibleClaim = getVisibleClaimFor(player, getCameraForChunk(player.getLocation()));
        sendTerritoryHudComponent(player, visibleClaim);
    }

    private void sendTerritoryHudComponent(Player player, CameraRecord visibleClaim) {
        var msg = plugin.getMessageManager();
        if (msg.isPersistentActionBarPaused(player.getUniqueId())) {
            return;
        }
        if (visibleClaim == null) {
            msg.sendPersistentActionBar(player, msg.get(player, "camera.hud-wilderness"));
            return;
        }
        String coloredGroup = plugin.getPartyStyleManager() != null
                ? plugin.getPartyStyleManager().formatMiniMessagePartyName(visibleClaim.getPartyName())
                : msg.escapeTags(visibleClaim.getPartyName());
        String claimLabel = visibleClaim.hasCustomName()
                ? coloredGroup + " <#94a3b8>•</#94a3b8> <white>" + msg.escapeTags(visibleClaim.getCustomName()) + "</white>"
                : coloredGroup;
        String hudKey;
        if (isGroupMember(visibleClaim, player.getUniqueId())) {
            hudKey = "camera.hud-claim-own";
        } else if (McMmoPartyHelper.isAlliedWithParty(player.getUniqueId(), visibleClaim.getPartyName())) {
            hudKey = "camera.hud-claim-ally";
        } else {
            hudKey = "camera.hud-claim-other";
        }
        msg.sendPersistentActionBar(player, msg.get(player, hudKey, "{claim}", claimLabel));
    }

    public String getVisibleTerritoryPlain(Player player) {
        if (player == null || !plugin.getConfigManager().isSecurityCameraEnabled()) {
            return "";
        }
        var msg = plugin.getMessageManager();
        CameraRecord visibleClaim = getVisibleClaimFor(player, getCameraForChunk(player.getLocation()));
        if (visibleClaim == null) {
            return msg.getPlain(player, "camera.hud-wilderness");
        }
        return visibleClaim.hasCustomName()
                ? visibleClaim.getPartyName() + " • " + visibleClaim.getCustomName()
                : visibleClaim.getPartyName();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled() || camerasByChunk.isEmpty()) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) {
            return;
        }
        int toCx = to.getBlockX() >> 4;
        int toCz = to.getBlockZ() >> 4;
        int fromCx = from.getBlockX() >> 4;
        int fromCz = from.getBlockZ() >> 4;
        if (toCx == fromCx && toCz == fromCz && Objects.equals(from.getWorld(), to.getWorld())) {
            return;
        }

        Player actor = event.getPlayer();
        String toKey = chunkKey(to.getWorld().getName(), toCx, toCz);
        String prevKey = playerLastChunk.put(actor.getUniqueId(), toKey);

        CameraRecord newClaim = camerasByChunk.get(toKey);
        CameraRecord prevClaim = prevKey != null ? camerasByChunk.get(prevKey) : null;

        // Immediately update the fixed Territory / Wilderness HUD when crossing into/out of a visible claim
        CameraRecord visibleNew = getVisibleClaimFor(actor, newClaim);
        CameraRecord visiblePrev = getVisibleClaimFor(actor, prevClaim);
        if (!Objects.equals(visibleNew, visiblePrev)) {
            sendTerritoryHudComponent(actor, visibleNew);
        }

        if (actor.getGameMode() == GameMode.SPECTATOR || newClaim == null) {
            return;
        }
        if (!Objects.equals(newClaim, prevClaim)) {
            maybeTriggerIntruderTrap(actor, newClaim, false);
        }
        boolean enteredDifferentGroup = prevClaim == null || !prevClaim.isSameParty(newClaim.getPartyName());
        if (!enteredDifferentGroup) {
            return;
        }

        if (plugin.getConfigManager().isSecurityCameraNotifyEntry()
                && shouldAlertActor(newClaim, actor.getUniqueId())) {
            if (canTriggerCooldown(newClaim.getPartyKey(), actor.getUniqueId(), AlertType.ENTRY,
                    plugin.getConfigManager().getSecurityCameraEntryCooldownMs())) {
                dispatchGroupAlert(newClaim, actor.getName(), AlertType.ENTRY, "", to, null);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) {
            return;
        }
        Player player = event.getPlayer();
        String toKey = chunkKey(to);
        String prevKey = playerLastChunk.put(player.getUniqueId(), toKey);
        CameraRecord newClaim = camerasByChunk.get(toKey);
        CameraRecord prevClaim = prevKey != null ? camerasByChunk.get(prevKey) : null;
        if (newClaim != null && !Objects.equals(newClaim, prevClaim) && player.getGameMode() != GameMode.SPECTATOR) {
            CameraRecord enteredClaim = newClaim;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    maybeTriggerIntruderTrap(player, enteredClaim, false);
                }
            }, 1L);
            boolean enteredDifferentGroup = prevClaim == null || !prevClaim.isSameParty(newClaim.getPartyName());
            if (enteredDifferentGroup
                    && plugin.getConfigManager().isSecurityCameraNotifyEntry()
                    && shouldAlertActor(newClaim, player.getUniqueId())) {
                if (canTriggerCooldown(newClaim.getPartyKey(), player.getUniqueId(), AlertType.ENTRY,
                        plugin.getConfigManager().getSecurityCameraEntryCooldownMs())) {
                    dispatchGroupAlert(newClaim, player.getName(), AlertType.ENTRY, "", to, null);
                }
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> sendTerritoryHud(player), 2L);
    }

    // --- Tiered One-Time Intruder Defense Traps & Lv.4 Acoustic Siren ---

    private void maybeTriggerIntruderTrap(Player actor, CameraRecord claim, boolean tampering) {
        if (actor == null || claim == null || !actor.isOnline()) {
            return;
        }
        var cfg = plugin.getConfigManager();
        if (!cfg.isSecurityCameraEnabled() || !cfg.isSecurityCameraDefensesEnabled()) {
            return;
        }
        int tier = claim.getTier();
        if (tier < 2) {
            return;
        }
        GameMode mode = actor.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return;
        }
        if (bypassesClaimProtection(claim, actor.getUniqueId())) {
            return;
        }
        if (!tampering && plugin.getNewbieProtectionManager().isProtected(actor.getUniqueId())) {
            return;
        }
        // Lv.4 Stealth Claim stays silent when passersby walk through; triggers the moment they tamper!
        if (!tampering && tier >= 4 && claim.isHideEntryNotice()) {
            return;
        }

        long now = System.currentTimeMillis();
        String key = actor.getUniqueId() + ":" + claim.getId();
        Long expiresAt = intruderTrapCooldowns.get(key);
        if (expiresAt != null && now < expiresAt) {
            return;
        }
        intruderTrapCooldowns.put(key, now + cfg.getSecurityCameraDefenseCooldownMs());

        Location loc = actor.getLocation();
        World world = loc.getWorld();

        if (tier == 2) {
            int glowSec = cfg.getSecurityCameraDefenseLv2GlowingSeconds();
            applyDefenseEffect(actor, PotionEffectType.GLOWING, glowSec, 0);
            if (world != null) {
                world.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.35f);
                world.spawnParticle(Particle.GLOW, loc.clone().add(0, 1.1, 0), 18, 0.45, 0.55, 0.45, 0.05);
            }
            plugin.getMessageManager().sendActionBar(actor, "camera.trap-lv2",
                    "{group}", claim.getPartyName(),
                    "{glow}", String.valueOf(glowSec));
        } else if (tier == 3) {
            int blindSec = cfg.getSecurityCameraDefenseLv3BlindnessSeconds();
            int fatSec = cfg.getSecurityCameraDefenseLv3MiningFatigueSeconds();
            int fatAmp = cfg.getSecurityCameraDefenseLv3MiningFatigueAmplifier();
            int glowSec = cfg.getSecurityCameraDefenseLv3GlowingSeconds();
            applyDefenseEffect(actor, PotionEffectType.BLINDNESS, blindSec, 0);
            applyDefenseEffect(actor, PotionEffectType.MINING_FATIGUE, fatSec, fatAmp);
            applyDefenseEffect(actor, PotionEffectType.GLOWING, glowSec, 0);
            if (world != null) {
                world.playSound(loc, Sound.BLOCK_SCULK_SENSOR_CLICKING, 1.0f, 1.15f);
                world.playSound(loc, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.45f, 1.55f);
                world.spawnParticle(Particle.SCULK_CHARGE_POP, loc.clone().add(0, 1.0, 0), 16, 0.5, 0.6, 0.5, 0.04);
                world.spawnParticle(Particle.GLOW, loc.clone().add(0, 1.2, 0), 14, 0.45, 0.5, 0.45, 0.04);
            }
            plugin.getMessageManager().sendActionBar(actor, "camera.trap-lv3",
                    "{group}", claim.getPartyName(),
                    "{blind}", String.valueOf(blindSec),
                    "{fatigue}", String.valueOf(fatSec),
                    "{fatigue_lvl}", toRomanNumeral(fatAmp + 1),
                    "{glow}", String.valueOf(glowSec));
        } else {
            int blindSec = cfg.getSecurityCameraDefenseLv4BlindnessSeconds();
            int fatSec = cfg.getSecurityCameraDefenseLv4MiningFatigueSeconds();
            int fatAmp = cfg.getSecurityCameraDefenseLv4MiningFatigueAmplifier();
            int slowSec = cfg.getSecurityCameraDefenseLv4SlownessSeconds();
            int slowAmp = cfg.getSecurityCameraDefenseLv4SlownessAmplifier();
            int glowSec = cfg.getSecurityCameraDefenseLv4GlowingSeconds();
            applyDefenseEffect(actor, PotionEffectType.BLINDNESS, blindSec, 0);
            applyDefenseEffect(actor, PotionEffectType.MINING_FATIGUE, fatSec, fatAmp);
            applyDefenseEffect(actor, PotionEffectType.SLOWNESS, slowSec, slowAmp);
            applyDefenseEffect(actor, PotionEffectType.GLOWING, glowSec, 0);
            if (world != null) {
                world.playSound(loc, Sound.BLOCK_CONDUIT_DEACTIVATE, 0.85f, 0.85f);
                world.playSound(loc, Sound.BLOCK_BELL_RESONATE, 0.8f, 1.2f);
                world.spawnParticle(Particle.SCULK_SOUL, loc.clone().add(0, 1.0, 0), 16, 0.55, 0.65, 0.55, 0.04);
                world.spawnParticle(Particle.GLOW, loc.clone().add(0, 1.2, 0), 18, 0.5, 0.55, 0.5, 0.05);
            }
            plugin.getMessageManager().sendActionBar(actor, "camera.trap-lv4",
                    "{group}", claim.getPartyName(),
                    "{blind}", String.valueOf(blindSec),
                    "{fatigue}", String.valueOf(fatSec),
                    "{fatigue_lvl}", toRomanNumeral(fatAmp + 1),
                    "{slow}", String.valueOf(slowSec),
                    "{glow}", String.valueOf(glowSec));
        }
    }

    private void applyDefenseEffect(Player target, PotionEffectType type, int seconds, int amplifier) {
        if (target == null || type == null || seconds <= 0) {
            return;
        }
        int ticks = seconds * 20;
        PotionEffect existing = target.getPotionEffect(type);
        if (existing != null && existing.getAmplifier() > amplifier && existing.getDuration() >= ticks) {
            return;
        }
        target.addPotionEffect(new PotionEffect(type, ticks, Math.max(0, amplifier), false, true, true));
    }

    private void maybePlayLv4AlarmSiren(CameraRecord claim, Location origin) {
        if (claim == null || claim.getTier() < 4 || origin == null || origin.getWorld() == null) {
            return;
        }
        var cfg = plugin.getConfigManager();
        if (!cfg.isSecurityCameraDefensesEnabled() || !cfg.isSecurityCameraDefenseLv4AlarmSiren()) {
            return;
        }
        long now = System.currentTimeMillis();
        long cooldownMs = cfg.getSecurityCameraDefenseLv4AlarmSirenCooldownMs();
        Long last = lv4SirenCooldowns.get(claim.getId());
        if (last != null && now - last < cooldownMs) {
            return;
        }
        lv4SirenCooldowns.put(claim.getId(), now);

        double radius = cfg.getSecurityCameraDefenseLv4AlarmSirenRadius();
        double radiusSq = radius * radius;
        World world = origin.getWorld();
        for (Player nearby : world.getPlayers()) {
            if (nearby.getLocation().distanceSquared(origin) <= radiusSq) {
                nearby.playSound(origin, Sound.BLOCK_BELL_RESONATE, 0.85f, 1.35f);
                nearby.playSound(origin, Sound.BLOCK_NOTE_BLOCK_PLING, 0.55f, 1.9f);
            }
        }
    }

    private static String toRomanNumeral(int value) {
        return switch (value) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> String.valueOf(value);
        };
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = event.getRespawnLocation();
        if (loc != null && loc.getWorld() != null) {
            playerLastChunk.put(player.getUniqueId(), chunkKey(loc));
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> sendTerritoryHud(player), 2L);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        recordPlayerActivity(player);
        Location loc = player.getLocation();
        if (loc.getWorld() != null) {
            playerLastChunk.put(player.getUniqueId(), chunkKey(loc));
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> sendTerritoryHud(player), 5L);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        recordPlayerActivity(player);
        plugin.getDataManager().save();
        playerLastChunk.remove(player.getUniqueId());
        feedbackCooldowns.remove(player.getUniqueId());
        pendingRenames.remove(player.getUniqueId());
        playerVisibleHolograms.remove(player.getUniqueId());
        plugin.getMessageManager().clearPersistentActionBarMute(player.getUniqueId());
    }

    // --- Alert Dispatch ---

    private void triggerActionAlert(CameraRecord cam, Player actor, AlertType type, String detail, Location eventLoc) {
        if (actor.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        long cooldownMs = plugin.getConfigManager().getSecurityCameraActionCooldownMs();
        if (canTriggerCooldown(cam.getPartyKey(), actor.getUniqueId(), type, cooldownMs)) {
            dispatchGroupAlert(cam, actor.getName(), type, detail, eventLoc, null);
        }
    }

    private boolean canTriggerCooldown(String partyKey, UUID actorUuid, AlertType type, long cooldownMs) {
        String key = partyKey + ":" + actorUuid + ":" + type.name();
        long now = System.currentTimeMillis();
        Long last = alertCooldowns.get(key);
        if (last != null && now - last < cooldownMs) {
            return false;
        }
        alertCooldowns.put(key, now);
        return true;
    }

    public void sendInGameTestNotification(String partyName, String triggeredByName) {
        for (Player online : collectOnlineRecipients(partyName, Collections.emptyList())) {
            plugin.getMessageManager().send(online, "camera.alert-test-ingame",
                    "{group}", partyName,
                    "{player}", triggeredByName);
            online.playSound(online.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.5f);
        }
    }

    private Collection<Player> collectOnlineRecipients(String partyName, Collection<UUID> recipientUuids) {
        Map<UUID, Player> onlineByUuid = new LinkedHashMap<>();
        for (Player p : McMmoPartyHelper.getOnlinePartyMembers(partyName)) {
            if (p != null && p.isOnline()) {
                onlineByUuid.put(p.getUniqueId(), p);
            }
        }
        if (recipientUuids != null) {
            for (UUID uuid : recipientUuids) {
                if (uuid == null) continue;
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) {
                    onlineByUuid.putIfAbsent(uuid, p);
                }
            }
        }
        return onlineByUuid.values();
    }

    private static boolean isMutableAlertType(AlertType type) {
        return switch (type) {
            case ENTRY, BREAK, PLACE, CONTAINER, EXPLOSION, CAMERA_DAMAGED -> true;
            case CAMERA_BROKEN, CAMERA_REMOVED, CAMERA_LEFT_GROUP, CAMERA_DECAYED -> false;
        };
    }

    private void dispatchGroupAlert(CameraRecord cam, String actorName, AlertType type, String detail,
                                    Location eventLoc, Collection<UUID> explicitRecipients) {
        int ex = eventLoc != null ? eventLoc.getBlockX() : cam.getX();
        int ey = eventLoc != null ? eventLoc.getBlockY() : cam.getY();
        int ez = eventLoc != null ? eventLoc.getBlockZ() : cam.getZ();

        // Always record activity in the camera's recent logs (even if alert messages are muted)
        recordCameraLog(cam, type, actorName, detail, ex, ey, ez);

        if (!cam.isAlertsEnabled() && isMutableAlertType(type)) {
            return;
        }

        Set<UUID> recipients = explicitRecipients != null
                ? new LinkedHashSet<>(explicitRecipients)
                : resolveGroupRecipients(cam.getPartyName(), List.of(cam));

        // 1. Always deliver in-game Minecraft notifications FIRST so Discord/network errors can never block them
        String msgKey = switch (type) {
            case ENTRY -> "camera.alert-entry";
            case BREAK -> "camera.alert-break";
            case PLACE -> "camera.alert-place";
            case CONTAINER -> "camera.alert-container";
            case EXPLOSION -> "camera.alert-explosion";
            case CAMERA_DAMAGED -> "camera.alert-damaged";
            case CAMERA_BROKEN -> "camera.alert-broken";
            case CAMERA_REMOVED -> "camera.alert-removed-member";
            case CAMERA_LEFT_GROUP -> "camera.alert-left-group";
            case CAMERA_DECAYED -> "camera.alert-decayed";
        };
        boolean critical = type == AlertType.CAMERA_DAMAGED
                || type == AlertType.CAMERA_BROKEN
                || type == AlertType.EXPLOSION;

        String safeCamera = formatSafeDisplayName(cam);
        String safeLabel = formatSafeDisplayLabel(cam);
        String safeDetail = plugin.getMessageManager().escapeTags(detail != null ? detail : "");

        Collection<Player> onlineTargets = explicitRecipients != null
                ? collectOnlineRecipients(null, recipients)
                : collectOnlineRecipients(cam.getPartyName(), recipients);
        for (Player online : onlineTargets) {
            Component alertMsg = plugin.getMessageManager().get(
                    online,
                    msgKey,
                    "{player}", actorName,
                    "{detail}", safeDetail,
                    "{id}", cam.getId(),
                    "{camera}", safeCamera,
                    "{label}", safeLabel,
                    "{group}", cam.getPartyName(),
                    "{x}", String.valueOf(ex),
                    "{y}", String.valueOf(ey),
                    "{z}", String.valueOf(ez)
            );
            online.sendMessage(alertMsg);
            plugin.getMessageManager().pausePersistentActionBar(online, 3200L);
            online.sendActionBar(alertMsg);
            if (critical) {
                online.playSound(online.getLocation(), Sound.BLOCK_BELL_USE, 1.0f, 1.15f);
                Component titleMain = plugin.getMessageManager().get(online, "camera.alert-raid-title");
                online.showTitle(Title.title(
                        titleMain,
                        alertMsg,
                        Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(2600), Duration.ofMillis(400))
                ));
            } else {
                online.playSound(online.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.5f);
            }
        }

        // 2. Dispatch Discord notifications safely afterward
        try {
            discordNotifier.sendGroupSecurityAlert(
                    cam.getPartyName(),
                    recipients,
                    cam.getId(),
                    cam.getCustomName(),
                    cam.getWorld(),
                    cam.getX(),
                    cam.getY(),
                    cam.getZ(),
                    actorName,
                    type,
                    detail,
                    ex, ey, ez
            );
        } catch (Throwable t) {
            plugin.getLogger().warning("Security camera Discord notification failed: " + t.getMessage());
        }
    }

    // --- Indirect Explosion Attribution Helpers ---

    private ExplosionTrigger findNearbyBlockTrigger(Location center) {
        if (center == null || center.getWorld() == null || blockExplosionTriggers.isEmpty()) {
            return null;
        }
        String worldName = center.getWorld().getName();
        int cx = center.getBlockX();
        int cy = center.getBlockY();
        int cz = center.getBlockZ();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    ExplosionTrigger trig = blockExplosionTriggers.remove(coordKey(worldName, cx + dx, cy + dy, cz + dz));
                    if (trig != null && !trig.isExpired()) {
                        return trig;
                    }
                }
            }
        }
        return null;
    }

    private ExplosionTrigger extractShooterTrigger(Entity entity) {
        if (entity == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (entity instanceof Player p) {
            return new ExplosionTrigger(p.getUniqueId(), p.getName(), now, false);
        }
        if (entity instanceof Projectile proj) {
            if (proj.getShooter() instanceof Player p) {
                return new ExplosionTrigger(p.getUniqueId(), p.getName(), now, false);
            }
            if (proj.getShooter() instanceof BlockProjectileSource bps) {
                return resolveIndirectTrigger(bps.getBlock(), null);
            }
        }
        if (entity instanceof TNTPrimed tnt) {
            Entity src = tnt.getSource();
            if (src instanceof Player p) {
                return new ExplosionTrigger(p.getUniqueId(), p.getName(), now, false);
            }
            if (src instanceof Projectile proj && proj.getShooter() instanceof Player p) {
                return new ExplosionTrigger(p.getUniqueId(), p.getName(), now, false);
            }
            if (src != null) {
                ExplosionTrigger chained = entityExplosionTriggers.get(src.getUniqueId());
                if (chained != null && !chained.isExpiredForEntity()) {
                    return new ExplosionTrigger(chained.playerUuid(), chained.playerName(), now, chained.guessed());
                }
            }
        }
        ExplosionTrigger tracked = entityExplosionTriggers.get(entity.getUniqueId());
        if (tracked != null && !tracked.isExpiredForEntity()) {
            return new ExplosionTrigger(tracked.playerUuid(), tracked.playerName(), now, tracked.guessed());
        }
        return null;
    }

    private ExplosionTrigger resolveIndirectTrigger(Block targetBlock, Block primingBlock) {
        if (targetBlock == null || targetBlock.getWorld() == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        String worldName = targetBlock.getWorld().getName();
        int tx = targetBlock.getX();
        int ty = targetBlock.getY();
        int tz = targetBlock.getZ();

        RecentRedstoneAction bestAction = null;
        long bestDistSq = Long.MAX_VALUE;
        Iterator<Map.Entry<String, RecentRedstoneAction>> it = recentRedstoneActions.entrySet().iterator();
        while (it.hasNext()) {
            RecentRedstoneAction action = it.next().getValue();
            if (action.isExpired(now)) {
                it.remove();
                continue;
            }
            if (!action.world().equals(worldName)) {
                continue;
            }
            long dx = action.x() - tx;
            long dy = action.y() - ty;
            long dz = action.z() - tz;
            long distSq = dx * dx + dy * dy + dz * dz;
            if (distSq <= REDSTONE_SEARCH_RADIUS_SQ && distSq < bestDistSq) {
                bestDistSq = distSq;
                bestAction = action;
            }
        }
        if (bestAction != null) {
            return new ExplosionTrigger(bestAction.playerUuid(), bestAction.playerName(), now, true);
        }

        DeviceOwner owner = placedDeviceOwners.get(coordKey(targetBlock));
        if (owner == null && primingBlock != null) {
            owner = placedDeviceOwners.get(coordKey(primingBlock));
        }
        if (owner == null) {
            owner = findDeviceOwnerNear(targetBlock, 3);
        }
        if (owner != null) {
            return new ExplosionTrigger(owner.playerUuid(), owner.playerName(), now, true);
        }
        return null;
    }

    private DeviceOwner findDeviceOwnerNear(Block center, int range) {
        if (center == null || center.getWorld() == null || placedDeviceOwners.isEmpty()) {
            return null;
        }
        String worldName = center.getWorld().getName();
        int cx = center.getX();
        int cy = center.getY();
        int cz = center.getZ();
        for (int dx = -range; dx <= range; dx++) {
            for (int dy = -range; dy <= range; dy++) {
                for (int dz = -range; dz <= range; dz++) {
                    DeviceOwner owner = placedDeviceOwners.get(coordKey(worldName, cx + dx, cy + dy, cz + dz));
                    if (owner != null) {
                        return owner;
                    }
                }
            }
        }
        return null;
    }

    private void recordDeviceOwner(Block block, Player player) {
        placedDeviceOwners.put(coordKey(block), new DeviceOwner(player.getUniqueId(), player.getName()));
    }

    private void recordRedstoneAction(Location loc, Player player) {
        if (loc == null || loc.getWorld() == null || player == null) {
            return;
        }
        long now = System.currentTimeMillis();
        String key = coordKey(loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        recentRedstoneActions.put(key, new RecentRedstoneAction(
                player.getUniqueId(), player.getName(),
                loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), now
        ));
        if (entityExplosionTriggers.size() > 256) {
            entityExplosionTriggers.values().removeIf(ExplosionTrigger::isExpiredForEntity);
        }
    }

    private static boolean isExplosiveOrRedstoneDevice(Material mat) {
        return mat == Material.TNT
                || mat == Material.DISPENSER
                || mat == Material.DROPPER
                || mat == Material.PISTON
                || mat == Material.STICKY_PISTON
                || mat == Material.OBSERVER
                || mat == Material.REDSTONE_BLOCK
                || mat == Material.REDSTONE_TORCH
                || mat == Material.REDSTONE_WALL_TORCH
                || mat == Material.REDSTONE_WIRE
                || mat == Material.REPEATER
                || mat == Material.COMPARATOR
                || mat == Material.TARGET
                || mat == Material.DAYLIGHT_DETECTOR
                || mat == Material.LEVER
                || isRedstoneTriggerBlock(mat);
    }

    private static boolean isRedstonePowerSource(Material mat) {
        return mat == Material.REDSTONE_BLOCK
                || mat == Material.REDSTONE_TORCH
                || mat == Material.REDSTONE_WALL_TORCH
                || mat == Material.LEVER
                || mat == Material.DAYLIGHT_DETECTOR
                || mat.name().endsWith("_BUTTON")
                || mat.name().endsWith("_PRESSURE_PLATE");
    }

    private static boolean isRedstoneTriggerBlock(Material mat) {
        String name = mat.name();
        return mat == Material.LEVER
                || mat == Material.REPEATER
                || mat == Material.COMPARATOR
                || mat == Material.TARGET
                || mat == Material.DAYLIGHT_DETECTOR
                || mat == Material.TRIPWIRE
                || mat == Material.NOTE_BLOCK
                || mat == Material.LECTERN
                || mat == Material.TNT
                || name.endsWith("_BUTTON")
                || name.endsWith("_PRESSURE_PLATE");
    }

    // --- Interactive Camera Control GUI & Recent Logs Viewer (Shift + Right-Click) ---

    private static final int GUI_SLOT_STATUS = 4;
    private static final int GUI_SLOT_UPGRADE = 11;
    private static final int GUI_SLOT_RENAME = 13;
    private static final int GUI_SLOT_LOGS = 15;
    private static final int GUI_SLOT_ALERTS = 20;
    private static final int GUI_SLOT_ENTRY_NOTICE = 22;
    private static final int GUI_SLOT_REMOVE = 24;
    private static final int GUI_SLOT_GUIDE = 29;
    private static final int GUI_SLOT_CLOSE = 31;

    private static final int LOGS_SLOT_REFRESH = 29;
    private static final int LOGS_SLOT_BACK = 31;
    private static final int LOGS_SLOT_CLEAR = 33;

    public void openCameraGui(Player player, CameraRecord cam) {
        openCameraGui(player, cam, false);
    }

    public void openCameraLogsGui(Player player, CameraRecord cam) {
        openCameraLogsGui(player, cam, false);
    }

    private void openCameraGui(Player player, CameraRecord cam, boolean confirmRemove) {
        if (player == null || cam == null) {
            return;
        }
        if (!isGroupMember(cam, player.getUniqueId())) {
            sendThrottledActionBar(player, "camera.gui-not-member");
            return;
        }
        if (camerasById.get(cam.getId()) != cam) {
            return;
        }

        String lang = plugin.getMessageManager().resolveLanguage(player);
        Component title = plugin.getMessageManager().getForLang(lang, "camera.gui-title",
                "{id}", cam.getId(),
                "{camera}", formatSafeDisplayName(cam),
                "{tier}", String.valueOf(cam.getTier()));

        CameraGuiHolder holder = new CameraGuiHolder(cam.getId(), confirmRemove);
        Inventory gui = Bukkit.createInventory(holder, 36, title);

        ItemStack border = createFillerPane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack midFiller = createFillerPane(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < 36; i++) {
            gui.setItem(i, (i < 9 || i >= 27) ? border : midFiller);
        }

        gui.setItem(GUI_SLOT_STATUS, buildStatusGuiItem(cam, lang));
        gui.setItem(GUI_SLOT_UPGRADE, buildUpgradeGuiItem(player, cam, lang));
        gui.setItem(GUI_SLOT_RENAME, buildRenameGuiItem(cam, lang));
        gui.setItem(GUI_SLOT_LOGS, buildLogsPreviewGuiItem(cam, lang));
        gui.setItem(GUI_SLOT_ALERTS, buildAlertsGuiItem(cam, lang));
        gui.setItem(GUI_SLOT_ENTRY_NOTICE, buildEntryNoticeGuiItem(cam, lang));
        gui.setItem(GUI_SLOT_REMOVE, buildRemoveGuiItem(player, cam, lang, confirmRemove));
        gui.setItem(GUI_SLOT_GUIDE, buildGuideGuiItem(cam, lang));
        gui.setItem(GUI_SLOT_CLOSE, buildCloseGuiItem(lang));

        player.openInventory(gui);
    }

    private void openCameraLogsGui(Player player, CameraRecord cam, boolean confirmClear) {
        if (player == null || cam == null) {
            return;
        }
        if (!isGroupMember(cam, player.getUniqueId())) {
            sendThrottledActionBar(player, "camera.gui-not-member");
            return;
        }
        if (camerasById.get(cam.getId()) != cam) {
            return;
        }

        String lang = plugin.getMessageManager().resolveLanguage(player);
        List<CameraLogEntry> logs = cam.getRecentLogs();
        Component title = plugin.getMessageManager().getForLang(lang, "camera.gui-logs-title",
                "{id}", cam.getId(),
                "{camera}", formatSafeDisplayName(cam),
                "{count}", String.valueOf(logs.size()),
                "{max}", String.valueOf(MAX_CAMERA_LOGS));

        CameraLogsGuiHolder holder = new CameraLogsGuiHolder(cam.getId(), confirmClear);
        Inventory gui = Bukkit.createInventory(holder, 36, title);

        ItemStack border = createFillerPane(Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 27; i < 36; i++) {
            gui.setItem(i, border);
        }

        if (logs.isEmpty()) {
            ItemStack filler = createFillerPane(Material.GRAY_STAINED_GLASS_PANE);
            for (int i = 0; i < 27; i++) {
                gui.setItem(i, filler);
            }
            gui.setItem(13, buildEmptyLogsGuiItem(lang));
        } else {
            long now = System.currentTimeMillis();
            int count = Math.min(logs.size(), 27);
            for (int i = 0; i < count; i++) {
                gui.setItem(i, buildLogEntryGuiItem(logs.get(i), lang, now));
            }
        }

        gui.setItem(LOGS_SLOT_REFRESH, buildLogsRefreshGuiItem(lang));
        gui.setItem(LOGS_SLOT_BACK, buildLogsBackGuiItem(lang));
        gui.setItem(LOGS_SLOT_CLEAR, buildLogsClearGuiItem(player, cam, lang, confirmClear, logs.isEmpty()));

        player.openInventory(gui);
    }

    private ItemStack createFillerPane(Material mat) {
        ItemStack pane = new ItemStack(mat);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.empty());
        pane.setItemMeta(meta);
        return pane;
    }

    private Component parseGuiLine(String raw) {
        return plugin.getMessageManager().parse(raw)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private List<Component> parseGuiLore(List<String> lines, String... replacements) {
        List<Component> result = new ArrayList<>(lines.size());
        for (String line : lines) {
            String formatted = line;
            for (int i = 0; i + 1 < replacements.length; i += 2) {
                formatted = formatted.replace(replacements[i], replacements[i + 1]);
            }
            result.add(parseGuiLine(formatted));
        }
        return result;
    }

    private ItemStack buildStatusGuiItem(CameraRecord cam, String lang) {
        var msg = plugin.getMessageManager();
        int maxHp = plugin.getConfigManager().getSecurityCameraTierHp(cam.getTier());
        int damageDone = getEffectiveCameraDamageHits(cam.getId(), System.currentTimeMillis());
        boolean underAttack = damageDone > 0;
        int currentHp = Math.max(1, maxHp - damageDone);
        String multStr = formatMultiplier(getEffectiveChunkMultiplier(cam));

        String statusKey;
        if (!plugin.getConfigManager().isSecurityCameraEnabled()) {
            statusKey = "camera.hologram-status-inactive";
        } else if (underAttack) {
            statusKey = "camera.hologram-status-attack";
        } else {
            statusKey = "camera.hologram-status-active";
        }
        String statusRaw = msg.getRaw(lang, statusKey);
        String alertsRaw = msg.getRaw(lang, cam.isAlertsEnabled() ? "camera.gui-state-on" : "camera.gui-state-off");
        boolean stealthActive = cam.getTier() >= 4 && cam.isHideEntryNotice();
        String entryRaw = msg.getRaw(lang, stealthActive ? "camera.gui-state-hidden" : "camera.gui-state-shown");

        Material iconMat = cam.getTier() >= 4 ? Material.NETHER_STAR : Material.CRYING_OBSIDIAN;
        ItemStack item = new ItemStack(iconMat);
        ItemMeta meta = item.getItemMeta();
        meta.setEnchantmentGlintOverride(true);
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-status-name")
                .replace("{id}", cam.getId())
                .replace("{camera}", formatSafeDisplayName(cam))));
        String nameDisplay = cam.hasCustomName()
                ? msg.escapeTags(cam.getCustomName())
                : msg.getRaw(lang, "camera.gui-name-default").replace("{id}", cam.getId());
        String defenseRaw = msg.getRaw(lang, "camera.gui-defense-lv" + cam.getTier());
        int doorHits = getRequiredBlockHits(cam, Material.OAK_DOOR);
        int containerHits = getRequiredBlockHits(cam, Material.CHEST);
        meta.lore(parseGuiLore(
                msg.getRawList(lang, "camera.gui-status-lore"),
                "{id}", cam.getId(),
                "{name}", nameDisplay,
                "{status}", statusRaw,
                "{group}", cam.getPartyName(),
                "{owner}", cam.getOwnerName(),
                "{tier}", String.valueOf(cam.getTier()),
                "{hp}", String.valueOf(currentHp),
                "{max_hp}", String.valueOf(maxHp),
                "{mult}", multStr,
                "{door_hits}", String.valueOf(doorHits),
                "{container_hits}", String.valueOf(containerHits),
                "{defense}", defenseRaw,
                "{alerts}", alertsRaw,
                "{entry_notice}", entryRaw,
                "{world}", cam.getWorld(),
                "{x}", String.valueOf(cam.getX()),
                "{y}", String.valueOf(cam.getY()),
                "{z}", String.valueOf(cam.getZ()),
                "{cx}", String.valueOf(cam.getChunkX()),
                "{cz}", String.valueOf(cam.getChunkZ())
        ));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildRenameGuiItem(CameraRecord cam, String lang) {
        var msg = plugin.getMessageManager();
        boolean named = cam.hasCustomName();
        ItemStack item = new ItemStack(Material.NAME_TAG);
        ItemMeta meta = item.getItemMeta();
        if (named) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-rename-name")));
        String currentDisplay = named
                ? msg.escapeTags(cam.getCustomName())
                : msg.getRaw(lang, "camera.gui-name-default").replace("{id}", cam.getId());
        meta.lore(parseGuiLore(
                msg.getRawList(lang, named ? "camera.gui-rename-lore-named" : "camera.gui-rename-lore-default"),
                "{id}", cam.getId(),
                "{name}", currentDisplay,
                "{max}", String.valueOf(MAX_CAMERA_NAME_LENGTH)
        ));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildUpgradeGuiItem(Player player, CameraRecord cam, String lang) {
        var msg = plugin.getMessageManager();
        int curTier = cam.getTier();
        if (curTier >= 4) {
            ItemStack item = new ItemStack(Material.NETHER_STAR);
            ItemMeta meta = item.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-upgrade-max-name")));
            meta.lore(parseGuiLore(
                    msg.getRawList(lang, "camera.gui-upgrade-max-lore"),
                    "{mult}", formatMultiplier(plugin.getConfigManager().getSecurityCameraTierMultiplier(4)),
                    "{hp}", String.valueOf(plugin.getConfigManager().getSecurityCameraTierHp(4)),
                    "{door_hits}", String.valueOf(getRequiredBlockHits(cam, Material.OAK_DOOR)),
                    "{container_hits}", String.valueOf(getRequiredBlockHits(cam, Material.CHEST))
            ));
            item.setItemMeta(meta);
            return item;
        }

        int nextTier = curTier + 1;
        Material costMat = plugin.getConfigManager().getSecurityCameraTierCostMaterial(nextTier);
        int costAmt = plugin.getConfigManager().getSecurityCameraTierCostAmount(nextTier);
        Material extraMat = plugin.getConfigManager().getSecurityCameraTierExtraCostMaterial(nextTier);
        int extraAmt = plugin.getConfigManager().getSecurityCameraTierExtraCostAmount(nextTier);
        boolean hasExtra = extraMat != null && extraAmt > 0;

        boolean creative = player.getGameMode() == GameMode.CREATIVE;
        int haveAmt = creative ? costAmt : countMaterial(player, costMat);
        int haveExtra = !hasExtra ? 0 : (creative ? extraAmt : countMaterial(player, extraMat));
        boolean enoughPrimary = (hasExtra && extraMat == costMat)
                ? haveAmt >= (costAmt + extraAmt)
                : haveAmt >= costAmt;
        boolean enoughExtra = !hasExtra || (extraMat == costMat ? enoughPrimary : haveExtra >= extraAmt);
        boolean enough = enoughPrimary && enoughExtra;

        String matName = formatMaterialName(costMat, lang);
        String extraName = hasExtra ? formatMaterialName(extraMat, lang) : "";

        ItemStack item = new ItemStack(costMat);
        ItemMeta meta = item.getItemMeta();
        if (enough) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.displayName(parseGuiLine(
                msg.getRaw(lang, "camera.gui-upgrade-name").replace("{next_tier}", String.valueOf(nextTier))
        ));

        List<Component> lore = new ArrayList<>();
        List<String> templateLines = msg.getRawList(lang, "camera.gui-upgrade-lore");
        for (int i = 0; i < templateLines.size(); i++) {
            String rendered = templateLines.get(i)
                    .replace("{next_tier}", String.valueOf(nextTier))
                    .replace("{amount}", String.valueOf(costAmt))
                    .replace("{material}", matName)
                    .replace("{have}", String.valueOf(haveAmt))
                    .replace("{have_color}", enoughPrimary ? "<#86efac>" : "<#fca5a5>")
                    .replace("{cur_mult}", formatMultiplier(plugin.getConfigManager().getSecurityCameraTierMultiplier(curTier)))
                    .replace("{next_mult}", formatMultiplier(plugin.getConfigManager().getSecurityCameraTierMultiplier(nextTier)))
                    .replace("{cur_hp}", String.valueOf(plugin.getConfigManager().getSecurityCameraTierHp(curTier)))
                    .replace("{next_hp}", String.valueOf(plugin.getConfigManager().getSecurityCameraTierHp(nextTier)));
            lore.add(parseGuiLine(rendered));
            if (i == 0 && hasExtra) {
                String extraLine = msg.getRaw(lang, "camera.gui-upgrade-extra-line")
                        .replace("{amount}", String.valueOf(extraAmt))
                        .replace("{material}", extraName)
                        .replace("{have}", String.valueOf(haveExtra))
                        .replace("{have_color}", enoughExtra ? "<#86efac>" : "<#fca5a5>");
                lore.add(parseGuiLine(extraLine));
            }
        }
        if (nextTier == 2) {
            lore.add(parseGuiLine(msg.getRaw(lang, "camera.gui-upgrade-lv2-bonus")));
        } else if (nextTier == 3) {
            lore.add(parseGuiLine(msg.getRaw(lang, "camera.gui-upgrade-lv3-bonus")));
        } else if (nextTier == 4) {
            lore.add(parseGuiLine(msg.getRaw(lang, "camera.gui-upgrade-lv4-bonus")));
        }
        lore.add(Component.empty());
        String missingLabel;
        if (!enoughPrimary && !enoughExtra && hasExtra) {
            missingLabel = matName + " & " + extraName;
        } else if (!enoughPrimary) {
            missingLabel = matName;
        } else {
            missingLabel = extraName;
        }
        String actionLine = enough
                ? msg.getRaw(lang, "camera.gui-upgrade-click")
                : msg.getRaw(lang, "camera.gui-upgrade-missing").replace("{material}", missingLabel);
        lore.add(parseGuiLine(actionLine));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildAlertsGuiItem(CameraRecord cam, String lang) {
        var msg = plugin.getMessageManager();
        boolean on = cam.isAlertsEnabled();
        ItemStack item = new ItemStack(on ? Material.BELL : Material.GRAY_DYE);
        ItemMeta meta = item.getItemMeta();
        if (on) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-alerts-name")));
        meta.lore(parseGuiLore(msg.getRawList(lang, on ? "camera.gui-alerts-lore-on" : "camera.gui-alerts-lore-off")));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildEntryNoticeGuiItem(CameraRecord cam, String lang) {
        var msg = plugin.getMessageManager();
        if (cam.getTier() < 4) {
            ItemStack item = new ItemStack(Material.BARRIER);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-entry-name")));
            meta.lore(parseGuiLore(msg.getRawList(lang, "camera.gui-entry-lore-locked")));
            item.setItemMeta(meta);
            return item;
        }
        boolean hidden = cam.isHideEntryNotice();
        ItemStack item = new ItemStack(hidden ? Material.ENDER_EYE : Material.SPYGLASS);
        ItemMeta meta = item.getItemMeta();
        if (hidden) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-entry-name")));
        meta.lore(parseGuiLore(msg.getRawList(lang, hidden ? "camera.gui-entry-lore-hidden" : "camera.gui-entry-lore-shown")));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildRemoveGuiItem(Player player, CameraRecord cam, String lang, boolean confirmRemove) {
        var msg = plugin.getMessageManager();
        if (!canRemoveCameraViaGui(player, cam)) {
            ItemStack item = new ItemStack(Material.RED_STAINED_GLASS_PANE);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-remove-denied-name")));
            meta.lore(parseGuiLore(
                    msg.getRawList(lang, "camera.gui-remove-denied-lore"),
                    "{owner}", cam.getOwnerName()
            ));
            item.setItemMeta(meta);
            return item;
        }
        if (confirmRemove) {
            ItemStack item = new ItemStack(Material.RED_CONCRETE);
            ItemMeta meta = item.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-remove-confirm-name")));
            meta.lore(parseGuiLore(
                    msg.getRawList(lang, "camera.gui-remove-confirm-lore"),
                    "{id}", cam.getId(),
                    "{camera}", formatSafeDisplayLabel(cam),
                    "{tier}", String.valueOf(cam.getTier())
            ));
            item.setItemMeta(meta);
            return item;
        }
        ItemStack item = new ItemStack(Material.DIAMOND_PICKAXE);
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-remove-name")));
        meta.lore(parseGuiLore(
                msg.getRawList(lang, "camera.gui-remove-lore"),
                "{tier}", String.valueOf(cam.getTier())
        ));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildGuideGuiItem(CameraRecord cam, String lang) {
        var msg = plugin.getMessageManager();
        ItemStack item = new ItemStack(Material.KNOWLEDGE_BOOK);
        ItemMeta meta = item.getItemMeta();
        meta.setEnchantmentGlintOverride(true);
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-guide-name")));
        meta.lore(parseGuiLore(
                msg.getRawList(lang, "camera.gui-guide-lore"),
                "{tier}", String.valueOf(cam.getTier()),
                "{door_hits}", String.valueOf(getRequiredBlockHits(cam, Material.OAK_DOOR)),
                "{container_hits}", String.valueOf(getRequiredBlockHits(cam, Material.CHEST))
        ));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildCameraGuideBook(CameraRecord cam, String lang) {
        boolean zh = "zh".equalsIgnoreCase(lang);
        var msg = plugin.getMessageManager();
        var cfg = plugin.getConfigManager();

        int tier = cam.getTier();
        int maxHp = cfg.getSecurityCameraTierHp(tier);
        int damageDone = getEffectiveCameraDamageHits(cam.getId(), System.currentTimeMillis());
        int curHp = Math.max(1, maxHp - damageDone);
        String mult = formatMultiplier(getEffectiveChunkMultiplier(cam));
        int softHits = getRequiredBlockHits(cam, Material.OAK_PLANKS);
        int masonryHits = getRequiredBlockHits(cam, Material.STONE_BRICKS);
        int containerHits = getRequiredBlockHits(cam, Material.CHEST);
        int bunkerHits = getRequiredBlockHits(cam, Material.OBSIDIAN);
        int doorHits = getRequiredBlockHits(cam, Material.OAK_DOOR);
        int metalDoorHits = getRequiredBlockHits(cam, Material.IRON_DOOR);
        int lv2Glow = cfg.getSecurityCameraDefenseLv2GlowingSeconds();
        int maxDoors = cfg.getSecurityCameraMaxConnectedDoors();
        long regenDelaySec = Math.max(0L, cfg.getSecurityCameraRegenDelayMs() / 1000L);
        long decayDays = Math.max(1L, cfg.getSecurityCameraDecayInactiveMs() / 86_400_000L);
        String rawName = cam.getDisplayName();
        if (rawName.length() > 16) {
            rawName = rawName.substring(0, 15) + "…";
        }
        String camName = msg.escapeTags(rawName);

        String div = "<#cbd5e1><strikethrough>                      </strikethrough></#cbd5e1>";
        String on = "<#15803d><bold>✔</bold></#15803d>";
        String off = "<#94a3b8>○</#94a3b8>";
        String t1 = on;
        String t2 = tier >= 2 ? on : off;
        String t3 = tier >= 3 ? on : off;
        String t4 = tier >= 4 ? on : off;

        List<String> rawPages = zh
                ? List.of(
                        "<#b45309><bold>✦ 监控说明手册</bold></#b45309>\n" + div + "\n"
                                + "<#334155>监控:</#334155> <#0f172a><bold>" + camName + "</bold></#0f172a>\n"
                                + "<#334155>等级:</#334155> <#b45309><bold>Lv." + tier + "/4</bold></#b45309> <#475569>(" + mult + "x)</#475569>\n"
                                + "<#334155>耐久:</#334155> <#0f172a><bold>" + curHp + "/" + maxHp + "</bold> 次</#0f172a>\n"
                                + "<#1d4ed8><bold>▪ 当前破拆次数</bold></#1d4ed8>\n"
                                + "<#1e293b>• 木头/泥土: <bold>" + softHits + "</bold> 次\n"
                                + "• 石头/砖块: <bold>" + masonryHits + "</bold> 次\n"
                                + "• 容器/箱子: <bold>" + containerHits + "</bold> 次\n"
                                + "• 黑曜石: <bold>" + bunkerHits + "</bold> 次\n"
                                + "• 木门: <bold>" + doorHits + "</bold> 次\n"
                                + "• 铁/铜门: <bold>" + metalDoorHits + "</bold> 次</#1e293b>",

                        "<#15803d><bold>✔ 监控能做什么</bold></#15803d>\n" + div + "\n"
                                + "<#1e293b>• 锁定箱子、熔炉、潜影盒、大门与开关。\n"
                                + "• 防止漏斗与矿车偷物。\n"
                                + "• 阻止外人倒岩浆、跨界水流及活塞破坏。\n"
                                + "• 削弱 TNT 爆炸与火焰。\n"
                                + "• 游戏内与 Discord 警报并保存日志。</#1e293b>",

                        "<#b91c1c><bold>✖ 监控不能做什么</bold></#b91c1c>\n" + div + "\n"
                                + "<#1e293b>• <bold>不是无敌保护！</bold>外人仍可挖掘或用 TNT 强拆墙壁、大门和上锁箱。\n"
                                + "• 不禁止区块内 PvP 或刷怪。\n"
                                + "• 外人可放 TNT 与垫脚方块（1下即破）。\n"
                                + "• 不锁定个人末影箱。</#1e293b>",

                        "<#7c3aed><bold>★ 等级陷阱</bold></#7c3aed>\n" + div + "\n"
                                + "<#475569>每个区块触发一次：</#475569>\n"
                                + "<#1e293b>" + t1 + " <bold>Lv.1:</bold> 门箱锁与强化门\n"
                                + t2 + " <bold>Lv.2:</bold> 探照灯发光 " + lv2Glow + "秒\n"
                                + t3 + " <bold>Lv.3:</bold> 失明+挖掘疲劳 I\n"
                                + t4 + " <bold>Lv.4:</bold> 堡垒封锁、警报声与隐蔽领地模式</#1e293b>",

                        "<#1d4ed8><bold>▪ 注意事项</bold></#1d4ed8>\n" + div + "\n"
                                + "<#1e293b>• 队友与盟友不受门箱锁与陷阱影响。\n"
                                + "• 最多 " + maxDoors + " 扇相邻门享满额门耐久。\n"
                                + "• 脱战 " + regenDelaySec + " 秒后方块与监控缓慢回血。\n"
                                + "• 全队 " + decayDays + " 天未上线领地过期。\n"
                                + "• 退队会拆毁个人监控。</#1e293b>"
                )
                : List.of(
                        "<#b45309><bold>✦ Camera Guide</bold></#b45309>\n" + div + "\n"
                                + "<#334155>Cam:</#334155> <#0f172a><bold>" + camName + "</bold></#0f172a>\n"
                                + "<#334155>Tier:</#334155> <#b45309><bold>Lv." + tier + "/4</bold></#b45309> <#475569>(" + mult + "x)</#475569>\n"
                                + "<#334155>HP:</#334155> <#0f172a><bold>" + curHp + "/" + maxHp + "</bold> hits</#0f172a>\n"
                                + "<#1d4ed8><bold>▪ Armor (Hits)</bold></#1d4ed8>\n"
                                + "<#1e293b>• Soft/Wood: <bold>" + softHits + "</bold>\n"
                                + "• Stone/Brick: <bold>" + masonryHits + "</bold>\n"
                                + "• Containers: <bold>" + containerHits + "</bold>\n"
                                + "• Obsidian: <bold>" + bunkerHits + "</bold>\n"
                                + "• Wood Door: <bold>" + doorHits + "</bold>\n"
                                + "• Metal Door: <bold>" + metalDoorHits + "</bold></#1e293b>",

                        "<#15803d><bold>✔ What It DOES</bold></#15803d>\n" + div + "\n"
                                + "<#1e293b>• Locks chests, doors, gates & switches.\n"
                                + "• Stops hopper & cart theft.\n"
                                + "• Blocks lava, water & pistons.\n"
                                + "• Weakens TNT & fire.\n"
                                + "• Game + Discord alerts & raid logs.</#1e293b>",

                        "<#b91c1c><bold>✖ Not Protected</bold></#b91c1c>\n" + div + "\n"
                                + "<#1e293b>• <bold>NOT invincible!</bold> Raiders can mine or TNT walls, doors & chests.\n"
                                + "• PvP & mobs still work.\n"
                                + "• Raiders can place TNT & blocks (1 hit).\n"
                                + "• Ender Chests stay open.</#1e293b>",

                        "<#7c3aed><bold>★ Tier Traps</bold></#7c3aed>\n" + div + "\n"
                                + "<#475569>Triggers 1x/chunk:</#475569>\n"
                                + "<#1e293b>" + t1 + " <bold>Lv.1:</bold> Locks & Doors\n"
                                + t2 + " <bold>Lv.2:</bold> Glow (" + lv2Glow + "s)\n"
                                + t3 + " <bold>Lv.3:</bold> Blind & Fatigue I\n"
                                + t4 + " <bold>Lv.4:</bold> Lockdown, Siren & Stealth Mode</#1e293b>",

                        "<#1d4ed8><bold>▪ Good to Know</bold></#1d4ed8>\n" + div + "\n"
                                + "<#1e293b>• Party/allies bypass locks & traps.\n"
                                + "• Max " + maxDoors + " touching doors get full armor.\n"
                                + "• Regens after " + regenDelaySec + "s idle.\n"
                                + "• " + decayDays + "d offline = decay.\n"
                                + "• Leave party = cams drop.</#1e293b>"
                );

        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        if (meta != null) {
            meta.title(Component.text(zh ? "监控功能说明手册" : "Camera Handbook"));
            meta.author(Component.text("Shifts"));
            meta.setGeneration(BookMeta.Generation.ORIGINAL);
            List<Component> pages = new ArrayList<>(rawPages.size());
            for (String raw : rawPages) {
                pages.add(msg.parse(raw));
            }
            meta.pages(pages);
            book.setItemMeta(meta);
        }
        return book;
    }

    private ItemStack buildCloseGuiItem(String lang) {
        ItemStack item = new ItemStack(Material.DARK_OAK_DOOR);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(parseGuiLine(plugin.getMessageManager().getRaw(lang, "camera.gui-close-name")));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildLogsPreviewGuiItem(CameraRecord cam, String lang) {
        var msg = plugin.getMessageManager();
        List<CameraLogEntry> logs = cam.getRecentLogs();
        ItemStack item = new ItemStack(logs.isEmpty() ? Material.BOOK : Material.WRITABLE_BOOK);
        ItemMeta meta = item.getItemMeta();
        if (!logs.isEmpty()) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.displayName(parseGuiLine(
                msg.getRaw(lang, "camera.gui-logs-btn-name")
                        .replace("{count}", String.valueOf(logs.size()))
        ));

        List<Component> lore = new ArrayList<>();
        if (logs.isEmpty()) {
            lore.addAll(parseGuiLore(msg.getRawList(lang, "camera.gui-logs-btn-empty")));
        } else {
            long now = System.currentTimeMillis();
            int previewCount = Math.min(logs.size(), 5);
            String previewTemplate = msg.getRaw(lang, "camera.gui-logs-preview-line");
            for (int i = 0; i < previewCount; i++) {
                CameraLogEntry entry = logs.get(i);
                String actionLabel = getLogTypeShortLabel(entry.type(), lang);
                String detailSuffix = entry.detail() != null && !entry.detail().isBlank()
                        ? " (" + truncateLogDetail(entry.detail(), 22) + ")"
                        : "";
                String line = previewTemplate
                        .replace("{ago}", formatRelativeTime(now - entry.timestamp(), lang))
                        .replace("{player}", entry.actorName())
                        .replace("{action}", actionLabel)
                        .replace("{detail}", detailSuffix);
                lore.add(parseGuiLine(line));
            }
            if (logs.size() > previewCount) {
                lore.add(parseGuiLine(
                        msg.getRaw(lang, "camera.gui-logs-preview-more")
                                .replace("{more}", String.valueOf(logs.size() - previewCount))
                ));
            }
            lore.add(Component.empty());
            lore.add(parseGuiLine(
                    msg.getRaw(lang, "camera.gui-logs-btn-click")
                            .replace("{count}", String.valueOf(logs.size()))
            ));
        }
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildEmptyLogsGuiItem(String lang) {
        var msg = plugin.getMessageManager();
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-logs-empty-name")));
        meta.lore(parseGuiLore(msg.getRawList(lang, "camera.gui-logs-empty-lore")));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildLogEntryGuiItem(CameraLogEntry entry, String lang, long now) {
        var msg = plugin.getMessageManager();
        Material icon = switch (entry.type()) {
            case ENTRY -> Material.COMPASS;
            case BREAK -> Material.IRON_PICKAXE;
            case PLACE -> Material.BRICKS;
            case CONTAINER -> Material.CHEST;
            case EXPLOSION -> Material.TNT;
            case CAMERA_DAMAGED -> Material.DAMAGED_ANVIL;
            default -> Material.PAPER;
        };
        ItemStack item = new ItemStack(icon);
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        if (entry.type() == AlertType.CAMERA_DAMAGED || entry.type() == AlertType.EXPLOSION) {
            meta.setEnchantmentGlintOverride(true);
        }

        String titleTemplate = msg.getRaw(lang, "camera.gui-log-type-" + entry.type().name().toLowerCase(Locale.ROOT));
        meta.displayName(parseGuiLine(titleTemplate.replace("{player}", entry.actorName())));

        String ago = formatRelativeTime(now - entry.timestamp(), lang);
        String exact = Instant.ofEpochMilli(entry.timestamp())
                .atZone(plugin.getConfigManager().getTimezone())
                .format(LOG_TIME_FMT);

        List<Component> lore = new ArrayList<>();
        lore.add(parseGuiLine(msg.getRaw(lang, "camera.gui-log-lore-player").replace("{player}", entry.actorName())));
        if (entry.detail() != null && !entry.detail().isBlank()) {
            lore.add(parseGuiLine(msg.getRaw(lang, "camera.gui-log-lore-detail").replace("{detail}", entry.detail())));
        }
        lore.add(parseGuiLine(
                msg.getRaw(lang, "camera.gui-log-lore-location")
                        .replace("{x}", String.valueOf(entry.x()))
                        .replace("{y}", String.valueOf(entry.y()))
                        .replace("{z}", String.valueOf(entry.z()))
        ));
        lore.add(parseGuiLine(
                msg.getRaw(lang, "camera.gui-log-lore-time")
                        .replace("{ago}", ago)
                        .replace("{exact}", exact)
        ));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildLogsRefreshGuiItem(String lang) {
        var msg = plugin.getMessageManager();
        ItemStack item = new ItemStack(Material.CLOCK);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-logs-refresh-name")));
        meta.lore(parseGuiLore(msg.getRawList(lang, "camera.gui-logs-refresh-lore")));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildLogsBackGuiItem(String lang) {
        var msg = plugin.getMessageManager();
        ItemStack item = new ItemStack(Material.ARROW);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-logs-back-name")));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildLogsClearGuiItem(Player player, CameraRecord cam, String lang,
                                            boolean confirmClear, boolean empty) {
        var msg = plugin.getMessageManager();
        if (empty) {
            ItemStack item = new ItemStack(Material.GRAY_DYE);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-logs-clear-empty-name")));
            item.setItemMeta(meta);
            return item;
        }
        if (!canRemoveCameraViaGui(player, cam)) {
            ItemStack item = new ItemStack(Material.RED_STAINED_GLASS_PANE);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-logs-clear-denied-name")));
            meta.lore(parseGuiLore(msg.getRawList(lang, "camera.gui-logs-clear-denied-lore"), "{owner}", cam.getOwnerName()));
            item.setItemMeta(meta);
            return item;
        }
        if (confirmClear) {
            ItemStack item = new ItemStack(Material.RED_CONCRETE);
            ItemMeta meta = item.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-logs-clear-confirm-name")));
            meta.lore(parseGuiLore(msg.getRawList(lang, "camera.gui-logs-clear-confirm-lore")));
            item.setItemMeta(meta);
            return item;
        }
        ItemStack item = new ItemStack(Material.BRUSH);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(parseGuiLine(msg.getRaw(lang, "camera.gui-logs-clear-name")));
        meta.lore(parseGuiLore(msg.getRawList(lang, "camera.gui-logs-clear-lore")));
        item.setItemMeta(meta);
        return item;
    }

    private String getLogTypeShortLabel(AlertType type, String lang) {
        boolean zh = "zh".equalsIgnoreCase(lang);
        return switch (type) {
            case ENTRY -> zh ? "进入领地" : "entered";
            case BREAK -> zh ? "破坏" : "broke";
            case PLACE -> zh ? "放置" : "placed";
            case CONTAINER -> zh ? "打开" : "opened";
            case EXPLOSION -> zh ? "爆炸" : "explosion";
            case CAMERA_DAMAGED -> zh ? "攻击监控" : "hit camera";
            default -> type.name().toLowerCase(Locale.ROOT);
        };
    }

    private static String truncateLogDetail(String detail, int maxLen) {
        if (detail == null || detail.length() <= maxLen) {
            return detail == null ? "" : detail;
        }
        return detail.substring(0, maxLen - 1) + "…";
    }

    private static String formatRelativeTime(long elapsedMs, String lang) {
        boolean zh = "zh".equalsIgnoreCase(lang);
        long secs = Math.max(0L, elapsedMs / 1000L);
        if (secs < 10L) {
            return zh ? "刚刚" : "Just now";
        }
        if (secs < 60L) {
            return zh ? (secs + "秒前") : (secs + "s ago");
        }
        long mins = secs / 60L;
        if (mins < 60L) {
            return zh ? (mins + "分钟前") : (mins + "m ago");
        }
        long hours = mins / 60L;
        if (hours < 24L) {
            long remMins = mins % 60L;
            if (remMins == 0L) {
                return zh ? (hours + "小时前") : (hours + "h ago");
            }
            return zh ? (hours + "小时" + remMins + "分前") : (hours + "h " + remMins + "m ago");
        }
        long days = hours / 24L;
        return zh ? (days + "天前") : (days + "d ago");
    }

    private boolean canRemoveCameraViaGui(Player player, CameraRecord cam) {
        return cam.getOwnerUuid().equals(player.getUniqueId())
                || McMmoPartyHelper.isPartyLeader(player.getUniqueId(), cam.getPartyName());
    }

    private int countMaterial(Player player, Material mat) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.getType() == mat) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private void closeCameraGuisFor(String cameraId) {
        if (cameraId == null) {
            return;
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            InventoryHolder holder = online.getOpenInventory().getTopInventory().getHolder();
            if (holder instanceof CameraGuiHolder camHolder && cameraId.equals(camHolder.cameraId())) {
                online.closeInventory();
            } else if (holder instanceof CameraLogsGuiHolder logsHolder && cameraId.equals(logsHolder.cameraId())) {
                online.closeInventory();
            }
        }
    }

    private void handleGuiRemoveCamera(Player player, CameraRecord cam) {
        if (camerasById.get(cam.getId()) != cam) {
            player.closeInventory();
            return;
        }
        if (!canRemoveCameraViaGui(player, cam)) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            sendThrottledActionBar(player, "camera.gui-remove-denied-msg",
                    "{owner}", cam.getOwnerName(),
                    "{id}", cam.getId(),
                    "{camera}", formatSafeDisplayLabel(cam));
            return;
        }

        Location loc = cam.toLocation();
        if (loc != null && loc.getWorld() != null) {
            loc.getWorld().getChunkAt(cam.getChunkX(), cam.getChunkZ());
        }
        clearCameraBlockIfLoaded(cam, false);
        unregisterCamera(cam);
        plugin.getDataManager().save();

        if (player.getGameMode() != GameMode.CREATIVE) {
            String lang = plugin.getMessageManager().resolveLanguage(player);
            ItemStack returned = createCameraItem(lang, cam.getTier(), cam.getCustomName());
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(returned);
            for (ItemStack leftover : overflow.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), leftover);
            }
        }

        player.playSound(loc != null ? loc : player.getLocation(), Sound.BLOCK_STONE_BREAK, 0.9f, 1.0f);
        plugin.getMessageManager().sendActionBar(player, "camera.picked-up",
                "{id}", cam.getId(),
                "{camera}", formatSafeDisplayLabel(cam));
        dispatchGroupAlert(
                cam,
                player.getName(),
                AlertType.CAMERA_REMOVED,
                cam.getDisplayLabel() + " (GUI)",
                loc != null ? loc : player.getLocation(),
                null
        );
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCameraGuiClick(InventoryClickEvent event) {
        InventoryHolder rawHolder = event.getView().getTopInventory().getHolder();
        if (rawHolder instanceof CameraLogsGuiHolder logsHolder) {
            handleCameraLogsGuiClick(event, logsHolder);
            return;
        }
        if (!(rawHolder instanceof CameraGuiHolder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }

        CameraRecord cam = camerasById.get(holder.cameraId());
        if (cam == null || !isGroupMember(cam, player.getUniqueId())) {
            player.closeInventory();
            return;
        }

        int slot = event.getSlot();
        String camLabel = formatSafeDisplayLabel(cam);
        switch (slot) {
            case GUI_SLOT_UPGRADE -> {
                if (tryUpgradeCamera(player, cam)) {
                    openCameraGui(player, cam, false);
                } else {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                }
            }
            case GUI_SLOT_RENAME -> {
                if (event.isRightClick() && cam.hasCustomName()) {
                    renameCamera(player, cam, null);
                    openCameraGui(player, cam, false);
                } else {
                    beginChatRename(player, cam);
                }
            }
            case GUI_SLOT_LOGS -> {
                player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 1.1f);
                openCameraLogsGui(player, cam, false);
            }
            case GUI_SLOT_ALERTS -> {
                boolean next = !cam.isAlertsEnabled();
                cam.setAlertsEnabled(next);
                saveCameraRecord(cam);
                plugin.getDataManager().save();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, next ? 1.3f : 0.85f);
                plugin.getMessageManager().sendActionBar(
                        player,
                        next ? "camera.gui-alerts-toggled-on" : "camera.gui-alerts-toggled-off",
                        "{id}", cam.getId(),
                        "{camera}", camLabel
                );
                openCameraGui(player, cam, false);
            }
            case GUI_SLOT_ENTRY_NOTICE -> {
                if (cam.getTier() < 4) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    plugin.getMessageManager().sendActionBar(player, "camera.gui-entry-locked-msg",
                            "{id}", cam.getId(),
                            "{camera}", camLabel);
                    return;
                }
                boolean nextHide = !cam.isHideEntryNotice();
                cam.setHideEntryNotice(nextHide);
                saveCameraRecord(cam);
                plugin.getDataManager().save();
                player.playSound(
                        player.getLocation(),
                        nextHide ? Sound.BLOCK_AMETHYST_BLOCK_CHIME : Sound.UI_BUTTON_CLICK,
                        0.9f,
                        nextHide ? 1.25f : 1.0f
                );
                plugin.getMessageManager().sendActionBar(
                        player,
                        nextHide ? "camera.gui-entry-toggled-hidden" : "camera.gui-entry-toggled-shown",
                        "{id}", cam.getId(),
                        "{camera}", camLabel
                );
                refreshTerritoryHudForChunk(cam.getWorld(), cam.getChunkX(), cam.getChunkZ());
                openCameraGui(player, cam, false);
            }
            case GUI_SLOT_REMOVE -> {
                if (!canRemoveCameraViaGui(player, cam)) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    plugin.getMessageManager().sendActionBar(player, "camera.gui-remove-denied-msg",
                            "{owner}", cam.getOwnerName(),
                            "{id}", cam.getId(),
                            "{camera}", camLabel);
                    return;
                }
                if (!holder.confirmRemove()) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 0.9f);
                    openCameraGui(player, cam, true);
                } else {
                    handleGuiRemoveCamera(player, cam);
                }
            }
            case GUI_SLOT_GUIDE -> {
                String lang = plugin.getMessageManager().resolveLanguage(player);
                player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 1.15f);
                player.closeInventory();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        player.openBook(buildCameraGuideBook(cam, lang));
                    }
                });
            }
            case GUI_SLOT_CLOSE -> {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.0f);
                player.closeInventory();
            }
            default -> {
                // Any other click resets remove confirmation if active
                if (holder.confirmRemove()) {
                    openCameraGui(player, cam, false);
                }
            }
        }
    }

    private void handleCameraLogsGuiClick(InventoryClickEvent event, CameraLogsGuiHolder holder) {
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        CameraRecord cam = camerasById.get(holder.cameraId());
        if (cam == null || !isGroupMember(cam, player.getUniqueId())) {
            player.closeInventory();
            return;
        }

        int slot = event.getSlot();
        switch (slot) {
            case LOGS_SLOT_REFRESH -> {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.75f, 1.2f);
                openCameraLogsGui(player, cam, false);
            }
            case LOGS_SLOT_BACK -> {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.75f, 0.95f);
                openCameraGui(player, cam, false);
            }
            case LOGS_SLOT_CLEAR -> {
                if (cam.getRecentLogs().isEmpty()) {
                    return;
                }
                if (!canRemoveCameraViaGui(player, cam)) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    plugin.getMessageManager().sendActionBar(player, "camera.gui-logs-clear-denied-msg",
                            "{owner}", cam.getOwnerName(),
                            "{id}", cam.getId(),
                            "{camera}", formatSafeDisplayLabel(cam));
                    return;
                }
                if (!holder.confirmClear()) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 0.9f);
                    openCameraLogsGui(player, cam, true);
                } else {
                    cam.clearRecentLogs();
                    plugin.getDataManager().setSecurityCameraLogs(cam.getId(), Collections.emptyList());
                    logsDirty = false;
                    plugin.getDataManager().save();
                    player.playSound(player.getLocation(), Sound.ITEM_BRUSH_BRUSHING_GENERIC, 0.9f, 1.1f);
                    plugin.getMessageManager().sendActionBar(player, "camera.gui-logs-cleared",
                            "{id}", cam.getId(),
                            "{camera}", formatSafeDisplayLabel(cam));
                    openCameraLogsGui(player, cam, false);
                }
            }
            default -> {
                if (holder.confirmClear()) {
                    openCameraLogsGui(player, cam, false);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCameraGuiDrag(InventoryDragEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (holder instanceof CameraGuiHolder || holder instanceof CameraLogsGuiHolder) {
            event.setCancelled(true);
        }
    }

    private static final class CameraGuiHolder implements InventoryHolder {
        private final String cameraId;
        private final boolean confirmRemove;

        private CameraGuiHolder(String cameraId, boolean confirmRemove) {
            this.cameraId = cameraId;
            this.confirmRemove = confirmRemove;
        }

        private String cameraId() {
            return cameraId;
        }

        private boolean confirmRemove() {
            return confirmRemove;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return Bukkit.createInventory(this, 36);
        }
    }

    private static final class CameraLogsGuiHolder implements InventoryHolder {
        private final String cameraId;
        private final boolean confirmClear;

        private CameraLogsGuiHolder(String cameraId, boolean confirmClear) {
            this.cameraId = cameraId;
            this.confirmClear = confirmClear;
        }

        private String cameraId() {
            return cameraId;
        }

        private boolean confirmClear() {
            return confirmClear;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return Bukkit.createInventory(this, 36);
        }
    }
}
