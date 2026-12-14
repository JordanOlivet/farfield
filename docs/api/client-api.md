# Farfield client API: the far terrain's depth and a season's snow

For mods that draw over the far terrain (clouds, sky, fog, weather) and need to know where Farfield's distant terrain (the LODs) is on screen, and for seasons mods whose snow the LODs should show. API version 1 (ADR-173, ADR-181, ADR-195); Minecraft 1.20.1 to 26.3, NeoForge, Fabric and Forge.

Farfield draws its LODs after the sky and before the game's terrain, with a depth range of its own, then clears the depth for the game's terrain. A mod that reads the game's depth at the end of the level sees sky where the LODs are: its clouds go over distant mountains and its effects stop at the vanilla render distance. The API gives back what the LODs drew, in two ways:

| Your effect | Call | What you change |
|---|---|---|
| A pass at the end of the level that reads the game's depth (haze, light shafts, ambient occlusion, sun glare) | `requestGameDepth` | Nothing else: the LODs are in the game's depth when your pass runs |
| Something drawn inside the level (clouds), or an effect that needs the LODs' true distance | `requestLodDepth` | Your shader reads a second depth texture |

## The simple way: the LODs in the game's depth

Since Farfield 1.3.0 (ADR-181). One call, at client setup:

```java
FarfieldClientApi.requestGameDepth("mymod");
```

Once the level is drawn, Farfield writes its LODs' depth into the game's own depth buffer, in the game's depth range, where the game drew nothing nearer. A pass that runs after the level (after `LevelRenderer`'s render method returns) then reads land where the LODs are, with the game's own projection: no new texture, no new matrix, your shader does not change. Farfield logs `LOD depth for other mods on: asked by mymod`.

What to know:

