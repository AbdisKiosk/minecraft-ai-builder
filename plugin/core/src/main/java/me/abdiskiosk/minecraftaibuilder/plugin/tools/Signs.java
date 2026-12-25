package me.abdiskiosk.minecraftaibuilder.plugin.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.RegionCodec;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;
import me.abdiskiosk.minecraftaibuilder.plugin.BuildService;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What signs say, for read_region mode=signs: how people mark places, in whatever words they use. */
final class Signs {

    private static final int MAX_LISTED = 100;
    /** Signs read per visit to the main thread. */
    private static final int BATCH = 500;
    private static final Pattern ROTATION = Pattern.compile("rotation=(\\d+)");
    private static final Pattern FACING = Pattern.compile("facing=(\\w+)");

    private record At(Vec3 pos, String state) {
    }

    private Signs() {
    }

    /** @param search only signs with this in their text, or null for every sign with a text */
    static ToolResult read(BuildService service, String world, Box box, String[] states, String search) {
        List<At> all = new ArrayList<>();
        for (int i = 0; i < states.length; i++) {
            if (states[i] == null || !RegionCodec.stripProperties(states[i]).endsWith("sign")) continue;
            int x = i % box.sizeX(), z = i / box.sizeX() % box.sizeZ(), y = i / box.sizeX() / box.sizeZ();
            all.add(new At(box.min().add(x, y, z), states[i]));
        }
        String word = search == null ? "" : search.toLowerCase(Locale.ROOT);
        JsonArray signs = new JsonArray();
        int[] more = {0};
        for (int from = 0; from < all.size(); from += BATCH) {
            List<At> batch = all.subList(from, Math.min(all.size(), from + BATCH));
            service.sync(() -> {
                World w = Bukkit.getWorld(world);
                if (w == null) throw new EditException("unknown world '" + world + "'");
                for (At at : batch) {
                    BlockState state = w.getBlockAt(at.pos().x(), at.pos().y(), at.pos().z()).getState();
                    if (!(state instanceof Sign)) continue;
                    String text = text(((Sign) state).getLines());
                    if (text.isEmpty() || !text.toLowerCase(Locale.ROOT).contains(word)) continue;
                    if (signs.size() >= MAX_LISTED) {
                        more[0]++;
                        continue;
                    }
                    JsonObject o = new JsonObject();
                    o.add("at", Tools.vec(at.pos()));
                    o.addProperty("text", text);
                    o.addProperty("facing", facing(at.state()));
                    if (at.state().contains("wall_")) o.addProperty("wall", true);
                    signs.add(o);
                }
                return null;
            });
        }
        JsonObject out = new JsonObject();
        out.add("signs", signs);
        if (more[0] > 0) out.addProperty("more", more[0]);
        return ToolResult.of(out);
    }

    /** The lines that say something, without colours, as "Line one | Line two". */
    static String text(String[] lines) {
        List<String> said = new ArrayList<>();
        for (String line : lines) {
            String plain = line == null ? "" : line.replaceAll("§.", "").trim();
            // Old worlds are full of signs whose empty lines were saved as a pair of quotes.
            if (!plain.replace("\"", "").isEmpty()) said.add(plain);
        }
        return String.join(" | ", said);
    }

    /** Defaults are left out of states: a standing sign then faces south, a wall sign north. */
    static String facing(String state) {
        Matcher m = FACING.matcher(state);
        if (m.find()) return m.group(1);
        if (state.contains("wall_")) return "north";
        m = ROTATION.matcher(state);
        return Directions.name(m.find() ? Integer.parseInt(m.group(1)) : 0);
    }
}
