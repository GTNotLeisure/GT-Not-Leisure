#version 120

uniform sampler2D uScene;
uniform sampler2D uBlockNoise;
uniform sampler2D uSpark;
uniform sampler2D uFdNoise;
uniform sampler2D uTouchHover;
uniform vec2 uScreenSize;
uniform float uTime;
uniform float uTouchTime;
uniform vec2 uTouchPos;
uniform float uHoverScale;
uniform sampler2D uMask;
uniform sampler2D uRings;
uniform vec2 uMaskSize;
uniform sampler2D uZoneDepth;
uniform sampler2D uSceneDepth;

const vec3 FILL_COLOR = vec3(0.7132, 0.23549, 0.23549);
const vec3 EDGE_COLOR = vec3(1.0, 0.34, 0.34);
const vec3 GLOW_COLOR = vec3(1.0, 0.18, 0.18);
const vec3 SPARK_TINT = vec3(1.0, 0.285, 0.285);
const float WARP_SPIN = 0.70710678;
const vec2 WARP_STEP = vec2(2.13, 1.02);
const float WARP_SCROLL = 2.59 / 20.0;
const float CLOUD_TEXELS = 256.0;
const float DISPLACE_SPEED = 1.5;
const float DISPLACE_STRENGTH = 0.15;
const vec2 DISPLACE_UV_SCALE = vec2(0.8, 0.3);
const vec2 SPARK_UV_SCALE = vec2(3.0, 1.2);
const float BACKGROUND_PIXEL_SCALE = 6.0;

// Touch hover constants from noise_field.fsh
const float TOUCH_SPRITE_HEIGHT = 0.506;
const float TOUCH_RADIUS = 0.5;
const float TOUCH_SDF_FALLOFF = 0.41;
const float TOUCH_SHINE_BASE = 0.63;
const float TOUCH_SHINE_SWING = 0.37;
const float TOUCH_SHINE_SPEED = 43.0;
const float TOUCH_SHINE_GAIN = 2.0;
const vec3 TOUCH_NOISE_TINT = vec3(1.0, 0.0, 0.0);
const vec3 TOUCH_GLOW_COLOR = vec3(1.0, 0.0, 0.0);
const float TOUCH_GLOW_SHARE = 0.5;
const float TOUCH_NOISE_EVO_SPEED = 0.03;
const float TOUCH_NOISE_DIR_CHANGE_SPEED = 60.0;
const float TOUCH_NOISE_DISPLACE_STRENGTH = 1.0;
const float TOUCH_NOISE_RADIUS = 0.48;
const float TOUCH_NOISE_SMOOTHNESS = 1.0;
const float TOUCH_CELL_SIZE = 0.11;
const float TOUCH_CELL_SMOOTHNESS = 0.63;
const float TOUCH_CELL_FALLOFF = 0.34;
const float TOUCH_CELL_MOVE_SPEED = 9.3;
const float TOUCH_DISPLACE_SPEED = 2.9;
const float TOUCH_DISPLACE_STRENGTH = 0.08;
const float TOUCH_BACKGROUND_PIXEL_SCALE = 8.0;
const vec2 TOUCH_DISPLACE_UV_SCALE = vec2(0.55, 0.3);
const vec2 TOUCH_NOISE_UV_SCALE = vec2(1.5, 1.46);

vec2 blockUv(vec2 uv, float scale) {
  vec2 size = max(floor(uScreenSize / scale), vec2(1.0));
  return (floor(uv * size) + 0.5) / size;
}

vec2 mirrorWrap(vec2 uv) {
  return 1.0 - abs(fract(uv * 0.5) * 2.0 - 1.0);
}

float cloud(vec2 uv) {
  vec2 wrapped = mirrorWrap(uv);
  vec2 texel = (floor(wrapped * CLOUD_TEXELS) + 0.5) / CLOUD_TEXELS;
  return texture2D(uBlockNoise, texel).r;
}

// Distort only the silhouette of the union.
float coverage(vec2 p) {
  return texture2D(uMask, p).r;
}

float hashCell(vec2 cell) {
  vec3 p = fract(vec3(cell.x, cell.y, cell.x + cell.y) * vec3(0.1031, 0.1030, 0.0973));
  p += dot(p, p.yzx + 33.33);
  return fract((p.x + p.y) * p.z);
}

