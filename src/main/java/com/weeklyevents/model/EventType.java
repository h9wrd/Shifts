package com.weeklyevents.model;

import java.util.Arrays;
import java.util.Optional;

public enum EventType {
    LIFESTEAL("lifesteal"),
    VILLAGER("villager"),
    DOUBLE_DROP("doubledrop"),
    RUSH("rush"),
    DOUBLE_XP("doublexp"),
    FEATHER_LEAP("featherleap"),
    MOB_LOOT("mobloot"),
    AUTO_SMELT("autosmelt"),
    LUCKY_FISHING("fishing"),
    BOUNTIFUL_HARVEST("harvest"),
    HERO_DEALS("herodeals"),
    OCEAN_BLESSING("ocean"),
    TREASURE_HUNTER("treasure"),
    ENDLESS_FEAST("feast"),
    BLOOD_MOON("bloodmoon"),
    TIMBER("timber"),
    VEIN_MINER("veinminer"),
    MASTER_FORGE("masterforge"),
    SPAWNER_HEIST("spawnerheist"),
    SKY_GLIDER("skyglider"),
    MAGNET("magnet"),
    MCMMO_SURGE("mcmmo"),
    FLAMEWALKER("flamewalker"),
    SPELUNKER("spelunker"),
    BUILDER("builder"),
    ALCHEMIST("alchemist"),
    SHARPSHOOTER("archer"),
    SOUL_MEND("soulmend");

    private final String id;

    EventType(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public String getNameKey() {
        return "events.names." + id;
    }

    public String getDescriptionKey() {
        return "events.descriptions." + id;
    }

    public static Optional<EventType> fromId(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String normalized = input.trim().toLowerCase();
        normalized = switch (normalized) {
            case "double_drop", "double-drop" -> "doubledrop";
            case "speed", "haste", "speedhaste", "speed_haste", "speed-haste" -> "rush";
            case "xp", "double_xp", "double-xp", "2xxp" -> "doublexp";
            case "feather", "feather_leap", "feather-leap", "jump", "lowgravity" -> "featherleap";
            case "mobs", "mob_loot", "mob-loot", "mobdrops" -> "mobloot";
            case "smelt", "auto_smelt", "auto-smelt", "molten" -> "autosmelt";
            case "fish", "lucky_fishing", "lucky-fishing", "luckyfishing" -> "fishing";
            case "crops", "farm", "farming", "bountiful_harvest", "bountiful-harvest" -> "harvest";
            case "hero", "deals", "hero_deals", "hero-deals", "discount", "discounts" -> "herodeals";
            case "water", "ocean_blessing", "ocean-blessing", "sea", "conduit" -> "ocean";
            case "chest", "chests", "loot", "treasure_hunter", "treasure-hunter" -> "treasure";
            case "hunger", "nohunger", "endless_feast", "endless-feast", "furnace" -> "feast";
            case "blood", "blood_moon", "blood-moon" -> "bloodmoon";
            case "tree", "trees", "lumber", "lumberjack", "timber_rush", "timber-rush" -> "timber";
            case "vein", "vein_miner", "vein-miner", "veins", "chainmine" -> "veinminer";
            case "anvil", "forge", "master_forge", "master-forge", "enchant" -> "masterforge";
            case "spawner", "spawners", "silkspawner", "spawner_heist", "spawner-heist" -> "spawnerheist";
            case "elytra", "wings", "glider", "sky", "sky_glider", "sky-glider" -> "skyglider";
            case "magnetic", "magnet_aura", "magnet-aura", "pickup", "durability" -> "magnet";
            case "skills", "skillxp", "mcmmo_surge", "mcmmo-surge", "2xmcmmo" -> "mcmmo";
            case "fire", "lava", "nether", "flame", "flame_walker", "flame-walker" -> "flamewalker";
            case "cave", "caves", "nightvision", "creeper", "cave_explorer", "cave-explorer" -> "spelunker";
            case "build", "architect", "builders", "blocks", "glass" -> "builder";
            case "alchemy", "brew", "brewing", "potion", "potions" -> "alchemist";
            case "bow", "crossbow", "arrows", "ranger", "sharpshooter" -> "archer";
            case "soul", "mend", "mending", "keepxp", "soul_mend", "soul-mend" -> "soulmend";
            default -> normalized;
        };
        final String target = normalized;
        return Arrays.stream(values())
                .filter(type -> type.id.equals(target))
                .findFirst();
    }
}
