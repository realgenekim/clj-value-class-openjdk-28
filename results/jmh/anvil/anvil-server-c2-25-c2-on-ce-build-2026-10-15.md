# JMH results: anvil-server-c2-25-c2-on-ce-build-2026-10-15.json

## Host

```
host:      anvil-server
date:      2026-10-15 05:16:30 UTC
config:    c2-25   include: valhalla\.jmh\.Identity.*
jmh opts:  -f 5 -wi 15 -w 2s -i 10 -r 2s -prof gc
cpu:       AMD EPYC-Genoa Processor
cores:     16 logical
memory:    31 GiB
os:        Ubuntu 26.04 LTS (Linux 7.0.0-22-generic x86_64)
power:     governor n/a; intel no_turbo/boost n/a
load:      3.54, 3.52, 3.43 (at start)
clojure:   clojure-1.12.1
java_home: /home/forge/jdks/graal-ce-25
jvm append: -XX:-UseJVMCICompiler
java:      openjdk version "25.0.4.1.1" 2026-08-18
java:      OpenJDK Runtime Environment GraalVM CE 25.4.4.1.1+1.1 (build 25.0.4.1.1+1-jvmci-25.4-b23)
java:      OpenJDK 64-Bit Server VM GraalVM CE 25.4.4.1.1+1.1 (build 25.0.4.1.1+1-jvmci-25.4-b23, mixed mode, sharing)
jit:       C2 (UseJVMCICompiler=false)
```

## JVM

- OpenJDK 64-Bit Server VM 25.0.4.1.1+1-jvmci-25.4-b23 (jdk 25.0.4.1.1) `/home/forge/jdks/graal-ce-25/bin/java`

## Fork flags

- no-preview: `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g -XX:-UseJVMCICompiler`

## JMH settings

- JMH 1.37: forks 5, warmup 15x2 s, measurement 10x2 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| IdentityE3.identity |  | no-preview | avgt | 3.513 ± 0.0144 | ns/op | 40.000 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 6.806 ± 0.0269 | ms/op | 1860.1 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 6.296 ± 0.0345 | ms/op | 1900.9 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 20.776 ± 0.1675 | ms/op | 118775277.4 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| Identity: mode 5 carry / mode 1 sweep | 3.05x | 20.776 / 6.806 ms/op |
