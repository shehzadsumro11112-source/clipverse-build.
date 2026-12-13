// ClipVerse effect: MirrorLR (Split)
vec3 effect(vec2 uv) { return C(vec2(uv.x < 0.5 ? uv.x : 1.0 - uv.x, uv.y)); }
