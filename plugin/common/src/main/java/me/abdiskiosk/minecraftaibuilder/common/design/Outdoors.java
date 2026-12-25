package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Blend;
import me.abdiskiosk.minecraftaibuilder.common.BlockTraits;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.RegionCodec;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Paths and planting that tie a build to its ground. Both keep off anything built: they only touch natural ground. */
public final class Outdoors {

    /** What a landscape plants: small plants with shares, trees, and the blocks of its bushes and stones. */
    private record Biome(String plants, String[] trees, String bush, String stone, double cover) {
    }

    private static final Map<String, Biome> BIOMES = new LinkedHashMap<>();

    static {
        BIOMES.put("meadow", new Biome("70%short_grass,8%dandelion,8%poppy,7%oxeye_daisy,7%cornflower|70%grass,10%dandelion,10%poppy,10%oxeye_daisy",
                new String[]{"oak", "birch"}, "oak_leaves", "70%stone,30%mossy_cobblestone", 0.35));
        BIOMES.put("garden", new Biome("25%short_grass,15%allium,15%pink_tulip,15%red_tulip,15%azure_bluet,15%oxeye_daisy|25%grass,15%allium,15%pink_tulip,15%red_tulip,15%azure_bluet,15%oxeye_daisy",
                new String[]{"cherry", "birch"}, "flowering_azalea_leaves|oak_leaves", "smooth_stone|stone", 0.4));
        BIOMES.put("forest", new Biome("60%short_grass,30%fern,5%brown_mushroom,5%red_mushroom|65%grass,35%fern", new String[]{"oak", "birch", "spruce"},
                "spruce_leaves", "50%mossy_cobblestone,50%cobblestone", 0.45));
        BIOMES.put("taiga", new Biome("45%short_grass,50%fern,5%sweet_berry_bush|50%grass,50%fern", new String[]{"spruce"}, "spruce_leaves", "60%cobblestone,40%mossy_cobblestone", 0.3));
        BIOMES.put("desert", new Biome("100%dead_bush", new String[]{}, "acacia_leaves", "70%sandstone,30%smooth_sandstone|sandstone", 0.05));
    }

    private Outdoors() {
    }

    public static List<String> biomes() {
        return List.copyOf(BIOMES.keySet());
    }

    // ---- paths ----

    /**
     * @param points  the way it goes, each near the ground's height; corners are rounded
     * @param lights  a post with the style's light beside it every so many blocks, 0 for none
     * @param minY    lowest y the world has, and {@code maxY} its highest
     */
    public static Op.Late path(List<Vec3> points, int width, String pattern, int lights, Styles.Style style, int minY, int maxY) {
        if (points.size() < 2) throw new EditException("a path needs at least 2 points");
        if (width < 1 || width > 9) throw new EditException("width must be 1..9");
        Vec3 lo = points.get(0), hi = lo;
        for (Vec3 p : points) {
            lo = Vec3.min(lo, p);
            hi = Vec3.max(hi, p);
        }
        int out = width / 2 + 3;
        Box box = Box.of(lo.add(-out, -6, -out), hi.add(out, 8, out));
        box = box.withY(Math.max(minY, box.min().y()), Math.min(maxY, box.max().y()));
        Box all = box;
        List<double[]> line = smooth(points);
        List<String> patterns = List.of(pattern, style.block("fence"), style.block("light"));
        return new Op.Late("path", all, all, patterns, (seen, states) -> {
            Ground g = new Ground(seen, states);
            Canvas c = new Canvas();
            double r = width / 2.0;
            for (int x = seen.min().x(); x <= seen.max().x(); x++) {
                for (int z = seen.min().z(); z <= seen.max().z(); z++) {
                    double d = distance(line, x + 0.5, z + 0.5);
                    // The edge wanders half a block or so, as a trodden one does.
                    if (d > r + (width > 1 ? (Blend.hash(x, 0, z, 11) - 0.5) * 0.9 : 0.2)) continue;
                    int y = g.top(x, z);
                    if (y < seen.min().y() || !g.natural(x, y, z)) continue;
                    c.set(x, y, z, pattern);
                    // Only what grows there goes; a path runs up to a wall, not through it.
                    for (int up = y + 1; up <= Math.min(seen.max().y(), y + 2); up++) if (BlockTraits.plant(type(g.at(x, up, z)))) c.set(x, up, z, "air");
                }
            }
            if (lights > 0) lamps(c, g, line, r + 1.2, lights, style);
            return c.ops();
        });
    }

