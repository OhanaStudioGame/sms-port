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
cmake --build "$bridge" --target sms_aurora
cmake -S "$root" -B "$game" "${common[@]}" -DSMS_ANDROID_APP=ON -DSMS_ARCH=64 -DSMS_WITH_GX=ON -DSMS_GX_BACKEND=aurora \
  -DSMS_PARTYBOARD_UI=ON -DSMS_BUNDLE_DISC=OFF -DSMS_AURORA_BRIDGE_BUILD="$bridge"
cmake --build "$game" --target sms

stage="$root/build/apk"
rm -rf "$stage"
mkdir -p "$stage/classes" "$stage/lib/arm64-v8a" "$stage/assets/partyboard"
python3 - "$stage/lib/arm64-v8a" "$bin/llvm-readelf" "$game/libsms.so" "$ndk/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$bridge" <<'P'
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
mkdir -p "$root/build/symbols"
cp "$stage"/lib/arm64-v8a/lib{sms,sms_aurora}.so "$root/build/symbols/"
"$bin/llvm-strip" --strip-debug "$stage"/lib/arm64-v8a/*.so
find "$root/res/partyboard" -maxdepth 1 -type f ! -iname '*.otf' -exec cp {} "$stage/assets/partyboard/" \;
javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options -bootclasspath "$tools/core-lambda-stubs.jar:$platform" -d "$stage/classes" \
  "$bridge"/_deps/sdl-src/android-project/app/src/main/java/org/libsdl/app/*.java $(find "$root/tools/mobile/android" -name '*.java')
"$tools/d8" --min-api 28 --lib "$platform" --output "$stage" $(find "$stage/classes" -name '*.class')
sed -e 's/package="org.smsunified.aurora"/package="fr.ohana.soleil"/' -e "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"$number\"/" \
  -e "s/android:versionName=\"[^\"]*\"/android:versionName=\"1.$number\"/" -e 's/android:label="Sunshine Aurora"/android:label="Ohana Soleil"/' \
  "$root/tools/mobile/game-app/AndroidManifest.xml" > "$stage/AndroidManifest.xml"
"$tools/aapt2" link -o "$stage/base.apk" -I "$platform" --manifest "$stage/AndroidManifest.xml" -A "$stage/assets"
(cd "$stage" && zip -q -r base.apk lib classes.dex)
"$tools/zipalign" -f -P 16 4 "$stage/base.apk" "$stage/aligned.apk"
"$tools/apksigner" sign --ks "$root/tools/mobile/debug.keystore" --ks-pass pass:android --out "$root/build/ohana-soleil.apk" "$stage/aligned.apk"
"$tools/apksigner" verify "$root/build/ohana-soleil.apk"
"$tools/aapt2" dump badging "$root/build/ohana-soleil.apk" | head -5
ls -la "$root/build/ohana-soleil.apk"
