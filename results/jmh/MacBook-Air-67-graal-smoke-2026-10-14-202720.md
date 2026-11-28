# JMH results: MacBook-Air-67-graal-smoke-2026-10-14-202720.json

## Host

```
host:      MacBook-Air-67
date:      2026-10-14 20:27:20 PDT
config:    graal-smoke   include: valhalla\.jmh\.Identity.*
jmh opts:  -f 1 -wi 3 -w 5s -i 2 -r 1s -prof gc
cpu:       Apple M2
cores:     8 logical (4 performance cores)
memory:    24 GiB
os:        macOS 26.5.2 (Darwin 25.5.0 arm64)
power:     Now drawing from 'AC Power'
load:      7.15 6.13 6.22 (at start)
clojure:   clojure-1.12.1
java_home: /Users/genekim/.sdkman/candidates/java/25.0.2-graalce
java:      openjdk version "25.0.2" 2026-01-20
java:      OpenJDK Runtime Environment GraalVM CE 25.0.2+10.1 (build 25.0.2+10-jvmci-b01)
java:      OpenJDK 64-Bit Server VM GraalVM CE 25.0.2+10.1 (build 25.0.2+10-jvmci-b01, mixed mode, sharing)
jit:       UseJVMCICompiler=true (true = Graal JIT, false = C2)
```

## JVM

- OpenJDK 64-Bit Server VM 25.0.2+10-jvmci-b01 (jdk 25.0.2) `/Users/genekim/.sdkman/candidates/java/25.0.2-graalce/bin/java`

## Fork flags

- no-preview: `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`

## JMH settings

- JMH 1.37: forks 1, warmup 3x5 s, measurement 2x1 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| IdentityE3.identity |  | no-preview | avgt | 1.216 ± n/a | ns/op | 1.19e-05 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 5.202 ± n/a | ms/op | 2480.7 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 6.479 ± n/a | ms/op | 1120.4 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 26.764 ± n/a | ms/op | 22797994.3 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| Identity: mode 5 carry / mode 1 sweep | 5.15x | 26.764 / 5.202 ms/op |
