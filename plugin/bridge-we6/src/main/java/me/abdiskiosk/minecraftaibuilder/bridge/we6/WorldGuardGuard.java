package me.abdiskiosk.minecraftaibuilder.bridge.we6;

import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.BlockVector2D;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.domains.Association;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.association.Associables;
import com.sk89q.worldguard.protection.association.RegionAssociable;
import com.sk89q.worldguard.protection.flags.DefaultFlag;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.LocationFlag;
import com.sk89q.worldguard.protection.flags.RegionGroupFlag;
import com.sk89q.worldguard.protection.flags.SetFlag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.RemovalStrategy;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionType;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.GuardScan;
import me.abdiskiosk.minecraftaibuilder.common.RegionGuard;
import me.abdiskiosk.minecraftaibuilder.common.RegionSpec;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/** WorldGuard 6.1+ (with WorldEdit 6). Loaded by the plugin only when WorldGuard is installed. */
public final class WorldGuardGuard implements RegionGuard {

    private static final String PROBE = "__aibuilder_probe__";

    private final WorldGuardPlugin plugin = WorldGuardPlugin.inst();

    @Override
    public String name() {
        return "WorldGuard " + plugin.getDescription().getVersion();
    }

    @Override
    public List<String> denied(UUID actor, String world, Box box) {
        RegionManager regions = manager(world);
        if (regions == null) return List.of(); // regions are off in this world
        if (bypasses(actor, world)) return List.of();
        return denied(regions, associable(actor, actor == null ? null : Bukkit.getPlayer(actor)), box);
    }

    @Override
    public boolean bypasses(UUID actor, String world) {
        Player player = actor == null ? null : Bukkit.getPlayer(actor);
        return player != null && player.hasPermission("worldguard.region.bypass." + world);
    }

    /** {@link #denied(UUID, String, Box)} once the world's regions and the actor are known. */
    static List<String> denied(RegionManager regions, RegionAssociable who, Box box) {
        ProtectedCuboidRegion probe = new ProtectedCuboidRegion(PROBE, vec(box.min()), vec(box.max()));
        List<Shape> shapes = new ArrayList<>();
        for (ProtectedRegion r : regions.getApplicableRegions(probe)) {
            if (!(r instanceof GlobalProtectedRegion)) shapes.add(new Shape(r));
        }
        return GuardScan.denied(box, shapes, p -> {
            ApplicableRegionSet here = regions.getApplicableRegions(vec(p));
            if (here.testState(who, DefaultFlag.BUILD, DefaultFlag.BLOCK_PLACE, DefaultFlag.BLOCK_BREAK)) return null;
            return here.getRegions().stream().max(Comparator.comparingInt(ProtectedRegion::getPriority))
                    .map(ProtectedRegion::getId).orElse(ProtectedRegion.GLOBAL_REGION);
        }, MAX_NAMED, GuardScan.MAX_CELLS);
    }

    @Override
    public Map<String, Box> regions(String world) {
        RegionManager regions = manager(world);
        return regions == null ? Map.of() : regions(regions);
    }

    static Map<String, Box> regions(RegionManager regions) {
        Map<String, Box> out = new TreeMap<>();
        for (ProtectedRegion r : regions.getRegions().values()) {
            if (r instanceof GlobalProtectedRegion) continue;
            out.merge(isPiece(r) ? r.getParent().getId() : r.getId(), box(r), RegionSpec::around);
        }
        return out;
    }

    @Override
    public Optional<Box> region(String world, String name) {
        RegionManager regions = manager(world);
        if (regions == null) return Optional.empty();
        ProtectedRegion r = regions.getRegion(name);
        if (r == null || r instanceof GlobalProtectedRegion) return Optional.empty();
        return Optional.of(piecesOf(regions, r).stream().map(WorldGuardGuard::box).reduce(box(r), RegionSpec::around));
    }

