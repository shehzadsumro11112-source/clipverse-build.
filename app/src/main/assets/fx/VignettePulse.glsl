// ClipVerse effect: VignettePulse (Basic)
vec3 effect(vec2 uv) { float k = 0.55 + 0.15 * sin(time * 3.0); return C(uv) * (1.0 - smoothstep(k * 0.5, k * 1.3, length(uv - 0.5))); }
