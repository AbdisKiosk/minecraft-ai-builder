package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Blend;
import me.abdiskiosk.minecraftaibuilder.common.BlockTraits;
import me.abdiskiosk.minecraftaibuilder.common.EditException;
import me.abdiskiosk.minecraftaibuilder.common.Halves;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Blocks a generator has decided on so far; a later one replaces an earlier one at the same place. */
final class Canvas {

    static final int MAX_BLOCKS = 400_000;

    private final Map<Vec3, String> blocks = new LinkedHashMap<>();
    private final Map<String, Blend> blends = new HashMap<>();

    /** Places one block of {@code pattern}: a state, a weighted list or a {@link Blend}. */
    void set(Vec3 at, String pattern) {
        Blend b = blends.computeIfAbsent(pattern, Blend::of);
        blocks.put(at, b.at(at.x(), at.y(), at.z()));
        if (blocks.size() > MAX_BLOCKS) throw new EditException("this would be more than " + MAX_BLOCKS + " blocks; make it smaller");
    }

    void set(int x, int y, int z, String pattern) {
        set(new Vec3(x, y, z), pattern);
    }

    /** Only where nothing has been placed yet. */
    void add(Vec3 at, String pattern) {
        if (!blocks.containsKey(at)) set(at, pattern);
    }

    void box(int x0, int y0, int z0, int x1, int y1, int z1, String pattern) {
        for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
            for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++)
                for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) set(x, y, z, pattern);
    }

    String get(Vec3 at) {
        return blocks.get(at);
    }

    boolean isEmpty() {
        return blocks.isEmpty();
    }

    /** The blocks as one op, with what stands on or hangs from another block after the blocks that hold it. */
    List<Op> ops() {
        if (blocks.isEmpty()) return List.of();
        List<Op.BlockAt> firm = new ArrayList<>(), attached = new ArrayList<>();
        blocks.forEach((at, state) -> {
            boolean loose = BlockTraits.needsFloor(state) || BlockTraits.wallAttached(state) || state.contains("hanging=true")
                    || state.contains("_bed[");
            (loose ? attached : firm).add(new Op.BlockAt(at, state));
        });
        List<Op> out = new ArrayList<>();
        if (!firm.isEmpty()) out.add(new Op.Blocks(firm));
        if (!attached.isEmpty()) out.add(new Op.Blocks(Halves.complete(attached)));
        return out;
    }
}
