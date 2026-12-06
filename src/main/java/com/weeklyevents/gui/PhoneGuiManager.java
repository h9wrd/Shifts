package com.weeklyevents.gui;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoGuiBridge;
import com.weeklyevents.hooks.McMmoGuiBridge.PlayerStatsProfile;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.i18n.MessageManager;
import com.weeklyevents.phone.PhoneManager;
import com.weeklyevents.phone.PhoneManager.ActiveCall;
import com.weeklyevents.phone.PhoneManager.CallLogEntry;
import com.weeklyevents.phone.PhoneManager.DeathLocationRecord;
import com.weeklyevents.phone.PhoneManager.PendingCall;
import com.weeklyevents.phone.PhoneManager.PhoneMessage;
import com.weeklyevents.phone.PhoneManager.PhoneWaypoint;
import com.weeklyevents.skills.SkillMasteryManager;
import com.weeklyevents.skills.SkillMasteryManager.KillFinisher;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.util.*;

import static com.weeklyevents.gui.GuiStyle.*;

/**
 * Bilingual (EN/ZH) GUI Apps for the Shifts Smartphone (/e / /phone):
 * - Calls App (Simple Voice Chat open calls, ring/answer/decline/hangup, recent call log)
 * - Messages App (online + offline texts, unread badges, compose, quick reply, delete)
 * - Recipient Picker (online & offline contacts for texts or sharing waypoints)
 * - Waypoints / Notes App (save coords, distance & direction, Nether<->Overworld portal math, party/text sharing)
 * - Phone Settings App (Language, Do Not Disturb, Ringtone, Links, Voice Status)
 * - Survival & Protection App (Death Safe Token recipe, Grace Period, Newbie Shield)
 */
public class PhoneGuiManager implements Listener {

