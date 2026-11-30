package dev.pandascript.pandaduels.match;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchCommandsTest {

    @Test
    void playerIsTheLoserInLoseCommandsAndTheWinnerInWinCommands() {
        String cmd = "give {player} diamond # {winner} beat {loser} in {kit}";
        assertEquals("give Loser diamond # Winner beat Loser in nodebuff",
                Match.fill(cmd, "Winner", "Loser", "Loser", "nodebuff"));
        assertEquals("give Winner diamond # Winner beat Loser in nodebuff",
                Match.fill(cmd, "Winner", "Loser", "Winner", "nodebuff"));
    }
}
