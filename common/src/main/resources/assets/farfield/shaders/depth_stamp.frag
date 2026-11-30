#version 460 core

// The LODs' depth written into the game's depth buffer, in the game's own
// depth range, where the game drew nothing nearer (ADR-181). No color.
uniform sampler2D uLodDepth;
// 2n / (f - n) and 2fn / (f - n) of the LODs' own depth range (lod.vert).
uniform vec2 uLodRange;
// The game's clip depth from (xNdc * w, yNdc * w, 1, w) (LodDepthMath.gameDepthRow).
uniform vec4 uGameDepthRow;
// 1 when the game's depth is reversed over a zero-to-one clip range (26.2 on, ADR-171).
uniform int uReversed;
// The farthest depth written: the nearest value to the game's far plane that is not "nothing drawn".
uniform float uFarthest;

in vec2 vNdc;

void main() {
    float lod = texelFetch(uLodDepth, ivec2(gl_FragCoord.xy), 0).r;
    // The LODs keep OpenGL's default depth on every version: 1 where none drew.
    if (lod >= 1.0) {
        discard;
    }
    // lod.vert: zClip = w * (f + n) / (f - n) - 2fn / (f - n), so w comes back from the depth alone.
    float w = uLodRange.y / (uLodRange.x + 2.0 * (1.0 - lod));
    float depth = dot(uGameDepthRow, vec4(vNdc * w, 1.0, w)) / w;
    gl_FragDepth = uReversed == 1 ? max(depth, uFarthest) : min(depth * 0.5 + 0.5, uFarthest);
}
