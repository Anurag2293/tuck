#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}
bt="$sdk/build-tools/35.0.0"
jar="$sdk/platforms/android-35/android.jar"
if [[ -d /opt/homebrew/opt/openjdk@21 ]]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@21
  export PATH="$JAVA_HOME/bin:$PATH"
fi
if [[ ${1:-} != test ]]; then
  export ANDROID_HOME="$sdk"
  (cd android && gradle -q :app:assembleDebug)
  echo android/app/build/outputs/apk/debug/app-debug.apk
  exit
fi
out=build/test
sources=(src/*.java tests/*.java "$out/gen/dev/anurag/tuck/R.java")
rm -rf "$out/classes" "$out/dex" "$out/gen"
mkdir -p "$out/classes" "$out/dex" "$out/gen"
"$bt/aapt2" compile --dir res -o "$out/resources.zip"
"$bt/aapt2" link -I "$jar" --manifest tests/AndroidManifest.xml --min-sdk-version 30 --target-sdk-version 35 --custom-package dev.anurag.tuck --java "$out/gen" -o "$out/base.apk" "$out/resources.zip"
javac --release 17 -classpath "$jar" -d "$out/classes" "${sources[@]}"
"$bt/d8" --release --min-api 30 --lib "$jar" --output "$out/dex" "$out"/classes/dev/anurag/tuck/*.class
zip -qj "$out/base.apk" "$out/dex/classes.dex"
"$bt/zipalign" -f 4 "$out/base.apk" "$out/aligned.apk"
key="$HOME/.android/tuck-debug.jks"
if [[ ! -f "$key" ]]; then
  mkdir -p "$HOME/.android"
  (umask 077; keytool -genkeypair -keystore "$key" -alias tuck -keyalg RSA -keysize 2048 -validity 10000 -dname CN=TuckDebug -storepass android -keypass android)
fi
"$bt/apksigner" sign --ks "$key" --ks-pass pass:android --out "$out/tuck.apk" "$out/aligned.apk"
"$bt/apksigner" verify "$out/tuck.apk"
echo "$out/tuck.apk"
