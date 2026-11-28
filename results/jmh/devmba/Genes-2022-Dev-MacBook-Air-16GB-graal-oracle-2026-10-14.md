# JMH results: Genes-2022-Dev-MacBook-Air-16GB-graal-oracle-2026-10-14.json

## Host

```
host:      Genes-2022-Dev-MacBook-Air-16GB
date:      2026-10-14 21:45:32 PDT
config:    graal   include: valhalla\.jmh\.Identity.*
jmh opts:  -f 5 -wi 15 -w 2s -i 10 -r 2s -prof gc
cpu:       Apple M2
cores:     8 logical (4 performance cores)
memory:    16 GiB
os:        macOS 26.7 (Darwin 25.6.0 arm64)
power:     Now drawing from 'AC Power'
load:      2.04 1.87 1.84 (at start)
clojure:   clojure-1.12.1
java_home: /Users/genekim/.sdkman/candidates/java/25.4.4+1-graal
jvm append: none
java:      java version "25.0.4.1.1" 2026-08-18 LTS
java:      Java(TM) SE Runtime Environment Oracle GraalVM 25.4.4.1.1+1.1 (build 25.0.4.1.1+1-LTS-jvmci-25.4-b23)
java:      Java HotSpot(TM) 64-Bit Server VM Oracle GraalVM 25.4.4.1.1+1.1 (build 25.0.4.1.1+1-LTS-jvmci-25.4-b23, mixed mode, sharing)
jit:       Graal (UseJVMCICompiler=true)
```

## JVM

- Java HotSpot(TM) 64-Bit Server VM 25.0.4.1.1+1-LTS-jvmci-25.4-b23 (jdk 25.0.4.1.1) `/Users/genekim/.sdkman/candidates/java/25.4.4+1-graal/bin/java`

## Fork flags

- no-preview: `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`

## JMH settings

- JMH 1.37: forks 5, warmup 15x2 s, measurement 10x2 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| IdentityE3.identity |  | no-preview | avgt | 1.144 ± 5.13e-04 | ns/op | 7.99e-06 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 4.367 ± 0.0032 | ms/op | 1891.2 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 4.116 ± 0.0053 | ms/op | 1895.3 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 22.091 ± 0.0276 | ms/op | 107966978.3 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| Identity: mode 5 carry / mode 1 sweep | 5.06x | 22.091 / 4.367 ms/op |
