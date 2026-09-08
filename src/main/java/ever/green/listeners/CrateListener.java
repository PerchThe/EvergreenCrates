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
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CrateListener implements Listener {

    private final Crates plugin;
    private final CrateManager crateManager;

    public CrateListener(Crates plugin) {
        this.plugin = plugin;
        this.crateManager = plugin.getCrateManager();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKeyPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (crateManager.resolveKeyCrateId(item) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;

        Player player = event.getPlayer();
        Block clickedBlock = event.getClickedBlock();

        if (clickedBlock != null) {
            String crateId = crateManager.getCrateAtBlock(clickedBlock);
            if (crateId != null) {
                event.setCancelled(true);
                FileConfiguration config = crateManager.getCrate(crateId);

                if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
                    player.openInventory(crateManager.generatePreviewInventory(config, player));
                    return;
                }

                if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
                    ItemStack hand = player.getInventory().getItemInMainHand();
                    String heldKeyCrateId = crateManager.resolveKeyCrateId(hand);

                    if (heldKeyCrateId != null && heldKeyCrateId.equalsIgnoreCase(crateId)) {
                        processCrateOpening(player, hand, crateId, config, clickedBlock.getLocation());
                    } else {
                        player.sendMessage(ColorUtil.parse("&cYou need a valid key to open this crate! Left-click to preview.").decoration(TextDecoration.ITALIC, false));
                    }
                }
            }
        }
    }

    private void processCrateOpening(Player player, ItemStack hand, String crateId, FileConfiguration config, Location blockLoc) {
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

        hand.subtract(amountToOpen);
        startCrateAnimation(player, crateId, config, blockLoc, amountToOpen);
    }

    private void startCrateAnimation(Player player, String crateId, FileConfiguration config, Location blockLoc, int amount) {
        ConfigurationSection rewardsSec = crateManager.getRewardsSection(config);
        if (rewardsSec == null) return; // Fixes the silent crash

        boolean decayEnabled = config.getBoolean("decay.enabled", false);
        double decayFactor = config.getDouble("decay.factor", 0.8);

        List<String> wonKeys = new ArrayList<>();
        for (int i = 0; i < amount; i++) {
            Map<String, Double> pool = new HashMap<>();
            double totalWeight = 0.0;

            for (String key : rewardsSec.getKeys(false)) {
                // Dynamically fetch Weight or base-weight seamlessly
                double base = crateManager.getWeight(rewardsSec, key);
                double effective = crateManager.getPlayerRewardWeight(player, crateId, key, base, decayFactor, decayEnabled);
                pool.put(key, effective);
                totalWeight += effective;
            }

            double random = Math.random() * totalWeight;
            double current = 0.0;

            for (Map.Entry<String, Double> entry : pool.entrySet()) {
                current += entry.getValue();
                if (random <= current) {
                    wonKeys.add(entry.getKey());

                    if (decayEnabled) {
                        String safeCrate = crateId.replaceAll("[^a-z0-9._-]", "").toLowerCase();
                        String safeReward = entry.getKey().replaceAll("[^a-z0-9._-]", "").toLowerCase();
                        if (safeCrate.isEmpty()) safeCrate = "crate";
                        if (safeReward.isEmpty()) safeReward = String.valueOf(Math.abs(entry.getKey().hashCode()));

                        NamespacedKey winsPDC = new NamespacedKey(plugin, "w_" + safeCrate + "_" + safeReward);
                        int currentWins = player.getPersistentDataContainer().getOrDefault(winsPDC, PersistentDataType.INTEGER, 0);
                        player.getPersistentDataContainer().set(winsPDC, PersistentDataType.INTEGER, currentWins + 1);
                    }
                    break;
                }
            }
        }

        new BukkitRunnable() {
            int count = 0;

            @Override
            public void run() {
                if (count >= wonKeys.size()) {
                    this.cancel();
                    return;
                }

                String wonKey = wonKeys.get(count);
                ConfigurationSection wonSec = rewardsSec.getConfigurationSection(wonKey);
                ItemStack displayItem = crateManager.buildDisplayItem(wonSec);

                Location dropLoc = blockLoc.clone().add(0.5, 1.2, 0.5);
                Item dropped = dropLoc.getWorld().dropItem(dropLoc, displayItem);
                dropped.setPickupDelay(Integer.MAX_VALUE);
                dropped.setCustomNameVisible(true);

                if (displayItem.hasItemMeta() && displayItem.getItemMeta().hasDisplayName()) {
                    dropped.customName(displayItem.getItemMeta().displayName());
                }

                double xVel = (Math.random() * 0.2) - 0.1;
                double zVel = (Math.random() * 0.2) - 0.1;
                dropped.setVelocity(new Vector(xVel, 0.35, zVel));

                dropLoc.getWorld().playSound(dropLoc, Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.2f);

                dispatchReward(player, wonSec);

                new BukkitRunnable() {
                    @Override
                    public void run() {
                        if (dropped.isValid()) {
                            dropped.getWorld().spawnParticle(Particle.END_ROD, dropped.getLocation(), 10, 0.1, 0.1, 0.1, 0.05);
                            dropped.remove();
                        }
                    }
                }.runTaskLater(plugin, 40L);

                count++;
            }
        }.runTaskTimer(plugin, 0L, 5L);
    }

    private void dispatchReward(Player player, ConfigurationSection wonSec) {
        String type = wonSec.getString("Type", wonSec.getString("type", "COMMAND"));

        if ("COMMAND".equalsIgnoreCase(type)) {
            List<String> cmds = wonSec.getStringList("Commands");
            if (cmds.isEmpty()) cmds = wonSec.getStringList("commands");

            for (String cmd : cmds) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player_name%", player.getName()).replace("%player%", player.getName()));
            }
        } else if ("ITEM".equalsIgnoreCase(type) && wonSec.contains("item")) {
            ItemStack reward = wonSec.getItemStack("item");
            if (reward != null) player.getInventory().addItem(reward.clone());
        }
    }
}