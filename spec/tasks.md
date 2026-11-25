# Kept — Implementation Plan

> Spec set: [requirements.md](requirements.md) (what & why) · [design.md](design.md) (how) · **tasks.md** (do)
> Version 0.4 · 2026-11-21 · Submit by **Nov 29** (hard deadline Nov 30, 2:00 PM PT)
>
> Conventions: `- [ ]` to do · `- [x]` done · `- [ ]*` optional (P2 — only after the video is recorded).
> Each task lists the requirements it satisfies (`_Requirements: 7.3, 9.5_`) and, where relevant, the benchmark it is measured by (`_Bench: B3_`, see design.md §12).
> **Checkpoints** are gates: don't start the next phase until the checkpoint passes or a fallback is chosen.

---

## Phase 0 — Setup and de-risking spikes (Day 1 · Nov 21–22)

- [ ] 1. Prepare the reference device
  - [x] 1.1 Confirm the bootloader is locked (unlocked → on-device unsupported, error 606) — verified via adb: `flash.locked=1`, verifiedbootstate `green`; RMX5011, SM8750, Android 17 (SDK 37), AICore 26.10.15 installed
  - [x] 1.2 ~~AICore Developer Preview~~ **not needed**: on this device the `STABLE` option already resolves to `nano-v4-fast` (Gemini Nano 4 Fast). `PREVIEW`/`PREVIEW_FAST` return 606 FEATURE_NOT_FOUND without enrollment. Use `STABLE`.
  - [x] 1.3 Enable USB debugging; confirm `adb devices` sees the phone
  - _Requirements: 11.1, 11.2_

- [ ] 2. Prepare accounts and tooling
  - [x] 2.1 CLI toolchain (no Android Studio): JDK 21 (Homebrew), Android SDK platform + build-tools via `sdkmanager` (target SDK 37, minSdk 31); `adb`, `gradle`, `sdkmanager` already present
  - [x] 2.2 Create Firebase project; register Android app (package `app.kept`); download `google-services.json` (keep out of git, document in README) — kept-hybrid-ai, Day 6
  - [x] 2.3 Enable Firebase AI Logic with the Gemini Developer API (free tier)
  - [x] 2.4 Enable App Check; plan to register the debug token printed by the app — Play Integrity + debug token registered
  - _Requirements: 24.1, 24.2_

- [ ] 3. Create the project skeleton
  - [x] 3.1 `git init`; add Apache-2.0 `LICENSE`, `.gitignore` (incl. `google-services.json`, `local.properties`) — README stub still to do
  - [x] 3.2 Compose + Material 3 + Hilt + Room + KSP + kotlinx-serialization; package layout per design.md §3.1 — done without Hilt (manual `AppGraph`, saves build time)
  - [x] 3.3 Add and pin `firebase-ai`, `firebase-ai-ondevice` (not in BoM), `firebase-ai-ksp-processor`, `firebase-appcheck-debug`; record resolved versions in design.md §15.2
  - [x] 3.4 App Check debug provider; register the debug token from Logcat in the console
  - [x] 3.5 (spike version in `spike/SpikeRunner.kt`) `AiClient` minimal: one `generateText` call per route; log `inferenceSource` and latency
  - [x] 3.6 (spike version) `ModelManager`: `checkStatus()`, `download()` with progress, `warmUp()`
  - _Requirements: 11.1, 11.2, 24.1, 24.2, 24.3_

- [ ] 4. Write the first golden notes
  - [x] 4.1 Write 10 of the 40 Maya notes in `testdata/maya/notes.jsonl` (mixed threads, ≤ 2 health) — `facts_expected.jsonl` still to do
  - _Requirements: 23.1_

- [ ] 5. Spikes (each timeboxed; record results in `bench/results/day1/`)
  - [x] 5.1 **Extraction spike** (3 h) — PASS with extract.v2: validity 100%, exact quotes 96.3%, 2.7 facts/note, 0 ungrounded entities, p50 7.7 s (see `bench/results/day1/summary.md`): `Extraction` schema + `extract.v1` prompt on the 10 notes, `ONLY_ON_DEVICE`; measure JSON validity, exact-quote rate, latency; try `PREVIEW_FAST` vs `STABLE`
    - _Requirements: 4.1, 4.3, 5.1 · Bench: B1, B8_
  - [x] 5.2 **STT spike** (1 h) — platform on-device `SpeechRecognizer` chosen (605 ms / 14 s audio, WER 15%); ML Kit GenAI Advanced gated off on this device (`AICORE_NOT_ENABLED_RUNTIME_LIMITS`):: ML Kit GenAI Speech Recognition `checkStatus()` (Advanced/Basic) and transcribe a recorded file; else platform on-device `SpeechRecognizer`
    - _Requirements: 2.2, 2.4_
  - [x] 5.3 **Embedder spike** (3 h max) — EmbeddingGemma 300M `.task` via MediaPipe `tasks-text:1.2.3`, 256d Matryoshka: load 277 ms, embed p50 490 ms, retrieval top-1 8/8:: EmbeddingGemma 2 via MediaPipe Universal Embedder (load from `filesDir`, embed text + image, latency, memory); fallback EmbeddingGemma 1 via Text Embedder
    - _Requirements: 6.1 · Bench: B8_
  - [x] 5.4 **Vector benchmark** (30 min) — p50 2.2 ms, p95 2.3 ms:: brute-force cosine over 10k × 256 random vectors on device
    - _Requirements: 6.2 · Bench: B8_

- [ ] **Checkpoint 0 — Go / no-go**
  - Extraction: validity ≥ 90% and exact quotes ≥ 75% on the spike (or a fix identified: split calls / narrower taxonomy / shorter chunks)
  - A hybrid call returns `ON_DEVICE` and a cloud call returns `IN_CLOUD` with App Check
  - STT engine chosen; embedder chosen (or keyword+graph mode accepted)
  - Decisions written into design.md §15

---

## Phase 1 — Data, capture and the pipeline (Day 2 · Nov 23)

- [ ] 6. Implement the database
  - [x] 6.1 Room entities and DAOs for all tables in design.md §4.1, incl. `NoteFts` (FTS4) — + `Fact.inference_source` for the badge
  - [x] 6.2 Cascades and cleanup pass (evidence → orphan facts → orphan entities)
  - [x] 6.3 Two-hop recursive CTE query (design.md §4.3)
  - [x] 6.4 Room tests: cascades, CTE, FTS, dedupe-key uniqueness — `DatabaseTest`, 5/5 on device
  - _Requirements: 1.6, 4.6, 5.5, 6.7_

