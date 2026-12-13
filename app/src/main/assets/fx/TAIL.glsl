
void main() {
  vec2 uv = vTexSamplingCoord;
  vec3 o = effect(uv);
  gl_FragColor = vec4(clamp(mix(C(uv), o, amount), 0.0, 1.0), 1.0);
}
