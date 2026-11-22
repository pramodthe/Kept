# Devpost submission text (draft)

**Title:** Kept — Remembers for you. Tells no one.
**Platform:** Android
**Tagline (≤ 200 chars):** A private memory for your life: Gemini Nano on your phone turns notes, voice and photos into a cited, searchable memory — and the cloud only ever sees redacted text.

## Short description

Kept is a private memory for your life. Speak, type, share or snap anything; Kept understands it on your phone with Gemini Nano through Firebase AI Logic, answers questions with the exact note each answer came from, turns promises into reminders you approve, and only ever sends the cloud redacted, previewed text — never your name, never your words.

## Inspiration

Maya (a persona) is 31, a designer, and has epilepsy. After a seizure she loses time — who she met, what she promised, what changed before her next appointment. The AI tools that could help all need her raw diary, which holds her diagnosis, her friends' secrets and her money. Kept is built for everyone whose life is worth remembering but too private to upload.

## What it does

- **Capture without organising:** text, voice (on-device transcription), shared text, photos/receipts (on-device OCR + Nano with the image).
- **On-device memory:** Gemini Nano extracts people, promises, decisions, purchases and feelings into a knowledge graph stored on the phone. Every fact is backed by an exact quote, or it is dropped.
- **Ask:** hybrid retrieval (meaning + keywords + a two-hop graph) and a cited answer; tap any citation to see the quote, the note, the date and why it was found; "Show on graph" highlights the path.
- **Agent:** "Remind me to call Daniel Thursday at 6" → the model proposes, on-device code validates and resolves the date → preview → confirm → audit log → undo.
- **Reflect (cloud, consented):** a redacted, quote-free outline of your weeks goes to cloud Gemini only after you see the exact payload; names are restored on your phone.
- **Privacy ledger:** every cloud-capable request, its exact payload, and a recomputed "Unredacted text sent: 0 characters".

## How we built it

- **Firebase AI Logic hybrid inference** with an explicit routing table: raw text is `ONLY_ON_DEVICE` (extraction, receipts with bitmap, question parsing, agent tool calls); answers are `PREFER_ON_DEVICE` over redacted context; Reflect and Deep look are `ONLY_IN_CLOUD` over redacted payloads. `@Generable` schemas for on-device structured output; `inferenceSource` drives the On-device / Cloud badges. App Check protects the cloud endpoint; Remote Config holds the policy (model option, cloud model, ranker weights, feature flags).
- **Privacy by type:** cloud-capable calls accept only a `CloudPayload` with a private constructor; `CloudPayload.seal()` pseudonymises names, tokenises PII reversibly and runs leak assertions — failures are blocked and logged.
- **On-device stack:** Kotlin + Jetpack Compose, Room (graph tables, recursive CTE, FTS4), EmbeddingGemma 300M via MediaPipe (256-d Matryoshka), brute-force vector search, WorkManager, a durable job queue with a foreground drainer (Nano runs only in the foreground), ML Kit OCR, the platform on-device speech recognizer.
- **Spec-driven:** requirements → design → tasks, with benchmarks B1–B9 on a 40-note synthetic golden set.

## Challenges

- Gemini Nano enforces a burst rate limit and refuses background use — we built a durable queue that drains only in the foreground and pauses automatically.
- A 4k-token on-device context: the graph + hybrid ranker select the ~2k tokens that matter.
- Our own leak assertion caught a real bug (a relationship label naming another person) during benchmarking — exactly what it is for.
- Nano's safety filter refused a harmless request ("I've paid Priya back") — deterministic on-device fallback.

## Accomplishments

Hybrid retrieval Recall@5 95% (vs 90% keyword-only), agent actions 10/10 exact, receipts 15/15, Ask in 5.4 s fully on-device, and a verifiable "0 characters unredacted" claim.

## What we learned

Small on-device models are excellent at *structuring* and weak at *synthesis*; giving them a graph and strict code around them (validation, dates, allowlists) is what makes them trustworthy.

## What's next

Better multi-source answers (cloud comparison B9), multimodal EmbeddingGemma 2 photo search, encryption at rest, export.

## Built with

kotlin, jetpack-compose, firebase-ai-logic, gemini-nano, gemini, firebase-app-check, firebase-remote-config, room, workmanager, mediapipe, embeddinggemma, ml-kit, android

## Links

- Repo: https://github.com/pramodthe/Kept
- Video: (YouTube link)
- APK / testing: see README → Setup (requires a Gemini Nano-capable phone with a locked bootloader)