- [ ] 7. Implement capture
  - [x] 7.1 Capture timeline screen + compose screen (no title/folder/tag; back-dating; mood chip)
  - [x] 7.2 Share-sheet receiver (`ACTION_SEND`, `text/plain`) with source app name — verified via adb
  - [x] 7.3 Voice recorder: save audio to app storage; playback in note detail — 16 kHz WAV; live speech test pending
  - [x] 7.4 `Transcriber` with the engine chosen in 5.2; editable transcript
  - _Requirements: 1.1–1.5, 2.1–2.5_

- [ ] 8. Implement durable processing
  - [x] 8.1 `JobQueue` over the `Job` table with dedupe keys and process-death reset (`running` → `pending`)
  - [x] 8.2 `ForegroundDrainer` bound to `ProcessLifecycleOwner`; one Nano job at a time; backoff for `BUSY`; 15-min pause on quota
  - [x] 8.3 WorkManager `EmbedWorker` (and later `OcrWorker`) with retries
  - [x] 8.4 "Organizing your notes… n left" indicator
  - [x] 8.5 Instrumented test: kill app mid-extraction → resume with no loss or duplicates — verified on device with `am force-stop` mid-extraction (3 notes, 1 running, 1 embed running → all processed once); recovery logic covered by `DatabaseTest`
  - _Requirements: 3.1–3.8_

- [ ] 9. Implement extraction
  - [x] 9.1 `Extractor`: chunking by paragraph with token budget; `ONLY_ON_DEVICE`; merge chunk results
  - [x] 9.2 `Validator`: exact substring → tolerant match → cap/discard; entity/date support caps; review state for low confidence
  - [x] 9.3 `EntityResolver`: normalize, exact alias, relationship terms, fuzzy → provisional + review card, remember decisions — review = Keep/Forget on the fact card; merge-decision UI later
  - [x] 9.4 Transactional write per note (replace previous model facts for that note)
  - [x] 9.5 Note detail: highlighted evidence spans; facts list with **On-device** badge
  - [x] 9.6 Unit tests: Validator, EntityResolver — 19/19 JVM tests
  - _Requirements: 4.1–4.7, 5.1–5.5, 10.1, 14.1–14.4 · Bench: B1_

- [ ] **Checkpoint 1** — Typed and spoken notes become accepted facts and entities offline; kill-and-resume works; B1 re-run on 10 notes meets spike thresholds.

---

## Phase 2 — Retrieval and Ask (Day 3 · Nov 24)

- [ ] 10. Implement embeddings and vector search
  - [x] 10.1 `Embedder` (chosen model; 256-dim Matryoshka truncation + L2 normalization; `model_id` stored)
  - [x] 10.2 `VectorIndex` brute force over a contiguous `FloatArray`; reload on change
  - [x] 10.3 Re-embed job when `model_id` changes — plus self-heal for notes without chunks; chunks embedded at capture (no Nano needed)
  - _Requirements: 6.1, 6.6, 6.7_

- [ ] 11. Implement the hybrid ranker
  - [x] 11.1 `FtsSearch` (keywords + exact phrase bonus); `GraphExpander` (seed entities → CTE, depth-tagged)
  - [x] 11.2 `HybridRanker`: RRF (k = 60) with weights from policy; time filter vs recency decay; exclusions (review/rejected/trash/feedback rules) — feedback rules pending (R16)
  - [x] 11.3 `TraceBuilder`: signals with ranks, entity path, evidence
  - [x] 11.4 Keyword+graph mode when the embedder is unavailable
  - [x] 11.5 Unit tests: RRF math, time filter, exclusions — `FusionTest`
  - _Requirements: 6.2–6.6 · Bench: B2_

