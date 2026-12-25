package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.BlockTextures;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.IsoRenderer;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.RegionLint;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BuildingTest {
    static final Set<String> SOUND = Set.of("floating", "unsupported", "gaps", "halves", "stairs", "dark");

    static Scene house(String style, List<RoofShape.Rect> rects, int floors, String door, String roof, boolean dormers) {
        Building.Built b = Building.of(new Building.Plan(rects, 65, floors, Styles.get(style, BlockTextures::known), door, 0, roof, null, dormers, true), BlockTextures::known);
        Box around = Box.of(b.bounds().min().add(-3, -3, -3), b.bounds().max().add(3, 3, 3));
        Scene scene = new Scene(around).ground(64);
        for (Op op : b.ops()) assertTrue(b.bounds().contains(op.bounds()), op.kind() + " " + op.bounds() + " in " + b.bounds());
        return scene.apply(b.ops());
    }

    @Test
    void everyStyleBuildsASoundHouse() {
        for (String style : Styles.names()) {
            Scene s = house(style, List.of(new RoofShape.Rect(0, 0, 14, 10), new RoofShape.Rect(9, 10, 14, 18)), 2, "south", null, style.equals("victorian"));
            s.picture("house_" + style, IsoRenderer.View.ISO, IsoRenderer.Corner.SE);
            if (style.equals("medieval") || style.equals("victorian")) {
                s.picture("house_" + style + "_sw", IsoRenderer.View.ISO, IsoRenderer.Corner.SW);
                s.picture("house_" + style + "_front", IsoRenderer.View.SOUTH, IsoRenderer.Corner.SE);
            }
            assertEquals(List.of(), RegionLint.check(s.box, s.states, SOUND, false), style);
        }
    }

    @Test
    void hasAWayInAndUp() {
        Scene s = house("medieval", List.of(new RoofShape.Rect(0, 0, 14, 10)), 2, "south", null, false);
        boolean door = false;
        for (int x = 0; x <= 14; x++) door |= s.at(x, 66, 10).startsWith("spruce_door[facing=north");
        assertTrue(door);
        assertEquals("air", s.at(1, 70, 1).equals("air") ? "air" : s.at(2, 70, 1));
    }

    @Test
    void refusesALooseWing() {
        assertThrows(me.abdiskiosk.minecraftaibuilder.common.EditException.class,
                () -> house("modern", List.of(new RoofShape.Rect(0, 0, 8, 8), new RoofShape.Rect(20, 0, 28, 8)), 1, "south", null, false));
    }

    @Test
    void roofsJoinWithoutHoles() {
        for (String kind : List.of("gable", "hip", "gambrel")) {
            for (String pitch : List.of("shallow", "normal", "steep")) {
                List<RoofShape.Rect> rects = List.of(new RoofShape.Rect(0, 0, 14, 8), new RoofShape.Rect(4, 9, 10, 16));
                Canvas c = new Canvas();
                RoofShape.build(c, rects, 70, new RoofShape.Spec(kind, pitch, null, "spruce_stairs", null, "white_wool", null, 1, false, "glass_pane", null, null, 0), BlockTextures::known);
                for (RoofShape.Rect r : rects) for (int x = r.x0(); x <= r.x1(); x++) for (int z = r.z0(); z <= r.z1(); z++) {
                    boolean covered = false;
                    for (int y = 70; y < 100; y++) covered |= c.get(new Vec3(x, y, z)) != null && !c.get(new Vec3(x, y, z)).equals("air");
                    assertTrue(covered, kind + " " + pitch + " open at " + x + "," + z);
                }
                // Neighbouring columns are close enough in height that no gap shows between them.
                int limit = pitch.equals("steep") || kind.equals("gambrel") ? 2 : 1;
                for (int x = 1; x < 14; x++) for (int z = 0; z < 8; z++) {
                    assertTrue(Math.abs(top(c, x, z) - top(c, x, z + 1)) <= limit, kind + " " + pitch + " steps at " + x + "," + z);
                }
            }
        }
    }

    private static int top(Canvas c, int x, int z) {
        for (int y = 100; y >= 60; y--) {
            String s = c.get(new Vec3(x, y, z));
            if (s != null && !s.equals("air")) return y;
        }
        return -1;
    }
}
