package dev.pandascript.pandaduels.menu;

import dev.pandascript.pandaduels.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** A chest menu of buttons. Every click in it is cancelled; buttons work with any click, so Bedrock players can use them. */
public final class Menu implements InventoryHolder {

    private final Inventory inv;
    private final Map<Integer, BiConsumer<Player, ClickType>> actions = new HashMap<>();

    public Menu(int rows, String title) {
        this.inv = Bukkit.createInventory(this, rows * 9, Text.mm(title));
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }

    public Menu button(int slot, ItemStack icon, BiConsumer<Player, ClickType> action) {
        inv.setItem(slot, icon);
        if (action != null) {
            actions.put(slot, action);
        }
        return this;
    }

    void click(Player p, int slot, ClickType type) {
        BiConsumer<Player, ClickType> a = actions.get(slot);
        if (a != null) {
            a.accept(p, type);
        }
    }

    public void open(Player p) {
        p.openInventory(inv);
    }

    public static ItemStack icon(Material m, String name, String... lore) {
        return icon(new ItemStack(m), name, lore);
    }

    public static ItemStack icon(ItemStack base, String name, String... lore) {
        ItemStack it = base.clone();
        ItemMeta meta = it.getItemMeta();
        if (meta == null) {
            return it;
        }
        meta.displayName(Text.mm("<!italic>" + name));
        List<Component> l = new ArrayList<>();
        for (String line : lore) {
            l.add(Text.mm("<!italic><gray>" + line));
        }
        meta.lore(l);
        meta.addItemFlags(ItemFlag.values());
        it.setItemMeta(meta);
        return it;
    }
}
