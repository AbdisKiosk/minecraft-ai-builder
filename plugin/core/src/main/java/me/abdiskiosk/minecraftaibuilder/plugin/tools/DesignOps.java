package me.abdiskiosk.minecraftaibuilder.plugin.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import me.abdiskiosk.minecraftaibuilder.common.BlockCatalog;
import me.abdiskiosk.minecraftaibuilder.common.BlockState;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.Terrain;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import me.abdiskiosk.minecraftaibuilder.common.design.Building;
import me.abdiskiosk.minecraftaibuilder.common.design.Facade;
import me.abdiskiosk.minecraftaibuilder.common.design.Furnish;
import me.abdiskiosk.minecraftaibuilder.common.design.Outdoors;
import me.abdiskiosk.minecraftaibuilder.common.design.RoofShape;
import me.abdiskiosk.minecraftaibuilder.common.design.Styles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** The build ops that design something by themselves: their arguments, turned into {@code common.design}'s plans. */
final class DesignOps {

    /** How far below a building's floor its plinth may go down to meet the ground. */
    private static final int FOUNDATION = 12;

    private DesignOps() {
    }

    static Predicate<String> valid(Args a) {
        BlockCatalog catalog = a.service().bridge().catalog();
        return type -> catalog.info(type).isPresent();
    }

