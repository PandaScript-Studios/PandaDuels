package dev.pandascript.pandaduels.kit;

/** Numbers a kit's rules use. All have safe defaults. */
public final class KitSettings {

    /** First to this many round wins takes the match. */
    public int roundsToWin = 1;
    /** Seconds before the match ends in sudden death (0 = no limit). */
    public int timeLimitSeconds = 0;
    public int boxingHits = 100;
    public int pearlCooldownSeconds = 15;
    /** Blocks above the arena floor where placing stops. */
    public int buildHeight = 20;
    /** Max health in half hearts when HEALTH_SCALE is on. */
    public double maxHealth = 20.0;
    /** Seconds of countdown before each round. */
    public int countdownSeconds = 5;

    public KitSettings copy() {
        KitSettings c = new KitSettings();
        c.roundsToWin = roundsToWin;
        c.timeLimitSeconds = timeLimitSeconds;
        c.boxingHits = boxingHits;
        c.pearlCooldownSeconds = pearlCooldownSeconds;
        c.buildHeight = buildHeight;
        c.maxHealth = maxHealth;
        c.countdownSeconds = countdownSeconds;
        return c;
    }
}
