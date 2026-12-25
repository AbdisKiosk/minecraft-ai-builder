---
name: build
description: Workflow for building in Minecraft through the aibuilder MCP server - which tool to use, phases, checking the result, and keeping token use low. Use when asked to build, extend or fix something in the Minecraft world.
---

# Building in Minecraft

The MCP server's instructions cover coordinates, regions, patterns and undo, and the `build` tool lists its ops. This is the workflow on top of them.

## 1. Look first
- `get_context`: player position and facing, selection, `server.legacy_blocks` (true = 1.8-1.12 block set), markers and notes.
- Check `assets` (your library: names, sizes, descriptions) before inventing a window, pillar or tree. Reuse with a `paste` op's `name`; server-local `blueprints` take precedence on a name collision. Assets with `by` are shared with this server by another builder; your own win on a shared name. `save_blueprint` with `description` saves to your account when authenticated. If `assets_error` appears, don't assume the library is empty or silently replace the user's pieces.
- Place a library asset with `at` + `facing` rather than working out its corner: `at` is where its anchor block goes (the block its owner marked, e.g. the window's bottom middle in the wall), `facing` is the way it should face out (`north|east|south|west`; a floor or ceiling piece keeps its own `up`/`down`, turn it with `rotation`). An asset saved without a facing refuses `facing`: use `origin` (its min corner after rotation) + `rotation` as for any blueprint; without an anchor, `at` is that min corner.
- It may carry `lessons`: follow them. `feedback` (on a rejected draft or reverted build) and `corrections` (what people changed in your earlier builds) are said once: act on them, and save a rule that holds for later builds with `lesson` (`{"text","entry"}`).
- With a selection, pass `"region": "selection"`. Otherwise choose an origin near the player and say where it is.
- A place that is hard to describe: ask the player to stand there or look at it and run `/aibuilder mark <name>`, then use `"@name"` as a position or `origin`. When done, `tell` the player where the build is.
- `read_region` (add `heightmap` when the terrain matters) on the site. `mode=full` only for regions up to about 10x10x10.
- Unfamiliar block or state: `block_info`. Bad blocks are rejected before anything is placed, so a failed call leaves nothing behind.

## 2. Turn the wish into a brief
"Build a cosy house" is a brief to fill in, not to build literally. Before the first block, settle these and tell the user in two or three lines. Ask only when a wrong guess would waste the build:
- **Style**: one of the `building` op's styles (`guide` topic `styles`), or a palette of your own by the `build-style` skill.
- **Size**: real proportions and odd widths. Cottage 9x11, house 13x15, town hall 21x17 on 2-3 floors.
- **Silhouette**: never one box. A wing (L or T), a tower, a porch, a change in height.
- **One thing people remember**: a big gable window, a balcony, a tower, a bridge to the door.
- **Surroundings**: a path to the door, planting, something in use (well, stall, wood pile).

`guide` has a page each on `design`, `styles`, `shell`, `interior`, `outdoors`, `pieces` and `review`; read the one you need when you get there.

## 3. Build it the cheapest way
What you write costs the most, so say each thing once: one `build` call per phase, with `origin` (coordinates become small offsets) and `vars` for a pattern used twice. Let the server design what it can, then spend your own words on what makes this build special.

| Job | Use |
|---|---|
| A house or other building | `building`: plinth, walls with depth, windows, floors, stairs, roof, door, lights in a style |
| One wall of your own shell | `facade`: pillars, recessed windows, sills, shutters, cornice |
| Roof | `roof`: gable, hip, gambrel or flat; `pitch`, `wings` for L and T shapes, `dormers`, `trim` |
| A room | `furnish` with its `room` type |
| Windows, doors, lamps, stalls, wells | `paste` with `name` + `style` (`guide` topic `pieces`) |
| Paths, gardens | `path`, then `landscape` last |
| Walls, floors, rows | `fill` (`mode: walls` for a shell) |
| Details | one `blocks` op grouped by state; `[x1,y1,z1,x2,y2,z2]` is a box of that state |
| Trees | `tree`: grown by the server, so natural and never floating |
| Lighting a finished interior | `light` on its region, last |
| The same module several times | `paste` once per position (`save_blueprint` + `name`), or `clone` with `repeat` + `step`, `flip`, `rotation` |
| Over ~500 single blocks, loops, curves | A script (below) |

A whole homestead is one call. `y` of a building is its floor, one above the ground; `made[].rooms` in the result are the insides for `furnish`:

```json
{"origin": [104, 65, -20],
 "ops": [{"op": "building", "region": [0, 0, 0, 12, 0, 8], "wings": [[7, 8, 12, 14]], "style": "medieval", "floors": 2, "door": "south"},
         {"op": "furnish", "region": [1, 1, 1, 11, 4, 7], "room": "living", "style": "medieval"},
         {"op": "furnish", "region": [1, 6, 1, 11, 9, 7], "room": "bedroom", "style": "medieval"},
         {"op": "paste", "name": "well", "style": "medieval", "at": [-6, 0, 12]},
         {"op": "path", "points": [[3, -1, 11], [3, -1, 18], [10, -1, 24], [22, -1, 26]], "style": "medieval", "lights": 8},
         {"op": "landscape", "region": [-12, -1, -8, 24, -1, 28], "type": "meadow"}]}
```

By hand, a wall needs the same things: a base one block wider and darker, pillars one block out every 4-6 blocks, windows in even rows between them with a sill, and a roof that overhangs. A small stone hut with them:

```json
{"origin": [104, 64, -20], "vars": {"W": "noise:70%stone_bricks,20%cracked_stone_bricks,10%mossy_stone_bricks"},
 "ops": [{"op": "foundation", "region": [-1, -4, -1, 9, 0, 7], "pattern": "cobblestone"},
         {"op": "fill", "region": [-1, 0, -1, 9, 0, 7], "pattern": "noise:70%cobblestone,30%mossy_cobblestone"},
         {"op": "fill", "region": [1, 0, 1, 7, 0, 5], "pattern": "spruce_planks"},
         {"op": "fill", "region": [0, 1, 0, 8, 4, 6], "pattern": "$W", "mode": "walls"},
         {"op": "fill", "region": [1, 1, 1, 7, 4, 5], "pattern": "air"},
         {"op": "blocks", "blocks": {
           "spruce_log": [[0, 1, -1, 0, 4, -1], [8, 1, -1, 8, 4, -1], [0, 1, 7, 0, 4, 7], [8, 1, 7, 8, 4, 7], [-1, 1, 0, -1, 4, 0], [-1, 1, 6, -1, 4, 6], [9, 1, 0, 9, 4, 0], [9, 1, 6, 9, 4, 6]],
           "glass_pane": [[2, 2, 0, 2, 3, 0], [6, 2, 0, 6, 3, 0], [2, 2, 6, 6, 3, 6], [0, 2, 3, 0, 3, 3], [8, 2, 3, 8, 3, 3]],
           "spruce_stairs[facing=south,half=top]": [[2, 1, -1], [6, 1, -1]], "spruce_stairs[facing=north,half=top]": [[2, 1, 7, 6, 1, 7]],
           "spruce_door[facing=south]": [[4, 1, 0]], "spruce_stairs[facing=south]": [[4, 0, -2]]}},
         {"op": "roof", "region": [0, 5, 0, 8, 5, 6], "stairs": "dark_oak_stairs", "pitch": "steep", "gable": "spruce_planks", "trim": "spruce_stairs", "overhang": 1},
         {"op": "light", "region": [0, 0, 0, 8, 5, 6], "block": "lantern"}]}
```

Never hand-type long block lists or blueprints.

A door, bed or tall plant needs one entry: the other half is added. Fences, panes, walls and stair corners connect by themselves. Clone and saved blueprints copy block states only, not sign text or container contents.

Terrain ops read the ground as it is before the call. On a slope, put a `foundation` op (region top = the level just under the floor) before the walls so nothing floats; `overlay` lays paths and ground cover that follow the surface (`depth` replaces, `raise` adds on top); `smooth` blends cut or filled edges into the land.

## 4. Scripts
Write `builds/<name>.py` and run it from the repository root (`PYTHONPATH` already points at the SDK, so no `sys.path` lines):

```python
"""Stone hut. Run: python3 builds/hut.py"""
from aibuilder import Builder, Vox

b = Builder.connect()
v = Vox(origin=(104, 64, -20))                 # local coordinates from here on
v.box(0, 0, 0, 8, 4, 6, "70%stone_bricks,30%andesite")
v.box(1, 1, 1, 7, 4, 5, "air")
v.ring(0, 5, 0, 8, 6, "oak_fence")
b.blocks(v.items())                            # world coordinates
b.roof([104, 69, -20, 112, 69, -14], "spruce_stairs", gable="spruce_planks")
b.landscape([98, 63, -26, 118, 63, -8])
b.light([104, 64, -20, 112, 69, -14])
print(b.flush())                               # one undo step
```

- `Vox` has `set`, `box`, `ring`, weighted patterns, `roof_gable`, `roof_hip`, `arch(x0, x1, y, z, rise, state)`, `mirror(axis, at)`, `rotate(turns, about)`, `connect` (only needed on FastAsyncWorldEdit); do not rewrite those helpers. `v.b` is the underlying dict.
- For shapes rather than single blocks, `b.at(origin)` then `b.fill`, `b.cylinder`, `b.building`, `b.roof`, `b.furnish`, `b.path`, `b.light`, ... with small offsets.
- One function per phase and a phase name as argument, so a fix reruns one phase, not the whole build.
- Print only the flush result. Check with `b.check(region)`, which covers up to 2,000,000 blocks in one call; do not write your own checkers or read regions back to verify. Save renders with `b.render(region, save_to=...)` and look at the file only when needed.

## 5. Phases and checks
- Shell (`building`, or foundation, walls and roof), interior, details, surroundings. One `build` call or script phase per step, so each is one `undo`.
- After a phase, `check_region` on it first: the cheapest check, a few coordinates of floating or unsupported blocks, blocks hovering on bottom slabs (`gaps`), lone door/bed halves, reversed stairs, unconnected fences/panes and dark floors (`limit` lists more coordinates). Fix the real ones; `light` fixes dark floors.
- Then `check_region` with `checks: "design"`: flat walls, big plain surfaces, roofs cut off at the wall, empty rooms and blocked doors, as coordinates. It is advice: fix what the style does not want.
- Then one `render_region` (default: small isometric view, a few hundred tokens). `"top"` or `"both"` when the floor plan matters, an elevation (`"north"`, `"south"`, `"east"`, `"west"`) to judge a facade, the opposite `corner` (e.g. `"nw"`) to see the back, `"large"` only for the final look of a big build.
- Last, `decorate` the placed signs and containers, and add item frames (`facing` = away from the wall) and armor stands:
  `{"origin": [104, 64, -20], "items": [{"at": [2, 2, 0], "text": ["The Inn", "Rooms"]}, {"at": [1, 1, 5], "contents": {"bread": 6, "torch": 16}}]}`.
  `undo` does not revert it; undoing the blocks removes a sign or chest with its data, and `remove` clears frames and stands.
- For a critique of how it looks, give the region and the brief to the `build-reviewer` subagent: the images stay in its context and you get back at most six concrete fixes.
- Fix the three weakest points before you call a build done, once; then stop.
- To confirm a small fix, `check_region` or `read_region` counts are cheaper than another render.

## 6. Large builds with subagents
Every subagent starts by paying for its own context, and a changed requirement costs a rebuild and a re-check, so:
- Settle the spec (sizes, palette, what goes inside) before anyone builds.
- Give each agent a region of its own and tell it to stay inside; neighbours' regions are read-only.
- Ask for one short final report (region, what was built, what `check_region` still shows), no progress messages.
- Use a smaller model for checking and read-only work.

## 7. WorldGuard regions
Only when the server has the `worldguard` tool. Make or change regions when the player asks for protection or rules ("nobody may build here", "no pvp in the arena"), not on your own after a build; offer it instead.
- Take the box from the `selection`, an "@area" or what you just built plus a margin. Protect ground with `"y": "full"`, or people dig in from below; use a real `y` range for floors of one building.
- A new region already keeps everyone but its owners and members from building. Do not set `build: deny`: it locks the owners out too. A public place where all may build is `build: allow`; doors and buttons for visitors are `use: allow`, chests `chest-access: allow`.
- A plot inside a town needs a higher `priority` than the town, or the town as `parent` (then the town's owners and members count in the plot). `same_priority_overlaps` in a result means this is missing.
- Many plots: one `set` with all of them, sharing a `parent` that carries the flags.
- Caves, mines, tunnels, rooms, anything a box does not fit: let the region follow the space (`space`, `borders`) instead of stacking boxes by hand. It takes the air around a point, with its walls.
  - Learn the layout first, from whatever this server uses: `read_region` `mode=signs` (work out from the texts what they mean and which are entrances), markers, areas, renders, or the player. Do not assume a naming scheme; name regions as the player or the existing regions do.
  - A `border` is one opening and `out` is the way that leaves the space: a sign at an entrance usually faces those who come in, so its `facing` is `out`. Use `up`/`down` for floors joined by a shaft or stairs. Without a border two spaces meet halfway, which is fine for a doorway.
  - Put all neighbouring spaces in one call: one alone runs on into the next until a border stops it.
  - `test=true` first, and compare the results: `spills`, or far more `air` than its neighbours, means it leaked out through an opening. Add a border there or a `within`. When you cannot tell where a space should end, ask.
  - Under open sky (a quarry, a courtyard) nothing encloses it: give that region its own `within`.
  Members, flags and priority set on such a region count in all of it.
- `show` the region before changing members or flags you did not set. There is no undo: `was` in a result holds the old settings, so `set` it again to take a change back (`flags_not_set` are cleared with null).
- Say which regions you made, who can build there and which flags are on.

```json
{"set": [{"name": "town", "region": "@town", "y": "full", "owners": ["Ann"], "flags": {"pvp": "deny", "creeper-explosion": "deny", "greeting": "Welcome to town"}},
         {"name": "plot-1", "region": [104, 60, -20, 112, 90, -14], "priority": 10, "members": ["Bob"]}]}
```

## 8. When something is off
- `undo` reverts the last `build` call. A result with `"status": "running"` is still working: poll `job_status`.
- With several players online, pass `player`; without it calls act as the console and `~` coordinates and selections fail.