float touchHoverSample(vec2 uv, float aspect) {
  if (uHoverScale <= 0.005) return 0.0;
  float size = TOUCH_SPRITE_HEIGHT * uHoverScale;
  vec2 spriteUv = vec2((uv.x - uTouchPos.x) * aspect / size + 0.5, (uv.y - uTouchPos.y) / size + 0.5);
  if (spriteUv.x < 0.0 || spriteUv.x > 1.0 || spriteUv.y < 0.0 || spriteUv.y > 1.0) return 0.0;
  float alpha = texture2D(uTouchHover, spriteUv).a;
  return floor(clamp(alpha, 0.0, 1.0) * 255.0 + 0.5) / 255.0;
}

float touchShade(vec2 uv, vec2 displacement, float aspect) {
  if (uHoverScale <= 0.005) return 0.0;
  vec2 p = (uv + displacement * DISPLACE_STRENGTH) * vec2(aspect, 1.0);
  vec2 c = uTouchPos * vec2(aspect, 1.0);
  float dist = length(p - c);
  float rad = TOUCH_RADIUS * uHoverScale;
  float t = clamp((dist - rad) / (-max(rad, 0.001)), 0.0, 1.0);
  t = t * t * (3.0 - 2.0 * t);
  return pow(t, TOUCH_SDF_FALLOFF);
}

float touchShine() {
  return (TOUCH_SHINE_BASE + TOUCH_SHINE_SWING * (sin(uTouchTime * TOUCH_SHINE_SPEED) * 0.5 + 0.5)) * TOUCH_SHINE_GAIN;
}

vec3 touchCore(vec2 uv, float hover, float aspect) {
  if (hover <= 0.001) return vec3(0.0);
  vec2 direction = normalize(vec2(1.0, 1.0));
  vec2 tangent = vec2(-direction.y, direction.x);
  float scroll = uTouchTime / 20.0 * TOUCH_DISPLACE_SPEED;
  vec2 displaceUv = uv * TOUCH_DISPLACE_UV_SCALE;
  float sampleA = texture2D(uBlockNoise, mirrorWrap(blockUv(displaceUv + direction * scroll, TOUCH_BACKGROUND_PIXEL_SCALE))).r - 0.5;
  float sampleB = texture2D(uBlockNoise, mirrorWrap(blockUv(displaceUv + tangent * scroll, TOUCH_BACKGROUND_PIXEL_SCALE))).r - 0.5;
  vec2 pushed = uv + (direction * sampleA + tangent * sampleB) * TOUCH_DISPLACE_STRENGTH;
  float shifted = touchHoverSample(pushed, aspect);

  float frame = uTouchTime * TOUCH_NOISE_DIR_CHANGE_SPEED;
  float index = floor(frame);
  float blend = fract(frame);
  blend = blend * blend * (3.0 - 2.0 * blend);
  vec2 wobble = mix(
    vec2(hashCell(vec2(index, 0.0)), hashCell(vec2(0.0, index))),
    vec2(hashCell(vec2(index + 1.0, 0.0)), hashCell(vec2(0.0, index + 1.0))),
    blend
  ) * 2.0 - 1.0;
  vec2 noise = texture2D(uFdNoise, mirrorWrap(uv * TOUCH_NOISE_UV_SCALE + wobble * TOUCH_NOISE_EVO_SPEED)).xy - 0.5;

  float cellSize = max(uScreenSize.y * TOUCH_CELL_SIZE, 1.0);
  vec2 cellPosition = (uv * uScreenSize + noise * 2.0 * TOUCH_NOISE_DISPLACE_STRENGTH * cellSize) / cellSize;
  vec2 cell = floor(cellPosition);
  vec2 local = fract(cellPosition);

  float motion = uTouchTime * TOUCH_CELL_MOVE_SPEED;
  float hop = floor(motion);
  float hopBlend = fract(motion);
  hopBlend = hopBlend * hopBlend * (3.0 - 2.0 * hopBlend);
  vec2 pt = mix(
    vec2(hashCell(cell + hop), hashCell(cell + hop + 17.0)),
    vec2(hashCell(cell + hop + 1.0), hashCell(cell + hop + 18.0)),
    hopBlend
  );
  float dist = length(local - pt);
  float t = clamp((dist - TOUCH_CELL_FALLOFF) / TOUCH_CELL_SMOOTHNESS, 0.0, 1.0);
  t = t * t * (3.0 - 2.0 * t);

  float window = clamp((shifted + (TOUCH_NOISE_SMOOTHNESS - TOUCH_NOISE_RADIUS)) / (2.0 * TOUCH_NOISE_SMOOTHNESS), 0.0, 1.0);
  window = window * window * (3.0 - 2.0 * window);

  vec3 core = t * (TOUCH_NOISE_TINT + vec3(1.0)) * window;
  vec3 tint = TOUCH_GLOW_COLOR * clamp(shifted, 0.0, 1.0);
  tint = tint * tint * (3.0 - 2.0 * tint);

  vec3 dark = vec3(1.0) - 2.0 * (vec3(1.0) - core) * (vec3(1.0) - tint);
  vec3 bright = 2.0 * core * tint;
  return clamp(mix(dark, bright, step(vec3(0.5), core)), 0.0, 1.0) + tint * TOUCH_GLOW_SHARE;
}