    @Override
    public Optional<RegionSpec> info(String world, String name) {
        RegionManager regions = manager(world);
        return regions == null ? Optional.empty() : info(regions, name);
    }

    static Optional<RegionSpec> info(RegionManager regions, String name) {
        ProtectedRegion r = regions.getRegion(name);
        if (r == null) return Optional.empty();
        List<int[]> points = null;
        if (r.getType() == RegionType.POLYGON) {
            points = new ArrayList<>();
            for (BlockVector2D p : r.getPoints()) points.add(new int[]{p.getBlockX(), p.getBlockZ()});
        }
        Map<String, Object> flags = new TreeMap<>();
        r.getFlags().forEach((flag, value) -> flags.put(flag.getName(), marshal(flag, value)));
        return Optional.of(new RegionSpec(r.getId(), r instanceof GlobalProtectedRegion ? null : box(r), points, r.getPriority(),
                r.getParent() == null ? "" : r.getParent().getId(), members(r.getOwners()), members(r.getMembers()), flags,
                piecesOf(regions, r).size()));
    }

    @Override
    public synchronized void set(String world, List<RegionSpec> changes) {
        set(managerOrThrow(world), registry(), changes, world);
    }

    /** One change, checked and parsed: applying it cannot fail. */
    private record Change(RegionSpec spec, ProtectedRegion old, ProtectedRegion region, Map<Flag<?>, Object> flags) {
    }

    static void set(RegionManager regions, Iterable<? extends Flag<?>> known, List<RegionSpec> specs, String world) {
        Map<String, Change> changes = new LinkedHashMap<>();
        for (RegionSpec s : specs) {
            try {
                if (changes.put(RegionSpec.key(s.name()), change(regions, known, s, world)) != null) {
                    throw new EditException("is given twice");
                }
            } catch (EditException e) {
                throw new EditException("region '" + s.name() + "': " + e.getMessage(), e);
            }
        }
        Map<String, String> parents = new HashMap<>();
        for (ProtectedRegion r : regions.getRegions().values()) {
            if (r.getParent() != null) parents.put(RegionSpec.key(r.getId()), RegionSpec.key(r.getParent().getId()));
        }
        for (RegionSpec s : specs) {
            if (s.parent() != null && !s.parent().isEmpty() && !changes.containsKey(RegionSpec.key(s.parent()))
                    && regions.getRegion(s.parent()) == null) {
                throw new EditException("region '" + s.name() + "': no region '" + s.parent() + "' to be its parent");
            }
        }
        RegionSpec.checkParents(RegionSpec.parentsAfter(parents, specs));

        // A new shape is a new object. WorldGuard adds a region's parent back along with it, so nothing may keep
        // pointing at the object it replaces.
        Map<ProtectedRegion, ProtectedRegion> replaced = new IdentityHashMap<>();
        List<ProtectedRegion> all = new ArrayList<>(regions.getRegions().values());
        for (Change c : changes.values()) {
            if (c.old() != null && c.old() != c.region()) {
                copy(c.old(), c.region());
                replaced.put(c.old(), c.region());
                all.add(c.region());
            }
        }
        for (ProtectedRegion r : all) {
            ProtectedRegion parent = replaced.get(r.getParent());
            if (parent != null) setParent(r, parent);
        }
        for (Change c : changes.values()) {
            if (c.spec().parent() != null) c.region().clearParent();
        }
        for (Change c : changes.values()) {
            RegionSpec s = c.spec();
            ProtectedRegion r = c.region();
            if (s.parent() != null && !s.parent().isEmpty()) {
                Change parent = changes.get(RegionSpec.key(s.parent()));
                setParent(r, parent != null ? parent.region() : regions.getRegion(s.parent()));
            }
            // Before anything changes, as they are told apart by what they share with their parent. They get its members
            // and flags, but not its priority, and a flag of their own would hide the new one.
            for (ProtectedRegion p : piecesOf(regions, r)) {
                if (s.priority() != null) p.setPriority(s.priority());
                c.flags().keySet().forEach(flag -> setFlag(p, flag, null));
            }
            if (s.priority() != null) r.setPriority(s.priority());
            if (s.owners() != null) r.setOwners(domain(s.owners()));
            if (s.members() != null) r.setMembers(domain(s.members()));
            c.flags().forEach((flag, value) -> setFlag(r, flag, value));
        }
        changes.values().forEach(c -> regions.addRegion(c.region()));
    }

