#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
sdk="${ANDROID_HOME:?}"
ndk="${ANDROID_NDK:?}"
number="${BUILD_NUMBER:-1}"
tools="$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)"
platform="$sdk/platforms/android-35/android.jar"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
aurora="$root/third_party/aurora"
deps="$root/build/deps"
bridge="$root/build/android-arm64-aurora"
game="$root/build/android-arm64-game"
rmlui=f9b8c9e2935d5df2c7dff2c190d3968e99b0c3dc
common=(-G Ninja -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a
  -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_shared -DCMAKE_BUILD_TYPE=RelWithDebInfo)
command -v ccache > /dev/null && common+=(-DCMAKE_C_COMPILER_LAUNCHER=ccache -DCMAKE_CXX_COMPILER_LAUNCHER=ccache)

if [ ! -d "$aurora/.git" ]; then
  git clone -q --filter=blob:none https://github.com/encounter/aurora "$aurora"
  git -C "$aurora" checkout -q 514339438178ef2bed1b14e5149d90ece0c6e0cc
  git -C "$aurora" -c user.name=build -c user.email=build@localhost am -q "$root/aurora-bridge/aurora-sms.patch"
  git -C "$aurora" apply "$root/aurora-bridge/aurora-ohana.patch"
fi
if [ ! -d "$deps/rmlui-src" ]; then
  mkdir -p "$deps/rmlui-src"
  curl -fsSL --retry 5 "https://github.com/mikke89/RmlUi/archive/$rmlui.tar.gz" | tar xz --strip-components=1 -C "$deps/rmlui-src"
fi

cmake -S "$root/aurora-bridge" -B "$bridge" "${common[@]}" -DSMS_AURORA_DEPS="$deps"
cmake --build "$bridge" --target sms_aurora -- -k 0
mkdir -p "$game"
curl -fsSL --retry 5 -o "$game/release.apk" "https://github.com/zeranemesis/sms-port/releases/download/cubeshelf-v0.4.0-rc.2/Sunshine-Aurora-arm64-v8a.apk"
echo "793f25d58e56c401733e00228dd1b6d4cc70cc63b1a2fb93da3ab23c5fb2ebdc  $game/release.apk" | sha256sum -c
unzip -qo "$game/release.apk" 'lib/arm64-v8a/libsms.so' 'assets/*' -d "$game"
python3 "$root/tools/mobile/patch-game.py" "$game/lib/arm64-v8a/libsms.so"

stage="$root/build/apk"
rm -rf "$stage"
mkdir -p "$stage/classes" "$stage/lib/arm64-v8a" "$stage/assets"
cp -r "$game/assets/." "$stage/assets/"
python3 - "$stage/lib/arm64-v8a" "$bin/llvm-readelf" "$game/lib/arm64-v8a/libsms.so" "$ndk/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$bridge" <<'P'
import pathlib, re, shutil, subprocess, sys
out, readelf, entry, runtime, bridge = sys.argv[1:]
system = {'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so', 'libz.so', 'libEGL.so', 'libGLESv1_CM.so', 'libGLESv2.so',
          'libGLESv3.so', 'libvulkan.so', 'libOpenSLES.so', 'libaaudio.so', 'libjnigraphics.so', 'libnativewindow.so'}
found = {path.name: path for path in map(pathlib.Path, [entry, runtime])}
for path in pathlib.Path(bridge).rglob('*.so'):
    found.setdefault(path.name, path)
done, pending = set(), [pathlib.Path(entry).name]
while pending:
    name = pending.pop()
    if name in done or name in system:
        continue
    if name not in found:
        sys.exit('missing library ' + name)
    done.add(name)
    shutil.copy2(found[name].resolve(), pathlib.Path(out, name))
    text = subprocess.check_output([readelf, '-d', str(found[name])], text=True)
    pending += re.findall(r'\(NEEDED\).*?\[(.*?)\]', text)
