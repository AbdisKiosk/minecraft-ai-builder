package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.BlockTraits;
import me.abdiskiosk.minecraftaibuilder.common.RegionCodec;
import me.abdiskiosk.minecraftaibuilder.common.RegionLint;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What makes a build look generated, found without a picture: walls without depth, big surfaces of one block, roofs
 * cut off at the wall, glass level with the wall, rooms with nothing in them, doors that lead nowhere. Unlike
 * {@link RegionLint}'s these are advice; a style may want them. Blocks outside the box are unknown and never judged.
 */
public final class DesignLint {

    public static final List<String> KINDS = List.of("flat", "plain", "eaves", "flush", "empty", "blocked");

    /** A flat stretch is this wide and high at least. */
    private static final int WIDE = 8, HIGH = 3;
    private static final int PLAIN_AREA = 40, ROOM = 12;

    private static final Set<String> NATURAL = Set.of("stone", "dirt", "grass_block", "coarse_dirt", "podzol", "sand", "red_sand", "gravel", "clay",
            "water", "lava", "bedrock", "deepslate", "tuff", "snow_block", "ice", "packed_ice", "mud", "moss_block", "netherrack", "end_stone",
            "sandstone", "andesite", "diorite", "granite", "mycelium", "rooted_dirt", "dirt_path", "farmland", "hay_block");
    private static final Set<String> FURNITURE = Set.of("crafting_table", "bookshelf", "barrel", "furnace", "smoker", "blast_furnace", "loom",
            "cartography_table", "fletching_table", "smithing_table", "jukebox", "note_block", "composter", "chiseled_bookshelf", "hay_block");

    private final Box box;
    private final String[] states;
    private final int sx, sy, sz;
    private final Map<String, String> types = new HashMap<>();
    private final Map<String, Boolean> solid = new HashMap<>();

    private DesignLint(Box box, String[] states) {
        this.box = box;
        this.states = states;
        sx = box.sizeX();
        sy = box.sizeY();
        sz = box.sizeZ();
    }

    /** @param kinds which of {@link #KINDS} to run; null runs all */
    public static List<RegionLint.Issue> check(Box box, String[] states, Set<String> kinds, int maxAt) {
        DesignLint l = new DesignLint(box, states);
        Map<String, List<Vec3>> found = new LinkedHashMap<>();
        for (String kind : KINDS) if (kinds == null || kinds.contains(kind)) found.put(kind, new ArrayList<>());
        if (found.containsKey("flat") || found.containsKey("plain")) l.walls(found.get("flat"), found.get("plain"));
        if (found.containsKey("eaves")) l.eaves(found.get("eaves"));
        if (found.containsKey("flush")) l.flush(found.get("flush"));
        if (found.containsKey("empty")) l.rooms(found.get("empty"));
        if (found.containsKey("blocked")) l.doors(found.get("blocked"));
        List<RegionLint.Issue> out = new ArrayList<>();
        found.forEach((kind, at) -> {
            if (!at.isEmpty()) out.add(new RegionLint.Issue(kind, at.size(), List.copyOf(at.subList(0, Math.min(maxAt, at.size()))), hint(kind)));
        });
        return out;
    }

    private static String hint(String kind) {
        return switch (kind) {
            case "flat" -> "a stretch of wall " + WIDE + "+ wide with no window, pillar or ledge; add pillars or windows, or use facade";
            case "plain" -> "a big surface of one block; mix in two close blocks with noise: or a gradient:, unless the style is clean";
            case "eaves" -> "the roof stops at the wall; let it overhang by 1";
            case "flush" -> "full glass blocks level with the wall; panes, or a sill and frame one block out, give depth";
            case "empty" -> "a room with no furniture; furnish it";
            default -> "a door one cannot walk through: something stands in front of it or the ground is missing";
        };
    }

    private String state(int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz ? null : states[(y * sz + z) * sx + x];
    }

    private String type(int x, int y, int z) {
        String s = state(x, y, z);
        return s == null ? null : types.computeIfAbsent(s, RegionCodec::stripProperties);
    }

    private boolean air(int x, int y, int z) {
        String t = type(x, y, z);
        return t != null && RegionCodec.isAir(t);
    }

    private boolean solid(int x, int y, int z) {
        String s = state(x, y, z);
        return s != null && solid.computeIfAbsent(s, BlockTraits::solid);
    }

    private Vec3 pos(int x, int y, int z) {
        return box.min().add(x, y, z);
    }

