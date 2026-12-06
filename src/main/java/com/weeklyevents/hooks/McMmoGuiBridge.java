package com.weeklyevents.hooks;

import com.gmail.nossr50.api.ExperienceAPI;
import com.gmail.nossr50.datatypes.chat.ChatChannel;
import com.gmail.nossr50.datatypes.database.PlayerStat;
import com.gmail.nossr50.datatypes.party.Party;
import com.gmail.nossr50.datatypes.party.PartyLeader;
import com.gmail.nossr50.datatypes.party.ShareMode;
import com.gmail.nossr50.datatypes.player.McMMOPlayer;
import com.gmail.nossr50.datatypes.skills.PrimarySkillType;
import com.gmail.nossr50.datatypes.skills.SubSkillType;
import com.gmail.nossr50.datatypes.skills.SuperAbilityType;
import com.gmail.nossr50.mcMMO;
import com.gmail.nossr50.util.player.UserManager;
import com.gmail.nossr50.util.skills.RankUtils;
import com.gmail.nossr50.util.skills.SkillTools;
import com.weeklyevents.ShiftsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Safe bridge isolating all direct mcMMO API calls for the /e Skills, Party, Profile & Leaderboard GUIs.
 * Only invoke methods here after verifying McMmoPartyHelper.isMcMmoEnabled().
 */
public final class McMmoGuiBridge {

    private static final Pattern LEGACY_COLOR_PATTERN = Pattern.compile("(?i)[§&][0-9A-FK-ORX]");
    private static final long RANK_CACHE_TTL_MS = 30_000L;

    public enum SkillCategory {
        COMBAT,
        HARVESTING,
        CRAFTING
    }

    public record SubSkillSnapshot(
            String id,
            String displayNameEn,
            String displayNameZh,
            String descriptionEn,
            String descriptionZh,
            int rank,
            int maxRank,
            int unlockLevel,
            int nextRankLevel,
            boolean unlocked
    ) {
        public String displayName(boolean zh) {
            return (zh && displayNameZh != null && !displayNameZh.isBlank()) ? displayNameZh : displayNameEn;
        }

        public String description(boolean zh) {
            return (zh && descriptionZh != null && !descriptionZh.isBlank()) ? descriptionZh : descriptionEn;
        }
    }

    public record ParentSkillSnapshot(String id, int level) {
    }

    public record SkillSnapshot(
            String id,
            String commandName,
            SkillCategory category,
            int level,
            int xp,
            int xpToNext,
            boolean childSkill,
            String superAbilityId,
            int cooldownSeconds,
            List<ParentSkillSnapshot> parents,
            List<SubSkillSnapshot> abilities
    ) {
        public double progressRatio() {
            if (childSkill) {
                return 1.0;
            }
            if (xpToNext <= 0) {
                return 0.0;
            }
            return Math.max(0.0, Math.min(1.0, (double) xp / (double) xpToNext));
        }
    }

    public record AbilityCooldown(String abilityId, String skillId, int remainingSeconds) {
    }

    public record MemberSnapshot(UUID uuid, String name, boolean leader, boolean online, int powerLevel) {
    }

    public record PartySnapshot(
            String name,
            UUID leaderUuid,
            String leaderName,
            int level,
            float xp,
            int xpToNext,
            String xpPercent,
            boolean locked,
            String allyName,
            String xpShareMode,
            String itemShareMode,
            boolean partyChatOn,
            List<MemberSnapshot> members
    ) {
        public int onlineCount() {
            int count = 0;
            for (MemberSnapshot m : members) {
                if (m.online()) count++;
            }
            return count;
        }
    }

    public record PlayerSnapshot(
            boolean profileLoaded,
            int powerLevel,
            List<SkillSnapshot> skills,
            List<AbilityCooldown> cooldowns,
            PartySnapshot party,
            String pendingPartyInvite,
            String pendingAllianceInvite
    ) {
        public SkillSnapshot findSkill(String skillId) {
            if (skillId == null) return null;
            for (SkillSnapshot s : skills) {
                if (s.id().equalsIgnoreCase(skillId)) {
                    return s;
                }
            }
            return null;
        }
    }

    public record PlayerRanksSnapshot(Integer overallRank, Map<String, Integer> skillRanks, long fetchedAtMs) {
        public static final PlayerRanksSnapshot EMPTY = new PlayerRanksSnapshot(null, Collections.emptyMap(), 0L);

        public boolean isFresh() {
            return fetchedAtMs > 0L && (System.currentTimeMillis() - fetchedAtMs) < RANK_CACHE_TTL_MS;
        }
    }

    public record LeaderboardEntry(int rank, String playerName, int value) {
    }

    public record LeaderboardResult(List<LeaderboardEntry> entries, Integer selfRank) {
    }

    public record PlayerStatsProfile(
            UUID uuid,
            String name,
            boolean online,
            boolean mcmmoLoaded,
            int powerLevel,
            Integer overallRank,
            Map<String, Integer> skillLevels,
            Map<String, Integer> skillRanks,
            String partyName,
            int partyLevel
    ) {
    }

    public enum PartySortMode {
        TOTAL_POWER("Total Power", "队伍总战力"),
        AVG_POWER("Avg Power", "人均战力"),
        PARTY_LEVEL("Party Level", "队伍等级"),
        CLAIMS("Base Claims", "领地数量"),
        MEMBERS("Members", "成员人数"),
        PVP_KILLS("PvP Kills", "击杀玩家");

        private final String en;
        private final String zh;

        PartySortMode(String en, String zh) {
            this.en = en;
            this.zh = zh;
        }

        public String displayName(boolean zhLang) {
            return zhLang ? zh : en;
        }

