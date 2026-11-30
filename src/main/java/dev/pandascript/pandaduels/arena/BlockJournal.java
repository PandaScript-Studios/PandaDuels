package dev.pandascript.pandaduels.arena;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The first state of every block that changed in an arena during a match, so the arena can be put back exactly.
 * Only the FIRST change of a position is kept: that is the state from before the match.
 * Each new position is also appended to a file, so a crash mid-match is repaired at the next start.
 * Block data is kept as Bukkit block-data strings ("minecraft:stone"), which survive restarts and versions.
 */
public final class BlockJournal {

    private final Map<BlockPos, String> original = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Set<BlockPos> placedByPlayers = ConcurrentHashMap.newKeySet();
    private final Path file;
    private BufferedWriter writer;

    /** @param file where to append, or null for a memory-only journal (tests). */
    public BlockJournal(Path file) {
        this.file = file;
    }

    /** Records the state from before a change. Returns true when this is the first change at that position. */
    public boolean record(BlockPos pos, String blockData) {
        boolean first;
        synchronized (original) {
            first = original.putIfAbsent(pos, blockData) == null;
        }
        if (first && file != null) {
            append(pos, blockData);
        }
        return first;
    }

    public void markPlaced(BlockPos pos) {
        placedByPlayers.add(pos);
    }

    public void unmarkPlaced(BlockPos pos) {
        placedByPlayers.remove(pos);
    }

    public boolean wasPlaced(BlockPos pos) {
        return placedByPlayers.contains(pos);
    }

    public int size() {
        return original.size();
    }

    /** The recorded positions and their original state, grouped by chunk so each chunk can be restored on its own region. */
    public Map<Long, List<Map.Entry<BlockPos, String>>> byChunk() {
        Map<Long, List<Map.Entry<BlockPos, String>>> out = new LinkedHashMap<>();
        synchronized (original) {
            for (Map.Entry<BlockPos, String> e : original.entrySet()) {
                out.computeIfAbsent(e.getKey().chunkKey(), k -> new ArrayList<>()).add(Map.entry(e.getKey(), e.getValue()));
            }
        }
        return out;
    }

    /**
     * Forget the recorded positions after a round's restore but keep the file: after a crash the file still holds
     * the true originals, and later appends for the same position carry the same restored state.
     */
    public void clearRecorded() {
        original.clear();
        placedByPlayers.clear();
    }

    /** Forget everything (after the arena is restored) and delete the file. */
    public synchronized void clear() throws IOException {
        original.clear();
        placedByPlayers.clear();
        closeWriter();
        if (file != null) {
            Files.deleteIfExists(file);
        }
    }

    public synchronized void close() throws IOException {
        closeWriter();
    }

    private synchronized void append(BlockPos pos, String blockData) {
        try {
            if (writer == null) {
                Files.createDirectories(file.getParent());
                writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            writer.write(pos.encode());
            writer.write('|');
            writer.write(blockData);
            writer.write('\n');
            writer.flush();
        } catch (IOException e) {
            throw new IllegalStateException("could not write arena journal " + file, e);
        }
    }

    private void closeWriter() throws IOException {
        if (writer != null) {
            writer.close();
            writer = null;
        }
    }

    /** Reads a journal left behind by a crash. The first line per position wins, like {@link #record}. */
    public static Map<BlockPos, String> readLeftover(Path file) throws IOException {
        Map<BlockPos, String> out = new LinkedHashMap<>();
        if (!Files.exists(file)) {
            return out;
        }
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            int bar = line.indexOf('|');
            if (bar <= 0) {
                continue; // a line cut short by the crash
            }
            out.putIfAbsent(BlockPos.decode(line.substring(0, bar)), line.substring(bar + 1));
        }
        return out;
    }
}
