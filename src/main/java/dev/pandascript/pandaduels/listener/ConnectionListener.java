package dev.pandascript.pandaduels.listener;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.match.Match;
import dev.pandascript.pandaduels.player.PlayerSnapshot;
import dev.pandascript.pandaduels.util.Tags;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;
import java.util.logging.Level;

/** Join: rejoin a match, or get back what a crash or a forfeit left behind. Quit: tell everything that tracks players. */
public final class ConnectionListener implements Listener {

    private final PandaDuelsPlugin pd;

    public ConnectionListener(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        joined(pd, e.getPlayer());
    }

    /** On the player's thread. Also used for players already online when the plugin starts. */
    public static void joined(PandaDuelsPlugin pd, Player p) {
        UUID u = p.getUniqueId();
        pd.profiles().load(p);
        String newer = pd.updates() == null ? null : pd.updates().newer();
        if (newer != null && p.hasPermission("pandaduels.admin")) {
            pd.sched().entityLater(p, 40, () -> pd.msg().send(p, "update-available", "latest", newer, "running",
                    pd.getPluginMeta().getVersion()));
        }
        Match m = pd.matches().of(u);
        if (m != null) {
            m.reconnected(p);
            return;
        }
        pd.matches().restoring(u, true);
        pd.storage().loadSnapshot(u).whenComplete((snap, err) -> pd.sched().entity(p, () -> {
            try {
                if (err != null) {
                    pd.getLogger().log(Level.SEVERE, "Could not check " + p.getName() + " for items to give back", err);
                    return;
                }
                if (snap == null) {
                    stripKitItems(p);
                    if (pd.lobby().location() != null && pd.settings().lobbyItems) {
                        pd.lobby().onReturnAfterJoin(p);
                    }
                    pd.mail().notifyIfAny(p);
                    return;
                }
                PlayerSnapshot s = PlayerSnapshot.decode(snap.data());
                s.apply(p, true);
                stripKitItems(p);
                // Gone from storage in the same tick it is applied, so logging out during the teleport can't
                // get it applied a second time.
                pd.storage().deleteSnapshot(u, snap.data());
                if (!"SPECTATE".equals(snap.state())) {
                    pd.msg().send(p, "restored");
                }
                Location to = pd.lobby().location() != null ? pd.lobby().location() : s.location();
                Runnable done = () -> pd.sched().entity(p, () -> {
                    pd.lobby().onReturn(p);
                    pd.mail().notifyIfAny(p);
                });
                if (to != null) {
                    p.teleportAsync(to).whenComplete((ok, ex) -> done.run());
                } else {
                    done.run();
                }
            } finally {
                pd.matches().restoring(u, false);
            }
        }, () -> pd.matches().restoring(u, false)));
    }

    /** Kit items never belong outside a match. */
    static void stripKitItems(Player p) {
        ItemStack[] inv = p.getInventory().getContents();
        boolean changed = false;
        for (int i = 0; i < inv.length; i++) {
            if (Tags.has(inv[i], Tags.KIT)) {
                inv[i] = null;
                changed = true;
            }
        }
        if (changed) {
            p.getInventory().setContents(inv);
        }
        if (Tags.has(p.getItemOnCursor(), Tags.KIT)) {
            p.setItemOnCursor(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();
        Match m = pd.matches().of(u);
        if (m != null) {
            m.disconnected(p);
        }
        pd.matches().cancelPending(u);
        if (pd.matches().spectating(u) != null) {
            pd.matches().stopSpectating(u);
        }
        pd.queues().leave(u, false);
        pd.requests().forget(u);
        pd.editor().quit(p);
        pd.parties().quit(p);
        pd.tournaments().quit(u);
        pd.profiles().unload(u);
    }
}