        public PartySortMode next() {
            PartySortMode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public PartySortMode prev() {
            PartySortMode[] vals = values();
            return vals[(ordinal() - 1 + vals.length) % vals.length];
        }
    }

    public record PartySkillTotal(String skillId, int totalLevel) {
    }

    public record PartyDirectoryEntry(
            String name,
            UUID leaderUuid,
            String leaderName,
            int partyLevel,
            float partyXp,
            int partyXpToNext,
            String partyXpPercent,
            boolean locked,
            String allyName,
            String xpShareMode,
            String itemShareMode,
            int totalPowerLevel,
            int averagePowerLevel,
            int highestMemberPower,
            String mvpName,
            int memberCount,
            int onlineCount,
            int claimCount,
            int maxClaims,
            long totalPlayTicks,
            int totalPlayerKills,
            int totalDeaths,
            int totalMobKills,
            List<PartySkillTotal> topSkills,
            List<MemberSnapshot> members
    ) {
        public double xpProgressRatio() {
            if (partyXpToNext <= 0) {
                return 0.0;
            }
            return Math.max(0.0, Math.min(1.0, (double) partyXp / (double) partyXpToNext));
        }

        public String formatKd() {
            if (totalDeaths <= 0) {
                return String.valueOf(totalPlayerKills);
            }
            return String.format(Locale.ROOT, "%.2f", (double) totalPlayerKills / (double) totalDeaths);
        }
    }

    public record RawPartyMemberInput(
            UUID uuid,
            String name,
            boolean leader,
            boolean online,
            boolean mcmmoLoaded,
            int onlinePowerLevel,
            Map<String, Integer> onlineSkillLevels,
            int playTicks,
            int playerKills,
            int deaths,
            int mobKills
    ) {
    }

    public record RawPartyInput(
            String name,
            UUID leaderUuid,
            String leaderName,
            int partyLevel,
            float partyXp,
            int partyXpToNext,
            String partyXpPercent,
            boolean locked,
            String allyName,
            String xpShareMode,
            String itemShareMode,
            int claimCount,
            int maxClaims,
            List<RawPartyMemberInput> members
    ) {
    }

    private record CachedMemberSkills(int powerLevel, Map<String, Integer> skillLevels, long fetchedAtMs) {
        boolean isFresh() {
            return fetchedAtMs > 0L && (System.currentTimeMillis() - fetchedAtMs) < RANK_CACHE_TTL_MS;
        }
    }

    // Visual grid order matching the 3-row 54-slot Skill Overview layout (7 + 7 + 5 = 19)
    private static final List<String> GRID_SKILL_ORDER = List.of(
            // Row 1: Combat (7)
            "SWORDS", "AXES", "ARCHERY", "ACROBATICS", "TAMING", "UNARMED", "MACES",
            // Row 2: Combat (3) + Harvesting (4)
            "TRIDENTS", "CROSSBOWS", "SPEARS", "WOODCUTTING", "HERBALISM", "EXCAVATION", "MINING",
            // Row 3: Harvesting (1) + Crafting (4)
            "FISHING", "ALCHEMY", "REPAIR", "SALVAGE", "SMELTING"
    );

    // Breakdown tooltip order matching the reference card (Combat / Harvesting / Crafting)
    public static final List<String> COMBAT_ORDER = List.of(
            "ACROBATICS", "ARCHERY", "UNARMED", "SWORDS", "TAMING",
            "AXES", "MACES", "TRIDENTS", "CROSSBOWS", "SPEARS"
    );
    public static final List<String> HARVESTING_ORDER = List.of(
            "WOODCUTTING", "EXCAVATION", "HERBALISM", "FISHING", "MINING"
    );
    public static final List<String> CRAFTING_ORDER = List.of(
            "ALCHEMY", "SALVAGE", "SMELTING", "REPAIR"
    );

    private static final Map<String, PlayerRanksSnapshot> RANK_CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, CachedMemberSkills> OFFLINE_SKILLS_CACHE = new ConcurrentHashMap<>();
    private static volatile Properties zhLocaleProps;
    private static volatile Properties enLocaleProps;

    private McMmoGuiBridge() {
    }

    private static Properties loadMcMmoLocale(String resourcePath) {
        Properties props = new Properties();
        try (InputStream in = mcMMO.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in != null) {
                props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
        return props;
    }

    private static Properties getZhLocale() {
        Properties p = zhLocaleProps;
        if (p == null) {
            p = loadMcMmoLocale("com/gmail/nossr50/locale/locale_zh_CN.properties");
            zhLocaleProps = p;
        }
        return p;
    }

    private static Properties getEnLocale() {
        Properties p = enLocaleProps;
        if (p == null) {
            p = loadMcMmoLocale("com/gmail/nossr50/locale/locale_en_US.properties");
            enLocaleProps = p;
        }
        return p;
    }

    public static SkillCategory classifySkill(String skillId) {
        if (skillId == null) return SkillCategory.COMBAT;
        String upper = skillId.toUpperCase(Locale.ROOT);
        if (HARVESTING_ORDER.contains(upper)) return SkillCategory.HARVESTING;
        if (CRAFTING_ORDER.contains(upper)) return SkillCategory.CRAFTING;
        return SkillCategory.COMBAT;
    }

    public static PlayerRanksSnapshot getCachedRanks(String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return PlayerRanksSnapshot.EMPTY;
        }
        return RANK_CACHE.getOrDefault(playerName.toLowerCase(Locale.ROOT), PlayerRanksSnapshot.EMPTY);
    }