    private static boolean built(String type) {
        return type != null && !NATURAL.contains(type) && !type.contains("leaves") && !type.endsWith("_ore") && !type.contains("glass");
    }

    /** Nothing at all straight above. */
    private boolean sky(int x, int y, int z) {
        for (int up = y; up < sy; up++) if (!air(x, up, z)) return false;
        return true;
    }

    /** In front of an outer wall: open to the sky there, or within two steps out, past an eave. */
    private boolean outside(int x, int y, int z, Side out) {
        for (int k = 0; k <= 2; k++) {
            if (!air(x + out.dx * k, y, z + out.dz * k)) return false;
            if (sky(x + out.dx * k, y, z + out.dz * k)) return true;
        }
        return false;
    }

    /** Outer wall faces that lie in one plane and touch are one surface. */
    private void walls(List<Vec3> flat, List<Vec3> plain) {
        for (Side side : Side.values()) {
            boolean ax = side.alongX();
            int us = ax ? sx : sz, planes = ax ? sz : sx;
            for (int plane = 0; plane < planes; plane++) {
                String[][] face = new String[sy][us];
                boolean any = false;
                for (int y = 0; y < sy; y++) {
                    for (int u = 0; u < us; u++) {
                        int x = ax ? u : plane, z = ax ? plane : u;
                        if (!solid(x, y, z) || !built(type(x, y, z)) || !air(x + side.dx, y, z + side.dz) || !outside(x + side.dx, y, z + side.dz, side)) continue;
                        face[y][u] = type(x, y, z);
                        any = true;
                    }
                }
                if (!any) continue;
                boolean[][] seen = new boolean[sy][us];
                for (int y = 0; y < sy; y++) {
                    for (int u = 0; u < us; u++) {
                        if (face[y][u] == null || seen[y][u]) continue;
                        surface(face, seen, y, u, ax, plane, flat, plain);
                    }
                }
            }
        }
    }

    private void surface(String[][] face, boolean[][] seen, int y0, int u0, boolean ax, int plane, List<Vec3> flat, List<Vec3> plain) {
        int us = face[0].length;
        List<int[]> cells = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        cells.add(new int[]{y0, u0});
        seen[y0][u0] = true;
        for (int i = 0; i < cells.size(); i++) {
            int y = cells.get(i)[0], u = cells.get(i)[1];
            counts.merge(face[y][u], 1, Integer::sum);
            for (int[] d : new int[][]{{0, 1}, {0, -1}, {1, 0}, {-1, 0}}) {
                int ny = y + d[0], nu = u + d[1];
                if (ny < 0 || nu < 0 || ny >= sy || nu >= us || face[ny][nu] == null || seen[ny][nu]) continue;
                seen[ny][nu] = true;
                cells.add(new int[]{ny, nu});
            }
        }
        // The lowest place where WIDE x HIGH faces are all there.
        int[] first = null;
        for (int[] c : cells) {
            if (first != null && (c[0] > first[0] || (c[0] == first[0] && c[1] >= first[1]))) continue;
            if (full(face, c[0], c[1])) first = c;
        }
        if (first != null && flat != null) flat.add(ax ? pos(first[1], first[0], plane) : pos(plane, first[0], first[1]));
        int most = counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        if (plain != null && first != null && cells.size() >= PLAIN_AREA && most >= cells.size() * 0.95) {
            plain.add(ax ? pos(first[1], first[0], plane) : pos(plane, first[0], first[1]));
        }
    }

    private static boolean full(String[][] face, int y, int u) {
        if (y + HIGH > face.length || u + WIDE > face[0].length) return false;
        for (int dy = 0; dy < HIGH; dy++) for (int du = 0; du < WIDE; du++) if (face[y + dy][u + du] == null) return false;
        return true;
    }

    /** A roof stair straight on top of an outer wall with nothing in front of it. One coordinate per run. */
    private void eaves(List<Vec3> out) {
        for (Side side : Side.values()) {
            for (int y = 1; y < sy; y++) {
                for (int plane = 0; plane < (side.alongX() ? sz : sx); plane++) {
                    int run = 0; // a pillar alone under the eave is not a wall
                    for (int u = 0; u < (side.alongX() ? sx : sz); u++) {
                        int x = side.alongX() ? u : plane, z = side.alongX() ? plane : u;
                        String s = state(x, y, z);
                        boolean cut = s.contains("_stairs[") && s.contains("facing=" + side.opposite().key()) && !s.contains("half=top")
                                && solid(x, y - 1, z) && built(type(x, y - 1, z)) && air(x + side.dx, y, z + side.dz) && air(x + side.dx, y - 1, z + side.dz)
                                && y >= 3 && solid(x, y - 2, z) && air(x + side.dx, y - 2, z + side.dz) && solid(x, y - 3, z) && sky(x, y + 1, z) && sky(x + side.dx, y, z + side.dz);
                        run = cut ? run + 1 : 0;
                        if (run == 3) out.add(side.alongX() ? pos(x - 2, y, z) : pos(x, y, z - 2));
                    }
                }
            }
        }
    }

