# Scribbit — offline speech-to-text for Android

[Русский](README.ru.md) · [Oʻzbekcha](README.uz.md) · [Website](https://egorchenkov.github.io/scribbit/)

Scribbit turns a meeting recording, a Telegram voice message or any audio file into text
**right on your phone**. Download a model and transcribe offline. Your audio and transcripts stay
on the device unless you choose to share them. Free and open source (MIT).

## What’s new in [Scribbit 1.2.1](https://github.com/egorchenkov/scribbit/releases/tag/v1.2.1)

Install the APK over 1.1.0 or 1.2.0. You can keep your working models.

- In **Settings → Model updates**, tap **Check now**. Scribbit tries to refresh the catalog
  from GitHub, then checks the model files on your phone. The file check works offline and
  detects damage even when the file size stays the same.
- Scribbit restores missing version information offline if the model files match a package
  in the built-in catalog or the latest signed catalog saved on your phone.
- If a model is damaged, download it again or restore a saved copy offline if available.
  Scribbit checks the backup first. If verification fails, the current model stays in place.
- You can download GigaAM Multilingual again even if the old installation has damaged metadata.

## Features
- **Russian** (GigaAM v3 — with punctuation), **Uzbek / Kazakh** (GigaAM Multilingual),
  **English** and ~100 other languages (Whisper Small).
- **Speaker separation** (“Speaker 1: …”) for meetings and calls; set the number of participants
  or leave “auto”. Multi-hour recordings are processed in parts, memory does not grow with length.
- Background recording from the microphone (screen can be off), batch processing of several files,
  “Share” from Telegram, WhatsApp, voice recorders and any other app (audio and video).
- Result: copy, share as text (to a messenger or an LLM), save as .txt; timestamps optional.
- Survives being killed by the system: work resumes from the last finished 5-minute part.
- Interface in English, Russian and Uzbek (follows the system language).

## Recording calls (Zoom, Teams, browser calls)
An ordinary app cannot record a call running on the same phone. On Android 10+ the call app holds
the microphone as a private source, so other apps get silence, and the other participants' audio
is available only to system apps. Scribbit warns when a recording comes out silent.
What works:
- record on a second phone or voice recorder next to the speakerphone, then “Share” to Scribbit;
- record the meeting in Zoom or Teams, download the audio and “Share” it to Scribbit;
- capture system audio on a computer and open the file in Scribbit.

## Install
1. Download `Scribbit-X.Y.Z.apk` from the [latest release](https://github.com/egorchenkov/scribbit/releases/latest) and open it on the phone
   (allow installation from this source). Requires Android 8+ on 64-bit ARM (arm64-v8a) —
   practically every phone of recent years.
2. Gear icon → download a speech model and, for meetings, “Speaker separation”.
3. “● Record”, “Choose files” or “Share” → “Transcribe”.

For automatic **app** updates add this repository to [Obtainium](https://github.com/ImranR98/Obtainium).

## Models
Choose from five speech models and an optional speaker separation package. The sizes below are
download sizes, rounded up to the nearest MiB.

- GigaAM v3 punct CTC (215 MiB) — Russian, Sber, MIT.
- GigaAM Multilingual CTC (215 MiB) — Uzbek / Russian / Kazakh, MIT.
- [TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) — optional compact packages with punctuation (Apache 2.0).
  In Settings, download and select **TinyASR UZ** (about 35 MiB) for Uzbek Latin, Cyrillic or
  experimental Uzbek + Russian. **TinyASR RU** (about 34 MiB) is for clear Russian speech.
  For distant microphones we recommend GigaAM v3. The default models have not changed.
- Whisper Small (int8, 359 MiB) — OpenAI, MIT.
- Speaker separation (40 MiB) — pyannote segmentation-3.0 (MIT) + NVIDIA TitaNet-small (CC BY 4.0).
- Voice activity detector Silero VAD (MIT) — bundled in the APK.

Why these models — `docs/research-models.md`; comparison with other apps — `docs/competitors.md`;
speaker-separation quality and speed — `docs/benchmark.md`; background work on Huawei/Xiaomi/… — `docs/background.md`.

## Model updates
You can update compatible models without installing another APK. By default, Scribbit fetches
only the signed catalog from GitHub once a week. You can turn off weekly checks in
**Settings → Model updates**. **Check now** also verifies the files on your phone.

Tap **Update** on a model to download its new files. Scribbit verifies their checksums
before switching versions. It can keep one previous version of each package for offline recovery.

## Build
`./gradlew assembleRelease` (JDK 17, Android SDK 35). Details, running the core on a server without
a phone and the quality bench — `docs/BUILD.md`. Engine — [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)
(Apache-2.0), prebuilt `jniLibs/arm64-v8a`.

## Privacy
Scribbit transcribes on the phone and includes no analytics. It uses the internet for catalog
checks on GitHub and for model downloads from Hugging Face and GitHub that you start yourself.
Neither request includes audio or transcripts. The local background log records timing and
diagnostic information.

## License
MIT — see `LICENSE`. Models are distributed under their own licenses (listed above).
