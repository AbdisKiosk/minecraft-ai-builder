package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Blend;
import me.abdiskiosk.minecraftaibuilder.common.BlockSyntax;
import me.abdiskiosk.minecraftaibuilder.common.BlockState;
import me.abdiskiosk.minecraftaibuilder.common.EditException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Building styles: which block plays each part, and the proportions that go with it. Every part lists alternatives,
 * best first, and a server gets the first one it has all blocks of, so a style also works on 1.8.
 */
public final class Styles {

    /** The parts a style gives a block for, as the {@code roles} argument and starter assets name them. */
    public static final List<String> ROLES = List.of("base", "wall", "frame", "trim", "trim_stairs", "trim_slab", "fence", "floor",
            "roof", "roof_trim", "window", "shutter", "door", "light", "path", "accent");

    /**
     * @param about    one line for the guide
     * @param roles    part to block or pattern, resolved for the server
     * @param bay      blocks from one pillar to the next
     * @param pillars  the frame stands out one block from the wall
     * @param big      windows fill their bay from floor to ceiling
     * @param shutters shutters beside the windows
     * @param roofKind gable, hip, gambrel or flat
     * @param pitch    shallow, normal or steep
     */
    public record Style(String name, String about, Map<String, String> roles, int bay, boolean pillars, boolean big,
                        boolean shutters, String roofKind, String pitch, int overhang) {

        public String role(String role) {
            String block = roles.get(role);
            if (block == null) throw new EditException("unknown role '" + role + "'; roles: " + String.join(", ", ROLES));
            return block;
        }

        /** One block of a part, for places that need a block rather than a mix. */
        String block(String role) {
            return Blend.of(role(role)).states().get(0);
        }

        /** This style with some parts swapped, as {@code {"wall": "bricks"}}. */
        public Style with(Map<String, String> changes) {
            if (changes.isEmpty()) return this;
            Map<String, String> out = new LinkedHashMap<>(roles);
            changes.forEach((role, block) -> {
                role(role);
                out.put(role, block);
            });
            return new Style(name, about, out, bay, pillars, big, shutters, roofKind, pitch, overhang);
        }
    }

    private record Def(String name, String about, String shape, String roles) {
    }

