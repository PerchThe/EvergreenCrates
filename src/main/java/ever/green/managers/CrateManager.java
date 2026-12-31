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
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CrateManager {

    private final Crates plugin;
    private final Map<String, FileConfiguration> crates = new HashMap<>();
    private final Map<String, File> crateFiles = new HashMap<>();
    private final Map<String, String> blockToCrateMap = new HashMap<>();
    private final Map<String, List<String>> voucherPermCache = new HashMap<>();

    public final NamespacedKey KEY_TAG;
    public final NamespacedKey EXCELLENT_KEY_PDC;
    private final List<NamespacedKey> LEGACY_KEY_PDCS;
    private final NamespacedKey EDITOR_REWARD_KEY;

    public static class PreviewHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    public static class EditorHolder implements InventoryHolder {
        private final String crateId;
        private final Set<String> loadedItemKeys = new LinkedHashSet<>();
        public EditorHolder(String crateId) { this.crateId = crateId; }
        public String getCrateId() { return crateId; }
        public Set<String> getLoadedItemKeys() { return loadedItemKeys; }
        @Override public Inventory getInventory() { return null; }
    }

    public CrateManager(Crates plugin) {
        this.plugin = plugin;
        this.KEY_TAG = new NamespacedKey(plugin, "crate_key_id");
        this.EXCELLENT_KEY_PDC = new NamespacedKey("excellentcrates", "crate_key.id");
        this.LEGACY_KEY_PDCS = List.of(
                this.EXCELLENT_KEY_PDC,
                new NamespacedKey("excellentcrates", "key.id"),
                new NamespacedKey("excellentcrates", "crate_key_id")
        );
        this.EDITOR_REWARD_KEY = new NamespacedKey(plugin, "editor_reward_key");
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
        return Math.clamp(config.getInt("gui.reward-rows", 3), 1, 4);
    }

    public int getTotalSlots(FileConfiguration config) {
        return (getRewardRows(config) + 2) * 9;
    }

    public ItemStack getBorderItem(FileConfiguration config) {
        return getBorderItem(config, 0);
    }

    public ItemStack getBorderItem(FileConfiguration config, int slotIndex) {
        List<String> matList = config.getStringList("gui.border-materials");
        String matName;
        if (!matList.isEmpty()) {
            matName = matList.get(Math.floorMod(slotIndex, matList.size()));
        } else {
            matName = config.getString("gui.border-material", "BLACK_STAINED_GLASS_PANE");
        }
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

        EditorHolder holder = new EditorHolder(crateId);
        Inventory inv = Bukkit.createInventory(holder, slots, title);

        for (int i = 0; i < 9; i++) inv.setItem(i, getBorderItem(config, i));
        for (int i = 0; i < 9; i++) inv.setItem(slots - 9 + i, getBorderItem(config, i));

        ConfigurationSection rewardsSec = getRewardsSection(config);
        if (rewardsSec != null) {
            int currentSlot = 9;
            for (String key : rewardsSec.getKeys(false)) {
                if (currentSlot >= slots - 9) break;
                String type = rewardsSec.getString(key + ".Type", rewardsSec.getString(key + ".type", ""));
                ItemStack item = rewardsSec.getItemStack(key + ".item");
                if (item != null && !"COMMAND".equalsIgnoreCase(type)) {
                    ItemStack tagged = item.clone();
                    ItemMeta meta = tagged.getItemMeta();
                    if (meta != null) {
                        meta.getPersistentDataContainer().set(EDITOR_REWARD_KEY, PersistentDataType.STRING, key);
                        tagged.setItemMeta(meta);
                    }
                    inv.setItem(currentSlot++, tagged);
                    holder.getLoadedItemKeys().add(key);
                }
            }
        }
        return inv;
    }

    public void saveEditorInventory(EditorHolder holder, Inventory inv) throws IOException {
        if (holder == null) return;
        String crateId = holder.getCrateId();
        File file = crateFiles.get(crateId.toLowerCase());
        FileConfiguration config = crates.get(crateId.toLowerCase());
        if (file == null || config == null) return;

        // Preserve existing root section (Rewards.List vs rewards), COMMAND rewards, custom weights, and #28+ rewards
        String rootPath = config.contains("Rewards.List") ? "Rewards.List" : "rewards";
        ConfigurationSection rewardsSec = config.getConfigurationSection(rootPath);
        if (rewardsSec == null) {
            rewardsSec = config.createSection(rootPath);
        }

        boolean usesUpperSchema = "Rewards.List".equals(rootPath);
        int slots = inv.getSize();
        Set<String> keptKeys = new HashSet<>();
        Set<String> existingKeys = new HashSet<>(rewardsSec.getKeys(false));
        int nextNewIndex = 1;

        for (int i = 9; i < slots - 9; i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir()) continue;

            ItemStack cleanItem = item.clone();
            String existingKey = null;
            ItemMeta meta = cleanItem.getItemMeta();
            if (meta != null && meta.getPersistentDataContainer().has(EDITOR_REWARD_KEY, PersistentDataType.STRING)) {
                existingKey = meta.getPersistentDataContainer().get(EDITOR_REWARD_KEY, PersistentDataType.STRING);
                meta.getPersistentDataContainer().remove(EDITOR_REWARD_KEY);
                cleanItem.setItemMeta(meta);
            }

            if (existingKey != null
                    && holder.getLoadedItemKeys().contains(existingKey)
                    && rewardsSec.contains(existingKey)
                    && !keptKeys.contains(existingKey)) {
                // Preserve existing weight & metadata, only update stored ItemStack
                rewardsSec.set(existingKey + ".item", cleanItem);
                keptKeys.add(existingKey);
            } else {
                String newKey;
                do {
                    newKey = "item_" + nextNewIndex++;
                } while (existingKeys.contains(newKey));
                existingKeys.add(newKey);
                rewardsSec.set(newKey + (usesUpperSchema ? ".Type" : ".type"), "ITEM");
                rewardsSec.set(newKey + (usesUpperSchema ? ".Weight" : ".base-weight"), 10.0);
                rewardsSec.set(newKey + ".item", cleanItem);
                keptKeys.add(newKey);
            }
        }

        // Only delete ITEM rewards that were actually loaded into this editor and removed by the admin
        for (String loadedKey : holder.getLoadedItemKeys()) {
            if (!keptKeys.contains(loadedKey)) {
                rewardsSec.set(loadedKey, null);
            }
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

        for (int i = 0; i < 9; i++) inv.setItem(i, getBorderItem(config, i));
        for (int i = 0; i < 9; i++) inv.setItem(slots - 9 + i, getBorderItem(config, i));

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
        List<String> perms = resolveTagPermissions(rewardSec);
        if (perms.isEmpty()) return;

        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        List<Component> lore = meta.hasLore() && meta.lore() != null
                ? new ArrayList<>(meta.lore())
                : new ArrayList<>();
        boolean owned = playerOwnsTag(player, perms);
        lore.add(Component.empty());
        lore.add(ColorUtil.parse(owned ? "&#48ab76✔ Owned" : "&c✘ Not Owned")
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        item.setItemMeta(meta);
    }

    private boolean playerOwnsTag(Player player, List<String> perms) {
        if (perms == null || perms.isEmpty()) return false;
        if (!player.isOp() && !player.hasPermission("*")) {
            for (String perm : perms) {
                if (player.hasPermission(perm)) return true;
            }
            return false;
        }
        // For OP / wildcard staff, check explicit or group-inherited LuckPerms node (ignoring *) so unowned tags show as Not Owned
        if (Bukkit.getPluginManager().getPlugin("LuckPerms") != null) {
            try {
                Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
                Object lp = providerClass.getMethod("get").invoke(null);
                Object userManager = lp.getClass().getMethod("getUserManager").invoke(lp);
                Object user = userManager.getClass().getMethod("getUser", UUID.class).invoke(userManager, player.getUniqueId());
                if (user != null) {
                    Collection<?> nodes;
                    try {
                        Class<?> queryOptionsClass = Class.forName("net.luckperms.api.query.QueryOptions");
                        Object nonContextual = queryOptionsClass.getMethod("nonContextual").invoke(null);
                        nodes = (Collection<?>) user.getClass().getMethod("resolveInheritedNodes", queryOptionsClass).invoke(user, nonContextual);
                    } catch (Throwable ignored) {
                        nodes = (Collection<?>) user.getClass().getMethod("getNodes").invoke(user);
                    }
                    Set<String> targetPerms = new HashSet<>();
                    for (String p : perms) {
                        if (p != null && !p.isBlank()) targetPerms.add(p.toLowerCase(Locale.ENGLISH));
                    }
                    for (Object node : nodes) {
                        Boolean expired = (Boolean) node.getClass().getMethod("hasExpired").invoke(node);
                        if (Boolean.TRUE.equals(expired)) continue;
                        Boolean value = (Boolean) node.getClass().getMethod("getValue").invoke(node);
                        String key = (String) node.getClass().getMethod("getKey").invoke(node);
                        if (Boolean.TRUE.equals(value) && key != null && targetPerms.contains(key.toLowerCase(Locale.ENGLISH))) {
                            return true;
                        }
                    }
                    return false;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private List<String> resolveTagPermissions(ConfigurationSection rewardSec) {
        List<String> commands = rewardSec.getStringList("commands");
        if (commands.isEmpty()) commands = rewardSec.getStringList("Commands");
        if (commands.isEmpty()) return Collections.emptyList();

        LinkedHashSet<String> found = new LinkedHashSet<>();
        Pattern lpPerm = Pattern.compile("(?i)permission\\s+set(?:temp)?\\s+([A-Za-z0-9_.-]+)");
        // Supports both:
        //   "crazyvouchers give %player% <voucher> [amount]" / "cv give {player} <voucher>"
        //   "voucher give <voucher> [amount] %player%"
        Pattern voucherGive = Pattern.compile("(?i)(?:(?:crazy|perch)?vouchers?|cv)\\s+give\\s+(\\S+)(?:\\s+(\\S+))?");

        for (String cmd : commands) {
            Matcher mPerm = lpPerm.matcher(cmd);
            if (mPerm.find()) {
                String matched = mPerm.group(1);
                if (!matched.equalsIgnoreCase("true") && !matched.equalsIgnoreCase("false")) {
                    found.add(matched);
                }
            }
            Matcher mVoucher = voucherGive.matcher(cmd);
            if (mVoucher.find()) {
                String arg1 = mVoucher.group(1);
                String arg2 = mVoucher.group(2);
                String voucherName;
                String fallbackName = null;
                if (isPlayerPlaceholder(arg1)) {
                    voucherName = arg2;
                } else {
                    voucherName = arg1;
                    if (arg2 != null && !isPlayerPlaceholder(arg2) && !arg2.matches("\\d+")) {
                        fallbackName = arg2;
                    }
                }
                if (voucherName != null) {
                    found.addAll(lookupVoucherPermissions(voucherName, lpPerm));
                }
                if (fallbackName != null) {
                    found.addAll(lookupVoucherPermissions(fallbackName, lpPerm));
                }
            }
        }
        return new ArrayList<>(found);
    }

    private boolean isPlayerPlaceholder(String token) {
        if (token == null) return false;
        String lower = token.toLowerCase(Locale.ENGLISH);
        return lower.equals("%player%")
                || lower.equals("%player_name%")
                || lower.equals("{player}")
                || lower.equals("{player_name}")
                || lower.equals("$player")
                || (lower.startsWith("%") && lower.endsWith("%"))
                || (lower.startsWith("{") && lower.endsWith("}"));
    }

    private List<String> lookupVoucherPermissions(String voucherName, Pattern lpPerm) {
        if (voucherName == null || voucherName.isEmpty()) return Collections.emptyList();
        String cacheKey = voucherName.toLowerCase(Locale.ENGLISH);
        if (voucherPermCache.containsKey(cacheKey)) {
            return voucherPermCache.get(cacheKey);
        }

        File pluginsDir = plugin.getDataFolder().getParentFile();
        if (pluginsDir == null) return Collections.emptyList();

        String[] candidateDirs = {
                "CrazyVouchers/vouchers",
                "PerchVouchers/vouchers",
                "PerchExtras/PerchVouchers/vouchers"
        };
        LinkedHashSet<String> perms = new LinkedHashSet<>();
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
                    if (!perm.equalsIgnoreCase("true") && !perm.equalsIgnoreCase("false")) {
                        perms.add(perm);
                    }
                }
            }
            List<String> blacklistPerms = cfg.getStringList("voucher.options.permission.blacklist-permission.permissions");
            for (String bp : blacklistPerms) {
                if (bp != null && !bp.isBlank()) {
                    perms.add(bp.trim());
                }
            }
            if (!perms.isEmpty()) break;
        }

        List<String> result = perms.isEmpty() ? Collections.emptyList() : List.copyOf(perms);
        voucherPermCache.put(cacheKey, result);
        return result;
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
            meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        }
        if (config.getBoolean("key.hide-flags", true)) {
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        }

        String keyId = config.getString("key.id");
        if (keyId == null || keyId.isBlank()) {
            keyId = getCrateId(config);
        } else {
            keyId = keyId.trim().toLowerCase(Locale.ENGLISH);
        }
        meta.getPersistentDataContainer().set(KEY_TAG, PersistentDataType.STRING, keyId);

        key.setItemMeta(meta);
        return key;
    }

    public FileConfiguration getCrateByKeyId(String keyId) {
        if (keyId == null || keyId.isBlank()) return null;
        String target = keyId.trim().toLowerCase(Locale.ENGLISH);
        for (FileConfiguration cfg : crates.values()) {
            String configured = cfg.getString("key.id");
            if (configured != null && configured.trim().equalsIgnoreCase(target)) {
                return cfg;
            }
        }
        return null;
    }

    public Set<String> getConfiguredKeyIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (FileConfiguration cfg : crates.values()) {
            String configured = cfg.getString("key.id");
            if (configured != null && !configured.isBlank()) {
                ids.add(configured.trim().toLowerCase(Locale.ENGLISH));
            }
        }
        return ids;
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
            meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        }

        item.setItemMeta(meta);
        return item;
    }

    private ItemStack applyBase64Skull(ItemStack head, String base64) {
        try {
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            if (meta == null) return head;
            String decoded = new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"").matcher(decoded);
            if (m.find()) {
                PlayerProfile profile = Bukkit.createPlayerProfile(UUID.randomUUID());
                PlayerTextures textures = profile.getTextures();
                textures.setSkin(new URL(m.group(1)));
                profile.setTextures(textures);
                meta.setOwnerProfile(profile);
                head.setItemMeta(meta);
            }
        } catch (IllegalArgumentException | MalformedURLException ignored) {}
        return head;
    }

    private boolean matchesLegacyId(FileConfiguration cfg, String legacyId) {
        if (cfg == null || legacyId == null) return false;
        for (String configured : cfg.getStringList("key.legacy-ids")) {
            if (configured != null && configured.equalsIgnoreCase(legacyId)) {
                return true;
            }
        }
        return false;
    }

    private String readLegacyPdcId(PersistentDataContainer pdc) {
        for (NamespacedKey key : LEGACY_KEY_PDCS) {
            if (pdc.has(key, PersistentDataType.STRING)) {
                String val = pdc.get(key, PersistentDataType.STRING);
                if (val != null && !val.isBlank()) return val.trim();
            }
        }
        return null;
    }

    /**
     * Resolves a legacy ExcellentCrates key ID to its canonical EvergreenCrates crate ID.
     * Prefers primary crates (those that don't delegate via accepted-keys to another crate,
     * e.g. tag_september over tag_christmas_2026).
     */
    private String resolveCanonicalCrateByLegacyId(String legacyId) {
        if (legacyId == null || legacyId.isBlank()) return null;
        String fallback = null;
        List<String> sortedIds = new ArrayList<>(crates.keySet());
        Collections.sort(sortedIds);
        for (String id : sortedIds) {
            FileConfiguration cfg = crates.get(id);
            if (!matchesLegacyId(cfg, legacyId)) continue;
            if (cfg.getStringList("key.accepted-keys").isEmpty()) {
                return id;
            }
            if (fallback == null) fallback = id;
        }
        return fallback;
    }

    /**
     * Resolves an EvergreenCrates key.id / crate ID / accepted-key ID (like tag_april_2023)
     * to its canonical FileConfiguration so outdated keys can be refreshed to the current buildKey().
     */
    private FileConfiguration resolveCanonicalCrateByCurrentId(String keyId) {
        if (keyId == null || keyId.isBlank()) return null;
        String target = keyId.trim().toLowerCase(Locale.ENGLISH);

        // 1. Direct match by configured key.id (e.g. "legacy_tag")
        FileConfiguration byKeyId = getCrateByKeyId(target);
        if (byKeyId != null) return byKeyId;

        // 2. Direct crate file ID match (e.g. "evergreen", "vote", "tag_september")
        FileConfiguration direct = crates.get(target);
        if (direct != null) {
            // If this crate defines a shared key.id (e.g. legacy_tag), buildKey(direct) already emits that key!
            return direct;
        }

        // 3. Accepted-key match (e.g. old "tag_april_2023" key accepted by legacy_tag crates)
        List<String> sortedIds = new ArrayList<>(crates.keySet());
        Collections.sort(sortedIds);
        for (String id : sortedIds) {
            FileConfiguration cfg = crates.get(id);
            for (String accepted : cfg.getStringList("key.accepted-keys")) {
                if (accepted != null && accepted.trim().equalsIgnoreCase(target)) {
                    return cfg;
                }
            }
        }
        return null;
    }

    public String resolveKeyCrateId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();

        if (pdc.has(KEY_TAG, PersistentDataType.STRING)) {
            return pdc.get(KEY_TAG, PersistentDataType.STRING);
        }

        String legacyId = readLegacyPdcId(pdc);
        if (legacyId != null) {
            return resolveCanonicalCrateByLegacyId(legacyId);
        }

        return null;
    }

    public record KeyExchangeResult(int totalConverted, Map<String, Integer> byKeyLabel) {}

    /**
     * Exchanges all legacy ExcellentCrates keys and outdated EvergreenCrates keys in a player's
     * inventory (storage + off-hand) in-place into fresh current EvergreenCrates keys.
     * Strictly requires a valid server-signed PDC key tag (no anvil-rename forgery possible).
     */
    public KeyExchangeResult exchangeLegacyKeys(Player player) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        int total = 0;

        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getSize(); slot++) {
            ItemStack item = inv.getItem(slot);
            if (item == null || item.getType().isAir() || !item.hasItemMeta()) continue;
            // Skip armor slots (36-39), include storage (0-35) and off-hand (40)
            if (slot >= 36 && slot <= 39) continue;

            FileConfiguration targetCrate = resolveConvertibleCrate(item);
            if (targetCrate == null) continue;

            ItemStack fresh = buildKey(targetCrate);
            int amt = item.getAmount();
            fresh.setAmount(amt);
            inv.setItem(slot, fresh);

            String label = friendlyKeyLabel(targetCrate);
            counts.merge(label, amt, Integer::sum);
            total += amt;
        }

        if (total > 0) {
            player.updateInventory();
        }
        return new KeyExchangeResult(total, counts);
    }

    private FileConfiguration resolveConvertibleCrate(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();

        // 1. Legacy ExcellentCrates PDC key -> always convert to fresh EvergreenCrates key
        String legacyId = readLegacyPdcId(pdc);
        if (legacyId != null) {
            String crateId = resolveCanonicalCrateByLegacyId(legacyId);
            if (crateId != null) {
                return crates.get(crateId);
            }
        }

        // 2. Existing EvergreenCrates PDC key -> convert if outdated format/ID (so it stacks with new keys)
        if (pdc.has(KEY_TAG, PersistentDataType.STRING)) {
            String keyId = pdc.get(KEY_TAG, PersistentDataType.STRING);
            FileConfiguration target = resolveCanonicalCrateByCurrentId(keyId);
            if (target != null) {
                ItemStack fresh = buildKey(target);
                if (!fresh.isSimilar(item)) {
                    return target;
                }
            }
        }

        return null;
    }

    private String friendlyKeyLabel(FileConfiguration crate) {
        String rawName = crate.getString("key.name", getCrateId(crate));
        String plain = PlainTextComponentSerializer.plainText().serialize(ColorUtil.parse(rawName)).trim();
        if (plain.isEmpty()) return getCrateId(crate);
        return plain;
    }

    public boolean isValidKeyForCrate(ItemStack item, String crateId) {
        if (item == null || !item.hasItemMeta() || crateId == null) return false;

        FileConfiguration targetConfig = getCrate(crateId);
        if (targetConfig == null) return false;

        Set<String> allowedCrateIds = new HashSet<>();
        allowedCrateIds.add(crateId.toLowerCase());
        String configuredKeyId = targetConfig.getString("key.id");
        if (configuredKeyId != null && !configuredKeyId.isBlank()) {
            allowedCrateIds.add(configuredKeyId.trim().toLowerCase(Locale.ENGLISH));
        }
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
        String legacyId = readLegacyPdcId(pdc);
        if (legacyId != null) {
            for (String allowedId : allowedCrateIds) {
                FileConfiguration cfg = crates.get(allowedId);
                if (matchesLegacyId(cfg, legacyId)) {
                    return true;
                }
            }
        }

        // PDC-less name/lore fallback removed to prevent /rename + /lore key forgery and cross-crate key reuse.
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