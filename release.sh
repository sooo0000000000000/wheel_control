#!/usr/bin/env bash
# 새 버전을 GitHub 릴리스로 배포한다.
#   1) build.sh 와 app/build.gradle 의 버전(version-code, version-name)을 올린다
#   2) release-notes/v<버전>.md 에 주요 업데이트 내용을 쓴다
#   3) bash release.sh  → 빌드 → 커밋·푸시 → 릴리스 생성 → APK 첨부
# 앱은 하루 한 번 최신 릴리스를 확인해서, 버전이 더 높으면 노트 내용과 함께 업데이트를 알려 준다.
set -euo pipefail
cd "$(dirname "$0")"
REPO="sooo0000000000000/wheel_control"

VER="$(grep -o -- '--version-name [0-9.]*' build.sh | awk '{print $2}')"
TAG="v$VER"
NOTES="release-notes/$TAG.md"
[ -f "$NOTES" ] || { echo "릴리스 노트가 없어요: $NOTES"; exit 1; }

bash build.sh
APK="EasySwipe-$TAG.apk"
cp EasySwipe.apk "$APK"

git add -A
git commit -m "Release $TAG" || true
git push origin HEAD:main

# GitHub 토큰: 이 PC의 git 로그인 정보를 그대로 쓴다
TOKEN="$(printf 'protocol=https\nhost=github.com\n\n' | git credential fill | sed -n 's/^password=//p')"
[ -n "$TOKEN" ] || { echo "GitHub 로그인 정보를 찾지 못했어요"; exit 1; }
H=(-H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github+json")

# 요청 내용(JSON)은 파일로 만들어 보낸다: 한글이 명령줄을 거치면 깨져서 GitHub가 읽지 못한다(v3.9 배포 때 실패)
python -c 'import json,sys;open(sys.argv[3],"w",encoding="utf-8").write(json.dumps({"tag_name":sys.argv[2],"target_commitish":"main","name":"MITER Control "+sys.argv[2][1:],"body":open(sys.argv[1],encoding="utf-8").read()}))' "$NOTES" "$TAG" rel.json
REL="$(curl -s "${H[@]}" -X POST "https://api.github.com/repos/$REPO/releases" --data-binary @rel.json)"
rm -f rel.json
ID="$(echo "$REL" | grep -o '"id": *[0-9]*' | head -1 | grep -o '[0-9]*')"
[ -n "$ID" ] || { echo "릴리스를 만들지 못했어요: $REL"; exit 1; }

curl -s "${H[@]}" -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary @"$APK" "https://uploads.github.com/repos/$REPO/releases/$ID/assets?name=$APK" > /dev/null
# 이름이 고정된 사본도 올린다 → 항상 최신 버전을 받는 고정 링크:
#   https://github.com/$REPO/releases/latest/download/EasySwipe.apk
curl -s "${H[@]}" -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary @"$APK" "https://uploads.github.com/repos/$REPO/releases/$ID/assets?name=EasySwipe.apk" > /dev/null
rm -f "$APK"
echo "배포 완료: https://github.com/$REPO/releases/tag/$TAG"
