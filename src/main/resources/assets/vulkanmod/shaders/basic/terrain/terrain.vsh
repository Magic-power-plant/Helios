#version 460

#include "light.glsl"
#include "fog.glsl"

layout (push_constant) uniform pushConstant {
    vec3 ModelOffset;
    layout(offset = 16) mat4 MVP;
#ifdef CUTOUT_VERTEX_FOG
    layout(offset = 96) float FogEnvironmentalStart;
    float FogEnvironmentalEnd;
    float FogRenderDistanceStart;
    float FogRenderDistanceEnd;
#endif
};

layout (binding = 3) uniform sampler2D Sampler2;

layout (location = 0) out vec4 vertexColor;
layout (location = 1) out vec2 texCoord0;
#ifdef CUTOUT_VERTEX_FOG
layout (location = 2) out float fogValue;
#else
layout (location = 2) out float sphericalVertexDistance;
#ifndef SPHERICAL_FOG
layout (location = 3) out float cylindricalVertexDistance;
#endif
#endif

#define COMPRESSED_VERTEX

#ifdef PACKED_TERRAIN_INPUT
    layout (location = 0) in uvec4 packedData;
#elif defined(COMPRESSED_VERTEX)
    layout (location = 0) in ivec4 Position;
    layout (location = 1) in uvec2 UV0;
    #ifdef NORMALIZED_TERRAIN_COLOR
        layout (location = 2) in vec4 Color;
    #else
        layout (location = 2) in uint PackedColor;
    #endif
#else
    layout (location = 0) in vec3 Position;
    layout (location = 1) in vec4 Color;
    layout (location = 2) in vec2 UV0;
    layout (location = 3) in ivec2 UV2;
    layout (location = 4) in vec3 Normal;
#endif

const float UV_INV = 1.0 / 32768.0;
const vec3 POSITION_INV = vec3(1.0 / 2048.0);

vec3 getVertexPosition(vec3 position) {
    const vec3 baseOffset = bitfieldExtract(ivec3(gl_InstanceIndex) >> ivec3(0, 16, 8), 0, 8);

    #ifdef COMPRESSED_VERTEX
        return fma(position, POSITION_INV, ModelOffset + baseOffset);
    #else
        return position + baseOffset;
    #endif
}

void main() {
#ifdef PACKED_TERRAIN_INPUT
    // The writer stores signed XYZ, two light bytes, unsigned UV and RGBA in 16 bytes.
    ivec4 Position = ivec4(bitfieldExtract(int(packedData.x), 0, 16), int(packedData.x) >> 16,
                           bitfieldExtract(int(packedData.y), 0, 16), int(packedData.y) >> 16);
    uvec2 UV0 = uvec2(packedData.z & 65535u, packedData.z >> 16);
    uint PackedColor = packedData.w;
#endif
    const vec3 pos = getVertexPosition(vec3(Position.xyz));
    gl_Position = MVP * vec4(pos, 1.0);

#ifdef CUTOUT_VERTEX_FOG
    fogValue = total_fog_value(fog_spherical_distance(pos), fog_cylindrical_distance(pos),
            FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
#else
    sphericalVertexDistance = fog_spherical_distance(pos);
#ifndef SPHERICAL_FOG
    cylindricalVertexDistance = fog_cylindrical_distance(pos);
#endif
#endif

#ifndef NORMALIZED_TERRAIN_COLOR
    const vec4 Color = unpackUnorm4x8(PackedColor);
#endif
    vertexColor = Color * sample_lightmap2(Sampler2, Position.a);
    texCoord0 = UV0 * UV_INV;
}
