package com.weeklyevents.gui;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoGuiBridge;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.i18n.MessageManager;
import com.weeklyevents.model.EventType;
import com.weeklyevents.phone.PhoneManager;
import com.weeklyevents.phone.PhoneManager.ActiveCall;
import com.weeklyevents.phone.PhoneManager.PendingCall;
import com.weeklyevents.security.SecurityCameraManager.CameraRecord;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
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
import org.jetbrains.annotations.NotNull;

import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.weeklyevents.gui.GuiStyle.*;

/**
 * Unified, bilingual (EN/ZH) GUI Hub for all /e player and admin features:
 * - Main Menu (/e, /e menu)
 * - Weekend Shifts Showcase (all 21 events + admin click-to-start)
 * - Security Cameras Hub + Group Cameras Browser (remote GUI & logs access)
 * - Death Safe Token & Security Camera 3x3 Crafting Recipes
 * - Language Selector (Auto / English / 中文)
 * - Admin Control Panel (for staff with shifts.admin)
 */
public class MenuGuiManager implements Listener {
    private static final DateTimeFormatter NEXT_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    // 28 symmetric slots in a 54-slot GUI (4 full inner rows of 7)
    private static final int[] EVENT_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    private enum Page {
        MAIN,
        EVENTS,
        CAMERAS_HUB,
        CAMERAS_LIST,
        RECIPE_TOKEN,
        RECIPE_CAMERA,
        LANGUAGE,
        ADMIN
    }

    private enum MainAction {
        PROFILE,
        PHONE_CALLS,
        PHONE_MESSAGES,
        PHONE_WAYPOINTS,
        SKILLS,
        PARTY,
        LEADERBOARD,
        CAMERAS,
        EVENTS,
        SURVIVAL,
        GRACE,
        NEWBIE,
        TOKEN,
        GUIDE,
        SETTINGS,
        LANGUAGE,
        LINKS,
        ADMIN,
        CLOSE
    }

    private record MainEntry(MainAction action, ItemStack item) {
    }

    private final ShiftsPlugin plugin;

    public MenuGuiManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean isAdmin(Player player) {
        return player.hasPermission("shifts.admin");
    }

    // ==================== PUBLIC OPENERS ====================

    public void openMainMenu(Player player) {
        openMainMenu(player, false);
    }

