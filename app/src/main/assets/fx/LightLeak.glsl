// ClipVerse effect: LightLeak (Light)
vec3 effect(vec2 uv) { vec3 c = C(uv); float t = time * 0.4; vec2 p = vec2(0.2 + 0.6 * sin(t), 0.8 + 0.2 * cos(t * 1.3)); float d = length((uv - p) * vec2(ratio, 1.0)); vec3 leak = vec3(1.0, 0.45, 0.15) * smoothstep(0.7, 0.0, d) * 0.8 + vec3(1.0, 0.8, 0.3) * smoothstep(0.35, 0.0, d) * 0.5; return 1.0 - (1.0 - c) * (1.0 - leak); }
