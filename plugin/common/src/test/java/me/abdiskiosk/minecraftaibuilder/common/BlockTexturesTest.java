package me.abdiskiosk.minecraftaibuilder.common;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlockTexturesTest {

    @Test
    void blocksHaveTheirFaces() {
        BlockTextures.Faces log = BlockTextures.faces("oak_log[axis=x]"), furnace = BlockTextures.faces("furnace[facing=east]");
        assertEquals(BlockTextures.SIZE * BlockTextures.SIZE, log.top().length);
        assertNotSame(log.top(), log.side());
        assertNotNull(furnace.front());
        assertTrue(BlockTextures.faces("poppy").cross());
        assertNotSame(BlockTextures.faces("oak_door[half=lower]").side(), BlockTextures.faces("oak_door[half=upper]").side());
        assertSame(BlockTextures.faces("stone_bricks").side(), BlockTextures.faces("stone_brick_stairs[facing=east]").side());
    }

    @Test
    void olderAndNewerNamesWork() {
        for (String type : List.of("grass", "short_grass", "grass_path", "dirt_path", "chain", "iron_chain", "pale_oak_planks", "red_shulker_box")) {
            assertNotNull(BlockTextures.faces(type), type);
        }
        assertNull(BlockTextures.faces("some_mod_block"));
        assertFalse(BlockTextures.known("some_mod_block"));
        assertTrue(BlockTextures.known("air"));
    }

    /** The license asks for the authors' names, a link and what was changed, wherever the pictures go. */
    @Test
    void theLicenseShipsWithThem() throws IOException {
        try (InputStream in = BlockTextures.class.getResourceAsStream("TEXTURES-LICENSE.txt")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            for (String needed : List.of("XSSheep", "SourAlien", "Nova_Wostra", "https://creativecommons.org/licenses/by-sa/4.0/", "Changes:")) assertTrue(text.contains(needed), needed);
        }
    }
}
