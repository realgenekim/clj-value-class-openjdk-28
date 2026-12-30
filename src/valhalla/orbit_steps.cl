#pragma OPENCL FP_CONTRACT OFF

// Many steps in one call, dt=0.0002. Same physics as babylon/BlackHoleGpu.java:
// a particle that falls in is marked in hits and stays where it is.
__kernel void orbit_steps(__global float *px, __global float *py, __global float *pz,
                          __global float *vx, __global float *vy, __global float *vz,
                          __global float *hits, const int sub) {
    size_t i = get_global_id(0);
    float x = px[i], y = py[i], z = pz[i], ux = vx[i], uy = vy[i], uz = vz[i], in = hits[i];
    for (int s = 0; s < sub; s++) {
        float d2 = x*x + y*y + z*z + 1.0e-4f;
        if (d2 < 0.0004f) in = 1.0f;
        if (in < 0.5f) {
            float k = 2.0e-4f * (-1.0f / (d2 * sqrt(d2)));
            ux += x*k; uy += y*k; uz += z*k;
            x += ux*2.0e-4f; y += uy*2.0e-4f; z += uz*2.0e-4f;
        }
    }
    hits[i] = in;
    vx[i] = ux; vy[i] = uy; vz[i] = uz;
    px[i] = x; py[i] = y; pz[i] = z;
}
