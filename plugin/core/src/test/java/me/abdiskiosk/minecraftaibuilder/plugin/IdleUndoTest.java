package me.abdiskiosk.minecraftaibuilder.plugin;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdleUndoTest {

    private final IdleUndo idle = new IdleUndo(100);

    @Test
    void isDueOnceAfterTheLastEditOrUndo() {
        assertFalse(idle.due(1000), "nothing to free before the first edit");
        idle.edited(true, 1000);
        idle.edited(true, 1050);
        assertFalse(idle.due(1149));
        idle.used(1149);
        assertFalse(idle.due(1200));
        assertTrue(idle.due(1249));
        assertFalse(idle.due(9000), "freed already");
        idle.edited(true, 9000);
        assertTrue(idle.due(9100));
    }

    @Test
    void anEditTheHistoryDoesNotHoldKeepsTheUndo() {
        idle.edited(true, 1000);
        idle.edited(false, 1001);
        idle.edited(true, 1002);
        assertFalse(idle.due(1_000_000));
    }

    /** Without it, Paper keeps 170 MB of pre-1.13 block tables for this plugin. */
    @Test
    void pluginYmlSaysItIsNotALegacyPlugin() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(new InputStreamReader(
                IdleUndoTest.class.getResourceAsStream("/plugin.yml"), StandardCharsets.UTF_8));
        assertEquals("1.13", yml.getString("api-version"));
    }
}
