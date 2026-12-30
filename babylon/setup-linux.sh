#!/bin/bash
# Fetches the pinned Babylon JDK, Maven and HAT into $1 and builds HAT there. Nothing is installed on the system.
# Needs: x86-64 Linux, curl, git, cmake, g++, xz, OpenCL headers and libOpenCL (Ubuntu: cmake g++ opencl-headers ocl-icd-opencl-dev).
# The JDK is an unofficial, experimental binary from builds.shipilev.net: use a machine without logins or private data.
set -euo pipefail; D=$(mkdir -p "$1" && cd "$1" && pwd); cd "$D"
REV=1792c001f457f9ec9df5c656e9f43650c0cdd429                        # openjdk/babylon, code-reflection, 4 Dec 2026
JDK=https://builds.shipilev.net/openjdk-jdk-babylon-code-reflection/openjdk-jdk-babylon-code-reflection-linux-x86_64-server.tar.xz
JDK_SHA1=9acb358c97dd635b619b3ac8d7ff34f3c6d6b5b3                   # as first downloaded 30 Dec 2026; the publisher's sum was not readable then
MVN=https://archive.apache.org/dist/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.tar.gz
curl -fsSL -o jdk.tar.xz "$JDK"; echo "$JDK_SHA1  jdk.tar.xz" | sha1sum -c - || { echo "The download has changed (the site keeps only the newest build). Check its 'release' file for the source revision before going on."; exit 1; }
curl -fsSL -o mvn.tar.gz "$MVN"; echo "$(curl -fsSL "$MVN.sha512" | cut -d' ' -f1)  mvn.tar.gz" | sha512sum -c -
mkdir -p jdk mvn; tar xJf jdk.tar.xz -C jdk --strip-components=1; tar xzf mvn.tar.gz -C mvn --strip-components=1
grep -q "${REV:0:12}" jdk/release || { echo "JDK and HAT revisions differ"; exit 1; }
[ -d babylon ] || { git init -q babylon; git -C babylon remote add origin https://github.com/openjdk/babylon.git; git -C babylon sparse-checkout set hat; }
git -C babylon fetch -q --depth 1 --filter=blob:none origin "$REV"; git -C babylon checkout -q "$REV"
cd babylon/hat; JAVA_HOME=$D/jdk PATH=$D/jdk/bin:$D/mvn/bin:$PATH mvn -q -B -DskipTests -Dmaven.repo.local="$D/m2" clean package   # no -T: jars are copied too early
ls build/libopencl_backend.so; echo "ready: BABYLON_JDK=$D/jdk HAT_DIR=$D/babylon/hat"
