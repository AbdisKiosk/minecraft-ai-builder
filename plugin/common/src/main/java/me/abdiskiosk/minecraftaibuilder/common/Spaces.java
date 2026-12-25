package me.abdiskiosk.minecraftaibuilder.common;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Finds the space around given points (a cave, a tunnel, a room, a quarry), keeps neighbouring spaces apart, and covers
 * each with boxes. Region plugins only know boxes and upright polygons, and spaces wind over and under each other, so
 * one space is many boxes.
 *
 * <p>Air is sheltered when most directions from it end at a block: that tells a cave or a room from the open air (or
 * the void) around it even where the two meet. A space that starts in the open takes in open air, inside its limit.
 */
public final class Spaces {

    /** Of the 26 directions, how many must end at a block for air to be sheltered. */
    private static final int MIN_BLOCKED = 18;
    /** Blocks around a space that its boxes may take in besides the space itself. */
    private static final int SPARE = 2;
    /** Starting points tried for each box. More make fewer boxes, slower. */
    private static final int SAMPLES = 30;
    private static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** Not full cubes, but still in the way: these bound a space like stone does. */
    private static final String[] BULKY = {"_slab", "_stairs", "_wall", "fence", "fence_gate", "pane", "bars", "chest", "anvil",
            "cauldron", "hopper", "enchanting_table", "_bed", "cactus", "cake"};

    /**
     * Where a space ends: a plane across the passage.
     *
     * @param at     an open block in the passage
     * @param out    the direction that leaves the space, of length 1
     * @param radius how far from {@code at} the plane reaches, so it closes this passage and not the one next to it
     */
    public record Border(Vec3 at, double[] out, int radius) {
    }

    /**
     * What to look for. Without a border between them, two spaces meet halfway, by walking distance.
     *
     * @param points open blocks in it; may be empty when it has borders
     * @param within a box it stays in, or null
     */
    public record Space(String name, List<Vec3> points, List<Border> borders, Box within) {
    }

    /**
     * @param open   blocks of air in it
     * @param blocks all its blocks, walls included
     * @param bounds around everything, or null when nothing was found
     * @param spills whether it reaches the edge of the box, so it may go on outside: it is open to something else, or
     *               the box is too small
     * @param boxes  cover all of it and nothing of another space, the largest first
     */
    public record Shape(String name, int open, int blocks, Box bounds, boolean spills, List<Box> boxes) {
    }

    private final Box box;
    private final int w, h, d, n;
    private final boolean[] open;
    private final boolean[] inside;
    /** Index of the space plus one, 0 for none. */
    private final short[] label;
    /** For blocks in no space: the space whose boxes may cover them anyway, or 0. */
    private final short[] spare;
    private final int[] queue;
    /** Per space {x1,y1,z1,x2,y2,z2}. */
    private int[][] limits;
    /** Per space, whether it takes in air that is not sheltered. */
    private boolean[] outdoors;

    private Spaces(Box box, boolean[] open) {
        this.box = box;
        this.w = box.sizeX();
        this.h = box.sizeY();
        this.d = box.sizeZ();
        this.n = w * h * d;
        this.open = open;
        this.inside = new boolean[n];
        this.label = new short[n];
        this.spare = new short[n];
        this.queue = new int[n];
    }

    /** Whether a player can be in this block: air, water, plants, rails, torches, signs, doors. */
    public static boolean isOpen(String state) {
        String type = RegionCodec.stripProperties(state);
        if (RegionCodec.isAir(type)) return true;
        if (BlockTraits.solid(state)) return false;
        for (String suffix : BULKY) if (type.endsWith(suffix)) return false;
        return true;
    }

