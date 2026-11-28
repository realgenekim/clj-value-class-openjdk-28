# JMH results: anvil-server-full-loop-shape-2026-10-15.json

## Host

```
host:      anvil-server
date:      2026-10-15 19:19:04 UTC
config:    full   include: valhalla\.jmh\.E6LoopShape.*
jmh opts:  -f 5 -wi 5 -w 2s -i 10 -r 2s -prof gc
cpu:       AMD EPYC-Genoa Processor
cores:     16 logical
memory:    31 GiB
os:        Ubuntu 26.04 LTS (Linux 7.0.0-22-generic x86_64)
power:     governor n/a; intel no_turbo/boost n/a
load:      1.77, 2.20, 2.25 (at start)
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

## JMH settings

- JMH 1.37: forks 5, warmup 5x2 s, measurement 10x2 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| E6LoopShape.cljCheckedValue |  | preview | avgt | 5.662 ± 0.0249 | ms/op | 17.948 |
| E6LoopShape.cljUncheckedIdentity |  | preview | avgt | 6.325 ± 0.0815 | ms/op | 20.042 |
| E6LoopShape.cljUncheckedValue |  | preview | avgt | 3.776 ± 0.0385 | ms/op | 12.001 |
| E6LoopShape.javaIntIndex |  | preview | avgt | 3.175 ± 0.0278 | ms/op | 10.093 |
| E6LoopShape.javaIntIndexIdentity |  | preview | avgt | 6.227 ± 0.0629 | ms/op | 19.736 |
| E6LoopShape.javaLongIndex |  | preview | avgt | 3.482 ± 0.0233 | ms/op | 11.068 |
| E6LoopShape.javaLongIndexChecked |  | preview | avgt | 5.832 ± 0.0239 | ms/op | 18.482 |
