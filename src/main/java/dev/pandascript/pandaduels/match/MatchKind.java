package dev.pandascript.pandaduels.match;

public enum MatchKind {
    DUEL, QUEUE, PARTY_DUEL, PARTY_FFA, PARTY_SPLIT, TOURNAMENT;

    public boolean freeForAll() {
        return this == PARTY_FFA;
    }
}