    private static void lamps(Canvas c, Ground g, List<double[]> line, double off, int every, Styles.Style style) {
        double walked = every / 2.0;
        int side = 1;
        for (int i = 1; i < line.size(); i++) {
            double dx = line.get(i)[0] - line.get(i - 1)[0], dz = line.get(i)[1] - line.get(i - 1)[1], length = Math.hypot(dx, dz);
            walked += length;
            if (walked < every || length == 0) continue;
            walked = 0;
            side = -side;
            int x = (int) Math.floor(line.get(i)[0] - dz / length * off * side), z = (int) Math.floor(line.get(i)[1] + dx / length * off * side);
            int y = g.top(x, z);
            if (y < g.box.min().y() || y + 3 > g.box.max().y() || !g.natural(x, y, z) || c.get(new Vec3(x, y, z)) != null) continue;
            if (!g.open(x, y + 1, z) || !g.open(x, y + 2, z) || !g.open(x, y + 3, z)) continue;
            c.set(x, y + 1, z, style.block("fence"));
            c.set(x, y + 2, z, style.block("fence"));
            c.set(x, y + 3, z, style.block("light"));
        }
    }

    /** The way through the points with its corners cut (Chaikin), as x and z of block centres. */
    static List<double[]> smooth(List<Vec3> points) {
        List<double[]> line = new ArrayList<>();
        for (Vec3 p : points) line.add(new double[]{p.x() + 0.5, p.z() + 0.5});
        for (int n = 0; n < 4; n++) {
            List<double[]> next = new ArrayList<>();
            next.add(line.get(0));
            for (int i = 0; i + 1 < line.size(); i++) {
                double[] a = line.get(i), b = line.get(i + 1);
                next.add(new double[]{0.75 * a[0] + 0.25 * b[0], 0.75 * a[1] + 0.25 * b[1]});
                next.add(new double[]{0.25 * a[0] + 0.75 * b[0], 0.25 * a[1] + 0.75 * b[1]});
            }
            next.add(line.get(line.size() - 1));
            line = next;
        }
        return line;
    }

