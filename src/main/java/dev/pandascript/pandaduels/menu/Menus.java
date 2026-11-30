package dev.pandascript.pandaduels.menu;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.leaderboard.Leaderboards;
import dev.pandascript.pandaduels.logic.Divisions;
import dev.pandascript.pandaduels.party.Party;
import dev.pandascript.pandaduels.player.Profile;
import dev.pandascript.pandaduels.storage.StatsRow;
import dev.pandascript.pandaduels.storage.Storage;
import dev.pandascript.pandaduels.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.function.BiConsumer;

/** The player menus. Open them on the player's thread. */
public final class Menus {

    private final PandaDuelsPlugin pd;

    public Menus(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    /** Pick a kit, then {@code then} runs with it. */
    public void kitPicker(Player p, String title, boolean rankedOnly, BiConsumer<Player, Kit> then) {
        List<Kit> kits = pd.kits().enabled();
        if (rankedOnly) {
            kits.removeIf(k -> !k.ranked());
        }
        int rows = Math.max(1, Math.min(6, (kits.size() + 8) / 9));
        Menu m = new Menu(rows, title);
        int slot = 0;
        for (Kit k : kits) {
            if (slot >= rows * 9) {
                break;
            }
            m.button(slot++, Menu.icon(k.icon(), "<white>" + k.displayName(),
                    k.ranked() ? "<aqua>Ranked" : "<gray>Unranked only"), (pl, c) -> {
                pl.closeInventory();
                then.accept(pl, k);
            });
        }
        m.open(p);
    }

    public void queue(Player p, boolean ranked) {
        List<Kit> kits = pd.kits().enabled();
        if (ranked) {
            kits.removeIf(k -> !k.ranked());
        }
        int rows = Math.max(1, Math.min(6, (kits.size() + 8) / 9));
        Menu m = new Menu(rows, ranked ? "<dark_aqua>Ranked queue" : "<dark_green>Unranked queue");
        Profile profile = pd.profiles().get(p);
        int slot = 0;
        for (Kit k : kits) {
            if (slot >= rows * 9) {
                break;
            }
            int queued = pd.queues().waiting(k.id(), ranked);
            int playing = pd.matches().playersInMatches(k.id());
            String elo = ranked ? "Your Elo: <white>" + profile.elo(k.id()) : "";
            ItemStack icon = Menu.icon(k.icon(), "<white>" + k.displayName(), "Queued: <white>" + queued,
                    "Playing: <white>" + playing, elo, "", "<yellow>Click to queue");
            icon.setAmount(Math.max(1, Math.min(64, queued)));
            m.button(slot++, icon, (pl, c) -> {
                pl.closeInventory();
                pd.queues().join(pl, k.id(), ranked);
            });
        }
        m.open(p);
    }

    public void leaderboard(Player p, String kitId) {
        if (kitId == null) {
            List<Kit> kits = pd.kits().enabled();
            int rows = Math.max(1, Math.min(6, (kits.size() + 1 + 8) / 9));
            Menu m = new Menu(rows, "<gold>Leaderboards");
            m.button(0, Menu.icon(Material.NETHER_STAR, "<gold>Everything", "All kits together"),
                    (pl, c) -> leaderboard(pl, StatsRow.GLOBAL));
            int slot = 1;
            for (Kit k : kits) {
                if (slot >= rows * 9) {
                    break;
                }
                m.button(slot++, Menu.icon(k.icon(), "<white>" + k.displayName()), (pl, c) -> leaderboard(pl, k.id()));
            }
            m.open(p);
            return;
        }
        Kit kit = pd.kits().get(kitId);
        String title = kit == null ? "Everything" : kit.displayName();
        Menu m = new Menu(4, "<gold>Top: " + title);
        int col = 1;
        for (String column : Leaderboards.COLUMNS) {
            List<Storage.TopRow> rows = pd.leaderboards().top(kitId, column);
            String[] lore = new String[Math.max(1, rows.size())];
            if (rows.isEmpty()) {
                lore[0] = "Nobody yet";
            }
            for (int i = 0; i < rows.size(); i++) {
                Storage.TopRow r = rows.get(i);
                lore[i] = "<white>" + (i + 1) + ". " + r.name() + " <dark_gray>- <yellow>" + r.value();
            }
            m.button(9 + col, Menu.icon(columnIcon(column), "<gold>" + columnName(column), lore), null);
            col += 2;
        }
        m.button(31, Menu.icon(Material.ARROW, "<gray>Back"), (pl, c) -> leaderboard(pl, null));
        m.open(p);
    }

    private static Material columnIcon(String col) {
        return switch (col) {
            case "elo" -> Material.DIAMOND;
            case "wins" -> Material.GOLD_INGOT;
            case "kills" -> Material.IRON_SWORD;
            default -> Material.BLAZE_POWDER;
        };
    }

    private static String columnName(String col) {
        return switch (col) {
            case "elo" -> "Elo";
            case "wins" -> "Wins";
            case "kills" -> "Kills";
            default -> "Best streak";
        };
    }

    public void settings(Player p) {
        Profile profile = pd.profiles().get(p);
        Menu m = new Menu(1, "<gray>Duel settings");
        boolean on = profile.requests();
        m.button(3, Menu.icon(on ? Material.LIME_DYE : Material.GRAY_DYE, "<white>Duel requests: "
                + (on ? "<green>on" : "<red>off"), "Click to switch"), (pl, c) -> {
            toggleRequests(pl);
            settings(pl);
        });
        m.button(5, Menu.icon(Material.ANVIL, "<white>Edit a kit layout", "Choose where your items go"),
                (pl, c) -> kitPicker(pl, "<gray>Edit which kit?", false, (x, k) -> pd.editor().open(x, k)));
        m.open(p);
    }

    public void toggleRequests(Player p) {
        Profile profile = pd.profiles().get(p);
        profile.requests(!profile.requests());
        pd.storage().setRequests(p.getUniqueId(), profile.requests());
        pd.msg().send(p, "requests-toggled", "state", Text.mm(profile.requests() ? "<green>on" : "<red>off"));
    }

    public void party(Player p) {
        Party party = pd.parties().of(p.getUniqueId());
        Menu m = new Menu(1, "<yellow>Party");
        if (party == null) {
            m.button(4, Menu.icon(Material.NAME_TAG, "<green>Create a party", "Then /party invite <name>"),
                    (pl, c) -> {
                        pl.closeInventory();
                        pd.parties().create(pl);
                    });
            m.open(p);
            return;
        }
        m.button(1, Menu.icon(Material.BOOK, "<white>Members", "Click to list them"), (pl, c) -> pd.parties().info(pl));
        m.button(3, Menu.icon(Material.IRON_SWORD, "<white>Free for all", "Everyone against everyone"),
                (pl, c) -> kitPicker(pl, "<yellow>Party FFA kit", false, (x, k) -> pd.parties().internal(x, k, false)));
        m.button(5, Menu.icon(Material.SHIELD, "<white>Split", "Two random teams"),
                (pl, c) -> kitPicker(pl, "<yellow>Party split kit", false, (x, k) -> pd.parties().internal(x, k, true)));
        m.button(7, Menu.icon(Material.BARRIER, "<red>Leave the party"), (pl, c) -> {
            pl.closeInventory();
            pd.parties().leave(pl);
        });
        m.open(p);
    }

    /** Read-only view of a player's inventory at the end of a match. */
    public void inventory(Player p, String name, ItemStack[] items) {
        Menu m = new Menu(5, "<gray>" + name + "'s inventory");
        for (int i = 0; i < Math.min(36, items.length); i++) {
            int slot = i < 9 ? 27 + i : i - 9;
            if (items[i] != null) {
                m.button(slot, items[i].clone(), null);
            }
        }
        for (int i = 36; i < Math.min(41, items.length); i++) {
            if (items[i] != null) {
                m.button(i, items[i].clone(), null);
            }
        }
        m.open(p);
    }

    /** Stats in a menu: one icon per kit the player has played. */
    public void stats(Player p, Profile target) {
        Menu m = new Menu(3, "<aqua>" + target.name() + "'s stats");
        int slot = 0;
        StatsRow g = target.allStats().get(StatsRow.GLOBAL);
        if (g != null) {
            m.button(slot++, Menu.icon(Material.NETHER_STAR, "<gold>Everything", line(g)), null);
        }
        for (Kit k : pd.kits().enabled()) {
            StatsRow r = target.allStats().get(k.id());
            if (r == null || slot >= 27) {
                continue;
            }
            Divisions.Division d = pd.settings().divisions.of(r.elo);
            m.button(slot++, Menu.icon(k.icon(), "<white>" + k.displayName(), line(r),
                    k.ranked() ? "Elo <white>" + r.elo + (d == null ? "" : " " + d.display()) : ""), null);
        }
        m.open(p);
    }

    private static String line(StatsRow r) {
        return "<green>" + r.wins + "W <red>" + r.losses + "L <gray>· streak <white>" + r.streak + " <gray>(best "
                + r.bestStreak + ") · " + r.kills + " kills";
    }
}