- [ ] 12. Implement redaction (needed for Ask's cloud-capable route)
  - [x] 12.1 `Redactor`: typed token map from graph, longest-first alias replacement, relationship labels
  - [x] 12.2 `PiiScanner`: emails, phones, URLs, addresses, ID-like numbers, optional money, ISO-week dates — money kept; ISO weeks done in Reflect outline
  - [x] 12.3 `Rehydrator`
  - [x] 12.4 `LeakAssertions` A1–A4 and `CloudPayload` (internal constructor) gate in `AiClient` — private constructor + `CloudPayload.seal()` (Kotlin `internal` is module-wide, so `private` is the real gate)
  - [x] 12.5 Unit tests incl. seeded alias leak → blocked; `CloudPayload` not constructible outside `privacy` — `PrivacyTest`, 9 tests
  - _Requirements: 9.1–9.7 · Bench: B5_

- [ ] 13. Implement Ask
  - [x] 13.1 `QueryParser` (`ParsedQuery`, `ONLY_ON_DEVICE`) — falls back to keywords + alias scan if Nano is busy
  - [x] 13.2 `ContextAssembler` (numbered sources, facts before chunks, ≤ 2 chunks/note, budget from policy)
  - [x] 13.3 Answer call `PREFER_ON_DEVICE` with redacted context; `NOT_FOUND` → refusal UI
  - [x] 13.4 Ask screen: suggestions, answer card with `[n]` chips, badge, trace bottom sheet (quote, note link, date, confidence, path)
  - [ ] 13.5 "Try Reflect" suggestion over thresholds
  - _Requirements: 7.1–7.9, 10.1 · Bench: B3_

- [ ] 14. Benchmark retrieval and answers
  - [x] 14.1 Complete golden set to 40 notes + 25 questions (`questions.jsonl`, 5 unanswerable)
  - [x] 14.2 Instrumented B2 (keyword-only, vector-only, hybrid) and B3; write `bench/results/day3/` — B2 hybrid 95% R@5; B3 coverage 59% (below target, see summary)
  - _Requirements: 23.1, 23.2 · Bench: B2, B3_

- [ ] **Checkpoint 2** — In airplane mode, "Who is Daniel?" returns a cited answer with an expandable trace; refusals work; B2 Recall@5 ≥ 75% and hybrid beats keyword-only (tune weights if not).

---

## Phase 3 — Privacy surfaces and cloud reflection (Day 4 · Nov 25)

- [ ] 15. Implement the ledger
  - [x] 15.1 `Ledger` write-before-send for cloud-capable routes; finalize with actual `inferenceSource`; blocked/failed states
  - [x] 15.2 Ledger screen: counters (on-device calls, cloud calls, unredacted characters sent) and payload viewer
  - [ ] 15.3 Instrumented test: ledger row exists before the request leaves
  - _Requirements: 10.2–10.4_

- [ ] 16. Implement Reflect
  - [x] 16.1 Graph slice by entity × ISO week from accepted facts; deterministic aggregates; no quotes or note text
  - [x] 16.2 Consent preview sheet: exact payload, plain summary, category toggles (e.g., exclude Health)
  - [x] 16.3 `ONLY_IN_CLOUD` call (`Reflection` schema); rehydrate; claims linked to facts → notes; **Cloud · redacted** badge — built; untested until Firebase is configured
  - [ ] 16.4 Offline: save question and run when online
  - [x] 16.5 Starter questions and window picker
  - _Requirements: 8.1–8.8, 9.1–9.6 · Bench: B5_

- [ ] 17. Implement Deep look (redacted one item)
  - [x] 17.1 Note menu action; redacted text; editable preview (tap-to-redact, tokens non-removable, "possible name" flags) — possible-name chips toggle extra redaction
  - [x] 17.2 A1/A3/A4 assertions; `ONLY_IN_CLOUD`; rehydrate; ledger "one item, redacted" — built; untested until Firebase is configured
  - [ ] 17.3 Media represented only by transcript/OCR text
  - _Requirements: 17.1–17.5, 9.6 · Bench: B5_

- [ ] 18. Write `redaction.jsonl` (5 notes with planted PII/nicknames) and run B5
  - _Requirements: 23.2 · Bench: B5_

- [ ] **Checkpoint 3** — Reflect and Deep look work end to end with previews; a seeded leak is blocked and shown in the ledger as blocked; B5 alias and PII leaks = 0.

---

## Phase 4 — Agent, photos and Firebase policy (Day 5 · Nov 26)

- [ ] 19. Implement the on-device agent
  - [x] 19.1 `ToolRegistry` with the allowlist and schemas (design.md §9.1) — `Tool` enum (read_note folded into search)
  - [x] 19.2 `ToolCallParser` (`ToolCall` schema, `ONLY_ON_DEVICE`) routed from `ParsedQuery.intent = action` — `AgentCall` with flat fields (Nano handles these better than nested argsJson); routed by an instruction-pattern check
  - [x] 19.3 `ToolValidator`: allowlist, schema, local date resolution (device tz, future), target existence, ambiguity → clarification — `DateResolver` 13 unit tests; ambiguous to-do matches ask instead of guessing
  - [x] 19.4 `PreviewRenderer` + action preview screen; `Executor` in a transaction; `AuditLog` with undo payload; Undo snackbar and Audit screen — preview card in Ask; To-dos & activity screen with Undo
  - [x] 19.5 `CommitmentParser` → "Create reminder?" chips; local notifications for reminders; Actions list — due phrase resolved against the note date; WorkManager → notification
  - [x] 19.6 `actions.jsonl` (10 requests) and B4 — 10/10 after fixes (70% first run)
  - _Requirements: 12.1–12.9 · Bench: B4_

- [ ] 20. Implement photo capture and receipts
  - [x] 20.1 Camera/gallery capture (optional ML Kit Document Scanner); store image privately — TakePicture via FileProvider + system photo picker
  - [x] 20.2 `OcrWorker` with ML Kit Text Recognition v2 (bundled)
  - [x] 20.3 Receipt/document structuring with OCR text + bitmap, `ONLY_ON_DEVICE`; caption; line items in a second call if needed — caption + merchant/total/date appended as a 📷 line; no line items
  - [x] 20.4 Embed OCR text + caption; receipts appear as `Purchase` facts / `Resource` entities — via the normal extract/embed path
  - [x] 20.5 5 synthetic receipt/document images + expected fields; B6 — 15/15 after date normalisation (73% first run)
  - _Requirements: 13.1–13.5 · Bench: B6_

- [ ] 21. Wire Firebase policy and identity
  - [x] 21.1 `PolicyRepository` with Remote Config keys and bundled defaults (design.md §11); fetch-and-activate on start — plus real-time updates; AI client reads policy per call
  - [x] 21.2 Anonymous Auth on first launch — only when google-services.json exists
  - [x] 21.3 Developer panel showing active policy values — in Model lab
  - _Requirements: 18.1–18.3, 24.1_

- [x] **Checkpoint 4** — (all three verified on device, Day 6) — "Remind me to call Daniel Thursday at 6" → preview → reminder → undo works; "Find the desk-lamp receipt" returns the photo; changing `ondevice_model_option` in the console takes effect without reinstall.

---

## Phase 5 — Memory experience and hardening (Day 6 · Nov 27)

- [ ] 22. Implement the memory browser
  - [x] 22.1 Tabs: People, Projects, Health, Places, Resources; Timeline — People/Places/Orgs/Projects/Health/Things
  - [x] 22.2 Entity page: first/last mention, facts timeline, related entities, source notes
  - _Requirements: 15.1, 15.2_

- [ ] 23. Implement the graph view
  - [x] 23.1 Bundle Cytoscape.js and a local `graph.html` in assets (no network) — **changed:** native Compose canvas, per-component force layout (no WebView, no JS bundle)
  - [x] 23.2 `GraphWebView` with JS bridge: tap node/edge → Compose sheet with evidence and source note — tap node → entity page; tap edge → shared facts sheet
  - [x] 23.3 "Why this answer" highlights the retrieval path — "Show on graph" from the trace sheet
  - _Requirements: 15.3–15.5_

- [ ] 24. Implement review and corrections
  - [x] 24.1 Review screen: "Same person?" and low-confidence cards — review list (Keep/Forget); no pair cards yet
  - [ ] 24.2 Edit / retype / re-link / delete facts; user-sourced immutability
  - [ ] 24.3 Feedback rules on rejection; list and disable rules
  - _Requirements: 5.4, 14.3, 16.1–16.4_

- [ ] 25. Implement the answer verifier
  - [x] 25.1 Citations map to real sources; dates/numbers present in cited evidence; no unknown tokens; inline "Couldn't verify" note — `Verifier` + 5 tests
  - _Requirements: 7.3, 9.7 · Bench: B3_

- [ ] 26. Implement fallbacks and settings
  - [ ] 26.1 No-Nano mode: pending notes, honest copy, per-note redacted cloud extraction with preview — pending_model status + banner done; cloud extraction needs Firebase
  - [x] 26.2 Delete everything (typed confirmation)
  - [x] 26.3 Settings: model/embedder/STT status, last error
  - [ ] 26.4 All error states in design.md §13
  - _Requirements: 11.5, 19.1–19.3, 20.1_

- [ ] 27. Implement onboarding and demo memory
  - [x] 27.1 Onboarding: promise → Nano download/warm-up → embedder download → "Load demo memory (synthetic)" — in-app EmbeddingGemma download with SHA-256 check
  - [x] 27.2 `DemoMemoryLoader` from `testdata/maya/`
  - [ ] 27.3 Visual polish: green/blue/amber semantics, dark mode, empty states
  - _Requirements: 11.1–11.4, 24.4_

- [ ] **Checkpoint 5 — Feature freeze.** Full demo script (design.md §17) runs start to finish on the device without errors. No new features after this point.

---

## Phase 5b — Context graph (Nov 23–25) — added in spec v0.5

> Why: memory questions are relational ("Daniel's sister"), time-dependent ("did I take the flat?") and causal ("why did I decline Leeds?"). A co-mention fact graph + snippet list answers these like a chatbot; a context graph answers them like a memory (requirements.md R25, R26).

- [ ] 38. Context graph data model
  - [x] 38.0 Build LadybugDB for Android arm64 (NDK r30, `scripts/build-ladybug-android.sh`), JNI via its Java API without Arrow; smoke test on device (create, insert, MATCH, shortest path) — **PASSED on realme GT 7 Pro: open 66 ms, sister lookup 26 ms, Tom→Rosa shortest path 26 ms, 2-hop 12 ms; 16 MB .so**
  - [x] 38.1 Graph schema in Cypher (Entity, Fact, Note; RELATED, INVOLVES, LINK, IN_NOTE) — design.md §4.4 — Entity, Fact, Note, Meta; RELATED, INVOLVES, LINK, IN_NOTE (`graph/GraphDb.kt`)
  - [x] 38.2 `ContextGraph` interface + LadybugDB implementation: `subgraph()`, `currentRelations()`, `relationHistory()`, `pathBetween()`, `decisionChain()`; on-device tests; backfill from existing Room facts — `LadybugContextGraph`: sync per note, backfill (46 notes in 2.1 s), twoHopFacts (37 ms), relations, pathBetween; Ask graph signal now Cypher
  - [ ] 38.3 Relationship vocabulary + inverse table; unit tests
  - _Requirements: 25.1, 25.2, 25.8, 25.9_

- [ ] 39. Relationship extraction
  - [x] 39.1 extract.v4: `relations[]` + `updates` in the `Extraction` schema; prompt with placeholder examples; B1 re-run on 10 notes (no regression) — `relations[]` (subject/predicate/qualifier/obj/quote), "me" = the user
  - [x] 39.2 Validator: ground relation quotes, closed vocabulary, resolve subject/object via EntityResolver; review state for low confidence — synonym normalisation + inverse predicates; 6 tests
  - [x] 39.3 Writer: transactional relation writes per note (replace model edges from that note); provenance — Room `Relation` table via auto-migration v1→v2 (user data kept) + "You" self entity; mirrored to LadybugDB `RELATED`
  - [x] 39.4 Write `relations_expected.jsonl` (golden) and B10.1 — 23 gold relationships; B10.1 precision 93.3% ✅ / recall 60.9% ❌ (bench/results/context-graph/summary.md)
  - [x] 39.5 Kept Life Ontology v1 (`graph/Ontology.kt`): classes, predicates with domain/range, symmetry, inverses, functional predicates, qualifiers, evidence cues, fact roles; LadybugDB schema generated from it (typed node + rel tables, DB refuses out-of-ontology edges — verified on device); Validator, RelationRules, queries and B10 read from it; `OntologyTest` keeps the prompt in step; docs/ontology.md + docs/extraction-pipeline.md
  - _Requirements: 25.1, 25.2 · Bench: B10.1_

- [x] 40. Time and supersession
  - [x] 40.1 Candidate finder (same subject + type, vector/keyword similarity, `updates` hint) and change-cue rules
  - [x] 40.2 `supersedes.v1` — deviation: deterministic rules instead of a Nano yes/no (Nano burst limit; rules hit 3/3 gold, 0 FP); `supersedes` FactLink + graph valid_to/LINK; CHANGES section in the context packet; answer.v4
  - [x] 40.3 Single-valued relation supersession (`lives_in`, `works_at`, `manages`)
  - [x] 40.4 Unit tests (flat: declined → reconsidered → taken; deck rescheduled; 4 negative cases from device) — bench/results/context-graph/supersession.md
  - _Requirements: 25.3, 25.4 · Bench: B10.2_

- [x] 41. Decision traces
  - [x] 41.1 In-note `because` / `led_to` links from `reason` and cue words; cross-note `led_to` (≤ 21 days, back-reference cue) — `extract/Traces.kt`, `TracesTest`
  - [x] 41.2 Cross-note `fulfils` (promise verb → completed form); kept promises leave open lists; linked to-dos closed via the agent (audited, undoable); kept-promise answer check — bench/results/context-graph/decision-traces.md
  - _Requirements: 25.5, 25.6 · Bench: B10.3_

- [ ] 42. Graph-grounded context
  - [~] 42.1 Context packet (`retrieval/ContextPacket.kt`) + answer.v3 — done: WHO (typed relationships of named entities as numbered sources quoting the note that states them, ≤ 20% of budget) and CONNECTION; the user's own node stays readable as "You" (not redacted). Not yet: NOW / CHANGED / WHY (need tasks 40, 41)
  - [x] 42.2 "How is X connected to Y" answered from the cited typed path (no model call); "why" questions get WHY lines (recorded reason + consequences) and a DecisionCard; CHANGES and KEPT lines (answer.v5)
  - [ ] 42.3 Agent target resolution via the graph; created actions linked to person + source fact
  - [x] 42.4 Reflect outline from the redacted subgraph: people and current relationships, then facts by week marked kept / still open / replaced / led to / because (`ReflectOutline`, unit-tested); decision reasons stay on the phone (they are the user's words)
  - _Requirements: 26.1–26.6_

- [~] 43. Context graph UI
  - [x] 43.1 Graph view: typed, directed, labelled relationship edges (coloured by family, arrows unless symmetric) distinct from dashed co-mention; relationship graph by default, co-mention on demand; "as of" month slider (entities by first mention, relationships by validity)
  - [~] 43.2 Entity page: relationships as sentences with quotes; "what changed" chains (replaced facts struck through → current) and ended relationships; remove an edge from the graph (kept as a user rejection; re-extraction never re-adds it). Not yet: re-type / add an edge
  - [ ] 43.3 Trace sheet shows the graph path; "Show on graph" highlights it
  - [x] 43.5 Graph explorer (`ui/GraphExplorer.kt`): start from a node (You, a person, Everyone, or an answer's people); entity, memory (fact) and note nodes; tap = select with a Neo4j ring (expand / open / hide), double-tap = expand, expand again = collapse; expansion walks typed relationships, INVOLVES, fact links (replaces / led to / because / fulfils) and IN_NOTE; live force layout, drag to pin, camera follows the expanded node, breadcrumb, fit, time scrubber
  - [x] 43.4 Neo4j-browser-style graph (UI v3): overview legend of node labels and relationship types with counts (tap to hide/show), captioned nodes coloured per label, edge labels along the line with arrowheads, pixel-space collision layout, zoom in/out/fit, month scrubber, node inspector (properties, relationships, open) with neighbourhood focus
  - _Requirements: 15.4a, 15.4b, 25.7, 26.6_

- [ ] 44. Benchmark the context graph
  - [ ] 44.1 `graph_questions.jsonl` (≥ 20: current-state, why, multi-hop, path)
  - [ ] 44.2 B10 harness: relation P/R; graph questions with context packet vs snippet list at equal budget; write `bench/results/context-graph/`
  - _Requirements: 23 · Bench: B10_

- [~] 45. Resurfacing: daily brief and nudges (second brain · Distil/Express)
  - [x] 45.1 Candidates (`genui/Brief.kt`): due/overdue promises (due date resolved from the promise text relative to when it was written; overdue > 14 days and undated > 30 days are stale and skipped), open promises per person, changes and kept promises this week, quiet relationships; duplicates merged; `BriefRulesTest` with a fixed today
  - [x] 45.2 Daily brief card at the top of the home timeline (A2UI `DailyBrief`, ≤ 5 items with reason; Done / Later remembered on device; tap opens the note or person)
  - [ ] 45.3 Optional on-device phrasing (`brief.v1`, foreground only) with template fallback
  - [ ] 45.4 Daily WorkManager job + one local notification (opt-in; name + short phrase only)
  - _Requirements: 27.1–27.6 · Bench: B11.1_

- [ ] 46. "Prepare me for…" briefs
  - [ ] 46.1 Subject resolution (person / project / place / appointment) via the graph; subgraph → context packet
  - [ ] 46.2 `prep.v1` on-device prompt; verifier; brief screen with citations, "Open on graph", "Add to-do"
  - [ ] 46.3 Entry points: Ask pattern "Prepare me for…", entity page button, daily-brief items
  - [ ] 46.4 Appointment variant: what changed since the last appointment + the user's own noted questions (quoted, no interpretation)
  - _Requirements: 28.1–28.5 · Bench: B11.2_

- [ ] 48. Context-graph agent (observe → decide → act → record)
  - [ ] 48.1 Graph schema: `AgentDecision`, `Card`; `BECAUSE`, `ABOUT`, `ACTED_ON`, `PRECEDENT`, `SUMMARISES` (design.md §9.4)
  - [ ] 48.2 Observers (deterministic triggers) + daily background job (observation + rule-based T0 only)
  - [ ] 48.3 `agent.v1` on-device decision call over context packet + precedents; validator (allowlist, fixed tiers, citations ⊆ packet, no repeat of rejected); executor per tier; trace writer
  - [ ] 48.4 Living entity cards (`refresh_card`, cited sentences, refreshed on subgraph change)
  - [ ] 48.5 "Why?" on every brief item / card sentence / proposal → decision trace sheet + graph highlight; agent activity screen with undo and a T0 on/off switch
  - [ ] 48.6 Scenario set (15) + B12 harness
  - _Requirements: 29.1–29.9, 25.7a · Bench: B12_
  - Note: tasks 45 (daily brief) and 46 (prep briefs) are implemented as agent outputs on top of 48.

- [ ] 49. Generative UI via A2UI (R30)
  - [x] 49.1 Add `androidx.a2ui.compose` 1.0.0-alpha02; Kept catalog (Column, Text, Card, Button, PersonCard, PathView) in `ui/a2ui/KeptA2ui.kt`; `SurfaceCompiler.person()` binds a PersonCard from the graph (v0.9 createSurface/updateComponents/updateDataModel, ~86 ms); rendered on device and the button event round-trips (`--es spike a2ui[:Name]`)
  - [~] 49.2 Kept component catalog — done: PersonCard, PathView, PromiseList, Timeline, MoneySummary (+ Column, Text, Card, Button). Not yet: LifeAreaCard, ActionPreview (agent previews still use the native ActionCard), AnswerText (cited answer stays the native OutcomeCard)
  - [x] 49.3 Surface plan + `SurfaceCompiler`. Deviation from design: no separate `ui.v1` Nano call — `SurfacePlanner` reuses the on-device parse.v1 result (intent + entities + time range) that Ask already makes, because Nano's burst rate limit (~10 calls) makes a third call per question costly. Values are bound from graph/Room queries; money excludes income and dedupes the same purchase recorded twice
  - [~] 49.4 Done: Ask renders cards above the cited answer (person, path, promises, money, timeline; "Prepare me for X" = person + open promises); events: prepare → prep question, remind → agent preview (T1, confirm first), open_note → note. Not yet: home life-area cards, daily brief; the text answer to a path question is not yet grounded in the path (needs the context packet, task 42)
  - [x] 49.5 B13 GenUI benchmark (20 requests): valid 100%, relevant 95%, value leaks 0, p50 2.0 s / p90 10.3 s — bench/results/genui/summary.md
  - [x] 49.6 GenUI writer pipeline (`genui/`): Gatherer → cloud writer (`genui.v1`, shape-only payload) → Gate (catalog contract, one repair, coverage, fallback) → A2UI compile; 19-component catalog incl. ReminderForm, EventForm, NoteForm, ExpenseForm; form submit → agent / calendar intent / note; `GateTest`
  - _Requirements: 30.1–30.8 · Bench: B13.1, B13.2_

- [x] 50. Device actions (R31) — design and decisions in `spec/agent-architecture.md`
  - [x] 50.1 Tool registry (`agent/device/DeviceTools.kt`), 20 tools with fixed tiers: flashlight, timer, alarm, alarms list, calendar event (provider, intent fallback), read calendar, free time, contact, call (dial), text and email drafts, map, directions, Wi-Fi/settings panels, media, volume, open app, photo. Calendar invites with guests left out (Kept never invites)
  - [x] 50.2 Just-in-time permissions with the reason, and a fallback intent when declined; previews with on-phone resolved details; T0 runs at once, T1 one tap, T2 the user sends
  - [x] 50.3 Audit entries for every device action; undo for flashlight, volume and calendar events (from the chat card and the activity log)
  - [x] 50.4 B14 harness (`spike/DeviceBench.kt`): 54 device requests + 20 negatives, full pipeline vs Nano alone (vs FunctionGemma when installed)
  - _Requirements: 31.1–31.6 · Bench: B13.3, B13.4_

- [x] 51. UI v3 (Gemini / Apple-style redesign)
  - [x] 51.1 Design tokens v3: grey canvas, white 28 dp cards with soft shadow, ink pills, blue accent, violet/amber/mint/red kinds, Inter, two-tone headlines (`ui/Theme.kt`)
  - [x] 51.2 Information architecture: bottom pill bar (Home · Notes · Memory · You) + round mascot assistant button (`ui/KeptHome.kt`)
  - [x] 51.3 Home (greeting, assistant card with mic, quick capture, daily brief cards, recent notes); Notes list grouped by day
  - [x] 51.4 Assistant: pastel hero with the animated mascot, suggestion chips, ink user bubbles, white answer cards, composer with photo / mic / send
  - [x] 51.5 Note page: Details / What Kept learned tabs, property rows, highlighted text, fact cards with quick actions
  - [x] 51.6 Person page and You screen restyled; A2UI catalog v3 (all 21 components: calendar date tiles, solid avatars, grey stat tiles, filled form fields, ink submit that locks after one tap)
  - [x] 51.7 Validator script check: a summary or reason in a writing system the note never uses falls back to the user's quote (`SummaryRepair` fixes stored facts at start-up)
  - [x] 51.8 Ledger metric counts identifying names only (people, places, organisations, health items) plus PII patterns

- [x] 55. AI-native: one front door (Nov 25)
  - [x] 55.1 "Tell Kept anything" box at the top of Home (type, speak, photo, document); the capture sheet and the Ask tile are no longer the way in
  - [x] 55.2 Router `SAVE` intent: "Remember that…", "Note: …", "Add a note to…" and plain statements ("Mum's birthday is 3 March") are kept at once as notes, with Undo, "I was asking" and what Kept learned as extraction finishes; Nano router gains `save` (`route.v4`: never for a request or a question); "Remember to…" / "Don't forget to…" are to-dos
  - [x] 55.3 One camera: Gemini Nano sorts each photo on the phone (`photokind.v1`: meal / document / other); only a meal goes on to Gemini in the cloud for calories; receipts and letters stay on the phone; if Nano can't look, the user picks
  - [x] 55.4 "Kept suggests" under the box: the daily brief with one tap per item: Remind me (promises), Add to calendar (appointments found in documents, next 7 days), Log lunch (someone who logs meals, at meal times), Message (someone you've gone quiet on); each opens a confirm card in the conversation
  - [x] 55.5 Kept from anywhere: launcher shortcuts (Tell / Speak / Snap), home-screen widget, Quick Settings tile, and `ACTION_ASSIST` so the user can pick Kept as the phone's digital assistant app
  - [x] 55.6 Morning brief notification (opt-in, 8:00, WorkManager; the same brief as Home; silent when empty)
  - [x] 55.8 Kept Home launcher: clock, the box (type-ahead app search + Tell Kept), Kept suggests, glance (to-dos, kcal, next appointment), dock (phone defaults or pinned), all-apps drawer with search; offered as a home app only through a disabled-by-default alias the user switches on in You, then picks in Android's settings
  - [ ] 55.7 MCP tools from other apps and services (cloud function calling, per-server consent)
  - [x] 55.9 Reflect fixed after reading a real payload (25 Nov): name parts ("Carol" of "Aunt Carol") hidden and checked by A1 everywhere; shop names from documents and unknown capitalised names tokenised; one line per purchase; no phone commands; cut summaries instead of "details withheld"; health exclusion also drops facts naming a known health item; "notes" not "diary" (`reflect.v2`); ledger metric counts name parts
  - [x] 55.11 Reflect rebuilt as a reflection, not a form (R8, R7.8): four lenses (draining, going well, people, unfinished) with on-phone counts and a period switch; "What Gemini will see" sheet (counts, leave out health / money, the exact payload with tokens marked, Kept's instructions folded); insights with headline, people and dated note links (`reflect.v3`, `Claim.headline`); the last reflection kept on the phone; Ask offers "Reflect on this" under answers about weeks or months; with health left out, facts involving a clinician are dropped too; junk relationship labels and empty facts are never sent
  - [x] 55.12 General agent tools: the phone's clock (`WorldClock`: time and date here or in ~250 places and every tz city, the gap to you; no model, nothing sent) and web search (cloud Gemini grounded on Google Search, on tap; the exact redacted question shown first, "Include <name>" for names from the notes; inline source numbers, sources, Search suggestions in a WebView; ledger `web_search`); live-information questions skip Nano's "I can't"; on a quota error, "Search Google in your browser". Blocked on the reference project: the Gemini API returned QuotaExceeded for grounding on both configured models (plain cloud calls work)
  - [x] 55.13 UI/UX audit on the phone (every screen), fixes 1–12: names match without punctuation and by their parts ("Dr Okafor", "Carol"); "latest" documents newest first; sub-pages clear the navigation bar; plurals and number formats; privacy log ("What left this phone"): plain names for every row, "no answer" keeps what was sent; timer card "Stop it in Clock"; You statuses on their own line; Home: one "Coming up" list (to-dos + this week's appointments) replaces Today + To-dos, Notes/Documents and People/Reflect pairs, "to check" only when there is something; short one-line note titles; documents named who + what (`DocNames`: "Argos receipt" · "1.7L stainless steel kettle"), paper thumbnails show the top of the page; Ask lists found documents in one compact card; To-dos folds "What Kept did for you" into one row
  - [x] 55.14 UI/UX fixes 13–19: Health week chart labels kcal (not steps), tidy meal rows, Movement card only when there's a source to connect; person page quotes only when they add something, icons for places and things; `FactText`: "the writer" → "you", empty facts hidden and never sent to Reflect; You folds the models, FunctionGemma, demo memory and model lab into "The AI on this phone"; plain footnotes ("Understood instantly on this phone", "Laid out by Gemini, which saw no names or values"); "Memory" everywhere for the graph; "All caught up" when Kept has nothing to suggest (app and Kept Home); graph edges one noun each ("friend", "aunt"), panning can't fling the graph out of view
  - [x] 55.15 Visual pass, Home first: the Tell Kept box is the one dark element (ink, white text, translucent tools; also on Kept Home); today's cards stay raised, places (Notes, Documents, Memory, Reflect) are flat bordered tiles, recent notes sit on the page; no gradient border; Ask's welcome "What's on your mind?" without the one-grey-word accent; Ask starters change nothing on the phone (timer → "What time is it in Tokyo?")
  - [x] 55.16 Visual pass, every screen: `flatCard` (white, hairline, 22 dp) for lists, settings groups, places and secondary cards; `softCard` (raised) kept for one thing per screen: Home's today cards, Health's Today card, You's "Kept lives on this phone", facts to check, Reflect insights, answers in Ask
  - [x] 55.17 Dated screens rebuilt: "Your targets" editor (live target on top, number tiles, segmented choices, activity bars with plain descriptions, steps −/+, own target behind a switch, one Save) and its Health card; soft fields replace outlined boxes (weight, meal name, typed meal); shared `SoftField`, `SubpageBar`, `InkPill`, `ChoicePill`, `EditSheet`; New note (white page, Keep pill) and Voice note restyled; note / to-do edit and Delete everything as sheets; "What left this phone" in Kept's own layout (headline number, three counters, one list); consent and Deep look in Kept style; welcome screen rewritten in plain words ("Remembers for you. Tells no one.", what's ready, the optional demo); note titles no longer stop at "Dr." or "2.5"
  - [x] 55.18 Colour and touch: `Fur` palette from the mascot's fur; `pageWash` gives each page its own soft wash across the top (Home rainbow, Notes blue, Health mint, Documents mint/sky, To-dos amber/pink, Memory violet/blue, Reflect blue/violet/mint, You violet/pink, privacy mint/blue, welcome all four, person page by type); `cardWash` on Home tiles (the colours of the page each opens), the health card, Reflect's lenses and You's top card; the Tell Kept box glows with the mascot's colours behind the ink; `pressBounce` on cards and tiles; a ticked to-do fills green and springs before it goes; Home's health rings sweep in once on opening
  - [x] 55.10 On-phone test pass of 55.1–55.8: Undo deletes for good (note, orphan facts and entities, photo); suggestions marked done only on Confirm; newest answer scrolled into view; Ask shortcut opens the keyboard; launcher clock follows 12/24 h

- [x] 54. Health: meals, movement and goals (Nov 23)
  - [x] 54.1 `HealthProfile`, `FoodEntry`, `WeightEntry`, `ActivityDay` (DB v4, auto-migration keeps data); Delete everything also removes meal photos and stored PDFs
  - [x] 54.2 `HealthMath`: Mifflin-St Jeor resting energy, activity factor, goal ± weekly rate, safe floor (1,200 / 1,500 kcal), steps → kcal, BMI
  - [x] 54.3 Meal photo → Gemini in the cloud (`food.v1`, `FoodAnalysis`, photo only, ledgered), Nano fallback; typed meals sealed; `FoodCheck` verifies totals, macros and ranges; portion and meal chosen before logging
  - [x] 54.4 Health Connect (steps, active calories, exercise, weight; read only) + phone step counter fallback; permission rationale screen
  - [x] 54.5 Health screen: today ring, macros, burned, meals, 7-day chart, movement, weight trend, profile and goals sheet
  - [x] 54.6 Health agent: `HealthRules` (log food, log weight, questions → answers computed in code), router `HEALTH` intent, open questions → Nano over `HealthContext` (`health.v2`, on the phone)
  - [ ] 54.7 B17: meal-photo estimates on real photos against labelled calories
- [x] 53. Documents and photos: keep, type, retrieve
  - [x] 53.1 Capture: share images and PDFs (one or several), "Add a document" (PDF or scan), PDF pages rendered (PdfRenderer) and read with on-device OCR; private storage
  - [x] 53.2 `NoteDoc` table (DB v3, auto-migration keeps data): type (receipt, medical, prescription, ticket, invoice, warranty, letter, ID, photo, other), title, printed date, merchant, total, appointment
  - [x] 53.3 `DocReader`: weighted cue words decide the type when confident; Gemini Nano (`doc.v1`, text + image) fills the details and breaks ties; appointments found by rules and resolved on the phone
  - [x] 53.4 `DocQuery` + `DocFinder`: what (type/kind) · about (content words) · when (date range) → filter, then rank (content words, hybrid ranker, recency), relaxing the type filter if nothing matches
  - [x] 53.5 Result cards (thumbnail, why this one, highlighted words, Open, "Add … to calendar" → device agent T1); note page shows PDF pages and document details
  - [x] 53.6 B16: 8 synthetic documents through the real pipeline, 18 requests (6 held out)
  - [ ] 53.7 Video (keep + audio transcript + text from key frames)

- [x] 52. Agents behind one assistant (`spec/agent-architecture.md`)
  - [x] 52.1 Router: rules first, Gemini Nano (`route.v1`) for the rest → device / Kept action / memory / general
  - [x] 52.2 Device agent: rules → FunctionGemma 270M on LiteRT-LM (optional, its 7 tools) → Nano structured output (`device.v1`) → cloud Gemini function calling on tap (redacted, ledger); validator resolves dates on the phone and asks instead of guessing; follow-up replies finish a request
  - [x] 52.3 General agent: Nano on the phone (`general.v1`), cloud on tap (redacted, ledger); never sees notes
  - [x] 52.4 Assistant mic = live on-device speech recognition into the conversation
  - [x] 52.5 Fix: `DateResolver` read "7am" as 7 pm
  - [x] 52.6a Several phone commands in one message, split by rules (each part must parse completely; messages and events are never split); one card per step, run in order; browser + site and app + search merge into one step (Nov 24)
  - [ ] 52.6b Model-planned and mixed-agent plans (cloud function calling, checklist preview)
  - [x] 52.8 Websites and in-app search: `open_website`, `search_in_app` (`WebTargets`: YouTube, Spotify, Amazon, eBay, Google, Play Store, Wikipedia…); shopping opens results only (Nov 24)
  - [x] 52.9 Fixes: "add a note to call…" is a note, not a call; saved notes drop the command words; "call my parents" asks who; calendar and contact "add …" commands no longer read as food (regression from task 54)
  - [ ] 52.7 Smart-home lights via Google Home APIs

- [x] 47. Second-brain positioning in README, Devpost text and video script (Capture → Organise → Distil → Express; "a second brain that decides with you, and shows why")

- [ ] **Checkpoint CG** — "How is Tom connected to Rosa?", "Did I take the Kemp Town flat?" (current state + change), "Why did I decline Leeds?" (chain), "What's Daniel's sister's number?" all answered on-device with graph paths shown; B10 targets met or gaps documented.

---

## Phase 6 — Benchmarks and video (Nov 26–27)

- [ ] 28. Run the full benchmark suite
  - [ ] 28.1 B1–B9 on the reference device (`./gradlew connectedAndroidTest -Pbench=true`)
  - [ ] 28.2 Fix the top failures (prompt versions via Remote Config, ranker weights, validator rules); re-run affected benchmarks
  - [ ] 28.3 Generate `bench/report.md` (targets vs results, B2 baselines, B9 comparison)
  - _Requirements: 23.1–23.3 · Bench: B1–B9_

- [ ] 29. Produce the video
  - [ ] 29.1 Pre-download models; enable quota bypass; load demo memory; rehearse twice in airplane mode
  - [ ] 29.2 Record screen captures per scene (design.md §17); voice-over of the Maya hook — script + shot list in docs/video-script.md; recording is yours
  - [ ] 29.3 Architecture slide and benchmark card
  - [ ] 29.4 Edit to ≤ 3:00, English, captions; upload to YouTube as public
  - _Requirements: 24.5_

- [ ] **Checkpoint 6** — Video uploaded and public; benchmark report generated.

---

## Phase 7 — Submission (Nov 28–29)

- [ ] 30. Prepare the repository
  - [x] 30.1 README: problem and story, how Firebase AI Logic hybrid is used (routing table), architecture diagram, privacy model and honest limits, benchmark results, setup (Firebase project, `google-services.json`, App Check debug token, AICore Developer Preview, model downloads), demo memory, no-Nano mode, disclosure of AI coding tools and any templates — draft done; update benchmark numbers + Firebase status before submitting
  - [ ] 30.2 Verify Apache-2.0 license appears in the GitHub About section; repo public
  - [ ] 30.3 Secret and PII scan of the repo (no keys, no real personal data)
  - [ ] 30.4 Build a release (or debug-signed) APK and attach it to a GitHub release
  - _Requirements: 24.3, 24.4, 24.6, 24.7_

- [ ] 31. Submit on Devpost
  - [x] 31.1 Platform: Android; title, tagline, short and long description (requirements.md Introduction) — draft in docs/devpost.md
  - [ ] 31.2 Video link, repo link, APK/testing instructions
  - [ ] 31.3 Submit; verify the submission page; screenshot confirmation
  - _Requirements: 24.5, 24.6, 24.8_

- [ ] **Checkpoint 7 — Submitted before Nov 29 end of day.** Nov 30 is buffer only (deadline 2:00 PM PT).

---

## Optional (P2) — only after Checkpoint 6

- [ ]* 32. Multi-step cloud agent: tool declarations, redacted context with `[NOTE_n]` tokens, plan preview, execute, rollback
  - _Requirements: 21.1–21.4_
- [ ]* 33. Image-vector search with multimodal EmbeddingGemma 2 ("find the photo of…")
  - _Requirements: 22.1_
- [ ]* 34. Read answers aloud with Android `TextToSpeech`
  - _Requirements: 22.2_
- [ ]* 35. SQLCipher encryption at rest with Keystore key
  - _Requirements: 22.3_
- [ ]* 36. JSON export; opt-in content-free usage counters
  - _Requirements: 22.4_
- [ ]* 37. Google Account Quota request (Sprint 3) — only if paid models are needed; deadline **Wed Nov 25, 10:00 AM PT**

---

## Traceability summary

| Requirement | Tasks |
|---|---|
| R1 Capture | 7, 6.2 |
| R2 Voice | 5.2, 7.3, 7.4 |
| R3 Durable processing | 8 |
| R4 Extraction | 5.1, 9 |
| R5 Validation | 9.2, 24 |
| R6 Retrieval | 5.3, 5.4, 10, 11 |
| R7 Ask | 13, 25 |
| R8 Reflect | 16 |
| R9 Redaction | 12, 16, 17 |
| R10 Transparency | 9.5, 13.4, 15 |
| R11 Models | 1, 3.6, 26.3, 27.1 |
| R12 Agent | 19 |
| R13 Photos | 20 |
| R14 Entity review | 9.3, 24.1 |
| R15 Memory & graph | 22, 23 |
| R16 Corrections | 24 |
| R17 Deep look | 17 |
| R18 Remote Config | 21 |
| R19 No-Nano | 26.1 |
| R25 Context graph | 38, 39, 40, 41, 43 |
| R26 Graph-grounded context | 42, 43.3 |
| R27 Resurfacing | 45 |
| R28 Prep briefs | 46 |
| R29 Context-graph agent | 48 |
| R30 Generative UI (A2UI) | 49 |
| R31 Device actions | 50 |
| R20 Delete all | 26.2 |
| R21 Cloud agent (P2) | 32 |
| R22 Stretch (P2) | 33–36 |
| R23 Benchmarks | 4, 5, 14, 18, 19.6, 20.5, 28 |
| R24 Compliance | 2, 3, 29, 30, 31 |
