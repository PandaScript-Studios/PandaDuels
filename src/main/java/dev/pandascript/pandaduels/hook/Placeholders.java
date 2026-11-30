package dev.pandascript.pandaduels.hook;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.logic.Divisions;
import dev.pandascript.pandaduels.match.Match;
import dev.pandascript.pandaduels.player.Profile;
import dev.pandascript.pandaduels.storage.StatsRow;
import dev.pandascript.pandaduels.storage.Storage;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Locale;

/**
 * %pandaduels_elo[_kit]%, _wins, _losses, _kills, _deaths, _streak, _beststreak, _winrate[_kit], _division[_kit],
 * _in_match, _opponent, _queued_kit[_ranked], _playing[_kit], _top_column_kit_n_name / _value
 * (kit "all" = everything, column elo|wins|kills|best_streak).
 */
public final class Placeholders extends PlaceholderExpansion {

    private final PandaDuelsPlugin pd;

    public Placeholders(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    @Override
    public String getIdentifier() {
        return "pandaduels";
    }

    @Override
    public String getAuthor() {
        return "PandaScript";
    }

    @Override
    public String getVersion() {
        return pd.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String p = params.toLowerCase(Locale.ROOT);
        if (p.startsWith("top_")) {
            return top(p.substring(4));
        }
        if (p.startsWith("queued_")) {
            String rest = p.substring(7);
            boolean ranked = rest.endsWith("_ranked");
            return String.valueOf(pd.queues().waiting(ranked ? rest.substring(0, rest.length() - 7) : rest, ranked));
        }
        if (p.equals("playing")) {
            return String.valueOf(pd.matches().playersInMatches());
        }
        if (p.startsWith("playing_")) {
            return String.valueOf(pd.matches().playersInMatches(p.substring(8)));
        }
        if (player == null) {
            return "";
        }
        if (p.equals("in_match")) {
            return pd.matches().of(player.getUniqueId()) != null ? "yes" : "no";
        }
        if (p.equals("opponent")) {
            Match m = pd.matches().of(player.getUniqueId());
            return m == null ? "" : m.opponentsOf(player.getUniqueId());
        }
        Profile profile = pd.profiles().get(player.getUniqueId());
        if (profile == null) {
            return "";
        }
        String[] parts = p.split("_", 2);
        String kit = parts.length > 1 ? parts[1] : StatsRow.GLOBAL;
        StatsRow r = profile.statsOrNull(kit);
        int elo = r == null ? pd.settings().startElo : r.elo;
        return switch (parts[0]) {
            case "elo" -> String.valueOf(elo);
            case "wins" -> String.valueOf(r == null ? 0 : r.wins);
            case "losses" -> String.valueOf(r == null ? 0 : r.losses);
            case "kills" -> String.valueOf(r == null ? 0 : r.kills);
            case "deaths" -> String.valueOf(r == null ? 0 : r.deaths);
            case "streak" -> String.valueOf(r == null ? 0 : r.streak);
            case "beststreak" -> String.valueOf(r == null ? 0 : r.bestStreak);
            case "winrate" -> String.format("%.0f%%", r == null ? 0 : r.winRate() * 100);
            case "division" -> {
                Divisions.Division d = pd.settings().divisions.of(elo);
                yield d == null ? "" : d.id();
            }
            default -> null;
        };
    }

    /** column_kit_n_name|value, e.g. elo_nodebuff_1_name. */
    private String top(String rest) {
        String[] parts = rest.split("_");
        if (parts.length < 4) {
            return null;
        }
        String what = parts[parts.length - 1];
        int n;
        try {
            n = Integer.parseInt(parts[parts.length - 2]);
        } catch (NumberFormatException e) {
            return null;
        }
        String column;
        int kitStart;
        if (rest.startsWith("best_streak_")) {
            column = "best_streak";
            kitStart = 2;
        } else {
            column = parts[0];
            kitStart = 1;
        }
        String kit = String.join("_", java.util.Arrays.copyOfRange(parts, kitStart, parts.length - 2));
        if (kit.equals("all")) {
            kit = StatsRow.GLOBAL;
        }
        List<Storage.TopRow> rows = pd.leaderboards().top(kit, column);
        if (n < 1 || n > rows.size()) {
            return what.equals("name") ? "-" : "0";
        }
        Storage.TopRow row = rows.get(n - 1);
        return what.equals("name") ? row.name() : String.valueOf(row.value());
    }
}
