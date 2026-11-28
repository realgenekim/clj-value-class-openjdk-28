# JMH results: anvil-server-full-aget-probe-2026-10-15.json

## Host

```
host:      anvil-server
date:      2026-10-15 17:41:15 UTC
config:    full   include: valhalla\.jmh\.E6AgetProbe.*
jmh opts:  -f 5 -wi 5 -w 2s -i 10 -r 2s -prof gc
cpu:       AMD EPYC-Genoa Processor
cores:     16 logical
memory:    31 GiB
os:        Ubuntu 26.04 LTS (Linux 7.0.0-22-generic x86_64)
power:     governor n/a; intel no_turbo/boost n/a
load:      2.46, 2.22, 2.11 (at start)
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
| E6AgetProbe.cljAgetIdentity |  | preview | avgt | 6.615 ± 0.0837 | ms/op | 20.966 |
| E6AgetProbe.cljAgetValue |  | preview | avgt | 5.656 ± 0.0235 | ms/op | 17.926 |
| E6AgetProbe.cljTypedArgbValue |  | preview | avgt | 5.651 ± 0.0275 | ms/op | 17.919 |
| E6AgetProbe.cljTypedAtValue |  | preview | avgt | 5.662 ± 0.0304 | ms/op | 17.948 |
| E6AgetProbe.javaIdentity |  | preview | avgt | 6.197 ± 0.0754 | ms/op | 19.676 |
| E6AgetProbe.javaValue |  | preview | avgt | 3.155 ± 0.0344 | ms/op | 10.033 |
