package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import me.abdiskiosk.minecraftaibuilder.common.design.RoofShape.Rect;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * A complete shell over one or more joined rectangles: plinth, floors, {@link Facade}s, stairs, roof, door and lights.
 * What makes it somebody's house (rooms, furniture, garden) is left to the ops that come after it.
 */
public final class Building {

    /**
     * @param rects   the footprint, the main part first; walls stand on their edges
     * @param floor   y of the ground floor, one above the ground: the plinth's course
     * @param door    side of the main part the door is on
     * @param roof    null for the style's roof; its stairs, gable, trim and chimney blocks are filled in here
     * @param chimney whether it gets one
     */
    public record Plan(List<Rect> rects, int floor, int floors, Styles.Style style, String door, int bay, String roof, String pitch,
                       boolean dormers, boolean chimney) {
    }

    /** What was built, for the result: the numbers later calls need. */
    public record Built(List<Op> ops, Box bounds, int eaves, List<Integer> floorLevels) {
    }

    private static final int MAX_SIDE = 96, MIN_SIDE = 5;

    private final Canvas c = new Canvas();
    private final Plan p;
    private final Styles.Style s;

    private Building(Plan p) {
        this.p = p;
        this.s = p.style();
    }

    public static Built of(Plan p, Predicate<String> valid) {
        if (p.floors() < 1 || p.floors() > 12) throw new EditException("floors must be 1..12");
        for (Rect r : p.rects()) {
            if (r.sizeX() < MIN_SIDE || r.sizeZ() < MIN_SIDE) throw new EditException("each part of a building needs at least 5x5 blocks");
            if (r.sizeX() > MAX_SIDE || r.sizeZ() > MAX_SIDE) throw new EditException("a building is at most " + MAX_SIDE + " blocks a side");
        }
        for (int i = 1; i < p.rects().size(); i++) {
            if (!joined(p.rects().get(i), p.rects().subList(0, i))) {
                throw new EditException("wings[" + (i - 1) + "] does not touch the building; make it overlap or adjoin another part");
            }
        }
        return new Building(p).build(valid);
    }

    private static boolean joined(Rect r, List<Rect> others) {
        for (Rect o : others) {
            boolean x = r.x0() <= o.x1() + 1 && r.x1() >= o.x0() - 1, z = r.z0() <= o.z1() + 1 && r.z1() >= o.z0() - 1;
            boolean corner = (r.x0() == o.x1() + 1 || r.x1() == o.x0() - 1) && (r.z0() == o.z1() + 1 || r.z1() == o.z0() - 1);
            if (x && z && !corner) return true;
        }
        return false;
    }

    private boolean in(int x, int z) {
        for (Rect r : p.rects()) if (r.contains(x, z)) return true;
        return false;
    }

