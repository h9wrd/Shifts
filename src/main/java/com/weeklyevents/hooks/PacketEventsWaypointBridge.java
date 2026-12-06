package com.weeklyevents.hooks;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.waypoint.EmptyWaypointInfo;
import com.github.retrooper.packetevents.protocol.world.waypoint.TrackedWaypoint;
import com.github.retrooper.packetevents.protocol.world.waypoint.Vec3iWaypointInfo;
import com.github.retrooper.packetevents.protocol.world.waypoint.WaypointIcon;
import com.github.retrooper.packetevents.util.Either;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWaypoint;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Isolates all PacketEvents imports so Shifts loads cleanly even if packetevents is absent.
 * Streams native Minecraft 1.21.6+ / 26.3 Locator Bar WAYPOINT packets per viewer.
 */
public final class PacketEventsWaypointBridge {
    private static final WaypointIcon DEFAULT_ICON = new WaypointIcon(WaypointIcon.ICON_STYLE_DEFAULT, null);

    public boolean isAvailable() {
        if (!Bukkit.getPluginManager().isPluginEnabled("packetevents")) {
            return false;
        }
        try {
            PacketEventsAPI<?> api = PacketEvents.getAPI();
            return api != null && api.isInitialized();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean supportsLocatorBar(Player viewer) {
        if (viewer == null || !viewer.isOnline() || !isAvailable()) {
            return false;
        }
        try {
            PlayerManager pm = PacketEvents.getAPI().getPlayerManager();
            User user = pm.getUser(viewer);
            if (user == null || user.getConnectionState() != ConnectionState.PLAY) {
                return false;
            }
            ClientVersion ver = pm.getClientVersion(viewer);
            return ver != null && ver.isNewerThanOrEquals(ClientVersion.V_1_21_6);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean sendTrack(Player viewer, UUID targetUuid, int x, int y, int z) {
        return sendWaypoint(viewer, WrapperPlayServerWaypoint.Operation.TRACK, targetUuid, x, y, z, false);
    }

    public boolean sendUpdate(Player viewer, UUID targetUuid, int x, int y, int z) {
        return sendWaypoint(viewer, WrapperPlayServerWaypoint.Operation.UPDATE, targetUuid, x, y, z, false);
    }

    public boolean sendUntrack(Player viewer, UUID targetUuid) {
        return sendWaypoint(viewer, WrapperPlayServerWaypoint.Operation.UNTRACK, targetUuid, 0, 0, 0, true);
    }

    private boolean sendWaypoint(Player viewer, WrapperPlayServerWaypoint.Operation op,
                                 UUID targetUuid, int x, int y, int z, boolean empty) {
        if (viewer == null || !viewer.isOnline() || targetUuid == null || !isAvailable()) {
            return false;
        }
        try {
            PlayerManager pm = PacketEvents.getAPI().getPlayerManager();
            User user = pm.getUser(viewer);
            if (user == null || user.getConnectionState() != ConnectionState.PLAY) {
                return false;
            }
            ClientVersion ver = pm.getClientVersion(viewer);
            if (ver == null || !ver.isNewerThanOrEquals(ClientVersion.V_1_21_6)) {
                return false;
            }
            TrackedWaypoint waypoint = new TrackedWaypoint(
                    Either.createLeft(targetUuid),
                    DEFAULT_ICON,
                    empty ? EmptyWaypointInfo.EMPTY : new Vec3iWaypointInfo(new Vector3i(x, y, z))
            );
            pm.sendPacketSilently(viewer, new WrapperPlayServerWaypoint(op, waypoint));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
