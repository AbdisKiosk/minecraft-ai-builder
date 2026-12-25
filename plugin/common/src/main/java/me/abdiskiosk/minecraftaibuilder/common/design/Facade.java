package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.BlockState;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Op;

import java.util.ArrayList;
import java.util.List;

/**
 * A wall with depth: pillars that stand out one block, windows centred between them with sills and shutters, a beam at
 * every floor and a cornice under the roof. A flat wall with holes in it is what makes a build look generated.
 */
public final class Facade {

    /** Blocks from one floor to the next: four of air and the floor itself. */
    static final int STOREY = 5;

    private Facade() {
    }

    /**
     * @param wall   the wall itself: one block thick, from its lowest course to its highest
     * @param facing the side it is seen from
     * @param bay    blocks from pillar to pillar, 0 for the style's own
     * @param door   a door in the middle bay
     */
    public static List<Op> of(Box wall, String facing, Styles.Style style, int bay, boolean door) {
        Side side = Side.of(facing);
        if ((side.alongX() ? wall.sizeZ() : wall.sizeX()) != 1) {
            throw new EditException("a facade region is one wall, 1 block thick " + (side.alongX() ? "in z" : "in x") + " when it faces " + facing);
        }
        int u0 = side.alongX() ? wall.min().x() : wall.min().z(), u1 = side.alongX() ? wall.max().x() : wall.max().z();
        if (u1 - u0 < 2 || wall.sizeY() < 3) throw new EditException("a facade needs at least 3 blocks across and up");
        Canvas c = new Canvas();
        // The floors under and between its courses are the building's; a facade starts on the course above one.
        wall(c, style, side, side.alongX() ? wall.min().z() : wall.min().x(), u0, u1, wall.min().y() - 1, wall.max().y(), STOREY,
                bay, door, true, true);
        return c.ops();
    }

    /**
     * @param floor    y of the ground floor's blocks; the wall starts above it
     * @param top      y of the wall's highest course
     * @param storey   blocks from floor to floor
     * @param openLow  nothing stands in front of the wall's low end (it is not an inner corner)
     */
    static void wall(Canvas c, Styles.Style s, Side side, int plane, int u0, int u1, int floor, int top, int storey, int bay,
                     boolean door, boolean openLow, boolean openHigh) {
        String in = side.opposite().key(), out = side.key();
        String upright = axis(s.block("frame"), "y"), beam = axis(s.block("frame"), side.alongX() ? "x" : "z");
        for (int u = u0; u <= u1; u++) for (int y = floor + 1; y <= top; y++) c.set(side.at(plane, u, y, 0), s.role("wall"));

        int[] posts = posts(u0, u1, bay > 0 ? bay : s.bay());
        for (int y = floor + storey; y <= top; y += storey) {
            for (int u = u0; u <= u1; u++) {
                c.set(side.at(plane, u, y, 0), s.pillars() ? beam : s.role("frame"));
                if (!s.pillars()) c.set(side.at(plane, u, y, 1), s.role("trim_slab") + "[type=top]");
            }
        }
        // The cornice first, so pillars and windows cut into it.
        for (int u = u0; u <= u1; u++) {
            if (s.pillars() || !s.roofKind().equals("flat")) c.set(side.at(plane, u, top, 1), s.block("trim_stairs") + "[facing=" + in + ",half=top]");
        }
        for (int i = 0; i < posts.length; i++) {
            boolean corner = i == 0 || i == posts.length - 1;
            boolean free = i == 0 ? openLow : i != posts.length - 1 || openHigh;
            for (int y = floor + 1; y <= top; y++) {
                if (corner || !s.big()) c.set(side.at(plane, posts[i], y, 0), upright);
                if (s.pillars() && free) c.set(side.at(plane, posts[i], y, 1), upright);
            }
        }
        int doorBay = door ? (posts.length - 1) / 2 : -1;
        for (int i = 0; i + 1 < posts.length; i++) {
            int a = posts[i] + 1, b = posts[i + 1] - 1, gap = b - a + 1;
            for (int f = floor; f + 3 <= top; f += storey) {
                int ceiling = Math.min(top, f + storey - 1);
                if (i == doorBay && f == floor && gap >= 1) {
                    door(c, s, side, plane, a, b, f, in, out);
                } else if (s.big() && gap >= 2) {
                    for (int u = a; u <= b; u++) for (int y = f + 1; y < ceiling; y++) c.set(side.at(plane, u, y, 0), s.role("window"));
                    for (int u = a; u <= b; u++) c.set(side.at(plane, u, ceiling, 0), s.role("accent"));
                } else if (gap >= 1) {
                    window(c, s, side, plane, a, b, f, ceiling, in, out);
                }
            }
        }
    }

