package ever.green.managers;

import ever.green.Crates;
import ever.green.utils.ColorUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class ConfigManager {

    private final Crates plugin;
    private FileConfiguration messagesConfig;
    private File messagesFile;

    public ConfigManager(Crates plugin) {
        this.plugin = plugin;
        setupDefaults();
        reload();
    }

    public void setupDefaults() {
        // Save default config.yml if not present
        plugin.saveDefaultConfig();

        // Create crates folder
        File cratesFolder = new File(plugin.getDataFolder(), "crates");
        if (!cratesFolder.exists()) {
            cratesFolder.mkdirs();
        }

        // Export default crates from the JAR if they don't exist in the server folder
        saveResourceSafely("crates/example_crate.yml");
        saveResourceSafely("crates/evergreen.yml");
        saveResourceSafely("crates/vote.yml");
        saveResourceSafely("crates/tag_september.yml");

        // Save default messages.yml
        messagesFile = new File(plugin.getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) {
            plugin.saveResource("messages.yml", false);
        }
    }

    private void saveResourceSafely(String path) {
        File file = new File(plugin.getDataFolder(), path);
        if (!file.exists()) {
            try {
                plugin.saveResource(path, false);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Could not find " + path + " inside the plugin JAR to export.");
            }
        }
    }

    public void reload() {
        plugin.reloadConfig();
        messagesFile = new File(plugin.getDataFolder(), "messages.yml");
        messagesConfig = YamlConfiguration.loadConfiguration(messagesFile);
    }

    public Component getMessage(String path, String... placeholders) {
        String raw = messagesConfig.getString(path, "&cMissing message: " + path);
        String prefix = plugin.getConfig().getString("prefix", "");

        raw = raw.replace("%prefix%", prefix);

        // Replace paired placeholders: key, value, key, value...
        if (placeholders.length >= 2) {
            for (int i = 0; i < placeholders.length; i += 2) {
                raw = raw.replace(placeholders[i], placeholders[i + 1]);
            }
        }

        return ColorUtil.parse(raw);
    }

    public List<Component> getMessageList(String path) {
        List<String> rawList = messagesConfig.getStringList(path);
        List<Component> components = new ArrayList<>();
        String prefix = plugin.getConfig().getString("prefix", "");

        if (rawList != null) {
            for (String line : rawList) {
                components.add(ColorUtil.parse(line.replace("%prefix%", prefix)));
            }
        }
        return components;
    }

    public FileConfiguration getMessages() {
        return messagesConfig;
    }
}