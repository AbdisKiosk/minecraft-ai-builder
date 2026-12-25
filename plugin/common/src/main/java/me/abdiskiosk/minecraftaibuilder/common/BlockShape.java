package me.abdiskiosk.minecraftaibuilder.common;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Approximate block shapes for the renderer: a few axis-aligned boxes per block, enough to tell a slab or a stair
 * from a full block. Boxes are {@code [x0,y0,z0,x1,y1,z1]} inside the unit cube (x east, y up, z south).
 */
public final class BlockShape {

    private static final double[] FULL = {0, 0, 0, 1, 1, 1};
    private static final double POST = 0.375, THIN = 0.1875, FLAT = 0.125;
    private static final Map<String, List<double[]>> CACHE = new ConcurrentHashMap<>();

    private BlockShape() {
    }

    /** The sub-boxes of a block state such as {@code oak_stairs[facing=east,half=top]}. The arrays are shared: do not modify them. */
    public static List<double[]> boxes(String state) {
        return CACHE.computeIfAbsent(state, BlockShape::compute);
    }

    public static boolean isFullCube(String state) {
        List<double[]> boxes = boxes(state);
        return boxes.size() == 1 && boxes.get(0) == FULL;
    }

    private static List<double[]> compute(String state) {
        String type = RegionCodec.stripProperties(state);
        Map<String, String> p;
        try {
            p = BlockState.parse(state).props();
        } catch (EditException e) {
            return List.of(FULL);
        }
        if (type.endsWith("_slab")) {
            return switch (p.getOrDefault("type", "bottom")) {
                case "top" -> List.of(new double[]{0, 0.5, 0, 1, 1, 1});
                case "double" -> List.of(FULL);
                default -> List.of(new double[]{0, 0, 0, 1, 0.5, 1});
            };
        }
        if (type.endsWith("_stairs")) {
            boolean top = p.getOrDefault("half", "bottom").equals("top");
            double[] slab = top ? new double[]{0, 0.5, 0, 1, 1, 1} : new double[]{0, 0, 0, 1, 0.5, 1};
            double[] step = side(p.getOrDefault("facing", "north"), 0.5);
            step[1] = top ? 0 : 0.5;
            step[4] = top ? 0.5 : 1;
            String shape = p.getOrDefault("shape", "straight");
            if (shape.equals("straight")) return List.of(slab, step);
            // A corner: half of the step, or the step and a quarter beside it.
            String facing = p.getOrDefault("facing", "north"), turn = shape.endsWith("left") ? left(facing) : opposite(left(facing));
            double[] beside = side(turn, 0.5);
            double x0 = Math.max(step[0], beside[0]), z0 = Math.max(step[2], beside[2]), x1 = Math.min(step[3], beside[3]), z1 = Math.min(step[5], beside[5]);
            if (shape.startsWith("outer")) return List.of(slab, new double[]{x0, step[1], z0, x1, step[4], z1});
            double[] back = side(opposite(facing), 0.5);
            return List.of(slab, step, new double[]{Math.max(back[0], beside[0]), step[1], Math.max(back[2], beside[2]),
                    Math.min(back[3], beside[3]), step[4], Math.min(back[5], beside[5])});
        }
        if (type.endsWith("fence_gate")) {
            boolean alongX = !p.getOrDefault("facing", "north").matches("east|west");
            return List.of(alongX ? new double[]{0, 0.3, 0.4, 1, 1, 0.6} : new double[]{0.4, 0.3, 0, 0.6, 1, 1});
        }
        if (type.endsWith("fence") || type.endsWith("_wall") || type.contains("pane") || type.endsWith("bars")) return joined(type, p);
        if (type.equals("chain") || type.endsWith("_chain") || type.endsWith("_rod")) {
            return List.of(new double[]{POST, 0, POST, 1 - POST, 1, 1 - POST});
        }
        if (type.equals("ladder")) return List.of(side(opposite(p.getOrDefault("facing", "north")), FLAT));
        if (type.equals("vine") || type.equals("glow_lichen")) {
            List<double[]> out = new java.util.ArrayList<>();
            for (String dir : SIDES) if ("true".equals(p.get(dir))) out.add(side(dir, FLAT));
            return out.isEmpty() ? List.of(new double[]{0, 1 - FLAT, 0, 1, 1, 1}) : out;
        }
        if (type.endsWith("_bed")) return List.of(new double[]{0, 0, 0, 1, 0.56, 1});
        if (type.endsWith("chest")) return List.of(new double[]{0.06, 0, 0.06, 0.94, 0.88, 0.94});
        if (type.endsWith("campfire")) return List.of(new double[]{0, 0, 0, 1, 0.44, 1});
        if (type.equals("flower_pot") || type.startsWith("potted_")) return List.of(new double[]{0.31, 0, 0.31, 0.69, type.equals("flower_pot") ? 0.38 : 0.9, 0.69});
        if (type.equals("lectern") || type.equals("grindstone") || type.endsWith("anvil") || type.equals("brewing_stand") || type.equals("bell")) {
            return List.of(new double[]{0.15, 0, 0.15, 0.85, 0.95, 0.85});
        }
        if (type.equals("enchanting_table") || type.equals("stonecutter") || type.equals("cake") || type.equals("daylight_detector")) {
            return List.of(new double[]{0, 0, 0, 1, type.equals("enchanting_table") ? 0.75 : 0.5, 1});
        }
        if (BlockTraits.plant(type)) return List.of(new double[]{0.25, 0, 0.25, 0.75, 0.75, 0.75});
        if (type.equals("snow")) {
            double layers = Math.max(1, Math.min(8, parseInt(p.get("layers"), 1)));
            return List.of(new double[]{0, 0, 0, 1, layers / 8, 1});
        }
        if (type.endsWith("carpet") || type.endsWith("pressure_plate") || type.endsWith("rail")) {
            return List.of(new double[]{0, 0, 0, 1, FLAT, 1});
        }
        // Minecraft puts an open trapdoor and a closed door against the side opposite their facing (the side the player stood on).
        if (type.endsWith("trapdoor")) {
            if (p.getOrDefault("open", "false").equals("true")) return List.of(side(opposite(p.getOrDefault("facing", "north")), THIN));
            return List.of(p.getOrDefault("half", "bottom").equals("top")
                    ? new double[]{0, 1 - THIN, 0, 1, 1, 1} : new double[]{0, 0, 0, 1, THIN, 1});
        }
        if (type.endsWith("_door")) {
            return List.of(side(opposite(p.getOrDefault("facing", "north")), THIN));
        }
        if (type.endsWith("torch") || (type.endsWith("lantern") && !type.equals("sea_lantern") && !type.startsWith("jack_o"))) {
            return List.of("true".equals(p.get("hanging")) ? new double[]{0.34, 0.1, 0.34, 0.66, 1, 0.66} : new double[]{0.34, 0, 0.34, 0.66, 0.6, 0.66});
        }
        return List.of(FULL);
    }

