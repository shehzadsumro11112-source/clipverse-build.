// ClipVerse effect: ChromaSplit (Glitch)
vec3 effect(vec2 uv) { vec2 d = (uv - 0.5) * 0.02 * (1.0 + sin(time * 5.0)); return vec3(C(uv + d).r, C(uv).g, C(uv - d).b); }
