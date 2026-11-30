package dev.pandascript.pandaduels.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Named Elo bands, e.g. Bronze 0, Silver 1100, Gold 1300. */
public final class Divisions {

    public record Division(String id, String display, int minElo, List<String> commands) {
    }

    private final List<Division> divisions;

    public Divisions(List<Division> divisions) {
        List<Division> sorted = new ArrayList<>(divisions);
        sorted.sort(Comparator.comparingInt(Division::minElo));
        this.divisions = List.copyOf(sorted);
    }

    public List<Division> all() {
        return divisions;
    }

    public Division of(int elo) {
        Division found = null;
        for (Division d : divisions) {
            if (elo >= d.minElo()) {
                found = d;
            }
        }
        return found;
    }

    /** The division reached by going from {@code before} to {@code after}, if it is higher; else null. */
    public Division promotion(int before, int after) {
        Division a = of(before);
        Division b = of(after);
        if (b != null && (a == null || b.minElo() > a.minElo())) {
            return b;
        }
        return null;
    }
}
