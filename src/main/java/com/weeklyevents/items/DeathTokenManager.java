package com.weeklyevents.items;

import com.weeklyevents.ShiftsPlugin;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public class DeathTokenManager implements Listener {
    private final ShiftsPlugin plugin;
    private final NamespacedKey tokenFlagKey;
    private final NamespacedKey tokenIdKey;
    private final NamespacedKey recipeKey;
    private volatile boolean debugForceChestDrop = false;

    public DeathTokenManager(ShiftsPlugin plugin) {
        this.plugin = plugin;
        this.tokenFlagKey = new NamespacedKey(plugin, "death_token");
        this.tokenIdKey = new NamespacedKey(plugin, "death_token_id");
        this.recipeKey = new NamespacedKey(plugin, "death_safe_token");
    }

    public void registerRecipe() {
        Bukkit.removeRecipe(recipeKey);
        ItemStack result = createToken(plugin.getConfigManager().getDefaultLanguage());
        ShapedRecipe recipe = new ShapedRecipe(recipeKey, result);
        recipe.shape("NHN", "RTD", "GSG");
        recipe.setIngredient('N', Material.NETHERITE_INGOT);
        recipe.setIngredient('H', Material.HEAVY_CORE);
        recipe.setIngredient('R', Material.RECOVERY_COMPASS);
        recipe.setIngredient('T', Material.TOTEM_OF_UNDYING);
        recipe.setIngredient('D', Material.MUSIC_DISC_5);
        recipe.setIngredient('G', Material.ENCHANTED_GOLDEN_APPLE);
        recipe.setIngredient('S', Material.NETHER_STAR);
        Bukkit.addRecipe(recipe);
    }

    public ItemStack createToken(String lang) {
        ItemStack item = new ItemStack(Material.GOLD_INGOT);
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.setEnchantmentGlintOverride(true);
        meta.displayName(plugin.getMessageManager().getForLang(lang, "token.name"));

        List<String> rawLore = plugin.getMessageManager().getRawList(lang, "token.lore");
        List<Component> lore = rawLore.stream()
                .map(line -> plugin.getMessageManager().parse(line))
                .toList();
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(tokenFlagKey, PersistentDataType.BYTE, (byte) 1);
        pdc.set(tokenIdKey, PersistentDataType.STRING, UUID.randomUUID().toString());
        item.setItemMeta(meta);
        return item;
    }

    public boolean isDeathToken(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) {
            return false;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        Byte flag = pdc.get(tokenFlagKey, PersistentDataType.BYTE);
        String id = pdc.get(tokenIdKey, PersistentDataType.STRING);
        return flag != null && flag == (byte) 1 && id != null && !id.isEmpty();
    }

    private boolean isOurRecipe(Recipe recipe) {
        return recipe instanceof ShapedRecipe shaped && shaped.getKey().equals(recipeKey);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        for (ItemStack matrixItem : inv.getMatrix()) {
            if (isDeathToken(matrixItem)) {
                inv.setResult(null);
                return;
            }
        }

        if (isOurRecipe(event.getRecipe())) {
            String lang = plugin.getConfigManager().getDefaultLanguage();
            for (HumanEntity viewer : event.getViewers()) {
                if (viewer instanceof Player player) {
                    lang = plugin.getMessageManager().resolveLanguage(player);
                    break;
                }
            }
            inv.setResult(createToken(lang));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCraftItem(CraftItemEvent event) {
        if (!isOurRecipe(event.getRecipe())) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        String lang = plugin.getMessageManager().resolveLanguage(player);

        if (event.isShiftClick()) {
            event.setCancelled(true);
            if (player.getInventory().firstEmpty() == -1) {
                return;
            }
            CraftingInventory inv = event.getInventory();
            ItemStack[] matrix = inv.getMatrix();
            for (int i = 0; i < matrix.length; i++) {
                ItemStack slot = matrix[i];
                if (slot != null && slot.getType() != Material.AIR) {
                    if (slot.getAmount() > 1) {
                        slot.setAmount(slot.getAmount() - 1);
                    } else {
                        matrix[i] = null;
                    }
                }
            }
            inv.setMatrix(matrix);
            player.getInventory().addItem(createToken(lang));
            player.updateInventory();
            return;
        }

        // Regular click: mint a fresh token with a unique UUID
        event.setCurrentItem(createToken(lang));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        ItemStack first = event.getInventory().getFirstItem();
        ItemStack second = event.getInventory().getSecondItem();
        if (isDeathToken(first) || isDeathToken(second)) {
            event.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (plugin.getGracePeriodManager().isActive()) {
            return;
        }
        if (event.getKeepInventory()) {
            return;
        }

        Player player = event.getEntity();
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getContents();

        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (isDeathToken(item)) {
                if (item.getAmount() > 1) {
                    item.setAmount(item.getAmount() - 1);
                } else {
                    inv.setItem(i, null);
                }

                event.setKeepInventory(true);
                event.getDrops().clear();
                event.setKeepLevel(true);
                event.setDroppedExp(0);

                player.playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 0.8f, 1.1f);
                plugin.getMessageManager().send(player, "token.consumed");
                return;
            }
        }
    }

    public boolean isDebugForceChestDrop() {
        return debugForceChestDrop;
    }

    public void setDebugForceChestDrop(boolean debugForceChestDrop) {
        this.debugForceChestDrop = debugForceChestDrop;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onLootGenerate(LootGenerateEvent event) {
        if (!debugForceChestDrop && !plugin.getConfigManager().isDeathTokenChestDropEnabled()) {
            return;
        }
        if (!(event.getEntity() instanceof Player player) || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        var lootTable = event.getLootTable();
        if (lootTable == null || lootTable.getKey() == null) {
            return;
        }
        String keyPath = lootTable.getKey().getKey().toLowerCase(Locale.ROOT);
        if (keyPath.equals("chests/spawn_bonus_chest")
                || keyPath.startsWith("entities/")
                || keyPath.startsWith("gameplay/")
                || keyPath.startsWith("spawners/")
                || keyPath.startsWith("archaeology/")) {
            return;
        }
        boolean isStructureChest = event.getInventoryHolder() != null
                || keyPath.startsWith("chests/")
                || keyPath.contains("chest");
        if (!isStructureChest) {
            return;
        }

        double chance = debugForceChestDrop ? 1.0 : plugin.getConfigManager().getDeathTokenChestDropChance();
        if (!debugForceChestDrop && plugin.getEventManager().isEventActive(com.weeklyevents.model.EventType.TREASURE_HUNTER)) {
            chance = Math.min(1.0, chance * plugin.getConfigManager().getTreasureHunterTokenMultiplier());
        }
        if (chance <= 0.0 || ThreadLocalRandom.current().nextDouble() >= chance) {
            return;
        }

        String lang = plugin.getMessageManager().resolveLanguage(player);
        event.getLoot().add(createToken(lang));
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.35f);
        plugin.getMessageManager().send(player, "token.chest-found");
    }
}
