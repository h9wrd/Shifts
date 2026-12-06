package com.weeklyevents.phone;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.hooks.VoiceChatCallBridge;
import com.weeklyevents.i18n.MessageManager;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Core backend for the Shifts Smartphone (/e / /phone):
 * - Voice Calls (Simple Voice Chat hidden OPEN groups, ringtone, Accept/Decline/Hang Up, call history)
 * - Texts / Offline Mail (online + offline delivery, unread counts, quick reply, login reminders)
 * - Personal Waypoints / Notes (save current location, distance/direction, Nether<->Overworld helper, party/text sharing)
 * - Per-player phone preferences (Do Not Disturb, Ringtone)
 *
 * Persisted cleanly to plugins/Shifts/phone_data.yml.
 */
public class PhoneManager implements Listener {
    public static final int MAX_MESSAGES_PER_PLAYER = 36;
    public static final int MAX_WAYPOINTS_PER_PLAYER = 18;
    public static final int MAX_DEATH_HISTORY = 5;
    public static final int MAX_RECENT_CALLS = 8;
    public static final int MAX_GROUP_CALL_MEMBERS = 8;
    public static final int MAX_TEXT_LENGTH = 160;
    public static final int MAX_WAYPOINT_NAME_LENGTH = 24;
    private static final DateTimeFormatter SHORT_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private static final long RING_TIMEOUT_MS = 25_000L;
    private static final long CALL_COOLDOWN_MS = 5_000L;
    private static final long TEXT_COOLDOWN_MS = 2_000L;
    private static final long CHAT_PROMPT_TTL_MS = 35_000L;

    public record PendingCall(UUID callId, UUID callerUuid, String callerName,
                              UUID calleeUuid, String calleeName,
                              boolean groupCall, String groupLabel, long createdAt) {
    }

    public static final class ActiveCall {
        private final UUID callId;
        private final UUID groupId;
        private final UUID hostUuid;
        private final String hostName;
        private final String groupLabel;
        private final Map<UUID, String> participants = Collections.synchronizedMap(new LinkedHashMap<>());
        private final Map<UUID, Long> participantJoinedAt = new ConcurrentHashMap<>();
        private volatile boolean groupCall;
        private final long startedAt;

        public ActiveCall(UUID callId, UUID groupId, UUID hostUuid, String hostName,
                          UUID firstPeerUuid, String firstPeerName,
                          boolean groupCall, String groupLabel, long startedAt) {
            this.callId = callId;
            this.groupId = groupId;
            this.hostUuid = hostUuid;
            this.hostName = hostName;
            this.groupCall = groupCall;
            this.groupLabel = groupLabel;
            this.startedAt = startedAt;
            this.participants.put(hostUuid, hostName);
            this.participants.put(firstPeerUuid, firstPeerName);
            this.participantJoinedAt.put(hostUuid, startedAt);
            this.participantJoinedAt.put(firstPeerUuid, startedAt);
        }

        public UUID callId() { return callId; }
        public UUID groupId() { return groupId; }
        public UUID hostUuid() { return hostUuid; }
        public String hostName() { return hostName; }
        public String groupLabel() { return groupLabel; }
        public long startedAt() { return startedAt; }

        public boolean isGroupCall() {
            return groupCall || participants.size() > 2;
        }

        public void setGroupCall(boolean value) {
            this.groupCall = value;
        }

        public int size() {
            return participants.size();
        }

        public boolean involves(UUID uuid) {
            return uuid != null && participants.containsKey(uuid);
        }

        public void addParticipant(UUID uuid, String name) {
            if (uuid != null && name != null) {
                participants.put(uuid, name);
                participantJoinedAt.put(uuid, System.currentTimeMillis());
            }
        }

        public String removeParticipant(UUID uuid) {
            if (uuid != null) {
                participantJoinedAt.remove(uuid);
                return participants.remove(uuid);
            }
            return null;
        }

        public long joinedAt(UUID uuid) {
            if (uuid == null) return startedAt;
            return participantJoinedAt.getOrDefault(uuid, startedAt);
        }

        public List<UUID> participantUuids() {
            synchronized (participants) {
                return new ArrayList<>(participants.keySet());
            }
        }

        public List<String> otherNamesList(UUID self) {
            List<String> list = new ArrayList<>();
            synchronized (participants) {
                for (Map.Entry<UUID, String> e : participants.entrySet()) {
                    if (!e.getKey().equals(self)) {
                        list.add(e.getValue());
                    }
                }
            }
            return list;
        }

        public String otherName(UUID self) {
            List<String> others = otherNamesList(self);
            if (others.isEmpty()) return "";
            if (others.size() == 1) return others.get(0);
            if (others.size() == 2) return others.get(0) + ", " + others.get(1);
            return others.get(0) + ", " + others.get(1) + " +" + (others.size() - 2);
        }

        public String allOtherNames(UUID self) {
            return String.join(", ", otherNamesList(self));
        }

        public long durationMs() {
            return Math.max(0L, System.currentTimeMillis() - startedAt);
        }
    }

    public record CallLogEntry(String otherName, UUID otherUuid, boolean outgoing,
                               String outcome, long durationMs, long timestamp) {
    }

    public record PhoneMessage(String id, UUID senderUuid, String senderName,
                               String body, long timestamp, boolean read) {
    }

    public record PhoneWaypoint(String id, String name, String world,
                                int x, int y, int z, long createdAt) {
    }

    public record DeathLocationRecord(String world, int x, int y, int z,
                                      String cause, long timestamp) {
    }

    public enum ChatPromptType {
        SEND_TEXT,
        ADD_WAYPOINT
    }

    private record PendingChatPrompt(ChatPromptType type, UUID targetUuid, String targetName, long expiresAt) {
        boolean isExpired() {
            return System.currentTimeMillis() > expiresAt;
        }
    }

    private final ShiftsPlugin plugin;
    private final VoiceChatCallBridge voiceBridge;
    private final File storageFile;
    private YamlConfiguration storage;

    // Live call state (supports both 1-on-1 and multi-participant Group Calls)
    private final Map<UUID, PendingCall> incomingByCallee = new ConcurrentHashMap<>();
    private final Map<UUID, List<PendingCall>> pendingByCallId = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> outgoingCallIdByHost = new ConcurrentHashMap<>();
    private final Map<UUID, ActiveCall> activeByParticipant = new ConcurrentHashMap<>();
    private final Map<UUID, ActiveCall> activeByCallId = new ConcurrentHashMap<>();
    private final Map<UUID, ActiveCall> activeByGroupId = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<CallLogEntry>> recentCalls = new ConcurrentHashMap<>();
    private final Map<String, Long> callCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> textCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, PendingChatPrompt> pendingChatPrompts = new ConcurrentHashMap<>();

    // Persistent data cached in memory
    private final Map<UUID, String> knownNames = new ConcurrentHashMap<>();
    private final Map<String, UUID> nameToUuid = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> dndPrefs = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> ringtonePrefs = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> locatorPrefs = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> voiceReminderPrefs = new ConcurrentHashMap<>();
    private final Map<UUID, List<PhoneMessage>> inboxes = new ConcurrentHashMap<>();
    private final Map<UUID, List<PhoneWaypoint>> waypoints = new ConcurrentHashMap<>();
    private final Map<UUID, List<DeathLocationRecord>> recentDeaths = new ConcurrentHashMap<>();

    // Voice & Mic reminder runtime state (ephemeral, strictly once-per-state — zero spam)
    private final Set<UUID> voiceDisabledReminded = ConcurrentHashMap.newKeySet();
    private final Set<UUID> voiceDisconnectedReminded = ConcurrentHashMap.newKeySet();
    private final Map<UUID, UUID> callMicRemindedCallId = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> svcGroupMicRemindedGroupId = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastNearbySpeechAt = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastNearbySpeaker = new ConcurrentHashMap<>();
    private final Map<UUID, Long> sessionJoinAt = new ConcurrentHashMap<>();
    private final Set<UUID> proximityMicRemindedSession = ConcurrentHashMap.newKeySet();

    private BukkitTask callTickerTask;
    private long tickCounter = 0L;

