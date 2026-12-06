package com.weeklyevents.party;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.hooks.McMmoPartyHelper;
import com.weeklyevents.i18n.MessageManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Central manager for:
 * 1. Party Tag Colors (9 base colors at Lv.1, 5 prestige solids at Lv.5-25,
 *    5 prestige gradients at Lv.30-80, plus custom #RRGGBB hex at Lv.20+)
 *    rendered safely across Global Chat, Tab List, Territory HUD, sPhone GUIs & Placeholders.
 * 2. Party Level Benefits — progressive Security Camera / chunk limits scaling from
 *    5/player & 30/party (Lv.1) -> 10/player & 160/party (Lv.30) -> 20/player & 300/party (Lv.80).
 */
public class PartyStyleManager {
    private static final TextColor BRACKET_COLOR = TextColor.color(0x64748B);
    private static final String DEFAULT_COLOR_ID = "sky";
    private static final Pattern HEX_PATTERN = Pattern.compile("^#?[0-9a-fA-F]{6}$");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    public record TagColorPreset(
            String id,
            String nameEn,
            String nameZh,
            Material icon,
            int requiredLevel,
            String primaryHex,
            String miniMessageOpenTag,
            String miniMessageCloseTag,
            boolean gradient
    ) {
        public String name(boolean zh) {
            return zh ? nameZh : nameEn;
        }
    }

    public record PartyLevelTier(
            int level,
            int maxPerPlayer,
            int maxPerGroup
    ) {
    }

    private static final List<TagColorPreset> PRESETS = List.of(
            // Base colors (Party Lv.1 — immediately unlocked!)
            solid("sky", "Sky Blue", "天空蓝", Material.LIGHT_BLUE_DYE, 1, "#7DD3FC"),
            solid("mint", "Mint Green", "薄荷绿", Material.LIME_DYE, 1, "#86EFAC"),
            solid("aqua", "Aqua", "碧海青", Material.CYAN_DYE, 1, "#2DD4BF"),
            solid("yellow", "Soft Yellow", "暖阳黄", Material.YELLOW_DYE, 1, "#FDE68A"),
            solid("coral", "Coral Red", "珊瑚红", Material.RED_DYE, 1, "#FCA5A5"),
            solid("orange", "Sunset Orange", "活力橙", Material.ORANGE_DYE, 1, "#FB923C"),
            solid("pink", "Blossom Pink", "樱花粉", Material.PINK_DYE, 1, "#F9A8D4"),
            solid("lavender", "Lavender", "薰衣草紫", Material.PURPLE_DYE, 1, "#C084FC"),
            solid("silver", "Silver White", "银白色", Material.WHITE_DYE, 1, "#E2E8F0"),

            // Prestige solid colors (unlocked by Party Level)
            solid("emerald", "Emerald", "翡翠绿", Material.EMERALD, 5, "#34D399"),
            solid("cobalt", "Royal Blue", "皇家蓝", Material.LAPIS_LAZULI, 10, "#60A5FA"),
            solid("crimson", "Crimson", "绯红", Material.REDSTONE, 15, "#F43F5E"),
            solid("gold", "Champion Gold", "冠军金", Material.GOLD_INGOT, 20, "#FBBF24"),
            solid("amethyst", "Royal Amethyst", "紫晶", Material.AMETHYST_SHARD, 25, "#A855F7"),

            // Prestige gradient styles (unlocked at high Party Levels)
            grad("sunset", "Sunset Gradient", "落日渐变", Material.BLAZE_POWDER, 30, "#FB923C", "gradient:#fb923c:#f43f5e"),
            grad("ocean", "Ocean Gradient", "海洋渐变", Material.PRISMARINE_CRYSTALS, 40, "#38BDF8", "gradient:#38bdf8:#34d399"),
            grad("aurora", "Aurora Gradient", "极光渐变", Material.ENDER_PEARL, 50, "#C084FC", "gradient:#c084fc:#38bdf8"),
            grad("royal", "Royal Gold", "皇金渐变", Material.NETHER_STAR, 65, "#FDE047", "gradient:#fde047:#f59e0b"),
            grad("prism", "Prism Rainbow", "棱镜彩虹", Material.ECHO_SHARD, 80, "#F43F5E", "gradient:#f43f5e:#fbbf24:#34d399:#38bdf8:#c084fc")
    );

    private static final Map<String, TagColorPreset> PRESET_BY_ID;
    static {
        Map<String, TagColorPreset> map = new LinkedHashMap<>();
        for (TagColorPreset p : PRESETS) {
            map.put(p.id(), p);
        }
        PRESET_BY_ID = Collections.unmodifiableMap(map);
    }

    private static TagColorPreset solid(String id, String en, String zh, Material icon, int reqLvl, String hex) {
        String lower = hex.toLowerCase(Locale.ROOT);
        return new TagColorPreset(id, en, zh, icon, reqLvl, lower, "<" + lower + ">", "</" + lower + ">", false);
    }

    private static TagColorPreset grad(String id, String en, String zh, Material icon, int reqLvl, String previewHex, String gradTag) {
        return new TagColorPreset(id, en, zh, icon, reqLvl, previewHex.toLowerCase(Locale.ROOT), "<" + gradTag + ">", "</gradient>", true);
    }

    private final ShiftsPlugin plugin;
    private volatile List<PartyLevelTier> cachedTiers = List.of();

    public PartyStyleManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        this.cachedTiers = plugin.getConfigManager().getPartyBenefitTiers();
        refreshTablistForAll();
    }

    // ==================== TAG COLOR CATALOG & STORAGE ====================

    public List<TagColorPreset> getAllPresets() {
        return PRESETS;
    }

    public TagColorPreset getPreset(String id) {
        if (id == null || id.isBlank()) {
            return PRESET_BY_ID.get(DEFAULT_COLOR_ID);
        }
        return PRESET_BY_ID.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public TagColorPreset getDefaultPreset() {
        return PRESET_BY_ID.get(DEFAULT_COLOR_ID);
    }

    public static String normalizeHex(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (!HEX_PATTERN.matcher(trimmed).matches()) {
            return null;
        }
        String digits = trimmed.startsWith("#") ? trimmed.substring(1) : trimmed;
        return "#" + digits.toLowerCase(Locale.ROOT);
    }

    public String getSavedColorSpec(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return DEFAULT_COLOR_ID;
        }
        String saved = plugin.getDataManager().getPartyTagColor(partyName);
        if (saved == null || saved.isBlank()) {
            return DEFAULT_COLOR_ID;
        }
        if (PRESET_BY_ID.containsKey(saved.toLowerCase(Locale.ROOT))) {
            return saved.toLowerCase(Locale.ROOT);
        }
        String hex = normalizeHex(saved);
        return hex != null ? hex : DEFAULT_COLOR_ID;
    }

    public String describeCurrentColor(String partyName, boolean zh) {
        String spec = getSavedColorSpec(partyName);
        TagColorPreset preset = PRESET_BY_ID.get(spec);
        if (preset != null) {
            return preset.miniMessageOpenTag() + preset.name(zh) + preset.miniMessageCloseTag();
        }
        String hex = normalizeHex(spec);
        if (hex != null) {
            return "<" + hex + ">" + hex.toUpperCase(Locale.ROOT) + "</" + hex + ">";
        }
        TagColorPreset def = getDefaultPreset();
        return def.miniMessageOpenTag() + def.name(zh) + def.miniMessageCloseTag();
    }

    public String getPrimaryHexForParty(String partyName) {
        String spec = getSavedColorSpec(partyName);
        TagColorPreset preset = PRESET_BY_ID.get(spec);
        if (preset != null) {
            return preset.primaryHex();
        }
        String hex = normalizeHex(spec);
        return hex != null ? hex : getDefaultPreset().primaryHex();
    }

    public int getCustomHexUnlockLevel() {
        return plugin.getConfigManager().getPartyCustomHexUnlockLevel();
    }

    public boolean canUsePreset(String partyName, TagColorPreset preset) {
        if (preset == null) return false;
        return getPartyLevel(partyName) >= preset.requiredLevel();
    }

    public boolean canUseCustomHex(String partyName) {
        return getPartyLevel(partyName) >= getCustomHexUnlockLevel();
    }

    /**
     * Validates and applies a preset ID or custom #RRGGBB hex color for the player's party (leader-only).
     */
    public boolean trySetPartyColor(Player actor, String rawInput) {
        MessageManager msg = plugin.getMessageManager();
        if (actor == null) return false;
        String partyName = McMmoPartyHelper.getPartyName(actor);
        if (partyName == null || partyName.isBlank()) {
            msg.send(actor, "party.color-no-party");
            actor.playSound(actor.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (!McMmoPartyHelper.isPartyLeader(actor.getUniqueId(), partyName)) {
            msg.send(actor, "party.color-leader-only");
            actor.playSound(actor.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        if (rawInput == null || rawInput.isBlank()) {
            return false;
        }
        String trimmed = rawInput.trim();
        if (trimmed.equalsIgnoreCase("reset") || trimmed.equalsIgnoreCase("default")) {
            plugin.getDataManager().setPartyTagColor(partyName, null);
            plugin.getDataManager().save();
            refreshTablistForParty(partyName);
            msg.send(actor, "party.color-reset", "{tag}", formatMiniMessageTag(partyName));
            actor.playSound(actor.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.35f);
            return true;
        }

        int partyLevel = getPartyLevel(partyName);
        TagColorPreset preset = PRESET_BY_ID.get(trimmed.toLowerCase(Locale.ROOT));
        if (preset != null) {
            if (partyLevel < preset.requiredLevel()) {
                msg.send(actor, "party.color-locked",
                        "{color}", preset.name("zh".equalsIgnoreCase(msg.resolveLanguage(actor))),
                        "{level}", String.valueOf(preset.requiredLevel()),
                        "{current}", String.valueOf(partyLevel));
                actor.playSound(actor.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                return false;
            }
            plugin.getDataManager().setPartyTagColor(partyName, preset.id());
            plugin.getDataManager().save();
            refreshTablistForParty(partyName);
            broadcastPartyColorUpdated(partyName, actor.getName());
            actor.playSound(actor.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.85f, 1.4f);
            return true;
        }

        String hex = normalizeHex(trimmed);
        if (hex != null) {
            int reqHex = getCustomHexUnlockLevel();
            if (partyLevel < reqHex) {
                msg.send(actor, "party.color-hex-locked",
                        "{level}", String.valueOf(reqHex),
                        "{current}", String.valueOf(partyLevel));
                actor.playSound(actor.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                return false;
            }
            plugin.getDataManager().setPartyTagColor(partyName, hex);
            plugin.getDataManager().save();
            refreshTablistForParty(partyName);
            broadcastPartyColorUpdated(partyName, actor.getName());
            actor.playSound(actor.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.85f, 1.4f);
            return true;
        }

        msg.send(actor, "party.color-invalid");
        actor.playSound(actor.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
        return false;
    }

    private void broadcastPartyColorUpdated(String partyName, String actorName) {
        MessageManager msg = plugin.getMessageManager();
        String tagMm = formatMiniMessageTag(partyName);
        String safeActor = msg.escapeTags(actorName);
        for (Player member : McMmoPartyHelper.getOnlinePartyMembers(partyName)) {
            msg.send(member, "party.color-updated",
                    "{player}", safeActor,
                    "{tag}", tagMm);
        }
    }

    // ==================== SAFE RENDERING (CHAT, TABLIST, HUD, PLACEHOLDERS) ====================

    /**
     * Returns MiniMessage string for the party name styled with its chosen color/gradient.
     * Escapes any MiniMessage tags inside the raw party name to prevent tag injection.
     */
    public String formatMiniMessagePartyName(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return "";
        }
        return formatMiniMessageWithSpec(partyName, getSavedColorSpec(partyName));
    }

    public String formatMiniMessageWithSpec(String text, String colorSpec) {
        String safeText = plugin.getMessageManager().escapeTags(text);
        if (colorSpec != null) {
            TagColorPreset preset = PRESET_BY_ID.get(colorSpec.toLowerCase(Locale.ROOT));
            if (preset != null) {
                return preset.miniMessageOpenTag() + safeText + preset.miniMessageCloseTag();
            }
            String hex = normalizeHex(colorSpec);
            if (hex != null) {
                return "<" + hex + ">" + safeText + "</" + hex + ">";
            }
        }
        TagColorPreset def = getDefaultPreset();
        return def.miniMessageOpenTag() + safeText + def.miniMessageCloseTag();
    }

    public String formatMiniMessageTag(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return "";
        }
        return "<#64748b>[</#64748b>" + formatMiniMessagePartyName(partyName) + "<#64748b>]</#64748b>";
    }

    public String formatMiniMessageTagPreview(String partyName, String colorSpec) {
        return "<#64748b>[</#64748b>" + formatMiniMessageWithSpec(partyName, colorSpec) + "<#64748b>]</#64748b>";
    }

    /**
     * Builds the colored "[PartyName] " Adventure Component for global chat & tablist.
     * Root is Component.empty() so colors never bleed into the player's name or chat body.
     */
    public Component buildChatPrefixComponent(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return Component.empty();
        }
        Component coloredName = plugin.getMessageManager().parse(formatMiniMessagePartyName(partyName));
        return Component.empty()
                .append(Component.text("[", BRACKET_COLOR))
                .append(coloredName)
                .append(Component.text("] ", BRACKET_COLOR));
    }

    public Component buildTagComponent(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return Component.empty();
        }
        Component coloredName = plugin.getMessageManager().parse(formatMiniMessagePartyName(partyName));
        return Component.empty()
                .append(Component.text("[", BRACKET_COLOR))
                .append(coloredName)
                .append(Component.text("]", BRACKET_COLOR));
    }

    public String buildLegacyColoredTag(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return "";
        }
        return LEGACY.serialize(buildTagComponent(partyName));
    }

    public String buildLegacyColoredPrefix(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return "";
        }
        return LEGACY.serialize(buildChatPrefixComponent(partyName));
    }

    public void applyTablistDisplayName(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (!plugin.getConfigManager().isTablistPartyTagEnabled()) {
            player.playerListName(null);
            return;
        }
        String partyName = McMmoPartyHelper.getPartyName(player);
        if (partyName == null || partyName.isBlank()) {
            player.playerListName(null);
            return;
        }
        Component listName = Component.empty()
                .append(buildChatPrefixComponent(partyName))
                .append(Component.text(player.getName(), NamedTextColor.WHITE));
        player.playerListName(listName);
    }

    public void refreshTablistForParty(String partyName) {
        if (partyName == null || partyName.isBlank()) {
            return;
        }
        for (Player member : McMmoPartyHelper.getOnlinePartyMembers(partyName)) {
            applyTablistDisplayName(member);
        }
    }

    public void refreshTablistForAll() {
        for (Player online : Bukkit.getOnlinePlayers()) {
            applyTablistDisplayName(online);
        }
    }

    // ==================== PARTY LEVEL BENEFITS (CAMERA / CHUNK SCALING) ====================

    public int getPartyLevel(String partyName) {
        return Math.max(1, McMmoPartyHelper.getPartyLevel(partyName));
    }

    public List<PartyLevelTier> getAllTiers() {
        return cachedTiers;
    }

    public PartyLevelTier getCurrentTier(int partyLevel) {
        int lvl = Math.max(1, partyLevel);
        PartyLevelTier best = null;
        for (PartyLevelTier tier : cachedTiers) {
            if (tier.level() <= lvl) {
                best = tier;
            } else {
                break;
            }
        }
        if (best != null) {
            return best;
        }
        return new PartyLevelTier(
                1,
                plugin.getConfigManager().getSecurityCameraMaxPerPlayer(),
                plugin.getConfigManager().getSecurityCameraMaxPerGroup()
        );
    }

    public PartyLevelTier getNextTier(int partyLevel) {
        int lvl = Math.max(1, partyLevel);
        for (PartyLevelTier tier : cachedTiers) {
            if (tier.level() > lvl) {
                return tier;
            }
        }
        return null;
    }

    public int getMaxCamerasPerPlayer(String partyName) {
        if (!plugin.getConfigManager().isPartyBenefitsEnabled() || cachedTiers.isEmpty()) {
            return plugin.getConfigManager().getSecurityCameraMaxPerPlayer();
        }
        return Math.max(1, getCurrentTier(getPartyLevel(partyName)).maxPerPlayer());
    }

    public int getMaxCamerasPerGroup(String partyName) {
        if (!plugin.getConfigManager().isPartyBenefitsEnabled() || cachedTiers.isEmpty()) {
            return plugin.getConfigManager().getSecurityCameraMaxPerGroup();
        }
        return Math.max(1, getCurrentTier(getPartyLevel(partyName)).maxPerGroup());
    }

    public int getBaseMaxPerPlayer() {
        if (!plugin.getConfigManager().isPartyBenefitsEnabled() || cachedTiers.isEmpty()) {
            return plugin.getConfigManager().getSecurityCameraMaxPerPlayer();
        }
        return cachedTiers.get(0).maxPerPlayer();
    }

    public int getHighestMaxPerPlayer() {
        if (!plugin.getConfigManager().isPartyBenefitsEnabled() || cachedTiers.isEmpty()) {
            return plugin.getConfigManager().getSecurityCameraMaxPerPlayer();
        }
        return cachedTiers.get(cachedTiers.size() - 1).maxPerPlayer();
    }

    public int getBaseMaxPerGroup() {
        if (!plugin.getConfigManager().isPartyBenefitsEnabled() || cachedTiers.isEmpty()) {
            return plugin.getConfigManager().getSecurityCameraMaxPerGroup();
        }
        return cachedTiers.get(0).maxPerGroup();
    }

    public int getHighestMaxPerGroup() {
        if (!plugin.getConfigManager().isPartyBenefitsEnabled() || cachedTiers.isEmpty()) {
            return plugin.getConfigManager().getSecurityCameraMaxPerGroup();
        }
        return cachedTiers.get(cachedTiers.size() - 1).maxPerGroup();
    }

    public List<TagColorPreset> getPresetsUnlockedAt(int level) {
        List<TagColorPreset> list = new ArrayList<>();
        for (TagColorPreset p : PRESETS) {
            if (p.requiredLevel() == level) {
                list.add(p);
            }
        }
        return list;
    }

    /**
     * Celebrates newly unlocked camera limits and tag colors whenever a party levels up.
     */
    public void handlePartyLevelUp(String partyName, int oldLevel, int newLevel) {
        if (partyName == null || partyName.isBlank() || newLevel <= oldLevel) {
            return;
        }
        PartyLevelTier oldTier = getCurrentTier(oldLevel);
        PartyLevelTier newTier = getCurrentTier(newLevel);
        boolean limitsUp = plugin.getConfigManager().isPartyBenefitsEnabled()
                && (newTier.maxPerPlayer() > oldTier.maxPerPlayer() || newTier.maxPerGroup() > oldTier.maxPerGroup());

        List<TagColorPreset> newColors = new ArrayList<>();
        for (TagColorPreset p : PRESETS) {
            if (p.requiredLevel() > oldLevel && p.requiredLevel() <= newLevel) {
                newColors.add(p);
            }
        }
        int hexReq = getCustomHexUnlockLevel();
        boolean hexUnlocked = oldLevel < hexReq && newLevel >= hexReq;

        if (!limitsUp && newColors.isEmpty() && !hexUnlocked) {
            return;
        }

        MessageManager msg = plugin.getMessageManager();
        String tagMm = formatMiniMessageTag(partyName);
        for (Player member : McMmoPartyHelper.getOnlinePartyMembers(partyName)) {
            boolean zh = "zh".equalsIgnoreCase(msg.resolveLanguage(member));
            msg.send(member, "party.levelup-header",
                    "{tag}", tagMm,
                    "{level}", String.valueOf(newLevel));
            if (limitsUp) {
                msg.send(member, "party.levelup-cameras",
                        "{per_player}", String.valueOf(newTier.maxPerPlayer()),
                        "{per_group}", String.valueOf(newTier.maxPerGroup()));
            }
            if (!newColors.isEmpty()) {
                List<String> colorLabels = new ArrayList<>();
                for (TagColorPreset p : newColors) {
                    colorLabels.add(p.miniMessageOpenTag() + p.name(zh) + p.miniMessageCloseTag());
                }
                msg.send(member, "party.levelup-colors",
                        "{colors}", String.join("<#64748b>, </#64748b>", colorLabels));
            }
            if (hexUnlocked) {
                msg.send(member, "party.levelup-custom-hex");
            }
            member.playSound(member.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.75f, 1.25f);
        }
    }
}
