package me.abdiskiosk.minecraftaibuilder.plugin.tools;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.RegionGuard;
import me.abdiskiosk.minecraftaibuilder.common.RegionSpec;
import me.abdiskiosk.minecraftaibuilder.common.SelectionInfo;
import me.abdiskiosk.minecraftaibuilder.common.Spaces;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import me.abdiskiosk.minecraftaibuilder.plugin.BuildService;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * The {@code worldguard} tool: makes, changes, removes and shows WorldGuard regions. {@link Tools} lists it only on
 * servers where regions can be changed, so the others do not pay for its description.
 */
final class Regions {

    static final String DESCRIPTION = "WorldGuard regions; no undo. Give one of: "
            + "set=[{name, region or points=[[x,z],...], y=[min,max]|\"full\", priority, parent, owners, members, flags}] creates, or changes only the fields given; "
            + "owners/members are players or g:group, a list replaces, [\"+Ann\",\"-Bob\"] adjusts; "
            + "flags={\"pvp\":\"deny\",\"entry-group\":\"non_members\"}, null clears. "
            + "remove=[names]. show=[names] or a region: settings there. flags=word finds flags and their values (\"\" all). Name __global__ = the whole world. "
            + "Instead of a box a region can follow a space of any form (cave level, tunnel, room, quarry): space=[x,y,z] or several points in it, borders=[{at:[x,y,z] in the opening, out:\"west\"|\"up\"..., radius=10}] where it ends, own within. "
            + "Spaces in one call share the air: without a border they meet halfway. Needs within=region to search, 10 blocks larger; walls=2 thick. test=true only reports.";
    static final String SCHEMA = """
            "set":{"type":"array","items":{"type":"object"}},"within":{},"walls":{"type":"integer"},"test":{"type":"boolean"},"remove":{"type":"array"},"show":{},"flags":{"type":"string"}""";

    private static final int MAX_CHANGES = 100;
    private static final int MAX_SHOWN = 30;
    private static final int MAX_POINTS = 500;
    private static final int MAX_OVERLAPS = 5;
    /** Characters of old settings a result repeats; past it they are only in the server log. */
    private static final int MAX_WAS = 12_000;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private Regions() {
    }

    static ToolResult call(Args a, BuildService service) {
        a.only("worldguard", "set", "remove", "show", "flags", "within", "walls", "test");
        RegionGuard guard = service.guard();
        if (guard == null) throw new EditException("WorldGuard is not installed on this server, or worldguard.enabled is off");
        int given = 0;
        for (String k : List.of("set", "remove", "show", "flags")) if (a.has(k)) given++;
        if (given != 1) throw new EditException("give exactly one of \"set\", \"remove\", \"show\" or \"flags\"");
        if (a.has("flags")) return flags(guard, a.str("flags"));
        if (a.has("show")) return show(a, guard);
        if (!a.has("set") && (a.has("within") || a.has("walls") || a.has("test"))) {
            throw new EditException("\"within\", \"walls\" and \"test\" go with \"set\"");
        }
        // One at a time, so "+Ann" adds to the list as the call before left it.
        synchronized (guard) {
            return a.has("set") ? set(a, service, guard) : remove(a, service, guard);
        }
    }

    private static ToolResult flags(RegionGuard guard, String word) {
        String part = word.trim().toLowerCase(Locale.ROOT).replace(' ', '-');
        JsonObject found = new JsonObject();
        guard.flags().forEach((name, kind) -> {
            if (name.contains(part)) found.addProperty(name, kind);
        });
        if (found.isEmpty()) throw new EditException("no flag has '" + word + "' in its name; flags=\"\" lists all");
        JsonObject out = new JsonObject();
        out.add("flags", found);
        return ToolResult.of(out);
    }

    private static ToolResult show(Args a, RegionGuard guard) {
        String world = a.caller().world();
        JsonElement what = a.json().get("show");
        JsonArray list = new JsonArray();
        int left = 0;
        if (isNames(what)) {
            for (String name : names(what, "show")) list.add(shown(guard, world, existing(guard, world, name)));
        } else {
            Box box = a.region("show");
            for (Map.Entry<String, Box> e : guard.regions(world).entrySet()) {
                if (!touch(box, e.getValue())) continue;
                List<Box> pieces = guard.pieces(world, e.getKey());
                // Such shapes wind around each other, so the box around one says little about what is in it.
                if (!pieces.isEmpty() && pieces.stream().noneMatch(p -> touch(box, p))
                        && !guard.info(world, e.getKey()).filter(r -> touch(box, r.bounds())).isPresent()) continue;
                if (list.size() >= MAX_SHOWN) left++;
                else guard.info(world, e.getKey()).ifPresent(r -> list.add(shown(guard, world, r)));
            }
        }
        JsonObject out = new JsonObject();
        out.add("regions", list);
        if (left > 0) out.addProperty("more", left);
        return ToolResult.of(out);
    }

