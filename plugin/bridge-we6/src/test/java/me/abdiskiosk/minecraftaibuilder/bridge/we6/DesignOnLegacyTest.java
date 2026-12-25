package me.abdiskiosk.minecraftaibuilder.bridge.we6;

import me.abdiskiosk.minecraftaibuilder.common.BlockCatalog;
import me.abdiskiosk.minecraftaibuilder.common.BlockCheck;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import me.abdiskiosk.minecraftaibuilder.common.design.Building;
import me.abdiskiosk.minecraftaibuilder.common.design.Furnish;
import me.abdiskiosk.minecraftaibuilder.common.design.Outdoors;
import me.abdiskiosk.minecraftaibuilder.common.design.RoofShape;
import me.abdiskiosk.minecraftaibuilder.common.design.StarterAssets;
import me.abdiskiosk.minecraftaibuilder.common.design.Styles;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

/** Every style, room, starter piece and landscape names only blocks Minecraft 1.8.8 has, once its fallbacks are taken. */
class DesignOnLegacyTest {

    private final BlockCatalog catalog = new We6BlockCatalog(LegacyNames.load(id -> id <= 197), "Minecraft 1.8.8");
    private final Predicate<String> valid = type -> catalog.info(type).isPresent();

    @Test
    void everythingHasALegacyFallback() {
        for (String name : Styles.names()) {
            Styles.Style style = Styles.get(name, valid);
            BlockCheck.check(catalog, Building.of(new Building.Plan(List.of(new RoofShape.Rect(0, 0, 16, 12)), 65, 2, style, "south", 0, null, null, true, true), valid).ops());
            for (String piece : StarterAssets.names()) {
                StarterAssets.Piece p = StarterAssets.get(piece, style, valid);
                BlockCheck.check(catalog, List.of(new Op.Paste(p.blueprint(), new Vec3(0, 64, 0), 0)));
            }
            for (String room : Furnish.rooms()) {
                BlockCheck.check(catalog, List.of(Furnish.op(new Box(new Vec3(0, 64, 0), new Vec3(8, 67, 8)), room, style, valid)));
            }
            BlockCheck.check(catalog, List.of(Outdoors.path(List.of(new Vec3(0, 64, 0), new Vec3(9, 64, 9)), 3, style.role("path"), 8, style, 0, 255)));
        }
        for (String biome : Outdoors.biomes()) {
            BlockCheck.check(catalog, List.of(Outdoors.landscape(new Box(new Vec3(0, 60, 0), new Vec3(20, 80, 20)), biome, 1, true, valid)));
        }
    }
}
