package me.abdiskiosk.minecraftaibuilder.common;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A region plugin (WorldGuard): its regions are named places Claude can build in ("build a pillar in spawn"), and with
 * protection on, edits keep out of regions the acting player may not build in. The bridges implement it for WorldGuard
 * 6 and 7. Claude can also make and change regions through it. WorldGuard's region index is safe to use from any
 * thread, and so are these methods; WorldGuard saves changes to disk by itself.
 *
 * <p>An actor of {@code null} means nobody in particular, as for a script with no player online: it builds as a
 * non-member everywhere.
 */
public interface RegionGuard {

    /** At most this many regions are named when an edit is refused. */
    int MAX_NAMED = 5;

    /** e.g. "WorldGuard 7.0.9" */
    String name();

    /**
     * For protection: the regions that keep {@code actor} from building somewhere in {@code box}, at most
     * {@link #MAX_NAMED}; empty when it may change all of it. This follows the plugin's own rules (owners, members,
     * priorities, parents, the build flags, the bypass permission), so a plot inside a protected town is buildable for
     * the plot's members.
     *
     * @throws EditException when the box crosses so many region edges that checking it would take too long
     */
    List<String> denied(UUID actor, String world, Box box);

    /**
     * Every region of {@code world} (not the world-wide one), by name, as bounding boxes. A region made of pieces (see
     * {@link RegionSpec#pieces}) is one entry, with the box around all of them.
     */
    Map<String, Box> regions(String world);

    /** The bounding box of one region, its pieces included, by its name. */
    Optional<Box> region(String world, String name);

    /** Everything about one region, the world-wide {@link RegionSpec#GLOBAL} included once it has been set up. */
    Optional<RegionSpec> info(String world, String name);

    /**
     * Creates the regions that do not exist (they need bounds) and changes the given fields of those that do. All of
     * them are checked first, so a refused call changes nothing.
     */
    void set(String world, List<RegionSpec> changes);

    /** Removes regions; those that had one as their parent stay, without a parent. Pieces go with their region. Names that do not exist are refused. */
    void remove(String world, Collection<String> names);

    /** The boxes of a region's pieces, without its own; empty for an ordinary region. */
    List<Box> pieces(String world, String name);

    /** Replaces the pieces of an existing region. They have it as parent, so its members and flags count in them too. */
    void setPieces(String world, String name, List<Box> boxes);

    /** Every flag this server knows, by name, with the kind of value it takes, e.g. "state". */
    Map<String, String> flags();

    /** Whether {@code actor} is exempt from the regions of {@code world} (worldguard.region.bypass.&lt;world&gt;). */
    boolean bypasses(UUID actor, String world);
}
