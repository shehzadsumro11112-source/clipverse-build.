// ClipVerse effect: Spotlight (Party)
vec3 effect(vec2 uv) { vec2 s = vec2(0.5 + 0.35 * sin(time * 1.2), 0.5 + 0.2 * cos(time * 0.9)); float d = length((uv - s) * vec2(ratio, 1.0)); return C(uv) * (0.25 + 1.1 * smoothstep(0.45, 0.15, d)); }
