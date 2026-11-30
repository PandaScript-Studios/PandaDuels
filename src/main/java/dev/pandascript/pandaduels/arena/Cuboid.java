package dev.pandascript.pandaduels.arena;

/** An inclusive block box in one world. */
public record Cuboid(String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    public static Cuboid of(String world, int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Cuboid(world, Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
    }

    public boolean contains(String world, int x, int y, int z) {
        return this.world.equals(world) && x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public boolean contains(String world, double x, double y, double z) {
        return contains(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    public Cuboid grow(int by) {
        return new Cuboid(world, minX - by, minY - by, minZ - by, maxX + by, maxY + by, maxZ + by);
    }

    public boolean overlaps(Cuboid o) {
        return world.equals(o.world) && minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY
                && minZ <= o.maxZ && maxZ >= o.minZ;
    }

    public long volume() {
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }

    public double centerX() {
        return (minX + maxX + 1) / 2.0;
    }

    public double centerZ() {
        return (minZ + maxZ + 1) / 2.0;
    }

    public String encode() {
        return world + ';' + minX + ';' + minY + ';' + minZ + ';' + maxX + ';' + maxY + ';' + maxZ;
    }

    public static Cuboid decode(String text) {
        String[] p = text.split(";");
        return new Cuboid(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]),
                Integer.parseInt(p[4]), Integer.parseInt(p[5]), Integer.parseInt(p[6]));
    }
}
