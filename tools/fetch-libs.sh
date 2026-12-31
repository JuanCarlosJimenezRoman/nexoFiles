#!/usr/bin/env bash
# Downloads the libraries that the core tests need into build/test-libs.
set -euo pipefail
cd "$(dirname "$0")/.."
libs=build/test-libs
mkdir -p "$libs"
for path in \
  org/apache/commons/commons-compress/1.28.0/commons-compress-1.28.0.jar \
  commons-io/commons-io/2.20.0/commons-io-2.20.0.jar \
  commons-codec/commons-codec/1.19.0/commons-codec-1.19.0.jar \
  org/apache/commons/commons-lang3/3.18.0/commons-lang3-3.18.0.jar \
  org/tukaani/xz/1.10/xz-1.10.jar \
  com/github/junrar/junrar/8.1.2/junrar-8.1.2.jar \
  org/slf4j/slf4j-api/2.0.17/slf4j-api-2.0.17.jar \
  net/lingala/zip4j/zip4j/2.12.0/zip4j-2.12.0.jar \
  com/hierynomus/smbj/0.14.0/smbj-0.14.0.jar \
  com/hierynomus/asn-one/0.6.0/asn-one-0.6.0.jar \
  net/engio/mbassador/1.3.0/mbassador-1.3.0.jar \
  org/bouncycastle/bcprov-jdk18on/1.79/bcprov-jdk18on-1.79.jar
do
  jar="$libs/${path##*/}"
  if [ ! -s "$jar" ]; then
    curl -fsSL --retry 5 --retry-delay 3 -o "$jar.part" "${MAVEN_REPO:-https://repo1.maven.org/maven2}/$path"
    mv "$jar.part" "$jar"
  fi
done