    private static final int[] CALL_PLAYER_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
    };

    private static final int[] INBOX_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    private static final int[] WAYPOINT_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31
    };

    private enum Screen {
        CALLS,
        GROUP_CALL_PICKER,
        MESSAGES,
        PICKER,
        WAYPOINTS,
        DEATHS,
        SETTINGS,
        SURVIVAL,
        PLAYER_STATS,
        PLAYERS_DIR
    }

    private final ShiftsPlugin plugin;

    public PhoneGuiManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    // ==================== 1. CALLS APP ====================

    public void openCallsApp(Player player) {
        PhoneManager pm = plugin.getPhoneManager();
        MessageManager msg = plugin.getMessageManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
        UUID self = player.getUniqueId();

        Map<Integer, UUID> slotTargets = new HashMap<>();
        PhoneHolder holder = new PhoneHolder(Screen.CALLS, 0, null, slotTargets, Collections.emptyMap(), false);
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(zh ? "📞 sPhone 通话" : "📞 sPhone Calls", zh)));
        fillFrame(gui, 45);

        // Slot 4: Active / Incoming / Outgoing / Ready Status Banner
        ActiveCall active = pm.getActiveCall(self);
        PendingCall incoming = pm.getIncomingCall(self);
        List<PendingCall> outgoingRings = pm.getOutgoingPendingCalls(self);
        boolean voiceConnected = pm.getVoiceBridge().isVoiceConnected(self);

        if (active != null) {
            boolean isGroup = active.isGroupCall();
            String othersFull = msg.escapeTags(active.allOtherNames(self));
            String dur = PhoneManager.formatCallDuration(active.durationMs());
            List<String> bannerLore = new ArrayList<>();
            bannerLore.add(label(isGroup ? "Members (" + active.size() + "/" + PhoneManager.MAX_GROUP_CALL_MEMBERS + "):" : "With:",
                    isGroup ? "成员 (" + active.size() + "/" + PhoneManager.MAX_GROUP_CALL_MEMBERS + "):" : "对方:", zh)
                    + " <white>" + othersFull + "</white>");
            if (!outgoingRings.isEmpty()) {
                List<String> rNames = new ArrayList<>();
                for (PendingCall pc : outgoingRings) rNames.add(pc.calleeName());
                bannerLore.add(label("Ringing:", "正在邀请:", zh) + " <#fde68a>" + msg.escapeTags(String.join(", ", rNames)) + "</#fde68a>");
            }
            bannerLore.add(label("Duration:", "通话时长:", zh) + " <white>" + dur + "</white>");
            bannerLore.add(label("Privacy:", "通话模式:", zh) + " <#fde68a>" + (zh ? "公开通话（周围玩家可旁听）" : "Open Call (nearby players hear)") + "</#fde68a>");
            bannerLore.add("");
            if (active.size() + outgoingRings.size() < PhoneManager.MAX_GROUP_CALL_MEMBERS) {
                bannerLore.add("<#7dd3fc>✦ " + (zh ? "点击下方在线玩家即可拉入群通话！" : "Click any online player below to add them!") + "</#7dd3fc>");
            }
            bannerLore.add("<#fca5a5>▸ " + (zh ? (active.size() > 2 ? "点击离开群通话" : "点击挂断通话")
                    : sc(active.size() > 2 ? "Click to leave call" : "Click to hang up")) + "</#fca5a5>");
            gui.setItem(4, buildItem(Material.LIME_DYE, true,
                    isGroup
                            ? (zh ? "<#4ade80><bold>📞 群组通话中 (" + active.size() + "人)</bold></#4ade80>"
                            : "<#4ade80><bold>📞 Group Call (" + active.size() + "/" + PhoneManager.MAX_GROUP_CALL_MEMBERS + ")</bold></#4ade80>")
                            : (zh ? "<#4ade80><bold>📞 通话中: " + msg.escapeTags(active.otherName(self)) + "</bold></#4ade80>"
                            : "<#4ade80><bold>📞 On Call: " + msg.escapeTags(active.otherName(self)) + "</bold></#4ade80>"),
                    bannerLore));
        } else if (incoming != null) {
            String caller = msg.escapeTags(incoming.callerName());
            List<String> lore = new ArrayList<>();
            if (incoming.groupCall()) {
                lore.add(zh ? "<#cbd5e1>" + caller + " 邀请你加入群组语音通话！</#cbd5e1>"
                        : "<#cbd5e1>" + caller + " invited you to a Group Call!</#cbd5e1>");
                String peers = pm.describeGroupInvitePeers(incoming);
                if (!peers.isEmpty()) {
                    lore.add(label("Others:", "其他成员:", zh) + " <white>" + msg.escapeTags(peers) + "</white>");
                }
            } else {
                lore.add(zh ? "<#cbd5e1>" + caller + " 正在向你发起语音通话！</#cbd5e1>"
                        : "<#cbd5e1>" + caller + " is calling you!</#cbd5e1>");
            }
            lore.add("");
            lore.add("<#4ade80>▸ " + (zh ? (incoming.groupCall() ? "左键：加入群通话" : "左键：接听通话")
                    : sc(incoming.groupCall() ? "Left-Click: Join Group Call" : "Left-Click: Answer")) + "</#4ade80>");
            lore.add("<#fca5a5>▸ " + (zh ? "右键：拒接来电" : sc("Right-Click: Decline")) + "</#fca5a5>");
            gui.setItem(4, buildItem(Material.BELL, true,
                    incoming.groupCall()
                            ? (zh ? "<#fde68a><bold>🔔 群通话邀请: " + caller + "</bold></#fde68a>"
                            : "<#fde68a><bold>🔔 Group Call Invite: " + caller + "</bold></#fde68a>")
                            : (zh ? "<#fde68a><bold>🔔 来电: " + caller + "</bold></#fde68a>"
                            : "<#fde68a><bold>🔔 Incoming Call: " + caller + "</bold></#fde68a>"),
                    lore));
        } else if (pm.hasOutgoingCall(self)) {
            List<String> rNames = new ArrayList<>();
            for (PendingCall pc : outgoingRings) rNames.add(pc.calleeName());
            String summary = rNames.size() <= 2 ? String.join(", ", rNames)
                    : rNames.get(0) + ", " + rNames.get(1) + " +" + (rNames.size() - 2);
            gui.setItem(4, buildItem(Material.BELL, true,
                    rNames.size() > 1
                            ? (zh ? "<#7dd3fc><bold>📞 正在呼叫群通话 (" + rNames.size() + "人)…</bold></#7dd3fc>"
                            : "<#7dd3fc><bold>📞 Ringing Group (" + rNames.size() + ")…</bold></#7dd3fc>")
                            : (zh ? "<#7dd3fc><bold>📞 正在呼叫: " + msg.escapeTags(summary) + "…</bold></#7dd3fc>"
                            : "<#7dd3fc><bold>📞 Calling: " + msg.escapeTags(summary) + "…</bold></#7dd3fc>"),
                    List.of(
                            label("Ringing:", "呼叫目标:", zh) + " <white>" + msg.escapeTags(String.join(", ", rNames)) + "</white>",
                            zh ? "<#cbd5e1>等待接听（25秒超时）。</#cbd5e1>"
                                    : "<#cbd5e1>Waiting for answer (25s timeout).</#cbd5e1>",
                            "",
                            "<#fca5a5>▸ " + (zh ? "点击取消呼叫" : sc("Click to cancel call")) + "</#fca5a5>"
                    )));
        } else {
            gui.setItem(4, buildItem(voiceConnected ? Material.BELL : Material.GRAY_DYE, false,
                    zh ? "<#7dd3fc><bold>📞 语音通话中心</bold></#7dd3fc>"
                            : "<#7dd3fc><bold>📞 " + sc("Voice Calls") + "</bold></#7dd3fc>",
                    List.of(
                            label("Voice Signal:", "语音状态:", zh) + (voiceConnected
                                    ? " <#4ade80>● " + (zh ? "已连接" : "Connected") + "</#4ade80>"
                                    : " <#fca5a5>○ " + (zh ? "未连接" : "Not Connected") + "</#fca5a5>"),
                            zh ? "<#94a3b8>点击在线玩家单呼，或点击底部发起多人/全队群通话！</#94a3b8>"
                                    : "<#94a3b8>Click a player to call, or start a Group / Party Call below!</#94a3b8>",
                            zh ? "<#64748b>公开通话模式：附近玩家可听见你的声音。</#64748b>"
                                    : "<#64748b>Open Call: nearby players can eavesdrop.</#64748b>"
                    )));
        }

        // Inner slots: Online Players
        List<Player> others = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.getUniqueId().equals(self) && player.canSee(p)) {
                others.add(p);
            }
        }
        others.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));

        if (others.isEmpty()) {
            gui.setItem(22, buildItem(Material.BARRIER, false,
                    zh ? "<#94a3b8>暂无其他在线玩家</#94a3b8>" : "<#94a3b8>" + sc("No Other Players Online") + "</#94a3b8>",
                    List.of(
                            zh ? "<#64748b>你可以在「短信」中给离线好友留言！</#64748b>"
                                    : "<#64748b>You can still send offline texts in Messages!</#64748b>"
                    )));
        } else {
            int remainingCapacity = active != null
                    ? PhoneManager.MAX_GROUP_CALL_MEMBERS - active.size() - outgoingRings.size()
                    : PhoneManager.MAX_GROUP_CALL_MEMBERS - 1;
            for (int i = 0; i < Math.min(others.size(), CALL_PLAYER_SLOTS.length); i++) {
                Player target = others.get(i);
                int slot = CALL_PLAYER_SLOTS[i];
                UUID tUuid = target.getUniqueId();
                boolean inSameCall = active != null && active.involves(tUuid);
                boolean ringingSameCall = active != null && pm.isRingingForCall(tUuid, active.callId());
                boolean tVoice = pm.getVoiceBridge().isVoiceConnected(tUuid);
                boolean tDnd = pm.isDnd(tUuid);
                boolean tBusy = pm.isBusy(tUuid);

                String statusLine;
                if (inSameCall) {
                    statusLine = "<#4ade80><bold>● " + (zh ? "已在当前通话中" : "In This Call") + "</bold></#4ade80>";
                } else if (ringingSameCall) {
                    statusLine = "<#fde68a>🔔 " + (zh ? "正在邀请加入…" : "Ringing for this call…") + "</#fde68a>";
                } else if (tBusy) {
                    statusLine = "<#fde68a>● " + (zh ? "正在通话中" : "Busy on another call") + "</#fde68a>";
                } else if (tDnd) {
                    statusLine = "<#fca5a5>🔕 " + (zh ? "免打扰模式" : "Do Not Disturb") + "</#fca5a5>";
                } else if (tVoice) {
                    statusLine = "<#4ade80>● " + (zh ? "语音就绪" : "Voice Ready") + "</#4ade80>";
                } else {
                    statusLine = "<#94a3b8>○ " + (zh ? "未连接语音" : "Voice Offline") + "</#94a3b8>";
                }

                List<String> lore = new ArrayList<>();
                lore.add(statusLine);
                String tGroup = pm.getVoiceBridge().getCurrentGroupName(tUuid);
                if (tGroup != null && !tGroup.isBlank() && !tBusy && !inSameCall) {
                    lore.add(label("Voice Group:", "所在语音组:", zh) + " <#fde68a>" + msg.escapeTags(tGroup) + "</#fde68a>");
                }
                lore.add("");
                if (!inSameCall && !ringingSameCall && !tBusy && !tDnd && tVoice) {
                    if (active != null) {
                        if (remainingCapacity > 0) {
                            lore.add("<#4ade80>▸ " + (zh ? "左键：拉入当前通话 (+)" : sc("Left-Click: Add to Call (+)")) + "</#4ade80>");
                        } else {
                            lore.add("<#64748b>✖ " + (zh ? "群通话人数已满" : "Group call is full") + "</#64748b>");
                        }
                    } else if (!pm.hasOutgoingCall(self) && !pm.hasIncomingCall(self)) {
                        lore.add("<#4ade80>▸ " + (zh ? "左键：发起语音通话" : sc("Left-Click: Voice Call")) + "</#4ade80>");
                    }
                }
                lore.add("<#7dd3fc>▸ " + (zh ? "右键：发送短信" : sc("Right-Click: Send Text")) + "</#7dd3fc>");

                gui.setItem(slot, buildPlayerHead(target,
                        (inSameCall ? "<#4ade80><bold>● " : "<white><bold>")
                                + msg.escapeTags(target.getName()) + "</bold>" + (inSameCall ? "</#4ade80>" : "</white>"),
                        lore, inSameCall || ringingSameCall));
                slotTargets.put(slot, tUuid);
            }
        }

        // Bottom Bar: 37 Group Call Picker | 38 Recent | 39 DND | 40 Home | [41 Hang Up] | 42 Ringtone | 43 Call Party
        gui.setItem(37, buildCustomHead(HEAD_PLUS,
                active != null
                        ? (zh ? "<#4ade80><bold>＋ 批量拉入通话</bold></#4ade80>" : "<#4ade80><bold>＋ " + sc("Add Multiple") + "</bold></#4ade80>")
                        : (zh ? "<#4ade80><bold>👥 发起群组通话</bold></#4ade80>" : "<#4ade80><bold>👥 " + sc("New Group Call") + "</bold></#4ade80>"),
                List.of(
                        active != null
                                ? (zh ? "<#cbd5e1>勾选多位在线好友同时拉入当前通话。</#cbd5e1>"
                                : "<#cbd5e1>Pick multiple friends to add to this call.</#cbd5e1>")
                                : (zh ? "<#cbd5e1>勾选多位在线好友，一键发起多人语音连麦！</#cbd5e1>"
                                : "<#cbd5e1>Select multiple players for a conference call!</#cbd5e1>"),
                        label("Max Size:", "人数上限:", zh) + " <white>" + PhoneManager.MAX_GROUP_CALL_MEMBERS + "</white>",
                        "",
                        action("Click to select players", "点击选择成员", zh)
                )));

        List<CallLogEntry> logs = pm.getRecentCalls(self);
        List<String> logLore = new ArrayList<>();
        if (logs.isEmpty()) {
            logLore.add(zh ? "<#64748b>本次上线暂无通话记录。</#64748b>" : "<#64748b>No calls this session.</#64748b>");
        } else {
            for (CallLogEntry e : logs) {
                String arrow = e.outgoing() ? "<#7dd3fc>↗</#7dd3fc>" : "<#4ade80>↙</#4ade80>";
                String outcomeText = switch (e.outcome()) {
                    case "answered" -> "<#4ade80>" + PhoneManager.formatCallDuration(e.durationMs()) + "</#4ade80>";
                    case "declined" -> "<#fca5a5>" + (zh ? "已拒接" : "Declined") + "</#fca5a5>";
                    case "cancelled" -> "<#94a3b8>" + (zh ? "已取消" : "Cancelled") + "</#94a3b8>";
                    default -> "<#fde68a>" + (zh ? "未接" : "Missed") + "</#fde68a>";
                };
                logLore.add(arrow + " <white>" + msg.escapeTags(e.otherName()) + "</white> "
                        + outcomeText + " <#64748b>• " + PhoneManager.formatTimeAgo(e.timestamp(), zh) + "</#64748b>");
            }
        }
        gui.setItem(38, buildItem(Material.CLOCK, false,
                zh ? "<#fde68a><bold>🕘 最近通话</bold></#fde68a>" : "<#fde68a><bold>🕘 " + sc("Recent Calls") + "</bold></#fde68a>",
                logLore));

        boolean dnd = pm.isDnd(self);
        gui.setItem(39, buildItem(dnd ? Material.REDSTONE_TORCH : Material.LIME_DYE, dnd,
                zh ? "<#f87171><bold>🔕 免打扰: " + (dnd ? "开启" : "关闭") + "</bold></#f87171>"
                        : "<#f87171><bold>🔕 " + sc("DND") + ": " + (dnd ? "ON" : "OFF") + "</bold></#f87171>",
                List.of(
                        zh ? "<#94a3b8>开启后将自动拦截来电并静音短信。</#94a3b8>"
                                : "<#94a3b8>Blocks incoming rings & silences texts.</#94a3b8>",
                        "",
                        action("Click to toggle", "点击切换", zh)
                )));

        gui.setItem(40, buildNavButton(Material.ARROW,
                zh ? "<#fde68a>◀ 返回主屏</#fde68a>" : "<#fde68a>◀ " + sc("Home") + "</#fde68a>"));

        if (active != null || incoming != null || pm.hasOutgoingCall(self)) {
            boolean leaveOnly = active != null && active.size() > 2;
            gui.setItem(41, buildItem(Material.BARRIER, true,
                    leaveOnly
                            ? (zh ? "<#ef4444><bold>✖ 离开群通话</bold></#ef4444>" : "<#ef4444><bold>✖ " + sc("Leave Group Call") + "</bold></#ef4444>")
                            : (zh ? "<#ef4444><bold>✖ 挂断 / 取消通话</bold></#ef4444>" : "<#ef4444><bold>✖ " + sc("Hang Up / Cancel") + "</bold></#ef4444>"),
                    List.of(leaveOnly
                            ? (zh ? "<#fca5a5>仅你退出群通话，其他成员保持连麦。</#fca5a5>" : "<#fca5a5>Leave the call (other members stay connected).</#fca5a5>")
                            : (zh ? "<#fca5a5>立即结束当前通话或呼叫。</#fca5a5>" : "<#fca5a5>End the current call immediately.</#fca5a5>"))));
        }

        boolean ring = pm.isRingtoneEnabled(self);
        gui.setItem(42, buildItem(ring ? Material.NOTE_BLOCK : Material.GRAY_CONCRETE, false,
                zh ? "<#7dd3fc><bold>🔔 来电铃声: " + (ring ? "开启" : "静音") + "</bold></#7dd3fc>"
                        : "<#7dd3fc><bold>🔔 " + sc("Ringtone") + ": " + (ring ? "ON" : "OFF") + "</bold></#7dd3fc>",
                List.of(
                        zh ? "<#94a3b8>切换来电是否播放提示铃声。</#94a3b8>" : "<#94a3b8>Toggle incoming call ring sound.</#94a3b8>",
                        "",
                        action("Click to toggle", "点击切换", zh)
                )));

        // Slot 43: One-Click Call mcMMO Party
        String partyName = McMmoPartyHelper.getPartyName(player);
        List<String> partyLore = new ArrayList<>();
        if (partyName != null && !partyName.isBlank()) {
            int readyCount = 0;
            for (Player m : McMmoPartyHelper.getOnlinePartyMembers(partyName)) {
                if (m.getUniqueId().equals(self)) continue;
                if (active != null && (active.involves(m.getUniqueId()) || pm.isRingingForCall(m.getUniqueId(), active.callId()))) {
                    continue;
                }
                if (pm.getVoiceBridge().isVoiceConnected(m.getUniqueId()) && !pm.isBusy(m.getUniqueId()) && !pm.isDnd(m.getUniqueId())) {
                    readyCount++;
                }
            }
            partyLore.add(label("Party:", "当前队伍:", zh) + " <#fde68a>" + msg.escapeTags(partyName) + "</#fde68a>");
            partyLore.add(label("Ready:", "可呼队友:", zh) + " " + (readyCount > 0 ? "<#4ade80>" + readyCount + "</#4ade80>" : "<#94a3b8>0</#94a3b8>"));
            partyLore.add("");
            partyLore.add(action(active != null ? "Click to invite party" : "Click to ring party",
                    active != null ? "点击邀请在线队友加入" : "点击一键呼叫全队", zh));
        } else {
            partyLore.add(zh ? "<#94a3b8>加入 mcMMO 队伍后可一键呼叫全队！</#94a3b8>"
                    : "<#94a3b8>Join a party to ring your whole team at once!</#94a3b8>");
            partyLore.add(zh ? "<#64748b>快捷命令: /call party</#64748b>" : "<#64748b>Command: /call party</#64748b>");
        }
        gui.setItem(43, buildCustomHead(HEAD_CROWN,
                zh ? "<#fbbf24><bold>🛡 一键呼叫队伍</bold></#fbbf24>" : "<#fbbf24><bold>🛡 " + sc("Call My Party") + "</bold></#fbbf24>",
                partyLore));

        player.openInventory(gui);
    }

    // ==================== 1b. GROUP CALL MULTI-SELECT PICKER ====================

    public void openGroupCallPicker(Player player, Set<UUID> rawSelected) {
        PhoneManager pm = plugin.getPhoneManager();
        MessageManager msg = plugin.getMessageManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
        UUID self = player.getUniqueId();

        ActiveCall active = pm.getActiveCall(self);
        int existingCount = active != null ? active.size() + pm.getPendingCallsForCallId(active.callId()).size() : 1;
        int maxSelectable = Math.max(0, PhoneManager.MAX_GROUP_CALL_MEMBERS - existingCount);

        // Build clean eligible list & sanitize selected set
        List<Player> candidates = new ArrayList<>();
        Set<UUID> validUuids = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID u = p.getUniqueId();
            if (u.equals(self) || !player.canSee(p)) continue;
            if (active != null && (active.involves(u) || pm.isRingingForCall(u, active.callId()))) continue;
            candidates.add(p);
            if (pm.getVoiceBridge().isVoiceConnected(u) && !pm.isBusy(u) && !pm.isDnd(u)) {
                validUuids.add(u);
            }
        }
        candidates.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));

        Set<UUID> selected = new LinkedHashSet<>();
        if (rawSelected != null) {
            for (UUID u : rawSelected) {
                if (validUuids.contains(u) && selected.size() < maxSelectable) {
                    selected.add(u);
                }
            }
        }

        Map<Integer, UUID> slotTargets = new HashMap<>();
        PhoneHolder holder = new PhoneHolder(Screen.GROUP_CALL_PICKER, 0, null, slotTargets, Collections.emptyMap(), false, selected);
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(active != null
                        ? (zh ? "➕ 批量拉人 (" + selected.size() + "/" + maxSelectable + ")" : "➕ Add to Call (" + selected.size() + "/" + maxSelectable + ")")
                        : (zh ? "👥 发起群通话 (" + selected.size() + "/" + maxSelectable + ")" : "👥 New Group Call (" + selected.size() + "/" + maxSelectable + ")"), zh)));
        fillFrame(gui, 45);

        gui.setItem(4, buildCustomHead(HEAD_PLUS,
                active != null
                        ? (zh ? "<#4ade80><bold>➕ 选择要邀请的成员</bold></#4ade80>" : "<#4ade80><bold>➕ " + sc("Select Members to Add") + "</bold></#4ade80>")
                        : (zh ? "<#4ade80><bold>👥 创建多人语音群通话</bold></#4ade80>" : "<#4ade80><bold>👥 " + sc("Create Group Call") + "</bold></#4ade80>"),
                List.of(
                        label("Selected:", "已勾选:", zh) + " <white>" + selected.size() + "/" + maxSelectable + "</white>",
                        zh ? "<#94a3b8>点击下方玩家勾选或取消，再点右下角发起呼叫！</#94a3b8>"
                                : "<#94a3b8>Click players to toggle, then click Ring Selected below!</#94a3b8>",
                        zh ? "<#64748b>公开群通话：成员附近玩家仍可旁听。</#64748b>"
                                : "<#64748b>Open Call: nearby players can eavesdrop.</#64748b>"
                )));

        if (candidates.isEmpty()) {
            gui.setItem(22, buildItem(Material.BARRIER, false,
                    zh ? "<#94a3b8>暂无可邀请的在线玩家</#94a3b8>" : "<#94a3b8>" + sc("No Players Available") + "</#94a3b8>",
                    List.of(zh ? "<#64748b>所有其他在线玩家都已在通话中或无人在线。</#64748b>"
                            : "<#64748b>No other online players available to invite.</#64748b>")));
        } else {
            for (int i = 0; i < Math.min(candidates.size(), CALL_PLAYER_SLOTS.length); i++) {
                Player target = candidates.get(i);
                UUID tUuid = target.getUniqueId();
                int slot = CALL_PLAYER_SLOTS[i];
                boolean isSel = selected.contains(tUuid);
                boolean eligible = validUuids.contains(tUuid);

                List<String> lore = new ArrayList<>();
                if (isSel) {
                    lore.add("<#4ade80><bold>✔ " + (zh ? "已勾选加入群通话" : "SELECTED FOR CALL") + "</bold></#4ade80>");
                    lore.add("");
                    lore.add("<#fca5a5>▸ " + (zh ? "点击取消勾选" : sc("Click to deselect")) + "</#fca5a5>");
                } else if (eligible) {
                    lore.add("<#4ade80>● " + (zh ? "语音就绪" : "Voice Ready") + "</#4ade80>");
                    lore.add("");
                    if (selected.size() < maxSelectable) {
                        lore.add("<#fde68a>▸ " + (zh ? "点击勾选加入" : sc("Click to select")) + "</#fde68a>");
                    } else {
                        lore.add("<#64748b>✖ " + (zh ? "已达本次可选人数上限" : "Max selection reached") + "</#64748b>");
                    }
                } else if (pm.isBusy(tUuid)) {
                    lore.add("<#fde68a>● " + (zh ? "正在通话中" : "Busy on a call") + "</#fde68a>");
                } else if (pm.isDnd(tUuid)) {
                    lore.add("<#fca5a5>🔕 " + (zh ? "免打扰模式" : "Do Not Disturb") + "</#fca5a5>");
                } else {
                    lore.add("<#94a3b8>○ " + (zh ? "未连接语音" : "Voice Offline") + "</#94a3b8>");
                }

                gui.setItem(slot, buildPlayerHead(target,
                        (isSel ? "<#4ade80><bold>✔ " : "<white><bold>")
                                + msg.escapeTags(target.getName()) + "</bold>" + (isSel ? "</#4ade80>" : "</white>"),
                        lore, isSel));
                if (eligible) {
                    slotTargets.put(slot, tUuid);
                }
            }
        }

        if (!selected.isEmpty()) {
            gui.setItem(38, buildItem(Material.BARRIER, false,
                    zh ? "<#fca5a5><bold>✖ 清空勾选</bold></#fca5a5>" : "<#fca5a5><bold>✖ " + sc("Clear Selection") + "</bold></#fca5a5>",
                    List.of(zh ? "<#94a3b8>取消已勾选的所有玩家。</#94a3b8>" : "<#94a3b8>Clear all selected players.</#94a3b8>")));
        }

        gui.setItem(40, buildNavButton(Material.ARROW,
                zh ? "<#fde68a>◀ 返回通话列表</#fde68a>" : "<#fde68a>◀ " + sc("Back to Calls") + "</#fde68a>"));

        boolean canStart = !selected.isEmpty();
        List<String> startLore = new ArrayList<>();
        if (canStart) {
            List<String> selNames = new ArrayList<>();
            for (UUID u : selected) selNames.add(pm.getKnownName(u));
            startLore.add(label("Calling:", "呼叫成员:", zh) + " <white>" + msg.escapeTags(String.join(", ", selNames)) + "</white>");
            startLore.add("");
            startLore.add("<#4ade80>▸ " + (zh ? "点击立即拨号！" : sc("Click to ring now!")) + "</#4ade80>");
        } else {
            startLore.add(zh ? "<#94a3b8>请先在上方勾选至少 1 位玩家。</#94a3b8>" : "<#94a3b8>Select at least 1 player above first.</#94a3b8>");
        }
        gui.setItem(42, buildItem(canStart ? Material.LIME_DYE : Material.GRAY_DYE, canStart,
                canStart
                        ? (zh ? "<#4ade80><bold>📞 呼叫已选 (" + selected.size() + "人)</bold></#4ade80>"
                        : "<#4ade80><bold>📞 " + sc("Ring Selected") + " (" + selected.size() + ")</bold></#4ade80>")
                        : (zh ? "<#94a3b8>📞 呼叫已选 (0人)</#94a3b8>" : "<#94a3b8>📞 " + sc("Ring Selected") + " (0)</#94a3b8>"),
                startLore));

        player.openInventory(gui);
    }

    // ==================== 2. MESSAGES APP ====================

    public void openMessagesApp(Player player, int page) {
        PhoneManager pm = plugin.getPhoneManager();
        MessageManager msg = plugin.getMessageManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
        UUID self = player.getUniqueId();

        List<PhoneMessage> inbox = pm.getInbox(self);
        int perPage = INBOX_SLOTS.length;
        int maxPage = Math.max(0, (inbox.size() - 1) / perPage);
        int safePage = Math.max(0, Math.min(page, maxPage));
        int unread = pm.getUnreadCount(self);

        Map<Integer, String> slotIds = new HashMap<>();
        PhoneHolder holder = new PhoneHolder(Screen.MESSAGES, safePage, null, Collections.emptyMap(), slotIds, false);
        Inventory gui = Bukkit.createInventory(holder, 54,
                parse(title(zh ? "💬 短信收件箱" + (unread > 0 ? " (" + unread + "未读)" : "")
                        : "💬 Messages" + (unread > 0 ? " (" + unread + " Unread)" : ""), zh)));
        fillFrame(gui, 54);

        gui.setItem(4, buildCustomHead(HEAD_CHAT,
                zh ? "<#7dd3fc><bold>💬 短信与离线留言</bold></#7dd3fc>"
                        : "<#7dd3fc><bold>💬 " + sc("Messages & Offline Mail") + "</bold></#7dd3fc>",
                List.of(
                        label("Total:", "总消息:", zh) + " <white>" + inbox.size() + "/" + PhoneManager.MAX_MESSAGES_PER_PLAYER + "</white> <#475569>•</#475569> "
                                + label("Unread:", "未读:", zh) + " " + (unread > 0 ? "<#4ade80>" + unread + "</#4ade80>" : "<#94a3b8>0</#94a3b8>"),
                        zh ? "<#94a3b8>支持在线实时推送与离线留言存储。</#94a3b8>"
                                : "<#94a3b8>Works for both online & offline players.</#94a3b8>",
                        zh ? "<#64748b>快捷命令: /text <玩家> <内容></#64748b>"
                                : "<#64748b>Quick command: /text <player> <message></#64748b>"
                )));

        if (inbox.isEmpty()) {
            gui.setItem(22, buildItem(Material.PAPER, false,
                    zh ? "<#94a3b8>收件箱空空如也</#94a3b8>" : "<#94a3b8>" + sc("Inbox is Empty") + "</#94a3b8>",
                    List.of(
                            zh ? "<#64748b>点击左下角「新建短信」给好友发消息！</#64748b>"
                                    : "<#64748b>Click 'New Text' below to message a friend!</#64748b>"
                    )));
        } else {
            int start = safePage * perPage;
            int end = Math.min(inbox.size(), start + perPage);
            for (int i = start; i < end; i++) {
                PhoneMessage m = inbox.get(i);
                int slot = INBOX_SLOTS[i - start];
                List<String> lore = new ArrayList<>();
                lore.add((m.read() ? "<#64748b>○ " + (zh ? "已读" : "Read") + "</#64748b>"
                        : "<#4ade80><bold>● " + (zh ? "未读新消息" : "UNREAD") + "</bold></#4ade80>")
                        + " <#475569>• " + PhoneManager.formatTimeAgo(m.timestamp(), zh) + "</#475569>");
                lore.add(DIVIDER);
                for (String line : wrapText(msg.escapeTags(m.body()), zh ? 22 : 34)) {
                    lore.add("<white>" + line + "</white>");
                }
                lore.add("");
                lore.add("<#4ade80>▸ " + (zh ? "左键：阅读并快捷回复" : sc("Left-Click: Read & Reply")) + "</#4ade80>");
                lore.add("<#fca5a5>▸ " + (zh ? "右键：删除此短信" : sc("Right-Click: Delete")) + "</#fca5a5>");

                ItemStack head = buildOfflineHead(m.senderUuid(), m.senderName(),
                        (m.read() ? "<#cbd5e1>" : "<#fde68a><bold>") + msg.escapeTags(m.senderName())
                                + (m.read() ? "</#cbd5e1>" : "</bold></#fde68a>"),
                        lore, !m.read());
                gui.setItem(slot, head);
                slotIds.put(slot, m.id());
            }
        }

        // Bottom Bar
        if (safePage > 0) {
            gui.setItem(45, buildNavButton(Material.ARROW, zh ? "<#7dd3fc>◀ 上一页</#7dd3fc>" : "<#7dd3fc>◀ " + sc("Prev") + "</#7dd3fc>"));
        }
        gui.setItem(47, buildCustomHead(HEAD_PLUS,
                zh ? "<#4ade80><bold>✎ 新建短信</bold></#4ade80>" : "<#4ade80><bold>✎ " + sc("New Text") + "</bold></#4ade80>",
                List.of(
                        zh ? "<#cbd5e1>选择在线或离线玩家发送短信。</#cbd5e1>" : "<#cbd5e1>Pick an online or offline player.</#cbd5e1>",
                        "",
                        action("Click to compose", "点击选择收件人", zh)
                )));
        gui.setItem(48, buildItem(Material.LIME_DYE, false,
                zh ? "<#7dd3fc><bold>✔ 全部标为已读</bold></#7dd3fc>" : "<#7dd3fc><bold>✔ " + sc("Mark All Read") + "</bold></#7dd3fc>",
                List.of(zh ? "<#94a3b8>清除所有未读红点提示。</#94a3b8>" : "<#94a3b8>Mark every unread message as read.</#94a3b8>")));
        gui.setItem(49, buildNavButton(Material.ARROW,
                zh ? "<#fde68a>◀ 返回主屏</#fde68a>" : "<#fde68a>◀ " + sc("Home") + "</#fde68a>"));
        gui.setItem(51, buildItem(Material.TNT_MINECART, false,
                zh ? "<#fca5a5><bold>🧹 清理已读短信</bold></#fca5a5>" : "<#fca5a5><bold>🧹 " + sc("Clear Read") + "</bold></#fca5a5>",
                List.of(zh ? "<#94a3b8>删除所有已读消息（保留未读）。</#94a3b8>" : "<#94a3b8>Delete all read texts (keeps unread).</#94a3b8>")));
        if (safePage < maxPage) {
            gui.setItem(53, buildNavButton(Material.ARROW, zh ? "<#7dd3fc>下一页 ▶</#7dd3fc>" : "<#7dd3fc>" + sc("Next") + " ▶</#7dd3fc>"));
        }

        player.openInventory(gui);
    }

    // ==================== 3. TEXT / SHARE RECIPIENT PICKER ====================

    public void openRecipientPicker(Player player, String shareWaypointId) {
        PhoneManager pm = plugin.getPhoneManager();
        MessageManager msg = plugin.getMessageManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
        UUID self = player.getUniqueId();

        Map<Integer, UUID> slotTargets = new HashMap<>();
        PhoneHolder holder = new PhoneHolder(Screen.PICKER, 0, shareWaypointId, slotTargets, Collections.emptyMap(), false);
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(shareWaypointId != null
                        ? (zh ? "📍 选择分享对象" : "📍 Share Waypoint To")
                        : (zh ? "✎ 选择短信收件人" : "✎ Send Text To"), zh)));
        fillFrame(gui, 45);

        gui.setItem(4, buildCustomHead(HEAD_ENVELOPE,
                shareWaypointId != null
                        ? (zh ? "<#4ade80><bold>📍 分享坐标给好友</bold></#4ade80>" : "<#4ade80><bold>📍 " + sc("Share Waypoint") + "</bold></#4ade80>")
                        : (zh ? "<#7dd3fc><bold>✎ 选择收件人</bold></#7dd3fc>" : "<#7dd3fc><bold>✎ " + sc("Choose Recipient") + "</bold></#7dd3fc>"),
                List.of(zh ? "<#94a3b8>支持在线玩家与离线玩家（上线自动提醒）。</#94a3b8>"
                        : "<#94a3b8>Works for both online & offline players.</#94a3b8>")));

        // Build ordered list: online players first, then known offline players
        List<UUID> candidates = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        seen.add(self);

        List<Player> onlineList = new ArrayList<>(Bukkit.getOnlinePlayers());
        onlineList.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        for (Player p : onlineList) {
            if (seen.add(p.getUniqueId()) && player.canSee(p)) {
                candidates.add(p.getUniqueId());
            }
        }
        for (String name : pm.getKnownPlayerNames()) {
            UUID u = pm.resolveKnownPlayerUuid(name);
            if (u != null && seen.add(u)) {
                candidates.add(u);
            }
        }

        if (candidates.isEmpty()) {
            gui.setItem(22, buildItem(Material.BARRIER, false,
                    zh ? "<#94a3b8>暂无可选玩家</#94a3b8>" : "<#94a3b8>" + sc("No Contacts Yet") + "</#94a3b8>",
                    List.of(zh ? "<#64748b>可使用 /text <玩家名> <内容> 发送。</#64748b>"
                            : "<#64748b>Use /text <player> <message> directly.</#64748b>")));
        } else {
            for (int i = 0; i < Math.min(candidates.size(), CALL_PLAYER_SLOTS.length); i++) {
                UUID u = candidates.get(i);
                int slot = CALL_PLAYER_SLOTS[i];
                Player online = Bukkit.getPlayer(u);
                String name = pm.getKnownName(u);
                boolean isOnline = online != null && online.isOnline();

                List<String> lore = List.of(
                        isOnline ? "<#4ade80>● " + (zh ? "在线（实时送达）" : "Online (instant)") + "</#4ade80>"
                                : "<#94a3b8>○ " + (zh ? "离线（上线后提醒）" : "Offline (delivers on login)") + "</#94a3b8>",
                        "",
                        shareWaypointId != null
                                ? action("Click to send waypoint", "点击发送此坐标", zh)
                                : action("Click to write text", "点击输入短信内容", zh)
                );
                gui.setItem(slot, buildOfflineHead(u, name,
                        "<white><bold>" + msg.escapeTags(name) + "</bold></white>", lore, false));
                slotTargets.put(slot, u);
            }
        }

        gui.setItem(40, buildNavButton(Material.ARROW,
                zh ? "<#fde68a>◀ 返回</#fde68a>" : "<#fde68a>◀ " + sc("Back") + "</#fde68a>"));
        player.openInventory(gui);
    }

    // ==================== 4. WAYPOINTS / NOTES APP ====================

    public void openWaypointsApp(Player player, String confirmDeleteId) {
        PhoneManager pm = plugin.getPhoneManager();
        MessageManager msg = plugin.getMessageManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
        UUID self = player.getUniqueId();

        List<PhoneWaypoint> wps = pm.getWaypoints(self);
        Location pLoc = player.getLocation();
        String pWorld = pLoc.getWorld() != null ? pLoc.getWorld().getName() : "world";
        World.Environment pEnv = pLoc.getWorld() != null ? pLoc.getWorld().getEnvironment() : World.Environment.NORMAL;

        Map<Integer, String> slotIds = new HashMap<>();
        PhoneHolder holder = new PhoneHolder(Screen.WAYPOINTS, 0, confirmDeleteId, Collections.emptyMap(), slotIds, false);
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(zh ? "📍 坐标备忘录 (" + wps.size() + "/" + PhoneManager.MAX_WAYPOINTS_PER_PLAYER + ")"
                        : "📍 Waypoints (" + wps.size() + "/" + PhoneManager.MAX_WAYPOINTS_PER_PLAYER + ")", zh)));
        fillFrame(gui, 45);

        gui.setItem(4, buildItem(Material.RECOVERY_COMPASS, false,
                zh ? "<#38bdf8><bold>📍 个人坐标与备忘</bold></#38bdf8>"
                        : "<#38bdf8><bold>📍 " + sc("Saved Waypoints") + "</bold></#38bdf8>",
                List.of(
                        label("Current Pos:", "当前位置:", zh) + " <white>" + pLoc.getBlockX() + ", " + pLoc.getBlockY() + ", " + pLoc.getBlockZ() + "</white>",
                        label("Dimension:", "当前维度:", zh) + " <#fde68a>" + PhoneManager.formatWorldLabel(pWorld, zh) + "</#fde68a>",
                        zh ? "<#64748b>自动计算距离、方向及主世界↔下界传送门换算！</#64748b>"
                                : "<#64748b>Live distance, compass arrow & Nether ÷8 math!</#64748b>"
                )));

        if (wps.isEmpty()) {
            gui.setItem(22, buildItem(Material.MAP, false,
                    zh ? "<#94a3b8>暂无已保存坐标</#94a3b8>" : "<#94a3b8>" + sc("No Saved Waypoints") + "</#94a3b8>",
                    List.of(
                            zh ? "<#64748b>点击左下角「保存当前位置」记录基地、刷怪笼等坐标！</#64748b>"
                                    : "<#64748b>Click 'Save Here' below to bookmark bases & spots!</#64748b>"
                    )));
        } else {
            for (int i = 0; i < Math.min(wps.size(), WAYPOINT_SLOTS.length); i++) {
                PhoneWaypoint w = wps.get(i);
                int slot = WAYPOINT_SLOTS[i];
                boolean confirming = w.id().equals(confirmDeleteId);

                World wpWorld = Bukkit.getWorld(w.world());
                World.Environment wpEnv = wpWorld != null ? wpWorld.getEnvironment()
                        : (w.world().toLowerCase(Locale.ROOT).contains("nether") ? World.Environment.NETHER
                        : w.world().toLowerCase(Locale.ROOT).contains("end") ? World.Environment.THE_END
                        : World.Environment.NORMAL);

                Material icon = confirming ? Material.RED_CONCRETE : switch (wpEnv) {
                    case NETHER -> Material.NETHERRACK;
                    case THE_END -> Material.END_STONE;
                    default -> Material.GRASS_BLOCK;
                };

                List<String> lore = new ArrayList<>();
                lore.add(label("Dimension:", "维度:", zh) + " <#fde68a>" + PhoneManager.formatWorldLabel(w.world(), zh) + "</#fde68a>");
                lore.add(label("Coords:", "坐标:", zh) + " <white>" + w.x() + ", " + w.y() + ", " + w.z() + "</white>");

                if (w.world().equals(pWorld)) {
                    int dist = (int) Math.round(Math.hypot(w.x() - pLoc.getX(), w.z() - pLoc.getZ()));
                    String arrow = PhoneManager.formatDirectionArrow(pLoc, w.x(), w.z());
                    lore.add(label("Distance:", "距离:", zh) + " <#4ade80>" + dist + "m</#4ade80> <#7dd3fc>" + arrow + "</#7dd3fc>");
                } else if (wpEnv == World.Environment.NORMAL && pEnv == World.Environment.NETHER) {
                    lore.add(label("Nether Portal:", "下界对应门:", zh) + " <#fb923c>" + (w.x() / 8) + ", " + (w.z() / 8) + "</#fb923c>");
                } else if (wpEnv == World.Environment.NETHER && pEnv == World.Environment.NORMAL) {
                    lore.add(label("Overworld:", "主世界对应:", zh) + " <#4ade80>" + (w.x() * 8) + ", " + (w.z() * 8) + "</#4ade80>");
                }

                lore.add("");
                if (confirming) {
                    lore.add("<#ef4444><bold>⚠ " + (zh ? "再次右键确认永久删除！" : "Right-Click again to confirm delete!") + "</bold></#ef4444>");
                } else {
                    lore.add("<#fde68a>▸ " + (zh ? "左键：发送到自己聊天栏" : sc("Left-Click: Print in Chat")) + "</#fde68a>");
                    lore.add("<#4ade80>▸ " + (zh ? "Shift+左键：分享给队伍" : sc("Shift+Left: Share to Party")) + "</#4ade80>");
                    lore.add("<#7dd3fc>▸ " + (zh ? "Shift+右键：短信发给好友" : sc("Shift+Right: Text to Friend")) + "</#7dd3fc>");
                    lore.add("<#fca5a5>▸ " + (zh ? "右键：删除此坐标" : sc("Right-Click: Delete")) + "</#fca5a5>");
                }

                gui.setItem(slot, buildItem(icon, confirming,
                        (confirming ? "<#ef4444><bold>⚠ " : "<#7dd3fc><bold>📍 ")
                                + msg.escapeTags(w.name()) + "</bold>" + (confirming ? "</#ef4444>" : "</#7dd3fc>"),
                        lore));
                slotIds.put(slot, w.id());
            }
        }

        // Bottom Bar
        gui.setItem(38, buildCustomHead(HEAD_PLUS,
                zh ? "<#4ade80><bold>＋ 保存当前位置</bold></#4ade80>" : "<#4ade80><bold>＋ " + sc("Save Here") + "</bold></#4ade80>",
                List.of(
                        zh ? "<#cbd5e1>记录你当前脚下的坐标并命名。</#cbd5e1>" : "<#cbd5e1>Bookmark your current coordinates.</#cbd5e1>",
                        zh ? "<#64748b>快捷命令: /e notes add <名称></#64748b>" : "<#64748b>Command: /e notes add <name></#64748b>",
                        "",
                        action("Click to name & save", "点击命名并保存", zh)
                )));
        gui.setItem(40, buildNavButton(Material.ARROW,
                zh ? "<#fde68a>◀ 返回主屏</#fde68a>" : "<#fde68a>◀ " + sc("Home") + "</#fde68a>"));

        gui.setItem(42, buildRecentDeathsShortcutBtn(player, zh));

        player.openInventory(gui);
    }

    // ==================== 4b. RECENT DEATHS APP ====================

    public void openDeathsApp(Player player) {
        PhoneManager pm = plugin.getPhoneManager();
        MessageManager msg = plugin.getMessageManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
        UUID self = player.getUniqueId();

        List<DeathLocationRecord> deaths = pm.getRecentDeaths(self);
        Location pLoc = player.getLocation();
        String pWorld = pLoc.getWorld() != null ? pLoc.getWorld().getName() : "world";
        World.Environment pEnv = pLoc.getWorld() != null ? pLoc.getWorld().getEnvironment() : World.Environment.NORMAL;

        PhoneHolder holder = new PhoneHolder(Screen.DEATHS, 0, null, Collections.emptyMap(), Collections.emptyMap(), false);
        Inventory gui = Bukkit.createInventory(holder, 36,
                parse(title(zh ? "💀 近期死亡坐标 (" + deaths.size() + "/" + PhoneManager.MAX_DEATH_HISTORY + ")"
                        : "💀 Recent Deaths (" + deaths.size() + "/" + PhoneManager.MAX_DEATH_HISTORY + ")", zh)));
        fillFrame(gui, 36);

        gui.setItem(4, buildItem(Material.SKELETON_SKULL, false,
                zh ? "<#fca5a5><bold>💀 近期死亡记录</bold></#fca5a5>" : "<#fca5a5><bold>💀 " + sc("Recent Death Coords") + "</bold></#fca5a5>",
                List.of(
                        label("Current Pos:", "当前位置:", zh) + " <white>" + pLoc.getBlockX() + ", " + pLoc.getBlockY() + ", " + pLoc.getBlockZ() + "</white>",
                        zh ? "<#94a3b8>自动记录你最近 " + PhoneManager.MAX_DEATH_HISTORY + " 次死亡的精确坐标。</#94a3b8>"
                                : "<#94a3b8>Tracks your last " + PhoneManager.MAX_DEATH_HISTORY + " death coordinates automatically.</#94a3b8>",
                        zh ? "<#64748b>快捷命令: /e deaths</#64748b>" : "<#64748b>Command: /e deaths</#64748b>"
                )));

        int[] deathSlots = {11, 12, 13, 14, 15};
        if (deaths.isEmpty()) {
            gui.setItem(13, buildItem(Material.LIME_DYE, false,
                    zh ? "<#4ade80><bold>暂无死亡记录！</bold></#4ade80>" : "<#4ade80><bold>" + sc("No Recent Deaths!") + "</bold></#4ade80>",
                    List.of(zh ? "<#94a3b8>继续保持，平安生存！</#94a3b8>" : "<#94a3b8>Stay alive out there!</#94a3b8>")));
        } else {
            for (int i = 0; i < Math.min(deaths.size(), deathSlots.length); i++) {
                DeathLocationRecord d = deaths.get(i);
                boolean latest = (i == 0);
                World dWorld = Bukkit.getWorld(d.world());
                World.Environment dEnv = dWorld != null ? dWorld.getEnvironment()
                        : (d.world().toLowerCase(Locale.ROOT).contains("nether") ? World.Environment.NETHER
                        : d.world().toLowerCase(Locale.ROOT).contains("end") ? World.Environment.THE_END
                        : World.Environment.NORMAL);

                List<String> lore = new ArrayList<>();
                lore.add(label("When:", "时间:", zh) + " <white>" + PhoneManager.formatTimeAgo(d.timestamp(), zh) + "</white>");
                lore.add(label("Cause:", "死因:", zh) + " <#fca5a5>" + msg.escapeTags(d.cause()) + "</#fca5a5>");
                lore.add(DIVIDER);
                lore.add(label("Dimension:", "维度:", zh) + " <#fde68a>" + PhoneManager.formatWorldLabel(d.world(), zh) + "</#fde68a>");
                lore.add(label("Coords:", "坐标:", zh) + " <white><bold>" + d.x() + ", " + d.y() + ", " + d.z() + "</bold></white>");

                if (d.world().equals(pWorld)) {
                    int dist = (int) Math.round(Math.hypot(d.x() - pLoc.getX(), d.z() - pLoc.getZ()));
                    String arrow = PhoneManager.formatDirectionArrow(pLoc, d.x(), d.z());
                    lore.add(label("Distance:", "距离:", zh) + " <#4ade80>" + dist + "m</#4ade80> <#7dd3fc>" + arrow + "</#7dd3fc>");
                } else if (dEnv == World.Environment.NORMAL && pEnv == World.Environment.NETHER) {
                    lore.add(label("Nether Portal:", "下界对应门:", zh) + " <#fb923c>" + (d.x() / 8) + ", " + (d.z() / 8) + "</#fb923c>");
                } else if (dEnv == World.Environment.NETHER && pEnv == World.Environment.NORMAL) {
                    lore.add(label("Overworld:", "主世界对应:", zh) + " <#4ade80>" + (d.x() * 8) + ", " + (d.z() * 8) + "</#4ade80>");
                }

                lore.add("");
                lore.add("<#fde68a>▸ " + (zh ? "左键：发送到聊天栏" : sc("Left-Click: Print in Chat")) + "</#fde68a>");
                lore.add("<#7dd3fc>▸ " + (zh ? "Shift+左键：保存为坐标备忘" : sc("Shift+Left: Save Waypoint")) + "</#7dd3fc>");
                lore.add("<#4ade80>▸ " + (zh ? "右键：分享给队伍求援" : sc("Right-Click: Share to Party")) + "</#4ade80>");

                String itemTitle = latest
                        ? (zh ? "<#ef4444><bold>💀 最近一次死亡 (#1)</bold></#ef4444>" : "<#ef4444><bold>💀 Latest Death (#1)</bold></#ef4444>")
                        : (zh ? "<#fca5a5><bold>💀 死亡记录 #" + (i + 1) + "</bold></#fca5a5>" : "<#fca5a5><bold>💀 Death #" + (i + 1) + "</bold></#fca5a5>");
                gui.setItem(deathSlots[i], buildItem(latest ? Material.SKELETON_SKULL : Material.BONE, latest, itemTitle, lore));
            }
        }

        gui.setItem(30, buildItem(Material.RECOVERY_COMPASS, false,
                zh ? "<#38bdf8>📍 坐标备忘录</#38bdf8>" : "<#38bdf8>📍 " + sc("Waypoints") + "</#38bdf8>",
                List.of(zh ? "<#94a3b8>切换到个人坐标备忘录。</#94a3b8>" : "<#94a3b8>Open saved waypoints.</#94a3b8>")));
        gui.setItem(31, buildNavButton(Material.ARROW,
                zh ? "<#fde68a>◀ 返回主屏</#fde68a>" : "<#fde68a>◀ " + sc("Home") + "</#fde68a>"));
        player.openInventory(gui);
    }

    public ItemStack buildRecentDeathsShortcutBtn(Player player, boolean zh) {
        PhoneManager pm = plugin.getPhoneManager();
        DeathLocationRecord last = pm.getLastDeath(player.getUniqueId());
        List<String> lore = new ArrayList<>();
        if (last != null) {
            lore.add(label("Last Death:", "最近死亡:", zh) + " <#fde68a>" + PhoneManager.formatWorldLabel(last.world(), zh) + "</#fde68a>");
            lore.add(label("Coords:", "坐标:", zh) + " <white><bold>" + last.x() + ", " + last.y() + ", " + last.z() + "</bold></white>");
            lore.add(label("When:", "时间:", zh) + " <#94a3b8>" + PhoneManager.formatTimeAgo(last.timestamp(), zh) + "</#94a3b8>");
        } else {
            lore.add(zh ? "<#94a3b8>暂无死亡坐标记录。</#94a3b8>" : "<#94a3b8>No death locations recorded yet.</#94a3b8>");
        }
        lore.add("");
        lore.add(action("Click to view last " + PhoneManager.MAX_DEATH_HISTORY + " deaths",
                "点击查看最近 " + PhoneManager.MAX_DEATH_HISTORY + " 次死亡坐标", zh));
        return buildItem(Material.SKELETON_SKULL, last != null,
                zh ? "<#fca5a5><bold>💀 近期死亡坐标</bold></#fca5a5>" : "<#fca5a5><bold>💀 " + sc("Recent Deaths") + "</bold></#fca5a5>",
                lore);
    }

    // ==================== 5. SETTINGS APP ====================

    public void openSettingsApp(Player player) {
        PhoneManager pm = plugin.getPhoneManager();
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);
        UUID self = player.getUniqueId();

        PhoneHolder holder = new PhoneHolder(Screen.SETTINGS, 0, null, Collections.emptyMap(), Collections.emptyMap(), false);
        Inventory gui = Bukkit.createInventory(holder, 36,
                parse(title(zh ? "⚙ sPhone 设置与链接" : "⚙ sPhone Settings", zh)));
        fillFrame(gui, 36);

        // Slot 11: Language
        String saved = plugin.getDataManager().getPlayerLanguage(self);
        String curLang = (saved == null || saved.isBlank())
                ? (zh ? "自动 (" + ("zh".equals(lang) ? "中文" : "EN") + ")" : "Auto (" + ("zh".equals(lang) ? "中文" : "EN") + ")")
                : ("zh".equalsIgnoreCase(saved) ? "简体中文" : "English");
        gui.setItem(11, buildCustomHead(HEAD_GLOBE,
                zh ? "<#7dd3fc><bold>🌐 语言 / Language</bold></#7dd3fc>" : "<#7dd3fc><bold>🌐 Language / 语言</bold></#7dd3fc>",
                List.of(
                        label("Current:", "当前语言:", zh) + " <white>" + curLang + "</white>",
                        zh ? "<#94a3b8>同步切换 sPhone、领地栏与指南书。</#94a3b8>"
                                : "<#94a3b8>Updates sPhone, HUD, holograms & guide.</#94a3b8>",
                        "",
                        action("Click to change", "点击切换语言", zh)
                )));

        // Slot 13: Do Not Disturb
        boolean dnd = pm.isDnd(self);
        gui.setItem(13, buildItem(dnd ? Material.REDSTONE_TORCH : Material.LIME_DYE, dnd,
                zh ? "<#f87171><bold>🔕 免打扰模式</bold></#f87171>" : "<#f87171><bold>🔕 " + sc("Do Not Disturb") + "</bold></#f87171>",
                List.of(
                        label("State:", "当前状态:", zh) + (dnd
                                ? " <#fca5a5>● " + (zh ? "已开启" : "ON") + "</#fca5a5>"
                                : " <#4ade80>○ " + (zh ? "已关闭" : "OFF") + "</#4ade80>"),
                        zh ? "<#94a3b8>开启后将拦截来电，短信静默入箱。</#94a3b8>"
                                : "<#94a3b8>Blocks calls & delivers texts silently.</#94a3b8>",
                        "",
                        action("Click to toggle", "点击切换", zh)
                )));

        // Slot 15: Ringtone
        boolean ring = pm.isRingtoneEnabled(self);
        gui.setItem(15, buildItem(ring ? Material.NOTE_BLOCK : Material.GRAY_CONCRETE, false,
                zh ? "<#fde68a><bold>🔔 来电铃声</bold></#fde68a>" : "<#fde68a><bold>🔔 " + sc("Call Ringtone") + "</bold></#fde68a>",
                List.of(
                        label("State:", "当前状态:", zh) + (ring
                                ? " <#4ade80>● " + (zh ? "开启" : "ON") + "</#4ade80>"
                                : " <#94a3b8>○ " + (zh ? "静音" : "Muted") + "</#94a3b8>"),
                        zh ? "<#94a3b8>静音时仅在聊天与快捷栏提示来电。</#94a3b8>"
                                : "<#94a3b8>When muted, calls show visual alerts only.</#94a3b8>",
                        "",
                        action("Click to toggle", "点击切换", zh)
                )));

        // Slot 21: Map & Discord Links
        var cfg = plugin.getConfigManager();
        gui.setItem(21, buildItem(Material.COMPASS, false,
                zh ? "<#4ade80><bold>🗺 地图、Discord 与帮助</bold></#4ade80>" : "<#4ade80><bold>🗺 " + sc("Map, Discord & Help") + "</bold></#4ade80>",
                List.of(
                        label("3D Map:", "3D 地图:", zh) + " <#7dd3fc>" + cfg.getMapDisplayHost() + "</#7dd3fc>",
                        label("Discord:", "Discord:", zh) + " <#c084fc>" + cfg.getDiscordDisplayHost() + "</#c084fc>",
                        "",
                        action("Click to send links in chat", "点击发送链接与命令列表", zh)
                )));

        // Slot 22: Party-Only Locator Bar Toggle
        boolean locatorOn = pm.isPartyLocatorEnabled(self);
        gui.setItem(22, buildItem(locatorOn ? Material.LODESTONE : Material.GRAY_DYE, locatorOn,
                zh ? "<#4ade80><bold>🧭 队友定位条</bold></#4ade80>" : "<#4ade80><bold>🧭 " + sc("Party Locator Bar") + "</bold></#4ade80>",
                List.of(
                        label("State:", "当前状态:", zh) + (locatorOn
                                ? " <#4ade80>● " + (zh ? "已开启" : "ON") + "</#4ade80>"
                                : " <#94a3b8>○ " + (zh ? "已关闭" : "OFF") + "</#94a3b8>"),
                        zh ? "<#94a3b8>在定位条上仅显示同维度队友位置（潜行/隐身也可见）。</#94a3b8>"
                                : "<#94a3b8>Shows only your party members on the Locator Bar.</#94a3b8>",
                        zh ? "<#64748b>不会显示任何非队友玩家；关闭后恢复经验条。</#64748b>"
                                : "<#64748b>Never shows outsiders; turn OFF to show XP bar.</#64748b>",
                        "",
                        action("Click to toggle", "点击切换", zh)
                )));

        // Slot 23: Voice Chat Signal Status & Voice/Mic Reminders Toggle
        boolean vcAvail = pm.getVoiceBridge().isAvailable();
        boolean vcConn = pm.getVoiceBridge().isVoiceConnected(self);
        boolean vcDisabled = pm.getVoiceBridge().isVoiceDisabled(self);
        boolean remindersOn = pm.isVoiceRemindersEnabled(self);
        String signalText;
        if (vcConn) {
            signalText = " <#4ade80>● " + (zh ? "Simple Voice Chat 已连接" : "Simple Voice Chat Connected") + "</#4ade80>";
        } else if (vcDisabled) {
            signalText = " <#fde68a>○ " + (zh ? "语音声音已关闭 (按 N 开启)" : "Voice Sounds OFF (Press N)") + "</#fde68a>";
        } else {
            signalText = " <#fca5a5>○ " + (vcAvail ? (zh ? "未连接语音" : "Not Connected") : (zh ? "服务端未启用" : "Unavailable")) + "</#fca5a5>";
        }
        gui.setItem(23, buildItem(vcConn ? Material.EMERALD : (vcDisabled ? Material.GOLD_INGOT : Material.REDSTONE), remindersOn,
                zh ? "<#7dd3fc><bold>📶 语音信号与提醒</bold></#7dd3fc>" : "<#7dd3fc><bold>📶 " + sc("Voice Signal & Alerts") + "</bold></#7dd3fc>",
                List.of(
                        label("Signal:", "信号:", zh) + signalText,
                        label("Mic/Sound Alerts:", "语音关闭提醒:", zh) + (remindersOn
                                ? " <#4ade80>● " + (zh ? "已开启" : "ON") + "</#4ade80>"
                                : " <#94a3b8>○ " + (zh ? "已关闭" : "OFF") + "</#94a3b8>"),
                        zh ? "<#94a3b8>通话、群呼或附近有人说话时，若你静音或</#94a3b8>"
                                : "<#94a3b8>Reminds you in chat when someone speaks</#94a3b8>",
                        zh ? "<#94a3b8>关闭了语音声音，sPhone 会自动发聊天提醒。</#94a3b8>"
                                : "<#94a3b8>while your Voice Chat audio or mic is off.</#94a3b8>",
                        "",
                        action("Click to toggle voice reminders", "点击切换语音提醒开关", zh)
                )));

        gui.setItem(31, buildNavButton(Material.ARROW,
                zh ? "<#fde68a>◀ 返回主屏</#fde68a>" : "<#fde68a>◀ " + sc("Home") + "</#fde68a>"));

        player.openInventory(gui);
    }

    // ==================== 6. SURVIVAL & PROTECTION APP ====================

    public void openSurvivalApp(Player player, boolean confirmNewbieOff) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);
        boolean graceActive = plugin.getGracePeriodManager().isActive();
        boolean newbieActive = plugin.getNewbieProtectionManager().isProtected(player.getUniqueId());
        var endMgr = plugin.getEndUnlockManager();
        boolean endLocked = endMgr != null && endMgr.isEndLocked();

        List<Map.Entry<String, ItemStack>> entries = new ArrayList<>();

        // Always available: Death Safe Token Recipe
        entries.add(Map.entry("token", buildItem(Material.TOTEM_OF_UNDYING, true,
                zh ? "<#fbbf24><bold>✦ 免死金牌</bold></#fbbf24>" : "<#fbbf24><bold>✦ " + sc("Death Safe Token") + "</bold></#fbbf24>",
                List.of(
                        zh ? "<#cbd5e1>带在背包中，死亡自动保留物品与经验。</#cbd5e1>"
                                : "<#cbd5e1>Keep your full inventory & XP on death.</#cbd5e1>",
                        label("Chest Drop:", "宝箱掉率:", zh) + " <#4ade80>0.67%</#4ade80> <#64748b>(" + (zh ? "也可合成" : sc("or craft")) + ")</#64748b>",
                        "",
                        action("Click for crafting recipe", "点击查看合成配方", zh)
                ))));

        // One-time app: Grace Period (hidden automatically once ended)
        if (graceActive) {
            String rem = msg.formatDuration(lang, plugin.getGracePeriodManager().getRemainingMillis());
            entries.add(Map.entry("grace", buildItem(Material.GOLDEN_APPLE, true,
                    zh ? "<#4ade80><bold>⏳ 开服保护期: 进行中</bold></#4ade80>" : "<#4ade80><bold>⏳ " + sc("Grace Period: Active") + "</bold></#4ade80>",
                    List.of(
                            label("Time Left:", "剩余时长:", zh) + " <white>" + rem + "</white>",
                            zh ? "<#cbd5e1>主世界防掉落 • 防火免伤 • 禁 PvP • 锁下界</#cbd5e1>"
                                    : "<#cbd5e1>KeepInv (Overworld) • No PvP • Nether Locked</#cbd5e1>",
                            "",
                            action("Click for full rules", "点击查看详细规则", zh)
                    ))));
        }

        // One-time app: Newbie Shield (hidden automatically once expired/disabled)
        if (newbieActive) {
            String rem = msg.formatDuration(lang, plugin.getNewbieProtectionManager().getRemainingMs(player.getUniqueId()));
            List<String> lore = new ArrayList<>();
            lore.add(label("Time Left:", "剩余时长:", zh) + " <white>" + rem + "</white>");
            lore.add(zh ? "<#cbd5e1>30 分钟个人 PvP 保护（偷袭基地会提前解除）。</#cbd5e1>"
                    : "<#cbd5e1>30m personal PvP shield (revoked if raiding).</#cbd5e1>");
            lore.add("");
            if (confirmNewbieOff) {
                lore.add("<#ef4444><bold>⚠ " + (zh ? "再次点击永久关闭萌新保护！" : "Click again to permanently disable!") + "</bold></#ef4444>");
            } else {
                lore.add("<#fca5a5>▸ " + (zh ? "点击提前关闭保护" : sc("Click to disable early")) + "</#fca5a5>");
            }
            entries.add(Map.entry("newbie", buildItem(confirmNewbieOff ? Material.RED_CONCRETE : Material.SHIELD, true,
                    zh ? "<#7dd3fc><bold>🔰 萌新保护: 生效中</bold></#7dd3fc>" : "<#7dd3fc><bold>🔰 " + sc("Newbie Shield: Active") + "</bold></#7dd3fc>",
                    lore)));
        }

        // One-time app: The End Unlock Countdown (hidden automatically once unlocked)
        if (endLocked) {
            long endRem = endMgr.getRemainingMillis();
            List<String> endLore = new ArrayList<>();
            endLore.add(label("Status:", "状态:", zh) + " <#c084fc>🔒 " + (zh ? "未开放" : "Locked") + "</#c084fc>");
            if (endRem > 0L) {
                endLore.add(label("Unlocks:", "开放时间:", zh) + " <#fde68a>" + endMgr.formatUnlockDate(lang) + "</#fde68a>");
                endLore.add(label("Countdown:", "倒计时:", zh) + " <white>" + msg.formatDuration(lang, endRem) + "</white>");
            } else {
                endLore.add(zh ? "<#94a3b8>当前已由管理员手动锁定。</#94a3b8>" : "<#94a3b8>Currently locked by an administrator.</#94a3b8>");
            }
            endLore.add("");
            endLore.add(action("Click to view in chat", "点击在聊天栏查看", zh));
            entries.add(Map.entry("end", buildItem(Material.END_PORTAL_FRAME, true,
                    zh ? "<#c084fc><bold>🐉 末地开放倒计时</bold></#c084fc>" : "<#c084fc><bold>🐉 " + sc("The End Countdown") + "</bold></#c084fc>",
                    endLore)));
        }

        // If all 3 one-time protections/unlocks are inactive, go straight to Death Safe Token recipe
        if (entries.size() <= 1) {
            plugin.getMenuGuiManager().openTokenRecipeMenu(player);
            return;
        }

        int size = 27;
        int homeSlot = 22;
        int[] targetSlots = switch (entries.size()) {
            case 2 -> new int[]{12, 14};
            case 3 -> new int[]{11, 13, 15};
            default -> new int[]{10, 12, 14, 16};
        };

        Map<Integer, String> slotIds = new HashMap<>();
        PhoneHolder holder = new PhoneHolder(Screen.SURVIVAL, 0, null, Collections.emptyMap(), slotIds, confirmNewbieOff && newbieActive);
        Inventory gui = Bukkit.createInventory(holder, size,
                parse(title(zh ? "🛡 生存保护与免死金牌" : "🛡 Survival & Protection", zh)));
        fillFrame(gui, size);

        for (int i = 0; i < Math.min(entries.size(), targetSlots.length); i++) {
            int slot = targetSlots[i];
            gui.setItem(slot, entries.get(i).getValue());
            slotIds.put(slot, entries.get(i).getKey());
        }

        gui.setItem(homeSlot, buildNavButton(Material.ARROW,
                zh ? "<#fde68a>◀ 返回主屏</#fde68a>" : "<#fde68a>◀ " + sc("Home") + "</#fde68a>"));
        slotIds.put(homeSlot, "home");

        player.openInventory(gui);
    }

    // ==================== CLICK HANDLERS ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof PhoneHolder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        int slot = event.getSlot();
        ClickType click = event.getClick();
        switch (holder.screen()) {
            case CALLS -> handleCallsClick(player, slot, click, holder);
            case GROUP_CALL_PICKER -> handleGroupCallPickerClick(player, slot, holder);
            case MESSAGES -> handleMessagesClick(player, slot, click, holder);
            case PICKER -> handlePickerClick(player, slot, holder);
            case WAYPOINTS -> handleWaypointsClick(player, slot, click, holder);
            case DEATHS -> handleDeathsClick(player, slot, click);
            case SETTINGS -> handleSettingsClick(player, slot);
            case SURVIVAL -> handleSurvivalClick(player, slot, holder);
            case PLAYER_STATS -> handlePlayerStatsClick(player, slot, holder);
            case PLAYERS_DIR -> handlePlayersDirectoryClick(player, slot, click, holder);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof PhoneHolder) {
            event.setCancelled(true);
        }
    }

    private void handleCallsClick(Player player, int slot, ClickType click, PhoneHolder holder) {
        PhoneManager pm = plugin.getPhoneManager();
        UUID self = player.getUniqueId();

        if (slot == 37) {
            clickSound(player);
            openGroupCallPicker(player, new LinkedHashSet<>());
            return;
        }
        if (slot == 43) {
            if (pm.startPartyCall(player)) {
                player.closeInventory();
            } else {
                openCallsApp(player);
            }
            return;
        }
        if (slot == 40) {
            clickSound(player);
            plugin.getMenuGuiManager().openMainMenu(player);
            return;
        }
        if (slot == 39) {
            boolean dnd = pm.toggleDnd(player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, dnd ? 0.85f : 1.25f);
            openCallsApp(player);
            return;
        }
        if (slot == 42) {
            boolean ring = pm.toggleRingtone(player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, ring ? 1.25f : 0.85f);
            openCallsApp(player);
            return;
        }
        if (slot == 41) {
            if (pm.getActiveCall(self) != null || pm.hasIncomingCall(self) || pm.hasOutgoingCall(self)) {
                pm.endCall(player);
                openCallsApp(player);
            }
            return;
        }
        if (slot == 4) {
            if (pm.getActiveCall(self) != null) {
                pm.endCall(player);
                openCallsApp(player);
            } else if (pm.hasIncomingCall(self)) {
                if (click.isRightClick()) {
                    pm.declineCall(player);
                } else {
                    pm.acceptCall(player);
                }
                openCallsApp(player);
            } else if (pm.hasOutgoingCall(self)) {
                pm.endCall(player);
                openCallsApp(player);
            }
            return;
        }

        UUID targetUuid = holder.slotTargets().get(slot);
        if (targetUuid != null) {
            Player target = Bukkit.getPlayer(targetUuid);
            if (click.isRightClick()) {
                pm.beginTextPrompt(player, targetUuid, pm.getKnownName(targetUuid));
            } else if (target != null && target.isOnline()) {
                ActiveCall active = pm.getActiveCall(self);
                if (active != null && (active.involves(targetUuid) || pm.isRingingForCall(targetUuid, active.callId()))) {
                    return;
                }
                if (pm.startCall(player, target)) {
                    if (active != null) {
                        openCallsApp(player); // Stay in Calls App when adding people to a live call
                    } else {
                        player.closeInventory();
                    }
                } else {
                    openCallsApp(player);
                }
            } else {
                openCallsApp(player);
            }
        }
    }

    private void handleGroupCallPickerClick(Player player, int slot, PhoneHolder holder) {
        PhoneManager pm = plugin.getPhoneManager();
        Set<UUID> selected = new LinkedHashSet<>(holder.selectedTargets());

        if (slot == 40) {
            clickSound(player);
            openCallsApp(player);
            return;
        }
        if (slot == 38) {
            if (!selected.isEmpty()) {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.85f);
                openGroupCallPicker(player, new LinkedHashSet<>());
            }
            return;
        }
        if (slot == 42) {
            if (selected.isEmpty()) {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                return;
            }
            List<Player> targets = new ArrayList<>();
            for (UUID u : selected) {
                Player t = Bukkit.getPlayer(u);
                if (t != null && t.isOnline()) {
                    targets.add(t);
                }
            }
            if (pm.startGroupCall(player, targets, null)) {
                player.closeInventory();
            } else {
                openCallsApp(player);
            }
            return;
        }

        UUID targetUuid = holder.slotTargets().get(slot);
        if (targetUuid != null) {
            if (selected.contains(targetUuid)) {
                selected.remove(targetUuid);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.9f);
            } else {
                ActiveCall active = pm.getActiveCall(player.getUniqueId());
                int existingCount = active != null ? active.size() + pm.getPendingCallsForCallId(active.callId()).size() : 1;
                int maxSelectable = Math.max(0, PhoneManager.MAX_GROUP_CALL_MEMBERS - existingCount);
                if (selected.size() >= maxSelectable) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                    return;
                }
                selected.add(targetUuid);
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.45f);
            }
            openGroupCallPicker(player, selected);
        }
    }

    private void handleMessagesClick(Player player, int slot, ClickType click, PhoneHolder holder) {
        PhoneManager pm = plugin.getPhoneManager();
        UUID self = player.getUniqueId();

        if (slot == 49) {
            clickSound(player);
            plugin.getMenuGuiManager().openMainMenu(player);
            return;
        }
        if (slot == 45 && holder.page() > 0) {
            clickSound(player);
            openMessagesApp(player, holder.page() - 1);
            return;
        }
        if (slot == 53) {
            clickSound(player);
            openMessagesApp(player, holder.page() + 1);
            return;
        }
        if (slot == 47) {
            clickSound(player);
            openRecipientPicker(player, null);
            return;
        }
        if (slot == 48) {
            pm.markAllRead(self);
            clickSound(player);
            openMessagesApp(player, holder.page());
            return;
        }
        if (slot == 51) {
            pm.clearReadMessages(self);
            clickSound(player);
            openMessagesApp(player, 0);
            return;
        }

        String msgId = holder.slotIds().get(slot);
        if (msgId != null) {
            if (click.isRightClick()) {
                pm.deleteMessage(self, msgId);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.85f);
                openMessagesApp(player, holder.page());
            } else {
                PhoneMessage read = pm.markMessageRead(self, msgId);
                if (read != null) {
                    MessageManager msg = plugin.getMessageManager();
                    msg.send(player, "phone.text-view-chat",
                            "{player}", msg.escapeTags(read.senderName()),
                            "{raw_player}", read.senderName(),
                            "{msg}", msg.escapeTags(read.body()));
                    if (click.isShiftClick()) {
                        pm.beginTextPrompt(player, read.senderUuid(), read.senderName());
                    } else {
                        player.closeInventory();
                    }
                }
            }
        }
    }

    private void handlePickerClick(Player player, int slot, PhoneHolder holder) {
        PhoneManager pm = plugin.getPhoneManager();
        if (slot == 40) {
            clickSound(player);
            if (holder.contextId() != null) {
                openWaypointsApp(player, null);
            } else {
                openMessagesApp(player, 0);
            }
            return;
        }

        UUID targetUuid = holder.slotTargets().get(slot);
        if (targetUuid == null) {
            return;
        }
        String targetName = pm.getKnownName(targetUuid);
        String wpId = holder.contextId();
        if (wpId != null) {
            PhoneWaypoint found = null;
            for (PhoneWaypoint w : pm.getWaypoints(player.getUniqueId())) {
                if (w.id().equals(wpId)) {
                    found = w;
                    break;
                }
            }
            if (found != null) {
                boolean zh = "zh".equalsIgnoreCase(plugin.getMessageManager().resolveLanguage(player));
                String text = "📍 " + found.name() + " (" + PhoneManager.formatWorldLabel(found.world(), zh)
                        + " @ " + found.x() + ", " + found.y() + ", " + found.z() + ")";
                pm.sendText(player, targetUuid, targetName, text);
            }
            player.closeInventory();
        } else {
            pm.beginTextPrompt(player, targetUuid, targetName);
        }
    }

    private void handleWaypointsClick(Player player, int slot, ClickType click, PhoneHolder holder) {
        PhoneManager pm = plugin.getPhoneManager();
        UUID self = player.getUniqueId();

        if (slot == 40) {
            clickSound(player);
            plugin.getMenuGuiManager().openMainMenu(player);
            return;
        }
        if (slot == 38) {
            pm.beginWaypointPrompt(player);
            return;
        }
        if (slot == 42) {
            clickSound(player);
            openDeathsApp(player);
            return;
        }

        String wpId = holder.slotIds().get(slot);
        if (wpId == null) {
            if (holder.contextId() != null) {
                openWaypointsApp(player, null);
            }
            return;
        }
        PhoneWaypoint wp = null;
        for (PhoneWaypoint w : pm.getWaypoints(self)) {
            if (w.id().equals(wpId)) {
                wp = w;
                break;
            }
        }
        if (wp == null) {
            openWaypointsApp(player, null);
            return;
        }

        if (click == ClickType.SHIFT_RIGHT) {
            clickSound(player);
            openRecipientPicker(player, wp.id());
        } else if (click == ClickType.SHIFT_LEFT) {
            pm.shareWaypointToParty(player, wp);
            player.closeInventory();
        } else if (click.isRightClick()) {
            if (wp.id().equals(holder.contextId())) {
                pm.deleteWaypoint(self, wp.id());
                player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.7f, 1.0f);
                openWaypointsApp(player, null);
            } else {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.75f, 0.9f);
                openWaypointsApp(player, wp.id());
            }
        } else {
            MessageManager msg = plugin.getMessageManager();
            boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
            msg.send(player, "phone.wp-view-chat",
                    "{name}", msg.escapeTags(wp.name()),
                    "{world}", PhoneManager.formatWorldLabel(wp.world(), zh),
                    "{x}", String.valueOf(wp.x()),
                    "{y}", String.valueOf(wp.y()),
                    "{z}", String.valueOf(wp.z()));
            clickSound(player);
            player.closeInventory();
        }
    }

    private void handleDeathsClick(Player player, int slot, ClickType click) {
        if (slot == 31) {
            clickSound(player);
            plugin.getMenuGuiManager().openMainMenu(player);
            return;
        }
        if (slot == 30) {
            clickSound(player);
            openWaypointsApp(player, null);
            return;
        }
        int[] deathSlots = {11, 12, 13, 14, 15};
        int idx = -1;
        for (int i = 0; i < deathSlots.length; i++) {
            if (deathSlots[i] == slot) {
                idx = i;
                break;
            }
        }
        if (idx < 0) return;

        PhoneManager pm = plugin.getPhoneManager();
        List<DeathLocationRecord> deaths = pm.getRecentDeaths(player.getUniqueId());
        if (idx >= deaths.size()) return;
        DeathLocationRecord d = deaths.get(idx);

        if (click.isShiftClick()) {
            pm.saveDeathAsWaypoint(player, d);
            player.closeInventory();
        } else if (click.isRightClick()) {
            pm.shareDeathToParty(player, d);
            player.closeInventory();
        } else {
            MessageManager msg = plugin.getMessageManager();
            boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
            msg.send(player, "phone.death-view-chat",
                    "{num}", String.valueOf(idx + 1),
                    "{world}", PhoneManager.formatWorldLabel(d.world(), zh),
                    "{x}", String.valueOf(d.x()),
                    "{y}", String.valueOf(d.y()),
                    "{z}", String.valueOf(d.z()),
                    "{cause}", msg.escapeTags(d.cause()),
                    "{ago}", PhoneManager.formatTimeAgo(d.timestamp(), zh));
            clickSound(player);
            player.closeInventory();
        }
    }

    private void handleSettingsClick(Player player, int slot) {
        PhoneManager pm = plugin.getPhoneManager();
        switch (slot) {
            case 11 -> {
                clickSound(player);
                plugin.getMenuGuiManager().openLanguageMenu(player);
            }
            case 13 -> {
                boolean dnd = pm.toggleDnd(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, dnd ? 0.85f : 1.25f);
                openSettingsApp(player);
            }
            case 15 -> {
                boolean ring = pm.toggleRingtone(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, ring ? 1.25f : 0.85f);
                openSettingsApp(player);
            }
            case 21 -> plugin.getMenuGuiManager().sendLinksAndHelpPublic(player);
            case 22 -> {
                boolean locOn = pm.togglePartyLocator(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, locOn ? 1.25f : 0.85f);
                openSettingsApp(player);
            }
            case 23 -> {
                boolean remOn = pm.toggleVoiceReminders(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, remOn ? 1.25f : 0.85f);
                openSettingsApp(player);
            }
            case 31 -> {
                clickSound(player);
                plugin.getMenuGuiManager().openMainMenu(player);
            }
        }
    }

    private void handleSurvivalClick(Player player, int slot, PhoneHolder holder) {
        String action = holder.slotIds().get(slot);
        if (action == null) {
            return;
        }
        switch (action) {
            case "token" -> {
                clickSound(player);
                plugin.getMenuGuiManager().openTokenRecipeMenu(player);
            }
            case "grace" -> {
                if (!plugin.getGracePeriodManager().isActive()) {
                    openSurvivalApp(player, false);
                    return;
                }
                clickSound(player);
                player.closeInventory();
                player.performCommand("e grace");
            }
            case "newbie" -> {
                if (!plugin.getNewbieProtectionManager().isProtected(player.getUniqueId())) {
                    openSurvivalApp(player, false);
                    return;
                }
                if (!holder.confirmFlag()) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 0.9f);
                    openSurvivalApp(player, true);
                } else {
                    if (plugin.getNewbieProtectionManager().disableForPlayer(player)) {
                        plugin.getMessageManager().send(player, "newbie.disabled");
                        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                    }
                    boolean stillHasTimed = plugin.getGracePeriodManager().isActive()
                            || (plugin.getEndUnlockManager() != null && plugin.getEndUnlockManager().isEndLocked());
                    if (stillHasTimed) {
                        openSurvivalApp(player, false);
                    } else {
                        plugin.getMenuGuiManager().openMainMenu(player);
                    }
                }
            }
            case "end" -> {
                if (plugin.getEndUnlockManager() == null || !plugin.getEndUnlockManager().isEndLocked()) {
                    openSurvivalApp(player, false);
                    return;
                }
                clickSound(player);
                player.closeInventory();
                player.performCommand("e end");
            }
            case "home" -> {
                clickSound(player);
                plugin.getMenuGuiManager().openMainMenu(player);
            }
        }
    }

    // ==================== ITEM & FRAME HELPERS ====================

    private void fillFrame(Inventory gui, int size) {
        ItemStack dark = pane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack mid = pane(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < size; i++) {
            boolean border = i < 9 || i >= size - 9;
            gui.setItem(i, border ? dark : mid);
        }
    }

    private ItemStack pane(Material mat) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.empty());
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildItem(Material mat, boolean glow, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(parse(name));
            if (lore != null && !lore.isEmpty()) {
                List<Component> lines = new ArrayList<>(lore.size());
                for (String l : lore) lines.add(parse(l));
                meta.lore(lines);
            }
            if (glow) {
                meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            }
            meta.addItemFlags(ItemFlag.values());
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildCustomHead(String texture, String name, List<String> lore) {
        ItemStack item = createTexturedHead(texture);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(parse(name));
            if (lore != null && !lore.isEmpty()) {
                List<Component> lines = new ArrayList<>(lore.size());
                for (String l : lore) lines.add(parse(l));
                meta.lore(lines);
            }
            meta.addItemFlags(ItemFlag.values());
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildPlayerHead(Player target, String name, List<String> lore) {
        return buildPlayerHead(target, name, lore, false);
    }

    private ItemStack buildPlayerHead(Player target, String name, List<String> lore, boolean glow) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta != null) {
            meta.setOwningPlayer(target);
            meta.displayName(parse(name));
            List<Component> lines = new ArrayList<>(lore.size());
            for (String l : lore) lines.add(parse(l));
            meta.lore(lines);
            if (glow) {
                meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            }
            meta.addItemFlags(ItemFlag.values());
            head.setItemMeta(meta);
        }
        return head;
    }

    private ItemStack buildOfflineHead(UUID uuid, String fallbackName, String name, List<String> lore, boolean glow) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta != null) {
            OfflinePlayer off = Bukkit.getOfflinePlayer(uuid);
            meta.setOwningPlayer(off);
            meta.displayName(parse(name));
            List<Component> lines = new ArrayList<>(lore.size());
            for (String l : lore) lines.add(parse(l));
            meta.lore(lines);
            if (glow) {
                meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            }
            meta.addItemFlags(ItemFlag.values());
            head.setItemMeta(meta);
        }
        return head;
    }

    private ItemStack buildNavButton(Material mat, String name) {
        return buildItem(mat, false, name, Collections.emptyList());
    }

    private Component parse(String mm) {
        return plugin.getMessageManager().parse(mm).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private void clickSound(Player player) {
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.15f);
    }

    private List<String> wrapText(String text, int maxChars) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isBlank()) return lines;
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            if (cur.length() + word.length() + 1 > maxChars && cur.length() > 0) {
                lines.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(word);
        }
        if (cur.length() > 0) lines.add(cur.toString());
        return lines;
    }

    // ==================== 8. PLAYER STATS INSPECTOR & DIRECTORY ====================

    public void openPlayerStats(Player viewer, UUID targetUuid, String targetName, Runnable backAction) {
        if (viewer == null || !viewer.isOnline()) return;
        clickSound(viewer);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            PlayerStatsProfile stats = McMmoGuiBridge.readPlayerStatsAsync(targetUuid, targetName);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!viewer.isOnline()) return;
                renderPlayerStatsGui(viewer, stats, backAction);
            });
        });
    }

    private void renderPlayerStatsGui(Player viewer, PlayerStatsProfile stats, Runnable backAction) {
        MessageManager msg = plugin.getMessageManager();
        PhoneManager pm = plugin.getPhoneManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(viewer));
        UUID tUuid = stats.uuid();
        String tName = stats.name();
        String safeName = msg.escapeTags(tName);
        boolean isSelf = tUuid != null && tUuid.equals(viewer.getUniqueId());
        Player onlineTarget = tUuid != null ? Bukkit.getPlayer(tUuid) : null;
        boolean isOnline = onlineTarget != null && onlineTarget.isOnline();
        OfflinePlayer off = tUuid != null ? Bukkit.getOfflinePlayer(tUuid) : null;

        PhoneHolder holder = new PhoneHolder(
                Screen.PLAYER_STATS, 0, tName,
                Collections.emptyMap(), Collections.emptyMap(), false,
                Collections.emptySet(), tUuid, backAction
        );
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(zh ? "📊 玩家档案 · " + safeName : "📊 Stats · " + safeName, zh)));
        fillFrame(gui, 45);

        // Read safe vanilla survival statistics (public, non-sensitive!)
        int playTicks = safeStat(off, Statistic.PLAY_ONE_MINUTE);
        int playerKills = safeStat(off, Statistic.PLAYER_KILLS);
        int deaths = safeStat(off, Statistic.DEATHS);
        int mobKills = safeStat(off, Statistic.MOB_KILLS);
        int dmgDealt = safeStat(off, Statistic.DAMAGE_DEALT);
        int sinceDeathTicks = safeStat(off, Statistic.TIME_SINCE_DEATH);
        int jumps = safeStat(off, Statistic.JUMP);
        int villagerTrades = safeStat(off, Statistic.TRADED_WITH_VILLAGER);
        int fishCaught = safeStat(off, Statistic.FISH_CAUGHT);
        int animalsBred = safeStat(off, Statistic.ANIMALS_BRED);
        long distCm = (long) safeStat(off, Statistic.WALK_ONE_CM)
                + safeStat(off, Statistic.SPRINT_ONE_CM)
                + safeStat(off, Statistic.AVIATE_ONE_CM)
                + safeStat(off, Statistic.BOAT_ONE_CM);
        double distKm = distCm / 100_000.0;

        double maxHp = tUuid != null ? plugin.getLifestealHandler().getTargetMaxHealth(tUuid) : 20.0;
        String heartsStr = String.format(Locale.ROOT, "%.1f", maxHp / 2.0);

        KillFinisher equippedFinisher = null;
        SkillMasteryManager mastery = plugin.getSkillMasteryManager();
        if (mastery != null && tUuid != null) {
            KillFinisher rawFin = mastery.getSelectedFinisher(tUuid);
            if (rawFin != null && (stats.powerLevel() >= rawFin.requiredPower() || mastery.isTestUnlocked(tUuid))) {
                equippedFinisher = rawFin;
            }
        }

        // Slot 4: Identity & Overview Head
        List<String> headLore = new ArrayList<>();
        if (isOnline) {
            boolean voiceOn = pm != null && tUuid != null && pm.getVoiceBridge().isVoiceConnected(tUuid);
            headLore.add("<#4ade80>● " + (zh ? "当前在线" : "Online") + "</#4ade80>"
                    + (voiceOn ? " <#475569>•</#475569> <#7dd3fc>📶 " + (zh ? "语音已连" : "Voice On") + "</#7dd3fc>" : ""));
        } else {
            long lastSeen = tUuid != null ? plugin.getDataManager().getPlayerLastSeen(tUuid) : 0L;
            if (lastSeen <= 0L && off != null) lastSeen = off.getLastSeen();
            String ago = lastSeen > 0L ? " <#64748b>(" + PhoneManager.formatTimeAgo(lastSeen, zh) + ")</#64748b>" : "";
            headLore.add("<#94a3b8>○ " + (zh ? "离线" : "Offline") + "</#94a3b8>" + ago);
        }
        headLore.add(DIVIDER);
        String rankSuffix = (stats.overallRank() != null && stats.overallRank() > 0)
                ? " <#475569>•</#475569> " + label("Rank:", "全服排名:", zh) + " <#fbbf24><bold>#" + stats.overallRank() + "</bold></#fbbf24>"
                : "";
        headLore.add(label("Power Level:", "技能总等级:", zh) + " <#fbbf24><bold>" + fmtNum(stats.powerLevel()) + "</bold></#fbbf24>" + rankSuffix);
        headLore.add(label("Party:", "所属队伍:", zh) + " "
                + (stats.partyName() != null
                ? plugin.getPartyStyleManager().formatMiniMessagePartyName(stats.partyName()) + " <#64748b>[Lv." + stats.partyLevel() + "]</#64748b>"
                : "<#64748b>" + (zh ? "未加入" : "None") + "</#64748b>"));
        headLore.add(label("Max Health:", "生命上限:", zh) + " <#f87171>" + heartsStr + "♥</#f87171>");
        if (equippedFinisher != null) {
            headLore.add(label("PvP Finisher:", "击杀终结技:", zh) + " <" + equippedFinisher.colorHex() + ">"
                    + equippedFinisher.displayName(zh) + "</" + equippedFinisher.colorHex() + ">");
        }
        if (stats.partyName() != null && !stats.partyName().isBlank()) {
            headLore.add("");
            headLore.add(action("Click to inspect party", "点击查看所属队伍档案", zh));
        }
        ItemStack profileHead = isOnline
                ? buildPlayerHead(onlineTarget, "<#4ade80><bold>" + safeName + "</bold></#4ade80>" + (isSelf ? " <#64748b>[" + (zh ? "你" : "You") + "]</#64748b>" : ""), headLore, true)
                : (tUuid != null
                ? buildOfflineHead(tUuid, tName, "<white><bold>" + safeName + "</bold></white>", headLore, false)
                : buildItem(Material.PLAYER_HEAD, false, "<white><bold>" + safeName + "</bold></white>", headLore));
        gui.setItem(4, profileHead);

        // Slot 10: Survival & Activity
        gui.setItem(10, buildItem(Material.CLOCK, false,
                zh ? "<#7dd3fc><bold>⏱ 生存与活跃</bold></#7dd3fc>" : "<#7dd3fc><bold>⏱ Survival & Activity</bold></#7dd3fc>",
                List.of(
                        label("Playtime:", "累计在线:", zh) + " <#fbbf24><bold>" + formatTicksDuration(playTicks, zh) + "</bold></#fbbf24>",
                        label("Time Alive:", "存活时长:", zh) + " <#4ade80>" + formatTicksDuration(sinceDeathTicks, zh) + "</#4ade80>",
                        label("Distance:", "探索里程:", zh) + " <white>" + String.format(Locale.ROOT, "%.1f km", distKm) + "</white>",
                        label("Jumps:", "跳跃次数:", zh) + " <#cbd5e1>" + fmtNum(jumps) + "</#cbd5e1>"
                )));

        // Slot 12: Combat & PvP
        String kdStr = deaths == 0
                ? String.valueOf(playerKills)
                : String.format(Locale.ROOT, "%.2f", (double) playerKills / deaths);
        gui.setItem(12, buildItem(Material.NETHERITE_SWORD, playerKills > 0,
                zh ? "<#f87171><bold>⚔ 战斗与 PvP</bold></#f87171>" : "<#f87171><bold>⚔ Combat & PvP</bold></#f87171>",
                List.of(
                        label("Player Kills:", "击杀玩家:", zh) + " <#4ade80><bold>" + fmtNum(playerKills) + "</bold></#4ade80>",
                        label("Deaths:", "死亡次数:", zh) + " <#fca5a5>" + fmtNum(deaths) + "</#fca5a5> <#475569>•</#475569> <#fde68a>K/D " + kdStr + "</#fde68a>",
                        label("Mob Kills:", "击杀怪物:", zh) + " <white>" + fmtNum(mobKills) + "</white>",
                        label("Damage Dealt:", "累计伤害:", zh) + " <#fb923c>" + fmtNum(dmgDealt / 10) + "♥</#fb923c>"
                )));

        // Slot 14: Gathering & World Life
        Map<String, Integer> lvls = stats.skillLevels();
        gui.setItem(14, buildItem(Material.DIAMOND_PICKAXE, false,
                zh ? "<#4ade80><bold>⛏ 采集与农牧</bold></#4ade80>" : "<#4ade80><bold>⛏ Gathering & World</bold></#4ade80>",
                List.of(
                        label("Mining / Wood:", "挖矿 / 伐木:", zh) + " <white>" + lvls.getOrDefault("MINING", 0)
                                + "</white> <#475569>/</#475569> <white>" + lvls.getOrDefault("WOODCUTTING", 0) + "</white>",
                        label("Herb / Excav:", "草药 / 挖掘:", zh) + " <white>" + lvls.getOrDefault("HERBALISM", 0)
                                + "</white> <#475569>/</#475569> <white>" + lvls.getOrDefault("EXCAVATION", 0) + "</white>",
                        label("Villager Trades:", "村民交易:", zh) + " <#fbbf24>" + fmtNum(villagerTrades) + "</#fbbf24>",
                        label("Fish / Bred:", "钓鱼 / 繁殖:", zh) + " <#7dd3fc>" + fmtNum(fishCaught) + "</#7dd3fc> <#475569>/</#475569> <#86efac>" + fmtNum(animalsBred) + "</#86efac>"
                )));

        // Slot 16: Full mcMMO Skill Breakdown
        List<String> allSkillsLore = new ArrayList<>();
        if (!stats.mcmmoLoaded()) {
            allSkillsLore.add(zh ? "<#64748b>暂未查到该玩家的 mcMMO 技能数据。</#64748b>"
                    : "<#64748b>No mcMMO skill data recorded yet.</#64748b>");
        } else {
            appendCompactSkillGroup(allSkillsLore, zh ? "⚔ 战斗" : "⚔ Combat", "#f87171", McMmoGuiBridge.COMBAT_ORDER, lvls, zh);
            appendCompactSkillGroup(allSkillsLore, zh ? "⛏ 采集" : "⛏ Harvesting", "#4ade80", McMmoGuiBridge.HARVESTING_ORDER, lvls, zh);
            appendCompactSkillGroup(allSkillsLore, zh ? "⚒ 制造" : "⚒ Crafting", "#7dd3fc", McMmoGuiBridge.CRAFTING_ORDER, lvls, zh);
        }
        gui.setItem(16, buildItem(Material.ENCHANTED_BOOK, stats.powerLevel() > 0,
                zh ? "<#c084fc><bold>📖 全部 mcMMO 技能</bold></#c084fc>" : "<#c084fc><bold>📖 All mcMMO Skills</bold></#c084fc>",
                allSkillsLore));

        // Row 2 (Slots 20, 22, 24): Top 3 Highest mcMMO Skills Spotlight
        List<Map.Entry<String, Integer>> topSkills = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : lvls.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) {
                topSkills.add(entry);
            }
        }
        topSkills.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        int[] spotlightSlots = {20, 22, 24};
        String[] medals = {"<#fbbf24>#1", "<#e2e8f0>#2", "<#fb923c>#3"};
        for (int i = 0; i < spotlightSlots.length; i++) {
            if (i < topSkills.size()) {
                String skId = topSkills.get(i).getKey();
                int skLvl = topSkills.get(i).getValue();
                Integer skRank = stats.skillRanks().get(skId);
                List<String> skLore = new ArrayList<>();
                skLore.add(label("Level:", "等级:", zh) + " <#4ade80><bold>Lv." + fmtNum(skLvl) + "</bold></#4ade80>");
                if (skRank != null && skRank > 0) {
                    skLore.add(label("Server Rank:", "全服单项排名:", zh) + " <#fbbf24><bold>#" + skRank + "</bold></#fbbf24>");
                }
                gui.setItem(spotlightSlots[i], buildItem(
                        McMmoGuiManager.getSkillIcon(skId),
                        skLvl >= 100,
                        medals[i] + " <white><bold>" + McMmoGuiManager.getSkillName(skId, zh) + "</bold></white>",
                        skLore));
            } else {
                gui.setItem(spotlightSlots[i], buildItem(Material.GRAY_STAINED_GLASS_PANE, false,
                        "<#64748b>" + (zh ? "暂无招牌技能 #" + (i + 1) : "Top Skill #" + (i + 1) + " — None") + "</#64748b>",
                        Collections.emptyList()));
            }
        }

        // Bottom Dock (Row 4)
        if (isSelf) {
            gui.setItem(38, buildItem(Material.DIAMOND_SWORD, false,
                    zh ? "<#fbbf24><bold>⚔ 技能总览</bold></#fbbf24>" : "<#fbbf24><bold>⚔ Skill Overview</bold></#fbbf24>",
                    List.of(action("Click to open Skills", "点击打开技能总览", zh))));
            gui.setItem(40, buildNavButton(Material.ARROW,
                    zh ? "<#fde68a>◀ 返回" : "<#fde68a>◀ " + sc("Back")));
            gui.setItem(42, buildCustomHead(HEAD_GLOBE,
                    zh ? "<#7dd3fc><bold>👥 浏览全服玩家</bold></#7dd3fc>" : "<#7dd3fc><bold>👥 Browse Players</bold></#7dd3fc>",
                    List.of(
                            zh ? "<#cbd5e1>查看所有在线与历史玩家的档案和技能数据！</#cbd5e1>"
                                    : "<#cbd5e1>Inspect stats of any online or offline player!</#cbd5e1>",
                            "",
                            action("Click to browse", "点击打开玩家名录", zh)
                    )));
        } else {
            // Slot 38: Call
            boolean canCall = isOnline && pm != null && tUuid != null
                    && pm.getVoiceBridge().isVoiceConnected(tUuid)
                    && !pm.isDnd(tUuid) && !pm.isBusy(tUuid);
            gui.setItem(38, buildItem(canCall ? Material.BELL : Material.GRAY_DYE, canCall,
                    canCall
                            ? (zh ? "<#4ade80><bold>📞 发起语音通话</bold></#4ade80>" : "<#4ade80><bold>📞 Voice Call</bold></#4ade80>")
                            : (zh ? "<#94a3b8>📞 语音不可用</#94a3b8>" : "<#94a3b8>📞 Voice Unavailable</#94a3b8>"),
                    List.of(canCall
                            ? action("Click to call " + safeName, "点击立即呼叫 " + safeName, zh)
                            : (zh ? "<#64748b>对方离线、未连语音或正在免打扰/通话中。</#64748b>"
                            : "<#64748b>Player is offline, busy, DND, or voice offline.</#64748b>"))));

            // Slot 39: Send Text
            gui.setItem(39, buildCustomHead(HEAD_CHAT,
                    zh ? "<#7dd3fc><bold>💬 发送短信</bold></#7dd3fc>" : "<#7dd3fc><bold>💬 Send Text</bold></#7dd3fc>",
                    List.of(
                            isOnline
                                    ? (zh ? "<#cbd5e1>实时发送短信给 " + safeName + "。</#cbd5e1>" : "<#cbd5e1>Send an instant text to " + safeName + ".</#cbd5e1>")
                                    : (zh ? "<#cbd5e1>给离线玩家留言，上线后自动推送。</#cbd5e1>" : "<#cbd5e1>Leave an offline text (delivers on login).</#cbd5e1>"),
                            "",
                            action("Click to write text", "点击发送短信", zh)
                    )));

            // Slot 40: Back
            gui.setItem(40, buildNavButton(Material.ARROW,
                    zh ? "<#fde68a>◀ 返回</#fde68a>" : "<#fde68a>◀ " + sc("Back") + "</#fde68a>"));

            // Slot 41: Leaderboard
            gui.setItem(41, buildCustomHead(HEAD_TROPHY,
                    zh ? "<#fbbf24><bold>🏆 全服排行榜</bold></#fbbf24>" : "<#fbbf24><bold>🏆 Leaderboard</bold></#fbbf24>",
                    List.of(action("Click to open rankings", "点击查看全服排名", zh))));

            // Slot 42: Invite to Party (if eligible) OR Browse All Players
            String viewerParty = McMmoPartyHelper.getPartyName(viewer);
            boolean canInvite = isOnline && viewerParty != null && !viewerParty.isBlank() && stats.partyName() == null;
            if (canInvite) {
                gui.setItem(42, buildCustomHead(HEAD_ENVELOPE,
                        zh ? "<#4ade80><bold>👥 邀请加入队伍</bold></#4ade80>" : "<#4ade80><bold>👥 Invite to Party</bold></#4ade80>",
                        List.of(
                                zh ? "<#cbd5e1>邀请 " + safeName + " 加入你的队伍！</#cbd5e1>"
                                        : "<#cbd5e1>Invite " + safeName + " to your party!</#cbd5e1>",
                                "",
                                action("Click to invite", "点击发送入队邀请", zh)
                        )));
            } else {
                gui.setItem(42, buildCustomHead(HEAD_GLOBE,
                        zh ? "<#7dd3fc><bold>👥 浏览其他玩家</bold></#7dd3fc>" : "<#7dd3fc><bold>👥 Browse Players</bold></#7dd3fc>",
                        List.of(action("Click to open player directory", "点击浏览全服玩家", zh))));
            }
        }

        viewer.openInventory(gui);
    }

    public void openPlayersDirectory(Player player, int page) {
        PhoneManager pm = plugin.getPhoneManager();
        MessageManager msg = plugin.getMessageManager();
        boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(player));
        UUID self = player.getUniqueId();

        // Ordered list: online players first, then known offline players
        List<UUID> all = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        List<Player> onlineList = new ArrayList<>(Bukkit.getOnlinePlayers());
        onlineList.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        for (Player p : onlineList) {
            if (p.getUniqueId().equals(self) || player.canSee(p)) {
                if (seen.add(p.getUniqueId())) all.add(p.getUniqueId());
            }
        }
        if (pm != null) {
            for (String name : pm.getKnownPlayerNames()) {
                UUID u = pm.resolveKnownPlayerUuid(name);
                if (u != null && seen.add(u)) all.add(u);
            }
        }

        int perPage = CALL_PLAYER_SLOTS.length; // 21 per page
        int maxPage = Math.max(0, (all.size() - 1) / perPage);
        int safePage = Math.max(0, Math.min(page, maxPage));

        Map<Integer, UUID> slotTargets = new HashMap<>();
        PhoneHolder holder = new PhoneHolder(Screen.PLAYERS_DIR, safePage, null, slotTargets, Collections.emptyMap(), false);
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(zh ? "👥 全服玩家名录 (" + (safePage + 1) + "/" + (maxPage + 1) + ")"
                        : "👥 Player Directory (" + (safePage + 1) + "/" + (maxPage + 1) + ")", zh)));
        fillFrame(gui, 45);

        gui.setItem(4, buildCustomHead(HEAD_GLOBE,
                zh ? "<#7dd3fc><bold>👥 全服玩家档案库</bold></#7dd3fc>" : "<#7dd3fc><bold>👥 Server Players</bold></#7dd3fc>",
                List.of(
                        label("Online:", "当前在线:", zh) + " <#4ade80>" + onlineList.size() + "</#4ade80> <#475569>•</#475569> "
                                + label("Total:", "总计记录:", zh) + " <white>" + all.size() + "</white>",
                        zh ? "<#fde047>左键查看任意玩家的技能与生存数据 • 右键发送短信！</#fde047>"
                                : "<#fde047>Left-Click any player to inspect stats • Right-Click to text!</#fde047>"
                )));

        int start = safePage * perPage;
        int end = Math.min(all.size(), start + perPage);
        for (int i = start; i < end; i++) {
            UUID u = all.get(i);
            int slot = CALL_PLAYER_SLOTS[i - start];
            Player online = Bukkit.getPlayer(u);
            boolean isOnline = online != null && online.isOnline();
            String name = isOnline ? online.getName() : (pm != null ? pm.getKnownName(u) : Bukkit.getOfflinePlayer(u).getName());
            if (name == null || name.isBlank()) name = "Unknown";
            boolean isMe = u.equals(self);

            List<String> lore = new ArrayList<>();
            lore.add(isOnline
                    ? "<#4ade80>● " + (zh ? "在线" : "Online") + "</#4ade80>"
                    : "<#94a3b8>○ " + (zh ? "离线" : "Offline") + "</#94a3b8>");
            String pName = resolvePartyName(u);
            if (pName != null && !pName.isBlank()) {
                lore.add(label("Party:", "队伍:", zh) + " " + plugin.getPartyStyleManager().formatMiniMessagePartyName(pName));
            }
            if (isOnline && plugin.getSkillMasteryManager() != null) {
                int pwr = plugin.getSkillMasteryManager().getPowerLevel(online);
                lore.add(label("Power Level:", "技能总等级:", zh) + " <#fbbf24>Lv." + fmtNum(pwr) + "</#fbbf24>");
            }
            lore.add("");
            lore.add("<#4ade80>▸ " + (zh ? "左键 / 中键：查看详细数据" : sc("Left / Middle-Click: View Stats")) + "</#4ade80>");
            if (!isMe) {
                lore.add("<#7dd3fc>▸ " + (zh ? "右键：发送短信" : sc("Right-Click: Send Text")) + "</#7dd3fc>");
            }

            ItemStack head = isOnline
                    ? buildPlayerHead(online, (isMe ? "<#fbbf24><bold>★ " : "<#86efac><bold>") + msg.escapeTags(name) + "</bold>" + (isMe ? "</#fbbf24>" : "</#86efac>"), lore, isMe)
                    : buildOfflineHead(u, name, "<#cbd5e1>" + msg.escapeTags(name) + "</#cbd5e1>", lore, false);
            gui.setItem(slot, head);
            slotTargets.put(slot, u);
        }

        if (plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
            gui.setItem(36, buildCustomHead(HEAD_TROPHY,
                    zh ? "<#fbbf24><bold>🏆 个人技能排行榜</bold></#fbbf24>" : "<#fbbf24><bold>🏆 Player Rankings</bold></#fbbf24>",
                    List.of(action("Click to open leaderboard", "点击查看个人排行榜", zh))));
            gui.setItem(44, buildCustomHead(HEAD_CROWN,
                    zh ? "<#fbbf24><bold>👑 全服队伍名录</bold></#fbbf24>" : "<#fbbf24><bold>👑 Party Directory</bold></#fbbf24>",
                    List.of(
                            zh ? "<#cbd5e1>按战力、等级与领地查看所有队伍及成员！</#cbd5e1>"
                                    : "<#cbd5e1>Browse all parties ranked by Power, Level & Claims!</#cbd5e1>",
                            "",
                            action("Click to browse parties", "点击打开队伍榜与名录", zh)
                    )));
        }

        if (safePage > 0) {
            gui.setItem(38, buildNavButton(Material.ARROW, zh ? "<#7dd3fc>◀ 上一页</#7dd3fc>" : "<#7dd3fc>◀ " + sc("Prev") + "</#7dd3fc>"));
        }
        gui.setItem(40, buildNavButton(Material.ARROW, zh ? "<#fde68a>◀ 返回主屏</#fde68a>" : "<#fde68a>◀ " + sc("Home") + "</#fde68a>"));
        if (safePage < maxPage) {
            gui.setItem(42, buildNavButton(Material.ARROW, zh ? "<#7dd3fc>下一页 ▶</#7dd3fc>" : "<#7dd3fc>" + sc("Next") + " ▶</#7dd3fc>"));
        }

        player.openInventory(gui);
    }

    private void handlePlayerStatsClick(Player player, int slot, PhoneHolder holder) {
        UUID tUuid = holder.inspectUuid();
        String tName = holder.contextId() != null ? holder.contextId() : "Unknown";
        boolean isSelf = tUuid != null && tUuid.equals(player.getUniqueId());
        PhoneManager pm = plugin.getPhoneManager();

        if (slot == 4) {
            String targetParty = resolvePartyName(tUuid);
            if (targetParty != null && !targetParty.isBlank()
                    && plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
                clickSound(player);
                Runnable back = holder.backAction();
                plugin.getMcMmoGuiManager().openPartyInspect(player, targetParty,
                        () -> openPlayerStats(player, tUuid, tName, back));
            }
            return;
        }
        if (slot == 40) {
            clickSound(player);
            if (holder.backAction() != null) {
                holder.backAction().run();
            } else {
                plugin.getMenuGuiManager().openMainMenu(player);
            }
            return;
        }
        if (isSelf) {
            if (slot == 38 && plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
                clickSound(player);
                plugin.getMcMmoGuiManager().openSkillsMenu(player);
            } else if (slot == 42) {
                clickSound(player);
                openPlayersDirectory(player, 0);
            }
            return;
        }

        switch (slot) {
            case 38 -> {
                Player target = tUuid != null ? Bukkit.getPlayer(tUuid) : null;
                if (target != null && target.isOnline() && pm != null) {
                    if (pm.startCall(player, target)) {
                        player.closeInventory();
                    }
                } else {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                }
            }
            case 39 -> {
                if (tUuid != null && pm != null) {
                    pm.beginTextPrompt(player, tUuid, tName);
                }
            }
            case 41 -> {
                if (plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
                    clickSound(player);
                    plugin.getMcMmoGuiManager().openLeaderboard(player, null, false);
                }
            }
            case 42 -> {
                Player target = tUuid != null ? Bukkit.getPlayer(tUuid) : null;
                String viewerParty = McMmoPartyHelper.getPartyName(player);
                String targetParty = resolvePartyName(tUuid);
                if (target != null && target.isOnline() && viewerParty != null && !viewerParty.isBlank()
                        && (targetParty == null || targetParty.isBlank())) {
                    clickSound(player);
                    player.performCommand("party invite " + target.getName());
                    player.closeInventory();
                } else {
                    clickSound(player);
                    openPlayersDirectory(player, 0);
                }
            }
        }
    }

    private void handlePlayersDirectoryClick(Player player, int slot, ClickType click, PhoneHolder holder) {
        if (slot == 36 && plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
            clickSound(player);
            plugin.getMcMmoGuiManager().openLeaderboard(player, null, true);
            return;
        }
        if (slot == 44 && plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
            clickSound(player);
            int p = holder.page();
            plugin.getMcMmoGuiManager().openPartyDirectory(player,
                    McMmoGuiBridge.PartySortMode.TOTAL_POWER, 0, false, () -> openPlayersDirectory(player, p));
            return;
        }
        if (slot == 40) {
            clickSound(player);
            plugin.getMenuGuiManager().openMainMenu(player);
            return;
        }
        if (slot == 38 && holder.page() > 0) {
            clickSound(player);
            openPlayersDirectory(player, holder.page() - 1);
            return;
        }
        if (slot == 42) {
            clickSound(player);
            openPlayersDirectory(player, holder.page() + 1);
            return;
        }
        UUID targetUuid = holder.slotTargets().get(slot);
        if (targetUuid == null) return;
        PhoneManager pm = plugin.getPhoneManager();
        Player online = Bukkit.getPlayer(targetUuid);
        String name = online != null ? online.getName() : (pm != null ? pm.getKnownName(targetUuid) : "Unknown");
        if (click.isRightClick() && !targetUuid.equals(player.getUniqueId()) && pm != null) {
            pm.beginTextPrompt(player, targetUuid, name);
        } else if (click == ClickType.MIDDLE || click.isLeftClick()) {
            int p = holder.page();
            openPlayerStats(player, targetUuid, name, () -> openPlayersDirectory(player, p));
        }
    }

    private static String resolvePartyName(UUID uuid) {
        if (uuid == null || !McMmoPartyHelper.isMcMmoEnabled()) return null;
        try {
            var p = McMmoPartyHelper.getPartyOfMember(uuid);
            return p != null ? p.getName() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int safeStat(OfflinePlayer op, Statistic stat) {
        if (op == null || stat == null) return 0;
        try {
            return Math.max(0, op.getStatistic(stat));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String formatTicksDuration(int ticks, boolean zh) {
        long totalSec = Math.max(0L, ticks / 20L);
        long days = totalSec / 86400L;
        long hours = (totalSec % 86400L) / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        if (days > 0) {
            return zh ? days + "天 " + hours + "小时" : days + "d " + hours + "h";
        }
        if (hours > 0) {
            return zh ? hours + "小时 " + mins + "分" : hours + "h " + mins + "m";
        }
        return zh ? mins + " 分钟" : mins + "m";
    }

    private static String fmtNum(int val) {
        return String.format(Locale.US, "%,d", val);
    }

    private void appendCompactSkillGroup(List<String> lore, String header, String colorHex,
                                         List<String> order, Map<String, Integer> levels, boolean zh) {
        lore.add("<" + colorHex + "><bold>" + header + "</bold></" + colorHex + ">");
        StringBuilder line = new StringBuilder();
        int onLine = 0;
        for (String id : order) {
            if (!levels.containsKey(id)) continue;
            int lvl = levels.getOrDefault(id, 0);
            if (onLine > 0) line.append(" <#475569>·</#475569> ");
            line.append("<#cbd5e1>").append(McMmoGuiManager.getSkillName(id, zh)).append("</#cbd5e1> ")
                    .append(lvl > 0 ? "<white>" + lvl + "</white>" : "<#64748b>0</#64748b>");
            onLine++;
            if (onLine == 2) {
                lore.add(line.toString());
                line.setLength(0);
                onLine = 0;
            }
        }
        if (onLine > 0) {
            lore.add(line.toString());
        }
    }

    private static final class PhoneHolder implements InventoryHolder {
        private final Screen screen;
        private final int page;
        private final String contextId;
        private final Map<Integer, UUID> slotTargets;
        private final Map<Integer, String> slotIds;
        private final boolean confirmFlag;
        private final Set<UUID> selectedTargets;
        private final UUID inspectUuid;
        private final Runnable backAction;

        private PhoneHolder(Screen screen, int page, String contextId,
                            Map<Integer, UUID> slotTargets, Map<Integer, String> slotIds, boolean confirmFlag) {
            this(screen, page, contextId, slotTargets, slotIds, confirmFlag, Collections.emptySet(), null, null);
        }

        private PhoneHolder(Screen screen, int page, String contextId,
                            Map<Integer, UUID> slotTargets, Map<Integer, String> slotIds,
                            boolean confirmFlag, Set<UUID> selectedTargets) {
            this(screen, page, contextId, slotTargets, slotIds, confirmFlag, selectedTargets, null, null);
        }

        private PhoneHolder(Screen screen, int page, String contextId,
                            Map<Integer, UUID> slotTargets, Map<Integer, String> slotIds,
                            boolean confirmFlag, Set<UUID> selectedTargets, UUID inspectUuid, Runnable backAction) {
            this.screen = screen;
            this.page = page;
            this.contextId = contextId;
            this.slotTargets = slotTargets;
            this.slotIds = slotIds;
            this.confirmFlag = confirmFlag;
            this.selectedTargets = selectedTargets != null ? selectedTargets : Collections.emptySet();
            this.inspectUuid = inspectUuid;
            this.backAction = backAction;
        }

        Screen screen() { return screen; }
        int page() { return page; }
        String contextId() { return contextId; }
        Map<Integer, UUID> slotTargets() { return slotTargets; }
        Map<Integer, String> slotIds() { return slotIds; }
        boolean confirmFlag() { return confirmFlag; }
        Set<UUID> selectedTargets() { return selectedTargets; }
        UUID inspectUuid() { return inspectUuid; }
        Runnable backAction() { return backAction; }

        @Override
        public @NotNull Inventory getInventory() {
            return Bukkit.createInventory(this, 9);
        }
    }
}