    private static Change change(RegionManager regions, Iterable<? extends Flag<?>> known, RegionSpec s, String world) {
        ProtectedRegion old = regions.getRegion(s.name()), region = old;
        if (s.name().equals(RegionSpec.GLOBAL)) {
            if (s.bounds() != null) throw new EditException("covers the whole world and has no shape");
            if (old == null) region = new GlobalProtectedRegion(RegionSpec.GLOBAL);
        } else if (s.bounds() != null) {
            if (old == null && !ProtectedRegion.isValidId(s.name())) {
                throw new EditException("a name is letters, digits and _ , ' - + /");
            }
            String id = old == null ? s.name() : old.getId();
            Vec3 min = s.bounds().min(), max = s.bounds().max();
            if (s.points() == null) {
                region = new ProtectedCuboidRegion(id, vec(min), vec(max));
            } else {
                List<BlockVector2D> points = new ArrayList<>();
                for (int[] p : s.points()) points.add(new BlockVector2D(p[0], p[1]));
                region = new ProtectedPolygonalRegion(id, points, min.y(), max.y());
            }
        } else if (old == null) {
            throw new EditException("does not exist; give \"region\" or \"points\" to create it");
        }
        Map<Flag<?>, Object> flags = new LinkedHashMap<>();
        if (s.flags() != null) {
            s.flags().forEach((name, value) -> {
                Flag<?> flag = flag(known, name);
                flags.put(flag, value == null ? null : unmarshal(flag, value, world));
            });
        }
        return new Change(s, old, region, flags);
    }

    /** A flag by its name; "pvp-group" is who the pvp flag counts for. */
    private static Flag<?> flag(Iterable<? extends Flag<?>> known, String name) {
        String wanted = RegionSpec.key(name);
        for (Flag<?> f : known) {
            if (f.getName().equalsIgnoreCase(wanted)) return f;
            if (f.getRegionGroupFlag() != null && f.getRegionGroupFlag().getName().equalsIgnoreCase(wanted)) return f.getRegionGroupFlag();
        }
        throw new EditException("unknown flag '" + name + "'; flags=<word> finds flags");
    }

    /**
     * The value as WorldGuard would load it from its own file. Unlike the parser of its /rg flag command, that is the
     * same in every WorldGuard version and needs no player.
     */
    private static Object unmarshal(Flag<?> flag, Object value, String world) {
        Object in = value;
        if (flag instanceof StateFlag && "none".equals(value)) return null;
        if (flag instanceof LocationFlag && value instanceof List<?> at && at.size() == 3) {
            in = new HashMap<>(Map.of("world", world, "x", at.get(0), "y", at.get(1), "z", at.get(2), "yaw", 0, "pitch", 0));
        }
        Object out = flag.unmarshal(in);
        // Enum values are saved in upper case; sets drop what they do not know, which must not go unnoticed.
        if (out == null && in instanceof String text) out = flag.unmarshal(text.toUpperCase(Locale.ROOT));
        if (in instanceof Collection<?> all && out instanceof Collection<?> set && set.size() < new HashSet<>(all).size()) out = null;
        if (out == null) throw new EditException("flag " + flag.getName() + " (" + kind(flag) + ") does not take " + value);
        return out;
    }

    @Override
    public Map<String, String> flags() {
        Map<String, String> out = new TreeMap<>();
        for (Flag<?> f : registry()) out.put(f.getName(), kind(f));
        return out;
    }

