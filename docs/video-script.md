# Kept — 3-minute video script

Target ≤ 3:00, English, captions on. Record the phone screen with `scrcpy --record kept.mp4` (or the phone's screen recorder); voice-over recorded separately.
Ratio rule: about one health beat in six. Everything shown is synthetic demo data — say so on screen once.

## Before recording (checklist)

- [ ] Phone: models ready (Settings & status shows Gemini Nano AVAILABLE, EmbeddingGemma ready), Kept fully processed (no "Organizing…" banner).
- [ ] Demo memory loaded (⋮ → Load demo memory) and processed; Do Not Disturb on; battery > 50%; dark mode.
- [ ] Firebase project attached (for the Reflect scene); App Check debug token registered.
- [ ] Rehearse the airplane-mode scenes twice — Nano has a burst rate limit; leave ~10 s between questions.
- [ ] Pre-take the receipt photo off-camera if the live shot is unreliable (use the gallery picker on camera).

## Scenes

| Time | On screen | Voice-over (approx.) |
|---|---|---|
| 0:00–0:20 | Black title card → Maya photo-free text card: "Maya, 31, graphic designer, epilepsy." Quick cuts: café, phone, neurologist letter (stock or text only). Title: **Kept — Remembers for you. Tells no one.** | "After a seizure, Maya loses time. A man says 'good to see you again' — she doesn't know him. Her neurologist asks what changed — she guesses. She won't upload her diary to an AI: it holds her diagnosis, her friends' secrets, her job. So the gaps stay gaps." |
| 0:20–0:40 | Timeline → 🎤 → speak: *"Daniel's sister has a flat in Kemp Town, call him Thursday. Paid Priya back forty quid."* → note opens, "Organising…" → facts appear with green **On-device** badges and highlighted quotes. Then 📷 → receipt → caption line. | "Kept is a memory, not a notes app. I just talk. Gemini Nano, on this phone, pulls out the people, promises and money — each with the exact words it came from." |
| 0:40–1:05 | Swipe down → **airplane mode on**. Ask: *"Who is Daniel?"* → cited answer → tap [n] → trace sheet (quote, date, "memory graph (direct)") → **Show on graph** → Daniel ↔ Priya ↔ Rosa ↔ Kemp Town flat highlighted. | "Airplane mode. Ask about anyone. The answer cites the exact note, and shows why it was found — the graph links Daniel to Priya and to his sister's flat." |
| 1:05–1:25 | Ask: *"Remind me to call Daniel Thursday at 6"* → preview card (Call Daniel · Thu 18:00 · Person: Daniel · On-device) → **Confirm** → **Undo** → Confirm again. | "When I ask it to do something, the model only proposes. Code on the phone checks it, works out the date, and shows me exactly what will happen. Nothing runs until I confirm — and everything can be undone." |
| 1:25–1:40 | Ask: *"Did I pay Priya back?"* → £40, Nov 2 [n]. Ask: *"Find the desk-lamp receipt"* → photo result. | "Money, things, photos — all one memory." |
| 1:40–1:55 | Ask: *"What should I tell Dr. Okafor at my next appointment?"* (or the seizure/sleep question) → cited answer. | "And when it matters most, she has answers instead of guesses — without her health history leaving the phone." |
| 1:55–2:30 | **Airplane mode off.** ⋮ → Reflect → *"What's been draining me lately?"*, Leave out: Health → **Preview what will be sent** → payload shows `[PERSON_1]`, `[ORG_1]`, weeks, no quotes → **Send redacted** → insight with real names, **Cloud · redacted** badge. | "Some questions need a bigger model. Kept builds a redacted outline — tokens instead of names, no quotes, health left out — and shows it to me first. The cloud sees structure, never my words. Names come back only on my phone." |
| 2:30–2:45 | Tap the green privacy strip → **Privacy ledger**: "Unredacted text sent: 0 characters", open a payload. Then the benchmark card (slide). | "Every request that could reach the cloud is in the ledger — and it counts any unredacted character that ever left. Zero." |
| 2:45–3:00 | Architecture slide (README diagram) → closing card. | "Hybrid by design: raw text stays on-device, only redacted text can travel. Maya stopped guessing. Kept remembers for her — and tells no one." |

## Benchmark card (slide)

- Retrieval Recall@5: **hybrid 95%** vs keyword 90% vs vector 80%
- Agent actions exact: **10/10** · Receipts fields: **15/15**
- Ask end-to-end p50 **5.4 s on-device** · vector search 10k in **2.2 ms**
- "Unredacted text sent: **0 characters**"
- Footnote: synthetic data, reference device realme GT 7 Pro.
