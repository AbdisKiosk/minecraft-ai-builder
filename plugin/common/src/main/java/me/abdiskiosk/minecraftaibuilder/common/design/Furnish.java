package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Blend;
import me.abdiskiosk.minecraftaibuilder.common.BlockTraits;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.RegionCodec;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Furnishes a room: pieces along its walls and in its middle, clear of doors, stairs and windows, and never so that
 * a part of the floor is cut off. It plans from the room as it stands, so the walls may be from the same call.
 */
public final class Furnish {

    /**
     * Pieces as {@code name max: u,y,w state; ...}: u along the wall, y up from the floor, w out from the wall (0 is
     * against it). {in} faces the wall, {out} the room, {left} and {right} along the wall; {role} is the style's block
     * and a|b the first the server has. Names that start with "mid" stand free in the room, turned with it.
     */
    private static final Map<String, String[]> ROOMS = new LinkedHashMap<>();

    private static final String BOOKS = "books 3: 0,0,0 bookshelf; 0,1,0 bookshelf; 1,0,0 bookshelf; 1,1,0 bookshelf";
    private static final String PLANT = "plant 2: 0,0,0 potted_fern|flower_pot";
    private static final String CHEST = "chest 1: 0,0,0 chest[facing={out}]";
    private static final String TABLE = "mid table 6: 0,0,0 {fence}; 0,1,0 spruce_pressure_plate|oak_pressure_plate; -1,0,0 {trim_stairs}[facing={left}]; 1,0,0 {trim_stairs}[facing={right}]";

