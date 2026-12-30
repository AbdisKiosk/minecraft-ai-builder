"""Thin client for the AIBuilder REST API.

Scripts get the same tools as the MCP server, but block data never passes through Claude's context:
Claude writes a short script, the script expands it into thousands of blocks.

    from aibuilder import Builder, box, SELECTION

    b = Builder.connect()                  # AIBUILDER_URL (https://<panel>/s/<server>) and AIBUILDER_TOKEN
    b.walls(SELECTION, "80%stone_bricks,20%andesite")
    b.block(10, 64, 10, "lantern")
    b.flush()                              # everything queued so far = one undo step

Keep scripts short, they are what Claude pays for: `b.at(origin)` makes coordinates small offsets, and
`Vox` (see vox.py) collects blocks locally with box/ring/weighted patterns and connects fences and panes.

No dependencies beyond the standard library.
"""

from __future__ import annotations

import base64
import json
import math
import os
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Iterable, Sequence

from .vox import Vox, pick, transform_state

__all__ = ["Builder", "AIBuilderError", "Vox", "box", "circle", "decode", "expand_layers", "pick", "SELECTION",
           "transform_state"]

SELECTION = "selection"

Vec = Sequence[Any]  # [x, y, z]; parts may be ints or "~n" relative strings


def _pos(position):
    """A position for the API: [x, y, z], or a "@marker" name left as it is."""
    return position if isinstance(position, str) else list(position)


class AIBuilderError(RuntimeError):
    """A tool call failed (unknown block, outside build zone, server unreachable, ...).

    `payload` is the server's full answer when there was one, e.g. {"status": "failed", "changed": 0, "error": "..."}.
    """

    def __init__(self, message: str, payload: dict | None = None):
        super().__init__(message)
        self.payload = payload or {}


def box(a: Vec, b: Vec) -> dict:
    """Region from two corners (any order)."""
    return {"min": list(a), "max": list(b)}


