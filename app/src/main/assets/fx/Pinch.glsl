// ClipVerse effect: Pinch (Distortion)
vec3 effect(vec2 uv) { vec2 p = uv - 0.5; float r = length(p); return C(0.5 + p * (1.0 + 0.6 * smoothstep(0.5, 0.0, r) * (0.5 + 0.5 * sin(time * 2.0)))); }
