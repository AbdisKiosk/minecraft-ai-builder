package me.abdiskiosk.minecraftaibuilder.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockColorsTest {

    /** What a timber frame, weathered copper and a cherry tree look like is only visible with measured colours. */
    @Test
    void coloursAreMeasuredFromTextures() {
        int log = BlockColors.rgb("spruce_log"), planks = BlockColors.rgb("spruce_planks");
        assertTrue(brightness(planks) - brightness(log) > 40);
        assertTrue(green(BlockColors.rgb("oxidized_copper")) > red(BlockColors.rgb("oxidized_copper")));
        assertTrue(red(BlockColors.rgb("cherry_leaves")) > green(BlockColors.rgb("cherry_leaves")));
        assertTrue(red(BlockColors.rgb("poppy")) > green(BlockColors.rgb("poppy")));
        assertTrue(brightness(BlockColors.rgb("iron_block")) > 200); // near black in the pack itself
        assertEquals(BlockColors.rgb("red_wool"), BlockColors.rgb("red_bed[part=head]"));
    }

    /** Blocks the table does not have, such as modded ones, are still guessed by name. */
    @Test
    void unknownBlocksAreGuessedByKeyword() {
        assertNotEquals(BlockColors.rgb("red_stained_clay"), BlockColors.rgb("blue_stained_clay"));
        assertEquals(BlockColors.rgb("custom_oak_beam"), BlockColors.rgb("other_oak_thing"));
    }

    private static int red(int rgb) { return rgb >> 16 & 255; }

    private static int green(int rgb) { return rgb >> 8 & 255; }

    private static int brightness(int rgb) { return (red(rgb) + green(rgb) + (rgb & 255)) / 3; }
}
