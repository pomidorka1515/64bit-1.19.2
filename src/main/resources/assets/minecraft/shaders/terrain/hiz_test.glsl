layout(binding = 0) uniform sampler2D HiZ;

vec3 boxCorner(vec3 lower, vec3 upper, int corner) {
    return mix(lower, upper, notEqual(ivec3(corner) & ivec3(1, 2, 4), ivec3(0)));
}

bool occluded(mat4 projection, vec3 lower, vec3 upper) {
    vec2 lo = vec2(1), hi = vec2(-1);
    float nearest = 1.0;
    for (int corner = 0; corner < 8; ++corner) {
        vec4 clip = projection * vec4(boxCorner(lower, upper, corner), 1.0);
        // A box crossed by the eye/near plane has no bounded screen projection.
        if (clip.w <= 0.0001 || clip.z <= -clip.w || any(isnan(clip)) || any(isinf(clip))) return false;
        vec3 ndc = clip.xyz / clip.w;
        lo = min(lo, ndc.xy);
        hi = max(hi, ndc.xy);
        nearest = min(nearest, ndc.z * 0.5 + 0.5);
    }
    if (any(greaterThan(lo, vec2(1))) || any(lessThan(hi, vec2(-1)))) return false;
    // Expand in pixel space before quantizing to cover rasterization and rounding.
    vec2 extent = vec2(ScreenSize);
    ivec2 first = clamp(ivec2(floor((max(lo, -1.0) * 0.5 + 0.5) * extent)) - 1, ivec2(0), ScreenSize - 1);
    ivec2 last = clamp(ivec2(ceil((min(hi, 1.0) * 0.5 + 0.5) * extent)) + 1, ivec2(0), ScreenSize - 1);
    int span = max(last.x - first.x, last.y - first.y);
    // Mip 0 covers 4x4 pixels. Sample every texel touched by the expanded box.
    int mip = clamp(findMSB(span) - 1, 0, TopMip);
    first >>= mip + 2;
    last >>= mip + 2;
    float farthest = 0.0;
    for (int y = first.y; y <= last.y; ++y) {
        for (int x = first.x; x <= last.x; ++x) {
            farthest = max(farthest, texelFetch(HiZ, ivec2(x, y), mip).r);
        }
    }
    return nearest > farthest + 0.000002;
}
