package com.weeklyevents.hooks;

import com.weeklyevents.ShiftsPlugin;
import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.LeaveGroupEvent;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import de.maxhenkel.voicechat.api.events.PlayerStateChangedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.packets.MicrophonePacket;
import org.bukkit.Bukkit;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Isolates all Simple Voice Chat API calls so Shifts loads cleanly even if voicechat is absent.
 * Creates hidden, password-protected OPEN call groups locked via JoinGroupEvent to only the active
 * call participants (1-on-1 or Group Calls), and saves/restores each participant's previous voice
 * group when they leave or hang up.
 */
public final class VoiceChatCallBridge {
    private static final String PLUGIN_ID = "shifts_phone";
    private static final long MIC_DISPATCH_INTERVAL_MS = 1500L;

    @FunctionalInterface
    public interface VoiceStateListener {
        void onStateChanged(UUID playerUuid, boolean disabled, boolean disconnected);
    }

    private final ShiftsPlugin plugin;
    private final Map<UUID, Group> activeCallGroups = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> callGroupAllowedMembers = new ConcurrentHashMap<>();
    private final Map<UUID, Group> savedPreviousGroups = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSpokeAtMs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastMicDispatchMs = new ConcurrentHashMap<>();
    private volatile VoicechatServerApi serverApi;
    private volatile BiConsumer<UUID, UUID> onLeaveGroupCallback;
    private volatile Consumer<UUID> onDisconnectCallback;
    private volatile BiConsumer<UUID, Boolean> onSpeakingCallback;
    private volatile VoiceStateListener onStateChangedCallback;
    private boolean registered = false;

    public VoiceChatCallBridge(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public void setVoiceActivityCallbacks(BiConsumer<UUID, Boolean> onSpeaking, VoiceStateListener onStateChanged) {
        this.onSpeakingCallback = onSpeaking;
        this.onStateChangedCallback = onStateChanged;
    }

    public long getLastSpokeAtMs(UUID uuid) {
        if (uuid == null) return 0L;
        return lastSpokeAtMs.getOrDefault(uuid, 0L);
    }

    public void clearSpeechTracking(UUID uuid) {
        if (uuid != null) {
            lastSpokeAtMs.remove(uuid);
            lastMicDispatchMs.remove(uuid);
        }
    }

    public void register(BiConsumer<UUID, UUID> onLeaveGroup, Consumer<UUID> onDisconnect) {
        this.onLeaveGroupCallback = onLeaveGroup;
        this.onDisconnectCallback = onDisconnect;

        if (!Bukkit.getPluginManager().isPluginEnabled("voicechat")) {
            return;
        }
        try {
            BukkitVoicechatService service = Bukkit.getServicesManager().load(BukkitVoicechatService.class);
            if (service != null && !registered) {
                service.registerPlugin(new InternalPlugin());
                registered = true;
            }
            // Fallback in case Simple Voice Chat already fired VoicechatServerStartedEvent before Shifts enabled
            resolveFallbackServerApi();
        } catch (Throwable t) {
            plugin.getLogger().warning("Simple Voice Chat phone bridge unavailable: " + t.getMessage());
        }
    }

    private void resolveFallbackServerApi() {
        if (this.serverApi != null) {
            return;
        }
        try {
            Class<?> implClass = Class.forName("de.maxhenkel.voicechat.plugins.impl.VoicechatServerApiImpl");
            Object instance = implClass.getMethod("instance").invoke(null);
            if (instance instanceof VoicechatServerApi api) {
                this.serverApi = api;
            }
        } catch (Throwable ignored) {
        }
    }

    private VoicechatServerApi api() {
        if (serverApi == null && Bukkit.getPluginManager().isPluginEnabled("voicechat")) {
            resolveFallbackServerApi();
        }
        return serverApi;
    }

    public boolean isAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("voicechat") && api() != null;
    }

