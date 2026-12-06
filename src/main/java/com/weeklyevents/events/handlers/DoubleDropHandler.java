package com.weeklyevents.events.handlers;

import com.weeklyevents.ShiftsPlugin;
import com.weeklyevents.model.EventType;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class DoubleDropHandler implements Listener {
    private static final EnumSet<Material> ORE_MATERIALS = EnumSet.of(
            Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.NETHER_GOLD_ORE,
            Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE,
            Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE,
            Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE,
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.NETHER_QUARTZ_ORE,
            Material.ANCIENT_DEBRIS
    );

    private final ShiftsPlugin plugin;
    private final Set<String> placedOres = Collections.synchronizedSet(new HashSet<>());
    private volatile boolean dirty = false;
    private BukkitTask flushTask;

    public DoubleDropHandler(ShiftsPlugin plugin) {
        this.plugin = plugin;
    }

    public void initialize() {
        placedOres.clear();
        placedOres.addAll(plugin.getDataManager().getPlacedOres());
        dirty = false;

        if (flushTask != null) {
            flushTask.cancel();
        }
        flushTask = Bukkit.getScheduler().runTaskTimer(plugin, this::flushIfDirty, 1200L, 1200L);
    }

    public void shutdown() {
        if (flushTask != null) {
            flushTask.cancel();
            flushTask = null;
        }
        flushIfDirty();
    }

    public void flushIfDirty() {
        if (!dirty) {
            return;
        }
        List<String> snapshot;
        synchronized (placedOres) {
            snapshot = new ArrayList<>(placedOres);
        }
        plugin.getDataManager().setPlacedOres(snapshot);
        plugin.getDataManager().save();
        dirty = false;
    }

    public int getTrackedPlacedOreCount() {
        return placedOres.size();
    }

    public boolean isPlacedOre(Block block) {
        return placedOres.contains(toKey(block));
    }

    private boolean isTrackedOre(Material material) {
        if (material == Material.ANCIENT_DEBRIS && !plugin.getConfigManager().isDoubleDropIncludeAncientDebris()) {
            return false;
        }
        return ORE_MATERIALS.contains(material);
    }

    private String toKey(Block block) {
        return block.getWorld().getName() + ":" + block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private String toKey(String worldName, int x, int y, int z) {
        return worldName + ":" + x + "," + y + "," + z;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (isTrackedOre(block.getType())) {
            placedOres.add(toKey(block));
            dirty = true;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!isTrackedOre(block.getType())) {
            return;
        }
        // Only remove here when BlockDropItemEvent will not fire (Creative or drops disabled)
        if (!event.isDropItems() || event.getPlayer().getGameMode() == GameMode.CREATIVE) {
            if (placedOres.remove(toKey(block))) {
                dirty = true;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        shiftPistonBlocks(event.getBlocks(), event.getDirection());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        shiftPistonBlocks(event.getBlocks(), event.getDirection());
    }

    private void shiftPistonBlocks(List<Block> blocks, BlockFace direction) {
        if (blocks.isEmpty()) {
            return;
        }
        List<String> toRemove = new ArrayList<>();
        List<String> toAdd = new ArrayList<>();

        synchronized (placedOres) {
            for (Block block : blocks) {
                String oldKey = toKey(block);
                if (placedOres.contains(oldKey)) {
                    toRemove.add(oldKey);
                    toAdd.add(toKey(
                            block.getWorld().getName(),
                            block.getX() + direction.getModX(),
                            block.getY() + direction.getModY(),
                            block.getZ() + direction.getModZ()
                    ));
                }
            }
            if (!toRemove.isEmpty()) {
                toRemove.forEach(placedOres::remove);
                placedOres.addAll(toAdd);
                dirty = true;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        removeExplodedBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        removeExplodedBlocks(event.blockList());
    }

    private void removeExplodedBlocks(List<Block> blocks) {
        for (Block block : blocks) {
            if (placedOres.remove(toKey(block))) {
                dirty = true;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockDropItem(BlockDropItemEvent event) {
        Material blockType = event.getBlockState().getType();
        if (!isTrackedOre(blockType)) {
            return;
        }

        Block block = event.getBlock();
        boolean wasPlayerPlaced = placedOres.remove(toKey(block));
        if (wasPlayerPlaced) {
            dirty = true;
            return;
        }

        if (!plugin.getEventManager().isEventActive(EventType.DOUBLE_DROP)) {
            return;
        }

        List<Item> drops = event.getItems();
        if (drops.isEmpty()) {
            return;
        }

        if (ThreadLocalRandom.current().nextDouble() >= plugin.getConfigManager().getDoubleDropChance()) {
            return;
        }

        Location dropLoc = block.getLocation().toCenterLocation();
        World world = block.getWorld();
        for (Item itemEntity : drops) {
            ItemStack extra = itemEntity.getItemStack().clone();
            if (extra.getType() != Material.AIR && extra.getAmount() > 0) {
                world.dropItemNaturally(dropLoc, extra);
            }
        }

        world.spawnParticle(Particle.HAPPY_VILLAGER, dropLoc, 12, 0.35, 0.35, 0.35, 0.02);
        Player player = event.getPlayer();
        player.playSound(dropLoc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
        plugin.getMessageManager().sendActionBar(player, "doubledrop.actionbar");
    }
}
