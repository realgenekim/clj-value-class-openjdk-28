#pragma OPENCL FP_CONTRACT OFF
#pragma OPENCL EXTENSION cl_khr_fp16 : enable
#define SC 391.30435f
#define C 450.0f
#define K (255.0f/4.2f)
#define STATE __global const float *px, __global const float *py, __global const float *pz, __global const float *vx, __global const float *vy, __global const float *vz
inline float spd(float x, float y, float z) { return sqrt(x*x + y*y + z*z); }
inline int tone(float sp) { return clamp((int)((sp - 0.8f)*K), 0, 255); }
__kernel void pack_f(STATE, __global float *o) { size_t i = get_global_id(0);
  vstore4((float4)(px[i], py[i], pz[i], spd(vx[i], vy[i], vz[i])), i, o); }
__kernel void pack_h(STATE, __global half *o) { size_t i = get_global_id(0);
  vstore_half4((float4)(px[i], py[i], pz[i], spd(vx[i], vy[i], vz[i])), i, o); }
inline uint point(float x, float y, float z, float sp, float ct, float st) {
  int sx = (int)(C + SC*x), sy = (int)(C + SC*(ct*y + st*z));
  if (sx < 0 || sx >= 900 || sy < 0 || sy >= 900) return 0xffffffffu;
  return (uint)sx | ((uint)sy << 10) | ((uint)tone(sp) << 20); }
__kernel void pack_p(STATE, __global uint *o, const float ct, const float st) { size_t i = get_global_id(0);
  o[i] = point(px[i], py[i], pz[i], spd(vx[i], vy[i], vz[i]), ct, st); }
// The whole picture on the GPU: sums per colour, then one word per pixel.
__kernel void draw(STATE, __global uint *sum, __constant uint *lut, const float ct, const float st) { size_t i = get_global_id(0);
  uint p = point(px[i], py[i], pz[i], spd(vx[i], vy[i], vz[i]), ct, st); if (p == 0xffffffffu) return;
  uint at = 3*(((p >> 10) & 1023)*900 + (p & 1023)), c = lut[p >> 20];
  atomic_add(sum + at, (c >> 16) & 255); atomic_add(sum + at + 1, (c >> 8) & 255); atomic_add(sum + at + 2, c & 255); }
__kernel void finish_picture(__global uint *sum, __global uint *pix) { size_t i = get_global_id(0);
  pix[i] = (min(sum[3*i], 255u) << 16) | (min(sum[3*i+1], 255u) << 8) | min(sum[3*i+2], 255u);
  sum[3*i] = 0; sum[3*i+1] = 0; sum[3*i+2] = 0; }
// Physics with 16-bit storage. h: six 16-bit numbers per particle.
__kernel void to_h(STATE, __global half *h) { size_t i = get_global_id(0); size_t n = get_global_size(0);
  vstore_half(px[i], i, h); vstore_half(py[i], n+i, h); vstore_half(pz[i], 2*n+i, h);
  vstore_half(vx[i], 3*n+i, h); vstore_half(vy[i], 4*n+i, h); vstore_half(vz[i], 5*n+i, h); }
__kernel void from_h(__global float *px, __global float *py, __global float *pz, __global float *vx, __global float *vy, __global float *vz, __global const half *h) {
  size_t i = get_global_id(0); size_t n = get_global_size(0);
  px[i] = vload_half(i, h); py[i] = vload_half(n+i, h); pz[i] = vload_half(2*n+i, h);
  vx[i] = vload_half(3*n+i, h); vy[i] = vload_half(4*n+i, h); vz[i] = vload_half(5*n+i, h); }
// Same layout and hits rule for the 32-bit opponent (orbit_steps.cl) and these two.
__kernel void step_store16(__global half *h, __global float *hits, const int sub) { size_t i = get_global_id(0); size_t n = get_global_size(0);
  float x = vload_half(i, h), y = vload_half(n+i, h), z = vload_half(2*n+i, h), ux = vload_half(3*n+i, h), uy = vload_half(4*n+i, h), uz = vload_half(5*n+i, h), in = hits[i];
  for (int s = 0; s < sub; s++) { float d2 = x*x + y*y + z*z + 1.0e-4f; if (d2 < 0.0004f) in = 1.0f;
    if (in < 0.5f) { float k = 2.0e-4f * (-1.0f/(d2*sqrt(d2))); ux += x*k; uy += y*k; uz += z*k; x += ux*2.0e-4f; y += uy*2.0e-4f; z += uz*2.0e-4f; } }
  hits[i] = in; vstore_half(ux, 3*n+i, h); vstore_half(uy, 4*n+i, h); vstore_half(uz, 5*n+i, h); vstore_half(x, i, h); vstore_half(y, n+i, h); vstore_half(z, 2*n+i, h); }
__kernel void step_all16(__global half *h, __global float *hits, const int sub) { size_t i = get_global_id(0); size_t n = get_global_size(0);
  half x = h[i], y = h[n+i], z = h[2*n+i], ux = h[3*n+i], uy = h[4*n+i], uz = h[5*n+i]; float in = hits[i];
  for (int s = 0; s < sub; s++) { half d2 = x*x + y*y + z*z + 1.0e-4h; if (d2 < 0.0004h) in = 1.0f;
    if (in < 0.5f) { half k = -2.0e-4h/(d2*sqrt(d2)); /* dt first: 1/r^3 alone passes 65504 */ ux += x*k; uy += y*k; uz += z*k; x += ux*2.0e-4h; y += uy*2.0e-4h; z += uz*2.0e-4h; } }
  hits[i] = in; h[3*n+i] = ux; h[4*n+i] = uy; h[5*n+i] = uz; h[i] = x; h[n+i] = y; h[2*n+i] = z; }