    static {
        ROOMS.put("bedroom", new String[]{
                "bed 1: 0,0,0 red_bed[facing={in},part=head]; 0,0,1 red_bed[facing={in},part=foot]; 1,0,0 red_bed[facing={in},part=head]; 1,0,1 red_bed[facing={in},part=foot];"
                        + " -1,0,0 {trim_slab}[type=top]; 2,0,0 {trim_slab}[type=top]; -1,1,0 {light}",
                "small bed 1: 0,0,0 red_bed[facing={in},part=head]; 0,0,1 red_bed[facing={in},part=foot]; 1,0,0 {trim_slab}[type=top]; 1,1,0 {light}",
                "wardrobe 1: 0,0,0 {trim}; 0,1,0 {trim}; 1,0,0 {trim}; 1,1,0 {trim}; 0,0,1 {shutter}[facing={out},open=true]; 0,1,1 {shutter}[facing={out},open=true];"
                        + " 1,0,1 {shutter}[facing={out},open=true]; 1,1,1 {shutter}[facing={out},open=true]",
                "desk 1: 0,0,0 {trim_slab}[type=top]; 1,0,0 {trim_slab}[type=top]; 0,0,1 {trim_stairs}[facing={out}]; 1,1,0 potted_poppy|flower_pot", CHEST, BOOKS, PLANT,
                "mid rug 1: carpet red_carpet"});
        ROOMS.put("kitchen", new String[]{
                "stove 1: 0,0,0 smoker[facing={out}]|furnace[facing={out}]; 1,0,0 furnace[facing={out}]; 2,0,0 crafting_table; 3,0,0 {trim_slab}[type=top]",
                "sink 1: 0,0,0 {trim_slab}[type=top]; 1,0,0 water_cauldron[level=3]|cauldron; 2,0,0 {trim_slab}[type=top]; 2,1,0 potted_fern|flower_pot",
                "stores 2: 0,0,0 barrel[facing=up]|chest[facing={out}]; 1,0,0 barrel[facing={out}]|bookshelf; 0,1,0 barrel[facing={out}]|air", TABLE, PLANT});
        ROOMS.put("living", new String[]{
                "fire 1: 0,0,0 {base}; 1,0,0 campfire[lit=true]|netherrack; 2,0,0 {base}; 0,1,0 {base}; 2,1,0 {base}; 1,1,0 iron_bars; 0,2,0 {base}; 1,2,0 {base}; 2,2,0 {base}",
                "sofa 2: 0,0,0 {trim_stairs}[facing={in}]; 1,0,0 {trim_stairs}[facing={in}]; 2,0,0 {trim_stairs}[facing={in}]; -1,0,0 {trim_slab}[type=top]; -1,1,0 {light}",
                BOOKS, PLANT, CHEST, "mid low table 1: 0,0,0 {trim_slab}[type=top]; 1,0,0 {trim_slab}[type=top]; 0,1,0 potted_poppy|flower_pot", "mid rug 1: carpet {rug}"});
        ROOMS.put("dining", new String[]{
                "mid long table 1: 0,0,0 {trim_slab}[type=top]; 1,0,0 {trim_slab}[type=top]; 2,0,0 {trim_slab}[type=top]; 0,0,1 {trim_stairs}[facing=south]; 1,0,1 {trim_stairs}[facing=south];"
                        + " 2,0,1 {trim_stairs}[facing=south]; 0,0,-1 {trim_stairs}[facing=north]; 1,0,-1 {trim_stairs}[facing=north]; 2,0,-1 {trim_stairs}[facing=north]; 1,1,0 {light}",
                "sideboard 2: 0,0,0 barrel[facing={out}]|chest[facing={out}]; 1,0,0 {trim_slab}[type=top]; 2,0,0 barrel[facing={out}]|chest[facing={out}]; 1,1,0 potted_poppy|flower_pot", PLANT, BOOKS});
        ROOMS.put("study", new String[]{
                "desk 1: 0,0,0 {trim_slab}[type=top]; 1,0,0 {trim_slab}[type=top]; 2,0,0 {trim_slab}[type=top]; 1,0,1 {trim_stairs}[facing={out}]; 0,1,0 {light}; 2,1,0 potted_fern|flower_pot",
                "tall books 4: 0,0,0 bookshelf; 0,1,0 bookshelf; 0,2,0 bookshelf; 1,0,0 bookshelf; 1,1,0 bookshelf; 1,2,0 bookshelf",
                "lectern 1: 0,0,0 lectern[facing={out}]|crafting_table", CHEST, PLANT, "mid rug 1: carpet {rug}"});
        ROOMS.put("library", new String[]{
                "tall books 12: 0,0,0 bookshelf; 0,1,0 bookshelf; 0,2,0 bookshelf; 1,0,0 bookshelf; 1,1,0 bookshelf; 1,2,0 bookshelf",
                "lectern 2: 0,0,0 lectern[facing={out}]|crafting_table", PLANT, TABLE});
        ROOMS.put("storage", new String[]{
                "barrels 6: 0,0,0 barrel[facing=up]|chest[facing={out}]; 0,1,0 barrel[facing={out}]|air; 1,0,0 barrel[facing={out}]|chest[facing={out}]",
                "chests 4: 0,0,0 chest[facing={out}]", "hay 2: 0,0,0 hay_block; 1,0,0 hay_block; 0,1,0 hay_block", "mid crates 2: 0,0,0 {trim}; 1,0,0 {trim}; 0,1,0 {trim}"});
        ROOMS.put("tavern", new String[]{
                "bar 1: 0,0,0 barrel[facing={out}]|bookshelf; 1,0,0 barrel[facing={out}]|bookshelf; 2,0,0 barrel[facing={out}]|bookshelf; 3,0,0 barrel[facing={out}]|bookshelf; 0,1,0 barrel[facing={out}]|bookshelf;"
                        + " 3,1,0 barrel[facing={out}]|bookshelf; 0,0,2 {trim_slab}[type=top]; 1,0,2 {trim_slab}[type=top]; 2,0,2 {trim_slab}[type=top]; 3,0,2 {trim_slab}[type=top]; 1,1,2 {light}",
                "fire 1: 0,0,0 {base}; 1,0,0 campfire[lit=true]|netherrack; 2,0,0 {base}; 0,1,0 {base}; 2,1,0 {base}; 1,1,0 iron_bars; 0,2,0 {base}; 1,2,0 {base}; 2,2,0 {base}", TABLE,
                "bench 2: 0,0,0 {trim_stairs}[facing={in}]; 1,0,0 {trim_stairs}[facing={in}]", PLANT});
        ROOMS.put("shop", new String[]{
                "counter 1: 0,0,2 {trim_slab}[type=top]; 1,0,2 {trim_slab}[type=top]; 2,0,2 {trim_slab}[type=top]; 0,0,0 barrel[facing={out}]|chest[facing={out}]; 1,0,0 barrel[facing={out}]|chest[facing={out}];"
                        + " 2,0,0 barrel[facing={out}]|chest[facing={out}]; 0,1,2 {light}",
                "shelf 6: 0,0,0 barrel[facing={out}]|bookshelf; 1,0,0 barrel[facing={out}]|bookshelf; 0,1,0 {trim_slab}[type=bottom]; 1,1,0 {trim_slab}[type=bottom]", CHEST, PLANT, "mid stand 2: 0,0,0 hay_block; 0,1,0 {rug}"});
        ROOMS.put("smithy", new String[]{
                "forge 1: 0,0,0 blast_furnace[facing={out}]|furnace[facing={out}]; 1,0,0 lava_cauldron|cauldron; 2,0,0 blast_furnace[facing={out}]|furnace[facing={out}]; 0,1,0 {base}; 2,1,0 {base}; 1,2,0 {base}; 0,2,0 {base}; 2,2,0 {base}",
                "bench 1: 0,0,0 smithing_table|crafting_table; 1,0,0 grindstone[face=floor,facing={out}]|crafting_table; 2,0,0 crafting_table",
                "quench 1: 0,0,0 water_cauldron[level=3]|cauldron", "mid anvil 1: 0,0,0 anvil", "barrels 2: 0,0,0 barrel[facing=up]|chest[facing={out}]", CHEST});
        ROOMS.put("bathroom", new String[]{
                "bath 1: 0,0,0 smooth_quartz_stairs[facing={left}]|quartz_stairs[facing={left}]; 1,0,0 smooth_quartz_slab[type=bottom]|quartz_slab[type=bottom]; 2,0,0 smooth_quartz_stairs[facing={right}]|quartz_stairs[facing={right}]",
                "sink 1: 0,0,0 water_cauldron[level=3]|cauldron", "shelf 1: 0,0,0 {trim_slab}[type=top]; 0,1,0 potted_fern|flower_pot", PLANT, "mid rug 1: carpet {rug}"});
    }

