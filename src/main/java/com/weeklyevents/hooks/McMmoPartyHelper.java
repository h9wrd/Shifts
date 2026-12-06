package com.weeklyevents.hooks;

import com.gmail.nossr50.api.PartyAPI;
import com.gmail.nossr50.datatypes.party.Party;
import com.gmail.nossr50.datatypes.party.PartyLeader;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.*;

public final class McMmoPartyHelper {
    private McMmoPartyHelper() {
    }

    public static boolean isMcMmoEnabled() {
        return Bukkit.getPluginManager().isPluginEnabled("mcMMO");
    }

    public static List<Party> getAllParties() {
        if (!isMcMmoEnabled()) {
            return Collections.emptyList();
        }
        try {
            List<Party> parties = PartyAPI.getParties();
            if (parties == null || parties.isEmpty()) {
                return Collections.emptyList();
            }
            List<Party> out = new ArrayList<>(parties.size());
            for (Party p : parties) {
                if (p != null && p.getName() != null && !p.getName().isBlank()) {
                    out.add(p);
                }
            }
            return out;
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    public static List<String> getAllPartyNames() {
        List<Party> parties = getAllParties();
        if (parties.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> names = new ArrayList<>(parties.size());
        for (Party p : parties) {
            names.add(p.getName());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    public static Party getPartyByName(String partyName) {
        if (partyName == null || partyName.isBlank() || !isMcMmoEnabled()) {
            return null;
        }
        try {
            List<Party> parties = PartyAPI.getParties();
            if (parties == null) {
                return null;
            }
            for (Party party : parties) {
                if (party != null && party.getName() != null && party.getName().equalsIgnoreCase(partyName)) {
                    return party;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static Party getPartyOfMember(UUID memberUuid) {
        if (memberUuid == null || !isMcMmoEnabled()) {
            return null;
        }
        try {
            List<Party> parties = PartyAPI.getParties();
            if (parties == null) {
                return null;
            }
            for (Party party : parties) {
                if (party != null && party.hasMember(memberUuid)) {
                    return party;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static String getPartyName(Player player) {
        if (player == null || !isMcMmoEnabled()) {
            return null;
        }
        try {
            String name = PartyAPI.getPartyName(player);
            if (name != null && !name.isBlank()) {
                return name;
            }
            Party party = getPartyOfMember(player.getUniqueId());
            return party != null ? party.getName() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static int getPartyLevel(String partyName) {
        Party party = getPartyByName(partyName);
        if (party == null) {
            return 1;
        }
        try {
            return Math.max(1, party.getLevel());
        } catch (Throwable ignored) {
            return 1;
        }
    }

    public static int getPartyLevel(Player player) {
        if (player == null) {
            return 0;
        }
        String name = getPartyName(player);
        return (name == null || name.isBlank()) ? 0 : getPartyLevel(name);
    }

    public static boolean isPartyLeader(UUID playerUuid, String partyName) {
        if (playerUuid == null || partyName == null) {
            return false;
        }
        Party party = getPartyByName(partyName);
        if (party == null) {
            return false;
        }
        try {
            PartyLeader leader = party.getLeader();
            return leader != null && playerUuid.equals(leader.getUniqueId());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isMemberOfParty(UUID playerUuid, String partyName) {
        if (playerUuid == null || partyName == null) {
            return false;
        }
        Party party = getPartyByName(partyName);
        if (party == null) {
            return false;
        }
        try {
            return party.hasMember(playerUuid);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isAlliedWithParty(UUID playerUuid, String partyName) {
        if (playerUuid == null || partyName == null) {
            return false;
        }
        Party party = getPartyByName(partyName);
        if (party == null) {
            return false;
        }
        try {
            Party ally = party.getAlly();
            return ally != null && ally.hasMember(playerUuid);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static Set<UUID> getPartyMemberUuids(String partyName) {
        Party party = getPartyByName(partyName);
        if (party == null) {
            return Collections.emptySet();
        }
        try {
            LinkedHashMap<UUID, String> members = party.getMembers();
            if (members == null || members.isEmpty()) {
                return Collections.emptySet();
            }
            return new LinkedHashSet<>(members.keySet());
        } catch (Throwable ignored) {
            return Collections.emptySet();
        }
    }

    public static List<Player> getOnlinePartyMembers(String partyName) {
        if (partyName == null || partyName.isBlank() || !isMcMmoEnabled()) {
            return Collections.emptyList();
        }
        Map<UUID, Player> onlineByUuid = new LinkedHashMap<>();
        try {
            List<Player> direct = PartyAPI.getOnlineMembers(partyName);
            if (direct != null) {
                for (Player p : direct) {
                    if (p != null && p.isOnline()) {
                        onlineByUuid.put(p.getUniqueId(), p);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        for (UUID uuid : getPartyMemberUuids(partyName)) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null && p.isOnline()) {
                onlineByUuid.putIfAbsent(p.getUniqueId(), p);
            }
        }
        return new ArrayList<>(onlineByUuid.values());
    }

    public static boolean isSameOrAlliedParty(UUID ownerUuid, Player actor, boolean ignoreAllies) {
        if (ownerUuid == null || actor == null) {
            return false;
        }
        UUID actorUuid = actor.getUniqueId();
        if (ownerUuid.equals(actorUuid)) {
            return true;
        }
        Party party = getPartyOfMember(ownerUuid);
        if (party == null) {
            return false;
        }
        try {
            if (party.hasMember(actorUuid)) {
                return true;
            }
            if (ignoreAllies) {
                Party ally = party.getAlly();
                return ally != null && ally.hasMember(actorUuid);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
