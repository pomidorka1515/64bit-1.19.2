struct Instance {
    uvec4 cell;  // section slot, packed section-local XYZ, light, first bone
    uvec4 mesh;  // index count, first index, base vertex, RGB8 tint
    vec4 atlas;
    vec4 animation;
};
layout(std430, binding = 0) readonly buffer Instances { Instance instances[]; };
layout(std430, binding = 2) readonly buffer Offsets { vec4 offsets[]; };

vec3 localBlock(uint bits) {
    return vec3(bits & 15u, (bits >> 4u) & 15u, (bits >> 8u) & 15u);
}