    private record Part(int u, int y, int w, String state) {
    }

    private record Piece(String name, int max, boolean free, String carpet, List<Part> parts) {
    }

    private Furnish() {
    }

    public static List<String> rooms() {
        return List.copyOf(ROOMS.keySet());
    }

    /** @param room the room's inside: its lowest layer is where furniture stands */
    public static Op.Late op(Box room, String type, Styles.Style style, Predicate<String> valid) {
        if (room.sizeY() < 2) throw new EditException("furnish needs a region at least 2 high, from the air just above the floor");
        List<Piece> pieces = pieces(type, style, valid);
        Set<String> patterns = new java.util.LinkedHashSet<>();
        for (Piece p : pieces) {
            if (p.carpet != null) patterns.add(p.carpet);
            for (Part part : p.parts) patterns.add(part.state.replaceAll("\\{(in|out|left|right)\\}", "north"));
        }
        // One block more on every side: the walls, their doors and the floor.
        Box read = Box.of(room.min().add(-1, -1, -1), room.max().add(1, 0, 1));
        return new Op.Late("furnish", room, read, List.copyOf(patterns), (seen, states) -> new Room(room, seen, states).furnish(pieces));
    }

    private static List<Piece> pieces(String type, Styles.Style style, Predicate<String> valid) {
        String[] texts = ROOMS.get(type);
        if (texts == null) throw new EditException("unknown room '" + type + "'; rooms: " + String.join(", ", ROOMS.keySet()));
        List<Piece> out = new ArrayList<>();
        for (String text : texts) {
            int colon = text.indexOf(": ");
            String head = text.substring(0, colon), body = text.substring(colon + 2);
            int space = head.lastIndexOf(' '), max = Integer.parseInt(head.substring(space + 1));
            String name = head.substring(0, space);
            if (body.startsWith("carpet ")) {
                out.add(new Piece(name, max, true, block(body.substring(7), style, valid), List.of()));
                continue;
            }
            List<Part> parts = new ArrayList<>();
            for (String part : body.split(";")) {
                String[] at = part.trim().split(" ", 2), n = at[0].split(",");
                String state = block(at[1], style, valid);
                if (!state.equals("air")) parts.add(new Part(Integer.parseInt(n[0]), Integer.parseInt(n[1]), Integer.parseInt(n[2]), state));
            }
            out.add(new Piece(name, max, name.startsWith("mid "), null, parts));
        }
        return out;
    }

    private static String block(String options, Styles.Style style, Predicate<String> valid) {
        String filled = options.replace("{rug}", "light_gray_carpet");
        for (String role : Styles.ROLES) {
            if (!filled.contains("{" + role + "}")) continue;
            String block = style.block(role);
            // On a table or a stool stands a small light; a full block of light would be a box on it.
            if (role.equals("light") && BlockTraits.solid(block)) block = "torch";
            filled = filled.replace("{" + role + "}", block);
        }
        return Styles.first(List.of(filled.split("\\|")), valid);
    }