    /** Fences, walls and panes: a post, and an arm to every side the state says it is joined on. */
    private static List<double[]> joined(String type, Map<String, String> p) {
        double r = type.endsWith("_wall") ? 0.25 : type.endsWith("fence") ? 0.125 : 0.0625, low = type.endsWith("fence") ? 0.375 : 0;
        List<double[]> out = new java.util.ArrayList<>();
        for (String dir : SIDES) {
            String v = p.getOrDefault(dir, "false");
            if (v.equals("false") || v.equals("none")) continue;
            double arm = type.endsWith("fence") ? 0.0625 : type.endsWith("_wall") ? 0.19 : r;
            out.add(switch (dir) {
                case "north" -> new double[]{0.5 - arm, low, 0, 0.5 + arm, 1, 0.5 - r};
                case "south" -> new double[]{0.5 - arm, low, 0.5 + r, 0.5 + arm, 1, 1};
                case "east" -> new double[]{0.5 + r, low, 0.5 - arm, 1, 1, 0.5 + arm};
                default -> new double[]{0, low, 0.5 - arm, 0.5 - r, 1, 0.5 + arm};
            });
        }
        double post = out.isEmpty() ? Math.max(r, 0.125) : r;
        out.add(new double[]{0.5 - post, 0, 0.5 - post, 0.5 + post, 1, 0.5 + post});
        return out;
    }

    private static final String[] SIDES = {"north", "south", "east", "west"};

    /** A full-height box of the given depth against one side of the cube. */
    private static double[] side(String facing, double depth) {
        return switch (facing) {
            case "south" -> new double[]{0, 0, 1 - depth, 1, 1, 1};
            case "east" -> new double[]{1 - depth, 0, 0, 1, 1, 1};
            case "west" -> new double[]{0, 0, 0, depth, 1, 1};
            default -> new double[]{0, 0, 0, 1, 1, depth};
        };
    }

    /** The side on the left of something that faces {@code facing}. */
    private static String left(String facing) {
        return switch (facing) {
            case "south" -> "east";
            case "east" -> "north";
            case "west" -> "south";
            default -> "west";
        };
    }

    private static String opposite(String facing) {
        return switch (facing) {
            case "south" -> "north";
            case "east" -> "west";
            case "west" -> "east";
            default -> "south";
        };
    }

    private static int parseInt(String s, int fallback) {
        try {
            return s == null ? fallback : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
