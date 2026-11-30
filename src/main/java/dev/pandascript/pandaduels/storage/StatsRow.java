package dev.pandascript.pandaduels.storage;

/** One player's numbers in one kit. Kit "*" holds the global totals. Edited only on the database thread, before a profile gets it. */
public final class StatsRow {

    public static final String GLOBAL = "*";

    public final String kit;
    public int elo;
    public int wins;
    public int losses;
    public int kills;
    public int deaths;
    public int streak;
    public int bestStreak;
    public int rankedPlayed;

    public StatsRow(String kit, int startElo) {
        this.kit = kit;
        this.elo = startElo;
    }

    public StatsRow copy() {
        StatsRow r = new StatsRow(kit, elo);
        r.wins = wins;
        r.losses = losses;
        r.kills = kills;
        r.deaths = deaths;
        r.streak = streak;
        r.bestStreak = bestStreak;
        r.rankedPlayed = rankedPlayed;
        return r;
    }

    public double winRate() {
        int played = wins + losses;
        return played == 0 ? 0 : (double) wins / played;
    }
}
