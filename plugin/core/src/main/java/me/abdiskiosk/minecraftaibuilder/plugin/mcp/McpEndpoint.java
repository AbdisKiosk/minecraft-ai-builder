package me.abdiskiosk.minecraftaibuilder.plugin.mcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import me.abdiskiosk.minecraftaibuilder.plugin.tools.Tool;
import me.abdiskiosk.minecraftaibuilder.plugin.tools.ToolRegistry;
import me.abdiskiosk.minecraftaibuilder.plugin.tools.ToolResult;

import java.util.Base64;
import java.util.List;

/**
 * Minimal stateless MCP server: JSON-RPC requests in, single JSON responses out. It listens on nothing itself;
 * the panel serves it as Streamable HTTP and passes the messages over the relay.
 * Supports initialize, ping, tools/list and tools/call; notifications are acknowledged and ignored.
 */
public final class McpEndpoint {

    static final List<String> PROTOCOL_VERSIONS = List.of("2025-06-18", "2025-03-26", "2024-11-05");

    static final String INSTRUCTIONS = """
            Builds in a live Minecraft server through WorldEdit.
            - Start with get_context (player position/facing, selection, server version).
            - Coordinates: +y up, +x east, +z south. "~n" is relative to the player's feet; "@name" is a marker the player set with /aibuilder mark <name> (get_context lists them). A region is "selection" (the player's WorldEdit selection; prefer it when there is one), "@name" (an area or region in get_context) or [x1,y1,z1,x2,y2,z2].
            - Every tool also takes "player" (who acts; default: the only online player, needed for ~ and selections when several are online) and "world".
            - Patterns are WorldEdit syntax with modern block names and states: 80%stone_bricks,20%andesite or oak_stairs[facing=east,half=top]. A stair's facing is the side it rises towards.
            - Blocks differ by server version. Unknown blocks and bad property values are rejected before anything is built; block_info gives valid names and properties.
            - Before you build something new, read guide (topic design): it turns a short wish into a design worth building.
            - build makes every edit. Put a whole phase in one call (one undo step) with "origin". Let its building, facade, roof, furnish, path and landscape ops do what they can; list blocks only for what makes the build special.
            - Check with check_region (text, cheapest) first, then checks=design, then one or two render_region; fix what they show before you say it is done. Avoid read_region mode=full.
            - Large or repetitive builds: write a script with the aibuilder Python SDK instead of many calls.""";

    /** A result larger than this (about 7,000 tokens) is refused instead of filling Claude's context. */
    static final int MAX_RESULT_CHARS = 24_000;

    private final ToolRegistry tools;
    private final String version;
    private final ToolStats stats = new ToolStats();
    // No HTML escaping: it would turn "=" and "'" into \\u003d / \\u0027 in the text Claude reads (states, errors).
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();
    private volatile Runnable onSession = () -> { };

    public McpEndpoint(ToolRegistry tools, String version) {
        this.tools = tools;
        this.version = version;
    }

    /** Runs when a client initializes a session; it must return at once (background work goes to its own thread). */
    public void onSession(Runnable hook) {
        this.onSession = hook;
    }

    /** Sizes of everything sent to and from Claude since the last reset. */
    public ToolStats stats() {
        return stats;
    }

    /** @return the response, or null when the message only contained notifications/responses */
    public JsonElement handle(JsonElement message) {
        if (message.isJsonArray()) {
            JsonArray out = new JsonArray();
            for (JsonElement e : message.getAsJsonArray()) {
                JsonObject r = e.isJsonObject() ? handleOne(e.getAsJsonObject()) : error(null, -32600, "invalid request");
                if (r != null) out.add(r);
            }
            return out.isEmpty() ? null : out;
        }
        if (!message.isJsonObject()) return error(null, -32600, "invalid request");
        return handleOne(message.getAsJsonObject());
    }

    private JsonObject handleOne(JsonObject req) {
        try {
            return dispatch(req);
        } catch (RuntimeException e) { // e.g. a method or tool name that is not a string
            JsonElement id = req.get("id");
            return id == null || id.isJsonNull() ? null : error(id, -32600, "invalid request: " + e.getMessage());
        }
    }

