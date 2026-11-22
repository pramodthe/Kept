# Kept — Remembers for you. Tells no one.

**Kept is a private memory for your life, on Android.** Speak, type, share or photograph anything — no titles, folders or tags. Gemini Nano, running on the phone through **Firebase AI Logic hybrid inference**, turns it into a knowledge graph stored only on the device, every fact backed by an exact quote. Ask questions about your own life and get answers with the exact note they came from. Ask Kept to do things and it shows you exactly what it will do first. When a question is too big for the phone, Kept can use cloud Gemini — **only after a preview, and only with redacted text: never your name, never your words.**

Built for **#BuildHybridAI 2026** (Android). Apache-2.0.

---

## Why

> **Meet Maya** *(a persona — all demo data is synthetic)*. She's 31, a graphic designer in Brighton, and she has epilepsy. After a seizure she loses time. A man at the café says "good to see you again" and she has no idea who he is. A friend asks if she paid her back. Every three months her neurologist asks what changed — and Maya guesses.
> She won't upload her diary to an AI app: it holds her diagnosis, her friends' secrets, her money, her work. So the gaps stay gaps.
> **Kept remembers for her — and tells no one.**

Kept isn't a health app. It's a memory. Epilepsy is the *why*; the product is everyday life — people, promises, money, decisions, feelings.

| Problem | Why existing tools fail | Kept |
|---|---|---|
| Life is recorded but not findable | Notes apps search exact words | Hybrid search: meaning + keywords + a graph of people and events |
| Memory is relational | Folders hold no links | Facts connect people, places and weeks (two-hop graph) |
| Commitments don't become actions | Re-enter everything in a task app | "Remind me…" → preview → reminder → undo |
| Useful AI needs your raw data | Cloud assistants need raw text | Raw text stays on the phone; the cloud only ever gets redacted, previewed text |

## How Firebase AI Logic hybrid inference is used

Every model call goes through Firebase AI Logic (`firebase-ai` + `firebase-ai-ondevice`) with an explicit `InferenceMode`. **Rule: raw text → `ONLY_ON_DEVICE`; anything that may reach the cloud → redacted first.**

| Task | Input | Route | Output |
|---|---|---|---|
| Extract facts from a note | raw note | `ONLY_ON_DEVICE` | `Extraction` (`@Generable`) |
| Structure a receipt photo | OCR text + **bitmap** | `ONLY_ON_DEVICE` | `ReceiptFields` |
| Parse a question | raw question | `ONLY_ON_DEVICE` | `ParsedQuery` |
| Propose an action | raw request | `ONLY_ON_DEVICE` | `AgentCall` → validated on-device |
| Answer a question | **redacted** numbered sources | `PREFER_ON_DEVICE` | text with `[n]` citations |
| Reflect across weeks | **redacted**, quote-free outline | `ONLY_IN_CLOUD` | `Reflection` (claims → fact ids) |
| Deep look at one note | **redacted** item | `ONLY_IN_CLOUD` | text |

Every answer and fact shows a badge with `response.inferenceSource` (**On-device** / **Cloud · redacted**).

The privacy rule is enforced by the type system: cloud-capable calls accept only a `CloudPayload`, whose constructor is private. The only way to get one is `CloudPayload.seal()`, which pseudonymises names (`[PERSON_1]`), turns PII into reversible tokens (`[PHONE_1]`), and runs leak assertions (A1 no known alias, A2 no note text for Reflect, A3 no PII, A4 size cap). If an assertion fails, the call is **blocked** and recorded in the ledger. Names are restored on the phone after the answer comes back.

## Architecture

