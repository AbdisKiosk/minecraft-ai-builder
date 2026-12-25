package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.BlockTextures;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.IsoRenderer;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.RegionLint;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class InteriorAndGardenTest {

    private static final Styles.Style STYLE = Styles.get("medieval", BlockTextures::known);

    /** A walled room with a door in the south wall and a window in the east one. */
    private static Scene room(int sx, int sz) {
        Scene s = new Scene(new Box(new Vec3(-1, 63, -1), new Vec3(sx, 69, sz)));
        for (int x = -1; x <= sx; x++) for (int z = -1; z <= sz; z++) for (int y = 63; y <= 69; y++) {
            boolean wall = x == -1 || z == -1 || x == sx || z == sz;
            s.set(new Vec3(x, y, z), y == 63 ? "oak_planks" : wall && y < 68 ? "stone_bricks" : "air");
        }
        s.set(new Vec3(sx / 2, 64, sz), "oak_door[facing=north,half=lower]");
        s.set(new Vec3(sx / 2, 65, sz), "oak_door[facing=north,half=upper]");
        s.set(new Vec3(sx, 65, sz / 2), "glass_pane");
        return s;
    }

    @Test
    void everyRoomTypeFillsARoomAndLeavesItWalkable() {
        for (String type : Furnish.rooms()) {
            for (int[] size : new int[][]{{5, 5}, {7, 9}, {11, 8}}) {
                Scene s = room(size[0], size[1]);
                s.apply(List.of(Furnish.op(new Box(new Vec3(0, 64, 0), new Vec3(size[0] - 1, 67, size[1] - 1)), type, STYLE, BlockTextures::known)));
                String at = type + " " + size[0] + "x" + size[1];
                int things = 0, free = 0;
                for (int x = 0; x < size[0]; x++) for (int z = 0; z < size[1]; z++) {
                    boolean open = s.at(x, 64, z).equals("air") || s.at(x, 64, z).endsWith("carpet");
                    if (open) free++;
                    else things++;
                }
                assertTrue(things >= 4, at + " has " + things);
                assertTrue(free >= size[0] * size[1] / 3, at + " leaves " + free);
                assertEquals("air", s.at(size[0] / 2, 64, size[1] - 1), at + ": the door is clear");
                assertEquals(List.of(), RegionLint.check(s.box, s.states, Set.of("floating", "unsupported", "gaps", "halves"), false), at);
                if (size[0] == 7) s.picture("room_" + type, IsoRenderer.View.TOP, IsoRenderer.Corner.SE);
                if (size[0] == 11) {
                    for (int y = 64; y <= 68; y++) for (int i = -1; i <= size[0]; i++) for (int j = -1; j <= size[1]; j++) if (i == size[0] || j == size[1]) s.set(new Vec3(i, y, j), "air");
                    s.picture("room3d_" + type, IsoRenderer.View.ISO, IsoRenderer.Corner.SE);
                }
            }
        }
    }

    @Test
    void aBuildingWithPathAndGarden() {
        List<RoofShape.Rect> rects = List.of(new RoofShape.Rect(0, 0, 14, 10), new RoofShape.Rect(9, 10, 14, 18));
        Building.Built b = Building.of(new Building.Plan(rects, 65, 1, Styles.get("cottage", BlockTextures::known), "south", 0, null, null, false, true), BlockTextures::known);
        Scene s = new Scene(new Box(new Vec3(-16, 55, -10), new Vec3(30, 90, 36))).ground(64);
        s.apply(b.ops());
        String before = s.at(4, 66, 10);
        s.apply(List.of(Outdoors.path(List.of(new Vec3(4, 64, 13), new Vec3(4, 64, 22), new Vec3(16, 64, 30)), 3, STYLE.role("path"), 8, STYLE, 55, 255)));
        s.apply(List.of(Outdoors.landscape(new Box(new Vec3(-16, 62, -10), new Vec3(30, 80, 34)), "meadow", 1, true, BlockTextures::known)));
        s.picture("garden", IsoRenderer.View.ISO, IsoRenderer.Corner.SE).picture("garden_sw", IsoRenderer.View.ISO, IsoRenderer.Corner.SW);
        assertEquals(before, s.at(4, 66, 10));
        int path = 0, plants = 0;
        for (int x = -16; x <= 30; x++) for (int z = -10; z <= 34; z++) {
            if (s.at(x, 64, z).matches("dirt_path|gravel|coarse_dirt")) path++;
            if (s.at(x, 65, z).matches("short_grass|poppy|dandelion|oxeye_daisy|cornflower")) plants++;
        }
        assertTrue(path > 50, "path " + path);
        assertTrue(plants > 200, "plants " + plants);
    }

    @Test
    void everyStarterAssetExistsInEveryStyle() {
        assertTrue(StarterAssets.names().size() * Styles.names().size() >= 200);
        for (String style : Styles.names()) {
            for (String name : StarterAssets.names()) {
                StarterAssets.Piece p = StarterAssets.get(name, Styles.get(style, BlockTextures::known), BlockTextures::known);
                for (String state : p.blueprint().palette().values()) {
                    for (var t : me.abdiskiosk.minecraftaibuilder.common.BlockSyntax.tokens(me.abdiskiosk.minecraftaibuilder.common.Blend.blocks(state))) {
                        String type = me.abdiskiosk.minecraftaibuilder.common.RegionCodec.stripProperties(t.body());
                        assertTrue(type.equals("air") || BlockTextures.known(type), style + "/" + name + ": " + type);
                    }
                }
                assertEquals("south", p.anchor().facing());
            }
        }
    }

    @Test
    void starterAssetsHoldTogether() {
        for (String name : StarterAssets.names()) {
            StarterAssets.Piece p = StarterAssets.get(name, STYLE, BlockTextures::known);
            Op.Paste paste = p.anchor().paste(p.blueprint(), new Vec3(0, 66, 0), null, 0);
            Box around = new Box(paste.bounds().min().add(-2, -4, -2), paste.bounds().max().add(2, 2, 2));
            Scene s = new Scene(around);
            boolean wall = name.contains("window") || name.contains("door") || name.equals("wall_lamp") || name.equals("porch") || name.equals("balcony");
            if (wall) for (int x = around.min().x(); x <= around.max().x(); x++) for (int y = around.min().y(); y <= around.max().y(); y++) s.set(new Vec3(x, y, 0), "white_wool");
            else s.ground(name.matches("well|fountain") ? 65 : name.equals("gazebo") || name.equals("foot_bridge") ? 64 : 65);
            for (int y = 0; y < p.blueprint().sizeY(); y++) for (int z = 0; z < p.blueprint().sizeZ(); z++) for (int x = 0; x < p.blueprint().sizeX(); x++) {
                String state = p.blueprint().palette().get(p.blueprint().at(x, y, z));
                if (state != null) s.set(paste.origin().add(x, y, z), me.abdiskiosk.minecraftaibuilder.common.Blend.of(state).at(x, y, z));
            }
            s.picture("asset_" + name, IsoRenderer.View.ISO, IsoRenderer.Corner.SE);
            assertEquals(List.of(), RegionLint.check(s.box, s.states, Set.of("floating", "unsupported", "gaps", "halves"), false), name);
        }
    }

    @Test
    void unknownNamesSayWhatThereIs() {
        assertTrue(assertThrows(EditException.class, () -> Styles.get("baroque", x -> true)).getMessage().contains("medieval"));
        assertTrue(assertThrows(EditException.class, () -> Furnish.op(new Box(new Vec3(0, 0, 0), new Vec3(4, 3, 4)), "gym", STYLE, x -> true)).getMessage().contains("kitchen"));
    }
}
