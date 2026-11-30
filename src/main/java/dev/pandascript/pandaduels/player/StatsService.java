package dev.pandascript.pandaduels.player;

import dev.pandascript.pandaduels.logic.Elo;
import dev.pandascript.pandaduels.storage.StatsRow;
import dev.pandascript.pandaduels.storage.Storage;

import java.util.List;
import java.util.UUID;

/** Writes match results into players' stats, online or not. */
public final class StatsService {

    /** {@code won} null = draw. {@code eloChange} null = not ranked. */
    public record Outcome(UUID uuid, String name, String kit, Boolean won, int kills, int deaths, Integer eloChange) {
    }

    private final ProfileManager profiles;
    private final Storage storage;
    private final Elo elo;

    public StatsService(ProfileManager profiles, Storage storage, Elo elo) {
        this.profiles = profiles;
        this.storage = storage;
        this.elo = elo;
    }

    public void record(Outcome o) {
        profiles.lookup(o.uuid(), o.name()).thenAccept(profile -> {
            StatsRow kit;
            StatsRow global;
            synchronized (profile) {
                kit = profile.stats(o.kit());
                global = profile.stats(StatsRow.GLOBAL);
                apply(kit, o);
                apply(global, o);
                if (o.eloChange() != null) {
                    kit.elo = elo.apply(kit.elo, o.eloChange());
                    kit.rankedPlayed++;
                    global.rankedPlayed++;
                    int sum = 0;
                    int n = 0;
                    for (StatsRow r : profile.allStats().values()) {
                        if (!r.kit.equals(StatsRow.GLOBAL) && r.rankedPlayed > 0) {
                            sum += r.elo;
                            n++;
                        }
                    }
                    global.elo = n == 0 ? global.elo : Math.round((float) sum / n);
                }
                storage.saveStats(o.uuid(), List.of(kit, global));
            }
        });
    }

    private static void apply(StatsRow r, Outcome o) {
        r.kills += o.kills();
        r.deaths += o.deaths();
        if (o.won() == null) {
            return;
        }
        if (o.won()) {
            r.wins++;
            r.streak++;
            r.bestStreak = Math.max(r.bestStreak, r.streak);
        } else {
            r.losses++;
            r.streak = 0;
        }
    }
}