    /** Of a region made of many boxes, the box around them: its own is only the first. */
    private static JsonObject shown(RegionGuard guard, String world, RegionSpec r) {
        if (r.pieces() == 0) return json(r);
        JsonObject o = new JsonObject();
        o.addProperty("name", r.name());
        guard.region(world, r.name()).ifPresent(b -> o.add("bounds", Tools.region(b)));
        o.addProperty("boxes", r.pieces() + 1);
        json(r).entrySet().stream().filter(e -> !List.of("name", "region", "more_boxes").contains(e.getKey())).forEach(e -> o.add(e.getKey(), e.getValue()));
        return o;
    }

    /** Names, as opposed to a region argument: a string that is neither "selection" nor "@name", or a list of strings. */
    private static boolean isNames(JsonElement e) {
        if (e.isJsonArray()) {
            if (e.getAsJsonArray().isEmpty()) return true;
            JsonElement first = e.getAsJsonArray().get(0);
            return first.isJsonPrimitive() && first.getAsJsonPrimitive().isString() && !first.getAsString().startsWith("~");
        }
        return e.isJsonPrimitive() && !e.getAsString().equals("selection") && !e.getAsString().startsWith("@");
    }

    private static Set<String> names(JsonElement e, String what) {
        Set<String> names = new LinkedHashSet<>();
        if (e.isJsonPrimitive()) names.add(e.getAsString());
        else for (JsonElement n : e.getAsJsonArray()) names.add(n.getAsString());
        if (names.isEmpty() || names.size() > MAX_CHANGES) throw new EditException("\"" + what + "\" takes 1 to " + MAX_CHANGES + " names");
        return names;
    }

    private static RegionSpec existing(RegionGuard guard, String world, String name) {
        return guard.info(world, name).orElseThrow(() -> new EditException("no region '" + name + "' in world '" + world + "'"));
    }

    private static ToolResult remove(Args a, BuildService service, RegionGuard guard) {
        BuildService.Caller caller = a.caller();
        service.checkRegionEdit(caller, List.of());
        Map<String, RegionSpec> found = new LinkedHashMap<>(); // names are case-insensitive, so one may be given twice
        for (String name : names(a.json().get("remove"), "remove")) {
            found.putIfAbsent(RegionSpec.key(name), existing(guard, caller.world(), name));
        }
        Collection<RegionSpec> old = found.values();
        service.checkRegionEdit(caller, bounds(old));
        for (RegionSpec r : old) if (r.pieces() > 0) backup(service, guard, caller.world(), r);
        guard.remove(caller.world(), old.stream().map(RegionSpec::name).toList());
        JsonArray was = new JsonArray();
        for (RegionSpec r : old) {
            JsonObject j = json(r);
            service.log(caller.name() + " removed WorldGuard region " + r.name() + " in " + caller.world() + "; it was " + GSON.toJson(j));
            was.add(j);
        }
        JsonObject out = new JsonObject();
        out.addProperty("removed", old.size());
        addWas(out, was);
        return ToolResult.of(out);
    }

    private static ToolResult set(Args a, BuildService service, RegionGuard guard) {
        BuildService.Caller caller = a.caller();
        String world = caller.world();
        service.checkRegionEdit(caller, List.of());
        JsonArray list = a.json().get("set").isJsonObject() ? listOf(a.json().get("set")) : a.array("set");
        if (list.isEmpty() || list.size() > MAX_CHANGES) throw new EditException("\"set\" takes 1 to " + MAX_CHANGES + " regions");
        boolean test = a.bool("test", false);

        // Shapes that follow a space are found together, because the spaces of one call limit each other.
        Map<String, Spaces.Shape> shapes = SpaceShapes.find(a, service, list);
        List<RegionSpec> changes = new ArrayList<>();
        Map<String, RegionSpec> before = new LinkedHashMap<>();
        List<Box> reach = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            try {
                if (!list.get(i).isJsonObject()) throw new EditException("must be an object");
                Args one = a.with(list.get(i).getAsJsonObject(), null);
                RegionSpec old = guard.info(world, one.str("name")).orElse(null);
                Spaces.Shape shape = shapes.get(one.str("name"));
                RegionSpec change = change(one, service, old, shape);
                if (shape != null) checkPieceNames(guard, world, change.name(), shape.boxes().size());
                changes.add(change);
                if (old != null) {
                    before.put(change.name(), old);
                    // Where it is now counts as well: moving a region away takes the protection there with it.
                    reach.add(old.bounds());
                    guard.region(world, old.name()).ifPresent(reach::add);
                } else if (change.bounds() == null) {
                    reach.add(null);
                }
                if (change.bounds() != null) reach.add(shape != null ? shape.bounds() : change.bounds());
            } catch (EditException e) {
                throw new EditException("set[" + i + "]: " + e.getMessage(), e);
            }
        }
        service.checkRegionEdit(caller, reach);