    /** The op's {@code style} with its {@code roles} applied. */
    static Styles.Style style(Args a, String fallback) {
        String name = a.str("style", fallback);
        if (name == null) throw new EditException("missing \"style\"; styles: " + String.join(", ", Styles.names()));
        Styles.Style style = Styles.get(name, valid(a));
        if (!a.has("roles")) return style;
        Map<String, String> roles = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : a.object("roles").entrySet()) roles.put(e.getKey(), e.getValue().getAsString());
        for (String part : new String[]{"roof", "roof_trim", "trim_stairs"}) {
            if (roles.containsKey(part) && !BlockState.parse(roles.get(part)).type().endsWith("_stairs")) {
                throw new EditException("roles." + part + " must be a stair block, got " + roles.get(part));
            }
        }
        return style.with(roles);
    }

    private static RoofShape.Rect rect(Box b) {
        return new RoofShape.Rect(b.min().x(), b.min().z(), b.max().x(), b.max().z());
    }

    /** The region's rectangle and the {@code wings}, which are {@code [x1,z1,x2,z2]} each. */
    private static List<RoofShape.Rect> rects(Args a, Box region) {
        List<RoofShape.Rect> out = new ArrayList<>();
        out.add(rect(region));
        if (!a.has("wings")) return out;
        JsonArray wings = a.array("wings");
        if (wings.size() > 12) throw new EditException("at most 12 wings");
        for (int i = 0; i < wings.size(); i++) {
            JsonElement w = wings.get(i);
            if (!w.isJsonArray() || w.getAsJsonArray().size() != 4) throw new EditException("wings[" + i + "] must be [x1,z1,x2,z2], got " + w);
            Vec3 p = corner(a, w.getAsJsonArray(), 0, "wings[" + i + "]"), q = corner(a, w.getAsJsonArray(), 2, "wings[" + i + "]");
            out.add(new RoofShape.Rect(p.x(), p.z(), q.x(), q.z()));
        }
        return out;
    }

    /** x and z as a position, so an origin and "~" work as they do in coordinates. */
    private static Vec3 corner(Args a, JsonArray four, int at, String what) {
        JsonArray v = new JsonArray();
        v.add(four.get(at));
        v.add(0);
        v.add(four.get(at + 1));
        return a.vec(v, what);
    }

    static List<Op> building(Args a) {
        a.only("building", "region", "style", "floors", "door", "wings", "roof", "pitch", "dormers", "chimney", "bay", "roles");
        Box region = a.region("region");
        Styles.Style style = style(a, null);
        int floor = region.min().y();
        List<RoofShape.Rect> rects = rects(a, region);
        Building.Built built = Building.of(new Building.Plan(rects, floor, a.integer("floors", 1), style, a.str("door", "south"),
                Tools.range(a, "bay", 0, 0, 12), a.str("roof", null), a.str("pitch", null), a.bool("dormers", false), a.bool("chimney", true)), valid(a));
        List<Op> ops = new ArrayList<>();
        int low = Math.max(a.caller().minY(), floor - FOUNDATION);
        if (low < floor) {
            for (RoofShape.Rect r : rects) { // on a slope the plinth goes down to the ground instead of floating
                Box under = Box.of(new Vec3(r.x0() - 1, low, r.z0() - 1), new Vec3(r.x1() + 1, floor - 1, r.z1() + 1));
                ops.addAll(Terrain.foundation(under, a.service().read(a.caller().world(), under), style.role("base")));
            }
        }
        ops.addAll(built.ops());
        JsonObject made = new JsonObject();
        made.addProperty("op", "building");
        made.add("bounds", Tools.region(built.bounds()));
        JsonArray rooms = new JsonArray();
        for (int level : built.floorLevels()) {
            // The main part's inside per floor, as furnish takes it.
            RoofShape.Rect r = rects.get(0);
            rooms.add(Tools.region(Box.of(new Vec3(r.x0() + 1, level + 1, r.z0() + 1), new Vec3(r.x1() - 1, level + 4, r.z1() - 1))));
        }
        made.add("rooms", rooms);
        made.addProperty("eaves", built.eaves());
        a.made().add(made);
        return ops;
    }

    static List<Op> facade(Args a) {
        a.only("facade", "region", "facing", "style", "bay", "door", "roles");
        return Facade.of(a.region("region"), a.str("facing"), style(a, null), Tools.range(a, "bay", 0, 0, 12), a.bool("door", false));
    }

    /** The {@code roof} op with any of the arguments the plain one-rectangle roof does not have. */
    static List<Op> roof(Args a) {
        Box region = a.region("region");
        int eaves = region.min().y();
        int[] chimney = null;
        if (a.has("chimney")) {
            Vec3 at = a.vec("chimney");
            chimney = new int[]{at.x(), at.z()};
        }
        String along = a.str("along", null);
        if (along != null && !along.equals("x") && !along.equals("z")) throw new EditException("along must be \"x\" or \"z\"");
        if (region.sizeX() > 256 || region.sizeZ() > 256) throw new EditException("roof is at most 256 blocks a side");
        String trim = a.str("trim", null);
        if (trim != null && !trim.endsWith("_stairs")) throw new EditException("trim must be a stair block name, got " + trim);
        RoofShape.Spec spec = new RoofShape.Spec(a.str("style", "gable"), a.str("pitch", "normal"), along, a.str("stairs"), a.str("ridge", null),
                a.str("gable", null), trim, Tools.range(a, "overhang", 1, 0, 4), a.bool("dormers", false), a.str("window", "glass_pane"),
                chimney, a.str("chimney_block", "bricks"), eaves);
        return RoofShape.of(rects(a, region), eaves, spec, valid(a));
    }

    static Op furnish(Args a) {
        a.only("furnish", "region", "room", "style", "roles");
        return Furnish.op(a.region("region"), a.str("room"), style(a, "medieval"), valid(a));
    }

    static Op path(Args a) {
        a.only("path", "points", "width", "style", "pattern", "lights", "roles");
        JsonArray list = a.array("points");
        if (list.size() > 64) throw new EditException("a path has at most 64 points");
        List<Vec3> points = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) points.add(a.vec(list.get(i), "points[" + i + "]"));
        Styles.Style style = style(a, "medieval");
        return Outdoors.path(points, a.integer("width", 3), a.str("pattern", style.role("path")), Tools.range(a, "lights", 0, 0, 64), style,
                a.caller().minY(), a.caller().maxY());
    }

    static Op landscape(Args a) {
        a.only("landscape", "region", "type", "density", "trees");
        Box region = a.region("region");
        // A selection or an area is often one block high; planting needs to see the ground and grow above it.
        Box tall = region.withY(Math.max(a.caller().minY(), region.min().y() - 6), Math.min(a.caller().maxY(), Math.max(region.max().y(), region.min().y() + 14)));
        return Outdoors.landscape(tall, a.str("type", "meadow"), a.dbl("density", 1), a.bool("trees", true), valid(a));
    }
}
