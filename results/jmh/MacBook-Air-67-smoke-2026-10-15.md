# JMH results: MacBook-Air-67-smoke-2026-10-15.json

## Host

```
host:      MacBook-Air-67
date:      2026-10-15 10:39:51 PDT
config:    smoke   include: valhalla\.jmh\.E6AgetProbe.*
jmh opts:  -f 1 -wi 1 -w 1s -i 2 -r 1s -prof gc
cpu:       Apple M2
cores:     8 logical (4 performance cores)
memory:    24 GiB
os:        macOS 26.5.2 (Darwin 25.5.0 arm64)
power:     Now drawing from 'AC Power'
load:      37.73 29.11 28.68 (at start)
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

## JMH settings

- JMH 1.37: forks 1, warmup 1x1 s, measurement 2x1 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| E6AgetProbe.cljAgetIdentity |  | preview | avgt | 21.869 ± n/a | ms/op | 128.2 |
| E6AgetProbe.cljAgetValue |  | preview | avgt | 11.592 ± n/a | ms/op | 68.590 |
| E6AgetProbe.cljTypedArgbValue |  | preview | avgt | 19.507 ± n/a | ms/op | 113.9 |
| E6AgetProbe.cljTypedAtValue |  | preview | avgt | 63.668 ± n/a | ms/op | 339.1 |
| E6AgetProbe.javaIdentity |  | preview | avgt | 76.090 ± n/a | ms/op | 448.5 |
| E6AgetProbe.javaValue |  | preview | avgt | 17.623 ± n/a | ms/op | 104.0 |
