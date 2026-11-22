# Kept — Remembers for you. Tells no one.

**Kept is a private second brain for Android: it decides with you, and shows why.** Speak, type, share or photograph anything, with no titles, folders or tags. Gemini Nano, running on the phone through **Firebase AI Logic hybrid inference**, organises it into a **context graph** stored only on the device. That graph holds:

- who is who: typed relationships, like "Rosa is Daniel's sister";
- what is true now, and what it replaced;
- why you decided things, and which promises you kept.

Every fact is backed by an exact quote.

Kept then brings things back to you. A daily brief surfaces what's due and what changed. Ask anything and get a cited answer, plus a screen that **cloud Gemini composes for that question** from the *shape* of your data, never from its content. When you want something done (a reminder, a calendar event, a note), the screen becomes a form you edit and confirm.

Raw text never leaves the phone. The cloud only ever sees redacted text, or no content at all.

Built for **#BuildHybridAI 2026** (Android). Apache-2.0.

---

## Why

> **Meet Maya** *(a persona — all demo data is synthetic)*. She's 31, a graphic designer in Brighton, and she has epilepsy. After a seizure she loses time. A man at the café says "good to see you again" and she has no idea who he is. A friend asks if she paid her back. Every three months her neurologist asks what changed — and Maya guesses.
> She won't upload her diary to an AI app: it holds her diagnosis, her friends' secrets, her money, her work. So the gaps stay gaps.
> **Kept remembers for her — and tells no one.**

Second-brain templates make you the librarian: you file, tag and link every page yourself, and the knowledge just sits there. **Kept is the librarian, and the assistant.**

| Second brain | What Kept does | How |
|---|---|---|
| **Capture** | Anything, in seconds, with no organising | Text, voice (on-device speech-to-text), share sheet, photos/receipts (on-device OCR + Nano with the image) |
| **Organise** | Turns notes into a context graph automatically | Nano proposes facts, people and typed relationships; code checks every one against the exact quote and the **Kept Life Ontology**; LadybugDB (Cypher) stores it |
| **Distil** | Knows what's true now, what changed, why, and what was kept | Supersession (`valid_to` + `supersedes` links), decision traces (`because`, `led_to`, `fulfils`), daily brief |
| **Express** | Answers and acts | Cited answers; generated screens (A2UI) with cards, charts, tables and **forms**; reminders and calendar events you confirm; everything audited and undoable |

## How Firebase AI Logic hybrid inference is used

Every model call goes through Firebase AI Logic (`firebase-ai` + `firebase-ai-ondevice`) with an explicit `InferenceMode`. **Rule: raw text → `ONLY_ON_DEVICE`; anything that may reach the cloud is redacted first, or carries no personal content at all.**

| Task | Input | Route | Output |
|---|---|---|---|
| Extract facts, people, relationships | raw note | `ONLY_ON_DEVICE` | `Extraction` (`@Generable`) |
| Structure a receipt photo | OCR text + **bitmap** | `ONLY_ON_DEVICE` | `ReceiptFields` |
| Parse a question | raw question | `ONLY_ON_DEVICE` | `ParsedQuery` |
| Propose an action | raw request | `ONLY_ON_DEVICE` | `AgentCall` → validated on-device |
| Answer a question | **redacted** context packet (typed relationships, CHANGES, WHY, numbered quotes) | `PREFER_ON_DEVICE` | text with `[n]` citations |
| **Compose the screen (GenUI writer)** | **redacted** request + the **shape** of the gathered data (paths, kinds, counts, never values) | `ONLY_IN_CLOUD` | statements like `plan = EventForm(d.draft.event)` |
| Reflect across weeks | **redacted**, quote-free outline | `ONLY_IN_CLOUD` | `Reflection` (claims → fact ids) |
| Deep look at one note | **redacted** item | `ONLY_IN_CLOUD` | text |

Every answer and fact shows a badge with `response.inferenceSource` (**On-device** / **Cloud · redacted**).

The privacy rule is enforced by the type system: cloud-capable calls accept only a `CloudPayload`, whose constructor is private. The only way to get one is `CloudPayload.seal()`, which:
- pseudonymises names (`[PERSON_1]`);
- turns PII into reversible tokens (`[PHONE_1]`);
- runs leak assertions: A1 no known alias, A2 no note text for Reflect, A3 no PII, A4 a size cap.

If an assertion fails, the call is **blocked** and recorded in the ledger. Names are restored on the phone after the answer comes back.

## Architecture

