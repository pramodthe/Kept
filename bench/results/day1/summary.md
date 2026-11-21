# Day 1 — Extraction spike (B1 partial, B8 partial)

Device: realme GT 7 Pro (RMX5011, SM8750), Android 17 · On-device model: `OnDeviceModelOption.STABLE` → **nano-v4-fast** · Mode: `ONLY_ON_DEVICE` · 10 Maya notes (`testdata/maya/notes.jsonl`)

| Metric | extract.v1 | **extract.v2** | Checkpoint-0 bar |
|---|---|---|---|
| Structured-output validity | 90% (1 policy-check error) | **100%** | ≥ 90% ✅ |
| Quotes exact substring | 86.7% (+13.3% tolerant) | **96.3%** (all locatable) | ≥ 75% ✅ |
| Facts per note | 1.7 | **2.7** | — |
| Ungrounded entities (not in note) | several (copied from prompt examples) | **0** | 0 ✅ |
| Latency p50 / max | 9.1 s / 13.9 s | **7.7 s / 10.4 s** | ≤ 10 s p50 ✅ |
| On-device calls | 9/9 | **10/10** | — |
| Hello (on-device, 1 word) | 190 ms | — | — |
| Warm-up | 698 ms | — | — |

**v1 → v2 changes:** placeholder examples (the model copied persona names from examples into unrelated notes), "most notes contain 2–6 facts", explicit Event/Observation guidance for health and habits, split payment + to-do, entities must appear in the note; retry on ErrorCode 9 (busy/quota) and 11 (policy check); guard against duplicate runs on activity recreation.

**Remaining issues (for extract.v3 / Validator):**
- Type confusion: "took medication late" → Instruction (should be Observation); "messaged Tom" → Commitment; "Tom requested an answer" → Decision.
- Misses: Tom in n10 ("Tom asked for the Leeds deck"), merchant name on receipt (n08), "sister has a flat in Kemp Town" (n07).
- Amounts dropped from Purchase summaries (£24, £40) → add "include amounts".
- Entity noise: "sleep", "seizures", "Sunday" as entities → filter by type/stoplist in Validator.

**Decision: GO.** Raw results: `raw/extraction-stable-20261122-001936.json` (v2), `raw/bench/*` (v1).
