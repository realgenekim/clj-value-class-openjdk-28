# JMH results: Genes-2022-Dev-MacBook-Air-16GB-graal-ce-2026-10-14.json

## Host

```
host:      Genes-2022-Dev-MacBook-Air-16GB
date:      2026-10-14 22:02:34 PDT
config:    graal   include: valhalla\.jmh\.Identity.*
jmh opts:  -f 5 -wi 15 -w 2s -i 10 -r 2s -prof gc
cpu:       Apple M2
cores:     8 logical (4 performance cores)
memory:    16 GiB
os:        macOS 26.7 (Darwin 25.6.0 arm64)
power:     Now drawing from 'AC Power'
load:      1.86 1.91 1.86 (at start)
clojure:   clojure-1.12.1
java_home: /Users/genekim/.sdkman/candidates/java/25.4.4.1+1-graalce
jvm append: none
java:      openjdk version "25.0.4.1.1" 2026-08-18
java:      OpenJDK Runtime Environment GraalVM CE 25.4.4.1.1+1.1 (build 25.0.4.1.1+1-jvmci-25.4-b23)
java:      OpenJDK 64-Bit Server VM GraalVM CE 25.4.4.1.1+1.1 (build 25.0.4.1.1+1-jvmci-25.4-b23, mixed mode, sharing)
jit:       Graal (UseJVMCICompiler=true)
```

## JVM

- OpenJDK 64-Bit Server VM 25.0.4.1.1+1-jvmci-25.4-b23 (jdk 25.0.4.1.1) `/Users/genekim/.sdkman/candidates/java/25.4.4.1+1-graalce/bin/java`

## Fork flags

- no-preview: `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`

## JMH settings

- JMH 1.37: forks 5, warmup 15x2 s, measurement 10x2 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| IdentityE3.identity |  | no-preview | avgt | 1.144 ± 8.17e-04 | ns/op | 7.99e-06 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 4.416 ± 0.0020 | ms/op | 1889.4 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 4.139 ± 0.0017 | ms/op | 1896.1 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 10.864 ± 0.0130 | ms/op | 804.1 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| Identity: mode 5 carry / mode 1 sweep | 2.46x | 10.864 / 4.416 ms/op |
