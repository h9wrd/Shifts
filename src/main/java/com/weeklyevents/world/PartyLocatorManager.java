package com.weeklyevents.world;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.hooks.PacketEventsWaypointBridge;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Party-Only Vanilla Locator Bar:
 * Keeps gamerule locator_bar=false so strangers never leak in protocol traffic, while streaming
 * native Minecraft 26.3 WAYPOINT packets exclusively for online mcMMO party members in the same
 * dimension (always visible to teammates, even while sneaking or invisible).
 */
public class PartyLocatorManager implements Listener {
    private static final long SYNC_INTERVAL_TICKS = 10L; // 0.5s smooth updates

    private record TrackedPos(String worldName, int x, int y, int z) {
    }

    private final ShiftsPlugin plugin;
    private final PacketEventsWaypointBridge bridge;
    // viewerUuid -> (targetUuid -> last sent position)
    private final Map<UUID, Map<UUID, TrackedPos>> trackedByViewer = new ConcurrentHashMap<>();
    private BukkitTask syncTask;

    public PartyLocatorManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.bridge = new PacketEventsWaypointBridge();
    }

    public boolean isAvailable() {
        return bridge.isAvailable() && McMmoPartyHelper.isMcMmoEnabled();
    }

    public void initialize() {
        if (syncTask != null) {
            syncTask.cancel();
        }
        syncTask = Bukkit.getScheduler().runTaskTimer(plugin, this::syncAllViewers, 20L, SYNC_INTERVAL_TICKS);
        if (bridge.isAvailable()) {
            plugin.getLogger().info("Party-Only Locator Bar active (PacketEvents WAYPOINT bridge).");
        }
    }

    public void shutdown() {
        if (syncTask != null) {
            syncTask.cancel();
            syncTask = null;
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            clearViewer(online);
        }
        trackedByViewer.clear();
    }

    public void refreshAllSoon() {
        if (!plugin.isEnabled()) return;
        Bukkit.getScheduler().runTaskLater(plugin, this::syncAllViewers, 2L);
    }

    public void refreshViewer(Player viewer) {
        if (viewer == null || !viewer.isOnline()) return;
        if (!bridge.isAvailable() || !McMmoPartyHelper.isMcMmoEnabled()) return;
        syncViewer(viewer);
    }

    public void clearViewer(Player viewer) {
        if (viewer == null) return;
        Map<UUID, TrackedPos> tracked = trackedByViewer.remove(viewer.getUniqueId());
        if (tracked == null || tracked.isEmpty()) {
            return;
        }
        if (viewer.isOnline() && bridge.isAvailable()) {
            for (UUID targetUuid : new ArrayList<>(tracked.keySet())) {
                bridge.sendUntrack(viewer, targetUuid);
            }
        }
    }

    private void syncAllViewers() {
        if (!bridge.isAvailable() || !McMmoPartyHelper.isMcMmoEnabled()) {
            return;
        }
        Collection<? extends Player> onlinePlayers = Bukkit.getOnlinePlayers();
        if (onlinePlayers.isEmpty()) {
            trackedByViewer.clear();
            return;
        }

        // Group online players by lowercase party name once per tick for O(N) efficiency
        Map<String, List<Player>> byParty = new HashMap<>();
        Map<UUID, String> partyKeyByPlayer = new HashMap<>();
        for (Player p : onlinePlayers) {
            String partyName = McMmoPartyHelper.getPartyName(p);
            if (partyName != null && !partyName.isBlank()) {
                String key = partyName.toLowerCase(Locale.ROOT);
                partyKeyByPlayer.put(p.getUniqueId(), key);
                byParty.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
            }
        }

        for (Player viewer : onlinePlayers) {
            String partyKey = partyKeyByPlayer.get(viewer.getUniqueId());
            List<Player> partyMembers = partyKey != null ? byParty.get(partyKey) : null;
            syncViewerWithMembers(viewer, partyMembers);
        }
    }

    private void syncViewer(Player viewer) {
        String partyName = McMmoPartyHelper.getPartyName(viewer);
        List<Player> partyMembers = (partyName != null && !partyName.isBlank())
                ? McMmoPartyHelper.getOnlinePartyMembers(partyName)
                : null;
        syncViewerWithMembers(viewer, partyMembers);
    }

    private void syncViewerWithMembers(Player viewer, List<Player> partyMembers) {
        UUID viewerUuid = viewer.getUniqueId();
        boolean enabled = plugin.getPhoneManager() == null || plugin.getPhoneManager().isPartyLocatorEnabled(viewerUuid);

        if (!enabled || partyMembers == null || partyMembers.size() <= 1 || !bridge.supportsLocatorBar(viewer)) {
            clearViewer(viewer);
            return;
        }

        World viewerWorld = viewer.getWorld();
        String viewerWorldName = viewerWorld.getName();

        // Desired teammates in the same dimension (always visible even if sneaking/invisible; skip spectator/vanished)
        Map<UUID, TrackedPos> desired = new HashMap<>();
        for (Player target : partyMembers) {
            if (target == null || !target.isOnline()) continue;
            UUID targetUuid = target.getUniqueId();
            if (targetUuid.equals(viewerUuid)) continue;
            if (!target.getWorld().equals(viewerWorld)) continue;
            if (target.getGameMode() == GameMode.SPECTATOR) continue;
            if (!viewer.canSee(target)) continue;

            Location loc = target.getLocation();
            desired.put(targetUuid, new TrackedPos(viewerWorldName, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()));
        }

        if (desired.isEmpty()) {
            clearViewer(viewer);
            return;
        }

        Map<UUID, TrackedPos> current = trackedByViewer.computeIfAbsent(viewerUuid, k -> new ConcurrentHashMap<>());

        // 1. Untrack anyone no longer eligible (left party, changed world, spectator, offline)
        for (UUID oldTarget : new ArrayList<>(current.keySet())) {
            if (!desired.containsKey(oldTarget)) {
                current.remove(oldTarget);
                bridge.sendUntrack(viewer, oldTarget);
            }
        }

        // 2. Track new teammates or update moved teammates
        for (Map.Entry<UUID, TrackedPos> entry : desired.entrySet()) {
            UUID targetUuid = entry.getKey();
            TrackedPos nextPos = entry.getValue();
            TrackedPos prevPos = current.get(targetUuid);

            if (prevPos == null || !prevPos.worldName().equals(nextPos.worldName())) {
                if (bridge.sendTrack(viewer, targetUuid, nextPos.x(), nextPos.y(), nextPos.z())) {
                    current.put(targetUuid, nextPos);
                }
            } else if (prevPos.x() != nextPos.x() || prevPos.y() != nextPos.y() || prevPos.z() != nextPos.z()) {
                if (bridge.sendUpdate(viewer, targetUuid, nextPos.x(), nextPos.y(), nextPos.z())) {
                    current.put(targetUuid, nextPos);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        trackedByViewer.remove(player.getUniqueId());
        // Wait for login + mcMMO profile load, then sync everyone in their party
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                syncAllViewers();
            }
        }, 15L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID quitting = event.getPlayer().getUniqueId();
        trackedByViewer.remove(quitting);

        // Immediately remove quitting player from every teammate's Locator Bar
        for (Map.Entry<UUID, Map<UUID, TrackedPos>> entry : trackedByViewer.entrySet()) {
            if (entry.getValue().remove(quitting) != null) {
                Player viewer = Bukkit.getPlayer(entry.getKey());
                if (viewer != null && viewer.isOnline()) {
                    bridge.sendUntrack(viewer, quitting);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        // Client clears its ClientWaypointManager on dimension switch; reset server tracking so TRACK re-sends cleanly
        Player player = event.getPlayer();
        trackedByViewer.remove(player.getUniqueId());
        refreshAllSoon();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        // Client clears ClientWaypointManager on respawn packet; clear tracking and re-send TRACK shortly after
        Player player = event.getPlayer();
        trackedByViewer.remove(player.getUniqueId());
        refreshAllSoon();
    }
}
