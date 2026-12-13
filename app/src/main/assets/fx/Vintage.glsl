// ClipVerse effect: Vintage (Retro)
vec3 effect(vec2 uv) { vec3 c = C(uv); c = vec3(c.r * 0.9 + 0.1, c.g * 0.85 + 0.08, c.b * 0.7 + 0.12); c *= 1.0 - 0.5 * smoothstep(0.4, 0.9, length(uv - 0.5)); return c; }
