#version 120

uniform sampler2D uMask;
uniform sampler2D uBlockNoise;
uniform vec2 uMaskSize;
uniform float uTime;
void main() {
  vec2 uv = gl_FragCoord.xy / uMaskSize;
  vec2 st = uv * vec2(2.13, 1.02);
  vec2 scroll = vec2(0.70710678) * uTime * (2.59 / 20.0);
  vec2 cloud = vec2(texture2D(uBlockNoise, st + scroll).r,
                    texture2D(uBlockNoise, st + vec2(-scroll.x,scroll.y)).r) - 0.5;
  vec2 warp = vec2(cloud.x - cloud.y, cloud.x + cloud.y) * 0.70710678;
  vec2 offset = clamp(warp * 13.0, -4.5, 4.5);
  float inside = texture2D(uMask, uv + offset / uMaskSize).r;
  gl_FragColor = vec4(inside, 0.0, 0.0, inside);
}
