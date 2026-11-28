# JMH results: Genes-2022-Dev-MacBook-Air-16GB-full-2026-10-14.json

## Host

```
host:      Genes-2022-Dev-MacBook-Air-16GB
date:      2026-10-14 20:38:47 PDT
config:    full   include: valhalla\.jmh\..*
jmh opts:  -f 5 -wi 5 -w 2s -i 10 -r 2s -prof gc
cpu:       Apple M2
cores:     8 logical (4 performance cores)
memory:    16 GiB
os:        macOS 26.7 (Darwin 25.6.0 arm64)
power:     Now drawing from 'AC Power'
load:      2.29 1.59 1.41 (at start)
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

- JMH 1.37: forks 5, warmup 5x2 s, measurement 10x2 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| E3Accumulator.identity |  | preview | avgt | 3.711 ± 0.0033 | ns/op | 32.000 |
| E3Accumulator.value |  | preview | avgt | 1.145 ± 5.42e-04 | ns/op | 7.61e-06 |
| E6PixelCsumClj.identity |  | preview | avgt | 4.582 ± 0.0134 | ms/op | 14.523 |
| E6PixelCsumClj.value |  | preview | avgt | 5.150 ± 0.0016 | ms/op | 16.317 |
| E6PixelCsumJava.identity |  | preview | avgt | 6.467 ± 0.0044 | ms/op | 20.422 |
| E6PixelCsumJava.value |  | preview | avgt | 5.965 ± 0.0030 | ms/op | 18.833 |
| E7BoxedNoPreview.run | workload=reduce-map-inc | no-preview | avgt | 9.129 ± 0.3273 | ms/op | 60145861.0 |
| E7BoxedNoPreview.run | workload=transduce | no-preview | avgt | 4.420 ± 0.6194 | ms/op | 29224690.2 |
| E7BoxedNoPreview.run | workload=reduce-double-acc | no-preview | avgt | 2.703 ± 0.4325 | ms/op | 16000024.6 |
| E7BoxedNoPreview.run | workload=frequencies | no-preview | avgt | 52.814 ± 0.4670 | ms/op | 39554014.3 |
| E7BoxedNoPreview.run | workload=boxed-loop-acc | no-preview | avgt | 4.002 ± 0.0492 | ms/op | 15999756.8 |
| E7BoxedPreview.run | workload=reduce-map-inc | preview | avgt | 10.058 ± 0.2189 | ms/op | 60145863.9 |
| E7BoxedPreview.run | workload=transduce | preview | avgt | 5.122 ± 0.3671 | ms/op | 28558308.3 |
| E7BoxedPreview.run | workload=reduce-double-acc | preview | avgt | 2.695 ± 0.4938 | ms/op | 12222501.9 |
| E7BoxedPreview.run | workload=frequencies | preview | avgt | 49.146 ± 0.4616 | ms/op | 39454003.3 |
| E7BoxedPreview.run | workload=boxed-loop-acc | preview | avgt | 3.975 ± 0.0554 | ms/op | 15999756.7 |
| E9Sim.frame | mode=1 | preview | avgt | 4.820 ± 0.0048 | ms/op | 1241.5 |
| E9Sim.frame | mode=2 | preview | avgt | 4.820 ± 0.0037 | ms/op | 1241.7 |
| E9Sim.frame | mode=3 | preview | avgt | 4.769 ± 0.0039 | ms/op | 1238.6 |
| E9Sim.frame | mode=4 | preview | avgt | 12.891 ± 0.0348 | ms/op | 96008617.6 |
| E9Sim.frame | mode=5 | preview | avgt | 22.728 ± 0.0164 | ms/op | 97189223.1 |
| E9Sim.frame | mode=6 | preview | avgt | 11.565 ± 0.0558 | ms/op | 10801421.7 |
| IdentityE3.identity |  | no-preview | avgt | 3.716 ± 0.0023 | ns/op | 32.000 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 4.818 ± 0.0035 | ms/op | 1240.6 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 4.770 ± 0.0032 | ms/op | 1237.9 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 22.757 ± 0.0100 | ms/op | 97188757.8 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| E3 accumulator: identity / value | 3.24x | 3.711 / 1.145 ns/op |
| E6 PixelCsum Clojure: identity / value | 0.89x | 4.582 / 5.150 ms/op |
| E6 PixelCsum Java: identity / value | 1.08x | 6.467 / 5.965 ms/op |
| E9 sweep: mode 1 identity / mode 2 value | 1.00x | 4.820 / 4.820 ms/op |
| E9 carry: mode 5 id-carry / mode 6 val-carry | 1.97x | 22.728 / 11.565 ms/op |
| E9: mode 4 naive / mode 3 arrays | 2.70x | 12.891 / 4.769 ms/op |
| E9: mode 6 val-carry / mode 1 sweep | 2.40x | 11.565 / 4.820 ms/op |
| Identity: mode 5 carry / mode 1 sweep | 4.72x | 22.757 / 4.818 ms/op |
| E7 boxed-loop-acc: preview / no-preview | 0.99x | 3.975 / 4.002 ms/op |
| E7 frequencies: preview / no-preview | 0.93x | 49.146 / 52.814 ms/op |
| E7 reduce-double-acc: preview / no-preview | 1.00x | 2.695 / 2.703 ms/op |
| E7 reduce-map-inc: preview / no-preview | 1.10x | 10.058 / 9.129 ms/op |
| E7 transduce: preview / no-preview | 1.16x | 5.122 / 4.420 ms/op |
