# JMH results: anvil-server-smoke-2026-10-15.json

## Host

```
host:      anvil-server
date:      2026-10-15 03:33:12 UTC
config:    smoke   include: valhalla\.jmh\..*
jmh opts:  -f 1 -wi 1 -w 1s -i 2 -r 1s -prof gc
cpu:       AMD EPYC-Genoa Processor
cores:     16 logical
memory:    31 GiB
os:        Ubuntu 26.04 LTS (Linux 7.0.0-22-generic x86_64)
power:     governor n/a; intel no_turbo/boost n/a
load:      3.34, 2.66, 2.28 (at start)
clojure:   clojure-1.12.1
java_home: /home/forge/jdks/jdk-28
jvm append: none
java:      openjdk version "28-ea" 2027-03-23
java:      OpenJDK Runtime Environment (build 28-ea+19-1485)
java:      OpenJDK 64-Bit Server VM (build 28-ea+19-1485, mixed mode, sharing)
jit:       C2 (UseJVMCICompiler=absent)
```

## JVM

- OpenJDK 64-Bit Server VM 28-ea+19-1485 (jdk 28-ea) `/home/forge/jdks/jdk-28/bin/java`

## Fork flags

- preview: `--enable-preview -Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`
- no-preview: `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`

## JMH settings

- JMH 1.37: forks 1, warmup 1x1 s, measurement 2x1 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| E3Accumulator.identity |  | preview | avgt | 3.655 ± n/a | ns/op | 32.000 |
| E3Accumulator.value |  | preview | avgt | 0.9339 ± n/a | ns/op | 9.92e-06 |
| E6PixelCsumClj.identity |  | preview | avgt | 5.151 ± n/a | ms/op | 32.615 |
| E6PixelCsumClj.value |  | preview | avgt | 5.576 ± n/a | ms/op | 30.956 |
| E6PixelCsumJava.identity |  | preview | avgt | 6.684 ± n/a | ms/op | 42.260 |
| E6PixelCsumJava.value |  | preview | avgt | 3.155 ± n/a | ms/op | 20.034 |
| E7BoxedNoPreview.run | workload=reduce-map-inc | no-preview | avgt | 10.380 ± n/a | ms/op | 60245898.5 |
| E7BoxedNoPreview.run | workload=transduce | no-preview | avgt | 3.857 ± n/a | ms/op | 31997824.6 |
| E7BoxedNoPreview.run | workload=reduce-double-acc | no-preview | avgt | 4.632 ± n/a | ms/op | 16000045.6 |
| E7BoxedNoPreview.run | workload=frequencies | no-preview | avgt | 62.009 ± n/a | ms/op | 39754236.7 |
| E7BoxedNoPreview.run | workload=boxed-loop-acc | no-preview | avgt | 1.037 ± n/a | ms/op | 15999750.6 |
| E7BoxedPreview.run | workload=reduce-map-inc | preview | avgt | 11.307 ± n/a | ms/op | 60245904.0 |
| E7BoxedPreview.run | workload=transduce | preview | avgt | 4.040 ± n/a | ms/op | 31997825.8 |
| E7BoxedPreview.run | workload=reduce-double-acc | preview | avgt | 4.454 ± n/a | ms/op | 16000044.5 |
| E7BoxedPreview.run | workload=frequencies | preview | avgt | 70.535 ± n/a | ms/op | 39754289.3 |
| E7BoxedPreview.run | workload=boxed-loop-acc | preview | avgt | 1.006 ± n/a | ms/op | 15999750.4 |
| E9Sim.frame | mode=1 | preview | avgt | 6.845 ± n/a | ms/op | 182182.7 |
| E9Sim.frame | mode=2 | preview | avgt | 6.827 ± n/a | ms/op | 205237.0 |
| E9Sim.frame | mode=3 | preview | avgt | 6.333 ± n/a | ms/op | 165.6 |
| E9Sim.frame | mode=4 | preview | avgt | 9.807 ± n/a | ms/op | 96595274.6 |
| E9Sim.frame | mode=5 | preview | avgt | 20.150 ± n/a | ms/op | 97200126.9 |
| E9Sim.frame | mode=6 | preview | avgt | 19.827 ± n/a | ms/op | 10800125.6 |
| IdentityE3.identity |  | no-preview | avgt | 3.553 ± n/a | ns/op | 32.000 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 6.821 ± n/a | ms/op | 233313.7 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 6.304 ± n/a | ms/op | 157.3 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 21.644 ± n/a | ms/op | 97200137.8 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| E3 accumulator: identity / value | 3.91x | 3.655 / 0.9339 ns/op |
| E6 PixelCsum Clojure: identity / value | 0.92x | 5.151 / 5.576 ms/op |
| E6 PixelCsum Java: identity / value | 2.12x | 6.684 / 3.155 ms/op |
| E9 sweep: mode 1 identity / mode 2 value | 1.00x | 6.845 / 6.827 ms/op |
| E9 carry: mode 5 id-carry / mode 6 val-carry | 1.02x | 20.150 / 19.827 ms/op |
| E9: mode 4 naive / mode 3 arrays | 1.55x | 9.807 / 6.333 ms/op |
| E9: mode 6 val-carry / mode 1 sweep | 2.90x | 19.827 / 6.845 ms/op |
| Identity: mode 5 carry / mode 1 sweep | 3.17x | 21.644 / 6.821 ms/op |
| E7 boxed-loop-acc: preview / no-preview | 0.97x | 1.006 / 1.037 ms/op |
| E7 frequencies: preview / no-preview | 1.14x | 70.535 / 62.009 ms/op |
| E7 reduce-double-acc: preview / no-preview | 0.96x | 4.454 / 4.632 ms/op |
| E7 reduce-map-inc: preview / no-preview | 1.09x | 11.307 / 10.380 ms/op |
| E7 transduce: preview / no-preview | 1.05x | 4.040 / 3.857 ms/op |
