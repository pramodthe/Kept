# Kept — Requirements

> **Kept — Remembers for you. Tells no one.**
>
> Spec set: **requirements.md** (what & why) · [design.md](design.md) (how) · [tasks.md](tasks.md) (do)
> Version 0.4 · 2026-11-21 · Target: #BuildHybridAI 2026 (Devpost), deadline **Nov 30, 2026, 2:00 PM PT** (internal: Nov 29)
> Platform: Android · Reference device: realme GT 7 Pro (Snapdragon 8 Elite; on the Gemini Nano 4 device list)

---

## Introduction

### Product

Kept is a private Android app that acts as a digital memory and personal assistant. The user captures anything — a diary entry, a voice note, shared text, a photo of a receipt — with no title, folder or tag. Gemini Nano 4, running on the phone through Firebase AI Logic, extracts the people, promises, decisions, instructions, purchases and feelings inside it into a **knowledge graph stored only on the device**, every fact backed by an exact quote. The user asks questions about their own life and gets answers with citations whose trace shows the quote, the note, the date, the confidence and why it matched. The user asks Kept to do things, and it shows exactly what it will do before doing it.

When a question is too big for the phone, Kept escalates to cloud Gemini **only after a preview and explicit consent, and only ever with redacted text**: by default a pseudonymized outline of the relevant part of the graph, or — if the user chooses — one specific item with every name and identifier replaced. Every AI call shows where it ran.

- **Tagline:** *Remembers for you. Tells no one.*
- **Positioning:** *Kept isn't a health app. It's a memory.*
- **Short description:** Kept is a private memory for your life. Speak, type or snap anything; Kept understands it on your phone with Gemini Nano, answers questions with the exact note it came from, and only ever sends the cloud redacted text — never your name, never your words.

### Problem

| # | Problem | Why existing tools fail |
|---|---|---|
| P1 | Life is recorded but not findable. | Notes and diary apps search by exact words. |
| P2 | Memory is relational; documents are not. | Folders and tags hold no links between a decision, its people and its week. |
| P3 | Capture is scattered: receipts in the camera roll, advice in voice memos, decisions in a diary. | Nothing connects them. |
| P4 | Written commitments don't become actions. | Task apps require re-entering everything by hand. |
| P5 | The AI that could make sense of it requires uploading it. | Cloud assistants need raw text; local tools can't reason across months. |

### Story (video hook)

> **Meet Maya. She's 31, a graphic designer in Brighton, and she has epilepsy.**
> After a seizure, Maya loses time — sometimes minutes, sometimes a whole morning. A man at the café says "good to see you again," and she has no idea who he is. A friend asks if she paid her back. Her manager asks what she decided about the Leeds project. Every three months her neurologist asks what changed — and Maya guesses.
> She's tried the AI apps. But her diary holds her diagnosis, her friends' secrets, her money, her work — and the wrong person knowing about her epilepsy could cost her her driving licence and her job. So she won't upload it. And the gaps stay gaps.
> **Kept remembers for her — and tells no one.**

**Story rules:** Maya is a persona, presented as such; demo data is synthetic and disclosed. Epilepsy is the *why*; the demo is everyday life with about one medical beat in six. Kept makes no medical claims. The privacy claim is always "never your name, never your words" — never "nothing about you".

### Persona — Maya (synthetic demo memory, ~6 months)

