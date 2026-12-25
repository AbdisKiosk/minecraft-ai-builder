package me.abdiskiosk.minecraftaibuilder.common;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * Small pictures of single blocks with their {@link BlockTextures}, drawn once per picture and then copied into place.
 * One instance serves one render: the pictures depend on its scale and camera.
 */
final class Sprites {

    /** Depth shading comes in this many steps, so far blocks share pictures too. */
    static final int SHADES = 12;

    private final int a;
    private final IsoRenderer.Corner corner;
    private final Map<String, BufferedImage> cache = new HashMap<>();

    /** @param a the block size in pixels, as {@link IsoRenderer} uses it for the view */
    Sprites(int a, IsoRenderer.Corner corner) {
        this.a = a;
        this.corner = corner;
    }

    /** The block seen from the isometric camera, its left edge at the cell's and its top at the cell's; null without textures. */
    BufferedImage iso(String state, java.util.List<double[]> parts) {
        return cache.computeIfAbsent(state, s -> {
            BlockTextures.Faces f = BlockTextures.faces(s);
            if (f == null) return EMPTY;
            int half = a / 2;
            BufferedImage img = new BufferedImage(2 * a + 1, 2 * half + a + 1, BufferedImage.TYPE_INT_ARGB);
            if (f.cross()) {
                for (int y = 0; y < a; y++) for (int x = 0; x < a; x++) plot(img, half + x, half + y, sample(f.side(), (x + 0.5) / a, (y + 0.5) / a), 1);
                return img;
            }
            for (double[] b : parts) isoBox(img, s, f, b);
            return img;
        });
    }

    static final BufferedImage EMPTY = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);

    private void isoBox(BufferedImage img, String state, BlockTextures.Faces f, double[] b) {
        int half = a / 2;
        String left = switch (corner) { case SW -> "west"; case NW -> "north"; case NE -> "east"; default -> "south"; };
        String right = switch (corner) { case SW -> "south"; case NW -> "west"; case NE -> "north"; default -> "east"; };
        for (int py = 0; py < img.getHeight(); py++) {
            for (int px = 0; px < img.getWidth(); px++) {
                double X = (px + 0.5 - a) / a, Y = py + 0.5;
                // Top: X = u - v, Y = (u + v) * half + (1 - y1) * a
                double sum = (Y - (1 - b[4]) * a) / Math.max(1, half), u = (sum + X) / 2, v = (sum - X) / 2;
                if (u >= b[0] && u < b[3] && v >= b[2] && v < b[5]) {
                    double x = switch (corner) { case SW -> 1 - v; case NW -> 1 - u; case NE -> v; default -> u; };
                    double z = switch (corner) { case SW -> u; case NW -> 1 - v; case NE -> 1 - u; default -> v; };
                    plot(img, px, py, face(state, f, "up", x, z), 1);
                    continue;
                }
                // Left face, at v = v1, and right face, at u = u1.
                u = X + b[5];
                double y = 1 - (Y - (u + b[5]) * half) / a;
                if (u >= b[0] && u < b[3] && y > b[1] && y <= b[4]) {
                    plot(img, px, py, face(state, f, left, u, 1 - y), 0.8);
                    continue;
                }
                v = b[3] - X;
                y = 1 - (Y - (b[3] + v) * half) / a;
                if (v >= b[2] && v < b[5] && y > b[1] && y <= b[4]) plot(img, px, py, face(state, f, right, 1 - v, 1 - y), 0.62);
            }
        }
    }

    /**
     * The block seen straight from {@code dir} (or from above, {@code up}), as wide as its cell.
     *
     * @param parts boxes as {@code [h0, y0, h1, y1]}: left to right and bottom to top as seen
     * @param depth 0 for the nearest blocks to 1 for the furthest, which are darkest
     */
    BufferedImage flat(String state, String dir, java.util.List<double[]> parts, double depth) {
        int step = (int) Math.round(depth * (SHADES - 1));
        return cache.computeIfAbsent(state + "|" + step, k -> {
            BlockTextures.Faces f = BlockTextures.faces(state);
            if (f == null) return EMPTY;
            double shade = 1 - 0.55 * step / (SHADES - 1);
            BufferedImage img = new BufferedImage(a, a, BufferedImage.TYPE_INT_ARGB);
            for (int py = 0; py < a; py++) {
                for (int px = 0; px < a; px++) {
                    double s = (px + 0.5) / a, t = (py + 0.5) / a;
                    boolean hit = f.cross();
                    // At least one pixel of a thin part shows.
                    for (double[] b : parts) hit |= s + 0.5 / a > b[0] && s - 0.5 / a < b[2] && 1 - t + 0.5 / a > b[1] && 1 - t - 0.5 / a < b[3];
                    if (hit) plot(img, px, py, f.cross() ? sample(f.side(), s, t) : face(state, f, dir, s, t), shade);
                }
            }
            return img;
        });
    }

    /** The texture pixel of one face; {@code s} from its left and {@code t} from its top, as seen from outside. */
    private int face(String state, BlockTextures.Faces f, String dir, double s, double t) {
        boolean up = dir.equals("up"), eastWest = dir.equals("east") || dir.equals("west");
        if (state.contains("axis=x")) return eastWest ? sample(f.top(), s, t) : sample(f.side(), t, s);
        if (state.contains("axis=z")) return up ? sample(f.side(), s, t) : eastWest ? sample(f.side(), t, s) : sample(f.top(), s, t);
        if (f.front() != null && state.contains("facing=" + dir)) return sample(f.front(), s, t);
        return sample(up ? f.top() : f.side(), s, t);
    }

    /** One pixel of a texture, averaged over about what a pixel of the picture covers. */
    private int sample(int[] image, double s, double t) {
        int n = BlockTextures.SIZE, block = a >= 12 ? 1 : a >= 6 ? 2 : 4;
        int x0 = clamp((int) (s * n)) / block * block, y0 = clamp((int) (t * n)) / block * block;
        if (block == 1) return image[y0 * n + x0];
        int r = 0, g = 0, b = 0, alpha = 0;
        for (int y = y0; y < y0 + block; y++) {
            for (int x = x0; x < x0 + block; x++) {
                int p = image[y * n + x], w = p >>> 24;
                alpha += w;
                r += ((p >> 16) & 0xFF) * w;
                g += ((p >> 8) & 0xFF) * w;
                b += (p & 0xFF) * w;
            }
        }
        return alpha == 0 ? 0 : (alpha / (block * block)) << 24 | (r / alpha) << 16 | (g / alpha) << 8 | (b / alpha);
    }

    private static int clamp(int i) {
        return Math.max(0, Math.min(BlockTextures.SIZE - 1, i));
    }

    private static void plot(BufferedImage img, int x, int y, int argb, double shade) {
        if ((argb >>> 24) < 24 || x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) return;
        int out = (argb & 0xFF000000) | (int) (((argb >> 16) & 0xFF) * shade) << 16 | (int) (((argb >> 8) & 0xFF) * shade) << 8 | (int) ((argb & 0xFF) * shade);
        if ((argb >>> 24) >= 250) out |= 0xFF000000;
        img.setRGB(x, y, out);
    }
}
