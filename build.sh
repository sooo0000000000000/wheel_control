#!/usr/bin/env bash
# Gradle 없이 Android SDK 도구로 직접 APK를 빌드한다.
# 사용법: bash build.sh   → 결과물: EasySwipe.apk
set -euo pipefail

TOOLS="$(cygpath -m "${ANDROID_TOOLS:-$HOME/android-tools}")"   # 윈도우 도구용 C:/... 형식
SDK="$TOOLS/sdk"
BT="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-35/android.jar"
export JAVA_HOME="$TOOLS/jdk"
export PATH="$(cygpath -u "$JAVA_HOME/bin"):$PATH"

SRC="$(cd "$(dirname "$0")" && pwd)/app/src/main"
OUT_APK="$(cd "$(dirname "$0")" && pwd)/EasySwipe.apk"
KEYSTORE="$(cd "$(dirname "$0")" && pwd)/app/easyswipe.jks"
# 서명 키 비밀번호는 저장소에 올리지 않는 app/keystore.properties에서 읽는다(또는 환경변수 EASYSWIPE_KS_PASS)
PROPS="$(cd "$(dirname "$0")" && pwd)/app/keystore.properties"
export EASYSWIPE_KS_PASS="${EASYSWIPE_KS_PASS:-$( [ -f "$PROPS" ] && sed -n 's/^storePassword=//p' "$PROPS" | tr -d '\r' )}"
[ -n "$EASYSWIPE_KS_PASS" ] || { echo "서명 키 비밀번호가 없어요: app/keystore.properties 를 확인하세요"; exit 1; }
W="$TOOLS/build-work"   # 한글/공백 없는 경로에서 작업

rm -rf "$W" && mkdir -p "$W/gen" "$W/classes" "$W/dex"
cp -r "$SRC" "$W/src"
cp -r "$SRC/../github/java" "$W/src-github"   # GitHub 배포판 전용 코드(앱 자체 업데이트)
cp "$KEYSTORE" "$W/key.jks"
SRC="$W/src"
KEYSTORE="$W/key.jks"

# 1) 리소스 컴파일
"$BT/aapt2.exe" compile --dir "$SRC/res" -o "$W/res.zip"

# 2) 매니페스트에 패키지명/버전 넣어 링크
sed 's#<manifest xmlns:android="http://schemas.android.com/apk/res/android">#<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.easyswipe.app">#' \
    "$SRC/AndroidManifest.xml" > "$W/AndroidManifest.xml"
"$BT/aapt2.exe" link -I "$JAR" --manifest "$W/AndroidManifest.xml" \
    --min-sdk-version 26 --target-sdk-version 35 \
    --version-code 25 --version-name 3.12 \
    --java "$W/gen" -o "$W/base.apk" "$W/res.zip"

# 3) 자바 컴파일
# GitHub 배포판: 앱 자체 업데이트 코드(src/github)도 함께 넣는다 (Play 배포판은 Gradle bundlePlayRelease로)
find "$SRC/java" "$W/src-github" "$W/gen" -name '*.java' > "$W/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -nowarn -Xlint:-options \
    -classpath "$JAR" -d "$W/classes" @"$W/sources.txt"

# 4) dex 변환
find "$W/classes" -name '*.class' > "$W/classes.txt"
"$BT/d8.bat" --release --min-api 26 --lib "$JAR" --output "$W/dex" @"$W/classes.txt"

# 5) APK에 dex 추가 → 정렬 → 서명
cp "$W/base.apk" "$W/unsigned.apk"
(cd "$W/dex" && "$JAVA_HOME/bin/jar" uf "$W/unsigned.apk" classes.dex)
"$BT/zipalign.exe" -f -p 4 "$W/unsigned.apk" "$W/aligned.apk"
"$BT/apksigner.bat" sign --ks "$KEYSTORE" --ks-pass env:EASYSWIPE_KS_PASS --key-pass env:EASYSWIPE_KS_PASS \
    --ks-key-alias easyswipe --out "$W/EasySwipe.apk" "$W/aligned.apk"
"$BT/apksigner.bat" verify "$W/EasySwipe.apk"
cp "$W/EasySwipe.apk" "$OUT_APK"
echo "완료: $OUT_APK"
