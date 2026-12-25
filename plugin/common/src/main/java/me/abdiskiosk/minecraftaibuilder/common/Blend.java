package me.abdiskiosk.minecraftaibuilder.common;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Block mixes that look worn or weathered rather than sprinkled, which is all WorldEdit's weighted patterns can do:
 * <ul>
 * <li>{@code noise:70%stone_bricks,20%cracked_stone_bricks,10%mossy_stone_bricks}: the same shares, in patches a few
 * blocks across. Neighbours in the list lie next to each other.</li>
 * <li>{@code gradient:cobblestone,stone_bricks,smooth_stone}: from the bottom of the op's box to its top, dithered.
 * Its range is written into the pattern ({@code gradient@64..70:}) when the op is made, so an op that is split into
 * layers keeps one gradient.</li>
 * </ul>
 * A position always gets the same block, so the pieces of an op and a repeated call agree.
 */
public final class Blend {

    private static final Pattern FORM = Pattern.compile("^(noise|gradient)(?:@(-?\\d+)\\.\\.(-?\\d+))?:(.+)$", Pattern.DOTALL);
    /** Blocks per noise cell: patches are about this wide. */
    private static final double SCALE = 3.0;
    /** The noise values of a large sample, sorted: turns a noise value into its rank, so shares come out as asked. */
    private static final double[] RANKS = ranks();

    private final List<String> states;
    /** Upper end of each state's share, 0..1; null for a gradient. */
    private final double[] until;
    private final boolean gradient, clustered;
    private final int y0, y1;

    private Blend(List<String> states, double[] until, boolean gradient, boolean clustered, int y0, int y1) {
        this.states = states;
        this.until = until;
        this.gradient = gradient;
        this.clustered = clustered;
        this.y0 = y0;
        this.y1 = y1;
    }

    /** Whether {@code pattern} is one of the forms above, which WorldEdit's own parser does not know. */
    public static boolean is(String pattern) {
        return pattern != null && (pattern.startsWith("noise:") || pattern.startsWith("gradient:") || pattern.startsWith("gradient@"));
    }

    /** The plain weighted list inside a blend, for checking its blocks; any other pattern as it is. */
    public static String blocks(String pattern) {
        if (!is(pattern)) return pattern;
        Matcher m = FORM.matcher(pattern);
        if (!m.matches()) throw new EditException("bad pattern '" + pattern + "'; use noise:70%a,30%b or gradient:bottom,middle,top");
        return m.group(4);
    }

    /** {@code pattern} with a gradient's range set to {@code box}, unless it has one. */
    static String within(String pattern, Box box) {
        if (pattern == null || !pattern.startsWith("gradient:")) return pattern;
        return "gradient@" + box.min().y() + ".." + box.max().y() + pattern.substring("gradient".length());
    }

    /** Parses a blend, or a plain weighted list of blocks, which is then mixed block by block. */
    public static Blend of(String pattern) {
        boolean gradient = false, clustered = false;
        int y0 = 0, y1 = 0;
        String list = pattern;
        if (is(pattern)) {
            list = blocks(pattern);
            Matcher m = FORM.matcher(pattern);
            m.matches();
            gradient = m.group(1).equals("gradient");
            clustered = !gradient;
            if (m.group(2) != null) {
                y0 = Integer.parseInt(m.group(2));
                y1 = Integer.parseInt(m.group(3));
            }
        }
        List<String> states = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        for (BlockSyntax.Token t : BlockSyntax.tokens(list)) {
            if (!t.plainBlock()) throw new EditException("'" + t.body() + "' cannot be used in '" + pattern + "'; name blocks");
            states.add(t.body());
            weights.add(t.prefix().endsWith("%") ? Double.parseDouble(t.prefix().substring(0, t.prefix().length() - 1)) : 1.0);
        }
        if (states.isEmpty()) throw new EditException("pattern '" + pattern + "' names no blocks");
        double total = weights.stream().mapToDouble(Double::doubleValue).sum(), sum = 0;
        if (total <= 0) throw new EditException("pattern '" + pattern + "' has no weight");
        double[] until = new double[states.size()];
        for (int i = 0; i < until.length; i++) until[i] = (sum += weights.get(i)) / total;
        return new Blend(states, until, gradient, clustered, y0, y1);
    }

    public List<String> states() {
        return states;
    }

    public String at(int x, int y, int z) {
        return states.get(index(x, y, z));
    }

    /** Which of {@link #states} goes at a position. */
    public int index(int x, int y, int z) {
        int n = states.size();
        if (n == 1) return 0;
        double white = hash(x, y, z, 7);
        if (gradient) {
            double height = y1 <= y0 ? 0.5 : (y - y0) / (double) (y1 - y0);
            double wobble = (rank(noise(x, y, z)) - 0.5) * 0.7 + (white - 0.5) * 0.5;
            return (int) Math.max(0, Math.min(n - 1, Math.round(height * (n - 1) + wobble * (n > 2 ? 1 : 0.6))));
        }
        // A little white noise frays the edges of the patches.
        double v = clustered ? Math.max(0, Math.min(0.999999, rank(noise(x, y, z)) + (white - 0.5) * 0.08)) : white;
        for (int i = 0; i < n; i++) {
            if (v < until[i]) return i;
        }
        return n - 1;
    }

    /** Smooth 0..1 noise with features a few blocks across. */
    static double noise(int x, int y, int z) {
        double fx = x / SCALE, fy = y / SCALE, fz = z / SCALE;
        int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy), iz = (int) Math.floor(fz);
        double tx = ease(fx - ix), ty = ease(fy - iy), tz = ease(fz - iz), out = 0;
        for (int c = 0; c < 8; c++) {
            int dx = c & 1, dy = (c >> 1) & 1, dz = c >> 2;
            out += hash(ix + dx, iy + dy, iz + dz, 3) * (dx == 1 ? tx : 1 - tx) * (dy == 1 ? ty : 1 - ty) * (dz == 1 ? tz : 1 - tz);
        }
        return out;
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double[] ranks() {
        double[] out = new double[20 * 20 * 20];
        int i = 0;
        for (int x = 0; x < 20; x++) for (int y = 0; y < 20; y++) for (int z = 0; z < 20; z++) out[i++] = noise(x * 5, y * 5 + 1, z * 5 + 2);
        Arrays.sort(out);
        return out;
    }

    private static double rank(double v) {
        int i = Arrays.binarySearch(RANKS, v);
        return (i < 0 ? -i - 1 : i) / (double) RANKS.length;
    }

    /** An even 0..1 value that depends only on its arguments. */
    public static double hash(int x, int y, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L ^ salt * 0xD6E8FEB86659FD93L;
        h = (h ^ (h >>> 32)) * 0xD6E8FEB86659FD93L;
        h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
        return ((h ^ (h >>> 32)) >>> 11) * 0x1.0p-53;
    }
}
