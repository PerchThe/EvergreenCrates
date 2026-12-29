package ever.green;

import ever.green.listeners.CrateListener;
import ever.green.listeners.RewardEditorListener;
import ever.green.managers.ConfigManager;
import ever.green.managers.CrateManager;
import ever.green.utils.ColorUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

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

        getLogger().info("EvergreenCrates initialized cleanly.");
    }

    @Override
    public void onDisable() {
        if (this.crateListener != null) {
            this.crateListener.shutdown();
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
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

        sender.sendMessage(ColorUtil.parse("&e/crates editrewards <cratename>"));
        sender.sendMessage(ColorUtil.parse("&e/crates givekey <player> <cratename> [amount]"));
        sender.sendMessage(ColorUtil.parse("&e/crates preview <cratename>"));
        sender.sendMessage(ColorUtil.parse("&e/crates reload"));
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission("evergreencrates.admin")) return Collections.emptyList();
        if (args.length == 1) {
            return filterPrefix(List.of("editrewards", "givekey", "preview", "reload"), args[0]);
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