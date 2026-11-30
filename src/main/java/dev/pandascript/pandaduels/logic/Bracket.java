package dev.pandascript.pandaduels.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Single elimination. Entries are shuffled once; odd counts get byes in the first round. */
public final class Bracket<T> {

    public record Game<T>(int round, int index, T a, T b) {
        /** A bye: {@code b} is null and {@code a} goes through. */
        public boolean bye() {
            return b == null;
        }
    }

    private List<T> alive;
    private int round;
    private final List<Game<T>> current = new ArrayList<>();
    private final List<T> winners = new ArrayList<>();

    public Bracket(List<T> entries, Random random) {
        if (entries.size() < 2) {
            throw new IllegalArgumentException("a bracket needs at least 2 entries");
        }
        this.alive = new ArrayList<>(entries);
        Collections.shuffle(alive, random);
        nextRound();
    }

    public int round() {
        return round;
    }

    public List<Game<T>> games() {
        return List.copyOf(current);
    }

    /** The games still to be played this round (byes are already decided). */
    public List<Game<T>> open() {
        List<Game<T>> out = new ArrayList<>();
        for (Game<T> g : current) {
            if (!g.bye()) {
                out.add(g);
            }
        }
        return out;
    }

    public boolean finished() {
        return alive.size() == 1 && current.isEmpty();
    }

    public T champion() {
        return finished() ? alive.get(0) : null;
    }

    /** Records a result. Returns true when this finished the round (and the next one has been drawn). */
    public boolean report(Game<T> game, T winner) {
        if (!current.remove(game)) {
            throw new IllegalArgumentException("not an open game: " + game);
        }
        if (!winner.equals(game.a()) && !winner.equals(game.b())) {
            throw new IllegalArgumentException("winner did not play this game");
        }
        winners.add(winner);
        if (open().isEmpty()) {
            for (Game<T> g : current) {
                winners.add(g.a());
            }
            current.clear();
            alive = new ArrayList<>(winners);
            winners.clear();
            if (alive.size() > 1) {
                nextRound();
            }
            return true;
        }
        return false;
    }

    /** An entry left: they lose their open game, or are dropped if they are waiting on a bye. */
    public Game<T> gameOf(T entry) {
        for (Game<T> g : current) {
            if (entry.equals(g.a()) || entry.equals(g.b())) {
                return g;
            }
        }
        return null;
    }

    private void nextRound() {
        round++;
        current.clear();
        int idx = 0;
        for (int i = 0; i < alive.size(); i += 2) {
            T a = alive.get(i);
            T b = i + 1 < alive.size() ? alive.get(i + 1) : null;
            current.add(new Game<>(round, idx++, a, b));
        }
    }
}
