package dev.pandascript.pandaduels.command;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Small helpers shared by the commands. */
final class Cmd {

    private Cmd() {
    }

    static Player player(PandaDuelsPlugin pd, CommandSender s) {
        if (s instanceof Player p) {
            return p;
        }
        pd.msg().send(s, "players-only");
        return null;
    }

    static Player online(PandaDuelsPlugin pd, CommandSender s, String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p == null) {
            pd.msg().send(s, "unknown-player", "name", name);
        }
        return p;
    }

    static List<String> filter(List<String> options, String typed) {
        String t = typed.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : options) {
            if (o.toLowerCase(Locale.ROOT).startsWith(t)) {
                out.add(o);
            }
        }
        return out;
    }

    static List<String> players() {
        List<String> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            out.add(p.getName());
        }
        return out;
    }

    static List<String> kits(PandaDuelsPlugin pd) {
        List<String> out = new ArrayList<>();
        for (Kit k : pd.kits().enabled()) {
            out.add(k.id());
        }
        return out;
    }
}
