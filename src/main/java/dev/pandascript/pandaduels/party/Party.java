package dev.pandascript.pandaduels.party;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class Party {

    public static final int MAX = 16;

    private volatile UUID leader;
    private final Set<UUID> members = Collections.synchronizedSet(new LinkedHashSet<>());
    /** invited player → when the invite expires. */
    private final Map<UUID, Long> invites = new ConcurrentHashMap<>();

    Party(UUID leader) {
        this.leader = leader;
        members.add(leader);
    }

    public UUID leader() {
        return leader;
    }

    void leader(UUID u) {
        this.leader = u;
    }

    public List<UUID> members() {
        synchronized (members) {
            return new ArrayList<>(members);
        }
    }

    public int size() {
        return members.size();
    }

    public boolean has(UUID u) {
        return members.contains(u);
    }

    void add(UUID u) {
        members.add(u);
        invites.remove(u);
    }

    void remove(UUID u) {
        members.remove(u);
    }

    void invite(UUID u, long until) {
        invites.put(u, until);
    }

    boolean invited(UUID u) {
        Long until = invites.get(u);
        return until != null && until > System.currentTimeMillis();
    }
}
