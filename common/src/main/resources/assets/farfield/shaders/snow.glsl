// A seasons mod's snow on the tops of the LODs (SeasonSnow, ADR-195); lod.frag
// includes it after biome_tint.glsl, whose columnBiome it reads.

uniform bool u_snow;           // a provider was given or a mod's seasons are seen; off: nothing read

// Per biome slot: SnowCover's packing, cover in bits 0-7 (0 to 100), the
// snow line + 32769 in bits 16-31, 0 for none (so an entry not written is no snow).
layout(std430, binding = 11) readonly buffer SnowCovers {
    uint snowCovers[];
};

// Linear: about vanilla's snow block top.
const vec3 SNOW_COLOR = vec3(0.90, 0.95, 0.96);

// A draw from 0 to 99 fixed by the block's position, as the mod's own rule.
uint snowDraw(ivec3 block) {
    uint h = uint(block.x) * 0x8DA6B343u ^ uint(block.z) * 0xD8163841u ^ uint(block.y) * 0xCB1AB31Fu;
    h ^= h >> 15;
    h *= 0x2C1B3C6Du;
    h ^= h >> 12;
    return h % 100u;
}

// Whether a top face at a world block, in a section slot's column (voxel
// position in the section), is snow; the quad's biome when its column's is unknown.
bool snowAt(ivec3 block, vec2 voxel, uint home, uint quadBiome) {
    uint column = columnBiome(home, ivec2(floor(voxel / 4.0)));
    uint biome = column != 0u ? column - 1u : quadBiome;
    uint packed = snowCovers[biome];
    uint line = packed >> 16;
    if (line != 0u && block.y >= int(line) - 32769) {
        return true;
    }
    return (packed & 0xFFu) > snowDraw(block);
}