    // Shape: bay, then the words that apply. Roles: role=alternative|alternative; what is left out comes from COMMON.
    private static final String COMMON = "window=glass_pane; light=lantern|torch; path=noise:60%dirt_path,25%gravel,15%coarse_dirt|noise:70%gravel,30%coarse_dirt;"
            + "accent=bricks";
    private static final List<Def> DEFS = List.of(
            new Def("medieval", "white plaster between dark timber on a stone base, steep dark roof", "5 pillars shutters gable steep 1",
                    "base=noise:60%cobblestone,25%stone_bricks,15%mossy_cobblestone; wall=noise:75%smooth_quartz,25%calcite|quartz_block;"
                            + "frame=dark_oak_log; trim=spruce_planks; trim_stairs=spruce_stairs; trim_slab=spruce_slab; fence=spruce_fence; floor=spruce_planks;"
                            + "roof=dark_oak_stairs; roof_trim=spruce_stairs; shutter=spruce_trapdoor|oak_trapdoor; door=spruce_door"),
            new Def("cottage", "warm oak and cobblestone, small and cosy, flowers around it", "4 pillars shutters gable normal 1",
                    "base=noise:70%cobblestone,30%mossy_cobblestone; wall=oak_planks; frame=spruce_log; trim=spruce_planks; trim_stairs=spruce_stairs;"
                            + "trim_slab=spruce_slab; fence=oak_fence; floor=birch_planks; roof=brick_stairs; roof_trim=spruce_stairs;"
                            + "shutter=spruce_trapdoor|oak_trapdoor; door=oak_door"),
            new Def("nordic", "red timber walls with pale corners and a slate roof", "4 pillars gable normal 1",
                    "base=noise:70%stone_bricks,30%andesite; wall=mangrove_planks|red_terracotta; frame=stripped_birch_log|birch_log; trim=birch_planks;"
                            + "trim_stairs=birch_stairs; trim_slab=birch_slab; fence=birch_fence; floor=spruce_planks; roof=deepslate_tile_stairs|stone_brick_stairs;"
                            + "roof_trim=birch_stairs; shutter=birch_trapdoor|oak_trapdoor; door=birch_door"),
            new Def("modern", "white volumes, floor-to-ceiling glass, dark wood accents, flat roof", "6 big flat normal 1",
                    "base=gray_concrete|gray_terracotta; wall=white_concrete|quartz_block; frame=light_gray_concrete|stone; trim=dark_oak_planks;"
                            + "trim_stairs=dark_oak_stairs; trim_slab=dark_oak_slab; fence=dark_oak_fence; floor=smooth_stone|birch_planks; roof=smooth_quartz_stairs|quartz_stairs;"
                            + "roof_trim=dark_oak_stairs; window=gray_stained_glass_pane; shutter=dark_oak_trapdoor|oak_trapdoor; door=dark_oak_door; light=sea_lantern;"
                            + "path=noise:70%smooth_stone,30%andesite|stone; accent=dark_oak_planks"),
            new Def("japanese", "paper windows in dark timber under a wide low hip roof", "3 pillars hip normal 2",
                    "base=noise:70%stone_bricks,30%andesite; wall=smooth_quartz|quartz_block; frame=dark_oak_log; trim=dark_oak_planks; trim_stairs=dark_oak_stairs;"
                            + "trim_slab=dark_oak_slab; fence=dark_oak_fence; floor=bamboo_planks|birch_planks; roof=deepslate_tile_stairs|nether_brick_stairs;"
                            + "roof_trim=dark_oak_stairs; window=white_stained_glass_pane; shutter=dark_oak_trapdoor|oak_trapdoor; door=dark_oak_door;"
                            + "path=noise:60%gravel,40%andesite; accent=red_concrete|red_terracotta"),
            new Def("industrial", "brick between stone piers, tall windows, low roof", "5 pillars big gable shallow 0",
                    "base=noise:70%stone_bricks,30%cracked_stone_bricks; wall=noise:75%bricks,25%granite; frame=polished_andesite; trim=stone_bricks;"
                            + "trim_stairs=stone_brick_stairs; trim_slab=stone_brick_slab; fence=iron_bars; floor=polished_andesite; roof=stone_brick_stairs;"
                            + "roof_trim=stone_brick_stairs; window=glass_pane; shutter=iron_trapdoor; door=spruce_door; path=noise:70%stone,30%gravel; accent=bricks"),
            new Def("gothic", "dark stone, tall narrow bays, very steep roof", "4 pillars gable steep 1",
                    "base=noise:70%deepslate_bricks,30%cracked_deepslate_bricks|cobblestone; wall=noise:70%stone_bricks,20%cracked_stone_bricks,10%mossy_stone_bricks;"
                            + "frame=polished_andesite; trim=polished_blackstone_bricks|nether_bricks; trim_stairs=polished_blackstone_brick_stairs|nether_brick_stairs;"
                            + "trim_slab=polished_blackstone_brick_slab|nether_brick_slab; fence=iron_bars; floor=dark_oak_planks; roof=deepslate_tile_stairs|nether_brick_stairs;"
                            + "roof_trim=polished_blackstone_brick_stairs|nether_brick_stairs; window=purple_stained_glass_pane; shutter=dark_oak_trapdoor|oak_trapdoor;"
                            + "door=dark_oak_door; light=soul_lantern|torch; path=noise:70%cobblestone,30%gravel; accent=polished_blackstone|coal_block"),
            new Def("desert", "sandstone blocks with small openings and flat roofs", "5 shutters flat normal 0",
                    "base=noise:70%cut_sandstone,30%sandstone|sandstone; wall=noise:75%smooth_sandstone,25%sandstone|sandstone; frame=cut_sandstone|smooth_sandstone|sandstone;"
                            + "trim=acacia_planks; trim_stairs=acacia_stairs; trim_slab=acacia_slab; fence=acacia_fence; floor=noise:70%smooth_sandstone,30%sandstone|sandstone;"
                            + "roof=smooth_sandstone_stairs|sandstone_stairs; roof_trim=acacia_stairs; shutter=acacia_trapdoor|oak_trapdoor; door=acacia_door;"
                            + "path=noise:70%sandstone,30%sand; accent=orange_terracotta"),
            new Def("mediterranean", "white walls, blue shutters, low terracotta roof", "5 shutters gable shallow 1",
                    "base=noise:70%sandstone,30%smooth_sandstone|sandstone; wall=noise:80%white_concrete,20%smooth_quartz|quartz_block; frame=smooth_sandstone|sandstone;"
                            + "trim=stripped_oak_wood|oak_planks; trim_stairs=oak_stairs; trim_slab=oak_slab; fence=oak_fence; floor=terracotta; roof=brick_stairs;"
                            + "roof_trim=brick_stairs; shutter=warped_trapdoor|oak_trapdoor; door=warped_door|oak_door; path=noise:70%sandstone,30%gravel; accent=blue_terracotta"),
            new Def("victorian", "red brick, white trim, steep slate roof with dormers", "5 pillars gable steep 1",
                    "base=noise:70%stone_bricks,30%polished_andesite; wall=noise:85%bricks,15%granite; frame=quartz_pillar|quartz_block; trim=quartz_block; trim_stairs=quartz_stairs;"
                            + "trim_slab=quartz_slab; fence=iron_bars; floor=dark_oak_planks; roof=deepslate_tile_stairs|stone_brick_stairs; roof_trim=quartz_stairs;"
                            + "shutter=dark_oak_trapdoor|oak_trapdoor; door=dark_oak_door; path=noise:70%stone_bricks,30%andesite; accent=stone_bricks"));

