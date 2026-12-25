package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Roofs over one or more wall rectangles, joined where they meet: every column takes the highest of the roofs over it,
 * so an L or T gets its valleys by itself. {@link me.abdiskiosk.minecraftaibuilder.common.Roofs} stays the plain
 * one-rectangle version.
 */
public final class RoofShape {

    /** A wall rectangle on the ground plane, bounds included. */
    public record Rect(int x0, int z0, int x1, int z1) {
        public Rect {
            int ax = Math.min(x0, x1), bx = Math.max(x0, x1), az = Math.min(z0, z1), bz = Math.max(z0, z1);
            x0 = ax;
            x1 = bx;
            z0 = az;
            z1 = bz;
        }

        boolean contains(int x, int z) {
            return x >= x0 && x <= x1 && z >= z0 && z <= z1;
        }

        int sizeX() { return x1 - x0 + 1; }
        int sizeZ() { return z1 - z0 + 1; }
    }

    /**
     * @param along   x or z for the ridge of the first rectangle, null for its longer side; the others use their longer side
     * @param gable   pattern of the wall between the eaves and the roof, null to leave it open
     * @param trim    stairs of the outermost row at a gable end, null for the roof's own
     * @param dormers small windowed gables along the eaves
     * @param window  what the dormers are glazed with
     * @param chimney x and z of a chimney, or null
     */
    public record Spec(String kind, String pitch, String along, String stairs, String ridge, String gable, String trim, int overhang,
                       boolean dormers, String window, int[] chimney, String chimneyBlock, int chimneyFrom) {
    }

    private static final int BOTTOM_SLAB = 1, TOP_SLAB = 2, STAIR = 3, RIDGE = 4;

    /** The roof of one column: its highest block, how many full blocks fill it from below, and which rectangle it is from. */
    private record Cell(int y, int fill, int form, Side facing, int rect, int d, boolean end) {
        int lowest() {
            return y - fill;
        }
    }

    private final Canvas c;
    private final List<Rect> rects;
    private final int eaves;
    private final Spec spec;
    private final String slab, full, trimFull;
    private final Map<Long, Cell> cells = new HashMap<>();
    /** Per rectangle: whether its ridge runs along x, and its extent with overhang. */
    private final boolean[] alongX;
    private final int[][] extent;

    private RoofShape(Canvas c, List<Rect> rects, int eaves, Spec spec, Predicate<String> valid) {
        this.c = c;
        this.rects = rects;
        this.eaves = eaves;
        this.spec = spec;
        this.slab = Styles.slab(spec.stairs());
        this.full = Styles.fullBlock(spec.stairs(), valid);
        this.trimFull = spec.trim() == null ? full : Styles.fullBlock(spec.trim(), valid);
        this.alongX = new boolean[rects.size()];
        this.extent = new int[rects.size()][];
    }

    public static List<Op> of(List<Rect> rects, int eaves, Spec spec, Predicate<String> valid) {
        Canvas c = new Canvas();
        build(c, rects, eaves, spec, valid);
        return c.ops();
    }

    /** @return y of the highest roof block */
    static int build(Canvas c, List<Rect> rects, int eaves, Spec spec, Predicate<String> valid) {
        if (!List.of("gable", "hip", "gambrel", "flat").contains(spec.kind())) throw new EditException("roof style must be gable, hip, gambrel or flat");
        if (!List.of("shallow", "normal", "steep").contains(spec.pitch())) throw new EditException("pitch must be shallow, normal or steep");
        if (!spec.stairs().endsWith("_stairs")) throw new EditException("stairs must be a stair block name ending in \"_stairs\", got " + spec.stairs());
        RoofShape r = new RoofShape(c, rects, eaves, spec, valid);
        return spec.kind().equals("flat") ? r.flat() : r.pitched();
    }

