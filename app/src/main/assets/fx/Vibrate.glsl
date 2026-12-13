// ClipVerse effect: Vibrate (Party)
vec3 effect(vec2 uv) { vec2 j = vec2(sin(time * 60.0), cos(time * 53.0)) * 0.006; return C(uv + j); }