    /**
     * Reads all per-skill and overall ranks from mcMMO's DatabaseManager. Call asynchronously!
     */
    public static PlayerRanksSnapshot readPlayerRanksAsync(String playerName) {
        if (playerName == null || playerName.isBlank() || !McMmoPartyHelper.isMcMmoEnabled()) {
            return PlayerRanksSnapshot.EMPTY;
        }
        try {
            var db = mcMMO.getDatabaseManager();
            if (db == null) {
                return PlayerRanksSnapshot.EMPTY;
            }
            Map<PrimarySkillType, Integer> raw = db.readRank(playerName);
            if (raw == null) {
                return PlayerRanksSnapshot.EMPTY;
            }
            Integer overall = raw.get(null);
            Map<String, Integer> skillRanks = new HashMap<>();
            for (Map.Entry<PrimarySkillType, Integer> entry : raw.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    skillRanks.put(entry.getKey().name(), entry.getValue());
                }
            }
            PlayerRanksSnapshot snap = new PlayerRanksSnapshot(overall, Collections.unmodifiableMap(skillRanks), System.currentTimeMillis());
            RANK_CACHE.put(playerName.toLowerCase(Locale.ROOT), snap);
            return snap;
        } catch (Throwable ignored) {
            return getCachedRanks(playerName);
        }
    }

    public static PlayerSnapshot readPlayerSnapshot(Player player) {
        if (player == null || !McMmoPartyHelper.isMcMmoEnabled()) {
            return new PlayerSnapshot(false, 0, Collections.emptyList(), Collections.emptyList(), null, null, null);
        }
        try {
            McMMOPlayer mp = UserManager.getPlayer(player);
            if (mp == null) {
                Party fallbackParty = McMmoPartyHelper.getPartyOfMember(player.getUniqueId());
                PartySnapshot partySnap = fallbackParty != null ? buildPartySnapshot(fallbackParty, false) : null;
                return new PlayerSnapshot(false, 0, Collections.emptyList(), Collections.emptyList(), partySnap, null, null);
            }

            // Build super ability map per skill (keep primary ability per skill)
            Map<PrimarySkillType, SuperAbilityType> primaryAbility = new EnumMap<>(PrimarySkillType.class);
            List<AbilityCooldown> cooldowns = new ArrayList<>();
            for (SuperAbilityType sa : SuperAbilityType.values()) {
                PrimarySkillType parent = PrimarySkillType.byAbility(sa);
                if (parent == null) {
                    continue;
                }
                primaryAbility.putIfAbsent(parent, sa);
                int rem = 0;
                try {
                    rem = Math.max(0, mp.calculateTimeRemaining(sa));
                } catch (Throwable ignored) {
                }
                cooldowns.add(new AbilityCooldown(sa.name(), parent.name(), rem));
            }

            // Build ordered skill list matching the 54-slot grid
            List<PrimarySkillType> ordered = new ArrayList<>(Arrays.asList(PrimarySkillType.values()));
            ordered.sort(Comparator.comparingInt(s -> {
                int idx = GRID_SKILL_ORDER.indexOf(s.name());
                return idx >= 0 ? idx : 999;
            }));

            List<SkillSnapshot> skills = new ArrayList<>(ordered.size());
            int fallbackPower = 0;
            for (PrimarySkillType skill : ordered) {
                int lvl = 0;
                int xp = 0;
                int xpToNext = 0;
                boolean child = skill.isChildSkill();
                try {
                    lvl = mp.getSkillLevel(skill);
                    if (!child) {
                        fallbackPower += lvl;
                        xp = mp.getSkillXpLevel(skill);
                        xpToNext = mp.getXpToLevel(skill);
                    }
                } catch (Throwable ignored) {
                }

                SuperAbilityType sa = primaryAbility.get(skill);
                int cd = 0;
                if (sa != null) {
                    try {
                        cd = Math.max(0, mp.calculateTimeRemaining(sa));
                    } catch (Throwable ignored) {
                    }
                }

                // Resolve parent skills for child skills (Salvage, Smelting)
                List<ParentSkillSnapshot> parents = Collections.emptyList();
                if (child) {
                    parents = readChildParents(mp, skill);
                }

                // Resolve real sub-skills / abilities and their current ranks
                List<SubSkillSnapshot> abilities = readSubSkills(player, mp, skill);

                skills.add(new SkillSnapshot(
                        skill.name(),
                        skill.name().toLowerCase(Locale.ROOT),
                        classifySkill(skill.name()),
                        lvl,
                        xp,
                        xpToNext,
                        child,
                        sa != null ? sa.name() : null,
                        cd,
                        parents,
                        abilities
                ));
            }

            int powerLevel = fallbackPower;
            try {
                powerLevel = ExperienceAPI.getPowerLevel(player);
            } catch (Throwable ignored) {
            }

            boolean partyChatOn = false;
            try {
                partyChatOn = mp.getChatChannel() == ChatChannel.PARTY;
            } catch (Throwable ignored) {
            }

            Party party = mp.getParty();
            if (party == null) {
                party = McMmoPartyHelper.getPartyOfMember(player.getUniqueId());
            }
            PartySnapshot partySnap = party != null ? buildPartySnapshot(party, partyChatOn) : null;

            String pendingInvite = null;
            try {
                if (mp.hasPartyInvite() && mp.getPartyInvite() != null) {
                    pendingInvite = mp.getPartyInvite().getName();
                }
            } catch (Throwable ignored) {
            }

            String pendingAlly = null;
            try {
                if (mp.hasPartyAllianceInvite() && mp.getPartyAllianceInvite() != null) {
                    pendingAlly = mp.getPartyAllianceInvite().getName();
                }
            } catch (Throwable ignored) {
            }

            return new PlayerSnapshot(true, powerLevel, skills, cooldowns, partySnap, pendingInvite, pendingAlly);
        } catch (Throwable ignored) {
            return new PlayerSnapshot(false, 0, Collections.emptyList(), Collections.emptyList(), null, null, null);
        }
    }

