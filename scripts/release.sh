#!/usr/bin/env bash
# release.sh — выпуск новой версии «Приёмки».
#
# Использование:
#   ./scripts/release.sh 1.0.0
#
# Что делает:
#   1. Бампит versionName/versionCode в app/build.gradle.kts
#   2. Коммитит и тегает (v1.0.0)
#   3. Пушит main + тег
#   4. Собирает debug APK
#   5. Создаёт GitHub Release с APK как ассетом "priemka.apk"
#      → приложение при запуске увидит новый релиз и предложит обновиться.
#
# Требования: JDK 17, Android SDK, git с доступом к origin, gh CLI.

set -euo pipefail

VERSION="${1:-}"
if [[ -z "$VERSION" ]]; then
    echo "❌ Укажите версию: ./scripts/release.sh 1.0.0"
    exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

echo "==> Релиз «Приёмка» v$VERSION"

MAJOR="$(echo "$VERSION" | cut -d. -f1)"
MINOR="$(echo "$VERSION" | cut -d. -f2)"
PATCH="$(echo "$VERSION" | cut -d. -f3)"
CODE=$(( MAJOR * 10000 + MINOR * 100 + PATCH ))

GRADLE="$ROOT/app/build.gradle.kts"
python - "$GRADLE" "$CODE" "$VERSION" <<'PY'
import re
import sys

path, code, version = sys.argv[1], sys.argv[2], sys.argv[3]
text = open(path, encoding="utf-8").read()
text = re.sub(r"versionCode = \d+", "versionCode = " + code, text)
text = re.sub(r'versionName = "[^"]+"', 'versionName = "' + version + '"', text)
open(path, "w", encoding="utf-8").write(text)
PY
echo "✓ versionName=$VERSION versionCode=$CODE"

git add -A
git commit -m "🔖 Release v$VERSION" || echo "(нечего коммитить)"
git tag "v$VERSION"
git push origin main
git push origin "v$VERSION"
echo "✓ Запушено v$VERSION"

export JAVA_HOME="${JAVA_HOME:-}"
export ANDROID_HOME="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"

echo "==> Сборка APK..."
./gradlew.bat :app:assembleDebug --no-daemon -q
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
[[ -f "$APK" ]] || { echo "❌ APK не собрался"; exit 1; }

# GitHub берёт имя ассета из имени файла, а приложение ждёт priemka.apk.
UPLOAD="$ROOT/build/priemka.apk"
cp "$APK" "$UPLOAD"
echo "✓ APK готов: $(du -h "$APK" | cut -f1)"

echo "==> Публикация GitHub Release..."
gh release create "v$VERSION" "$UPLOAD" \
    --title "Приёмка v$VERSION" \
    --notes "Релиз v$VERSION. Обновление доступно из приложения."

echo ""
echo "🎉 Готово! v$VERSION опубликован."
echo "   Приложение при запуске увидит обновление и предложит установить."
