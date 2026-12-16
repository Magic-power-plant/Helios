#version 450
layout(local_size_x = 64) in;

// ChunkCullingProtocol: 112-byte header followed by 160-byte sections.
struct Section {
    ivec3 origin;
    uint faces;
    vec3 relativeMin;
    uint firstCommand;
    vec3 relativeMax;
    uvec4 draws[7];
};
layout(std430, binding = 0) readonly buffer Candidates {
    ivec3 cameraBlock;
    uint sectionCount;
    vec4 planes[6];
    Section sections[];
};

struct IndexedCommand {
    uint indexCount;
    uint instanceCount;
    uint firstIndex;
    int vertexOffset;
    uint firstInstance;
};
layout(std430, binding = 1) writeonly buffer Commands { IndexedCommand commands[]; };

bool inFrustum(vec3 minimum, vec3 maximum) {
    for (int i = 0; i < 6; ++i) {
        vec4 plane = planes[i];
        vec3 point = mix(minimum, maximum, greaterThanEqual(plane.xyz, vec3(0)));
        precise float distance = plane.x * point.x + plane.y * point.y + plane.z * point.z;
        if (distance < -plane.w) return false;
    }
    return true;
}

uint visibleFaces(ivec3 delta) {
    // QuadFacing order: +X, +Y, +Z, -X, -Z, undefined, -Y.
    uint mask = 32u;
    if (delta.x >= 0) mask |= 1u;
    if (delta.y >= 0) mask |= 2u;
    if (delta.z >= 0) mask |= 4u;
    if (delta.x < 16) mask |= 8u;
    if (delta.z < 16) mask |= 16u;
    if (delta.y < 16) mask |= 64u;
    return mask;
}

void main() {
    uint id = gl_GlobalInvocationID.x;
    if (id >= sectionCount) return;
    uint visible = inFrustum(sections[id].relativeMin, sections[id].relativeMax)
        ? visibleFaces(cameraBlock - sections[id].origin) : 0u;
    uint dst = sections[id].firstCommand;
    for (uint faces = sections[id].faces; faces != 0u; faces &= faces - 1u) {
        int face = findLSB(faces);
        uvec4 draw = sections[id].draws[face];
        uint instances = (visible >> face) & 1u;
        commands[dst++] = IndexedCommand(draw.x, instances, draw.y, int(draw.z), draw.w);
    }
}
