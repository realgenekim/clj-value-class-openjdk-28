# JMH results: anvil-server-full-2026-10-15.json

## Host

```
host:      anvil-server
date:      2026-10-15 03:34:58 UTC
config:    full   include: valhalla\.jmh\..*
jmh opts:  -f 5 -wi 5 -w 2s -i 10 -r 2s -prof gc
cpu:       AMD EPYC-Genoa Processor
cores:     16 logical
memory:    31 GiB
os:        Ubuntu 26.04 LTS (Linux 7.0.0-22-generic x86_64)
power:     governor n/a; intel no_turbo/boost n/a
load:      4.48, 3.13, 2.48 (at start)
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

- JMH 1.37: forks 5, warmup 5x2 s, measurement 10x2 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| E3Accumulator.identity |  | preview | avgt | 3.490 ± 0.0073 | ns/op | 32.000 |
| E3Accumulator.value |  | preview | avgt | 0.9348 ± 9.61e-04 | ns/op | 6.96e-06 |
| E6PixelCsumClj.identity |  | preview | avgt | 5.223 ± 0.0539 | ms/op | 16.613 |
| E6PixelCsumClj.value |  | preview | avgt | 5.665 ± 0.0384 | ms/op | 17.959 |
| E6PixelCsumJava.identity |  | preview | avgt | 6.163 ± 0.0661 | ms/op | 19.536 |
| E6PixelCsumJava.value |  | preview | avgt | 3.140 ± 0.0275 | ms/op | 9.980 |
| E7BoxedNoPreview.run | workload=reduce-map-inc | no-preview | avgt | 9.266 ± 0.3800 | ms/op | 60145861.6 |
| E7BoxedNoPreview.run | workload=transduce | no-preview | avgt | 2.608 ± 0.6217 | ms/op | 24517928.8 |
| E7BoxedNoPreview.run | workload=reduce-double-acc | no-preview | avgt | 2.944 ± 0.4196 | ms/op | 16000025.4 |
| E7BoxedNoPreview.run | workload=frequencies | no-preview | avgt | 54.870 ± 0.5790 | ms/op | 39754020.8 |
| E7BoxedNoPreview.run | workload=boxed-loop-acc | no-preview | avgt | 1.013 ± 0.0064 | ms/op | 15999747.2 |
| E7BoxedPreview.run | workload=reduce-map-inc | preview | avgt | 10.233 ± 0.3494 | ms/op | 60145864.6 |
| E7BoxedPreview.run | workload=transduce | preview | avgt | 2.673 ± 0.6060 | ms/op | 24492348.9 |
| E7BoxedPreview.run | workload=reduce-double-acc | preview | avgt | 2.926 ± 0.4421 | ms/op | 12517303.7 |
| E7BoxedPreview.run | workload=frequencies | preview | avgt | 63.570 ± 0.8507 | ms/op | 39754047.9 |
| E7BoxedPreview.run | workload=boxed-loop-acc | preview | avgt | 1.019 ± 0.0075 | ms/op | 15999747.3 |
| E9Sim.frame | mode=1 | preview | avgt | 6.785 ± 0.0364 | ms/op | 1330.2 |
| E9Sim.frame | mode=2 | preview | avgt | 6.850 ± 0.0447 | ms/op | 1331.9 |
| E9Sim.frame | mode=3 | preview | avgt | 6.290 ± 0.0334 | ms/op | 1288.4 |
| E9Sim.frame | mode=4 | preview | avgt | 9.943 ± 0.0889 | ms/op | 96007846.2 |
| E9Sim.frame | mode=5 | preview | avgt | 19.895 ± 0.1635 | ms/op | 97187150.7 |
| E9Sim.frame | mode=6 | preview | avgt | 17.315 ± 0.0276 | ms/op | 10801247.2 |
| IdentityE3.identity |  | no-preview | avgt | 3.489 ± 0.0059 | ns/op | 32.000 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 6.789 ± 0.0368 | ms/op | 1326.4 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 6.310 ± 0.0372 | ms/op | 1287.1 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 19.725 ± 0.1048 | ms/op | 97187043.8 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| E3 accumulator: identity / value | 3.73x | 3.490 / 0.9348 ns/op |
| E6 PixelCsum Clojure: identity / value | 0.92x | 5.223 / 5.665 ms/op |
| E6 PixelCsum Java: identity / value | 1.96x | 6.163 / 3.140 ms/op |
| E9 sweep: mode 1 identity / mode 2 value | 0.99x | 6.785 / 6.850 ms/op |
| E9 carry: mode 5 id-carry / mode 6 val-carry | 1.15x | 19.895 / 17.315 ms/op |
| E9: mode 4 naive / mode 3 arrays | 1.58x | 9.943 / 6.290 ms/op |
| E9: mode 6 val-carry / mode 1 sweep | 2.55x | 17.315 / 6.785 ms/op |
| Identity: mode 5 carry / mode 1 sweep | 2.91x | 19.725 / 6.789 ms/op |
| E7 boxed-loop-acc: preview / no-preview | 1.01x | 1.019 / 1.013 ms/op |
| E7 frequencies: preview / no-preview | 1.16x | 63.570 / 54.870 ms/op |
| E7 reduce-double-acc: preview / no-preview | 0.99x | 2.926 / 2.944 ms/op |
| E7 reduce-map-inc: preview / no-preview | 1.10x | 10.233 / 9.266 ms/op |
| E7 transduce: preview / no-preview | 1.02x | 2.673 / 2.608 ms/op |
