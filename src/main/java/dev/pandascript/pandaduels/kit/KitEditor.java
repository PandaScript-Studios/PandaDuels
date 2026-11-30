package dev.pandascript.pandaduels.kit;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.menu.Menu;
import dev.pandascript.pandaduels.util.Tags;
import dev.pandascript.pandaduels.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lets a player rearrange a kit in a chest menu. The items shown are copies that can only be moved between the
 * menu's kit slots, never into the player's own inventory, and are checked against the kit before saving.
 *
 * Menu layout: rows 1-3 = inventory, row 4 = hotbar, row 5 = helmet, chestplate, leggings, boots, offhand,
 * row 6 = buttons.
 */
public final class KitEditor implements Listener {

    private static final int KIT_SLOTS = 41;
    private static final int RESET = 45;
    private static final int SAVE = 53;
    private static final Set<InventoryAction> ALLOWED = Set.of(InventoryAction.PICKUP_ALL, InventoryAction.PICKUP_HALF,
            InventoryAction.PICKUP_ONE, InventoryAction.PICKUP_SOME, InventoryAction.PLACE_ALL, InventoryAction.PLACE_ONE,
            InventoryAction.PLACE_SOME, InventoryAction.SWAP_WITH_CURSOR, InventoryAction.NOTHING);

    private final PandaDuelsPlugin pd;
    private final Map<UUID, Session> open = new ConcurrentHashMap<>();

    private final class Session implements InventoryHolder {
        final Kit kit;
        final Inventory inv;
        boolean discard;

        Session(Kit kit) {
            this.kit = kit;
            this.inv = Bukkit.createInventory(this, 54, Text.mm("<dark_gray>Layout: " + kit.displayName()));
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    public KitEditor(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    public boolean isEditing(UUID u) {
        return open.containsKey(u);
    }

    /** On the player's thread. */
    public void open(Player p, Kit kit) {
        if (kit.has(Rule.OWN_INVENTORY)) {
            return;
        }
        if (pd.matches().of(p.getUniqueId()) != null || pd.matches().spectating(p.getUniqueId()) != null) {
            pd.msg().send(p, "busy");
            return;
        }
        Session s = new Session(kit);
        ItemStack[] items = pd.kits().layoutFor(pd.profiles().get(p), kit);
        for (int i = 0; i < KIT_SLOTS; i++) {
            ItemStack it = items[i];
            if (it != null) {
                it = it.clone();
                Tags.set(it, Tags.KIT, "editor");
                s.inv.setItem(toMenu(i), it);
            }
        }
        ItemStack filler = Menu.icon(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 41; i < 54; i++) {
            s.inv.setItem(i, filler);
        }
        s.inv.setItem(RESET, Menu.icon(Material.BARRIER, "<red>Reset to the kit's layout", "Closes without saving"));
        s.inv.setItem(SAVE, Menu.icon(Material.LIME_DYE, "<green>Save", "Or just close the menu"));
        open.put(p.getUniqueId(), s);
        p.openInventory(s.inv);
        pd.msg().send(p, "editor-open");
    }

    /** Player inventory index → menu slot. */
    private static int toMenu(int i) {
        if (i < 9) {
            return 27 + i;
        }
        if (i < 36) {
            return i - 9;
        }
        return 36 + (39 - Math.min(39, i)) + (i == 40 ? 4 : 0);
    }

    /** Menu slot → player inventory index. */
    private static int fromMenu(int slot) {
        if (slot < 27) {
            return slot + 9;
        }
        if (slot < 36) {
            return slot - 27;
        }
        return switch (slot) {
            case 36 -> 39;
            case 37 -> 38;
            case 38 -> 37;
            case 39 -> 36;
            default -> 40;
        };
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Session s)) {
            return;
        }
        if (!(e.getWhoClicked() instanceof Player p)) {
            e.setCancelled(true);
            return;
        }
        boolean top = e.getClickedInventory() == s.inv;
        int slot = e.getSlot();
        if (top && (slot == RESET || slot == SAVE)) {
            e.setCancelled(true);
            if (slot == RESET) {
                s.discard = true;
                pd.profiles().saveLayout(p.getUniqueId(), s.kit.id(), null);
                pd.msg().send(p, "editor-reset", "kit", s.kit.displayName());
            }
            pd.sched().entity(p, p::closeInventory);
            return;
        }
        if (!top || slot >= KIT_SLOTS || !ALLOWED.contains(e.getAction()) || e.isShiftClick()) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Session)) {
            return;
        }
        for (int raw : e.getRawSlots()) {
            if (raw >= KIT_SLOTS) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Session s) || !(e.getPlayer() instanceof Player p)) {
            return;
        }
        // Whatever is on the cursor would drop into the player's real inventory as the menu closes.
        p.setItemOnCursor(null);
        open.remove(p.getUniqueId(), s);
        if (s.discard) {
            return;
        }
        ItemStack[] layout = new ItemStack[Kit.SIZE];
        for (int slot = 0; slot < KIT_SLOTS; slot++) {
            ItemStack it = s.inv.getItem(slot);
            if (it != null && !it.getType().isAir()) {
                it = it.clone();
                untag(it);
                layout[fromMenu(slot)] = it;
            }
        }
        if (!KitManager.sameItems(s.kit.contents(), layout)) {
            pd.msg().send(p, "editor-reset", "kit", s.kit.displayName());
            return;
        }
        pd.profiles().saveLayout(p.getUniqueId(), s.kit.id(), layout);
        pd.msg().send(p, "editor-saved", "kit", s.kit.displayName());
    }

    private static void untag(ItemStack it) {
        ItemMeta meta = it.getItemMeta();
        if (meta != null && meta.getPersistentDataContainer().has(Tags.KIT)) {
            meta.getPersistentDataContainer().remove(Tags.KIT);
            it.setItemMeta(meta);
        }
    }

    public void quit(Player p) {
        Session s = open.remove(p.getUniqueId());
        if (s != null) {
            s.discard = true;
            p.setItemOnCursor(null);
        }
    }

    public void shutdown() {
        for (UUID u : Set.copyOf(open.keySet())) {
            Player p = Bukkit.getPlayer(u);
            Session s = open.remove(u);
            if (p != null && s != null) {
                s.discard = true;
                p.setItemOnCursor(null);
                if (Bukkit.isOwnedByCurrentRegion(p)) {
                    p.closeInventory();
                }
            }
        }
    }
}