print(len(done), 'libraries:', ' '.join(sorted(done)))
P
for library in "$stage"/lib/arm64-v8a/*.so; do "$bin/llvm-nm" -D --defined-only "$library"; done | awk '{print $NF}' | sed 's/@.*//' | sort -u > "$game/provided.txt"
"$bin/llvm-nm" -D --undefined-only "$game/lib/arm64-v8a/libsms.so" | awk '{print $NF}' | sed 's/@.*//' | grep -E '^(sab_|SDL_|_ZN.*Rml)' | sort -u > "$game/required.txt"
if ! missing="$(comm -23 "$game/required.txt" "$game/provided.txt")" || [ -n "$missing" ]; then echo "missing symbols: $missing" >&2; exit 1; fi
mkdir -p "$root/build/symbols"
cp "$stage"/lib/arm64-v8a/libsms_aurora.so "$root/build/symbols/"
"$bin/llvm-nm" -n -C "$root/build/symbols/libsms_aurora.so" | grep -E " [tTwW] " | grep -E "aurora::|sab_|dawn::native|onCrash" | cut -c9-120 | gzip -9 | base64 -w 4000 | sed "s/^/SYMBOLS /"
"$bin/llvm-strip" --strip-debug "$stage"/lib/arm64-v8a/*.so
"$bin/aarch64-linux-android28-clang++" -std=c++17 -O3 -w -fvisibility=hidden -shared -static-libstdc++ -Wl,-z,max-page-size=16384 \
  -o "$stage/lib/arm64-v8a/libtexpack.so" "$root"/tools/mobile/texpack/{jni,shrink,bc7enc}.cpp
"$bin/aarch64-linux-android28-clang++" -std=c++17 -O2 -Wall -fvisibility=hidden -shared -static-libstdc++ -Wl,-z,max-page-size=16384 \
  -o "$stage/lib/arm64-v8a/libohana.so" "$root/tools/mobile/ohana/hooks.cpp" -llog
"$bin/llvm-strip" "$stage/lib/arm64-v8a/libtexpack.so" "$stage/lib/arm64-v8a/libohana.so"
for library in "$stage"/lib/arm64-v8a/*.so; do "$bin/llvm-nm" -D --defined-only "$library"; done | awk '{print $NF}' | sed 's/@.*//' | sort -u > "$game/provided.txt"
python3 "$root/tools/mobile/check-natives.py" "$game/provided.txt" "$root"/tools/mobile/android/org/smsunified/mobile/*.java
maven=https://repo1.maven.org/maven2
curl -fsSL --retry 5 -o "$deps/compress.jar" "$maven/org/apache/commons/commons-compress/1.21/commons-compress-1.21.jar"
curl -fsSL --retry 5 -o "$deps/xz.jar" "$maven/org/tukaani/xz/1.9/xz-1.9.jar"
sha256sum "$deps/compress.jar" "$deps/xz.jar"
javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options -classpath "$deps/compress.jar:$deps/xz.jar" -bootclasspath "$tools/core-lambda-stubs.jar:$platform" -d "$stage/classes" \
  "$bridge"/_deps/sdl-src/android-project/app/src/main/java/org/libsdl/app/*.java $(find "$root/tools/mobile/android" -name '*.java')
"$tools/d8" --min-api 28 --lib "$platform" --output "$stage" $(find "$stage/classes" -name '*.class') "$deps/compress.jar" "$deps/xz.jar"
sed -e 's/package="org.smsunified.aurora"/package="fr.ohana.soleil"/' -e "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"$number\"/" \
  -e "s/android:versionName=\"[^\"]*\"/android:versionName=\"1.$number\"/" -e '/android.hardware.vulkan.level/d' -e 's/android:label="Sunshine Aurora"/android:label="Ohana Sunshine"/' \
  "$root/tools/mobile/game-app/AndroidManifest.xml" > "$stage/AndroidManifest.xml"
"$tools/aapt2" compile --dir "$root/tools/mobile/res" -o "$stage/res.zip"
"$tools/aapt2" link -o "$stage/base.apk" -I "$platform" --manifest "$stage/AndroidManifest.xml" -A "$stage/assets" "$stage/res.zip"
(cd "$stage" && zip -q -r base.apk lib classes.dex)
"$tools/zipalign" -f -P 16 4 "$stage/base.apk" "$stage/aligned.apk"
"$tools/apksigner" sign --ks "$root/tools/mobile/debug.keystore" --ks-pass pass:android --out "$root/build/ohana-sunshine.apk" "$stage/aligned.apk"
"$tools/apksigner" verify "$root/build/ohana-sunshine.apk"
"$tools/aapt2" dump badging "$root/build/ohana-sunshine.apk" | head -5
ls -la "$root/build/ohana-sunshine.apk"