```mermaid
flowchart LR
  subgraph Phone["Android phone (everything below stays on device)"]
    C[Capture<br/>text · voice · share · photo] --> Q[(Durable job queue<br/>Room)]
    Q --> X[Gemini Nano<br/>ONLY_ON_DEVICE extraction]
    X --> V[Validator + RelationRules<br/>exact quotes · ontology checks]
    V --> G[(Room record · FTS4 · vectors)]
    G --> CG[(Context graph<br/>LadybugDB · Cypher<br/>Kept Life Ontology)]
    CG --> T[Supersession + decision traces<br/>what changed · why · kept]
    T --> B[Daily brief]
    A[Ask] --> R[Hybrid ranker<br/>vector + FTS + graph]
    R --> CP[Context packet<br/>WHO · CHANGES · WHY · KEPT]
    CP --> N[Answer · PREFER_ON_DEVICE]
    A --> GA[GenUI gather<br/>dataset d]
    GA --> GT[Gate · repair · fallback]
    GT --> UI[A2UI → native Compose catalog<br/>cards · charts · tables · forms]
    UI --> AG[Agent / calendar / notes<br/>confirm · audit · undo]
    CP --> P[Redactor + leak assertions<br/>CloudPayload.seal]
    GA --> P
    P --> L[(Ledger)]
  end
  P -- "redacted text, or data shape only" --> F[Firebase AI Logic<br/>cloud Gemini]
  F -- "screen statements" --> GT
  F -. "App Check" .- P
```

- **Pipeline:** notes are saved first, then processed by a durable Room job queue (survives process death; dedupe keys). Gemini Nano only runs while the app is in the foreground (AICore rejects background use), so a `ForegroundDrainer` drains extraction jobs then.
- **Context graph:** an embedded **LadybugDB** (Cypher) graph compiled for Android arm64. Its schema is generated from the **Kept Life Ontology**: typed classes (Person, Organization, Place…) and one relationship table per predicate. So the database itself refuses an edge the ontology forbids. Room stays the record (notes, facts, evidence spans, jobs). See [`docs/ontology.md`](docs/ontology.md) and [`docs/extraction-pipeline.md`](docs/extraction-pipeline.md).
- **Model proposes, code verifies:**
  - Nano proposes facts and relationships; code keeps only those grounded in an exact quote, allowed by the ontology, and supported by the wording.
  - Supersession and decision traces are deterministic rules over the graph.
  - Answers that list a kept promise as still to do are corrected on the device.
- **Generative UI** ([design §14.1](spec/design.md)):
  - The phone gathers a dataset of typed records.
  - Cloud Gemini sees only its *shape* and writes the screen as statements that **reference** data, never values.
  - A gate checks every statement against the catalog: the component exists, the path exists, the kind is accepted. It allows one repair round, then falls back to a deterministic screen.
  - The result is rendered as A2UI v0.9 by Jetpack `androidx.a2ui` with Kept's own Compose catalog. The on-device default screen appears at once; the cloud-written one replaces it about 2 s later.
- **Agent:** the model only picks a tool and copies phrases. On-device code checks the allowlist, resolves dates in device time, shows a preview or editable form, executes in a transaction, and writes an audit entry with an undo payload.

Spec: [`spec/requirements.md`](spec/requirements.md) · [`spec/design.md`](spec/design.md) · [`spec/tasks.md`](spec/tasks.md).

## Benchmarks (reference device, synthetic data)

Measured on a realme GT 7 Pro (Snapdragon 8 Elite, Gemini Nano 4 Fast via `STABLE`). Golden set: [`testdata/maya`](testdata/maya) — 40 notes, 25 questions, 10 action requests, 5 receipts, 23 gold relationships. Details: [`bench/results`](bench/results).

| Benchmark | Result | Target |
|---|---|---|
| B1 extraction: valid structured output / exact-quote evidence | 100% / 96% | ≥ 90% / ≥ 75% |
| B2 retrieval Recall@5 — hybrid vs keyword-only vs vector-only | **95%** vs 90% vs 80% | ≥ 75%, hybrid > keyword |
| B3 answers: key-point coverage / citation validity / refusals | 72% / 90% / 5 of 5 | ≥ 80% / ≥ 90% / 5 of 5 — coverage **not met** |
| B4 agent: exact tool + arguments | 10/10 | ≥ 90% |
| B6 receipts: merchant, date, total | 15/15 | ≥ 85% |
| **B10.1 relationships: precision / recall** (Nano alone: 6.5% / 17.4%) | **93.3%** / 60.9% | ≥ 85% / ≥ 70% — recall **not met** |
| **Supersession**: gold chains found / false links (102 facts) | **3/3** / 0 | — |
| **Decision traces**: kept promises found / wrong (4 on device) | **4/4** / 0 | — |
| **B13 generated screens**: valid / relevant / data values in the writer's input | **100%** / **95%** / **0** | — |
| Latency p50: extraction / Ask / screen writer / graph path query | 7.7 s / 5.4 s / 2.0 s / ~30 ms | ≤ 10 s / ≤ 6 s |
| Privacy: names found in the real Reflect payload / unredacted characters sent | 0 / 0 | 0 / 0 |

