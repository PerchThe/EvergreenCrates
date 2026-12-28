package ever.green.listeners;

import ever.green.Crates;
import ever.green.managers.CrateManager;
import ever.green.utils.ColorUtil;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;

public class CrateListener implements Listener {

    private final Crates plugin;
    private final CrateManager crateManager;
    private final NamespacedKey displayItemTag;
    private final Set<Item> activeDisplayItems = new HashSet<>();
    private final Map<UUID, List<ActiveOpening>> activeOpenings = new HashMap<>();

    private static class ActiveOpening {
        final ItemStack keyTemplate;
        final BukkitRunnable task;
        int remaining;

        ActiveOpening(ItemStack keyTemplate, int remaining, BukkitRunnable task) {
            this.keyTemplate = keyTemplate;
            this.remaining = remaining;
            this.task = task;
        }
    }

    public CrateListener(Crates plugin) {
        this.plugin = plugin;
        this.crateManager = plugin.getCrateManager();
        this.displayItemTag = new NamespacedKey(plugin, "crate_display_item");
    }

    private boolean isDisplayItem(Item item) {
        return item != null && item.getPersistentDataContainer().has(displayItemTag, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        if (isDisplayItem(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPickup(EntityPickupItemEvent event) {
        if (isDisplayItem(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemMerge(ItemMergeEvent event) {
        if (isDisplayItem(event.getEntity()) || isDisplayItem(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        refundPendingOpenings(event.getPlayer());
    }

    public void shutdown() {
        for (UUID uuid : new ArrayList<>(activeOpenings.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                refundPendingOpenings(player);
            } else {
                List<ActiveOpening> list = activeOpenings.remove(uuid);
                if (list != null) {
                    for (ActiveOpening opening : list) {
                        opening.task.cancel();
                    }
                }
            }
        }
        activeOpenings.clear();

        for (Item item : new ArrayList<>(activeDisplayItems)) {
            if (item != null && item.isValid()) {
                item.remove();
            }
        }
        activeDisplayItems.clear();
    }

    private void refundPendingOpenings(Player player) {
        List<ActiveOpening> list = activeOpenings.remove(player.getUniqueId());
        if (list == null || list.isEmpty()) return;

        for (ActiveOpening opening : list) {
            opening.task.cancel();
            int refund = opening.remaining;
            opening.remaining = 0;
            if (refund > 0 && opening.keyTemplate != null) {
                giveOrDrop(player, opening.keyTemplate, refund);
            }
        }
    }

    private void giveOrDrop(Player player, ItemStack template, int amount) {
        if (template == null || amount <= 0) return;
        int remaining = amount;
        int maxStack = Math.max(1, template.getMaxStackSize());
        while (remaining > 0) {
            int batch = Math.min(remaining, maxStack);
            ItemStack stack = template.clone();
            stack.setAmount(batch);
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
            for (ItemStack extra : overflow.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), extra);
            }
            remaining -= batch;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKeyPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (crateManager.resolveKeyCrateId(item) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;

        Player player = event.getPlayer();
        Block clickedBlock = event.getClickedBlock();

        if (clickedBlock != null) {
            String crateId = crateManager.getCrateAtBlock(clickedBlock);
            if (crateId != null) {
                event.setCancelled(true);
                FileConfiguration config = crateManager.getCrate(crateId);
                if (config == null) return;

                if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
                    player.openInventory(crateManager.generatePreviewInventory(config, player));
                    return;
                }

                if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
                    ItemStack hand = player.getInventory().getItemInMainHand();

                    if (crateManager.isValidKeyForCrate(hand, crateId)) {
                        processCrateOpening(player, hand, crateId, config, clickedBlock.getLocation());
                    } else {
                        player.sendMessage(ColorUtil.parse("&cYou need a valid key to open this crate! Left-click to preview.").decoration(TextDecoration.ITALIC, false));
                    }
                }
            }
        }
    }

    private void processCrateOpening(Player player, ItemStack hand, String crateId, FileConfiguration config, Location blockLoc) {
        // Validate crate has rollable rewards BEFORE consuming any key
        ConfigurationSection rewardsSec = crateManager.getRewardsSection(config);
        if (rewardsSec == null || rewardsSec.getKeys(false).isEmpty()) {
            player.sendMessage(ColorUtil.parse("&cThis crate currently has no configured rewards.").decoration(TextDecoration.ITALIC, false));
            return;
        }
        boolean decayEnabled = config.getBoolean("decay.enabled", false);
        double decayFactor = config.getDouble("decay.factor", 0.8);
        double checkWeight = 0.0;
        for (String key : rewardsSec.getKeys(false)) {
            double base = crateManager.getWeight(rewardsSec, key);
            if (base > 0) {
                checkWeight += crateManager.getPlayerRewardWeight(player, crateId, key, base, decayFactor, decayEnabled);
            }
        }
        if (checkWeight <= 0.0) {
            player.sendMessage(ColorUtil.parse("&cThis crate currently has no valid rewards.").decoration(TextDecoration.ITALIC, false));
            return;
        }

        int emptySlots = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) emptySlots++;
        }

        int requestedAmount = player.isSneaking() ? Math.min(10, hand.getAmount()) : 1;
        int amountToOpen = Math.min(requestedAmount, emptySlots);

        if (amountToOpen <= 0) {
            player.sendMessage(ColorUtil.parse("&cYou do not have enough inventory space to open this crate.").decoration(TextDecoration.ITALIC, false));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0f, 1.0f);
            return;
        }

        if (amountToOpen < requestedAmount && player.isSneaking()) {
            player.sendMessage(ColorUtil.parse("&eOnly opening &f" + amountToOpen + " &ecrates due to limited inventory space.").decoration(TextDecoration.ITALIC, false));
        }

        ItemStack keyTemplate = hand.clone();
        keyTemplate.setAmount(1);
        hand.subtract(amountToOpen);
        startCrateAnimation(player, keyTemplate, crateId, config, blockLoc, amountToOpen);
    }

    private String rollRewardKey(Player player, String crateId, ConfigurationSection rewardsSec, boolean decayEnabled, double decayFactor) {
        Map<String, Double> pool = new LinkedHashMap<>();
        double totalWeight = 0.0;

        for (String key : rewardsSec.getKeys(false)) {
            double base = crateManager.getWeight(rewardsSec, key);
            if (base <= 0) continue;
            double effective = crateManager.getPlayerRewardWeight(player, crateId, key, base, decayFactor, decayEnabled);
            if (effective <= 0) continue;
            pool.put(key, effective);
            totalWeight += effective;
        }
        if (totalWeight <= 0.0 || pool.isEmpty()) return null;

        double random = Math.random() * totalWeight;
        double current = 0.0;
        String lastKey = null;

        for (Map.Entry<String, Double> entry : pool.entrySet()) {
            lastKey = entry.getKey();
            current += entry.getValue();
            if (random <= current) {
                return entry.getKey();
            }
        }
        return lastKey;
    }

    private void startCrateAnimation(Player player, ItemStack keyTemplate, String crateId, FileConfiguration config, Location blockLoc, int amount) {
        ConfigurationSection rewardsSec = crateManager.getRewardsSection(config);
        if (rewardsSec == null) {
            giveOrDrop(player, keyTemplate, amount);
            return;
        }

        boolean decayEnabled = config.getBoolean("decay.enabled", false);
        double decayFactor = config.getDouble("decay.factor", 0.8);

        final ActiveOpening[] holder = new ActiveOpening[1];
        BukkitRunnable task = new BukkitRunnable() {
            @Override
            public void run() {
                ActiveOpening state = holder[0];
                if (state == null || state.remaining <= 0) {
                    cleanupOpening(player.getUniqueId(), state);
                    this.cancel();
                    return;
                }
                if (!player.isOnline()) {
                    // Refund handled by PlayerQuitEvent if still tracked
                    cleanupOpening(player.getUniqueId(), state);
                    this.cancel();
                    return;
                }

                String wonKey = rollRewardKey(player, crateId, rewardsSec, decayEnabled, decayFactor);
                if (wonKey == null) {
                    int refund = state.remaining;
                    state.remaining = 0;
                    giveOrDrop(player, keyTemplate, refund);
                    cleanupOpening(player.getUniqueId(), state);
                    this.cancel();
                    return;
                }

                state.remaining--;

                if (decayEnabled) {
                    String safeCrate = crateId.replaceAll("[^a-z0-9._-]", "").toLowerCase();
                    String safeReward = wonKey.replaceAll("[^a-z0-9._-]", "").toLowerCase();
                    if (safeCrate.isEmpty()) safeCrate = "crate";
                    if (safeReward.isEmpty()) safeReward = String.valueOf(Math.abs(wonKey.hashCode()));

                    NamespacedKey winsPDC = new NamespacedKey(plugin, "w_" + safeCrate + "_" + safeReward);
                    int currentWins = player.getPersistentDataContainer().getOrDefault(winsPDC, PersistentDataType.INTEGER, 0);
                    player.getPersistentDataContainer().set(winsPDC, PersistentDataType.INTEGER, currentWins + 1);
                }

                ConfigurationSection wonSec = rewardsSec.getConfigurationSection(wonKey);
                ItemStack displayItem = crateManager.buildDisplayItem(wonSec);

                Location dropLoc = blockLoc.clone().add(0.5, 1.2, 0.5);
                if (dropLoc.getWorld() != null) {
                    Item dropped = dropLoc.getWorld().dropItem(dropLoc, displayItem);
                    dropped.getPersistentDataContainer().set(displayItemTag, PersistentDataType.BYTE, (byte) 1);
                    dropped.setPickupDelay(Integer.MAX_VALUE);
                    dropped.setCanMobPickup(false);
                    dropped.setCanPlayerPickup(false);
                    dropped.setPersistent(false);
                    dropped.setCustomNameVisible(true);
                    activeDisplayItems.add(dropped);

                    if (displayItem.hasItemMeta() && displayItem.getItemMeta().hasDisplayName()) {
                        dropped.customName(displayItem.getItemMeta().displayName());
                    }

                    double xVel = (Math.random() * 0.2) - 0.1;
                    double zVel = (Math.random() * 0.2) - 0.1;
                    dropped.setVelocity(new Vector(xVel, 0.35, zVel));

                    dropLoc.getWorld().playSound(dropLoc, Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.2f);

                    new BukkitRunnable() {
                        @Override
                        public void run() {
                            activeDisplayItems.remove(dropped);
                            if (dropped.isValid()) {
                                dropped.getWorld().spawnParticle(Particle.END_ROD, dropped.getLocation(), 10, 0.1, 0.1, 0.1, 0.05);
                                dropped.remove();
                            }
                        }
                    }.runTaskLater(plugin, 40L);
                }

                dispatchReward(player, wonSec);

                if (state.remaining <= 0) {
                    cleanupOpening(player.getUniqueId(), state);
                    this.cancel();
                }
            }
        };

        ActiveOpening opening = new ActiveOpening(keyTemplate, amount, task);
        holder[0] = opening;
        activeOpenings.computeIfAbsent(player.getUniqueId(), k -> new ArrayList<>()).add(opening);
        task.runTaskTimer(plugin, 0L, 5L);
    }

    private void cleanupOpening(UUID uuid, ActiveOpening opening) {
        List<ActiveOpening> list = activeOpenings.get(uuid);
        if (list != null) {
            list.remove(opening);
            if (list.isEmpty()) {
                activeOpenings.remove(uuid);
            }
        }
    }

    private void dispatchReward(Player player, ConfigurationSection wonSec) {
        if (wonSec == null) return;
        String type = wonSec.getString("Type", wonSec.getString("type", "COMMAND"));

        if ("COMMAND".equalsIgnoreCase(type)) {
            List<String> cmds = wonSec.getStringList("Commands");
            if (cmds.isEmpty()) cmds = wonSec.getStringList("commands");

            for (String cmd : cmds) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player_name%", player.getName()).replace("%player%", player.getName()));
            }
        } else if ("ITEM".equalsIgnoreCase(type) && wonSec.contains("item")) {
            ItemStack reward = wonSec.getItemStack("item");
            if (reward != null) {
                Map<Integer, ItemStack> overflow = player.getInventory().addItem(reward.clone());
                for (ItemStack extra : overflow.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), extra);
                }
            }
        }
    }
}