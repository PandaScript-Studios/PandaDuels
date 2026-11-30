package dev.pandascript.pandaduels.logic;

/** Standard Elo with a higher K while a player is still in placement matches. */
public final class Elo {

    private final int k;
    private final int placementK;
    private final int placementMatches;
    private final int floor;

    public Elo(int k, int placementK, int placementMatches, int floor) {
        this.k = k;
        this.placementK = placementK;
        this.placementMatches = placementMatches;
        this.floor = floor;
    }

    public static double expected(double rating, double opponent) {
        return 1.0 / (1.0 + Math.pow(10.0, (opponent - rating) / 400.0));
    }

    /**
     * The change for one player. {@code ownRating} is the team average for team matches, {@code opponentRating}
     * the other team's average, {@code playedBefore} this player's ranked matches in this kit before this one.
     */
    public int change(double ownRating, double opponentRating, boolean won, int playedBefore) {
        int factor = playedBefore < placementMatches ? placementK : k;
        double score = won ? 1.0 : 0.0;
        return (int) Math.round(factor * (score - expected(ownRating, opponentRating)));
    }

    public int apply(int current, int change) {
        return Math.max(floor, current + change);
    }

    /** Season reset: everyone keeps {@code keep} (0..1) of their distance from {@code base}. */
    public static int soften(int current, int base, double keep) {
        return (int) Math.round(base + (current - base) * keep);
    }
}
