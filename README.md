# Mine

**A personal assistant for Android that keeps its memory on your phone, and never lets the AI touch the database directly.**

> **Status: alpha.** This is a work in progress with no release yet. You can build it from source, but expect rough edges and breaking changes.

You talk to Mine the way you would text a friend: "remind me to call the bank tomorrow at 4". It sets the alarm, remembers what matters, and follows up. You bring your own AI provider, and your memory stays in an encrypted database on your device.

## The idea: the AI proposes, code decides

Early on, the model kept telling me a task was saved when the database write had failed. No prompt fixes that reliably, so I took away its access.

The model can only return a JSON request. Plain Kotlin code checks it, applies it, and writes the confirmation you see.

```mermaid
flowchart LR
    A[You: text or voice] --> B[AI model]
    B -->|JSON request only| C[Gateway]
    C -->|checks dates, targets, duplicates| D{Clear?}
    D -->|No| E[Ask you]
    D -->|Yes| F[(Encrypted database)]
    F --> G[Alarm]
    F --> H[Receipt written from the change log]
```

What that means in practice:

- **No made-up confirmations.** Receipts come from the change log, not from the model's text. If the model says "reminder set" without making a valid request, the app catches it, retries, and tells you if nothing was saved.
- **It asks instead of guessing.** An unclear time or a likely duplicate becomes a question with options.
- **Dates are worked out in code.** The model passes along "tomorrow at 4", and the app does the maths.
- **Web content can't change your data.** If a turn has read a web page, requests that change data are blocked until you confirm.

The core of this is in [`Gateway.kt`](core/src/main/java/com/anchor/core/gateway/Gateway.kt) and [`EnvelopeParser.kt`](core/src/main/java/com/anchor/core/gateway/EnvelopeParser.kt).

## What it does today

- **Chat and reminders:** tasks, events, habits, exact alarms, snooze, reply from the notification, and undo.
- **Memory:** a graph of people, places, tasks and facts. Search combines keywords (SQLite FTS5) with on-device embeddings.
- **Voice:** on-device speech detection, transcription, speaker matching and speech, using sherpa-onnx.
- **Personas:** six built-in styles, from Coach to Minimal.
- **Backups:** encrypted export and import, locked with your own passphrase.
- **Offline help:** a rule-based parser for simple reminders, and an optional on-device model as a fallback.

Off by default and still experimental: ambient listening, location and motion sensing, and check-ins after calls. Ambient listening can only suggest items. It can't change anything by itself.

## What leaves your phone

Mine has no server, no account and no analytics. It isn't fully offline, though:

| Data | Where it goes |
|---|---|
| Chat messages and the memory needed to answer them | The AI provider you choose, using your own key |
| Voice chat audio | Processed on the phone once you install the offline speech model. Without it, Mine uses Android's own speech recognition, which may use the network |
| Ambient listening audio (off by default) | If you add an NVIDIA key, the default mode sends speech to NVIDIA Whisper when you're online. Choose "On this phone" in settings to keep it local |
| Web searches, if you turn them on | DuckDuckGo |
| Model downloads and update checks | Hugging Face and GitHub |
| Your database and voice profile | Stay on the phone. The database is encrypted with SQLCipher, and its key is protected by Android Keystore |

## A bug worth reading about

Voice (sherpa-onnx) and embeddings (ONNX Runtime) each ship their own copy of `libonnxruntime.so`. Android can only load one, and the app crashed.

Removing one copy wasn't enough. sherpa's libraries still asked for symbols tagged `VERS_1.28.2`, while the remaining copy offered `VERS_1.27.0`. The build now removes the extra copy and rewrites that version tag inside the native libraries, so one runtime serves both. The code is in [`app/build.gradle.kts`](app/build.gradle.kts).

## Build it

You need:

- A JDK (17 or newer) and the Android SDK
- Python 3, used by some build checks
- A 64-bit ARM phone running Android 14 or newer
- An API key for an OpenAI-compatible provider, such as OpenAI, OpenRouter, Groq, Mistral or NVIDIA NIM

The sherpa-onnx library isn't stored in this repo. Download the Android `.aar` for version 2.0.1 from the [sherpa-onnx releases](https://github.com/k2-fsa/sherpa-onnx/releases) and save it as `app/libs/sherpa-onnx-2.0.1.aar`.

```bash
git clone https://github.com/AtharvRG/Mine.git
cd Mine
./gradlew :app:installDebug
```

On first launch, add your provider and key. Voice and embedding models are downloaded from inside the app.

## Tests

```bash
./gradlew :core:test :app:testDebugUnitTest
```

All 910 of these tests passed on 28 December 2026 (850 in `core`, 60 in `app`). They cover the parts that must not go wrong, such as date handling, the gateway, retries and migrations. There is also a separate set of tests that runs on a real phone.

## Project layout

| Path | What's there |
|---|---|
| `core/` | All the logic in plain Kotlin, with no Android code, so it can be tested on a computer |
| `app/` | Android pieces: Compose UI, storage, alarms, voice |
| `docs/` | Decisions, notes and test evidence |

**Built with:** Kotlin, Jetpack Compose, SQLCipher, sherpa-onnx, ONNX Runtime and LiteRT-LM.

I use AI coding agents heavily on this project. The rules they work under are in [`CLAUDE.md`](CLAUDE.md), and the decisions are logged in [`docs/agent/DECISIONS.md`](docs/agent/DECISIONS.md).

## Earlier attempts

This is my third go at the idea. The older ones are still here:

| Branch | What it was |
|---|---|
| [`Attempt1`](https://github.com/AtharvRG/Mine/tree/Attempt1) | First prototype |
| [`Attempt2`](https://github.com/AtharvRG/Mine/tree/Attempt2) | Ambient-first version, with cloud transcription at its centre ([design docs](https://github.com/AtharvRG/Mine/tree/Attempt2-Blueprint)) |
| [`Attempt3-Blueprint`](https://github.com/AtharvRG/Mine/tree/Attempt3-Blueprint) | Design docs for the current version |

## License

[GPL-3.0-or-later](LICENSE). Third-party components are listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
