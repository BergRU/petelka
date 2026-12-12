# Сборка

## Что нужно

- Linux или WSL (Ubuntu) с `rsync`, `curl` и `unzip`;
- JDK 17 (`openjdk-17-jdk-headless`), по умолчанию путь `/usr/lib/jvm/java-17-openjdk-amd64`,
  свой путь задаётся в `PETELKA_JAVA_HOME`;
- Android SDK: `platforms;android-36`, `build-tools;35.0.0`, `platform-tools`.
  По умолчанию SDK ищется в `~/android-sdk`, свой путь задаётся в `ANDROID_HOME`.

Как поставить SDK без Android Studio:

```bash
mkdir -p ~/android-sdk/cmdline-tools && cd /tmp
curl -fLO https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
unzip -q commandlinetools-linux-*_latest.zip -d ~/android-sdk/cmdline-tools
mv ~/android-sdk/cmdline-tools/cmdline-tools ~/android-sdk/cmdline-tools/latest
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
yes | ~/android-sdk/cmdline-tools/latest/bin/sdkmanager --licenses
~/android-sdk/cmdline-tools/latest/bin/sdkmanager "platform-tools" "platforms;android-36" "build-tools;35.0.0"
```

## Сборка

```bash
bash tools/build.sh                  # тесты движка + отладочный APK
bash tools/build.sh test             # только тесты движка
```

Скрипт копирует исходники в `~/.cache/petelka-build`, потому что Gradle очень медленно
работает с папками Windows (`/mnt/c`). Там же он собирает проект и кладёт APK в `out/`.

Версия Gradle закреплена в `gradle/wrapper/gradle-wrapper.properties` вместе с контрольной суммой.

## Подпись

Отладочный APK (`bash tools/build.sh`) подписывается отладочным ключом — только для проверки.

Выпускной APK для раздачи:

```bash
bash tools/build.sh assembleRelease      # out/petelka-<версия>-release.apk
```

Он подписывается постоянным ключом, который лежит **вне репозитория**, в папке `petelka-keys` рядом
с папкой проекта (`petelka-release.jks` и `signing.properties` с паролем); другой путь — через
переменную `PETELKA_SIGNING`. Без этого файла выпускная сборка останавливается. Ключ нельзя терять
и выкладывать: без него обновления не встанут поверх установленного приложения.

Отладочная и выпускная сборки подписаны разными ключами: чтобы поставить выпускную поверх
отладочной, отладочную сначала нужно удалить.
