package dev.pandascript.pandaduels.arena;

public record BlockPos(int x, int y, int z) {

    public int chunkX() {
        return x >> 4;
    }

    public int chunkZ() {
        return z >> 4;
    }

    public long chunkKey() {
        return ((long) chunkX() << 32) ^ (chunkZ() & 0xffffffffL);
    }

    public String encode() {
        return x + "," + y + "," + z;
    }

    public static BlockPos decode(String text) {
        String[] p = text.split(",");
        return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
    }
}
