package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Anchor;
import me.abdiskiosk.minecraftaibuilder.common.BlockTraits;
import me.abdiskiosk.minecraftaibuilder.common.Blueprint;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Halves;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Pieces every server has from the start: windows, doors, lamps, stalls. Each is written once with a style's parts for
 * blocks, so it exists in every one of the {@link Styles}. They paste by name like library assets, with an anchor (in
 * the wall, or on the ground) and facing south as written; the server's and the user's own pieces of a name come first.
 */
public final class StarterAssets {

    /** Name, what it is, then parts: {@code x,y,z state} or {@code x,y,z:x,y,z state}, the anchor at 0,0,0. */
    private static final String[][] PIECES = {
            {"window_shutters", "1x2 window, sill, shutters; anchor = lower pane, in the wall",
                    "0,0,0:0,1,0 {window}; 0,-1,1 {trim_stairs}[facing=north,half=top]; -1,0,1:-1,1,1 {shutter}[facing=south,open=true]; 1,0,1:1,1,1 {shutter}[facing=south,open=true]; 0,2,1 {trim_slab}[type=bottom]"},
            {"window_wide", "3x2 window with a planted sill; anchor = lower middle pane",
                    "-1,0,0:1,1,0 {window}; -1,-1,1:1,-1,1 {trim_stairs}[facing=north,half=top]; -2,0,1:-2,1,1 {shutter}[facing=south,open=true]; 2,0,1:2,1,1 {shutter}[facing=south,open=true]; -1,2,1:1,2,1 {trim_slab}[type=bottom]"},
            {"window_tall", "1x3 window in a raised frame; anchor = lowest pane",
                    "0,0,0:0,2,0 {window}; -1,-1,1:-1,3,1 {frame}; 1,-1,1:1,3,1 {frame}; 0,-1,1 {trim_stairs}[facing=north,half=top]; 0,3,1 {trim_stairs}[facing=north]"},
            {"window_flowers", "1x2 window with a flower box; anchor = lower pane",
                    "0,0,0:0,1,0 {window}; -1,-1,1:1,-1,1 grass_block; 0,-1,2 {shutter}[facing=south,open=true]; -1,-1,2 {shutter}[facing=south,open=true]; 1,-1,2 {shutter}[facing=south,open=true]; -1,0,1 poppy; 0,0,1 allium; 1,0,1 oxeye_daisy"},
            {"bay_window", "window that stands out 1 from the wall, 3 wide; anchor = lower middle, in the wall",
                    "-1,0,0:1,1,0 air; -1,-1,1:1,-1,1 {trim}; -1,-2,1:1,-2,1 {trim_stairs}[facing=north,half=top]; -1,0,1:1,1,1 {window}; -1,2,1:1,2,1 {roof}[facing=north]"},
            {"door_awning", "door with awning, lamps and step; anchor = lower door block, in the wall",
                    "0,0,0 {door}[facing=north,half=lower]; 0,1,0 {door}[facing=north,half=upper]; -1,3,1:1,3,1 {roof}[facing=north]; -1,2,1 {trim_stairs}[facing=north,half=top]; 1,2,1 {trim_stairs}[facing=north,half=top]; -1,-1,1:1,-1,1 {trim}; 0,-1,2 {trim_stairs}[facing=north]"},
            {"door_double", "double door in a raised frame; anchor = lower left door block",
                    "0,0,0 {door}[facing=north,half=lower,hinge=left]; 0,1,0 {door}[facing=north,half=upper,hinge=left]; 1,0,0 {door}[facing=north,half=lower,hinge=right]; 1,1,0 {door}[facing=north,half=upper,hinge=right];"
                            + "-1,0,1:-1,2,1 {frame}; 2,0,1:2,2,1 {frame}; -1,3,1:2,3,1 {trim}; 0,2,0:1,2,0 {window}; -1,-1,1:2,-1,1 {trim}; 0,-1,2:1,-1,2 {trim_stairs}[facing=north]"},
            {"porch", "roofed porch 5 wide, 3 deep, open front; anchor = wall block at door height, at its middle",
                    "-2,-1,1:2,-1,3 {trim}; -2,0,3:-2,2,3 {fence}; 2,0,3:2,2,3 {fence}; -1,0,3 {fence}; 1,0,3 {fence}; -2,0,1:-2,0,2 {fence}; 2,0,1:2,0,2 {fence}; -2,3,3:2,3,3 {roof}[facing=north]; -2,3,1:2,3,2 {trim}; -2,4,2:2,4,2 {roof}[facing=north]; -2,4,1:2,4,1 {trim_slab}[type=bottom]; 0,-1,4 {trim_stairs}[facing=north]"},
            {"balcony", "balcony 5 wide with railing and brackets; anchor = wall block at its floor, at its middle",
                    "-2,0,1:2,0,2 {trim}; -2,1,1:-2,1,2 {fence}; 2,1,1:2,1,2 {fence}; -1,1,2:1,1,2 {fence}; -2,-1,1 {trim_stairs}[facing=north,half=top]; 2,-1,1 {trim_stairs}[facing=north,half=top]"},
            {"chimney", "outside chimney 9 high, stepping in; anchor = its foot, in front of the wall",
                    "-1,0,0:1,3,0 {base}; -1,4,0 {trim_stairs}[facing=east]; 1,4,0 {trim_stairs}[facing=west]; 0,4,0:0,8,0 {base}; 0,9,0 {trim_slab}[type=bottom]"},
            {"wall_lamp", "lamp on a bracket; anchor = wall block behind it",
                    "0,0,1 {fence}; 0,0,2 {trim}; 0,-1,2 {hanging_light}"},
            {"lamp_post", "street lamp 4 high; anchor = ground-level post", "0,0,0 {base}; 0,1,0:0,2,0 {fence}; 0,3,0 {light}"},
            {"street_lamp", "lamp with two arms, 5 high; anchor = foot",
                    "0,0,0 {base}; 0,1,0:0,3,0 {fence}; -1,4,0:1,4,0 {trim}; -1,3,0 {hanging_light}; 1,3,0 {hanging_light}; 0,5,0 {trim_slab}[type=bottom]"},
            {"well", "roofed well 5x5; anchor = middle, at ground level",
                    "-1,0,-1:1,0,1 {base}; 0,0,0 water; 0,-1,0 {base}; -1,1,-1:-1,3,-1 {fence}; 1,1,-1:1,3,-1 {fence}; -1,1,1:-1,3,1 {fence}; 1,1,1:1,3,1 {fence}; -2,4,-2:2,4,-2 {roof}[facing=south]; -2,4,2:2,4,2 {roof}[facing=north];"
                            + "-2,4,-1:2,4,1 {trim}; -2,5,-1:2,5,-1 {roof}[facing=south]; -2,5,1:2,5,1 {roof}[facing=north]; -2,5,0:2,5,0 {trim}; -2,6,0:2,6,0 {trim_slab}[type=bottom]"},
            {"market_stall", "stall 5x3 with striped awning and goods; anchor = front middle, on the ground",
                    "-2,0,0:-2,2,0 {fence}; 2,0,0:2,2,0 {fence}; -2,0,-2:-2,3,-2 {fence}; 2,0,-2:2,3,-2 {fence}; -1,0,0:1,0,0 barrel[facing=up]|{trim}; -1,1,0 melon; 0,1,0 hay_block; 1,1,0 pumpkin|carved_pumpkin;"
                            + "-2,3,0 red_wool; -1,3,0 white_wool; 0,3,0 red_wool; 1,3,0 white_wool; 2,3,0 red_wool; -2,4,-1 red_wool; -1,4,-1 white_wool; 0,4,-1 red_wool; 1,4,-1 white_wool; 2,4,-1 red_wool;"
                            + "-2,4,-2 red_wool; -1,4,-2 white_wool; 0,4,-2 red_wool; 1,4,-2 white_wool; 2,4,-2 red_wool"},
            {"bench", "bench 3 wide with armrests; anchor = middle seat", "-1,0,0:1,0,0 {trim_stairs}[facing=north]; -2,0,0 {shutter}[facing=west,open=true]; 2,0,0 {shutter}[facing=east,open=true]"},
            {"fountain", "round fountain 7x7; anchor = middle, at ground level",
                    "-1,0,-3:1,0,-3 {base}; -1,0,3:1,0,3 {base}; -3,0,-1:-3,0,1 {base}; 3,0,-1:3,0,1 {base}; -2,0,-2 {base}; 2,0,-2 {base}; -2,0,2 {base}; 2,0,2 {base}; -1,-1,-2:1,-1,2 {base}; -2,-1,-1:2,-1,1 {base};"
                            + "-1,0,-2:1,0,2 water; -2,0,-1:2,0,1 water; 0,0,0:0,2,0 {base}; 0,3,0 {trim_slab}[type=bottom]"},
            {"garden_arch", "arch with leaves over a path 3 wide; anchor = middle of the opening",
                    "-2,0,0:-2,2,0 {fence}; 2,0,0:2,2,0 {fence}; -2,3,0:2,3,0 {trim_slab}[type=top]; -1,4,0 oak_leaves[persistent=true]; 1,4,0 oak_leaves[persistent=true]; -2,4,0 oak_leaves[persistent=true]; 3,2,0 oak_leaves[persistent=true]; 3,1,0 oak_leaves[persistent=true]"},
            {"cart", "hay cart; anchor = its middle, on the ground",
                    "-1,1,-1:1,1,1 {trim_slab}[type=top]; -1,0,-1 {fence}; 1,0,-1 {fence}; -1,0,1 {fence}; 1,0,1 {fence}; -1,2,0:1,2,0 hay_block; 0,2,-1 hay_block; 2,1,-1 {fence}; 2,1,1 {fence}; -2,1,0 {shutter}[facing=west,open=true]"},
            {"wood_pile", "stacked logs 4 long; anchor = front left, on the ground",
                    "0,0,0:3,0,0 oak_log[axis=z]; 0,0,-1:3,0,-1 spruce_log[axis=z]; 0,1,0:2,1,0 spruce_log[axis=z]; 0,1,-1:2,1,-1 oak_log[axis=z]; 1,2,0:2,2,0 oak_log[axis=z]"},
            {"crates", "barrels and crates in a corner; anchor = the front one, on the ground",
                    "0,0,0 barrel[facing=up]|chest; 1,0,0 {trim}; 1,1,0 barrel[facing=south]|{trim}; 0,0,-1 {trim}; 1,0,-1 {trim}; 1,1,-1 {trim_slab}[type=bottom]; 0,1,-1 {light}"},
            {"pergola", "open garden roof 5x5; anchor = middle, on the ground",
                    "-2,0,-2:-2,2,-2 {frame}; 2,0,-2:2,2,-2 {frame}; -2,0,2:-2,2,2 {frame}; 2,0,2:2,2,2 {frame}; -2,3,-2:2,3,-2 {trim}; -2,3,2:2,3,2 {trim}; -2,3,-1:-2,3,1 {trim}; 2,3,-1:2,3,1 {trim}; -2,4,0:2,4,0 {trim_slab}[type=bottom]; 0,4,-2:0,4,2 {trim_slab}[type=bottom]; -1,3,0:1,3,0 {trim}; 0,2,0 {hanging_light}"},
            {"planter", "raised bed 3x1 with flowers; anchor = middle, on the ground",
                    "-1,0,0:1,0,0 grass_block; -1,0,1:1,0,1 {shutter}[facing=south,open=true]; -1,0,-1:1,0,-1 {shutter}[facing=north,open=true]; -2,0,0 {shutter}[facing=west,open=true]; 2,0,0 {shutter}[facing=east,open=true]; -1,1,0 allium; 0,1,0 oxeye_daisy; 1,1,0 poppy"},
            {"table_set", "table with four chairs; anchor = the table",
                    "0,0,0 {fence}; 0,1,0 spruce_pressure_plate|oak_pressure_plate; -1,0,0 {trim_stairs}[facing=west]; 1,0,0 {trim_stairs}[facing=east]; 0,0,-1 {trim_stairs}[facing=north]; 0,0,1 {trim_stairs}[facing=south]"},
            {"gazebo", "roofed platform 7x7 with railing, open to the south; anchor = middle, on its floor",
                    "-3,-1,-3:3,-1,3 {trim}; -3,0,-3:-3,2,-3 {frame}; 3,0,-3:3,2,-3 {frame}; -3,0,3:-3,2,3 {frame}; 3,0,3:3,2,3 {frame}; -2,0,-3:2,0,-3 {fence}; -3,0,-2:-3,0,2 {fence}; 3,0,-2:3,0,2 {fence}; -2,0,3 {fence}; 2,0,3 {fence};"
                            + "-3,3,-3:3,3,-3 {roof}[facing=south]; -3,3,3:3,3,3 {roof}[facing=north]; -3,3,-2:-3,3,2 {roof}[facing=east]; 3,3,-2:3,3,2 {roof}[facing=west]; -2,4,-2:2,4,-2 {roof}[facing=south]; -2,4,2:2,4,2 {roof}[facing=north]; -2,4,-1:-2,4,1 {roof}[facing=east]; 2,4,-1:2,4,1 {roof}[facing=west];"
                            + "-1,5,-1:1,5,1 {roof_slab}[type=bottom]; 0,4,0 {trim}; 0,3,0 {hanging_light}; 0,5,0 {trim}; 0,6,0 {roof_slab}[type=bottom]"},
            {"foot_bridge", "arched bridge 9 long along x, 3 wide; anchor = middle of its deck, 2 above the banks",
                    "-1,0,-1:1,0,1 {trim}; -2,0,-1:-2,0,1 {trim_stairs}[facing=east]; 2,0,-1:2,0,1 {trim_stairs}[facing=west]; -3,-1,-1:-2,-1,1 {trim}; 2,-1,-1:3,-1,1 {trim}; -4,-1,-1:-4,-1,1 {trim_stairs}[facing=east]; 4,-1,-1:4,-1,1 {trim_stairs}[facing=west];"
                            + "-1,1,-1:1,1,-1 {fence}; -1,1,1:1,1,1 {fence}; -3,0,-1 {fence}; -3,0,1 {fence}; 3,0,-1 {fence}; 3,0,1 {fence}"},
    };