    /**
     * @param open  {@link #isOpen} of every block of {@code box}, in {@link RegionCodec#index} order; true at every
     *              point and border, which all lie in {@code box}
     * @param walls how many blocks of wall belong to the space next to them
     * @return a shape per space, in the same order
     */
    public static List<Shape> find(Box box, boolean[] open, List<Space> spaces, int walls) {
        Spaces s = new Spaces(box, open);
        s.limits = spaces.stream().map(space -> s.local(space.within())).toArray(int[][]::new);
        s.outdoors = new boolean[spaces.size()];
        s.markInside(spaces);
        s.label(spaces);
        s.addWalls(walls);
        return s.cover(spaces.stream().map(Space::name).toList());
    }

    private int index(int x, int y, int z) {
        return (y * d + z) * w + x;
    }

    private int index(Vec3 v) {
        return RegionCodec.index(box, v.x(), v.y(), v.z());
    }

    private int x(int i) {
        return i % w;
    }

    private int y(int i) {
        return i / (w * d);
    }

    private int z(int i) {
        return i / w % d;
    }

    private boolean within(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < w && y < h && z < d;
    }

    private int[] local(Box limit) {
        if (limit == null) return new int[]{0, 0, 0, w - 1, h - 1, d - 1};
        Vec3 o = box.min(), a = limit.min(), b = limit.max();
        return new int[]{a.x() - o.x(), a.y() - o.y(), a.z() - o.z(), b.x() - o.x(), b.y() - o.y(), b.z() - o.z()};
    }

    private boolean allowed(int i, short space) {
        int[] l = limits[space - 1];
        int x = x(i), y = y(i), z = z(i);
        return x >= l[0] && y >= l[1] && z >= l[2] && x <= l[3] && y <= l[4] && z <= l[5];
    }

    private int neighbour(int i, int[] step) {
        int x = x(i) + step[0], y = y(i) + step[1], z = z(i) + step[2];
        return within(x, y, z) ? index(x, y, z) : -1;
    }

