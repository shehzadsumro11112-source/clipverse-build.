#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform float progress;
uniform float ratio;
uniform float uDir;
vec4 cvFrame(vec2 uv) { return texture2D(uTexSampler, uv); }
vec4 getFromColor(vec2 uv) { return uDir < 0.5 ? vec4(0.0, 0.0, 0.0, 1.0) : cvFrame(uv); }
vec4 getToColor(vec2 uv) { return uDir < 0.5 ? cvFrame(uv) : vec4(0.0, 0.0, 0.0, 1.0); }