    private void openMainMenu(Player player, boolean confirmNewbieOff) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);
        boolean admin = isAdmin(player);

        McMmoGuiManager skillsGui = plugin.getMcMmoGuiManager();
        boolean skillsOn = skillsGui != null && skillsGui.isAvailable();
        McMmoGuiBridge.PlayerSnapshot snap = skillsOn
                ? McMmoGuiBridge.readPlayerSnapshot(player)
                : new McMmoGuiBridge.PlayerSnapshot(false, 0, Collections.emptyList(), Collections.emptyList(), null, null, null);
        McMmoGuiBridge.PlayerRanksSnapshot ranks = skillsOn
                ? McMmoGuiBridge.getCachedRanks(player.getName())
                : McMmoGuiBridge.PlayerRanksSnapshot.EMPTY;

        Map<Integer, MainAction> slotActions = new HashMap<>();
        HubHolder holder = new HubHolder(Page.MAIN, false, null, slotActions);
        Inventory gui = Bukkit.createInventory(holder, 54,
                parse(title("📱 sPhone", zh)));
        ItemStack emptyPane = createPane(Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 0; i < 54; i++) {
            gui.setItem(i, emptyPane);
        }

        // Row 0 (Topmost Center): 3 = Party, 4 = Profile, 5 = Skills
        if (skillsOn) {
            gui.setItem(3, skillsGui.buildHubPartyButton(player, snap, zh));
            slotActions.put(3, MainAction.PARTY);
        } else {
            gui.setItem(3, buildLinksHelpBtn(zh));
            slotActions.put(3, MainAction.LINKS);
        }

        gui.setItem(4, buildPhoneNotchHead(player, skillsGui, snap, ranks, lang, zh));
        slotActions.put(4, MainAction.PROFILE);

        if (skillsOn) {
            gui.setItem(5, skillsGui.buildSkillsHubButton(player, snap, zh));
            slotActions.put(5, MainAction.SKILLS);
        } else {
            gui.setItem(5, buildLanguageBtn(player, lang, zh));
            slotActions.put(5, MainAction.LANGUAGE);
        }

        // Row 1 (Diamond 1): 13 = Calls
        gui.setItem(13, buildPhoneCallsAppBtn(player, zh));
        slotActions.put(13, MainAction.PHONE_CALLS);

        // Row 2 (Diamond 2): 21 = Messages, 23 = Waypoints
        gui.setItem(21, buildPhoneMessagesAppBtn(player, zh));
        slotActions.put(21, MainAction.PHONE_MESSAGES);

        gui.setItem(23, buildPhoneWaypointsAppBtn(player, zh));
        slotActions.put(23, MainAction.PHONE_WAYPOINTS);

        // Row 3 (Diamond 3): 29 = Base Claims, 31 = Weekend Shifts, 33 = Survival / Token
        gui.setItem(29, buildCamerasHubBtn(player, zh));
        slotActions.put(29, MainAction.CAMERAS);

        gui.setItem(31, buildWeekendShiftsBtn(lang, zh));
        slotActions.put(31, MainAction.EVENTS);

        if (hasAnyActiveSurvivalTimedApp(player)) {
            gui.setItem(33, buildSurvivalAppBtn(player, lang, zh));
            slotActions.put(33, MainAction.SURVIVAL);
        } else {
            gui.setItem(33, buildTokenRecipeBtn(lang, zh));
            slotActions.put(33, MainAction.TOKEN);
        }

        // Row 4 (Diamond 2): 39 = Starter Guide, 41 = Settings
        gui.setItem(39, buildGuideBookBtn(zh));
        slotActions.put(39, MainAction.GUIDE);

        gui.setItem(41, buildSettingsAppBtn(player, lang, zh));
        slotActions.put(41, MainAction.SETTINGS);

        // Row 5 (Diamond 1 + OP Corner): 49 = Close sPhone, 53 = Admin (OPs)
        gui.setItem(49, buildNavButton(Material.DARK_OAK_DOOR,
                zh ? "<#94a3b8>✖ 锁屏 / 关闭 sPhone</#94a3b8>" : "<#94a3b8>✖ " + sc("Close sPhone") + "</#94a3b8>"));
        slotActions.put(49, MainAction.CLOSE);

        if (admin) {
            gui.setItem(53, buildAdminPanelBtn(zh));
            slotActions.put(53, MainAction.ADMIN);
        }

        player.openInventory(gui);

        if (skillsOn) {
            skillsGui.refreshRanksAsyncIfNeeded(player, () -> {
                if (player.getOpenInventory().getTopInventory().getHolder() == holder) {
                    McMmoGuiBridge.PlayerRanksSnapshot fresh = McMmoGuiBridge.getCachedRanks(player.getName());
                    gui.setItem(4, buildPhoneNotchHead(player, skillsGui, snap, fresh, lang, zh));
                }
            });
        }
    }

    private boolean hasAnyActiveSurvivalTimedApp(Player player) {
        boolean graceActive = plugin.getGracePeriodManager().isActive();
        boolean newbieActive = plugin.getNewbieProtectionManager().isProtected(player.getUniqueId());
        boolean endLocked = plugin.getEndUnlockManager() != null && plugin.getEndUnlockManager().isEndLocked();
        return graceActive || newbieActive || endLocked;
    }

    private ItemStack buildPhoneNotchHead(Player player, McMmoGuiManager skillsGui,
                                          McMmoGuiBridge.PlayerSnapshot snap,
                                          McMmoGuiBridge.PlayerRanksSnapshot ranks,
                                          String lang, boolean zh) {
        ItemStack head = skillsGui.buildHubProfileCard(player, snap, ranks, lang, zh);
        ItemMeta meta = head.getItemMeta();
        PhoneManager pm = plugin.getPhoneManager();
        if (meta != null && pm != null) {
            List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            UUID self = player.getUniqueId();
            boolean voiceOn = pm.getVoiceBridge().isVoiceConnected(self);
            boolean dnd = pm.isDnd(self);
            int unread = pm.getUnreadCount(self);
            ActiveCall call = pm.getActiveCall(self);

            List<Component> header = new ArrayList<>();
            String signal = voiceOn
                    ? "<#4ade80>📶 " + (zh ? "语音已连接" : "Voice Ready") + "</#4ade80>"
                    : "<#94a3b8>📵 " + (zh ? "语音未连" : "No Voice") + "</#94a3b8>";
            String dndBadge = dnd ? " <#475569>•</#475569> <#fca5a5>🔕 " + (zh ? "免打扰" : "DND") + "</#fca5a5>" : "";
            String unreadBadge = unread > 0 ? " <#475569>•</#475569> <#fde68a>💬 " + unread + "</#fde68a>" : "";
            header.add(parse(signal + dndBadge + unreadBadge));
            if (call != null) {
                String callPrefix = call.isGroupCall()
                        ? (zh ? "群通话 (" + call.size() + "人): " : "Group Call (" + call.size() + "): ")
                        : (zh ? "通话中: " : "On Call: ");
                header.add(parse("<#4ade80>📞 " + callPrefix
                        + "<white>" + plugin.getMessageManager().escapeTags(call.otherName(self))
                        + "</white> <#94a3b8>(" + PhoneManager.formatCallDuration(call.durationMs()) + ")</#94a3b8></#4ade80>"));
            }
            header.add(parse(DIVIDER));
            header.addAll(lore);
            meta.lore(header);
            head.setItemMeta(meta);
        }
        return head;
    }

    private ItemStack buildPhoneCallsAppBtn(Player player, boolean zh) {
        PhoneManager pm = plugin.getPhoneManager();
        UUID self = player.getUniqueId();
        ActiveCall active = pm != null ? pm.getActiveCall(self) : null;
        PendingCall pending = pm != null ? pm.getPendingCall(self) : null;
        int onlineOthers = Math.max(0, Bukkit.getOnlinePlayers().size() - 1);

        if (active != null) {
            String other = plugin.getMessageManager().escapeTags(active.otherName(self));
            boolean isGroup = active.isGroupCall();
            return buildItem(Material.LIME_DYE, true,
                    isGroup
                            ? (zh ? "<#4ade80><bold>📞 群组通话中 (" + active.size() + "人)</bold></#4ade80>"
                            : "<#4ade80><bold>📞 Group Call (" + active.size() + ")</bold></#4ade80>")
                            : (zh ? "<#4ade80><bold>📞 通话中</bold></#4ade80>" : "<#4ade80><bold>📞 On Call</bold></#4ade80>"),
                    List.of(
                            label(isGroup ? "Members:" : "With:", isGroup ? "成员:" : "对方:", zh) + " <white>" + other + "</white>",
                            label("Time:", "时长:", zh) + " <#4ade80>" + PhoneManager.formatCallDuration(active.durationMs()) + "</#4ade80>",
                            "",
                            "<#fca5a5>▸ " + (zh ? (isGroup && active.size() > 2 ? "左键：离开群通话" : "左键：挂断通话")
                                    : sc(isGroup && active.size() > 2 ? "Left-Click: Leave Call" : "Left-Click: Hang Up")) + "</#fca5a5>",
                            subAction("Right-Click: Calls App (Add +)", "右键：打开通话界面（可加人）", zh)
                    ));
        }
        if (pending != null && pending.calleeUuid().equals(self)) {
            String caller = plugin.getMessageManager().escapeTags(pending.callerName());
            List<String> lore = new ArrayList<>();
            lore.add(label("From:", "来电人:", zh) + " <white>" + caller + "</white>");
            if (pending.groupCall()) {
                String peers = pm.describeGroupInvitePeers(pending);
                if (!peers.isEmpty()) {
                    lore.add(label("With:", "群成员:", zh) + " <#cbd5e1>" + plugin.getMessageManager().escapeTags(peers) + "</#cbd5e1>");
                }
            }
            lore.add("");
            lore.add("<#4ade80>▸ " + (zh ? (pending.groupCall() ? "左键：加入群通话" : "左键：立即接听")
                    : sc(pending.groupCall() ? "Left-Click: Join Group Call" : "Left-Click: Answer")) + "</#4ade80>");
            lore.add("<#fca5a5>▸ " + (zh ? "右键：拒接来电" : sc("Right-Click: Decline")) + "</#fca5a5>");
            return buildItem(Material.BELL, true,
                    pending.groupCall()
                            ? (zh ? "<#fde68a><bold>🔔 群通话邀请: " + caller + "</bold></#fde68a>"
                            : "<#fde68a><bold>🔔 Group Call Invite</bold></#fde68a>")
                            : (zh ? "<#fde68a><bold>🔔 来电: " + caller + "</bold></#fde68a>"
                            : "<#fde68a><bold>🔔 Incoming Call</bold></#fde68a>"),
                    lore);
        }
        if (pm != null && pm.hasOutgoingCall(self)) {
            List<PendingCall> out = pm.getOutgoingPendingCalls(self);
            String labelTxt = out.size() > 1
                    ? (zh ? out.size() + " 位玩家" : out.size() + " players")
                    : (out.isEmpty() ? "..." : plugin.getMessageManager().escapeTags(out.get(0).calleeName()));
            return buildItem(Material.BELL, true,
                    zh ? "<#7dd3fc><bold>📞 正在呼叫…</bold></#7dd3fc>" : "<#7dd3fc><bold>📞 Calling…</bold></#7dd3fc>",
                    List.of(
                            label("Ringing:", "正在振铃:", zh) + " <white>" + labelTxt + "</white>",
                            "",
                            "<#fca5a5>▸ " + (zh ? "左键：取消呼叫" : sc("Left-Click: Cancel")) + "</#fca5a5>",
                            subAction("Right-Click: Calls App", "右键：打开通话界面", zh)
                    ));
        }
        return buildItem(Material.BELL, false,
                zh ? "<#4ade80><bold>📞 sPhone 通话</bold></#4ade80>" : "<#4ade80><bold>📞 sPhone Calls</bold></#4ade80>",
                List.of(
                        zh ? "<#cbd5e1>支持单人通话、多人连麦与队伍群呼。</#cbd5e1>"
                                : "<#cbd5e1>1-on-1, Group Calls & Party Calls via Voice Chat.</#cbd5e1>",
                        label("Online:", "在线可呼:", zh) + " <white>" + onlineOthers + "</white>",
                        "",
                        action("Click to call", "点击打开拨号", zh)
                ));
    }

    private ItemStack buildPhoneMessagesAppBtn(Player player, boolean zh) {
        PhoneManager pm = plugin.getPhoneManager();
        int unread = pm != null ? pm.getUnreadCount(player.getUniqueId()) : 0;
        int total = pm != null ? pm.getInbox(player.getUniqueId()).size() : 0;

        List<String> lore = new ArrayList<>();
        lore.add(zh ? "<#cbd5e1>给在线或离线好友发送短信留言。</#cbd5e1>"
                : "<#cbd5e1>Send online & offline texts to players.</#cbd5e1>");
        if (unread > 0) {
            lore.add(label("Unread:", "未读短信:", zh) + " <#4ade80><bold>" + unread + "</bold></#4ade80>");
        } else {
            lore.add(label("Inbox:", "收件箱:", zh) + " <white>" + total + "</white>");
        }
        lore.add("");
        lore.add(action("Click to open messages", "点击打开短信", zh));

        ItemStack item = buildCustomHead(HEAD_CHAT,
                zh ? "<#7dd3fc><bold>💬 短信" + (unread > 0 ? " (" + unread + ")" : "") + "</bold></#7dd3fc>"
                        : "<#7dd3fc><bold>💬 Messages" + (unread > 0 ? " (" + unread + ")" : "") + "</bold></#7dd3fc>",
                lore);
        if (unread > 0) {
            item.setAmount(Math.min(64, unread));
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
                meta.addItemFlags(ItemFlag.values());
                item.setItemMeta(meta);
            }
        }
        return item;
    }

    private ItemStack buildPhoneWaypointsAppBtn(Player player, boolean zh) {
        PhoneManager pm = plugin.getPhoneManager();
        int count = pm != null ? pm.getWaypoints(player.getUniqueId()).size() : 0;
        int deaths = pm != null ? pm.getRecentDeaths(player.getUniqueId()).size() : 0;
        return buildItem(Material.RECOVERY_COMPASS, false,
                zh ? "<#38bdf8><bold>📍 坐标与死亡点</bold></#38bdf8>" : "<#38bdf8><bold>📍 Waypoints</bold></#38bdf8>",
                List.of(
                        zh ? "<#cbd5e1>保存坐标、下界门换算与近期死亡坐标。</#cbd5e1>"
                                : "<#cbd5e1>Saved coords, Nether ÷8 & recent death points.</#cbd5e1>",
                        label("Saved:", "已存坐标:", zh) + " <#7dd3fc>" + count + "/" + PhoneManager.MAX_WAYPOINTS_PER_PLAYER + "</#7dd3fc>"
                                + " <#475569>•</#475569> " + label("Deaths:", "死亡点:", zh) + " <#fca5a5>" + deaths + "</#fca5a5>",
                        "",
                        action("Click to open", "点击查看坐标", zh)
                ));
    }

    private ItemStack buildSurvivalAppBtn(Player player, String lang, boolean zh) {
        MessageManager msg = plugin.getMessageManager();
        boolean graceActive = plugin.getGracePeriodManager().isActive();
        boolean endLocked = plugin.getEndUnlockManager() != null && plugin.getEndUnlockManager().isEndLocked();
        boolean newbieActive = plugin.getNewbieProtectionManager().isProtected(player.getUniqueId());
        List<String> lore = new ArrayList<>();
        lore.add(zh ? "<#cbd5e1>免死金牌与当前生效的限时保护 / 倒计时。</#cbd5e1>"
                : "<#cbd5e1>Death Safe Token & active server protections.</#cbd5e1>");
        if (graceActive) {
            lore.add("<#4ade80>● " + (zh ? "保护期: " : "Grace: ") + "<white>"
                    + msg.formatDuration(lang, plugin.getGracePeriodManager().getRemainingMillis()) + "</white></#4ade80>");
        }
        if (endLocked) {
            lore.add("<#c084fc>● " + (zh ? "末地开放: " : "The End: ") + "<white>"
                    + plugin.getEndUnlockManager().formatRemainingOrState(lang) + "</white></#c084fc>");
        }
        if (newbieActive) {
            lore.add("<#7dd3fc>● " + (zh ? "萌新保护: " : "Newbie: ") + "<white>"
                    + msg.formatDuration(lang, plugin.getNewbieProtectionManager().getRemainingMs(player.getUniqueId())) + "</white></#7dd3fc>");
        }
        lore.add("");
        lore.add(action("Click to open", "点击查看", zh));
        return buildItem(Material.TOTEM_OF_UNDYING, graceActive || endLocked || newbieActive,
                zh ? "<#fbbf24><bold>🛡 生存与免死牌</bold></#fbbf24>" : "<#fbbf24><bold>🛡 Survival & Token</bold></#fbbf24>",
                lore);
    }

    private ItemStack buildSettingsAppBtn(Player player, String lang, boolean zh) {
        PhoneManager pm = plugin.getPhoneManager();
        boolean dnd = pm != null && pm.isDnd(player.getUniqueId());
        String saved = plugin.getDataManager().getPlayerLanguage(player.getUniqueId());
        String curLang = (saved == null || saved.isBlank())
                ? (zh ? "自动" : "Auto")
                : ("zh".equalsIgnoreCase(saved) ? "中文" : "EN");
        return buildItem(Material.COMPARATOR, false,
                zh ? "<#cbd5e1><bold>⚙ sPhone 设置</bold></#cbd5e1>" : "<#cbd5e1><bold>⚙ sPhone Settings</bold></#cbd5e1>",
                List.of(
                        label("Language:", "语言:", zh) + " <white>" + curLang + "</white> <#475569>•</#475569> "
                                + label("DND:", "免打扰:", zh) + (dnd ? " <#fca5a5>" + (zh ? "开" : "ON") + "</#fca5a5>" : " <#4ade80>" + (zh ? "关" : "OFF") + "</#4ade80>"),
                        zh ? "<#94a3b8>语言、免打扰、铃声、地图与社区链接。</#94a3b8>"
                                : "<#94a3b8>Language, DND, ringtone, map & Discord.</#94a3b8>",
                        "",
                        action("Click to configure", "点击打开设置", zh)
                ));
    }

    public void openEventsMenu(Player player) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);
        boolean admin = isAdmin(player);

        int totalShifts = EventType.values().length;
        HubHolder holder = new HubHolder(Page.EVENTS, false, null);
        Inventory gui = Bukkit.createInventory(holder, 54,
                parse(title(zh ? "✦ 每日轮换事件 (" + totalShifts + "种)"
                        : "✦ Daily Shifts (" + totalShifts + ")", zh)));
        fillFrame(gui, 54);

        // Slot 4: Active Event Summary
        boolean hasActive = plugin.getEventManager().hasActiveEvents();
        List<String> statusLore = new ArrayList<>();
        if (hasActive) {
            String activeNames = plugin.getEventManager().formatActiveEvents(lang);
            String remaining = msg.formatDuration(lang, plugin.getEventManager().getRemainingMillis());
            statusLore.add(zh ? "<#94a3b8>当前生效:</#94a3b8> <#86efac>" + activeNames + "</#86efac>"
                    : "<#94a3b8>Active Now:</#94a3b8> <#86efac>" + activeNames + "</#86efac>");
            statusLore.add(zh ? "<#94a3b8>剩余时间:</#94a3b8> <white>" + remaining + "</white>"
                    : "<#94a3b8>Time Left:</#94a3b8> <white>" + remaining + "</white>");
        } else {
            String nextStr = plugin.getEventManager().getNextScheduledTrigger().format(NEXT_TIME_FMT);
            statusLore.add(zh ? "<#94a3b8>当前状态:</#94a3b8> <white>暂无每日活动</white>"
                    : "<#94a3b8>Status:</#94a3b8> <white>No active shift</white>");
            statusLore.add(zh ? "<#94a3b8>下次开启:</#94a3b8> <#fde68a>" + nextStr + " (每日 00:00)</#fde68a>"
                    : "<#94a3b8>Next Spin:</#94a3b8> <#fde68a>" + nextStr + " (00:00 Daily)</#fde68a>");
        }
        int durHours = plugin.getConfigManager().getEventDurationHours();
        int dualPct = (int) Math.round(plugin.getConfigManager().getDualEventChance() * 100.0);
        int triplePct = (int) Math.round(plugin.getConfigManager().getTripleEventChance() * 100.0);
        statusLore.add(zh ? "<#64748b>每日 " + durHours + "h 轮换 • " + dualPct + "% 双开 / " + triplePct + "% 三开</#64748b>"
                : "<#64748b>Daily " + durHours + "h rotation • " + dualPct + "% double / " + triplePct + "% triple</#64748b>");
        gui.setItem(4, buildItem(hasActive ? Material.NETHER_STAR : Material.CLOCK, hasActive,
                zh ? "<gradient:#fbbf24:#f59e0b><bold>✦ 每日轮换状态</bold></gradient>"
                        : "<gradient:#fbbf24:#f59e0b><bold>✦ Daily Shift Status</bold></gradient>",
                statusLore));

        // 16 Event Tiles
        EventType[] all = EventType.values();
        for (int i = 0; i < Math.min(all.length, EVENT_SLOTS.length); i++) {
            EventType type = all[i];
            boolean active = plugin.getEventManager().isEventActive(type);
            boolean enabled = plugin.getConfigManager().isEventEnabled(type);
            String name = msg.getPlainForLang(lang, type.getNameKey());
            String desc = msg.getPlainForLang(lang, type.getDescriptionKey());

            List<String> lore = new ArrayList<>();
            if (active) {
                lore.add(zh ? "<#86efac><bold>● 当前正在进行中！</bold></#86efac>" : "<#86efac><bold>● CURRENTLY ACTIVE!</bold></#86efac>");
            } else if (!enabled) {
                lore.add(zh ? "<#fca5a5>○ 已在配置中禁用</#fca5a5>" : "<#fca5a5>○ Disabled in config</#fca5a5>");
            } else {
                lore.add(zh ? "<#94a3b8>○ 轮换奖池中</#94a3b8>" : "<#94a3b8>○ In daily rotation</#94a3b8>");
            }
            lore.add("");
            for (String wrapped : wrapText(desc, zh ? 20 : 34)) {
                lore.add("<#cbd5e1>" + wrapped + "</#cbd5e1>");
            }
            if (admin) {
                lore.add("");
                lore.add(zh ? "<#fde68a>⚡ 管理员：点击立即开启此事件</#fde68a>"
                        : "<#fde68a>⚡ Admin: Click to start this shift now</#fde68a>");
            }

            String titleColor = active ? "<#86efac><bold>✦ " + name + "</bold></#86efac>"
                    : "<#fde68a><bold>" + name + "</bold></#fde68a>";
            gui.setItem(EVENT_SLOTS[i], buildItem(getEventIcon(type), active, titleColor, lore));
        }

        // Bottom bar: Back (49), Admin Spin (47) & Stop (51) if admin
        if (admin) {
            gui.setItem(47, buildItem(Material.FIREWORK_ROCKET, false,
                    zh ? "<#7dd3fc><bold>🎰 触发轮盘抽奖</bold></#7dd3fc>" : "<#7dd3fc><bold>🎰 Spin Roulette</bold></#7dd3fc>",
                    List.of(zh ? "<#94a3b8>立即运行双 BossBar 轮盘抽奖</#94a3b8>" : "<#94a3b8>Run the Dual-BossBar roulette spin</#94a3b8>")));
            gui.setItem(51, buildItem(Material.BARRIER, false,
                    zh ? "<#fca5a5><bold>✖ 停止当前活动</bold></#fca5a5>" : "<#fca5a5><bold>✖ Stop Active Shift</bold></#fca5a5>",
                    List.of(zh ? "<#94a3b8>立即结束当前生效的每日事件</#94a3b8>" : "<#94a3b8>Stop currently active daily shift(s)</#94a3b8>")));
        }
        gui.setItem(49, buildBackButton(zh, false));

        player.openInventory(gui);
    }

    public void openCamerasHub(Player player) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);

        HubHolder holder = new HubHolder(Page.CAMERAS_HUB, false, null);
        Inventory gui = Bukkit.createInventory(holder, 36,
                parse(title(zh ? "✦ 领地监控中心" : "✦ Base Claims Hub", zh)));
        fillFrame(gui, 36);

        String partyName = McMmoPartyHelper.getPartyName(player);
        boolean inParty = partyName != null && !partyName.isBlank();
        boolean isLeader = inParty && McMmoPartyHelper.isPartyLeader(player.getUniqueId(), partyName);
        List<CameraRecord> playerCams = plugin.getSecurityCameraManager().getCamerasPlacedBy(player.getUniqueId());
        List<CameraRecord> groupCams = inParty
                ? plugin.getSecurityCameraManager().getCamerasForParty(partyName)
                : Collections.emptyList();
        CameraRecord chunkCam = plugin.getSecurityCameraManager().getCameraForChunk(player.getLocation());
        boolean canManageHere = chunkCam != null && inParty && chunkCam.isSameParty(partyName);

        // Slot 4: Party Camera Overview
        var style = plugin.getPartyStyleManager();
        int maxPlayerCams = inParty ? style.getMaxCamerasPerPlayer(partyName) : style.getBaseMaxPerPlayer();
        int maxGroupCams = inParty ? style.getMaxCamerasPerGroup(partyName) : style.getBaseMaxPerGroup();
        List<String> overviewLore = new ArrayList<>();
        if (inParty) {
            int pLvl = style.getPartyLevel(partyName);
            overviewLore.add((zh ? "<#94a3b8>所属队伍:</#94a3b8> " : "<#94a3b8>Party:</#94a3b8> ")
                    + style.formatMiniMessagePartyName(partyName) + " <#fbbf24>[Lv." + pLvl + "]</#fbbf24>");
            overviewLore.add((zh ? "<#94a3b8>个人监控:</#94a3b8> <#7dd3fc>" : "<#94a3b8>Your Cameras:</#94a3b8> <#7dd3fc>")
                    + playerCams.size() + "/" + maxPlayerCams + "</#7dd3fc>");
            overviewLore.add((zh ? "<#94a3b8>队伍监控:</#94a3b8> <#fde68a>" : "<#94a3b8>Group Cameras:</#94a3b8> <#fde68a>")
                    + groupCams.size() + "/" + maxGroupCams + "</#fde68a>");
            var nextTier = style.getNextTier(pLvl);
            if (nextTier != null) {
                overviewLore.add((zh ? "<#64748b>队伍 Lv." : "<#64748b>Party Lv.") + nextTier.level()
                        + " → " + nextTier.maxPerPlayer() + (zh ? "/人 • " : "/player • ") + nextTier.maxPerGroup() + (zh ? " 区块</#64748b>" : " chunks</#64748b>"));
            }
        } else {
            overviewLore.add(zh ? "<#fca5a5>你还没有加入任何队伍！</#fca5a5>"
                    : "<#fca5a5>You are not in a party yet!</#fca5a5>");
            overviewLore.add(zh ? "<#cbd5e1>单人玩家可在 <white>/e party</white> 中创建单人小队</#cbd5e1>"
                    : "<#cbd5e1>Solo players: create a party in <white>/e party</white></#cbd5e1>");
        }
        gui.setItem(4, buildItem(Material.CRYING_OBSIDIAN, inParty,
                zh ? "<gradient:#38bdf8:#818cf8><bold>✦ 队伍监控概览</bold></gradient>"
                        : "<gradient:#38bdf8:#818cf8><bold>✦ Group Camera Overview</bold></gradient>",
                overviewLore));

        // Slot 11: Manage Camera in Current Chunk
        List<String> curLore = new ArrayList<>();
        if (canManageHere) {
            String safeCurLabel = plugin.getSecurityCameraManager().formatSafeDisplayLabel(chunkCam);
            curLore.add((zh ? "<#86efac>当前位于监控 <white>" : "<#86efac>Standing in Camera <white>")
                    + safeCurLabel + " [Lv." + chunkCam.getTier() + "]</white></#86efac>");
            curLore.add(zh ? "<#cbd5e1>升级、改名、开关警报、Lv.4 隐蔽或拆除回收</#cbd5e1>"
                    : "<#cbd5e1>Upgrade, rename, toggle alerts, Lv.4 stealth & pick up</#cbd5e1>");
            curLore.add("");
            curLore.add(zh ? "<#fde68a>▸ 点击打开此监控控制面板</#fde68a>" : "<#fde68a>▸ Click to open Camera Control GUI</#fde68a>");
        } else {
            curLore.add(zh ? "<#94a3b8>你当前不在本队的领地区块内。</#94a3b8>" : "<#94a3b8>Not standing in your group's claim.</#94a3b8>");
            curLore.add(zh ? "<#64748b>走入领地，或直接潜行 + 右键监控</#64748b>" : "<#64748b>Stand in your claim or Shift+R-Click a camera</#64748b>");
        }
        gui.setItem(11, buildItem(canManageHere ? Material.COMPARATOR : Material.GRAY_DYE, canManageHere,
                zh ? "<#7dd3fc><bold>⚙ 当前区块监控面板</bold></#7dd3fc>" : "<#7dd3fc><bold>⚙ Manage Camera Here</bold></#7dd3fc>",
                curLore));

        // Slot 13: Browse All Group Cameras
        gui.setItem(13, buildItem(Material.ENDER_EYE, !groupCams.isEmpty(),
                (zh ? "<#fde68a><bold>📷 浏览队伍全部监控</bold></#fde68a> <#94a3b8>(" : "<#fde68a><bold>📷 Browse Group Cameras</bold></#fde68a> <#94a3b8>(")
                        + groupCams.size() + ")</#94a3b8>",
                List.of(
                        zh ? "<#cbd5e1>查看所有监控坐标、等级与日志数量。</#cbd5e1>" : "<#cbd5e1>View all camera coords, tiers & log counts.</#cbd5e1>",
                        zh ? "<#cbd5e1>左键打开面板 • 右键直接查看日志！</#cbd5e1>" : "<#cbd5e1>Left-Click: Control GUI • Right-Click: Logs!</#cbd5e1>",
                        "",
                        zh ? "<#86efac>▸ 点击打开监控列表</#86efac>" : "<#86efac>▸ Click to browse cameras</#86efac>"
                )));

        // Slot 15: Camera Crafting Recipe
        gui.setItem(15, buildItem(Material.CRAFTING_TABLE, false,
                zh ? "<#86efac><bold>🛠 监控摄像头配方</bold></#86efac>" : "<#86efac><bold>🛠 Camera Crafting Recipe</bold></#86efac>",
                List.of(
                        zh ? "<#cbd5e1>查看领地监控摄像头的 3x3 合成表。</#cbd5e1>" : "<#cbd5e1>View the 3x3 Security Camera recipe.</#cbd5e1>",
                        "",
                        zh ? "<#fde68a>▸ 点击查看合成配方</#fde68a>" : "<#fde68a>▸ Click to view recipe</#fde68a>"
                )));

        // Slot 20: Recent Logs Here
        List<String> logLore = new ArrayList<>();
        if (canManageHere) {
            int cnt = chunkCam.getRecentLogs().size();
            String safeCurLabel = plugin.getSecurityCameraManager().formatSafeDisplayLabel(chunkCam);
            logLore.add((zh ? "<#cbd5e1>当前监控 <white>" : "<#cbd5e1>Camera <white>") + safeCurLabel
                    + (zh ? "</white> 已保存 <white>" : "</white> has <white>") + cnt
                    + (zh ? "</white> 条日志。</#cbd5e1>" : "</white> recent log(s).</#cbd5e1>"));
            logLore.add("");
            logLore.add(zh ? "<#86efac>▸ 点击查看监控日志</#86efac>" : "<#86efac>▸ Click to inspect logs</#86efac>");
        } else {
            logLore.add(zh ? "<#94a3b8>站在本队领地区块内可快捷查看日志，</#94a3b8>" : "<#94a3b8>Stand inside your claim for quick logs,</#94a3b8>");
            logLore.add(zh ? "<#64748b>或点击上方「浏览队伍全部监控」远程查看。</#64748b>" : "<#64748b>or right-click any camera in Browse Group Cameras.</#64748b>");
        }
        gui.setItem(20, buildItem(canManageHere ? Material.WRITABLE_BOOK : Material.BOOK, canManageHere && !chunkCam.getRecentLogs().isEmpty(),
                zh ? "<#fde68a><bold>📜 当前区块监控日志</bold></#fde68a>" : "<#fde68a><bold>📜 Recent Logs Here</bold></#fde68a>",
                logLore));

        // Slot 22: Ally Alerts Toggle (Leader)
        boolean ignoreAllies = inParty
                ? plugin.getDataManager().isGroupCameraIgnoreAllies(partyName, plugin.getConfigManager().isSecurityCameraIgnoreMcmmoAllies())
                : plugin.getConfigManager().isSecurityCameraIgnoreMcmmoAllies();
        List<String> allyLore = new ArrayList<>();
        allyLore.add((zh ? "<#94a3b8>当前设置:</#94a3b8> " : "<#94a3b8>Current:</#94a3b8> ")
                + (ignoreAllies
                        ? (zh ? "<#86efac>排除盟友（默认）</#86efac>" : "<#86efac>Ignore Allies (Default)</#86efac>")
                        : (zh ? "<#fde68a>盟友也触发警报</#fde68a>" : "<#fde68a>Notify on Allies Too</#fde68a>")));
        allyLore.add(zh ? "<#cbd5e1>盟友始终免受领地耐久限制。</#cbd5e1>" : "<#cbd5e1>Allied parties always bypass block durability.</#cbd5e1>");
        allyLore.add("");
        allyLore.add(isLeader
                ? (zh ? "<#fde68a>▸ 队长点击切换盟友提醒</#fde68a>" : "<#fde68a>▸ Owner: Click to toggle</#fde68a>")
                : (zh ? "<#64748b>仅队长可修改此设置</#64748b>" : "<#64748b>Only the party owner can change this</#64748b>"));
        gui.setItem(22, buildItem(Material.SHIELD, !ignoreAllies,
                zh ? "<#7dd3fc><bold>🤝 盟友警报设置</bold></#7dd3fc>" : "<#7dd3fc><bold>🤝 Ally Alert Setting</bold></#7dd3fc>",
                allyLore));

        // Slot 24: Discord Alert Settings & Test (Leader)
        List<String> discLore = new ArrayList<>();
        if (inParty) {
            String url = plugin.getDataManager().getGroupCameraWebhookUrl(partyName);
            boolean hasHook = url != null && !url.isBlank();
            String mode = plugin.getDataManager().getGroupCameraNotifyMode(partyName);
            boolean linked = plugin.getSecurityCameraManager().getDiscordNotifier().isLinked(player.getUniqueId());
            discLore.add((zh ? "<#94a3b8>通知模式:</#94a3b8> <#fde68a>" : "<#94a3b8>Alert Mode:</#94a3b8> <#fde68a>") + mode.toUpperCase(Locale.ROOT) + "</#fde68a>");
            discLore.add((zh ? "<#94a3b8>队伍 Webhook:</#94a3b8> " : "<#94a3b8>Group Webhook:</#94a3b8> ")
                    + (hasHook ? "<#86efac>Configured</#86efac>" : "<#94a3b8>None</#94a3b8>"));
            discLore.add((zh ? "<#94a3b8>你的 Discord:</#94a3b8> " : "<#94a3b8>Your Discord:</#94a3b8> ")
                    + (linked ? (zh ? "<#86efac>已绑定</#86efac>" : "<#86efac>Linked</#86efac>")
                              : (zh ? "<#fca5a5>未绑定</#fca5a5>" : "<#fca5a5>Not Linked</#fca5a5>")));
            discLore.add("");
            if (isLeader) {
                discLore.add(zh ? "<#86efac>▸ 左键切换模式 (dm / webhook / both)</#86efac>" : "<#86efac>▸ Left-Click: Cycle mode (dm/webhook/both)</#86efac>");
                discLore.add(zh ? "<#7dd3fc>▸ 右键发送测试警报</#7dd3fc>" : "<#7dd3fc>▸ Right-Click: Send test alert</#7dd3fc>");
                discLore.add(zh ? "<#64748b>配置链接: /e cam webhook set <url></#64748b>" : "<#64748b>Set URL via: /e cam webhook set <url></#64748b>");
            } else {
                discLore.add(zh ? "<#64748b>仅队长可修改模式或测试警报</#64748b>" : "<#64748b>Only party leader can change mode or test</#64748b>");
            }
        } else {
            discLore.add(zh ? "<#94a3b8>加入队伍后可配置队伍警报。</#94a3b8>" : "<#94a3b8>Join a party to configure alerts.</#94a3b8>");
        }
        gui.setItem(24, buildItem(Material.BELL, inParty,
                zh ? "<#c084fc><bold>🔔 Discord 警报与测试</bold></#c084fc>" : "<#c084fc><bold>🔔 Discord Alerts & Test</bold></#c084fc>",
                discLore));

        // Slot 31: Back to Main Menu
        gui.setItem(31, buildBackButton(zh, false));

        player.openInventory(gui);
    }

    public void openGroupCamerasList(Player player) {
        String lang = plugin.getMessageManager().resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);

        String partyName = McMmoPartyHelper.getPartyName(player);
        List<CameraRecord> cams = (partyName != null && !partyName.isBlank())
                ? plugin.getSecurityCameraManager().getCamerasForParty(partyName)
                : Collections.emptyList();

        List<String> camIds = new ArrayList<>(Math.min(cams.size(), 36));
        HubHolder holder = new HubHolder(Page.CAMERAS_LIST, false, camIds);
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title((zh ? "✦ 队伍监控列表 (" : "✦ Group Claims (") + cams.size() + ")", zh)));

        ItemStack border = createPane(Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 36; i < 45; i++) {
            gui.setItem(i, border);
        }

        if (cams.isEmpty()) {
            ItemStack filler = createPane(Material.GRAY_STAINED_GLASS_PANE);
            for (int i = 0; i < 36; i++) {
                gui.setItem(i, filler);
            }
            gui.setItem(13, buildItem(Material.PAPER, false,
                    zh ? "<#94a3b8><bold>队伍暂无监控摄像头</bold></#94a3b8>" : "<#94a3b8><bold>No Cameras Placed Yet</bold></#94a3b8>",
                    List.of(zh ? "<#64748b>返回监控中心查看合成配方并放置！</#64748b>"
                            : "<#64748b>Go back to view the recipe and place one!</#64748b>")));
        } else {
            int limit = Math.min(cams.size(), 36);
            for (int i = 0; i < limit; i++) {
                CameraRecord cam = cams.get(i);
                camIds.add(cam.getId());
                int maxHp = plugin.getConfigManager().getSecurityCameraTierHp(cam.getTier());
                double mult = plugin.getSecurityCameraManager().getEffectiveChunkMultiplier(cam);
                String multStr = Math.abs(mult - Math.rint(mult)) < 0.01
                        ? String.valueOf((int) Math.rint(mult))
                        : String.format(Locale.ROOT, "%.1f", mult);
                boolean stealth = cam.getTier() >= 4 && cam.isHideEntryNotice();
                String safeDisplayName = plugin.getSecurityCameraManager().formatSafeDisplayName(cam);
                String idPrefix = cam.hasCustomName()
                        ? ((zh ? "<#94a3b8>编号:</#94a3b8> <#7dd3fc>#" : "<#94a3b8>ID:</#94a3b8> <#7dd3fc>#")
                                + cam.getId() + "</#7dd3fc> <#475569>•</#475569> ")
                        : "";

                List<String> lore = List.of(
                        idPrefix + (zh ? "<#94a3b8>放置者:</#94a3b8> <white>" : "<#94a3b8>Placer:</#94a3b8> <white>") + cam.getOwnerName() + "</white>",
                        (zh ? "<#94a3b8>坐标:</#94a3b8> <white>" : "<#94a3b8>Location:</#94a3b8> <white>")
                                + cam.getWorld() + " @ " + cam.getX() + ", " + cam.getY() + ", " + cam.getZ() + "</white>",
                        (zh ? "<#94a3b8>等级:</#94a3b8> <#fde68a>Lv." : "<#94a3b8>Tier:</#94a3b8> <#fde68a>Lv.") + cam.getTier()
                                + "</#fde68a> <#475569>•</#475569> <#7dd3fc>" + multStr + "x</#7dd3fc> <#475569>•</#475569> <white>" + maxHp + " HP</white>",
                        (zh ? "<#94a3b8>警报:</#94a3b8> " : "<#94a3b8>Alerts:</#94a3b8> ")
                                + (cam.isAlertsEnabled()
                                        ? (zh ? "<#86efac>开启</#86efac>" : "<#86efac>ON</#86efac>")
                                        : (zh ? "<#fca5a5>静音</#fca5a5>" : "<#fca5a5>Muted</#fca5a5>"))
                                + " <#475569>•</#475569> "
                                + (zh ? "<#94a3b8>日志:</#94a3b8> <white>" : "<#94a3b8>Logs:</#94a3b8> <white>") + cam.getRecentLogs().size() + "</white>"
                                + (stealth ? (zh ? " <#c084fc>• 隐蔽</#c084fc>" : " <#c084fc>• Stealth</#c084fc>") : ""),
                        "",
                        zh ? "<#86efac>▸ 左键打开控制面板</#86efac>" : "<#86efac>▸ Left-Click: Open Control GUI</#86efac>",
                        zh ? "<#fde68a>▸ 右键查看近期日志</#fde68a>" : "<#fde68a>▸ Right-Click: View Recent Logs</#fde68a>"
                );
                Material icon = cam.getTier() >= 4 ? Material.NETHER_STAR : Material.CRYING_OBSIDIAN;
                gui.setItem(i, buildItem(icon, cam.getTier() >= 3,
                        "<gradient:#38bdf8:#818cf8><bold>✦ " + safeDisplayName + "</bold></gradient> <#fde68a>[Lv." + cam.getTier() + "]</#fde68a>",
                        lore));
            }
        }

        gui.setItem(40, buildBackButton(zh, true));
        player.openInventory(gui);
    }

    public void openTokenRecipeMenu(Player player) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);

        HubHolder holder = new HubHolder(Page.RECIPE_TOKEN, false, null);
        Inventory gui = Bukkit.createInventory(holder, 45, msg.getForLang(lang, "token.recipe-title"));
        fillFrame(gui, 45);

        gui.setItem(10, new ItemStack(Material.NETHERITE_INGOT));
        gui.setItem(11, new ItemStack(Material.HEAVY_CORE));
        gui.setItem(12, new ItemStack(Material.NETHERITE_INGOT));

        gui.setItem(19, new ItemStack(Material.RECOVERY_COMPASS));
        gui.setItem(20, new ItemStack(Material.TOTEM_OF_UNDYING));
        gui.setItem(21, new ItemStack(Material.MUSIC_DISC_5));

        gui.setItem(28, new ItemStack(Material.ENCHANTED_GOLDEN_APPLE));
        gui.setItem(29, new ItemStack(Material.NETHER_STAR));
        gui.setItem(30, new ItemStack(Material.ENCHANTED_GOLDEN_APPLE));

        ItemStack arrow = new ItemStack(Material.CRAFTING_TABLE);
        ItemMeta arrowMeta = arrow.getItemMeta();
        arrowMeta.displayName(msg.getForLang(lang, "token.recipe-chat-header")
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        arrow.setItemMeta(arrowMeta);
        gui.setItem(23, arrow);

        gui.setItem(25, plugin.getDeathTokenManager().createToken(lang));
        gui.setItem(40, buildBackButton(zh, false));

        player.openInventory(gui);
    }

    public void openCameraRecipeMenu(Player player) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);

        HubHolder holder = new HubHolder(Page.RECIPE_CAMERA, false, null);
        Inventory gui = Bukkit.createInventory(holder, 45, msg.getForLang(lang, "camera.recipe-title"));
        fillFrame(gui, 45);

        gui.setItem(10, new ItemStack(Material.IRON_INGOT));
        gui.setItem(11, new ItemStack(Material.REDSTONE));
        gui.setItem(12, new ItemStack(Material.IRON_INGOT));

        gui.setItem(19, new ItemStack(Material.GLASS_PANE));
        gui.setItem(20, new ItemStack(Material.AMETHYST_SHARD));
        gui.setItem(21, new ItemStack(Material.GLASS_PANE));

        gui.setItem(28, new ItemStack(Material.IRON_INGOT));
        gui.setItem(29, new ItemStack(Material.COPPER_INGOT));
        gui.setItem(30, new ItemStack(Material.IRON_INGOT));

        ItemStack arrow = new ItemStack(Material.CRAFTING_TABLE);
        ItemMeta arrowMeta = arrow.getItemMeta();
        arrowMeta.displayName(msg.getForLang(lang, "camera.recipe-title")
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        arrow.setItemMeta(arrowMeta);
        gui.setItem(23, arrow);

        gui.setItem(25, plugin.getSecurityCameraManager().createCameraItem(lang));
        gui.setItem(40, buildBackButton(zh, true));

        player.openInventory(gui);
    }

    public void openLanguageMenu(Player player) {
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);
        String saved = plugin.getDataManager().getPlayerLanguage(player.getUniqueId());
        boolean isAuto = saved == null || saved.isBlank();
        boolean isEn = "en".equalsIgnoreCase(saved);
        boolean isZh = "zh".equalsIgnoreCase(saved);

        HubHolder holder = new HubHolder(Page.LANGUAGE, false, null);
        Inventory gui = Bukkit.createInventory(holder, 27,
                parse(title(zh ? "✦ 语言设置 / Language" : "✦ Language / 语言设置", zh)));
        fillFrame(gui, 27);

        gui.setItem(11, buildItem(Material.PAPER, isEn,
                "<#fde68a><bold>English</bold></#fde68a>",
                List.of(
                        isEn ? "<#86efac>● Currently Selected</#86efac>" : "<#94a3b8>Switch all menus, holograms & guide to English</#94a3b8>",
                        "",
                        "<#7dd3fc>▸ Click to select English</#7dd3fc>"
                )));

        gui.setItem(13, buildItem(Material.COMPASS, isAuto,
                zh ? "<#7dd3fc><bold>自动检测 (Auto)</bold></#7dd3fc>" : "<#7dd3fc><bold>Auto-Detect (自动)</bold></#7dd3fc>",
                List.of(
                        isAuto ? (zh ? "<#86efac>● 当前生效</#86efac>" : "<#86efac>● Currently Active</#86efac>")
                               : (zh ? "<#94a3b8>自动跟随你的 Minecraft 客户端语言</#94a3b8>" : "<#94a3b8>Automatically match your Minecraft client locale</#94a3b8>"),
                        "",
                        zh ? "<#fde68a>▸ 点击开启自动检测</#fde68a>" : "<#fde68a>▸ Click to use Auto-Detect</#fde68a>"
                )));

        gui.setItem(15, buildItem(Material.MAP, isZh,
                "<#fde68a><bold>简体中文</bold></#fde68a>",
                List.of(
                        isZh ? "<#86efac>● 当前已选</#86efac>" : "<#94a3b8>将所有界面、监控悬浮字与指南书切换为中文</#94a3b8>",
                        "",
                        "<#7dd3fc>▸ 点击切换为简体中文</#7dd3fc>"
                )));

        gui.setItem(22, buildBackButton(zh, false));
        player.openInventory(gui);
    }

    public void openAdminMenu(Player player) {
        if (!isAdmin(player)) {
            openMainMenu(player);
            return;
        }
        MessageManager msg = plugin.getMessageManager();
        String lang = msg.resolveLanguage(player);
        boolean zh = "zh".equalsIgnoreCase(lang);

        HubHolder holder = new HubHolder(Page.ADMIN, false, null);
        Inventory gui = Bukkit.createInventory(holder, 36,
                parse(title(zh ? "⚡ Shifts 管理面板" : "⚡ Admin Panel", zh)));
        fillFrame(gui, 36);

        boolean graceActive = plugin.getGracePeriodManager().isActive();
        boolean shiftActive = plugin.getEventManager().hasActiveEvents();

        // Slot 4: Quick Debug Snapshot
        gui.setItem(4, buildItem(Material.COMMAND_BLOCK, true,
                zh ? "<gradient:#fbbf24:#f59e0b><bold>⚡ 服务器实时状态</bold></gradient>"
                        : "<gradient:#fbbf24:#f59e0b><bold>⚡ Live Server Status</bold></gradient>",
                List.of(
                        (zh ? "<#94a3b8>当前每日事件:</#94a3b8> <white>" : "<#94a3b8>Active Shift:</#94a3b8> <white>")
                                + (shiftActive ? plugin.getEventManager().formatActiveEvents(lang) : msg.getPlainForLang(lang, "common.none")) + "</white>",
                        (zh ? "<#94a3b8>保护期:</#94a3b8> " : "<#94a3b8>Grace Period:</#94a3b8> ")
                                + (graceActive ? "<#86efac>ACTIVE</#86efac>" : "<#94a3b8>OFF</#94a3b8>"),
                        (zh ? "<#94a3b8>末地状态:</#94a3b8> " : "<#94a3b8>The End:</#94a3b8> ")
                                + (plugin.getEndUnlockManager().isEndLocked()
                                ? "<#c084fc>" + plugin.getEndUnlockManager().formatRemainingOrState(lang) + "</#c084fc>"
                                : "<#86efac>" + plugin.getEndUnlockManager().formatRemainingOrState(lang) + "</#86efac>"),
                        (zh ? "<#94a3b8>监控摄像头总数:</#94a3b8> <white>" : "<#94a3b8>Total Cameras:</#94a3b8> <white>")
                                + plugin.getSecurityCameraManager().getTotalCameraCount() + "</white>",
                        (zh ? "<#94a3b8>在线萌新保护:</#94a3b8> <white>" : "<#94a3b8>Protected Newbies:</#94a3b8> <white>")
                                + plugin.getNewbieProtectionManager().getActiveCount() + "</white>"
                )));

        // Slot 11: Spin Roulette
        gui.setItem(11, buildItem(Material.FIREWORK_ROCKET, false,
                zh ? "<#7dd3fc><bold>🎰 触发每日轮盘抽奖</bold></#7dd3fc>" : "<#7dd3fc><bold>🎰 Spin Daily Roulette</bold></#7dd3fc>",
                List.of(
                        zh ? "<#cbd5e1>在全服运行双 BossBar 轮盘抽取活动。</#cbd5e1>" : "<#cbd5e1>Trigger Dual-BossBar roulette spin server-wide.</#cbd5e1>",
                        zh ? "<#64748b>想指定开启某项？请到「每日事件」菜单点击！</#64748b>" : "<#64748b>Want a specific event? Click it in Daily Shifts!</#64748b>"
                )));

        // Slot 13: Stop Active Shift
        gui.setItem(13, buildItem(Material.BARRIER, shiftActive,
                zh ? "<#fca5a5><bold>✖ 停止当前每日事件</bold></#fca5a5>" : "<#fca5a5><bold>✖ Stop Active Shift</bold></#fca5a5>",
                List.of(
                        shiftActive
                                ? (zh ? "<#fde68a>▸ 点击立即停止当前活动</#fde68a>" : "<#fde68a>▸ Click to stop current shift</#fde68a>")
                                : (zh ? "<#94a3b8>当前没有运行中的每日事件</#94a3b8>" : "<#94a3b8>No active shift right now</#94a3b8>")
                )));

        // Slot 15: Toggle Grace Period
        gui.setItem(15, buildItem(graceActive ? Material.REDSTONE_TORCH : Material.GOLDEN_APPLE, graceActive,
                graceActive
                        ? (zh ? "<#fca5a5><bold>🛡 结束开服保护期</bold></#fca5a5>" : "<#fca5a5><bold>🛡 Stop Grace Period</bold></#fca5a5>")
                        : (zh ? "<#86efac><bold>🛡 开启开服保护期</bold></#86efac>" : "<#86efac><bold>🛡 Start Grace Period</bold></#86efac>"),
                List.of(
                        graceActive
                                ? (zh ? "<#cbd5e1>点击立即结束保护期并解锁 PvP 与传送门。</#cbd5e1>" : "<#cbd5e1>Click to end Grace Period now.</#cbd5e1>")
                                : (zh ? "<#cbd5e1>点击开启 " + plugin.getConfigManager().getGracePeriodDurationHours() + " 小时开服保护期。</#cbd5e1>"
                                      : "<#cbd5e1>Click to start " + plugin.getConfigManager().getGracePeriodDurationHours() + "h Grace Period.</#cbd5e1>")
                )));

        // Slot 21: Give Death Safe Token to Self
        gui.setItem(21, buildItem(Material.TOTEM_OF_UNDYING, true,
                zh ? "<#86efac><bold>✦ 给予自己免死金牌</bold></#86efac>" : "<#86efac><bold>✦ Give Self Death Token</bold></#86efac>",
                List.of(zh ? "<#cbd5e1>发放 1 枚免死金牌到你的背包。</#cbd5e1>"
                        : "<#cbd5e1>Give yourself 1 Death Safe Token.</#cbd5e1>")));

        // Slot 23: Reload Plugin
        gui.setItem(23, buildItem(Material.REPEATER, false,
                zh ? "<#7dd3fc><bold>↻ 重载配置与语言</bold></#7dd3fc>" : "<#7dd3fc><bold>↻ Reload Config & Lang</bold></#7dd3fc>",
                List.of(zh ? "<#cbd5e1>重载 config.yml、语言、调度器与悬浮字。</#cbd5e1>"
                        : "<#cbd5e1>Reload config.yml, messages, scheduler & holograms.</#cbd5e1>")));

        gui.setItem(31, buildBackButton(zh, false));
        player.openInventory(gui);
    }

    // ==================== MAIN MENU BUTTON BUILDERS ====================

    private ItemStack buildWeekendShiftsBtn(String lang, boolean zh) {
        MessageManager msg = plugin.getMessageManager();
        boolean active = plugin.getEventManager().hasActiveEvents();
        List<String> lore = new ArrayList<>();
        int totalShifts = EventType.values().length;
        if (active) {
            lore.add("<#4ade80>● " + plugin.getEventManager().formatActiveEvents(lang) + "</#4ade80>");
            lore.add(label("Time Left:", "剩余时间:", zh) + " <white>"
                    + msg.formatDuration(lang, plugin.getEventManager().getRemainingMillis()) + "</white>");
        } else {
            lore.add(zh ? "<#cbd5e1>" + totalShifts + " 种每日特色轮换事件。</#cbd5e1>"
                    : "<#cbd5e1>" + totalShifts + " rotating daily gameplay events.</#cbd5e1>");
            lore.add(label("Next:", "下次:", zh) + (zh ? " <white>每日 00:00</white>" : " <white>00:00 Daily</white>"));
        }
        lore.add("");
        lore.add(action("Click to browse", "点击浏览活动", zh));
        return buildItem(active ? Material.FIREWORK_STAR : Material.CLOCK, active,
                zh ? "<#c084fc><bold>每日轮换事件</bold></#c084fc>" : "<#c084fc><bold>Daily Shifts</bold></#c084fc>",
                lore);
    }

    private ItemStack buildGracePeriodBtn(String lang, boolean zh) {
        MessageManager msg = plugin.getMessageManager();
        boolean active = plugin.getGracePeriodManager().isActive();
        List<String> lore = new ArrayList<>();
        if (active) {
            lore.add("<#4ade80>● " + (zh ? "生效中（剩余 " : sc("Active") + " (")
                    + "<white>" + msg.formatDuration(lang, plugin.getGracePeriodManager().getRemainingMillis()) + "</white>"
                    + (zh ? "）</#4ade80>" : " left)</#4ade80>"));
        } else {
            lore.add("<#64748b>🔒 <strikethrough>" + (zh ? "已结束" : "Inactive") + "</strikethrough></#64748b>");
        }
        lore.add(DIVIDER);
        lore.add(zh ? "<#4ade80>✔</#4ade80> <#cbd5e1>主世界死亡保留背包与经验</#cbd5e1>" : "<#4ade80>✔</#4ade80> <#cbd5e1>Overworld KeepInventory</#cbd5e1>");
        lore.add(zh ? "<#4ade80>✔</#4ade80> <#cbd5e1>禁止 PvP + 永久防火免疫</#cbd5e1>" : "<#4ade80>✔</#4ade80> <#cbd5e1>PvP Disabled + Fire Immunity</#cbd5e1>");
        lore.add(zh ? "<#64748b>🔒</#64748b> <#94a3b8>下界传送门暂锁</#94a3b8>" : "<#64748b>🔒</#64748b> <#94a3b8>Nether Portal Locked</#94a3b8>");
        return buildItem(Material.GOLDEN_APPLE, active,
                zh ? "<#4ade80><bold>开服 72h 保护期</bold></#4ade80>" : "<#4ade80><bold>72h Grace Period</bold></#4ade80>",
                lore);
    }

    private ItemStack buildNewbieShieldBtn(Player player, String lang, boolean zh, boolean confirmOff) {
        MessageManager msg = plugin.getMessageManager();
        boolean active = plugin.getNewbieProtectionManager().isProtected(player.getUniqueId());
        if (!active) {
            return buildItem(Material.GRAY_DYE, false,
                    zh ? "<#94a3b8>30分钟萌新保护</#94a3b8>" : "<#94a3b8>30m Newbie Shield</#94a3b8>",
                    List.of("<#64748b>🔒 <strikethrough>" + (zh ? "未生效" : "Inactive") + "</strikethrough></#64748b>"));
        }
        String rem = msg.formatDuration(lang, plugin.getNewbieProtectionManager().getRemainingMs(player.getUniqueId()));
        if (confirmOff) {
            return buildItem(Material.RED_CONCRETE, true,
                    zh ? "<#ef4444><bold>⚠ 再次点击永久关闭保护</bold></#ef4444>" : "<#ef4444><bold>Confirm Disable Shield</bold></#ef4444>",
                    List.of(
                            label("Remaining:", "剩余时间:", zh) + " <white>" + rem + "</white>",
                            zh ? "<#fca5a5>关闭后无法恢复，立即开启 PvP！</#fca5a5>" : "<#fca5a5>Cannot be re-enabled once turned off!</#fca5a5>"
                    ));
        }
        return buildItem(Material.LIME_DYE, true,
                zh ? "<#4ade80><bold>30分钟萌新保护</bold></#4ade80>" : "<#4ade80><bold>30m Newbie Shield</bold></#4ade80>",
                List.of(
                        "<#4ade80>● " + (zh ? "保护中（剩余 " : sc("Active") + " (") + "<white>" + rem + "</white>" + (zh ? "）</#4ade80>" : ")</#4ade80>"),
                        DIVIDER,
                        zh ? "<#cbd5e1>双向免受玩家 PvP 伤害。</#cbd5e1>" : "<#cbd5e1>PvP is disabled both ways while active.</#cbd5e1>",
                        "",
                        "<#f87171>▸ " + (zh ? "点击提前关闭保护" : sc("Click to disable early")) + "</#f87171>"
                ));
    }

    private ItemStack buildCamerasHubBtn(Player player, boolean zh) {
        String party = McMmoPartyHelper.getPartyName(player);
        int groupCount = (party != null && !party.isBlank())
                ? plugin.getSecurityCameraManager().getCamerasForParty(party).size()
                : 0;
        int maxGroupCams = (party != null && !party.isBlank())
                ? plugin.getPartyStyleManager().getMaxCamerasPerGroup(party)
                : plugin.getPartyStyleManager().getBaseMaxPerGroup();
        return buildCustomHead(HEAD_CAMERA,
                zh ? "<#38bdf8><bold>基地领地</bold></#38bdf8>" : "<#38bdf8><bold>Base Claims</bold></#38bdf8>",
                List.of(
                        zh ? "<#cbd5e1>领地监控、日志与 Discord 警报。</#cbd5e1>"
                                : "<#cbd5e1>Claim cameras, logs & Discord alerts.</#cbd5e1>",
                        label("Claims:", "队伍领地:", zh) + " <#7dd3fc>"
                                + groupCount + "/" + maxGroupCams + "</#7dd3fc>",
                        "",
                        action("Click to open", "点击打开领地中心", zh)
                ));
    }

    private ItemStack buildTokenRecipeBtn(String lang, boolean zh) {
        return buildItem(Material.TOTEM_OF_UNDYING, true,
                zh ? "<#fbbf24><bold>免死金牌</bold></#fbbf24>" : "<#fbbf24><bold>Death Safe Token</bold></#fbbf24>",
                List.of(
                        zh ? "<#cbd5e1>随身携带，死亡保留背包与经验。</#cbd5e1>"
                                : "<#cbd5e1>Saves your full inventory & XP on death.</#cbd5e1>",
                        label("Drop Rate:", "宝箱掉率:", zh) + " <#4ade80>0.67%</#4ade80> <#64748b>(" + (zh ? "可合成" : sc("or craft")) + ")</#64748b>",
                        "",
                        action("Click for recipe", "点击查看配方", zh)
                ));
    }

    private ItemStack buildGuideBookBtn(boolean zh) {
        return buildItem(Material.WRITTEN_BOOK, true,
                zh ? "<#fde68a><bold>新手指南</bold></#fde68a>" : "<#fde68a><bold>Starter Guide</bold></#fde68a>",
                List.of(
                        zh ? "<#cbd5e1>翻阅 Shifts 图文新手指南。</#cbd5e1>"
                                : "<#cbd5e1>Open the Shifts starter guide book.</#cbd5e1>",
                        "",
                        action("Click to read", "点击阅读", zh)
                ));
    }

    private ItemStack buildLanguageBtn(Player player, String lang, boolean zh) {
        String saved = plugin.getDataManager().getPlayerLanguage(player.getUniqueId());
        String current = (saved == null || saved.isBlank())
                ? (zh ? "自动 (" + ("zh".equals(lang) ? "中文" : "EN") + ")" : "Auto (" + ("zh".equals(lang) ? "中文" : "EN") + ")")
                : ("zh".equalsIgnoreCase(saved) ? "简体中文" : "English");
        return buildCustomHead(HEAD_GLOBE,
                zh ? "<#7dd3fc><bold>语言 / Language</bold></#7dd3fc>" : "<#7dd3fc><bold>Language / 语言</bold></#7dd3fc>",
                List.of(
                        label("Current:", "当前语言:", zh) + " <white>" + current + "</white>",
                        zh ? "<#94a3b8>同步切换菜单、聊天、悬浮字与指南书。</#94a3b8>"
                                : "<#94a3b8>Updates menus, chat, holograms & guide.</#94a3b8>",
                        "",
                        action("Click to change", "点击切换语言", zh)
                ));
    }

    private ItemStack buildLinksHelpBtn(boolean zh) {
        var cfg = plugin.getConfigManager();
        return buildItem(Material.COMPASS, false,
                zh ? "<#4ade80><bold>地图与社区链接</bold></#4ade80>" : "<#4ade80><bold>Links & Commands</bold></#4ade80>",
                List.of(
                        label("3D Map:", "3D 地图:", zh) + " <#7dd3fc>" + cfg.getMapDisplayHost() + "</#7dd3fc>",
                        label("Discord:", "Discord:", zh) + " <#c084fc>" + cfg.getDiscordDisplayHost() + "</#c084fc>",
                        "",
                        action("Click to send links & help", "点击在聊天栏发送链接与命令", zh)
                ));
    }

    private ItemStack buildAdminPanelBtn(boolean zh) {
        return buildItem(Material.COMMAND_BLOCK, true,
                zh ? "<#f87171><bold>⚡ 管理员面板</bold></#f87171>" : "<#f87171><bold>⚡ Admin Panel</bold></#f87171>",
                List.of(
                        zh ? "<#cbd5e1>轮盘抽奖、保护期、免死金牌与重载配置。</#cbd5e1>"
                                : "<#cbd5e1>Spin roulette, grace, tokens & reload.</#cbd5e1>",
                        "",
                        action("Click to open admin panel", "点击打开管理面板", zh)
                ));
    }

    // ==================== CLICK & DRAG HANDLERS ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof HubHolder holder)) {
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
        switch (holder.page()) {
            case MAIN -> handleMainClick(player, slot, event.getClick(), holder.confirmFlag(), holder.mainActions());
            case EVENTS -> handleEventsClick(player, slot);
            case CAMERAS_HUB -> handleCamerasHubClick(player, slot, event.getClick());
            case CAMERAS_LIST -> handleCamerasListClick(player, slot, event.getClick(), holder.cameraIds());
            case RECIPE_TOKEN -> {
                if (slot == 40) {
                    clickSound(player);
                    openMainMenu(player);
                }
            }
            case RECIPE_CAMERA -> {
                if (slot == 40) {
                    clickSound(player);
                    openCamerasHub(player);
                }
            }
            case LANGUAGE -> handleLanguageClick(player, slot);
            case ADMIN -> handleAdminClick(player, slot);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof HubHolder) {
            event.setCancelled(true);
        }
    }

    private void handleMainClick(Player player, int slot, ClickType click, boolean confirmNewbieOff, Map<Integer, MainAction> actions) {
        MainAction action = actions != null ? actions.get(slot) : null;
        if (action == null) {
            return;
        }
        switch (action) {
            case PHONE_CALLS -> {
                PhoneManager pm = plugin.getPhoneManager();
                UUID self = player.getUniqueId();
                if (pm != null && (pm.isInCall(self) || pm.hasOutgoingCall(self)) && !click.isRightClick()) {
                    pm.endCall(player);
                    openMainMenu(player);
                } else if (pm != null && pm.hasIncomingCall(self)) {
                    if (click.isRightClick()) {
                        pm.declineCall(player);
                    } else {
                        pm.acceptCall(player);
                    }
                    openMainMenu(player);
                } else {
                    clickSound(player);
                    plugin.getPhoneGuiManager().openCallsApp(player);
                }
            }
            case PHONE_MESSAGES -> {
                clickSound(player);
                plugin.getPhoneGuiManager().openMessagesApp(player, 0);
            }
            case PHONE_WAYPOINTS -> {
                clickSound(player);
                plugin.getPhoneGuiManager().openWaypointsApp(player, null);
            }
            case SURVIVAL -> {
                clickSound(player);
                plugin.getPhoneGuiManager().openSurvivalApp(player, false);
            }
            case SETTINGS -> {
                clickSound(player);
                plugin.getPhoneGuiManager().openSettingsApp(player);
            }
            case PROFILE -> {
                clickSound(player);
                if (click.isRightClick()) {
                    plugin.getPhoneGuiManager().openPlayersDirectory(player, 0);
                } else {
                    plugin.getPhoneGuiManager().openPlayerStats(player, player.getUniqueId(), player.getName(),
                            () -> openMainMenu(player));
                }
            }
            case SKILLS -> {
                if (plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
                    clickSound(player);
                    plugin.getMcMmoGuiManager().openSkillsMenu(player);
                }
            }
            case PARTY -> {
                if (plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
                    clickSound(player);
                    if (click.isRightClick()) {
                        plugin.getMcMmoGuiManager().openPartyDirectory(player,
                                McMmoGuiBridge.PartySortMode.TOTAL_POWER, 0, false, () -> openMainMenu(player));
                    } else {
                        plugin.getMcMmoGuiManager().openPartyMenu(player);
                    }
                }
            }
            case LEADERBOARD -> {
                if (plugin.getMcMmoGuiManager() != null && plugin.getMcMmoGuiManager().isAvailable()) {
                    clickSound(player);
                    plugin.getMcMmoGuiManager().openLeaderboard(player, null, true);
                }
            }
            case EVENTS -> {
                clickSound(player);
                openEventsMenu(player);
            }
            case GRACE -> {
                clickSound(player);
                player.closeInventory();
                player.performCommand("e grace");
            }
            case NEWBIE -> {
                if (!plugin.getNewbieProtectionManager().isProtected(player.getUniqueId())) {
                    openMainMenu(player, false);
                    return;
                }
                if (!confirmNewbieOff) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 0.9f);
                    openMainMenu(player, true);
                } else {
                    if (plugin.getNewbieProtectionManager().disableForPlayer(player)) {
                        plugin.getMessageManager().send(player, "newbie.disabled");
                        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                    }
                    openMainMenu(player, false);
                }
            }
            case CAMERAS -> {
                clickSound(player);
                openCamerasHub(player);
            }
            case TOKEN -> {
                clickSound(player);
                openTokenRecipeMenu(player);
            }
            case GUIDE -> {
                player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 1.0f);
                player.closeInventory();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        plugin.getStarterGuideBookManager().handleGuideCommand(player);
                    }
                });
            }
            case LANGUAGE -> {
                clickSound(player);
                openLanguageMenu(player);
            }
            case LINKS -> sendLinksAndHelp(player);
            case ADMIN -> {
                if (isAdmin(player)) {
                    clickSound(player);
                    openAdminMenu(player);
                }
            }
            case CLOSE -> {
                clickSound(player);
                player.closeInventory();
            }
        }
    }

    private void handleEventsClick(Player player, int slot) {
        if (slot == 49) {
            clickSound(player);
            openMainMenu(player);
            return;
        }
        if (!isAdmin(player)) {
            return;
        }
        MessageManager msg = plugin.getMessageManager();
        if (slot == 47) {
            if (plugin.getEventManager().getRouletteAnimation().isRunning()) {
                msg.send(player, "admin.spin-already-running");
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            } else {
                plugin.getEventManager().triggerManualRouletteSpin();
                msg.send(player, "admin.spin-started");
                player.closeInventory();
            }
            return;
        }
        if (slot == 51) {
            if (!plugin.getEventManager().hasActiveEvents()) {
                msg.send(player, "admin.no-active-event");
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            } else {
                plugin.getEventManager().stopActiveEvents(true);
                msg.send(player, "admin.event-stopped");
                clickSound(player);
                openEventsMenu(player);
            }
            return;
        }

        EventType[] all = EventType.values();
        for (int i = 0; i < Math.min(all.length, EVENT_SLOTS.length); i++) {
            if (EVENT_SLOTS[i] == slot) {
                EventType chosen = all[i];
                int hours = plugin.getConfigManager().getEventDurationHours();
                plugin.getEventManager().forceActivateEvents(List.of(chosen), hours);
                String lang = msg.resolveLanguage(player);
                msg.send(player, "admin.event-started",
                        "{events}", plugin.getEventManager().formatEventList(lang, List.of(chosen)),
                        "{hours}", String.valueOf(hours));
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.3f);
                openEventsMenu(player);
                return;
            }
        }
    }

    private void handleCamerasHubClick(Player player, int slot, ClickType clickType) {
        MessageManager msg = plugin.getMessageManager();
        String partyName = McMmoPartyHelper.getPartyName(player);
        boolean inParty = partyName != null && !partyName.isBlank();
        boolean isLeader = inParty && McMmoPartyHelper.isPartyLeader(player.getUniqueId(), partyName);

        switch (slot) {
            case 11 -> {
                CameraRecord cam = plugin.getSecurityCameraManager().getCameraForChunk(player.getLocation());
                if (cam != null && inParty && cam.isSameParty(partyName)) {
                    clickSound(player);
                    plugin.getSecurityCameraManager().openCameraGui(player, cam);
                } else {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    msg.sendActionBar(player, "camera.gui-no-camera");
                }
            }
            case 13 -> {
                if (!inParty) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    msg.send(player, "camera.need-party");
                    return;
                }
                clickSound(player);
                openGroupCamerasList(player);
            }
            case 15 -> {
                clickSound(player);
                openCameraRecipeMenu(player);
            }
            case 20 -> {
                CameraRecord cam = plugin.getSecurityCameraManager().getCameraForChunk(player.getLocation());
                if (cam != null && inParty && cam.isSameParty(partyName)) {
                    player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 1.1f);
                    plugin.getSecurityCameraManager().openCameraLogsGui(player, cam);
                } else {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    msg.sendActionBar(player, "camera.gui-no-camera");
                }
            }
            case 22 -> {
                if (!inParty) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    msg.send(player, "camera.need-party");
                    return;
                }
                if (!isLeader) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    msg.send(player, "camera.leader-only", "{group}", partyName);
                    return;
                }
                boolean current = plugin.getDataManager().isGroupCameraIgnoreAllies(
                        partyName, plugin.getConfigManager().isSecurityCameraIgnoreMcmmoAllies());
                boolean next = !current;
                plugin.getDataManager().setGroupCameraIgnoreAllies(partyName, next);
                plugin.getDataManager().save();
                msg.send(player, next ? "camera.allies-set-ignore" : "camera.allies-set-notify", "{group}", partyName);
                clickSound(player);
                openCamerasHub(player);
            }
            case 24 -> {
                if (!inParty) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    msg.send(player, "camera.need-party");
                    return;
                }
                if (!isLeader) {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    msg.send(player, "camera.leader-only", "{group}", partyName);
                    return;
                }
                if (clickType.isRightClick()) {
                    plugin.getSecurityCameraManager().sendInGameTestNotification(partyName, player.getName());
                    Set<UUID> members = McMmoPartyHelper.getPartyMemberUuids(partyName);
                    if (!plugin.getSecurityCameraManager().getDiscordNotifier().isAnyGroupAlertChannelConfigured(partyName, members)) {
                        msg.send(player, "camera.webhook-none-configured");
                    } else {
                        plugin.getSecurityCameraManager().getDiscordNotifier().sendGroupTestAlert(partyName, members, player.getName());
                        msg.send(player, "camera.webhook-tested",
                                "{group}", partyName,
                                "{mode}", plugin.getDataManager().getGroupCameraNotifyMode(partyName));
                    }
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.9f, 1.4f);
                } else {
                    String currentMode = plugin.getDataManager().getGroupCameraNotifyMode(partyName).toLowerCase(Locale.ROOT);
                    String nextMode = switch (currentMode) {
                        case "dm" -> "webhook";
                        case "webhook" -> "both";
                        default -> "dm";
                    };
                    plugin.getDataManager().setGroupCameraNotifyMode(partyName, nextMode);
                    plugin.getDataManager().save();
                    msg.send(player, "camera.webhook-mode-set", "{group}", partyName, "{mode}", nextMode);
                    clickSound(player);
                    openCamerasHub(player);
                }
            }
            case 31 -> {
                clickSound(player);
                openMainMenu(player);
            }
        }
    }

    private void handleCamerasListClick(Player player, int slot, ClickType clickType, List<String> cameraIds) {
        if (slot == 40) {
            clickSound(player);
            openCamerasHub(player);
            return;
        }
        if (cameraIds == null || slot < 0 || slot >= cameraIds.size()) {
            return;
        }
        CameraRecord cam = plugin.getSecurityCameraManager().getCameraById(cameraIds.get(slot));
        if (cam == null) {
            openGroupCamerasList(player);
            return;
        }
        if (clickType.isRightClick()) {
            player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 1.1f);
            plugin.getSecurityCameraManager().openCameraLogsGui(player, cam);
        } else {
            clickSound(player);
            plugin.getSecurityCameraManager().openCameraGui(player, cam);
        }
    }

    private void handleLanguageClick(Player player, int slot) {
        MessageManager msg = plugin.getMessageManager();
        switch (slot) {
            case 11 -> {
                plugin.getDataManager().setPlayerLanguage(player.getUniqueId(), "en");
                plugin.getDataManager().save();
                msg.send(player, "lang.set-en");
                refreshPlayerLocaleAssets(player);
                clickSound(player);
                openLanguageMenu(player);
            }
            case 13 -> {
                plugin.getDataManager().setPlayerLanguage(player.getUniqueId(), null);
                plugin.getDataManager().save();
                String detected = msg.detectClientLanguage(player).equals("zh") ? "中文" : "English";
                msg.send(player, "lang.set-auto", "{detected}", detected);
                refreshPlayerLocaleAssets(player);
                clickSound(player);
                openLanguageMenu(player);
            }
            case 15 -> {
                plugin.getDataManager().setPlayerLanguage(player.getUniqueId(), "zh");
                plugin.getDataManager().save();
                msg.send(player, "lang.set-zh");
                refreshPlayerLocaleAssets(player);
                clickSound(player);
                openLanguageMenu(player);
            }
            case 22 -> {
                clickSound(player);
                openMainMenu(player);
            }
        }
    }

    private void handleAdminClick(Player player, int slot) {
        if (!isAdmin(player)) {
            player.closeInventory();
            return;
        }
        MessageManager msg = plugin.getMessageManager();
        switch (slot) {
            case 11 -> {
                if (plugin.getEventManager().getRouletteAnimation().isRunning()) {
                    msg.send(player, "admin.spin-already-running");
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                } else {
                    plugin.getEventManager().triggerManualRouletteSpin();
                    msg.send(player, "admin.spin-started");
                    player.closeInventory();
                }
            }
            case 13 -> {
                if (!plugin.getEventManager().hasActiveEvents()) {
                    msg.send(player, "admin.no-active-event");
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                } else {
                    plugin.getEventManager().stopActiveEvents(true);
                    msg.send(player, "admin.event-stopped");
                    clickSound(player);
                    openAdminMenu(player);
                }
            }
            case 15 -> {
                if (plugin.getGracePeriodManager().isActive()) {
                    plugin.getGracePeriodManager().endGracePeriod(true);
                    msg.send(player, "admin.grace-stopped");
                } else {
                    int hours = plugin.getConfigManager().getGracePeriodDurationHours();
                    plugin.getGracePeriodManager().startGracePeriod(hours);
                    msg.send(player, "admin.grace-started", "{hours}", String.valueOf(hours));
                }
                clickSound(player);
                openAdminMenu(player);
            }
            case 21 -> {
                String lang = msg.resolveLanguage(player);
                ItemStack token = plugin.getDeathTokenManager().createToken(lang);
                Map<Integer, ItemStack> overflow = player.getInventory().addItem(token);
                for (ItemStack extra : overflow.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), extra);
                }
                msg.send(player, "admin.token-given", "{amount}", "1", "{player}", player.getName());
                player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.8f, 1.2f);
            }
            case 23 -> {
                plugin.getConfigManager().reload();
                plugin.getMessageManager().reload();
                plugin.getEventManager().reloadScheduler();
                plugin.getBonusShiftsHandler().syncAllOnlinePlayers();
                plugin.getSecurityCameraManager().registerRecipe();
                plugin.getSecurityCameraManager().refreshAllHolograms();
                msg.send(player, "admin.reloaded");
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
                openAdminMenu(player);
            }
            case 31 -> {
                clickSound(player);
                openMainMenu(player);
            }
        }
    }

    private void refreshPlayerLocaleAssets(Player player) {
        plugin.getEventManager().getRouletteAnimation().refreshLanguage(player);
        plugin.getSecurityCameraManager().refreshHologramVisibilityForPlayer(player);
        plugin.getStarterGuideBookManager().refreshBookInInventory(player);
    }

    public void sendLinksAndHelpPublic(Player player) {
        sendLinksAndHelp(player);
    }

    private void sendLinksAndHelp(Player player) {
        clickSound(player);
        player.closeInventory();
        boolean zh = "zh".equalsIgnoreCase(plugin.getMessageManager().resolveLanguage(player));
        var cfg = plugin.getConfigManager();
        String mapUrl = cfg.getMapUrl().replace("'", "");
        String mapHost = cfg.getMapDisplayHost();
        String discordUrl = cfg.getDiscordInviteUrl().replace("'", "");
        String discordHost = cfg.getDiscordDisplayHost();
        player.sendMessage(plugin.getMessageManager().parse(
                zh ? "<gradient:#fbbf24:#f59e0b><bold>✦ 服务器链接</bold></gradient> "
                        + "<click:open_url:'" + mapUrl + "'><#7dd3fc><underlined>[3D 地图 " + mapHost + "]</underlined></#7dd3fc></click> "
                        + "<click:open_url:'" + discordUrl + "'><#c084fc><underlined>[Discord " + discordHost + "]</underlined></#c084fc></click>"
                   : "<gradient:#fbbf24:#f59e0b><bold>✦ Server Links</bold></gradient> "
                        + "<click:open_url:'" + mapUrl + "'><#7dd3fc><underlined>[3D Map " + mapHost + "]</underlined></#7dd3fc></click> "
                        + "<click:open_url:'" + discordUrl + "'><#c084fc><underlined>[Discord " + discordHost + "]</underlined></#c084fc></click>"
        ));
        player.performCommand("e help");
    }

    // ==================== HELPERS ====================

    private void clickSound(Player player) {
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.75f, 1.1f);
    }

    private void fillFrame(Inventory gui, int size) {
        ItemStack border = createPane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack mid = createPane(Material.GRAY_STAINED_GLASS_PANE);
        int bottomStart = size - 9;
        for (int i = 0; i < size; i++) {
            gui.setItem(i, (i < 9 || i >= bottomStart) ? border : mid);
        }
    }

    private ItemStack createPane(Material mat) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.empty());
        item.setItemMeta(meta);
        return item;
    }

    private Component parse(String raw) {
        return plugin.getMessageManager().parse(raw)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private ItemStack buildItem(Material mat, boolean glint, String nameRaw, List<String> loreRaw) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        if (glint) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.displayName(parse(nameRaw));
        if (loreRaw != null && !loreRaw.isEmpty()) {
            List<Component> lore = new ArrayList<>(loreRaw.size());
            for (String line : loreRaw) {
                lore.add(line.isEmpty() ? Component.empty() : parse(line));
            }
            meta.lore(lore);
        }
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildCustomHead(String base64Texture, String nameRaw, List<String> loreRaw) {
        ItemStack item = createTexturedHead(base64Texture);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.displayName(parse(nameRaw));
            if (loreRaw != null && !loreRaw.isEmpty()) {
                List<Component> lore = new ArrayList<>(loreRaw.size());
                for (String line : loreRaw) {
                    lore.add(line.isEmpty() ? Component.empty() : parse(line));
                }
                meta.lore(lore);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildNavButton(Material mat, String nameRaw) {
        return buildItem(mat, false, nameRaw, Collections.emptyList());
    }

    private ItemStack buildBackButton(boolean zh, boolean toCameras) {
        String label = toCameras
                ? (zh ? "<#fde68a>◀ 返回监控中心</#fde68a>" : "<#fde68a>◀ " + sc("Back to Claims") + "</#fde68a>")
                : (zh ? "<#fde68a>◀ 返回玩家中心</#fde68a>" : "<#fde68a>◀ " + sc("Back to Hub") + "</#fde68a>");
        return buildNavButton(Material.ARROW, label);
    }

    private static Material getEventIcon(EventType type) {
        return switch (type) {
            case LIFESTEAL -> Material.NETHERITE_SWORD;
            case VILLAGER -> Material.EMERALD;
            case DOUBLE_DROP -> Material.DIAMOND_ORE;
            case RUSH -> Material.SUGAR;
            case DOUBLE_XP -> Material.EXPERIENCE_BOTTLE;
            case FEATHER_LEAP -> Material.FEATHER;
            case MOB_LOOT -> Material.BONE;
            case AUTO_SMELT -> Material.BLAZE_POWDER;
            case LUCKY_FISHING -> Material.FISHING_ROD;
            case BOUNTIFUL_HARVEST -> Material.WHEAT;
            case HERO_DEALS -> Material.EMERALD_BLOCK;
            case OCEAN_BLESSING -> Material.HEART_OF_THE_SEA;
            case TREASURE_HUNTER -> Material.CHEST;
            case ENDLESS_FEAST -> Material.COOKED_BEEF;
            case BLOOD_MOON -> Material.WITHER_SKELETON_SKULL;
            case TIMBER -> Material.DIAMOND_AXE;
            case VEIN_MINER -> Material.NETHERITE_PICKAXE;
            case MASTER_FORGE -> Material.ANVIL;
            case SPAWNER_HEIST -> Material.SPAWNER;
            case SKY_GLIDER -> Material.ELYTRA;
            case MAGNET -> Material.LODESTONE;
            case MCMMO_SURGE -> Material.NETHER_STAR;
            case FLAMEWALKER -> Material.MAGMA_CREAM;
            case SPELUNKER -> Material.LANTERN;
            case BUILDER -> Material.BRICKS;
            case ALCHEMIST -> Material.BREWING_STAND;
            case SHARPSHOOTER -> Material.BOW;
            case SOUL_MEND -> Material.SOUL_LANTERN;
        };
    }

    private static List<String> wrapText(String text, int maxChars) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> lines = new ArrayList<>();
        // Handle CJK (no spaces) vs space-separated languages cleanly
        boolean hasSpaces = text.indexOf(' ') >= 0 && text.length() > maxChars;
        if (!hasSpaces) {
            for (int i = 0; i < text.length(); i += maxChars) {
                lines.add(text.substring(i, Math.min(text.length(), i + maxChars)));
            }
            return lines;
        }
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            if (current.length() > 0 && current.length() + 1 + word.length() > maxChars) {
                lines.add(current.toString());
                current.setLength(0);
            }
            if (current.length() > 0) {
                current.append(' ');
            }
            current.append(word);
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        return lines;
    }

    private static final class HubHolder implements InventoryHolder {
        private final Page page;
        private final boolean confirmFlag;
        private final List<String> cameraIds;
        private final Map<Integer, MainAction> mainActions;

        private HubHolder(Page page, boolean confirmFlag, List<String> cameraIds) {
            this(page, confirmFlag, cameraIds, Collections.emptyMap());
        }

        private HubHolder(Page page, boolean confirmFlag, List<String> cameraIds, Map<Integer, MainAction> mainActions) {
            this.page = page;
            this.confirmFlag = confirmFlag;
            this.cameraIds = cameraIds;
            this.mainActions = mainActions != null ? mainActions : Collections.emptyMap();
        }

        private Page page() {
            return page;
        }

        private boolean confirmFlag() {
            return confirmFlag;
        }

        private List<String> cameraIds() {
            return cameraIds;
        }

        private Map<Integer, MainAction> mainActions() {
            return mainActions;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return Bukkit.createInventory(this, 45);
        }
    }
}
