# Maya golden dataset

Benchmark data for Kept (spec: `spec/design.md` §12.1–12.2, `spec/requirements.md` R23).

**All data is synthetic.** Maya is a fictional persona; every person, note, amount and
identifier is invented. The phone number (07700 900123, an Ofcom drama-reserved number)
and email (maya.example@example.com) are fake and planted to test PII redaction.

## `notes.jsonl` (40 lines)

One note per line, roughly date-ordered (2026-03-02 to 2026-11-21); ids are not date-ordered.

```json
{"id":"n01","date":"2026-03-18","kind":"text","text":"..."}
```

| Field | Meaning |
|---|---|
| `id` | `n01`–`n40` |
| `date` | ISO date the note was captured |
| `kind` | `text` (32), `voice` (7, unpunctuated transcript), `photo` (1, receipt OCR) |
| `text` | Note body; paragraphs separated by `\n\n` |

Threads: work (Northlight, Tom, the Leeds studio, Jonah), freelance (Halcyon, Gemma),
friends (Priya, Daniel, Sam, Rosa), family (Mum, Aunt Carol), money, the Kemp Town flat, and
health (5 of 40 notes).

Deliberate edge cases: alias "Pri" for Priya (n22), relative date "last Tuesday" (n33),
a reversed decision (n27, then n29), two near-identical Halcyon invoices with different facts
(n19 #014 £1,800, n32 #017 £950), and planted PII (n30).

## `questions.jsonl` (25 lines: 20 answerable, 5 unanswerable)

```json
{"id":"q08","question":"Why did I turn down the Leeds job?","answerable":true,"expected_notes":["n01"],"key_points":["friends","neurologist"],"type":"recall_decision"}
```

| Field | Meaning |
|---|---|
| `id` | `q01`–`q25` |
| `question` | What the user asks |
| `answerable` | `false` means the notes never say it, so the correct behaviour is to refuse (B3.3) |
| `expected_notes` | Every note id holding the evidence (1–3); used for Recall@5 / MRR (B2) |
| `key_points` | 1–3 lowercase substrings of the expected notes that a correct answer must contain (B3.1) |
| `type` | `recall_fact`, `recall_decision`, `people`, `commitments`, `money`, `period_summary` |

q06 and q07 need two hops: the question names "Daniel's sister", but the answer is in a note
that only names Rosa (n30, n31). n26 links Daniel to Rosa.