    /** One room while it is being furnished. */
    private static final class Room {
        final Box room, seen;
        final String[] states;
        final int floor;
        /** Floor cells one can stand on; furniture takes them away. */
        final Set<Long> walk = new HashSet<>();
        final Set<Long> all = new HashSet<>();
        /** Cells that must stay free: in front of doors, and around stairs and ladders. */
        final Set<Long> keep = new HashSet<>();
        final Map<Vec3, String> placed = new LinkedHashMap<>();
        final Set<Vec3> taken = new HashSet<>();

        Room(Box room, Box seen, String[] states) {
            this.room = room;
            this.seen = seen;
            this.states = states;
            this.floor = room.min().y();
        }

        static long key(int x, int z) {
            return ((long) x << 32) | (z & 0xFFFFFFFFL);
        }

        String at(int x, int y, int z) {
            Vec3 p = new Vec3(x, y, z);
            return seen.contains(Box.of(p, p)) ? states[RegionCodec.index(seen, x, y, z)] : "air";
        }

        List<Op> furnish(List<Piece> pieces) {
            for (int x = room.min().x(); x <= room.max().x(); x++) {
                for (int z = room.min().z(); z <= room.max().z(); z++) {
                    if (RegionCodec.isAir(at(x, floor, z)) && RegionCodec.isAir(at(x, floor + 1, z)) && BlockTraits.solid(at(x, floor - 1, z))) {
                        all.add(key(x, z));
                    }
                }
            }
            if (all.isEmpty()) return List.of();
            largest();
            walk.addAll(all);
            for (int x = seen.min().x(); x <= seen.max().x(); x++) {
                for (int z = seen.min().z(); z <= seen.max().z(); z++) {
                    String low = at(x, floor, z);
                    if (low.contains("_door") || low.endsWith("fence_gate")) clear(x, z, 2);
                    else if (low.contains("_stairs") || low.startsWith("ladder")) clear(x, z, 1);
                }
            }
            for (Piece p : pieces) {
                if (p.name.equals("small bed") && placed.values().stream().anyMatch(s -> s.contains("_bed"))) continue;
                if (p.carpet != null) carpet(p.carpet);
                else if (p.free) middle(p);
                else walls(p);
            }
            Canvas c = new Canvas();
            placed.forEach(c::set);
            return c.ops();
        }

        void clear(int x, int z, int r) {
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) if (Math.abs(dx) + Math.abs(dz) <= r) keep.add(key(x + dx, z + dz));
        }

        /** Tries a piece against every wall, the most sheltered spot first, until it stands {@code max} times. */
        void walls(Piece p) {
            record Spot(Side side, int x, int z, double score) {
            }
            List<Spot> spots = new ArrayList<>();
            for (long cell : all) {
                int x = (int) (cell >> 32), z = (int) cell;
                for (Side side : Side.values()) { // the side the wall is on
                    if (!BlockTraits.solid(at(x + side.dx, floor, z + side.dz))) continue;
                    double corner = 0;
                    for (Side s : new Side[]{side.right(), side.right().opposite()}) if (!all.contains(key(x + s.dx, z + s.dz))) corner = 0.5;
                    spots.add(new Spot(side, x, z, corner + Blend.hash(x, floor + side.ordinal(), z, p.name.hashCode())));
                }
            }
            spots.sort(Comparator.comparingDouble((Spot s) -> -s.score).thenComparing(Spot::x).thenComparing(Spot::z).thenComparing(Spot::side));
            int count = Math.min(p.max, Math.max(1, (int) Math.ceil(p.max * all.size() / 60.0))), done = 0;
            for (Spot s : spots) {
                if (done >= count) return;
                if (place(p, s.x, s.z, s.side)) done++;
            }
        }

