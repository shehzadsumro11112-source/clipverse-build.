// ClipVerse effect: MirrorTB (Split)
vec3 effect(vec2 uv) { return C(vec2(uv.x, uv.y > 0.5 ? uv.y : 1.0 - uv.y)); }
