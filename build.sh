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
out=build/app
sources=(src/*.java "$out/gen/dev/anurag/tuck/R.java")
manifest=AndroidManifest.xml
if [[ ${1:-} == test ]]; then
  out=build/test
  sources=(src/*.java tests/*.java "$out/gen/dev/anurag/tuck/R.java")
  mkdir -p "$out"
  manifest="$out/AndroidManifest.xml"
  sed -e 's/package="dev.anurag.tuck"/package="dev.anurag.tuck.test"/' -e 's/dev.anurag.tuck.MainActivity/dev.anurag.tuck.Tests/' -e '/android.permission.INTERNET/d' -e 's|</application>|<activity android:name="dev.anurag.tuck.MainActivity" android:exported="true" android:windowSoftInputMode="adjustResize"/><provider android:name="dev.anurag.tuck.Probe" android:authorities="dev.anurag.tuck.test.probe" android:exported="false"/></application>|' AndroidManifest.xml > "$manifest"
fi
rm -rf "$out/classes" "$out/dex" "$out/gen"
mkdir -p "$out/classes" "$out/dex" "$out/gen"
"$bt/aapt2" compile --dir res -o "$out/resources.zip"
"$bt/aapt2" link -I "$jar" --manifest "$manifest" --min-sdk-version 30 --target-sdk-version 35 --version-code 5 --version-name 0.4.1 --custom-package dev.anurag.tuck --java "$out/gen" -o "$out/base.apk" "$out/resources.zip"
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
