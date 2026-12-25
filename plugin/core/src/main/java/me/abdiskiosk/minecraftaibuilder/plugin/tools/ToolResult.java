package me.abdiskiosk.minecraftaibuilder.plugin.tools;

import com.google.gson.JsonObject;
import me.abdiskiosk.minecraftaibuilder.common.Box;

/**
 * Structured result of a tool call, optionally with a PNG image.
 *
 * @param built where an edit changed the world; sent beside the result ({@code _meta.built}), where the panel's chat
 *              reads it and the AI pays nothing for it. Null when nothing changed.
 */
public record ToolResult(JsonObject data, byte[] png, boolean error, Box built) {

    public ToolResult(JsonObject data, byte[] png, boolean error) {
        this(data, png, error, null);
    }

    public ToolResult at(Box where) {
        return new ToolResult(data, png, error, where);
    }

    public static ToolResult of(JsonObject data) {
        return new ToolResult(data, null, false);
    }

    public static ToolResult image(byte[] png, JsonObject data) {
        return new ToolResult(data, png, false);
    }

    public static ToolResult error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("error", message);
        return new ToolResult(o, null, true);
    }
}
