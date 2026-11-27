#!/usr/bin/env bash
set -euo pipefail
project_dir="$(cd "$(dirname "$0")" && pwd)"
build_dir="${BUILD_DIR:-$project_dir/build}"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${sdk:?Set ANDROID_SDK_ROOT to your Android SDK directory}"
tools_dir="$sdk/build-tools/${BUILD_TOOLS:-35.0.1}"
platform="$sdk/platforms/android-${COMPILE_SDK:-35}/android.jar"
mkdir -p "$build_dir/classes" "$build_dir/dex"
src="$project_dir/app/src/main"
"$tools_dir/aapt2" link -I "$platform" --manifest "$src/AndroidManifest.xml" -A "$src/assets" --min-sdk-version 26 --target-sdk-version 32 --version-code 1 --version-name 0.1 -o "$build_dir/resources.apk"
mapfile -t source_files < <(find "$src/java" -name '*.java' | sort)
javac --release 8 -encoding UTF-8 -classpath "$platform" -d "$build_dir/classes" "${source_files[@]}"
jar cf "$build_dir/classes.jar" -C "$build_dir/classes" .
"$tools_dir/d8" --lib "$platform" --min-api 26 --output "$build_dir/dex" "$build_dir/classes.jar"
cp "$build_dir/resources.apk" "$build_dir/unsigned.apk"
(cd "$build_dir/dex" && zip -q -u "$build_dir/unsigned.apk" classes.dex)
"$tools_dir/zipalign" -f 4 "$build_dir/unsigned.apk" "$build_dir/aligned.apk"
if [[ ! -e "$build_dir/debug.jks" ]]; then
    keytool -genkeypair -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 3650 -keystore "$build_dir/debug.jks" -storepass android -keypass android -dname "CN=Hologram Local Build" >/dev/null
fi
"$tools_dir/apksigner" sign --ks "$build_dir/debug.jks" --ks-pass pass:android --key-pass pass:android --out "$build_dir/chamber.apk" "$build_dir/aligned.apk"
"$tools_dir/apksigner" verify "$build_dir/chamber.apk"