        JsonObject out = new JsonObject();
        if (test) out.addProperty("test", true);
        if (!shapes.isEmpty()) SpaceShapes.describe(out, shapes.values());
        int created = changes.size() - before.size();
        if (created > 0) out.addProperty(test ? "would_create" : "created", created);
        if (!before.isEmpty()) out.addProperty(test ? "would_change" : "changed", before.size());
        if (test) return ToolResult.of(out);

        for (RegionSpec s : changes) {
            RegionSpec old = before.get(s.name());
            if (old != null && old.pieces() > 0 && s.bounds() != null) backup(service, guard, world, old);
        }
        guard.set(world, changes);
        JsonArray was = new JsonArray();
        for (int i = 0; i < changes.size(); i++) {
            RegionSpec s = changes.get(i), old = before.get(s.name());
            Spaces.Shape shape = shapes.get(list.get(i).getAsJsonObject().get("name").getAsString());
            if (shape != null) guard.setPieces(world, s.name(), shape.boxes().subList(1, shape.boxes().size()));
            else if (old != null && old.pieces() > 0 && s.bounds() != null) guard.setPieces(world, s.name(), List.of());
            if (old != null) was.add(changed(old, s));
            service.log(caller.name() + (old == null ? " created" : " changed") + " WorldGuard region " + s.name() + " in " + world
                    + ": " + list.get(i) + (old == null ? "" : "; it was " + GSON.toJson(json(old))));
        }
        if (!was.isEmpty()) addWas(out, was);
        addOverlaps(out, guard, world, changes);
        return ToolResult.of(out);
    }

    /** Before anything is made: the boxes of a shape are called name_2, name_3, ..., and one may be a region already. */
    private static void checkPieceNames(RegionGuard guard, String world, String name, int boxes) {
        for (int i = 2; i <= boxes; i++) {
            RegionSpec there = guard.info(world, name + "_" + i).orElse(null);
            if (there != null && (!there.parent().equalsIgnoreCase(name) || !there.owners().isEmpty() || !there.members().isEmpty())) {
                throw new EditException("region '" + there.name() + "' has the name one of the boxes of '" + name + "' would get; use another name");
            }
        }
    }

    private static JsonArray listOf(JsonElement e) {
        JsonArray one = new JsonArray();
        one.add(e);
        return one;
    }

    /** @return the boxes, with null for the world-wide region */
    private static List<Box> bounds(Collection<RegionSpec> regions) {
        List<Box> out = new ArrayList<>();
        regions.forEach(r -> out.add(r.bounds()));
        return out;
    }

    private static RegionSpec change(Args a, BuildService service, RegionSpec old, Spaces.Shape shape) {
        a.only("a region", "name", "region", "points", "y", "space", "borders", "within", "priority", "parent", "owners", "members", "flags");
        BuildService.Caller caller = a.caller();
        if (a.has("region") && a.has("points")) throw new EditException("give \"region\" or \"points\", not both");
        if (shape != null && (a.has("region") || a.has("points") || a.has("y"))) {
            throw new EditException("a region that follows a space takes no \"region\", \"points\" or \"y\"; limit it with \"within\"");
        }
        if (shape == null && a.has("within")) throw new EditException("\"within\" goes with \"space\" or \"borders\"");
        Box box = null;
        List<int[]> points = null;
        if (shape != null) {
            box = shape.boxes().get(0);
        } else if (a.has("points")) {
            points = points(a);
        } else if (a.has("region")) {
            box = a.region("region");
            if (isSelection(a.json().get("region"))) points = selectedPolygon(service, caller);
        } else if (a.has("y")) {
            // Only the height: the outline stays.
            if (old == null || old.bounds() == null) throw new EditException("\"y\" needs \"region\" or \"points\"");
            if (old.pieces() > 0) throw new EditException("'" + old.name() + "' is made of " + (old.pieces() + 1) + " boxes; give it a new shape instead of \"y\"");
            box = old.bounds();
            points = old.points();
        }
        if (points != null && box == null) box = around(points, caller.minY(), caller.maxY());
        if (box != null && a.has("y")) box = height(a, box);
        Integer priority = a.has("priority") ? Integer.valueOf(a.integer("priority")) : null;
        // null is a value here: no parent.
        String parent = !a.json().has("parent") ? null : a.str("parent", "");
        return new RegionSpec(old == null ? a.str("name") : old.name(), box, points, priority, parent,
                people(a, "owners", old == null ? null : old.owners()), people(a, "members", old == null ? null : old.members()), flagValues(a));
    }

    private static boolean isSelection(JsonElement e) {
        return e.isJsonPrimitive() && e.getAsString().equals("selection");
    }

    /** The corners of a polygon selection, which the region then follows instead of its bounding box. */
    private static List<int[]> selectedPolygon(BuildService service, BuildService.Caller caller) {
        List<int[]> points = service.selection(caller).map(SelectionInfo::points).orElse(List.of());
        return points.size() < 3 ? null : points;
    }

    private static List<int[]> points(Args a) {
        List<int[]> points = new ArrayList<>();
        for (JsonElement e : a.array("points")) {
            if (!e.isJsonArray() || e.getAsJsonArray().size() != 2) throw new EditException("\"points\" must be [[x,z],...], got " + e);
            JsonArray xyz = new JsonArray();
            xyz.add(e.getAsJsonArray().get(0));
            xyz.add(0);
            xyz.add(e.getAsJsonArray().get(1));
            Vec3 v = a.vec(xyz, "points");
            points.add(new int[]{v.x(), v.z()});
        }
        if (points.size() < 3 || points.size() > MAX_POINTS) throw new EditException("\"points\" takes 3 to " + MAX_POINTS + " corners");
        return points;
    }

    private static Box around(List<int[]> points, int minY, int maxY) {
        int x1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;
        for (int[] p : points) {
            x1 = Math.min(x1, p[0]);
            x2 = Math.max(x2, p[0]);
            z1 = Math.min(z1, p[1]);
            z2 = Math.max(z2, p[1]);
        }
        return Box.of(new Vec3(x1, minY, z1), new Vec3(x2, maxY, z2));
    }

    private static Box height(Args a, Box box) {
        JsonElement y = a.json().get("y");
        if (y.isJsonPrimitive() && y.getAsString().equals("full")) return box.withY(a.caller().minY(), a.caller().maxY());
        if (!y.isJsonArray() || y.getAsJsonArray().size() != 2) throw new EditException("\"y\" must be [min,max] or \"full\"");
        int from = y.getAsJsonArray().get(0).getAsInt(), to = y.getAsJsonArray().get(1).getAsInt();
        return box.withY(Math.min(from, to), Math.max(from, to));
    }

    /** @return null when {@code field} is not given */
    private static RegionSpec.Members people(Args a, String field, RegionSpec.Members old) {
        if (!a.json().has(field)) return null;
        JsonArray list = !a.has(field) ? new JsonArray()
                : a.json().get(field).isJsonPrimitive() ? listOf(a.json().get(field)) : a.array(field);
        int signed = 0;
        for (JsonElement e : list) if (e.getAsString().startsWith("+") || e.getAsString().startsWith("-")) signed++;
        if (signed > 0 && signed < list.size()) {
            throw new EditException("\"" + field + "\" is either the whole list or only +name and -name");
        }
        RegionSpec.Members out = new RegionSpec.Members(new LinkedHashSet<>(), new TreeSet<>(), new TreeSet<>());
        if (signed > 0 && old != null) {
            out.players().addAll(old.players());
            out.names().addAll(old.names());
            out.groups().addAll(old.groups());
        }
        for (JsonElement e : list) {
            String who = e.getAsString();
            boolean add = !who.startsWith("-");
            if (signed > 0) who = who.substring(1);
            if (who.trim().isEmpty()) throw new EditException("\"" + field + "\" has an empty name");
            if (who.startsWith("g:")) {
                String group = who.substring(2).toLowerCase(Locale.ROOT);
                if (add) out.groups().add(group);
                else out.groups().remove(group);
            } else if (add) {
                out.players().add(player(who));
            } else {
                String gone = who;
                // By the names shown too, so taking someone out does not depend on looking them up.
                if (!out.names().removeIf(gone::equalsIgnoreCase) && !out.players().removeIf(id -> gone.equalsIgnoreCase(playerName(id)))) {
                    out.players().remove(player(who));
                }
            }
        }
        return out;
    }

    private static UUID player(String name) {
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException e) {
            // a name, then
        }
        // Asks Mojang about a player this server has not seen. That may take a moment, so it is not done in sync().
        @SuppressWarnings("deprecation") OfflinePlayer p = Bukkit.getOfflinePlayer(name);
        // On an online-mode server a real account's id is version 4; a name nobody has gets a made-up version 3 one.
        if (p == null || p.getUniqueId() == null || Bukkit.getOnlineMode() && p.getUniqueId().version() == 3) {
            throw new EditException("no player named '" + name + "' was found; check the spelling, or give their UUID (a group is g:name)");
        }
        return p.getUniqueId();
    }

    /** The player's name when the server knows it, else the id, which {@code owners} and {@code members} take as well. */
    private static String playerName(UUID id) {
        OfflinePlayer p = Bukkit.getOfflinePlayer(id);
        return p == null || p.getName() == null ? id.toString() : p.getName();
    }

    private static Map<String, Object> flagValues(Args a) {
        if (!a.has("flags")) return null;
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : a.object("flags").entrySet()) {
            String name = e.getKey().toLowerCase(Locale.ROOT);
            // WorldGuard Extra Flags runs these as the server console: a region must not become a way to do that.
            if (name.contains("command-on") && !e.getValue().isJsonNull()) {
                throw new EditException("flag '" + name + "' runs commands and can only be set in game");
            }
            out.put(name, value(e.getValue()));
        }
        return out;
    }

    private static Object value(JsonElement e) {
        if (e.isJsonNull()) return null;
        return GSON.fromJson(e, Object.class);
    }

    /**
     * Keeps the boxes of a region that is about to lose them: there are too many for the log or a result. The file is
     * a list of what {@code set} takes, so a script can put them back.
     */
    static void backup(BuildService service, RegionGuard guard, String world, RegionSpec r) {
        JsonArray all = new JsonArray();
        JsonObject first = json(r);
        first.remove("more_boxes");
        all.add(first);
        int i = 2;
        for (Box b : guard.pieces(world, r.name())) {
            JsonObject piece = new JsonObject();
            piece.addProperty("name", r.name() + "_" + i++);
            piece.add("region", Tools.region(b));
            piece.addProperty("parent", r.name());
            if (r.priority() != 0) piece.addProperty("priority", r.priority());
            all.add(piece);
        }
        Path dir = service.dataDir().resolve("region-backups");
        // Region names may hold a slash.
        Path file = dir.resolve(System.currentTimeMillis() + "-" + r.name().replaceAll("[^A-Za-z0-9_-]", "-") + ".json");
        try {
            Files.createDirectories(dir);
            Files.writeString(file, GSON.toJson(all));
        } catch (IOException e) {
            throw new EditException("could not back up the boxes of region '" + r.name() + "' first, so nothing was changed: " + e.getMessage(), e);
        }
        service.log("The " + all.size() + " boxes WorldGuard region " + r.name() + " had are in " + file);
    }

    // ---- results ----

    /** A region in the form {@code set} takes, so what a result shows can be given back. Defaults are left out. */
    static JsonObject json(RegionSpec r) {
        JsonObject o = new JsonObject();
        o.addProperty("name", r.name());
        addShape(o, r);
        if (r.pieces() > 0) o.addProperty("more_boxes", r.pieces());
        if (r.priority() != 0) o.addProperty("priority", r.priority());
        if (!r.parent().isEmpty()) o.addProperty("parent", r.parent());
        if (!r.owners().isEmpty()) o.add("owners", json(r.owners()));
        if (!r.members().isEmpty()) o.add("members", json(r.members()));
        if (!r.flags().isEmpty()) o.add("flags", GSON.toJsonTree(r.flags()));
        return o;
    }

    private static void addShape(JsonObject o, RegionSpec r) {
        if (r.points() != null) {
            o.add("points", GSON.toJsonTree(r.points()));
            JsonArray y = new JsonArray();
            y.add(r.bounds().min().y());
            y.add(r.bounds().max().y());
            o.add("y", y);
        } else if (r.bounds() != null) {
            o.add("region", Tools.region(r.bounds()));
        }
    }

    private static JsonArray json(RegionSpec.Members m) {
        JsonArray out = new JsonArray();
        m.players().forEach(id -> out.add(playerName(id)));
        m.names().forEach(out::add);
        m.groups().forEach(g -> out.add("g:" + g));
        return out;
    }

    /** What {@code change} replaced, and nothing else: setting it again takes the change back. */
    private static JsonObject changed(RegionSpec old, RegionSpec change) {
        JsonObject o = new JsonObject();
        o.addProperty("name", old.name());
        if (change.bounds() != null && old.pieces() > 0) o.addProperty("shape", "was " + (old.pieces() + 1) + " boxes, saved in plugins/AIBuilder/region-backups");
        else if (change.bounds() != null) addShape(o, old);
        if (change.priority() != null) o.addProperty("priority", old.priority());
        if (change.parent() != null) o.addProperty("parent", old.parent());
        if (change.owners() != null) o.add("owners", json(old.owners()));
        if (change.members() != null) o.add("members", json(old.members()));
        if (change.flags() != null) {
            JsonObject flags = new JsonObject();
            JsonArray unset = new JsonArray(); // apart, because null is left out of the text Claude reads
            for (String name : change.flags().keySet()) {
                if (old.flags().containsKey(name)) flags.add(name, GSON.toJsonTree(old.flags().get(name)));
                else unset.add(name);
            }
            if (!flags.isEmpty()) o.add("flags", flags);
            if (!unset.isEmpty()) o.add("flags_not_set", unset);
        }
        return o;
    }

    private static void addWas(JsonObject out, JsonArray was) {
        // The change is made, so a long answer must not turn into an error about its size.
        if (GSON.toJson(was).length() > MAX_WAS) out.addProperty("was", "too long to repeat; it is in the server log");
        else out.add("was", was);
    }

    /**
     * Regions that share ground at the same priority count together, so a plot in a town keeps its members out unless
     * it goes above the town or is its child. That is the usual mistake, and it is not visible in either region.
     */
    private static void addOverlaps(JsonObject out, RegionGuard guard, String world, List<RegionSpec> changes) {
        JsonObject found = new JsonObject();
        Map<String, Box> all = guard.regions(world);
        Map<String, RegionSpec> infos = new LinkedHashMap<>();
        for (RegionSpec s : changes) {
            if (found.size() >= MAX_OVERLAPS) break;
            if (s.bounds() == null && s.priority() == null && s.parent() == null) continue;
            RegionSpec me = guard.info(world, s.name()).orElse(null);
            if (me == null || me.bounds() == null) continue;
            List<Box> mine = boxes(guard, world, me);
            Box around = all.getOrDefault(me.name(), me.bounds());
            JsonArray with = new JsonArray();
            for (Map.Entry<String, Box> e : all.entrySet()) {
                if (with.size() >= MAX_OVERLAPS) break;
                if (e.getKey().equalsIgnoreCase(me.name()) || !touch(around, e.getValue())) continue;
                RegionSpec other = infos.computeIfAbsent(e.getKey(), n -> guard.info(world, n).orElse(null));
                if (other == null || !other.priority().equals(me.priority())) continue;
                if (isInside(guard, world, me, other.name()) || isInside(guard, world, other, me.name())) continue;
                List<Box> theirs = boxes(guard, world, other);
                if (mine.stream().noneMatch(m -> theirs.stream().anyMatch(t -> touch(m, t)))) continue;
                with.add(other.name());
            }
            if (!with.isEmpty()) found.add(me.name(), with);
        }
        if (found.isEmpty()) return;
        out.add("same_priority_overlaps", found);
        out.addProperty("hint", "where these overlap, players need to be members of both; give the inner region a higher priority or make the outer one its parent");
    }

    private static List<Box> boxes(RegionGuard guard, String world, RegionSpec r) {
        List<Box> out = new ArrayList<>(r.pieces() == 0 ? List.of() : guard.pieces(world, r.name()));
        out.add(r.bounds());
        return out;
    }

    private static boolean isInside(RegionGuard guard, String world, RegionSpec child, String ancestor) {
        for (RegionSpec at = child; at != null && !at.parent().isEmpty(); at = guard.info(world, at.parent()).orElse(null)) {
            if (at.parent().equalsIgnoreCase(ancestor)) return true;
        }
        return false;
    }

    private static boolean touch(Box a, Box b) {
        return a.min().x() <= b.max().x() && b.min().x() <= a.max().x() && a.min().y() <= b.max().y() && b.min().y() <= a.max().y()
                && a.min().z() <= b.max().z() && b.min().z() <= a.max().z();
    }
}
