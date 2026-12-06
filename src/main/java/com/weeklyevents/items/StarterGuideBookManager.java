package com.weeklyevents.items;

import com.weeklyevents.ShiftsPlugin;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class StarterGuideBookManager {
    private final ShiftsPlugin plugin;
    private final NamespacedKey guideBookKey;

    public StarterGuideBookManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.guideBookKey = new NamespacedKey(plugin, "starter_guide_book");
    }

    public boolean isGuideBook(ItemStack item) {
        if (item == null || item.getType() != Material.WRITTEN_BOOK || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(guideBookKey, PersistentDataType.BYTE);
    }

    public ItemStack createGuideBook(String lang) {
        boolean zh = "zh".equalsIgnoreCase(lang);
        var msg = plugin.getMessageManager();

        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        if (meta == null) {
            return book;
        }

        String titlePlain = zh ? "Shifts 新手指南" : "Shifts Guide";
        meta.title(Component.text(titlePlain));
        meta.author(Component.text(plugin.getConfigManager().getServerName()));
        meta.setGeneration(BookMeta.Generation.ORIGINAL);
        meta.displayName(msg.parse(zh
                ? "<gradient:#fbbf24:#f59e0b><bold>✦ Shifts 新手指南</bold></gradient>"
                : "<gradient:#fbbf24:#f59e0b><bold>✦ Shifts Guide</bold></gradient>"));
        meta.lore(List.of(
                msg.parse(zh
                        ? "<#cbd5e1>右键翻阅服务器规则与玩法说明</#cbd5e1>"
                        : "<#cbd5e1>Right-click to read server rules & features</#cbd5e1>"),
                msg.parse(zh
                        ? "<#64748b>随时输入 /e guide 直接打开阅读</#64748b>"
                        : "<#64748b>Use /e guide anytime to open this guide</#64748b>")
        ));
        meta.getPersistentDataContainer().set(guideBookKey, PersistentDataType.BYTE, (byte) 1);

        List<String> rawPages = zh ? buildZhPages() : buildEnPages();
        List<Component> pages = new ArrayList<>(rawPages.size());
        for (String raw : rawPages) {
            pages.add(msg.parse(raw));
        }
        meta.pages(pages);
        book.setItemMeta(meta);
        return book;
    }

    public void giveOnFirstJoin(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        UUID uuid = player.getUniqueId();
        if (plugin.getDataManager().hasReceivedStarterBook(uuid)) {
            return;
        }
        plugin.getDataManager().setReceivedStarterBook(uuid, true);
        plugin.getDataManager().save();

        String lang = plugin.getMessageManager().resolveLanguage(player);
        giveOrReplaceBook(player, createGuideBook(lang));
        plugin.getMessageManager().send(player, "guide.first-join");
    }

    public void handleGuideCommand(Player player) {
        if (player == null) {
            return;
        }
        String lang = plugin.getMessageManager().resolveLanguage(player);
        player.openBook(createGuideBook(lang));
    }

    /**
     * Updates any existing Starter Guide book already in the player's inventory to their current language.
     */
    public void refreshBookInInventory(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PlayerInventory inv = player.getInventory();
        ItemStack updated = null;
        for (int i = 0; i < inv.getSize(); i++) {
            if (isGuideBook(inv.getItem(i))) {
                if (updated == null) {
                    updated = createGuideBook(plugin.getMessageManager().resolveLanguage(player));
                }
                inv.setItem(i, updated.clone());
            }
        }
    }

    /**
     * Replaces an existing guide book in the player's inventory if present; otherwise adds it
     * (dropping cleanly at the player's feet if their inventory is full).
     *
     * @return true if an existing guide book was replaced in-place
     */
    private boolean giveOrReplaceBook(Player player, ItemStack book) {
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack slot = inv.getItem(i);
            if (isGuideBook(slot)) {
                inv.setItem(i, book);
                return true;
            }
        }
        Map<Integer, ItemStack> overflow = inv.addItem(book);
        if (!overflow.isEmpty()) {
            for (ItemStack extra : overflow.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), extra);
            }
        }
        return false;
    }

    private static final String DIVIDER = "<#cbd5e1><strikethrough>                        </strikethrough></#cbd5e1>";

    private List<String> buildEnPages() {
        return List.of(
                // Page 1 — Welcome & Basic Rules
                """
                <#b45309><bold>✦ Shifts Guide</bold></#b45309>
                """ + DIVIDER + """
                <#475569>Survival SMP with fun
                daily twists, skills,
                and base protection.</#475569>

                <#b91c1c><bold>▪ Keep It Fair</bold></#b91c1c>
                <#1e293b>• No hacks or X-Ray
                • No bug abuse
                • No combat logging</#1e293b>

                <click:run_command:'/e'><hover:show_text:'<#fde68a>Click to open your sPhone (/e)</#fde68a>'><#1d4ed8><bold>[▸ Open sPhone (/e)]</bold></#1d4ed8></hover></click>""",

                // Page 2 — New Player Shield & Daily Events
                """
                <#15803d><bold>▪ New Player Shield</bold></#15803d>
                <#334155>No PvP for your first
                30 min (ends if you
                raid a base).</#334155>
                """ + DIVIDER + """
                <#b45309><bold>▪ Daily Events</bold></#b45309>
                <#1e293b>Every day at 00:00, 2-3
                twists run for 24h:
                fast tree cutting,
                vein mining, 2x XP,
                extra loot & more!</#1e293b>

                <click:run_command:'/e event'><hover:show_text:'<#7dd3fc>Click to see all 28 Daily Events</#7dd3fc>'><#1d4ed8><bold>[▸ All 28 Events]</bold></#1d4ed8></hover></click>""",

                // Page 3 — Fair PvP & Save Your Gear
                """
                <#b45309><bold>▪ Fair PvP</bold></#b45309>
                """ + DIVIDER + """
                <#334155>Blocked vs players:</#334155>
                <#1e293b>• <bold>Maces</bold> (mobs only)
                • <bold>End Crystals</bold>
                • <bold>Respawn Anchors</bold></#1e293b>

                <#b45309><bold>▪ Save Your Gear</bold></#b45309>
                <#334155>Carry a Death Token
                to keep ALL items &
                XP on death! (Chests
                or craftable.)</#334155>
                <click:run_command:'/e recipe'><hover:show_text:'<#fde68a>Open the Death Safe Token recipe</#fde68a>'><#1d4ed8><bold>[▸ Token Recipe]</bold></#1d4ed8></hover></click>""",

                // Page 4 — Protect Your Base
                """
                <#b45309><bold>▪ Protect a Base</bold></#b45309>
                """ + DIVIDER + """
                <#1e293b>1. Make/join a team:
                 <click:run_command:'/e party'><hover:show_text:'<#7dd3fc>Click to open the Party menu</#7dd3fc>'><#1d4ed8>[▸ Party Menu]</#1d4ed8></hover></click>
                 <#475569>(Solo? 1-man team!)</#475569>
                2. Craft a Camera:
                 <click:run_command:'/e cam recipe'><hover:show_text:'<#fde68a>Open the Camera recipe</#fde68a>'><#1d4ed8>[▸ Cam Recipe]</#1d4ed8></hover></click>
                3. Place at your base
                   to guard the area!</#1e293b>

                <#475569>5-20/you • 30-300/team</#475569>""",

                // Page 5 — Base Protection Tips
                """
                <#b45309><bold>▪ Base Protection</bold></#b45309>
                """ + DIVIDER + """
                <#334155>Cameras lock doors &
                chests, armor walls
                (doors > obsidian!),
                and trap raiders:</#334155>

                <#1e293b>• <bold>Lv.2:</bold> Spotlight Glow
                • <bold>Lv.3:</bold> Blind + Fatigue
                • <bold>Lv.4:</bold> Lockdown + Siren
                <bold>Sneak + R-Click</bold> to menu</#1e293b>

                <#475569>Still raidable! Leaving breaks cams.</#475569>""",

                // Page 6 — Skills & Perks
                """
                <#b45309><bold>▪ Skills & Perks</bold></#b45309>
                """ + DIVIDER + """
                <#334155>Mine, fight, fish &
                farm to level up 19
                skills & cool perks!</#334155>

                <#1e293b>• <bold>Iron Block:</bold> R-Click
                  to repair worn gear
                • <bold>Gold Block:</bold> R-Click
                  to recycle old gear</#1e293b>

                <click:run_command:'/e skills'><hover:show_text:'<#86efac>Open all 19 Skills & Abilities</#86efac>'><#1d4ed8><bold>[▸ Skills Menu]</bold></#1d4ed8></hover></click>
                <click:run_command:'/e top'><hover:show_text:'<#fde68a>View top server players</#fde68a>'><#1d4ed8><bold>[▸ Leaderboards]</bold></#1d4ed8></hover></click>""",

                // Page 7 — Live Map, Discord & Voice
                ("""
                <#b45309><bold>▪ Map & Discord</bold></#b45309>
                """ + DIVIDER + """
                <#334155>3D Live World Map:</#334155>
                <click:open_url:'%s'><hover:show_text:'<#7dd3fc>Open %s</#7dd3fc>'><#1d4ed8><underlined>%s</underlined></#1d4ed8></hover></click>
                <#475569>(Hidden if sneaking
                or underground!)</#475569>

                <#334155>Link Discord to get
                offline raid alerts:</#334155>
                <click:open_url:'%s'><hover:show_text:'<#7dd3fc>Join Discord & DM bot to link</#7dd3fc>'><#1d4ed8><underlined>%s</underlined></#1d4ed8></hover></click>

                <#1e293b>• Voice Mod Required
                • Custom music discs</#1e293b>""").formatted(
                        plugin.getConfigManager().getMapUrl().replace("'", ""),
                        plugin.getConfigManager().getMapUrl().replace("'", ""),
                        plugin.getConfigManager().getMapDisplayHost(),
                        plugin.getConfigManager().getDiscordInviteUrl().replace("'", ""),
                        plugin.getConfigManager().getDiscordDisplayHost()
                ),

                // Page 8 — Handy Menus
                """
                <#b45309><bold>▪ Handy Menus</bold></#b45309>
                """ + DIVIDER + """
                <#475569>Click any line below:</#475569>
                <click:run_command:'/e'><#1d4ed8><bold>/e</bold></#1d4ed8></click> <#334155>- Open sPhone</#334155>
                <click:run_command:'/e skills'><#1d4ed8>/e skills</#1d4ed8></click> <#334155>- Skills</#334155>
                <click:run_command:'/e party'><#1d4ed8>/e party</#1d4ed8></click> <#334155>- Your Team</#334155>
                <click:run_command:'/e top'><#1d4ed8>/e top</#1d4ed8></click> <#334155>- Top Ranks</#334155>
                <click:run_command:'/e cam'><#1d4ed8>/e cam</#1d4ed8></click> <#334155>- Base Cams</#334155>
                <click:run_command:'/e event'><#1d4ed8>/e event</#1d4ed8></click> <#334155>- Events</#334155>
                <click:run_command:'/e lang'><#1d4ed8>/e lang</#1d4ed8></click> <#334155>- Language</#334155>
                <click:run_command:'/e guide'><#1d4ed8>/e guide</#1d4ed8></click> <#334155>- This Book</#334155>

                <#475569>Everything is in /e!</#475569>"""
        );
    }

    private List<String> buildZhPages() {
        return List.of(
                // Page 1 — 欢迎与基本规则
                """
                <#b45309><bold>✦ 欢迎来到 Shifts！</bold></#b45309>
                """ + DIVIDER + """
                <#475569>原味+生存服：每日趣味
                活动、技能成长与基地保护</#475569>

                <#b91c1c><bold>▪ 服务器基本规则</bold></#b91c1c>
                <#1e293b>• 禁止开挂与矿透
                • 禁止利用任何漏洞
                • 禁止战斗中强退</#1e293b>

                <click:run_command:'/e'><hover:show_text:'<#fde68a>点击打开你的 sPhone (/e)</#fde68a>'><#1d4ed8><bold>[▸ 打开 sPhone (/e)]</bold></#1d4ed8></hover></click>""",

                // Page 2 — 新手保护与每日活动
                """
                <#15803d><bold>▪ 30分钟新手保护</bold></#15803d>
                <#334155>刚进服前30分钟免受PvP
                （偷袭他人基地会解除）。</#334155>
                """ + DIVIDER + """
                <#b45309><bold>▪ 每日趣味活动</bold></#b45309>
                <#1e293b>每天 00:00 自动开启，
                随机触发 2-3 种好玩加成：
                一键砍树、连锁挖矿、
                双倍经验、搬刷怪笼等！</#1e293b>

                <click:run_command:'/e event'><hover:show_text:'<#7dd3fc>点击查看全部 28 种每日活动</#7dd3fc>'><#1d4ed8><bold>[▸ 查看全部28种活动]</bold></#1d4ed8></hover></click>""",

                // Page 3 — 公平对战与死亡保物品
                """
                <#b45309><bold>▪ 公平 PvP 规则</bold></#b45309>
                """ + DIVIDER + """
                <#334155>为保证对战乐趣，禁止：</#334155>
                <#1e293b>• <bold>重锤</bold>打人（仅限打怪）
                • <bold>水晶与重生锚</bold>炸人</#1e293b>

                <#b45309><bold>▪ 死亡保物品（免死牌）</bold></#b45309>
                <#334155>带在背包里，死亡自动
                保住全部物品和经验！
                遗迹宝箱掉落或可合成。</#334155>

                <click:run_command:'/e recipe'><hover:show_text:'<#fde68a>查看免死金牌合成配方</#fde68a>'><#1d4ed8><bold>[▸ 查看合成配方]</bold></#1d4ed8></hover></click>""",

                // Page 4 — 保护你的基地
                """
                <#b45309><bold>▪ 保护你的基地</bold></#b45309>
                """ + DIVIDER + """
                <#1e293b>1. 创建或加入队伍：
                 <click:run_command:'/e party'><hover:show_text:'<#7dd3fc>点击打开队伍菜单</#7dd3fc>'><#1d4ed8>[▸ 打开队伍菜单]</#1d4ed8></hover></click>
                 <#475569>（独狼建1人小队即可）</#475569>
                2. 合成监控摄像头：
                 <click:run_command:'/e cam recipe'><hover:show_text:'<#fde68a>查看监控摄像头合成配方</#fde68a>'><#1d4ed8>[▸ 摄像头配方]</#1d4ed8></hover></click>
                3. 放在基地里即可保护！</#1e293b>

                <#475569>每人5-20个 • 每队30-300个</#475569>""",

                // Page 5 — 基地保护小贴士
                """
                <#b45309><bold>▪ 基地保护与防御</bold></#b45309>
                """ + DIVIDER + """
                <#334155>摄像头锁定容器与大门
                (大门耐久高于黑曜石)，
                升级解锁防入侵陷阱:</#334155>

                <#1e293b>• <bold>Lv.2:</bold> 探照灯发光标记
                • <bold>Lv.3:</bold> 失明+挖掘疲劳
                • <bold>Lv.4:</bold> 堡垒封锁+警报
                <bold>潜行+右键</bold>打开面板</#1e293b>

                <#475569>仍可攻破 • 退队会拆毁监控</#475569>""",

                // Page 6 — 升级技能与实用技巧
                """
                <#b45309><bold>▪ 技能与专属能力</bold></#b45309>
                """ + DIVIDER + """
                <#334155>挖矿、战斗、钓鱼、种田
                都能升级 19 项技能，
                解锁强力被动与大招！</#334155>

                <#1e293b>• <bold>铁块：</bold>手持装备右键修理
                • <bold>金块：</bold>手持装备右键分解</#1e293b>

                <click:run_command:'/e skills'><hover:show_text:'<#86efac>打开全部 19 项技能与能力</#86efac>'><#1d4ed8><bold>[▸ 打开技能总览]</bold></#1d4ed8></hover></click>
                <click:run_command:'/e top'><hover:show_text:'<#fde68a>查看全服排行榜</#fde68a>'><#1d4ed8><bold>[▸ 查看全服排行]</bold></#1d4ed8></hover></click>""",

                // Page 7 — 地图、社区与语音
                ("""
                <#b45309><bold>▪ 地图、社区与语音</bold></#b45309>
                """ + DIVIDER + """
                <#334155>实时 3D 网页地图：</#334155>
                <click:open_url:'%s'><hover:show_text:'<#7dd3fc>打开 %s</#7dd3fc>'><#1d4ed8><underlined>%s</underlined></#1d4ed8></hover></click>
                <#475569>（潜行或在地下会隐身！）</#475569>

                <#334155>绑定Discord收离线警报:</#334155>
                <click:open_url:'%s'><hover:show_text:'<#7dd3fc>加入 Discord 私信机器人绑定</#7dd3fc>'><#1d4ed8><underlined>%s</underlined></#1d4ed8></hover></click>

                <#1e293b>• 语音模组（进服必装）
                • 支持自定义音乐唱片</#1e293b>""").formatted(
                        plugin.getConfigManager().getMapUrl().replace("'", ""),
                        plugin.getConfigManager().getMapUrl().replace("'", ""),
                        plugin.getConfigManager().getMapDisplayHost(),
                        plugin.getConfigManager().getDiscordInviteUrl().replace("'", ""),
                        plugin.getConfigManager().getDiscordDisplayHost()
                ),

                // Page 8 — 常用快捷菜单
                """
                <#b45309><bold>▪ 常用快捷菜单</bold></#b45309>
                """ + DIVIDER + """
                <#475569>点击下方即可直接打开：</#475569>
                <click:run_command:'/e'><#1d4ed8><bold>/e</bold></#1d4ed8></click> <#334155>- 打开 sPhone</#334155>
                <click:run_command:'/e skills'><#1d4ed8>/e skills</#1d4ed8></click> <#334155>- 技能总览</#334155>
                <click:run_command:'/e party'><#1d4ed8>/e party</#1d4ed8></click> <#334155>- 我的队伍</#334155>
                <click:run_command:'/e top'><#1d4ed8>/e top</#1d4ed8></click> <#334155>- 全服排行</#334155>
                <click:run_command:'/e cam'><#1d4ed8>/e cam</#1d4ed8></click> <#334155>- 基地监控</#334155>
                <click:run_command:'/e event'><#1d4ed8>/e event</#1d4ed8></click> <#334155>- 每日活动</#334155>
                <click:run_command:'/e lang'><#1d4ed8>/e lang</#1d4ed8></click> <#334155>- 切换语言</#334155>
                <click:run_command:'/e guide'><#1d4ed8>/e guide</#1d4ed8></click> <#334155>- 再次阅读</#334155>

                <#475569>所有功能都在 /e 里！</#475569>"""
        );
    }
}
