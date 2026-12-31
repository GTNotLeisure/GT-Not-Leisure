#version 130

uniform float time;
uniform float angle;
uniform vec3 sectors;
uniform vec3 budget;
uniform int segments;

out vec3 eye;
out vec3 center;
out vec2 uv;
flat out vec3 material;
flat out int kind;

const float TAU = 6.28318530718;
const vec2 QUAD[6] = vec2[6](vec2(0,-1), vec2(1,-1), vec2(1,1), vec2(0,-1), vec2(1,1), vec2(0,1));
const vec2 BELT[4] = vec2[4](vec2(-1,0), vec2(0,1), vec2(0.78,0), vec2(0,-0.72));

vec3 random3(float seed) {
    vec3 v = fract(seed * vec3(0.1031, 0.11369, 0.13787));
    v += dot(v, v.yzx + 19.19);
    return fract((v.xxy + v.yzz) * v.zyx);
}

mat3 aroundY(float a) {
    float s = sin(a), c = cos(a);
    return mat3(c,0,-s, 0,1,0, s,0,c);
}

mat3 orbit(int layer) {
    float phase = float(layer);
    float pitch = vec3(0.15, 0.58, -0.85)[layer] + 0.34 * sin(angle * 0.55 + phase * 0.74);
    float roll = vec3(0.25, -0.74, 1.16)[layer] + 0.16 * sin(angle * 0.65 + phase * 2.0);
    float yaw = vec3(0.21, -0.33, 0.20)[layer] * angle + phase * 0.43;
    float spin = vec3(1.58, -0.91, 0.51)[layer] * angle + phase * 0.63;
    mat3 tilt = mat3(1,0,0, 0,cos(pitch),sin(pitch), 0,-sin(pitch),cos(pitch));
    mat3 bank = mat3(cos(roll),sin(roll),0, -sin(roll),cos(roll),0, 0,0,1);
    return aroundY(yaw) * tilt * bank * aroundY(spin);
}

vec3 radial(float a) {
    return vec3(cos(a), 0.0, sin(a));
}

// All three materials share the same moving anchor, including across the last sector.
vec3 anchor(float a, float r) {
    vec2 axis = vec2(cos(a), sin(a));
    return radial(a) * (r + 0.4 * sin(1.8 * time + dot(axis, vec2(7.0, 4.0))))
        + vec3(0.0, 0.53 * cos(1.35 * time + dot(axis, vec2(9.0, 6.0))), 0.0);
}

void ribbon(int vertex, mat3 basis, float a, float stepAngle, float r, float seed) {
    int line = vertex / 6;
    vec2 corner = QUAD[vertex % 6];
    float k = float(line % segments) + corner.x;
    float t = k / float(segments);
    float theta = a + stepAngle * t;
    float wave = k * 24.0 + float(line / segments) * 61.0 + seed * 37.0 + time * 12.0;
    float amplitude = sin(t * TAU * 0.5);
    vec3 p = mix(anchor(a, r), anchor(a + stepAngle, r), t);
    p += radial(theta) * amplitude * (0.45 * sin(wave) + 0.29 * cos(2.7 * wave));
    p.y += amplitude * 0.58 * sin(wave * 1.48);
    eye = center + basis * p;
    vec2 tangent = (basis * vec3(-sin(theta), 0.0, cos(theta))).xy;
    vec2 normal = vec2(-tangent.y, tangent.x) * inversesqrt(max(dot(tangent, tangent), 0.00001));
    eye.xy += normal * corner.y * max(0.115, -eye.z * 0.0024);
    uv = vec2(t, corner.y);
    kind = 0;
}

void shard(int vertex, mat3 basis, float a, float stepAngle, float r, float seed) {
    int piece = vertex / 24;
    int face = (vertex / 3) % 8;
    int corner = vertex % 3;
    float id = seed + float(piece) * 13.0;
    vec3 shape = random3(id + 0.5);
    vec3 scatter = random3(id + 3.1);
    float orbitAngle = a;
    vec3 p = anchor(a, r);
    float extent = stepAngle * r * (0.29 + 0.18 * shape.x);
    vec2 width = 0.77 + 0.82 * shape.yz;
    if (piece > 0) {
        orbitAngle += stepAngle * scatter.x;
        float drift = 0.38 * sin(time * 1.6 + id);
        p = anchor(orbitAngle, r + (scatter.y - 0.5) * 4.7 + drift);
        p.y += (scatter.z - 0.5) * 3.6;
        extent = 0.3 + 1.18 * shape.x;
        width = 0.14 + 0.39 * shape.yz;
    }
    vec3 outward = radial(orbitAngle);
    vec3 tangent = vec3(-outward.z, 0.0, outward.x);
    vec3 up = vec3(0.0, 1.0, 0.0);
    if (corner == 0) {
        p += (face < 4 ? 1.0 : -1.0) * (tangent * extent + outward * width.x * 0.48 + up * width.y * 0.31);
    } else {
        vec2 rib = BELT[(face + corner - 1) % 4] * width;
        float twist = shape.z * 2.0 + 0.42 * sin(time * 1.2 + id);
        rib = mat2(cos(twist), sin(twist), -sin(twist), cos(twist)) * rib;
        p += outward * rib.x + up * rib.y + tangent * extent * (0.18 * rib.x - 0.15 * rib.y);
    }
    uv = vec2(corner == 1 ? 1.0 : 0.0, corner == 2 ? 1.0 : 0.0);
    material.y = shape.y;
    material.z = piece == 0 ? 1.0 : 0.0;
    eye = center + basis * p;
    kind = 1;
}

void main() {
    ivec3 counts = ivec3(budget);
    int sector = gl_VertexID / counts.x;
    int local = gl_VertexID % counts.x;
    int layer = sector < int(sectors.x) ? 0 : (sector < int(sectors.x + sectors.y) ? 1 : 2);
    float r = 20.0 + float(layer) * 4.0;
    float stepAngle = TAU / sectors[layer];
    float a = stepAngle * float(sector);
    float seed = float(sector + 1);
    mat3 basis = mat3(gl_ModelViewMatrix) * orbit(layer);
    center = gl_ModelViewMatrix[3].xyz;
    float phase = 2.0 * a + 1.8 * float(layer) - time * 1.92;
    float breath = 0.5 + 0.5 * cos(phase + 0.26 * sin(seed));
    material = vec3(breath * breath, random3(seed).x, 0.0);
    if (local < counts.y) {
        ribbon(local, basis, a, stepAngle, r, seed);
    } else if (local < counts.y + counts.z) {
        shard(local - counts.y, basis, a, stepAngle, r, seed);
    } else {
        uv = QUAD[local % 6];
        uv.x = uv.x * 2.0 - 1.0;
        eye = center + basis * anchor(a, r);
        eye.xy += uv * min(2.8 + 1.3 * breath, max(0.0, -eye.z * 0.23));
        kind = 2;
    }
    gl_Position = gl_ProjectionMatrix * vec4(eye, 1.0);
}
