#!/bin/sh
# Uso: tests/run.sh   (necesita JDK 17 o posterior y curl)
set -e
cd "$(dirname "$0")/.."
work=$(mktemp -d)
if [ -n "$JSON_JAR" ]; then cp "$JSON_JAR" "$work/json.jar"; else
  curl -sSfL -o "$work/json.jar" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
fi
for n in server client; do
  keytool -genkeypair -storetype PKCS12 -keystore "$work/$n.p12" -storepass android -keypass android \
    -alias k -keyalg RSA -keysize 2048 -validity 2 -dname "CN=$n" 2>/dev/null
done
javac -nowarn -d "$work/classes" -cp "$work/json.jar" app/src/main/java/com/bruno/tv/net/*.java tests/ProtocolTest.java
java -cp "$work/classes:$work/json.jar" com.bruno.tv.net.ProtocolTest "$work"
