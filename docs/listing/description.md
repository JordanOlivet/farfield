![Farfield](https://cdn.modrinth.com/data/3ToF1nXi/images/51830b7991218d6e6fca326bdf0fa9cfaac1a44e.png)

**Farfield** shows your world far past your render distance: 4,096 blocks by default, out to the world border if you ask (~33 millions blocks). Mountains, coasts, forests and seas are drawn as levels of detail (LOD), for a fraction of what real chunks would cost, and the terrain your world has not generated yet is drawn too, so the horizon is never empty.

NeoForge, Fabric and Forge · single player and servers

![Vanilla at 8 chunks against Farfield, the same view](https://cdn.modrinth.com/data/3ToF1nXi/images/8fb598c574cfe1c5523934b431dd147eee863783.png)

## Far terrain that blends in

- The LODs start exactly where the game's own terrain ends, with its block colors and textures (modded blocks included), biome tints and Biome Blend, smooth lighting, day and night, and its fog.
- Up close they keep the details that read from afar: water at vanilla's height, grass and flowers, kelp, and the shapes of fences, walls, panes and stairs. Farther away, coarser levels take over where a block would be smaller than a few pixels on screen (the Detail setting).
- The distance is yours to set, from 256 blocks to the world border (Fog Distance): the far levels are coarse, so the cost grows slowly with it. Under a shader pack it stops at 262,144 blocks.
- After a join or a teleport the view fills from you outward.
- Works with Sodium and Embeddium, and with shader packs under Iris or Oculus (below).

![Vanilla at 8 chunks against Farfield, the same view](https://cdn.modrinth.com/data/3ToF1nXi/images/b7cb5ac50ffadb76540871cea8efb5a3ce013630.png)

## A horizon that is never empty

The terrain your world has not generated yet is previewed from its seed:

- relief, rivers, seas, ice and icebergs, and villages;
- the ground the world's own surface rules lay there: sand, snow, terracotta, the blocks of biome mods;
- trees, plants and rocks grown where the game will place them, from every mod that adds them;
- the sea floor's kelp, seagrass and coral reefs;
- the light of glowing blocks (lava, sea pickles, mods' glowing plants) and the lakes the world digs.

Real terrain replaces the preview chunk by chunk as you explore. The preview is built in the background, on threads you set; you choose whether it shows its trees, its plants and its other features. More biomes in the gallery.

![One view: the LODs of the terrain explored so far](https://cdn.modrinth.com/data/3ToF1nXi/images/3e2be4b5c3b40b8a561fb516d43113520c999c92.jpg)

![The same view: the preview fills the horizon](https://cdn.modrinth.com/data/3ToF1nXi/images/22f3cb52052473cab1dbdb617c331bbcfda080df.jpg)

![A world just created: almost all of it is the preview](https://cdn.modrinth.com/data/3ToF1nXi/images/3e7dd680ff8564ae8bd461fc657e2a700ebe926c.png)

![Badlands and a warm sea, in the preview](https://cdn.modrinth.com/data/3ToF1nXi/images/cc881c2cf1673a67bf6e434146a6355f6d4c48ed.png)

![A desert coast, coral reefs under the warm sea](https://cdn.modrinth.com/data/3ToF1nXi/images/a0b75614bd43233673702da379226ca782965374.png)

## Shader packs

With Iris (Oculus on Forge), the LODs are drawn and lit by your shader pack, water and its reflections included, through the contract the pack already ships for far terrain: Voxy's (Photon, Complementary, BSL, MakeUp: tested), or Distant Horizons' for packs that ship only that one. Farfield takes the place of those mods; do not install them beside it. On Minecraft 26.3, use Iris 1.11.7: Iris 1.12 changed what Farfield hooks into, so with it your shader pack draws without the distant terrain until Farfield supports it.

![Under Photon: the LODs and the preview lit by the shader pack](https://cdn.modrinth.com/data/3ToF1nXi/images/f35168b81ee4190f5611bd683135971ba687782a.jpg)

![The same view under Complementary](https://cdn.modrinth.com/data/3ToF1nXi/images/2b4aa6ad27aad3c1fc8d1ab9d22961e500699c9b.jpg)

## Single player and servers

| Where you play | What you get |
|---|---|
| Single player | LODs of every chunk your world has, and the preview |
| Server with Farfield | The server builds the LODs and the preview and sends them to you, nearest first |
| Server without Farfield | Your client builds the LODs from the chunks it receives, kept per server; no preview (it needs the seed) |

`/farfield import` builds the LODs of every chunk a world already has, in the background: in single player, or from the server console. A dedicated server does it by itself at start for the chunks its LODs never saw.

## For server owners

Install Farfield on the server and on the players' clients; both need the same Farfield version to stream, whatever their loaders (a Fabric client streams from a Forge server). Settings in `config/farfield-server.properties`:

- `streaming_radius`: how far around a player LODs and the preview are sent (default 4,096 blocks, up to the world border), each to the player's own distance within it.
- `player_kbps` and `total_kbps`: bandwidth caps per player and for all players (defaults 1,024 and 10,240 KB/s); the game's own packets always pass first.
- `full_data`: off by default, so only what is seen from the sky down is sent. **Caves and ores stay out of the LODs** your players receive.
- `preview` and `preview_features`: the preview around each player, with the world's features, built on low-priority threads (on by default). `preview_feature_exclude` leaves out features by id (`biomesoplenty:*`, `*:patch_*`). `preview_features_distance` (default 1250, up to 4096): the real features grow this near a player; farther, the preview draws each biome's canopy from what they grow there, at a fraction of the cost.
- `preview_spawn_radius` (default 4096, up to the world border, 0 off): the preview around the world's spawn is built from the server's start, before anyone joins: every level within 16384 blocks, and past that what a player at the spawn sees, to the radius. `/farfield pregen start <x> <z> <radius>` prepares any other area (`pause`, `resume`, `cancel`, `list`); tasks resume after a restart. `pregen_when_players=pause` (default) holds them while players are online, `run` keeps them going behind the players' own preview. `pregen_threads` (default auto) sets their threads while nobody is online.
- `preview_threads` (default auto, 1 to 16): the threads that build the preview around players. More builds it sooner but takes cores from the server's own chunk generation.
- `import_on_start` (default true): at start, the server reads into its LODs the region files they never saw, a world that lived without Farfield or regions changed while it was away, nearest the spawn first, under the same player rule (`/farfield import pause|resume|status`).
- `dimension_exclude` (empty by default): dimensions where Farfield does nothing, by id (`mymod:mining`, `othermod:*`): no LODs, no import, no preview, nothing sent to players. Single player reads it too. Players' clients build and draw nothing there either (Farfield 1.3.2 and later on the client). A player can also set the same key in `config/farfield-client.properties`, for any server.

## Tested with other mods

Every mod below was run beside Farfield. Many others work too: these are the ones checked, and what to expect with each.

### Rendering and atmosphere

| Mod | With Farfield |
|---|---|
| Sodium (0.8 and 0.5), Embeddium | The distant terrain starts exactly where their terrain ends, with the same fog, and waits for their chunks to fade in. |
| Iris, Oculus | Your shader pack draws and lights the distant terrain (Shader packs, above). Tested with Photon, Complementary Reimagined and Unbound, BSL and MakeUp. Iris 1.12 (26.3): not yet, the shader pack draws without the distant terrain. |
| Living Horizons | Its haze, light and sun glare reach the distant terrain, with nothing to set. |
| BCLib (BetterEnd, BetterNether) | The fog it draws in place of the game's moves out with the distant terrain, in the Overworld and in the End, so the far view stays clear. |
| Fog (IMB11) | Its fog spreads over the distant terrain at the same shares of your view, with its colors, and stays thicker in rain and underground. |
| Antarchy | Elythia's fog spreads over the distant terrain by day and by night, as it follows your view; the thick fog of its fungal reserve stays thick. |
| Ecliptic Seasons | The distant terrain follows the seasons: its grass, foliage and leaves take the season's colors, and snow covers it where the season snows (not under a shader pack). |
| Nether Overworld | Its Nether fog moves out with the distant terrain to your thick fog distance, with no grey gap between the game's terrain and the far view. |

### World generation, in the preview

| Mod | With Farfield |
|---|---|
| Biomes O' Plenty, Terralith | Their biomes, ground, trees and plants show in the preview. |
| Nullscape | The End's floating islands are previewed layer by layer, as the real ones stand. |
| Archipelago World | Its islands are previewed as the mod shapes them, with its sea or its open sky, on NeoForge 1.21.1. |
| C2ME | The preview builds beside its faster world generation. |
| ModernFix | The preview's ground matches the real one with its optimizations on. |
| Exotic Worlds | On a world that wraps around, the distant terrain carries on past the edge: you see the other side of the world, out to half its width. The preview stays off there, so only explored terrain shows. |
| Antarchy | Elythia is previewed to the horizon with its own ground, and the other dimensions' previews keep theirs beside the mod. Thoraxis and Cavaryn lie under a ceiling: only explored terrain shows there, as in the Nether. |

### Nothing to set

Lithium, FerriteCore, Chunky and Sinytra Connector.

### Works, with a limit

| Mod | With Farfield |
|---|---|
| Create: Sky, Cirrus | They run beside Farfield, but their clouds are drawn over the distant terrain and stop before the horizon. Farfield has what they need to fix it (For mod developers, below); the rest is on their side. |
| Distant Horizons, Voxy | Other LOD mods: use one at a time. Beside one of them Farfield stays off and says so in the chat. |

### Large modpacks

Farfield is also tested inside large modpacks, on NeoForge and on Fabric, from 76 to 678 mods, with and without a shader pack. Every pack is its own mix, so yours may hold a mod Farfield has not met yet: if something looks wrong, tell us which pack in the [GitHub issues](https://github.com/JordanOlivet/farfield/issues).

## For mod developers

Does your mod draw clouds, haze, light shafts, weather or anything else over the far view? Farfield draws its distant terrain with a depth of its own, so your effect sees sky where that terrain is. Farfield has a small client API that gives it back, in two ways:

- **Your effect reads the game's depth once the world is drawn** (haze, light shafts, ambient occlusion, sun glare): call `FarfieldClientApi.requestGameDepth("yourmodid")` once at client setup. Farfield then writes its distant terrain into the game's depth buffer before your pass runs. Your shader does not change.
- **You draw inside the world, or you need the far terrain's true distance** (clouds, cloud shadows): call `FarfieldClientApi.requestLodDepth("yourmodid")` once, then read `lodFrame()` each frame: a depth texture of the distant terrain, the matrix that reads it, and how far that terrain reaches.

Compile against Farfield's jar without bundling it, and call the API only when the mod `farfield` is loaded. The guide, with the code and a shader snippet: [docs/api/client-api.md](https://github.com/JordanOlivet/farfield/blob/main/docs/api/client-api.md). Questions are welcome in the [GitHub issues](https://github.com/JordanOlivet/farfield/issues).

## Settings

Mod Menu on Fabric, the mods list on NeoForge and Forge, or a key you bind in Controls > Key Binds > Farfield, in four tabs: Rendering (distant terrain on or off, detail, textures, fog distances, the depth other mods' effects read), Preview (on or off, its light, its trees, plants and other features, and in single player the distance its features grow within), Performance (building threads, up to your computer's logical processors) and Debug (level colors, performance logs).

Commands: `/farfield render`, `detail`, `textures`, `fog`, `moddepth`, `preview`, `import`, `pregen`, `debug levels` in single player; on a server, players use `/farfieldclient` for the drawing ones.

## Requirements

- A graphics card and driver with **OpenGL 4.6** features (Farfield checks the functions it needs and says which one is missing). macOS stops at OpenGL 4.1, so Farfield draws nothing there.
- Fabric: Fabric API. Mod Menu is optional.

## Not there yet

- **Shadows of the LODs under a shader pack**: the far terrain casts none (as with Distant Horizons and Voxy under these packs). Photon's shadow distance set to your render distance hides the gap.
- **Ambient occlusion** through a pack's Distant Horizons contract (the Voxy contract has it).

## Feedback

Bugs and ideas: [GitHub issues](https://github.com/JordanOlivet/farfield/issues). Source: [github.com/JordanOlivet/farfield](https://github.com/JordanOlivet/farfield).
