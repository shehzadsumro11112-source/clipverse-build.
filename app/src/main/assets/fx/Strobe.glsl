// ClipVerse effect: Strobe (Light)
vec3 effect(vec2 uv) { float on = step(0.5, fract(time * 6.0)); return mix(C(uv), C(uv) * 0.25, on); }
