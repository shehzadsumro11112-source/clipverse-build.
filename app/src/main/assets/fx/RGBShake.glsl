// ClipVerse effect: RGBShake (Glitch)
vec3 effect(vec2 uv) { float o = 0.012 * sin(time * 20.0) * (0.5 + 0.5 * sin(time * 3.1)); return vec3(C(uv + vec2(o, 0.0)).r, C(uv).g, C(uv - vec2(o, 0.0)).b); }
