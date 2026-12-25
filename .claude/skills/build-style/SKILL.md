---
name: build-style
description: Minecraft building aesthetics - palettes, depth, roofs, detailing. Use when planning or critiquing how a Minecraft build looks.
---

# Building style guide

## Palette
- 3–5 blocks: one main, one or two accents, one trim, one roof. Example (medieval): stone_bricks / cobblestone / spruce_log / spruce_planks / dark_oak_stairs.
- The `building`, `facade`, `furnish` and `path` ops have ten ready palettes with proportions (`guide` topic `styles`); swap parts with `roles`.
- Contrast: base, wall, trim and roof must differ in brightness, or the shape disappears from a distance.
- Texture large surfaces with `noise:`, which makes patches as weather does; plain weights look like static: `noise:70%stone_bricks,20%cracked_stone_bricks,10%mossy_stone_bricks`. Mix blocks close in colour.
- Gradients go bottom-to-top from dark/rough to light/clean: `gradient:cobblestone,stone_bricks,smooth_stone`.

## Older servers
- If `get_context.server.legacy_blocks` is true (1.8-1.12), the block set is smaller: no lanterns, chains, concrete, deepslate, copper, mud, cherry/bamboo woods. Use `glowstone`/`sea_lantern`/`redstone_lamp` for light, `*_stained_clay`/`*_wool` for colour, `iron_bars` for chains. Unknown blocks are rejected with suggestions; check with `block_info` instead of guessing.

## Shape and depth
- No flat walls longer than ~5 blocks. Break them with log pillars one block out every 4–6 blocks, with windows between them in even rows, a sill below each, and a 1-block roof overhang. The `facade` op does this.
- More than one box: an L or T plan, a tower, a porch or a change in height gives a silhouette.
- Use odd widths (5, 7, 9) so doors, windows and roof peaks can be centred.
- Make the foundation one block wider than the walls, in a darker block.
- Use stairs and slabs for roof slopes and window sills, `[half=top]` stairs under eaves, and fences/walls for railings.
- No air gaps. A plain slab (`type=bottom`) fills only the lower half of its block, so a campfire, lantern, pot or block set on it floats half a block up. Under anything that rests on a slab, use a top slab (`stone_brick_slab[type=top]`) or a full block. Close the underside of overhangs (a chimney cap wider than its chimney, a fireplace hood, a ledge) with top slabs or `[half=top]` stairs, so no air shows beneath them. `check_region` reports blocks on bottom slabs as `gaps`.

## Roofs
- Gable: each side's stairs have `facing` pointing toward the ridge (the direction the slope rises), rising one block per step, with a full block or slab ridge. The roof should overhang the walls by one block.
- Steeper roofs (`pitch: steep`, two blocks up per step) read as medieval, gothic or alpine. Shallow ones (`pitch: shallow`, slabs) read as southern or industrial, flat ones as modern.
- A row of lighter or darker stairs along the gable edge (`trim`) and a window in the gable finish a roof.
- Close the gable ends with the trim block or planks, not the main wall block.
- In scripts use `Vox.roof_gable` / `Vox.roof_hip` (then `connect()` for the corners) instead of placing roof stairs by hand.

## Details (last phase)
- Light every ~8 blocks: lanterns, wall torches, or glowstone hidden under carpet.
- Add flower pots, barrels, trapdoor shutters, leaves on walls, path blocks to the door, and a few scattered coarse_dirt/gravel patches.
- Every room has a purpose and furniture (`furnish`); every house has a path to its door and something growing or in use around it (`path`, `landscape`, starter pieces).
- Keep the interior one block smaller than the shell on each side. Floors should be 4–5 blocks apart.

## Critique checklist (use on renders)
- Does the silhouette read clearly from the iso view (varied height, no box)?
- Is any wall or roof face flat and untextured?
- Is the palette consistent, with no stray blocks?
- Is anything floating, cut off, or clipping into terrain? Does anything sit on a bottom slab with half a block of air under it, or overhang open air?
- Are the proportions right (height vs width, roof vs walls ~1:1 for houses)?