    private static List<ParentSkillSnapshot> readChildParents(McMMOPlayer mp, PrimarySkillType childSkill) {
        List<PrimarySkillType> rawParents = null;
        try {
            if (mcMMO.p != null && mcMMO.p.getSkillTools() != null) {
                rawParents = mcMMO.p.getSkillTools().getChildSkillParents(childSkill);
            }
        } catch (Throwable ignored) {
        }
        if (rawParents == null || rawParents.isEmpty()) {
            if (childSkill == PrimarySkillType.SALVAGE) {
                rawParents = SkillTools.SALVAGE_PARENTS;
            } else if (childSkill == PrimarySkillType.SMELTING) {
                rawParents = SkillTools.SMELTING_PARENTS;
            }
        }
        if (rawParents == null || rawParents.isEmpty()) {
            return Collections.emptyList();
        }
        List<ParentSkillSnapshot> out = new ArrayList<>(rawParents.size());
        for (PrimarySkillType parent : rawParents) {
            int pLvl = 0;
            try {
                pLvl = mp.getSkillLevel(parent);
            } catch (Throwable ignored) {
            }
            out.add(new ParentSkillSnapshot(parent.name(), pLvl));
        }
        return out;
    }

    private static List<SubSkillSnapshot> readSubSkills(Player player, McMMOPlayer mp, PrimarySkillType skill) {
        List<SubSkillType> rawSubs = null;
        try {
            rawSubs = skill.getSkillAbilities();
        } catch (Throwable ignored) {
        }
        if (rawSubs == null || rawSubs.isEmpty()) {
            try {
                if (mcMMO.p != null && mcMMO.p.getSkillTools() != null) {
                    Set<SubSkillType> set = mcMMO.p.getSkillTools().getSubSkills(skill);
                    if (set != null) {
                        rawSubs = new ArrayList<>(set);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (rawSubs == null || rawSubs.isEmpty()) {
            return Collections.emptyList();
        }

        Properties zhProps = getZhLocale();
        Properties enProps = getEnLocale();

        List<SubSkillSnapshot> out = new ArrayList<>(rawSubs.size());
        for (SubSkillType sub : rawSubs) {
            if (sub == null) continue;
            String keyRoot = null;
            try {
                keyRoot = sub.getLocaleKeyRoot();
            } catch (Throwable ignored) {
            }

            String nameEn = prettifySubSkillName(sub);
            try {
                String fromEn = keyRoot != null ? enProps.getProperty(keyRoot + ".Name") : null;
                if (fromEn != null && !fromEn.isBlank()) {
                    nameEn = stripLegacyColors(fromEn).trim();
                } else {
                    String locName = sub.getLocaleName();
                    if (locName != null && !locName.isBlank()) {
                        nameEn = stripLegacyColors(locName).trim();
                    }
                }
            } catch (Throwable ignored) {
            }

            String nameZh = nameEn;
            if (keyRoot != null) {
                String fromZh = zhProps.getProperty(keyRoot + ".Name");
                if (fromZh != null && !fromZh.isBlank()) {
                    nameZh = stripLegacyColors(fromZh).trim();
                }
            }

            String descEn = "";
            try {
                String fromEn = keyRoot != null ? enProps.getProperty(keyRoot + ".Description") : null;
                if (fromEn != null && !fromEn.isBlank()) {
                    descEn = stripLegacyColors(fromEn).trim();
                } else {
                    String locDesc = sub.getLocaleDescription();
                    if (locDesc != null && !locDesc.isBlank()) {
                        descEn = stripLegacyColors(locDesc).trim();
                    }
                }
            } catch (Throwable ignored) {
            }

            String descZh = descEn;
            if (keyRoot != null) {
                String fromZh = zhProps.getProperty(keyRoot + ".Description");
                if (fromZh != null && !fromZh.isBlank()) {
                    descZh = stripLegacyColors(fromZh).trim();
                }
            }

            int rank = 0;
            int maxRank = 1;
            int unlockLvl = 0;
            int nextRankLvl = -1;
            boolean unlocked = false;
            try {
                rank = Math.max(0, RankUtils.getRank(mp, sub));
            } catch (Throwable ignored) {
            }
            try {
                maxRank = Math.max(1, RankUtils.getHighestRank(sub));
            } catch (Throwable ignored) {
                try {
                    maxRank = Math.max(1, sub.getNumRanks());
                } catch (Throwable ignored2) {
                }
            }
            try {
                unlockLvl = Math.max(0, RankUtils.getUnlockLevel(sub));
            } catch (Throwable ignored) {
            }
            try {
                unlocked = rank > 0 || RankUtils.hasUnlockedSubskill(player, sub);
            } catch (Throwable ignored) {
                unlocked = rank > 0;
            }
            if (rank < maxRank) {
                try {
                    nextRankLvl = RankUtils.getRankUnlockLevel(sub, rank + 1);
                } catch (Throwable ignored) {
                }
            }
            out.add(new SubSkillSnapshot(sub.name(), nameEn, nameZh, descEn, descZh, rank, maxRank, unlockLvl, nextRankLvl, unlocked));
        }

        // Show unlocked abilities first (sorted by unlock level), then locked abilities by unlock level
        out.sort((a, b) -> {
            if (a.unlocked() != b.unlocked()) return a.unlocked() ? -1 : 1;
            int cmp = Integer.compare(a.unlockLevel(), b.unlockLevel());
            return cmp != 0 ? cmp : a.displayNameEn().compareToIgnoreCase(b.displayNameEn());
        });
        return out;
    }

    private static String prettifySubSkillName(SubSkillType sub) {
        String raw = sub.name();
        String prefix = sub.getParentSkill() != null ? sub.getParentSkill().name() + "_" : "";
        if (!prefix.isEmpty() && raw.startsWith(prefix)) {
            raw = raw.substring(prefix.length());
        }
        String[] parts = raw.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    private static String stripLegacyColors(String input) {
        if (input == null) return "";
        return LEGACY_COLOR_PATTERN.matcher(input).replaceAll("");
    }

    private static PartySnapshot buildPartySnapshot(Party party, boolean partyChatOn) {
        PartyLeader leader = party.getLeader();
        UUID leaderUuid = leader != null ? leader.getUniqueId() : null;

        LinkedHashMap<UUID, String> rawMembers = party.getMembers();
        List<MemberSnapshot> members = new ArrayList<>();
        String leaderName = "Unknown";
        if (rawMembers != null) {
            for (Map.Entry<UUID, String> entry : rawMembers.entrySet()) {
                UUID uuid = entry.getKey();
                String name = entry.getValue() != null ? entry.getValue() : "Unknown";
                boolean isLeader = leaderUuid != null && leaderUuid.equals(uuid);
                if (isLeader) {
                    leaderName = name;
                }
                Player online = Bukkit.getPlayer(uuid);
                boolean isOnline = online != null && online.isOnline();
                int pwr = -1;
                if (isOnline) {
                    try {
                        pwr = ExperienceAPI.getPowerLevel(online);
                    } catch (Throwable ignored) {
                    }
                }
                members.add(new MemberSnapshot(uuid, name, isLeader, isOnline, pwr));
            }
        }
        members.sort((a, b) -> {
            if (a.leader() != b.leader()) return a.leader() ? -1 : 1;
            if (a.online() != b.online()) return a.online() ? -1 : 1;
            return a.name().compareToIgnoreCase(b.name());
        });

        Party ally = party.getAlly();
        String allyName = ally != null ? ally.getName() : null;
        ShareMode xpMode = party.getXpShareMode();
        ShareMode itemMode = party.getItemShareMode();
        String xpPct = "0.00%";
        try {
            String rawPct = party.getXpToLevelPercentage();
            if (rawPct != null && !rawPct.isBlank()) {
                xpPct = rawPct;
            }
        } catch (Throwable ignored) {
        }

        return new PartySnapshot(
                party.getName(),
                leaderUuid,
                leaderName,
                party.getLevel(),
                party.getXp(),
                Math.max(1, party.getXpToLevel()),
                xpPct,
                party.isLocked(),
                allyName,
                xpMode != null ? xpMode.name() : "NONE",
                itemMode != null ? itemMode.name() : "NONE",
                partyChatOn,
                members
        );
    }

    /**
     * Reads leaderboard from mcMMO's DatabaseManager. Call asynchronously!
     */
    public static LeaderboardResult readLeaderboardAsync(String skillId, String selfPlayerName, int limit) {
        if (!McMmoPartyHelper.isMcMmoEnabled()) {
            return new LeaderboardResult(Collections.emptyList(), null);
        }
        try {
            PrimarySkillType skill = (skillId == null || skillId.isBlank())
                    ? null
                    : PrimarySkillType.getSkill(skillId);
            var db = mcMMO.getDatabaseManager();
            if (db == null) {
                return new LeaderboardResult(Collections.emptyList(), null);
            }
            List<PlayerStat> raw = db.readLeaderboard(skill, 1, Math.max(1, limit));
            List<LeaderboardEntry> out = new ArrayList<>();
            if (raw != null) {
                int rank = 1;
                for (PlayerStat stat : raw) {
                    if (stat != null && stat.playerName() != null) {
                        out.add(new LeaderboardEntry(rank++, stat.playerName(), stat.value()));
                    }
                }
            }
            Integer selfRank = null;
            if (selfPlayerName != null && !selfPlayerName.isBlank()) {
                PlayerRanksSnapshot ranks = readPlayerRanksAsync(selfPlayerName);
                selfRank = (skill == null) ? ranks.overallRank() : ranks.skillRanks().get(skill.name());
            }
            return new LeaderboardResult(out, selfRank);
        } catch (Throwable ignored) {
            return new LeaderboardResult(Collections.emptyList(), null);
        }
    }

    /**
     * Reads complete mcMMO skill levels, power level, server ranks & party info for any online OR offline player.
     * Safe to call asynchronously!
     */
    public static PlayerStatsProfile readPlayerStatsAsync(UUID targetUuid, String targetName) {
        Player online = targetUuid != null ? Bukkit.getPlayer(targetUuid)
                : (targetName != null ? Bukkit.getPlayerExact(targetName) : null);
        UUID resolvedUuid = targetUuid;
        String resolvedName = targetName;
        if (online != null) {
            resolvedUuid = online.getUniqueId();
            resolvedName = online.getName();
        } else if (resolvedUuid == null && resolvedName != null) {
            OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(resolvedName);
            if (cached != null) {
                resolvedUuid = cached.getUniqueId();
                if (cached.getName() != null) resolvedName = cached.getName();
            }
        } else if (resolvedUuid != null && (resolvedName == null || resolvedName.isBlank())) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(resolvedUuid);
            if (op.getName() != null) resolvedName = op.getName();
        }
        if (resolvedName == null || resolvedName.isBlank()) {
            resolvedName = "Unknown";
        }

        boolean isOnline = online != null && online.isOnline();
        Map<String, Integer> levels = new LinkedHashMap<>();
        int power = 0;
        boolean mcmmoLoaded = false;
        Integer overallRank = null;
        Map<String, Integer> skillRanks = Collections.emptyMap();
        String partyName = null;
        int partyLevel = 0;

        if (McMmoPartyHelper.isMcMmoEnabled()) {
            try {
                if (isOnline) {
                    McMMOPlayer mp = UserManager.getPlayer(online);
                    if (mp != null) {
                        mcmmoLoaded = true;
                        for (PrimarySkillType skill : PrimarySkillType.values()) {
                            int lvl = 0;
                            try {
                                lvl = mp.getSkillLevel(skill);
                            } catch (Throwable ignored) {
                            }
                            levels.put(skill.name(), lvl);
                            if (!skill.isChildSkill()) {
                                power += lvl;
                            }
                        }
                        try {
                            power = ExperienceAPI.getPowerLevel(online);
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (!mcmmoLoaded) {
                    var db = mcMMO.getDatabaseManager();
                    if (db != null) {
                        com.gmail.nossr50.datatypes.player.PlayerProfile prof = null;
                        if (resolvedUuid != null) {
                            prof = db.loadPlayerProfile(resolvedUuid);
                        }
                        if ((prof == null || !prof.isLoaded()) && !resolvedName.equals("Unknown")) {
                            prof = db.loadPlayerProfile(resolvedName);
                        }
                        if (prof != null && prof.isLoaded()) {
                            mcmmoLoaded = true;
                            if (resolvedUuid == null && prof.getUniqueId() != null) {
                                resolvedUuid = prof.getUniqueId();
                            }
                            if (prof.getPlayerName() != null && !prof.getPlayerName().isBlank()) {
                                resolvedName = prof.getPlayerName();
                            }
                            for (PrimarySkillType skill : PrimarySkillType.values()) {
                                int lvl = 0;
                                try {
                                    lvl = prof.getSkillLevel(skill);
                                } catch (Throwable ignored) {
                                }
                                levels.put(skill.name(), lvl);
                                if (!skill.isChildSkill()) {
                                    power += lvl;
                                }
                            }
                        }
                    }
                }
                if (!resolvedName.equals("Unknown")) {
                    PlayerRanksSnapshot ranks = readPlayerRanksAsync(resolvedName);
                    overallRank = ranks.overallRank();
                    skillRanks = ranks.skillRanks();
                }
                if (resolvedUuid != null) {
                    Party party = McMmoPartyHelper.getPartyOfMember(resolvedUuid);
                    if (party != null) {
                        partyName = party.getName();
                        partyLevel = party.getLevel();
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        return new PlayerStatsProfile(
                resolvedUuid,
                resolvedName,
                isOnline,
                mcmmoLoaded,
                power,
                overallRank,
                Collections.unmodifiableMap(levels),
                skillRanks,
                partyName,
                partyLevel
        );
    }

    public static List<String> getSkillCommandNames() {
        if (!McMmoPartyHelper.isMcMmoEnabled()) {
            return Collections.emptyList();
        }
        try {
            List<String> names = new ArrayList<>();
            for (PrimarySkillType skill : PrimarySkillType.values()) {
                names.add(skill.name().toLowerCase(Locale.ROOT));
            }
            names.sort(String::compareTo);
            return names;
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    public static String normalizeSkillId(String raw) {
        if (raw == null || raw.isBlank() || !McMmoPartyHelper.isMcMmoEnabled()) {
            return null;
        }
        try {
            PrimarySkillType skill = PrimarySkillType.getSkill(raw.trim());
            return skill != null ? skill.name() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Toggles mcMMO Party Chat directly via mcMMO's ChatManager (same call as /partychat).
     * Returns true if toggled successfully.
     */
    public static boolean togglePartyChat(Player player) {
        if (player == null || !McMmoPartyHelper.isMcMmoEnabled()) {
            return false;
        }
        try {
            McMMOPlayer mp = UserManager.getPlayer(player);
            if (mp == null || !mp.inParty()) {
                return false;
            }
            if (mcMMO.p != null && mcMMO.p.getChatManager() != null) {
                mcMMO.p.getChatManager().setOrToggleChatChannel(mp, ChatChannel.PARTY);
                return true;
            }
            mp.setChatMode(mp.getChatChannel() == ChatChannel.PARTY ? ChatChannel.NONE : ChatChannel.PARTY);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void clearPartyDirectoryCache() {
        OFFLINE_SKILLS_CACHE.clear();
    }

    /**
     * Stage 1 (Main Thread): Captures a thread-safe snapshot of all mcMMO parties, online members' live power/skills,
     * claim counts, and vanilla statistics so Stage 2 can safely resolve offline mcMMO profiles asynchronously.
     */
    public static List<RawPartyInput> capturePartyDirectoryRaw(ShiftsPlugin plugin) {
        if (!McMmoPartyHelper.isMcMmoEnabled()) {
            return Collections.emptyList();
        }
        List<Party> parties = McMmoPartyHelper.getAllParties();
        if (parties.isEmpty()) {
            return Collections.emptyList();
        }
        var camMgr = plugin != null ? plugin.getSecurityCameraManager() : null;
        var styleMgr = plugin != null ? plugin.getPartyStyleManager() : null;

        List<RawPartyInput> out = new ArrayList<>(parties.size());
        for (Party party : parties) {
            try {
                String pName = party.getName();
                if (pName == null || pName.isBlank()) {
                    continue;
                }
                PartyLeader leader = party.getLeader();
                UUID leaderUuid = leader != null ? leader.getUniqueId() : null;
                String leaderName = (leader != null && leader.getPlayerName() != null && !leader.getPlayerName().isBlank())
                        ? leader.getPlayerName()
                        : "Unknown";

                LinkedHashMap<UUID, String> rawMembers = party.getMembers();
                List<RawPartyMemberInput> memberInputs = new ArrayList<>();
                if (rawMembers != null) {
                    for (Map.Entry<UUID, String> entry : rawMembers.entrySet()) {
                        UUID uuid = entry.getKey();
                        if (uuid == null) continue;
                        String mName = entry.getValue() != null && !entry.getValue().isBlank() ? entry.getValue() : "Unknown";
                        boolean isLeader = leaderUuid != null && leaderUuid.equals(uuid);
                        if (isLeader && !mName.equals("Unknown")) {
                            leaderName = mName;
                        }

                        Player online = Bukkit.getPlayer(uuid);
                        boolean isOnline = online != null && online.isOnline();
                        if (isOnline && online.getName() != null && !online.getName().isBlank()) {
                            mName = online.getName();
                            if (isLeader) {
                                leaderName = mName;
                            }
                        }

                        boolean mcmmoLoaded = false;
                        int onlinePower = 0;
                        Map<String, Integer> onlineSkills = Collections.emptyMap();
                        if (isOnline) {
                            McMMOPlayer mp = UserManager.getPlayer(online);
                            if (mp != null) {
                                mcmmoLoaded = true;
                                Map<String, Integer> lvls = new HashMap<>();
                                int sum = 0;
                                for (PrimarySkillType skill : PrimarySkillType.values()) {
                                    int lvl = 0;
                                    try {
                                        lvl = mp.getSkillLevel(skill);
                                    } catch (Throwable ignored) {
                                    }
                                    if (!skill.isChildSkill()) {
                                        lvls.put(skill.name(), lvl);
                                        sum += lvl;
                                    }
                                }
                                onlinePower = sum;
                                try {
                                    onlinePower = ExperienceAPI.getPowerLevel(online);
                                } catch (Throwable ignored) {
                                }
                                onlineSkills = lvls;
                                OFFLINE_SKILLS_CACHE.put(uuid, new CachedMemberSkills(onlinePower, lvls, System.currentTimeMillis()));
                            }
                        }

                        OfflinePlayer off = isOnline ? online : Bukkit.getOfflinePlayer(uuid);
                        int playTicks = safeStat(off, Statistic.PLAY_ONE_MINUTE);
                        int pKills = safeStat(off, Statistic.PLAYER_KILLS);
                        int deaths = safeStat(off, Statistic.DEATHS);
                        int mobKills = safeStat(off, Statistic.MOB_KILLS);

                        memberInputs.add(new RawPartyMemberInput(
                                uuid, mName, isLeader, isOnline, mcmmoLoaded,
                                onlinePower, onlineSkills, playTicks, pKills, deaths, mobKills
                        ));
                    }
                }

                Party ally = party.getAlly();
                String allyName = ally != null ? ally.getName() : null;
                ShareMode xpMode = party.getXpShareMode();
                ShareMode itemMode = party.getItemShareMode();
                String xpPct = "0.00%";
                try {
                    String rawPct = party.getXpToLevelPercentage();
                    if (rawPct != null && !rawPct.isBlank()) {
                        xpPct = rawPct;
                    }
                } catch (Throwable ignored) {
                }

                int claims = camMgr != null ? camMgr.getCamerasForParty(pName).size() : 0;
                int maxClaims = styleMgr != null ? styleMgr.getMaxCamerasPerGroup(pName) : 30;

                out.add(new RawPartyInput(
                        pName,
                        leaderUuid,
                        leaderName,
                        Math.max(1, party.getLevel()),
                        Math.max(0f, party.getXp()),
                        Math.max(1, party.getXpToLevel()),
                        xpPct,
                        party.isLocked(),
                        allyName,
                        xpMode != null ? xpMode.name() : "NONE",
                        itemMode != null ? itemMode.name() : "NONE",
                        claims,
                        maxClaims,
                        memberInputs
                ));
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    /**
     * Stage 2 (Async Thread): Resolves offline members' mcMMO skill levels & power levels (with 30s TTL caching),
     * aggregates party totals, MVP, and top 3 party skills.
     */
    public static List<PartyDirectoryEntry> resolvePartyDirectoryAsync(List<RawPartyInput> rawParties, boolean forceRefresh) {
        if (rawParties == null || rawParties.isEmpty()) {
            return Collections.emptyList();
        }
        if (forceRefresh) {
            OFFLINE_SKILLS_CACHE.clear();
        }
        var db = McMmoPartyHelper.isMcMmoEnabled() ? mcMMO.getDatabaseManager() : null;

        List<PartyDirectoryEntry> out = new ArrayList<>(rawParties.size());
        for (RawPartyInput raw : rawParties) {
            int totalPower = 0;
            int highestPower = -1;
            String mvpName = raw.leaderName();
            int onlineCount = 0;
            long totalPlayTicks = 0L;
            int totalPlayerKills = 0;
            int totalDeaths = 0;
            int totalMobKills = 0;
            Map<String, Integer> combinedSkills = new HashMap<>();
            List<MemberSnapshot> members = new ArrayList<>(raw.members().size());

            for (RawPartyMemberInput m : raw.members()) {
                if (m.online()) {
                    onlineCount++;
                }
                totalPlayTicks += m.playTicks();
                totalPlayerKills += m.playerKills();
                totalDeaths += m.deaths();
                totalMobKills += m.mobKills();

                int pwr = 0;
                Map<String, Integer> skMap = Collections.emptyMap();
                if (m.mcmmoLoaded()) {
                    pwr = m.onlinePowerLevel();
                    skMap = m.onlineSkillLevels();
                } else {
                    CachedMemberSkills cached = OFFLINE_SKILLS_CACHE.get(m.uuid());
                    if (!forceRefresh && cached != null && cached.isFresh()) {
                        pwr = cached.powerLevel();
                        skMap = cached.skillLevels();
                    } else if (db != null) {
                        try {
                            com.gmail.nossr50.datatypes.player.PlayerProfile prof = db.loadPlayerProfile(m.uuid());
                            if ((prof == null || !prof.isLoaded()) && m.name() != null && !m.name().equals("Unknown")) {
                                prof = db.loadPlayerProfile(m.name());
                            }
                            if (prof != null && prof.isLoaded()) {
                                Map<String, Integer> lvls = new HashMap<>();
                                int sum = 0;
                                for (PrimarySkillType skill : PrimarySkillType.values()) {
                                    if (skill.isChildSkill()) continue;
                                    int lvl = 0;
                                    try {
                                        lvl = prof.getSkillLevel(skill);
                                    } catch (Throwable ignored) {
                                    }
                                    lvls.put(skill.name(), lvl);
                                    sum += lvl;
                                }
                                pwr = sum;
                                skMap = lvls;
                                OFFLINE_SKILLS_CACHE.put(m.uuid(), new CachedMemberSkills(pwr, lvls, System.currentTimeMillis()));
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }

                totalPower += pwr;
                if (pwr > highestPower) {
                    highestPower = pwr;
                    mvpName = m.name();
                }
                for (Map.Entry<String, Integer> sk : skMap.entrySet()) {
                    if (sk.getValue() != null && sk.getValue() > 0) {
                        combinedSkills.merge(sk.getKey(), sk.getValue(), Integer::sum);
                    }
                }
                members.add(new MemberSnapshot(m.uuid(), m.name(), m.leader(), m.online(), pwr));
            }

            members.sort((a, b) -> {
                if (a.leader() != b.leader()) return a.leader() ? -1 : 1;
                int cmp = Integer.compare(b.powerLevel(), a.powerLevel());
                if (cmp != 0) return cmp;
                if (a.online() != b.online()) return a.online() ? -1 : 1;
                return a.name().compareToIgnoreCase(b.name());
            });

            List<PartySkillTotal> topSkills = new ArrayList<>();
            combinedSkills.entrySet().stream()
                    .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                    .limit(3)
                    .forEach(e -> topSkills.add(new PartySkillTotal(e.getKey(), e.getValue())));

            int memberCount = members.size();
            int avgPower = memberCount > 0 ? (int) Math.round((double) totalPower / (double) memberCount) : 0;

            out.add(new PartyDirectoryEntry(
                    raw.name(),
                    raw.leaderUuid(),
                    raw.leaderName(),
                    raw.partyLevel(),
                    raw.partyXp(),
                    raw.partyXpToNext(),
                    raw.partyXpPercent(),
                    raw.locked(),
                    raw.allyName(),
                    raw.xpShareMode(),
                    raw.itemShareMode(),
                    totalPower,
                    avgPower,
                    Math.max(0, highestPower),
                    mvpName,
                    memberCount,
                    onlineCount,
                    raw.claimCount(),
                    raw.maxClaims(),
                    totalPlayTicks,
                    totalPlayerKills,
                    totalDeaths,
                    totalMobKills,
                    Collections.unmodifiableList(topSkills),
                    Collections.unmodifiableList(members)
            ));
        }
        return out;
    }

    public static List<PartyDirectoryEntry> sortPartyEntries(List<PartyDirectoryEntry> entries, PartySortMode mode) {
        if (entries == null || entries.isEmpty()) {
            return Collections.emptyList();
        }
        PartySortMode safeMode = mode != null ? mode : PartySortMode.TOTAL_POWER;
        List<PartyDirectoryEntry> sorted = new ArrayList<>(entries);
        sorted.sort((a, b) -> {
            int cmp = switch (safeMode) {
                case TOTAL_POWER -> Integer.compare(b.totalPowerLevel(), a.totalPowerLevel());
                case AVG_POWER -> Integer.compare(b.averagePowerLevel(), a.averagePowerLevel());
                case PARTY_LEVEL -> {
                    int lvlCmp = Integer.compare(b.partyLevel(), a.partyLevel());
                    yield lvlCmp != 0 ? lvlCmp : Float.compare(b.partyXp(), a.partyXp());
                }
                case CLAIMS -> Integer.compare(b.claimCount(), a.claimCount());
                case MEMBERS -> {
                    int mCmp = Integer.compare(b.memberCount(), a.memberCount());
                    yield mCmp != 0 ? mCmp : Integer.compare(b.onlineCount(), a.onlineCount());
                }
                case PVP_KILLS -> Integer.compare(b.totalPlayerKills(), a.totalPlayerKills());
            };
            if (cmp != 0) return cmp;
            cmp = Integer.compare(b.totalPowerLevel(), a.totalPowerLevel());
            if (cmp != 0) return cmp;
            cmp = Integer.compare(b.partyLevel(), a.partyLevel());
            if (cmp != 0) return cmp;
            return a.name().compareToIgnoreCase(b.name());
        });
        return sorted;
    }

    public static Integer findPartyRank(List<PartyDirectoryEntry> sorted, String partyName) {
        if (sorted == null || partyName == null || partyName.isBlank()) {
            return null;
        }
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i).name().equalsIgnoreCase(partyName)) {
                return i + 1;
            }
        }
        return null;
    }

    private static int safeStat(OfflinePlayer op, Statistic stat) {
        if (op == null || stat == null) return 0;
        try {
            return Math.max(0, op.getStatistic(stat));
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