| Thread | Examples |
|---|---|
| People | Priya (best friend); Daniel (Priya's friend, met at the café Oct 12; his sister has a flat in Kemp Town); Tom (manager); Mum |
| Promises | Call Daniel Thursday about the flat; send Tom the Leeds deck; return Priya's book |
| Money & things | Paid Priya back £40 (Nov 2); desk-lamp receipt (Oct 30); freelance invoice |
| Decisions | Turned down the Leeds relocation in March (commute, friends, health) |
| Feelings | A draining September; what lifted it |
| Health (one thread) | Seizure days, late doses, short sleep; questions for the neurologist |

### Differentiation

| Category | Examples | Kept |
|---|---|---|
| Cloud memory / chat with notes | Mem, Reflect, Notion AI, NotebookLM, Rewind/Limitless | Upload raw content → Kept sends only redacted text, previewed |
| AI journaling | Rosebud, Day One, Apple Journal | Per-entry reflection → Kept does cross-time recall with traced citations and actions |
| Local notes + local LLM | Obsidian + plugins | Desktop, unstructured → Kept is a phone-native graph with a safe path to cloud reasoning |
| Prior Google hackathon winners | Orma, BrowseGraph (Chrome AI Challenge 2024) | Browser history → Kept is a personal life record on Android, with redacted escalation and an agent |

### Core insights (the pitch to judges)

1. **The graph is how a small model remembers a year.** Nano takes ~4,000 tokens per request; a hybrid ranker over the graph selects the ~2,000 tokens that matter.
2. **Structure is safe to share; content is not.** The cloud gets a redacted outline of your life, not your words.
3. **The model proposes; local code decides.** Every action is allowlisted, validated, previewed, audited and undoable.

### Scope and priorities

**P0** must ship (demo depends on it) · **P1** should ship · **P2** stretch (only after the video is recorded).

| Req | Title | Priority |
|---|---|---|
| 1 | Text and shared-text capture | P0 |
| 2 | Voice capture | P0 |
| 3 | Durable processing | P0 |
| 4 | On-device extraction | P0 |
| 5 | Evidence validation and review | P0 |
| 6 | Hybrid retrieval with traces | P0 |
| 7 | Ask: cited answers | P0 |
| 8 | Reflect: redacted cloud reflection | P0 |
| 9 | Redaction and leak protection | P0 |
| 10 | Transparency: badges and ledger | P0 |
| 11 | Model setup and status | P0 |
| 12 | Agent actions (on-device) | P1 |
| 13 | Photo capture and receipts | P1 |
| 14 | Entity resolution review | P1 |
| 15 | Memory browser and graph view | P1 |
| 16 | Corrections and feedback rules | P1 |
| 17 | Deep look at one item (redacted) | P1 |
| 18 | Remote policy configuration | P1 |
| 19 | No-Nano fallback | P1 |
| 20 | Delete everything | P1 |
| 21 | Multi-step agent (cloud) | P2 |
| 22 | Stretch features | P2 |
| 23 | Quality and performance benchmarks | P0 |
| 24 | Hackathon compliance | P0 |

### Non-goals

Cloud sync, multi-device or backup of personal data · importing email/calendar/other apps · multi-turn chat on-device · languages other than English · iOS and Web · medical, legal or mental-health advice · seizure detection.

### Glossary

| Term | Meaning |
|---|---|
| Note | Any captured item: text, shared text, voice (audio + transcript) or photo (image + OCR) |
| Fact | A typed claim extracted from a note (Event, Decision, Commitment, Instruction, Feeling, Observation, Purchase) |
| Evidence | The exact quote and offsets in a note that support a fact |
| Accepted fact | A fact that passed validation and is not awaiting review |
| Hybrid ranker | Fusion of vector, keyword, graph and recency signals |
| Retrieval trace | Why a result matched: signals, ranks, entity path, evidence |
| Redaction | Pseudonymization (names → typed tokens) plus PII scrubbing, done on the device |
| Rehydration | Replacing tokens with real names on the device after a response returns |
| Level-1 consent | Sending a redacted graph outline (Reflect) |
| Level-2 consent | Sending one chosen item, redacted (Deep look) |
| Inference source | The SDK's report of where a request ran: on-device or in the cloud |
| Ledger | Local record of every payload sent to the cloud |
| Audit log | Local record of every action the agent executed |

---

## Requirements

Acceptance criteria use EARS form: *WHEN* (event), *WHILE* (state), *IF … THEN* (unwanted behavior), *WHERE* (optional feature), otherwise ubiquitous *THE system SHALL*.

### Requirement 1 — Text and shared-text capture (P0)

**User story:** As Maya, I want to capture a thought without titling or filing it, so that capturing my life takes no effort.

1. WHEN the user saves a text note, THE system SHALL persist it to local storage before starting any processing.
2. THE system SHALL NOT require a title, folder or tag to save a note.
3. WHEN text is shared to Kept through the Android share sheet, THE system SHALL create a note containing the shared text and the name of the source app.
4. THE system SHALL allow the user to back-date a note.
5. WHILE the device is offline, THE system SHALL allow creating, editing and deleting notes.
6. WHEN a note is deleted, THE system SHALL delete its evidence, delete model-produced facts left without evidence, and delete entities left without facts.

### Requirement 2 — Voice capture (P0)

**User story:** As Maya, I want to speak a note on the go and keep the recording, so that I capture moments as they happen and can replay them.

1. WHEN the user records a voice note, THE system SHALL store the audio file in app-private storage and make it replayable from the note.
2. WHEN recording ends, THE system SHALL transcribe the audio on the device and present an editable transcript.
3. THE system SHALL NOT transmit audio or transcript text over the network during recording or transcription.
4. IF on-device file transcription is unavailable, THEN THE system SHALL fall back to on-device live dictation and tell the user which engine is in use.
5. WHILE the device is in airplane mode, THE system SHALL support voice capture end to end.

### Requirement 3 — Durable processing (P0)

**User story:** As Maya, I want everything I capture to be processed reliably, so that nothing is lost even if the app is closed or crashes.

1. THE system SHALL persist every processing job (transcribe, OCR, extract, embed) in a durable queue recording kind, state, attempts and last error.
2. WHEN the app process is killed during processing, THE system SHALL resume unfinished jobs on the next launch without losing or duplicating results.
3. THE system SHALL execute jobs that call Gemini Nano only while the app is the foreground app.
4. THE system SHALL NOT call Gemini Nano from a background worker or a foreground service.
5. WHERE a job uses an in-process model (OCR, embeddings), THE system SHALL be permitted to run it in a background worker.
6. IF a job fails with a transient error (model busy, quota exceeded, network), THEN THE system SHALL retry it with exponential backoff.
7. WHILE jobs are pending and the app is in the foreground, THE system SHALL show processing progress (e.g., "Organizing your notes… 3 left").
8. THE system SHALL deduplicate jobs by note, job kind, content hash and prompt version.

### Requirement 4 — On-device extraction (P0)

**User story:** As Maya, I want my notes understood on my phone, so that my diary becomes useful without being exposed.

1. WHEN a note is processed, THE system SHALL extract entities and facts as structured output using Gemini Nano in `ONLY_ON_DEVICE` mode.
2. THE system SHALL extract facts of types Event, Decision, Commitment, Instruction, Feeling, Observation and Purchase, and entities of types Person, Project, Organization, Place, HealthItem, Resource and Topic.
3. Each extracted fact SHALL include a type, a summary of at most 20 words, its entity mentions, a verbatim quote of at most 200 characters, a confidence (high, medium, low), and dates when stated or inferable from the note date.
4. IF a note exceeds the extraction chunk budget, THEN THE system SHALL split it into chunks, extract each, and merge the results.
5. IF the model returns malformed output, THEN THE system SHALL mark the job failed with a retry option and SHALL NOT crash or lose the note.
6. THE system SHALL record the producing model and prompt version on every fact.
7. THE system SHALL NOT send unredacted note text to any cloud model for extraction.

### Requirement 5 — Evidence validation and review (P0)

**User story:** As Maya, I want every fact backed by my own words, so that I can trust what Kept remembers.

1. WHEN a fact is extracted, THE system SHALL verify that its quote is an exact substring of the source text after whitespace normalization.
2. IF the exact check fails but a tolerant match (case and punctuation insensitive) succeeds, THEN THE system SHALL cap the fact's confidence at low; IF both fail, THEN THE system SHALL discard the fact.
3. IF a fact's entities or dates are not supported by its quote or the note date, THEN THE system SHALL cap its confidence at low.
4. THE system SHALL place low-confidence facts in a review queue and SHALL exclude them from answers until the user accepts them.
5. THE system SHALL store each fact's evidence as note, start offset, end offset and quote.

### Requirement 6 — Hybrid retrieval with traces (P0)

**User story:** As Maya, I want Kept to find the right memories even when I don't remember my exact words, and to show me why it found them.

1. THE system SHALL compute on-device embeddings for note chunks, fact summaries, and photo OCR text with captions.
2. WHEN a query is executed, THE system SHALL rank candidates by fusing vector similarity, exact phrase and token overlap, entity overlap with two-hop graph expansion, and recency.
3. WHERE the query specifies a time range, THE system SHALL apply it as a filter instead of recency decay.
4. THE system SHALL return a retrieval trace with each result: matching signals with their ranks, the entity path, and the evidence quote.
5. IF the embedding model is unavailable, THEN THE system SHALL rank with the remaining signals and indicate keyword-and-graph mode.
6. THE system SHALL perform retrieval entirely on the device and offline.
7. THE system SHALL store the embedding model identifier with every vector, and WHEN the embedding model changes, THE system SHALL re-embed affected items.

### Requirement 7 — Ask: cited answers (P0)

**User story:** As Maya, I want to ask questions about my own life and get answers with the exact notes they came from, so that I can stop guessing.

1. WHEN the user asks a question, THE system SHALL parse it with Gemini Nano in `ONLY_ON_DEVICE` mode into entities, time range and intent.
2. THE system SHALL generate answers using only accepted facts and numbered sources that fit the context budget.
3. THE system SHALL cite a numbered source for every claim in an answer.
4. IF the retrieved evidence does not support an answer, THEN THE system SHALL say that it has nothing about that in the user's notes and SHALL NOT guess.
5. WHEN the user taps a citation, THE system SHALL show its trace: quote, note (openable), date, confidence and retrieval path.
6. THE system SHALL redact the answer context before generation and SHALL generate in `PREFER_ON_DEVICE` mode.
7. WHILE the device is offline, THE system SHALL answer on the device.
8. WHEN a question spans more than the configured number of weeks or facts, THE system SHALL suggest Reflect.
9. THE system SHALL keep answers to about 200 words or fewer.

### Requirement 8 — Reflect: redacted cloud reflection (P0)

**User story:** As Maya, I want insight across months of my life without uploading my diary, so that I get real reflection safely.

1. WHEN the user starts a reflection, THE system SHALL let the user choose a question and a time window.
2. THE system SHALL build the reflection payload only from accepted facts grouped by entity and ISO week, and SHALL exclude evidence quotes and note text.
3. THE system SHALL redact the payload (Requirement 9) before showing it to the user.
4. THE system SHALL show a consent preview containing the exact payload and a plain-language summary, and SHALL let the user exclude categories (e.g., Health).
5. WHEN the user confirms, THE system SHALL send the payload in `ONLY_IN_CLOUD` mode; THE system SHALL NOT send anything before confirmation.
6. WHEN the response arrives, THE system SHALL rehydrate it on the device and link each claim to its facts and source notes.
7. IF the device is offline, THEN THE system SHALL save the question and tell the user it will run when online.
8. IF any leak assertion fails, THEN THE system SHALL block the send and show why.

### Requirement 9 — Redaction and leak protection (P0)

**User story:** As Maya, I want a guarantee that my names and words never reach the cloud, so that I can use cloud intelligence without fear.

1. THE system SHALL replace every alias of every known entity in outbound text with a stable typed token (e.g., `[PERSON_1]`, `[PROJECT_1]`).
2. THE system SHALL scrub emails, phone numbers, URLs, street addresses and ID-like numbers from outbound text, and SHALL convert exact dates to ISO weeks in Reflect payloads.
3. THE system SHALL keep the token map in device memory only.
4. Before any cloud request, THE system SHALL run leak assertions; IF any assertion fails, THEN THE system SHALL block the request and record the failure.
5. THE system SHALL redact the payload of every request made in a `PREFER_*` mode.
6. THE system SHALL NOT send audio, images, PDFs or unredacted text to any cloud model.
7. THE system SHALL rehydrate responses and tool arguments on the device.

### Requirement 10 — Transparency: badges and ledger (P0)

**User story:** As Maya, I want to see where every AI result came from and everything that ever left my phone, so that the privacy promise is verifiable.

1. THE system SHALL label every AI-produced result with its inference source (on-device or cloud) as reported by the SDK.
2. Before sending any cloud request, THE system SHALL record a ledger entry with timestamp, feature, consent level, model, byte size and the full payload.
3. THE system SHALL show ledger counters: on-device AI calls, cloud calls, and unredacted characters sent, where the last is computed by the leak assertions.
4. THE system SHALL NOT allow the ledger to be disabled.

### Requirement 11 — Model setup and status (P0)

**User story:** As Maya, I want Kept to set itself up and tell me what's running, so that I know it works privately on my phone.

1. WHEN the app first launches, THE system SHALL check the on-device model status.
2. IF the on-device model is downloadable, THEN THE system SHALL download it with visible progress and warm it up afterwards.
3. WHEN onboarding runs, THE system SHALL download the embedding model to app-private storage with visible progress.
4. WHILE models are unavailable, THE system SHALL allow capture and SHALL hold processing jobs until the models are ready.
5. THE system SHALL show model status, on-device model name, embedding model, speech engine and last error in Settings.

### Requirement 12 — Agent actions on-device (P1)

**User story:** As Maya, I want to ask Kept to do things, and see exactly what it will do first, so that it helps me without surprises.

1. WHEN the user requests a single unambiguous action, THE system SHALL obtain a JSON tool call from Gemini Nano in `ONLY_ON_DEVICE` mode using structured output.
2. THE system SHALL accept only tools in the allowlist: create note, append to note, rename note, move note to Trash, restore note, add action, complete action, set due date, list actions, search, read note.
3. THE system SHALL validate the tool name, argument schema, dates and target identifiers before execution.
4. Before executing any write, THE system SHALL show a preview of the effect and require confirmation.
5. WHEN an action executes, THE system SHALL run it in a transaction and write an audit record including an undo payload.
6. THE system SHALL let the user undo the last executed plan.
7. WHEN extraction finds a Commitment with an explicit due expression, THE system SHALL offer a "Create reminder?" suggestion parsed deterministically.
8. THE system SHALL deliver reminders as local notifications.
9. IF validation fails or the target is ambiguous, THEN THE system SHALL ask the user to clarify and SHALL NOT execute.

### Requirement 13 — Photo capture and receipts (P1)

**User story:** As Maya, I want to snap receipts and documents and find them later by asking, so that the camera roll stops being a black hole.

1. WHEN the user captures or picks a photo, THE system SHALL store the image in app-private storage.
2. THE system SHALL run text recognition on the device.
3. THE system SHALL extract structured fields (receipt: merchant, date, total, currency, category; document: type, title, key dates, key points) and a one-line caption using Gemini Nano in `ONLY_ON_DEVICE` mode from the OCR text plus the image.
4. THE system SHALL embed the OCR text and caption for retrieval.
5. THE system SHALL NOT upload images.

### Requirement 14 — Entity resolution review (P1)

**User story:** As Maya, I want Kept to know that "Mum" and "Mom" are the same person, and to ask me when unsure, so that my memory stays accurate.

1. WHEN a mention exactly matches a known alias of the same entity type, THE system SHALL link it automatically.
2. WHEN a mention is a relationship term matching a known person's relationship (e.g., "my mother"), THE system SHALL link it and add the alias.
3. WHEN a mention fuzzily matches a known entity, THE system SHALL create a provisional entity and a "Same person?" review card with evidence from both.
4. THE system SHALL remember merge decisions and SHALL NOT ask again about a pair the user marked different.

### Requirement 15 — Memory browser and graph view (P1)

**User story:** As Maya, I want to browse the people and threads of my life and see how they connect, so that I can refresh my memory before I meet someone.

1. THE system SHALL provide lists of People, Projects, Health, Places and Resources, and a Timeline.
2. THE system SHALL provide an entity page showing first and last mention, a timeline of facts, related entities and source notes.
3. THE system SHALL render an interactive graph of the selected entity's one- and two-hop neighborhood using only bundled local assets, with no network access.
4. WHEN the user taps a node or edge, THE system SHALL show its evidence quote and source note.
5. WHEN the user opens "why this answer", THE system SHALL highlight the answer's retrieval path in the graph.

### Requirement 16 — Corrections and feedback rules (P1)

**User story:** As Maya, I want to fix what Kept got wrong and have it stop repeating the mistake, so that it learns from me locally.

1. THE system SHALL let the user edit, retype, re-link or delete any fact.
2. THE system SHALL mark user-edited facts as user-sourced and SHALL NOT overwrite them through re-extraction.
3. WHEN the user rejects a fact, THE system SHALL store a feedback rule and SHALL suppress future facts matching it.
4. THE system SHALL let the user view and disable feedback rules.

### Requirement 17 — Deep look at one item, redacted (P1)

**User story:** As Maya, I want a deeper analysis of one long note without exposing who is in it, so that I get cloud-grade insight safely.

1. WHEN the user chooses "Deep look (redacted)" on a note, THE system SHALL produce a redacted version of the note's text on the device.
2. THE system SHALL show an editable preview in which the user can add redactions to any word but cannot remove tokens.
3. THE system SHALL run the alias, PII and size leak assertions before sending.
4. WHEN the user confirms, THE system SHALL send the redacted text in `ONLY_IN_CLOUD` mode, rehydrate the response on the device and record a ledger entry with consent level "one item, redacted".
5. THE system SHALL represent audio, images and PDFs only by their on-device transcript or OCR text, redacted, and SHALL NOT upload the media.

### Requirement 18 — Remote policy configuration (P1)

**User story:** As the builder, I want to tune models, prompts and thresholds without shipping an update, so that I can fix issues during judging.

1. THE system SHALL read cloud model name, on-device model option, prompt versions, kill switches, privacy knobs, routing thresholds, context budget and ranker weights from Remote Config.
2. WHEN new values are fetched and activated, THE system SHALL apply them without an app update.
3. IF Remote Config cannot be fetched, THEN THE system SHALL use bundled defaults.

### Requirement 19 — No-Nano fallback (P1)

**User story:** As a user whose phone can't run on-device AI, I want Kept to stay useful and honest, so that I can still capture and choose what to analyze.

1. IF the on-device model is unavailable, THEN THE system SHALL save notes as pending and tell the user that nothing is analyzed unless they choose to send it.
2. WHERE the user opts in for a specific note, THE system SHALL redact it, show the preview, and send it in `ONLY_IN_CLOUD` mode only after confirmation.
3. THE system SHALL keep retrieval in keyword-and-graph or vector mode as available.

### Requirement 20 — Delete everything (P1)

**User story:** As Maya, I want to erase everything with one action, so that I stay in control.

1. WHEN the user confirms "Delete everything" by typing a confirmation word, THE system SHALL delete the database, recordings, images, ledger, audit log and scheduled reminders.

### Requirement 21 — Multi-step agent in the cloud (P2)

**User story:** As Maya, I want to ask for multi-step help ("move everything about the Leeds job into one note and remind me to follow up"), so that bigger chores get done.

1. WHEN a request needs multiple steps, has ambiguous targets, or needs context beyond the on-device window, THE system SHALL offer to escalate to the cloud with preview and consent.
2. THE system SHALL provide tool declarations to cloud Gemini function calling with redacted context and tokenized identifiers.
3. THE system SHALL rehydrate and validate every proposed call locally, preview the whole plan, and execute only after confirmation.
4. THE system SHALL let the user roll back the whole plan.

### Requirement 22 — Stretch features (P2)

1. WHERE image embeddings are enabled, THE system SHALL support "find the photo of…" queries using a shared text–image embedding space.
2. WHERE read-aloud is enabled, THE system SHALL read answers with on-device text-to-speech.
3. WHERE encryption at rest is enabled, THE system SHALL encrypt the database with a key held in Android Keystore.
4. WHERE export is enabled, THE system SHALL export notes and graph to a local JSON file.

### Requirement 23 — Quality and performance benchmarks (P0)

**User story:** As the builder, I want measurable quality targets on a fixed benchmark, so that I know the product works and can show judges evidence.

1. THE system SHALL be evaluated on the golden benchmark defined in design.md §12, run on the reference device.
2. THE system SHALL achieve the targets in this table:

| ID | Metric | Target |
|---|---|---|
| B1.1 | Extraction structured-output validity | ≥ 98% |
| B1.2 | Quotes that are exact substrings | ≥ 90% |
| B1.3 | Extraction precision / recall on key facts | ≥ 85% / ≥ 75% |
| B2.1 | Retrieval Recall@5 (expected source notes) | ≥ 85% |
| B2.2 | Hybrid ranker Recall@5 improvement over keyword-only baseline | ≥ +15 points |
| B3.1 | Answer correctness (key points present) | ≥ 80% |
| B3.2 | Answer sentences with a valid citation | ≥ 90% |
| B3.3 | Correct refusal on unanswerable questions | 5 of 5 |
| B4.1 | Action requests → correct tool and arguments | ≥ 90% |
| B5.1 | Redaction: known aliases leaked in payloads | 0 |
| B5.2 | Redaction: PII-pattern leaks in payloads | 0 |
| B6.1 | Receipt fields correct (merchant, date, total) | ≥ 85% |
| B7.1 | Share of AI calls run on-device in the demo session | ≥ 90% |
| B8.1 | Latency p50: extraction per note / Ask end to end / vector search | ≤ 10 s / ≤ 6 s / ≤ 20 ms (adjust after Day 1) |

3. THE system SHALL publish benchmark results in the repository README.

### Requirement 24 — Hackathon compliance (P0)

**User story:** As the builder, I want the submission to meet every rule, so that it passes Stage One judging.

1. THE system SHALL import and call Firebase AI Logic at runtime with hybrid inference (on-device Gemini Nano with cloud fallback) on Android.
2. THE system SHALL enable Firebase App Check (debug provider acceptable).
3. THE repository SHALL be public on GitHub with all source, assets and setup instructions, and an Apache-2.0 license detected in the About section.
4. THE repository and submission SHALL contain no production keys, secrets or personal data; demo data SHALL be synthetic.
5. THE submission SHALL include a public YouTube video of 3 minutes or less in English showing the app running on Android.
6. THE submission SHALL include a description of how Firebase AI Logic is used, features and value proposition, testing instructions, and disclosure of AI coding tools and any pre-existing code.
7. THE app SHALL be free of charge and support English.
8. THE submission SHALL be completed before Nov 30, 2026, 2:00 PM PT (target Nov 29).
