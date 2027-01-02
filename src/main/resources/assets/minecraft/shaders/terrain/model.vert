#version 430 core

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV;
layout(location = 2) in vec3 Normal;
layout(location = 3) in uint PartId;
// The divisor-one attribute includes the command's baseInstance on core GL 4.3.
layout(location = 4) in uint InstanceIndex;

struct Instance {
    vec3 lower;
    uint staticSlot;
    vec4 upper;
    uvec4 data;
};
layout(std430, binding = 0) readonly buffer Instances { Instance instances[]; };
layout(std430, binding = 1) readonly buffer Poses { vec4 rows[]; };
layout(std430, binding = 4) readonly buffer StaticInstances { vec4 atlasUv[]; };

uniform mat4 Projection, ModelView;
uniform mat3 IViewRotMat;
uniform int FogShape;
uniform vec3 Light0, Light1;
layout(binding = 1) uniform sampler2D Overlay;
layout(binding = 2) uniform sampler2D Lightmap;

out float vertexDistance;
out float shade;
out vec4 lightMapColor, overlayColor;
out vec2 texCoord;

void main() {
    Instance instance = instances[InstanceIndex];
    uint base = (instance.data.x + PartId) * 6u;
    if (rows[base + 3u].w == 0.0) {
        gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
        return;
    }
    vec4 local = vec4(Position, 1.0);
    vec3 pos = vec3(dot(rows[base], local), dot(rows[base + 1u], local), dot(rows[base + 2u], local));
    gl_Position = Projection * vec4(pos, 1.0);
    vec3 fogPos = IViewRotMat * pos;
    if (FogShape == 0) {
        vertexDistance = length((ModelView * vec4(fogPos, 1.0)).xyz);
    } else {
        float horizontal = length((ModelView * vec4(fogPos.x, 0.0, fogPos.z, 1.0)).xyz);
        float vertical = length((ModelView * vec4(0.0, fogPos.y, 0.0, 1.0)).xyz);
        vertexDistance = max(horizontal, vertical);
    }
    vec3 normal = vec3(dot(rows[base + 3u].xyz, Normal), dot(rows[base + 4u].xyz, Normal), dot(rows[base + 5u].xyz, Normal));
    // The legacy NEW_ENTITY vertex format quantizes the transformed normal.
    normal = trunc(clamp(normal, -1.0, 1.0) * 127.0) / 127.0;
    shade = min(1.0, 0.4 + 0.6 * (max(0.0, dot(normalize(Light0), normal)) + max(0.0, dot(normalize(Light1), normal))));
    uint light = instance.data.z, overlay = instance.data.w;
    lightMapColor = texelFetch(Lightmap, ivec2(light & 65535u, light >> 16u) / 16, 0);
    overlayColor = texelFetch(Overlay, ivec2(overlay & 65535u, overlay >> 16u), 0);
    vec4 uv = atlasUv[instance.staticSlot];
    texCoord = uv.xy + UV * uv.zw;
}
