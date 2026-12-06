package com.weeklyevents.gui;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoGuiBridge;
import com.weeklyevents.hooks.McMmoGuiBridge.AbilityCooldown;
import com.weeklyevents.hooks.McMmoGuiBridge.LeaderboardEntry;
import com.weeklyevents.hooks.McMmoGuiBridge.LeaderboardResult;
import com.weeklyevents.hooks.McMmoGuiBridge.MemberSnapshot;
import com.weeklyevents.hooks.McMmoGuiBridge.ParentSkillSnapshot;
import com.weeklyevents.hooks.McMmoGuiBridge.PartyDirectoryEntry;
import com.weeklyevents.hooks.McMmoGuiBridge.PartySkillTotal;
import com.weeklyevents.hooks.McMmoGuiBridge.PartySnapshot;
import com.weeklyevents.hooks.McMmoGuiBridge.PartySortMode;
import com.weeklyevents.hooks.McMmoGuiBridge.PlayerRanksSnapshot;
import com.weeklyevents.hooks.McMmoGuiBridge.PlayerSnapshot;
import com.weeklyevents.hooks.McMmoGuiBridge.RawPartyInput;
import com.weeklyevents.hooks.McMmoGuiBridge.SkillCategory;
import com.weeklyevents.hooks.McMmoGuiBridge.SkillSnapshot;
import com.weeklyevents.hooks.McMmoGuiBridge.SubSkillSnapshot;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.party.PartyStyleManager;
import com.weeklyevents.party.PartyStyleManager.PartyLevelTier;
import com.weeklyevents.party.PartyStyleManager.TagColorPreset;
import com.weeklyevents.skills.SkillMasteryManager;
import com.weeklyevents.skills.SkillMasteryManager.KillFinisher;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.text.NumberFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static com.weeklyevents.gui.GuiStyle.*;

/**
 * Bilingual (EN/ZH) Skills, Abilities, Party & Leaderboard GUIs styled with clean small-caps typography,
 * soft readable colors, lock icons, strikethrough locked states, and compact Hypixel-inspired framing.
 */
public class McMmoGuiManager implements Listener {