    private StarterAssets() {
    }

    public static List<String> names() {
        return Arrays.stream(PIECES).map(p -> p[0]).toList();
    }

    /** One line per piece, for the guide. */
    public static List<String> about() {
        return Arrays.stream(PIECES).map(p -> p[0] + ": " + p[1]).toList();
    }

    public static boolean has(String name) {
        return names().contains(name);
    }

    /** A piece in a style, and where it attaches. */
    public record Piece(Blueprint blueprint, Anchor anchor) {
    }

    public static Piece get(String name, Styles.Style style, Predicate<String> valid) {
        String[] piece = Arrays.stream(PIECES).filter(p -> p[0].equals(name)).findFirst()
                .orElseThrow(() -> new EditException("no starter asset '" + name + "'; there are " + String.join(", ", names())));
        Map<Vec3, String> cells = new LinkedHashMap<>();
        for (String part : piece[2].split(";")) {
            String[] at = part.trim().split(" ", 2);
            String state = fill(at[1], style, valid);
            String[] ends = at[0].split(":");
            Vec3 a = vec(ends[0]), b = ends.length > 1 ? vec(ends[1]) : a;
            for (int y = Math.min(a.y(), b.y()); y <= Math.max(a.y(), b.y()); y++)
                for (int z = Math.min(a.z(), b.z()); z <= Math.max(a.z(), b.z()); z++)
                    for (int x = Math.min(a.x(), b.x()); x <= Math.max(a.x(), b.x()); x++) cells.put(new Vec3(x, y, z), state);
        }
        List<Op.BlockAt> blocks = new ArrayList<>();
        cells.forEach((p, s) -> blocks.add(new Op.BlockAt(p, s)));
        Vec3 lo = new Vec3(0, 0, 0), hi = lo;
        List<Op.BlockAt> whole = Halves.complete(blocks);
        for (Op.BlockAt b : whole) {
            lo = Vec3.min(lo, b.pos());
            hi = Vec3.max(hi, b.pos());
        }
        int sx = hi.x() - lo.x() + 1, sy = hi.y() - lo.y() + 1, sz = hi.z() - lo.z() + 1;
       
        Map<Character, String> palette = new LinkedHashMap<>();
        Map<String, Character> keys = new LinkedHashMap<>();
        char[][][] grid = new char[sy][sz][sx];
        for (char[][] layer : grid) for (char[] row : layer) Arrays.fill(row, '.');
        for (Op.BlockAt b : whole) {
            Character key = keys.computeIfAbsent(b.state(), s -> (char) ('A' + keys.size()));
            palette.put(key, b.state());
            grid[b.pos().y() - lo.y()][b.pos().z() - lo.z()][b.pos().x() - lo.x()] = key;
        }
        List<List<String>> layers = new ArrayList<>();
        for (char[][] layer : grid) layers.add(Arrays.stream(layer).map(String::new).toList());
        return new Piece(Blueprint.of(palette, layers), new Anchor(new Vec3(-lo.x(), -lo.y(), -lo.z()), "south"));
    }

    private static Vec3 vec(String text) {
        String[] n = text.split(",");
        return new Vec3(Integer.parseInt(n[0]), Integer.parseInt(n[1]), Integer.parseInt(n[2]));
    }

    private static String fill(String options, Styles.Style style, Predicate<String> valid) {
        String light = style.block("light");
        // Only a lantern can hang; elsewhere a full light, or glowstone, takes its place.
        String hanging = light.endsWith("lantern") && !BlockTraits.solid(light) ? light + "[hanging=true]" : BlockTraits.solid(light) ? light : "glowstone";
        String s = options.replace("{hanging_light}", hanging).replace("{roof_slab}", Styles.slab(style.block("roof")));
        for (String role : Styles.ROLES) {
            // The frame's logs stand upright as they are; base and wall mixes stay mixes.
            s = s.replace("{" + role + "}", role.equals("base") || role.equals("wall") ? style.role(role) : style.block(role));
        }
        return Styles.first(List.of(s.split("\\|")), valid);
    }
}