- The game's far plane does not move. LODs beyond it are written just before it: they read as land at about the far plane's distance, not at their own. An effect that grows with the distance stops growing there. For the true distance, read the LOD depth below.
- The depth is there after the level only. Something drawn inside the level (clouds at the game's cloud stage) still sees sky where the LODs are.
- Translucent LODs (water) write no depth: the depth there is the ground under the water.
- Not under a shader pack (the packs draw the LODs through their own programs), and the player can turn it off (Depth for Other Mods in Farfield's settings, `depth_for_mods` in `farfield-client.properties`).
- It costs Farfield a screen-sized depth copy and one screen pass per frame, only once a mod asked.
- Fog: Farfield moves the game's terrain fog out to its own distance. On Minecraft 1.20.1 and 1.21.1 it runs after the other mods' changes to that fog: a fog of yours that still ends in the last tenth before the far plane is moved out the same way, and one that ends closer (a storm, a swamp) is kept, the LODs fading into it. On 1.21.11 and later a fog you change at the end of the game's fog setup still wins over Farfield's.

To call it only when Farfield has it, look for the method once (it is absent before 1.3.0):

```java
try {
    FarfieldClientApi.class.getMethod("requestGameDepth", String.class).invoke(null, "mymod");
} catch (ReflectiveOperationException e) {
    // an older Farfield: the LODs stay out of the game's depth
}
```

## A seasons mod's snow

Since Farfield 1.4.0 (ADR-195). Farfield draws the top of its LOD blocks as snow by a rule a seasons mod gives it per biome: a top block is snow when it stands at or above the biome's snow line, or when the biome's cover (0 to 100, the share of its top blocks that are snow now) is above a draw Farfield fixes from the block's position (0 to 99). One call, at client setup:

```java
FarfieldClientApi.provideSnow("mymod", new SnowProvider() {
    @Override
    public int cover(String biomeId) {
        return mySnowDepth(biomeId); // 0 to 100
    }

    @Override
    public int snowLine(String biomeId) {
        return myLine(biomeId); // a block height, or SnowProvider.NO_LINE
    }
});
```

What to know:

- Farfield asks both methods on the render thread, once a second, for each biome of the world, by its id (`minecraft:plains`): keep them cheap and free of side effects. Farfield logs `LOD snow from mymod's snow provider`.
- Without a provider, Farfield guesses the snow from the game's precipitation once it sees a seasons mod's colors (a mod's grass or foliage color resolver): a biome where it snows at sea level is all snow, and where it snows only higher up, that height is its snow line. A provider replaces the guess at once.
- A method that throws is logged once, and the guess takes over until the provider is given again.
- Only the tops of opaque blocks (ground, stone, leaves) take snow, in the LODs' own shader: not under a shader pack.

To call it only when Farfield has it (absent before 1.4.0), look for the method once, as for `requestGameDepth` above.

## The LOD depth itself

For clouds, and for effects that need the LODs' own distance.

### Setup

Compile against Farfield's jar without bundling it (`compileOnly`), and call the API only when Farfield is loaded (mod id `farfield`), for example from a class that only loads in that case.

```java
import io.lakio.farfield.api.client.FarfieldClientApi;
import io.lakio.farfield.api.client.LodFrame;

// Once, at client setup. Farfield copies its depth each frame only once a mod asked.
FarfieldClientApi.requestLodDepth("mymod");
```

Farfield logs `LOD depth shared with mymod`, then the size and format on the first copy.

### Each frame

Read the frame on the render thread, after the game's terrain (when the game draws its clouds, or at the end of the level), never before the level renders.

```java
private static final float[] INVERSE = new float[16];

LodFrame lods = FarfieldClientApi.lodFrame();
if (lods.active()) {
    lods.inverseViewProjection(INVERSE);
    // bind lods.depthTexture() to a sampler, upload INVERSE (column-major),
    // and extend your effect to lods.viewDistance() blocks
}
```

`lodFrame()` never returns null. It is inactive when Farfield drew nothing this frame: no LODs yet, rendering off, a shader pack in charge (shader packs draw the LODs through their own programs), or no mod asked for the depth.

### Reading the depth in a shader

The texture holds the LODs alone. Read the game's own depth first, and use the LOD depth only where the game drew nothing (its depth is at the far value): near the player the LODs give way to the game's chunks.

```glsl
uniform sampler2D uLodDepth;     // lods.depthTexture()
uniform mat4 uLodInverse;        // lods.inverseViewProjection(...)
uniform int uLodReverseZ;        // lods.reverseZ()
uniform int uLodZeroToOne;       // lods.zeroToOne()

// True, with the position relative to the camera in blocks, where a LOD was drawn.
bool lodSurface(vec2 uv, out vec3 position) {
    float d = texture(uLodDepth, uv).r;
    if (uLodReverseZ == 1 ? d <= 0.0 : d >= 1.0) {
        return false;
    }
    float ndcDepth = uLodZeroToOne == 1 ? d : d * 2.0 - 1.0;
    vec4 p = uLodInverse * vec4(uv * 2.0 - 1.0, ndcDepth, 1.0);
    position = p.xyz / p.w;
    return true;
}
```

`length(position)` is the distance to the camera; `position + cameraPosition` is the world position.

### What the values mean

| Method | Value |
|---|---|
| `active()` | the values below describe this frame |
| `depthTexture()` | OpenGL name of a 2D depth texture, the size of the game's main render target; Farfield owns it (sample it, never write or delete it); recreated when the window size changes |
| `reverseZ()` | nearer surfaces have larger values (far is 0); false today on every version |
| `zeroToOne()` | normalized device depth is the texture value itself; false today (it is `value * 2 - 1`) |
| `inverseViewProjection(float[16])` | column-major, as `glUniformMatrix4fv` takes it with transpose false: normalized device position to camera-relative position, in blocks, after the division by w |
| `viewDistance()` | the farthest LOD geometry drawn, in blocks from the camera, the noise preview's included; never the draw distance setting (players set it up to 33,554,432 blocks); it grows while the LODs load |

Notes:

- Translucent LOD surfaces (water) write no depth: the depth there is the ground under the water.
- Farfield's draw distance goes from a few thousand blocks to tens of thousands. If your effect is tuned for a shorter range, cap `viewDistance()` on your side.
- Test the flags rather than assuming them: a later Farfield version may draw its LODs with reversed depth.
- The game turns its clouds off below a render distance of 4 chunks, a common setting with Farfield since the LODs draw the rest. If your mod keeps its clouds on there for another distant terrain mod, do the same when `lodFrame()` is active.