    private JsonObject dispatch(JsonObject req) {
        JsonElement id = req.get("id");
        if (!req.has("method")) {
            return null; // a response from the client; we never send requests
        }
        if (id == null || id.isJsonNull()) {
            return null; // notification
        }
        String method = req.get("method").getAsString();
        JsonObject params = req.has("params") && req.get("params").isJsonObject() ? req.getAsJsonObject("params") : new JsonObject();
        return switch (method) {
            case "initialize" -> {
                stats.record(ToolStats.SESSION, 0, INSTRUCTIONS.length(), 0);
                onSession.run();
                yield result(id, initialize(params));
            }
            case "ping" -> result(id, new JsonObject());
            case "tools/list" -> {
                JsonObject list = listTools();
                stats.record(ToolStats.SESSION, 0, gson.toJson(list).length(), 0);
                yield result(id, list);
            }
            case "tools/call" -> {
                if (!params.has("name")) yield error(id, -32602, "missing tool name");
                String name = params.get("name").getAsString();
                if (!tools.has(name)) yield error(id, -32602, "unknown tool: " + name);
                JsonObject args = params.has("arguments") && params.get("arguments").isJsonObject()
                        ? params.getAsJsonObject("arguments") : new JsonObject();
                ToolResult called = capped(name, tools.call(name, args));
                stats.record(name, gson.toJson(args).length(), gson.toJson(called.data()).length(), ToolStats.pngPixels(called.png()));
                yield result(id, callResult(called));
            }
            default -> error(id, -32601, "method not found: " + method);
        };
    }

    /** {@code result}, or an error saying how to ask for less when its text is over {@link #MAX_RESULT_CHARS}. */
    ToolResult capped(String tool, ToolResult result) {
        int chars = gson.toJson(result.data()).length();
        if (chars <= MAX_RESULT_CHARS) return result;
        return ToolResult.error(tool + " would return " + chars + " characters (about " + Math.round(chars / 3500.0)
                + "k tokens); the limit is " + MAX_RESULT_CHARS + ". Ask for less: a smaller region, or read_region"
                + " mode=summary or check_region instead of mode=full.");
    }

    private JsonObject initialize(JsonObject params) {
        String requested = params.has("protocolVersion") ? params.get("protocolVersion").getAsString() : null;
        JsonObject out = new JsonObject();
        out.addProperty("protocolVersion", PROTOCOL_VERSIONS.contains(requested) ? requested : PROTOCOL_VERSIONS.get(0));
        JsonObject capabilities = new JsonObject();
        JsonObject toolCaps = new JsonObject();
        toolCaps.addProperty("listChanged", false);
        capabilities.add("tools", toolCaps);
        out.add("capabilities", capabilities);
        JsonObject info = new JsonObject();
        info.addProperty("name", "aibuilder");
        info.addProperty("version", version);
        out.add("serverInfo", info);
        out.addProperty("instructions", INSTRUCTIONS);
        return out;
    }

    private JsonObject listTools() {
        JsonArray list = new JsonArray();
        for (Tool tool : tools.all()) {
            if (!tool.listed()) continue;
            JsonObject t = new JsonObject();
            t.addProperty("name", tool.name());
            t.addProperty("description", tool.description());
            t.add("inputSchema", tool.inputSchema());
            list.add(t);
        }
        JsonObject out = new JsonObject();
        out.add("tools", list);
        return out;
    }

    JsonObject callResult(ToolResult r) {
        JsonArray content = new JsonArray();
        if (r.png() != null) {
            JsonObject image = new JsonObject();
            image.addProperty("type", "image");
            image.addProperty("data", Base64.getEncoder().encodeToString(r.png()));
            image.addProperty("mimeType", "image/png");
            content.add(image);
        }
        JsonObject text = new JsonObject();
        text.addProperty("type", "text");
        text.addProperty("text", gson.toJson(r.data()));
        content.add(text);
        JsonObject out = new JsonObject();
        out.add("content", content);
        out.addProperty("isError", r.error());
        if (r.built() != null) {
            JsonArray box = new JsonArray();
            for (var v : new me.abdiskiosk.minecraftaibuilder.common.Vec3[]{r.built().min(), r.built().max()}) {
                box.add(v.x());
                box.add(v.y());
                box.add(v.z());
            }
            JsonObject meta = new JsonObject();
            meta.add("built", box);
            out.add("_meta", meta);
        }
        return out;
    }

    private static JsonObject result(JsonElement id, JsonObject result) {
        JsonObject o = new JsonObject();
        o.addProperty("jsonrpc", "2.0");
        o.add("id", id);
        o.add("result", result);
        return o;
    }

    private static JsonObject error(JsonElement id, int code, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("jsonrpc", "2.0");
        o.add("id", id);
        JsonObject err = new JsonObject();
        err.addProperty("code", code);
        err.addProperty("message", message);
        o.add("error", err);
        return o;
    }
}