        /** Free-standing pieces on a grid about the middle, with room to walk around each. */
        void middle(Piece p) {
            int cx = (room.min().x() + room.max().x()) / 2, cz = (room.min().z() + room.max().z()) / 2, done = 0;
            List<int[]> spots = new ArrayList<>();
            for (int i = -8; i <= 8; i++) for (int j = -8; j <= 8; j++) spots.add(new int[]{cx + i * 4, cz + j * 4});
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) spots.add(new int[]{cx + i, cz + j});
            spots.sort(Comparator.comparingInt(s -> Math.abs(s[0] - cx) + Math.abs(s[1] - cz)));
            boolean turned = room.sizeZ() > room.sizeX();
            for (int[] s : spots) {
                if (done >= p.max) return;
                if (place(p, s[0], s[1], turned ? Side.WEST : Side.NORTH)) done++;
            }
        }

        /** @param wall the side the piece's back is to */
        boolean place(Piece p, int x, int z, Side wall) {
            Side along = wall.right();
            Side out = wall.opposite();
            Map<Vec3, String> cells = new LinkedHashMap<>();
            Set<Long> ground = new HashSet<>();
            for (Part part : p.parts) {
                int px = x + along.dx * part.u + out.dx * part.w, pz = z + along.dz * part.u + out.dz * part.w, py = floor + part.y;
                Vec3 at = new Vec3(px, py, pz);
                if (!room.contains(Box.of(at, at)) || taken.contains(at) || !RegionCodec.isAir(at(px, py, pz))) return false;
                long key = key(px, pz);
                if (part.y == 0) {
                    if (!walk.contains(key) || keep.contains(key)) return false;
                    ground.add(key);
                }
                if (!p.free && part.w == 0) {
                    String behind = at(px + wall.dx, py, pz + wall.dz);
                    // Tall furniture does not stand in front of a window or a door.
                    if (part.y == 0 ? !BlockTraits.solid(behind) : behind.contains("glass") || behind.contains("_door")) return false;
                }
                cells.put(at, turn(part.state, wall, along, p.free));
            }
            if (p.free && !roomAround(ground)) return false;
            walk.removeAll(ground);
            if (!connected()) {
                walk.addAll(ground);
                return false;
            }
            placed.putAll(cells);
            taken.addAll(cells.keySet());
            return true;
        }

        private static String turn(String state, Side wall, Side along, boolean free) {
            String s = state.replace("{in}", wall.key()).replace("{out}", wall.opposite().key())
                    .replace("{right}", along.key()).replace("{left}", along.opposite().key());
            if (!free || wall == Side.NORTH) return s;
            // Free pieces are written for a wall to the north; turn what they say outright a quarter with them.
            return s.replace("facing=south", "facing=@").replace("facing=north", "facing=west").replace("facing=@", "facing=east");
        }

        private boolean roomAround(Set<Long> ground) {
            for (long cell : ground) {
                int x = (int) (cell >> 32), z = (int) cell;
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    long k = key(x + dx, z + dz);
                    if (!ground.contains(k) && !walk.contains(k)) return false;
                }
            }
            return true;
        }

        /** Whether one can still walk from any free floor cell to any other. */
        private boolean connected() {
            if (walk.isEmpty()) return false;
            Set<Long> seenCells = new HashSet<>();
            ArrayDeque<Long> queue = new ArrayDeque<>();
            long start = walk.iterator().next();
            queue.add(start);
            seenCells.add(start);
            while (!queue.isEmpty()) {
                long cell = queue.poll();
                for (Side s : Side.values()) {
                    long next = key((int) (cell >> 32) + s.dx, (int) cell + s.dz);
                    if (walk.contains(next) && seenCells.add(next)) queue.add(next);
                }
            }
            return seenCells.size() == walk.size();
        }

        /** Leaves only the largest part of the floor one can walk around in; nooks beside it are not furnished. */
        private void largest() {
            Set<Long> best = new HashSet<>(), left = new HashSet<>(all);
            while (!left.isEmpty()) {
                Set<Long> part = new HashSet<>();
                ArrayDeque<Long> queue = new ArrayDeque<>(List.of(left.iterator().next()));
                part.add(queue.peek());
                while (!queue.isEmpty()) {
                    long cell = queue.poll();
                    for (Side s : Side.values()) {
                        long next = key((int) (cell >> 32) + s.dx, (int) cell + s.dz);
                        if (left.contains(next) && part.add(next)) queue.add(next);
                    }
                }
                left.removeAll(part);
                if (part.size() > best.size()) best = part;
            }
            all.retainAll(best);
        }

        /** A rug over what is left of the middle, up to 5x5. */
        void carpet(String state) {
            int cx = (room.min().x() + room.max().x()) / 2, cz = (room.min().z() + room.max().z()) / 2;
            int rx = Math.min(2, (room.sizeX() - 3) / 2), rz = Math.min(2, (room.sizeZ() - 3) / 2);
            for (int x = cx - rx; x <= cx + rx; x++) for (int z = cz - rz; z <= cz + rz; z++) {
                if (walk.contains(key(x, z)) && !keep.contains(key(x, z))) placed.put(new Vec3(x, floor, z), state);
            }
        }
    }
}