    private boolean inside(int x, int z) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (!in(x + dx, z + dz)) return false;
        return true;
    }

    private Built build(Predicate<String> valid) {
        int storey = Facade.STOREY, floor = p.floor(), eaves = floor + p.floors() * storey, top = eaves - 1;
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (Rect r : p.rects()) {
            x0 = Math.min(x0, r.x0());
            z0 = Math.min(z0, r.z0());
            x1 = Math.max(x1, r.x1());
            z1 = Math.max(z1, r.z1());
        }
        List<Integer> levels = new ArrayList<>();
        for (int i = 0; i < p.floors(); i++) levels.add(floor + i * storey);

        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                boolean near = false;
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) near |= in(x + dx, z + dz);
                if (!near) continue;
                boolean room = inside(x, z);
                c.set(x, floor, z, room ? s.role("floor") : s.role("base"));
                if (!in(x, z)) continue;
                for (int y = floor + 1; y <= top; y++) {
                    boolean slab = (y - floor) % storey == 0;
                    c.set(x, y, z, !room ? s.role("wall") : slab ? s.role("floor") : "air");
                }
                if (!room && !edge(x, z)) for (int y = floor + 1; y <= top; y++) c.set(x, y, z, Facade.axis(s.block("frame"), "y"));
            }
        }

        Side doorSide = Side.of(p.door());
        Rect main = p.rects().get(0);
        boolean doorDone = false;
        List<Segment> segments = segments(x0, z0, x1, z1);
        Segment front = front(segments, doorSide, main);
        for (Segment g : segments) {
            boolean door = g == front;
            doorDone |= door;
            Facade.wall(c, s, g.side, g.plane, g.u0, g.u1, floor, top, storey, p.bay(), door, g.openLow, g.openHigh);
        }
        if (!doorDone) throw new EditException("the main part has no outer wall on its " + p.door() + " side for the door");
        for (int i = 0; i + 1 < p.floors(); i++) stairs(main, doorSide, levels.get(i), i);

        String kind = p.roof() != null ? p.roof() : s.roofKind();
        int[] chimney = p.chimney() && !kind.equals("flat") ? chimneyAt(main, doorSide) : null;
        String wall = s.role("wall");
        RoofShape.Spec roof = new RoofShape.Spec(kind, p.pitch() != null ? p.pitch() : s.pitch(), null, s.block("roof"), null, wall,
                s.block("roof_trim"), s.overhang(), p.dormers(), s.role("window"), chimney, s.role("base"), floor + 1);
        int peak = RoofShape.build(c, p.rects(), eaves, roof, valid);

        int out = Math.max(2, s.overhang());
        Box bounds = Box.of(new Vec3(x0 - out, floor, z0 - out), new Vec3(x1 + out, peak, z1 + out));
        List<Op> ops = new ArrayList<>(c.ops());
        // A deep eave shades the ground beside the walls, so that is lit with the rooms.
        int lit = s.overhang() > 1 && !kind.equals("flat") ? s.overhang() : -1;
        ops.add(new Op.Light(Box.of(new Vec3(x0 - lit, floor + (lit > 0 ? 0 : 1), z0 - lit), new Vec3(x1 + lit, eaves, z1 + lit)), s.block("light")));
        return new Built(ops, bounds, eaves, levels);
    }

    private boolean edge(int x, int z) {
        for (Side d : Side.values()) if (!in(x + d.dx, z + d.dz)) return true;
        return false;
    }

    /** A straight stretch of outer wall. */
    private record Segment(Side side, int plane, int u0, int u1, boolean openLow, boolean openHigh) {
    }

    private List<Segment> segments(int x0, int z0, int x1, int z1) {
        List<Segment> out = new ArrayList<>();
        for (Side side : Side.values()) {
            boolean ax = side.alongX();
            for (int plane = ax ? z0 : x0; plane <= (ax ? z1 : x1); plane++) {
                int start = Integer.MIN_VALUE;
                for (int u = ax ? x0 : z0; u <= (ax ? x1 : z1) + 1; u++) {
                    Vec3 at = side.at(plane, u, 0, 0), before = side.at(plane, u, 0, 1);
                    boolean outer = in(at.x(), at.z()) && !in(before.x(), before.z());
                    if (outer && start == Integer.MIN_VALUE) start = u;
                    if (!outer && start != Integer.MIN_VALUE) {
                        Vec3 lo = side.at(plane, start - 1, 0, 1), hi = side.at(plane, u, 0, 1);
                        if (u - 1 > start) out.add(new Segment(side, plane, start, u - 1, !in(lo.x(), lo.z()), !in(hi.x(), hi.z())));
                        start = Integer.MIN_VALUE;
                    }
                }
            }
        }
        return out;
    }

    /** The longest stretch of the main part's wall on the door's side. */
    private static Segment front(List<Segment> all, Side side, Rect main) {
        Segment best = null;
        int plane = switch (side) {
            case NORTH -> main.z0();
            case SOUTH -> main.z1();
            case WEST -> main.x0();
            case EAST -> main.x1();
        };
        int lo = side.alongX() ? main.x0() : main.z0(), hi = side.alongX() ? main.x1() : main.z1();
        for (Segment g : all) {
            if (g.side != side || g.plane != plane || g.u1 < lo || g.u0 > hi) continue;
            if (best == null || g.u1 - g.u0 > best.u1 - best.u0) best = g;
        }
        return best;
    }

    /**
     * A flight along the wall opposite the door, in the row next to it on every other floor so one flight does not
     * end under the next. Where there is no room for one, a ladder.
     */
    private void stairs(Rect r, Side door, int level, int index) {
        Side back = door.opposite();
        int plane = switch (back) {
            case NORTH -> r.z0();
            case SOUTH -> r.z1();
            case WEST -> r.x0();
            case EAST -> r.x1();
        };
        int u0 = (back.alongX() ? r.x0() : r.z0()) + 1, u1 = (back.alongX() ? r.x1() : r.z1()) - 1;
        int depth = (back.alongX() ? r.sizeZ() : r.sizeX()) - 2, rise = Facade.STOREY;
        if (u1 - u0 + 1 < rise + 2 || depth < 4) {
            for (int y = level + 1; y <= level + rise; y++) c.set(back.at(plane, u0, y, -1), "ladder[facing=" + door.key() + "]");
            return;
        }
        boolean up = index % 2 == 0;
        int row = up ? -1 : -2, start = up ? u0 + 1 : u0 + rise;
        Side run = back.alongX() ? (up ? Side.EAST : Side.WEST) : (up ? Side.SOUTH : Side.NORTH);
        for (int i = 0; i < rise; i++) {
            int u = up ? start + i : start - i;
            c.set(back.at(plane, u, level + 1 + i, row), s.block("trim_stairs") + "[facing=" + run.key() + "]");
            if (i > 0) c.set(back.at(plane, u, level + i, row), s.block("trim_stairs") + "[facing=" + run.opposite().key() + ",half=top]");
            // Headroom: the floor above is open over every step but the last, which is part of it.
            if (i < rise - 1) c.set(back.at(plane, u, level + rise, row), "air");
        }
    }

    /** Against the inside of a side wall, away from the door and the stairs. */
    private int[] chimneyAt(Rect r, Side door) {
        Side side = door.right();
        int plane = switch (side) {
            case NORTH -> r.z0();
            case SOUTH -> r.z1();
            case WEST -> r.x0();
            case EAST -> r.x1();
        };
        int u0 = side.alongX() ? r.x0() : r.z0(), u1 = side.alongX() ? r.x1() : r.z1(), mid = (u0 + u1) / 2;
        // Behind a pillar, so it does not brick up a window.
        int[] posts = Facade.posts(u0, u1, p.bay() > 0 ? p.bay() : s.bay());
        for (int i = 1; i < posts.length - 1; i++) if (i == 1 || Math.abs(posts[i] - (u0 + u1) / 2) < Math.abs(mid - (u0 + u1) / 2)) mid = posts[i];
        Vec3 at = side.at(plane, mid, 0, -1);
        return new int[]{at.x(), at.z()};
    }
}
