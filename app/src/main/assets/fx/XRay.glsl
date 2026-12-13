// ClipVerse effect: XRay (Basic)
vec3 effect(vec2 uv) { float l = 1.0 - luma(C(uv)); return vec3(0.75, 0.9, 1.0) * pow(l, 1.4); }