```mermaid
flowchart LR
  subgraph Phone["Android phone (everything below stays on device)"]
    C[Capture<br/>text · voice · share · photo] --> Q[(Durable job queue<br/>Room)]
    Q --> STT[Speech-to-text<br/>on-device recognizer]
    Q --> OCR[ML Kit OCR]
    Q --> X[Gemini Nano<br/>ONLY_ON_DEVICE extraction]
    X --> V[Validator + RelationRules<br/>exact quotes · ontology checks]
    V --> G[(Room record · FTS4 · vectors)]
    G --> CG[(Context graph<br/>LadybugDB · Cypher<br/>Kept Life Ontology)]
    Q --> E[EmbeddingGemma 300M<br/>256-d vectors]
    E --> G
    A[Ask / Agent] --> R[Hybrid ranker<br/>vector + FTS + 2-hop graph, RRF]
    R --> G
    R --> CG
    R --> P[Redactor + leak assertions<br/>CloudPayload.seal]
    P --> L[(Ledger)]
  end
  P -- "redacted only, PREFER_ON_DEVICE / ONLY_IN_CLOUD" --> F[Firebase AI Logic<br/>cloud Gemini]
  F -. "App Check" .- P
```

- **Pipeline:** notes are saved first, then processed by a durable Room job queue (survives process death; dedupe keys). Gemini Nano only runs while the app is in the foreground (AICore rejects background use), so a `ForegroundDrainer` drains extraction jobs then; embeddings and OCR run in WorkManager.
- **Context graph:** an embedded **LadybugDB** (Cypher) graph built for Android arm64. Its schema is generated from the **Kept Life Ontology**: typed classes (Person, Organization, Place…) and one relationship table per predicate, so the database itself refuses edges the ontology forbids. Room stays the record (notes, facts, evidence spans, jobs) with FTS4 and brute-force cosine over 256-d vectors (10k vectors in 2.2 ms). See [`docs/ontology.md`](docs/ontology.md) and [`docs/extraction-pipeline.md`](docs/extraction-pipeline.md).
- **Extraction:** Gemini Nano proposes facts, entities and typed relationships; code verifies every one (exact quote, ontology domain/range, evidence wording) and deterministic rules add obvious ones. Relationship precision 93.3% (B10.1).
- **Retrieval:** weighted Reciprocal Rank Fusion of vector, keyword and graph signals (+ entity mentions one hop away), gentle recency; every result carries a trace (signals, ranks, entity path, quote).
- **Agent:** the model only picks a tool and copies phrases; on-device code checks the allowlist, resolves dates in device time, finds targets, asks when ambiguous, shows a preview, executes in a transaction, writes an audit entry with an undo payload.

Spec: [`spec/requirements.md`](spec/requirements.md) · [`spec/design.md`](spec/design.md) · [`spec/tasks.md`](spec/tasks.md).

## Benchmarks (reference device, synthetic data)

Measured on a realme GT 7 Pro (Snapdragon 8 Elite, Gemini Nano 4 Fast via `STABLE`), all on-device. Golden set: [`testdata/maya`](testdata/maya) — 40 notes, 25 questions, 10 action requests, 5 receipts. Details and first-run numbers: [`bench/results`](bench/results).

| Benchmark | Result | Target |
|---|---|---|
| B1 extraction: valid structured output / exact-quote evidence | 100% / 96% | ≥ 90% / ≥ 75% |
| B2 retrieval Recall@5 — hybrid vs keyword-only vs vector-only | **95%** vs 90% vs 80% | ≥ 75%, hybrid > keyword |
| B3 answers: key-point coverage / citation validity / refusals | 72% / 90% / 5 of 5 | ≥ 80% / ≥ 90% / 5 of 5 — coverage **not met** |
| B4 agent: exact tool + arguments | 10/10 | ≥ 90% |
| B6 receipts: merchant, date, total | 15/15 | ≥ 85% |
| Latency p50: extraction / Ask end-to-end / vector search 10k | 7.7 s / 5.4 s / 2.2 ms | ≤ 10 s / ≤ 6 s / ≤ 20 ms |
| Privacy: names found in the real Reflect payload (independent scan) / unredacted characters sent | 0 / 0 | 0 / 0 |

**Read these honestly:** the data is synthetic and small; several fixes were made while looking at the same sets (they are general mechanisms, not per-case rules, but treat the numbers as optimistic); receipts are clean, computer-drawn images. Answer quality (B3) is the weakest area — Gemini Nano sometimes answers from one source when two are needed, or links people wrongly. The benchmarks and the first real Reflect also found privacy bugs, each **blocked by our own assertions before anything was sent**: a relationship label naming another person (A1), and fact summaries that repeated 8+ words of the note (A2). Both are fixed, with tests.

## Privacy model and honest limits

