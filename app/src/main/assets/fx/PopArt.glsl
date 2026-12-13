// ClipVerse effect: PopArt (Comic)
vec3 effect(vec2 uv) { vec2 cell = floor(uv * 2.0); vec2 q = fract(uv * 2.0); float l = luma(C(q)); vec3 tint = cell.x < 0.5 ? (cell.y < 0.5 ? vec3(1.0, 0.2, 0.5) : vec3(0.2, 0.8, 1.0)) : (cell.y < 0.5 ? vec3(1.0, 0.9, 0.1) : vec3(0.5, 1.0, 0.3)); return mix(tint * 0.3, tint, step(0.45, l)); }
