package me.abdiskiosk.minecraftaibuilder.bridge.we7;

import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.registry.SimpleFlagRegistry;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.index.PriorityRTreeIndex;
import com.sk89q.worldguard.protection.managers.storage.MemoryRegionDatabase;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.RegionSpec;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The region check against WorldGuard's own region index and flag rules, without a server. */
class WorldGuardGuardTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID STRANGER = UUID.randomUUID();

    private RegionManager regions;

    @BeforeEach
    void setUp() {
        regions = new RegionManager(new MemoryRegionDatabase(), new PriorityRTreeIndex.Factory(), new SimpleFlagRegistry());
        ProtectedRegion town = cuboid("town", 0, -64, 0, 99, 319, 99);
        ProtectedRegion plot = cuboid("plot", 20, 60, 20, 29, 90, 29);
        plot.setPriority(10);
        plot.getOwners().addPlayer(OWNER);
        ProtectedRegion square = cuboid("square", 40, -64, 40, 49, 319, 49);
        square.setPriority(10);
        square.setFlag(Flags.BUILD, StateFlag.State.ALLOW);
        ProtectedRegion hill = new ProtectedPolygonalRegion("hill", List.of(
                BlockVector2.at(200, 190), BlockVector2.at(210, 200), BlockVector2.at(200, 210), BlockVector2.at(190, 200)), 0, 255);
        regions.addRegion(town);
        regions.addRegion(plot);
        regions.addRegion(square);
        regions.addRegion(hill);
    }

    private static ProtectedRegion cuboid(String id, int x1, int y1, int z1, int x2, int y2, int z2) {
        return new ProtectedCuboidRegion(id, BlockVector3.at(x1, y1, z1), BlockVector3.at(x2, y2, z2));
    }

    private List<String> denied(UUID actor, int x1, int y1, int z1, int x2, int y2, int z2) {
        return WorldGuardGuard.denied(regions, WorldGuardGuard.byId(actor),
                Box.of(new Vec3(x1, y1, z1), new Vec3(x2, y2, z2)));
    }

    @Test
    void listsEveryRegionByNameWithItsBounds() {
        regions.addRegion(new GlobalProtectedRegion(ProtectedRegion.GLOBAL_REGION));
        Map<String, Box> all = WorldGuardGuard.regions(regions);
        assertEquals(List.of("hill", "plot", "square", "town"), List.copyOf(all.keySet()));
        assertEquals(Box.of(new Vec3(20, 60, 20), new Vec3(29, 90, 29)), all.get("plot"));
        assertEquals(Box.of(new Vec3(190, 0, 190), new Vec3(210, 255, 210)), all.get("hill"));
    }

    @Test
    void ownersBuildInTheirPlotInsideAProtectedTown() {
        assertEquals(List.of(), denied(OWNER, 20, 60, 20, 29, 90, 29));
        assertEquals(List.of("town"), denied(OWNER, 20, 60, 20, 30, 90, 29));
        assertEquals(List.of("town"), denied(OWNER, 25, 91, 25, 25, 91, 25), "above the plot");
    }

    @Test
    void othersAndScriptsWithoutAPlayerAreKeptOut() {
        assertEquals(List.of("plot"), denied(STRANGER, 22, 64, 22, 24, 66, 24));
        assertEquals(List.of("plot"), denied(null, 22, 64, 22, 24, 66, 24));
    }

    @Test
    void theBuildFlagLetsEveryoneIn() {
        assertEquals(List.of(), denied(STRANGER, 40, 64, 40, 49, 70, 49));
    }

    @Test
    void wildernessIsFreeUnlessTheGlobalRegionDeniesBuilding() {
        assertEquals(List.of(), denied(null, 500, 64, 500, 520, 70, 520));
        GlobalProtectedRegion global = new GlobalProtectedRegion(ProtectedRegion.GLOBAL_REGION);
        global.setFlag(Flags.BUILD, StateFlag.State.DENY);
        regions.addRegion(global);
        assertEquals(List.of(ProtectedRegion.GLOBAL_REGION), denied(null, 500, 64, 500, 520, 70, 520));
    }

    @Test
    void polygonsCountOnlyInsideTheirOutline() {
        assertEquals(List.of(), denied(STRANGER, 206, 64, 206, 210, 70, 210), "inside the bounds, outside the outline");
        assertEquals(List.of("hill"), denied(STRANGER, 200, 64, 200, 210, 70, 210));
    }

    @Test
    void membersOfAParentBuildInItsChildren() throws Exception {
        ProtectedRegion estate = cuboid("estate", 300, 0, 300, 399, 255, 399);
        estate.getMembers().addPlayer(OWNER);
        ProtectedRegion barn = cuboid("barn", 310, 60, 310, 319, 80, 319);
        barn.setPriority(5);
        barn.setParent(estate);
        regions.addRegion(estate);
        regions.addRegion(barn);
        assertEquals(List.of(), denied(OWNER, 310, 60, 310, 319, 80, 319));
        assertEquals(List.of("barn"), denied(STRANGER, 310, 60, 310, 319, 80, 319));
    }

    private static final List<Flag<?>> KNOWN = List.of(Flags.PVP, Flags.ENTRY, Flags.GREET_MESSAGE, Flags.HEAL_AMOUNT, Flags.BLOCKED_CMDS);

    private static RegionSpec spec(String name, Box bounds, List<int[]> points, Integer priority, String parent, Map<String, Object> flags) {
        return new RegionSpec(name, bounds, points, priority, parent, null, null, flags);
    }

    private static Box box(int x1, int y1, int z1, int x2, int y2, int z2) {
        return Box.of(new Vec3(x1, y1, z1), new Vec3(x2, y2, z2));
    }

    private void set(RegionSpec... changes) {
        WorldGuardGuard.set(regions, KNOWN, List.of(changes), "world");
    }

    private RegionSpec info(String name) {
        return WorldGuardGuard.info(regions, name).orElseThrow();
    }

    private String refused(RegionSpec... changes) {
        return assertThrows(EditException.class, () -> set(changes)).getMessage();
    }

    @Test
    void createsARegionWithEverythingAtOnce() {
        RegionSpec.Members owners = new RegionSpec.Members(Set.of(OWNER), Set.of(), Set.of("builders"));
        set(new RegionSpec("castle", box(500, 0, 500, 550, 255, 550), null, 5, null, owners, null,
                Map.of("pvp", "deny", "entry", "deny", "entry-group", "non_members", "greeting", "Hi", "heal-amount", 2.0,
                        "blocked-cmds", List.of("/home", "/spawn"))));
        RegionSpec castle = info("castle");
        assertEquals(box(500, 0, 500, 550, 255, 550), castle.bounds());
        assertNull(castle.points());
        assertEquals(5, castle.priority());
        assertEquals(owners, castle.owners());
        assertEquals("deny", castle.flags().get("pvp"));
        assertEquals("NON_MEMBERS", castle.flags().get("entry-group"));
        assertEquals("Hi", castle.flags().get("greeting"));
        assertEquals(2, castle.flags().get("heal-amount"));
        assertEquals(List.of(), denied(OWNER, 500, 60, 500, 510, 70, 510));
        assertEquals(List.of("castle"), denied(STRANGER, 500, 60, 500, 510, 70, 510));
        // What is shown can be given back.
        set(new RegionSpec("copy", castle.bounds(), null, 5, null, castle.owners(), castle.members(), castle.flags()));
        assertEquals(castle.flags(), info("copy").flags());
    }

    @Test
    void polygonsKeepTheirCorners() {
        set(spec("tri", box(300, 10, 300, 310, 90, 310), List.of(new int[]{300, 300}, new int[]{310, 300}, new int[]{300, 310}), null, null, null));
        assertEquals(3, info("tri").points().size());
        assertEquals(box(300, 10, 300, 310, 90, 310), info("tri").bounds());
        assertEquals(List.of(), denied(STRANGER, 309, 50, 309, 310, 50, 310), "outside the triangle");
    }

    @Test
    void aChangeLeavesTheOtherFields() {
        set(spec("plot", null, null, null, null, Map.of("pvp", "deny")));
        assertEquals(10, info("plot").priority());
        assertEquals(Set.of(OWNER), info("plot").owners().players());
        Map<String, Object> clear = new HashMap<>();
        clear.put("pvp", null);
        set(spec("plot", null, null, null, null, clear));
        assertEquals(Map.of(), info("plot").flags());
    }

    @Test
    void aNewShapeKeepsTheRestAndItsChildren() {
        set(spec("plot", null, null, null, "town", null));
        set(spec("town", box(0, 0, 0, 199, 255, 199), null, null, null, Map.of("pvp", "deny")));
        assertSame(regions.getRegion("town"), regions.getRegion("plot").getParent());
        // Adding a child adds its parent again: it must not bring the old town back.
        set(spec("plot", box(20, 0, 20, 40, 255, 40), null, null, null, null));
        assertEquals(box(0, 0, 0, 199, 255, 199), info("town").bounds());
        assertEquals("deny", info("town").flags().get("pvp"));
        assertEquals("town", info("plot").parent());
        assertEquals(Set.of(OWNER), info("plot").owners().players());
        assertEquals(List.of("town"), denied(STRANGER, 150, 60, 150, 150, 60, 150));
        assertEquals(4, WorldGuardGuard.regions(regions).size());
    }

    @Test
    void parentAndChildCanBeMadeAndTurnedAroundInOneCall() {
        set(spec("b", box(600, 0, 600, 610, 9, 610), null, null, "a", null), spec("a", box(600, 0, 600, 650, 9, 650), null, null, null, null));
        assertEquals("a", info("b").parent());
        set(spec("a", null, null, null, "b", null), spec("b", box(600, 0, 600, 612, 9, 612), null, null, "", null));
        assertEquals("b", info("a").parent());
        assertEquals("", info("b").parent());
        assertSame(regions.getRegion("b"), regions.getRegion("a").getParent());
        assertEquals("region 'a' would be its own parent", refused(spec("b", null, null, null, "a", null)).replace("'b'", "'a'"));
        assertTrue(refused(spec("A", null, null, null, "a", null)).contains("its own parent"));
    }

    @Test
    void aRefusedCallChangesNothing() {
        RegionSpec good = spec("shop", box(700, 0, 700, 701, 9, 701), null, null, null, null);
        assertTrue(refused(good, spec("nowhere", null, null, 3, null, null)).contains("region 'nowhere': does not exist"));
        assertTrue(refused(good, spec("plot", null, null, null, null, Map.of("pvpp", "deny"))).contains("unknown flag 'pvpp'"));
        assertTrue(refused(good, spec("plot", null, null, null, null, Map.of("pvp", "maybe"))).contains("flag pvp (allow|deny) does not take maybe"));
        assertTrue(refused(good, spec("plot", null, null, null, "nobody", null)).contains("no region 'nobody'"));
        assertTrue(refused(good, spec("SHOP", good.bounds(), null, null, null, null)).contains("given twice"));
        assertTrue(refused(good, spec("my shop", good.bounds(), null, null, null, null)).contains("a name is"));
        assertFalse(regions.hasRegion("shop"));
        assertThrows(EditException.class, () -> WorldGuardGuard.remove(regions, List.of("plot", "nowhere")));
        assertTrue(regions.hasRegion("plot"));
    }

    @Test
    void removingAParentKeepsItsChildren() {
        set(spec("plot", null, null, null, "town", null));
        WorldGuardGuard.remove(regions, List.of("Town"));
        assertFalse(regions.hasRegion("town"));
        assertEquals("", info("plot").parent());
    }

    @Test
    void theWorldWideRegionTakesFlagsOnly() {
        set(spec(RegionSpec.GLOBAL, null, null, null, null, Map.of("pvp", "deny")));
        assertEquals(Map.of("pvp", "deny"), info(RegionSpec.GLOBAL).flags());
        assertNull(info(RegionSpec.GLOBAL).bounds());
        assertTrue(refused(spec(RegionSpec.GLOBAL, box(0, 0, 0, 1, 1, 1), null, null, null, null)).contains("no shape"));
        assertThrows(EditException.class, () -> WorldGuardGuard.remove(regions, List.of(RegionSpec.GLOBAL)));
    }

    /** A level of a cave: three boxes that act as one region. */
    @Test
    void piecesActAsOneRegion() {
        set(new RegionSpec("mine_1", box(800, 10, 800, 809, 19, 809), null, 5, null, new RegionSpec.Members(Set.of(OWNER), Set.of(), Set.of()), null, Map.of("pvp", "deny")));
        WorldGuardGuard.setPieces(regions, "mine_1", List.of(box(810, 10, 800, 815, 14, 804), box(816, 10, 800, 830, 12, 804)));
        assertEquals(box(800, 10, 800, 830, 19, 809), WorldGuardGuard.regions(regions).get("mine_1"));
        assertFalse(WorldGuardGuard.regions(regions).containsKey("mine_1_2"));
        assertEquals(2, info("mine_1").pieces());
        assertEquals(List.of(), denied(OWNER, 816, 10, 800, 830, 12, 804));
        assertEquals(List.of("mine_1_3"), denied(STRANGER, 820, 10, 800, 820, 12, 804));
        assertEquals(List.of(), denied(STRANGER, 820, 15, 800, 820, 15, 804), "above the passage");

        set(spec("mine_1", null, null, 9, null, Map.of("pvp", "allow")));
        assertEquals(2, info("mine_1").pieces(), "still its pieces after a change");
        assertEquals(9, info("mine_1_3").priority());

        // Claimed again with another shape: no box of the old one stays.
        set(spec("mine_1", box(800, 10, 800, 805, 19, 809), null, null, null, null));
        WorldGuardGuard.setPieces(regions, "mine_1", List.of(box(806, 10, 800, 807, 14, 804)));
        assertEquals(box(800, 10, 800, 807, 19, 809), WorldGuardGuard.regions(regions).get("mine_1"));
        assertEquals(Set.of(OWNER), info("mine_1").owners().players());

        // A plot that is only called like a piece is left alone.
        set(new RegionSpec("mine_1_3", box(900, 0, 900, 901, 1, 901), null, null, "mine_1", null, new RegionSpec.Members(Set.of(STRANGER), Set.of(), Set.of()), null));
        assertThrows(EditException.class, () -> WorldGuardGuard.setPieces(regions, "mine_1", List.of(box(1, 1, 1, 2, 2, 2), box(1, 1, 1, 2, 2, 2))));
        assertEquals(1, info("mine_1").pieces());
        WorldGuardGuard.remove(regions, List.of("mine_1"));
        assertFalse(regions.hasRegion("mine_1_2"));
        assertTrue(regions.hasRegion("mine_1_3"));
    }
}