class Builder:
    def __init__(self, url: str | None = None, token: str | None = None,
                 player: str | None = None, world: str | None = None, timeout: float = 120):
        self.url = (url or os.environ.get("AIBUILDER_URL") or "").rstrip("/")
        self.token = token or os.environ.get("AIBUILDER_TOKEN")
        if not self.url:
            raise AIBuilderError("set AIBUILDER_URL to the server's address on the panel, https://<panel>/s/<server>")
        if not self.token:
            raise AIBuilderError("set AIBUILDER_TOKEN to your access token for this server (Connect your AI on its page in the panel)")
        self.player = player
        self.world = world
        self.timeout = timeout
        self._ops: list[dict] = []
        self._origin: list | None = None

    @classmethod
    def connect(cls, **kwargs) -> "Builder":
        return cls(**kwargs)

    # ---- raw access ----

    def call(self, tool: str, **args) -> dict:
        """Calls any tool by name, e.g. call("fill", region=..., pattern=...)."""
        if self.player and "player" not in args:
            args["player"] = self.player
        if self.world and "world" not in args:
            args["world"] = self.world
        body = json.dumps({k: v for k, v in args.items() if v is not None}).encode()
        req = urllib.request.Request(f"{self.url}/api/{tool}", data=body, method="POST", headers={
            "Authorization": f"Bearer {self.token}",
            "Content-Type": "application/json",
        })
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                return json.loads(resp.read() or b"{}")
        except urllib.error.HTTPError as e:
            payload = {}
            try:
                payload = json.loads(e.read())
                message = payload.get("error", str(e))
            except (ValueError, AttributeError):
                message = str(e)
            raise AIBuilderError(f"{tool}: {message}", payload if isinstance(payload, dict) else {}) from None
        except urllib.error.URLError as e:
            raise AIBuilderError(f"cannot reach {self.url}: {e.reason}") from None

    # ---- reads (run immediately) ----

    def context(self) -> dict:
        """Players, selection and `server` ({minecraft, legacy_blocks, height}); check it before picking blocks."""
        return self.call("get_context")

    def block_info(self, name: str) -> dict:
        """{valid, properties} for a block on THIS server, or {valid: False, closest: [...]}."""
        return self.call("block_info", name=name)

    def search_blocks(self, words: str) -> list[str]:
        return self.call("block_info", search=words)["matches"]

    def selection(self, summary: bool = False) -> dict:
        return self.call("get_selection", summary=summary)

    def read(self, region, mode: str = "summary", heightmap: bool = False) -> dict:
        return self.call("read_region", region=region, mode=mode, heightmap=heightmap)

    def check(self, region, checks: str | None = None, limit: int | None = None) -> dict:
        """Build mistakes as {"issues": [{"kind", "count", "at", "hint"}]}; checks="floating,dark" runs only those.

        One call covers a region of up to 2,000,000 blocks (the server's limits.max-read-volume). `limit` is how
        many coordinates each issue lists (default 5, up to 100).
        """
        return self.call("check_region", region=region, checks=checks, limit=limit)

    def render(self, region, view: str = "both", save_to: str | os.PathLike | None = None,
               size: str | None = None, corner: str | None = None) -> bytes:
        """PNG of a region (absolute coordinates). size: "small", "medium" (default) or "large".
        view: "both", "top", "iso" or an elevation "north"/"south"/"east"/"west"; corner: "se" (default), "sw", "ne"
        or "nw", where the iso camera stands.

        Looking at the picture costs Claude about width*height/750 tokens, so use "small" for progress checks.
        """
        png = base64.b64decode(self.call("render_region", region=region, view=view, size=size,
                                         corner=corner)["png_base64"])
        if save_to:
            Path(save_to).write_bytes(png)
        return png

    def undo(self, steps: int = 1) -> int:
        return self.call("undo", steps=steps)["undone"]

    def decorate(self, items: list | None = None, origin: Vec | None = None, remove=None) -> dict:
        """Sign text, container contents, item frames and armor stands; runs now, not queued.

        Each item is {"at": [x, y, z]} plus one of text=[lines], contents={item: count}, frame=item with
        facing, or stand={yaw, head, chest, legs, feet, hand, arms, small, base}. `remove` (a region) first
        deletes item frames and armor stands in it. NOT undoable: `undo` does not revert it, so flush the blocks
        it needs (signs, chests, walls) before calling. Returns {"set": n, "spawned": n, "removed": n}, zeros left out.
        """
        return self.call("decorate", items=items, origin=_pos(origin) if origin is not None else None, remove=remove)

    # ---- WorldGuard regions (run immediately; not undoable) ----

    def regions(self, where) -> list[dict]:
        """Settings of WorldGuard regions: a list of names, or every region touching a box, "selection" or "@name"."""
        return self.call("worldguard", show=where)["regions"]

    def signs(self, region, search: str | None = None) -> list[dict]:
        """Signs with a text as {"at", "text", "facing"}, "wall" for wall signs; at most 100, `search` narrows them."""
        return self.call("read_region", region=region, mode="signs", search=search)["signs"]

    def set_regions(self, *regions: dict, within=None, walls: int | None = None, test: bool | None = None) -> dict:
        """Creates WorldGuard regions, or changes only the fields given of existing ones; at most 100, all or none.

        Each is {"name", "region" or "points" [[x, z], ...], "y" ([min, max] or "full"), "priority", "parent",
        "owners", "members", "flags"}. Owners and members are players or "g:group"; a list replaces the old one, and
        ["+Ann", "-Bob"] adjusts it. Flags look like {"pvp": "deny", "entry-group": "non_members"}, None clears one.
        Instead of a box a region can follow a space of any form (a cave, a room, a quarry): "space" ([x, y, z] or
        several points in it) and/or "borders" [{"at", "out": "west" or "up"..., "radius": 10}] where it ends, and a
        "within" of its own. That needs `within`, a region around all the spaces; `walls` is how much wall belongs to
        them (default 2). test=True only reports.
        Returns {"created": n, "changed": n, "was": [what the changed fields were], ...}.
        """
        return self.call("worldguard", set=list(regions), within=within, walls=walls, test=test)

    def remove_regions(self, *names: str) -> dict:
        """Removes WorldGuard regions; "was" in the result holds them in the form set_regions takes."""
        return self.call("worldguard", remove=list(names))

    def tell(self, message: str, teleport: Vec | str | None = None) -> dict:
        """Chat message (max 256 characters) to the acting player, or to everyone when the console acts; runs now.

        teleport ([x, y, z] or "@marker") puts the acting player's feet there. Returns {"told": [names]}.
        """
        return self.call("tell", message=message, teleport=_pos(teleport) if teleport is not None else None)

    # ---- edits (queued until flush) ----

    def at(self, origin: Vec | None) -> "Builder":
        """Makes the coordinates of queued edits offsets from `origin` ([x, y, z], "~" allowed); None turns it off.

        Applies to a whole flush, so anything already queued is sent first. Reads and renders stay absolute.
        """
        self.flush()
        self._origin = _pos(origin) if origin is not None else None
        return self

    def _queue(self, op: str, **args) -> "Builder":
        self._ops.append({"op": op, **{k: v for k, v in args.items() if v is not None}})
        return self

    def fill(self, region, pattern: str):
        return self._queue("fill", region=region, pattern=pattern)

    def walls(self, region, pattern: str):
        return self._queue("walls", region=region, pattern=pattern)

    def outline(self, region, pattern: str):
        return self._queue("outline", region=region, pattern=pattern)

    def replace(self, region, mask: str, pattern: str):
        return self._queue("replace", region=region, **{"from": mask}, pattern=pattern)

    def cylinder(self, base: Vec, radius: float, height: int, pattern: str,
                 hollow: bool = False, radius_z: float | None = None):
        return self._queue("cylinder", base=_pos(base), radius=radius, radius_z=radius_z,
                           height=height, pattern=pattern, hollow=hollow)

    def sphere(self, center: Vec, radius: float, pattern: str, hollow: bool = False,
               radius_y: float | None = None, radius_z: float | None = None):
        return self._queue("sphere", center=_pos(center), radius=radius, radius_y=radius_y,
                           radius_z=radius_z, pattern=pattern, hollow=hollow)

    def pyramid(self, base: Vec, size: int, pattern: str, hollow: bool = False):
        return self._queue("pyramid", base=_pos(base), size=size, pattern=pattern, hollow=hollow)

    def line(self, start: Vec, end: Vec, pattern: str, thickness: float = 0):
        return self._queue("line", **{"from": _pos(start)}, to=_pos(end), pattern=pattern, thickness=thickness)

    def block(self, x, y, z, state: str):
        """Queues one block. Consecutive calls are merged into a single 'blocks' op."""
        if self._ops and self._ops[-1]["op"] == "blocks" and "origin" not in self._ops[-1]:
            self._ops[-1]["blocks"].append([x, y, z, state])
        else:
            self._ops.append({"op": "blocks", "blocks": [[x, y, z, state]]})
        return self

    def blocks(self, items: Iterable[Sequence[Any]], origin: Vec | None = None):
        """Queues [x, y, z, state] items; with origin they are offsets from it.

        A door, bed or tall plant needs one item: the server adds the other half.
        """
        return self._queue("blocks", blocks=[list(i) for i in items], origin=_pos(origin) if origin else None)

    def paste(self, blueprint: dict | str | os.PathLike | None = None, origin: Vec | None = None,
              rotation: int = 0, name: str | None = None, at: Vec | None = None, facing: str | None = None,
              style: str | None = None):
        """Queues a blueprint paste: a dict, a path, or name= of one saved with save_blueprint.

        A .json path is read here, so the file never has to reach the server's disk; a .schem/.schematic path
        is read by the server's WorldEdit, so it must be a file the server can see.

        Give origin (the min corner after rotation) or at: where a library asset's anchor block goes. facing
        ("north", "east", "south", "west", or the asset's own "up"/"down") turns an asset that has a stored facing,
        instead of rotation. Without an anchor, at is the min corner.

        A .schem or .schematic file is read by the Minecraft server, so it must be on that machine, in
        plugins/AIBuilder/blueprints or a directory in safety.blueprint-dirs.

        name= with style= is a starter piece in that style, e.g. paste(name="well", style="nordic", at=(0, 64, 0)).
        """
        if (origin is None) == (at is None):
            raise AIBuilderError("paste needs origin or at, not both")
        if facing is not None and rotation:
            raise AIBuilderError("paste takes facing or rotation, not both")
        where = {"origin": _pos(origin)} if origin is not None else {"at": _pos(at)}
        turn = {"facing": facing} if facing is not None else {"rotation": rotation}
        if name is not None:
            return self._queue("paste", name=name, style=style, **where, **turn)
        if not isinstance(blueprint, dict):
            path = Path(blueprint)
            if path.suffix in (".schem", ".schematic"):
                return self._queue("paste", path=str(path.resolve()), **where, **turn)
            blueprint = json.loads(path.read_text())
        return self._queue("paste", blueprint=blueprint, **where, **turn)

    def clone(self, region, to: Vec, rotation: int = 0, flip: str | None = None, repeat: int = 1,
              step: Vec | None = None, air: bool = False):
        """Queues a copy of a built region with its min corner at `to`; flip="x"|"z" mirrors before rotating.

        repeat > 1 places more copies, each `step` ([dx, dy, dz], never shifted by at()) further on. air=True
        copies air too instead of merging with what is there. Sign text and container contents are not copied.
        """
        return self._queue("clone", region=region, to=_pos(to), rotation=rotation or None, flip=flip,
                           repeat=repeat if repeat != 1 else None, step=list(step) if step else None, air=air or None)

    # The terrain ops read the ground when the batch is sent, before any queued op runs.
    def foundation(self, region, pattern: str):
        """Queues a fill from each column's ground up to the region's top (the level just under a build)."""
        return self._queue("foundation", region=region, pattern=pattern)

    def overlay(self, region, pattern: str, depth: int = 1, raise_: int = 0):
        """Queues replacing the top `depth` ground blocks, or with raise_ > 0 placing that many on top instead."""
        return self._queue("overlay", region=region, pattern=pattern, depth=depth if depth != 1 else None,
                           **{"raise": raise_ or None})

    def smooth(self, region, iterations: int = 2):
        """Queues WorldEdit's //smooth over the region."""
        return self._queue("smooth", region=region, iterations=iterations if iterations != 2 else None)

    def roof(self, region, stairs: str, style: str = "gable", along: str | None = None, overhang: int = 1,
             gable: str | None = None, ridge: str | None = None, pitch: str | None = None, wings=None, trim: str | None = None,
             dormers: bool = False):
        """Queues a stair roof over the walls whose footprint is `region`; the region's lowest y is the eaves row.

        style "gable" (ridge along the longer side, or along="x"|"z"; `gable` fills the end walls) or "hip".
        The roof sticks out `overhang` on all sides; an odd span is closed with `ridge` (default: the stairs' slab).
        Also style "gambrel" or "flat", pitch "shallow"|"normal"|"steep", `wings` ([x1, z1, x2, z2] each, joined to
        the main roof), `trim` (stairs of the gable edge) and `dormers`.
        """
        return self._queue("roof", region=region, stairs=stairs, style=style if style != "gable" else None, along=along,
                           overhang=overhang if overhang != 1 else None, gable=gable, ridge=ridge, pitch=pitch, wings=wings, trim=trim,
                           dormers=dormers or None)

    def building(self, region, style: str, floors: int = 1, door: str = "south", wings=None, roof: str | None = None,
                 pitch: str | None = None, dormers: bool = False, chimney: bool = True, roles: dict | None = None):
        """Queues a whole shell in a style: plinth, walls with depth, windows, floors, stairs, roof, door and lights.

        `region` is the outer walls with y = the floor, one above the ground; `wings` are more rectangles
        [x1, z1, x2, z2] that overlap or adjoin it. `roles` swaps blocks of the style, e.g. {"wall": "bricks"}.
        The flush result's "made" has the rooms' insides, for furnish.
        """
        return self._queue("building", region=region, style=style, floors=floors, door=door, wings=wings, roof=roof, pitch=pitch,
                           dormers=dormers or None, chimney=None if chimney else False, roles=roles)

    def facade(self, region, facing: str, style: str, bay: int | None = None, door: bool = False, roles: dict | None = None):
        """Queues one wall (1 block thick) with pillars, windows, sills and a cornice, seen from `facing`."""
        return self._queue("facade", region=region, facing=facing, style=style, bay=bay, door=door or None, roles=roles)

    # These three look at the world after everything else in the same flush, so they fit what the flush builds.
    def furnish(self, region, room: str, style: str = "medieval"):
        """Queues furniture for a room; `region` is its air from just above the floor."""
        return self._queue("furnish", region=region, room=room, style=style)

    def path(self, points: Iterable[Vec], width: int = 3, style: str | None = None, pattern: str | None = None, lights: int = 0):
        """Queues a path that follows the ground through `points`, with a lamp every `lights` blocks (0 = none)."""
        return self._queue("path", points=[_pos(p) for p in points], width=width, style=style, pattern=pattern, lights=lights or None)

    def landscape(self, region, type: str = "meadow", density: float = 1, trees: bool = True):
        """Queues grass, flowers, bushes and trees on the natural ground of the region, clear of what is built."""
        return self._queue("landscape", region=region, type=type, density=density if density != 1 else None, trees=None if trees else False)

    def tree(self, at: Vec, type: str = "oak"):
        """Queues a tree grown by the server (oak, birch, spruce, jungle, acacia, dark_oak, large_oak, ...).

        `at` is the lowest trunk block: it must be free, with dirt or grass below. A tree that cannot grow there
        is reported in the flush result's "warnings".
        """
        return self._queue("tree", at=_pos(at), type=type)

    def light(self, region, block: str = "torch"):
        """Queues placing `block` on the dark floors of the region until check()'s "dark" is clean.

        Runs after everything else in the same flush, so it lights what the flush builds.
        """
        return self._queue("light", region=region, block=block if block != "torch" else None)

    def save_blueprint(self, name: str, region, description: str | None = None) -> dict:
        """Saves a region to your asset library on the panel ({"saved", "size", "blocks"}); paste(name=...) places it.

        Behind an older panel it is saved on the server instead. `description` (at most 1000 characters, the first
        80 shown in get_context) is sent only when given. Runs immediately: flush() first if the region is queued.
        """
        return self.call("save_blueprint", name=name, region=region, description=description)

    def flush(self, wait: bool = True) -> dict | None:
        """Sends everything queued as one batch (= one undo step). Returns the result, {"changed": n} when done.

        On failure the queue is put back, so fix the cause (or `clear()`) and flush again. Blocks are validated
        before anything is placed, so an unknown block fails the whole batch with nothing built.
        """
        if not self._ops:
            return None
        ops, self._ops = self._ops, []
        try:
            result = self.call("batch", ops=ops, origin=self._origin)
            while wait and result.get("status") == "running":
                time.sleep(1)
                result = self.call("job_status", job=result["job"])
        except AIBuilderError:
            self._ops = ops + self._ops
            raise
        if result.get("status") == "failed":
            self._ops = ops + self._ops
            raise AIBuilderError(result.get("error", "job failed"), result)
        return result

    def clear(self) -> None:
        """Drops everything queued."""
        self._ops.clear()

    def __enter__(self) -> "Builder":
        return self

    def __exit__(self, exc_type, exc, tb) -> None:
        if exc_type is None:
            self.flush()
        else:
            self._ops.clear()