    public PhoneManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.voiceBridge = new VoiceChatCallBridge(plugin);
        this.storageFile = new File(plugin.getDataFolder(), "phone_data.yml");
    }

    public void initialize() {
        loadStorage();
        voiceBridge.setVoiceActivityCallbacks(this::handleVoiceSpeaking, this::handleVoiceStateChanged);
        voiceBridge.register(this::handleVoiceGroupLeft, this::handleVoiceDisconnect);
        long now = System.currentTimeMillis();
        for (Player online : Bukkit.getOnlinePlayers()) {
            rememberPlayer(online);
            sessionJoinAt.put(online.getUniqueId(), now);
        }
        if (callTickerTask != null) {
            callTickerTask.cancel();
        }
        callTickerTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickPendingCalls, 20L, 20L);
    }

    public void shutdown() {
        if (callTickerTask != null) {
            callTickerTask.cancel();
            callTickerTask = null;
        }
        // Cleanly end all active calls, restore previous groups, and remove temporary SVC call groups
        Set<ActiveCall> uniqueCalls = new HashSet<>(activeByParticipant.values());
        for (ActiveCall call : uniqueCalls) {
            for (UUID uid : call.participantUuids()) {
                voiceBridge.leaveCallAndRestorePreviousGroup(uid, call.groupId());
            }
            voiceBridge.removeGroup(call.groupId());
        }
        activeByParticipant.clear();
        activeByCallId.clear();
        activeByGroupId.clear();
        incomingByCallee.clear();
        pendingByCallId.clear();
        outgoingCallIdByHost.clear();
        pendingChatPrompts.clear();
        voiceDisabledReminded.clear();
        voiceDisconnectedReminded.clear();
        callMicRemindedCallId.clear();
        svcGroupMicRemindedGroupId.clear();
        lastNearbySpeechAt.clear();
        lastNearbySpeaker.clear();
        sessionJoinAt.clear();
        proximityMicRemindedSession.clear();
        saveStorage();
    }

    public VoiceChatCallBridge getVoiceBridge() {
        return voiceBridge;
    }

    // ==================== PERSISTENCE ====================

    private synchronized void loadStorage() {
        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdirs();
        }
        if (!storageFile.exists()) {
            try {
                storageFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("Failed to create phone_data.yml: " + e.getMessage());
            }
        }
        storage = YamlConfiguration.loadConfiguration(storageFile);
        knownNames.clear();
        nameToUuid.clear();
        dndPrefs.clear();
        ringtonePrefs.clear();
        locatorPrefs.clear();
        voiceReminderPrefs.clear();
        inboxes.clear();
        waypoints.clear();
        recentDeaths.clear();

        ConfigurationSection namesSec = storage.getConfigurationSection("known-names");
        if (namesSec != null) {
            for (String key : namesSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    String name = namesSec.getString(key);
                    if (name != null && !name.isBlank()) {
                        knownNames.put(uuid, name);
                        nameToUuid.put(name.toLowerCase(Locale.ROOT), uuid);
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }

        ConfigurationSection playersSec = storage.getConfigurationSection("players");
        if (playersSec != null) {
            for (String key : playersSec.getKeys(false)) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(key);
                } catch (IllegalArgumentException ignored) {
                    continue;
                }
                ConfigurationSection pSec = playersSec.getConfigurationSection(key);
                if (pSec == null) {
                    continue;
                }
                dndPrefs.put(uuid, pSec.getBoolean("dnd", false));
                ringtonePrefs.put(uuid, pSec.getBoolean("ringtone", true));
                locatorPrefs.put(uuid, pSec.getBoolean("party-locator", true));
                voiceReminderPrefs.put(uuid, pSec.getBoolean("voice-reminders", true));

                List<PhoneMessage> msgs = Collections.synchronizedList(new ArrayList<>());
                ConfigurationSection inboxSec = pSec.getConfigurationSection("inbox");
                if (inboxSec != null) {
                    for (String msgId : inboxSec.getKeys(false)) {
                        ConfigurationSection ms = inboxSec.getConfigurationSection(msgId);
                        if (ms == null) continue;
                        try {
                            UUID senderUuid = UUID.fromString(ms.getString("sender-uuid", ""));
                            String senderName = ms.getString("sender-name", "Unknown");
                            String body = ms.getString("body", "");
                            long ts = ms.getLong("timestamp", 0L);
                            boolean read = ms.getBoolean("read", false);
                            msgs.add(new PhoneMessage(msgId, senderUuid, senderName, body, ts, read));
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                    msgs.sort((a, b) -> Long.compare(b.timestamp(), a.timestamp()));
                }
                inboxes.put(uuid, msgs);

                List<PhoneWaypoint> wps = Collections.synchronizedList(new ArrayList<>());
                ConfigurationSection wpSec = pSec.getConfigurationSection("waypoints");
                if (wpSec != null) {
                    for (String wpId : wpSec.getKeys(false)) {
                        ConfigurationSection ws = wpSec.getConfigurationSection(wpId);
                        if (ws == null) continue;
                        String name = ws.getString("name", "Waypoint");
                        String world = ws.getString("world", "world");
                        int x = ws.getInt("x");
                        int y = ws.getInt("y");
                        int z = ws.getInt("z");
                        long createdAt = ws.getLong("created-at", 0L);
                        wps.add(new PhoneWaypoint(wpId, name, world, x, y, z, createdAt));
                    }
                    wps.sort(Comparator.comparingLong(PhoneWaypoint::createdAt));
                }
                waypoints.put(uuid, wps);

                List<DeathLocationRecord> deaths = Collections.synchronizedList(new ArrayList<>());
                ConfigurationSection dSec = pSec.getConfigurationSection("deaths");
                if (dSec != null) {
                    for (String dKey : dSec.getKeys(false)) {
                        ConfigurationSection ds = dSec.getConfigurationSection(dKey);
                        if (ds == null) continue;
                        String world = ds.getString("world", "world");
                        int x = ds.getInt("x");
                        int y = ds.getInt("y");
                        int z = ds.getInt("z");
                        String cause = ds.getString("cause", "Unknown");
                        long ts = ds.getLong("timestamp", 0L);
                        deaths.add(new DeathLocationRecord(world, x, y, z, cause, ts));
                    }
                    deaths.sort((a, b) -> Long.compare(b.timestamp(), a.timestamp()));
                    while (deaths.size() > MAX_DEATH_HISTORY) {
                        deaths.remove(deaths.size() - 1);
                    }
                }
                recentDeaths.put(uuid, deaths);
            }
        }
    }

    public synchronized void saveStorage() {
        if (storage == null) {
            storage = new YamlConfiguration();
        }
        storage.set("known-names", null);
        for (Map.Entry<UUID, String> e : knownNames.entrySet()) {
            storage.set("known-names." + e.getKey(), e.getValue());
        }

        storage.set("players", null);
        Set<UUID> allPlayers = new LinkedHashSet<>();
        allPlayers.addAll(dndPrefs.keySet());
        allPlayers.addAll(ringtonePrefs.keySet());
        allPlayers.addAll(locatorPrefs.keySet());
        allPlayers.addAll(voiceReminderPrefs.keySet());
        allPlayers.addAll(inboxes.keySet());
        allPlayers.addAll(waypoints.keySet());
        allPlayers.addAll(recentDeaths.keySet());

        for (UUID uuid : allPlayers) {
            String base = "players." + uuid;
            storage.set(base + ".dnd", isDnd(uuid));
            storage.set(base + ".ringtone", isRingtoneEnabled(uuid));
            storage.set(base + ".party-locator", isPartyLocatorEnabled(uuid));
            storage.set(base + ".voice-reminders", isVoiceRemindersEnabled(uuid));

            List<PhoneMessage> msgs = inboxes.get(uuid);
            if (msgs != null && !msgs.isEmpty()) {
                synchronized (msgs) {
                    for (PhoneMessage m : msgs) {
                        String mp = base + ".inbox." + m.id();
                        storage.set(mp + ".sender-uuid", m.senderUuid().toString());
                        storage.set(mp + ".sender-name", m.senderName());
                        storage.set(mp + ".body", m.body());
                        storage.set(mp + ".timestamp", m.timestamp());
                        storage.set(mp + ".read", m.read());
                    }
                }
            }

            List<PhoneWaypoint> wps = waypoints.get(uuid);
            if (wps != null && !wps.isEmpty()) {
                synchronized (wps) {
                    for (PhoneWaypoint w : wps) {
                        String wp = base + ".waypoints." + w.id();
                        storage.set(wp + ".name", w.name());
                        storage.set(wp + ".world", w.world());
                        storage.set(wp + ".x", w.x());
                        storage.set(wp + ".y", w.y());
                        storage.set(wp + ".z", w.z());
                        storage.set(wp + ".created-at", w.createdAt());
                    }
                }
            }

            List<DeathLocationRecord> deaths = recentDeaths.get(uuid);
            if (deaths != null && !deaths.isEmpty()) {
                synchronized (deaths) {
                    for (int i = 0; i < Math.min(deaths.size(), MAX_DEATH_HISTORY); i++) {
                        DeathLocationRecord d = deaths.get(i);
                        String dp = base + ".deaths.d" + i;
                        storage.set(dp + ".world", d.world());
                        storage.set(dp + ".x", d.x());
                        storage.set(dp + ".y", d.y());
                        storage.set(dp + ".z", d.z());
                        storage.set(dp + ".cause", d.cause());
                        storage.set(dp + ".timestamp", d.timestamp());
                    }
                }
            }
        }

        try {
            storage.save(storageFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to save phone_data.yml: " + e.getMessage());
        }
    }

    private void rememberPlayer(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        String prev = knownNames.put(uuid, name);
        if (prev != null && !prev.equalsIgnoreCase(name)) {
            nameToUuid.remove(prev.toLowerCase(Locale.ROOT), uuid);
        }
        nameToUuid.put(name.toLowerCase(Locale.ROOT), uuid);
    }

    public UUID resolveKnownPlayerUuid(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            rememberPlayer(online);
            return online.getUniqueId();
        }
        UUID cached = nameToUuid.get(name.toLowerCase(Locale.ROOT));
        if (cached != null) {
            return cached;
        }
        OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(name);
        if (off != null && off.getName() != null) {
            knownNames.put(off.getUniqueId(), off.getName());
            nameToUuid.put(off.getName().toLowerCase(Locale.ROOT), off.getUniqueId());
            return off.getUniqueId();
        }
        return null;
    }

    public String getKnownName(UUID uuid) {
        if (uuid == null) return "Unknown";
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) return online.getName();
        String cached = knownNames.get(uuid);
        if (cached != null) return cached;
        OfflinePlayer off = Bukkit.getOfflinePlayer(uuid);
        return off.getName() != null ? off.getName() : uuid.toString().substring(0, 8);
    }

    public List<String> getKnownPlayerNames() {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Player p : Bukkit.getOnlinePlayers()) {
            names.add(p.getName());
        }
        names.addAll(knownNames.values());
        return new ArrayList<>(names);
    }

    // ==================== PREFERENCES ====================

    public boolean isDnd(UUID uuid) {
        return uuid != null && Boolean.TRUE.equals(dndPrefs.get(uuid));
    }

    public boolean toggleDnd(Player player) {
        boolean next = !isDnd(player.getUniqueId());
        dndPrefs.put(player.getUniqueId(), next);
        saveStorage();
        return next;
    }

    public boolean isRingtoneEnabled(UUID uuid) {
        return uuid == null || ringtonePrefs.getOrDefault(uuid, true);
    }

    public boolean toggleRingtone(Player player) {
        boolean next = !isRingtoneEnabled(player.getUniqueId());
        ringtonePrefs.put(player.getUniqueId(), next);
        saveStorage();
        return next;
    }

    public boolean isPartyLocatorEnabled(UUID uuid) {
        return uuid == null || locatorPrefs.getOrDefault(uuid, true);
    }

    public boolean togglePartyLocator(Player player) {
        boolean next = !isPartyLocatorEnabled(player.getUniqueId());
        locatorPrefs.put(player.getUniqueId(), next);
        saveStorage();
        if (plugin.getPartyLocatorManager() != null) {
            if (next) {
                plugin.getPartyLocatorManager().refreshViewer(player);
            } else {
                plugin.getPartyLocatorManager().clearViewer(player);
            }
        }
        return next;
    }

    public boolean isVoiceRemindersEnabled(UUID uuid) {
        return uuid == null || voiceReminderPrefs.getOrDefault(uuid, true);
    }

    public boolean toggleVoiceReminders(Player player) {
        boolean next = !isVoiceRemindersEnabled(player.getUniqueId());
        voiceReminderPrefs.put(player.getUniqueId(), next);
        saveStorage();
        return next;
    }

    // ==================== VOICE CALLS (1-ON-1 & GROUP CALLS) ====================

    public ActiveCall getActiveCall(UUID uuid) {
        return uuid != null ? activeByParticipant.get(uuid) : null;
    }

    public ActiveCall getActiveCallByCallId(UUID callId) {
        return callId != null ? activeByCallId.get(callId) : null;
    }

    public PendingCall getIncomingCall(UUID uuid) {
        return uuid != null ? incomingByCallee.get(uuid) : null;
    }

    public PendingCall getPendingCall(UUID uuid) {
        if (uuid == null) return null;
        PendingCall incoming = incomingByCallee.get(uuid);
        if (incoming != null) return incoming;
        UUID outCallId = outgoingCallIdByHost.get(uuid);
        if (outCallId != null) {
            List<PendingCall> list = pendingByCallId.get(outCallId);
            if (list != null) {
                synchronized (list) {
                    if (!list.isEmpty()) {
                        return list.get(0);
                    }
                }
            }
        }
        return null;
    }

    public List<PendingCall> getOutgoingPendingCalls(UUID uuid) {
        if (uuid == null) return Collections.emptyList();
        ActiveCall active = activeByParticipant.get(uuid);
        UUID callId = active != null ? active.callId() : outgoingCallIdByHost.get(uuid);
        return getPendingCallsForCallId(callId);
    }

    public List<PendingCall> getPendingCallsForCallId(UUID callId) {
        if (callId == null) return Collections.emptyList();
        List<PendingCall> list = pendingByCallId.get(callId);
        if (list == null) return Collections.emptyList();
        synchronized (list) {
            return new ArrayList<>(list);
        }
    }

    public boolean isRingingForCall(UUID targetUuid, UUID callId) {
        if (targetUuid == null || callId == null) return false;
        PendingCall pc = incomingByCallee.get(targetUuid);
        return pc != null && callId.equals(pc.callId());
    }

    public boolean isInCall(UUID uuid) {
        return getActiveCall(uuid) != null;
    }

    public boolean hasIncomingCall(UUID uuid) {
        return uuid != null && incomingByCallee.containsKey(uuid);
    }

    public boolean hasOutgoingCall(UUID uuid) {
        return uuid != null && outgoingCallIdByHost.containsKey(uuid);
    }

    public boolean isBusy(UUID uuid) {
        return isInCall(uuid) || hasIncomingCall(uuid) || hasOutgoingCall(uuid);
    }

    public List<CallLogEntry> getRecentCalls(UUID uuid) {
        Deque<CallLogEntry> dq = recentCalls.get(uuid);
        if (dq == null) return Collections.emptyList();
        synchronized (dq) {
            return new ArrayList<>(dq);
        }
    }

    private void addCallLog(UUID self, UUID otherUuid, String otherName, boolean outgoing, String outcome, long durationMs) {
        Deque<CallLogEntry> dq = recentCalls.computeIfAbsent(self, k -> new ArrayDeque<>());
        synchronized (dq) {
            dq.addFirst(new CallLogEntry(otherName, otherUuid, outgoing, outcome, durationMs, System.currentTimeMillis()));
            while (dq.size() > MAX_RECENT_CALLS) {
                dq.removeLast();
            }
        }
    }

    private void addPending(PendingCall pending) {
        incomingByCallee.put(pending.calleeUuid(), pending);
        List<PendingCall> list = pendingByCallId.computeIfAbsent(
                pending.callId(), k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (list) {
            list.add(pending);
        }
    }

    private boolean removePending(PendingCall pending) {
        if (pending == null) return false;
        boolean removedIncoming = incomingByCallee.remove(pending.calleeUuid(), pending);
        List<PendingCall> list = pendingByCallId.get(pending.callId());
        boolean removedList = false;
        boolean nowEmpty = true;
        if (list != null) {
            synchronized (list) {
                removedList = list.remove(pending);
                nowEmpty = list.isEmpty();
                if (nowEmpty) {
                    pendingByCallId.remove(pending.callId(), list);
                }
            }
        }
        if (nowEmpty && !activeByCallId.containsKey(pending.callId())) {
            outgoingCallIdByHost.remove(pending.callerUuid(), pending.callId());
        }
        return removedIncoming || removedList;
    }

    private List<PendingCall> cancelAllPendingForCallId(UUID callId) {
        if (callId == null) return Collections.emptyList();
        List<PendingCall> list = pendingByCallId.remove(callId);
        if (list == null) return Collections.emptyList();
        List<PendingCall> snapshot;
        synchronized (list) {
            snapshot = new ArrayList<>(list);
            list.clear();
        }
        for (PendingCall pc : snapshot) {
            incomingByCallee.remove(pc.calleeUuid(), pc);
            outgoingCallIdByHost.remove(pc.callerUuid(), callId);
        }
        return snapshot;
    }

    public String describeGroupInvitePeers(PendingCall pending) {
        if (pending == null) return "";
        List<String> names = new ArrayList<>();
        ActiveCall existing = activeByCallId.get(pending.callId());
        if (existing != null) {
            for (String n : existing.otherNamesList(pending.callerUuid())) {
                if (!n.equalsIgnoreCase(pending.calleeName())) {
                    names.add(n);
                }
            }
        }
        for (PendingCall other : getPendingCallsForCallId(pending.callId())) {
            if (!other.calleeUuid().equals(pending.calleeUuid()) && !names.contains(other.calleeName())) {
                names.add(other.calleeName());
            }
        }
        if (names.isEmpty()) {
            return pending.groupLabel() != null && !pending.groupLabel().isBlank() ? pending.groupLabel() : "";
        }
        if (names.size() <= 2) {
            return String.join(", ", names);
        }
        return names.get(0) + ", " + names.get(1) + " +" + (names.size() - 2);
    }

    public boolean startCall(Player caller, Player callee) {
        MessageManager msg = plugin.getMessageManager();
        if (caller == null || callee == null) {
            return false;
        }
        rememberPlayer(caller);
        rememberPlayer(callee);

        // If already in an active call, seamlessly invite the target into this call (Group Call!)
        if (getActiveCall(caller.getUniqueId()) != null) {
            return inviteToActiveCall(caller, callee);
        }

        if (caller.getUniqueId().equals(callee.getUniqueId())) {
            msg.send(caller, "phone.call-self");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (!voiceBridge.isAvailable()) {
            msg.send(caller, "phone.voice-unavailable");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (!voiceBridge.isVoiceConnected(caller.getUniqueId())) {
            msg.send(caller, "phone.voice-self-not-connected");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (!voiceBridge.isVoiceConnected(callee.getUniqueId())) {
            msg.send(caller, "phone.voice-target-not-connected", "{player}", msg.escapeTags(callee.getName()));
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (hasIncomingCall(caller.getUniqueId()) || hasOutgoingCall(caller.getUniqueId())) {
            msg.send(caller, "phone.call-already-busy-self");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (isBusy(callee.getUniqueId())) {
            msg.send(caller, "phone.call-target-busy", "{player}", msg.escapeTags(callee.getName()));
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (isDnd(callee.getUniqueId())) {
            msg.send(caller, "phone.call-target-dnd", "{player}", msg.escapeTags(callee.getName()));
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }

        String cdKey = caller.getUniqueId() + ":" + callee.getUniqueId();
        long now = System.currentTimeMillis();
        Long last = callCooldowns.get(cdKey);
        if (last != null && now - last < CALL_COOLDOWN_MS) {
            msg.send(caller, "phone.call-cooldown");
            return false;
        }
        callCooldowns.put(cdKey, now);

        UUID callId = UUID.randomUUID();
        PendingCall pending = new PendingCall(
                callId,
                caller.getUniqueId(),
                caller.getName(),
                callee.getUniqueId(),
                callee.getName(),
                false,
                null,
                now
        );
        outgoingCallIdByHost.put(caller.getUniqueId(), callId);
        addPending(pending);

        msg.send(caller, "phone.call-ringing-caller", "{player}", msg.escapeTags(callee.getName()));
        msg.send(callee, "phone.call-incoming", "{player}", msg.escapeTags(caller.getName()));
        msg.sendActionBar(callee, "phone.call-incoming-actionbar", "{player}", msg.escapeTags(caller.getName()));

        playDialTone(caller);
        if (isRingtoneEnabled(callee.getUniqueId())) {
            playRingtone(callee);
        }
        return true;
    }

    public boolean startGroupCall(Player caller, Collection<Player> targets, String groupLabel) {
        MessageManager msg = plugin.getMessageManager();
        if (caller == null) return false;
        rememberPlayer(caller);

        if (getActiveCall(caller.getUniqueId()) != null) {
            return inviteManyToActiveCall(caller, targets);
        }

        if (!voiceBridge.isAvailable()) {
            msg.send(caller, "phone.voice-unavailable");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (!voiceBridge.isVoiceConnected(caller.getUniqueId())) {
            msg.send(caller, "phone.voice-self-not-connected");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (hasIncomingCall(caller.getUniqueId()) || hasOutgoingCall(caller.getUniqueId())) {
            msg.send(caller, "phone.call-already-busy-self");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }

        // Deduplicate & filter eligible targets (up to MAX_GROUP_CALL_MEMBERS - 1)
        long now = System.currentTimeMillis();
        List<Player> valid = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        seen.add(caller.getUniqueId());
        int rawCandidates = 0;
        Player singleCandidate = null;

        if (targets != null) {
            for (Player t : targets) {
                if (t == null || !t.isOnline() || !seen.add(t.getUniqueId())) {
                    continue;
                }
                rawCandidates++;
                singleCandidate = t;
                rememberPlayer(t);
                if (!voiceBridge.isVoiceConnected(t.getUniqueId()) || isBusy(t.getUniqueId()) || isDnd(t.getUniqueId())) {
                    continue;
                }
                String cdKey = caller.getUniqueId() + ":" + t.getUniqueId();
                Long last = callCooldowns.get(cdKey);
                if (last != null && now - last < CALL_COOLDOWN_MS) {
                    continue;
                }
                valid.add(t);
                if (valid.size() >= MAX_GROUP_CALL_MEMBERS - 1) {
                    break;
                }
            }
        }

        if (valid.isEmpty()) {
            if (rawCandidates == 1 && singleCandidate != null) {
                return startCall(caller, singleCandidate); // Shows exact reason for the single player
            }
            msg.send(caller, "phone.call-group-no-valid-targets");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }

        if (valid.size() == 1 && (groupLabel == null || groupLabel.isBlank())) {
            return startCall(caller, valid.get(0));
        }

        UUID callId = UUID.randomUUID();
        outgoingCallIdByHost.put(caller.getUniqueId(), callId);
        List<PendingCall> created = new ArrayList<>(valid.size());
        List<String> validNames = new ArrayList<>(valid.size());
        for (Player t : valid) {
            callCooldowns.put(caller.getUniqueId() + ":" + t.getUniqueId(), now);
            PendingCall pc = new PendingCall(
                    callId,
                    caller.getUniqueId(),
                    caller.getName(),
                    t.getUniqueId(),
                    t.getName(),
                    true,
                    groupLabel,
                    now
            );
            addPending(pc);
            created.add(pc);
            validNames.add(t.getName());
        }

        String joinedNames = msg.escapeTags(String.join(", ", validNames));
        msg.send(caller, "phone.call-group-ringing-caller",
                "{count}", String.valueOf(valid.size()),
                "{players}", joinedNames);
        playDialTone(caller);

        for (int i = 0; i < valid.size(); i++) {
            Player t = valid.get(i);
            PendingCall pc = created.get(i);
            String peers = describeGroupInvitePeers(pc);
            String peerHint = peers.isEmpty() ? "" : " (" + msg.escapeTags(peers) + ")";
            msg.send(t, "phone.call-group-incoming",
                    "{player}", msg.escapeTags(caller.getName()),
                    "{others}", peerHint);
            msg.sendActionBar(t, "phone.call-group-incoming-actionbar",
                    "{player}", msg.escapeTags(caller.getName()));
            if (isRingtoneEnabled(t.getUniqueId())) {
                playRingtone(t);
            }
        }
        return true;
    }

    public boolean startPartyCall(Player caller) {
        MessageManager msg = plugin.getMessageManager();
        if (caller == null) return false;
        String partyName = McMmoPartyHelper.getPartyName(caller);
        if (partyName == null || partyName.isBlank()) {
            msg.send(caller, "phone.call-party-no-party");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        ActiveCall active = getActiveCall(caller.getUniqueId());
        List<Player> teammates = new ArrayList<>();
        for (Player m : McMmoPartyHelper.getOnlinePartyMembers(partyName)) {
            if (m.getUniqueId().equals(caller.getUniqueId())) continue;
            if (active != null && (active.involves(m.getUniqueId()) || isRingingForCall(m.getUniqueId(), active.callId()))) {
                continue;
            }
            teammates.add(m);
        }
        if (teammates.isEmpty()) {
            msg.send(caller, "phone.call-party-none-online");
            caller.playSound(caller.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        return startGroupCall(caller, teammates, partyName);
    }

    public boolean inviteToActiveCall(Player inviter, Player target) {
        MessageManager msg = plugin.getMessageManager();
        if (inviter == null || target == null) return false;
        rememberPlayer(inviter);
        rememberPlayer(target);

        ActiveCall active = getActiveCall(inviter.getUniqueId());
        if (active == null) {
            return startCall(inviter, target);
        }
        if (inviter.getUniqueId().equals(target.getUniqueId())) {
            msg.send(inviter, "phone.call-self");
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (active.involves(target.getUniqueId())) {
            msg.send(inviter, "phone.call-already-in-call", "{player}", msg.escapeTags(target.getName()));
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (isRingingForCall(target.getUniqueId(), active.callId())) {
            msg.send(inviter, "phone.call-already-ringing", "{player}", msg.escapeTags(target.getName()));
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        int pendingCount = getPendingCallsForCallId(active.callId()).size();
        if (active.size() + pendingCount >= MAX_GROUP_CALL_MEMBERS) {
            msg.send(inviter, "phone.call-group-full", "{max}", String.valueOf(MAX_GROUP_CALL_MEMBERS));
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (!voiceBridge.isAvailable() || !voiceBridge.isVoiceConnected(target.getUniqueId())) {
            msg.send(inviter, "phone.voice-target-not-connected", "{player}", msg.escapeTags(target.getName()));
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (isBusy(target.getUniqueId())) {
            msg.send(inviter, "phone.call-target-busy", "{player}", msg.escapeTags(target.getName()));
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (isDnd(target.getUniqueId())) {
            msg.send(inviter, "phone.call-target-dnd", "{player}", msg.escapeTags(target.getName()));
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }

        String cdKey = inviter.getUniqueId() + ":" + target.getUniqueId();
        long now = System.currentTimeMillis();
        Long last = callCooldowns.get(cdKey);
        if (last != null && now - last < CALL_COOLDOWN_MS) {
            msg.send(inviter, "phone.call-cooldown");
            return false;
        }
        callCooldowns.put(cdKey, now);

        active.setGroupCall(true);
        PendingCall pc = new PendingCall(
                active.callId(),
                inviter.getUniqueId(),
                inviter.getName(),
                target.getUniqueId(),
                target.getName(),
                true,
                active.groupLabel(),
                now
        );
        addPending(pc);

        msg.send(inviter, "phone.call-group-inviting-caller", "{player}", msg.escapeTags(target.getName()));
        playDialTone(inviter);

        for (UUID uid : active.participantUuids()) {
            if (uid.equals(inviter.getUniqueId())) continue;
            Player p = Bukkit.getPlayer(uid);
            if (p != null && p.isOnline()) {
                msg.send(p, "phone.call-member-invited",
                        "{inviter}", msg.escapeTags(inviter.getName()),
                        "{player}", msg.escapeTags(target.getName()));
            }
        }

        String peers = describeGroupInvitePeers(pc);
        String peerHint = peers.isEmpty() ? "" : " (" + msg.escapeTags(peers) + ")";
        msg.send(target, "phone.call-group-incoming",
                "{player}", msg.escapeTags(inviter.getName()),
                "{others}", peerHint);
        msg.sendActionBar(target, "phone.call-group-incoming-actionbar",
                "{player}", msg.escapeTags(inviter.getName()));
        if (isRingtoneEnabled(target.getUniqueId())) {
            playRingtone(target);
        }
        return true;
    }

    public boolean inviteManyToActiveCall(Player inviter, Collection<Player> targets) {
        MessageManager msg = plugin.getMessageManager();
        if (inviter == null) return false;
        ActiveCall active = getActiveCall(inviter.getUniqueId());
        if (active == null) {
            return startGroupCall(inviter, targets, null);
        }
        int capacity = MAX_GROUP_CALL_MEMBERS - active.size() - getPendingCallsForCallId(active.callId()).size();
        if (capacity <= 0) {
            msg.send(inviter, "phone.call-group-full", "{max}", String.valueOf(MAX_GROUP_CALL_MEMBERS));
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        long now = System.currentTimeMillis();
        List<Player> valid = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        seen.add(inviter.getUniqueId());
        if (targets != null) {
            for (Player t : targets) {
                if (t == null || !t.isOnline() || !seen.add(t.getUniqueId())) continue;
                if (active.involves(t.getUniqueId()) || isRingingForCall(t.getUniqueId(), active.callId())) continue;
                if (!voiceBridge.isVoiceConnected(t.getUniqueId()) || isBusy(t.getUniqueId()) || isDnd(t.getUniqueId())) continue;
                Long last = callCooldowns.get(inviter.getUniqueId() + ":" + t.getUniqueId());
                if (last != null && now - last < CALL_COOLDOWN_MS) continue;
                valid.add(t);
                if (valid.size() >= capacity) break;
            }
        }
        if (valid.isEmpty()) {
            msg.send(inviter, "phone.call-group-no-valid-targets");
            inviter.playSound(inviter.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (valid.size() == 1) {
            return inviteToActiveCall(inviter, valid.get(0));
        }

        active.setGroupCall(true);
        List<String> names = new ArrayList<>(valid.size());
        List<PendingCall> created = new ArrayList<>(valid.size());
        for (Player t : valid) {
            callCooldowns.put(inviter.getUniqueId() + ":" + t.getUniqueId(), now);
            PendingCall pc = new PendingCall(
                    active.callId(),
                    inviter.getUniqueId(),
                    inviter.getName(),
                    t.getUniqueId(),
                    t.getName(),
                    true,
                    active.groupLabel(),
                    now
            );
            addPending(pc);
            created.add(pc);
            names.add(t.getName());
        }
        String joined = msg.escapeTags(String.join(", ", names));
        msg.send(inviter, "phone.call-group-inviting-many",
                "{count}", String.valueOf(valid.size()),
                "{players}", joined);
        playDialTone(inviter);

        for (UUID uid : active.participantUuids()) {
            if (uid.equals(inviter.getUniqueId())) continue;
            Player p = Bukkit.getPlayer(uid);
            if (p != null && p.isOnline()) {
                msg.send(p, "phone.call-member-invited",
                        "{inviter}", msg.escapeTags(inviter.getName()),
                        "{player}", joined);
            }
        }

        for (int i = 0; i < valid.size(); i++) {
            Player t = valid.get(i);
            PendingCall pc = created.get(i);
            String peers = describeGroupInvitePeers(pc);
            String peerHint = peers.isEmpty() ? "" : " (" + msg.escapeTags(peers) + ")";
            msg.send(t, "phone.call-group-incoming",
                    "{player}", msg.escapeTags(inviter.getName()),
                    "{others}", peerHint);
            msg.sendActionBar(t, "phone.call-group-incoming-actionbar",
                    "{player}", msg.escapeTags(inviter.getName()));
            if (isRingtoneEnabled(t.getUniqueId())) {
                playRingtone(t);
            }
        }
        return true;
    }

    public boolean acceptCall(Player callee) {
        MessageManager msg = plugin.getMessageManager();
        PendingCall pending = getIncomingCall(callee.getUniqueId());
        if (pending == null) {
            msg.send(callee, "phone.call-no-incoming");
            callee.playSound(callee.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        removePending(pending);

        if (!voiceBridge.isAvailable() || !voiceBridge.isVoiceConnected(callee.getUniqueId())) {
            msg.send(callee, "phone.voice-unavailable");
            return false;
        }

        // Branch 1: Joining an already-active 1-on-1 or Group Call!
        ActiveCall existing = activeByCallId.get(pending.callId());
        if (existing != null) {
            synchronized (existing) {
                if (activeByCallId.get(existing.callId()) != existing) {
                    msg.send(callee, "phone.call-caller-offline", "{player}", msg.escapeTags(pending.callerName()));
                    return false;
                }
                if (existing.size() >= MAX_GROUP_CALL_MEMBERS) {
                    msg.send(callee, "phone.call-group-full", "{max}", String.valueOf(MAX_GROUP_CALL_MEMBERS));
                    return false;
                }
                String prevGroup = voiceBridge.saveCurrentGroupForRestore(callee.getUniqueId());
                voiceBridge.addAllowedMember(existing.groupId(), callee.getUniqueId());
                if (!voiceBridge.moveToGroup(callee.getUniqueId(), existing.groupId())) {
                    voiceBridge.removeAllowedMember(existing.groupId(), callee.getUniqueId());
                    voiceBridge.clearSavedPreviousGroup(callee.getUniqueId());
                    msg.send(callee, "phone.voice-unavailable");
                    return false;
                }
                existing.setGroupCall(true);
                existing.addParticipant(callee.getUniqueId(), callee.getName());
                activeByParticipant.put(callee.getUniqueId(), existing);

                String othersEscaped = msg.escapeTags(existing.otherName(callee.getUniqueId()));
                String countStr = String.valueOf(existing.size());
                callee.playSound(callee.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.85f, 1.35f);
                msg.send(callee, "phone.call-group-joined",
                        "{members}", othersEscaped,
                        "{count}", countStr);
                if (prevGroup != null) {
                    msg.send(callee, "phone.call-group-paused", "{group}", msg.escapeTags(prevGroup));
                }
                msg.sendActionBar(callee, "phone.call-group-connected-actionbar",
                        "{members}", othersEscaped,
                        "{count}", countStr);

                for (UUID uid : existing.participantUuids()) {
                    if (uid.equals(callee.getUniqueId())) continue;
                    Player p = Bukkit.getPlayer(uid);
                    if (p != null && p.isOnline()) {
                        msg.send(p, "phone.call-member-joined",
                                "{player}", msg.escapeTags(callee.getName()),
                                "{count}", countStr);
                        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.75f, 1.45f);
                    }
                }
                return true;
            }
        }

        // Branch 2: First answer — establish the SVC call group and connect caller + callee
        Player caller = Bukkit.getPlayer(pending.callerUuid());
        outgoingCallIdByHost.remove(pending.callerUuid(), pending.callId());

        if (caller == null || !caller.isOnline()) {
            cancelAllPendingForCallId(pending.callId());
            msg.send(callee, "phone.call-caller-offline", "{player}", msg.escapeTags(pending.callerName()));
            return false;
        }
        if (!voiceBridge.isVoiceConnected(caller.getUniqueId())) {
            cancelAllPendingForCallId(pending.callId());
            msg.send(callee, "phone.voice-unavailable");
            msg.send(caller, "phone.voice-unavailable");
            return false;
        }

        // Save both participants' existing SVC groups so we can restore them on hangup
        String prevGroupA = voiceBridge.saveCurrentGroupForRestore(caller.getUniqueId());
        String prevGroupB = voiceBridge.saveCurrentGroupForRestore(callee.getUniqueId());

        // Simple Voice Chat enforces a strict 16-char max group name
        String groupName;
        if (pending.groupCall()) {
            if (pending.groupLabel() != null && !pending.groupLabel().isBlank() && pending.groupLabel().length() <= 16) {
                groupName = pending.groupLabel();
            } else {
                groupName = "Group Call";
            }
        } else {
            String bothNames = caller.getName() + " & " + callee.getName();
            groupName = bothNames.length() <= 16 ? bothNames : "sPhone Call";
        }
        String secret = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        UUID groupId = voiceBridge.createOpenCallGroup(groupName, secret, Set.of(caller.getUniqueId(), callee.getUniqueId()));
        if (groupId == null) {
            voiceBridge.clearSavedPreviousGroup(caller.getUniqueId());
            voiceBridge.clearSavedPreviousGroup(callee.getUniqueId());
            cancelAllPendingForCallId(pending.callId());
            msg.send(callee, "phone.voice-unavailable");
            msg.send(caller, "phone.voice-unavailable");
            return false;
        }

        boolean movedA = voiceBridge.moveToGroup(caller.getUniqueId(), groupId);
        boolean movedB = voiceBridge.moveToGroup(callee.getUniqueId(), groupId);
        if (!movedA || !movedB) {
            voiceBridge.leaveCallAndRestorePreviousGroup(caller.getUniqueId(), groupId);
            voiceBridge.leaveCallAndRestorePreviousGroup(callee.getUniqueId(), groupId);
            voiceBridge.removeGroup(groupId);
            cancelAllPendingForCallId(pending.callId());
            msg.send(callee, "phone.voice-unavailable");
            msg.send(caller, "phone.voice-unavailable");
            return false;
        }

        ActiveCall active = new ActiveCall(
                pending.callId(),
                groupId,
                caller.getUniqueId(),
                caller.getName(),
                callee.getUniqueId(),
                callee.getName(),
                pending.groupCall(),
                pending.groupLabel(),
                System.currentTimeMillis()
        );
        activeByParticipant.put(caller.getUniqueId(), active);
        activeByParticipant.put(callee.getUniqueId(), active);
        activeByCallId.put(active.callId(), active);
        activeByGroupId.put(groupId, active);

        caller.playSound(caller.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.85f, 1.35f);
        callee.playSound(callee.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.85f, 1.35f);

        if (active.isGroupCall()) {
            String countStr = String.valueOf(active.size());
            msg.send(caller, "phone.call-group-connected",
                    "{members}", msg.escapeTags(callee.getName()),
                    "{count}", countStr);
            msg.send(callee, "phone.call-group-connected",
                    "{members}", msg.escapeTags(caller.getName()),
                    "{count}", countStr);
            msg.sendActionBar(caller, "phone.call-group-connected-actionbar",
                    "{members}", msg.escapeTags(callee.getName()),
                    "{count}", countStr);
            msg.sendActionBar(callee, "phone.call-group-connected-actionbar",
                    "{members}", msg.escapeTags(caller.getName()),
                    "{count}", countStr);
        } else {
            msg.send(caller, "phone.call-connected", "{player}", msg.escapeTags(callee.getName()));
            msg.send(callee, "phone.call-connected", "{player}", msg.escapeTags(caller.getName()));
            msg.sendActionBar(caller, "phone.call-connected-actionbar", "{player}", msg.escapeTags(callee.getName()));
            msg.sendActionBar(callee, "phone.call-connected-actionbar", "{player}", msg.escapeTags(caller.getName()));
        }
        if (prevGroupA != null) {
            msg.send(caller, "phone.call-group-paused", "{group}", msg.escapeTags(prevGroupA));
        }
        if (prevGroupB != null) {
            msg.send(callee, "phone.call-group-paused", "{group}", msg.escapeTags(prevGroupB));
        }
        return true;
    }

    public boolean declineCall(Player callee) {
        MessageManager msg = plugin.getMessageManager();
        PendingCall pending = getIncomingCall(callee.getUniqueId());
        if (pending == null) {
            msg.send(callee, "phone.call-no-incoming");
            return false;
        }
        removePending(pending);

        addCallLog(pending.callerUuid(), pending.calleeUuid(), pending.calleeName(), true, "declined", 0L);
        addCallLog(pending.calleeUuid(), pending.callerUuid(), pending.callerName(), false, "declined", 0L);

        msg.send(callee, "phone.call-declined-self", "{player}", msg.escapeTags(pending.callerName()));
        callee.playSound(callee.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.8f);

        Player caller = Bukkit.getPlayer(pending.callerUuid());
        if (caller != null && caller.isOnline()) {
            msg.send(caller, "phone.call-declined-caller", "{player}", msg.escapeTags(callee.getName()));
            caller.playSound(caller.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.7f);
        }
        return true;
    }

    public boolean endCall(Player actor) {
        MessageManager msg = plugin.getMessageManager();
        UUID uuid = actor.getUniqueId();

        // 1. Decline incoming ring
        if (hasIncomingCall(uuid)) {
            return declineCall(actor);
        }

        // 2. Cancel unestablished outgoing call (1-on-1 or multi-ring group call)
        UUID outgoingCallId = outgoingCallIdByHost.remove(uuid);
        if (outgoingCallId != null) {
            List<PendingCall> cancelled = cancelAllPendingForCallId(outgoingCallId);
            if (!cancelled.isEmpty()) {
                for (PendingCall pc : cancelled) {
                    addCallLog(pc.callerUuid(), pc.calleeUuid(), pc.calleeName(), true, "cancelled", 0L);
                    addCallLog(pc.calleeUuid(), pc.callerUuid(), pc.callerName(), false, "missed", 0L);
                    Player callee = Bukkit.getPlayer(pc.calleeUuid());
                    if (callee != null && callee.isOnline()) {
                        msg.send(callee, "phone.call-missed", "{player}", msg.escapeTags(actor.getName()));
                    }
                }
                if (cancelled.size() == 1) {
                    msg.send(actor, "phone.call-cancelled", "{player}", msg.escapeTags(cancelled.get(0).calleeName()));
                } else {
                    msg.send(actor, "phone.call-group-cancelled", "{count}", String.valueOf(cancelled.size()));
                }
                actor.playSound(actor.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.8f);
                return true;
            }
        }

        // 3. Leave or terminate active call
        ActiveCall active = getActiveCall(uuid);
        if (active == null) {
            msg.send(actor, "phone.call-none-active");
            return false;
        }
        leaveOrTerminateCall(active, uuid, false);
        return true;
    }

    private void leaveOrTerminateCall(ActiveCall active, UUID leavingUuid, boolean disconnected) {
        if (active == null || leavingUuid == null) return;
        synchronized (active) {
            if (!active.involves(leavingUuid)) {
                return;
            }
            // If 2 or fewer members are currently in the call, leaving ends the whole call
            if (active.size() <= 2) {
                terminateActiveCall(active, leavingUuid, disconnected);
                return;
            }

            // 3+ members in Group Call: remove ONLY the leaving participant and keep everyone else connected!
            String leaverName = active.removeParticipant(leavingUuid);
            if (leaverName == null) leaverName = getKnownName(leavingUuid);
            activeByParticipant.remove(leavingUuid, active);
            voiceBridge.removeAllowedMember(active.groupId(), leavingUuid);
            String restoredGroup = voiceBridge.leaveCallAndRestorePreviousGroup(leavingUuid, active.groupId());

            long durationMs = active.durationMs();
            String othersSummary = active.otherName(leavingUuid);
            addCallLog(leavingUuid, active.hostUuid(),
                    "Group: " + (othersSummary.isEmpty() ? active.hostName() : othersSummary),
                    leavingUuid.equals(active.hostUuid()), "answered", durationMs);

            MessageManager msg = plugin.getMessageManager();
            String dur = formatCallDuration(durationMs);

            if (!disconnected) {
                Player leaver = Bukkit.getPlayer(leavingUuid);
                if (leaver != null && leaver.isOnline()) {
                    msg.send(leaver, "phone.call-group-left", "{duration}", dur);
                    if (restoredGroup != null) {
                        msg.send(leaver, "phone.call-group-restored", "{group}", msg.escapeTags(restoredGroup));
                    }
                    leaver.playSound(leaver.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.85f);
                }
            }

            String remainingCount = String.valueOf(active.size());
            for (UUID uid : active.participantUuids()) {
                Player p = Bukkit.getPlayer(uid);
                if (p != null && p.isOnline()) {
                    msg.send(p, "phone.call-member-left",
                            "{player}", msg.escapeTags(leaverName),
                            "{count}", remainingCount);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.75f);
                }
            }
        }
    }

    private void terminateActiveCall(ActiveCall active, UUID endedByUuid, boolean disconnected) {
        if (activeByGroupId.remove(active.groupId()) == null) {
            return; // Already terminated
        }
        activeByCallId.remove(active.callId(), active);

        // Cancel any lingering invites for this call
        List<PendingCall> cancelledInvites = cancelAllPendingForCallId(active.callId());
        MessageManager msg = plugin.getMessageManager();
        for (PendingCall pc : cancelledInvites) {
            Player callee = Bukkit.getPlayer(pc.calleeUuid());
            if (callee != null && callee.isOnline()) {
                msg.send(callee, "phone.call-missed", "{player}", msg.escapeTags(pc.callerName()));
            }
        }

        List<UUID> participants = active.participantUuids();
        Map<UUID, String> restoredGroups = new HashMap<>();
        for (UUID uid : participants) {
            activeByParticipant.remove(uid, active);
            voiceBridge.removeAllowedMember(active.groupId(), uid);
            String restored = voiceBridge.leaveCallAndRestorePreviousGroup(uid, active.groupId());
            if (restored != null) {
                restoredGroups.put(uid, restored);
            }
        }
        voiceBridge.removeGroup(active.groupId());

        long durationMs = active.durationMs();
        String dur = formatCallDuration(durationMs);
        boolean wasGroup = active.isGroupCall();

        for (UUID participant : participants) {
            String otherSummary = active.otherName(participant);
            UUID peerUuid = participants.stream().filter(u -> !u.equals(participant)).findFirst().orElse(active.hostUuid());
            addCallLog(participant, peerUuid,
                    wasGroup ? ("Group: " + (otherSummary.isEmpty() ? active.hostName() : otherSummary)) : otherSummary,
                    participant.equals(active.hostUuid()), "answered", durationMs);

            Player p = Bukkit.getPlayer(participant);
            if (p == null || !p.isOnline()) continue;
            if (disconnected && participant.equals(endedByUuid)) continue;

            if (wasGroup) {
                msg.send(p, "phone.call-group-ended", "{duration}", dur);
            } else {
                msg.send(p, "phone.call-ended",
                        "{player}", msg.escapeTags(otherSummary),
                        "{duration}", dur);
            }
            String restoredGroup = restoredGroups.get(participant);
            if (restoredGroup != null) {
                msg.send(p, "phone.call-group-restored", "{group}", msg.escapeTags(restoredGroup));
            }
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.85f);
        }
    }

    private void tickPendingCalls() {
        tickCounter++;

        // Active-call watchdog: automatically leave/hang up if any participant disconnects or leaves/switches SVC group
        if (!activeByGroupId.isEmpty()) {
            for (ActiveCall active : new ArrayList<>(activeByGroupId.values())) {
                for (UUID uid : active.participantUuids()) {
                    Player p = Bukkit.getPlayer(uid);
                    if (p == null || !p.isOnline()) {
                        leaveOrTerminateCall(active, uid, true);
                        continue;
                    }
                    UUID curGroup = voiceBridge.getCurrentGroupId(uid);
                    if (!active.groupId().equals(curGroup)) {
                        leaveOrTerminateCall(active, uid, false);
                    }
                }
            }
        }

        if (pendingByCallId.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        MessageManager msg = plugin.getMessageManager();
        Set<UUID> dialTonePlayed = new HashSet<>();

        for (UUID callId : new ArrayList<>(pendingByCallId.keySet())) {
            List<PendingCall> rings = getPendingCallsForCallId(callId);
            ActiveCall existingActive = activeByCallId.get(callId);

            for (PendingCall pending : rings) {
                Player caller = Bukkit.getPlayer(pending.callerUuid());
                Player callee = Bukkit.getPlayer(pending.calleeUuid());

                if ((caller == null || !caller.isOnline()) && existingActive == null) {
                    removePending(pending);
                    if (callee != null && callee.isOnline()) {
                        msg.send(callee, "phone.call-missed", "{player}", msg.escapeTags(pending.callerName()));
                    }
                    continue;
                }
                if (callee == null || !callee.isOnline()) {
                    removePending(pending);
                    if (caller != null && caller.isOnline()) {
                        msg.send(caller, "phone.call-target-offline", "{player}", msg.escapeTags(pending.calleeName()));
                    }
                    continue;
                }
                if (now - pending.createdAt() >= RING_TIMEOUT_MS) {
                    removePending(pending);
                    addCallLog(pending.callerUuid(), pending.calleeUuid(), pending.calleeName(), true, "missed", 0L);
                    addCallLog(pending.calleeUuid(), pending.callerUuid(), pending.callerName(), false, "missed", 0L);
                    if (caller != null && caller.isOnline()) {
                        msg.send(caller, "phone.call-no-answer", "{player}", msg.escapeTags(callee.getName()));
                        if (existingActive == null) {
                            caller.playSound(caller.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.7f);
                        }
                    }
                    msg.send(callee, "phone.call-missed", "{player}", msg.escapeTags(pending.callerName()));
                    continue;
                }
                // Ring every 2 seconds
                if (tickCounter % 2 == 0) {
                    if (isRingtoneEnabled(callee.getUniqueId())) {
                        playRingtone(callee);
                    }
                    if (pending.groupCall()) {
                        msg.sendActionBar(callee, "phone.call-group-incoming-actionbar",
                                "{player}", msg.escapeTags(pending.callerName()));
                    } else {
                        msg.sendActionBar(callee, "phone.call-incoming-actionbar",
                                "{player}", msg.escapeTags(pending.callerName()));
                    }
                    // Play dial tone once per tick for unestablished callers (skip while already chatting in a live call)
                    if (existingActive == null && caller != null && caller.isOnline()
                            && dialTonePlayed.add(caller.getUniqueId())) {
                        playDialTone(caller);
                    }
                }
            }
        }
    }

    private void handleVoiceGroupLeft(UUID playerUuid, UUID groupId) {
        svcGroupMicRemindedGroupId.remove(playerUuid);
        ActiveCall active = activeByGroupId.get(groupId);
        if (active != null && active.involves(playerUuid)) {
            callMicRemindedCallId.remove(playerUuid);
            leaveOrTerminateCall(active, playerUuid, false);
        }
    }

    private void handleVoiceDisconnect(UUID playerUuid) {
        ActiveCall active = getActiveCall(playerUuid);
        if (active != null) {
            callMicRemindedCallId.remove(playerUuid);
            leaveOrTerminateCall(active, playerUuid, true);
        }
    }

    // ==================== VOICE & MIC OFF PHONE REMINDERS ====================

    private void handleVoiceSpeaking(UUID speakerUuid, boolean whispering) {
        if (!plugin.getConfigManager().isPhoneVoiceRemindersEnabled()) {
            return;
        }
        Player speaker = Bukkit.getPlayer(speakerUuid);
        if (speaker == null || !speaker.isOnline()) {
            return;
        }
        long now = System.currentTimeMillis();
        long silentThreshold = plugin.getConfigManager().getPhoneVoiceSilentMicThresholdMs();
        String speakerSafe = plugin.getMessageManager().escapeTags(speaker.getName());

        Set<UUID> handledPeers = new HashSet<>();
        handledPeers.add(speakerUuid);

        // 1. Active 1-on-1 Call or Group Call (private reminder to the muted/deafened player — once per state/call)
        ActiveCall activeCall = getActiveCall(speakerUuid);
        if (activeCall != null) {
            boolean isGroup = activeCall.isGroupCall();
            for (UUID peerUuid : activeCall.participantUuids()) {
                if (!handledPeers.add(peerUuid)) {
                    continue;
                }
                Player peer = Bukkit.getPlayer(peerUuid);
                if (peer == null || !peer.isOnline() || !isVoiceRemindersEnabled(peerUuid)) {
                    continue;
                }
                if (voiceBridge.isVoiceDisabled(peerUuid)) {
                    if (voiceDisabledReminded.add(peerUuid)) {
                        sendPhoneVoiceReminder(peer,
                                isGroup ? "phone.voice-reminder-groupcall-disabled" : "phone.voice-reminder-call-disabled",
                                "{player}", speakerSafe);
                    }
                } else if (voiceBridge.isVoiceDisconnected(peerUuid)) {
                    if (voiceDisconnectedReminded.add(peerUuid)) {
                        sendPhoneVoiceReminder(peer,
                                "phone.voice-reminder-call-disconnected",
                                "{player}", speakerSafe);
                    }
                } else if (!activeCall.callId().equals(callMicRemindedCallId.get(peerUuid))) {
                    long joinedAt = activeCall.joinedAt(peerUuid);
                    long lastSpoke = voiceBridge.getLastSpokeAtMs(peerUuid);
                    if (now - joinedAt >= silentThreshold && lastSpoke < joinedAt) {
                        callMicRemindedCallId.put(peerUuid, activeCall.callId());
                        sendPhoneVoiceReminder(peer,
                                isGroup ? "phone.voice-reminder-groupcall-muted" : "phone.voice-reminder-call-muted",
                                "{player}", speakerSafe);
                    }
                }
            }
        }

        // 2. Regular Simple Voice Chat Group (non-call group — once per state/group stay)
        UUID speakerGroupId = voiceBridge.getCurrentGroupId(speakerUuid);
        if (speakerGroupId != null && (activeCall == null || !speakerGroupId.equals(activeCall.groupId()))) {
            String groupName = voiceBridge.getCurrentGroupName(speakerUuid);
            String groupSafe = plugin.getMessageManager().escapeTags(groupName != null ? groupName : "Voice Group");
            for (Player peer : Bukkit.getOnlinePlayers()) {
                UUID peerUuid = peer.getUniqueId();
                if (peerUuid.equals(speakerUuid)) {
                    continue;
                }
                if (!speakerGroupId.equals(voiceBridge.getCurrentGroupId(peerUuid))) {
                    continue;
                }
                if (!handledPeers.add(peerUuid) || !isVoiceRemindersEnabled(peerUuid)) {
                    continue;
                }
                if (voiceBridge.isVoiceDisabled(peerUuid)) {
                    if (voiceDisabledReminded.add(peerUuid)) {
                        sendPhoneVoiceReminder(peer,
                                "phone.voice-reminder-svcgroup-disabled",
                                "{player}", speakerSafe,
                                "{group}", groupSafe);
                    }
                } else if (voiceBridge.isVoiceDisconnected(peerUuid)) {
                    if (voiceDisconnectedReminded.add(peerUuid)) {
                        sendPhoneVoiceReminder(peer,
                                "phone.voice-reminder-call-disconnected",
                                "{player}", speakerSafe);
                    }
                } else if (!speakerGroupId.equals(svcGroupMicRemindedGroupId.get(peerUuid))) {
                    long lastSpoke = voiceBridge.getLastSpokeAtMs(peerUuid);
                    long joinAt = sessionJoinAt.getOrDefault(peerUuid, 0L);
                    if (lastSpoke == 0L && now - joinAt >= silentThreshold) {
                        svcGroupMicRemindedGroupId.put(peerUuid, speakerGroupId);
                        sendPhoneVoiceReminder(peer,
                                "phone.voice-reminder-svcgroup-muted",
                                "{player}", speakerSafe,
                                "{group}", groupSafe);
                    }
                }
            }
        }

        // 3. Proximity Speech (once only — resets only if player turns Voice Chat back ON or reconnects/rejoins)
        if (speaker.getGameMode() != GameMode.SPECTATOR && voiceBridge.doesSpeakerBroadcastProximity(speakerUuid)) {
            double maxRange = Math.min(plugin.getConfigManager().getPhoneVoiceProximityRange(), voiceBridge.getBroadcastRange());
            double effectiveRange = whispering ? Math.min(maxRange, 14.0) : maxRange;
            double rangeSq = effectiveRange * effectiveRange;
            double closeRange = Math.min(effectiveRange, 12.0);
            double closeRangeSq = closeRange * closeRange;
            Location speakerLoc = speaker.getLocation();

            for (Player listener : speaker.getWorld().getPlayers()) {
                UUID lUuid = listener.getUniqueId();
                if (!handledPeers.add(lUuid)) {
                    continue;
                }
                if (listener.getGameMode() == GameMode.SPECTATOR || !listener.canSee(speaker)) {
                    continue;
                }
                if (!voiceBridge.canHearProximity(lUuid)) {
                    continue;
                }
                double distSq = listener.getLocation().distanceSquared(speakerLoc);
                if (distSq > rangeSq) {
                    continue;
                }
                lastNearbySpeechAt.put(lUuid, now);
                lastNearbySpeaker.put(lUuid, speaker.getName());

                if (!isVoiceRemindersEnabled(lUuid)) {
                    continue;
                }
                if (voiceBridge.isVoiceDisabled(lUuid)) {
                    if (voiceDisabledReminded.add(lUuid)) {
                        sendPhoneVoiceReminder(listener,
                                "phone.voice-reminder-nearby-disabled",
                                "{player}", speakerSafe);
                    }
                } else if (voiceBridge.isVoiceDisconnected(lUuid)) {
                    if (voiceDisconnectedReminded.add(lUuid)) {
                        sendPhoneVoiceReminder(listener,
                                "phone.voice-reminder-nearby-disconnected",
                                "{player}", speakerSafe);
                    }
                } else if (!whispering
                        && distSq <= closeRangeSq
                        && voiceBridge.isVoiceInstalled(lUuid)
                        && voiceBridge.getLastSpokeAtMs(lUuid) == 0L
                        && !proximityMicRemindedSession.contains(lUuid)) {
                    long joinAt = sessionJoinAt.getOrDefault(lUuid, 0L);
                    if (now - joinAt >= Math.max(15_000L, silentThreshold)) {
                        proximityMicRemindedSession.add(lUuid);
                        sendPhoneVoiceReminder(listener,
                                "phone.voice-reminder-nearby-muted",
                                "{player}", speakerSafe);
                    }
                }
            }
        }
    }

    private void handleVoiceStateChanged(UUID playerUuid, boolean disabled, boolean disconnected) {
        // Always reset one-shot flags when the player turns Voice Chat back ON or reconnects
        if (!disabled) {
            voiceDisabledReminded.remove(playerUuid);
        }
        if (!disconnected) {
            voiceDisconnectedReminded.remove(playerUuid);
        }
        if (!plugin.getConfigManager().isPhoneVoiceRemindersEnabled() || !isVoiceRemindersEnabled(playerUuid)) {
            return;
        }
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null || !player.isOnline() || !disabled) {
            return;
        }

        long now = System.currentTimeMillis();
        ActiveCall active = getActiveCall(playerUuid);
        if (active != null) {
            if (voiceDisabledReminded.add(playerUuid)) {
                sendPhoneVoiceReminder(player, "phone.voice-reminder-self-disabled-in-call");
            }
            return;
        }

        String svcGroup = voiceBridge.getCurrentGroupName(playerUuid);
        if (svcGroup != null) {
            if (voiceDisabledReminded.add(playerUuid)) {
                sendPhoneVoiceReminder(player, "phone.voice-reminder-self-disabled-in-group",
                        "{group}", plugin.getMessageManager().escapeTags(svcGroup));
            }
            return;
        }

        Long nearbyAt = lastNearbySpeechAt.get(playerUuid);
        String nearbyName = lastNearbySpeaker.get(playerUuid);
        if (nearbyAt != null && nearbyName != null && now - nearbyAt <= 12_000L) {
            if (voiceDisabledReminded.add(playerUuid)) {
                sendPhoneVoiceReminder(player, "phone.voice-reminder-nearby-disabled",
                        "{player}", plugin.getMessageManager().escapeTags(nearbyName));
            }
        }
    }

    private void sendPhoneVoiceReminder(Player recipient, String messageKey, String... replacements) {
        plugin.getMessageManager().send(recipient, messageKey, replacements);
        playVoiceReminderPing(recipient);
    }

    private void playVoiceReminderPing(Player player) {
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.45f, 1.45f);
    }

    private void playRingtone(Player player) {
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.85f, 1.25f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && hasIncomingCall(player.getUniqueId())) {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.85f, 1.55f);
            }
        }, 4L);
    }

    private void playDialTone(Player player) {
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.35f, 1.1f);
    }

    public static String formatCallDuration(long durationMs) {
        long secs = Math.max(0L, durationMs / 1000L);
        long mins = secs / 60L;
        long rem = secs % 60L;
        return String.format("%02d:%02d", mins, rem);
    }

    // ==================== TEXTS / OFFLINE MAIL ====================

    public List<PhoneMessage> getInbox(UUID uuid) {
        List<PhoneMessage> list = inboxes.get(uuid);
        if (list == null) return Collections.emptyList();
        synchronized (list) {
            return new ArrayList<>(list);
        }
    }

    public int getUnreadCount(UUID uuid) {
        List<PhoneMessage> list = inboxes.get(uuid);
        if (list == null) return 0;
        int count = 0;
        synchronized (list) {
            for (PhoneMessage m : list) {
                if (!m.read()) count++;
            }
        }
        return count;
    }

    public boolean sendText(Player sender, UUID targetUuid, String targetName, String rawBody) {
        MessageManager msg = plugin.getMessageManager();
        if (sender == null || targetUuid == null) {
            return false;
        }
        rememberPlayer(sender);
        if (sender.getUniqueId().equals(targetUuid)) {
            msg.send(sender, "phone.text-self");
            sender.playSound(sender.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        String cleanBody = rawBody == null ? "" : rawBody.replace('\n', ' ').replace('\r', ' ').trim();
        if (cleanBody.isEmpty()) {
            msg.send(sender, "phone.text-empty");
            return false;
        }
        if (cleanBody.length() > MAX_TEXT_LENGTH) {
            cleanBody = cleanBody.substring(0, MAX_TEXT_LENGTH);
        }

        long now = System.currentTimeMillis();
        Long last = textCooldowns.get(sender.getUniqueId());
        if (last != null && now - last < TEXT_COOLDOWN_MS) {
            msg.send(sender, "phone.text-cooldown");
            return false;
        }
        textCooldowns.put(sender.getUniqueId(), now);

        String resolvedTarget = targetName != null && !targetName.isBlank() ? targetName : getKnownName(targetUuid);
        String id = Long.toString(now, 36) + Integer.toString(new Random().nextInt(1296), 36);
        PhoneMessage pm = new PhoneMessage(id, sender.getUniqueId(), sender.getName(), cleanBody, now, false);

        List<PhoneMessage> targetInbox = inboxes.computeIfAbsent(targetUuid, k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (targetInbox) {
            targetInbox.add(0, pm);
            while (targetInbox.size() > MAX_MESSAGES_PER_PLAYER) {
                targetInbox.remove(targetInbox.size() - 1);
            }
        }
        saveStorage();

        String safeBody = msg.escapeTags(cleanBody);
        String safeTarget = msg.escapeTags(resolvedTarget);
        String safeSender = msg.escapeTags(sender.getName());

        Player targetOnline = Bukkit.getPlayer(targetUuid);
        if (targetOnline != null && targetOnline.isOnline()) {
            msg.send(sender, "phone.text-sent-online", "{player}", safeTarget, "{msg}", safeBody);
            sender.playSound(sender.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.55f, 1.5f);

            if (!isDnd(targetUuid)) {
                msg.send(targetOnline, "phone.text-received",
                        "{player}", safeSender,
                        "{raw_player}", sender.getName(),
                        "{msg}", safeBody);
                msg.sendActionBar(targetOnline, "phone.text-received-actionbar",
                        "{player}", safeSender,
                        "{msg}", msg.escapeTags(truncate(cleanBody, 38)));
                targetOnline.playSound(targetOnline.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.75f, 1.75f);
            }
        } else {
            msg.send(sender, "phone.text-sent-offline", "{player}", safeTarget, "{msg}", safeBody);
            sender.playSound(sender.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.55f, 1.3f);
        }
        return true;
    }

    public PhoneMessage markMessageRead(UUID ownerUuid, String messageId) {
        List<PhoneMessage> list = inboxes.get(ownerUuid);
        if (list == null || messageId == null) return null;
        synchronized (list) {
            for (int i = 0; i < list.size(); i++) {
                PhoneMessage m = list.get(i);
                if (m.id().equals(messageId)) {
                    if (!m.read()) {
                        PhoneMessage updated = new PhoneMessage(m.id(), m.senderUuid(), m.senderName(), m.body(), m.timestamp(), true);
                        list.set(i, updated);
                        saveStorage();
                        return updated;
                    }
                    return m;
                }
            }
        }
        return null;
    }

    public int markAllRead(UUID ownerUuid) {
        List<PhoneMessage> list = inboxes.get(ownerUuid);
        if (list == null) return 0;
        int changed = 0;
        synchronized (list) {
            for (int i = 0; i < list.size(); i++) {
                PhoneMessage m = list.get(i);
                if (!m.read()) {
                    list.set(i, new PhoneMessage(m.id(), m.senderUuid(), m.senderName(), m.body(), m.timestamp(), true));
                    changed++;
                }
            }
        }
        if (changed > 0) saveStorage();
        return changed;
    }

    public boolean deleteMessage(UUID ownerUuid, String messageId) {
        List<PhoneMessage> list = inboxes.get(ownerUuid);
        if (list == null || messageId == null) return false;
        boolean removed;
        synchronized (list) {
            removed = list.removeIf(m -> m.id().equals(messageId));
        }
        if (removed) saveStorage();
        return removed;
    }

    public int clearReadMessages(UUID ownerUuid) {
        List<PhoneMessage> list = inboxes.get(ownerUuid);
        if (list == null) return 0;
        int before;
        int after;
        synchronized (list) {
            before = list.size();
            list.removeIf(PhoneMessage::read);
            after = list.size();
        }
        int removed = before - after;
        if (removed > 0) saveStorage();
        return removed;
    }

    // ==================== WAYPOINTS / NOTES ====================

    public List<PhoneWaypoint> getWaypoints(UUID uuid) {
        List<PhoneWaypoint> list = waypoints.get(uuid);
        if (list == null) return Collections.emptyList();
        synchronized (list) {
            return new ArrayList<>(list);
        }
    }

    public boolean addWaypoint(Player player, String rawName) {
        MessageManager msg = plugin.getMessageManager();
        String name = rawName == null ? "" : rawName.replace('\n', ' ').replace('\r', ' ').trim();
        if (name.isEmpty()) {
            msg.send(player, "phone.wp-invalid-name");
            return false;
        }
        if (name.length() > MAX_WAYPOINT_NAME_LENGTH) {
            name = name.substring(0, MAX_WAYPOINT_NAME_LENGTH);
        }
        List<PhoneWaypoint> list = waypoints.computeIfAbsent(player.getUniqueId(), k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (list) {
            if (list.size() >= MAX_WAYPOINTS_PER_PLAYER) {
                msg.send(player, "phone.wp-limit-reached", "{max}", String.valueOf(MAX_WAYPOINTS_PER_PLAYER));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                return false;
            }
            Location loc = player.getLocation();
            String worldName = loc.getWorld() != null ? loc.getWorld().getName() : "world";
            long now = System.currentTimeMillis();
            String id = Long.toString(now, 36) + Integer.toString(new Random().nextInt(1296), 36);
            PhoneWaypoint wp = new PhoneWaypoint(id, name, worldName, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), now);
            list.add(wp);
        }
        saveStorage();
        Location loc = player.getLocation();
        msg.send(player, "phone.wp-saved",
                "{name}", msg.escapeTags(name),
                "{world}", formatWorldLabel(loc.getWorld() != null ? loc.getWorld().getName() : "world", "zh".equalsIgnoreCase(msg.resolveLanguage(player))),
                "{x}", String.valueOf(loc.getBlockX()),
                "{y}", String.valueOf(loc.getBlockY()),
                "{z}", String.valueOf(loc.getBlockZ()));
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.35f);
        return true;
    }

    public boolean deleteWaypoint(UUID ownerUuid, String wpId) {
        List<PhoneWaypoint> list = waypoints.get(ownerUuid);
        if (list == null || wpId == null) return false;
        boolean removed;
        synchronized (list) {
            removed = list.removeIf(w -> w.id().equals(wpId));
        }
        if (removed) saveStorage();
        return removed;
    }

    public void shareWaypointToParty(Player player, PhoneWaypoint wp) {
        MessageManager msg = plugin.getMessageManager();
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            msg.send(player, "phone.wp-no-party");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return;
        }
        List<Player> members = McMmoPartyHelper.getOnlinePartyMembers(partyName);
        for (Player member : members) {
            boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(member));
            msg.send(member, "phone.wp-shared-party",
                    "{player}", msg.escapeTags(player.getName()),
                    "{name}", msg.escapeTags(wp.name()),
                    "{world}", formatWorldLabel(wp.world(), zh),
                    "{x}", String.valueOf(wp.x()),
                    "{y}", String.valueOf(wp.y()),
                    "{z}", String.valueOf(wp.z()));
            if (!member.getUniqueId().equals(player.getUniqueId())) {
                member.playSound(member.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.5f);
            }
        }
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
    }

    public static String formatWorldLabel(String worldName, boolean zh) {
        if (worldName == null) return zh ? "主世界" : "Overworld";
        World w = Bukkit.getWorld(worldName);
        if (w != null) {
            return switch (w.getEnvironment()) {
                case NETHER -> zh ? "下界" : "Nether";
                case THE_END -> zh ? "末地" : "The End";
                default -> zh ? "主世界" : "Overworld";
            };
        }
        String lower = worldName.toLowerCase(Locale.ROOT);
        if (lower.contains("nether")) return zh ? "下界" : "Nether";
        if (lower.contains("end")) return zh ? "末地" : "The End";
        return zh ? "主世界" : "Overworld";
    }

    public static String formatDirectionArrow(Location from, int targetX, int targetZ) {
        double dx = targetX + 0.5 - from.getX();
        double dz = targetZ + 0.5 - from.getZ();
        if (dx * dx + dz * dz < 9.0) {
            return "●";
        }
        // Minecraft angles: +Z = South, -Z = North, +X = East, -X = West
        double angle = Math.toDegrees(Math.atan2(dz, dx)); // 0 = East, 90 = South, -90 = North, +-180 = West
        if (angle >= -22.5 && angle < 22.5) return "→ E";
        if (angle >= 22.5 && angle < 67.5) return "↘ SE";
        if (angle >= 67.5 && angle < 112.5) return "↓ S";
        if (angle >= 112.5 && angle < 157.5) return "↙ SW";
        if (angle >= 157.5 || angle < -157.5) return "← W";
        if (angle >= -157.5 && angle < -112.5) return "↖ NW";
        if (angle >= -112.5 && angle < -67.5) return "↑ N";
        return "↗ NE";
    }

    // ==================== CHAT PROMPTS (GUI COMPOSE / ADD WAYPOINT) ====================

    public void beginTextPrompt(Player player, UUID targetUuid, String targetName) {
        MessageManager msg = plugin.getMessageManager();
        pendingChatPrompts.put(player.getUniqueId(), new PendingChatPrompt(
                ChatPromptType.SEND_TEXT, targetUuid, targetName, System.currentTimeMillis() + CHAT_PROMPT_TTL_MS));
        player.closeInventory();
        msg.send(player, "phone.text-prompt", "{player}", msg.escapeTags(targetName));
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
    }

    public void beginWaypointPrompt(Player player) {
        MessageManager msg = plugin.getMessageManager();
        pendingChatPrompts.put(player.getUniqueId(), new PendingChatPrompt(
                ChatPromptType.ADD_WAYPOINT, null, null, System.currentTimeMillis() + CHAT_PROMPT_TTL_MS));
        player.closeInventory();
        msg.send(player, "phone.wp-prompt");
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        PendingChatPrompt prompt = pendingChatPrompts.get(player.getUniqueId());
        if (prompt == null) {
            return;
        }
        if (prompt.isExpired()) {
            pendingChatPrompts.remove(player.getUniqueId(), prompt);
            return;
        }
        event.setCancelled(true);
        pendingChatPrompts.remove(player.getUniqueId(), prompt);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            if (text.equalsIgnoreCase("cancel") || text.equals("取消")) {
                plugin.getMessageManager().send(player, "phone.prompt-cancelled");
                return;
            }
            if (prompt.type() == ChatPromptType.SEND_TEXT) {
                sendText(player, prompt.targetUuid(), prompt.targetName(), text);
            } else if (prompt.type() == ChatPromptType.ADD_WAYPOINT) {
                addWaypoint(player, text);
            }
        });
    }

    // ==================== RECENT DEATH LOCATIONS ====================

    public List<DeathLocationRecord> getRecentDeaths(UUID uuid) {
        List<DeathLocationRecord> list = recentDeaths.get(uuid);
        if (list == null) return Collections.emptyList();
        synchronized (list) {
            return new ArrayList<>(list);
        }
    }

    public DeathLocationRecord getLastDeath(UUID uuid) {
        List<DeathLocationRecord> list = recentDeaths.get(uuid);
        if (list == null) return null;
        synchronized (list) {
            return list.isEmpty() ? null : list.get(0);
        }
    }

    public boolean saveDeathAsWaypoint(Player player, DeathLocationRecord death) {
        if (player == null || death == null) return false;
        MessageManager msg = plugin.getMessageManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
        ZoneId zone = plugin.getConfigManager().getTimezone();
        String timeTag = Instant.ofEpochMilli(death.timestamp()).atZone(zone).format(SHORT_TIME_FMT);
        String name = (zh ? "死亡点 " : "Death ") + timeTag;
        if (name.length() > MAX_WAYPOINT_NAME_LENGTH) {
            name = name.substring(0, MAX_WAYPOINT_NAME_LENGTH);
        }
        List<PhoneWaypoint> list = waypoints.computeIfAbsent(player.getUniqueId(), k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (list) {
            if (list.size() >= MAX_WAYPOINTS_PER_PLAYER) {
                msg.send(player, "phone.wp-limit-reached", "{max}", String.valueOf(MAX_WAYPOINTS_PER_PLAYER));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                return false;
            }
            long now = System.currentTimeMillis();
            String id = Long.toString(now, 36) + Integer.toString(new Random().nextInt(1296), 36);
            list.add(new PhoneWaypoint(id, name, death.world(), death.x(), death.y(), death.z(), now));
        }
        saveStorage();
        msg.send(player, "phone.wp-saved",
                "{name}", msg.escapeTags(name),
                "{world}", formatWorldLabel(death.world(), zh),
                "{x}", String.valueOf(death.x()),
                "{y}", String.valueOf(death.y()),
                "{z}", String.valueOf(death.z()));
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.35f);
        return true;
    }

    public void shareDeathToParty(Player player, DeathLocationRecord death) {
        MessageManager msg = plugin.getMessageManager();
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            msg.send(player, "phone.wp-no-party");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return;
        }
        List<Player> members = McMmoPartyHelper.getOnlinePartyMembers(partyName);
        for (Player member : members) {
            boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(member));
            msg.send(member, "phone.death-shared-party",
                    "{player}", msg.escapeTags(player.getName()),
                    "{world}", formatWorldLabel(death.world(), zh),
                    "{x}", String.valueOf(death.x()),
                    "{y}", String.valueOf(death.y()),
                    "{z}", String.valueOf(death.z()));
            if (!member.getUniqueId().equals(player.getUniqueId())) {
                member.playSound(member.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.5f);
            }
        }
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        Location loc = player.getLocation();
        if (loc.getWorld() == null) {
            return;
        }
        String cause = resolveDeathCause(player);
        DeathLocationRecord rec = new DeathLocationRecord(
                loc.getWorld().getName(),
                loc.getBlockX(),
                loc.getBlockY(),
                loc.getBlockZ(),
                cause,
                System.currentTimeMillis()
        );
        List<DeathLocationRecord> list = recentDeaths.computeIfAbsent(
                player.getUniqueId(), k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (list) {
            list.add(0, rec);
            while (list.size() > MAX_DEATH_HISTORY) {
                list.remove(list.size() - 1);
            }
        }
        saveStorage();
    }

    private String resolveDeathCause(Player player) {
        EntityDamageEvent last = player.getLastDamageCause();
        if (last instanceof EntityDamageByEntityEvent byEntity) {
            Entity damager = byEntity.getDamager();
            if (damager instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) {
                damager = shooter;
            }
            if (damager instanceof Player killer) {
                return killer.getName();
            }
            if (damager != null) {
                return prettifyEnumName(damager.getType().name());
            }
        }
        if (last != null) {
            return prettifyEnumName(last.getCause().name());
        }
        return "Unknown";
    }

    private String prettifyEnumName(String raw) {
        if (raw == null || raw.isBlank()) return "Unknown";
        String[] parts = raw.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    // ==================== PLAYER JOIN / QUIT ====================

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        rememberPlayer(player);
        sessionJoinAt.put(player.getUniqueId(), System.currentTimeMillis());
        proximityMicRemindedSession.remove(player.getUniqueId());
        int unread = getUnreadCount(player.getUniqueId());
        if (unread > 0) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline()) return;
                int freshUnread = getUnreadCount(player.getUniqueId());
                if (freshUnread > 0) {
                    plugin.getMessageManager().send(player, "phone.unread-join-notice",
                            "{count}", String.valueOf(freshUnread));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.6f);
                }
            }, 35L);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        pendingChatPrompts.remove(uuid);
        voiceDisabledReminded.remove(uuid);
        voiceDisconnectedReminded.remove(uuid);
        callMicRemindedCallId.remove(uuid);
        svcGroupMicRemindedGroupId.remove(uuid);
        lastNearbySpeechAt.remove(uuid);
        lastNearbySpeaker.remove(uuid);
        sessionJoinAt.remove(uuid);
        proximityMicRemindedSession.remove(uuid);
        voiceBridge.clearSpeechTracking(uuid);

        // 1. Incoming ring targeting the quitting player
        PendingCall incoming = getIncomingCall(uuid);
        if (incoming != null) {
            removePending(incoming);
            Player caller = Bukkit.getPlayer(incoming.callerUuid());
            if (caller != null && caller.isOnline()) {
                plugin.getMessageManager().send(caller, "phone.call-target-offline",
                        "{player}", plugin.getMessageManager().escapeTags(event.getPlayer().getName()));
            }
        }

        // 2. Unestablished outgoing call hosted by the quitting player
        UUID outCallId = outgoingCallIdByHost.remove(uuid);
        if (outCallId != null) {
            for (PendingCall pc : cancelAllPendingForCallId(outCallId)) {
                Player callee = Bukkit.getPlayer(pc.calleeUuid());
                if (callee != null && callee.isOnline()) {
                    plugin.getMessageManager().send(callee, "phone.call-missed",
                            "{player}", plugin.getMessageManager().escapeTags(event.getPlayer().getName()));
                }
            }
        }

        // 3. Active call (leaves group call if 3+ members, or ends call if <= 2)
        ActiveCall active = getActiveCall(uuid);
        if (active != null) {
            leaveOrTerminateCall(active, uuid, true);
        }
    }

    public static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "…";
    }

    public static String formatTimeAgo(long timestamp, boolean zh) {
        long diffSec = Math.max(0L, (System.currentTimeMillis() - timestamp) / 1000L);
        if (diffSec < 60) return zh ? diffSec + "秒前" : diffSec + "s ago";
        long mins = diffSec / 60;
        if (mins < 60) return zh ? mins + "分钟前" : mins + "m ago";
        long hrs = mins / 60;
        if (hrs < 24) return zh ? hrs + "小时前" : hrs + "h ago";
        long days = hrs / 24;
        return zh ? days + "天前" : days + "d ago";
    }
}
