package dev.pandascript.pandaduels.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/** "world;x;y;z;yaw;pitch". The world is looked up when the location is needed, so unloaded worlds don't break loading. */
public final class LocCodec {

    private LocCodec() {
    }

    public static String encode(Location loc) {
        return loc.getWorld().getName() + ';' + loc.getX() + ';' + loc.getY() + ';' + loc.getZ() + ';'
                + loc.getYaw() + ';' + loc.getPitch();
    }

    /** Null when the text is empty or the world isn't loaded. */
    public static Location decode(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String[] p = text.split(";");
        World world = Bukkit.getWorld(p[0]);
        if (world == null) {
            return null;
        }
        return new Location(world, Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                Float.parseFloat(p[4]), Float.parseFloat(p[5]));
    }

    public static String worldOf(String text) {
        return text == null || text.isBlank() ? null : text.split(";")[0];
    }
}
