package dev.pandascript.pandaduels.menu;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

public final class MenuListener implements Listener {

    private final PandaDuelsPlugin pd;

    public MenuListener(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Menu menu)) {
            return;
        }
        e.setCancelled(true);
        if (e.getWhoClicked() instanceof Player p && e.getClickedInventory() == e.getView().getTopInventory()) {
            int slot = e.getSlot();
            org.bukkit.event.inventory.ClickType type = e.getClick();
            pd.sched().entity(p, () -> menu.click(p, slot, type));
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Menu) {
            e.setCancelled(true);
        }
    }
}
