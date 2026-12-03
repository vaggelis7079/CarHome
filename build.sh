#!/bin/bash
set -e
cd /home/claude/carhome
T=/tmp/claude-0/tools; AAPT=$T/package/bin/x64/linux/aapt2; JAR=$T/plat/android30.jar
D2J=$T/d2j/dex-tools-v2.4
rm -rf build && mkdir -p build/res build/classes build/gen
$AAPT compile --dir res -o build/res/
$AAPT link -o build/base.apk -I $JAR --manifest AndroidManifest.xml -R build/res/*.flat --java build/gen --auto-add-overlay -A assets
javac -nowarn -Xlint:none -source 8 -target 8 -bootclasspath $JAR -cp $JAR -d build/classes $(find src build/gen -name '*.java') 2>&1 | grep -v -e JAVA_TOOL -e "warning: \[options\]" -e "^[0-9] warning" || true
(cd build/classes && jar cf ../classes.jar .)
bash $D2J/d2j-jar2dex.sh -f -o build/classes.dex build/classes.jar 2>&1 | grep -v JAVA_TOOL || true
cp build/base.apk build/unsigned.apk
(cd build && zip -q -j unsigned.apk classes.dex)
[ -f keystore.jks ] || keytool -genkeypair -keystore keystore.jks -storepass keeper123 -keypass keeper123 -alias keeper -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Vaggelis, O=CarHome, C=GR" 2>&1 | grep -v JAVA_TOOL || true
cp build/unsigned.apk build/CarHome.apk
jarsigner -sigalg SHA256withRSA -digestalg SHA-256 -keystore keystore.jks -storepass keeper123 build/CarHome.apk keeper 2>&1 | grep -v JAVA_TOOL || true
ls -la build/CarHome.apk
