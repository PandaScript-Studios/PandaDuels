package dev.pandascript.pandaduels.player;

import dev.pandascript.pandaduels.logic.Elo;
import dev.pandascript.pandaduels.storage.Database;
import dev.pandascript.pandaduels.storage.StatsRow;
import dev.pandascript.pandaduels.storage.Storage;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** Resets against results and loads, in the orders the database thread can see them. */
class StatsOrderTest {

    private static final int START = 1000;
    private static final String KIT = "duel";

    @TempDir
    File dir;

    private Storage storage;
    private ProfileManager profiles;
    private StatsService stats;
    private final UUID uuid = UUID.randomUUID();

    @BeforeEach
    void open() throws SQLException {
        Database db = Database.sqlite(new File(dir, "data.db"));
        db.migrate();
        storage = new Storage(db, Logger.getLogger("test"), START);
        profiles = new ProfileManager(storage, START);
        stats = new StatsService(profiles, storage, new Elo(32, 64, 0, 0));
    }

    @AfterEach
    void close() {
        storage.shutdown();
    }

    /** Holds the database thread, so everything asked for until release is queued behind it in that order. */
    private CountDownLatch hold() {
        return hold(new CountDownLatch(0));
    }

    private CountDownLatch hold(CountDownLatch running) {
        CountDownLatch release = new CountDownLatch(1);
        storage.changeStats(UUID.randomUUID(), rows -> {
            running.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return List.of();
        }, rows -> {
        });
        return release;
    }

    private void win(Integer eloChange) {
        stats.record(new StatsService.Outcome(uuid, "Kilo", KIT, true, 1, 0, eloChange));
    }

    /** What the database holds once everything queued so far has run. */
    private Map<String, StatsRow> stored() {
        Map<String, StatsRow> rows = new HashMap<>();
        storage.loadStats(uuid, rows::putAll).join();
        return rows;
    }

    private Player player() {
        return (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> uuid;
                    case "getName" -> "Kilo";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    void offlineResultQueuedBeforeAResetIsDeletedWithTheRest() {
        win(null);
        CountDownLatch release = hold();
        win(null);
        profiles.resetStats(uuid);
        release.countDown();
        assertTrue(stored().isEmpty());
    }

    @Test
    void offlineResultQueuedAfterAResetStartsFromNothing() {
        win(null);
        CountDownLatch release = hold();
        profiles.resetStats(uuid);
        win(null);
        release.countDown();
        assertEquals(1, stored().get(KIT).wins);
        assertEquals(1, stored().get(StatsRow.GLOBAL).wins);
    }

    @Test
    void offlineResultQueuedBeforeASeasonResetIsSoftenedWithTheRest() {
        win(200);
        CountDownLatch release = hold();
        win(200);
        profiles.softenStats(START, 0.5);
        release.countDown();
        assertEquals(1200, stored().get(KIT).elo);
        assertEquals(0, stored().get(KIT).streak);
    }

    @Test
    void offlineResultQueuedAfterASeasonResetAddsToTheSoftenedElo() {
        win(200);
        CountDownLatch release = hold();
        profiles.softenStats(START, 0.5);
        win(200);
        release.countDown();
        assertEquals(1300, stored().get(KIT).elo);
        assertEquals(1, stored().get(KIT).streak);
    }

    @Test
    void onlineProfileFollowsResultsResetsAndSeasons() {
        win(200);
        Profile profile = profiles.load(player()).join();
        assertEquals(1200, profile.elo(KIT));

        CountDownLatch release = hold();
        win(200);
        profiles.softenStats(START, 0.5);
        win(200);
        release.countDown();
        assertEquals(1400, stored().get(KIT).elo);
        assertEquals(1400, profile.elo(KIT));
        assertEquals(3, profile.statsOrNull(StatsRow.GLOBAL).wins);

        release = hold();
        win(200);
        profiles.resetStats(uuid);
        release.countDown();
        assertTrue(stored().isEmpty());
        assertTrue(profile.allStats().isEmpty());

        win(200);
        assertEquals(1, stored().get(KIT).wins);
        assertEquals(1200, profile.elo(KIT));
    }

    @Test
    void resetQueuedBehindTheJoinLoadLeavesTheProfileEmpty() throws InterruptedException {
        win(null);
        CountDownLatch first = hold();
        CompletableFuture<Profile> joining = profiles.load(player());
        CountDownLatch playerLoaded = new CountDownLatch(1);
        CountDownLatch second = hold(playerLoaded);
        first.countDown();
        // The stats load is queued once the player row is loaded, so from here the reset is queued behind it.
        playerLoaded.await();
        profiles.resetStats(uuid);
        second.countDown();

        assertTrue(joining.join().allStats().isEmpty());
        assertTrue(stored().isEmpty());
        assertTrue(profiles.get(uuid).allStats().isEmpty());
    }

    @Test
    void resultForAPlayerWhoseStatsAreStillLoadingKeepsTheirOldStats() {
        win(null);
        CountDownLatch release = hold();
        CompletableFuture<Profile> joining = profiles.load(player());
        win(null);
        release.countDown();

        assertEquals(2, joining.join().statsOrNull(KIT).wins);
        assertEquals(2, stored().get(KIT).wins);
    }
}
