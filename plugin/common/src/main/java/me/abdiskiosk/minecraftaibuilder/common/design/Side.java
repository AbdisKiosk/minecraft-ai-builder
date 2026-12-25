package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;

/** The four ways a wall can face, and the wall coordinates that go with it: along the wall, up, and outwards. */
enum Side {
    NORTH(0, -1), EAST(1, 0), SOUTH(0, 1), WEST(-1, 0);

    final int dx, dz;

    Side(int dx, int dz) {
        this.dx = dx;
        this.dz = dz;
    }

    static Side of(String name) {
        for (Side s : values()) if (s.key().equals(name)) return s;
        throw new EditException("facing must be north, east, south or west, got " + name);
    }

    String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    Side opposite() {
        return values()[(ordinal() + 2) % 4];
    }

    /** Clockwise seen from above. */
    Side right() {
        return values()[(ordinal() + 1) % 4];
    }

    /** The wall runs along x; along z otherwise. */
    boolean alongX() {
        return dz != 0;
    }

    /**
     * @param plane the wall's own x or z
     * @param u     x or z along the wall
     * @param w     blocks out from the wall: 1 is in front of it, -1 inside
     */
    Vec3 at(int plane, int u, int y, int w) {
        return alongX() ? new Vec3(u, y, plane + dz * w) : new Vec3(plane + dx * w, y, u);
    }
}
