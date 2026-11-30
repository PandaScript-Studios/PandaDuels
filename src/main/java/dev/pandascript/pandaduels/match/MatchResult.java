package dev.pandascript.pandaduels.match;

import java.util.List;
import java.util.UUID;

/** {@code winnerTeam} is -1 for a draw or a cancelled match. */
public record MatchResult(String matchId, MatchSpec spec, int winnerTeam, List<UUID> winners, List<UUID> losers,
                          boolean cancelled) {
}
