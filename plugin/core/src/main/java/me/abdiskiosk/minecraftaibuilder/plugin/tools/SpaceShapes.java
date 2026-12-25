package me.abdiskiosk.minecraftaibuilder.plugin.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.RegionCodec;
import me.abdiskiosk.minecraftaibuilder.common.Spaces;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import me.abdiskiosk.minecraftaibuilder.plugin.BuildService;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Regions of the worldguard tool that follow a space: reads its arguments and runs {@link Spaces} on the world. */
final class SpaceShapes {

    /** WorldGuard looks regions up for every block a player touches; more boxes than this are a sign of a wrong shape. */
    private static final int MAX_BOXES = 5000;
    private static final int MAX_POINTS = 50;

    private SpaceShapes() {
    }

    /** @return the shapes by the names given in {@code list}; regions without "space" or "borders" are left out */
    static Map<String, Spaces.Shape> find(Args a, BuildService service, JsonArray list) {
        List<Integer> which = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            if (!list.get(i).isJsonObject()) continue; // set() says so
            JsonObject o = list.get(i).getAsJsonObject();
            if (o.has("space") || o.has("borders")) which.add(i);
        }
        if (which.isEmpty()) return Map.of();
        if (!a.has("within")) throw new EditException("\"space\" needs \"within\" next to \"set\": a region around all the spaces, some 10 blocks larger");
        Box box = a.region("within");
        int walls = a.integer("walls", 2);
        if (walls < 0 || walls > 8) throw new EditException("walls must be 0..8");
        List<Spaces.Space> spaces = new ArrayList<>();
        for (int i : which) {
            try {
                spaces.add(space(a.with(list.get(i).getAsJsonObject(), null), box));
            } catch (EditException e) {
                throw new EditException("set[" + i + "]: " + e.getMessage(), e);
            }
        }
        String world = a.caller().world();
        List<Spaces.Shape> found = service.reading(world, box, () -> {
            String[] states = service.read(world, box);
            boolean[] open = new boolean[states.length];
            Map<String, Boolean> known = new HashMap<>();
            for (int i = 0; i < states.length; i++) {
                open[i] = states[i] == null || known.computeIfAbsent(states[i], Spaces::isOpen);
            }
            for (Spaces.Space s : spaces) {
                for (Vec3 p : s.points()) checkOpen(s, p, box, open);
                for (Spaces.Border b : s.borders()) checkOpen(s, b.at(), box, open);
            }
            return Spaces.find(box, open, spaces, walls);
        });
        Map<String, Spaces.Shape> out = new LinkedHashMap<>();
        int boxes = 0;
        for (Spaces.Shape s : found) {
            if (s.boxes().isEmpty()) {
                throw new EditException("'" + s.name() + "': found nothing there; check which way \"out\" points, or give a point in it as \"space\"");
            }
            out.put(s.name(), s);
            boxes += s.boxes().size();
        }
        if (boxes > MAX_BOXES) {
            throw new EditException("that takes " + boxes + " boxes, at most " + MAX_BOXES + "; limit with \"within\": "
                    + String.join(", ", found.stream().filter(Spaces.Shape::spills).map(Spaces.Shape::name).toList()));
        }
        return out;
    }

    private static Spaces.Space space(Args a, Box box) {
        String name = a.str("name");
        List<Vec3> points = new ArrayList<>();
        if (a.has("space")) {
            JsonElement e = a.json().get("space");
            // One point is "@marker" or [x,y,z]; several are a list of those.
            boolean several = e.isJsonArray() && !e.getAsJsonArray().isEmpty()
                    && (e.getAsJsonArray().get(0).isJsonArray() || e.getAsJsonArray().get(0).getAsString().startsWith("@"));
            if (several) for (JsonElement p : e.getAsJsonArray()) points.add(a.vec(p, "space"));
            else points.add(a.vec(e, "space"));
        }
        List<Spaces.Border> borders = new ArrayList<>();
        if (a.has("borders")) {
            JsonArray list = a.json().get("borders").isJsonObject() ? new JsonArray() : a.array("borders");
            if (list.isEmpty() && a.json().get("borders").isJsonObject()) list.add(a.json().get("borders"));
            for (JsonElement e : list) {
                if (!e.isJsonObject()) throw new EditException("\"borders\" must be [{at, out}]");
                Args b = a.with(e.getAsJsonObject(), null);
                b.only("a border", "at", "out", "radius");
                int radius = b.integer("radius", 10);
                if (radius < 1 || radius > 100) throw new EditException("radius must be 1..100");
                borders.add(new Spaces.Border(b.vec("at"), Directions.vector(b.str("out")), radius));
            }
        }
        if (points.isEmpty() && borders.isEmpty()) throw new EditException("give a point in the space, or a border");
        if (points.size() + borders.size() > MAX_POINTS) throw new EditException("at most " + MAX_POINTS + " points and borders per region");
        for (Vec3 p : points) checkInside(p, box);
        for (Spaces.Border b : borders) checkInside(b.at(), box);
        return new Spaces.Space(name, points, borders, a.has("within") ? a.region("within") : null);
    }

    private static void checkInside(Vec3 v, Box box) {
        if (!box.contains(Box.of(v, v))) throw new EditException(v + " is outside \"within\" " + box);
    }

    private static void checkOpen(Spaces.Space s, Vec3 at, Box box, boolean[] open) {
        if (open[RegionCodec.index(box, at.x(), at.y(), at.z())]) return;
        Vec3 best = null;
        int distance = Integer.MAX_VALUE;
        for (int dy = -5; dy <= 5; dy++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int dx = -5; dx <= 5; dx++) {
                    Vec3 v = at.add(dx, dy, dz);
                    int far = dx * dx + dy * dy + dz * dz;
                    if (far >= distance || !box.contains(Box.of(v, v)) || !open[RegionCodec.index(box, v.x(), v.y(), v.z())]) continue;
                    best = v;
                    distance = far;
                }
            }
        }
        throw new EditException("'" + s.name() + "': " + at + " is a solid block, not air in the space"
                + (best == null ? "" : "; the nearest air is " + Tools.vec(best)));
    }

    static void describe(JsonObject out, Collection<Spaces.Shape> shapes) {
        JsonObject found = new JsonObject();
        int boxes = 0;
        boolean spills = false;
        for (Spaces.Shape s : shapes) {
            JsonObject j = new JsonObject();
            j.add("bounds", Tools.region(s.bounds()));
            j.addProperty("air", s.open());
            j.addProperty("boxes", s.boxes().size());
            if (s.spills()) j.addProperty("spills", true);
            spills |= s.spills();
            boxes += s.boxes().size();
            found.add(s.name(), j);
        }
        out.add("spaces", found);
        out.addProperty("boxes", boxes);
        if (spills) {
            out.addProperty("spills_hint", "it reaches the edge of \"within\", so it may be open to the outside there: add a border, or a tighter \"within\" to that region");
        }
    }
}