def circle(center_x: int, center_z: int, radius: float, steps: int | None = None):
    """Yields (x, z) points on a circle, useful for crenellations, pillars and paths."""
    steps = steps or max(8, int(2 * math.pi * radius))
    seen = set()
    for i in range(steps):
        a = 2 * math.pi * i / steps
        p = (center_x + round(radius * math.cos(a)), center_z + round(radius * math.sin(a)))
        if p not in seen:
            seen.add(p)
            yield p


def expand_layers(layers: list[list[str]]) -> list[list[str]]:
    """Blueprint layers with the "^" / "3^" row and layer repeats written out."""
    out: list[list[str]] = []
    for layer in layers:
        if layer and layer[0].endswith("^"):
            out.extend([out[-1]] * int(layer[0][:-1] or 1))
            continue
        rows: list[str] = []
        for row in layer:
            if row.endswith("^"):
                rows.extend([rows[-1]] * int(row[:-1] or 1))
            else:
                rows.append(row)
        out.append(rows)
    return out


def decode(read: dict) -> dict[tuple[int, int, int], str]:
    """A `read(region, mode="full")` result as {(x, y, z): state} in world coordinates."""
    ox, oy, oz = read["origin"]
    out = {}
    for y, layer in enumerate(expand_layers(read["layers"])):
        for z, row in enumerate(layer):
            x, count = 0, ""
            for ch in row:
                if ch.isdigit():
                    count += ch
                    continue
                for _ in range(int(count or 1)):
                    out[(ox + x, oy + y, oz + z)] = read["palette"][ch]
                    x += 1
                count = ""
    return out
