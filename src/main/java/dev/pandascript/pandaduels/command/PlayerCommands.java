package dev.pandascript.pandaduels.command;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.logic.Divisions;
import dev.pandascript.pandaduels.match.Match;
import dev.pandascript.pandaduels.storage.StatsRow;
import dev.pandascript.pandaduels.storage.Storage;
import dev.pandascript.pandaduels.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /queue, /leave, /spectate, /stats, /leaderboard, /duelhistory, /kiteditor, /tournament. */
public final class PlayerCommands implements TabExecutor {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d HH:mm").withZone(ZoneId.systemDefault());

    private final PandaDuelsPlugin pd;

    public PlayerCommands(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("stats") && !(sender instanceof Player) && args.length > 0) {
            stats(sender, args[0], args.length > 1 ? args[1] : null);
            return true;
        }
        Player p = Cmd.player(pd, sender);
        if (p == null) {
            return true;
        }
        switch (name) {
            case "queue" -> queue(p, args);
            case "leave" -> leave(p);
            case "spectate" -> spectate(p, args);
            case "stats" -> {
                if (args.length == 0) {
                    pd.menus().stats(p, pd.profiles().get(p));
                } else {
                    stats(p, args[0], args.length > 1 ? args[1] : null);
                }
            }
            case "leaderboard" -> pd.menus().leaderboard(p, args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : null);
            case "duelhistory" -> history(p, args.length > 0 ? args[0] : p.getName());
            case "kiteditor" -> editor(p, args);
            case "tournament" -> tournament(p, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void queue(Player p, String[] args) {
        if (!p.hasPermission("pandaduels.queue")) {
            pd.msg().send(p, "no-permission");
            return;
        }
        if (args.length == 0) {
            pd.menus().queue(p, false);
            return;
        }
        if (args[0].equalsIgnoreCase("leave")) {
            leave(p);
            return;
        }
        if (args[0].equalsIgnoreCase("ranked") || args[0].equalsIgnoreCase("unranked")) {
            pd.menus().queue(p, args[0].equalsIgnoreCase("ranked"));
            return;
        }
        boolean ranked = args.length > 1 && args[1].equalsIgnoreCase("ranked");
        pd.queues().join(p, args[0].toLowerCase(Locale.ROOT), ranked);
    }

    /** Whatever they're in: queue, waiting match, match (forfeit), spectating, tournament signup. */
    private void leave(Player p) {
        UUID u = p.getUniqueId();
        Match m = pd.matches().of(u);
        if (m != null) {
            m.forfeit(u, true);
            return;
        }
        if (pd.matches().cancelPending(u)) {
            pd.msg().send(p, "queue-left");
            return;
        }
        if (pd.matches().spectating(u) != null) {
            pd.matches().stopSpectating(u);
            return;
        }
        if (pd.queues().leave(u, true)) {
            return;
        }
        pd.tournaments().leave(p);
    }

    private void spectate(Player p, String[] args) {
        if (!p.hasPermission("pandaduels.spectate")) {
            pd.msg().send(p, "no-permission");
            return;
        }
        if (args.length == 0) {
            return;
        }
        Player target = Cmd.online(pd, p, args[0]);
        if (target == null) {
            return;
        }
        Match m = pd.matches().of(target.getUniqueId());
        if (m == null) {
            pd.msg().send(p, "spectate-none", "name", target.getName());
            return;
        }
        if (pd.isBusy(p.getUniqueId()) && pd.matches().spectating(p.getUniqueId()) == null) {
            pd.msg().send(p, "busy");
            return;
        }
        pd.matches().spectate(p, m);
        pd.msg().send(p, "spectate-start", "name", target.getName());
    }

    private void stats(CommandSender to, String name, String kitId) {
        resolve(name).thenAccept(found -> {
            if (found == null) {
                pd.msg().send(to, "unknown-player", "name", name);
                return;
            }
            pd.profiles().lookup(found, name).thenAccept(profile -> {
                Kit only = kitId == null ? null : pd.kits().get(kitId);
                pd.msg().send(to, "stats-header", "name", name, "kit", only == null ? "" : " in " + only.displayName());
                for (StatsRow r : profile.allStats().values()) {
                    if (only != null && !r.kit.equals(only.id())) {
                        continue;
                    }
                    Divisions.Division d = pd.settings().divisions.of(r.elo);
                    Kit k = pd.kits().get(r.kit);
                    pd.msg().send(to, "stats-line", "kit", r.kit.equals(StatsRow.GLOBAL) ? "All" : k == null ? r.kit : k.displayName(),
                            "elo", String.valueOf(r.elo), "division", d == null ? Text.mm("") : Text.mm(d.display()),
                            "wins", String.valueOf(r.wins), "losses", String.valueOf(r.losses),
                            "streak", String.valueOf(r.streak), "best", String.valueOf(r.bestStreak));
                }
            });
        });
    }

    private java.util.concurrent.CompletableFuture<UUID> resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return java.util.concurrent.CompletableFuture.completedFuture(online.getUniqueId());
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        if (cached != null) {
            return java.util.concurrent.CompletableFuture.completedFuture(cached.getUniqueId());
        }
        return pd.storage().uuidOf(name);
    }

    private void history(Player p, String name) {
        resolve(name).thenAccept(u -> {
            if (u == null) {
                pd.msg().send(p, "unknown-player", "name", name);
                return;
            }
            pd.storage().history(u, 10).thenAccept(rows -> {
                if (rows.isEmpty()) {
                    pd.msg().send(p, "history-none");
                    return;
                }
                pd.msg().send(p, "history-header", "name", name);
                for (Storage.HistoryRow r : rows) {
                    String elo = r.ranked() ? " <dark_gray>· <white>" + r.eloBefore() + " → " + r.eloAfter() : "";
                    Kit k = pd.kits().get(r.kit());
                    p.sendMessage(Text.mm(pd.msg().raw("history-line").replace("<elo>", elo),
                            "result", Text.mm(r.won() ? "<green>W" : "<red>L"),
                            "kit", k == null ? r.kit() : k.displayName(), "opponents", r.opponents(),
                            "when", WHEN.format(Instant.ofEpochMilli(r.ended()))));
                }
            });
        });
    }

    private void editor(Player p, String[] args) {
        if (args.length == 0) {
            pd.menus().kitPicker(p, "<gray>Edit which kit?", false, (pl, k) -> pd.editor().open(pl, k));
            return;
        }
        Kit kit = pd.kits().get(args[0]);
        if (kit == null) {
            pd.msg().send(p, "unknown-kit", "kit", args[0]);
            return;
        }
        if (args.length > 1 && args[1].equalsIgnoreCase("reset")) {
            pd.profiles().saveLayout(p.getUniqueId(), kit.id(), null);
            pd.msg().send(p, "editor-reset", "kit", kit.displayName());
            return;
        }
        pd.editor().open(p, kit);
    }

    private void tournament(Player p, String[] args) {
        String sub = args.length == 0 ? "join" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "leave" -> pd.tournaments().leave(p);
            case "info" -> p.sendMessage(Text.mm("<gray>Tournament: <white>" + pd.tournaments().describe()));
            default -> pd.tournaments().join(p);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        return switch (name) {
            case "queue" -> args.length == 1 ? Cmd.filter(withExtra(Cmd.kits(pd), "leave", "ranked", "unranked"), args[0])
                    : args.length == 2 ? Cmd.filter(List.of("ranked", "unranked"), args[1]) : List.of();
            case "spectate", "duelhistory" -> args.length == 1 ? Cmd.filter(Cmd.players(), args[0]) : List.of();
            case "stats" -> args.length == 1 ? Cmd.filter(Cmd.players(), args[0])
                    : args.length == 2 ? Cmd.filter(Cmd.kits(pd), args[1]) : List.of();
            case "leaderboard" -> args.length == 1 ? Cmd.filter(Cmd.kits(pd), args[0]) : List.of();
            case "kiteditor" -> args.length == 1 ? Cmd.filter(Cmd.kits(pd), args[0])
                    : args.length == 2 ? Cmd.filter(List.of("reset"), args[1]) : List.of();
            case "tournament" -> args.length == 1 ? Cmd.filter(List.of("join", "leave", "info"), args[0]) : List.of();
            default -> List.of();
        };
    }

    private static List<String> withExtra(List<String> base, String... extra) {
        base.addAll(List.of(extra));
        return base;
    }
}
