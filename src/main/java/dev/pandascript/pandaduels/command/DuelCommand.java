package dev.pandascript.pandaduels.command;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.kit.KitManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /duel &lt;player&gt; [kit|own] [rounds] [$bet] [stake], /duel accept|deny &lt;player&gt;, /duel toggle, /duel rematch,
 * /duel claim. Rounds are 1-9; a bet is written with $ (or any number above 9).
 */
public final class DuelCommand implements TabExecutor {

    private final PandaDuelsPlugin pd;

    public DuelCommand(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player p = Cmd.player(pd, sender);
        if (p == null) {
            return true;
        }
        if (args.length == 0) {
            p.sendMessage(pd.msg().get("prefix").append(net.kyori.adventure.text.Component.text(
                    "/duel <player> [kit] [rounds] [$bet] [stake], /duel accept|deny <player>, /duel toggle, /duel rematch, /duel claim")));
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "accept", "deny" -> {
                if (args.length < 2) {
                    return false;
                }
                Player from = Cmd.online(pd, p, args[1]);
                if (from != null) {
                    if (sub.equals("accept")) {
                        pd.requests().accept(p, from);
                    } else {
                        pd.requests().deny(p, from);
                    }
                }
                return true;
            }
            case "toggle" -> {
                pd.menus().toggleRequests(p);
                return true;
            }
            case "rematch" -> {
                pd.requests().rematch(p);
                return true;
            }
            case "claim" -> {
                pd.mail().claim(p);
                return true;
            }
            default -> {
            }
        }
        if (!p.hasPermission("pandaduels.duel")) {
            pd.msg().send(p, "no-permission");
            return true;
        }
        Player target = Cmd.online(pd, p, args[0]);
        if (target == null) {
            return true;
        }
        int rounds = 0;
        double bet = 0;
        boolean stake = false;
        Kit kit = null;
        for (int i = 1; i < args.length; i++) {
            String a = args[i].toLowerCase(Locale.ROOT);
            if (a.equals("stake")) {
                stake = true;
            } else if (a.startsWith("$")) {
                bet = parse(a.substring(1));
            } else if (a.matches("\\d+(\\.\\d+)?[km]?")) {
                double n = parse(a);
                if (n >= 1 && n <= 9 && !a.endsWith("k") && !a.endsWith("m")) {
                    rounds = (int) n;
                } else {
                    bet = n;
                }
            } else if (kit == null) {
                kit = pd.kits().get(a);
                if (kit == null || !kit.enabled()) {
                    pd.msg().send(p, "unknown-kit", "kit", args[i]);
                    return true;
                }
            }
        }
        if (stake) {
            if (!pd.settings().allowStake || !p.hasPermission("pandaduels.duel.stake")) {
                pd.msg().send(p, "no-permission");
                return true;
            }
            kit = pd.kits().get(KitManager.OWN);
        }
        if (bet < 0) {
            pd.msg().send(p, "bet-range", "min", String.valueOf(pd.settings().betMin), "max", String.valueOf(pd.settings().betMax));
            return true;
        }
        int r = rounds;
        double b = bet;
        boolean s = stake;
        if (kit == null) {
            pd.menus().kitPicker(p, "<dark_aqua>Duel " + target.getName(), false,
                    (pl, k) -> pd.requests().send(pl, target, k, r, b, s));
            return true;
        }
        pd.requests().send(p, target, kit, r, b, s);
        return true;
    }

    private static double parse(String s) {
        try {
            double mult = 1;
            if (s.endsWith("k")) {
                mult = 1_000;
                s = s.substring(0, s.length() - 1);
            } else if (s.endsWith("m")) {
                mult = 1_000_000;
                s = s.substring(0, s.length() - 1);
            }
            return Double.parseDouble(s.replace(",", "")) * mult;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> opts = new ArrayList<>(Cmd.players());
            opts.addAll(List.of("accept", "deny", "toggle", "rematch", "claim"));
            return Cmd.filter(opts, args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("accept") || args[0].equalsIgnoreCase("deny"))) {
            return Cmd.filter(Cmd.players(), args[1]);
        }
        if (args.length == 2) {
            List<String> opts = Cmd.kits(pd);
            opts.add("own");
            return Cmd.filter(opts, args[1]);
        }
        return Cmd.filter(List.of("1", "3", "5", "$1000", "stake"), args[args.length - 1]);
    }
}