    private void markInside(List<Space> spaces) {
        byte[] blocked = new byte[n];
        boolean[] escapes = new boolean[n];
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) sweep(dx, dy, dz, escapes, blocked);
                }
            }
        }
        int tail = 0;
        for (int k = 0; k < spaces.size(); k++) {
            Space space = spaces.get(k);
            List<Vec3> starts = new ArrayList<>(space.points());
            for (Vec3 p : space.points()) {
                if (blocked[index(p)] >= MIN_BLOCKED) continue;
                if (space.within() == null) {
                    throw new EditException("'" + space.name() + "': " + p + " is in the open, so nothing says where the space ends;"
                            + " start further in, or give it a \"within\" box to fill");
                }
                outdoors[k] = true;
            }
            for (Border b : space.borders()) starts.add(b.at());
            for (Vec3 v : starts) {
                int i = index(v);
                if (inside[i]) continue;
                inside[i] = true;
                queue[tail++] = i;
            }
        }
        for (int head = 0; head < tail; head++) {
            for (int[] face : FACES) {
                int j = neighbour(queue[head], face);
                if (j >= 0 && open[j] && blocked[j] >= MIN_BLOCKED && !inside[j]) {
                    inside[j] = true;
                    queue[tail++] = j;
                }
            }
        }
    }

    /** Counts, for every open block, whether looking along one direction ends at a block or leaves the box. */
    private void sweep(int dx, int dy, int dz, boolean[] escapes, byte[] blocked) {
        for (int b = 0; b < h; b++) {
            int y = dy > 0 ? h - 1 - b : b;
            for (int c = 0; c < d; c++) {
                int z = dz > 0 ? d - 1 - c : c;
                for (int a = 0; a < w; a++) {
                    int x = dx > 0 ? w - 1 - a : a;
                    int i = index(x, y, z);
                    escapes[i] = open[i] && (!within(x + dx, y + dy, z + dz) || escapes[index(x + dx, y + dy, z + dz)]);
                    if (open[i] && !escapes[i]) blocked[i]++;
                }
            }
        }
    }

    private boolean passable(int i, short space) {
        return (outdoors[space - 1] ? open[i] : inside[i]) && allowed(i, space);
    }

    private void label(List<Space> spaces) {
        List<Border> borders = new ArrayList<>();
        List<Short> owner = new ArrayList<>();
        for (short k = 1; k <= spaces.size(); k++) {
            for (Border b : spaces.get(k - 1).borders()) {
                borders.add(b);
                owner.add(k);
            }
        }
        short[] cut = new short[n];
        for (int b = 0; b < borders.size(); b++) cut(borders.get(b), (short) (b + 1), owner.get(b), cut);
        int tail = 0;
        for (short k = 1; k <= spaces.size(); k++) {
            for (Vec3 p : spaces.get(k - 1).points()) {
                int i = index(p);
                if (label[i] != 0 && label[i] != k) {
                    throw new EditException("'" + spaces.get(k - 1).name() + "' and '" + spaces.get(label[i] - 1).name() + "' both start at " + p);
                }
                if (label[i] != 0 || !allowed(i, k)) continue;
                label[i] = k;
                queue[tail++] = i;
            }
        }
        // Start behind every border too, on the side it does not face.
        for (int i = 0; i < n; i++) {
            if (cut[i] == 0) continue;
            Border b = borders.get(cut[i] - 1);
            short k = owner.get(cut[i] - 1);
            if (label[i] == 0) label[i] = k;
            Vec3 at = b.at();
            for (int[] face : FACES) {
                int j = neighbour(i, face);
                if (j < 0 || cut[j] != 0 || label[j] != 0 || !passable(j, k)) continue;
                double out = (x(j) + box.min().x() - at.x()) * b.out()[0] + (y(j) + box.min().y() - at.y()) * b.out()[1]
                        + (z(j) + box.min().z() - at.z()) * b.out()[2];
                if (out < 0) {
                    label[j] = k;
                    queue[tail++] = j;
                }
            }
        }
        // Only up to the borders: what lies in front of the outermost one is outside, however sheltered it is.
        for (int head = 0; head < tail; head++) {
            int i = queue[head];
            for (int[] face : FACES) {
                int j = neighbour(i, face);
                if (j >= 0 && label[j] == 0 && cut[j] == 0 && passable(j, label[i])) {
                    label[j] = label[i];
                    queue[tail++] = j;
                }
            }
        }
        keepClear(cut);
    }

    /** Air in front of a border, such as the step before a door, is where the space ends: no box may take it in. */
    private void keepClear(short[] cut) {
        int tail = 0, head = 0;
        for (int i = 0; i < n; i++) if (cut[i] != 0) queue[tail++] = i;
        for (int step = 0; step <= SPARE; step++) {
            for (int end = tail; head < end; head++) {
                for (int[] face : FACES) {
                    int j = neighbour(queue[head], face);
                    if (j < 0 || !open[j] || label[j] != 0 || inside[j]) continue;
                    inside[j] = true;
                    queue[tail++] = j;
                }
            }
        }
    }

    private void cut(Border b, short id, short space, short[] cut) {
        int start = index(b.at());
        if (cut[start] != 0) return;
        double[] o = b.out();
        // Half a block to each side, as seen along the plane's own direction: thin, yet without holes on a slant.
        double band = (Math.abs(o[0]) + Math.abs(o[1]) + Math.abs(o[2])) / 2 + 1e-6;
        int sx = x(start), sy = y(start), sz = z(start), tail = 0;
        cut[start] = id;
        queue[tail++] = start;
        for (int head = 0; head < tail; head++) {
            int i = queue[head];
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int x = x(i) + dx, y = y(i) + dy, z = z(i) + dz;
                        if (!within(x, y, z)) continue;
                        int j = index(x, y, z), rx = x - sx, ry = y - sy, rz = z - sz;
                        if (cut[j] != 0 || !passable(j, space) || rx * rx + ry * ry + rz * rz > b.radius() * b.radius()
                                || Math.abs(rx * o[0] + ry * o[1] + rz * o[2]) > band) continue;
                        cut[j] = id;
                        queue[tail++] = j;
                    }
                }
            }
        }
    }

    /**
     * Walls, floor and ceiling belong to the space they are nearest to, corners included. Around them comes a little
     * room that boxes may take in, which makes them far fewer: a rough wall no longer needs a box for every dent.
     */
    private void addWalls(int walls) {
        int tail = 0, head = 0;
        for (int i = 0; i < n; i++) if (label[i] != 0) queue[tail++] = i;
        for (int step = 0; step < walls + SPARE; step++) {
            boolean wall = step < walls;
            if (step == walls) {
                // Start over from the whole space: air next to it was passed by while looking for walls.
                head = tail = 0;
                for (int i = 0; i < n; i++) if (label[i] != 0) queue[tail++] = i;
            }
            for (int end = tail; head < end; head++) {
                int i = queue[head], x0 = x(i), y0 = y(i), z0 = z(i);
                for (int y = Math.max(0, y0 - 1); y <= Math.min(h - 1, y0 + 1); y++) {
                    for (int z = Math.max(0, z0 - 1); z <= Math.min(d - 1, z0 + 1); z++) {
                        for (int x = Math.max(0, x0 - 1); x <= Math.min(w - 1, x0 + 1); x++) {
                            int j = index(x, y, z);
                            // Sheltered air in no space is a passage someone walks through, so it stays free.
                            if (label[j] != 0 || spare[j] != 0 || (wall ? open[j] : inside[j])) continue;
                            if (!allowed(j, label[i] != 0 ? label[i] : spare[i])) continue;
                            if (wall) label[j] = label[i];
                            else spare[j] = label[i] != 0 ? label[i] : spare[i];
                            queue[tail++] = j;
                        }
                    }
                }
            }
        }
    }

    private List<Shape> cover(List<String> names) {
        int[] size = new int[names.size()];
        for (short l : label) if (l != 0) size[l - 1]++;
        int[][] own = new int[names.size()][];
        for (int k = 0; k < own.length; k++) own[k] = new int[size[k]];
        int[] at = new int[own.length];
        for (int i = 0; i < n; i++) if (label[i] != 0) own[label[i] - 1][at[label[i] - 1]++] = i;

        boolean[] done = new boolean[n];
        byte[] times = new byte[n];
        List<Shape> out = new ArrayList<>();
        for (int k = 0; k < own.length; k++) {
            int air = 0;
            int[] around = null;
            for (int i : own[k]) {
                if (open[i]) air++;
                int[] p = {x(i), y(i), z(i)};
                if (around == null) around = new int[]{p[0], p[1], p[2], p[0], p[1], p[2]};
                for (int c = 0; c < 3; c++) {
                    around[c] = Math.min(around[c], p[c]);
                    around[c + 3] = Math.max(around[c + 3], p[c]);
                }
            }
            boolean spills = around != null && (around[0] == 0 || around[1] == 0 || around[2] == 0
                    || around[3] == w - 1 || around[4] == h - 1 || around[5] == d - 1);
            List<Box> list = new ArrayList<>(needed(boxes(own[k], done), (short) (k + 1), times).stream().map(this::world).toList());
            list.sort(Comparator.comparingLong(Box::volume).reversed());
            out.add(new Shape(names.get(k), air, own[k].length, around == null ? null : world(around), spills, list));
        }
        return out;
    }

    /** Boxes until nothing in {@code own} is left: each time the best of those grown from a few blocks spread over the rest. */
    private List<int[]> boxes(int[] own, boolean[] done) {
        List<int[]> out = new ArrayList<>();
        int[] rest = own.clone();
        int left = rest.length;
        while (left > 0) {
            int[] best = null;
            int bestNew = 0;
            int step = Math.max(1, left / SAMPLES);
            for (int s = step / 2; s < left; s += step) {
                int[] b = largest(rest[s], done);
                int fresh = count(b, label[rest[s]], done);
                if (fresh > bestNew) {
                    best = b;
                    bestNew = fresh;
                }
            }
            fill(best, done);
            out.add(best);
            int kept = 0;
            for (int r = 0; r < left; r++) if (!done[rest[r]]) rest[kept++] = rest[r];
            left = kept;
        }
        return out;
    }

    /** The box from {@code i} that covers most blocks not covered yet, out of growing it in every order of axes. */
    private int[] largest(int i, boolean[] done) {
        int[] best = null;
        int bestNew = 0;
        for (int[] order : ORDERS) {
            int[] b = {x(i), y(i), z(i), x(i), y(i), z(i)};
            for (int side : order) while (extend(b, side, i, done)) b[side] += side < 3 ? -1 : 1;
            int fresh = count(b, label[i], done);
            if (fresh > bestNew) {
                best = b;
                bestNew = fresh;
            }
        }
        return best;
    }

    private void fill(int[] b, boolean[] done) {
        for (int y = b[1]; y <= b[4]; y++) {
            for (int z = b[2]; z <= b[5]; z++) {
                int row = index(b[0], y, z);
                Arrays.fill(done, row, row + b[3] - b[0] + 1, true);
            }
        }
    }

    /** Sides of a box as indices into {x1,y1,z1,x2,y2,z2}: along each axis both ways, in every order of the axes. */
    private static final int[][] ORDERS = {{3, 0, 5, 2, 4, 1}, {3, 0, 4, 1, 5, 2}, {5, 2, 3, 0, 4, 1}, {5, 2, 4, 1, 3, 0},
            {4, 1, 3, 0, 5, 2}, {4, 1, 5, 2, 3, 0}};

    private int count(int[] b, short space, boolean[] done) {
        int fresh = 0;
        for (int y = b[1]; y <= b[4]; y++) {
            for (int z = b[2]; z <= b[5]; z++) {
                for (int x = b[0]; x <= b[3]; x++) {
                    int j = index(x, y, z);
                    if (label[j] == space && (done == null || !done[j])) fresh++;
                }
            }
        }
        return fresh;
    }

    /** A side may move over the spare room around the space, but only to reach blocks of its own that are not covered. */
    private boolean extend(int[] b, int side, int from, boolean[] done) {
        int[] s = b.clone();
        s[side] += side < 3 ? -1 : 1;
        s[side < 3 ? side + 3 : side - 3] = s[side];
        if (!within(s[0], s[1], s[2]) || !within(s[3], s[4], s[5])) return false;
        boolean any = false;
        for (int y = s[1]; y <= s[4]; y++) {
            for (int z = s[2]; z <= s[5]; z++) {
                for (int x = s[0]; x <= s[3]; x++) {
                    int j = index(x, y, z);
                    if (label[j] == label[from]) any |= !done[j];
                    else if (spare[j] != label[from]) return false;
                }
            }
        }
        return any;
    }

    /** Leaves out boxes that others cover completely, the smallest first. */
    private List<int[]> needed(List<int[]> boxes, short space, byte[] times) {
        for (int[] b : boxes) add(b, 1, times);
        List<int[]> left = new ArrayList<>(boxes);
        left.sort(Comparator.comparingInt(b -> count(b, space, null)));
        left.removeIf(b -> {
            for (int y = b[1]; y <= b[4]; y++) {
                for (int z = b[2]; z <= b[5]; z++) {
                    for (int x = b[0]; x <= b[3]; x++) {
                        int j = index(x, y, z);
                        if (label[j] == space && times[j] == 1) return false;
                    }
                }
            }
            add(b, -1, times);
            return true;
        });
        return left;
    }

    /** Counts up to 100 boxes on a block; past that it is never the only one left. */
    private void add(int[] b, int by, byte[] times) {
        for (int y = b[1]; y <= b[4]; y++) {
            for (int z = b[2]; z <= b[5]; z++) {
                for (int x = b[0]; x <= b[3]; x++) {
                    int j = index(x, y, z);
                    if (times[j] < 100) times[j] += by;
                }
            }
        }
    }

    private Box world(int[] b) {
        Vec3 o = box.min();
        return Box.of(o.add(b[0], b[1], b[2]), o.add(b[3], b[4], b[5]));
    }
}
