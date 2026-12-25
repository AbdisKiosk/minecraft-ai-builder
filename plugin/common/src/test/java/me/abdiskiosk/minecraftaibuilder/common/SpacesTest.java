package me.abdiskiosk.minecraftaibuilder.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Spaces dug into a block of rock, 60x40x40, with open air above y=36. */
class SpacesTest {

    private static final Box WORLD = Box.of(new Vec3(100, 0, 100), new Vec3(159, 39, 139));
    private static final double[] WEST = {-1, 0, 0}, UP = {0, 1, 0};

    private final boolean[] open = new boolean[(int) WORLD.volume()];

    SpacesTest() {
        dig(100, 36, 100, 159, 39, 139);
    }

    private void dig(int x1, int y1, int z1, int x2, int y2, int z2) {
        for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) for (int x = x1; x <= x2; x++) open[RegionCodec.index(WORLD, x, y, z)] = true;
    }

    private static Spaces.Space from(String name, int x, int y, int z) {
        return new Spaces.Space(name, List.of(new Vec3(x, y, z)), List.of(), null);
    }

    private static Spaces.Border border(int x, int y, int z, double[] out) {
        return new Spaces.Border(new Vec3(x, y, z), out, 10);
    }

    private static boolean covers(Spaces.Shape s, int x, int y, int z) {
        Vec3 v = new Vec3(x, y, z);
        return s.boxes().stream().anyMatch(b -> b.contains(Box.of(v, v)));
    }

    /** No block may be in two shapes, whatever the setup. */
    private List<Spaces.Shape> find(int walls, Spaces.Space... spaces) {
        List<Spaces.Shape> shapes = Spaces.find(WORLD, open, List.of(spaces), walls);
        for (int y = 0; y < 40; y++) for (int z = 100; z < 140; z++) for (int x = 100; x < 160; x++) {
            int in = 0;
            for (Spaces.Shape s : shapes) if (covers(s, x, y, z)) in++;
            assertTrue(in < 2, "in two shapes: " + x + " " + y + " " + z);
        }
        return shapes;
    }

    @Test
    void levelsAboveEachOtherAreCutAtTheirBorders() {
        dig(100, 24, 119, 110, 27, 121); // tunnel in from the west edge
        dig(111, 22, 112, 130, 30, 130); // upper room
        dig(131, 24, 119, 150, 27, 121); // passage east
        dig(145, 8, 119, 150, 27, 121);  // shaft down
        dig(112, 8, 112, 150, 14, 130);  // lower room, under the upper one
        List<Spaces.Shape> shapes = find(2, new Spaces.Space("upper", List.of(), List.of(border(105, 25, 120, WEST)), null),
                new Spaces.Space("lower", List.of(), List.of(border(142, 25, 120, WEST)), null));
        Spaces.Shape upper = shapes.get(0), lower = shapes.get(1);
        for (int y = 0; y < 36; y++) for (int z = 100; z < 140; z++) for (int x = 100; x < 160; x++) {
            if (!open[RegionCodec.index(WORLD, x, y, z)]) continue;
            assertEquals(x >= 105 && y >= 20 && x < 142, covers(upper, x, y, z), "upper at " + x + " " + y + " " + z);
            assertEquals(y < 20 || x >= 142, covers(lower, x, y, z), "lower at " + x + " " + y + " " + z);
        }
        assertTrue(covers(upper, 120, 20, 120) && covers(upper, 120, 21, 120), "two blocks of floor");
        assertTrue(upper.boxes().size() + lower.boxes().size() <= 24);
        assertFalse(upper.spills() || lower.spills());
    }

    @Test
    void roomsWithoutBordersMeetInTheDoorway() {
        dig(110, 10, 110, 119, 13, 119);
        dig(120, 10, 114, 120, 11, 114); // doorway
        dig(121, 10, 110, 130, 13, 119);
        List<Spaces.Shape> shapes = find(1, from("kitchen", 112, 10, 112), from("bedroom", 128, 10, 112));
        assertTrue(covers(shapes.get(0), 119, 13, 119) && covers(shapes.get(1), 121, 13, 110));
        assertEquals(400, shapes.get(0).open(), 10);
        assertEquals(400, shapes.get(1).open(), 10);
    }

    @Test
    void floorsAreCutAcrossAShaft() {
        dig(110, 5, 110, 125, 9, 125);
        dig(110, 20, 110, 125, 24, 125);
        dig(117, 5, 117, 118, 24, 118); // ladder shaft between them
        List<Spaces.Shape> shapes = find(1, new Spaces.Space("cellar", List.of(), List.of(border(117, 12, 117, UP)), null), from("hall", 112, 20, 112));
        assertTrue(covers(shapes.get(0), 117, 12, 117) && !covers(shapes.get(0), 117, 13, 117));
        assertTrue(covers(shapes.get(1), 117, 13, 117) && covers(shapes.get(1), 110, 24, 125));
    }

    @Test
    void anOpenPitNeedsALimit() {
        dig(110, 20, 110, 129, 35, 129);
        assertTrue(assertThrows(EditException.class, () -> find(0, from("quarry", 120, 34, 120))).getMessage().contains("in the open"));
        Box limit = Box.of(new Vec3(108, 18, 108), new Vec3(131, 35, 131));
        Spaces.Shape quarry = find(0, new Spaces.Space("quarry", List.of(new Vec3(120, 34, 120)), List.of(), limit)).get(0);
        assertEquals(20 * 20 * 16, quarry.open());
        assertTrue(quarry.boxes().stream().allMatch(limit::contains));
    }

    @Test
    void aCaveMouthEndsAtTheOpenAir() {
        dig(100, 10, 118, 130, 13, 121); // runs out of the box to the west
        Spaces.Shape tunnel = find(1, from("tunnel", 125, 11, 120)).get(0);
        assertTrue(tunnel.spills(), "it goes on outside the box");
        assertFalse(covers(tunnel, 120, 37, 120));
        assertFalse(find(1, new Spaces.Space("tunnel", List.of(), List.of(border(105, 10, 120, WEST)), null)).get(0).spills());
    }

    @Test
    void theStepBeforeTheDoorIsNotClaimed() {
        // A hut on open ground, with a door to the west.
        for (int y = 36; y <= 39; y++) for (int z = 110; z <= 116; z++) for (int x = 110; x <= 116; x++) {
            boolean wall = y == 39 || x == 110 || x == 116 || z == 110 || z == 116;
            if (wall && !(x == 110 && z == 113 && y < 38)) open[RegionCodec.index(WORLD, x, y, z)] = false;
        }
        Spaces.Shape hut = find(1, new Spaces.Space("hut", List.of(new Vec3(113, 36, 113)), List.of(border(110, 36, 113, WEST)), null)).get(0);
        assertTrue(covers(hut, 110, 36, 113) && covers(hut, 110, 39, 110));
        for (int z = 111; z <= 115; z++) assertFalse(covers(hut, 109, 36, z), "outside, z=" + z);
    }

    @Test
    void twoSpacesCannotStartAtOnePoint() {
        dig(110, 10, 110, 119, 13, 119);
        assertThrows(EditException.class, () -> find(1, from("a", 112, 10, 112), from("b", 112, 10, 112)));
    }

    @Test
    void whatIsOpen() {
        for (String s : List.of("air", "water", "torch", "oak_sign[rotation=4]", "oak_door", "rail", "tall_grass")) assertTrue(Spaces.isOpen(s), s);
        for (String s : List.of("stone", "oak_leaves", "stone_slab", "oak_stairs[facing=east]", "cobblestone_wall", "oak_fence", "glass")) assertFalse(Spaces.isOpen(s), s);
    }
}
