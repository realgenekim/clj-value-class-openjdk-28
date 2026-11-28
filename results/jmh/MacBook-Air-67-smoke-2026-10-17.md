# JMH results: MacBook-Air-67-smoke-2026-10-17.json

## Host

```
host:      MacBook-Air-67
date:      2026-10-17 11:43:52 PDT
config:    smoke   include: valhalla\.jmh\.E11Sand.*
jmh opts:  -f 1 -wi 1 -w 1s -i 2 -r 1s -prof gc
cpu:       Apple M2
cores:     8 logical (4 performance cores)
memory:    24 GiB
os:        macOS 26.5.2 (Darwin 25.5.0 arm64)
power:     Now drawing from 'AC Power'
load:      7.80 5.85 5.75 (at start)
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
| E11Sand.frame | mode=1 size=450 | preview | avgt | 6.080 ± n/a | ms/op | 148664.1 |
| E11Sand.frame | mode=1 size=2048 | preview | avgt | 112.3 ± n/a | ms/op | 97037.1 |
| E11Sand.frame | mode=2 size=450 | preview | avgt | 5.335 ± n/a | ms/op | 88892.5 |
| E11Sand.frame | mode=2 size=2048 | preview | avgt | 96.759 ± n/a | ms/op | 54009.3 |
| E11Sand.frame | mode=3 size=450 | preview | avgt | 4.778 ± n/a | ms/op | 618.4 |
| E11Sand.frame | mode=3 size=2048 | preview | avgt | 90.690 ± n/a | ms/op | 1065.2 |
| E11Sand.frame | mode=4 size=450 | preview | avgt | 5.168 ± n/a | ms/op | 621.2 |
| E11Sand.frame | mode=4 size=2048 | preview | avgt | 102.9 ± n/a | ms/op | 1106.0 |
