package ever.green.listeners;

import ever.green.Crates;
import ever.green.managers.CrateManager.EditorHolder;
import ever.green.managers.CrateManager.PreviewHolder;
import ever.green.utils.ColorUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;

import java.io.IOException;

public class RewardEditorListener implements Listener {

    private final Crates plugin;

    public RewardEditorListener(Crates plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        Inventory inv = event.getInventory();

        // Secure Check 1: Block ALL clicks in the Preview GUI via Holder
        if (inv.getHolder() instanceof PreviewHolder) {
            event.setCancelled(true);
            return;
        }

        // Secure Check 2: Block glass border clicks in the Editor GUI via Holder
        if (inv.getHolder() instanceof EditorHolder) {
            int rawSlot = event.getRawSlot();
            int totalSlots = inv.getSize();

            if (rawSlot >= 0 && (rawSlot < 9 || (rawSlot >= totalSlots - 9 && rawSlot < totalSlots))) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        Inventory inv = event.getInventory();
        if (inv.getHolder() instanceof PreviewHolder) {
            event.setCancelled(true);
            return;
        }
        if (inv.getHolder() instanceof EditorHolder) {
            int totalSlots = inv.getSize();
            for (int rawSlot : event.getRawSlots()) {
                if (rawSlot >= 0 && (rawSlot < 9 || (rawSlot >= totalSlots - 9 && rawSlot < totalSlots))) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        Inventory inv = event.getInventory();

        // Secure Check: Only trigger save if it's the Editor GUI
        if (!(inv.getHolder() instanceof EditorHolder holder)) return;

        String crateId = holder.getCrateId();
        Player player = (Player) event.getPlayer();

        try {
            plugin.getCrateManager().saveEditorInventory(holder, inv);
            player.sendMessage(ColorUtil.parse("<!italic>&aSuccessfully saved item rewards for &f" + crateId + "&a."));
        } catch (IOException e) {
            player.sendMessage(ColorUtil.parse("<!italic>&cFailed to save rewards for &f" + crateId + "&c."));
            e.printStackTrace();
        }
    }
}