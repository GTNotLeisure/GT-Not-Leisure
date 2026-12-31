#version 130

uniform float radius;
uniform float time;

in vec3 eye;
in vec3 center;
in vec2 uv;
flat in vec3 material;
flat in int kind;

void main() {
    // Fade foreground shards at the projected horizon and when the camera intersects a crystal.
    vec2 offset = eye.xy * (center.z / min(eye.z, -0.01)) - center.xy;
    float front = step(0.0, -center.z) * step(center.z, eye.z);
    float visibility = mix(1.0, smoothstep(1.16, 2.48, length(offset) / radius), front);
    visibility *= smoothstep(0.4, 3.5, -eye.z);
    float breath = material.x;
    vec3 light = mix(vec3(0.51, 0.22, 1.0), vec3(0.18, 0.91, 1.0), material.y);
    if (kind == 0) {
        float flash = 0.5 + 0.5 * sin(time * 9.0 - uv.x * 6.28 + material.y * 19.0);
        float line = exp2(-22.0 * uv.y * uv.y) + 0.22 * max(0.0, 1.0 - abs(uv.y));
        gl_FragColor = vec4((light + 0.23) * line * (0.4 + 0.62 * breath + 0.25 * flash), 0.0);
    } else if (kind == 1) {
        vec3 n = normalize(cross(dFdx(eye), dFdy(eye)));
        vec3 view = normalize(-eye);
        float rim = 1.0 - abs(dot(n, view));
        vec3 key = normalize(vec3(-0.6, 0.85, 0.45));
        float glint = pow(abs(dot(n, normalize(view + key))), 32.0);
        float facet = 0.5 + 0.5 * sin(6.0 * n.x + 4.0 * n.y + material.y * 6.28);
        vec3 body = mix(vec3(0.034, 0.028, 0.16), vec3(0.36, 0.14, 0.75), facet * facet);
        body += vec3(0.15, 0.32, 0.76) * rim * rim * rim;
        float edge = 1.0 - smoothstep(0.0, 0.045 + min(fwidth(uv.y), 0.19), uv.y);
        float alpha = mix(0.24, 0.51, material.z) + 0.14 * breath + 0.09 * rim;
        vec3 emission = light * (edge * (0.23 + 0.69 * breath) + 0.075 * breath);
        emission += vec3(0.54, 0.39, 0.94) * glint * (0.32 + 0.65 * breath);
        gl_FragColor = vec4(body * alpha + emission, alpha);
    } else {
        float d = dot(uv, uv);
        float glow = exp2(-10.0 * d) * 0.48 + exp2(-57.0 * d);
        gl_FragColor = vec4(light * glow * (0.07 + 0.78 * breath), 0.0);
    }
    gl_FragColor *= visibility;
}
