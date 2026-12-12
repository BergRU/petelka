#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Сборка «Петельки» (Linux или WSL).
#   bash tools/build.sh                 — тесты движка + отладочный APK
#   bash tools/build.sh test            — только тесты движка
#   bash tools/build.sh assembleRelease — тесты + выпускной APK (нужна подпись, см. docs/BUILD.md)
# Gradle очень медленно работает с папками Windows (/mnt/c), поэтому исходники
# копируются в домашнюю папку WSL и собираются там; готовый APK кладётся в out/.
set -euo pipefail

SRC="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${PETELKA_BUILD_DIR:-$HOME/.cache/petelka-build}"
export JAVA_HOME="${PETELKA_JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
TASK="${1:-assembleDebug}"
# PETELKA_GRADLE_FLAGS="--no-daemon" — для параллельных сборок (без висящих в памяти демонов)
GFLAGS="${PETELKA_GRADLE_FLAGS:-}"

[ -d "$JAVA_HOME" ] || { echo "нет JDK 17 в $JAVA_HOME (PETELKA_JAVA_HOME — свой путь)" >&2; exit 1; }

# Выпускная сборка подписывается постоянным ключом, который лежит вне репозитория
# (по умолчанию ../petelka-keys/signing.properties рядом с папкой проекта).
if [[ "$TASK" == *Release* ]]; then
  export PETELKA_SIGNING="${PETELKA_SIGNING:-$(cd "$SRC/.." && pwd)/petelka-keys/signing.properties}"
  [ -f "$PETELKA_SIGNING" ] || { echo "нет файла подписи $PETELKA_SIGNING (см. docs/BUILD.md)" >&2; exit 1; }
fi

mkdir -p "$WORK"
rsync -a --delete \
  --exclude '.git/' --exclude 'build/' --exclude '.gradle/' --exclude '.kotlin/' \
  --exclude 'out/' --exclude 'local.properties' \
  "$SRC/" "$WORK/"
cd "$WORK"
chmod +x gradlew

# Не больше PETELKA_BUILD_SLOTS сборок одновременно (по умолчанию 3): память WSL ограничена,
# а над проектом могут работать сразу несколько помощников. Слот освобождается при выходе.
SLOTS="${PETELKA_BUILD_SLOTS:-3}"
acquire_slot() {
  local waited=0
  while true; do
    for i in $(seq 1 "$SLOTS"); do
      exec {LOCKFD}>"/tmp/petelka-build-slot-$i.lock"
      if flock -n "$LOCKFD"; then return 0; fi
      exec {LOCKFD}>&-
    done
    [ "$waited" = 0 ] && echo "жду свободного слота сборки ($SLOTS заняты)…"
    waited=1
    sleep 5
  done
}
acquire_slot

if [ "$TASK" = "test" ]; then
  ./gradlew --console=plain $GFLAGS :engine:test
  exit 0
fi

[ -d "$ANDROID_HOME/platforms" ] || { echo "нет Android SDK в $ANDROID_HOME" >&2; exit 1; }
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew --console=plain $GFLAGS :engine:test ":app:$TASK"

mkdir -p "$SRC/out"
VN="$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts)"
for apk in app/build/outputs/apk/*/*.apk; do
  kind="$(basename "$(dirname "$apk")")"
  cp "$apk" "$SRC/out/petelka-$VN-$kind.apk"
done
ls -l "$SRC/out"
