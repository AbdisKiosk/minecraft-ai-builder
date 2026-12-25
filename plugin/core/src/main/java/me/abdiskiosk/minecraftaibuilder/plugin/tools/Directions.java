package me.abdiskiosk.minecraftaibuilder.plugin.tools;

import me.abdiskiosk.minecraftaibuilder.common.EditException;

import java.util.List;
import java.util.Locale;

/** The sixteen directions a standing sign can face, and up and down. */
final class Directions {

    /** From south clockwise, as Minecraft counts a sign's rotation. */
    private static final List<String> NAMES = List.of("south", "south-southwest", "southwest", "west-southwest", "west", "west-northwest",
            "northwest", "north-northwest", "north", "north-northeast", "northeast", "east-northeast", "east", "east-southeast",
            "southeast", "south-southeast");

    private Directions() {
    }

    /** @param rotation 0..15, as in a sign's block state */
    static String name(int rotation) {
        return NAMES.get(Math.floorMod(rotation, 16));
    }

    /** A direction by name, as a vector of length 1. */
    static double[] vector(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals("up") || n.equals("down")) return new double[]{0, n.equals("up") ? 1 : -1, 0};
        int rotation = NAMES.indexOf(n);
        if (rotation < 0) throw new EditException("unknown direction '" + name + "'; use up, down, north, northeast, north-northeast, ...");
        double angle = rotation * Math.PI / 8;
        return new double[]{round(-Math.sin(angle)), 0, round(Math.cos(angle))};
    }

    /** Without the 1e-16 that sin and cos leave where 0 is meant. */
    private static double round(double v) {
        return Math.round(v * 1e9) / 1e9;
    }
}
