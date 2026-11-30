package dev.pandascript.pandaduels.command;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class PartyCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("create", "invite", "accept", "leave", "kick", "promote", "disband",
            "info", "chat", "duel", "accept-duel", "ffa", "split");

    private final PandaDuelsPlugin pd;

    public PartyCommand(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player p = Cmd.player(pd, sender);
        if (p == null) {
            return true;
        }
        if (!p.hasPermission("pandaduels.party")) {
            pd.msg().send(p, "no-permission");
            return true;
        }
        if (args.length == 0) {
            pd.menus().party(p);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "create" -> pd.parties().create(p);
            case "invite" -> {
                Player t = args.length > 1 ? Cmd.online(pd, p, args[1]) : null;
                if (t != null) {
                    pd.parties().invite(p, t);
                }
            }
            case "accept", "join" -> pd.parties().accept(p, args.length > 1 ? Cmd.online(pd, p, args[1]) : null);
            case "leave" -> pd.parties().leave(p);
            case "kick" -> {
                if (args.length > 1) {
                    pd.parties().kick(p, args[1]);
                }
            }
            case "promote", "leader" -> {
                Player t = args.length > 1 ? Cmd.online(pd, p, args[1]) : null;
                if (t != null) {
                    pd.parties().promote(p, t);
                }
            }
            case "disband" -> pd.parties().disband(p);
            case "info", "list" -> pd.parties().info(p);
            case "chat", "c" -> {
                if (args.length > 1) {
                    pd.parties().chat(p, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
                }
            }
            case "duel" -> {
                Player t = args.length > 1 ? Cmd.online(pd, p, args[1]) : null;
                if (t == null) {
                    return true;
                }
                Kit kit = args.length > 2 ? pd.kits().get(args[2]) : null;
                if (kit == null) {
                    pd.menus().kitPicker(p, "<yellow>Party duel kit", false, (pl, k) -> pd.parties().requestDuel(pl, t, k));
                } else {
                    pd.parties().requestDuel(p, t, kit);
                }
            }
            case "accept-duel" -> pd.parties().acceptDuel(p, args.length > 1 ? Cmd.online(pd, p, args[1]) : null);
            case "ffa", "split" -> {
                boolean split = sub.equals("split");
                Kit kit = args.length > 1 ? pd.kits().get(args[1]) : null;
                if (kit == null) {
                    pd.menus().kitPicker(p, "<yellow>Pick a kit", false, (pl, k) -> pd.parties().internal(pl, k, split));
                } else {
                    pd.parties().internal(p, kit, split);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Cmd.filter(SUBS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && List.of("ffa", "split").contains(sub)) {
            return Cmd.filter(Cmd.kits(pd), args[1]);
        }
        if (args.length == 2) {
            return Cmd.filter(Cmd.players(), args[1]);
        }
        if (args.length == 3 && sub.equals("duel")) {
            return Cmd.filter(Cmd.kits(pd), args[2]);
        }
        return List.of();
    }
}
