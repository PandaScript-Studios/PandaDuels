package dev.pandascript.pandaduels.match;

import dev.pandascript.pandaduels.kit.Kit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * What to play: kit, kind, the teams (player ids per team) and extras.
 * {@code rounds} 0 = the kit's own setting. {@code stake} = own-inventory duel where the loser's items go to the winner.
 */
public record MatchSpec(Kit kit, MatchKind kind, boolean ranked, List<List<UUID>> teams, double bet, boolean stake,
                        int rounds, Consumer<MatchResult> onEnd) {

    public List<UUID> everyone() {
        List<UUID> out = new ArrayList<>();
        for (List<UUID> t : teams) {
            out.addAll(t);
        }
        return out;
    }
}
