package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.RegionLint;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class DesignLintTest {

    /** What an AI builds without help: a box of planks, two holes for windows, a roof cut off at the walls. */
    private static Scene box() {
        Scene s = new Scene(new Box(new Vec3(-4, 60, -4), new Vec3(16, 80, 14))).ground(64);
        for (int x = 0; x <= 12; x++) for (int z = 0; z <= 8; z++) for (int y = 64; y <= 69; y++) {
            boolean wall = x == 0 || z == 0 || x == 12 || z == 8;
            s.set(new Vec3(x, y, z), y == 64 || wall ? "oak_planks" : "air");
        }
        s.set(new Vec3(1, 66, 8), "glass");
        s.set(new Vec3(6, 65, 8), "oak_door[facing=north,half=lower]");
        s.set(new Vec3(6, 66, 8), "oak_door[facing=north,half=upper]");
        s.set(new Vec3(6, 65, 9), "stone_bricks");
        s.set(new Vec3(6, 66, 9), "stone_bricks");
        for (int x = 0; x <= 12; x++) for (int i = 0; i <= 4; i++) {
            s.set(new Vec3(x, 70 + i, i), i == 4 ? "oak_planks" : "oak_stairs[facing=south]");
            if (i < 4) s.set(new Vec3(x, 70 + i, 8 - i), "oak_stairs[facing=north]");
        }
        return s;
    }

    private static Set<String> kinds(Scene s) {
        return DesignLint.check(s.box, s.states, null, 5).stream().map(RegionLint.Issue::kind).collect(Collectors.toSet());
    }

    @Test
    void aPlainBoxHasEveryFault() {
        assertEquals(Set.copyOf(DesignLint.KINDS), kinds(box()));
    }

    @Test
    void onlyWhatIsAskedForAndAFewCoordinates() {
        Scene s = box();
        List<RegionLint.Issue> found = DesignLint.check(s.box, s.states, Set.of("eaves"), 1);
        assertEquals(1, found.size());
        assertEquals(1, found.get(0).at().size());
        assertEquals(2, found.get(0).count());
    }

    /** The generator does not make the faults the check looks for; its rooms are empty until they are furnished. */
    @Test
    void generatedHousesPass() {
        for (String style : Styles.names()) {
            Scene s = BuildingTest.house(style, List.of(new RoofShape.Rect(0, 0, 12, 8)), 1, "south", null, false);
            Set<String> found = new java.util.TreeSet<>(kinds(s));
            assertTrue(found.remove("empty"), style);
            assertEquals(Set.of(), found, () -> style + " " + DesignLint.check(s.box, s.states, null, 5));
            s.apply(List.of(Furnish.op(new Box(new Vec3(1, 66, 1), new Vec3(11, 69, 7)), "living", Styles.get(style, me.abdiskiosk.minecraftaibuilder.common.BlockTextures::known), me.abdiskiosk.minecraftaibuilder.common.BlockTextures::known)));
            assertFalse(kinds(s).contains("empty"), style);
        }
    }

    @Test
    void bareLandHasNothingToSay() {
        assertEquals(Set.of(), kinds(new Scene(new Box(new Vec3(0, 60, 0), new Vec3(20, 75, 20))).ground(66)));
    }
}
