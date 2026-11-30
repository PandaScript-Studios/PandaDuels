package dev.pandascript.pandaduels.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Every database call runs on one thread, in the order it was asked for. That keeps writes for one player in
 * order without locks, and never blocks a game thread.
 */
public final class Storage {

    public record Snapshot(UUID uuid, String state, String data) {
    }

    public record Escrow(String id, String matchId, UUID uuid, double amount, String state, String note) {
    }

    public record Mail(String id, UUID uuid, String items, String reason) {
    }

    public record HistoryRow(String matchId, String kit, boolean ranked, String kind, long ended, boolean won,
                             int eloBefore, int eloAfter, String opponents) {
    }

    public record TopRow(UUID uuid, String name, int value) {
    }

    private final Database db;
    private final Logger log;
    private final int startElo;
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PandaDuels-DB");
        t.setDaemon(true);
        return t;
    });

    public Storage(Database db, Logger log, int startElo) {
        this.db = db;
        this.log = log;
        this.startElo = startElo;
    }

    public Database database() {
        return db;
    }

    interface Job<T> {
        T run(Connection c) throws SQLException;
    }

    <T> CompletableFuture<T> submit(String what, Job<T> job) {
        CompletableFuture<T> f = new CompletableFuture<>();
        exec.execute(() -> {
            try (Connection c = db.connection()) {
                f.complete(job.run(c));
            } catch (Throwable t) {
                log.log(Level.SEVERE, "Database: " + what + " failed", t);
                f.completeExceptionally(t);
            }
        });
        return f;
    }

    /** Runs a job on the database thread and waits for it. Only for shutdown and startup. */
    public <T> T now(String what, Job<T> job) {
        return submit(what, job).join();
    }

    public void shutdown() {
        exec.shutdown();
        try {
            if (!exec.awaitTermination(15, TimeUnit.SECONDS)) {
                log.severe("Database: writes were still running after 15 s at shutdown");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        db.close();
    }

    // players

    public CompletableFuture<Boolean> loadPlayer(UUID uuid, String name) {
        return submit("load player", c -> {
            boolean requests = true;
            try (PreparedStatement ps = c.prepareStatement("SELECT requests FROM pd_players WHERE uuid = ?")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        requests = rs.getInt(1) != 0;
                    }
                }
            }
            upsert(c, "UPDATE pd_players SET name = ?, updated = ? WHERE uuid = ?",
                    new Object[]{name, System.currentTimeMillis(), uuid.toString()},
                    "INSERT INTO pd_players (uuid, name, requests, updated) VALUES (?, ?, 1, ?)",
                    new Object[]{uuid.toString(), name, System.currentTimeMillis()});
            return requests;
        });
    }

    public CompletableFuture<Void> setRequests(UUID uuid, boolean on) {
        return submit("save duel request setting", c -> {
            exec(c, "UPDATE pd_players SET requests = ? WHERE uuid = ?", on ? 1 : 0, uuid.toString());
            return null;
        });
    }

    public CompletableFuture<UUID> uuidOf(String name) {
        return submit("find player", c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT uuid FROM pd_players WHERE LOWER(name) = LOWER(?) ORDER BY updated DESC LIMIT 1")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? UUID.fromString(rs.getString(1)) : null;
                }
            }
        });
    }

    // stats
    //
    // Stats are written only by the calls below, each in one step on the database thread, and each hands the rows
    // it left behind to its cache callback before the next call runs. Nothing is read in one call and written back
    // in another, so a reset can't be undone by a result, a load or a save that started before it.

    public CompletableFuture<Void> loadStats(UUID uuid, Consumer<Map<String, StatsRow>> cache) {
        return submit("load stats", c -> {
            cache.accept(readStats(c, uuid));
            return null;
        });
    }

    /** {@code change} edits the player's rows and returns the ones to save. */
    public CompletableFuture<Void> changeStats(UUID uuid, Function<Map<String, StatsRow>, List<StatsRow>> change,
                                               Consumer<Map<String, StatsRow>> cache) {
        return submit("save stats", c -> {
            Map<String, StatsRow> rows = readStats(c, uuid);
            for (StatsRow r : change.apply(rows)) {
                upsert(c, "UPDATE pd_stats SET elo = ?, wins = ?, losses = ?, kills = ?, deaths = ?, streak = ?,"
                                + " best_streak = ?, ranked_played = ? WHERE uuid = ? AND kit = ?",
                        new Object[]{r.elo, r.wins, r.losses, r.kills, r.deaths, r.streak, r.bestStreak,
                                r.rankedPlayed, uuid.toString(), r.kit},
                        "INSERT INTO pd_stats (uuid, kit, elo, wins, losses, kills, deaths, streak, best_streak,"
                                + " ranked_played) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        new Object[]{uuid.toString(), r.kit, r.elo, r.wins, r.losses, r.kills, r.deaths, r.streak,
                                r.bestStreak, r.rankedPlayed});
            }
            cache.accept(rows);
            return null;
        });
    }

    private static Map<String, StatsRow> readStats(Connection c, UUID uuid) throws SQLException {
        Map<String, StatsRow> out = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT kit, elo, wins, losses, kills, deaths, streak,"
                + " best_streak, ranked_played FROM pd_stats WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    StatsRow r = new StatsRow(rs.getString(1), rs.getInt(2));
                    r.wins = rs.getInt(3);
                    r.losses = rs.getInt(4);
                    r.kills = rs.getInt(5);
                    r.deaths = rs.getInt(6);
                    r.streak = rs.getInt(7);
                    r.bestStreak = rs.getInt(8);
                    r.rankedPlayed = rs.getInt(9);
                    out.put(r.kit, r);
                }
            }
        }
        return out;
    }

    /** column: elo, wins, kills or best_streak. */
    public CompletableFuture<List<TopRow>> top(String kit, String column, int limit) {
        if (!List.of("elo", "wins", "kills", "best_streak").contains(column)) {
            throw new IllegalArgumentException(column);
        }
        return submit("leaderboard", c -> {
            List<TopRow> out = new ArrayList<>();
            String where = column.equals("elo") ? " AND s.ranked_played > 0" : "";
            try (PreparedStatement ps = c.prepareStatement("SELECT s.uuid, p.name, s." + column + " FROM pd_stats s"
                    + " JOIN pd_players p ON p.uuid = s.uuid WHERE s.kit = ?" + where
                    + " ORDER BY s." + column + " DESC LIMIT ?")) {
                ps.setString(1, kit);
                ps.setInt(2, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new TopRow(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getInt(3)));
                    }
                }
            }
            return out;
        });
    }

    /** {@code cached} is read on the database thread: the players whose new rows {@code cache} should get. */
    public CompletableFuture<Integer> softenElo(int base, double keep, Collection<UUID> cached,
                                                BiConsumer<UUID, Map<String, StatsRow>> cache) {
        return submit("season reset", c -> {
            int changed;
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE pd_stats SET elo = ROUND(? + (elo - ?) * ?), streak = 0")) {
                ps.setInt(1, base);
                ps.setInt(2, base);
                ps.setDouble(3, keep);
                changed = ps.executeUpdate();
            }
            for (UUID uuid : cached) {
                cache.accept(uuid, readStats(c, uuid));
            }
            return changed;
        });
    }

    public CompletableFuture<Void> resetStats(UUID uuid, Consumer<Map<String, StatsRow>> cache) {
        return submit("reset stats", c -> {
            exec(c, "DELETE FROM pd_stats WHERE uuid = ?", uuid.toString());
            cache.accept(Map.of());
            return null;
        });
    }

    // matches

    public record MatchPlayerRow(UUID uuid, String name, int team, boolean won, int eloBefore, int eloAfter) {
    }

    public CompletableFuture<Void> saveMatch(String id, String kit, boolean ranked, String kind, String arena,
                                             long started, long ended, int winnerTeam, String summary,
                                             List<MatchPlayerRow> players) {
        return submit("save match", c -> {
            exec(c, "INSERT INTO pd_matches (id, kit, ranked, kind, arena, started, ended, winner_team, summary)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", id, kit, ranked ? 1 : 0, kind, arena, started, ended,
                    winnerTeam, summary);
            for (MatchPlayerRow p : players) {
                exec(c, "INSERT INTO pd_match_players (match_id, uuid, name, team, won, elo_before, elo_after)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?)", id, p.uuid().toString(), p.name(), p.team(),
                        p.won() ? 1 : 0, p.eloBefore(), p.eloAfter());
            }
            return null;
        });
    }

    public CompletableFuture<List<HistoryRow>> history(UUID uuid, int limit) {
        return submit("match history", c -> {
            List<HistoryRow> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT m.id, m.kit, m.ranked, m.kind, m.ended, mp.won,"
                    + " mp.elo_before, mp.elo_after, mp.team FROM pd_match_players mp JOIN pd_matches m ON m.id = mp.match_id"
                    + " WHERE mp.uuid = ? ORDER BY m.ended DESC LIMIT ?")) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String matchId = rs.getString(1);
                        int team = rs.getInt(9);
                        out.add(new HistoryRow(matchId, rs.getString(2), rs.getInt(3) != 0, rs.getString(4),
                                rs.getLong(5), rs.getInt(6) != 0, rs.getInt(7), rs.getInt(8),
                                opponents(c, matchId, team)));
                    }
                }
            }
            return out;
        });
    }

    private String opponents(Connection c, String matchId, int team) throws SQLException {
        List<String> names = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT name FROM pd_match_players WHERE match_id = ? AND team <> ? ORDER BY name")) {
            ps.setString(1, matchId);
            ps.setInt(2, team);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    names.add(rs.getString(1));
                }
            }
        }
        return String.join(", ", names);
    }

    // snapshots: what a player gets back when they leave a match

    public CompletableFuture<Void> saveSnapshot(UUID uuid, String state, String data) {
        return submit("save snapshot", c -> {
            upsert(c, "UPDATE pd_snapshots SET state = ?, data = ?, created = ? WHERE uuid = ?",
                    new Object[]{state, data, System.currentTimeMillis(), uuid.toString()},
                    "INSERT INTO pd_snapshots (uuid, state, data, created) VALUES (?, ?, ?, ?)",
                    new Object[]{uuid.toString(), state, data, System.currentTimeMillis()});
            return null;
        });
    }

    public CompletableFuture<Snapshot> loadSnapshot(UUID uuid) {
        return submit("load snapshot", c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT state, data FROM pd_snapshots WHERE uuid = ?")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? new Snapshot(uuid, rs.getString(1), rs.getString(2)) : null;
                }
            }
        });
    }

    /** Deletes only the snapshot that was applied, so a newer one written since is kept. */
    public CompletableFuture<Void> deleteSnapshot(UUID uuid, String data) {
        return submit("delete snapshot", c -> {
            exec(c, "DELETE FROM pd_snapshots WHERE uuid = ? AND data = ?", uuid.toString(), data);
            return null;
        });
    }

    /**
     * An own-inventory stake in one transaction: the loser's snapshot becomes {@code loserFinal} (no items) and the
     * winner gets {@code items} as mail. Either both happen or neither.
     */
    public CompletableFuture<Void> stake(UUID loser, String loserFinal, UUID winner, String items, String reason) {
        return submit("stake transfer", c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                upsert(c, "UPDATE pd_snapshots SET state = ?, data = ?, created = ? WHERE uuid = ?",
                        new Object[]{"FINAL", loserFinal, System.currentTimeMillis(), loser.toString()},
                        "INSERT INTO pd_snapshots (uuid, state, data, created) VALUES (?, ?, ?, ?)",
                        new Object[]{loser.toString(), "FINAL", loserFinal, System.currentTimeMillis()});
                exec(c, "INSERT INTO pd_mail (id, uuid, items, reason, created) VALUES (?, ?, ?, ?, ?)",
                        UUID.randomUUID().toString(), winner.toString(), items, reason, System.currentTimeMillis());
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
            return null;
        });
    }

    // escrow

    public CompletableFuture<Void> escrow(Escrow e) {
        return submit("escrow", c -> {
            upsert(c, "UPDATE pd_escrow SET state = ?, note = ?, updated = ? WHERE id = ?",
                    new Object[]{e.state(), e.note(), System.currentTimeMillis(), e.id()},
                    "INSERT INTO pd_escrow (id, match_id, uuid, amount, state, note, updated) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    new Object[]{e.id(), e.matchId(), e.uuid().toString(), e.amount(), e.state(), e.note(),
                            System.currentTimeMillis()});
            return null;
        });
    }

    public CompletableFuture<List<Escrow>> escrowsIn(List<String> states) {
        return submit("list escrow", c -> {
            List<Escrow> out = new ArrayList<>();
            String in = String.join(",", states.stream().map(s -> "?").toList());
            try (PreparedStatement ps = c.prepareStatement("SELECT id, match_id, uuid, amount, state, note FROM pd_escrow"
                    + " WHERE state IN (" + in + ") ORDER BY updated")) {
                for (int i = 0; i < states.size(); i++) {
                    ps.setString(i + 1, states.get(i));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Escrow(rs.getString(1), rs.getString(2), UUID.fromString(rs.getString(3)),
                                rs.getDouble(4), rs.getString(5), rs.getString(6)));
                    }
                }
            }
            return out;
        });
    }

    // mail: items waiting for a player

    public CompletableFuture<Void> addMail(UUID uuid, String items, String reason) {
        return submit("add mail", c -> {
            exec(c, "INSERT INTO pd_mail (id, uuid, items, reason, created) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID().toString(), uuid.toString(), items, reason, System.currentTimeMillis());
            return null;
        });
    }

    public CompletableFuture<List<Mail>> mail(UUID uuid) {
        return submit("load mail", c -> {
            List<Mail> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id, items, reason FROM pd_mail WHERE uuid = ? ORDER BY created")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Mail(rs.getString(1), uuid, rs.getString(2), rs.getString(3)));
                    }
                }
            }
            return out;
        });
    }

    /** Reads and deletes all of a player's mail in one step, so two claims can't both get it. */
    public CompletableFuture<List<Mail>> takeMail(UUID uuid) {
        return submit("take mail", c -> {
            List<Mail> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id, items, reason FROM pd_mail WHERE uuid = ? ORDER BY created")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Mail(rs.getString(1), uuid, rs.getString(2), rs.getString(3)));
                    }
                }
            }
            for (Mail m : out) {
                exec(c, "DELETE FROM pd_mail WHERE id = ?", m.id());
            }
            return out;
        });
    }

    // kit layouts

    public CompletableFuture<Map<String, String>> layouts(UUID uuid) {
        return submit("load layouts", c -> {
            Map<String, String> out = new HashMap<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT kit, contents FROM pd_layouts WHERE uuid = ?")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.put(rs.getString(1), rs.getString(2));
                    }
                }
            }
            return out;
        });
    }

    public CompletableFuture<Void> saveLayout(UUID uuid, String kit, String contents) {
        return submit("save layout", c -> {
            if (contents == null) {
                exec(c, "DELETE FROM pd_layouts WHERE uuid = ? AND kit = ?", uuid.toString(), kit);
                return null;
            }
            upsert(c, "UPDATE pd_layouts SET contents = ? WHERE uuid = ? AND kit = ?",
                    new Object[]{contents, uuid.toString(), kit},
                    "INSERT INTO pd_layouts (uuid, kit, contents) VALUES (?, ?, ?)",
                    new Object[]{uuid.toString(), kit, contents});
            return null;
        });
    }

    // meta

    public CompletableFuture<String> meta(String key) {
        return submit("read meta", c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT v FROM pd_meta WHERE k = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString(1) : null;
                }
            }
        });
    }

    public CompletableFuture<Void> meta(String key, String value) {
        return submit("write meta", c -> {
            upsert(c, "UPDATE pd_meta SET v = ? WHERE k = ?", new Object[]{value, key},
                    "INSERT INTO pd_meta (k, v) VALUES (?, ?)", new Object[]{key, value});
            return null;
        });
    }

    public int startElo() {
        return startElo;
    }

    // helpers

    private static void upsert(Connection c, String update, Object[] updateArgs, String insert, Object[] insertArgs)
            throws SQLException {
        if (exec(c, update, updateArgs) == 0) {
            exec(c, insert, insertArgs);
        }
    }

    private static int exec(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps.executeUpdate();
        }
    }
}
