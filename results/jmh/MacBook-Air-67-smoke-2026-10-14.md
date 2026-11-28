# JMH results: MacBook-Air-67-smoke-2026-10-14.json

## Host

```
host:      MacBook-Air-67
date:      2026-10-14 20:22:03 PDT
config:    smoke   include: valhalla\.jmh\..*
jmh opts:  -f 1 -wi 1 -w 1s -i 2 -r 1s -prof gc
cpu:       Apple M2
cores:     8 logical (4 performance cores)
memory:    24 GiB
os:        macOS 26.5.2 (Darwin 25.5.0 arm64)
power:     Now drawing from 'AC Power'
load:      5.28 6.30 6.39 (at start)
clojure:   clojure-1.12.1
java_home: /Users/genekim/.sdkman/candidates/java/28.0.0.0+ea.19-open
java:      openjdk version "28-ea" 2027-03-23
java:      OpenJDK Runtime Environment (build 28-ea+19-1485)
java:      OpenJDK 64-Bit Server VM (build 28-ea+19-1485, mixed mode, sharing)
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
| E3Accumulator.identity |  | preview | avgt | 4.183 ± n/a | ns/op | 32.000 |
| E3Accumulator.value |  | preview | avgt | 1.475 ± n/a | ns/op | 1.27e-05 |
| E6PixelCsumClj.identity |  | preview | avgt | 5.022 ± n/a | ms/op | 29.652 |
| E6PixelCsumClj.value |  | preview | avgt | 5.677 ± n/a | ms/op | 33.652 |
| E6PixelCsumJava.identity |  | preview | avgt | 7.150 ± n/a | ms/op | 42.259 |
| E6PixelCsumJava.value |  | preview | avgt | 6.322 ± n/a | ms/op | 37.754 |
| E7BoxedNoPreview.run | workload=reduce-map-inc | no-preview | avgt | 9.630 ± n/a | ms/op | 59745889.3 |
| E7BoxedNoPreview.run | workload=transduce | no-preview | avgt | 5.549 ± n/a | ms/op | 31997833.3 |
| E7BoxedNoPreview.run | workload=reduce-double-acc | no-preview | avgt | 4.682 ± n/a | ms/op | 16000043.9 |
| E7BoxedNoPreview.run | workload=frequencies | no-preview | avgt | 60.160 ± n/a | ms/op | 39754193.4 |
| E7BoxedNoPreview.run | workload=boxed-loop-acc | no-preview | avgt | 2.939 ± n/a | ms/op | 15999761.5 |
| E7BoxedPreview.run | workload=reduce-map-inc | preview | avgt | 11.940 ± n/a | ms/op | 60245903.9 |
| E7BoxedPreview.run | workload=transduce | preview | avgt | 5.117 ± n/a | ms/op | 31997830.6 |
| E7BoxedPreview.run | workload=reduce-double-acc | preview | avgt | 4.136 ± n/a | ms/op | 16000040.8 |
| E7BoxedPreview.run | workload=frequencies | preview | avgt | 52.020 ± n/a | ms/op | 39254145.1 |
| E7BoxedPreview.run | workload=boxed-loop-acc | preview | avgt | 2.869 ± n/a | ms/op | 15999761.3 |
| E9Sim.frame | mode=1 | preview | avgt | 5.411 ± n/a | ms/op | 237.6 |
| E9Sim.frame | mode=2 | preview | avgt | 5.016 ± n/a | ms/op | 244.6 |
| E9Sim.frame | mode=3 | preview | avgt | 5.462 ± n/a | ms/op | 237.6 |
| E9Sim.frame | mode=4 | preview | avgt | 12.602 ± n/a | ms/op | 96548213.3 |
| E9Sim.frame | mode=5 | preview | avgt | 30.308 ± n/a | ms/op | 97200178.2 |
| E9Sim.frame | mode=6 | preview | avgt | 13.045 ± n/a | ms/op | 10980741.7 |
| IdentityE3.identity |  | no-preview | avgt | 3.931 ± n/a | ns/op | 32.000 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 5.260 ± n/a | ms/op | 236.1 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 5.563 ± n/a | ms/op | 216.6 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 22.875 ± n/a | ms/op | 97200135.3 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| E3 accumulator: identity / value | 2.84x | 4.183 / 1.475 ns/op |
| E6 PixelCsum Clojure: identity / value | 0.88x | 5.022 / 5.677 ms/op |
| E6 PixelCsum Java: identity / value | 1.13x | 7.150 / 6.322 ms/op |
| E9 sweep: mode 1 identity / mode 2 value | 1.08x | 5.411 / 5.016 ms/op |
| E9 carry: mode 5 id-carry / mode 6 val-carry | 2.32x | 30.308 / 13.045 ms/op |
| E9: mode 4 naive / mode 3 arrays | 2.31x | 12.602 / 5.462 ms/op |
| E9: mode 6 val-carry / mode 1 sweep | 2.41x | 13.045 / 5.411 ms/op |
| Identity: mode 5 carry / mode 1 sweep | 4.35x | 22.875 / 5.260 ms/op |
| E7 boxed-loop-acc: preview / no-preview | 0.98x | 2.869 / 2.939 ms/op |
| E7 frequencies: preview / no-preview | 0.86x | 52.020 / 60.160 ms/op |
| E7 reduce-double-acc: preview / no-preview | 0.88x | 4.136 / 4.682 ms/op |
| E7 reduce-map-inc: preview / no-preview | 1.24x | 11.940 / 9.630 ms/op |
| E7 transduce: preview / no-preview | 0.92x | 5.117 / 5.549 ms/op |
