package me.abdiskiosk.minecraftaibuilder.common;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Makes the plugin's block textures ({@code block-textures.png} and {@code .txt}) from openly licensed resource packs:
 * {@code ./gradlew :common:blockTextures -Pclient=<client.jar> -Ppacks=<pack.zip>,<pack.zip>}. The packs have the pictures; the first
 * that has one wins. The client jar only says which texture each block uses, and which of a pack's pictures are
 * Mojang's own, which are left out, and what mean colour each has in the game. No picture of the client is ever written.
 */
final class TexturePack implements Closeable {

    /** The side of every texture kept here, in pixels. */
    private static final int SIZE = BlockTextures.SIZE;
    private static final String ASSETS = "assets/minecraft/";
    private static final Pattern MODEL = Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern PARENT = Pattern.compile("\"parent\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern TEXTURES = Pattern.compile("\"textures\"\\s*:\\s*\\{((?:[^{}]|\\{[^{}]*\\})*)\\}");
    private static final Pattern TEXTURE = Pattern.compile("\"([a-z0-9_]+)\"\\s*:\\s*(?:\\{[^{}]*?\"sprite\"\\s*:\\s*)?\"([^\"]+)\"");
    private static final String[] TOP = {"top", "up", "end", "all", "texture", "cross", "plant", "wall", "pane", "wool", "side", "particle"};
    private static final String[] SIDE = {"side", "north", "all", "texture", "cross", "plant", "wall", "pane", "wool", "front", "end", "particle"};
    private static final int GRASS = 0x91BD59, FOLIAGE = 0x77AB2F, SPRUCE = 0x619961, BIRCH = 0x80A755, WATER = 0x3F76E4;

    record Faces(int[] top, int[] side, int[] front, boolean cross) {
    }

    private final ZipFile zip;
    private final List<ZipFile> packs = new ArrayList<>();
    private final Map<String, Optional<Faces>> blocks = new ConcurrentHashMap<>();
    private final Map<String, Optional<int[]>> images = new ConcurrentHashMap<>();

    TexturePack(Path client, List<Path> packs) throws IOException {
        zip = new ZipFile(client.toFile());
        for (Path p : packs) this.packs.add(new ZipFile(p.toFile()));
    }

    @Override
    public void close() throws IOException {
        zip.close();
        for (ZipFile p : packs) p.close();
    }

    /** @param key a block, or {@code <door>#top} for a door's upper half */
    Faces faces(String key) {
        return blocks.computeIfAbsent(key, this::load).orElse(null);
    }

    private Optional<Faces> load(String key) {
        boolean upper = key.endsWith("#top");
        String type = upper ? key.substring(0, key.length() - 4) : key;
        for (String cloth : new String[]{"_bed", "_wall_banner", "_banner", "_shulker_box"}) {
            // Drawn by entity models, which are not here; the wool of the same colour is close.
            if (type.endsWith(cloth)) type = type.substring(0, type.length() - cloth.length()) + "_wool";
        }
        if (type.equals("water") || type.equals("lava")) {
            int[] still = image("block/" + type + "_still");
            return still == null ? Optional.empty() : Optional.of(new Faces(tint(still, type.equals("water") ? WATER : 0xFFFFFF), tint(still, type.equals("water") ? WATER : 0xFFFFFF), null, false));
        }
        String states = text("blockstates/" + type + ".json");
        if (states == null) return Optional.empty();
        List<String> models = new ArrayList<>();
        for (Matcher m = MODEL.matcher(states); m.find(); ) models.add(path(m.group(1)));
        if (models.isEmpty()) return Optional.empty();
        String model = models.contains("block/" + type) ? "block/" + type : models.get(0);
        if (type.endsWith("_door")) {
            for (String m : models) if (m.contains(upper ? "_top" : "_bottom")) model = m;
        }
        Map<String, String> textures = textures(model);
        int[] top = first(textures, TOP), side = first(textures, SIDE);
        if (top == null || side == null) return Optional.empty();
        int[] front = textures.containsKey("front") ? resolve(textures, "front") : null;
        int tint = tintOf(type);
        if (tint != 0) {
            top = tint(top, tint);
            side = type.equals("grass_block") ? over(side, tint(resolve(textures, "overlay"), tint)) : tint(side, tint);
        }
        if (type.contains("leaves")) {
            // Holes in leaves turn to noise at a few pixels a block, so they are filled like fast graphics do.
            top = fill(top, 0.6, 255);
            side = fill(side, 0.6, 255);
        } else if (type.contains("glass")) {
            top = pane(top);
            side = pane(side);
        }
        boolean cross = textures.containsKey("cross") || textures.containsKey("plant") || BlockTraits.plant(type);
        if (!cross && !BlockTraits.fullCube(type) && !type.matches(".*(door|pane|bars|ladder|vine|rail|torch|glass|lichen|_slab|_stairs)")) {
            // Lanterns, pots and the like have their parts laid out in one texture; its holes are not theirs.
            top = fill(top, 1, 255);
            side = fill(side, 1, 255);
        }
        return Optional.of(new Faces(top, side, front, cross));
    }