    /** "state" for a StateFlag, and what to write for the kinds whose name does not say it. */
    private static String kind(Flag<?> flag) {
        if (flag instanceof StateFlag) return "allow|deny";
        if (flag instanceof LocationFlag) return "[x,y,z]";
        if (flag instanceof RegionGroupFlag) return "all|members|owners|non_members|non_owners";
        if (flag instanceof SetFlag) return "list";
        return flag.getClass().getSimpleName().replace("Flag", "").toLowerCase(Locale.ROOT);
    }

    /** WorldGuard 6.2 has a registry that other plugins add flags to; 6.1 only has its own flags. */
    @SuppressWarnings("unchecked")
    private Iterable<Flag<?>> registry() {
        try {
            return (Iterable<Flag<?>>) WorldGuardPlugin.class.getMethod("getFlagRegistry").invoke(plugin);
        } catch (ReflectiveOperationException e) {
            return Arrays.asList(DefaultFlag.getFlags());
        }
    }

    @Override
    public synchronized void remove(String world, Collection<String> names) {
        remove(managerOrThrow(world), names);
    }

    static void remove(RegionManager regions, Collection<String> names) {
        for (String name : names) {
            if (name.equals(RegionSpec.GLOBAL)) throw new EditException(name + " cannot be removed; clear its flags instead");
            if (!regions.hasRegion(name)) throw new EditException("no region '" + name + "'; nothing was removed");
        }
        for (String name : names) {
            ProtectedRegion r = regions.getRegion(name);
            if (r == null) continue; // went with the region it is a piece of
            for (ProtectedRegion p : piecesOf(regions, r)) regions.removeRegion(p.getId(), RemovalStrategy.UNSET_PARENT_IN_CHILDREN);
            regions.removeRegion(name, RemovalStrategy.UNSET_PARENT_IN_CHILDREN);
        }
    }

    /**
     * One box of a larger region: named after its parent with a number, at the same priority and with nothing of its
     * own. A plot "town_3" in "town" has members or a priority, so it is not one.
     */
    private static boolean isPiece(ProtectedRegion r) {
        ProtectedRegion parent = r.getParent();
        return parent != null && RegionSpec.isPieceName(r.getId(), parent.getId()) && !r.hasMembersOrOwners()
                && r.getPriority() == parent.getPriority() && parent.getFlags().entrySet().containsAll(r.getFlags().entrySet());
    }

    private static List<ProtectedRegion> piecesOf(RegionManager regions, ProtectedRegion of) {
        List<ProtectedRegion> out = new ArrayList<>();
        for (ProtectedRegion r : regions.getRegions().values()) {
            if (r.getParent() == of && isPiece(r)) out.add(r);
        }
        return out;
    }

    @Override
    public List<Box> pieces(String world, String name) {
        RegionManager regions = manager(world);
        ProtectedRegion r = regions == null ? null : regions.getRegion(name);
        return r == null ? List.of() : piecesOf(regions, r).stream().map(WorldGuardGuard::box).toList();
    }

    @Override
    public synchronized void setPieces(String world, String name, List<Box> boxes) {
        setPieces(managerOrThrow(world), name, boxes);
    }

