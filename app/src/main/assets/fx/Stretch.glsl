// ClipVerse effect: Stretch (Distortion)
vec3 effect(vec2 uv) { float k = 0.15 * sin(time * 2.5); return C(vec2(0.5 + (uv.x - 0.5) * (1.0 - k), 0.5 + (uv.y - 0.5) * (1.0 + k))); }
