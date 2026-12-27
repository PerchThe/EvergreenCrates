package ever.green.managers;

import ever.green.Crates;
import ever.green.utils.ColorUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CrateManager {

    private final Crates plugin;
    private final Map<String, FileConfiguration> crates = new HashMap<>();
    private final Map<String, File> crateFiles = new HashMap<>();
    private final Map<String, String> blockToCrateMap = new HashMap<>();
    private final Map<String, String> voucherPermCache = new HashMap<>();

    public final NamespacedKey KEY_TAG;
    public final NamespacedKey EXCELLENT_KEY_PDC;

    public static class PreviewHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    public static class EditorHolder implements InventoryHolder {
        private final String crateId;
        public EditorHolder(String crateId) { this.crateId = crateId; }
        public String getCrateId() { return crateId; }
        @Override public Inventory getInventory() { return null; }
    }

    public CrateManager(Crates plugin) {
        this.plugin = plugin;
        this.KEY_TAG = new NamespacedKey(plugin, "crate_key_id");
        this.EXCELLENT_KEY_PDC = new NamespacedKey("excellentcrates", "crate_key.id");
        loadCrates();
    }

    public void loadCrates() {
        crates.clear();
        crateFiles.clear();
        blockToCrateMap.clear();
        voucherPermCache.clear();

        File folder = new File(plugin.getDataFolder(), "crates");
        if (!folder.exists()) folder.mkdirs();

        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) return;

        for (File file : files) {
            String id = file.getName().replace(".yml", "").toLowerCase();
            FileConfiguration cfg = YamlConfiguration.loadConfiguration(file);
            crates.put(id, cfg);
            crateFiles.put(id, file);

            if (cfg.contains("block.positions") || cfg.contains("Block.Positions")) {
                List<String> positions = cfg.contains("Block.Positions") ? cfg.getStringList("Block.Positions") : cfg.getStringList("block.positions");
                for (String pos : positions) {
                    blockToCrateMap.put(pos.trim().toLowerCase(), id);
                }
            }
        }
        plugin.getLogger().info("Loaded " + crates.size() + " crate configurations.");
    }

    public FileConfiguration getCrate(String id) {
        return crates.get(id.toLowerCase());
    }

    public String getCrateAtBlock(Block block) {
        String key = block.getX() + "," + block.getY() + "," + block.getZ() + "," + block.getWorld().getName().toLowerCase();
        return blockToCrateMap.get(key);
    }

    public ConfigurationSection getRewardsSection(FileConfiguration config) {
        if (config.contains("Rewards.List")) return config.getConfigurationSection("Rewards.List");
        return config.getConfigurationSection("rewards");
    }

    public double getWeight(ConfigurationSection rewardsSec, String key) {
        if (rewardsSec.contains(key + ".Weight")) return rewardsSec.getDouble(key + ".Weight");
        return rewardsSec.getDouble(key + ".base-weight", 10.0);
    }

    public int getRewardRows(FileConfiguration config) {
        return Math.clamp(config.getInt("gui.reward-rows", 3), 1, 3);
    }

    public int getTotalSlots(FileConfiguration config) {
        return (getRewardRows(config) + 2) * 9;
    }

    public ItemStack getBorderItem(FileConfiguration config) {
        String matName = config.getString("gui.border-material", "BLACK_STAINED_GLASS_PANE");
        Material mat = Material.matchMaterial(matName);
        if (mat == null) mat = Material.BLACK_STAINED_GLASS_PANE;

        ItemStack glass = new ItemStack(mat);
        ItemMeta meta = glass.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.empty());
            glass.setItemMeta(meta);
        }
        return glass;
    }

    public Inventory createEditorInventory(FileConfiguration config) {
        int slots = getTotalSlots(config);
        String crateId = getCrateId(config);
        Component title = ColorUtil.parse("&8Editing: " + crateId).decoration(TextDecoration.ITALIC, false);

        Inventory inv = Bukkit.createInventory(new EditorHolder(crateId), slots, title);

        ItemStack border = getBorderItem(config);
        for (int i = 0; i < 9; i++) inv.setItem(i, border);
        for (int i = slots - 9; i < slots; i++) inv.setItem(i, border);

        ConfigurationSection rewardsSec = getRewardsSection(config);
        if (rewardsSec != null) {
            int currentSlot = 9;
            for (String key : rewardsSec.getKeys(false)) {
                if (currentSlot >= slots - 9) break;
                ItemStack item = rewardsSec.getItemStack(key + ".item");
                if (item != null) inv.setItem(currentSlot++, item.clone());
            }
        }
        return inv;
    }

    public void saveEditorInventory(String crateId, Inventory inv) throws IOException {
        File file = crateFiles.get(crateId.toLowerCase());
        FileConfiguration config = crates.get(crateId.toLowerCase());
        if (file == null || config == null) return;

        config.set("rewards", null);
        config.set("Rewards", null);

        int slots = inv.getSize();
        int rewardIndex = 1;

        for (int i = 9; i < slots - 9; i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir()) continue;

            config.set("rewards." + rewardIndex + ".type", "ITEM");
            config.set("rewards." + rewardIndex + ".base-weight", 10.0);
            config.set("rewards." + rewardIndex + ".item", item);
            rewardIndex++;
        }

        config.save(file);
        loadCrates();
    }

    public double getPlayerRewardWeight(Player player, String crateId, String rewardKey, double baseWeight, double decayFactor, boolean decayEnabled) {
        if (!decayEnabled) return baseWeight;

        // Strip Unicode characters so NamespacedKey doesn't crash the logic loop
        String safeCrate = crateId.replaceAll("[^a-z0-9._-]", "").toLowerCase();
        String safeReward = rewardKey.replaceAll("[^a-z0-9._-]", "").toLowerCase();
        if (safeCrate.isEmpty()) safeCrate = "crate";
        if (safeReward.isEmpty()) safeReward = String.valueOf(Math.abs(rewardKey.hashCode()));

        NamespacedKey winsKey = new NamespacedKey(plugin, "w_" + safeCrate + "_" + safeReward);
        int timesWon = player.getPersistentDataContainer().getOrDefault(winsKey, PersistentDataType.INTEGER, 0);
        return baseWeight * Math.pow(decayFactor, timesWon);
    }

    public Inventory generatePreviewInventory(FileConfiguration config, Player player) {
        int slots = getTotalSlots(config);
        String crateId = getCrateId(config);
        String titleStr = config.contains("Name") ? config.getString("Name") : config.getString("gui.title", "Preview");

        Inventory inv = Bukkit.createInventory(new PreviewHolder(), slots, ColorUtil.parse(titleStr).decoration(TextDecoration.ITALIC, false));

        ItemStack border = getBorderItem(config);
        for (int i = 0; i < 9; i++) inv.setItem(i, border);
        for (int i = slots - 9; i < slots; i++) inv.setItem(i, border);

        ConfigurationSection rewardsSec = getRewardsSection(config);
        if (rewardsSec == null) return inv;

        boolean decayEnabled = config.getBoolean("decay.enabled", false);
        double decayFactor = config.getDouble("decay.factor", 0.8);

        double totalWeight = 0.0;
        Map<String, Double> weights = new HashMap<>();

        for (String key : rewardsSec.getKeys(false)) {
            double base = getWeight(rewardsSec, key);
            double effective = getPlayerRewardWeight(player, crateId, key, base, decayFactor, decayEnabled);
            weights.put(key, effective);
            totalWeight += effective;
        }

        int currentSlot = 9;
        for (String key : rewardsSec.getKeys(false)) {
            if (currentSlot >= slots - 9) break;

            ConfigurationSection rewardSec = rewardsSec.getConfigurationSection(key);
            ItemStack display = buildDisplayItem(rewardSec);
            double chance = totalWeight > 0 ? (weights.get(key) / totalWeight) * 100.0 : 0.0;
            formatItemChance(display, chance);
            appendTagOwnershipLore(display, rewardSec, player);

            inv.setItem(currentSlot++, display);
        }

        return inv;
    }

    private void appendTagOwnershipLore(ItemStack item, ConfigurationSection rewardSec, Player player) {
        if (item == null || rewardSec == null || player == null) return;
        String perm = resolveTagPermission(rewardSec);
        if (perm == null || perm.isEmpty()) return;

        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        List<Component> lore = meta.hasLore() && meta.lore() != null
                ? new ArrayList<>(meta.lore())
                : new ArrayList<>();
        boolean owned = playerOwnsTag(player, perm);
        lore.add(Component.empty());
        lore.add(ColorUtil.parse(owned ? "&#48ab76✔ Owned" : "&c✘ Not Owned")
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        item.setItemMeta(meta);
    }

    private boolean playerOwnsTag(Player player, String perm) {
        if (!player.isOp() && !player.hasPermission("*")) {
            return player.hasPermission(perm);
        }
        // For OP / wildcard staff, check explicit LuckPerms node so unowned tags show as Not Owned
        if (Bukkit.getPluginManager().getPlugin("LuckPerms") != null) {
            try {
                Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
                Object lp = providerClass.getMethod("get").invoke(null);
                Object userManager = lp.getClass().getMethod("getUserManager").invoke(lp);
                Object user = userManager.getClass().getMethod("getUser", UUID.class).invoke(userManager, player.getUniqueId());
                if (user != null) {
                    Collection<?> nodes = (Collection<?>) user.getClass().getMethod("getNodes").invoke(user);
                    for (Object node : nodes) {
                        Boolean value = (Boolean) node.getClass().getMethod("getValue").invoke(node);
                        String key = (String) node.getClass().getMethod("getKey").invoke(node);
                        if (Boolean.TRUE.equals(value) && key != null && key.equalsIgnoreCase(perm)) {
                            return true;
                        }
                    }
                    return false;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private String resolveTagPermission(ConfigurationSection rewardSec) {
        List<String> commands = rewardSec.getStringList("commands");
        if (commands.isEmpty()) commands = rewardSec.getStringList("Commands");
        if (commands.isEmpty()) return null;

        Pattern lpPerm = Pattern.compile("(?i)permission\\s+set\\s+([A-Za-z0-9_.-]+)");
        Pattern voucherGive = Pattern.compile("(?i)(?:crazy|perch)?vouchers?\\s+give\\s+([A-Za-z0-9_.-]+)");

        for (String cmd : commands) {
            Matcher mPerm = lpPerm.matcher(cmd);
            if (mPerm.find()) {
                return mPerm.group(1);
            }
            Matcher mVoucher = voucherGive.matcher(cmd);
            if (mVoucher.find()) {
                String voucherName = mVoucher.group(1);
                String fromVoucher = lookupVoucherPermission(voucherName, lpPerm);
                if (fromVoucher != null) return fromVoucher;
            }
        }
        return null;
    }

    private String lookupVoucherPermission(String voucherName, Pattern lpPerm) {
        if (voucherName == null || voucherName.isEmpty()) return null;
        String cacheKey = voucherName.toLowerCase(Locale.ENGLISH);
        if (voucherPermCache.containsKey(cacheKey)) {
            String cached = voucherPermCache.get(cacheKey);
            return cached.isEmpty() ? null : cached;
        }

        File pluginsDir = plugin.getDataFolder().getParentFile();
        if (pluginsDir == null) return null;

        String[] candidateDirs = {"CrazyVouchers/vouchers", "PerchVouchers/vouchers"};
        for (String relDir : candidateDirs) {
            File vouchersDir = new File(pluginsDir, relDir);
            if (!vouchersDir.isDirectory()) continue;

            File exact = new File(vouchersDir, voucherName + ".yml");
            File target = exact.exists() ? exact : null;
            if (target == null) {
                File[] files = vouchersDir.listFiles((d, n) -> n.equalsIgnoreCase(voucherName + ".yml"));
                if (files != null && files.length > 0) target = files[0];
            }
            if (target == null) continue;

            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(target);
            List<String> cmds = new ArrayList<>();
            cmds.addAll(cfg.getStringList("voucher.commands"));
            cmds.addAll(cfg.getStringList("commands"));
            for (String line : cmds) {
                Matcher m = lpPerm.matcher(line);
                if (m.find()) {
                    String perm = m.group(1);
                    voucherPermCache.put(cacheKey, perm);
                    return perm;
                }
            }
            List<String> blacklistPerms = cfg.getStringList("voucher.options.permission.blacklist-permission.permissions");
            if (!blacklistPerms.isEmpty() && blacklistPerms.get(0) != null && !blacklistPerms.get(0).isBlank()) {
                String perm = blacklistPerms.get(0).trim();
                voucherPermCache.put(cacheKey, perm);
                return perm;
            }
        }

        voucherPermCache.put(cacheKey, "");
        return null;
    }

    private void formatItemChance(ItemStack item, double chance) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasLore()) return;

        List<Component> updated = new ArrayList<>();
        for (Component comp : meta.lore()) {
            Component newComp = comp.replaceText(builder -> builder
                    .matchLiteral("%chance%")
                    .replacement(String.format(Locale.US, "%.2f", chance)));
            updated.add(newComp);
        }
        meta.lore(updated);
        item.setItemMeta(meta);
    }

    public ItemStack buildKey(FileConfiguration config) {
        String matName = config.getString("key.material", "TRIPWIRE_HOOK");
        Material mat = Material.matchMaterial(matName);
        if (mat == null) mat = Material.TRIPWIRE_HOOK;

        ItemStack key = new ItemStack(mat);
        ItemMeta meta = key.getItemMeta();
        if (meta == null) return key;

        meta.displayName(ColorUtil.parse(config.getString("key.name", "&aCrate Key")).decoration(TextDecoration.ITALIC, false));

        List<Component> lore = new ArrayList<>();
        for (String line : config.getStringList("key.lore")) {
            lore.add(ColorUtil.parse(line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lore);

        if (config.getBoolean("key.glow", true)) {
            meta.addEnchant(Enchantment.DURABILITY, 1, true);
        }
        if (config.getBoolean("key.hide-flags", true)) {
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        }

        String crateId = getCrateId(config);
        meta.getPersistentDataContainer().set(KEY_TAG, PersistentDataType.STRING, crateId);

        key.setItemMeta(meta);
        return key;
    }

    public ItemStack buildDisplayItem(ConfigurationSection sec) {
        if (sec == null) return new ItemStack(Material.STONE);

        if (sec.contains("item")) {
            ItemStack stored = sec.getItemStack("item");
            return stored != null ? stored.clone() : new ItemStack(Material.STONE);
        }

        String materialStr = sec.getString("display-item.material", "STONE");
        String textureBase64 = null;

        // Safely parse ExcellentCrates SNBT format
        if (sec.contains("PreviewData.Data.Value")) {
            String snbt = sec.getString("PreviewData.Data.Value");
            Matcher matMatcher = Pattern.compile("id:\"minecraft:([^\"]+)\"").matcher(snbt);
            if (matMatcher.find()) materialStr = matMatcher.group(1).toUpperCase();
            Matcher texMatcher = Pattern.compile("\"textures\",value:\"([^\"]+)\"").matcher(snbt);
            if (texMatcher.find()) textureBase64 = texMatcher.group(1);
        }

        Material mat = Material.matchMaterial(materialStr);
        int amount = sec.getInt("display-item.amount", 1);
        ItemStack item = new ItemStack(mat != null ? mat : Material.STONE, amount);

        if (item.getType() == Material.PLAYER_HEAD && textureBase64 != null) {
            item = applyBase64Skull(item, textureBase64);
        }

        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        // Force disable cursive
        String nameStr = sec.getString("Name", sec.getString("display-item.name"));
        if (nameStr != null) {
            meta.displayName(ColorUtil.parse(nameStr).decoration(TextDecoration.ITALIC, false));
        }

        List<String> rawLore = sec.getStringList("Description");
        if (rawLore.isEmpty()) rawLore = sec.getStringList("display-item.lore");

        List<Component> lore = new ArrayList<>();
        lore.add(ColorUtil.parse("&7Chance: &f%chance%%").decoration(TextDecoration.ITALIC, false));
        lore.add(Component.empty());
        for (String line : rawLore) {
            lore.add(ColorUtil.parse(line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lore);

        if (sec.getBoolean("glow", false) || sec.getBoolean("display-item.glow", false) || sec.contains("PreviewData.Data.Value")) {
            meta.addEnchant(Enchantment.DURABILITY, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        }

        item.setItemMeta(meta);
        return item;
    }

    private ItemStack applyBase64Skull(ItemStack head, String base64) {
        try {
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            String decoded = new String(Base64.getDecoder().decode(base64));
            Matcher m = Pattern.compile("\"url\":\"([^\"]+)\"").matcher(decoded);
            if (m.find()) {
                PlayerProfile profile = Bukkit.createPlayerProfile(UUID.randomUUID());
                PlayerTextures textures = profile.getTextures();
                textures.setSkin(new URL(m.group(1)));
                profile.setTextures(textures);
                meta.setOwnerProfile(profile);
                head.setItemMeta(meta);
            }
        } catch (MalformedURLException ignored) {}
        return head;
    }

    public String resolveKeyCrateId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();

        if (pdc.has(KEY_TAG, PersistentDataType.STRING)) {
            return pdc.get(KEY_TAG, PersistentDataType.STRING);
        }

        if (pdc.has(EXCELLENT_KEY_PDC, PersistentDataType.STRING)) {
            String legacyId = pdc.get(EXCELLENT_KEY_PDC, PersistentDataType.STRING);
            for (Map.Entry<String, FileConfiguration> entry : crates.entrySet()) {
                if (entry.getValue().getStringList("key.legacy-ids").contains(legacyId)) {
                    return entry.getKey();
                }
            }
        }

        if (meta.hasDisplayName() && meta.hasLore() && meta.lore() != null && !meta.lore().isEmpty()) {
            String plainName = PlainTextComponentSerializer.plainText().serialize(meta.displayName()).toLowerCase();
            String plainLore = PlainTextComponentSerializer.plainText().serialize(meta.lore().get(0)).toLowerCase();

            for (Map.Entry<String, FileConfiguration> entry : crates.entrySet()) {
                List<String> legacyNames = entry.getValue().getStringList("key.legacy-names");
                List<String> legacyLores = entry.getValue().getStringList("key.legacy-lores");

                boolean nameMatch = legacyNames != null && legacyNames.stream()
                        .map(name -> PlainTextComponentSerializer.plainText().serialize(ColorUtil.parse(name)).toLowerCase())
                        .anyMatch(plainName::contains);
                boolean loreMatch = legacyLores != null && legacyLores.stream()
                        .map(lore -> PlainTextComponentSerializer.plainText().serialize(ColorUtil.parse(lore)).toLowerCase())
                        .anyMatch(plainLore::contains);

                if (nameMatch && loreMatch) {
                    return entry.getKey();
                }
            }
        }
        return null;
    }

    public boolean isValidKeyForCrate(ItemStack item, String crateId) {
        if (item == null || !item.hasItemMeta() || crateId == null) return false;

        FileConfiguration targetConfig = getCrate(crateId);
        if (targetConfig == null) return false;

        Set<String> allowedCrateIds = new HashSet<>();
        allowedCrateIds.add(crateId.toLowerCase());
        for (String accepted : targetConfig.getStringList("key.accepted-keys")) {
            if (accepted != null && !accepted.isBlank()) {
                allowedCrateIds.add(accepted.trim().toLowerCase());
            }
        }

        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();

        // 1. EvergreenCrates PDC key tag
        if (pdc.has(KEY_TAG, PersistentDataType.STRING)) {
            String keyCrateId = pdc.get(KEY_TAG, PersistentDataType.STRING);
            return keyCrateId != null && allowedCrateIds.contains(keyCrateId.toLowerCase());
        }

        // 2. ExcellentCrates legacy PDC key tag
        if (pdc.has(EXCELLENT_KEY_PDC, PersistentDataType.STRING)) {
            String legacyId = pdc.get(EXCELLENT_KEY_PDC, PersistentDataType.STRING);
            if (legacyId != null) {
                for (String allowedId : allowedCrateIds) {
                    FileConfiguration cfg = crates.get(allowedId);
                    if (cfg != null && cfg.getStringList("key.legacy-ids").contains(legacyId)) {
                        return true;
                    }
                }
            }
        }

        // 3. Legacy display name + lore fallback
        if (meta.hasDisplayName() && meta.hasLore() && meta.lore() != null && !meta.lore().isEmpty()) {
            String plainName = PlainTextComponentSerializer.plainText().serialize(meta.displayName()).toLowerCase();
            String plainLore = PlainTextComponentSerializer.plainText().serialize(meta.lore().get(0)).toLowerCase();

            for (String allowedId : allowedCrateIds) {
                FileConfiguration cfg = crates.get(allowedId);
                if (cfg == null) continue;

                List<String> legacyNames = cfg.getStringList("key.legacy-names");
                List<String> legacyLores = cfg.getStringList("key.legacy-lores");

                boolean nameMatch = legacyNames.stream()
                        .map(name -> PlainTextComponentSerializer.plainText().serialize(ColorUtil.parse(name)).toLowerCase())
                        .anyMatch(plainName::contains);
                boolean loreMatch = legacyLores.stream()
                        .map(lore -> PlainTextComponentSerializer.plainText().serialize(ColorUtil.parse(lore)).toLowerCase())
                        .anyMatch(plainLore::contains);

                if (nameMatch && loreMatch) {
                    return true;
                }
            }
        }

        return false;
    }

    public String getCrateId(FileConfiguration targetConfig) {
        for (Map.Entry<String, FileConfiguration> entry : crates.entrySet()) {
            if (entry.getValue().equals(targetConfig)) return entry.getKey();
        }
        return "crate";
    }

    public Map<String, FileConfiguration> getCrates() { return crates; }
}