    // 19 skills arranged in 3 rows inside a 54-slot GUI (7 + 7 + 5)
    private static final int[] SKILL_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            29, 30, 31, 32, 33
    };

    private static final int[] MEMBER_SLOTS = {10, 11, 12, 13, 14, 15, 16};

    private static final int[] LEADERBOARD_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25
    };

    private static final int[] PARTY_DIR_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
    };

    private static final int[] PARTY_INSPECT_MEMBER_SLOTS = {
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
    };

    private static final int[] COLOR_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            29, 30, 31, 32, 33
    };

    private static final int[] PERK_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            20, 21, 22, 23,
            28, 29, 30, 31, 32, 33, 34
    };

    private static final long PARTY_CREATE_TIMEOUT_MS = 30_000L;

    private enum Page {
        SKILLS,
        SKILL_ABILITIES,
        MASTERY_FINISHERS,
        PARTY,
        PARTY_INVITE,
        PARTY_COLOR,
        PARTY_PERKS,
        PARTY_DIRECTORY,
        PARTY_INSPECT,
        LEADERBOARD
    }

    private final ShiftsPlugin plugin;
    private final Map<UUID, Long> pendingPartyCreate = new ConcurrentHashMap<>();
    private final Map<UUID, Long> pendingPartyHexColor = new ConcurrentHashMap<>();

    public McMmoGuiManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isAvailable() {
        return McMmoPartyHelper.isMcMmoEnabled();
    }

    /**
     * Triggers an async rank query if the player's cached ranks are absent or stale,
     * invoking onFreshOnMainThread on the primary server thread once updated.
     */
    public void refreshRanksAsyncIfNeeded(Player player, Runnable onFreshOnMainThread) {
        if (!isAvailable() || player == null) {
            return;
        }
        String name = player.getName();
        PlayerRanksSnapshot cached = McMmoGuiBridge.getCachedRanks(name);
        if (cached.isFresh()) {
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            McMmoGuiBridge.readPlayerRanksAsync(name);
            if (onFreshOnMainThread != null) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        onFreshOnMainThread.run();
                    }
                });
            }
        });
    }

    // ==================== PUBLIC OPENERS ====================

    public void openHub(Player player) {
        plugin.getMenuGuiManager().openMainMenu(player);
    }

    /**
     * 54-slot Skill Overview GUI: 3-row skill grid + clean dark frame + bottom Profile / Party / Leaderboard dock.
     */
    public void openSkillsMenu(Player player) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        PlayerSnapshot snap = McMmoGuiBridge.readPlayerSnapshot(player);
        PlayerRanksSnapshot ranks = McMmoGuiBridge.getCachedRanks(player.getName());
        List<SkillSnapshot> skills = snap.skills();

        Map<Integer, String> slotSkills = new HashMap<>();
        SkillsHolder holder = new SkillsHolder(Page.SKILLS, null, false, false, Collections.emptyList(), slotSkills);
        Inventory gui = Bukkit.createInventory(holder, 54,
                parse(title(zh ? "✦ 技能总览" : "✦ Skill Overview", zh)));
        fillDarkGlass(gui, 54);

        int limit = Math.min(skills.size(), SKILL_SLOTS.length);
        for (int i = 0; i < limit; i++) {
            SkillSnapshot s = skills.get(i);
            int slot = SKILL_SLOTS[i];
            slotSkills.put(slot, s.id());
            gui.setItem(slot, buildSkillTile(s, zh));
        }

        // Bottom Dock (Row 5: 46 = Profile, 48 = Mastery & Auras, 49 = Back, 50 = Leaderboard, 52 = Cooldowns)
        gui.setItem(46, buildSkillsProfileCard(player, snap, ranks, zh));
        gui.setItem(48, buildMasteryShortcutCard(player, zh));
        gui.setItem(49, buildBackButton(zh, false));
        gui.setItem(50, buildLeaderboardSummaryCard(player, ranks, zh));
        gui.setItem(52, buildCooldownsAndTipsCard(snap, zh));

        player.openInventory(gui);

        refreshRanksAsyncIfNeeded(player, () -> {
            if (player.getOpenInventory().getTopInventory().getHolder() == holder) {
                PlayerRanksSnapshot fresh = McMmoGuiBridge.getCachedRanks(player.getName());
                gui.setItem(46, buildSkillsProfileCard(player, snap, fresh, zh));
                gui.setItem(50, buildLeaderboardSummaryCard(player, fresh, zh));
            }
        });
    }

    /**
     * Compact 36-slot Skill Abilities Detail GUI opened on left-clicking any skill tile.
     */
    public void openSkillAbilitiesMenu(Player player, String skillId) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        PlayerSnapshot snap = McMmoGuiBridge.readPlayerSnapshot(player);
        SkillSnapshot skill = snap.findSkill(skillId);
        if (skill == null) {
            openSkillsMenu(player);
            return;
        }

        SkillsHolder holder = new SkillsHolder(Page.SKILL_ABILITIES, skill.id(), false, false, Collections.emptyList(), Collections.emptyMap());
        String skillName = getSkillName(skill.id(), zh);
        Inventory gui = Bukkit.createInventory(holder, 36,
                parse(title(zh ? "✦ 技能能力 · " + skillName : "✦ Abilities · " + skillName, zh)));
        fillDarkGlass(gui, 36);

        gui.setItem(4, buildSkillTile(skill, zh));

        List<SubSkillSnapshot> abilities = skill.abilities();
        int[] targetSlots = pickCenteredSlots(abilities.size());
        for (int i = 0; i < Math.min(abilities.size(), targetSlots.length); i++) {
            gui.setItem(targetSlots[i], buildAbilityCard(abilities.get(i), zh));
        }
        if (abilities.isEmpty()) {
            gui.setItem(13, buildItem(Material.PAPER, false,
                    zh ? "<#94a3b8>暂无独立能力</#94a3b8>" : "<#94a3b8>" + sc("No Sub-Abilities Listed") + "</#94a3b8>",
                    List.of(zh ? "<#64748b>点击右下角在聊天栏查看详细数值。</#64748b>"
                            : "<#64748b>Click Chat Details below to view full stats.</#64748b>")));
        }

        gui.setItem(29, buildCustomHead(HEAD_TROPHY,
                zh ? "<#fbbf24><bold>" + skillName + " 排行榜</bold></#fbbf24>"
                        : "<#fbbf24><bold>" + skillName + " Leaderboard</bold></#fbbf24>",
                List.of(
                        zh ? "<#cbd5e1>查看该技能的全服前 14 名玩家。</#cbd5e1>"
                                : "<#cbd5e1>View Top 14 server rankings for this skill.</#cbd5e1>",
                        "",
                        action("Click to browse", "点击查看榜单", zh)
                )));

        gui.setItem(31, buildBackButton(zh, true));

        gui.setItem(33, buildItem(Material.WRITABLE_BOOK, false,
                zh ? "<#7dd3fc><bold>💬 聊天栏详细数值</bold></#7dd3fc>"
                        : "<#7dd3fc><bold>Full Stats in Chat</bold></#7dd3fc>",
                List.of(
                        zh ? "<#cbd5e1>在聊天栏输出精准概率与加成公式。</#cbd5e1>"
                                : "<#cbd5e1>Print exact percentages & formulas in chat.</#cbd5e1>",
                        "",
                        action("Click to run /" + skill.commandName(), "点击执行 /" + skill.commandName(), zh)
                )));

        player.openInventory(gui);
    }

    /**
     * Direct 36-slot PvP Kill Finishers GUI (opened directly from Skills Overview dock).
     */
    public void openMasteryFinishersMenu(Player player) {
        if (!checkEnabled(player)) return;
        SkillMasteryManager mastery = plugin.getSkillMasteryManager();
        boolean zh = isZh(player);
        int power = mastery.getPowerLevel(player);
        KillFinisher rawSelected = mastery.getSelectedFinisher(player.getUniqueId());
        KillFinisher selected = (rawSelected != null && mastery.isFinisherUnlocked(player, rawSelected)) ? rawSelected : null;
        boolean fxOn = mastery.isMasteryFxEnabled(player.getUniqueId());
        boolean testAll = mastery.isTestUnlocked(player.getUniqueId());

        Map<Integer, String> slotFinishers = new HashMap<>();
        SkillsHolder holder = new SkillsHolder(Page.MASTERY_FINISHERS, null, false, false, Collections.emptyList(), slotFinishers);
        Inventory gui = Bukkit.createInventory(holder, 36,
                parse(title(zh ? "💀 PvP 击杀终结技" : "💀 PvP Kill Finishers", zh)));
        fillDarkGlass(gui, 36);

        List<String> headerLore = new ArrayList<>();
        headerLore.add(label("Your Power Level:", "你的总等级:", zh) + " <#fbbf24><bold>" + fmtNum(power) + "</bold></#fbbf24>");
        headerLore.add(label("Equipped:", "当前装备:", zh) + " "
                + (selected != null
                ? "<" + selected.colorHex() + "><bold>" + selected.displayName(zh) + "</bold></" + selected.colorHex() + ">"
                : "<#64748b>" + (zh ? "未装备" : "None") + "</#64748b>"));
        headerLore.add(zh ? "<#cbd5e1>PvP 击杀玩家时绽放炫酷处决动画（仅限 PvP，纯视觉无破坏）！</#cbd5e1>"
                : "<#cbd5e1>Cinematic animations on PvP player kills only (visual only)!</#cbd5e1>");
        headerLore.add(zh ? "<#fde047>左键装备/卸下 • 右键免费私密预览动画（仅自己可见）！</#fde047>"
                : "<#fde047>Left-Click: Equip • Right-Click: Private Live Preview!</#fde047>");
        if (testAll) {
            headerLore.add("<#fde047>⚡ " + (zh ? "测试模式已开启（全部终结技可装备）" : "TEST MODE ACTIVE (All unlocked)") + "</#fde047>");
        }
        gui.setItem(4, buildItem(Material.FIRE_CHARGE, true,
                zh ? "<#fb923c><bold>💀 PvP 击杀终结技</bold></#fb923c>" : "<#fb923c><bold>💀 PvP Kill Finishers</bold></#fb923c>",
                headerLore));

        int[] slots = {11, 12, 13, 14, 15};
        KillFinisher[] finishers = KillFinisher.values();
        for (int i = 0; i < Math.min(finishers.length, slots.length); i++) {
            KillFinisher f = finishers[i];
            int slot = slots[i];
            boolean unlocked = mastery.isFinisherUnlocked(player, f);
            boolean equipped = selected == f;
            slotFinishers.put(slot, f.id());

            List<String> lore = new ArrayList<>();
            if (equipped) {
                lore.add("<#4ade80><bold>● " + (zh ? "当前装备中" : "EQUIPPED") + "</bold></#4ade80>");
            } else if (unlocked) {
                lore.add("<#7dd3fc>✔ " + (zh ? "已解锁" : "Unlocked") + "</#7dd3fc>");
            } else {
                lore.add("<#64748b>🔒 <strikethrough>" + (zh ? "需要总等级 Lv." + fmtNum(f.requiredPower())
                        : "Requires Power Lv." + fmtNum(f.requiredPower())) + "</strikethrough></#64748b>");
            }
            lore.add(DIVIDER);
            for (String line : wrapText(f.description(zh), zh ? 20 : 34)) {
                lore.add("<#cbd5e1>" + line + "</#cbd5e1>");
            }
            lore.add("");
            lore.add(label("Unlock:", "解锁条件:", zh) + " <#fbbf24>Power Lv." + fmtNum(f.requiredPower()) + "</#fbbf24>"
                    + " <#64748b>(" + fmtNum(power) + "/" + fmtNum(f.requiredPower()) + ")</#64748b>");
            if (equipped) {
                lore.add("<#fca5a5>▸ " + (zh ? "左键：卸下此终结技" : sc("Left-Click: Unequip")) + "</#fca5a5>");
            } else if (unlocked) {
                lore.add("<#4ade80>▸ " + (zh ? "左键：立即装备" : sc("Left-Click: Equip")) + "</#4ade80>");
            }
            lore.add("<#fde047>▸ " + (zh ? "右键：私密预览动画（仅自己可见）！" : sc("Right-Click: Private Live Preview!")) + "</#fde047>");

            String name = unlocked
                    ? "<" + f.colorHex() + "><bold>" + f.displayName(zh) + "</bold></" + f.colorHex() + ">"
                    : "<#94a3b8>" + f.displayName(zh) + "</#94a3b8>";
            gui.setItem(slot, unlocked ? buildItem(f.icon(), equipped, name, lore) : buildCustomHead(HEAD_LOCK, name, lore));
        }

        // Bottom Bar: 30 FX Visibility Toggle | 31 Back to Skills | 32 Turn Off Finisher
        gui.setItem(30, buildItem(fxOn ? Material.LIME_DYE : Material.GRAY_DYE, fxOn,
                zh ? "<#4ade80><bold>✦ 终结技与升级特效: " + (fxOn ? "开启" : "关闭") + "</bold></#4ade80>"
                        : "<#4ade80><bold>✦ Finisher & Skill FX: " + (fxOn ? "ON" : "OFF") + "</bold></#4ade80>",
                List.of(
                        zh ? "<#cbd5e1>关闭后将隐藏自己与他人的终结技与升级粒子特效（提升帧率）。</#cbd5e1>"
                                : "<#cbd5e1>Turning OFF hides finisher & skill FX from everyone for you (FPS boost).</#cbd5e1>",
                        "",
                        action("Click to toggle", "点击切换开关", zh)
                )));

        gui.setItem(31, buildBackButton(zh, true));

        if (selected != null) {
            gui.setItem(32, buildItem(Material.BARRIER, false,
                    zh ? "<#fca5a5><bold>✖ 关闭终结技</bold></#fca5a5>" : "<#fca5a5><bold>✖ " + sc("Turn Off Finisher") + "</bold></#fca5a5>",
                    List.of(action("Click to unequip", "点击卸下当前终结技", zh))));
        }
        player.openInventory(gui);
    }

    private ItemStack buildMasteryShortcutCard(Player player, boolean zh) {
        SkillMasteryManager m = plugin.getSkillMasteryManager();
        KillFinisher rawFin = m != null ? m.getSelectedFinisher(player.getUniqueId()) : null;
        KillFinisher fin = (m != null && rawFin != null && m.isFinisherUnlocked(player, rawFin)) ? rawFin : null;
        int unlocked = 0;
        if (m != null) {
            for (KillFinisher f : KillFinisher.values()) {
                if (m.isFinisherUnlocked(player, f)) unlocked++;
            }
        }
        List<String> lore = new ArrayList<>();
        lore.add(zh ? "<#cbd5e1>升级解锁 5 款炫酷 PvP 击杀处决动画（纯视觉，右键免费预览）！</#cbd5e1>"
                : "<#cbd5e1>Unlock 5 cinematic PvP kill animations by leveling skills!</#cbd5e1>");
        lore.add(DIVIDER);
        lore.add(label("Unlocked:", "已解锁:", zh) + " <#4ade80>" + unlocked + "/" + KillFinisher.values().length + "</#4ade80>");
        lore.add(label("Equipped:", "当前装备:", zh) + " "
                + (fin != null ? "<" + fin.colorHex() + ">" + fin.displayName(zh) + "</" + fin.colorHex() + ">"
                : "<#64748b>" + (zh ? "未装备" : "None") + "</#64748b>"));
        lore.add("");
        lore.add(action("Click to browse & preview finishers", "点击浏览与私密预览终结技", zh));
        return buildItem(Material.FIRE_CHARGE, fin != null,
                zh ? "<gradient:#fb923c:#fde047><bold>💀 PvP 击杀终结技</bold></gradient>"
                        : "<gradient:#fb923c:#fde047><bold>💀 PvP Kill Finishers</bold></gradient>",
                lore);
    }

    public void openPartyMenu(Player player) {
        openPartyMenu(player, false);
    }

    private void openPartyMenu(Player player, boolean confirmLeave) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        PlayerSnapshot snap = McMmoGuiBridge.readPlayerSnapshot(player);
        PartySnapshot party = snap.party();

        if (party == null) {
            SkillsHolder holder = new SkillsHolder(Page.PARTY, null, false, false, Collections.emptyList(), Collections.emptyMap());
            Inventory gui = Bukkit.createInventory(holder, 36,
                    parse(title(zh ? "✦ 队伍中心" : "✦ Party", zh)));
            fillDarkGlass(gui, 36);

            gui.setItem(4, buildCustomHead(HEAD_CROWN,
                    zh ? "<#7dd3fc><bold>尚未加入队伍</bold></#7dd3fc>" : "<#7dd3fc><bold>Not In a Party</bold></#7dd3fc>",
                    zh ? List.of(
                            "<#cbd5e1>创建或加入队伍即可解锁：</#cbd5e1>",
                            "<#4ade80>✔</#4ade80> <#cbd5e1>放置监控摄像头声明基地领地</#cbd5e1>",
                            "<#4ade80>✔</#4ade80> <#cbd5e1>聊天栏 [队名] 标签与队内私聊</#cbd5e1>",
                            "<#4ade80>✔</#4ade80> <#cbd5e1>队伍升级解锁结盟、掉落与经验共享</#cbd5e1>"
                    ) : List.of(
                            "<#cbd5e1>Create or join a party to unlock:</#cbd5e1>",
                            "<#4ade80>✔</#4ade80> <#cbd5e1>Base Claims & Security Cameras</#cbd5e1>",
                            "<#4ade80>✔</#4ade80> <#cbd5e1>[Party] chat tag & private party chat</#cbd5e1>",
                            "<#4ade80>✔</#4ade80> <#cbd5e1>Alliances, Item Share & XP Share</#cbd5e1>"
                    )));

            gui.setItem(11, buildCustomHead(HEAD_PLUS,
                    zh ? "<#4ade80><bold>创建新队伍</bold></#4ade80>" : "<#4ade80><bold>Create a Party</bold></#4ade80>",
                    List.of(
                            zh ? "<#cbd5e1>单人玩家也可创建 1 人小队声明基地领地。</#cbd5e1>"
                                    : "<#cbd5e1>Solo players can make a 1-person party for claims.</#cbd5e1>",
                            "",
                            action("Click to name your party", "点击输入队伍名称", zh)
                    )));

            String pendingInv = snap.pendingPartyInvite();
            gui.setItem(13, buildCustomHead(pendingInv != null ? HEAD_ENVELOPE : HEAD_LOCK,
                    zh ? "<#fbbf24><bold>接受队伍邀请</bold></#fbbf24>" : "<#fbbf24><bold>Accept Party Invite</bold></#fbbf24>",
                    pendingInv != null
                            ? List.of(
                            label("Pending Invite:", "待处理邀请:", zh) + " <white>" + escape(pendingInv) + "</white>",
                            "",
                            action("Click to join party", "点击立即加入", zh))
                            : List.of(
                            "<#64748b>🔒 <strikethrough>" + (zh ? "暂无待处理的入队邀请" : "No pending invites") + "</strikethrough></#64748b>",
                            zh ? "<#94a3b8>让朋友在队伍面板中一键邀请你即可。</#94a3b8>"
                                    : "<#94a3b8>Ask a friend to invite you from their Party menu.</#94a3b8>")
            ));

            int partyCount = McMmoPartyHelper.getAllParties().size();
            gui.setItem(15, buildCustomHead(HEAD_TROPHY,
                    zh ? "<#fbbf24><bold>🏆 队伍榜与名录</bold></#fbbf24> <#64748b>(" + partyCount + ")</#64748b>"
                            : "<#fbbf24><bold>🏆 Party Rankings & Directory</bold></#fbbf24> <#64748b>(" + partyCount + ")</#64748b>",
                    List.of(
                            zh ? "<#cbd5e1>按战力、人均战力、等级、领地与 PvP 排行浏览全服所有队伍！</#cbd5e1>"
                                    : "<#cbd5e1>Browse all server parties ranked by Power Level, Level, Claims & PvP!</#cbd5e1>",
                            "",
                            action("Click to open party directory", "点击查看全服队伍排行", zh)
                    )));

            gui.setItem(31, buildBackButton(zh, false));
            player.openInventory(gui);
            return;
        }

        // Player IS in a party -> Clean 45-slot Party Dashboard
        boolean isLeader = party.leaderUuid() != null && party.leaderUuid().equals(player.getUniqueId());
        Map<Integer, String> slotMembers = new HashMap<>();
        SkillsHolder holder = new SkillsHolder(Page.PARTY, party.name(), confirmLeave, false, Collections.emptyList(), slotMembers);
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(zh ? "✦ 队伍 · " + escape(party.name()) : "✦ Party · " + escape(party.name()), zh)));
        fillDarkGlass(gui, 45);

        gui.setItem(4, buildPartySummaryCard(player, snap, zh));

        int memLimit = Math.min(party.members().size(), MEMBER_SLOTS.length);
        for (int i = 0; i < memLimit; i++) {
            MemberSnapshot m = party.members().get(i);
            int slot = MEMBER_SLOTS[i];
            slotMembers.put(slot, m.name());
            List<String> mLore = new ArrayList<>();
            mLore.add(m.leader()
                    ? "<#fbbf24>★ " + (zh ? "队伍队长" : sc("Party Owner")) + "</#fbbf24>"
                    : "<#94a3b8>" + (zh ? "队伍成员" : sc("Party Member")) + "</#94a3b8>");
            mLore.add(m.online()
                    ? "<#4ade80>● " + (zh ? "在线" : sc("Online")) + "</#4ade80>"
                    : "<#64748b>● " + (zh ? "离线" : sc("Offline")) + "</#64748b>");
            if (m.powerLevel() >= 0) {
                mLore.add(label("Total Level:", "技能总等级:", zh) + " <#fbbf24>" + fmtNum(m.powerLevel()) + "</#fbbf24>");
            }
            if (isLeader && !m.uuid().equals(player.getUniqueId())) {
                mLore.add(DIVIDER);
                mLore.add(action("Right-Click: Transfer Owner", "右键：转让队长", zh));
                mLore.add("<#f87171>▸ " + (zh ? "Shift+右键：踢出队伍" : sc("Shift+R-Click: Kick")) + "</#f87171>");
            }
            String titleColor = m.leader() ? "<#fbbf24><bold>★ " + escape(m.name()) + "</bold></#fbbf24>"
                    : (m.online() ? "<#86efac><bold>" + escape(m.name()) + "</bold></#86efac>"
                    : "<#94a3b8>" + escape(m.name()) + "</#94a3b8>");
            gui.setItem(slot, buildOfflineHead(m.uuid(), m.name(), titleColor, mLore));
        }

        // Row 2: Party Controls (19..25) — 3D custom player heads for clean look
        boolean chatOn = party.partyChatOn();
        gui.setItem(19, buildCustomHead(HEAD_CHAT,
                zh ? "<#c084fc><bold>队伍私聊</bold></#c084fc>" : "<#c084fc><bold>Party Chat</bold></#c084fc>",
                List.of(
                        label("Channel:", "当前频道:", zh) + " "
                                + (chatOn ? "<#4ade80>● " + (zh ? "队内私聊 (/p)" : sc("Party Only (/p)")) + "</#4ade80>"
                                : "<#cbd5e1>○ " + (zh ? "全服公屏" : sc("Global Chat")) + "</#cbd5e1>"),
                        zh ? "<#64748b>队内私聊仅本队可见，不同步到 Discord。</#64748b>"
                                : "<#64748b>Private to your party (never sent to Discord).</#64748b>",
                        "",
                        action("Click to toggle", "点击切换频道", zh)
                )));

        gui.setItem(20, buildCustomHead(HEAD_ENVELOPE,
                zh ? "<#4ade80><bold>邀请在线玩家</bold></#4ade80>" : "<#4ade80><bold>Invite Player</bold></#4ade80>",
                List.of(
                        zh ? "<#cbd5e1>从当前未入队的在线玩家中一键邀请。</#cbd5e1>"
                                : "<#cbd5e1>Pick a party-free online player in 1 click.</#cbd5e1>",
                        "",
                        action("Click to pick player", "点击打开邀请列表", zh)
                )));

        gui.setItem(21, party.locked()
                ? buildCustomHead(HEAD_LOCK,
                zh ? "<#fbbf24><bold>队伍锁定</bold></#fbbf24>" : "<#fbbf24><bold>Party Lock</bold></#fbbf24>",
                List.of(
                        label("Status:", "状态:", zh) + " <#f87171>🔒 " + (zh ? "已锁定（需邀请）" : sc("Locked (Invite Only)")) + "</#f87171>",
                        "",
                        isLeader ? action("Click to unlock", "队长点击解除锁定", zh)
                                : "<#64748b>🔒 " + (zh ? "仅队长可修改" : sc("Owner only")) + "</#64748b>"
                ))
                : buildItem(Material.TRIPWIRE_HOOK, true,
                zh ? "<#fbbf24><bold>队伍锁定</bold></#fbbf24>" : "<#fbbf24><bold>Party Lock</bold></#fbbf24>",
                List.of(
                        label("Status:", "状态:", zh) + " <#4ade80>✔ " + (zh ? "已开放" : sc("Unlocked")) + "</#4ade80>",
                        "",
                        isLeader ? action("Click to lock party", "队长点击锁定队伍", zh)
                                : "<#64748b>🔒 " + (zh ? "仅队长可修改" : sc("Owner only")) + "</#64748b>"
                )));

        boolean xpUnlocked = party.level() >= 10;
        List<String> xpLore = new ArrayList<>();
        xpLore.add(label("Mode:", "当前模式:", zh) + " <white>" + sc(party.xpShareMode()) + "</white>");
        xpLore.add(DIVIDER);
        if (zh) {
            xpLore.add("<#cbd5e1>与附近 <white>75 格</white> 内队友平分技能经验，</#cbd5e1>");
            xpLore.add("<#cbd5e1>并额外享 <white>1.1x–1.5x</white> 组队经验加成！</#cbd5e1>");
            xpLore.add("<#64748b>• NONE: 关闭（各自保留技能经验）</#64748b>");
            xpLore.add("<#64748b>• EQUAL: 平分技能经验 + 额外加成</#64748b>");
        } else {
            xpLore.add("<#cbd5e1>Splits skill XP with party members within</#cbd5e1>");
            xpLore.add("<#cbd5e1><white>75 blocks</white> + <white>1.1x–1.5x</white> bonus XP!</#cbd5e1>");
            xpLore.add("<#64748b>• NONE: Keep your own skill XP</#64748b>");
            xpLore.add("<#64748b>• EQUAL: Split skill XP + bonus XP</#64748b>");
        }
        xpLore.add("");
        xpLore.add(xpUnlocked
                ? (isLeader ? action("Click to toggle (None / Equal)", "队长点击切换", zh)
                : "<#64748b>🔒 " + (zh ? "仅队长可修改" : sc("Owner only")) + "</#64748b>")
                : "<#64748b>🔒 <strikethrough>" + (zh ? "需要队伍 Lv.10 解锁" : "Unlocks at Party Lv.10") + "</strikethrough></#64748b>");
        gui.setItem(22, xpUnlocked
                ? buildItem(Material.EXPERIENCE_BOTTLE, !"NONE".equalsIgnoreCase(party.xpShareMode()),
                zh ? "<#7dd3fc><bold>经验共享</bold></#7dd3fc>" : "<#7dd3fc><bold>Share XP</bold></#7dd3fc>", xpLore)
                : buildCustomHead(HEAD_LOCK,
                zh ? "<#7dd3fc><bold>经验共享</bold></#7dd3fc>" : "<#7dd3fc><bold>Share XP</bold></#7dd3fc>", xpLore));

        boolean itemUnlocked = party.level() >= 8;
        List<String> itemLore = new ArrayList<>();
        itemLore.add(label("Mode:", "当前模式:", zh) + " <white>" + sc(party.itemShareMode()) + "</white>");
        itemLore.add(DIVIDER);
        if (zh) {
            itemLore.add("<#cbd5e1>拾取掉落物时自动分配给附近</#cbd5e1>");
            itemLore.add("<#cbd5e1><white>75 格</white> 内的同队成员。</#cbd5e1>");
            itemLore.add("<#64748b>• NONE: 关闭（拾取物归自己）</#64748b>");
            itemLore.add("<#64748b>• EQUAL: 轮流平均分配给队友</#64748b>");
            itemLore.add("<#64748b>• RANDOM: 随机分给一名附近队友</#64748b>");
        } else {
            itemLore.add("<#cbd5e1>Auto-shares picked-up loot with party</#cbd5e1>");
            itemLore.add("<#cbd5e1>members within <white>75 blocks</white>.</#cbd5e1>");
            itemLore.add("<#64748b>• NONE: Keep everything you pick up</#64748b>");
            itemLore.add("<#64748b>• EQUAL: Takes turns splitting evenly</#64748b>");
            itemLore.add("<#64748b>• RANDOM: Sends to a random teammate</#64748b>");
        }
        itemLore.add("");
        itemLore.add(itemUnlocked
                ? (isLeader ? action("Click to cycle (None / Equal / Random)", "队长点击切换", zh)
                : "<#64748b>🔒 " + (zh ? "仅队长可修改" : sc("Owner only")) + "</#64748b>")
                : "<#64748b>🔒 <strikethrough>" + (zh ? "需要队伍 Lv.8 解锁" : "Unlocks at Party Lv.8") + "</strikethrough></#64748b>");
        gui.setItem(23, buildCustomHead(itemUnlocked ? HEAD_CHEST_GOLD : HEAD_LOCK,
                zh ? "<#fbbf24><bold>掉落共享</bold></#fbbf24>" : "<#fbbf24><bold>Share Items</bold></#fbbf24>",
                itemLore));

        boolean allyUnlocked = party.level() >= 5;
        String pendingAlly = snap.pendingAllianceInvite();
        List<String> allyLore = new ArrayList<>();
        allyLore.add(label("Current Ally:", "当前同盟:", zh) + " "
                + (party.allyName() != null ? "<#4ade80>" + escape(party.allyName()) + "</#4ade80>"
                : "<#64748b>" + (zh ? "无" : sc("None")) + "</#64748b>"));
        allyLore.add("");
        if (pendingAlly != null) {
            allyLore.add("<#fbbf24>✉ " + (zh ? "结盟邀请: " : sc("Pending Invite: ")) + "<white>" + escape(pendingAlly) + "</white></#fbbf24>");
            if (isLeader) {
                allyLore.add(action("Click to accept alliance", "队长点击接受结盟", zh));
            }
        } else if (!allyUnlocked) {
            allyLore.add("<#64748b>🔒 <strikethrough>" + (zh ? "需要队伍 Lv.5 解锁" : "Unlocks at Party Lv.5") + "</strikethrough></#64748b>");
        } else if (isLeader) {
            allyLore.add(action("Click for /party alliance invite", "点击获取结盟命令", zh));
        } else {
            allyLore.add("<#64748b>🔒 " + (zh ? "仅队长可发起结盟" : sc("Owner only")) + "</#64748b>");
        }
        gui.setItem(24, allyUnlocked || pendingAlly != null
                ? buildItem(Material.SHIELD, party.allyName() != null || pendingAlly != null,
                zh ? "<#7dd3fc><bold>队伍同盟</bold></#7dd3fc>" : "<#7dd3fc><bold>Alliances</bold></#7dd3fc>", allyLore)
                : buildCustomHead(HEAD_LOCK,
                zh ? "<#7dd3fc><bold>队伍同盟</bold></#7dd3fc>" : "<#7dd3fc><bold>Alliances</bold></#7dd3fc>", allyLore));

        PartyStyleManager style = plugin.getPartyStyleManager();
        int camCount = plugin.getSecurityCameraManager().getCamerasForParty(party.name()).size();
        int myCamCount = plugin.getSecurityCameraManager().getCamerasPlacedBy(player.getUniqueId()).size();
        int camMaxPlayer = style.getMaxCamerasPerPlayer(party.name());
        int camMax = style.getMaxCamerasPerGroup(party.name());
        gui.setItem(25, buildCustomHead(HEAD_CAMERA,
                zh ? "<#7dd3fc><bold>队伍监控领地</bold></#7dd3fc> <#64748b>(" + camCount + "/" + camMax + ")</#64748b>"
                        : "<#7dd3fc><bold>Base Claims</bold></#7dd3fc> <#64748b>(" + camCount + "/" + camMax + ")</#64748b>",
                List.of(
                        label("Your Cameras:", "你的监控:", zh) + " <#7dd3fc>" + myCamCount + "/" + camMaxPlayer + "</#7dd3fc>",
                        label("Party Claims:", "队伍领地:", zh) + " <#fde68a>" + camCount + "/" + camMax + "</#fde68a>",
                        zh ? "<#cbd5e1>查看、升级、重命名本队所有监控摄像头。</#cbd5e1>"
                                : "<#cbd5e1>Manage, upgrade & rename your party's cameras.</#cbd5e1>",
                        "",
                        action("Click to browse claims", "点击打开监控列表", zh)
                )));

        // Row 3: Party Tag Color (30) & Party Level Perks Roadmap (32)
        String previewTag = style.formatMiniMessageTag(party.name());
        gui.setItem(30, buildItem(Material.PAINTING, true,
                zh ? "<#c084fc><bold>🎨 队伍标签颜色</bold></#c084fc>" : "<#c084fc><bold>🎨 Party Tag Color</bold></#c084fc>",
                List.of(
                        label("Preview:", "当前效果:", zh) + " " + previewTag + " <white>" + escape(player.getName()) + "</white>",
                        label("Style:", "当前样式:", zh) + " " + style.describeCurrentColor(party.name(), zh),
                        zh ? "<#94a3b8>同步显示在全服聊天、Tab 列表与领地提示中。</#94a3b8>"
                                : "<#94a3b8>Shown in chat, Tab list, Territory HUD & sPhone.</#94a3b8>",
                        "",
                        isLeader
                                ? action("Click to choose tag color", "队长点击选择标签颜色", zh)
                                : action("Click to preview colors", "点击预览所有颜色与解锁等级", zh)
                )));

        PartyLevelTier nextTier = style.getNextTier(party.level());
        List<String> perksLore = new ArrayList<>();
        perksLore.add(label("Party Level:", "队伍等级:", zh) + " <#fbbf24><bold>Lv." + party.level() + "</bold></#fbbf24>");
        perksLore.add(label("Claim Limits:", "当前领地上限:", zh) + " <#86efac>" + camMaxPlayer
                + (zh ? "/人</#86efac> <#475569>•</#475569> <#fde68a>" : "/player</#86efac> <#475569>•</#475569> <#fde68a>")
                + camMax + (zh ? " 区块/队</#fde68a>" : " chunks/party</#fde68a>"));
        if (nextTier != null) {
            perksLore.add(label("Next Tier:", "下一档奖励:", zh) + " <#7dd3fc>Lv." + nextTier.level()
                    + " → " + nextTier.maxPerPlayer() + (zh ? "/人 • " : "/player • ") + nextTier.maxPerGroup() + (zh ? " 区块</#7dd3fc>" : " chunks</#7dd3fc>"));
        } else {
            perksLore.add("<#fbbf24>★ " + (zh ? "已解锁最高队伍领地福利！(300 区块)" : "Max Party Tier Reached! (300 chunks)") + "</#fbbf24>");
        }
        perksLore.add("");
        perksLore.add(action("Click to view all level perks", "点击查看全部等级福利路线图", zh));
        gui.setItem(32, buildItem(Material.NETHER_STAR, true,
                zh ? "<#fbbf24><bold>🏆 队伍等级福利</bold></#fbbf24>" : "<#fbbf24><bold>🏆 Party Level Perks</bold></#fbbf24>",
                perksLore));

        // Bottom Bar: Leave Party (38), Back (40)
        gui.setItem(38, buildItem(confirmLeave ? Material.RED_CONCRETE : Material.BARRIER, confirmLeave,
                confirmLeave
                        ? (zh ? "<#ef4444><bold>⚠ 再次点击确认退队</bold></#ef4444>" : "<#ef4444><bold>Confirm Leave Party</bold></#ef4444>")
                        : (zh ? "<#f87171><bold>离开当前队伍</bold></#f87171>" : "<#f87171><bold>Leave Party</bold></#f87171>"),
                confirmLeave
                        ? List.of(
                        zh ? "<#fca5a5>退队会损毁你个人放置的所有监控！</#fca5a5>"
                                : "<#fca5a5>Leaving destroys all cameras you placed!</#fca5a5>",
                        "",
                        "<#ef4444>▸ " + (zh ? "再次点击确认离开" : sc("Click again to leave")) + "</#ef4444>")
                        : List.of(
                        zh ? "<#cbd5e1>退出队伍 <white>" + escape(party.name()) + "</white>。</#cbd5e1>"
                                : "<#cbd5e1>Leave <white>" + escape(party.name()) + "</white>.</#cbd5e1>",
                        zh ? "<#f87171>⚠ 会损毁你放置的监控摄像头</#f87171>"
                                : "<#f87171>⚠ Breaks any cameras you placed</#f87171>",
                        "",
                        action("Click to confirm", "点击进入确认", zh))
        ));

        gui.setItem(40, buildBackButton(zh, false));

        int totalParties = McMmoPartyHelper.getAllParties().size();
        gui.setItem(42, buildCustomHead(HEAD_TROPHY,
                zh ? "<#fbbf24><bold>🏆 队伍排行与名录</bold></#fbbf24> <#64748b>(" + totalParties + ")</#64748b>"
                        : "<#fbbf24><bold>🏆 Party Directory</bold></#fbbf24> <#64748b>(" + totalParties + ")</#64748b>",
                List.of(
                        zh ? "<#cbd5e1>浏览全服所有队伍的总战力、人均战力、等级、领地与成员。</#cbd5e1>"
                                : "<#cbd5e1>Rank & inspect all server parties by Power, Level, Claims & PvP.</#cbd5e1>",
                        "",
                        action("Click to browse parties", "点击打开队伍排行榜", zh)
                )));

        player.openInventory(gui);
    }

    public void openPartyInvitePicker(Player player) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        String myParty = McMmoPartyHelper.getPartyName(player);
        if (myParty == null || myParty.isBlank()) {
            openPartyMenu(player);
            return;
        }

        List<Player> candidates = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getUniqueId().equals(player.getUniqueId()) || !player.canSee(online)) {
                continue;
            }
            String otherParty = McMmoPartyHelper.getPartyName(online);
            if (otherParty == null || otherParty.isBlank()) {
                candidates.add(online);
            }
        }
        candidates.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));

        List<String> inviteNames = new ArrayList<>();
        SkillsHolder holder = new SkillsHolder(Page.PARTY_INVITE, myParty, false, false, inviteNames, Collections.emptyMap());
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(zh ? "✦ 邀请在线玩家" : "✦ Invite Player", zh)));

        ItemStack border = createPane(Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 36; i < 45; i++) {
            gui.setItem(i, border);
        }

        if (candidates.isEmpty()) {
            fillDarkGlass(gui, 45);
            gui.setItem(13, buildItem(Material.PAPER, false,
                    zh ? "<#94a3b8>暂无可邀请的在线玩家</#94a3b8>" : "<#94a3b8>" + sc("No Party-Free Players Online") + "</#94a3b8>",
                    List.of(zh ? "<#64748b>所有其他在线玩家都已有队伍。</#64748b>"
                            : "<#64748b>All other online players are already in a party.</#64748b>")));
        } else {
            int limit = Math.min(candidates.size(), 36);
            for (int i = 0; i < limit; i++) {
                Player target = candidates.get(i);
                inviteNames.add(target.getName());
                gui.setItem(i, buildPlayerHead(target,
                        "<#86efac><bold>" + escape(target.getName()) + "</bold></#86efac>",
                        List.of(
                                zh ? "<#94a3b8>当前未加入队伍</#94a3b8>" : "<#94a3b8>Not currently in a party</#94a3b8>",
                                "",
                                action("Click to invite", "点击发送邀请", zh)
                        )));
            }
        }

        gui.setItem(40, buildItem(Material.ARROW, false,
                zh ? "<#fde68a>◀ 返回队伍面板</#fde68a>" : "<#fde68a>◀ " + sc("Back to Party") + "</#fde68a>",
                Collections.emptyList()));
        player.openInventory(gui);
    }

    public void openPartyColorPicker(Player player) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            openPartyMenu(player);
            return;
        }
        PartyStyleManager style = plugin.getPartyStyleManager();
        int partyLevel = style.getPartyLevel(partyName);
        boolean isLeader = McMmoPartyHelper.isPartyLeader(player.getUniqueId(), partyName);
        String currentSpec = style.getSavedColorSpec(partyName);

        Map<Integer, String> slotPresets = new HashMap<>();
        SkillsHolder holder = new SkillsHolder(Page.PARTY_COLOR, partyName, false, false, Collections.emptyList(), slotPresets);
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(zh ? "🎨 队伍标签颜色 · Lv." + partyLevel : "🎨 Party Tag Color · Lv." + partyLevel, zh)));
        fillDarkGlass(gui, 45);

        // Slot 4: Live Chat / Tab Preview
        gui.setItem(4, buildItem(Material.NAME_TAG, true,
                zh ? "<#7dd3fc><bold>✨ 实时标签预览</bold></#7dd3fc>" : "<#7dd3fc><bold>✨ Live Tag Preview</bold></#7dd3fc>",
                List.of(
                        label("Chat / Tab:", "聊天 / Tab:", zh) + " " + style.formatMiniMessageTag(partyName) + " <white>" + escape(player.getName()) + "</white>",
                        label("Current:", "当前样式:", zh) + " " + style.describeCurrentColor(partyName, zh),
                        label("Party Level:", "队伍等级:", zh) + " <#fbbf24>Lv." + partyLevel + "</#fbbf24>",
                        "",
                        isLeader
                                ? (zh ? "<#86efac>你是队长 — 点击任意已解锁颜色立即生效！</#86efac>"
                                : "<#86efac>You're the owner — click any unlocked color to apply!</#86efac>")
                                : (zh ? "<#94a3b8>仅队伍队长可更换队伍标签颜色。</#94a3b8>"
                                : "<#94a3b8>Only the party owner can change the tag color.</#94a3b8>")
                )));

        List<TagColorPreset> presets = style.getAllPresets();
        int limit = Math.min(presets.size(), COLOR_SLOTS.length);
        for (int i = 0; i < limit; i++) {
            TagColorPreset p = presets.get(i);
            int slot = COLOR_SLOTS[i];
            slotPresets.put(slot, p.id());
            boolean unlocked = partyLevel >= p.requiredLevel();
            boolean selected = p.id().equalsIgnoreCase(currentSpec);

            List<String> lore = new ArrayList<>();
            lore.add(label("Preview:", "效果预览:", zh) + " " + style.formatMiniMessageTagPreview(partyName, p.id()));
            if (p.gradient()) {
                lore.add("<#c084fc>✦ " + (zh ? "炫彩渐变标签" : "Gradient Style") + "</#c084fc>");
            }
            lore.add("");
            if (selected) {
                lore.add("<#4ade80><bold>● " + (zh ? "当前使用中" : "CURRENTLY ACTIVE") + "</bold></#4ade80>");
            } else if (!unlocked) {
                lore.add("<#fca5a5>🔒 " + (zh ? "需要队伍 Lv." + p.requiredLevel() + " 解锁" : "Unlocks at Party Lv." + p.requiredLevel()) + "</#fca5a5>");
                lore.add("<#64748b>" + (zh ? "当前队伍等级: Lv." + partyLevel : "Current Party Level: Lv." + partyLevel) + "</#64748b>");
            } else if (isLeader) {
                lore.add(action("Click to apply", "点击应用此颜色", zh));
            } else {
                lore.add("<#64748b>🔒 " + (zh ? "仅队长可切换" : sc("Owner only")) + "</#64748b>");
            }

            String titleStr = unlocked
                    ? p.miniMessageOpenTag() + "<bold>" + p.name(zh) + "</bold>" + p.miniMessageCloseTag()
                    + (selected ? " <#4ade80>✔</#4ade80>" : "")
                    : "<#64748b>🔒 <strikethrough>" + p.name(zh) + "</strikethrough></#64748b>";
            gui.setItem(slot, unlocked
                    ? buildItem(p.icon(), selected || p.gradient(), titleStr, lore)
                    : buildCustomHead(HEAD_LOCK, titleStr, lore));
        }

        // Bottom Bar: Custom #HEX (38), Back (40), Reset Default (42)
        int hexReq = style.getCustomHexUnlockLevel();
        boolean hexUnlocked = partyLevel >= hexReq;
        List<String> hexLore = new ArrayList<>();
        hexLore.add(zh ? "<#cbd5e1>输入任意 6 位十六进制颜色代码（如 <white>#FF66CC</white>）。</#cbd5e1>"
                : "<#cbd5e1>Enter any custom 6-digit hex color (e.g. <white>#FF66CC</white>).</#cbd5e1>");
        hexLore.add("");
        if (!hexUnlocked) {
            hexLore.add("<#fca5a5>🔒 " + (zh ? "需要队伍 Lv." + hexReq + " 解锁" : "Unlocks at Party Lv." + hexReq) + "</#fca5a5>");
        } else if (isLeader) {
            hexLore.add(action("Click to type #RRGGBB in chat", "点击在聊天栏输入 #颜色码", zh));
        } else {
            hexLore.add("<#64748b>🔒 " + (zh ? "仅队长可设置" : sc("Owner only")) + "</#64748b>");
        }
        gui.setItem(38, hexUnlocked
                ? buildItem(Material.ANVIL, PartyStyleManager.normalizeHex(currentSpec) != null,
                zh ? "<#fbbf24><bold>✎ 自定义 #HEX 颜色</bold></#fbbf24>" : "<#fbbf24><bold>✎ Custom #HEX Color</bold></#fbbf24>", hexLore)
                : buildCustomHead(HEAD_LOCK,
                zh ? "<#64748b>🔒 自定义 #HEX 颜色</#64748b>" : "<#64748b>🔒 Custom #HEX Color</#64748b>", hexLore));

        gui.setItem(40, buildItem(Material.ARROW, false,
                zh ? "<#fde68a>◀ 返回队伍面板</#fde68a>" : "<#fde68a>◀ " + sc("Back to Party") + "</#fde68a>",
                Collections.emptyList()));

        gui.setItem(42, buildItem(Material.MILK_BUCKET, false,
                zh ? "<#94a3b8><bold>↺ 恢复默认天空蓝</bold></#94a3b8>" : "<#94a3b8><bold>↺ Reset to Default</bold></#94a3b8>",
                List.of(
                        isLeader
                                ? action("Click to reset color", "队长点击恢复默认颜色", zh)
                                : "<#64748b>🔒 " + (zh ? "仅队长可重置" : sc("Owner only")) + "</#64748b>"
                )));

        player.openInventory(gui);
    }

    public void openPartyPerksMenu(Player player) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            openPartyMenu(player);
            return;
        }
        PartyStyleManager style = plugin.getPartyStyleManager();
        int partyLevel = style.getPartyLevel(partyName);
        PartyLevelTier currentTier = style.getCurrentTier(partyLevel);
        PartyLevelTier nextTier = style.getNextTier(partyLevel);
        int camCount = plugin.getSecurityCameraManager().getCamerasForParty(partyName).size();
        int myCamCount = plugin.getSecurityCameraManager().getCamerasPlacedBy(player.getUniqueId()).size();

        SkillsHolder holder = new SkillsHolder(Page.PARTY_PERKS, partyName, false, false, Collections.emptyList(), Collections.emptyMap());
        Inventory gui = Bukkit.createInventory(holder, 45,
                parse(title(zh ? "🏆 队伍等级福利 · Lv." + partyLevel : "🏆 Party Level Perks · Lv." + partyLevel, zh)));
        fillDarkGlass(gui, 45);

        // Slot 4: Current Status Summary
        List<String> summaryLore = new ArrayList<>();
        summaryLore.add(label("Party:", "队伍:", zh) + " " + style.formatMiniMessageTag(partyName)
                + " <#fbbf24><bold>Lv." + partyLevel + "</bold></#fbbf24>");
        summaryLore.add(label("Your Cameras:", "个人监控上限:", zh) + " <#7dd3fc>" + myCamCount + "/" + currentTier.maxPerPlayer() + "</#7dd3fc>");
        summaryLore.add(label("Party Chunks:", "队伍区块上限:", zh) + " <#fde68a>" + camCount + "/" + currentTier.maxPerGroup() + "</#fde68a>");
        if (nextTier != null) {
            summaryLore.add(DIVIDER);
            summaryLore.add(label("Next Upgrade:", "下一档解锁:", zh) + " <#4ade80>Lv." + nextTier.level()
                    + " → " + nextTier.maxPerPlayer() + (zh ? "/人 • " : "/player • ") + nextTier.maxPerGroup() + (zh ? " 区块/队</#4ade80>" : " chunks/party</#4ade80>"));
        } else {
            summaryLore.add(DIVIDER);
            summaryLore.add("<#fbbf24>★ " + (zh ? "恭喜！已解锁全部最高级队伍福利！" : "Max tier reached — all party perks unlocked!") + "</#fbbf24>");
        }
        summaryLore.add(zh ? "<#64748b>全队成员正常游玩获取技能经验即可共同升级队伍！</#64748b>"
                : "<#64748b>Earn skill XP together to level up your party!</#64748b>");
        gui.setItem(4, buildItem(Material.NETHER_STAR, true,
                zh ? "<#fbbf24><bold>🏆 队伍福利总览</bold></#fbbf24>" : "<#fbbf24><bold>🏆 Party Perks Overview</bold></#fbbf24>",
                summaryLore));

        List<PartyLevelTier> tiers = style.getAllTiers();
        int hexReq = style.getCustomHexUnlockLevel();
        int limit = Math.min(tiers.size(), PERK_SLOTS.length);
        for (int i = 0; i < limit; i++) {
            PartyLevelTier tier = tiers.get(i);
            boolean unlocked = partyLevel >= tier.level();
            boolean isCurrent = tier.level() == currentTier.level();
            int nextTierLevel = (i + 1 < tiers.size()) ? tiers.get(i + 1).level() : Integer.MAX_VALUE;

            List<String> lore = new ArrayList<>();
            if (isCurrent) {
                lore.add("<#fbbf24><bold>★ " + (zh ? "当前生效档位" : "CURRENT TIER") + "</bold></#fbbf24>");
            } else if (unlocked) {
                lore.add("<#4ade80>✔ " + (zh ? "已解锁" : sc("Unlocked")) + "</#4ade80>");
            } else {
                lore.add("<#fca5a5>🔒 " + (zh ? "需要队伍 Lv." + tier.level() : "Requires Party Lv." + tier.level()) + "</#fca5a5>");
            }
            lore.add(DIVIDER);
            lore.add("<#7dd3fc>📷 " + (zh ? "单人监控上限: " : "Per-Player Cameras: ") + "<white><bold>" + tier.maxPerPlayer() + "</bold></white>");
            lore.add("<#fde68a>🛡 " + (zh ? "队伍总区块上限: " : "Max Party Chunks: ") + "<white><bold>" + tier.maxPerGroup() + "</bold></white>");

            // Bonus mcMMO feature unlocks at this tier
            if (tier.level() == 1) {
                lore.add("<#86efac>+ " + (zh ? "队伍私聊 & 9 种基础标签色" : "Party Chat & 9 Base Tag Colors") + "</#86efac>");
            } else if (tier.level() == 5) {
                lore.add("<#86efac>+ " + (zh ? "队伍同盟系统 (Alliances)" : "Party Alliances Unlocked") + "</#86efac>");
            } else if (tier.level() == 8) {
                lore.add("<#86efac>+ " + (zh ? "队伍掉落共享 (Share Items)" : "Party Item Sharing") + "</#86efac>");
                lore.add("<#94a3b8>  " + (zh ? "75 格内自动平均/随机分配拾取物" : "Auto-share picked-up drops (75m)") + "</#94a3b8>");
            } else if (tier.level() == 10) {
                lore.add("<#86efac>+ " + (zh ? "队伍经验共享 (Share XP)" : "Party XP Sharing") + "</#86efac>");
                lore.add("<#94a3b8>  " + (zh ? "75 格内平分技能经验 + 最高 1.5x 加成" : "Split skill XP + up to 1.5x bonus (75m)") + "</#94a3b8>");
            }

            // Bonus tag colors unlocked in this tier band
            for (TagColorPreset p : style.getAllPresets()) {
                if (p.requiredLevel() > 1 && p.requiredLevel() >= tier.level() && p.requiredLevel() < nextTierLevel) {
                    String extraLvl = p.requiredLevel() == tier.level() ? "" : " (Lv." + p.requiredLevel() + ")";
                    lore.add("<#c084fc>+ 🎨 " + p.miniMessageOpenTag() + p.name(zh) + p.miniMessageCloseTag()
                            + "<#94a3b8>" + extraLvl + "</#94a3b8></#c084fc>");
                }
            }
            if (hexReq >= tier.level() && hexReq < nextTierLevel) {
                lore.add("<#fbbf24>+ ✎ " + (zh ? "自定义 #HEX 标签颜色" : "Custom #HEX Tag Color") + "</#fbbf24>");
            }

            Material icon = isCurrent ? Material.EMERALD_BLOCK
                    : (unlocked ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE);
            String titleStr = isCurrent
                    ? "<#fbbf24><bold>★ Party Lv." + tier.level() + "</bold></#fbbf24>"
                    : (unlocked ? "<#4ade80><bold>Party Lv." + tier.level() + "</bold></#4ade80>"
                    : "<#94a3b8>🔒 Party Lv." + tier.level() + "</#94a3b8>");
            gui.setItem(PERK_SLOTS[i], buildItem(icon, isCurrent, titleStr, lore));
        }

        gui.setItem(38, buildItem(Material.PAINTING, false,
                zh ? "<#c084fc><bold>🎨 打开颜色选择器</bold></#c084fc>" : "<#c084fc><bold>🎨 Tag Color Picker</bold></#c084fc>",
                List.of(action("Click to customize party color", "点击切换队伍标签颜色", zh))));

        gui.setItem(40, buildItem(Material.ARROW, false,
                zh ? "<#fde68a>◀ 返回队伍面板</#fde68a>" : "<#fde68a>◀ " + sc("Back to Party") + "</#fde68a>",
                Collections.emptyList()));

        gui.setItem(42, buildCustomHead(HEAD_CAMERA,
                zh ? "<#7dd3fc><bold>📷 队伍监控领地</bold></#7dd3fc>" : "<#7dd3fc><bold>📷 Base Claims</bold></#7dd3fc>",
                List.of(action("Click to manage claims", "点击查看队伍领地", zh))));

        player.openInventory(gui);
    }

    public void openLeaderboard(Player player, String skillId) {
        openLeaderboard(player, skillId, false);
    }

    public void openLeaderboard(Player player, String skillId, boolean returnToHub) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        String label = (skillId == null || skillId.isBlank())
                ? (zh ? "全服总等级" : "Overall Level")
                : getSkillName(skillId, zh);

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            LeaderboardResult result = McMmoGuiBridge.readLeaderboardAsync(skillId, player.getName(), LEADERBOARD_SLOTS.length);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                renderLeaderboardGui(player, skillId, label, result, zh, returnToHub);
            });
        });
    }

    private void renderLeaderboardGui(Player player, String skillId, String label,
                                      LeaderboardResult result, boolean zh, boolean returnToHub) {
        Map<Integer, String> slotPlayers = new HashMap<>();
        SkillsHolder holder = new SkillsHolder(Page.LEADERBOARD, skillId, false, returnToHub, Collections.emptyList(), slotPlayers);
        Inventory gui = Bukkit.createInventory(holder, 36,
                parse(title(zh ? "✦ 排行榜 · " + label : "✦ Leaderboard · " + label, zh)));
        fillDarkGlass(gui, 36);

        List<String> topLore = new ArrayList<>();
        if (result.selfRank() != null && result.selfRank() > 0) {
            topLore.add(label("Your Ranking:", "你的当前排名:", zh) + " <#fbbf24><bold>#" + result.selfRank() + "</bold></#fbbf24>");
        } else {
            topLore.add(label("Your Ranking:", "你的排名:", zh) + " <#64748b>" + (zh ? "暂未上榜" : sc("Unranked")) + "</#64748b>");
        }
        topLore.add(zh ? "<#64748b>点击任意上榜玩家查看详细档案与数据！</#64748b>"
                : "<#64748b>Click any player below to inspect their stats!</#64748b>");
        gui.setItem(4, buildCustomHead(HEAD_TROPHY,
                "<#fbbf24><bold>★ " + label + "</bold></#fbbf24>",
                topLore));

        List<LeaderboardEntry> entries = result.entries();
        if (entries.isEmpty()) {
            gui.setItem(13, buildItem(Material.PAPER, false,
                    zh ? "<#94a3b8>暂无排行数据</#94a3b8>" : "<#94a3b8>" + sc("No Rankings Yet") + "</#94a3b8>",
                    List.of(zh ? "<#64748b>玩家升级技能后将自动上榜！</#64748b>"
                            : "<#64748b>Rankings appear once players level up skills!</#64748b>")));
        } else {
            int limit = Math.min(entries.size(), LEADERBOARD_SLOTS.length);
            for (int i = 0; i < limit; i++) {
                LeaderboardEntry e = entries.get(i);
                String rankColor = switch (e.rank()) {
                    case 1 -> "<#fbbf24><bold>#1</bold></#fbbf24>";
                    case 2 -> "<#e2e8f0><bold>#2</bold></#e2e8f0>";
                    case 3 -> "<#fb923c><bold>#3</bold></#fb923c>";
                    default -> "<#7dd3fc>#" + e.rank() + "</#7dd3fc>";
                };
                boolean isSelf = e.playerName().equalsIgnoreCase(player.getName());
                List<String> eLore = new ArrayList<>();
                eLore.add(label("Level:", "等级:", zh) + " <#4ade80><bold>" + fmtNum(e.value()) + "</bold></#4ade80>");
                if (isSelf) {
                    eLore.add("<#fbbf24>★ " + (zh ? "这是你！" : sc("That's you!")) + "</#fbbf24>");
                }
                eLore.add("");
                eLore.add("<#7dd3fc>▸ " + (zh ? "左键 / 中键：查看玩家数据" : sc("Left / Middle-Click: View Stats")) + "</#7dd3fc>");
                Material medalMat = switch (e.rank()) {
                    case 1 -> Material.GOLD_BLOCK;
                    case 2 -> Material.IRON_BLOCK;
                    case 3 -> Material.COPPER_BLOCK;
                    default -> Material.PLAYER_HEAD;
                };
                ItemStack icon;
                if (medalMat == Material.PLAYER_HEAD) {
                    OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(e.playerName());
                    icon = op != null
                            ? buildOfflineHead(op.getUniqueId(), e.playerName(),
                            rankColor + " <white>" + escape(e.playerName()) + "</white>", eLore)
                            : buildItem(Material.PLAYER_HEAD, isSelf,
                            rankColor + " <white>" + escape(e.playerName()) + "</white>", eLore);
                } else {
                    icon = buildItem(medalMat, e.rank() == 1 || isSelf,
                            rankColor + " <white>" + escape(e.playerName()) + "</white>", eLore);
                }
                int slot = LEADERBOARD_SLOTS[i];
                gui.setItem(slot, icon);
                slotPlayers.put(slot, e.playerName());
            }
        }

        gui.setItem(29, buildCustomHead(HEAD_CROWN,
                zh ? "<#fbbf24><bold>👑 队伍排行榜</bold></#fbbf24>" : "<#fbbf24><bold>👑 Party Leaderboard</bold></#fbbf24>",
                List.of(
                        zh ? "<#cbd5e1>切换到全服队伍排行与名录（按战力、等级、领地排序）。</#cbd5e1>"
                                : "<#cbd5e1>View all server parties ranked by Power, Level & Claims.</#cbd5e1>",
                        "",
                        action("Click to browse parties", "点击切换队伍榜", zh)
                )));
        gui.setItem(31, buildBackButton(zh, !returnToHub));
        if (skillId == null || skillId.isBlank()) {
            gui.setItem(33, buildItem(Material.DIAMOND_SWORD, false,
                    zh ? "<#7dd3fc><bold>按技能浏览榜单</bold></#7dd3fc>" : "<#7dd3fc><bold>Browse By Skill</bold></#7dd3fc>",
                    List.of(
                            zh ? "<#cbd5e1>打开技能总览，右键任意技能查看单项榜。</#cbd5e1>"
                                    : "<#cbd5e1>Open Skill Overview & Right-Click any skill.</#cbd5e1>",
                            "",
                            action("Click to open skills", "点击打开技能总览", zh)
                    )));
        }
        player.openInventory(gui);
    }

    // ==================== PARTY LEADERBOARD, DIRECTORY & INSPECTOR ====================

    public void openPartyDirectory(Player player) {
        openPartyDirectory(player, PartySortMode.TOTAL_POWER, 0, false, () -> openPartyMenu(player));
    }

    public void openPartyDirectory(Player player, PartySortMode sortMode, int page, boolean forceRefresh, Runnable backAction) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        PartySortMode safeMode = sortMode != null ? sortMode : PartySortMode.TOTAL_POWER;
        List<RawPartyInput> raw = McMmoGuiBridge.capturePartyDirectoryRaw(plugin);
        String myParty = McMmoPartyHelper.getPartyName(player);

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<PartyDirectoryEntry> resolved = McMmoGuiBridge.resolvePartyDirectoryAsync(raw, forceRefresh);
            List<PartyDirectoryEntry> sorted = McMmoGuiBridge.sortPartyEntries(resolved, safeMode);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                renderPartyDirectoryGui(player, sorted, safeMode, page, myParty, zh, backAction);
            });
        });
    }

    private void renderPartyDirectoryGui(Player player, List<PartyDirectoryEntry> sorted, PartySortMode sortMode,
                                         int page, String myParty, boolean zh, Runnable backAction) {
        PartyStyleManager style = plugin.getPartyStyleManager();
        int perPage = PARTY_DIR_SLOTS.length;
        int maxPage = Math.max(0, (sorted.size() - 1) / perPage);
        int safePage = Math.max(0, Math.min(page, maxPage));

        Map<Integer, String> slotParties = new HashMap<>();
        SkillsHolder holder = new SkillsHolder(
                Page.PARTY_DIRECTORY, null, safePage < maxPage, false,
                Collections.emptyList(), slotParties, safePage, sortMode, backAction, Collections.emptyMap()
        );
        String pageSuffix = maxPage > 0 ? " (" + (safePage + 1) + "/" + (maxPage + 1) + ")" : "";
        Inventory gui = Bukkit.createInventory(holder, 54,
                parse(title(zh ? "🏆 队伍排行与名录 · " + sortMode.displayName(true) + pageSuffix
                        : "🏆 Party Directory · " + sortMode.displayName(false) + pageSuffix, zh)));
        fillDarkGlass(gui, 54);

        // Compute summary totals across all server parties
        int totalMembers = 0;
        int totalOnline = 0;
        int totalServerPower = 0;
        for (PartyDirectoryEntry entry : sorted) {
            totalMembers += entry.memberCount();
            totalOnline += entry.onlineCount();
            totalServerPower += entry.totalPowerLevel();
        }
        Integer myRank = McMmoGuiBridge.findPartyRank(sorted, myParty);

        // Slot 4: Directory & Rankings Overview Header
        List<String> headLore = new ArrayList<>();
        headLore.add(label("Sorted By:", "当前排序:", zh) + " <#fbbf24><bold>" + sortMode.displayName(zh) + "</bold></#fbbf24>");
        headLore.add(label("Server Parties:", "全服队伍:", zh) + " <white>" + sorted.size() + "</white>"
                + " <#475569>•</#475569> " + label("Members:", "入队人数:", zh) + " <white>" + totalMembers + "</white>"
                + " <#4ade80>(" + totalOnline + (zh ? " 在线)" : " online)") + "</#4ade80>");
        headLore.add(label("Combined Power:", "全服队伍总战力:", zh) + " <#fbbf24>" + fmtNum(totalServerPower) + "</#fbbf24>");
        headLore.add(DIVIDER);
        if (myParty != null && !myParty.isBlank()) {
            String rankTag = myRank != null ? "<#fbbf24><bold>#" + myRank + "</bold></#fbbf24> <#64748b>/" + sorted.size() + "</#64748b>" : "<#64748b>#—</#64748b>";
            headLore.add(label("Your Party:", "你的队伍:", zh) + " " + style.formatMiniMessagePartyName(myParty) + " " + rankTag);
        } else {
            headLore.add(label("Your Party:", "你的队伍:", zh) + " <#64748b>" + (zh ? "未加入队伍" : sc("Not in a party")) + "</#64748b>");
        }
        headLore.add("");
        headLore.add(zh ? "<#7dd3fc>点击任意队伍查看完整战力档案与成员名单！</#7dd3fc>"
                : "<#7dd3fc>Click any party below to inspect stats & members!</#7dd3fc>");
        gui.setItem(4, buildCustomHead(HEAD_TROPHY,
                zh ? "<#fbbf24><bold>🏆 全服队伍排行与名录</bold></#fbbf24>" : "<#fbbf24><bold>🏆 Party Leaderboard & Directory</bold></#fbbf24>",
                headLore));

        if (sorted.isEmpty()) {
            gui.setItem(22, buildItem(Material.PAPER, false,
                    zh ? "<#94a3b8>全服暂无队伍</#94a3b8>" : "<#94a3b8>" + sc("No Parties Yet") + "</#94a3b8>",
                    List.of(zh ? "<#64748b>点击下方“我的队伍”创建本服第一支队伍吧！</#64748b>"
                            : "<#64748b>Click My Party below to found the first party!</#64748b>")));
        } else {
            int start = safePage * perPage;
            int end = Math.min(sorted.size(), start + perPage);
            for (int i = start; i < end; i++) {
                PartyDirectoryEntry p = sorted.get(i);
                int rank = i + 1;
                boolean isMine = myParty != null && myParty.equalsIgnoreCase(p.name());
                int slot = PARTY_DIR_SLOTS[i - start];
                slotParties.put(slot, p.name());
                gui.setItem(slot, buildPartyDirectoryCard(p, rank, sortMode, isMine, zh));
            }
        }

        // Bottom Dock (Row 5: 45=Prev, 47=Player Top, 48=Sort By, 49=Back, 50=My Party, 51=Refresh, 53=Next)
        if (safePage > 0) {
            gui.setItem(45, buildItem(Material.ARROW, false,
                    zh ? "<#7dd3fc>◀ 上一页</#7dd3fc>" : "<#7dd3fc>◀ " + sc("Prev Page") + "</#7dd3fc>",
                    Collections.emptyList()));
        }

        gui.setItem(47, buildItem(Material.DIAMOND_SWORD, false,
                zh ? "<#7dd3fc><bold>⚔ 个人技能排行榜</bold></#7dd3fc>" : "<#7dd3fc><bold>⚔ Player Leaderboard</bold></#7dd3fc>",
                List.of(
                        zh ? "<#cbd5e1>切换到个人全服总等级与单项技能排行榜。</#cbd5e1>"
                                : "<#cbd5e1>Switch to individual player Power & Skill rankings.</#cbd5e1>",
                        "",
                        action("Click to switch", "点击切换个人榜", zh)
                )));

        List<String> sortLore = new ArrayList<>();
        for (PartySortMode m : PartySortMode.values()) {
            if (m == sortMode) {
                sortLore.add("<#4ade80>● <bold>" + m.displayName(zh) + "</bold></#4ade80>");
            } else {
                sortLore.add("<#64748b>○ " + m.displayName(zh) + "</#64748b>");
            }
        }
        sortLore.add("");
        sortLore.add(action("Left-Click: Next sort", "左键：切换下一种排序", zh));
        sortLore.add(subAction("Right-Click: Previous sort", "右键：切换上一种排序", zh));
        gui.setItem(48, buildItem(Material.HOPPER, true,
                zh ? "<#fbbf24><bold>🔀 排序方式</bold></#fbbf24> <#64748b>[" + sortMode.displayName(true) + "]</#64748b>"
                        : "<#fbbf24><bold>🔀 Sort By</bold></#fbbf24> <#64748b>[" + sc(sortMode.displayName(false)) + "]</#64748b>",
                sortLore));

        gui.setItem(49, buildItem(Material.ARROW, false,
                zh ? "<#fde68a>◀ 返回</#fde68a>" : "<#fde68a>◀ " + sc("Back") + "</#fde68a>",
                Collections.emptyList()));

        gui.setItem(50, buildCustomHead(HEAD_CROWN,
                zh ? "<#7dd3fc><bold>👑 我的队伍</bold></#7dd3fc>" : "<#7dd3fc><bold>👑 My Party</bold></#7dd3fc>",
                List.of(
                        myParty != null && !myParty.isBlank()
                                ? label("Current:", "当前队伍:", zh) + " " + style.formatMiniMessagePartyName(myParty)
                                : "<#64748b>" + (zh ? "尚未加入队伍 — 点击创建或接受邀请" : "Not in a party — create or join one") + "</#64748b>",
                        "",
                        action("Click to open party panel", "点击打开我的队伍", zh)
                )));

        gui.setItem(51, buildItem(Material.CLOCK, false,
                zh ? "<#86efac><bold>🔄 刷新数据</bold></#86efac>" : "<#86efac><bold>🔄 Refresh</bold></#86efac>",
                List.of(
                        zh ? "<#cbd5e1>立即重新同步所有离线与在线成员的战力数据。</#cbd5e1>"
                                : "<#cbd5e1>Reload fresh Power Level & stats for all parties.</#cbd5e1>",
                        "",
                        action("Click to refresh", "点击立即刷新", zh)
                )));

        if (safePage < maxPage) {
            gui.setItem(53, buildItem(Material.ARROW, false,
                    zh ? "<#7dd3fc>下一页 ▶</#7dd3fc>" : "<#7dd3fc>" + sc("Next Page") + " ▶</#7dd3fc>",
                    Collections.emptyList()));
        }

        player.openInventory(gui);
    }

    private ItemStack buildPartyDirectoryCard(PartyDirectoryEntry p, int rank, PartySortMode sortMode, boolean isMine, boolean zh) {
        PartyStyleManager style = plugin.getPartyStyleManager();
        String rankColor = switch (rank) {
            case 1 -> "<#fbbf24><bold>#1</bold></#fbbf24>";
            case 2 -> "<#e2e8f0><bold>#2</bold></#e2e8f0>";
            case 3 -> "<#fb923c><bold>#3</bold></#fb923c>";
            default -> "<#7dd3fc>#" + rank + "</#7dd3fc>";
        };
        String mineStar = isMine ? " <#fbbf24>★</#fbbf24>" : "";
        String title = rankColor + " <bold>" + style.formatMiniMessagePartyName(p.name()) + "</bold>"
                + " <#64748b>[" + sc("Lv.") + p.partyLevel() + "]</#64748b>" + mineStar;

        List<String> lore = new ArrayList<>();
        lore.add(label("Owner:", "队长:", zh) + " <white>" + escape(p.leaderName()) + "</white>"
                + " <#475569>•</#475569> "
                + (p.onlineCount() > 0
                ? "<#4ade80>● " + p.onlineCount() + "/" + p.memberCount() + (zh ? " 在线" : " Online") + "</#4ade80>"
                : "<#64748b>○ 0/" + p.memberCount() + (zh ? " 在线" : " Online") + "</#64748b>")
                + " <#475569>•</#475569> "
                + (p.locked() ? "<#f87171>🔒" : "<#4ade80>✔") + (p.locked() ? "</#f87171>" : "</#4ade80>"));
        if (p.allyName() != null && !p.allyName().isBlank()) {
            lore.add(label("Ally:", "同盟:", zh) + " " + style.formatMiniMessagePartyName(p.allyName()));
        }
        lore.add(DIVIDER);

        // Core metrics (highlight the active sort metric!)
        String totalPwrStyle = sortMode == PartySortMode.TOTAL_POWER ? "<#fbbf24><bold>" : "<#fbbf24>";
        String totalPwrClose = sortMode == PartySortMode.TOTAL_POWER ? "</bold></#fbbf24>" : "</#fbbf24>";
        String avgPwrStyle = sortMode == PartySortMode.AVG_POWER ? "<#4ade80><bold>" : "<#86efac>";
        String avgPwrClose = sortMode == PartySortMode.AVG_POWER ? "</bold></#4ade80>" : "</#86efac>";
        lore.add("<#64748b>▪</#64748b> " + label("Total Power:", "队伍总战力:", zh) + " "
                + totalPwrStyle + fmtNum(p.totalPowerLevel()) + totalPwrClose
                + " <#475569>•</#475569> " + label("Avg:", "人均:", zh) + " "
                + avgPwrStyle + fmtNum(p.averagePowerLevel()) + avgPwrClose);

        String lvlStyle = sortMode == PartySortMode.PARTY_LEVEL ? "<#fde047><bold>" : "<white>";
        String lvlClose = sortMode == PartySortMode.PARTY_LEVEL ? "</bold></#fde047>" : "</white>";
        String claimStyle = sortMode == PartySortMode.CLAIMS ? "<#7dd3fc><bold>" : "<#7dd3fc>";
        String claimClose = sortMode == PartySortMode.CLAIMS ? "</bold></#7dd3fc>" : "</#7dd3fc>";
        lore.add("<#64748b>▪</#64748b> " + label("Party Level:", "队伍等级:", zh) + " "
                + lvlStyle + sc("Lv.") + p.partyLevel() + lvlClose + " <#64748b>(" + escape(p.partyXpPercent()) + ")</#64748b>"
                + " <#475569>•</#475569> " + label("Claims:", "领地:", zh) + " "
                + claimStyle + p.claimCount() + "/" + p.maxClaims() + claimClose);

        if (p.highestMemberPower() > 0 && p.mvpName() != null) {
            lore.add("<#64748b>▪</#64748b> " + label("MVP:", "最高战力:", zh) + " <#fde68a>★ " + escape(p.mvpName())
                    + "</#fde68a> <#64748b>(" + sc("Lv.") + fmtNum(p.highestMemberPower()) + ")</#64748b>");
        }
        if (!p.topSkills().isEmpty()) {
            PartySkillTotal top = p.topSkills().get(0);
            lore.add("<#64748b>▪</#64748b> " + label("Top Skill:", "招牌技能:", zh) + " <#c084fc>"
                    + getSkillName(top.skillId(), zh) + "</#c084fc> <white>" + sc("Lv.") + fmtNum(top.totalLevel()) + "</white>");
        }
        String killsStyle = sortMode == PartySortMode.PVP_KILLS ? "<#f87171><bold>" : "<#fca5a5>";
        String killsClose = sortMode == PartySortMode.PVP_KILLS ? "</bold></#f87171>" : "</#fca5a5>";
        lore.add("<#64748b>▪</#64748b> " + label("Playtime:", "总时长:", zh) + " <white>" + formatPlaytimeTicks(p.totalPlayTicks(), zh) + "</white>"
                + " <#475569>•</#475569> " + label("PvP:", "击杀:", zh) + " "
                + killsStyle + fmtNum(p.totalPlayerKills()) + "K/" + fmtNum(p.totalDeaths()) + "D" + killsClose);

        // Compact member roster preview (top 5 by leader/power)
        if (!p.members().isEmpty()) {
            lore.add(DIVIDER);
            int shown = Math.min(p.members().size(), 5);
            for (int i = 0; i < shown; i++) {
                MemberSnapshot m = p.members().get(i);
                String dot = m.online() ? "<#4ade80>● " : "<#64748b>○ ";
                String star = m.leader() ? "<#fbbf24>★ </#fbbf24>" : "";
                lore.add(dot + star + "<white>" + escape(m.name()) + "</white> <#64748b>(" + sc("Lv.") + fmtNum(Math.max(0, m.powerLevel())) + ")</#64748b>");
            }
            if (p.members().size() > shown) {
                lore.add("<#64748b>  +" + (p.members().size() - shown) + (zh ? " 名成员..." : " more...") + "</#64748b>");
            }
        }

        if (isMine) {
            lore.add("");
            lore.add("<#fbbf24>★ " + (zh ? "这是你的队伍！" : sc("Your Party!")) + "</#fbbf24>");
        }
        lore.add("");
        lore.add(action("Click to inspect party & members", "点击查看队伍详情与成员档案", zh));

        return switch (rank) {
            case 1 -> buildItem(Material.GOLD_BLOCK, true, title, lore);
            case 2 -> buildItem(Material.IRON_BLOCK, isMine, title, lore);
            case 3 -> buildItem(Material.COPPER_BLOCK, isMine, title, lore);
            default -> buildOfflineHead(p.leaderUuid(), p.leaderName(), title, lore);
        };
    }

    public void openPartyInspect(Player player, String partyName, Runnable backAction) {
        if (!checkEnabled(player)) {
            return;
        }
        boolean zh = isZh(player);
        if (partyName == null || partyName.isBlank()) {
            openPartyDirectory(player);
            return;
        }
        List<RawPartyInput> raw = McMmoGuiBridge.capturePartyDirectoryRaw(plugin);
        String myParty = McMmoPartyHelper.getPartyName(player);

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<PartyDirectoryEntry> resolved = McMmoGuiBridge.resolvePartyDirectoryAsync(raw, false);
            List<PartyDirectoryEntry> byPower = McMmoGuiBridge.sortPartyEntries(resolved, PartySortMode.TOTAL_POWER);
            List<PartyDirectoryEntry> byLevel = McMmoGuiBridge.sortPartyEntries(resolved, PartySortMode.PARTY_LEVEL);
            List<PartyDirectoryEntry> byClaims = McMmoGuiBridge.sortPartyEntries(resolved, PartySortMode.CLAIMS);

            PartyDirectoryEntry found = null;
            for (PartyDirectoryEntry e : byPower) {
                if (e.name().equalsIgnoreCase(partyName.trim())) {
                    found = e;
                    break;
                }
            }
            final PartyDirectoryEntry target = found;
            final Integer powerRank = target != null ? McMmoGuiBridge.findPartyRank(byPower, target.name()) : null;
            final Integer levelRank = target != null ? McMmoGuiBridge.findPartyRank(byLevel, target.name()) : null;
            final Integer claimRank = target != null ? McMmoGuiBridge.findPartyRank(byClaims, target.name()) : null;
            final int totalParties = byPower.size();

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                if (target == null) {
                    denySound(player);
                    player.sendMessage(parse(zh
                            ? "<#fca5a5>✦ 未找到名为 <white>" + escape(partyName) + "</white> 的队伍。</#fca5a5>"
                            : "<#fca5a5>✦ Party not found: <white>" + escape(partyName) + "</white></#fca5a5>"));
                    return;
                }
                renderPartyInspectGui(player, target, powerRank, levelRank, claimRank, totalParties, myParty, zh, backAction);
            });
        });
    }

    private void renderPartyInspectGui(Player player, PartyDirectoryEntry p, Integer powerRank, Integer levelRank,
                                       Integer claimRank, int totalParties, String myParty, boolean zh, Runnable backAction) {
        PartyStyleManager style = plugin.getPartyStyleManager();
        boolean isMine = myParty != null && myParty.equalsIgnoreCase(p.name());
        boolean tall = p.members().size() > 7;
        int size = tall ? 54 : 45;

        Map<Integer, String> slotNames = new HashMap<>();
        Map<Integer, UUID> slotUuids = new HashMap<>();
        SkillsHolder holder = new SkillsHolder(
                Page.PARTY_INSPECT, p.name(), false, false,
                Collections.emptyList(), slotNames, 0, PartySortMode.TOTAL_POWER, backAction, slotUuids
        );
        Inventory gui = Bukkit.createInventory(holder, size,
                parse(title(zh ? "👑 队伍档案 · " + escape(p.name()) : "👑 Party · " + escape(p.name()), zh)));
        fillDarkGlass(gui, size);

        // Slot 4: Party Identity Banner
        List<String> bannerLore = new ArrayList<>();
        String pRankStr = powerRank != null ? "<#fbbf24><bold>#" + powerRank + "</bold></#fbbf24> <#64748b>/" + totalParties + "</#64748b>" : "<#64748b>#—</#64748b>";
        bannerLore.add(label("Power Rank:", "战力排名:", zh) + " " + pRankStr
                + " <#475569>•</#475569> " + label("Level:", "等级:", zh) + " <#fbbf24><bold>Lv." + p.partyLevel() + "</bold></#fbbf24>");
        bannerLore.add(label("Owner:", "队长:", zh) + " <white>" + escape(p.leaderName()) + "</white>"
                + " <#475569>•</#475569> " + label("Tag Style:", "标签样式:", zh) + " " + style.describeCurrentColor(p.name(), zh));
        bannerLore.add(label("Ally:", "同盟:", zh) + " "
                + (p.allyName() != null && !p.allyName().isBlank()
                ? style.formatMiniMessagePartyName(p.allyName())
                : "<#64748b>" + (zh ? "无" : sc("None")) + "</#64748b>")
                + " <#475569>•</#475569> "
                + (p.locked()
                ? "<#f87171>🔒 " + (zh ? "仅邀请" : sc("Locked")) + "</#f87171>"
                : "<#4ade80>✔ " + (zh ? "开放" : sc("Open")) + "</#4ade80>"));
        bannerLore.add(DIVIDER);
        bannerLore.add(label("Party XP:", "队伍经验:", zh) + " <#64748b>(</#64748b><white>"
                + String.format(Locale.ROOT, "%.0f", p.partyXp()) + "</white><#64748b>/</#64748b><#4ade80>"
                + fmtNum(p.partyXpToNext()) + "</#4ade80><#64748b>)</#64748b> <#fbbf24>" + escape(p.partyXpPercent()) + "</#fbbf24>");
        bannerLore.add(buildProgressBar(p.xpProgressRatio(), 20));
        gui.setItem(4, buildCustomHead(HEAD_CROWN,
                style.formatMiniMessageTag(p.name()) + (isMine ? " <#fbbf24>★ " + (zh ? "你的队伍" : sc("Your Party")) + "</#fbbf24>" : ""),
                bannerLore));

        // Slot 10: Power & Top Party Skills
        List<String> powerLore = new ArrayList<>();
        powerLore.add(label("Total Power:", "队伍总战力:", zh) + " <#fbbf24><bold>" + fmtNum(p.totalPowerLevel()) + "</bold></#fbbf24>"
                + (powerRank != null ? " <#64748b>(#" + powerRank + ")</#64748b>" : ""));
        powerLore.add(label("Avg / Member:", "人均战力:", zh) + " <#4ade80><bold>" + fmtNum(p.averagePowerLevel()) + "</bold></#4ade80>");
        if (p.mvpName() != null) {
            powerLore.add(label("Party MVP:", "队内战力第一:", zh) + " <#fde68a>★ " + escape(p.mvpName())
                    + "</#fde68a> <#64748b>(Lv." + fmtNum(p.highestMemberPower()) + ")</#64748b>");
        }
        if (!p.topSkills().isEmpty()) {
            powerLore.add(DIVIDER);
            powerLore.add(section("Top Combined Skills", "队伍招牌技能", zh));
            String[] medals = {"<#fbbf24>#1", "<#e2e8f0>#2", "<#fb923c>#3"};
            for (int i = 0; i < Math.min(p.topSkills().size(), 3); i++) {
                PartySkillTotal st = p.topSkills().get(i);
                powerLore.add(medals[i] + " <white>" + getSkillName(st.skillId(), zh) + "</white> <#4ade80>"
                        + sc("Lv.") + fmtNum(st.totalLevel()) + "</#4ade80>");
            }
        }
        gui.setItem(10, buildItem(Material.NETHER_STAR, true,
                zh ? "<#fbbf24><bold>⚡ 战力与招牌技能</bold></#fbbf24>" : "<#fbbf24><bold>⚡ Power & Top Skills</bold></#fbbf24>",
                powerLore));

        // Slot 12: Combat & PvP
        gui.setItem(12, buildItem(Material.NETHERITE_SWORD, p.totalPlayerKills() > 0,
                zh ? "<#f87171><bold>⚔ 队伍战斗与 PvP</bold></#f87171>" : "<#f87171><bold>⚔ Combat & PvP</bold></#f87171>",
                List.of(
                        label("Player Kills:", "击杀玩家:", zh) + " <#4ade80><bold>" + fmtNum(p.totalPlayerKills()) + "</bold></#4ade80>",
                        label("Total Deaths:", "总死亡数:", zh) + " <#fca5a5>" + fmtNum(p.totalDeaths()) + "</#fca5a5> <#475569>•</#475569> <#fde68a>K/D " + p.formatKd() + "</#fde68a>",
                        label("Mob Kills:", "击杀怪物:", zh) + " <white>" + fmtNum(p.totalMobKills()) + "</white>"
                )));

        // Slot 14: Activity & Base Claims
        int perPlayerCams = style.getMaxCamerasPerPlayer(p.name());
        gui.setItem(14, buildItem(Material.CLOCK, false,
                zh ? "<#7dd3fc><bold>⏱ 活跃与基地领地</bold></#7dd3fc>" : "<#7dd3fc><bold>⏱ Activity & Claims</bold></#7dd3fc>",
                List.of(
                        label("Total Playtime:", "累计游玩:", zh) + " <#fbbf24><bold>" + formatPlaytimeTicks(p.totalPlayTicks(), zh) + "</bold></#fbbf24>",
                        label("Members Online:", "当前在线:", zh) + " <#4ade80>" + p.onlineCount() + "</#4ade80><#64748b>/" + p.memberCount() + "</#64748b>",
                        DIVIDER,
                        label("Base Claims:", "基地领地:", zh) + " <#fde68a><bold>" + p.claimCount() + "/" + p.maxClaims() + "</bold></#fde68a>"
                                + (claimRank != null ? " <#64748b>(#" + claimRank + ")</#64748b>" : ""),
                        label("Per-Player Cap:", "单人上限:", zh) + " <#7dd3fc>" + perPlayerCams + (zh ? " 个监控/人" : " cams/player") + "</#7dd3fc>"
                )));

        // Slot 16: Party Perks & Settings
        List<String> perkLore = new ArrayList<>();
        perkLore.add(label("Party Level:", "队伍等级:", zh) + " <#fbbf24><bold>Lv." + p.partyLevel() + "</bold></#fbbf24>"
                + (levelRank != null ? " <#64748b>(#" + levelRank + ")</#64748b>" : ""));
        perkLore.add(label("Share XP:", "经验共享:", zh) + " <white>" + sc(p.xpShareMode()) + "</white>");
        perkLore.add(label("Share Items:", "掉落共享:", zh) + " <white>" + sc(p.itemShareMode()) + "</white>");
        perkLore.add(DIVIDER);
        perkLore.add(lockRow(p.partyLevel() >= 1, "Lv1", zh ? "队伍私聊" : "Party Chat"));
        perkLore.add(lockRow(p.partyLevel() >= 5, "Lv5", zh ? "队伍结盟" : "Alliances"));
        perkLore.add(lockRow(p.partyLevel() >= 8, "Lv8", zh ? "掉落共享" : "Share Items"));
        perkLore.add(lockRow(p.partyLevel() >= 10, "Lv10", zh ? "经验共享" : "Share XP"));
        gui.setItem(16, buildItem(Material.SHIELD, p.partyLevel() >= 10,
                zh ? "<#4ade80><bold>🛡 队伍福利与设置</bold></#4ade80>" : "<#4ade80><bold>🛡 Perks & Settings</bold></#4ade80>",
                perkLore));

        // Member Roster (Row 2 [and Row 3 if >7 members])
        int maxMembersShown = tall ? PARTY_INSPECT_MEMBER_SLOTS.length : 7;
        int memCount = Math.min(p.members().size(), maxMembersShown);
        int[] memberTargetSlots = tall ? PARTY_INSPECT_MEMBER_SLOTS : pickCenteredRow2Slots(memCount);
        for (int i = 0; i < memCount; i++) {
            MemberSnapshot m = p.members().get(i);
            int slot = memberTargetSlots[i];
            slotNames.put(slot, m.name());
            if (m.uuid() != null) {
                slotUuids.put(slot, m.uuid());
            }
            int pwr = Math.max(0, m.powerLevel());
            int pct = p.totalPowerLevel() > 0 ? (int) Math.round((pwr * 100.0) / p.totalPowerLevel()) : 0;

            List<String> mLore = new ArrayList<>();
            mLore.add(m.leader()
                    ? "<#fbbf24>★ " + (zh ? "队伍队长" : sc("Party Owner")) + "</#fbbf24>"
                    : "<#94a3b8>" + (zh ? "队伍成员" : sc("Party Member")) + "</#94a3b8>");
            mLore.add(m.online()
                    ? "<#4ade80>● " + (zh ? "在线" : sc("Online")) + "</#4ade80>"
                    : "<#64748b>○ " + (zh ? "离线" : sc("Offline")) + "</#64748b>");
            mLore.add(DIVIDER);
            mLore.add(label("Power Level:", "技能总等级:", zh) + " <#fbbf24><bold>Lv." + fmtNum(pwr) + "</bold></#fbbf24>");
            mLore.add(label("Party Share:", "战力贡献:", zh) + " <#7dd3fc>" + pct + "%</#7dd3fc>");
            mLore.add("");
            mLore.add(action("Click to inspect player stats", "点击查看玩家详细档案", zh));

            String mTitle = m.leader()
                    ? "<#fbbf24><bold>★ " + escape(m.name()) + "</bold></#fbbf24>"
                    : (m.online()
                    ? "<#86efac><bold>" + escape(m.name()) + "</bold></#86efac>"
                    : "<#cbd5e1>" + escape(m.name()) + "</#cbd5e1>");
            gui.setItem(slot, buildOfflineHead(m.uuid(), m.name(), mTitle, mLore));
        }

        // Bottom Bar (Row 4 for 45-slot, Row 5 for 54-slot)
        int bottomBase = size - 9;
        gui.setItem(bottomBase + 2, buildCustomHead(HEAD_TROPHY,
                zh ? "<#fbbf24><bold>🏆 队伍排行与名录</bold></#fbbf24>" : "<#fbbf24><bold>🏆 Party Directory</bold></#fbbf24>",
                List.of(action("Click to browse all parties", "点击浏览全服队伍榜", zh))));

        gui.setItem(bottomBase + 4, buildItem(Material.ARROW, false,
                zh ? "<#fde68a>◀ 返回</#fde68a>" : "<#fde68a>◀ " + sc("Back") + "</#fde68a>",
                Collections.emptyList()));

        if (isMine) {
            gui.setItem(bottomBase + 6, buildCustomHead(HEAD_CROWN,
                    zh ? "<#4ade80><bold>⚙ 管理我的队伍</bold></#4ade80>" : "<#4ade80><bold>⚙ Manage My Party</bold></#4ade80>",
                    List.of(action("Click to open party dashboard", "点击打开队伍管理面板", zh))));
        } else {
            gui.setItem(bottomBase + 6, buildItem(Material.DIAMOND_SWORD, false,
                    zh ? "<#7dd3fc><bold>⚔ 个人技能排行榜</bold></#7dd3fc>" : "<#7dd3fc><bold>⚔ Player Leaderboard</bold></#7dd3fc>",
                    List.of(action("Click to open rankings", "点击查看个人排行榜", zh))));
        }

        player.openInventory(gui);
    }

    private static int[] pickCenteredRow2Slots(int count) {
        return switch (count) {
            case 1 -> new int[]{22};
            case 2 -> new int[]{21, 23};
            case 3 -> new int[]{20, 22, 24};
            case 4 -> new int[]{19, 21, 23, 25};
            case 5 -> new int[]{20, 21, 22, 23, 24};
            case 6 -> new int[]{19, 20, 21, 23, 24, 25};
            default -> new int[]{19, 20, 21, 22, 23, 24, 25};
        };
    }

    private static String formatPlaytimeTicks(long ticks, boolean zh) {
        long totalSec = Math.max(0L, ticks / 20L);
        long days = totalSec / 86400L;
        long hours = (totalSec % 86400L) / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        if (days > 0) {
            return zh ? days + "天 " + hours + "时" : days + "d " + hours + "h";
        }
        if (hours > 0) {
            return zh ? hours + "时 " + mins + "分" : hours + "h " + mins + "m";
        }
        return zh ? mins + "分" : mins + "m";
    }

    // ==================== SHARED CARD BUILDERS (USED BY /e HUB & SKILL OVERVIEW) ====================

    /**
     * Compact Hypixel-style Player Profile card for the /e Hub focal center (Slot 13).
     */
    public ItemStack buildHubProfileCard(Player player, PlayerSnapshot snap, PlayerRanksSnapshot ranks, String lang, boolean zh) {
        var msg = plugin.getMessageManager();
        double maxHp = plugin.getLifestealHandler().getTargetMaxHealth(player.getUniqueId());
        String heartsStr = String.format(Locale.ROOT, "%.1f", maxHp / 2.0);
        boolean hasEvent = plugin.getEventManager().hasActiveEvents();
        String eventText = hasEvent
                ? plugin.getEventManager().formatActiveEvents(lang) + " (" + msg.formatDuration(lang, plugin.getEventManager().getRemainingMillis()) + ")"
                : (zh ? "暂无（每日 00:00）" : "None (00:00 Daily)");

        List<String> lore = new ArrayList<>();
        if (isAvailable()) {
            String rankPart = (ranks != null && ranks.overallRank() != null && ranks.overallRank() > 0)
                    ? " <#475569>•</#475569> " + label("Rank:", "排名:", zh) + " <#fbbf24><bold>#" + ranks.overallRank() + "</bold></#fbbf24>"
                    : "";
            lore.add(label("Total Level:", "技能总等级:", zh) + " <#fbbf24><bold>" + fmtNum(snap.powerLevel()) + "</bold></#fbbf24>" + rankPart);
        }
        lore.add(label("Max Health:", "最大生命:", zh) + " <#f87171>" + heartsStr + "♥</#f87171>");

        PartySnapshot party = snap.party();
        lore.add(label("Party:", "队伍:", zh) + " "
                + (party != null
                ? plugin.getPartyStyleManager().formatMiniMessagePartyName(party.name()) + " <#64748b>[" + sc("Lv.") + party.level() + "]</#64748b>"
                : "<#64748b>" + (zh ? "未加入" : sc("None")) + "</#64748b>"));
        lore.add(label("Daily Shift:", "每日活动:", zh) + " <#7dd3fc>" + eventText + "</#7dd3fc>");
        lore.add("");
        lore.add("<#4ade80>▸ " + (zh ? "左键：查看个人详细数据" : sc("Left-Click: Your Full Stats")) + "</#4ade80>");
        lore.add("<#7dd3fc>▸ " + (zh ? "右键：浏览全服玩家名录" : sc("Right-Click: Browse Players")) + "</#7dd3fc>");

        return buildPlayerHead(player,
                "<#4ade80><bold>" + escape(player.getName()) + "</bold></#4ade80> <#64748b>[" + (zh ? "档案" : sc("Profile")) + "]</#64748b>",
                lore);
    }

    /**
     * Full categorized Skill Levels breakdown card (bottom-left of Skill Overview, matching reference).
     */
    public ItemStack buildSkillsProfileCard(Player player, PlayerSnapshot snap, PlayerRanksSnapshot ranks, boolean zh) {
        Map<String, Integer> levels = new HashMap<>();
        for (SkillSnapshot s : snap.skills()) {
            levels.put(s.id(), s.level());
        }

        List<String> lore = new ArrayList<>();
        lore.add(label("Player:", "玩家:", zh) + " <white>" + escape(player.getName()) + "</white>");
        String rankSuffix = (ranks != null && ranks.overallRank() != null && ranks.overallRank() > 0)
                ? " <#64748b>(#" + ranks.overallRank() + ")</#64748b>" : "";
        lore.add(label("Total Level:", "技能总等级:", zh) + " <#fbbf24><bold>" + fmtNum(snap.powerLevel()) + "</bold></#fbbf24>" + rankSuffix);
        lore.add(DIVIDER);

        appendCategoryLevels(lore, "Combat", "战斗", McMmoGuiBridge.COMBAT_ORDER, levels, zh);
        appendCategoryLevels(lore, "Harvesting", "采集", McMmoGuiBridge.HARVESTING_ORDER, levels, zh);
        appendCategoryLevels(lore, "Crafting", "制造", McMmoGuiBridge.CRAFTING_ORDER, levels, zh);

        return buildPlayerHead(player,
                "<#fbbf24><bold>" + escape(player.getName()) + "</bold></#fbbf24> <#64748b>[" + (zh ? "技能档案" : sc("Profile")) + "]</#64748b>",
                lore);
    }

    private void appendCategoryLevels(List<String> lore, String enHeader, String zhHeader, List<String> order,
                                      Map<String, Integer> levels, boolean zh) {
        lore.add("");
        lore.add(section(enHeader, zhHeader, zh));
        for (String id : order) {
            int lvl = levels.getOrDefault(id, 0);
            String lvlColor = lvl > 0 ? "<#fbbf24>" : "<#64748b>";
            lore.add("<#64748b>" + sc("Lv.") + "</#64748b>" + lvlColor + fmtNum(lvl) + (lvl > 0 ? "</#fbbf24>" : "</#64748b>")
                    + " <#475569>•</#475569> <white>" + getSkillName(id, zh) + "</white>");
        }
    }

    /**
     * Skills button for the sPhone homepage.
     */
    public ItemStack buildSkillsHubButton(Player player, PlayerSnapshot snap, boolean zh) {
        List<String> lore = new ArrayList<>();
        lore.add(zh ? "<#cbd5e1>查看 19 项技能、被动能力与全服排行榜。</#cbd5e1>"
                : "<#cbd5e1>19 skills, abilities & server leaderboards.</#cbd5e1>");
        lore.add(label("Total Level:", "技能总等级:", zh) + " <#fbbf24><bold>" + fmtNum(snap.powerLevel()) + "</bold></#fbbf24>");

        snap.skills().stream()
                .filter(s -> !s.childSkill() && s.level() > 0)
                .max(Comparator.comparingInt(SkillSnapshot::level))
                .ifPresent(best -> lore.add(label("Highest:", "最高:", zh) + " <#7dd3fc>"
                        + getSkillName(best.id(), zh) + "</#7dd3fc> <white>" + sc("Lv.") + fmtNum(best.level()) + "</white>"));

        lore.add("");
        lore.add(action("Click to open skills", "点击打开技能总览", zh));

        return buildItem(Material.DIAMOND_SWORD, true,
                zh ? "<#4ade80><bold>⚔ 技能总览</bold></#4ade80>" : "<#4ade80><bold>⚔ Skills</bold></#4ade80>",
                lore);
    }

    /**
     * Party app button for the sPhone homepage.
     */
    public ItemStack buildHubPartyButton(Player player, PlayerSnapshot snap, boolean zh) {
        PartySnapshot party = snap.party();
        List<String> lore = new ArrayList<>();
        if (party == null) {
            lore.add(zh ? "<#cbd5e1>创建或加入队伍，解锁领地、队聊与标签颜色。</#cbd5e1>"
                    : "<#cbd5e1>Team up for claims, chat tags & level perks.</#cbd5e1>");
            if (snap.pendingPartyInvite() != null) {
                lore.add("<#fbbf24>✉ " + (zh ? "待处理邀请: " : sc("Pending Invite: "))
                        + "<white>" + escape(snap.pendingPartyInvite()) + "</white></#fbbf24>");
            } else {
                lore.add("<#64748b>🔒 " + (zh ? "尚未加入队伍" : sc("Not in a party")) + "</#64748b>");
            }
            lore.add("");
            lore.add("<#4ade80>▸ " + (zh ? "左键：创建或加入队伍" : sc("Left-Click: Create / Join Party")) + "</#4ade80>");
            lore.add("<#fbbf24>▸ " + (zh ? "右键：队伍排行与名录" : sc("Right-Click: Party Directory")) + "</#fbbf24>");
            return buildCustomHead(snap.pendingPartyInvite() != null ? HEAD_ENVELOPE : HEAD_CROWN,
                    zh ? "<#7dd3fc><bold>👑 我的队伍</bold></#7dd3fc>" : "<#7dd3fc><bold>👑 Party</bold></#7dd3fc>",
                    lore);
        }
        PartyStyleManager style = plugin.getPartyStyleManager();
        int maxPlayerCams = style.getMaxCamerasPerPlayer(party.name());
        int maxGroupCams = style.getMaxCamerasPerGroup(party.name());
        lore.add(label("Party:", "队伍:", zh) + " <bold>" + style.formatMiniMessagePartyName(party.name()) + "</bold> <#fbbf24>[" + sc("Lv.") + party.level() + "]</#fbbf24>");
        lore.add(label("Online:", "在线:", zh) + " <#4ade80>" + party.onlineCount() + "/" + party.members().size() + "</#4ade80>"
                + " <#475569>•</#475569> " + label("Owner:", "队长:", zh) + " <white>" + escape(party.leaderName()) + "</white>");
        lore.add(label("Claims:", "领地上限:", zh) + " <#7dd3fc>" + maxPlayerCams
                + (zh ? "/人</#7dd3fc> <#475569>•</#475569> <#fde68a>" : "/player</#7dd3fc> <#475569>•</#475569> <#fde68a>")
                + maxGroupCams + (zh ? " 区块</#fde68a>" : " chunks</#fde68a>"));
        lore.add("");
        lore.add("<#4ade80>▸ " + (zh ? "左键：管理我的队伍" : sc("Left-Click: Manage Party")) + "</#4ade80>");
        lore.add("<#fbbf24>▸ " + (zh ? "右键：队伍排行与名录" : sc("Right-Click: Party Directory")) + "</#fbbf24>");
        return buildCustomHead(HEAD_CROWN,
                zh ? "<#7dd3fc><bold>👑 我的队伍</bold></#7dd3fc>" : "<#7dd3fc><bold>👑 Party</bold></#7dd3fc>",
                lore);
    }

    /**
     * Concise Leaderboard button for the /e Home Page (full per-skill rank table lives in Skill Overview).
     */
    public ItemStack buildHubLeaderboardButton(Player player, PlayerRanksSnapshot ranks, boolean zh) {
        List<String> lore = new ArrayList<>();
        lore.add(zh ? "<#cbd5e1>查看全服总等级与各项技能前 14 名。</#cbd5e1>"
                : "<#cbd5e1>Top 14 server rankings across all skills.</#cbd5e1>");
        String overallStr = (ranks != null && ranks.overallRank() != null && ranks.overallRank() > 0)
                ? "<#fbbf24><bold>#" + ranks.overallRank() + "</bold></#fbbf24>"
                : "<#64748b>#—</#64748b>";
        lore.add(label("Your Rank:", "当前综合排名:", zh) + " " + overallStr);
        lore.add("");
        lore.add(action("Click to browse", "点击浏览排行榜", zh));
        return buildCustomHead(HEAD_TROPHY,
                zh ? "<#fbbf24><bold>技能排行榜</bold></#fbbf24>" : "<#fbbf24><bold>Leaderboards</bold></#fbbf24>",
                lore);
    }

    /**
     * Party Information card (clean small-caps headers, lock icons + strikethrough, 3D Crown head).
     */
    public ItemStack buildPartySummaryCard(Player player, PlayerSnapshot snap, boolean zh) {
        PartySnapshot party = snap.party();
        if (party == null) {
            List<String> lore = new ArrayList<>();
            lore.add(zh ? "<#cbd5e1>组队解锁领地保护、[队名] 聊天标签与共享。</#cbd5e1>"
                    : "<#cbd5e1>Team up for base claims, [Party] tag & sharing.</#cbd5e1>");
            lore.add(DIVIDER);
            if (snap.pendingPartyInvite() != null) {
                lore.add("<#fbbf24>✉ " + (zh ? "待处理邀请: " : sc("Pending Invite: ")) + "<white>"
                        + escape(snap.pendingPartyInvite()) + "</white></#fbbf24>");
            } else {
                lore.add("<#64748b>🔒 " + (zh ? "当前尚未加入队伍" : sc("Not in a party yet")) + "</#64748b>");
            }
            lore.add("");
            lore.add(action("Click to create or join", "点击创建或加入队伍", zh));
            return buildCustomHead(snap.pendingPartyInvite() != null ? HEAD_ENVELOPE : HEAD_CROWN,
                    zh ? "<#7dd3fc><bold>队伍信息</bold></#7dd3fc>" : "<#7dd3fc><bold>Party Information</bold></#7dd3fc>",
                    lore);
        }

        PartyStyleManager style = plugin.getPartyStyleManager();
        int maxPlayerCams = style.getMaxCamerasPerPlayer(party.name());
        int maxGroupCams = style.getMaxCamerasPerGroup(party.name());
        List<String> lore = new ArrayList<>();
        lore.add(label("Name:", "名称:", zh) + " <bold>" + style.formatMiniMessagePartyName(party.name()) + "</bold>");
        lore.add(label("Owner:", "队长:", zh) + " <white>" + escape(party.leaderName()) + "</white>");
        lore.add(DIVIDER);
        lore.add("<#64748b>▪</#64748b> " + label("Level:", "等级:", zh) + " <white>" + sc("Lv.") + party.level()
                + "</white> <#fbbf24>(" + escape(party.xpPercent()) + ")</#fbbf24>");
        lore.add("<#64748b>▪</#64748b> " + label("XP:", "经验:", zh) + " <#64748b>(</#64748b><white>"
                + String.format(Locale.ROOT, "%.0f", party.xp()) + "</white><#64748b>/</#64748b><#4ade80>"
                + fmtNum(party.xpToNext()) + "</#4ade80><#64748b>)</#64748b>");
        lore.add("<#64748b>▪</#64748b> " + label("Claims:", "领地上限:", zh) + " <#7dd3fc>" + maxPlayerCams
                + (zh ? "/人</#7dd3fc> <#475569>•</#475569> <#fde68a>" : "/player</#7dd3fc> <#475569>•</#475569> <#fde68a>")
                + maxGroupCams + (zh ? " 区块/队</#fde68a>" : " chunks/party</#fde68a>"));
        lore.add("<#64748b>▪</#64748b> " + label("Online:", "在线:", zh) + " <white>"
                + party.onlineCount() + "/" + party.members().size() + "</white>");
        lore.add("");
        lore.add(section("Party Features", "队伍解锁特性", zh));
        lore.add(lockRow(party.level() >= 1, "Lv1", zh ? "队伍私聊" : "Party Chat"));
        lore.add(lockRow(party.level() >= 5, "Lv5", zh ? "队伍结盟" : "Alliances"));
        lore.add(lockRow(party.level() >= 8, "Lv8", zh ? "掉落共享" : "Share Items"));
        lore.add(lockRow(party.level() >= 10, "Lv10", zh ? "经验共享" : "Share XP"));
        lore.add("");
        lore.add(section("Party Members", "队伍成员", zh));
        int shown = Math.min(party.members().size(), 8);
        for (int i = 0; i < shown; i++) {
            MemberSnapshot m = party.members().get(i);
            String dot = m.online() ? "<#4ade80>● " : "<#64748b>● ";
            String status = m.online()
                    ? "<#86efac>(" + (zh ? "在线" : sc("Online")) + ")</#86efac>"
                    : "<#64748b>(" + (zh ? "离线" : sc("Offline")) + ")</#64748b>";
            lore.add(dot + "<white>" + escape(m.name()) + "</white> " + status);
        }
        if (party.members().size() > shown) {
            lore.add("<#64748b>  +" + (party.members().size() - shown) + (zh ? " 名成员..." : " more...") + "</#64748b>");
        }
        lore.add("");
        lore.add(action("Click to manage party", "点击管理队伍", zh));

        return buildCustomHead(HEAD_CROWN,
                zh ? "<#7dd3fc><bold>队伍信息</bold></#7dd3fc>" : "<#7dd3fc><bold>Party Information</bold></#7dd3fc>",
                lore);
    }

    /**
     * Skills Leaderboard summary card (3D Golden Trophy head + categorized #Rank breakdown).
     */
    public ItemStack buildLeaderboardSummaryCard(Player player, PlayerRanksSnapshot ranks, boolean zh) {
        List<String> lore = new ArrayList<>();
        lore.add(label("Player:", "玩家:", zh) + " <white>" + escape(player.getName()) + "</white>");
        String overallStr = (ranks != null && ranks.overallRank() != null && ranks.overallRank() > 0)
                ? "<#fbbf24><bold>#" + ranks.overallRank() + "</bold></#fbbf24>"
                : "<#64748b>#—</#64748b>";
        lore.add(label("Overall Ranking:", "全服综合排名:", zh) + " " + overallStr);
        lore.add(DIVIDER);

        Map<String, Integer> map = ranks != null ? ranks.skillRanks() : Collections.emptyMap();
        appendCategoryRanks(lore, "Combat", "战斗", McMmoGuiBridge.COMBAT_ORDER, map, zh);
        appendCategoryRanks(lore, "Harvesting", "采集", McMmoGuiBridge.HARVESTING_ORDER, map, zh);
        appendCategoryRanks(lore, "Crafting", "制造", McMmoGuiBridge.CRAFTING_ORDER, map, zh);

        lore.add("");
        lore.add(action("Click to browse", "点击浏览全服榜单", zh));

        return buildCustomHead(HEAD_TROPHY,
                zh ? "<#fbbf24><bold>技能排行榜</bold></#fbbf24>" : "<#fbbf24><bold>Skills Leaderboard</bold></#fbbf24>",
                lore);
    }

    private void appendCategoryRanks(List<String> lore, String enHeader, String zhHeader, List<String> order,
                                     Map<String, Integer> ranks, boolean zh) {
        lore.add("");
        lore.add(section(enHeader, zhHeader, zh));
        for (String id : order) {
            Integer r = ranks.get(id);
            int val = (r != null && r > 0) ? r : 0;
            String rankTag = val > 0 ? "<#fbbf24>#" + val + "</#fbbf24>" : "<#64748b>#0</#64748b>";
            lore.add(rankTag + " <#475569>•</#475569> <white>" + getSkillName(id, zh) + "</white>");
        }
    }

    // ==================== SKILL TILE & ABILITY CARD BUILDERS ====================

    private ItemStack buildSkillTile(SkillSnapshot s, boolean zh) {
        String catColor = switch (s.category()) {
            case COMBAT -> "#fbbf24";
            case HARVESTING -> "#4ade80";
            case CRAFTING -> "#7dd3fc";
        };
        String catBadge = zh ? getCategoryLabel(s.category(), true) : sc(getCategoryLabel(s.category(), false));
        String displayName = getSkillName(s.id(), zh);

        List<String> lore = new ArrayList<>();
        for (String line : wrapText(getSkillDescription(s.id(), zh), zh ? 20 : 34)) {
            lore.add("<#cbd5e1>" + line + "</#cbd5e1>");
        }
        lore.add(DIVIDER);

        if (s.childSkill()) {
            lore.add(section("Child-Skill · Average of Parents:", "派生技能 · 取自父技能平均等级:", zh));
            for (ParentSkillSnapshot p : s.parents()) {
                lore.add("<#64748b>+</#64748b> <#fbbf24>" + getSkillName(p.id(), zh) + "</#fbbf24> <white>"
                        + sc("Lv.") + fmtNum(p.level()) + "</white>");
            }
            lore.add("");
            lore.add("<#64748b>▪</#64748b> " + label("Current Level:", "当前等级:", zh) + " <white>" + fmtNum(s.level()) + "</white>");
            lore.add("<#64748b>▪</#64748b> " + label("Leveling:", "升级方式:", zh)
                    + (zh ? " <#86efac>随父技能自动提升（无独立经验）</#86efac>"
                    : " <#86efac>Auto from parents (no separate XP)</#86efac>"));
        } else {
            lore.add("<#64748b>▪</#64748b> " + label("Current Level:", "当前等级:", zh) + " <white>" + fmtNum(s.level()) + "</white>");
            lore.add("<#64748b>▪</#64748b> " + label("Progress:", "升级进度:", zh)
                    + " <#64748b>(</#64748b><white>" + fmtNum(s.xp()) + "</white><#64748b> / </#64748b><#4ade80>"
                    + fmtNum(s.xpToNext()) + "</#4ade80><#64748b>)</#64748b>");
            lore.add(buildProgressBar(s.progressRatio(), 20));
        }

        if (!s.abilities().isEmpty()) {
            lore.add("");
            lore.add("<#64748b>▪</#64748b> " + label("Abilities:", "技能能力:", zh));
            int shown = Math.min(s.abilities().size(), 6);
            for (int i = 0; i < shown; i++) {
                SubSkillSnapshot sub = s.abilities().get(i);
                String safeSub = escape(sub.displayName(zh));
                if (sub.unlocked()) {
                    lore.add("<#4ade80>+</#4ade80> <white>" + safeSub + "</white> <#86efac>(" + sc("Lv.") + Math.max(1, sub.rank()) + ")</#86efac>");
                } else {
                    String req = sub.unlockLevel() > 0
                            ? " <#475569>(" + sc("Lv.") + sub.unlockLevel() + ")</#475569>"
                            : "";
                    lore.add("<#64748b>🔒 <strikethrough>" + safeSub + "</strikethrough></#64748b>" + req);
                }
            }
            if (s.abilities().size() > shown) {
                lore.add("<#64748b>  +" + (s.abilities().size() - shown) + (zh ? " 项更多能力..." : " more...") + "</#64748b>");
            }
        }

        if (s.superAbilityId() != null && s.cooldownSeconds() > 0) {
            lore.add("<#f87171>⏳ " + getAbilityLabel(s.superAbilityId(), zh) + ": "
                    + formatSeconds(s.cooldownSeconds(), zh) + "</#f87171>");
        }
        if ("MACES".equals(s.id())) {
            lore.add(zh ? "<#f87171>⚠ 本服重锤仅限 PvE 使用</#f87171>" : "<#f87171>⚠ PvE-only on Shifts</#f87171>");
        }

        lore.add("");
        lore.add(action("Click to view abilities", "左键查看能力详情", zh));
        lore.add(subAction("Right-Click for leaderboard", "右键查看技能排行榜", zh));

        return buildItem(
                getSkillIcon(s.id()),
                s.level() >= 100,
                "<" + catColor + "><bold>" + displayName + "</bold></" + catColor + "> <#64748b>[" + catBadge + "]</#64748b>",
                lore
        );
    }

    private ItemStack buildAbilityCard(SubSkillSnapshot sub, boolean zh) {
        String safeName = escape(sub.displayName(zh));
        String rawDesc = sub.description(zh);
        List<String> lore = new ArrayList<>();
        if (sub.unlocked()) {
            lore.add("<#4ade80>✔ " + (zh ? "已解锁" : sc("Unlocked")) + "</#4ade80> <#475569>•</#475569> <#fbbf24>"
                    + (zh ? "等级 " : sc("Rank ")) + Math.max(1, sub.rank()) + "/" + sub.maxRank() + "</#fbbf24>");
        } else {
            lore.add("<#64748b>🔒 " + (zh ? "未解锁" : sc("Locked")) + "</#64748b> <#475569>•</#475569> <#f87171>"
                    + (zh ? "需要技能 Lv." : sc("Requires Lv.")) + sub.unlockLevel() + "</#f87171>");
        }
        if (rawDesc != null && !rawDesc.isBlank()) {
            lore.add(DIVIDER);
            for (String line : wrapText(escape(rawDesc), zh ? 20 : 34)) {
                lore.add("<#cbd5e1>" + line + "</#cbd5e1>");
            }
        }
        lore.add("");
        if (sub.unlocked() && sub.rank() >= sub.maxRank()) {
            lore.add("<#fbbf24>★ " + (zh ? "已达最高等级！" : sc("Max Rank Reached!")) + "</#fbbf24>");
        } else if (sub.nextRankLevel() > 0) {
            lore.add(label("Next Rank:", "下一级解锁:", zh) + " <white>" + (zh ? "技能 Lv." : sc("Skill Lv."))
                    + fmtNum(sub.nextRankLevel()) + "</white>");
        }

        String title = sub.unlocked()
                ? "<#4ade80><bold>" + safeName + "</bold></#4ade80> <#fbbf24>(" + sc("Lv.") + Math.max(1, sub.rank()) + ")</#fbbf24>"
                : "<#64748b>🔒 <strikethrough>" + safeName + "</strikethrough></#64748b>";
        return buildItem(sub.unlocked() ? Material.ENCHANTED_BOOK : Material.BOOK, sub.unlocked(), title, lore);
    }

    private ItemStack buildCooldownsAndTipsCard(PlayerSnapshot snap, boolean zh) {
        List<String> lore = new ArrayList<>();
        List<AbilityCooldown> activeCds = snap.cooldowns().stream()
                .filter(c -> c.remainingSeconds() > 0)
                .sorted(Comparator.comparingInt(AbilityCooldown::remainingSeconds).reversed())
                .toList();
        if (activeCds.isEmpty()) {
            lore.add("<#4ade80>✔ " + (zh ? "所有技能大招均已就绪！" : sc("All Active Abilities Ready!")) + "</#4ade80>");
        } else {
            for (int i = 0; i < Math.min(activeCds.size(), 5); i++) {
                AbilityCooldown ac = activeCds.get(i);
                lore.add("<#f87171>• " + getAbilityLabel(ac.abilityId(), zh) + ":</#f87171> <white>"
                        + formatSeconds(ac.remainingSeconds(), zh) + "</white>");
            }
        }
        lore.add(DIVIDER);
        lore.add(section("Tips", "快捷技巧", zh));
        if (zh) {
            lore.add("<#cbd5e1>• <white>铁块</white>：右键修理受损装备</#cbd5e1>");
            lore.add("<#cbd5e1>• <white>金块</white>：右键分解回收材料与附魔</#cbd5e1>");
            lore.add("<#cbd5e1>• <white>工具右键</white>：蓄力触发技能大招</#cbd5e1>");
        } else {
            lore.add("<#cbd5e1>• <white>Iron Block</white>: Right-click to repair gear</#cbd5e1>");
            lore.add("<#cbd5e1>• <white>Gold Block</white>: Right-click to salvage gear</#cbd5e1>");
            lore.add("<#cbd5e1>• <white>Tool Right-Click</white>: Ready active ability</#cbd5e1>");
        }
        lore.add("");
        lore.add(action("Click for full cooldown list", "点击查看完整冷却列表", zh));

        return buildItem(Material.CLOCK, !activeCds.isEmpty(),
                zh ? "<#fbbf24><bold>大招冷却与技巧</bold></#fbbf24>" : "<#fbbf24><bold>Cooldowns & Tips</bold></#fbbf24>",
                lore);
    }

    // ==================== INTERACTION & CHAT HANDLERS ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof SkillsHolder holder)) {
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
            case SKILLS -> handleSkillsClick(player, slot, event.getClick(), holder.slotData());
            case SKILL_ABILITIES -> handleAbilitiesClick(player, slot, holder.context());
            case MASTERY_FINISHERS -> handleMasteryFinishersClick(player, slot, event.getClick(), holder.slotData());
            case PARTY -> handlePartyClick(player, slot, event.getClick(), holder);
            case PARTY_INVITE -> handleInviteClick(player, slot, holder.listData());
            case PARTY_COLOR -> handlePartyColorClick(player, slot, holder.slotData());
            case PARTY_PERKS -> handlePartyPerksClick(player, slot);
            case PARTY_DIRECTORY -> handlePartyDirectoryClick(player, slot, event.getClick(), holder);
            case PARTY_INSPECT -> handlePartyInspectClick(player, slot, event.getClick(), holder, event.getView().getTopInventory().getSize());
            case LEADERBOARD -> handleLeaderboardClick(player, slot, event.getClick(), holder);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof SkillsHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPartyCreateChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        Long hexExpires = pendingPartyHexColor.remove(player.getUniqueId());
        if (hexExpires != null && System.currentTimeMillis() <= hexExpires) {
            event.setCancelled(true);
            String raw = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                boolean zh = isZh(player);
                if (raw.equalsIgnoreCase("cancel") || raw.equals("取消")) {
                    player.sendMessage(parse(zh ? "<#94a3b8>✦ 已取消设置自定义颜色。</#94a3b8>" : "<#94a3b8>✦ Cancelled custom hex color.</#94a3b8>"));
                    openPartyColorPicker(player);
                    return;
                }
                plugin.getPartyStyleManager().trySetPartyColor(player, raw);
                openPartyColorPicker(player);
            });
            return;
        }
        Long expiresAt = pendingPartyCreate.remove(player.getUniqueId());
        if (expiresAt == null || System.currentTimeMillis() > expiresAt) {
            return;
        }
        event.setCancelled(true);
        String raw = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            boolean zh = isZh(player);
            if (raw.equalsIgnoreCase("cancel") || raw.equals("取消")) {
                player.sendMessage(parse(zh ? "<#94a3b8>✦ 已取消创建队伍。</#94a3b8>" : "<#94a3b8>✦ Party creation cancelled.</#94a3b8>"));
                openPartyMenu(player);
                return;
            }
            String cleanName = raw.split("\\s+")[0];
            if (cleanName.isBlank() || cleanName.length() > 16) {
                player.sendMessage(parse(zh
                        ? "<#fca5a5>✦ 队名无效（1-16 个字符，不能包含空格）。请重新输入或用 /party create <队名>。</#fca5a5>"
                        : "<#fca5a5>✦ Invalid party name (1-16 chars, no spaces). Try again or run /party create <name>.</#fca5a5>"));
                return;
            }
            player.performCommand("party create " + cleanName);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    openPartyMenu(player);
                }
            }, 3L);
        });
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        pendingPartyCreate.remove(event.getPlayer().getUniqueId());
        pendingPartyHexColor.remove(event.getPlayer().getUniqueId());
    }

    private void handleSkillsClick(Player player, int slot, ClickType clickType, Map<Integer, String> slotSkills) {
        switch (slot) {
            case 48 -> {
                clickSound(player);
                openMasteryFinishersMenu(player);
                return;
            }
            case 49 -> {
                clickSound(player);
                plugin.getMenuGuiManager().openMainMenu(player);
                return;
            }
            case 50 -> {
                clickSound(player);
                openLeaderboard(player, null, false);
                return;
            }
            case 52 -> {
                clickSound(player);
                player.closeInventory();
                player.performCommand("mccooldown");
                return;
            }
        }
        String skillId = slotSkills.get(slot);
        if (skillId == null) {
            return;
        }
        clickSound(player);
        if (clickType.isRightClick()) {
            openLeaderboard(player, skillId, false);
        } else {
            openSkillAbilitiesMenu(player, skillId);
        }
    }

    private void handleAbilitiesClick(Player player, int slot, String skillId) {
        if (slot == 31) {
            clickSound(player);
            openSkillsMenu(player);
        } else if (slot == 29 && skillId != null) {
            clickSound(player);
            openLeaderboard(player, skillId, false);
        } else if (slot == 33 && skillId != null) {
            clickSound(player);
            player.closeInventory();
            player.performCommand(skillId.toLowerCase(Locale.ROOT));
        }
    }

    private void handleMasteryFinishersClick(Player player, int slot, ClickType click, Map<Integer, String> slotFinishers) {
        SkillMasteryManager mastery = plugin.getSkillMasteryManager();
        if (mastery == null) return;
        boolean zh = isZh(player);

        if (slot == 30) {
            boolean nowOn = mastery.toggleMasteryFx(player.getUniqueId());
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.75f, nowOn ? 1.25f : 0.85f);
            openMasteryFinishersMenu(player);
            return;
        }
        if (slot == 31) {
            clickSound(player);
            openSkillsMenu(player);
            return;
        }
        if (slot == 32) {
            mastery.setSelectedFinisher(player.getUniqueId(), null);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.75f, 0.85f);
            openMasteryFinishersMenu(player);
            return;
        }

        String id = slotFinishers != null ? slotFinishers.get(slot) : null;
        if (id == null) return;
        KillFinisher clicked = KillFinisher.fromId(id);
        if (clicked == null) return;

        if (click.isRightClick()) {
            player.closeInventory();
            mastery.previewFinisher(player, clicked);
            return;
        }

        if (!mastery.isFinisherUnlocked(player, clicked)) {
            denySound(player);
            player.sendMessage(parse(zh
                    ? "<#fca5a5>✦ 该终结技需要总等级达到 <white>Lv." + fmtNum(clicked.requiredPower()) + "</white>！（右键可免费私密预览）</#fca5a5>"
                    : "<#fca5a5>✦ Requires Power Lv.<white>" + fmtNum(clicked.requiredPower()) + "</white>! (Right-Click for a private live preview!)</#fca5a5>"));
            return;
        }

        KillFinisher current = mastery.getSelectedFinisher(player.getUniqueId());
        if (current == clicked) {
            mastery.setSelectedFinisher(player.getUniqueId(), null);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.75f, 0.9f);
        } else {
            mastery.setSelectedFinisher(player.getUniqueId(), clicked);
            player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.85f, 1.35f);
            player.sendMessage(parse(zh
                    ? "<#4ade80>✦ 已装备 PvP 终结技:</#4ade80> <" + clicked.colorHex() + "><bold>" + clicked.displayName(true) + "</bold></" + clicked.colorHex() + ">"
                    : "<#4ade80>✦ Equipped PvP Kill Finisher:</#4ade80> <" + clicked.colorHex() + "><bold>" + clicked.displayName(false) + "</bold></" + clicked.colorHex() + ">"));
        }
        openMasteryFinishersMenu(player);
    }

    private void handleLeaderboardClick(Player player, int slot, ClickType click, SkillsHolder holder) {
        if (slot == 29) {
            clickSound(player);
            String ctx = holder.context();
            boolean retHub = holder.returnToHub();
            openPartyDirectory(player, PartySortMode.TOTAL_POWER, 0, false,
                    () -> openLeaderboard(player, ctx, retHub));
            return;
        }
        if (slot == 31) {
            clickSound(player);
            if (holder.returnToHub()) {
                plugin.getMenuGuiManager().openMainMenu(player);
            } else {
                openSkillsMenu(player);
            }
            return;
        }
        if (slot == 33 && (holder.context() == null || holder.context().isBlank())) {
            clickSound(player);
            openSkillsMenu(player);
            return;
        }
        if (click != ClickType.MIDDLE && !click.isLeftClick()) {
            return;
        }
        String targetName = holder.slotData() != null ? holder.slotData().get(slot) : null;
        if (targetName != null && !targetName.isBlank()) {
            UUID targetUuid = resolvePlayerUuidByName(targetName);
            String ctx = holder.context();
            boolean retHub = holder.returnToHub();
            plugin.getPhoneGuiManager().openPlayerStats(player, targetUuid, targetName,
                    () -> openLeaderboard(player, ctx, retHub));
        }
    }

    private UUID resolvePlayerUuidByName(String name) {
        if (name == null || name.isBlank()) return null;
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId();
        UUID known = plugin.getPhoneManager() != null ? plugin.getPhoneManager().resolveKnownPlayerUuid(name) : null;
        if (known != null) return known;
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached != null ? cached.getUniqueId() : null;
    }

    private void handlePartyClick(Player player, int slot, ClickType clickType, SkillsHolder holder) {
        boolean zh = isZh(player);
        String partyName = McMmoPartyHelper.getPartyName(player);

        if (partyName == null || partyName.isBlank()) {
            switch (slot) {
                case 11 -> {
                    pendingPartyCreate.put(player.getUniqueId(), System.currentTimeMillis() + PARTY_CREATE_TIMEOUT_MS);
                    player.closeInventory();
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.25f);
                    player.sendMessage(parse(zh
                            ? "<#7dd3fc>✎ 请在聊天栏输入新队伍名称</#7dd3fc> <#94a3b8>（不含空格，30秒内有效 • 输入 <white>cancel</white> 取消）</#94a3b8>"
                            : "<#7dd3fc>✎ Type your new party name in chat</#7dd3fc> <#94a3b8>(no spaces, 30s • type <white>cancel</white> to abort)</#94a3b8>"));
                }
                case 13 -> {
                    PlayerSnapshot snap = McMmoGuiBridge.readPlayerSnapshot(player);
                    if (snap.pendingPartyInvite() != null) {
                        clickSound(player);
                        player.performCommand("party accept");
                        Bukkit.getScheduler().runTaskLater(plugin, () -> {
                            if (player.isOnline()) openPartyMenu(player);
                        }, 3L);
                    } else {
                        denySound(player);
                    }
                }
                case 15 -> {
                    clickSound(player);
                    openPartyDirectory(player, PartySortMode.TOTAL_POWER, 0, false, () -> openPartyMenu(player));
                }
                case 31 -> {
                    clickSound(player);
                    plugin.getMenuGuiManager().openMainMenu(player);
                }
            }
            return;
        }

        boolean isLeader = McMmoPartyHelper.isPartyLeader(player.getUniqueId(), partyName);

        String targetMember = holder.slotData().get(slot);
        if (targetMember != null) {
            if (isLeader && !targetMember.equalsIgnoreCase(player.getName())) {
                if (clickType == ClickType.SHIFT_RIGHT) {
                    clickSound(player);
                    player.performCommand("party kick " + targetMember);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (player.isOnline()) openPartyMenu(player);
                    }, 3L);
                } else if (clickType == ClickType.RIGHT) {
                    clickSound(player);
                    player.performCommand("party owner " + targetMember);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (player.isOnline()) openPartyMenu(player);
                    }, 3L);
                }
            }
            return;
        }

        switch (slot) {
            case 19 -> {
                if (McMmoGuiBridge.togglePartyChat(player)) {
                    clickSound(player);
                    openPartyMenu(player);
                } else {
                    denySound(player);
                }
            }
            case 20 -> {
                clickSound(player);
                openPartyInvitePicker(player);
            }
            case 21 -> {
                if (!isLeader) {
                    denySound(player);
                    return;
                }
                PlayerSnapshot snap = McMmoGuiBridge.readPlayerSnapshot(player);
                boolean locked = snap.party() != null && snap.party().locked();
                clickSound(player);
                player.performCommand(locked ? "party unlock" : "party lock");
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline()) openPartyMenu(player);
                }, 2L);
            }
            case 22 -> {
                PlayerSnapshot snap = McMmoGuiBridge.readPlayerSnapshot(player);
                if (!isLeader || snap.party() == null || snap.party().level() < 10) {
                    denySound(player);
                    return;
                }
                String next = "EQUAL".equalsIgnoreCase(snap.party().xpShareMode()) ? "none" : "equal";
                clickSound(player);
                player.performCommand("party xpshare " + next);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline()) openPartyMenu(player);
                }, 2L);
            }
            case 23 -> {
                PlayerSnapshot snap = McMmoGuiBridge.readPlayerSnapshot(player);
                if (!isLeader || snap.party() == null || snap.party().level() < 8) {
                    denySound(player);
                    return;
                }
                String cur = snap.party().itemShareMode().toUpperCase(Locale.ROOT);
                String next = switch (cur) {
                    case "NONE" -> "equal";
                    case "EQUAL" -> "random";
                    default -> "none";
                };
                clickSound(player);
                player.performCommand("party itemshare " + next);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline()) openPartyMenu(player);
                }, 2L);
            }
            case 24 -> {
                PlayerSnapshot snap = McMmoGuiBridge.readPlayerSnapshot(player);
                if (isLeader && snap.pendingAllianceInvite() != null) {
                    clickSound(player);
                    player.performCommand("party alliance accept");
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (player.isOnline()) openPartyMenu(player);
                    }, 3L);
                } else if (isLeader && snap.party() != null && snap.party().level() >= 5) {
                    clickSound(player);
                    player.closeInventory();
                    player.sendMessage(parse(zh
                            ? "<#7dd3fc>✦ 结盟命令:</#7dd3fc> <click:suggest_command:'/party alliance invite '><#fde68a><underlined>/party alliance invite <队名></underlined></#fde68a></click>"
                            : "<#7dd3fc>✦ Alliance command:</#7dd3fc> <click:suggest_command:'/party alliance invite '><#fde68a><underlined>/party alliance invite <party></underlined></#fde68a></click>"));
                } else {
                    denySound(player);
                }
            }
            case 25 -> {
                clickSound(player);
                plugin.getMenuGuiManager().openGroupCamerasList(player);
            }
            case 30 -> {
                clickSound(player);
                openPartyColorPicker(player);
            }
            case 32 -> {
                clickSound(player);
                openPartyPerksMenu(player);
            }
            case 38 -> {
                if (!holder.confirmFlag()) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 0.9f);
                    openPartyMenu(player, true);
                } else {
                    clickSound(player);
                    player.performCommand("party quit");
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (player.isOnline()) openPartyMenu(player, false);
                    }, 3L);
                }
            }
            case 40 -> {
                clickSound(player);
                plugin.getMenuGuiManager().openMainMenu(player);
            }
            case 42 -> {
                clickSound(player);
                openPartyDirectory(player, PartySortMode.TOTAL_POWER, 0, false, () -> openPartyMenu(player));
            }
            default -> {
                if (holder.confirmFlag()) {
                    openPartyMenu(player, false);
                }
            }
        }
    }

    private void handlePartyDirectoryClick(Player player, int slot, ClickType click, SkillsHolder holder) {
        PartySortMode mode = holder.sortMode() != null ? holder.sortMode() : PartySortMode.TOTAL_POWER;
        int curPage = holder.pageIndex();
        Runnable back = holder.backAction();

        switch (slot) {
            case 45 -> {
                if (curPage > 0) {
                    clickSound(player);
                    openPartyDirectory(player, mode, curPage - 1, false, back);
                }
                return;
            }
            case 47 -> {
                clickSound(player);
                openLeaderboard(player, null, true);
                return;
            }
            case 48 -> {
                clickSound(player);
                PartySortMode nextMode = click.isRightClick() ? mode.prev() : mode.next();
                openPartyDirectory(player, nextMode, 0, false, back);
                return;
            }
            case 49 -> {
                clickSound(player);
                if (back != null) {
                    back.run();
                } else {
                    plugin.getMenuGuiManager().openMainMenu(player);
                }
                return;
            }
            case 50 -> {
                clickSound(player);
                openPartyMenu(player);
                return;
            }
            case 51 -> {
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.35f);
                openPartyDirectory(player, mode, curPage, true, back);
                return;
            }
            case 53 -> {
                if (holder.confirmFlag()) {
                    clickSound(player);
                    openPartyDirectory(player, mode, curPage + 1, false, back);
                }
                return;
            }
        }

        String clickedParty = holder.slotData() != null ? holder.slotData().get(slot) : null;
        if (clickedParty != null && !clickedParty.isBlank()) {
            clickSound(player);
            openPartyInspect(player, clickedParty,
                    () -> openPartyDirectory(player, mode, curPage, false, back));
        }
    }

    private void handlePartyInspectClick(Player player, int slot, ClickType click, SkillsHolder holder, int invSize) {
        int bottomBase = invSize - 9;
        String inspectedParty = holder.context();
        Runnable back = holder.backAction();

        if (slot == bottomBase + 2) {
            clickSound(player);
            openPartyDirectory(player, PartySortMode.TOTAL_POWER, 0, false,
                    () -> plugin.getMenuGuiManager().openMainMenu(player));
            return;
        }
        if (slot == bottomBase + 4) {
            clickSound(player);
            if (back != null) {
                back.run();
            } else {
                openPartyDirectory(player);
            }
            return;
        }
        if (slot == bottomBase + 6) {
            clickSound(player);
            String myParty = McMmoPartyHelper.getPartyName(player);
            if (myParty != null && inspectedParty != null && myParty.equalsIgnoreCase(inspectedParty)) {
                openPartyMenu(player);
            } else {
                openLeaderboard(player, null, true);
            }
            return;
        }

        String memberName = holder.slotData() != null ? holder.slotData().get(slot) : null;
        if (memberName != null && !memberName.isBlank()) {
            UUID memberUuid = holder.slotUuids() != null ? holder.slotUuids().get(slot) : null;
            if (memberUuid == null) {
                memberUuid = resolvePlayerUuidByName(memberName);
            }
            plugin.getPhoneGuiManager().openPlayerStats(player, memberUuid, memberName,
                    () -> openPartyInspect(player, inspectedParty, back));
        }
    }

    private void handleInviteClick(Player player, int slot, List<String> inviteNames) {
        if (slot == 40) {
            clickSound(player);
            openPartyMenu(player);
            return;
        }
        if (inviteNames == null || slot < 0 || slot >= inviteNames.size()) {
            return;
        }
        String targetName = inviteNames.get(slot);
        clickSound(player);
        player.performCommand("party invite " + targetName);
        player.closeInventory();
    }

    private void handlePartyColorClick(Player player, int slot, Map<Integer, String> slotPresets) {
        if (slot == 40) {
            clickSound(player);
            openPartyMenu(player);
            return;
        }
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            openPartyMenu(player);
            return;
        }
        if (slot == 42) {
            plugin.getPartyStyleManager().trySetPartyColor(player, "reset");
            openPartyColorPicker(player);
            return;
        }
        if (slot == 38) {
            boolean zh = isZh(player);
            if (!McMmoPartyHelper.isPartyLeader(player.getUniqueId(), partyName)) {
                plugin.getMessageManager().send(player, "party.color-leader-only");
                denySound(player);
                return;
            }
            int reqHex = plugin.getPartyStyleManager().getCustomHexUnlockLevel();
            int curLvl = plugin.getPartyStyleManager().getPartyLevel(partyName);
            if (curLvl < reqHex) {
                plugin.getMessageManager().send(player, "party.color-hex-locked",
                        "{level}", String.valueOf(reqHex),
                        "{current}", String.valueOf(curLvl));
                denySound(player);
                return;
            }
            pendingPartyHexColor.put(player.getUniqueId(), System.currentTimeMillis() + PARTY_CREATE_TIMEOUT_MS);
            player.closeInventory();
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.25f);
            player.sendMessage(parse(zh
                    ? "<#fbbf24>✎ 请在聊天栏输入自定义 6 位颜色码</#fbbf24> <#94a3b8>（如 <white>#FF66CC</white>，30秒内有效 • 输入 <white>cancel</white> 取消）</#94a3b8>"
                    : "<#fbbf24>✎ Type your custom 6-digit hex color in chat</#fbbf24> <#94a3b8>(e.g. <white>#FF66CC</white>, 30s • type <white>cancel</white> to abort)</#94a3b8>"));
            return;
        }
        String presetId = slotPresets != null ? slotPresets.get(slot) : null;
        if (presetId != null) {
            plugin.getPartyStyleManager().trySetPartyColor(player, presetId);
            openPartyColorPicker(player);
        }
    }

    private void handlePartyPerksClick(Player player, int slot) {
        switch (slot) {
            case 38 -> {
                clickSound(player);
                openPartyColorPicker(player);
            }
            case 40 -> {
                clickSound(player);
                openPartyMenu(player);
            }
            case 42 -> {
                clickSound(player);
                plugin.getMenuGuiManager().openGroupCamerasList(player);
            }
        }
    }

    // ==================== HELPERS ====================

    private boolean checkEnabled(Player player) {
        if (!isAvailable()) {
            boolean zh = isZh(player);
            player.sendMessage(parse(zh
                    ? "<#fca5a5>✦ 技能系统当前未启用。</#fca5a5>"
                    : "<#fca5a5>✦ The Skills system is not currently enabled on this server.</#fca5a5>"));
            return false;
        }
        return true;
    }

    private boolean isZh(Player player) {
        return "zh".equalsIgnoreCase(plugin.getMessageManager().resolveLanguage(player));
    }

    private String escape(String text) {
        return plugin.getMessageManager().escapeTags(text);
    }

    private Component parse(String raw) {
        return plugin.getMessageManager().parse(raw)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private void clickSound(Player player) {
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.75f, 1.1f);
    }

    private void denySound(Player player) {
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
    }

    private void fillDarkGlass(Inventory gui, int size) {
        ItemStack border = createPane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack inner = createPane(Material.GRAY_STAINED_GLASS_PANE);
        int bottomStart = size - 9;
        for (int i = 0; i < size; i++) {
            boolean isBorder = (i < 9) || (i >= bottomStart) || (i % 9 == 0) || (i % 9 == 8);
            gui.setItem(i, isBorder ? border : inner);
        }
    }

    private ItemStack createPane(Material mat) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.empty());
        item.setItemMeta(meta);
        return item;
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

    private ItemStack buildPlayerHead(Player target, String nameRaw, List<String> loreRaw) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        if (meta != null) {
            try {
                meta.setPlayerProfile(target.getPlayerProfile());
            } catch (Throwable ignored) {
                meta.setOwningPlayer(target);
            }
            meta.displayName(parse(nameRaw));
            List<Component> lore = new ArrayList<>(loreRaw.size());
            for (String line : loreRaw) {
                lore.add(line.isEmpty() ? Component.empty() : parse(line));
            }
            meta.lore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildOfflineHead(UUID uuid, String playerName, String nameRaw, List<String> loreRaw) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        if (meta != null) {
            try {
                Player online = uuid != null ? Bukkit.getPlayer(uuid) : Bukkit.getPlayerExact(playerName);
                if (online != null && online.isOnline()) {
                    meta.setPlayerProfile(online.getPlayerProfile());
                } else {
                    OfflinePlayer op = uuid != null ? Bukkit.getOfflinePlayer(uuid) : Bukkit.getOfflinePlayerIfCached(playerName);
                    if (op != null) {
                        meta.setOwningPlayer(op);
                    }
                }
            } catch (Throwable ignored) {
            }
            meta.displayName(parse(nameRaw));
            List<Component> lore = new ArrayList<>(loreRaw.size());
            for (String line : loreRaw) {
                lore.add(line.isEmpty() ? Component.empty() : parse(line));
            }
            meta.lore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildBackButton(boolean zh, boolean toSkills) {
        String label = toSkills
                ? (zh ? "<#fde68a>◀ 返回技能总览</#fde68a>" : "<#fde68a>◀ " + sc("Back to Skill Overview") + "</#fde68a>")
                : (zh ? "<#fde68a>◀ 返回 sPhone 主屏</#fde68a>" : "<#fde68a>◀ " + sc("Back to sPhone") + "</#fde68a>");
        return buildItem(Material.ARROW, false, label, Collections.emptyList());
    }

    private static int[] pickCenteredSlots(int count) {
        return switch (count) {
            case 1 -> new int[]{13};
            case 2 -> new int[]{12, 14};
            case 3 -> new int[]{11, 13, 15};
            case 4 -> new int[]{10, 12, 14, 16};
            case 5 -> new int[]{11, 12, 13, 14, 15};
            case 6 -> new int[]{10, 11, 12, 14, 15, 16};
            case 7 -> new int[]{10, 11, 12, 13, 14, 15, 16};
            default -> new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
        };
    }

    private static String fmtNum(int n) {
        return NumberFormat.getIntegerInstance(Locale.US).format(n);
    }

    private static String buildProgressBar(double ratio, int segments) {
        int filled = (int) Math.round(Math.max(0.0, Math.min(1.0, ratio)) * segments);
        StringBuilder sb = new StringBuilder();
        if (filled > 0) {
            sb.append("<#4ade80>").append("▪".repeat(filled)).append("</#4ade80>");
        }
        if (filled < segments) {
            sb.append("<#334155>").append("▪".repeat(segments - filled)).append("</#334155>");
        }
        return sb.toString();
    }

    private static String formatSeconds(int totalSeconds, boolean zh) {
        if (totalSeconds <= 0) {
            return zh ? "就绪" : sc("Ready");
        }
        int mins = totalSeconds / 60;
        int secs = totalSeconds % 60;
        if (mins > 0) {
            return zh ? (mins + "分" + secs + "秒") : (mins + "m " + secs + "s");
        }
        return zh ? (secs + "秒") : (secs + "s");
    }

    private static List<String> wrapText(String text, int maxChars) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> lines = new ArrayList<>();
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

    private static String getCategoryLabel(SkillCategory cat, boolean zh) {
        return switch (cat) {
            case COMBAT -> zh ? "战斗" : "Combat";
            case HARVESTING -> zh ? "采集" : "Harvesting";
            case CRAFTING -> zh ? "制造" : "Crafting";
        };
    }

    static Material getSkillIcon(String skillId) {
        return switch (skillId.toUpperCase(Locale.ROOT)) {
            case "SWORDS" -> Material.IRON_SWORD;
            case "AXES" -> Material.IRON_AXE;
            case "ARCHERY" -> Material.BOW;
            case "ACROBATICS" -> Material.LEATHER_BOOTS;
            case "TAMING" -> Material.BONE;
            case "UNARMED" -> Material.RABBIT_FOOT;
            case "MACES" -> Material.MACE;
            case "TRIDENTS" -> Material.TRIDENT;
            case "CROSSBOWS" -> Material.CROSSBOW;
            case "SPEARS" -> Material.SPECTRAL_ARROW;
            case "WOODCUTTING" -> Material.STONE_AXE;
            case "HERBALISM" -> Material.GOLDEN_HOE;
            case "EXCAVATION" -> Material.IRON_SHOVEL;
            case "MINING" -> Material.IRON_PICKAXE;
            case "FISHING" -> Material.FISHING_ROD;
            case "ALCHEMY" -> Material.BREWING_STAND;
            case "REPAIR" -> Material.ANVIL;
            case "SALVAGE" -> Material.GRINDSTONE;
            case "SMELTING" -> Material.BLAST_FURNACE;
            default -> Material.EXPERIENCE_BOTTLE;
        };
    }

    static String getSkillName(String skillId, boolean zh) {
        return switch (skillId.toUpperCase(Locale.ROOT)) {
            case "MINING" -> zh ? "挖矿" : "Mining";
            case "WOODCUTTING" -> zh ? "伐木" : "Woodcutting";
            case "EXCAVATION" -> zh ? "挖掘" : "Excavation";
            case "HERBALISM" -> zh ? "草药学" : "Herbalism";
            case "FISHING" -> zh ? "钓鱼" : "Fishing";
            case "SWORDS" -> zh ? "剑术" : "Swords";
            case "AXES" -> zh ? "斧术" : "Axes";
            case "ARCHERY" -> zh ? "箭术" : "Archery";
            case "CROSSBOWS" -> zh ? "弩术" : "Crossbows";
            case "TRIDENTS" -> zh ? "三叉戟" : "Tridents";
            case "MACES" -> zh ? "重锤" : "Maces";
            case "SPEARS" -> zh ? "长矛" : "Spears";
            case "UNARMED" -> zh ? "徒手格斗" : "Unarmed";
            case "TAMING" -> zh ? "驯兽" : "Taming";
            case "ACROBATICS" -> zh ? "杂技" : "Acrobatics";
            case "REPAIR" -> zh ? "修理" : "Repair";
            case "SALVAGE" -> zh ? "分解" : "Salvage";
            case "SMELTING" -> zh ? "熔炼" : "Smelting";
            case "ALCHEMY" -> zh ? "炼金" : "Alchemy";
            default -> skillId;
        };
    }

    private static String getSkillDescription(String skillId, boolean zh) {
        return switch (skillId.toUpperCase(Locale.ROOT)) {
            case "SWORDS" -> zh
                    ? "精进剑术以造成流血、反击敌方攻击，并释放锯齿斩击横扫周围目标。"
                    : "Master the blade to inflict bleeding wounds, counter strikes, and unleash Serrated Strikes.";
            case "AXES" -> zh
                    ? "用重斧打出毁灭暴击、击碎敌方护甲耐久，并施放碎颅范围重击。"
                    : "Crush armor durability, trigger critical strikes, and cleave foes with Skull Splitter.";
            case "ARCHERY" -> zh
                    ? "提升弓箭伤害与命中晕眩效果，并可从敌人身上回收射出的箭矢。"
                    : "Deal higher bow damage, daze opponents from afar, and recover fired arrows.";
            case "ACROBATICS" -> zh
                    ? "翻滚大幅减免摔落伤害，并在战斗中有概率灵巧闪避敌人的攻击。"
                    : "Roll on landing to negate fall damage and gracefully dodge incoming attacks.";
            case "TAMING" -> zh
                    ? "强化驯服的狼与伙伴，赋予利爪、流血、抗炸、防火及野外召唤能力。"
                    : "Empower tamed wolves with sharper claws, gore, blast resistance, and Call of the Wild.";
            case "UNARMED" -> zh
                    ? "空手施展徒手暴击、格挡箭矢、缴械敌人，并开启狂暴瞬间粉碎方块。"
                    : "Fight bare-handed to deflect arrows, disarm foes, boost punch damage, and trigger Berserk.";
            case "MACES" -> zh
                    ? "强化重锤猛击威力，赋予粉碎与致残效果（本服仅限 PvE 生效）。"
                    : "Amplify heavy Mace smashes with Crush and Cripple bonuses against mobs.";
            case "TRIDENTS" -> zh
                    ? "精进三叉戟近战与投掷技巧，解锁强力穿刺与突破伤害上限。"
                    : "Harness the trident for amplified Impale strikes and higher damage limit breaks.";
            case "CROSSBOWS" -> zh
                    ? "强化弩矢穿透、弹射花式射击与蓄力强击，提升中远距离压制力。"
                    : "Unlock powered bolts, ricocheting Trick Shots, and boosted crossbow damage.";
            case "SPEARS" -> zh
                    ? "运用长矛冲刺动能与专精技法，在中距离战斗中打出更高爆发。"
                    : "Build momentum and spear mastery for sweeping reach and burst combat damage.";
            case "WOODCUTTING" -> zh
                    ? "砍树享额外原木双倍掉落、瞬间吹散树叶，并开启砍树大师一键伐倒大树。"
                    : "Harvest bonus logs, clear leaves instantly, and fell entire trees with Tree Feller.";
            case "HERBALISM" -> zh
                    ? "丰收双倍农作物、自动补种绿拇指、食物额外回饱食，并开启绿色大地。"
                    : "Reap double crops, auto-replant with Green Thumb, and trigger Green Terra.";
            case "EXCAVATION" -> zh
                    ? "挖掘泥土沙砾时发现稀有考古宝藏，并可启动钻头破坏极速清场。"
                    : "Unearth rare archaeology treasures while digging and clear fast with Giga Drill.";
            case "MINING" -> zh
                    ? "采矿触发双倍矿石与富矿脉、TNT 爆破采矿，并开启超级破坏者极速挖矿。"
                    : "Gain double ore drops, Blast Mining with TNT, and rapid mining using Super Breaker.";
            case "FISHING" -> zh
                    ? "大幅提升垂钓速度、钓获稀有附魔宝藏，甚至可用鱼竿震落怪物战利品。"
                    : "Reel in rare enchanted treasures faster, fish through ice, and shake loot off mobs.";
            case "ALCHEMY" -> zh
                    ? "大幅加速酿造台炼药速度，并解锁隐藏的进阶药水配方。"
                    : "Brew potions dramatically faster with Catalysis and unlock secret concoctions.";
            case "REPAIR" -> zh
                    ? "手持受损装备右键放置的铁块即可修理，并有概率保留附魔甚至超级修复。"
                    : "Right-click a placed Iron Block with worn gear to repair it and preserve enchants.";
            case "SALVAGE" -> zh
                    ? "手持装备右键放置的金块即可回收基础材料，并有概率提取附魔书。"
                    : "Use a placed Gold Block as a recycler to convert worn equipment back into materials.";
            case "SMELTING" -> zh
                    ? "提升熔炉燃料效率、触发双倍出锭，并大幅增加烧炼获得的经验值。"
                    : "Extend furnace fuel burn time, trigger double outputs, and earn bonus smelting XP.";
            default -> "";
        };
    }

    private static String getAbilityLabel(String abilityId, boolean zh) {
        return switch (abilityId.toUpperCase(Locale.ROOT)) {
            case "SUPER_BREAKER" -> zh ? "超级破坏者" : "Super Breaker";
            case "BLAST_MINING" -> zh ? "爆破采矿" : "Blast Mining";
            case "TREE_FELLER" -> zh ? "砍树大师" : "Tree Feller";
            case "GIGA_DRILL_BREAKER" -> zh ? "钻头破坏" : "Giga Drill";
            case "GREEN_TERRA" -> zh ? "绿色大地" : "Green Terra";
            case "SERRATED_STRIKES" -> zh ? "锯齿斩击" : "Serrated Strikes";
            case "SKULL_SPLITTER" -> zh ? "碎颅打击" : "Skull Splitter";
            case "BERSERK" -> zh ? "狂暴" : "Berserk";
            case "EXPLOSIVE_SHOT" -> zh ? "爆裂射击" : "Explosive Shot";
            case "SUPER_SHOTGUN" -> zh ? "超级散射" : "Super Shotgun";
            case "TRIDENTS_SUPER_ABILITY" -> zh ? "三叉戟大招" : "Trident Surge";
            case "MACES_SUPER_ABILITY" -> zh ? "重锤大招" : "Mace Smash";
            case "SPEARS_SUPER_ABILITY" -> zh ? "长矛大招" : "Spear Thrust";
            default -> abilityId.replace('_', ' ');
        };
    }

    private static final class SkillsHolder implements InventoryHolder {
        private final Page page;
        private final String context;
        private final boolean confirmFlag;
        private final boolean returnToHub;
        private final List<String> listData;
        private final Map<Integer, String> slotData;
        private final int pageIndex;
        private final PartySortMode sortMode;
        private final Runnable backAction;
        private final Map<Integer, UUID> slotUuids;

        private SkillsHolder(Page page, String context, boolean confirmFlag, boolean returnToHub,
                             List<String> listData, Map<Integer, String> slotData) {
            this(page, context, confirmFlag, returnToHub, listData, slotData, 0, PartySortMode.TOTAL_POWER, null, Collections.emptyMap());
        }

        private SkillsHolder(Page page, String context, boolean confirmFlag, boolean returnToHub,
                             List<String> listData, Map<Integer, String> slotData,
                             int pageIndex, PartySortMode sortMode, Runnable backAction, Map<Integer, UUID> slotUuids) {
            this.page = page;
            this.context = context;
            this.confirmFlag = confirmFlag;
            this.returnToHub = returnToHub;
            this.listData = listData != null ? listData : Collections.emptyList();
            this.slotData = slotData != null ? slotData : Collections.emptyMap();
            this.pageIndex = pageIndex;
            this.sortMode = sortMode != null ? sortMode : PartySortMode.TOTAL_POWER;
            this.backAction = backAction;
            this.slotUuids = slotUuids != null ? slotUuids : Collections.emptyMap();
        }

        private Page page() { return page; }
        private String context() { return context; }
        private boolean confirmFlag() { return confirmFlag; }
        private boolean returnToHub() { return returnToHub; }
        private List<String> listData() { return listData; }
        private Map<Integer, String> slotData() { return slotData; }
        private int pageIndex() { return pageIndex; }
        private PartySortMode sortMode() { return sortMode; }
        private Runnable backAction() { return backAction; }
        private Map<Integer, UUID> slotUuids() { return slotUuids; }

        @Override
        public @NotNull Inventory getInventory() {
            return Bukkit.createInventory(this, 54);
        }
    }
}