void main() {
  vec2 uv = gl_FragCoord.xy / uScreenSize;
  vec2 effectSize = uMaskSize * 2.0;
  vec2 texel = (floor(uv * effectSize) + 0.5) / effectSize;
  vec4 rings = texture2D(uRings, texel);
  float center = rings.r;
  float edgeMask = rings.g;
  float glowMask = texture2D(uRings, uv).b;
  if (center + edgeMask + glowMask < 0.001) discard;
  float front = texture2D(uSceneDepth, uv).x;
  if (front < texture2D(uZoneDepth, uv).x && coverage(uv) > 0.5) discard;
  float aspect = uScreenSize.x / uScreenSize.y;
  vec2 direction = normalize(vec2(1.0, 1.0));
  vec2 tangent = vec2(-direction.y, direction.x);
  float scroll = uTime / 20.0 * DISPLACE_SPEED;

  vec2 dispUv = uv * DISPLACE_UV_SCALE;
  float dA = texture2D(uBlockNoise, mirrorWrap(blockUv(dispUv + direction * scroll, BACKGROUND_PIXEL_SCALE))).r;
  float dB = texture2D(uBlockNoise, mirrorWrap(blockUv(dispUv + tangent * scroll, BACKGROUND_PIXEL_SCALE))).r;
  vec2 displacement = direction * (dA - 0.5) + tangent * (dB - 0.5);
  float displaceAvg = (dA + dB) * 0.5;

  // Refract the grid and particle trail through drifting, quantized patches.
  vec2 patchUv = blockUv(uv, BACKGROUND_PIXEL_SCALE);
  vec2 offset = displacement * DISPLACE_STRENGTH;
  vec4 scene = texture2D(uScene, clamp(patchUv + offset, 0.0, 1.0));
  float sparkVal = texture2D(uSpark, mirrorWrap(patchUv * SPARK_UV_SCALE + displacement * 2.39)).r;
  vec3 spark = min(vec3(1.0), SPARK_TINT * sparkVal * displaceAvg * 5.69);
  vec3 detail = sqrt(max(vec3(0.0), scene.rgb)) * vec3(1.0, 0.36, 0.41);
  float speck = smoothstep(0.24, 0.84, sparkVal * (0.55 + 1.25 * displaceAvg));
  vec3 fill = FILL_COLOR * (0.30 + 0.49 * displaceAvg) + spark * 0.42 + detail * 0.63
            + vec3(1.0, 0.72, 0.76) * speck;
  float shine = 0.89 + 0.075 * sin(4.0 * uTime + 16.0 * dA);
  vec3 color = mix(GLOW_COLOR, fill, center);
  color = mix(color, EDGE_COLOR * shine, edgeMask);
  float alpha = max(center * 0.667 + edgeMask * 0.85, glowMask * 0.56);

  vec2 span = (uv-uTouchPos) * uMaskSize;
  float range = length(span) / uMaskSize.y;
  if (uHoverScale > 0.005 && range < 0.22 && center > 0.5) {
    // Stop the wave at a visible gap, without exposing internal mesh boundaries.
    float reach = 1.0 - smoothstep(0.085, 0.22, range);
    float steps = min(48.0, ceil(length(span)));
    for (float i = 1.0; i < steps; i++) {
      if (coverage(mix(uTouchPos, uv, i / steps)) < 0.5) {
        reach = 0.0;
        break;
      }
    }
    vec3 unlit = color;
    float hover = touchHoverSample(uv, aspect);
    color *= 1.0 + touchShade(uv, displacement, aspect) * touchShine();
    color += touchCore(uv, hover, aspect);
    float radius = length((uv - uTouchPos) * uScreenSize) / uScreenSize.y;
    float ripple = abs(radius - 0.075 * uHoverScale - 0.009 * (dA - 0.5));
    color += vec3(1.0, 0.42, 0.34) * (1.0 - smoothstep(0.0, 0.004, ripple)) * uHoverScale;
    color = mix(unlit, color, reach);
    alpha = max(alpha, hover * reach * 0.78);
  }

  gl_FragColor = vec4(clamp(color, 0.0, 1.0), clamp(alpha, 0.0, 0.94));
}
