// ClipVerse effect: Blackout (Basic)
vec3 effect(vec2 uv) { return C(uv) * (0.6 + 0.4 * step(0.25, fract(time * 1.5))); }
