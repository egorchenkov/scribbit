# Сборка на сервере (Oracle ARM64, Ubuntu 24.04)

Окружение (ставилось 29.09.2026):
- `openjdk-17-jdk-headless` (apt), Android SDK в `~/android-sdk` (platform 35, build-tools 35).
- aapt2 от Google есть только под x86_64, поэтому в `~/.gradle/gradle.properties`:
  `android.aapt2FromMavenOverride=/absolute/path/to/android-sdk/arm64-tools/build-tools/aapt2`
  (укажите свой абсолютный путь, статическая aarch64-сборка из github.com/lzhiyong/android-sdk-tools 35.0.2).
- Кэш: `~/dev/.cache/` — gradle, sherpa-onnx (jniLibs, kotlin-api, linux-aarch64 JNI, тестовые модели).

Сборка:
```bash
export ANDROID_HOME=~/android-sdk
./gradlew assembleRelease      # app/build/outputs/apk/release/app-release.apk → dist/Scribbit-X.Y.Z.apk
```
Подпись: `keystore/release.jks` + `keystore/signing.properties` (вне git, 0600).
**Ключ не терять** — без него обновление поверх установленной версии невозможно
(придётся удалять приложение). APK ~17 МБ: `.so` сжаты (`useLegacyPackaging = true`),
чтобы влезать в лимит Telegram 20 МБ.

Проверка ядра без телефона (тот же Kotlin-код Pipeline/Configs/Formatter/Resampler на JVM):
```bash
export SHERPA_JNI=~/dev/.cache/sherpa/linuxjni/sherpa-onnx-v1.13.8-linux-aarch64-jni/lib
./gradlew -p tools/jvm-check -q run --args="$HOME/dev/.cache/sherpa/m gigaam /path/audio.ogg diar"
# модели: gigaam | gml | whisper:ru ; четвёртый аргумент diar[:N[:окно_с[:порог]]] — разделение говорящих
# (окно — длина куска диаризации, по умолчанию 600 с; порог сшивки говорящих между окнами 0.5)
```

Грабли:
- `-Xlambdas=class` обязателен: JNI sherpa-onnx ищет у колбэка прогресса диаризации
  `invoke(IIJ)Ljava/lang/Integer;`, которого нет у invokedynamic-лямбд Kotlin 2 → NoSuchMethodError.
- Без минификации: JNI читает поля Kotlin-классов конфигов по именам.

## Стенд качества разделения говорящих (AMI)
Открытые записи совещаний AMI (CC BY 4.0, 4 участника, эталонная разметка) — **вне git**, в `~/dev/.cache/sherpa/ami/`:
```bash
cd ~/dev/.cache/sherpa/ami
for m in ES2004a IS1009a; do
  curl -fLo $m.wav https://groups.inf.ed.ac.uk/ami/AMICorpusMirror/amicorpus/$m/audio/$m.Mix-Headset.wav
  curl -fLo $m.rttm https://raw.githubusercontent.com/pyannote/AMI-diarization-setup/main/only_words/rttms/test/$m.rttm
done
# движок диаризации отдельно (тот же C++ sherpa-onnx): конфиг = модель,шаг,порог,потоки[,N]
~/dev/.cache/sherpa/venv/bin/python tools/bench/diar_bench.py ~/dev/.cache/sherpa/m . titanet,0.25,0.9,1
# весь конвейер приложения: RTTM_OUT — разметка для tools/bench/der.py; DIAR_PAR — окон параллельно; DIAR_THR — порог
RTTM_OUT=/tmp/hyp.rttm ./gradlew -p tools/jvm-check -q run --args="$M gigaam ES2004a.wav diar:0:300:0.5"
```
Реальные записи пользователей для тестов **не используются и в репозиторий не попадают** (см. CLAUDE.md, «Приватность»).

## TinyASR в Scribbit 1.1

