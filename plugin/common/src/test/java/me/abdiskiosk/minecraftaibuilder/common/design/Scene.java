package me.abdiskiosk.minecraftaibuilder.common.design;

import me.abdiskiosk.minecraftaibuilder.common.Blend;
import me.abdiskiosk.minecraftaibuilder.common.BlockState;
import me.abdiskiosk.minecraftaibuilder.common.Box;
import me.abdiskiosk.minecraftaibuilder.common.IsoRenderer;
import me.abdiskiosk.minecraftaibuilder.common.Lighting;
import me.abdiskiosk.minecraftaibuilder.common.BlockTraits;
import me.abdiskiosk.minecraftaibuilder.common.Op;
import me.abdiskiosk.minecraftaibuilder.common.RegionCodec;
import me.abdiskiosk.minecraftaibuilder.common.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** A small world the generators' ops are applied to, standing in for WorldEdit. */
final class Scene {
    final Box box;
    final String[] states;

    Scene(Box box) {
        this.box = box;
        this.states = new String[(int) box.volume()];
        Arrays.fill(states, "air");
    }

    /** Flat grass with its surface at {@code y}. */
    Scene ground(int y) {
        for (int x = box.min().x(); x <= box.max().x(); x++)
            for (int z = box.min().z(); z <= box.max().z(); z++)
                for (int h = box.min().y(); h <= y; h++) set(new Vec3(x, h, z), h == y ? "grass_block" : "dirt");
        return this;
    }

    void set(Vec3 at, String state) {
        if (!box.contains(Box.of(at, at))) throw new AssertionError("outside the scene: " + at + " " + state);
        states[RegionCodec.index(box, at.x(), at.y(), at.z())] = state;
    }

    String at(int x, int y, int z) {
        return box.contains(Box.of(new Vec3(x, y, z), new Vec3(x, y, z))) ? states[RegionCodec.index(box, x, y, z)] : "air";
    }

    String[] read(Box b) {
        return RegionCodec.crop(box, states, b);
    }

    Scene apply(List<Op> ops) {
        List<Op> late = ops.stream().filter(o -> o instanceof Op.Late).toList(), lights = ops.stream().filter(o -> o instanceof Op.Light).toList();
        for (Op op : ops) {
            if (op instanceof Op.Blocks b) b.blocks().forEach(at -> set(at.pos(), at.state()));
            else if (op instanceof Op.Fill f) {
                Blend blend = Blend.of(f.pattern());
                for (int x = f.box().min().x(); x <= f.box().max().x(); x++) for (int y = f.box().min().y(); y <= f.box().max().y(); y++)
                    for (int z = f.box().min().z(); z <= f.box().max().z(); z++) set(new Vec3(x, y, z), blend.at(x, y, z));
            } else if (op instanceof Op.Tree t) {
                for (int y = 0; y < 5; y++) set(t.at().add(0, y, 0), t.type() + "_log");
                for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = 3; y <= 6; y++)
                    if (Math.abs(x) + Math.abs(z) + Math.max(0, y - 4) <= 3 && at(t.at().x() + x, t.at().y() + y, t.at().z() + z).equals("air")) set(t.at().add(x, y, z), t.type() + "_leaves");
            }
        }
        for (Op op : late) {
            Op.Late l = (Op.Late) op;
            List<Op> planned = l.planner().plan(l.read(), read(l.read()));
            for (Op q : planned) if (!l.box().contains(q.bounds())) throw new AssertionError(l.kind() + " left its box: " + q.bounds());
            apply(planned);
        }
        for (Op op : lights) {
            Op.Light l = (Op.Light) op;
            Box seen = l.box().withY(Math.max(box.min().y(), l.box().min().y() - 1), box.max().y());
            Lighting.place(seen, read(seen), BlockTraits.light(l.block()), l.box().max().y()).forEach(v -> set(v, l.block()));
        }
        return this;
    }

    /** The states with panes and fences joined to their neighbours, as a server does by itself. */
    private String[] connected() {
        String[] out = states.clone();
        for (int x = box.min().x() + 1; x < box.max().x(); x++) for (int y = box.min().y(); y <= box.max().y(); y++) for (int z = box.min().z() + 1; z < box.max().z(); z++) {
            String s = at(x, y, z);
            if (s.contains("_stairs[")) {
                out[RegionCodec.index(box, x, y, z)] = shaped(s, x, y, z);
                continue;
            }
            if (!s.contains("pane") && !s.endsWith("fence") && !s.endsWith("bars")) continue;
            StringBuilder p = new StringBuilder();
            for (Side d : Side.values()) {
                String n = at(x + d.dx, y, z + d.dz);
                if (BlockTraits.solid(n) || n.equals(s)) p.append(p.length() > 0 ? "," : "").append(d.key()).append("=true");
            }
            if (p.length() > 0) out[RegionCodec.index(box, x, y, z)] = s + "[" + p + "]";
        }
        return out;
    }

    private String shaped(String s, int x, int y, int z) {
        BlockState a = BlockState.parse(s);
        Side f = Side.of(a.props().get("facing"));
        for (boolean behind : new boolean[]{true, false}) {
            Side d = behind ? f : f.opposite();
            String n = at(x + d.dx, y, z + d.dz);
            if (!n.contains("_stairs[")) continue;
            BlockState b = BlockState.parse(n);
            Side g = Side.of(b.props().get("facing"));
            if (g.alongX() == f.alongX() || !b.props().getOrDefault("half", "").equals(a.props().getOrDefault("half", ""))) continue;
            return s.replace("]", ",shape=" + (behind ? "outer_" : "inner_") + (g == f.right() ? "right" : "left") + "]");
        }
        return s;
    }

    /** Writes a picture when the PICTURES variable names a directory; for looking at a generator's work. */
    Scene picture(String name, IsoRenderer.View view, IsoRenderer.Corner corner) {
        String dir = System.getenv("PICTURES");
        if (dir == null) return this;
        try {
            Files.write(Path.of(dir, name + ".png"), IsoRenderer.render(box, connected(), view, corner, IsoRenderer.Size.LARGE).png());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return this;
    }
}
