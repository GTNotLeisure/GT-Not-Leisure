#version 120

uniform bool steam;
uniform bool lensing;
uniform bool reduced;
uniform float time;
uniform sampler2D background;
uniform sampler2D depths;
uniform vec2 copyOrigin;
uniform vec2 copySize;
uniform vec3 lens;

varying vec2 position;
varying vec2 axis;
varying float elevation;
varying float azimuth;

float hash(vec2 p) {
    vec3 q = fract(p.xyx * vec3(0.1031, 0.11369, 0.13787));
    q += dot(q, q.yzx + 19.19);
    return fract((q.x + q.y) * q.z);
}

float noise(vec2 p) {
    vec2 a = floor(p);
    vec2 b = fract(p);
    b = b * b * (3.0 - 2.0 * b);
    return mix(mix(hash(a), hash(a + vec2(1,0)), b.x),
               mix(hash(a + vec2(0,1)), hash(a + vec2(1,1)), b.x), b.y);
}

// Project a rotating, differentially sheared band. The angle remains periodic at the seam.
float flow(float r, float phi, float detail) {
    float a = phi + azimuth - time * 0.31 + r * 1.5;
    vec2 uv = vec2(cos(a), sin(a));
    float wobble = noise(uv * 3.0 + r * 4.0);
    float grain = r * 25.0 + wobble * 2.3;
    float inner = sin(a * 3.0 - time * 1.4);
    float outer = sin(a * 3.0 + time * 0.28);
    float lanes = noise(vec2(grain, mix(inner, outer, smoothstep(1.1, 3.1, r)) * 1.8));
    if (reduced) return 0.35 + lanes * lanes + wobble * 0.42;
    float streaks = noise(vec2(grain * 3.2, cos(a * 5.0 - time * 0.55) * 2.0));
    return 0.10 + lanes * lanes * 1.12 + mix(0.26, streaks * 0.57, detail) + wobble * 0.40;
}

// Approximate the far image with nested ellipses whose inner edge hugs the photon ring.
float arcRadius(vec2 p, float stretch) {
    float b = 1.0 - stretch * stretch;
    float c = p.y * p.y + stretch * stretch * p.x * p.x - b;
    return sqrt(max(0.0, (c + sqrt(c*c + 4.0 * stretch * stretch * b * p.x * p.x))
        / (2.0 * stretch * stretch)));
}

vec4 refractScene(float d) {
    if (!lensing || d < 0.99 || d >= lens.y) return vec4(0.0);
    vec2 pixel = gl_FragCoord.xy - copyOrigin;
    float falloff = 1.0 - smoothstep(1.0, lens.y, d);
    vec2 source = pixel - position * (lens.x * 1.18 * falloff / (d*d));
    vec2 border = min(min(source, copySize-source), min(pixel, copySize-pixel));
    float mask = smoothstep(1.0, 7.0, min(border.x, border.y));
    vec2 uv = clamp(source, vec2(0.5), copySize - 0.5) * lens.z;
    if (texture2D(depths, uv).r < gl_FragCoord.z - 0.000002) return vec4(0.0);
    return vec4(texture2D(background, uv).rgb, mask * smoothstep(0.0, 0.06, falloff));
}

void main() {
    float d = length(position);
    float aa = max(0.002, fwidth(d));
    if (d > 3.6) discard;
    vec2 p = vec2(dot(position, axis), dot(position, vec2(-axis.y, axis.x)));
    float tilt = abs(elevation);
    float shadow = 1.0 - smoothstep(1.0 - aa, 1.0 + aa, d);
    float detail = 1.0 - smoothstep(0.005, 0.026, aa);
    float doppler = 1.0 - 0.48 * p.x / max(d, 1.0) * (1.0-tilt);
    // The primary and secondary images exchange brightness smoothly when crossing the disc plane.
    float faceOn = smoothstep(0.32, 0.90, tilt);
    float side = smoothstep(-0.36, 0.36, p.y) * 2.0 - 1.0;
    float farSide = 0.5 + side * (smoothstep(-0.10, 0.10, elevation) - 0.5);
    float stretch = mix(0.18, mix(0.255, 1.0, tilt), farSide);
    float arc = arcRadius(p, stretch);
    float power = 0.0;
    if (arc < 3.5 && arc > 1.02 && faceOn < 1.0) {
        float angle = atan(p.y / stretch, p.x);
        float density = smoothstep(1.02, 1.24, arc) * (1.0-smoothstep(1.36,3.48,arc));
        float image = mix(0.46 * (1.0-tilt), 1.0, farSide);
        power = (1.0-faceOn) * image * density * flow(arc, angle, detail);
    }
    // A finite opening angle keeps the foreground stream continuous even at grazing incidence.
    float thickness = sqrt(0.004 + elevation * elevation);
    float y = (p.y + (1.0-tilt) * 0.085 * sin(elevation * 9.0)) / thickness;
    float direct = length(vec2(p.x, y));
    if (direct > 1.02 && direct < 3.5) {
        float nearSide = mix(1.0 - smoothstep(-0.65, 0.65, y * elevation / thickness), 1.0, faceOn);
        float density = smoothstep(1.02, 1.36, direct) * (1.0-smoothstep(1.4,3.5,direct));
        power += nearSide * density * flow(direct, atan(y,p.x), detail);
    }
    power *= doppler;
    float rim = abs(d - 1.012);
    float photon = 1.0 - smoothstep(0.003, 0.016 + aa, rim);
    float halo = exp(-rim * 14.0) * 0.43 + exp(-rim * 3.1) * 0.19;
    float haze = exp(-p.y*p.y * 4.0) * (1.0-smoothstep(1.0,3.55,d)) * (1.0-tilt);
    float light = power + doppler * (photon * 1.6 + (halo + haze * 0.30) * smoothstep(0.92, 1.05, d));
    vec3 outer = steam ? vec3(0.96,0.106,0.018) : vec3(0.41,0.16,0.95);
    vec3 inner = steam ? vec3(1.0,0.63,0.17) : vec3(0.20,0.70,1.0);
    vec3 hot = steam ? vec3(1.0,0.94,0.72) : vec3(1.0,0.91,0.74);
    vec3 color = mix(outer, inner, smoothstep(0.14,0.97,light));
    color = mix(color, hot, smoothstep(0.86,1.76,light));
    color += max(0.0,light - 1.68) * 0.37;

    vec4 scene = refractScene(d);
    float opacity = 1.0 - exp(-light * 1.9);
    float coverage = max(opacity, shadow);
    vec3 rgb = color * opacity + scene.rgb * scene.a * (1.0-coverage);
    float alpha = coverage + scene.a * (1.0-coverage);
    gl_FragColor = vec4(rgb / max(alpha, 0.0001), alpha);
}
