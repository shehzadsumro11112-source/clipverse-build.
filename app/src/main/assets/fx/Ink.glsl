// ClipVerse effect: Ink (Comic)
vec3 effect(vec2 uv) { float l = luma(C(uv)); float t = smoothstep(0.35, 0.5, l + (noise(uv * 80.0) - 0.5) * 0.15); return mix(vec3(0.05, 0.05, 0.12), vec3(0.97, 0.95, 0.9), t); }