    private boolean walls(int x, int z) {
        for (Rect r : rects) if (r.contains(x, z)) return true;
        return false;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private int flat() {
        int o = Math.max(0, Math.min(1, spec.overhang()));
        for (Rect r : rects) {
            for (int x = r.x0 - 1; x <= r.x1 + 1; x++) {
                for (int z = r.z0 - 1; z <= r.z1 + 1; z++) {
                    if (!walls(x, z)) {
                        if (o > 0) c.set(x, eaves, z, slabState("top", spec.trim()));
                        continue;
                    }
                    c.set(x, eaves, z, full);
                    boolean edge = false;
                    for (Side s : Side.values()) edge |= !walls(x + s.dx, z + s.dz);
                    if (edge) c.set(x, eaves + 1, z, slabState("bottom", spec.trim()));
                }
            }
        }
        return chimney(eaves + 1);
    }

    private String slabState(String type, String stairs) {
        return (stairs == null ? slab : Styles.slab(stairs)) + "[type=" + type + "]";
    }

    private int pitched() {
        for (int i = 0; i < rects.size(); i++) lay(i);
        int top = eaves;
        for (Map.Entry<Long, Cell> e : cells.entrySet()) {
            int x = (int) (e.getKey() >> 32), z = e.getKey().intValue();
            Cell cell = e.getValue();
            top = Math.max(top, cell.y);
            if (walls(x, z)) {
                boolean outer = false;
                for (Side s : Side.values()) outer |= !walls(x + s.dx, z + s.dz);
                // The wall goes on up to the roof: a gable end, or the course the overhang leaves open at the eaves.
                for (int y = eaves; y < cell.lowest(); y++) {
                    if (!outer) c.set(x, y, z, "air");
                    else if (spec.gable() != null) c.set(x, y, z, spec.gable());
                }
            }
            for (int y = cell.lowest(); y < cell.y; y++) c.set(x, y, z, cell.end ? trimFull : full);
            c.set(x, cell.y, z, state(cell));
        }
        if (spec.gable() != null && spec.window() != null && !spec.kind().equals("hip")) for (int i = 0; i < rects.size(); i++) gableWindows(i);
        if (spec.dormers()) for (int i = 0; i < rects.size(); i++) dormers(i);
        return chimney(top);
    }

    private String state(Cell cell) {
        return switch (cell.form) {
            case BOTTOM_SLAB -> slab + "[type=bottom]";
            case TOP_SLAB -> slab + "[type=top]";
            case RIDGE -> spec.ridge() != null ? spec.ridge() : slab + "[type=bottom]";
            default -> (cell.end && spec.trim() != null ? spec.trim() : spec.stairs()) + "[facing=" + cell.facing.key() + "]";
        };
    }

    /** Adds one rectangle's roof, keeping whichever is higher in a column that has one already. */
    private void lay(int i) {
        Rect r = rects.get(i);
        boolean hip = spec.kind().equals("hip");
        boolean along = i == 0 && spec.along() != null ? spec.along().equals("x") : r.sizeX() >= r.sizeZ();
        alongX[i] = along;
        int o = spec.overhang();
        // u runs along the ridge, v across it.
        int u0 = along ? r.x0 : r.z0, u1 = along ? r.x1 : r.z1, v0 = (along ? r.z0 : r.x0) - o, v1 = (along ? r.z1 : r.x1) + o;
        int[] low = end(i, along, u0, -1), high = end(i, along, u1, 1);
        u0 = low[0] - (low[1] == 0 ? o : 0);
        u1 = high[0] + (high[1] == 0 ? o : 0);
        extent[i] = new int[]{u0, u1, v0, v1};
        int max = (v1 - v0) / 2;
        for (int u = u0; u <= u1; u++) {
            for (int v = v0; v <= v1; v++) {
                int fromLow = v - v0, fromHigh = v1 - v, d = Math.min(fromLow, fromHigh);
                Side facing = along ? (fromLow <= fromHigh ? Side.SOUTH : Side.NORTH) : (fromLow <= fromHigh ? Side.EAST : Side.WEST);
                boolean peak = fromLow == fromHigh;
                if (hip) {
                    int a = low[1] == 0 ? u - u0 : Integer.MAX_VALUE, b = high[1] == 0 ? u1 - u : Integer.MAX_VALUE;
                    if (Math.min(a, b) < d) {
                        d = Math.min(a, b);
                        peak = a == b;
                        facing = along ? (a <= b ? Side.EAST : Side.WEST) : (a <= b ? Side.SOUTH : Side.NORTH);
                    }
                }
                boolean end = !hip && ((u == u0 && low[1] == 0) || (u == u1 && high[1] == 0));
                Cell cell = cell(d, max, peak, facing, i, end);
                long key = along ? key(u, v) : key(v, u);
                Cell old = cells.get(key);
                if (old == null || cell.y > old.y || (cell.y == old.y && cell.form == RIDGE)) cells.put(key, cell);
            }
        }
    }

    /**
     * Where the roof of rectangle {@code i} ends in the direction {@code step} along its ridge: its own wall, or the
     * middle of the rectangle it runs into, so that the two roofs meet in a valley.
     *
     * @return the end, and 1 when it runs into another rectangle
     */
    private int[] end(int i, boolean along, int u, int step) {
        Rect r = rects.get(i);
        int mid = along ? (r.z0 + r.z1) / 2 : (r.x0 + r.x1) / 2;
        for (int j = 0; j < rects.size(); j++) {
            if (j == i) continue;
            Rect other = rects.get(j);
            for (int at : new int[]{u + step, u}) {
                if (!(along ? other.contains(at, mid) : other.contains(mid, at))) continue;
                int centre = along ? (other.x0 + other.x1) / 2 : (other.z0 + other.z1) / 2;
                return new int[]{step > 0 ? Math.max(u, centre) : Math.min(u, centre), 1};
            }
        }
        return new int[]{u, 0};
    }

    private Cell cell(int d, int max, boolean peak, Side facing, int rect, boolean end) {
        int steepUntil = spec.kind().equals("gambrel") ? (max + 1) / 2 : spec.pitch().equals("steep") ? Integer.MAX_VALUE : -1;
        if (steepUntil < 0 && spec.pitch().equals("shallow")) {
            return new Cell(eaves + d / 2, 0, d % 2 == 0 ? BOTTOM_SLAB : TOP_SLAB, facing, rect, d, end);
        }
        int y = eaves + rise(d, max);
        int fill = d > 0 && d <= steepUntil ? 1 : 0;
        return new Cell(y, fill, peak ? RIDGE : STAIR, facing, rect, d, end);
    }

    /** How far above the eaves the roof is, {@code d} blocks in from its edge. */
    private int rise(int d, int max) {
        if (spec.kind().equals("gambrel")) {
            int k = (max + 1) / 2;
            return d <= k ? 2 * d : 2 * k + (d - k);
        }
        return spec.pitch().equals("steep") ? 2 * d : spec.pitch().equals("shallow") ? d / 2 : d;
    }

    /** A small window high in each open gable end, where there would be a blank triangle. */
    private void gableWindows(int i) {
        Rect r = rects.get(i);
        boolean along = alongX[i];
        int max = (extent[i][3] - extent[i][2]) / 2, height = rise(max, max);
        if (height < 5) return;
        int v0 = along ? r.z0 : r.x0, v1 = along ? r.z1 : r.x1, mid = (v0 + v1) / 2, wide = (v1 - v0) % 2;
        for (int u : new int[]{along ? r.x0 : r.z0, along ? r.x1 : r.z1}) {
            for (int v = mid; v <= mid + wide; v++) {
                for (int y = eaves + 2; y <= eaves + 3; y++) {
                    Vec3 at = along ? new Vec3(u, y, v) : new Vec3(v, y, u);
                    boolean open = !walls(along ? (u == r.x0 ? u - 1 : u + 1) : v, along ? v : (u == r.z0 ? u - 1 : u + 1));
                    String now = c.get(at);
                    Cell cell = cells.get(key(at.x(), at.z()));
                    if (open && now != null && !now.equals("air") && cell != null && cell.lowest() > y + 1) c.set(at, spec.window());
                }
            }
        }
    }

    /** Windowed gables three blocks wide, one course back from the wall, evenly along the open eaves of a rectangle. */
    private void dormers(int i) {
        if (!spec.kind().equals("gable") || spec.pitch().equals("shallow")) return;
        Rect r = rects.get(i);
        boolean along = alongX[i];
        int o = spec.overhang(), v0 = extent[i][2], v1 = extent[i][3], max = (v1 - v0) / 2, front = o + 1;
        int base = eaves + rise(front, max), roof = base + 3;
        if (roof + 1 > eaves + rise(max, max)) return;
        int from = along ? r.x0 : r.z0, to = along ? r.x1 : r.z1;
        int[] middles = Facade.posts(from, to, 6);
        for (int m = 0; m + 1 < middles.length; m++) {
            int u = (middles[m] + middles[m + 1]) / 2;
            if (middles[m + 1] - middles[m] < 5) continue;
            for (int half = 0; half < 2; half++) {
                Side out = along ? (half == 0 ? Side.NORTH : Side.SOUTH) : (half == 0 ? Side.WEST : Side.EAST);
                int edge = half == 0 ? v0 : v1;
                if (!open(i, out, edge, u, along)) continue;
                dormer(out, edge, u, front, max, base, roof);
            }
        }
    }

    /** Nothing but this rectangle's own slope where a dormer would go. */
    private boolean open(int i, Side out, int edge, int u, boolean along) {
        for (int du = -2; du <= 2; du++) {
            for (int d = 0; d <= spec.overhang() + 1; d++) {
                Vec3 p = out.at(edge, u + du, 0, -d);
                Cell cell = cells.get(key(p.x(), p.z()));
                if (cell == null || cell.rect != i) return false;
            }
        }
        return true;
    }

    private void dormer(Side out, int edge, int u, int front, int max, int base, int roof) {
        Side low = out.alongX() ? Side.EAST : Side.SOUTH; // the slope at u-1 rises towards +u
        String wall = spec.gable() != null ? spec.gable() : full;
        for (int d = front - 1; d <= max; d++) {
            int main = eaves + rise(d, max);
            boolean face = d == front, eave = d < front;
            for (int du = -1; du <= 1; du++) {
                int peak = du == 0 ? roof + 1 : roof;
                if (main >= peak) continue;
                if (!eave) {
                    for (int y = Math.max(base, main); y < peak; y++) {
                        boolean inside = du == 0 && !face;
                        if (y == main && (du != 0 || face)) c.set(out.at(edge, u + du, y, -d), wall);
                        else if (y == roof && du == 0) c.set(out.at(edge, u, y, -d), face ? wall : "air");
                        else c.set(out.at(edge, u + du, y, -d), inside ? "air" : face && du == 0 ? spec.window() : wall);
                    }
                    if (du == 0 && !face) for (int y = main - 1; y <= main; y++) if (y > base) c.set(out.at(edge, u, y, -d), "air");
                }
                c.set(out.at(edge, u + du, peak, -d), du == 0 ? slab + "[type=bottom]"
                        : spec.stairs() + "[facing=" + (du < 0 ? low : low.opposite()).key() + "]");
            }
        }
    }

    private int chimney(int top) {
        if (spec.chimney() == null) return top;
        int x = spec.chimney()[0], z = spec.chimney()[1];
        Cell under = cells.get(key(x, z));
        int to = Math.max(under == null ? top : under.y + 3, top + 1);
        for (int y = spec.chimneyFrom(); y <= to; y++) c.set(x, y, z, spec.chimneyBlock());
        c.set(x, to + 1, z, slab + "[type=bottom]");
        return to + 1;
    }

}
