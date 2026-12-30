__kernel void add(const int n,
                  __global const float *a,
                  __global const float *b,
                  __global float *out) {
    size_t i = get_global_id(0);
    if (i < n) {
        float sum = a[i] + b[i];
        out[i] = sum;
    }
}
