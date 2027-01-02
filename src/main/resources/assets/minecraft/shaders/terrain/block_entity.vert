#version 430 core

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV;
layout(location = 2) in vec3 Normal;
layout(location = 3) in uint BoneId;
// A divisor-one attribute includes baseInstance even on GL 4.3.
layout(location = 4) in uint InstanceIndex;

#include "block_entity_instances.glsl"

struct Bone {
    mat4 parent; // from the joint's pivot to block-local space
    mat4 rest;   // from this mesh part to the pivot
    uint motion;
};
layout(std430, binding = 4) readonly buffer Bones { Bone bones[]; };

uniform mat4 Projection, View, ModelView;
uniform mat3 IViewRotMat;
uniform int FogShape;
uniform vec3 Light0, Light1;
uniform float PartialTick, BannerTime;
layout(binding = 2) uniform sampler2D Lightmap;

out float vertexDistance;
out float shade;
out vec4 lightMapColor, overlayColor;
out vec2 texCoord;

mat3 rotateX(float angle) {
    float c = cos(angle), s = sin(angle);
    return mat3(1, 0, 0, 0, c, s, 0, -s, c);
}

void main() {
    Instance model = instances[InstanceIndex];
    Bone bone = bones[model.cell.w + BoneId];
    if (bone.motion == 0xffffffffu) {
        gl_Position = vec4(0, 0, 2, 1);
        return;
    }
    vec3 pos = (bone.rest * vec4(Position, 1.0)).xyz;
    vec3 normal = mat3(bone.rest) * Normal;
    vec4 anim = model.animation;
    mat3 rotation = mat3(1);
    if (bone.motion == 1u) { // chest lid and latch
        float openness = max(mix(anim.x, anim.y, PartialTick), mix(anim.z, anim.w, PartialTick));
        float closed = 1.0 - openness;
        rotation = rotateX((closed * closed * closed - 1.0) * 1.57079632679);
    } else if (bone.motion == 2u) { // shulker lid rises as it turns
        float progress = mix(anim.x, anim.y, PartialTick);
        float angle = progress * 4.71238898038, c = cos(angle), s = sin(angle);
        rotation = mat3(c, 0, -s, 0, 1, 0, s, 0, c);
        pos.y -= progress * 0.5;
    } else if (bone.motion == 3u && anim.x >= 0.0) { // bell: rotate the entire hierarchy about its hinge
        float ticks = anim.x + PartialTick;
        float swing = sin(ticks / 3.14159265359) / (4.0 + ticks / 3.0);
        float angle = swing * anim.z, c = cos(angle), s = sin(angle);
        rotation = mat3(c, s, 0, -s, c, 0, 0, 0, 1) * rotateX(swing * anim.y);
    } else if (bone.motion == 4u) { // banner flag: deterministic phase, no CPU animation updates
        float phase = mod(anim.x + BannerTime, 100.0) * 0.06283185307;
        rotation = rotateX((-0.0125 + 0.01 * cos(phase)) * 3.14159265359);
    }
    vec3 world = (bone.parent * vec4(rotation * pos, 1.0)).xyz;
    world += offsets[model.cell.x].xyz + localBlock(model.cell.y);
    pos = (View * vec4(world, 1.0)).xyz;
    gl_Position = Projection * vec4(pos, 1.0);
    vec3 fogPos = IViewRotMat * pos;
    if (FogShape == 0) {
        vertexDistance = length((ModelView * vec4(fogPos, 1.0)).xyz);
    } else {
        float h = length((ModelView * vec4(fogPos.x, 0.0, fogPos.z, 1.0)).xyz);
        float v = length((ModelView * vec4(0.0, fogPos.y, 0.0, 1.0)).xyz);
        vertexDistance = max(h, v);
    }
    normal = normalize(mat3(View) * mat3(bone.parent) * rotation * normal);
    normal = trunc(clamp(normal, -1.0, 1.0) * 127.0) / 127.0;
    shade = min(1.0, 0.4 + 0.6 * (max(0.0, dot(normalize(Light0), normal)) + max(0.0, dot(normalize(Light1), normal))));
    uint light = model.cell.z, rgb = model.mesh.w;
    vec3 tint = vec3(rgb & 255u, (rgb >> 8u) & 255u, (rgb >> 16u) & 255u) / 255.0;
    lightMapColor = texelFetch(Lightmap, ivec2(light & 65535u, light >> 16u) / 16, 0) * vec4(tint, 1.0);
    overlayColor = vec4(0, 0, 0, 1); // vanilla NO_OVERLAY
    texCoord = model.atlas.xy + UV * model.atlas.zw;
}