- **On the phone:** notes, recordings, photos, the graph, vectors, the ledger. Backups are disabled. *Delete everything* wipes it all.
- **Can leave the phone (only with consent, redacted):** Reflect's week-by-week outline of fact summaries with names as tokens and no quotes; or one Deep-look item with names and contact details replaced. You see the exact payload before sending. The **Privacy ledger** lists every cloud-capable request and recomputes "**Unredacted text sent: N characters**" against the names Kept knows today.
- **What we don't claim:** anonymity of topic. The cloud can learn that *someone* felt drained by a freelance client. Redaction relies on names Kept knows; an unknown nickname is flagged as "possible name — tap to hide" in Deep look but could slip through if ignored.
- **No medical claims.** Kept records what you wrote; it does not interpret health information.

## Setup

Requirements: an Android phone on the [Gemini Nano device list](https://developer.android.com/ai/gemini-nano) with a **locked bootloader** and AICore installed (Android 12+, minSdk 31), JDK 21, Android SDK (compileSdk 37.2). Android Studio is optional.

```bash
git clone https://github.com/pramodthe/Kept.git && cd Kept
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # your SDK path
./gradlew :app:installDebug
```

1. **On-device only (no Firebase project):** works out of the box. Open Kept → onboarding checks Gemini Nano (downloads it if needed) and downloads EmbeddingGemma (184 MB, from Google's MediaPipe model storage; SHA-256 verified) → optionally **Load demo memory**.
2. **With cloud features (Reflect, Deep look, cloud fallback, Remote Config):** create a Firebase project, add an Android app with package `app.kept`, enable **Firebase AI Logic** (Gemini Developer API), **App Check** and **Remote Config**, put `google-services.json` in `app/` (git-ignored), rebuild, then register the App Check debug token printed in Logcat (`DebugAppCheckProvider`) in the console.
3. **Tests:** `./gradlew :app:testDebugUnitTest` (JVM: validator, resolver, ranker, redaction, verifier, dates) and `./gradlew :app:installDebugAndroidTest` + `adb shell am instrument -w app.kept.test/androidx.test.runner.AndroidJUnitRunner` (Room).
4. **Benchmarks:** ⋮ → *Model lab* (load 40 golden notes, B2, B3, B4, B6), or `adb shell am start -n app.kept/.MainActivity --es spike bench`.

## Status

| Area | State |
|---|---|
| Capture (text, voice, share, photo), durable pipeline, extraction, graph, Ask, agent, reminders, graph view, ledger, onboarding, settings | Working on the reference device |
| Firebase: AI Logic (Gemini Developer API), App Check (Play Integrity + debug token), Remote Config (live updates verified), Anonymous Auth | Working on project `kept-hybrid-ai` |
| Reflect (redacted outline → cloud → names restored on the phone) | Working; ledger shows the exact payload |
| Deep look | Implemented; not yet exercised on device |
| Cloud model | `gemini-3.8-flash` returned "high demand" on the free tier during testing; Remote Config now selects `gemini-3.5-flash-lite` (2.3 s), with automatic fallback on overload |
| ML Kit GenAI Speech Recognition (Gemini-based STT) | Gated off on the reference device by AICore (`AICORE_NOT_ENABLED_RUNTIME_LIMITS`); Kept uses the platform on-device recognizer |
| Gemini Nano usage limits | Nano enforces a burst rate limit (ErrorCode 9); the queue pauses and resumes automatically (2 → 15 min) |

## Disclosure

- Code, specs and benchmark harnesses were written with the help of an AI coding assistant (Claude Code), directed and reviewed by the author. No app templates were used.
- Libraries: Firebase AI Logic, Room, WorkManager, Jetpack Compose/Material 3, MediaPipe Tasks Text (EmbeddingGemma), ML Kit Text Recognition, ML Kit GenAI Speech Recognition, kotlinx.serialization.
- All demo and benchmark data (Maya's notes, questions, receipts) is synthetic. Phone numbers use the UK reserved drama range (07700 900xxx); emails use `example.com`.

## License

Apache License 2.0 — see [LICENSE](LICENSE). EmbeddingGemma is downloaded at runtime and is subject to the Gemma Terms of Use.
