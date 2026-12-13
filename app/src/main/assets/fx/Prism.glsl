// ClipVerse effect: Prism (Light)
vec3 effect(vec2 uv) { vec2 d = vec2(0.012, 0.004); vec3 c = vec3(C(uv + d).r, C(uv).g, C(uv - d).b); return c + vec3(0.6, 0.2, 0.9) * 0.15 * smoothstep(0.3, 0.0, abs(uv.x - 0.5 - 0.3 * sin(time))); }
