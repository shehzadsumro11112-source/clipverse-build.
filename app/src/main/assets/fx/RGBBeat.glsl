// ClipVerse effect: RGBBeat (Party)
vec3 effect(vec2 uv) { float b = pow(1.0 - fract(time * 2.0), 3.0); vec2 d = (uv - 0.5) * 0.03 * b; return vec3(C(uv + d).r, C(uv).g, C(uv - d).b) * (1.0 + b * 0.2); }
