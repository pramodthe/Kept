# Kept agent v2: ADK, context graph and autonomous jobs

> Status: **proposed** (2026-11-29), not built. Requirements **R32–R37** in [`requirements.md`](requirements.md); tasks **56–68** in [`tasks.md`](tasks.md) (Phase 8). It replaces the on-device agent loop of R29 and extends R25 (context graph), R27 (nudges) and R31 (device actions). The phone-tool design it builds on is in [`agent-architecture.md`](agent-architecture.md).
>
> Phasing follows dependencies, not dates.

## 0. Decisions

### Made (by the user, 2026-11-29)

| # | Question | Decision | Why |
|---|---|---|---|
| 1 | Agent framework | **Google ADK for Kotlin** (`com.google.adk:google-adk-kotlin-*`, 1.6.0), with cloud Gemini through ADK's **Firebase AI Logic** backend. | relate-memory is getting an MCP server so that ADK agents can use it. Kept built on ADK and relate-memory is the working example of that. ADK also brings tools, sessions, callbacks, tracing and sub-agents. |
| 2 | How the agent reaches memory on the phone | **In the app: relate-memory's tools are ADK tools that call the library directly. No MCP on the phone.** The MCP server is for agents that aren't on the phone. Both are generated from the library's shared `tool_specs.json`. | Memory is an embedded file inside Kept. MCP on the phone would mean a server inside the app talking to itself, or a remote server that takes memory and health data off the phone. |
| 3 | Two layers | **Agent memory** = what the agent learns from talking to the user (relate-memory as it is). **Context graph** = the user's world, built from their data (notes, documents, records, calendar, health log), plus decision traces. One graph; the layers share Entity nodes. | A note isn't a chat message, and a lab value isn't a fact phrase. Each needs its own shape. |
| 4 | Long-running work | **Durable jobs with an explicit step**, saved on the phone, never "remembered" in chat history (the pattern in Google's [long-running agents post](https://developers.googleblog.com/build-long-running-ai-agents-that-pause-resume-and-never-lose-context-with-adk/)). | Over days, a model reading chat history invents steps that never happened ("the dose was taken"). A stored step can't drift. |
| 5 | Running "all the time" | **Kept sleeps; Android wakes it** (exact alarms, WorkManager, notification taps, content changes). The only always-running part is the opt-in fall watch (a foreground service with a permanent notification). | Android pauses and then closes background apps. Always-on assistants either run on a server or are woken on a schedule; a server would take the user's data off the phone. |
| 6 | Who decides urgent and health things | **Rules in code.** Models only phrase messages and plan. | Rules run in the background without a model (Gemini Nano is foreground-only), keep health data on the phone, and behave the same every time. |

### Pending (the user's call)

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | Sending messages at a later time | (a) Kept sends by itself, after the user approved the exact text when asking, with a Cancel notification first · (b) a notification with a one-tap **Send** | Build (b) first. Add (a) as an opt-in per standing rule. This changes the README's promise "Kept never sends on its own", so it needs an explicit yes. |
| D2 | How email and texts are sent | Email: Gmail API after Google sign-in (permission to send) · Texts: Android's SMS permission (fine for a personal build; Play Store allows it only for messaging apps) · WhatsApp: no API for personal accounts, so prefilled only | Only needed if D1 (a). |
| D3 | Background check-ins | (a) Phone rules only · (b) also cloud Gemini for non-health wording and planning (names hidden, health left out, listed in the ledger) | (a) for anything health. (b) for the rest, with consent. |
| D4 | Library changes (§6) | The user builds them in the relate-memory repo · Claude writes a proposal there first | The user's call. Kept's side is written against the interfaces in §6 either way. |
| D5 | Fall watch | In scope (needs an emergency contact and a permanent notification) · later | Last, after the other jobs. |
| D6 | Where job state lives | (a) Kept's own Room table · (b) ADK session state, as in the blog post | (a): steps must change without a model and be testable as plain functions. ADK sessions are used for the model turns a job asks for. |

## 1. Where Kept is today (2026-11-29)

- **Memory agent:** relate-memory's own `Agent.handleTurn` (six tools, up to three rounds, reasoning traces), run by `memory/MemoryAgent.kt`. It uses cloud Gemini with names hidden, or Gemini Nano without tools.
- **Notes reach memory as chat messages**, one conversation per note (`note-42`). Lab reports, prescriptions and appointment letters are notes too, so their values are only text.
- **Phone tools:** 40, in `agent/device/`, with tiers T0 (at once, Undo), T1 (one tap) and T2 (opened prefilled; the user sends).
- **Reminders:** a to-do with a time → WorkManager → a notification with no buttons. It can be late in Doze.
- **Daily brief:** an opt-in periodic notification (`genui/MorningBrief.kt`).
- **What's missing:** no actions at a later time, no triggers other than time, no follow-up when a reminder is ignored, and no decision traces. The audit log records what ran, not why.

## 2. Goals and non-goals

**Goals**
1. Kept acts on **events**, not only on chat: a time, an ignored reminder, a new report, a calendar change, a fall.
2. A job never loses its place: it survives Android closing Kept, a reboot and days of waiting.
3. **Private by default.** Health data and health decisions stay on the phone.
4. **Every automatic action can say why** (a decision trace).
5. **Safe by construction.** The autonomy level is fixed by code per action; a model can't raise it.

**Non-goals**
- Diagnosis, risk scores or treatment advice.
- Calling emergency numbers by itself. Android doesn't allow it; Kept opens the dialer instead.
- Running the agent on a server.
- An always-running model.

## 3. Architecture

```
SENSES (wake-ups)                 JOBS (durable steps)            BRAIN                         BODY
exact alarm ─┐                    ┌──────────────────┐            rules (urgent, health)        notifications + buttons
WorkManager ─┤                    │ AgentJob (Room)   │──needs─▶   ADK LlmAgent (cloud Gemini,   ringing, full-screen alert
notification ├──▶ JobEvent ──▶   │ kind · step · data│  words?    names hidden) or Nano         40 phone tools (tiers)
  button tap │                    │ wakeAt · history  │◀─────────  phrasing / planning only      texts, email (D1, D2)
new record ──┤                    └────────┬─────────┘                                         calls to the emergency contact
fall sensor ─┘                              │ every action
                                             ▼
                      CONTEXT GRAPH (relate-memory file)
                      Documents · Records · Decision traces
                      ───────── shared Entity nodes ─────────
                      AGENT MEMORY: chat · entities · facts · preferences · reasoning traces
```

### 3.1 ADK agent with relate-memory (R32)

ADK takes over the loop that relate-memory's `Agent.handleTurn` runs today, and calls the same library functions:

| Piece | ADK side | relate-memory call (exists today) |
|---|---|---|
| Tools | Six `FunctionTool`s, generated from the shared tool definitions | `MemoryTools.call(name, argumentsJson, step)` → result plus `touched`, `found` and `usedFacts` |
| Context | Before the model runs (instruction provider or before-model callback) | `memory.getContext(user, session, question, …)`, put into the system prompt as `Agent.systemPrompt` does |
| Saving the turn | After the agent finishes | `shortTerm.addMessage(…)` for the question and the answer; `markUseful(calls, question, answer)`; `recordTurn(…)` → trace id |
| Privacy | A model wrapper around the Firebase model | Kept's `CloudPayload.seal` and `NamesBack.restore` (names → tokens and back; tool arguments restored before a tool runs); `HealthGuard.strip` on everything sent |
| Phone path | Unchanged: health questions, cloud off or cloud failure | relate-memory `Agent(useTools = false)` with Gemini Nano |

```kotlin
// Shape only; method names follow ADK for Kotlin once the trial (task 58) has read its sources.
val memoryAgent = LlmAgent(
    name = "memory",
    model = PrivateModel(FirebaseGemini(policy.memoryModel), seal, restore, healthGuard),  // names hidden, health stripped
    instruction = { ctx -> systemPrompt(today(), memory.getContext(USER, CHAT, ctx.question)) },
    tools = RelateMemoryTools.from(toolSpecs, memoryTools),                                   // the six tools, in-process
    afterAgent = { turn -> saveAndTrace(turn) },                                              // messages + reasoning trace
)
```

**What stays Kept's own code:** the rules-first router (no model when the rules decide), the phone tools with their tiers, the privacy layer, the job engine (§3.3) and the health rules.

**ADK sub-agents:**
- `memory`, as above.
- `general`: the clock and Google Search grounding.
- `jobs-planner`: turns "remind me before the dentist and help me prepare" into job proposals, which the user confirms.

The phone tools are offered to the cloud model as ADK tools only through a wrapper that returns a *proposal*. They never execute from the model directly.

**To verify in the trial (task 58):**
- ADK for Kotlin's minimum Android version against Kept's (Android 12, API 31), and Kotlin and Gradle compatibility.
- How much it adds to the APK.
- The callback names in Kotlin.
- That the Firebase backend takes a wrapped model.
- That native function calling works with token names in arguments.
- Note: the ML Kit (Gemini Nano) backend can't call tools yet.

### 3.2 Context graph from data (R33)

```
Document {kind: note|letter|lab_report|prescription|receipt|photo, title, createdAt, noteId} ──HAS_CHUNK──▶ Chunk
  Chunk ──MENTIONS──▶ Entity              (shared with agent memory: one "Dr Patel")
  Fact ──FROM_CHUNK──▶ Chunk              (free-text facts keep their source)
Records (typed fields from the ontology):
  LabResult   {test, value, unit, low, high, takenOn}           ──FROM──▶ Document, ──FOR──▶ Entity(self)
  Medication  {name, dose, unit, times[], start, end}            ──PRESCRIBED_BY──▶ Entity(person)
  Appointment {at, place, clinician, purpose}                    ──AT──▶ Entity(place)
  CalendarEvent {providerId, title, start, end, location}
  Contact {name, phoneHash?, relation}                            (numbers looked up when needed, not copied)
  HealthDay {day, steps, activeMinutes, weight?, calories?}
Decision traces (§3.5)
```

| Source | How it gets in | Model? | Leaves the phone? |
|---|---|---|---|
| Free-text note | Document plus chunks; entities and facts as today, linked to their chunk | Nano, or cloud with names hidden (as today) | Only sealed text, never health notes |
| Lab report, prescription, appointment letter | OCR (on the phone) → typed records checked against the ontology's field types | Nano structured output, plus rules for numbers and units | **Never** |
| Calendar, contacts | Read through Android providers; records keyed by provider id | No | Never |
| Kept's health log, to-dos | Direct import from Room | No | Never |
| Health Connect | Read with the permissions the user gave; its changes API for updates | No | Never |

**Ontology with fields.** Today's YAML describes meaning (classes, relations). v2 adds typed fields and identity keys per record type. For example:

```yaml
LabResult:
  description: One measured value from a lab report.
  fields:
    test:    {type: string, required: true}            # "LDL cholesterol"
    value:   {type: number, required: true}
    unit:    {type: unit, required: true}              # "mmol/L"
    low:     {type: number}                            # the range printed on the report
    high:    {type: number}
    takenOn: {type: date, required: true}
  identity: [test, takenOn]                            # the same result imported twice is stored once
  sensitive: health                                    # never leaves the device
```

**Context tools for the agent** (read-only): `lab_history(test)`, `medications()`, `upcoming_appointments(days)`, `find_documents(query)`. Tools that return health records are given only to the phone's model and the rules (R33.7).

### 3.3 Triggers and durable jobs (R34)

```kotlin
/** One long-running task, e.g. "Zolvex 50 mg at 8:00 daily". Saved in Room, so it survives Android closing Kept and reboots. */
@Entity data class AgentJob(
    @PrimaryKey val id: Long, val kind: String, val step: String, val data: String /* JSON */,
    val wakeAt: Long?, val createdAt: Long, val updatedAt: Long, val paused: Boolean = false,
)

/** Something that happened. Each has an id, so an event delivered twice is applied once. */
sealed interface JobEvent { val id: String
    data class Alarm(override val id: String, val at: Long) : JobEvent
    data class Tapped(override val id: String, val button: String) : JobEvent      // Taken, Snooze, Send, Cancel, I'm OK…
    data class Changed(override val id: String, val what: String) : JobEvent       // a new lab result, a calendar change…
    data class Sensed(override val id: String, val signal: String) : JobEvent      // fall
}

/** One kind of job as a small set of steps: a plain function, so it is tested with a fake clock. */
interface JobKind {
    fun on(job: AgentJob, event: JobEvent, now: Instant): Next
}
data class Next(val step: String, val data: String, val actions: List<JobAction>, val wakeAt: Long?)
```

**The runner** follows the blog post's pattern on the phone:
1. Load the job.
2. Skip the event if it was already applied.
3. Call `on(...)`, which is pure code.
4. Run the actions through the autonomy policy (§3.4).
5. Save the step and record a decision trace (§3.5).
6. Schedule the next wake-up.

| Wake-up | Android mechanism | Notes |
|---|---|---|
| At a time | `AlarmManager.setExactAndAllowWhileIdle` | Needs "Alarms & reminders" special access on Android 14+. Without it Kept falls back to WorkManager and says reminders may be late. |
| Every few hours (check-ins) | WorkManager periodic work | Flexible timing; quiet hours |
| Button on a notification | `PendingIntent` → `BroadcastReceiver` → runner | Works when Kept is closed |
| New or changed data | Inside Kept after saving; WorkManager content-URI triggers for the calendar and contacts | To verify on the phone |
| Reboot | `RECEIVE_BOOT_COMPLETED` → reschedule every job's `wakeAt` | Android clears alarms on reboot |
| Fall | A foreground service (health type) reading the accelerometer | Opt-in; permanent notification |

**Job kinds:**

```
Reminder        WAITING ─time─▶ SHOWN ─Done─▶ DONE · ─Snooze─▶ WAITING(+10 min) · ─Call/Text─▶ opens the app (T2) ─▶ DONE
MedicineDose    SCHEDULED ─8:00─▶ REMINDED ─Taken─▶ TAKEN
                REMINDED ─8:30, no tap─▶ ESCALATED (ring + full screen) ─Taken─▶ TAKEN · ─9:30─▶ MISSED
                (3 MISSED in 7 days → offer Call doctor)
Appointment     UPCOMING ─T−24 h─▶ DAY_BEFORE (prep brief) ─T−1 h─▶ LEAVING (directions, Call clinic) ─T+2 h─▶ DONE
ScheduledSend   DRAFTED ─Approve─▶ APPROVED ─time−60 s─▶ COUNTDOWN (Cancel) ─time─▶ SENT | CANCELLED   (D1, D2)
LabCheck        on each new LabResult: compare with range and history ─▶ FLAGGED (notification + Why?) | OK
CheckIn         every N hours: find due items in the graph ─▶ NUDGED (≤ M a day) | NOTHING_DUE
FallWatch       WATCHING ─fall─▶ ASKING (ring, 30 s) ─I'm OK─▶ WATCHING · ─timeout─▶ CONTACTING (call + text) ─▶ WATCHING
```

### 3.4 Autonomy levels (R35)

| Level | Examples | Runs on its own? |
|---|---|---|
| **Inform** | Notification, nudge, health flag | Yes, for jobs the user created or turned on; at most M a day |
| **Alert** | Ringing, full-screen alert (needs the user's one-time grant on Android 14+) | Yes, for the same jobs |
| **Act on the phone** | The phone tools: T0 at once with Undo; T1 after a tap (which may be a notification button) | As the tiers say |
| **Contact others** | Text, email, a call | Only as the user approved it: the exact action when asking, or a standing rule (fall → emergency contact). Countdown with Cancel first. Calls never start on their own except the fall alert. (D1) |

**Rules:**
- The level comes from the action type in code, never from a model.
- **Standing rules** ("text Sarah if I fall and don't answer") are listed in settings and can be revoked.
- One switch turns off every automatic action.

### 3.5 Decision traces (R37)

```
Decision {kind, jobId, step, rule, level, approvedBy: tap|standing_rule|not_needed, at, outcome}
  ──BECAUSE──▶ Record | Fact | Message        (the evidence that triggered it)
  ──ABOUT──▶ Entity
  ──PRECEDENT──▶ Decision                       (earlier decisions on the same job kind and entities)
```

Example: *"Rang at 8:30 because the 8:00 Zolvex dose wasn't marked taken (rule: escalate after 30 min). Outcome: Taken at 8:41."*

Precedents adjust timing ("you usually take it by 8:45, so escalate at 8:50") and stop repeating a suggestion the user rejected unless its facts changed. Every notification and automatic action has **Why?**, which opens the trace.

### 3.6 Health and safety watches (R36)

- **Lab flags are facts, not diagnoses.**
  - Example: *"LDL 4.9 mmol/L is above the range on your report (0–3.0), and higher than in March (4.1). Worth asking your doctor."*
  - Rules check two things: outside the printed range, or moving the same way across 3 results. No risk scores.
- **Medicines:** remind → escalate after 30 minutes → offer **Call doctor** after 3 misses in 7 days.
- **Appointments:** reminders the day before and 1 hour before, with directions and **Call clinic**; the prep brief (R28).
- **Fall detection** (opt-in):
  - Free fall (about < 0.4 g for ≥ 200 ms), then an impact (about > 2.5 g within 1 s), then no movement for about 20 s. These starting thresholds will be tuned on recorded motion (B15.4).
  - A dropped phone looks like a fall; the no-movement window removes the cases where the user picks it up. A watch would be better.
  - Android doesn't let apps call emergency numbers directly, so Kept calls and texts the **emergency contact** and shows a button that opens the dialer with the local emergency number.

### 3.7 Privacy

- Health records, health jobs and their decision traces never leave the phone.
- Background work that needs a model and isn't about health may use cloud Gemini only with D3 (b): names hidden, health lines stripped, listed in the ledger.
- Gemini Nano is used only while Kept is on screen (AICore rule).
- Every automatic action is in the Activity log and the decision traces.

## 4. Android constraints

| Constraint | Effect on the design | Checked? |
|---|---|---|
| Background apps are paused, then closed | Wake-ups instead of a running agent | Known platform behaviour |
| Exact alarms need "Alarms & reminders" access (Android 14+) | Settings card; WorkManager fallback says it may be late | To verify on the phone |
| Full-screen alerts need a one-time grant on Android 14+ unless the app is a calling or alarm app | Settings card; a heads-up notification with ringing without it | To verify |
| Apps can't call emergency numbers (`ACTION_CALL`) | Dialer prefilled; the emergency contact is called instead | Android docs |
| Gemini Nano runs only in the foreground | Rules in the background; Nano for wording when Kept is open | Kept's own tests (debug hook note) |
| Alarms are cleared on reboot | Reschedule from `AgentJob.wakeAt` at boot | Android docs |
| The fall watch needs a foreground service (health type) and a sensor or activity permission | Opt-in, permanent notification | To verify |
| Sending texts needs `SEND_SMS` (Play Store: messaging apps only) | Personal build; D2 | Play policy |
| Apps can't lower the alarm volume below a minimum (6/16 on the test phone) | Undo reports it; already handled in the phone tools | Seen on the phone, 2026-11-29 |

## 5. Testing (B15)

Following the blog post's advice: nobody waits two weeks to test a job. Jobs are tested by starting them at a step and feeding them events.

| Bench | What | Pass |
|---|---|---|
| B15.1 | ADK memory agent against today's agent on the demo questions | Same answers or better; a trace for every answer; no names or health lines in any cloud payload (leak assertions, R9.4) |
| B15.2 | Job scenarios with a fake clock (JVM unit tests): ignored dose, snooze twice, reboot mid-job, an event delivered twice, a 48-hour wait | The expected steps, actions and decision traces |
| B15.3 | Lab rules on synthetic series (no real data) | Every out-of-range or 3-in-a-row trend flagged, nothing else |
| B15.4 | Fall detector on recorded motion: phone drops, sitting down hard, simulated falls | Report true and false alarms honestly; tune thresholds |
| B15.5 | On the phone: each job kind end to end, with Kept closed and after a reboot | Fires on time (± 1 min with exact alarms), buttons work with Kept closed |

## 6. Proposed relate-memory changes (for the library owner)

relate-memory is public and generic: none of this names Kept. Each change goes into Python and Kotlin together (shared SQL/Cypher through `export_shared.py`, `tool_specs.json`, golden parity tests). These are proposals; nothing is changed in the library without the owner's yes.

| # | Change | Why |
|---|---|---|
| L1 | **Document source**: `Document` and `Chunk` nodes; extraction from a document with each fact linked to its chunk | Facts can only come from chat messages today (the gap the user listed) |
| L2 | **Direct import of structured records**, without a model: `importRecords(type, rows)` with identity keys and entity linking | Calendars, contacts and health logs are already structured |
| L3 | **Typed fields in the ontology** (types, required, identity, `sensitive`), with extraction output checked against them | Ids, dates, amounts and units need fields, not phrases |
| L4 | **Decision traces** as a generic layer (`Decision`, `BECAUSE`, `ABOUT`, `PRECEDENT`) next to reasoning traces | Reasoning traces record answers; decisions record actions, rules and approvals |
| L5 | *Optional:* an **ontology draft from a use-case description**, reviewed by a person | Quick start for other domains |
| L6 | *Optional:* an **ADK add-on module** (`relate-memory-adk`): the six tools, the context hook, turn saving, and an ADK `MemoryService` | Any Android ADK app gets relate-memory without MCP; the MCP server covers remote agents |

Kept's side (tasks 58–68) is written against these interfaces. Until L1–L4 exist, Kept keeps documents and records in Room and links them by entity name.

## 7. Phases

0. **Package refactor** (task 57, §8): moves only, no behaviour change. It goes first so the new code lands in its final place.
1. **ADK trial** (58): the memory agent on ADK behind a setting; B15.1. Gate: go or no-go.
2. **Job engine** (59): Room table, runner, wake-ups, reboot, fake-clock tests (B15.2).
3. **Reminders v2** (60): on time, with Call, Text, Snooze and Done buttons.
4. **Medicine and appointment jobs** (61), with decision traces and Why? (62).
5. **Context graph import** (63–64): documents and typed records. Depends on L1–L3, or the Room stand-in.
6. **Lab checks** (65), **check-ins** (66), **scheduled sending** (67, after D1 and D2), **fall watch** (68, after D5).

## 8. Code layout (refactor, task 57)

**Today:** two styles are mixed.
- Some packages are by layer:
  - `ui/` holds 23 screens from every feature.
  - `ai/` holds the model client plus the prompts and schemas of every feature.
  - `genui/` mixes briefs, screens and data.
- Others are by feature (`health/`, `chat/`, `agent/device/`).
- Health alone is spread over `health/`, `extract/`, `genui/` and `ui/`, and there are two `LabScreen.kt` files (`genui/` and `ui/`).
- The benchmarks in `spike/` ship in the release app.
- `pipeline/JobQueue` already uses the word "job" for note processing.

**Target:** package by feature (the usual layout for a one-module Android app), plus a `core` that knows no feature. v2's new parts get their own homes.

```
app.kept
├── KeptApplication · MainActivity · AppGraph     start-up and wiring
├── core/                     shared; imports no feature package
│   ├── ai/                   AiClient (cloud Gemini + Nano), FunctionGemma, ModelDownloader, PolicyRepository
│   ├── data/                 KeptDatabase, Entities, Daos (Room)
│   ├── privacy/              CloudScope, NameSpotter, Privacy, NameBook, NamesBack, HealthGuard, HealthWords
│   ├── time/                 DateResolver, WorldClock
│   └── ui/                   Theme, KeptChrome, Pages, shared components
├── agents/                   everything that decides what to do
│   ├── Router.kt
│   ├── memory/               MemoryAgent (ADK), RelateMemoryTools, PrivateModel; AgentProtocol until ADK replaces it
│   ├── general/              GeneralAgent
│   ├── tasks/                TextTaskAgent, TextTask, Agent (to-do and note tools), TextChecks
│   └── device/               the 40 phone tools, as today
├── jobs/                     NEW (R34): AgentJob, JobEvent, JobKind, JobRunner, wake-ups, boot and button receivers
│   └── kinds/                Reminder, MedicineDose, Appointment, ScheduledSend, LabCheck, CheckIn, FallWatch
├── memory/                   the relate-memory adapter: KeptMemory, MemoryIngest, MemoryIndex, MemoryQuery,
│                             KeptChatModel, GemmaMemoryEmbedder, NoteMemory, MemoryPrefs, OnDeviceOnly, MemoryExtraction
├── context/                  NEW (R33): documents, records, importers (calendar, contacts, Health Connect, health log)
├── notes/
│   ├── capture/              Everywhere, PdfPages, PhotoSort, ShareActivity, Voice
│   ├── processing/           ProcessingQueue (was JobQueue), ForegroundDrainer, EmbedWorker, OcrWorker, Chunker, DocReader, FactText
│   └── ui/                   NoteList, NoteDetailScreen, CaptureScreens, DocumentsScreen, Photos, NoteLabels, DocNames
├── ask/
│   ├── chat/                 AskScreen, ChatViewModel, Turns, TurnCards, AgentCards, SavedCards, Attach, ConversationStore, VoiceInput
│   └── retrieval/            AskEngine, AskTypes, HybridRanker, Fusion, Verifier, DocFinder, Embedder
├── health/                   Health, HealthRules, HealthMath, HealthContext, HealthAnswers, FoodCheck, Activity,
│   │                         LabReports, Medicines, LabParser, MedParser
│   └── ui/                   HealthScreens, HealthSummary, LabScreen, MedScreen, HealthPrivacyActivity
├── brief/                    MorningBrief, Brief, PersonText (becomes the CheckIn job later)
├── graph/                    the memory graph browser: MemoryGraph, GraphExplorer, MemoryScreens, FactWords
├── home/                     KeptHome, HomeBento, TellKept
├── settings/                 SettingsScreens, PrivacyScreens, ActionsScreen (activity log)
├── genui/                    A2UI: KeptA2ui, GenUi, Dataset, and the A2UI health and lab surfaces
├── demo/                     DemoMemoryLoader (used by Settings in the release app)
└── launcher/                 unchanged (out of scope)
src/debug/                    DebugHooks, MemoryDebug, CatalogTour, and the benchmarks (spike/ moves here)
src/release/                  DebugHooks (does nothing)
src/test/                     mirrors the main packages
```

**Rules**
1. **A prompt or schema lives with the feature that uses it.**
   - The device prompt and `DeviceIntent` move to `agents/device/`, the health prompts to `health/`, the router prompt next to `Router`.
   - `core/ai` keeps only the client.
2. **`core` imports no feature package**, and features don't import each other's `ui`. A unit test checks the imports.
3. **Names tell things apart.**
   - The A2UI lab and health surfaces become `LabSurface` and `HealthSurface`.
   - `JobQueue` becomes `ProcessingQueue`. Its Room table keeps the name `Job`, so no database migration is needed.

**How to do it**
- First commit the current work.
- Then one commit that only moves files and fixes packages and imports, with no logic changes, so git shows renames.
- After it: build both apps, all unit tests, and a smoke test on the phone. Splitting the biggest files (`HealthScreens` 877 lines, `GraphExplorer` 778, `ChatViewModel` 642) comes in later commits.

**Watch out for**
- **WorkManager stores worker class names.** Moving `ReminderWorker`, `MorningBriefWorker`, `EmbedWorker`, `OcrWorker` or `DndOffWorker` breaks work already queued on a phone. Re-enqueue reminders from the to-do table and the brief at start-up, or keep the old names working through a `WorkerFactory`.
- **Exported activities** (`ShareActivity`, `HomeActivity`, `HealthPrivacyActivity`): keep their manifest names with an `activity-alias`, so share targets and shortcuts keep working.
- **Benchmarks leaving `main`:** `MainActivity` starts `SpikeRunner`. That moves into the debug `DebugHooks`, like the other adb hooks.

## Sources

- Google Developers Blog, *Build long-running AI agents that pause, resume, and never lose context with ADK* (2026-05-12): https://developers.googleblog.com/build-long-running-ai-agents-that-pause-resume-and-never-lose-context-with-adk/
- ADK for Kotlin (README: Android modules, Firebase / ML Kit / LiteRT-LM backends, `@Tool`, sessions, OpenTelemetry): https://github.com/google/adk-kotlin
- Neo4j on context graphs and decision traces: https://neo4j.com/blog/agentic-ai/context-graph-ai-agent-memory/ · https://neo4j.com/blog/agentic-ai/what-is-context-graph/ · https://neo4j.com/blog/agentic-ai/context-graph-decision-traces/
- Android: exact alarms (https://developer.android.com/develop/background-work/services/alarms/schedule) · full-screen intent limits (https://developer.android.com/about/versions/14/behavior-changes-14) · `Intent.ACTION_CALL` (https://developer.android.com/reference/android/content/Intent#ACTION_CALL) · foreground service types (https://developer.android.com/develop/background-work/services/fgs/service-types) · Health Connect changes (https://developer.android.com/health-and-fitness/guides/health-connect/develop/sync-data)