Готовый файл `app/src/main/jniLibs/arm64-v8a/libscribbit_tiny.so` входит в проект.
Для обычной сборки APK Rust не нужен. Пересборка библиотеки из исходников требует
Git с поддержкой partial clone, Rust с target `aarch64-linux-android` и Android NDK r27d.
На хосте Linux x86-64 задайте `ANDROID_NDK_HOME` и выполните
`tools/tinyasr/build.sh android`. Скрипт берёт только исходники заданной ревизии,
проверяет лицензию, собирает статическую библиотеку Rust и связывает её с JNI.
В этой версии на хосте Linux arm64 использованы Rust 1.97.1, Clang 18 для arm64 Android API 26,
заголовки и библиотеки NDK r27d и LLD с выравниванием 16 КиБ. Вызывается файловый API v10
с шириной поиска 4. Версии и лицензии указаны в `app/src/main/assets/TinyASR-NOTICE.txt`.

### Проверка на Linux без Android

Команда `JAVA_HOME=/путь/к/jdk17 tools/tinyasr/build.sh host` собирает вариант JNI для Linux.
В `SHERPA_JNI` добавьте каталог этой библиотеки через двоеточие или положите её рядом с
Linux JNI sherpa-onnx. За пределами репозитория в каталоге моделей подготовьте
`uz.tzf.gz`, `en-ru-uk.tzf.gz` и `silero_vad.onnx.gz` из
[закреплённой версии](https://huggingface.co/TelegramMessenger/TinyASR/tree/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models).
Последний файл сохраните как `tiny-vad.gz`. Для обычного запуска распакуйте их как
`uz.tzf`, `en-ru-uk.tzf` и `tiny-vad.onnx`. Для общей нарезки по паузам нужен также
`silero_vad.onnx` из assets. У этих двух детекторов разные форматы весов.

```bash
./gradlew -p tools/jvm-check -q run --args="--check-tiny $M $UZ_WAV $RU_WAV"
./gradlew -p tools/jvm-check -q run --args="$M tiny:uz-Latn $UZ_WAV"
./gradlew -p tools/jvm-check -q run --args="$M tiny:ru $RU_WAV"
KILL_AFTER=1 ./gradlew -p tools/jvm-check -q run --args="$M tiny:uz-Latin-Russian $MIX_WAV diar:2:15"
```

Для теста нужны открытые записи FLEURS с чёткой речью на соответствующем языке.
Проверяются распаковка, размер и SHA-256, повреждённые загрузки, тишина, повторная обработка
и закрытие, русский режим и три режима узбекского. Для проверки продолжения сравните
размеченный текст с запуском без `KILL_AFTER` на том же аудио длиннее 15 секунд.

## Каталог моделей с версии 1.2

[Подпись, выпуск пакета, проверки на JVM и Android](model-updates.md).

<a id="release-pages"></a>
## Страницы проекта при выпуске

1. Для каждого выпуска с новыми функциями или изменением поведения обновите сайт
   (`docs/index.html`, EN/RU/UZ) и `README.md`, `README.ru.md`, `README.uz.md` в том же выпуске.
   В начале каждой страницы укажите версию, пользу для пользователя, путь к функции и ссылку
   на релиз. Сверьте инструкции с подписями кнопок в приложении. Ссылка на скачивание
   ведёт на `releases/latest`, подробности версии — на `releases/tag/vX.Y.Z`.
2. До создания тега запустите `python3 tools/check-release-pages.py` из корня репозитория.
   Команда сверяет заголовки и ссылки с `versionName`. Содержание и переводы проверьте вручную.
3. После публикации релиза и сборки GitHub Pages запустите `python3 tools/check-release-pages.py --live`.
   Команда также сравнит публичный HTML и три README из ветки `main` с локальными файлами
   и проверит, что `releases/latest` ведёт на нужную версию.
4. Откройте [сайт](https://egorchenkov.github.io/scribbit/) в браузере на узком и широком экране.
   Проверьте переключение языков, ссылки на список изменений и переход от кнопки загрузки
   к APK нужной версии. Сверьте скачанный APK со сборкой.
