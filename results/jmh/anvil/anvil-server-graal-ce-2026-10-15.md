# JMH results: anvil-server-graal-ce-2026-10-15.json

## Host

```
host:      anvil-server
date:      2026-10-15 04:59:26 UTC
config:    graal   include: valhalla\.jmh\.Identity.*
jmh opts:  -f 5 -wi 15 -w 2s -i 10 -r 2s -prof gc
cpu:       AMD EPYC-Genoa Processor
cores:     16 logical
memory:    31 GiB
os:        Ubuntu 26.04 LTS (Linux 7.0.0-22-generic x86_64)
power:     governor n/a; intel no_turbo/boost n/a
load:      3.43, 3.60, 3.48 (at start)
clojure:   clojure-1.12.1
java_home: /home/forge/jdks/graal-ce-25
jvm append: none
java:      openjdk version "25.0.4.1.1" 2026-08-18
java:      OpenJDK Runtime Environment GraalVM CE 25.4.4.1.1+1.1 (build 25.0.4.1.1+1-jvmci-25.4-b23)
java:      OpenJDK 64-Bit Server VM GraalVM CE 25.4.4.1.1+1.1 (build 25.0.4.1.1+1-jvmci-25.4-b23, mixed mode, sharing)
jit:       Graal (UseJVMCICompiler=true)
```

## JVM

- OpenJDK 64-Bit Server VM 25.0.4.1.1+1-jvmci-25.4-b23 (jdk 25.0.4.1.1) `/home/forge/jdks/graal-ce-25/bin/java`

## Fork flags

- no-preview: `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`

## JMH settings

- JMH 1.37: forks 5, warmup 15x2 s, measurement 10x2 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| IdentityE3.identity |  | no-preview | avgt | 0.9801 ± 0.0014 | ns/op | 7.42e-06 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 6.729 ± 0.0213 | ms/op | 1864.1 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 6.298 ± 0.0293 | ms/op | 1902.5 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 17.171 ± 0.0122 | ms/op | 60.418 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| Identity: mode 5 carry / mode 1 sweep | 2.55x | 17.171 / 6.729 ms/op |
