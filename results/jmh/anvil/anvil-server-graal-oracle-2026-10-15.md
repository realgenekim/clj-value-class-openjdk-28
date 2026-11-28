# JMH results: anvil-server-graal-oracle-2026-10-15.json

## Host

```
host:      anvil-server
date:      2026-10-15 04:42:21 UTC
config:    graal   include: valhalla\.jmh\.Identity.*
jmh opts:  -f 5 -wi 15 -w 2s -i 10 -r 2s -prof gc
cpu:       AMD EPYC-Genoa Processor
cores:     16 logical
memory:    31 GiB
os:        Ubuntu 26.04 LTS (Linux 7.0.0-22-generic x86_64)
power:     governor n/a; intel no_turbo/boost n/a
load:      3.62, 3.33, 3.39 (at start)
clojure:   clojure-1.12.1
java_home: /home/forge/jdks/graal-oracle-25
jvm append: none
java:      java version "25.0.4" 2026-07-21 LTS
java:      Java(TM) SE Runtime Environment Oracle GraalVM 25.0.4+7.1 (build 25.0.4+7-LTS-jvmci-b01)
java:      Java HotSpot(TM) 64-Bit Server VM Oracle GraalVM 25.0.4+7.1 (build 25.0.4+7-LTS-jvmci-b01, mixed mode, sharing)
jit:       Graal (UseJVMCICompiler=true)
```

## JVM

- Java HotSpot(TM) 64-Bit Server VM 25.0.4+7-LTS-jvmci-b01 (jdk 25.0.4) `/home/forge/jdks/graal-oracle-25/bin/java`

## Fork flags

- no-preview: `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`

## JMH settings

- JMH 1.37: forks 5, warmup 15x2 s, measurement 10x2 s, mode avgt, error = 99.9% CI half-width

## Results

| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |
|---|---|---|---|---|---|---|
| IdentityE3.identity |  | no-preview | avgt | 0.9323 ± 7.40e-04 | ns/op | 7.26e-06 |
| IdentitySim.frame | mode=1 | no-preview | avgt | 6.730 ± 0.0168 | ms/op | 1863.4 |
| IdentitySim.frame | mode=3 | no-preview | avgt | 6.254 ± 0.0290 | ms/op | 1835.9 |
| IdentitySim.frame | mode=5 | no-preview | avgt | 19.575 ± 0.8722 | ms/op | 64780427.8 |

## Ratios (time A / time B; > 1 means B is faster)

| comparison | ratio | A / B |
|---|---|---|
| Identity: mode 5 carry / mode 1 sweep | 2.91x | 19.575 / 6.730 ms/op |
