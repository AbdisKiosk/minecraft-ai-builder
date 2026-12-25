package me.abdiskiosk.minecraftaibuilder.plugin.tools;

import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.design.DesignLint;
import me.abdiskiosk.minecraftaibuilder.common.design.Furnish;
import me.abdiskiosk.minecraftaibuilder.common.design.Outdoors;
import me.abdiskiosk.minecraftaibuilder.common.design.StarterAssets;
import me.abdiskiosk.minecraftaibuilder.common.design.Styles;

import java.util.List;

/**
 * What the {@code guide} tool says: how to design a build, for assistants that have only the MCP server and not this
 * repository's skills. A topic is read when it is needed, so each stays short; the tool list stays shorter still.
 */
final class Guide {

    static final List<String> TOPICS = List.of("design", "styles", "shell", "interior", "outdoors", "pieces", "review");

    private Guide() {
    }

    static String text(String topic) {
        return switch (topic) {
            case "design" -> """
                    A short wish ("a cosy house") is a brief to fill in, not to build literally. Before the first block, settle these and tell the user in two or three lines; do not ask unless a wrong guess would waste the build:
                    1. Style: one from topic styles, or your own palette of 3-5 blocks (base, wall, frame, trim, roof) with clear light/dark contrast.
                    2. Size: real proportions. Cottage 9x11, house 13x15, town hall 21x17 in 2-3 floors. Odd widths. Floors 5 apart.
                    3. Silhouette: never one box. Add a wing (L or T), a porch, a tower or a change in height.
                    4. One thing people remember: a big gable window, a balcony, a tower, a bridge to the door.
                    5. Surroundings: path to the door, planting, something in use (well, stall, wood pile).
                    6. Look at the ground first (read_region heightmap=true); face the door towards the player or the road.
                    Order of work, one build call each: building (or foundation, facades, roof) -> interior walls and furnish -> pieces -> path and landscape -> review.
                    Example, whole house in one call: {"origin":[104,65,-20],"ops":[{"op":"building","region":[0,0,0,12,0,8],"wings":[[7,8,12,14]],"style":"medieval","floors":2,"door":"south"}]}
                    The result's made[].rooms are the insides, ready for furnish. Then make it this user's build: change blocks through roles, add what the brief asks for.""";
            case "styles" -> "Styles for building, facade, furnish, path and starter pieces (style=name):\n- " + String.join("\n- ", Styles.about())
                    + "\nChange parts with roles={\"wall\":\"noise:70%bricks,30%granite\",\"roof\":\"spruce_stairs\"}. Roles: " + String.join(", ", Styles.ROLES)
                    + ".\nBlocks a server lacks are replaced by close ones. Own palette: one main block for 60% of what is seen, one darker for base and frame, one trim, one roof that differs from the wall in brightness."
                    + " Big surfaces: noise: with blocks close in colour (stone_bricks, cracked_stone_bricks, andesite), gradient: dark to light on tall walls.";
            case "shell" -> """
                    building: y of region is the floor, one above the ground; the plinth goes down to the ground by itself. floors=1..12, 5 blocks each: floor at y, air y+1..y+4. wings overlap or touch the main part by a whole side (at least 5x5). door=side of the main part. roof=gable|hip|gambrel|flat, pitch=shallow|normal|steep, dormers=true with a steep or normal gable. bay=blocks between pillars.
                    Towers: a second building op, 5x5 to 7x7, one or two floors higher, roof=hip pitch=steep.
                    Own shells: foundation, then fill the floors, then one facade per outer wall (region = that wall from the course above the floor up to below the eaves, facing = outwards), then roof with the same wings.
                    Rules a wall needs: depth of 1 every 4-6 blocks, windows in rows at one height with equal spacing, sill below and lintel above, base course in a darker block, roof overhang of 1.
                    Roofs: ridge along the long side, height about that of the walls, trim=lighter or darker stairs on the gable edge, gable=wall pattern.
                    Round forms: cylinder and sphere with hollow=true; put posts and windows on with blocks.""";
            case "interior" -> "furnish: region = one room's air from just above the floor (building's made[].rooms), room=" + String.join("|", Furnish.rooms())
                    + ", style. It keeps doors and stairs clear and may be in the call that builds the room.\n"
                    + "Split floors over about 9x9 first: fill a wall 1 thick with the style's wall or planks, 4 high, and put a door in it with blocks. A room is 5x5 to 9x7. Each floor needs a purpose: living and kitchen below, bedrooms and study above; a hall where the stairs are.\n"
                    + "Afterwards: light the region (block=lantern), item frames and signs with decorate, a rug or beams (frame logs under the ceiling every 3-4 blocks) in rooms over 7 wide.";
            case "outdoors" -> "path: points from the road to the block in front of the door, at ground height; bends every 6-10 blocks look natural. width 2-3 for a house, 4-5 for a street; lights=8 puts lamp posts beside it.\n"
                    + "landscape: region around the build with 6-10 blocks of margin, type=" + String.join("|", Outdoors.biomes())
                    + ", density 0.5-1.5. It plants only on bare natural ground, so run it last and once.\n"
                    + "On a slope use smooth on the edges you cut, never on the build. Large trees: tree type=large_oak or dark_oak. Water: dig 2 deep, sand or gravel at the bottom, uneven shore. Fences or hedges mark a garden, with a gate at the path.";
            case "pieces" -> "Starter pieces, in any style: {\"op\":\"paste\",\"name\":\"bench\",\"style\":\"nordic\",\"at\":[x,y,z],\"facing\":\"east\"}. facing = the way its front looks; at = its anchor.\n- "
                    + String.join("\n- ", StarterAssets.about()) + "\nThe user's own assets (get_context) come before these: use them when one fits.";
            case "review" -> "1. check_region of the whole build: fix what is real. 2. check_region checks=design (" + String.join(", ", DesignLint.KINDS)
                    + "): fix what the style does not want. 3. render_region iso from corner se, then nw, and the front elevation. Ask of the pictures:\n"
                    + "- Is the outline more than a box? Do base, wall and roof differ clearly in brightness?\n- Are window rows even, and is the door easy to find with a path to it?\n"
                    + "- Is the roof as tall as it should be, closed at the ends, and overhanging?\n- Does it sit in the ground, with something growing or in use around it?\n- Does it answer the brief, and is there one memorable thing?\n"
                    + "Fix the three weakest points in one build call, look once more, then stop and tell the user where it is.";
            default -> throw new EditException("unknown topic '" + topic + "'; topics: " + String.join(", ", TOPICS));
        };
    }
}
