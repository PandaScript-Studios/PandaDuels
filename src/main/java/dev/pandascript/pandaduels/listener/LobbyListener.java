package dev.pandascript.pandaduels.listener;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.util.Tags;
import dev.pandascript.pandaduels.util.Text;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.Locale;

/** Lobby hotbar items and queue signs. */
public final class LobbyListener implements Listener {

    private final PandaDuelsPlugin pd;

    public LobbyListener(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null && sign(p, e.getClickedBlock())) {
            e.setCancelled(true);
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        String action = Tags.get(e.getItem(), Tags.LOBBY);
        if (action == null) {
            return;
        }
        e.setCancelled(true);
        run(p, action);
    }

    public void run(Player p, String action) {
        String[] parts = action.split(" ");
        switch (parts[0].toLowerCase(Locale.ROOT)) {
            case "queue" -> {
                if (p.hasPermission("pandaduels.queue")) {
                    pd.menus().queue(p, parts.length > 1 && parts[1].equalsIgnoreCase("ranked"));
                } else {
                    pd.msg().send(p, "no-permission");
                }
            }
            case "party" -> pd.menus().party(p);
            case "leaderboard" -> pd.menus().leaderboard(p, null);
            case "settings" -> pd.menus().settings(p);
            case "command" -> p.performCommand(action.substring(action.indexOf(' ') + 1));
            default -> pd.getLogger().warning("Lobby item action '" + action + "' is unknown");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (Tags.has(e.getItemDrop().getItemStack(), Tags.LOBBY)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (Tags.has(e.getMainHandItem(), Tags.LOBBY) || Tags.has(e.getOffHandItem(), Tags.LOBBY)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        ItemStack cur = e.getCurrentItem();
        ItemStack hot = e.getHotbarButton() >= 0 ? e.getWhoClicked().getInventory().getItem(e.getHotbarButton()) : null;
        if ((Tags.has(cur, Tags.LOBBY) || Tags.has(hot, Tags.LOBBY)) && !e.getWhoClicked().hasPermission("pandaduels.admin")) {
            e.setCancelled(true);
        }
    }

    // ---- signs: line 1 [duels], line 2 kit, line 3 ranked or unranked ----

    @EventHandler(ignoreCancelled = true)
    public void onSignWrite(SignChangeEvent e) {
        String first = Text.plain(e.line(0) == null ? net.kyori.adventure.text.Component.empty() : e.line(0)).trim();
        if (!first.equalsIgnoreCase("[duels]")) {
            return;
        }
        Player p = e.getPlayer();
        if (!p.hasPermission("pandaduels.admin")) {
            e.setCancelled(true);
            pd.msg().send(p, "no-permission");
            return;
        }
        String kitId = Text.plain(e.line(1)).trim();
        Kit kit = pd.kits().get(kitId);
        if (kit == null) {
            pd.msg().send(p, "unknown-kit", "kit", kitId);
            return;
        }
        boolean ranked = Text.plain(e.line(2)).trim().equalsIgnoreCase("ranked");
        e.line(0, Text.mm("<dark_aqua><bold>[Duels]"));
        e.line(1, Text.mm("<white>" + kit.displayName()));
        e.line(2, Text.mm(ranked ? "<aqua>Ranked" : "<green>Unranked"));
        e.line(3, Text.mm("<gray>Click to queue"));
        Block b = e.getBlock();
        pd.sched().regionLater(b.getLocation(), 1, () -> {
            if (b.getState() instanceof Sign sign) {
                sign.getPersistentDataContainer().set(Tags.SIGN_KIT, PersistentDataType.STRING, kit.id());
                sign.getPersistentDataContainer().set(Tags.SIGN_MODE, PersistentDataType.STRING, ranked ? "ranked" : "unranked");
                sign.setWaxed(true);
                sign.update();
            }
        });
    }

    private boolean sign(Player p, Block b) {
        if (!(b.getState(false) instanceof Sign sign)) {
            return false;
        }
        String kit = sign.getPersistentDataContainer().get(Tags.SIGN_KIT, PersistentDataType.STRING);
        if (kit == null) {
            return false;
        }
        if (!p.hasPermission("pandaduels.queue")) {
            pd.msg().send(p, "no-permission");
            return true;
        }
        String mode = sign.getPersistentDataContainer().get(Tags.SIGN_MODE, PersistentDataType.STRING);
        pd.queues().join(p, kit, "ranked".equals(mode));
        return true;
    }
}