    static void setPieces(RegionManager regions, String name, List<Box> boxes) {
        ProtectedRegion parent = regions.getRegion(name);
        if (parent == null) throw new EditException("no region '" + name + "'");
        Map<String, ProtectedRegion> old = new HashMap<>();
        for (ProtectedRegion p : piecesOf(regions, parent)) old.put(RegionSpec.key(p.getId()), p);
        List<ProtectedRegion> pieces = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            String id = parent.getId() + "_" + (i + 2);
            if (regions.hasRegion(id) && !old.containsKey(RegionSpec.key(id))) {
                throw new EditException("region '" + id + "' is in the way: it is not a piece of '" + name + "'");
            }
            old.remove(RegionSpec.key(id));
            ProtectedRegion p = new ProtectedCuboidRegion(id, vec(boxes.get(i).min()), vec(boxes.get(i).max()));
            p.setPriority(parent.getPriority());
            setParent(p, parent);
            pieces.add(p);
        }
        for (ProtectedRegion p : old.values()) regions.removeRegion(p.getId(), RemovalStrategy.UNSET_PARENT_IN_CHILDREN);
        pieces.forEach(regions::addRegion);
    }

    private RegionManager managerOrThrow(String world) {
        RegionManager regions = manager(world);
        if (regions == null) throw new EditException("WorldGuard regions are off in world '" + world + "'");
        return regions;
    }

    /** {@link ProtectedRegion#copyFrom} with nothing shared, so the old object keeps what it had. */
    private static void copy(ProtectedRegion from, ProtectedRegion to) {
        to.copyFrom(from);
        to.setOwners(new DefaultDomain(from.getOwners()));
        to.setMembers(new DefaultDomain(from.getMembers()));
    }

    private static void setParent(ProtectedRegion region, ProtectedRegion parent) {
        try {
            region.setParent(parent);
        } catch (ProtectedRegion.CircularInheritanceException e) {
            throw new EditException("region '" + region.getId() + "' would be its own parent", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <V> void setFlag(ProtectedRegion region, Flag<V> flag, Object value) {
        region.setFlag(flag, (V) value);
    }

    @SuppressWarnings("unchecked")
    private static <V> Object marshal(Flag<V> flag, Object value) {
        return flag.marshal((V) value);
    }

    private static RegionSpec.Members members(DefaultDomain d) {
        return new RegionSpec.Members(new LinkedHashSet<>(d.getUniqueIds()), new TreeSet<>(d.getPlayers()), new TreeSet<>(d.getGroups()));
    }

    private static DefaultDomain domain(RegionSpec.Members m) {
        DefaultDomain d = new DefaultDomain();
        m.players().forEach(d::addPlayer);
        m.names().forEach(d::addPlayer);
        m.groups().forEach(d::addGroup);
        return d;
    }

    private RegionManager manager(String world) {
        World w = Bukkit.getWorld(world);
        return w == null ? null : plugin.getRegionContainer().get(w);
    }

    /** The online player as WorldGuard sees them (groups included); otherwise owners and members by id only. */
    private RegionAssociable associable(UUID actor, Player player) {
        if (player != null) return plugin.wrapPlayer(player);
        return byId(actor);
    }

    /** Owners and members by id, through parent regions too, as WorldGuard does for a player. */
    static RegionAssociable byId(UUID actor) {
        if (actor == null) return Associables.constant(Association.NON_MEMBER);
        return list -> {
            Association best = Association.NON_MEMBER;
            for (ProtectedRegion r : list) {
                for (ProtectedRegion up = r; up != null; up = up.getParent()) {
                    if (up.getOwners().contains(actor)) return Association.OWNER;
                    if (up.getMembers().contains(actor)) best = Association.MEMBER;
                }
            }
            return best;
        };
    }

    private static Box box(ProtectedRegion r) {
        BlockVector min = r.getMinimumPoint(), max = r.getMaximumPoint();
        return Box.of(new Vec3(min.getBlockX(), min.getBlockY(), min.getBlockZ()),
                new Vec3(max.getBlockX(), max.getBlockY(), max.getBlockZ()));
    }

    private static BlockVector vec(Vec3 v) {
        return new BlockVector(v.x(), v.y(), v.z());
    }

    private record Shape(ProtectedRegion region, Box bounds) implements GuardScan.Shape {
        Shape(ProtectedRegion region) {
            this(region, box(region));
        }

        @Override
        public boolean cuboid() {
            return region.getType() == RegionType.CUBOID;
        }

        @Override
        public boolean contains(int x, int y, int z) {
            return region.contains(x, y, z);
        }
    }
}
