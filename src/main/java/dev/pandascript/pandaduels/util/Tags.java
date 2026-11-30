package dev.pandascript.pandaduels.util;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Marks on items: kit items (must never leave a match), golden heads, lobby items, menu buttons. */
public final class Tags {

    public static NamespacedKey KIT;
    public static NamespacedKey GOLDEN_HEAD;
    public static NamespacedKey LOBBY;
    public static NamespacedKey SIGN_KIT;
    public static NamespacedKey SIGN_MODE;

    private Tags() {
    }

    public static void init(Plugin plugin) {
        KIT = new NamespacedKey(plugin, "kit_item");
        GOLDEN_HEAD = new NamespacedKey(plugin, "golden_head");
        LOBBY = new NamespacedKey(plugin, "lobby_item");
        SIGN_KIT = new NamespacedKey(plugin, "sign_kit");
        SIGN_MODE = new NamespacedKey(plugin, "sign_mode");
    }

    public static void set(ItemStack item, NamespacedKey key, String value) {
        if (item == null || item.getType().isAir()) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, value);
        item.setItemMeta(meta);
    }

    public static String get(ItemStack item, NamespacedKey key) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    public static boolean has(ItemStack item, NamespacedKey key) {
        return get(item, key) != null;
    }
}