    public boolean isVoiceInstalled(UUID uuid) {
        VoicechatServerApi a = api();
        if (a == null || uuid == null) {
            return false;
        }
        try {
            VoicechatConnection conn = a.getConnectionOf(uuid);
            return conn != null && conn.isInstalled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isVoiceConnected(UUID uuid) {
        VoicechatServerApi a = api();
        if (a == null || uuid == null) {
            return false;
        }
        try {
            VoicechatConnection conn = a.getConnectionOf(uuid);
            return conn != null && conn.isInstalled() && conn.isConnected() && !conn.isDisabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isVoiceDisabled(UUID uuid) {
        VoicechatServerApi a = api();
        if (a == null || uuid == null) {
            return false;
        }
        try {
            VoicechatConnection conn = a.getConnectionOf(uuid);
            return conn != null && conn.isInstalled() && conn.isDisabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isVoiceDisconnected(UUID uuid) {
        VoicechatServerApi a = api();
        if (a == null || uuid == null) {
            return false;
        }
        try {
            VoicechatConnection conn = a.getConnectionOf(uuid);
            return conn != null && conn.isInstalled() && !conn.isConnected();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public double getBroadcastRange() {
        VoicechatServerApi a = api();
        if (a == null) {
            return 48.0;
        }
        try {
            double range = a.getBroadcastRange();
            return range > 0.0 ? range : 48.0;
        } catch (Throwable ignored) {
            return 48.0;
        }
    }

    public boolean doesSpeakerBroadcastProximity(UUID speakerUuid) {
        Group g = getCurrentGroup(speakerUuid);
        return g == null || g.getType() == Group.Type.OPEN;
    }

    public boolean canHearProximity(UUID listenerUuid) {
        Group g = getCurrentGroup(listenerUuid);
        return g == null || g.getType() != Group.Type.ISOLATED;
    }

    public UUID getCurrentGroupId(UUID uuid) {
        Group g = getCurrentGroup(uuid);
        return g != null ? g.getId() : null;
    }

    public String getCurrentGroupName(UUID uuid) {
        Group g = getCurrentGroup(uuid);
        if (g == null) {
            return null;
        }
        // Don't expose active call group names as regular groups
        if (activeCallGroups.containsKey(g.getId())) {
            return null;
        }
        return g.getName();
    }

    private Group getCurrentGroup(UUID uuid) {
        VoicechatServerApi a = api();
        if (a == null || uuid == null) {
            return null;
        }
        try {
            VoicechatConnection conn = a.getConnectionOf(uuid);
            if (conn == null || !conn.isInGroup()) {
                return null;
            }
            return conn.getGroup();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Captures the player's current non-call Voice Chat group so it can be restored after the call ends.
     * Returns the saved group's name, or null if the player was not in a group.
     */
    public String saveCurrentGroupForRestore(UUID playerUuid) {
        Group current = getCurrentGroup(playerUuid);
        if (current != null && !activeCallGroups.containsKey(current.getId())) {
            savedPreviousGroups.put(playerUuid, current);
            return current.getName();
        }
        savedPreviousGroups.remove(playerUuid);
        return null;
    }

    public void clearSavedPreviousGroup(UUID playerUuid) {
        if (playerUuid != null) {
            savedPreviousGroups.remove(playerUuid);
        }
    }

    /**
     * Creates a hidden, passworded OPEN Simple Voice Chat group locked strictly to allowedMembers.
     * OPEN type allows nearby players to eavesdrop on each participant's side of the call,
     * while JoinGroupEvent blocks any unauthorized player from joining the channel.
     */
    public UUID createOpenCallGroup(String name, String password, Set<UUID> allowedMembers) {
        VoicechatServerApi a = api();
        if (a == null) {
            return null;
        }
        try {
            String safeName = sanitizeGroupName(name);
            Group group = a.groupBuilder()
                    .setName(safeName)
                    .setPassword(password)
                    .setPersistent(false)
                    .setHidden(true)
                    .setType(Group.Type.OPEN)
                    .build();
            if (group != null) {
                activeCallGroups.put(group.getId(), group);
                Set<UUID> mutableAllowed = ConcurrentHashMap.newKeySet();
                if (allowedMembers != null) {
                    mutableAllowed.addAll(allowedMembers);
                }
                callGroupAllowedMembers.put(group.getId(), mutableAllowed);
                return group.getId();
            }
            return null;
        } catch (Throwable t) {
            plugin.getLogger().warning("Failed to create Voice Chat call group: " + t.getMessage());
            return null;
        }
    }

    public void addAllowedMember(UUID groupId, UUID playerUuid) {
        if (groupId == null || playerUuid == null) {
            return;
        }
        Set<UUID> allowed = callGroupAllowedMembers.get(groupId);
        if (allowed != null) {
            allowed.add(playerUuid);
        }
    }

    public void removeAllowedMember(UUID groupId, UUID playerUuid) {
        if (groupId == null || playerUuid == null) {
            return;
        }
        Set<UUID> allowed = callGroupAllowedMembers.get(groupId);
        if (allowed != null) {
            allowed.remove(playerUuid);
        }
    }

    private String sanitizeGroupName(String raw) {
        if (raw == null) {
            return "sPhone Call";
        }
        String cleaned = raw.replaceAll("\\p{C}", "").trim();
        if (cleaned.isEmpty()) {
            return "sPhone Call";
        }
        // Simple Voice Chat's GroupImpl.BuilderImpl strictly truncates names to 16 chars
        return cleaned.length() > 16 ? cleaned.substring(0, 16).trim() : cleaned;
    }

    public boolean moveToGroup(UUID playerUuid, UUID groupId) {
        VoicechatServerApi a = api();
        if (a == null || playerUuid == null || groupId == null) {
            return false;
        }
        try {
            VoicechatConnection conn = a.getConnectionOf(playerUuid);
            // Non-persistent groups are not registered in ServerGroupManager until the first
            // player calls conn.setGroup(group), so pass the cached Group instance from build()!
            Group group = activeCallGroups.get(groupId);
            if (group == null) {
                group = a.getGroup(groupId);
            }
            if (conn == null || group == null || !conn.isInstalled()) {
                return false;
            }
            conn.setGroup(group);
            return true;
        } catch (Throwable t) {
            plugin.getLogger().warning("Failed to move player into Voice Chat call group: " + t.getMessage());
            return false;
        }
    }

    /**
     * Leaves the call group if the player is still in it, and restores their previously saved
     * Voice Chat group (if any). Returns the restored group name, or null if left ungrouped.
     */
    public String leaveCallAndRestorePreviousGroup(UUID playerUuid, UUID callGroupId) {
        Group previous = playerUuid != null ? savedPreviousGroups.remove(playerUuid) : null;
        VoicechatServerApi a = api();
        if (a == null || playerUuid == null || callGroupId == null) {
            return null;
        }
        try {
            VoicechatConnection conn = a.getConnectionOf(playerUuid);
            if (conn == null) {
                return null;
            }
            boolean stillInCallGroup = conn.isInGroup() && conn.getGroup() != null
                    && callGroupId.equals(conn.getGroup().getId());
            if (!stillInCallGroup) {
                return null;
            }
            if (previous != null) {
                conn.setGroup(previous);
                return previous.getName();
            }
            conn.setGroup(null);
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public void removeGroup(UUID groupId) {
        if (groupId == null) {
            return;
        }
        activeCallGroups.remove(groupId);
        callGroupAllowedMembers.remove(groupId);
        VoicechatServerApi a = api();
        if (a == null) {
            return;
        }
        try {
            a.removeGroup(groupId);
        } catch (Throwable ignored) {
        }
    }

    private final class InternalPlugin implements VoicechatPlugin {
        @Override
        public String getPluginId() {
            return PLUGIN_ID;
        }

        @Override
        public void initialize(VoicechatApi api) {
            if (api instanceof VoicechatServerApi sApi) {
                serverApi = sApi;
            }
        }

        @Override
        public void registerEvents(EventRegistration registration) {
            registration.registerEvent(VoicechatServerStartedEvent.class, event -> {
                serverApi = event.getVoicechat();
            });
            registration.registerEvent(JoinGroupEvent.class, event -> {
                Group group = event.getGroup();
                VoicechatConnection conn = event.getConnection();
                if (group != null && conn != null && conn.getPlayer() != null) {
                    UUID playerUuid = conn.getPlayer().getUuid();
                    Set<UUID> allowed = callGroupAllowedMembers.get(group.getId());
                    if (allowed != null && !allowed.contains(playerUuid)) {
                        event.cancel();
                        return;
                    }
                    // If a player currently in an active call switches into a different group, hang up immediately
                    BiConsumer<UUID, UUID> leaveCb = onLeaveGroupCallback;
                    if (leaveCb != null) {
                        for (Map.Entry<UUID, Set<UUID>> entry : callGroupAllowedMembers.entrySet()) {
                            UUID callGid = entry.getKey();
                            if (!callGid.equals(group.getId()) && entry.getValue().contains(playerUuid)) {
                                if (plugin.isEnabled()) {
                                    Bukkit.getScheduler().runTask(plugin, () -> leaveCb.accept(playerUuid, callGid));
                                }
                                break;
                            }
                        }
                    }
                }
            });
            registration.registerEvent(LeaveGroupEvent.class, event -> {
                VoicechatConnection conn = event.getConnection();
                Group group = event.getGroup();
                BiConsumer<UUID, UUID> cb = onLeaveGroupCallback;
                if (conn != null && conn.getPlayer() != null && group != null && cb != null) {
                    UUID playerUuid = conn.getPlayer().getUuid();
                    UUID groupId = group.getId();
                    if (plugin.isEnabled()) {
                        Bukkit.getScheduler().runTask(plugin, () -> cb.accept(playerUuid, groupId));
                    }
                }
            });
            registration.registerEvent(PlayerDisconnectedEvent.class, event -> {
                Consumer<UUID> cb = onDisconnectCallback;
                UUID playerUuid = event.getPlayerUuid();
                if (playerUuid != null) {
                    clearSpeechTracking(playerUuid);
                }
                if (playerUuid != null && cb != null && plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin, () -> cb.accept(playerUuid));
                }
            });
            registration.registerEvent(MicrophonePacketEvent.class, event -> {
                VoicechatConnection sender = event.getSenderConnection();
                MicrophonePacket packet = event.getPacket();
                if (sender == null || sender.getPlayer() == null || packet == null) {
                    return;
                }
                byte[] opusData = packet.getOpusEncodedData();
                if (opusData == null || opusData.length == 0) {
                    return; // Empty stop-talking trailer packet
                }
                UUID speakerUuid = sender.getPlayer().getUuid();
                if (speakerUuid == null) {
                    return;
                }
                long now = System.currentTimeMillis();
                lastSpokeAtMs.put(speakerUuid, now);

                BiConsumer<UUID, Boolean> cb = onSpeakingCallback;
                if (cb == null || !plugin.isEnabled()) {
                    return;
                }
                Long prevDispatch = lastMicDispatchMs.get(speakerUuid);
                if (prevDispatch != null && now - prevDispatch < MIC_DISPATCH_INTERVAL_MS) {
                    return;
                }
                lastMicDispatchMs.put(speakerUuid, now);
                boolean whispering = packet.isWhispering();
                Bukkit.getScheduler().runTask(plugin, () -> cb.accept(speakerUuid, whispering));
            });
            registration.registerEvent(PlayerStateChangedEvent.class, event -> {
                VoiceStateListener cb = onStateChangedCallback;
                UUID playerUuid = event.getPlayerUuid();
                if (playerUuid != null && cb != null && plugin.isEnabled()) {
                    boolean disabled = event.isDisabled();
                    boolean disconnected = event.isDisconnected();
                    Bukkit.getScheduler().runTask(plugin, () -> cb.onStateChanged(playerUuid, disabled, disconnected));
                }
            });
        }
    }
}
