#!/usr/bin/env bash
# Google Play 배포판 AAB를 Gradle 없이 Android SDK 도구로 직접 만든다.
# 사용법: bash build-aab.sh   → 결과물: MITER-Control-play.aab (업로드 키 play-upload.jks로 서명)
#
# GitHub 배포판(build.sh)과 다른 점
#   - 앱 자체 업데이트(GitHub에서 APK 받아 설치) 코드·권한 제거: src/github 대신 src/play 사용
#     (INTERNET, REQUEST_INSTALL_PACKAGES, UPDATE_PACKAGES_WITHOUT_USER_ACTION, UpdateReceiver 제거)
#   - targetSdk 36 (Play 요구사항: 2026-08-31부터 신규 앱·업데이트는 API 36 이상)
#   - 테스트용 TestListActivity를 외부에서 못 열게(exported=false)
#   - 패키지명 com.miter.control (GitHub판은 com.easyswipe.app). 자바 코드 패키지는 그대로 com.easyswipe.app
# 버전(versionCode/versionName)은 app/build.gradle 값을 쓴다.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
APP_ID="com.miter.control"   # Play판 패키지명 (Play 등록 후 변경 불가). app/build.gradle의 play applicationId와 같게
TOOLS="$(cygpath -m "${ANDROID_TOOLS:-$HOME/android-tools}")"
SDK="$TOOLS/sdk"
BT="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-36/android.jar"
BUNDLETOOL="$TOOLS/bundletool-all.jar"
export JAVA_HOME="$TOOLS/jdk"
export PATH="$(cygpath -u "$JAVA_HOME/bin"):$PATH"

[ -f "$JAR" ] || { echo "android-36 플랫폼이 없어요: sdkmanager \"platforms;android-36\""; exit 1; }
[ -f "$BUNDLETOOL" ] || { echo "bundletool이 없어요: $BUNDLETOOL (github.com/google/bundletool/releases 의 bundletool-all-*.jar)"; exit 1; }

VCODE="$(sed -n 's/^ *versionCode \([0-9]*\).*/\1/p' "$ROOT/app/build.gradle")"
VNAME="$(sed -n "s/^ *versionName '\(.*\)'.*/\1/p" "$ROOT/app/build.gradle")"
[ -n "$VCODE" ] && [ -n "$VNAME" ] || { echo "app/build.gradle에서 버전을 못 읽었어요"; exit 1; }

PROPS="$ROOT/app/keystore.properties"
prop() { [ -f "$PROPS" ] && sed -n "s/^$1=//p" "$PROPS" | tr -d '\r'; }
export PLAY_KS_PASS="${PLAY_KS_PASS:-$(prop playStorePassword)}"
PLAY_ALIAS="$(prop playKeyAlias)"; PLAY_ALIAS="${PLAY_ALIAS:-upload}"
[ -n "$PLAY_KS_PASS" ] || { echo "업로드 키 비밀번호가 없어요: app/keystore.properties 의 playStorePassword"; exit 1; }

W="$TOOLS/build-work-play"   # 한글/공백 없는 경로에서 작업
rm -rf "$W" && mkdir -p "$W/gen" "$W/classes" "$W/dex" "$W/module"
cp -r "$ROOT/app/src/main" "$W/src"
cp -r "$ROOT/app/src/play/java" "$W/src-play"
cp "$ROOT/app/play-upload.jks" "$W/key.jks"

# 1) 매니페스트: 패키지명 넣고, 자체 업데이트용 권한·리시버 빼고, 테스트 화면 비공개
python - "$W/src/AndroidManifest.xml" "$W/AndroidManifest.xml" "$APP_ID" <<'PY'
import re, sys
s = open(sys.argv[1], encoding="utf-8").read()
s = s.replace('<manifest xmlns:android="http://schemas.android.com/apk/res/android">',
              '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.easyswipe.app">', 1)
for p in ("INTERNET", "REQUEST_INSTALL_PACKAGES", "UPDATE_PACKAGES_WITHOUT_USER_ACTION"):
    s = re.sub(r'(?:[ \t]*<!--[^>]*-->\s*\n)?[ \t]*<uses-permission android:name="android\.permission\.%s" />\n' % p, '', s)
s = re.sub(r'(?:[ \t]*<!--[^>]*-->\s*\n)?[ \t]*<receiver\s+android:name="\.UpdateReceiver".*?</receiver>\n', '', s, flags=re.S)
s = re.sub(r'(android:name="\.TestListActivity"\s+android:exported=)"true"', r'\1"false"', s)
s = s.replace('android:authorities="com.easyswipe.app.logs"', 'android:authorities="%s.logs"' % sys.argv[3])
if '%s.logs"' % sys.argv[3] not in s: sys.exit("매니페스트 정리 실패: 로그 공유 주소")
bad = [w for w in ("INTERNET", "INSTALL_PACKAGES", "UPDATE_PACKAGES", "UpdateReceiver") if w in s]
if bad: sys.exit("매니페스트 정리 실패: " + ", ".join(bad))
open(sys.argv[2], "w", encoding="utf-8").write(s)
PY

# 2) 리소스 컴파일 → AAB용(proto) 형식으로 링크
"$BT/aapt2.exe" compile --dir "$W/src/res" -o "$W/res.zip"
"$BT/aapt2.exe" link --proto-format -I "$JAR" --manifest "$W/AndroidManifest.xml" \
    --min-sdk-version 26 --target-sdk-version 36 \
    --rename-manifest-package "$APP_ID" \
    --version-code "$VCODE" --version-name "$VNAME" \
    --java "$W/gen" -o "$W/base.apk" "$W/res.zip"

# 3) 자바 컴파일 (main + play. src/github의 업데이트 코드는 넣지 않음)
find "$W/src/java" "$W/src-play" "$W/gen" -name '*.java' > "$W/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -nowarn -Xlint:-options \
    -classpath "$JAR" -d "$W/classes" @"$W/sources.txt"

# 4) dex 변환
find "$W/classes" -name '*.class' > "$W/classes.txt"
"$BT/d8.bat" --release --min-api 26 --lib "$JAR" --output "$W/dex" @"$W/classes.txt"

# 5) base 모듈 zip 구성 (manifest/, dex/, res/, resources.pb)
(cd "$W/module" && "$JAVA_HOME/bin/jar" xf "$W/base.apk")
mkdir -p "$W/module/manifest" "$W/module/dex"
mv "$W/module/AndroidManifest.xml" "$W/module/manifest/"
cp "$W/dex/classes.dex" "$W/module/dex/"
rm -rf "$W/module/META-INF"
(cd "$W/module" && "$JAVA_HOME/bin/jar" cfM "$W/base.zip" .)

# 6) AAB 만들기 → 검사 → 업로드 키로 서명
java -jar "$BUNDLETOOL" build-bundle --modules="$W/base.zip" --output="$W/app.aab" --overwrite
java -jar "$BUNDLETOOL" validate --bundle="$W/app.aab" > /dev/null
jarsigner -keystore "$W/key.jks" -storepass:env PLAY_KS_PASS -keypass:env PLAY_KS_PASS \
    -sigalg SHA256withRSA -digestalg SHA-256 "$W/app.aab" "$PLAY_ALIAS" > /dev/null
jarsigner -verify "$W/app.aab" > /dev/null
cp "$W/app.aab" "$ROOT/MITER-Control-play.aab"
echo "완료: $ROOT/MITER-Control-play.aab ($APP_ID, v$VNAME, versionCode $VCODE, targetSdk 36)"
