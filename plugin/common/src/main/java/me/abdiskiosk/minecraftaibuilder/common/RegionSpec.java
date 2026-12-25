package me.abdiskiosk.minecraftaibuilder.common;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A region of a region plugin: what one is ({@link RegionGuard#info}), or what to change about one
 * ({@link RegionGuard#set}), where null leaves a field as it is.
 *
 * @param bounds   the box; for a polygon its bounding box, of which only y counts; null for the world-wide region
 * @param points   the corners (x, z) of a polygon, null for a box
 * @param parent   the parent region's name, "" for none
 * @param flags    flag names to values as they are saved: strings, numbers, booleans, lists and maps. In a change, a
 *                 null value clears the flag and flags that are not named stay
 * @param pieces   how many more boxes the region is made of, for a shape that no single box or polygon has: regions
 *                 named "name_2", "name_3", ... with it as parent. Only in what {@link RegionGuard#info} returns
 */
public record RegionSpec(String name, Box bounds, List<int[]> points, Integer priority, String parent, Members owners,
                         Members members, Map<String, Object> flags, int pieces) {

    public RegionSpec(String name, Box bounds, List<int[]> points, Integer priority, String parent, Members owners,
                      Members members, Map<String, Object> flags) {
        this(name, bounds, points, priority, parent, owners, members, flags, 0);
    }

    /** Whether {@code name} is {@code parent} and a number, as the pieces of one region are called. */
    public static boolean isPieceName(String name, String parent) {
        if (!name.startsWith(parent + "_") || name.length() == parent.length() + 1) return false;
        for (int i = parent.length() + 1; i < name.length(); i++) if (!Character.isDigit(name.charAt(i))) return false;
        return true;
    }

    /** The box around both. */
    public static Box around(Box a, Box b) {
        return Box.of(Vec3.min(a.min(), b.min()), Vec3.max(a.max(), b.max()));
    }

    /** The region that covers a whole world; it has flags but no shape. */
    public static final String GLOBAL = "__global__";

    /** @param names players saved by name only, as very old WorldGuard regions have */
    public record Members(Set<UUID> players, Set<String> names, Set<String> groups) {
        public boolean isEmpty() {
            return players.isEmpty() && names.isEmpty() && groups.isEmpty();
        }
    }

    /** How region names are compared. */
    public static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * Throws when a region would end up inside itself; WorldGuard never returns from looking up such a region.
     *
     * @param parents each region's parent after the change, by {@link #key}; regions without one are left out
     */
    public static void checkParents(Map<String, String> parents) {
        Set<String> fine = new HashSet<>();
        for (String start : parents.keySet()) {
            Set<String> path = new HashSet<>();
            for (String at = start; at != null && !fine.contains(at); at = parents.get(at)) {
                if (!path.add(at)) throw new EditException("region '" + at + "' would be its own parent");
            }
            fine.addAll(path);
        }
    }

    /** {@code current} (region to parent, by key) with the parents that {@code changes} set. */
    public static Map<String, String> parentsAfter(Map<String, String> current, List<RegionSpec> changes) {
        Map<String, String> after = new HashMap<>(current);
        for (RegionSpec s : changes) {
            if (s.parent() == null) continue;
            if (s.parent().isEmpty()) after.remove(key(s.name()));
            else after.put(key(s.name()), key(s.parent()));
        }
        return after;
    }
}