    private static double distance(List<double[]> line, double x, double z) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < line.size(); i++) {
            double[] a = line.get(i), b = line.get(i + 1);
            double dx = b[0] - a[0], dz = b[1] - a[1], len = dx * dx + dz * dz;
            double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * dx + (z - a[1]) * dz) / len));
            best = Math.min(best, Math.hypot(x - a[0] - t * dx, z - a[1] - t * dz));
        }
        return best;
    }

    // ---- planting ----

    /**
     * Grass and flowers in drifts, bushes against walls, a few stones, and trees well clear of what is built.
     *
     * @param density 0..2, 1 for a normal cover
     * @param trees   whether trees may grow
     */
    public static Op.Late landscape(Box region, String biome, double density, boolean trees, Predicate<String> valid) {
        Biome b = BIOMES.get(biome);
        if (b == null) throw new EditException("unknown landscape '" + biome + "'; types: " + String.join(", ", BIOMES.keySet()));
        if (density < 0 || density > 2) throw new EditException("density must be 0..2");
        String plants = Styles.first(List.of(b.plants.split("\\|")), valid), stone = Styles.first(List.of(b.stone.split("\\|")), valid);
        String leaves = Styles.first(List.of(b.bush.split("\\|")), valid) + "[persistent=true]";
        // Drifts: neighbouring plants are mostly the same.
        String drift = "noise:" + plants;
        // A patch of air above the region so a tree's crown is seen, and allowed, to fit.
        Box box = Box.of(region.min(), region.max());
        return new Op.Late("landscape", box, box, List.of(plants, stone, leaves), (seen, states) -> {
            Ground g = new Ground(seen, states);
            Canvas c = new Canvas();
            List<Op> grown = new ArrayList<>();
            List<int[]> trunks = new ArrayList<>();
            for (int x = seen.min().x(); x <= seen.max().x(); x++) {
                for (int z = seen.min().z(); z <= seen.max().z(); z++) {
                    int y = g.top(x, z);
                    if (y < seen.min().y() || y + 1 > seen.max().y() || !g.soil(x, y, z) || !g.open(x, y + 1, z)) continue;
                    double chance = Blend.hash(x, 1, z, 21), patch = Blend.hash(Math.floorDiv(x, 5), 2, Math.floorDiv(z, 5), 22);
                    int gap = g.builtWithin(x, y, z, 4);
                    if (trees && b.trees.length > 0 && chance < 0.02 * density && gap > 3 && y + 11 <= seen.max().y() && far(trunks, x, z, 6)
                            && x - 3 >= seen.min().x() && x + 3 <= seen.max().x() && z - 3 >= seen.min().z() && z + 3 <= seen.max().z()) {
                        trunks.add(new int[]{x, z});
                        grown.add(new Op.Tree(new Vec3(x, y + 1, z), b.trees[(int) (Blend.hash(x, 3, z, 23) * b.trees.length)]));
                        continue;
                    }
                    if (gap == 1 && chance < 0.16 * density) {
                        c.set(x, y + 1, z, leaves);
                    } else if (chance > 1 - 0.004 * density && gap > 1) {
                        c.set(x, y, z, stone);
                        c.set(x, y + 1, z, stone);
                    } else if (chance < b.cover * density * (0.4 + patch * 1.2)) {
                        c.set(x, y + 1, z, drift);
                    }
                }
            }
            // A tree needs its place free, so trees grow first and nothing is planted into a trunk.
            List<Op> out = new ArrayList<>(grown);
            out.addAll(c.ops());
            return out;
        });
    }

    private static boolean far(List<int[]> trunks, int x, int z, int min) {
        for (int[] t : trunks) if (Math.hypot(t[0] - x, t[1] - z) < min) return false;
        return true;
    }

    private static String type(String state) {
        return RegionCodec.stripProperties(state);
    }

    /** The natural surface of a region, and what stands on it. */
    private static final class Ground {
        final Box box;
        final String[] states;

        Ground(Box box, String[] states) {
            this.box = box;
            this.states = states;
        }

        String at(int x, int y, int z) {
            return x < box.min().x() || x > box.max().x() || y < box.min().y() || y > box.max().y() || z < box.min().z() || z > box.max().z()
                    ? "air" : states[RegionCodec.index(box, x, y, z)];
        }

        /** Highest full block of a column that is not a tree; below the box when there is none. */
        int top(int x, int z) {
            if (x < box.min().x() || x > box.max().x() || z < box.min().z() || z > box.max().z()) return box.min().y() - 1;
            for (int y = box.max().y(); y >= box.min().y(); y--) if (BlockTraits.ground(at(x, y, z))) return y;
            return box.min().y() - 1;
        }

        boolean soil(int x, int y, int z) {
            String t = type(at(x, y, z));
            return t.equals("grass_block") || t.equals("dirt") || t.equals("podzol") || t.equals("coarse_dirt") || t.equals("moss_block")
                    || t.equals("rooted_dirt") || t.equals("mycelium") || t.equals("sand") || t.equals("red_sand");
        }

        /** Ground a path may replace. */
        boolean natural(int x, int y, int z) {
            String t = type(at(x, y, z));
            return soil(x, y, z) || t.equals("stone") || t.equals("gravel") || t.equals("snow_block") || t.equals("clay") || t.equals("mud") || t.equals("sandstone");
        }

        boolean open(int x, int y, int z) {
            String s = at(x, y, z);
            return RegionCodec.isAir(s) || BlockTraits.plant(type(s)) || type(s).equals("snow");
        }

        /** Steps to the nearest thing standing on or near the ground, up to {@code r}; r + 1 when there is none. */
        int builtWithin(int x, int y, int z, int r) {
            int best = r + 1;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    int d = Math.max(Math.abs(dx), Math.abs(dz));
                    if (d == 0 || d >= best) continue;
                    for (int dy = 1; dy <= 3; dy++) {
                        String s = at(x + dx, y + dy, z + dz);
                        if (!RegionCodec.isAir(s) && !BlockTraits.plant(type(s)) && !soil(x + dx, y + dy, z + dz) && !type(s).equals("stone")) {
                            best = d;
                            break;
                        }
                    }
                }
            }
            return best;
        }
    }
}