    private static int tintOf(String type) {
        return switch (type) {
            case "grass_block", "grass", "short_grass", "tall_grass", "fern", "large_fern", "sugar_cane", "bush" -> GRASS;
            case "spruce_leaves" -> SPRUCE;
            case "birch_leaves" -> BIRCH;
            case "oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "vine" -> FOLIAGE;
            case "potted_fern" -> GRASS;
            case "lily_pad" -> 0x208030;
            case "leaf_litter" -> 0x9A7A4A;
            default -> 0;
        };
    }

    private int[] first(Map<String, String> textures, String[] keys) {
        for (String key : keys) {
            int[] image = textures.containsKey(key) ? resolve(textures, key) : null;
            if (image != null) return image;
        }
        for (String key : textures.keySet()) {
            int[] image = resolve(textures, key);
            if (image != null) return image;
        }
        return null;
    }

    private int[] resolve(Map<String, String> textures, String key) {
        String value = textures.get(key);
        for (int i = 0; i < 8 && value != null && value.startsWith("#"); i++) value = textures.get(value.substring(1));
        return value == null || value.startsWith("#") ? null : image(path(value));
    }

    /** A model's texture variables, its parents' included. */
    private Map<String, String> textures(String model) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int depth = 0; depth < 12 && model != null; depth++) {
            String json = text("models/" + model + ".json");
            if (json == null) break;
            Matcher block = TEXTURES.matcher(json);
            if (block.find()) {
                for (Matcher m = TEXTURE.matcher(block.group(1)); m.find(); ) out.putIfAbsent(m.group(1), m.group(2));
            }
            Matcher parent = PARENT.matcher(json);
            model = parent.find() ? path(parent.group(1)) : null;
        }
        return out;
    }

    private static String path(String id) {
        return id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
    }

    private int[] image(String path) {
        return images.computeIfAbsent(path, p -> {
            String name = ASSETS + "textures/" + p + ".png";
            int[] original = read(zip, name);
            for (ZipFile pack : packs) {
                int[] image = read(pack, name);
                if (image != null && !Arrays.equals(image, original)) return Optional.of(original == null ? image : likeInGame(image, average(original)));
            }
            return Optional.empty();
        }).orElse(null);
    }

    /**
     * The picture with its mean colour moved to {@code mean}, the block's in the game. A pack's iron may be black and its
     * cherry brown, and an AI picks a palette by what it sees here. The pattern and most of its contrast stay.
     */
    static int[] likeInGame(int[] image, int mean) {
        if (mean < 0 || average(image) < 0) return image;
        int[] out = image.clone();
        for (int round = 0; round < 6; round++) { // again, as long as clamping at black or white moves the mean
            int now = average(out);
            if (now == mean) break;
            for (int i = 0; i < out.length; i++) {
                int p = out[i] & 0xFF000000;
                if (p == 0) continue;
                for (int shift = 0; shift <= 16; shift += 8) {
                    int v = ((out[i] >> shift) & 0xFF) + ((mean >> shift) & 0xFF) - ((now >> shift) & 0xFF);
                    p |= Math.max(0, Math.min(255, v)) << shift;
                }
                out[i] = p;
            }
        }
        return out;
    }

    private static int[] read(ZipFile from, String name) {
        ZipEntry entry = from.getEntry(name);
        if (entry == null) return null;
        try (InputStream in = from.getInputStream(entry)) {
            BufferedImage img = ImageIO.read(in);
            if (img == null) return null;
            int w = img.getWidth(), h = Math.min(img.getHeight(), w); // an animation's frames are stacked: the first
            int[] out = new int[SIZE * SIZE];
            for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
                int p = img.getRGB(x * w / SIZE, y * h / SIZE);
                out[y * SIZE + x] = (p >>> 24) == 0 ? 0 : p;
            }
            return out;
        } catch (IOException e) {
            return null;
        }
    }

    private String text(String name) {
        byte[] b = bytes(name);
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }

    private byte[] bytes(String name) {
        ZipEntry entry = zip.getEntry(ASSETS + name);
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toByteArray();
        } catch (IOException | IllegalStateException e) { // closed while a render was running
            return null;
        }
    }

    private static int[] tint(int[] image, int rgb) {
        if (image == null) return null;
        int[] out = new int[image.length];
        for (int i = 0; i < out.length; i++) {
            int p = image[i];
            out[i] = (p & 0xFF000000) | (((p >> 16) & 0xFF) * ((rgb >> 16) & 0xFF) / 255 << 16)
                    | (((p >> 8) & 0xFF) * ((rgb >> 8) & 0xFF) / 255 << 8) | ((p & 0xFF) * (rgb & 0xFF) / 255);
        }
        return out;
    }

    private static int[] over(int[] below, int[] above) {
        if (above == null) return below;
        int[] out = below.clone();
        for (int i = 0; i < out.length; i++) if ((above[i] >>> 24) > 127) out[i] = above[i];
        return out;
    }

    private static int[] fill(int[] image, double shade, int alpha) {
        int mean = average(image);
        int hole = (alpha << 24) | ((int) (((mean >> 16) & 0xFF) * shade) << 16) | ((int) (((mean >> 8) & 0xFF) * shade) << 8) | (int) ((mean & 0xFF) * shade);
        int[] out = image.clone();
        for (int i = 0; i < out.length; i++) if ((out[i] >>> 24) < 128) out[i] = hole;
        return out;
    }

    /** Clear glass is an empty texture with a rim, which would read as a hole in the wall; give it a faint body. */
    private static int[] pane(int[] image) {
        int[] out = image.clone();
        for (int i = 0; i < out.length; i++) if ((out[i] >>> 24) < 40) out[i] = 0x90B8D8E4;
        return out;
    }

    /** Mean colour of a texture's visible pixels, or -1 when it has none. */
    private static int average(int[] image) {
        long r = 0, g = 0, b = 0, n = 0;
        for (int p : image) {
            int a = p >>> 24;
            r += (long) ((p >> 16) & 0xFF) * a;
            g += (long) ((p >> 8) & 0xFF) * a;
            b += (long) (p & 0xFF) * a;
            n += a;
        }
        return n == 0 ? -1 : (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    }

    /** Names of every block the client knows. */
    List<String> types() {
        return zip.stream().map(ZipEntry::getName).filter(n -> n.startsWith(ASSETS + "blockstates/") && n.endsWith(".json"))
                .map(n -> n.substring((ASSETS + "blockstates/").length(), n.length() - 5)).sorted().toList();
    }

    /** Names blocks had before they were renamed, which older servers still use. */
    private static final Map<String, String> RENAMED = Map.of("grass", "short_grass", "grass_path", "dirt_path", "chain", "iron_chain");
    private static final int COLUMNS = 32;

    public static void main(String[] args) throws IOException {
        List<int[]> tiles = new ArrayList<>();
        Map<String, Integer> index = new LinkedHashMap<>();
        StringBuilder out = new StringBuilder("# Made by TexturePack; do not edit. Block, mean colour, and its tiles in block-textures.png: top, side, front; x = crossed planes.\n");
        List<String> without = new ArrayList<>();
        try (TexturePack t = new TexturePack(Path.of(args[0]), Arrays.stream(args[1].split(",")).map(Path::of).toList())) {
            List<String> keys = new ArrayList<>();
            for (String type : t.types()) {
                keys.add(type);
                if (type.endsWith("_door")) keys.add(type + "#top");
            }
            keys.addAll(new TreeMap<>(RENAMED).keySet());
            for (String key : keys) {
                Faces f = t.faces(RENAMED.getOrDefault(key, key));
                if (f == null) {
                    without.add(key);
                    out.append(key).append(" -\n");
                    continue;
                }
                boolean ground = key.matches("grass_block|podzol|mycelium|dirt_path|grass_path|farmland|crimson_nylium|warped_nylium");
                out.append(key).append(String.format(" %06x", average(ground ? f.top() : f.side()) & 0xFFFFFF));
                for (int[] face : new int[][]{f.top(), f.side(), f.front()}) {
                    if (face == null) continue;
                    out.append(' ').append(index.computeIfAbsent(Arrays.toString(face), k -> {
                        tiles.add(face);
                        return tiles.size() - 1;
                    }));
                }
                out.append(f.cross() ? " x\n" : "\n");
            }
        }
        BufferedImage atlas = new BufferedImage(COLUMNS * SIZE, (tiles.size() + COLUMNS - 1) / COLUMNS * SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < tiles.size(); i++) atlas.setRGB(i % COLUMNS * SIZE, i / COLUMNS * SIZE, SIZE, SIZE, tiles.get(i), 0, SIZE);
        Path dir = Path.of(args[2]);
        ImageIO.write(atlas, "png", dir.resolve("block-textures.png").toFile());
        Files.writeString(dir.resolve("block-textures.txt"), out.toString());
        System.out.println(tiles.size() + " tiles; no texture for " + without.size() + ": " + String.join(" ", without));
    }
}