    private void flush(List<Vec3> out) {
        for (int y = 0; y < sy; y++) for (int z = 0; z < sz; z++) for (int x = 0; x < sx; x++) {
            String t = type(x, y, z);
            if (!t.endsWith("glass")) continue;
            for (Side s : Side.values()) {
                Side a = s.right(), b = a.opposite();
                boolean start = solid(x + b.dx, y, z + b.dz) && built(type(x + b.dx, y, z + b.dz)) && !(y > 0 && type(x, y - 1, z).endsWith("glass"));
                if (start && air(x + s.dx, y, z + s.dz) && outside(x + s.dx, y, z + s.dz, s) && air(x + b.dx + s.dx, y, z + b.dz + s.dz)
                        && y > 0 && air(x + s.dx, y - 1, z + s.dz)) {
                    out.add(pos(x, y, z));
                    break;
                }
            }
        }
    }

    /** Roofed floors of a room's size with next to nothing standing on them. */
    private void rooms(List<Vec3> out) {
        boolean[] seen = new boolean[sx * sy * sz];
        for (int y = 1; y < sy - 1; y++) for (int z = 0; z < sz; z++) for (int x = 0; x < sx; x++) {
            if (seen[(y * sz + z) * sx + x] || !floor(x, y, z)) continue;
            List<int[]> cells = new ArrayList<>();
            Set<Long> things = new java.util.HashSet<>();
            boolean edge = false;
            seen[(y * sz + z) * sx + x] = true;
            cells.add(new int[]{x, z});
            for (int i = 0; i < cells.size(); i++) {
                int cx = cells.get(i)[0], cz = cells.get(i)[1];
                for (Side s : Side.values()) {
                    int nx = cx + s.dx, nz = cz + s.dz;
                    if (state(nx, y, nz) == null) {
                        edge = true; // goes on outside the box, or is outdoors
                        continue;
                    }
                    if (floor(nx, y, nz)) {
                        int index = (y * sz + nz) * sx + nx;
                        if (!seen[index]) {
                            seen[index] = true;
                            cells.add(new int[]{nx, nz});
                        }
                        continue;
                    }
                    String t = type(nx, y, nz);
                    if (RegionCodec.isAir(t)) {
                        if (sky(nx, y, nz)) edge = true;
                    } else if (thing(nx, y, nz)) {
                        things.add(((long) nx << 32) | nz);
                    }
                }
            }
            if (!edge && cells.size() >= ROOM && things.size() < Math.max(1, cells.size() / 20)) out.add(pos(x, y, z));
        }
    }

    private boolean floor(int x, int y, int z) {
        return air(x, y, z) && air(x, y + 1, z) && solid(x, y - 1, z) && built(type(x, y - 1, z)) && !sky(x, y, z);
    }

    private boolean thing(int x, int y, int z) {
        String t = type(x, y, z);
        if (FURNITURE.contains(t)) return true;
        return !solid(x, y, z) && !t.contains("glass") && !t.contains("_door") && !t.endsWith("torch") && !t.endsWith("lantern") && !t.equals("ladder")
                && !t.endsWith("_wall");
    }

    private void doors(List<Vec3> out) {
        for (int y = 1; y < sy - 1; y++) for (int z = 0; z < sz; z++) for (int x = 0; x < sx; x++) {
            String s = state(x, y, z);
            if (!type(x, y, z).endsWith("_door") || s.contains("half=upper")) continue;
            Side facing = Side.NORTH;
            for (Side d : Side.values()) if (s.contains("facing=" + d.key())) facing = d;
            for (Side d : new Side[]{facing, facing.opposite()}) {
                int nx = x + d.dx, nz = z + d.dz;
                if (state(nx, y, nz) == null) continue;
                boolean wall = solid(nx, y + 1, nz);
                boolean pit = y >= 3 && air(nx, y, nz) && air(nx, y - 1, nz) && air(nx, y - 2, nz) && air(nx, y - 3, nz);
                if (wall || pit) {
                    out.add(pos(x, y, z));
                    break;
                }
            }
        }
    }
}
