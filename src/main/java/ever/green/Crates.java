package ever.green;

import ever.green.listeners.CrateListener;
import ever.green.listeners.RewardEditorListener;
import ever.green.managers.ConfigManager;
import ever.green.managers.CrateManager;
import ever.green.utils.ColorUtil;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Crates extends JavaPlugin implements CommandExecutor, TabCompleter {

    private ConfigManager configManager;
    private CrateManager crateManager;
    private CrateListener crateListener;

    @Override
    public void onEnable() {
        this.configManager = new ConfigManager(this);
        this.crateManager = new CrateManager(this);
        this.crateListener = new CrateListener(this);

        getServer().getPluginManager().registerEvents(this.crateListener, this);
        getServer().getPluginManager().registerEvents(new RewardEditorListener(this), this);

        if (getCommand("evergreencrates") != null) {
            getCommand("evergreencrates").setExecutor(this);
            getCommand("evergreencrates").setTabCompleter(this);
        }
        if (getCommand("exchangekeys") != null) {
            getCommand("exchangekeys").setExecutor(this);
            getCommand("exchangekeys").setTabCompleter(this);
        }

        closeOpenCrateMenus();
        getLogger().info("EvergreenCrates initialized cleanly.");
    }

    @Override
    public void onDisable() {
        closeOpenCrateMenus();
        if (this.crateListener != null) {
            this.crateListener.shutdown();
        }
    }

    private void closeOpenCrateMenus() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                Inventory top = player.getOpenInventory().getTopInventory();
                if (top == null) continue;
                InventoryHolder holder = top.getHolder();
                if (holder instanceof CrateManager.PreviewHolder
                        || holder instanceof CrateManager.EditorHolder
                        || (holder != null && holder.getClass().getName().startsWith("ever.green.managers.CrateManager$"))) {
                    if (!(holder instanceof CrateManager.EditorHolder)) {
                        top.clear();
                    }
                    player.closeInventory();
                }
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (cmd.getName().equalsIgnoreCase("exchangekeys")
                || (args.length >= 1 && (args[0].equalsIgnoreCase("exchangekeys") || args[0].equalsIgnoreCase("convertkeys")))) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(ColorUtil.parse("&8» &cOnly players can exchange keys."));
                return true;
            }
            handleExchangeKeys(player);
            return true;
        }

        if (!sender.hasPermission("evergreencrates.admin")) {
            sender.sendMessage(ColorUtil.parse("&cNo permission."));
            return true;
        }

        if (args.length >= 2 && args[0].equalsIgnoreCase("editrewards")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Player only.");
                return true;
            }
            var crate = crateManager.getCrate(args[1]);
            if (crate == null) {
                sender.sendMessage(ColorUtil.parse("&cCrate not found: " + args[1]));
                return true;
            }
            player.openInventory(crateManager.createEditorInventory(crate));
            return true;
        }

        if (args.length >= 2 && args[0].equalsIgnoreCase("preview")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Player only.");
                return true;
            }
            var crate = crateManager.getCrate(args[1]);
            if (crate == null) {
                sender.sendMessage(ColorUtil.parse("&cCrate not found: " + args[1]));
                return true;
            }
            player.openInventory(crateManager.generatePreviewInventory(crate, player));
            return true;
        }

        if (args.length >= 3 && args[0].equalsIgnoreCase("givekey")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(ColorUtil.parse("&cPlayer offline."));
                return true;
            }
            var crate = crateManager.getCrate(args[2]);
            if (crate == null) {
                crate = crateManager.getCrateByKeyId(args[2]);
            }
            if (crate == null) {
                sender.sendMessage(ColorUtil.parse("&cCrate not found."));
                return true;
            }
            int amount = 1;
            if (args.length >= 4) {
                try {
                    amount = Integer.parseInt(args[3]);
                } catch (NumberFormatException e) {
                    sender.sendMessage(ColorUtil.parse("&cInvalid amount: " + args[3]));
                    return true;
                }
            }
            if (amount <= 0) {
                sender.sendMessage(ColorUtil.parse("&cAmount must be greater than 0."));
                return true;
            }
            ItemStack key = crateManager.buildKey(crate);
            int remaining = amount;
            int maxStack = Math.max(1, key.getMaxStackSize());
            while (remaining > 0) {
                int batch = Math.min(remaining, maxStack);
                ItemStack stack = key.clone();
                stack.setAmount(batch);
                var overflow = target.getInventory().addItem(stack);
                for (ItemStack extra : overflow.values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), extra);
                }
                remaining -= batch;
            }
            sender.sendMessage(ColorUtil.parse("&aGave &f" + amount + "x &a" + args[2] + " key to &f" + target.getName()));
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            crateManager.loadCrates();
            sender.sendMessage(ColorUtil.parse("&aCrates reloaded."));
            return true;
        }

        sender.sendMessage(ColorUtil.parse("&8» &#48ab76EvergreenCrates Commands"));
        sender.sendMessage(ColorUtil.parse(" &8• &#7db597/exchangekeys &8- &fExchange old crate keys for new ones"));
        sender.sendMessage(ColorUtil.parse(" &8• &#7db597/crate editrewards <cratename>"));
        sender.sendMessage(ColorUtil.parse(" &8• &#7db597/crate givekey <player> <cratename> [amount]"));
        sender.sendMessage(ColorUtil.parse(" &8• &#7db597/crate preview <cratename>"));
        sender.sendMessage(ColorUtil.parse(" &8• &#7db597/crate reload"));
        return true;
    }

    private void handleExchangeKeys(Player player) {
        CrateManager.KeyExchangeResult result = crateManager.exchangeLegacyKeys(player);
        if (result.totalConverted() <= 0) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.4f, 1.0f);
            player.sendMessage(ColorUtil.parse("&8» &7No old crate keys were found in your inventory."));
            return;
        }

        StringBuilder breakdown = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, Integer> entry : result.byKeyLabel().entrySet()) {
            if (!first) breakdown.append("&8, ");
            first = false;
            breakdown.append("&#7db597").append(entry.getValue()).append("x &f").append(entry.getKey());
        }

        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.25f);
        player.sendMessage(ColorUtil.parse(
                "&8» &#48ab76Exchanged &#7db597" + result.totalConverted()
                        + " &fold crate " + (result.totalConverted() == 1 ? "key" : "keys")
                        + " into new keys! &8(" + breakdown + "&8)"
        ));
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (command.getName().equalsIgnoreCase("exchangekeys")) return Collections.emptyList();
        if (!sender.hasPermission("evergreencrates.admin")) return Collections.emptyList();
        if (args.length == 1) {
            return filterPrefix(List.of("editrewards", "exchangekeys", "givekey", "preview", "reload"), args[0]);
        }
        if (args.length == 2) {
            if (args[0].equalsIgnoreCase("preview") || args[0].equalsIgnoreCase("editrewards")) {
                return filterPrefix(new ArrayList<>(crateManager.getCrates().keySet()), args[1]);
            }
            if (args[0].equalsIgnoreCase("givekey")) {
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
                return filterPrefix(names, args[1]);
            }
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("givekey")) {
            List<String> targets = new ArrayList<>(crateManager.getCrates().keySet());
            for (String keyId : crateManager.getConfiguredKeyIds()) {
                if (!targets.contains(keyId)) targets.add(keyId);
            }
            return filterPrefix(targets, args[2]);
        }
        return Collections.emptyList();
    }

    private List<String> filterPrefix(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ENGLISH);
        List<String> out = new ArrayList<>();
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ENGLISH).startsWith(lower)) out.add(opt);
        }
        Collections.sort(out);
        return out;
    }

    public ConfigManager getConfigManager() { return configManager; }
    public CrateManager getCrateManager() { return crateManager; }
}