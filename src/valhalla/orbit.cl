#pragma OPENCL FP_CONTRACT OFF

// One step of blackhole/step-simd32!, dt=0.0002. Hits must be processed
// in particle order by the caller because spawn-id depends on prior hits.
__kernel void orbit(const int n,
                    __global float *px, __global float *py, __global float *pz,
                    __global float *vx, __global float *vy, __global float *vz,
                    __global float *hits) {
    size_t i = get_global_id(0);
    if (i >= n) return;
    float x = px[i], y = py[i], z = pz[i];
    float d2 = x*x + y*y + z*z + 1.0e-4f;
    hits[i] = d2 < 0.0004f ? 1.0f : 0.0f;
    if (hits[i]) return;
    const float dt = 2.0e-4f;
    float k = dt * (-1.0f / (d2 * sqrt(d2)));
    float ux = vx[i] + x*k, uy = vy[i] + y*k, uz = vz[i] + z*k;
    vx[i] = ux; vy[i] = uy; vz[i] = uz;
    px[i] = x + ux*dt; py[i] = y + uy*dt; pz[i] = z + uz*dt;
}
