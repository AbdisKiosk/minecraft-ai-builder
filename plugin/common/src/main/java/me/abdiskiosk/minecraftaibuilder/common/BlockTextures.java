package me.abdiskiosk.minecraftaibuilder.common;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Block textures for the renderer, and one mean colour per block. They are Pixel Perfection's, an openly licensed
 * resource pack (CC BY-SA 4.0, see {@code TEXTURES-LICENSE.txt} beside them), and ship with the plugin; Minecraft's own
 * are neither shipped nor fetched. {@code TexturePack} in the tests makes the files.
 *
 * <p>Tints, such as the green of grass, are already in the pictures. Shapes are {@link BlockShape}'s.
 */
public final class BlockTextures {

    /** The side of every texture, in pixels. */
    public static final int SIZE = 16;

    /**
     * ARGB textures of one block, {@link #SIZE} by {@link #SIZE}, row by row.
     *
     * @param front the face a furnace or barrel shows its {@code facing} side with, or null
     * @param cross a plant: two crossed planes, drawn as a cut-out facing the camera
     */
    public record Faces(int[] top, int[] side, int[] front, boolean cross) {
    }

    private static final Map<String, Faces> FACES = new HashMap<>();
    /** Mean colours; null for a block that Minecraft has and the pack does not. */
    private static final Map<String, Integer> COLORS = new HashMap<>();

    static {
        try (InputStream png = open("block-textures.png");
             BufferedReader index = new BufferedReader(new InputStreamReader(open("block-textures.txt"), StandardCharsets.UTF_8))) {
            BufferedImage atlas = ImageIO.read(png);
            int columns = atlas.getWidth() / SIZE;
            Map<Integer, int[]> tiles = new HashMap<>(); // blocks share many
            for (String line; (line = index.readLine()) != null; ) {
                if (line.startsWith("#")) continue;
                String[] p = line.split(" ");
                COLORS.put(p[0], p[1].equals("-") ? null : Integer.valueOf(p[1], 16));
                if (p.length < 4) continue;
                boolean cross = p[p.length - 1].equals("x");
                int[][] faces = new int[3][];
                for (int i = 2; i < p.length - (cross ? 1 : 0); i++) {
                    faces[i - 2] = tiles.computeIfAbsent(Integer.valueOf(p[i]),
                            t -> atlas.getRGB(t % columns * SIZE, t / columns * SIZE, SIZE, SIZE, null, 0, SIZE));
                }
                FACES.put(p[0], new Faces(faces[0], faces[1], faces[2], cross));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private BlockTextures() {
    }

    private static InputStream open(String name) throws IOException {
        InputStream in = BlockTextures.class.getResourceAsStream(name);
        if (in == null) throw new IOException(name + " is missing from the jar");
        return in;
    }

    /** The textures of a state, or null when the pack has none for it. */
    public static Faces faces(String state) {
        String type = RegionCodec.stripProperties(state);
        // The one property that changes a texture and not only its place.
        return FACES.get(type.endsWith("_door") && state.contains("half=upper") ? type + "#top" : type);
    }

    /** The mean colour of a block's texture, or null when the pack has none for it. */
    static Integer color(String type) {
        return COLORS.get(type);
    }

    /** Whether a current Minecraft has a block of this name. */
    public static boolean known(String type) {
        return COLORS.containsKey(type);
    }
}
