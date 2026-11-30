package dev.pandascript.pandaduels.party;

import dev.pandascript.pandaduels.PandaDuelsPlugin;
import dev.pandascript.pandaduels.kit.Kit;
import dev.pandascript.pandaduels.match.MatchKind;
import dev.pandascript.pandaduels.match.MatchSpec;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PartyManager {

    private record DuelRequest(UUID fromLeader, String kit, long until) {
    }

    private final PandaDuelsPlugin pd;
    private final Map<UUID, Party> byMember = new ConcurrentHashMap<>();
    /** target leader → requests from other leaders. */
    private final Map<UUID, Map<UUID, DuelRequest>> duels = new ConcurrentHashMap<>();

    public PartyManager(PandaDuelsPlugin pd) {
        this.pd = pd;
    }

    public Party of(UUID u) {
        return byMember.get(u);
    }

    public synchronized void create(Player p) {
        if (byMember.containsKey(p.getUniqueId())) {
            pd.msg().send(p, "party-already");
            return;
        }
        byMember.put(p.getUniqueId(), new Party(p.getUniqueId()));
        pd.msg().send(p, "party-created");
    }

    public synchronized void invite(Player leader, Player target) {
        Party party = byMember.get(leader.getUniqueId());
        if (party == null) {
            create(leader);
            party = byMember.get(leader.getUniqueId());
        }
        if (!party.leader().equals(leader.getUniqueId())) {
            pd.msg().send(leader, "party-not-leader");
            return;
        }
        if (byMember.containsKey(target.getUniqueId())) {
            pd.msg().send(leader, "target-busy", "name", target.getName());
            return;
        }
        if (party.size() >= Party.MAX) {
            pd.msg().send(leader, "party-full");
            return;
        }
        party.invite(target.getUniqueId(), System.currentTimeMillis() + 60_000);
        pd.msg().send(leader, "party-invited", "name", target.getName());
        pd.msg().send(target, "party-invite", "leader", leader.getName());
    }

    public synchronized void accept(Player p, Player leader) {
        Party party = leader == null ? null : byMember.get(leader.getUniqueId());
        if (party == null || !party.invited(p.getUniqueId())) {
            pd.msg().send(p, "party-no-invite", "name", leader == null ? "?" : leader.getName());
            return;
        }
        if (byMember.containsKey(p.getUniqueId())) {
            pd.msg().send(p, "party-already");
            return;
        }
        if (party.size() >= Party.MAX) {
            pd.msg().send(p, "party-full");
            return;
        }
        pd.queues().leave(party.leader(), true);
        party.add(p.getUniqueId());
        byMember.put(p.getUniqueId(), party);
        tell(party, "party-joined", "name", p.getName());
    }

    public synchronized void leave(Player p) {
        Party party = byMember.get(p.getUniqueId());
        if (party == null) {
            pd.msg().send(p, "party-none");
            return;
        }
        removeMember(party, p.getUniqueId(), p.getName(), "party-left");
    }

    public synchronized void kick(Player leader, String name) {
        Party party = byMember.get(leader.getUniqueId());
        if (party == null || !party.leader().equals(leader.getUniqueId())) {
            pd.msg().send(leader, party == null ? "party-none" : "party-not-leader");
            return;
        }
        for (UUID u : party.members()) {
            Player m = Bukkit.getPlayer(u);
            if (m != null && m.getName().equalsIgnoreCase(name) && !u.equals(leader.getUniqueId())) {
                removeMember(party, u, m.getName(), "party-kicked");
                pd.msg().send(m, "party-kicked", "name", m.getName());
                return;
            }
        }
        pd.msg().send(leader, "unknown-player", "name", name);
    }

    public synchronized void promote(Player leader, Player target) {
        Party party = byMember.get(leader.getUniqueId());
        if (party == null || !party.leader().equals(leader.getUniqueId()) || !party.has(target.getUniqueId())) {
            pd.msg().send(leader, party == null ? "party-none" : "party-not-leader");
            return;
        }
        pd.queues().leave(leader.getUniqueId(), true);
        party.leader(target.getUniqueId());
        tell(party, "party-leader", "name", target.getName());
    }

    public synchronized void disband(Player leader) {
        Party party = byMember.get(leader.getUniqueId());
        if (party == null || !party.leader().equals(leader.getUniqueId())) {
            pd.msg().send(leader, party == null ? "party-none" : "party-not-leader");
            return;
        }
        disband(party);
    }

    private void disband(Party party) {
        pd.queues().leave(party.leader(), true);
        tell(party, "party-disbanded");
        for (UUID u : party.members()) {
            byMember.remove(u);
        }
        duels.remove(party.leader());
    }

    public synchronized void quit(Player p) {
        Party party = byMember.get(p.getUniqueId());
        if (party != null) {
            removeMember(party, p.getUniqueId(), p.getName(), "party-left");
        }
    }

    private void removeMember(Party party, UUID u, String name, String key) {
        pd.queues().leave(party.leader(), true);
        if (party.leader().equals(u)) {
            List<UUID> rest = party.members();
            rest.remove(u);
            if (rest.isEmpty()) {
                byMember.remove(u);
                duels.remove(u);
                return;
            }
            party.remove(u);
            byMember.remove(u);
            party.leader(rest.get(0));
            tell(party, key, "name", name);
            Player nl = Bukkit.getPlayer(rest.get(0));
            tell(party, "party-leader", "name", nl == null ? "?" : nl.getName());
            return;
        }
        party.remove(u);
        byMember.remove(u);
        tell(party, key, "name", name);
    }

    public void info(Player p) {
        Party party = byMember.get(p.getUniqueId());
        if (party == null) {
            pd.msg().send(p, "party-none");
            return;
        }
        List<String> names = new ArrayList<>();
        for (UUID u : party.members()) {
            Player m = Bukkit.getPlayer(u);
            names.add(m == null ? "?" : m.getName());
        }
        Player l = Bukkit.getPlayer(party.leader());
        pd.msg().send(p, "party-info", "leader", l == null ? "?" : l.getName(), "members", String.join(", ", names));
    }

    public void chat(Player p, String message) {
        Party party = byMember.get(p.getUniqueId());
        if (party == null) {
            pd.msg().send(p, "party-none");
            return;
        }
        tell(party, "party-chat", "name", p.getName(), "message", message);
    }

    // ---- party matches ----

    public synchronized void requestDuel(Player leader, Player otherLeader, Kit kit) {
        Party mine = byMember.get(leader.getUniqueId());
        Party theirs = byMember.get(otherLeader.getUniqueId());
        if (mine == null || !mine.leader().equals(leader.getUniqueId())) {
            pd.msg().send(leader, mine == null ? "party-none" : "party-not-leader");
            return;
        }
        if (theirs == null || !theirs.leader().equals(otherLeader.getUniqueId()) || theirs == mine) {
            pd.msg().send(leader, "party-none");
            return;
        }
        duels.computeIfAbsent(otherLeader.getUniqueId(), k -> new ConcurrentHashMap<>())
                .put(leader.getUniqueId(), new DuelRequest(leader.getUniqueId(), kit.id(),
                        System.currentTimeMillis() + pd.settings().requestExpireSeconds * 1000L));
        pd.msg().send(leader, "party-duel-sent", "name", otherLeader.getName(), "kit", kit.displayName());
        pd.msg().send(otherLeader, "party-duel-received", "name", leader.getName(), "kit", kit.displayName());
    }

    public synchronized void acceptDuel(Player leader, Player fromLeader) {
        Map<UUID, DuelRequest> mine = duels.get(leader.getUniqueId());
        DuelRequest r = mine == null || fromLeader == null ? null : mine.remove(fromLeader.getUniqueId());
        if (r == null || r.until() < System.currentTimeMillis()) {
            pd.msg().send(leader, "request-none", "name", fromLeader == null ? "?" : fromLeader.getName());
            return;
        }
        Party a = byMember.get(fromLeader.getUniqueId());
        Party b = byMember.get(leader.getUniqueId());
        Kit kit = pd.kits().get(r.kit());
        if (a == null || b == null || kit == null || !idle(leader, a) || !idle(leader, b)) {
            return;
        }
        pd.matches().request(new MatchSpec(kit, MatchKind.PARTY_DUEL, false, List.of(a.members(), b.members()), 0, false,
                0, null));
    }

    /** Everyone against everyone, or two random teams. */
    public synchronized void internal(Player leader, Kit kit, boolean split) {
        Party party = byMember.get(leader.getUniqueId());
        if (party == null || !party.leader().equals(leader.getUniqueId())) {
            pd.msg().send(leader, party == null ? "party-none" : "party-not-leader");
            return;
        }
        if (party.size() < 2) {
            pd.msg().send(leader, "party-too-small");
            return;
        }
        if (!idle(leader, party)) {
            return;
        }
        List<UUID> members = party.members();
        List<List<UUID>> teams = new ArrayList<>();
        if (split) {
            Collections.shuffle(members);
            int half = (members.size() + 1) / 2;
            teams.add(new ArrayList<>(members.subList(0, half)));
            teams.add(new ArrayList<>(members.subList(half, members.size())));
        } else {
            for (UUID u : members) {
                teams.add(List.of(u));
            }
        }
        pd.matches().request(new MatchSpec(kit, split ? MatchKind.PARTY_SPLIT : MatchKind.PARTY_FFA, false, teams, 0,
                false, 0, null));
    }

    private boolean idle(Player askedBy, Party party) {
        for (UUID u : party.members()) {
            if (pd.isBusy(u)) {
                Player m = Bukkit.getPlayer(u);
                pd.msg().send(askedBy, "target-busy", "name", m == null ? "?" : m.getName());
                return false;
            }
        }
        return true;
    }

    private void tell(Party party, String key, Object... pairs) {
        for (UUID u : party.members()) {
            Player m = Bukkit.getPlayer(u);
            if (m != null) {
                pd.msg().send(m, key, pairs);
            }
        }
    }
}
