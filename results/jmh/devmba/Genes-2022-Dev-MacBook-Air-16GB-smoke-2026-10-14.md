# JMH results: Genes-2022-Dev-MacBook-Air-16GB-smoke-2026-10-14.json

## Host

```
host:      Genes-2022-Dev-MacBook-Air-16GB
date:      2026-10-14 20:37:11 PDT
config:    smoke   include: valhalla\.jmh\..*
jmh opts:  -f 1 -wi 1 -w 1s -i 2 -r 1s -prof gc
cpu:       Apple M2
cores:     8 logical (4 performance cores)
memory:    16 GiB
os:        macOS 26.7 (Darwin 25.6.0 arm64)
power:     Now drawing from 'AC Power'
load:      1.57 1.31 1.31 (at start)
clojure:   clojure-1.12.1
java_home: /Users/genekim/.sdkman/candidates/java/28.0.0.0+ea.19-open
jvm append: none
java:      openjdk version "28-ea" 2027-03-23
java:      OpenJDK Runtime Environment (build 28-ea+19-1485)
java:      OpenJDK 64-Bit Server VM (build 28-ea+19-1485, mixed mode, sharing)
jit:       C2 (UseJVMCICompiler=absent)
```

## JVM

- OpenJDK 64-Bit Server VM 28-ea+19-1485 (jdk 28-ea) `/Users/genekim/.sdkman/candidates/java/28.0.0.0+ea.19-open/bin/java`

## Fork flags

- preview: `--enable-preview -Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`
- no-preview: `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`

## JMH settings

- JMH 1.37: forks 1, warmup 1x1 s, measurement 2x1 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| E3Accumulator.identity |  | preview | avgt | 3.650 ± n/a | ns/op | 32.000 |
| E3Accumulator.value |  | preview | avgt | 1.145 ± n/a | ns/op | 1.11e-05 |
| E6PixelCsumClj.identity |  | preview | avgt | 4.608 ± n/a | ms/op | 29.108 |
| E6PixelCsumClj.value |  | preview | avgt | 5.018 ± n/a | ms/op | 31.642 |
| E6PixelCsumJava.identity |  | preview | avgt | 6.338 ± n/a | ms/op | 39.875 |
| E6PixelCsumJava.value |  | preview | avgt | 5.806 ± n/a | ms/op | 36.552 |
| E7BoxedNoPreview.run | workload=reduce-map-inc | no-preview | avgt | 8.247 ± n/a | ms/op | 59745884.3 |
| E7BoxedNoPreview.run | workload=transduce | no-preview | avgt | 5.123 ± n/a | ms/op | 31997832.5 |
| E7BoxedNoPreview.run | workload=reduce-double-acc | no-preview | avgt | 3.669 ± n/a | ms/op | 16000039.3 |
| E7BoxedNoPreview.run | workload=frequencies | no-preview | avgt | 50.901 ± n/a | ms/op | 39254168.4 |
| E7BoxedNoPreview.run | workload=boxed-loop-acc | no-preview | avgt | 4.017 ± n/a | ms/op | 15999769.4 |
| E7BoxedPreview.run | workload=reduce-map-inc | preview | avgt | 9.319 ± n/a | ms/op | 59745891.3 |
| E7BoxedPreview.run | workload=transduce | preview | avgt | 4.804 ± n/a | ms/op | 31997830.4 |
| E7BoxedPreview.run | workload=reduce-double-acc | preview | avgt | 3.738 ± n/a | ms/op | 16000039.7 |
| E7BoxedPreview.run | workload=frequencies | preview | avgt | 48.915 ± n/a | ms/op | 39254153.1 |
| E7BoxedPreview.run | workload=boxed-loop-acc | preview | avgt | 3.663 ± n/a | ms/op | 15999767.2 |
| E9Sim.frame | mode=1 | preview | avgt | 4.806 ± n/a | ms/op | 243.5 |
| E9Sim.frame | mode=2 | preview | avgt | 4.805 ± n/a | ms/op | 244.3 |
| E9Sim.frame | mode=3 | preview | avgt | 4.769 ± n/a | ms/op | 262.4 |
| E9Sim.frame | mode=4 | preview | avgt | 11.817 ± n/a | ms/op | 96516786.5 |
| E9Sim.frame | mode=5 | preview | avgt | 22.740 ± n/a | ms/op | 97200142.4 |
| E9Sim.frame | mode=6 | preview | avgt | 11.948 ± n/a | ms/op | 10972171.1 |
| IdentityE3.identity |  | no-preview | avgt | 3.731 ± n/a | ns/op | 32.000 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 4.820 ± n/a | ms/op | 235.9 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 4.762 ± n/a | ms/op | 252.2 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 20.224 ± n/a | ms/op | 97200128.2 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| E3 accumulator: identity / value | 3.19x | 3.650 / 1.145 ns/op |
| E6 PixelCsum Clojure: identity / value | 0.92x | 4.608 / 5.018 ms/op |
| E6 PixelCsum Java: identity / value | 1.09x | 6.338 / 5.806 ms/op |
| E9 sweep: mode 1 identity / mode 2 value | 1.00x | 4.806 / 4.805 ms/op |
| E9 carry: mode 5 id-carry / mode 6 val-carry | 1.90x | 22.740 / 11.948 ms/op |
| E9: mode 4 naive / mode 3 arrays | 2.48x | 11.817 / 4.769 ms/op |
| E9: mode 6 val-carry / mode 1 sweep | 2.49x | 11.948 / 4.806 ms/op |
| Identity: mode 5 carry / mode 1 sweep | 4.20x | 20.224 / 4.820 ms/op |
| E7 boxed-loop-acc: preview / no-preview | 0.91x | 3.663 / 4.017 ms/op |
| E7 frequencies: preview / no-preview | 0.96x | 48.915 / 50.901 ms/op |
| E7 reduce-double-acc: preview / no-preview | 1.02x | 3.738 / 3.669 ms/op |
| E7 reduce-map-inc: preview / no-preview | 1.13x | 9.319 / 8.247 ms/op |
| E7 transduce: preview / no-preview | 0.94x | 4.804 / 5.123 ms/op |
