package dev.pandascript.pandaduels.economy;

import dev.pandascript.pandaduels.storage.Storage;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

/**
 * Money bets. Every step is written down before and after it happens:
 * TAKING (about to withdraw) → HELD (withdrawn) → PAYING (about to deposit) → PAID or REFUNDED.
 * At start, HELD rows are refunded. TAKING and PAYING rows mean the server stopped in the middle of a single
 * Vault call; nobody can tell from here whether it went through, so they are listed for staff (/pd escrow)
 * and never paid out automatically.
 */
public final class Escrow {

    private final Storage storage;
    private final Economy economy;
    private final Logger log;
    private final double tax;
    /** matchId → the rows held for it. */
    private final Map<String, List<Storage.Escrow>> held = new ConcurrentHashMap<>();
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PandaDuels-Escrow");
        t.setDaemon(true);
        return t;
    });

    public Escrow(Storage storage, Economy economy, Logger log, double tax) {
        this.storage = storage;
        this.economy = economy;
        this.log = log;
        this.tax = tax;
    }

    public boolean available() {
        return economy != null;
    }

    public boolean has(UUID uuid, double amount) {
        return economy != null && economy.has(Bukkit.getOfflinePlayer(uuid), amount);
    }

    /** Takes {@code amount} from every player, or from nobody. Completes with false if anyone couldn't pay. */
    public CompletableFuture<Boolean> hold(String matchId, List<UUID> players, double amount) {
        return CompletableFuture.supplyAsync(() -> {
            List<Storage.Escrow> taken = new ArrayList<>();
            for (UUID u : players) {
                Storage.Escrow row = new Storage.Escrow(UUID.randomUUID().toString(), matchId, u, amount, "TAKING", null);
                storage.escrow(row).join();
                EconomyResponse r = economy.withdrawPlayer(player(u), amount);
                if (!r.transactionSuccess()) {
                    storage.escrow(withState(row, "FAILED", r.errorMessage)).join();
                    for (Storage.Escrow t : taken) {
                        refundOne(t, "a player couldn't pay");
                    }
                    return false;
                }
                Storage.Escrow h = withState(row, "HELD", null);
                storage.escrow(h).join();
                taken.add(h);
            }
            held.put(matchId, taken);
            return true;
        }, exec);
    }

    /** Splits the pot (minus tax) between the winners. Draws and cancelled matches use {@link #refund}. */
    public CompletableFuture<Double> payout(String matchId, List<UUID> winners) {
        return CompletableFuture.supplyAsync(() -> {
            List<Storage.Escrow> rows = held.remove(matchId);
            if (rows == null || rows.isEmpty()) {
                return 0.0;
            }
            if (winners.isEmpty()) {
                for (Storage.Escrow r : rows) {
                    refundOne(r, "no winner");
                }
                return 0.0;
            }
            double pot = 0;
            for (Storage.Escrow r : rows) {
                pot += r.amount();
            }
            double share = Math.floor(pot * (1 - tax) / winners.size() * 100) / 100;
            for (Storage.Escrow r : rows) {
                storage.escrow(withState(r, "PAYING", "pot to " + winners)).join();
            }
            for (UUID w : winners) {
                EconomyResponse resp = economy.depositPlayer(player(w), share);
                if (!resp.transactionSuccess()) {
                    log.severe("Bet " + matchId + ": could not pay " + share + " to " + w + ": " + resp.errorMessage
                            + ". Pay it by hand; the rows stay PAYING for /pd escrow.");
                    return share;
                }
            }
            for (Storage.Escrow r : rows) {
                storage.escrow(withState(r, "PAID", "pot to " + winners)).join();
            }
            return share;
        }, exec);
    }

    public CompletableFuture<Void> refund(String matchId, String why) {
        return CompletableFuture.runAsync(() -> {
            List<Storage.Escrow> rows = held.remove(matchId);
            if (rows != null) {
                for (Storage.Escrow r : rows) {
                    refundOne(r, why);
                }
            }
        }, exec);
    }

    /** At start: give back everything that was still held when the server stopped. */
    public CompletableFuture<Integer> recover() {
        return storage.escrowsIn(List.of("HELD")).thenApplyAsync(rows -> {
            for (Storage.Escrow r : rows) {
                refundOne(r, "server restarted during the match");
            }
            return rows.size();
        }, exec);
    }

    public CompletableFuture<List<Storage.Escrow>> unclear() {
        return storage.escrowsIn(List.of("TAKING", "PAYING"));
    }

    /** Staff decided what happened to an unclear row. */
    public CompletableFuture<Void> resolve(Storage.Escrow row, String note) {
        return storage.escrow(withState(row, "RESOLVED", note));
    }

    private void refundOne(Storage.Escrow r, String why) {
        storage.escrow(withState(r, "PAYING", "refund: " + why)).join();
        EconomyResponse resp = economy.depositPlayer(player(r.uuid()), r.amount());
        if (!resp.transactionSuccess()) {
            log.severe("Bet " + r.matchId() + ": refund of " + r.amount() + " to " + r.uuid() + " failed: "
                    + resp.errorMessage + ". It stays PAYING for /pd escrow.");
            return;
        }
        storage.escrow(withState(r, "REFUNDED", why)).join();
    }

    private static Storage.Escrow withState(Storage.Escrow r, String state, String note) {
        return new Storage.Escrow(r.id(), r.matchId(), r.uuid(), r.amount(), state, note);
    }

    private static OfflinePlayer player(UUID u) {
        return Bukkit.getOfflinePlayer(u);
    }

    public void shutdown() {
        exec.shutdown();
    }
}