**Read these honestly:**
- The data is synthetic and small.
- Several fixes were made while looking at the same sets. They are general mechanisms, not per-case rules, but treat the numbers as optimistic.
- Answer quality (B3) is the weakest area. Gemini Nano sometimes misreads a completed promise as open; Kept now catches that one on the device.
- Relationship recall misses facts that need reasoning across sentences.
- The deterministic supersession and trace rules were checked pair by pair, and every false link found was turned into a unit test.
- The benchmarks and the first real Reflect also found privacy bugs. Each was **blocked by our own assertions before anything was sent**.

## Privacy model and honest limits

- **On the phone:** notes, recordings, photos, the graph, vectors, the ledger. Backups are disabled. *Delete everything* wipes it all.
- **Can leave the phone (redacted, with consent where it carries content):**
  - Reflect's quote-free outline, with names as tokens;
  - one Deep-look item;
  - answer fallback over redacted sources;
  - the GenUI writer's request, with names as tokens, plus the data **shape** (no values).

  The **Privacy ledger** lists every cloud-capable request with its exact payload, and recomputes "**Unredacted text sent: N characters**" against the names Kept knows today.
- **What we don't claim:** anonymity of topic. The cloud can learn that *someone* asked about spending. Redaction relies on names Kept knows.
- **Free-tier quota:** the cloud writer can hit the Gemini API's per-minute limit. Kept then falls back to its on-device screen.
- **No medical claims.** Kept records what you wrote; it does not interpret health information.

## Setup

Requirements:
- an Android phone on the [Gemini Nano device list](https://developer.android.com/ai/gemini-nano), with a **locked bootloader** and AICore installed (Android 12+, minSdk 31);
- JDK 21;
- the Android SDK (compileSdk 37.2). Android Studio is optional.

```bash
git clone https://github.com/pramodthe/Kept.git && cd Kept
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # your SDK path
./gradlew :app:installDebug
```

1. **On-device only (no Firebase project):** works out of the box.
   - Open Kept. Onboarding checks Gemini Nano (downloading it if needed) and downloads EmbeddingGemma (184 MB, from Google's MediaPipe model storage, SHA-256 verified).
   - Optionally, **Load demo memory**.
   - Without the cloud, screens use the on-device default layout.
2. **With cloud features (GenUI writer, Reflect, Deep look, cloud fallback, Remote Config):**
   - Create a Firebase project and add an Android app with package `app.kept`.
   - Enable **Firebase AI Logic** (Gemini Developer API), **App Check** and **Remote Config**.
   - Put `google-services.json` in `app/` (it is git-ignored) and rebuild.
   - Register the App Check debug token printed in Logcat (`DebugAppCheckProvider`) in the console.
3. **Tests:** `./gradlew :app:testDebugUnitTest` (86 JVM tests: validator, ontology, relation rules, supersession, traces, brief, GenUI gate, redaction, verifier, dates).
4. **Benchmarks:** `adb shell am start -n app.kept/.MainActivity --es spike <name>`, with `b10` (relationships), `b13` (generated screens) or `graph-real` (graph checks). Or use ⋮ → *Model lab*.

## Status

| Area | State |
|---|---|
| Capture, durable pipeline, extraction, context graph (LadybugDB), supersession, decision traces, daily brief, Ask with GenUI screens and forms, agent, reminders, ledger | Working on the reference device |
| Firebase: AI Logic (Gemini Developer API), App Check (Play Integrity + debug token), Remote Config, Anonymous Auth | Working on project `kept-hybrid-ai` |
| Cloud model | Remote Config selects `gemini-3.5-flash-lite`, with automatic fallback on overload |
| Not done | Graph screen with typed edges and a time control; agent that acts on its own (observe → decide); brief notifications |
| Gemini Nano usage limits | Nano enforces a burst rate limit (ErrorCode 9); the queue pauses and resumes automatically (2 → 15 min) |

## Disclosure

- Code, specs and benchmark harnesses were written with the help of an AI coding assistant (Claude Code), directed and reviewed by the author. No app templates were used.
- Libraries:
  - Firebase AI Logic;
  - LadybugDB (MIT, embedded graph database; built from source for Android, see `scripts/build-ladybug-android.sh`);
  - Jetpack A2UI (`androidx.a2ui`), Jetpack Compose / Material 3, Room, WorkManager;
  - MediaPipe Tasks Text (EmbeddingGemma), ML Kit Text Recognition, kotlinx.serialization.
- The GenUI writer design follows the "writer + gate" approach described by the OpenUI Sports project; the card design follows the A2UI / Lynx GenUI catalogs.
- All demo and benchmark data (Maya's notes, questions, receipts) is synthetic. Phone numbers use the UK reserved drama range (07700 900xxx); emails use `example.com`.

## License

Apache License 2.0 — see [LICENSE](LICENSE). EmbeddingGemma is downloaded at runtime and is subject to the Gemma Terms of Use.
