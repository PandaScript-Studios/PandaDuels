package dev.pandascript.pandaduels.kit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class KitManagerTest {

    private static final Logger LOG = Logger.getLogger("test");

    @TempDir
    File dir;

    private KitManager manager(String yaml) throws IOException {
        Files.writeString(new File(dir, "kits.yml").toPath(), yaml);
        KitManager kits = new KitManager(dir, LOG);
        kits.load();
        return kits;
    }

    @Test
    void oldKitsFileKeepsFriendlyFireAndBuildHeight() throws IOException {
        KitManager kits = manager("""
                kits:
                  duel:
                    rules: [no_hunger]
                  bridge:
                    rules: [build]
                """);
        assertTrue(kits.get("duel").has(Rule.NO_FRIENDLY_FIRE));
        assertFalse(kits.get("duel").has(Rule.BUILD_HEIGHT_LIMIT));
        assertTrue(kits.get("bridge").has(Rule.NO_FRIENDLY_FIRE));
        assertTrue(kits.get("bridge").has(Rule.BUILD_HEIGHT_LIMIT));
    }

    @Test
    void ownItemsKitHasNoFriendlyFire() throws IOException {
        assertTrue(manager("kits: {}\n").get(KitManager.OWN).has(Rule.NO_FRIENDLY_FIRE));
    }

    @Test
    void oldKitThatFailsToLoadIsMigratedForWhenItLoads() throws IOException {
        KitManager kits = manager("""
                kits:
                  bridge:
                    rules: [build]
                    contents: "!!not-base64!!"
                """);
        assertNull(kits.get("bridge"));
        kits.save();

        File file = new File(dir, "kits.yml");
        String saved = Files.readString(file.toPath());
        assertTrue(saved.contains("rules-version: 2"));
        kits = manager(saved.replace("!!not-base64!!", ""));
        assertTrue(kits.get("bridge").has(Rule.NO_FRIENDLY_FIRE));
        assertTrue(kits.get("bridge").has(Rule.BUILD_HEIGHT_LIMIT));
    }

    @Test
    void newKitsStartWithNoFriendlyFire() throws IOException {
        KitManager kits = manager("rules-version: 2\nkits: {}\n");
        assertTrue(kits.create("fresh").has(Rule.NO_FRIENDLY_FIRE));
    }

    @Test
    void currentFileIsNotMigratedAndUnreadableEntriesAreSkipped() throws IOException {
        KitManager kits = manager("""
                rules-version: 2
                kits:
                  good:
                    rules: [build]
                  broken: nonsense
                  newer:
                    contents: "!!not-base64!!"
                """);
        assertFalse(kits.get("good").has(Rule.NO_FRIENDLY_FIRE));
        assertFalse(kits.get("good").has(Rule.BUILD_HEIGHT_LIMIT));
        assertNull(kits.get("broken"));
        assertNull(kits.get("newer"));
    }
}