    private Styles() {
    }

    public static List<String> names() {
        return DEFS.stream().map(Def::name).toList();
    }

    /** One line per style, for the guide. */
    public static List<String> about() {
        return DEFS.stream().map(d -> d.name + ": " + d.about).toList();
    }

    /** @param valid whether the server has a block, by name */
    public static Style get(String name, Predicate<String> valid) {
        Def def = DEFS.stream().filter(d -> d.name.equals(name)).findFirst()
                .orElseThrow(() -> new EditException("unknown style '" + name + "'; styles: " + String.join(", ", names())));
        Map<String, List<String>> options = new LinkedHashMap<>();
        for (String source : new String[]{COMMON, def.roles}) {
            for (String part : source.split(";")) {
                int eq = part.indexOf('=');
                if (eq > 0) options.put(part.substring(0, eq).trim(), List.of(part.substring(eq + 1).trim().split("\\|")));
            }
        }
        Map<String, String> roles = new LinkedHashMap<>();
        for (String role : ROLES) roles.put(role, first(options.get(role), valid));
        List<String> shape = new ArrayList<>(List.of(def.shape.split(" ")));
        int n = shape.size();
        return new Style(def.name, def.about, roles, Integer.parseInt(shape.get(0)), shape.contains("pillars"), shape.contains("big"),
                shape.contains("shutters"), shape.get(n - 3), shape.get(n - 2), Integer.parseInt(shape.get(n - 1)));
    }

    /** The first alternative the server has every block of; the last one when it has none, which then fails with its name. */
    static String first(List<String> alternatives, Predicate<String> valid) {
        for (String a : alternatives) if (known(a, valid)) return a;
        return alternatives.get(alternatives.size() - 1);
    }

    static boolean known(String pattern, Predicate<String> valid) {
        for (BlockSyntax.Token t : BlockSyntax.tokens(Blend.blocks(pattern))) {
            if (!valid.test(BlockState.parse(t.body()).type())) return false;
        }
        return true;
    }

    /** The full block that goes with a stair, for filling behind it: spruce_stairs → spruce_planks. */
    static String fullBlock(String stairs, Predicate<String> valid) {
        String name = BlockState.parse(stairs).type();
        String stem = name.endsWith("_stairs") ? name.substring(0, name.length() - "_stairs".length()) : name;
        return first(List.of(stem + "_planks", stem + "s", stem + "_block", stem), valid);
    }

    static String slab(String stairs) {
        String name = BlockState.parse(stairs).type();
        return name.endsWith("_stairs") ? name.substring(0, name.length() - "stairs".length()) + "slab" : name;
    }
}
