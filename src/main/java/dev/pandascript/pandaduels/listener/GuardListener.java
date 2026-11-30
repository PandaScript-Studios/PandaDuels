package dev.pandascript.pandaduels.listener;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.arena.Arena;
import dev.pandascript.pandaduels.match.Match;
import dev.pandascript.pandaduels.util.Tags;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;

/** Kit items are copies made for one match. They must never end up anywhere else. */
public final class GuardListener implements Listener {

    private final PandaDuelsPlugin pd;

    public GuardListener(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent e) {
        Item item = e.getEntity();
        if (!Tags.has(item.getItemStack(), Tags.KIT)) {
            return;
        }
        Location l = e.getLocation();
        Arena a = pd.arenas().activeAt(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        if (a == null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!Tags.has(e.getItem().getItemStack(), Tags.KIT)) {
            return;
        }
        if (!(e.getEntity() instanceof Player p) || pd.matches().of(p.getUniqueId()) == null) {
            e.setCancelled(true);
            e.getItem().remove();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent e) {
        if (Tags.has(e.getItem().getItemStack(), Tags.KIT)) {
            e.setCancelled(true);
            e.getItem().remove();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (Tags.has(e.getItemDrop().getItemStack(), Tags.KIT) && pd.matches().of(e.getPlayer().getUniqueId()) == null) {
            e.getItemDrop().remove();
        }
    }

    /** No containers in arenas during a match (kit items could be hidden in them), unless the config allows it. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p) || e.getInventory().getType() == InventoryType.PLAYER
                || e.getInventory().getType() == InventoryType.CRAFTING) {
            return;
        }
        Match starting = pd.matches().of(p.getUniqueId());
        if (starting != null && starting.frozen() && !(e.getInventory().getHolder(false) instanceof dev.pandascript.pandaduels.menu.Menu)) {
            // Between the item save and the arena nothing may be moved into a chest.
            e.setCancelled(true);
            return;
        }
        InventoryHolder holder = e.getInventory().getHolder(false);
        Location l;
        if (holder instanceof BlockState bs) {
            l = bs.getLocation();
        } else if (holder instanceof DoubleChest dc) {
            l = dc.getLocation();
        } else {
            return;
        }
        Arena a = pd.arenas().at(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        if (a == null) {
            return;
        }
        Match m = pd.matches().of(p.getUniqueId());
        if (m != null && !pd.settings().allowContainers) {
            e.setCancelled(true);
        } else if (m == null && a.state() != Arena.State.FREE && !p.hasPermission("pandaduels.admin")) {
            e.setCancelled(true);
        }
    }
}
