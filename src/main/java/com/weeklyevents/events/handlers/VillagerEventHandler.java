package com.weeklyevents.events.handlers;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.model.EventType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class VillagerEventHandler implements Listener {
    private static final GsonComponentSerializer GSON = GsonComponentSerializer.gson();

    private final ShiftsPlugin plugin;
    private final NamespacedKey capturedFlagKey;
    private final NamespacedKey villagerDataKey;
    private final NamespacedKey carriedByKey;

    private final Map<UUID, UUID> carriedVillagers = new ConcurrentHashMap<>();
    private final Set<UUID> internalDismounts = ConcurrentHashMap.newKeySet();

    public VillagerEventHandler(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.capturedFlagKey = new NamespacedKey(plugin, "captured_villager");
        this.villagerDataKey = new NamespacedKey(plugin, "villager_data");
        this.carriedByKey = new NamespacedKey(plugin, "carried_by_player");
    }

    public void shutdown() {
        releaseAllCarriedVillagers();
    }

    public boolean isCarryingVillager(Player player) {
        return getCarriedVillager(player) != null;
    }

    public Villager getCarriedVillager(Player player) {
        if (player == null) {
            return null;
        }
        UUID villagerUuid = carriedVillagers.get(player.getUniqueId());
        if (villagerUuid == null) {
            return null;
        }
        Entity entity = Bukkit.getEntity(villagerUuid);
        if (entity instanceof Villager villager && villager.isValid() && player.getPassengers().contains(villager)) {
            return villager;
        }
        carriedVillagers.remove(player.getUniqueId(), villagerUuid);
        if (entity instanceof Villager villager) {
            restoreVillagerStateAfterCarry(villager);
        }
        return null;
    }

    public boolean isCarriedVillager(Villager villager) {
        if (villager == null) {
            return false;
        }
        return villager.getPersistentDataContainer().has(carriedByKey, PersistentDataType.STRING)
                || carriedVillagers.containsValue(villager.getUniqueId());
    }

    private boolean isCarriedBy(Villager villager, Player player) {
        if (villager == null || player == null) {
            return false;
        }
        UUID carriedId = carriedVillagers.get(player.getUniqueId());
        if (carriedId != null && carriedId.equals(villager.getUniqueId())) {
            return true;
        }
        String stored = villager.getPersistentDataContainer().get(carriedByKey, PersistentDataType.STRING);
        return player.getUniqueId().toString().equals(stored);
    }

    private boolean startCarryingVillager(Player player, Villager villager) {
        if (villager.isInsideVehicle()) {
            villager.leaveVehicle();
        }
        villager.setAI(false);
        villager.setAware(false);
        villager.setCollidable(false);
        villager.getPersistentDataContainer().set(carriedByKey, PersistentDataType.STRING, player.getUniqueId().toString());
        carriedVillagers.put(player.getUniqueId(), villager.getUniqueId());

        if (!player.addPassenger(villager)) {
            carriedVillagers.remove(player.getUniqueId(), villager.getUniqueId());
            restoreVillagerStateAfterCarry(villager);
            return false;
        }
        return true;
    }

    private void restoreVillagerStateAfterCarry(Villager villager) {
        villager.setAI(true);
        villager.setAware(true);
        villager.setCollidable(true);
        villager.getPersistentDataContainer().remove(carriedByKey);
    }

    public void releaseCarriedVillager(Player player, Location targetLoc) {
        if (player == null) {
            return;
        }
        UUID villagerUuid = carriedVillagers.remove(player.getUniqueId());
        Villager villager = null;
        if (villagerUuid != null) {
            Entity entity = Bukkit.getEntity(villagerUuid);
            if (entity instanceof Villager v) {
                villager = v;
            }
        }
        if (villager == null) {
            for (Entity passenger : new ArrayList<>(player.getPassengers())) {
                if (passenger instanceof Villager v && isCarriedVillager(v)) {
                    villager = v;
                    break;
                }
            }
        }
        if (villager == null) {
            return;
        }

        internalDismounts.add(villager.getUniqueId());
        try {
            player.removePassenger(villager);
        } finally {
            internalDismounts.remove(villager.getUniqueId());
        }

        restoreVillagerStateAfterCarry(villager);
        if (targetLoc != null && villager.isValid()) {
            villager.teleport(targetLoc);
            villager.setRotation(targetLoc.getYaw(), 0.0f);
        }
    }

    public void releaseAllCarriedVillagers() {
        for (UUID playerUuid : new ArrayList<>(carriedVillagers.keySet())) {
            Player player = Bukkit.getPlayer(playerUuid);
            if (player != null) {
                releaseCarriedVillager(player, player.getLocation());
            } else {
                UUID villagerUuid = carriedVillagers.remove(playerUuid);
                if (villagerUuid != null && Bukkit.getEntity(villagerUuid) instanceof Villager villager) {
                    restoreVillagerStateAfterCarry(villager);
                }
            }
        }
        for (World world : Bukkit.getWorlds()) {
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                if (villager.getPersistentDataContainer().has(carriedByKey, PersistentDataType.STRING)) {
                    Entity vehicle = villager.getVehicle();
                    if (vehicle != null) {
                        internalDismounts.add(villager.getUniqueId());
                        try {
                            vehicle.removePassenger(villager);
                        } finally {
                            internalDismounts.remove(villager.getUniqueId());
                        }
                    }
                    restoreVillagerStateAfterCarry(villager);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVillagerInteract(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Entity entity = event.getRightClicked();
        if (!(entity instanceof Villager villager) || entity instanceof WanderingTrader) {
            return;
        }
        if (isCarriedVillager(villager)) {
            event.setCancelled(true);
            return;
        }

        Player player = event.getPlayer();
        if (!plugin.getEventManager().isEventActive(EventType.VILLAGER) || !villager.isAdult()) {
            return;
        }
        if (!player.isSneaking()) {
            return;
        }

        event.setCancelled(true);
        if (isCarryingVillager(player)) {
            plugin.getMessageManager().sendActionBar(player, "villager.already-carrying");
            return;
        }
        if (villager.isTrading()) {
            plugin.getMessageManager().sendActionBar(player, "villager.trading-busy");
            return;
        }
        if (startCarryingVillager(player, villager)) {
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.1f);
            plugin.getMessageManager().sendActionBar(player, "villager.picked-up");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVillagerInteractAt(PlayerInteractAtEntityEvent event) {
        if (event.getRightClicked() instanceof Villager villager
                && !(villager instanceof WanderingTrader)
                && isCarriedVillager(villager)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        boolean isLegacyCapturedItem = isCapturedVillagerItem(item);
        if (isLegacyCapturedItem) {
            // Prevent vanilla Villager Spawn Egg usage under all circumstances
            event.setCancelled(true);
        }

        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.isSneaking()) {
            return;
        }

        Villager carried = getCarriedVillager(player);
        if (carried != null) {
            if (event.useInteractedBlock() == Event.Result.DENY) {
                return;
            }
            event.setCancelled(true);

            Location spawnLoc = resolveSafePlacementLocation(event);
            if (spawnLoc == null) {
                plugin.getMessageManager().sendActionBar(player, "villager.place-blocked");
                return;
            }

            releaseCarriedVillager(player, spawnLoc);
            player.playSound(spawnLoc, Sound.ENTITY_VILLAGER_YES, 1.0f, 1.0f);
            plugin.getMessageManager().sendActionBar(player, "villager.placed");
            return;
        }

        if (!isLegacyCapturedItem) {
            return;
        }

        Location spawnLoc = resolveSafePlacementLocation(event);
        if (spawnLoc == null) {
            plugin.getMessageManager().sendActionBar(player, "villager.place-blocked");
            return;
        }

        try {
            deserializeAndSpawnVillager(item, spawnLoc);
            if (item.getAmount() > 1) {
                item.setAmount(item.getAmount() - 1);
            } else {
                player.getInventory().setItemInMainHand(null);
            }
            player.playSound(spawnLoc, Sound.ENTITY_VILLAGER_YES, 1.0f, 1.0f);
            plugin.getMessageManager().sendActionBar(player, "villager.placed");
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to restore villager: " + e.getMessage());
            plugin.getMessageManager().sendActionBar(player, "villager.place-blocked");
        }
    }

    private Location resolveSafePlacementLocation(PlayerInteractEvent event) {
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return null;
        }
        Block targetBlock = clicked.getRelative(event.getBlockFace());
        Location spawnLoc = targetBlock.getLocation().add(0.5, 0.0, 0.5);
        if (spawnLoc.getBlock().getType().isSolid() || spawnLoc.clone().add(0, 1, 0).getBlock().getType().isSolid()) {
            return null;
        }
        spawnLoc.setYaw(event.getPlayer().getLocation().getYaw() + 180.0f);
        spawnLoc.setPitch(0.0f);
        return spawnLoc;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCarriedVillagerDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Villager villager) || !isCarriedVillager(villager)) {
            return;
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause == EntityDamageEvent.DamageCause.SUFFOCATION
                || cause == EntityDamageEvent.DamageCause.CRAMMING
                || cause == EntityDamageEvent.DamageCause.FALL) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCarriedVillagerDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Villager villager) || !isCarriedVillager(villager)) {
            return;
        }
        Player attacker = null;
        if (event.getDamager() instanceof Player p) {
            attacker = p;
        } else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            attacker = p;
        }
        if (attacker != null && isCarriedBy(villager, attacker)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDismount(EntityDismountEvent event) {
        if (!(event.getEntity() instanceof Villager villager)) {
            return;
        }
        if (internalDismounts.contains(villager.getUniqueId())) {
            return;
        }
        if (!isCarriedVillager(villager)) {
            return;
        }
        if (event.getDismounted() instanceof Player carrier) {
            carriedVillagers.remove(carrier.getUniqueId(), villager.getUniqueId());
        } else {
            carriedVillagers.values().removeIf(id -> id.equals(villager.getUniqueId()));
        }
        restoreVillagerStateAfterCarry(villager);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        releaseCarriedVillager(event.getPlayer(), event.getPlayer().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        releaseCarriedVillager(event.getEntity(), event.getEntity().getLocation());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        Villager carried = getCarriedVillager(player);
        Location to = event.getTo();
        if (carried == null || to == null) {
            return;
        }
        Location from = event.getFrom();
        if (from.getWorld() != null && from.getWorld().equals(to.getWorld()) && from.distanceSquared(to) <= 0.25) {
            return;
        }

        internalDismounts.add(carried.getUniqueId());
        try {
            player.removePassenger(carried);
        } finally {
            internalDismounts.remove(carried.getUniqueId());
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!carried.isValid()) {
                carriedVillagers.remove(player.getUniqueId(), carried.getUniqueId());
                return;
            }
            if (!player.isOnline() || player.isDead()) {
                carriedVillagers.remove(player.getUniqueId(), carried.getUniqueId());
                restoreVillagerStateAfterCarry(carried);
                return;
            }
            if (!carried.getUniqueId().equals(carriedVillagers.get(player.getUniqueId()))) {
                return;
            }
            carried.teleport(player.getLocation());
            if (!player.addPassenger(carried)) {
                carriedVillagers.remove(player.getUniqueId(), carried.getUniqueId());
                restoreVillagerStateAfterCarry(carried);
            }
        }, 1L);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        for (Entity passenger : new ArrayList<>(player.getPassengers())) {
            if (passenger instanceof Villager villager
                    && villager.getPersistentDataContainer().has(carriedByKey, PersistentDataType.STRING)) {
                String carrierId = villager.getPersistentDataContainer().get(carriedByKey, PersistentDataType.STRING);
                if (player.getUniqueId().toString().equals(carrierId)) {
                    carriedVillagers.put(player.getUniqueId(), villager.getUniqueId());
                    villager.setAI(false);
                    villager.setAware(false);
                    villager.setCollidable(false);
                } else {
                    internalDismounts.add(villager.getUniqueId());
                    try {
                        player.removePassenger(villager);
                    } finally {
                        internalDismounts.remove(villager.getUniqueId());
                    }
                    restoreVillagerStateAfterCarry(villager);
                }
            }
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (!(entity instanceof Villager villager) || villager instanceof WanderingTrader) {
                continue;
            }
            if (villager.getPersistentDataContainer().has(carriedByKey, PersistentDataType.STRING)) {
                if (!(villager.getVehicle() instanceof Player carrier && isCarriedBy(villager, carrier))) {
                    restoreVillagerStateAfterCarry(villager);
                }
            }
        }
    }

    public boolean isCapturedVillagerItem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) {
            return false;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        Byte flag = pdc.get(capturedFlagKey, PersistentDataType.BYTE);
        return flag != null && flag == (byte) 1;
    }

    private void deserializeAndSpawnVillager(ItemStack item, Location loc) throws IOException {
        byte[] bytes = item.getItemMeta().getPersistentDataContainer()
                .get(villagerDataKey, PersistentDataType.BYTE_ARRAY);
        if (bytes == null) {
            throw new IOException("Missing villager_data PDC bytes");
        }

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            String profKeyStr = in.readUTF();
            String typeKeyStr = in.readUTF();
            int level = in.readInt();
            int experience = in.readInt();
            double health = in.readDouble();
            boolean hasName = in.readBoolean();
            Component customName = hasName ? GSON.deserialize(in.readUTF()) : null;

            int recipeCount = in.readInt();
            List<MerchantRecipe> recipes = new ArrayList<>(recipeCount);
            for (int i = 0; i < recipeCount; i++) {
                int resLen = in.readInt();
                byte[] resBytes = in.readNBytes(resLen);
                ItemStack result = ItemStack.deserializeBytes(resBytes);

                int ingCount = in.readInt();
                List<ItemStack> ingredients = new ArrayList<>(ingCount);
                for (int j = 0; j < ingCount; j++) {
                    int ingLen = in.readInt();
                    byte[] ingBytes = in.readNBytes(ingLen);
                    ingredients.add(ItemStack.deserializeBytes(ingBytes));
                }

                int uses = in.readInt();
                int maxUses = in.readInt();
                boolean xpReward = in.readBoolean();
                int villagerXp = in.readInt();
                float priceMult = in.readFloat();
                int demand = in.readInt();
                int specialPrice = in.readInt();

                MerchantRecipe recipe = new MerchantRecipe(
                        result, uses, maxUses, xpReward, villagerXp, priceMult, demand, specialPrice
                );
                recipe.setIngredients(ingredients);
                recipes.add(recipe);
            }

            Villager villager = loc.getWorld().spawn(loc, Villager.class, v -> {
                NamespacedKey profKey = NamespacedKey.fromString(profKeyStr);
                if (profKey != null) {
                    Villager.Profession prof = Registry.VILLAGER_PROFESSION.get(profKey);
                    if (prof != null) {
                        v.setProfession(prof);
                    }
                }
                NamespacedKey typeKey = NamespacedKey.fromString(typeKeyStr);
                if (typeKey != null) {
                    Villager.Type type = Registry.VILLAGER_TYPE.get(typeKey);
                    if (type != null) {
                        v.setVillagerType(type);
                    }
                }
                v.setAdult();
                v.setVillagerLevel(Math.max(1, level));
                v.setVillagerExperience(Math.max(0, experience));
                v.setRecipes(recipes);
                if (customName != null) {
                    v.customName(customName);
                    v.setCustomNameVisible(true);
                }
                if (health > 0) {
                    v.setHealth(Math.min(health, 20.0));
                }
            });
            villager.setRotation(loc.getYaw(), 0.0f);
        }
    }
}
