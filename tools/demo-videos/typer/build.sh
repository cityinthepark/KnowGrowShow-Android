#!/bin/bash
# Builds and installs the typing helper. usage: build.sh OUT_DIR
set -eu
S=${ANDROID_HOME:-$HOME/Library/Android/sdk}
export JAVA_HOME=${JAVA_HOME:-"/Applications/Android Studio.app/Contents/jbr/Contents/Home"}
export PATH="$JAVA_HOME/bin:$PATH"
BT=$(ls -d $S/build-tools/* | sort -V | tail -1)
JAR=$(ls -d $S/platforms/android-* | sort -V | tail -1)/android.jar
H=$(cd "$(dirname "$0")" && pwd); O=$1; mkdir -p "$O/classes"
javac -nowarn -source 11 -target 11 -classpath "$JAR" -d "$O/classes" "$H/src/Typer.java"
"$BT/d8" --lib "$JAR" --min-api 26 --output "$O" "$O"/classes/demo/typer/*.class
"$BT/aapt2" link -o "$O/typer.apk" --manifest "$H/AndroidManifest.xml" -I "$JAR"
(cd "$O" && zip -q typer.apk classes.dex)
[ -f "$O/debug.keystore" ] || keytool -genkeypair -keystore "$O/debug.keystore" -storepass android -keypass android -alias k -keyalg RSA -validity 30 -dname CN=demo
"$BT/zipalign" -f 4 "$O/typer.apk" "$O/typer-aligned.apk"
"$BT/apksigner" sign --ks "$O/debug.keystore" --ks-pass pass:android --out "$O/typer-signed.apk" "$O/typer-aligned.apk"
"$S/platform-tools/adb" -s ${ANDROID_SERIAL:-emulator-5580} install -r -t "$O/typer-signed.apk"
