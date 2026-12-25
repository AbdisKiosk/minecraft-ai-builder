package me.abdiskiosk.minecraftaibuilder.common;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BlendTest {

    private static Map<String, Integer> count(Blend b, int n) {
        Map<String, Integer> out = new HashMap<>();
        for (int x = 0; x < n; x++) for (int y = 0; y < n; y++) for (int z = 0; z < n; z++) out.merge(b.at(x, y, z), 1, Integer::sum);
        return out;
    }

    @Test
    void noiseKeepsTheSharesAndMakesPatches() {
        Blend noise = Blend.of("noise:70%stone_bricks,20%cracked_stone_bricks,10%mossy_stone_bricks"), plain = Blend.of("70%stone_bricks,20%cracked_stone_bricks,10%mossy_stone_bricks");
        Map<String, Integer> shares = count(noise, 40);
        assertEquals(0.7, shares.get("stone_bricks") / 64000.0, 0.06);
        assertEquals(0.1, shares.get("mossy_stone_bricks") / 64000.0, 0.04);
        // How often two neighbours differ: far less than when every block is drawn by itself.
        assertTrue(changes(noise) < changes(plain) * 0.65, changes(noise) + " of " + changes(plain));
    }

    private static int changes(Blend b) {
        int n = 0;
        for (int x = 0; x < 60; x++) for (int y = 0; y < 60; y++) if (!b.at(x, y, 0).equals(b.at(x + 1, y, 0))) n++;
        return n;
    }

    @Test
    void aGradientRunsUpTheWholeBoxEvenWhenTheOpIsSplit() {
        Op.Fill fill = new Op.Fill(Box.of(new Vec3(0, 60, 0), new Vec3(9, 79, 9)), "gradient:cobblestone,stone_bricks,smooth_stone");
        assertEquals("gradient@60..79:cobblestone,stone_bricks,smooth_stone", fill.pattern());
        for (Op piece : fill.split(200)) assertEquals(fill.pattern(), ((Op.Fill) piece).pattern());
        Blend b = Blend.of(fill.pattern());
        int low = 0, high = 0;
        for (int x = 0; x < 10; x++) for (int z = 0; z < 10; z++) {
            if (b.at(x, 60, z).equals("cobblestone")) low++;
            if (b.at(x, 79, z).equals("smooth_stone")) high++;
        }
        assertTrue(low > 70 && high > 70, low + " " + high);
    }

    @Test
    void itsBlocksAreCheckedLikeAnyOthers() {
        assertEquals("70%a,30%b", Blend.blocks("noise:70%a,30%b"));
        assertEquals("70%a,30%b", Blend.blocks("70%a,30%b"));
        assertEquals(List.of("oak_stairs[facing=east,half=top]", "stone"), Blend.of("oak_stairs[facing=east,half=top],stone").states());
        assertThrows(EditException.class, () -> Blend.of("noise:"));
        assertThrows(EditException.class, () -> Blend.of("noise:50%#existing,50%stone"));
    }
}
