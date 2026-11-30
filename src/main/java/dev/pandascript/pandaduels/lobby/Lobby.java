package dev.pandascript.pandaduels.lobby;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.config.Settings;
import dev.pandascript.pandaduels.util.LocCodec;
import dev.pandascript.pandaduels.util.Tags;
import dev.pandascript.pandaduels.util.Text;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** The lobby spawn and the hotbar items players get there. */
public final class Lobby {

    private final PandaDuelsPlugin pd;
    private volatile Location location;

    public Lobby(PandaDuelsPlugin pd) {
        this.pd = pd;
        reload();
    }

    public void reload() {
        String raw = pd.settings().lobby;
        location = raw == null || raw.isBlank() ? null : LocCodec.decode(raw);
    }

    public Location location() {
        return location == null ? null : location.clone();
    }

    public void set(Location loc) {
        location = loc.clone();
        pd.settings().lobby = LocCodec.encode(loc);
        pd.getConfig().set("lobby", pd.settings().lobby);
        pd.saveConfig();
    }

    public boolean inLobbyWorld(Player p) {
        return location != null && p.getWorld().equals(location.getWorld());
    }

    /** On the player's thread, after a match, spectating or the editor. */
    public void onReturn(Player p) {
        java.util.UUID u = p.getUniqueId();
        if (!pd.settings().lobbyItems || !inLobbyWorld(p) || pd.matches().of(u) != null
                || pd.matches().spectating(u) != null || pd.editor().isEditing(u)) {
            return;
        }
        if (p.getGameMode() == GameMode.SPECTATOR) {
            p.setGameMode(GameMode.SURVIVAL);
        }
        giveItems(p);
    }

    /** First join: send them to the lobby and hand out the items. */
    public void onReturnAfterJoin(Player p) {
        Location to = location();
        if (to == null) {
            return;
        }
        p.teleportAsync(to).whenComplete((ok, err) -> pd.sched().entity(p, () -> onReturn(p)));
    }

    public void giveItems(Player p) {
        if (pd.settings().lobbyClear) {
            p.getInventory().clear();
        } else {
            for (int i = 0; i < p.getInventory().getSize(); i++) {
                if (Tags.has(p.getInventory().getItem(i), Tags.LOBBY)) {
                    p.getInventory().setItem(i, null);
                }
            }
        }
        for (Settings.LobbyItem li : pd.settings().lobbyItemList) {
            Material m = Material.matchMaterial(li.material());
            if (m == null) {
                pd.getLogger().warning("Lobby item " + li.id() + ": unknown material " + li.material());
                continue;
            }
            ItemStack it = new ItemStack(m);
            ItemMeta meta = it.getItemMeta();
            meta.displayName(Text.mm("<!italic>" + li.name()));
            it.setItemMeta(meta);
            Tags.set(it, Tags.LOBBY, li.action());
            p.getInventory().setItem(li.slot(), it);
        }
    }
}