    private static void window(Canvas c, Styles.Style s, Side side, int plane, int a, int b, int f, int ceiling, String in, String out) {
        int gap = b - a + 1;
        int width = gap <= 3 ? (gap == 2 ? 2 : 1) : gap % 2 == 0 ? 2 : 3;
        int u0 = a + (gap - width) / 2, u1 = u0 + width - 1, y0 = f + 2, y1 = Math.max(y0, Math.min(ceiling - 1, f + 3));
        for (int u = u0; u <= u1; u++) {
            for (int y = y0; y <= y1; y++) c.set(side.at(plane, u, y, 0), s.role("window"));
            c.set(side.at(plane, u, y0 - 1, 1), s.block("trim_stairs") + "[facing=" + in + ",half=top]");
        }
        if (!s.shutters() || (gap - width) / 2 < 1) return;
        for (int u : new int[]{u0 - 1, u1 + 1}) {
            for (int y = y0; y <= y1; y++) c.set(side.at(plane, u, y, 1), s.block("shutter") + "[facing=" + out + ",open=true,half=bottom]");
        }
    }

    private static void door(Canvas c, Styles.Style s, Side side, int plane, int a, int b, int f, String in, String out) {
        int gap = b - a + 1, mid = a + (gap - 1) / 2;
        boolean pair = gap % 2 == 0;
        String leaf = s.block("door") + "[facing=" + in + ",half=lower,hinge=";
        // The hinges are on the outer sides, whichever way the wall coordinates run.
        boolean flipped = side == Side.NORTH || side == Side.EAST;
        c.set(side.at(plane, mid, f + 1, 0), leaf + (flipped && pair ? "right" : "left") + "]");
        c.set(side.at(plane, mid, f + 2, 0), leaf.replace("lower", "upper") + (flipped && pair ? "right" : "left") + "]");
        if (pair) {
            c.set(side.at(plane, mid + 1, f + 1, 0), leaf + (flipped ? "left" : "right") + "]");
            c.set(side.at(plane, mid + 1, f + 2, 0), leaf.replace("lower", "upper") + (flipped ? "left" : "right") + "]");
        }
        int d0 = mid, d1 = pair ? mid + 1 : mid;
        for (int u = Math.max(a, d0 - 1); u <= Math.min(b, d1 + 1); u++) {
            c.set(side.at(plane, u, f + 4, 1), s.role("trim"));
            if (u < d0 || u > d1) for (int y = f + 1; y <= f + 3; y++) c.set(side.at(plane, u, y, 0), s.role("wall"));
        }
        for (int u = d0; u <= d1; u++) c.set(side.at(plane, u, f, 2), s.block("trim_stairs") + "[facing=" + in + "]");
        String light = s.block("light");
        if (light.endsWith("lantern") && !light.startsWith("sea_")) {
            for (int u = d0; u <= d1; u++) c.set(side.at(plane, u, f + 3, 1), light + "[hanging=true]");
        } else if (light.equals("torch")) {
            if (d0 - 1 >= a) c.set(side.at(plane, d0 - 1, f + 2, 1), "wall_torch[facing=" + out + "]");
            if (d1 + 1 <= b) c.set(side.at(plane, d1 + 1, f + 2, 1), "wall_torch[facing=" + out + "]");
        } else {
            for (int u = d0; u <= d1; u++) c.set(side.at(plane, u, f + 4, 1), light);
        }
    }

    /** Pillar positions, both ends included, mirrored about the middle and about {@code bay} apart. */
    static int[] posts(int u0, int u1, int bay) {
        int length = u1 - u0, n = Math.max(1, (int) Math.round(length / (double) Math.max(2, bay)));
        // An odd number of bays leaves room for a door in the middle.
        if (n % 2 == 0 && length / (n - 1.0) <= bay * 1.6) n--;
        int[] out = new int[n + 1];
        for (int i = 0; i <= n / 2; i++) {
            out[i] = u0 + (int) Math.round(i * (double) length / n);
            out[n - i] = u1 - (out[i] - u0);
        }
        List<Integer> distinct = new ArrayList<>();
        for (int p : out) if (distinct.isEmpty() || p > distinct.get(distinct.size() - 1)) distinct.add(p);
        return distinct.stream().mapToInt(Integer::intValue).toArray();
    }

    /** A log or pillar turned along {@code axis}; a block without an axis as it is. */
    static String axis(String block, String axis) {
        String type = BlockState.parse(block).type();
        boolean turns = type.endsWith("_log") || type.endsWith("_wood") || type.endsWith("_stem") || type.endsWith("_pillar") || type.endsWith("basalt");
        return turns && block.indexOf('[') < 0 ? block + "[axis=" + axis + "]" : block;
    }
}
