package dev.pandascript.pandaduels.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One queue (kit + ranked + team size). Plain Java so it can be tested; the caller holds the lock.
 * Unranked pairs in order. Ranked pairs need Elo within a window that widens the longer both have waited,
 * an optional ping range, and never two entries that share an address.
 */
public final class Matchmaker<T> {

    public record Entry<T>(T key, int elo, int ping, String address, long joinedAt) {
    }

    public record Pair<T>(Entry<T> a, Entry<T> b) {
    }

    private final boolean ranked;
    private final int baseRange;
    private final int rangePerSecond;
    private final int maxRange;
    private final int maxPingDifference;
    private final boolean blockSameAddress;
    private final List<Entry<T>> waiting = new ArrayList<>();

    public Matchmaker(boolean ranked, int baseRange, int rangePerSecond, int maxRange, int maxPingDifference,
                      boolean blockSameAddress) {
        this.ranked = ranked;
        this.baseRange = baseRange;
        this.rangePerSecond = rangePerSecond;
        this.maxRange = maxRange;
        this.maxPingDifference = maxPingDifference;
        this.blockSameAddress = blockSameAddress;
    }

    public void add(Entry<T> e) {
        remove(e.key());
        waiting.add(e);
    }

    public boolean remove(T key) {
        return waiting.removeIf(e -> e.key().equals(key));
    }

    public boolean contains(T key) {
        for (Entry<T> e : waiting) {
            if (e.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    public int size() {
        return waiting.size();
    }

    public List<Entry<T>> entries() {
        return List.copyOf(waiting);
    }

    public int range(long waitedMillis) {
        long seconds = Math.max(0, waitedMillis / 1000);
        return (int) Math.min(maxRange, baseRange + seconds * rangePerSecond);
    }

    /** Removes and returns every pair that can play now. Oldest entries get matched first. */
    public List<Pair<T>> poll(long now) {
        List<Pair<T>> out = new ArrayList<>();
        List<Entry<T>> left = new ArrayList<>(waiting);
        waiting.clear();
        while (!left.isEmpty()) {
            Entry<T> a = left.remove(0);
            Entry<T> best = null;
            int bestGap = Integer.MAX_VALUE;
            for (Entry<T> b : left) {
                if (!compatible(a, b, now)) {
                    continue;
                }
                int gap = Math.abs(a.elo() - b.elo());
                if (!ranked) {
                    best = b;
                    break;
                }
                if (gap < bestGap) {
                    best = b;
                    bestGap = gap;
                }
            }
            if (best == null) {
                waiting.add(a);
            } else {
                left.remove(best);
                out.add(new Pair<>(a, best));
            }
        }
        return out;
    }

    boolean compatible(Entry<T> a, Entry<T> b, long now) {
        if (!ranked) {
            return true;
        }
        if (blockSameAddress && a.address() != null && Objects.equals(a.address(), b.address())) {
            return false;
        }
        if (maxPingDifference > 0 && Math.abs(a.ping() - b.ping()) > maxPingDifference) {
            return false;
        }
        int gap = Math.abs(a.elo() - b.elo());
        return gap <= range(now - a.joinedAt()) && gap <= range(now - b.joinedAt());
    }
}
