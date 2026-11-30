package dev.pandascript.pandaduels.logic;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LogicTest {

    @Test
    void eloIsZeroSumForEqualPlayers() {
        Elo elo = new Elo(32, 64, 5, 0);
        int win = elo.change(1000, 1000, true, 10);
        int loss = elo.change(1000, 1000, false, 10);
        assertEquals(16, win);
        assertEquals(-16, loss);
        assertEquals(32, elo.change(1000, 1000, true, 0), "placement uses the higher K");
        assertTrue(elo.change(1400, 1000, true, 10) < 16, "beating a weaker player gives less");
        assertEquals(0, elo.apply(10, -50), "never below the floor");
        assertEquals(1050, Elo.soften(1100, 1000, 0.5));
    }

    @Test
    void unrankedPairsInOrderRankedSkipsSameAddress() {
        Matchmaker<String> u = new Matchmaker<>(false, 0, 0, 0, 0, true);
        u.add(new Matchmaker.Entry<>("a", 1000, 0, "1.1.1.1", 0));
        u.add(new Matchmaker.Entry<>("b", 1000, 0, "1.1.1.1", 1));
        assertEquals(1, u.poll(10).size(), "unranked ignores addresses");
        Matchmaker<String> m = new Matchmaker<>(true, 500, 0, 500, 0, true);
        m.add(new Matchmaker.Entry<>("a", 1000, 0, "1.1.1.1", 0));
        m.add(new Matchmaker.Entry<>("b", 1000, 0, "1.1.1.1", 1));
        m.add(new Matchmaker.Entry<>("c", 1000, 0, "2.2.2.2", 2));
        List<Matchmaker.Pair<String>> pairs = m.poll(10);
        assertEquals(1, pairs.size());
        assertEquals("a", pairs.get(0).a().key());
        assertEquals("c", pairs.get(0).b().key());
        assertTrue(m.contains("b"));
    }

    @Test
    void rankedRangeWidensWithTime() {
        Matchmaker<String> m = new Matchmaker<>(true, 50, 10, 300, 0, false);
        m.add(new Matchmaker.Entry<>("a", 1000, 0, null, 0));
        m.add(new Matchmaker.Entry<>("b", 1150, 0, null, 0));
        assertTrue(m.poll(1_000).isEmpty(), "gap 150 > range 60 after 1 s");
        assertEquals(1, m.poll(10_000).size(), "range 150 after 10 s");
    }

    @Test
    void rankedPicksClosestAndRespectsPing() {
        Matchmaker<String> m = new Matchmaker<>(true, 500, 0, 500, 50, false);
        m.add(new Matchmaker.Entry<>("a", 1000, 20, null, 0));
        m.add(new Matchmaker.Entry<>("far", 1300, 20, null, 0));
        m.add(new Matchmaker.Entry<>("laggy", 1001, 300, null, 0));
        m.add(new Matchmaker.Entry<>("close", 1010, 40, null, 0));
        List<Matchmaker.Pair<String>> pairs = m.poll(0);
        assertEquals("close", pairs.get(0).b().key());
    }

    @Test
    void bracketProducesOneChampionWithByes() {
        for (int n = 2; n <= 13; n++) {
            List<Integer> entries = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                entries.add(i);
            }
            Bracket<Integer> b = new Bracket<>(entries, new Random(n));
            Set<Integer> eliminated = new HashSet<>();
            int guard = 0;
            while (!b.finished()) {
                Bracket.Game<Integer> g = b.open().get(0);
                int winner = Math.min(g.a(), g.b());
                eliminated.add(Math.max(g.a(), g.b()));
                b.report(g, winner);
                assertTrue(++guard < 100);
            }
            assertEquals(0, b.champion(), "lowest number always wins in this test");
            assertEquals(n - 1, eliminated.size());
        }
    }

    @Test
    void divisionsPromote() {
        Divisions d = new Divisions(List.of(
                new Divisions.Division("silver", "Silver", 1100, List.of()),
                new Divisions.Division("bronze", "Bronze", 0, List.of()),
                new Divisions.Division("gold", "Gold", 1300, List.of())));
        assertEquals("bronze", d.of(1000).id());
        assertEquals("gold", d.promotion(1290, 1310).id());
        assertNull(d.promotion(1310, 1290));
        assertNull(d.promotion(1000, 1050));
    }
}
