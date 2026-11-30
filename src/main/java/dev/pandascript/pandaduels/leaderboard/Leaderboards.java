package dev.pandascript.pandaduels.leaderboard;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.storage.StatsRow;
import dev.pandascript.pandaduels.storage.Storage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Top lists per kit (and "*" for everything), read from storage on a timer so menus and placeholders are instant. */
public final class Leaderboards {

    public static final List<String> COLUMNS = List.of("elo", "wins", "kills", "best_streak");

    private final PandaDuelsPlugin pd;
    private final Map<String, List<Storage.TopRow>> cache = new ConcurrentHashMap<>();

    public Leaderboards(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    public void start() {
        pd.sched().asyncTimer(2, pd.settings().leaderboardRefreshSeconds, TimeUnit.SECONDS, this::refresh);
    }

    public void refresh() {
        List<String> kits = new ArrayList<>();
        kits.add(StatsRow.GLOBAL);
        for (Kit k : pd.kits().all()) {
            kits.add(k.id());
        }
        int size = pd.settings().leaderboardSize;
        for (String kit : kits) {
            for (String col : COLUMNS) {
                pd.storage().top(kit, col, size).thenAccept(rows -> cache.put(kit + "|" + col, rows));
            }
        }
    }

    public List<Storage.TopRow> top(String kit, String column) {
        return cache.getOrDefault(kit + "|" + column, List.of());
    }
}
