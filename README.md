<img src="docs/logo/kept-logo.svg" width="88" alt="Kept app icon: the furry mascot on a blue-to-violet tile">

# Kept — Remembers for you. Tells no one.

**Kept is a private second brain for Android: it decides with you, and shows why.** Speak, type, share or photograph anything, with no titles, folders or tags. Gemini Nano, running on the phone through **Firebase AI Logic hybrid inference**, organises it into a **context graph** stored only on the device. That graph holds:

- who is who: typed relationships, like "Rosa is Daniel's sister";
- what is true now, and what it replaced;
- why you decided things, and which promises you kept.

Every fact is backed by an exact quote from your own note.

**Why hybrid, and why Kept needs both halves:**

- **The phone does what must stay private, or must touch the phone.** Gemini Nano reads your raw notes and learns the names in them. Phone actions are understood and run on the phone too, so "turn on the flashlight" works at once, with no network.
- **The cloud does what needs a bigger model.** Cloud Gemini designs the answer screen, reflects across weeks of your life and searches the web.
- **The first half makes the second one safe.** Kept can hide your names from the cloud only because the model on the phone learned them first. Every cloud request that carries your text goes through one function, `CloudPayload.seal()`, which swaps names for tokens and blocks the request if anything leaks.
- **We don't trust the small model.** Gemini Nano proposes; code checks every fact against your exact words. Relationship precision goes from 6.5% (Nano alone) to 93.3%.

**Keep things, then ask.** Home opens on what Kept is for; adding and asking happen in **Ask** (the mascot button), where you type, speak or snap, and Kept works out what you meant. Tell it something ("Mum's birthday is 3 March") and it keeps it. Ask ("When is Mum's birthday?") and it answers. Tell the phone to do something and it does it. A photo is sorted by Gemini Nano on the phone first: a meal goes on to Gemini for calories, while a receipt or a letter never leaves the phone. Ask is also on the launcher, in Quick Settings, and behind the phone's assist gesture.

Kept then brings things back to you. **Kept suggests** what's due, what a letter says is coming and the meal you haven't logged, each with one tap: *Remind me*, *Add to calendar*, *Log lunch*. Ask anything and get a cited answer, plus a screen that **cloud Gemini composes for that question** from the *shape* of your data, never from its content. When you want something done (a reminder, a calendar event, a note, an expense), the screen becomes a form you edit and confirm.

Kept also **controls the phone** when you talk to it: "turn on the flashlight", "set an alarm for 6:30", "what's on my calendar tomorrow?", "text Daniel I'm running late". A router on the phone sends each message to the right agent: device, memory, notes and to-dos, **health**, or general questions.

It also keeps a **private health log**: snap a meal and Gemini estimates its calories and nutrition; steps and active calories come from Health Connect; your profile, goals and history stay on the phone.

Names never leave the phone: the cloud only ever sees text with every name replaced by a token, or no content at all. Notes about health are never sent, and you can keep all organising on the phone (**You → Organise notes with cloud Gemini**). The one deliberate exception is a **meal photo**, which you send to Gemini to estimate its calories (only the photo; it's listed in the privacy ledger).

Built for **#BuildHybridAI 2026** (Android). Apache-2.0.

<p>
  <img src="docs/screenshots/home.png" width="200" alt="Home: Kept remembers for you, and what's coming up">
  <img src="docs/screenshots/reflect.png" width="200" alt="Reflect: four lenses over your weeks">
  <img src="docs/screenshots/docs-blood-test.png" width="200" alt="Find my blood test letter: the clinic letter with Add to calendar">
  <img src="docs/screenshots/answer-decision.png" width="200" alt="Assistant answering why the Leeds job was turned down, with a decision card">
</p>

---

## Contents

- [Why](#why)
- [A tour of the app](#a-tour-of-the-app)
- [Talking to Kept: five agents, one assistant](#talking-to-kept-five-agents-one-assistant)
- [Health: meals, movement and goals](#health-meals-movement-and-goals)
- [Reflect: your weeks from above](#reflect-your-weeks-from-above)
- [Generative UI: the component catalog](#generative-ui-the-component-catalog)
- [How Firebase AI Logic hybrid inference is used](#how-firebase-ai-logic-hybrid-inference-is-used)
- [Architecture](#architecture)
- [Design system](#design-system)
- [Benchmarks](#benchmarks-reference-device-synthetic-data)
- [Privacy model and honest limits](#privacy-model-and-honest-limits)
- [Setup](#setup)
- [Project layout](#project-layout)
- [Status](#status)
- [Disclosure](#disclosure)

## Why

> **Meet Maya** *(a persona — all demo data is synthetic)*. She's 31, a graphic designer in Brighton, and she has epilepsy. After a seizure she loses time. A man at the café says "good to see you again" and she has no idea who he is. A friend asks if she paid her back. Every three months her neurologist asks what changed — and Maya guesses.
> She won't upload her diary to an AI app: it holds her diagnosis, her friends' secrets, her money, her work. So the gaps stay gaps.
> **Kept remembers for her — and tells no one.**

Second-brain templates make you the librarian: you file, tag and link every page yourself, and the knowledge just sits there. **Kept is the librarian, and the assistant.**

| Second brain | What Kept does | How |
|---|---|---|
| **Capture** | Anything, in seconds, with no organising | Text, voice (on-device speech-to-text), share sheet (text, images, PDFs), photos and documents (on-device OCR + Nano with the image) |
| **Organise** | Turns notes into a context graph automatically | Nano proposes facts, people and typed relationships; code checks every one against the exact quote and the **Kept Life Ontology**. Long-term memory ([relate-memory](https://github.com/pramodthe/relate-memory), one embedded graph file) also keeps entities, facts with their history and your preferences, queryable in Cypher |
| **Distil** | Knows what's true now, what changed, why, and what was kept | Supersession (`valid_to` + `supersedes` links), decision traces (`because`, `led_to`, `fulfils`), daily brief |
| **Express** | Answers and acts | Cited answers; generated screens (A2UI) with cards, charts, tables and **forms**; reminders and calendar events you confirm; everything audited and undoable |

## A tour of the app

Kept has four tabs in a floating bottom bar (**Home · Notes · Health · You**) and a round **mascot button** labelled *Ask* beside it that opens the assistant from anywhere. The mascot is Kept's face throughout: on Home, in the assistant, and next to every answer.

### Home

- **Greeting and date.**
- **Kept remembers for you**: the mascot and one line on what Kept does. There's no text box on Home, so it's never mistaken for a chat; typing and asking live in one place, **Ask** (the mascot button).
  - In Ask, type or say anything. Kept keeps statements, answers questions and does phone actions, in one conversation.
  - Add a photo there, and Gemini Nano sorts it on the phone. A meal goes to the health agent; anything else is kept as a note and read on the phone.
- **Kept suggests**: up to three things, each with one tap.
  - A promise from your notes that is due → *Remind me*.
  - An appointment found in a letter or ticket in the next 7 days → *Add to calendar*.
  - The meal you haven't logged at this time of day, if you log meals → *Log lunch*.
  - Someone you've gone quiet on → *Message*.
  - Each tap opens a card in the conversation with exactly what will happen, for *Confirm*. *Done* and *Later* hide an item. The suggestions come from deterministic rules over the context graph, documents and the health log, not from a model.
- **Bento tiles**, each opening its page:
  - **Today**: what's due today and the next appointment.
  - **Health**: three rings for eaten, steps and moving.
  - **To-dos** (tick them off in place), **Notes**, **Documents**, **People** and **To check**.
- **Recent notes**.

### The assistant

<img src="docs/screenshots/assistant.png" width="240" align="right" alt="The assistant's start screen">

- Opens on a pastel hero with the animated mascot: "What should we remember today?", plus suggestion chips built from your own memory (people, to-dos, money, plans).
- **You** type, tap the mic and speak (on-device speech recognition, nothing leaves the phone), or add a photo. Your messages appear in black bubbles on the right.
- **Each message goes to the right agent** (see [below](#talking-to-kept-five-agents-one-assistant)): phone actions, notes and to-dos, questions about your life, your health, or general questions.
- **Kept** answers on the left in white cards:
  1. a **screen designed for the question** (see the [catalog](#generative-ui-the-component-catalog)): the on-device screen appears at once, and the cloud-written one replaces it about 2 s later;
  2. a **cited reply**, where every `[n]` opens the exact note;
  3. **Looked at**: the notes it used. A meta line says where the answer was made ("Answered on this phone").
- Requests to act ("Remind me to call Daniel tomorrow at 6") become **forms**. Nothing happens until you confirm; reminders are audited and can be undone, and calendar events open in your calendar app for you to save.
- One conversation that keeps going, saved on this phone (`conversation.json` in Kept's private files; Android backup is off). Close Kept and it is all there when you reopen Ask; scroll up for the past. **⋯ → Clear conversation** removes it, and *Delete everything* does too. Old answers come back with their citations, documents and screens; a reminder or phone command you never confirmed comes back as a one-line record, not live buttons. The model still reads only the last two exchanges, plus your notes.

<br clear="right">

<p>
  <img src="docs/screenshots/answer-person.png" width="200" alt="Who is Priya? A person card">
  <img src="docs/screenshots/answer-path.png" width="200" alt="How is Tom connected to Rosa? A path">
  <img src="docs/screenshots/answer-money.png" width="200" alt="What did I spend money on recently? A spending summary">
  <img src="docs/screenshots/answer-promises.png" width="200" alt="What do I need to do this week? A promise list">
</p>

### Talking to Kept: five agents, one assistant

<p>
  <img src="docs/screenshots/agent-flashlight.png" width="200" alt="Turn on the flashlight: done, with Undo">
  <img src="docs/screenshots/agent-alarm.png" width="200" alt="Set an alarm for 6:30 tomorrow: one tap to confirm">
  <img src="docs/screenshots/agent-text.png" width="200" alt="Text Daniel: Messages opens prefilled, you send">
  <img src="docs/screenshots/agent-general.png" width="200" alt="Translate good morning into Spanish: answered on the phone by Gemini Nano">
</p>

Every message first goes to a **router** on the phone. Rules decide most messages instantly; Gemini Nano decides only the ones the rules can't place. A message that **tells** Kept something instead of asking ("Mum's birthday is 3 March", "Remember that the spare key is under the blue pot", "Note: gate code 4590") is **kept at once as a note**. As Gemini Nano organises it, the card shows the people and things it is now linked to in your memory, and any promise in it with *Remind me*. *Undo* deletes the note and everything learned only from it; *I was asking* does the same, then answers it as a question. Everything else goes to one agent:

**Summarise, rewrite, translate.** With a note or insight pinned, "summarise it", "rewrite this as a polite email to Tom", "make it more formal", "fix the grammar" or "translate it into Spanish" work on the note's exact text, not on facts remembered about it. Adjustments ("more formal", "now in Japanese") apply to what Kept just wrote; new pieces (a summary, an email) are made from the note. Text after a colon works too ("translate into French: see you at six"). Gemini Nano writes it on the phone and the card says "Nothing was sent", with Copy. If the text is too long for Nano, the card offers cloud Gemini: names are hidden before it goes and put back on the phone, and it's listed in What left this phone.

The assistant keeps the thread: a follow-up ("What did she pay back?") is searched and answered with the question before it. On a note page, **Ask about this note** pins that note to the conversation (an "Asking about this note" marker appears in the thread; nothing earlier is cleared), so "What did I promise him?" is answered from it first; Reflect's insights can be pinned the same way.

| Agent | Handles | Example | Runs on |
|---|---|---|---|
| **Device** | Doing things on the phone | "Turn on the flashlight", "Set an alarm for 6:30", "Text Daniel I'm running late" | Rules, FunctionGemma or Gemini Nano on the phone; cloud Gemini only if you tap for it |
| **Kept actions** | Notes and to-dos | "Remind me to call Daniel tomorrow at 6", "Note that the boiler was serviced" | Gemini Nano on the phone |
| **Memory** | Questions about your own life | "Why did I turn down the Leeds job?" | The context graph + Gemini Nano (as above) |
| **Health** | Your food, calories, weight, steps and exercise | "I had two slices of pizza for lunch", "How many calories today?", "What should I have for dinner?" | Rules + your health log on the phone; Gemini Nano for open questions; meal estimates by Gemini in the cloud ([below](#health-meals-movement-and-goals)) |
| **General** | Everything else, with two tools | "What time is it in San Francisco?" (the phone's clock), "What's the weather in Lisbon today?" (web search), "Translate good morning into Spanish" | The **clock** answers times and dates anywhere on the phone, with no model. **Web search** (weather, news, scores, opening hours…) is cloud Gemini grounded on Google Search: the card shows exactly what will be searched, names from your notes hidden unless you include them, and you tap Search; the answer links each sentence to its sources and shows Google's Search suggestions. Everything else: Gemini Nano on the phone. It never sees your notes. |

**What the device agent can do: 22 phone tools.**
- **Instant:** flashlight on/off, timer, show alarms, read the calendar for a day, find free time.
- **Maps and settings:** show a place, directions (driving, walking, cycling, transit), Wi-Fi and other settings panels.
- **Media and apps:** play/pause/skip, volume, open an app by name, take a photo (it becomes a note).
- **Websites and searches:**
  - "Go to youtube.com", "Open bbc.co.uk in Chrome", "Go to YouTube".
  - "Search YouTube for lo-fi music", "Play lo-fi on Spotify", "Find a kettle on Amazon", "Google flights to Rome". Kept opens the results in 17 apps and sites, including YouTube, Spotify, Amazon, eBay, Google, the Play Store and Wikipedia.
  - Shopping stops at the results page: you choose and pay. Kept never buys.
- **Several steps in one message:** "Turn on the flashlight and set a timer for 5 minutes" becomes two cards, "Step 1 of 2" and "Step 2 of 2", run in order.
  - "Open Chrome and go to YouTube" is understood as one action: YouTube, in Chrome.
  - Once a step has opened another app, later steps wait for a tap, because Android doesn't let an app in the background open things.
  - A message or event with "and" in its own words ("Text Daniel I'm late and I'll call later") is never split.
- **Changes your phone:** an alarm, a calendar event.
- **Involves other people:** a new contact, a call, a text message, an email.

**How it stays safe:**
- **Three tiers.**
  - Harmless or read-only actions run at once, with **Undo** where Android allows it (the flashlight, the volume).
  - Alarms and calendar events show the exact details first and need **one tap**.
  - Calls, texts, emails and new contacts open the app **prefilled, and you send**. Kept never sends, calls or invites on its own.
- **Model proposes, code verifies.**
  - Models copy phrases ("tomorrow at 1pm"); the phone resolves dates and durations.
  - If something is missing, Kept asks one short question instead of guessing ("What time should the alarm ring?"). Your short reply finishes the request.
  - An alarm for a later day becomes a Kept reminder, because Android alarms only ring at the next occurrence of a time. The card says so.
- **Permissions only when needed,** with the reason: calendar to add or read events, contacts to find a number. Calendar and contacts are read on the phone and never sent anywhere. If you say no, Kept opens the system app instead.
- **Every action is in the Activity log** with what was understood, by which engine, and Undo where possible.

**How a command is understood (cheapest and most private first):**
1. **Rules**: about 70 phrasings for flashlight, timers, alarms, calendar, calls, texts, email, maps, settings, media, volume, apps, websites and searches. Instant, no model.
2. **FunctionGemma 270M** on LiteRT-LM: Google's function-calling Gemma, in its "Mobile Actions" fine-tune. Optional: see [Setup](#setup).
   - Real on-device function calling for its seven tools.
   - Because its training data contains no "no action" examples, it always calls a tool. So it is never the router; Kept only asks it about requests the router already classified as phone actions in its domain.
3. **Gemini Nano** with structured output. Firebase AI Logic doesn't support function calling on-device, so Nano picks one tool and copies the arguments.
4. **Cloud Gemini with native function calling**, only when you tap "Try with Gemini in the cloud". The request is redacted (names become tokens) and listed in the privacy ledger.

"Turn on a light" means the phone's flashlight. Smart-home lights need the Google Home APIs (a Google hub and Matter devices) and are planned for later. The full design and the decisions behind it are in [`spec/agent-architecture.md`](spec/agent-architecture.md).

### Kept everywhere

The box isn't only inside the app:

- **Kept Home: Kept as your home screen.** Turn it on in *You*, then pick it when Android asks. Your launcher becomes:
  - a clock;
  - the box, which **searches your apps as you type** (tap one to open it) and sends anything else to Kept;
  - **Kept suggests**, and a glance at to-dos, food eaten today and what's coming up;
  - a dock of up to five apps (your phone's defaults for calls, messages, camera and browser until you pin your own);
  - **All apps**: swipe up on the dock or tap the grid button. Search them; long-press to add to the dock or see app info.

  The wallpaper shows through a light veil. Turn the switch off to go back to your old home screen. *Preview Kept Home* shows it without changing anything.
- **Launcher shortcuts**: long-press Kept's icon for *Tell Kept*, *Speak to Kept* or *Snap a photo*.
- **Home-screen widget**: the box on your launcher, with camera and mic.
- **Quick Settings tile**: pull down, tap *Ask Kept*, speak. If the phone is locked, it asks you to unlock first.
- **Your digital assistant**: pick Kept in *Settings › Default apps › Digital assistant app*, and the phone's assist gesture opens Kept, already listening.
- **Morning brief** (off until you turn it on in *You*): at 8:00, one notification with what Kept suggests today. It is made on the phone, and stays silent when there's nothing to say.

Kept never adds these on its own: *You › Kept everywhere* opens Android's own prompt for each one, and you confirm there.

### Notes and the note page

- **Notes** lists every note as a card, grouped by day: how it was captured (text, voice, photo, shared) with a coloured icon, the time, a title from its first sentence, the rest with Kept's highlights, and a status ("3 remembered", "Organising on this phone", or "Couldn't organise · tap to retry").
- **The note page** has two tabs:
  - **Details**: a big title; property rows for date, how it was captured, the people, places and things in it, and status; then your full text with the exact phrases Kept relied on highlighted. Voice notes have a play button.
  - **What Kept learned**: each extracted fact as a card with its type (Event, Decision, Commitment, Purchase…), the date, the people in it, an *On-device* or *Cloud · redacted* badge, and a quick action such as *Remind me*. Uncertain facts ask **Keep** or **Forget**. Tap a fact to highlight its words in the note.
- Edit a note and Kept re-organises it. Notes can be moved to the trash.

### Documents and photos: keeping them, and finding them again

Receipts, clinic letters, prescriptions, tickets, bills and warranties are the things you need again at the worst moment. Kept keeps them, works out what each one is, and finds the right one when you ask.

<p>
  <img src="docs/screenshots/documents.png" width="200" alt="Documents: named by shop and kind, grouped by month, appointments picked out">
  <img src="docs/screenshots/docs-kettle.png" width="200" alt="Show me the receipt for the kettle: the Argos receipt, with kettle highlighted">
  <img src="docs/screenshots/docs-blood-test.png" width="200" alt="Find my blood test letter: the clinic letter with an Add to calendar link">
  <img src="docs/screenshots/docs-calendar.png" width="200" alt="The blood test handed to the device agent: one tap to add it to the calendar">
  <img src="docs/screenshots/docs-pdf.png" width="200" alt="The clinic letter's PDF pages on the note page">
</p>

**Keeping them**
- **Ways in:** take a photo, pick one from the gallery, **Add a document** (a PDF or a scan), or **share** images and PDFs from any app, one or several at a time.
- **Storage:** everything is copied into Kept's private storage on the phone. Nothing is uploaded, and *Delete everything* removes it.
- **Reading:** every page is read on the phone. PDF pages are rendered with Android's PdfRenderer, then read with ML Kit text recognition, which is bundled and on-device.

**Working out what it is** (on the phone, at capture)
- **Rules first.** Weighted cue words decide the **type**: receipt, medical, prescription, ticket, invoice or bill, warranty, letter, ID, photo, or other.
- **Then Gemini Nano**, which sees the recognised text *and* the image (the first page of a PDF), fills in the shop or clinic, the total, the printed date and a one-line title. It decides the type only when the rules are unsure.
- **Appointments** a document mentions ("Blood test: Thursday 4 December 2026 at 9:15") are found by rules and resolved on the phone.
- **The details are stored in their own table,** and a caption line is added to the note, so the item is findable by meaning and by keywords. People, places and organisations in it join the memory graph as with any note.

**How the agent knows what to retrieve**

A request like "show me the receipt for the kettle" or "find my medical checkup letter" is split into three parts. Rules do the splitting, so there's no model call:

| Part | Example | Used for |
|---|---|---|
| **What** | *receipt* → receipts; *medical checkup letter* → medical letters and prescriptions; *photos*, *voice notes*, *documents* → those kinds | A filter: only items of that type are considered |
| **About** | *kettle*, *Argos*, *Okafor* | Ranking: words found in the item's text, title or shop |
| **When** | *last week*, *in October*, *yesterday*, *last 3 days* | A filter on the printed date (or the day it was kept) |

Within the filter, items are ranked by the content words, by Kept's hybrid search (meaning, keywords and the memory graph) and by recency. If nothing of that type mentions the words, the type filter is relaxed, so a letter read as "other" is still found.

**What you get back**
- Result cards with a thumbnail, *why this one* ("Receipt · 22 Nov 2026 · mentions “kettle”"), the matching words highlighted, and **Open**.
- If the document mentions a future appointment, a button such as **Add blood test to calendar · 4 Dec, 9:15 am**. It hands the details to the device agent, which shows its usual one-tap card.
- **Answering questions:** "How much was the kettle?" is answered from the receipt by the memory agent.
- **Routing:** find / show me / where's / I need / do I have plus a receipt, letter, scan, photo and similar always go to memory, never to a phone action.

Video isn't supported yet. Gemini Nano on the phone takes a single image, so there's no on-device video understanding; a later version could keep a video with its audio transcript and the text from a few frames.

### Health: meals, movement and goals

Kept keeps a private health log next to your memory, and the assistant can talk about it.

**What it tracks**
- **Profile and goals:** height, weight, age, activity level; lose, keep or gain weight (¼, ½ or ¾ kg a week), a target weight and a daily step goal.
  - The daily calorie target is computed in code: resting energy (Mifflin-St Jeor) × activity, ± the weekly rate.
  - It never goes below 1,200 kcal (1,500 for men), whatever the goal, and the screen says why.
  - You can type your own target instead.
- **Meals:** snap a photo, pick one, type it ("two eggs on toast and a latte"), or tell the assistant ("I had porridge with a banana for breakfast").
- **Movement:** steps, active calories, workouts and weight from **Health Connect** (read only). If Health Connect has no steps, the phone's own step counter is used.
- **Weight:** log it ("I weigh 68 kg" works in the assistant, with Undo) and see the trend.
- **The day:** eaten vs target, a calorie range, protein, carbs and fat; burned = resting energy + movement; the last 7 days as a chart.

**Health cards in the assistant**
- Ask a health question and a card from Kept's A2UI catalogue appears under the answer, with the Health tab's own numbers:

  | Card | Shows | Example question |
  |---|---|---|
  | **HealthToday** | eaten vs target as a ring, what's left, the macro split, steps and movement | "How many calories have I had?" |
  | **MealList** | each meal with its time and calories, and the day's total | "What did I eat yesterday?" |
  | **Macros** | protein, carbs and fat, then fibre, sugar and salt | "How much protein today?" |
  | **HealthWeek** | seven days of calories against the target, average steps, days logged | "How was my week?" |
  | **WeightTrend** | weigh-ins as a line, the latest, and the distance to your goal | "How's my weight?", "I weigh 72 kg" |

- These cards are **laid out on the phone only**, chosen from the kind of question. They're left out of the catalogue menu the cloud layout writer sees, so cloud Gemini never learns a health screen exists (a unit test checks this).

**Blood tests from your lab reports**
- Add a lab report to Documents (a PDF or a photo). Kept reads it on the phone: ML Kit finds the text, the lines are put back into table rows by their position on the page, and **rules** (no model) take each test, value, unit and printed reference range. A row without a unit or a range isn't taken as a result.
- **High, low or in range is worked out in code** from the report's own range. The numbers are copied from the page, never written by a model. Common OCR misreads of units ("mlUL" for mIU/L) are corrected.
- Nothing is stored apart from the document: each report is read again when needed, so adding or deleting one shows at once.
- In the assistant, or from **Blood tests** on the Health tab:
  - "Show my blood test results" gives **LabReport**: how many results are high, low and in range, with the ones outside the range first, each with its range and the value last time (↑ or ↓).
  - Tap one, or ask "What's my TSH?", for **LabTest**: the latest value against the lab's range and every earlier report as bars.
  - "Explain my TSH result" (or the button on the card) has **Gemini Nano explain it on the phone**: what the test measures, and that the result is above or below the lab's range. The facts in the prompt come from the report and code. Kept says plainly that it doesn't diagnose, and ends with "Ask your doctor what it means for you." Lab results never go to the cloud.
- The sample reports used in the demo are fictional and say so on the page.

**Medicines from your prescriptions**
- Prescriptions and repeat slips in Documents (photo or PDF) are read on the phone. **Rules** take each medicine's name, strength, form, the directions as printed, the quantity and any printed repeat date. A line is a medicine only on a document recognised as a prescription, and only with a form or directions.
- **Code works out the rest:** doses a day from the directions ("one tablet twice daily" is 2; "as directed" stays unknown), and when the supply runs out (date dispensed + quantity ÷ doses a day). "Repeat due" is shown only when the prescription prints one; otherwise it says "runs out about".
- Health has a **Medicines** tile (days left for the next one, a bar per medicine) and page. Each medicine shows its directions in quotes, how much of the supply is left, and **Remind me to order it on …**: a week before it's due, as a Kept reminder you confirm.
- In Ask: "what medicines am I on?", "when is my levetiracetam repeat due?". Kept only repeats what the prescription says; for questions about a medicine it points to the pharmacist or GP.

**How a meal photo is estimated**
1. The photo is shrunk to 1,024 px. Re-encoding it drops the location and camera data.
2. **Gemini in the cloud** (Firebase AI Logic, `ONLY_IN_CLOUD`, structured output `FoodAnalysis`) names each food, estimates portions and returns kcal with a low–high range, protein, carbs, fat, fibre, sugars, sodium and a one-line note.
   - Only the photo and a fixed prompt are sent: never your profile, weight, goals or history.
   - Every request is in the privacy ledger.
3. **Gemini Nano on the phone** is the fallback when the cloud isn't reachable.
4. **Code checks the estimate** before you see it:
   - the total must match the items;
   - protein, carbs and fat must add up to the calories (if not, the estimate is marked low confidence);
   - the range must contain the estimate;
   - absurd values are clamped.
5. You choose how much you ate (¼ to 2×) and which meal, then tap **Log**. Nothing is logged before that. The card also says how the meal fits your day ("After this, about 640 kcal left").

**Talking about it**
- **Logging and totals are answered by code** from your log: "How many calories have I had today?", "Did I hit my step goal this week?", "How much protein yesterday?", "Have I lost any weight?".
- **Open questions go to Gemini Nano on the phone** with a health context built from your log: "What should I have for dinner?", "How's my diet this week?".
  - The context holds your profile, target, today's meals and macros, the last 7 days, steps and the weight trend. Every number is computed in code.
  - It never goes to the cloud.
  - The prompt rules out medical advice, diagnoses and extreme diets.
- Questions that name a person ("What did Priya eat at the party?") or ask about your past ("When did I last go to the gym?") stay with the memory agent.

Estimates are for everyday tracking, not medical advice. Photo estimates can be 20–40% off, which is why every meal shows a range.

### Reflect: your weeks from above

<img src="docs/screenshots/reflect.png" width="240" align="right" alt="Reflect: four lenses over your weeks, with what the phone already knows">

Gemini Nano on the phone answers from a handful of notes, so it can say when the dentist is, but not what's been draining you for a month. **Reflect** is the one place Kept asks the cloud, and it never sends your notes.
- **Pick a lens and a period** (4 weeks, 3 months or a year): *What's draining me*, *What's going well*, *My people* or *What's unfinished*. Each lens shows what the phone already knows ("8 promises still open", "Priya, Tom and 7 others"). You can also type your own question.
- **See exactly what goes.** Kept builds a redacted outline of the context graph on the phone:
  - the people in that period and how they relate ("`[PERSON_8]` is `[PERSON_2]`'s younger sister");
  - one line per thing Kept learned, week by week, marked with what the graph knows: a promise *kept* or *still open*, a plan *later replaced*, one thing that *led to* another.
  
  The preview shows the counts, switches to leave out health or money, and the payload itself with every token marked. Nothing is sent until you tap **Send to Gemini**.
- **Get a reflection, not a chat:** two to five insights, each with a headline, a sentence or two, the people in it (names put back on the phone) and links to the dated notes behind it. The last reflection stays on the phone.
- **From Ask:** a question about weeks or months ("Who have I been spending time with lately?") gets a *Reflect on this* card under the answer.
- **Talk an insight through:** *Ask about this* on an insight opens the assistant with that insight and its notes pinned ("Why did I change my mind?"), answered on the phone.

<br clear="right">

### Memory: a graph browser

The graph screen is a small **graph browser over Kept's long-term memory**, in the manner of the Neo4j Browser: you write a Cypher query, and it draws the nodes and relationships that come back, exactly as they are stored.

- **A Cypher box with Run.** It opens with the entities and the facts between them. Ready-made queries sit below it: Entities and facts, Messages and facts, Preferences, No longer true, Everything.
- **The result is the graph.** A node is a circle coloured by its label (`Entity`, `Fact`, `Message`, `Preference`, `Conversation`…); a relationship is an arrow labelled with its stored type (`SUBJECT_OF`, `OBJECT`, `STATES`, `MENTIONS`…). A name is a property of a node; it is only used as the circle's caption.
- **Node details.** Tap a node to see its label, its `<id>` and every stored property. A grey ring offers **expand** and **hide**; a Message node can also open the note it came from.
- **Relationship details.** Tap an arrow to see its type, the pattern `(a)-[:TYPE]->(b)`, its `<id>` and properties.
- **Results overview**: how many nodes of each label and relationships of each type came back. Tap a label to hide or show it.
- **Expand** (or double-tap) runs a neighbours query for that node and adds what it is connected to. Expand again to collapse.
- **A live force layout** settles the graph; drag a node to move and pin it, pinch or use **+ / − / fit** to zoom.
- **A query that returns values** (`RETURN count(n)`) shows its rows instead of a graph.
- **A query that changes memory** (`CREATE`, `SET`, `DELETE`…) asks first: it happens at once and can't be undone.
- The list view (top-right button) groups people, places, organisations, projects, health items and things.

### Person page

<img src="docs/screenshots/person.png" width="240" align="right" alt="Priya's page">

- A large avatar in the label colour, the name, the label and the relationship to you.
- Tiles for the number of memories, first mention and last mention.
- **Relationships** as sentences with your quote under each.
- **What changed**: replaced facts struck through, oldest first, then what is "true now" in blue. Relationships that ended show "until …".
- **Comes up with**: the people and things most often mentioned alongside.
- **Timeline**: every fact about them, each opening its note.

<br clear="right">

### You

<img src="docs/screenshots/you.png" width="240" align="right" alt="The You screen">

- A privacy summary with the mascot.
- **What left this phone**: the privacy ledger (below), **To-dos and activity** (reminders Kept set and every action, with undo), and **Review uncertain memories**.
- **On this phone**: the status of each model (Gemini Nano, EmbeddingGemma, speech to text, ML Kit text recognition, cloud Gemini) and of the pipeline.
- **Delete everything**: type DELETE to confirm. Notes, memories and the ledger are wiped; models are kept.

<br clear="right">

### The privacy ledger

<img src="docs/screenshots/ledger.png" width="240" align="right" alt="What left this phone: names sent without hiding, and every request">

Every request that *could* reach the cloud is listed with its exact payload, its route (stayed on the phone, sent redacted, or blocked), its size and the model. The headline **"Unredacted text sent: N characters"** is recomputed from every sent payload. It counts:

- names of **people, places, organisations and health items** Kept knows *today* (so it also catches a name learned after a request was sent);
- phone numbers, emails, addresses, postcodes, card and ID numbers.

Generic "things" Kept learned later (a sofa, a kettle) are not counted, because they don't identify anyone.

<br clear="right">

## Generative UI: the component catalog

Every answer comes with a screen composed for the question. The phone gathers a **dataset** of typed records (a person, a path, promises, money, a timeline, drafts for forms, a decision). Cloud Gemini sees only the dataset's **shape** (paths, kinds, counts, never values) and writes the screen as statements that *reference* data, for example `plan = EventForm(d.draft.event)`.

An on-device **gate** checks every statement against the catalog contract: the component exists, the path exists, and the kind is accepted. It allows one repair round, then falls back to a deterministic screen. The screen is sent as **A2UI v0.9** messages and rendered natively by Jetpack `androidx.a2ui` with Kept's own Compose catalog (`KeptCatalog`, id `https://kept.app/a2ui/catalogs/kept/v2`). Each component takes one `data` binding and an optional `title`.

| Group | Components | What they show |
|---|---|---|
| Layout | `Column`, `Heading` | Stacks and section headings |
| People | `PersonCard`, `PersonHeader`, `RelationChips`, `PeopleTable`, `PathView` | A person with stats, activity by month, relationships and recent memories; a compact header; relationship chips with avatars; a list of people; how two people are connected, step by step |
| Reasons | `DecisionCard`, `DailyBrief` | A decision, the reason in your own words (highlighted), what it led to, and whether you later changed your mind; the brief cards on Home |
| Memories | `StatTiles`, `FactList`, `Timeline`, `QuoteCard`, `PromiseList` | Headline numbers; dated memories with calendar tiles; a timeline where replaced facts are struck through; your words as evidence; open promises with a remind button and a kept count |
| Money | `MoneySummary`, `PurchaseList`, `BarChart` | A total, stat tiles, spending by week with the peak marked, and purchases with amounts |
| Forms | `ReminderForm`, `EventForm`, `NoteForm`, `ExpenseForm` | Pre-filled, editable forms with date and time pickers. The submit button locks after one tap, so nothing is created twice. A reminder is saved and audited; an event opens your calendar app; a note or expense is added to your notes |

Form events go back to the phone (`submit`, `remind`, `open_note`, `open_entity`, `brief`), where code validates them before anything happens. Kept never sends messages or invites on its own.

## How Firebase AI Logic hybrid inference is used

Every model call goes through Firebase AI Logic (`firebase-ai` + `firebase-ai-ondevice`) with an explicit `InferenceMode`. **Rule: raw text → `ONLY_ON_DEVICE`; anything that may reach the cloud is redacted first, or carries no personal content at all.**

| Task | Input | Route | Output |
|---|---|---|---|
| Extract facts, people, relationships | raw note | `ONLY_ON_DEVICE` | `Extraction` (`@Generable`) |
| Memory: list the names in a new note | raw note | `ONLY_ON_DEVICE` | `SpottedNames` (`@Generable`) |
| Memory: extract entities, relations, preferences | note with every name replaced by a token | `ONLY_IN_CLOUD` (`gemini-3.8-flash`, lowest thinking level) | JSON, names put back on the phone |
| Memory: the same, for a note that mentions health, or with cloud organising off | raw note | `ONLY_ON_DEVICE` | `MemExtraction` (`@Generable`) |
| Structure a receipt photo | OCR text + **bitmap** | `ONLY_ON_DEVICE` | `ReceiptFields` |
| Parse a question | raw question | `ONLY_ON_DEVICE` | `ParsedQuery` |
| Propose an action | raw request | `ONLY_ON_DEVICE` | `AgentCall` → validated on-device |
| **Route a message** (only when rules can't) | raw message | `ONLY_ON_DEVICE` | `RouteDecision`: device / memory / health / general |
| **Understand a phone command** | raw request | `ONLY_ON_DEVICE` | `DeviceIntent` (structured output stands in for function calling, which isn't supported on-device) → validated on-device |
| **General question** | raw message (+ the last two exchanges) | `ONLY_ON_DEVICE` | text |
| **Phone command, cloud fallback** (on tap) | **redacted** request + 22 `FunctionDeclaration`s | `ONLY_IN_CLOUD` | a native function call, arguments restored and validated on the phone |
| **Web search** (on tap) | **redacted** question + the date and your time zone; `Tool.googleSearch()` | `ONLY_IN_CLOUD` | text grounded on Google Search, with sources and Search suggestions; names restored on the phone |
| **Estimate a meal photo** | the **photo only** (downscaled, no location data) + a fixed prompt | `ONLY_IN_CLOUD`, Nano `ONLY_ON_DEVICE` as fallback | `FoodAnalysis` (items, kcal range, macros) → checked on the phone |
| **Estimate a typed meal** | **redacted** description | `ONLY_IN_CLOUD`, Nano as fallback | `FoodAnalysis` |
| **Health question** | your health log, summarised in code | `ONLY_ON_DEVICE` | text |
| Answer a question | **redacted** context packet (typed relationships, CHANGES, WHY, numbered quotes) | `PREFER_ON_DEVICE` | text with `[n]` citations |
| **Compose the screen (GenUI writer)** | **redacted** request + the **shape** of the gathered data (paths, kinds, counts, never values) | `ONLY_IN_CLOUD` | statements like `plan = EventForm(d.draft.event)` |
| **Reflect** across weeks | **redacted** subgraph: people and relationships, then one line per fact by week, marked kept / still open / replaced / led to; every name a token, no words of yours | `ONLY_IN_CLOUD` | `Reflection` (headline + text + fact ids per insight) |
| Deep look at one note | **redacted** item | `ONLY_IN_CLOUD` | text |

Every answer and fact shows a badge with `response.inferenceSource` (**On-device** / **Cloud · redacted**).

Alongside Firebase AI Logic, phone commands can also use **FunctionGemma 270M** on Google's LiteRT-LM runtime (on-device, optional). Gemini Nano on Android has no function calling, so this gives Kept real on-device function calling for the most common phone actions.

The privacy rule is enforced by the type system: cloud-capable calls accept only a `CloudPayload`, whose constructor is private. The only way to get one is `CloudPayload.seal()`, which:
- pseudonymises names (`[PERSON_1]`), including any distinctive part of one written on its own ("Carol" of "Aunt Carol");
- turns PII into reversible tokens (`[PHONE_1]`);
- runs leak assertions: A1 no known alias or name part, A2 no note text for Reflect, A3 no PII, A4 a size cap.

Reflect's outline also turns shop names from documents, and capitalised names Kept never learned ("the Bond Street café"), into tokens before you see the preview.

If an assertion fails, the call is **blocked** and recorded in the ledger. Names are restored on the phone after the answer comes back.

## Architecture

```mermaid
flowchart LR
  subgraph Phone["Android phone (everything below stays on device)"]
    C[Capture<br/>text · voice · share · photo] --> Q[(Durable job queue<br/>Room)]
    Q --> X[Gemini Nano<br/>ONLY_ON_DEVICE extraction]
    X --> V[Validator + RelationRules<br/>exact quotes · ontology · script checks]
    V --> G[(Room record · FTS4 · vectors)]
    G --> CG[(Context graph<br/>read from Room<br/>Kept Life Ontology)]
    CG --> T[Supersession + decision traces<br/>what changed · why · kept]
    T --> B[Daily brief]
    A[Ask · text or voice] --> RT{Router<br/>rules + Nano}
    RT -->|memory| R[Hybrid ranker<br/>vector + FTS + graph]
    RT -->|device| DV[Device agent<br/>rules · FunctionGemma · Nano<br/>validator · tiers · undo]
    DV --> OS[Android<br/>torch · clock · calendar · intents]
    RT -->|general| GN[General agent<br/>clock + Nano on the phone<br/>web search on tap]
    RT -->|health| HL[Health agent<br/>log · Health Connect · targets in code<br/>Nano over the health log]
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
  DV -. "on tap, redacted" .-> P
  GN -. "on tap, redacted" .-> P
  HL -- "meal photo only" --> F
  P -- "redacted text, or data shape only" --> F[Firebase AI Logic<br/>cloud Gemini]
  F -- "screen statements" --> GT
  F -. "App Check" .- P
```

- **Pipeline:** notes are saved first, then processed by a durable Room job queue (it survives process death and uses dedupe keys). Gemini Nano only runs while the app is in the foreground (AICore rejects background use), so a `ForegroundDrainer` drains extraction jobs then. Nano enforces a burst rate limit; the queue pauses and resumes automatically.
- **Context graph:** typed classes (Person, Organization, Place…) and typed relationships from the **Kept Life Ontology**, kept in Room (notes, facts, evidence spans, jobs) and walked in memory for "how is X connected to Y".
- **Long-term memory:** [relate-memory](https://github.com/pramodthe/relate-memory) on an embedded **Relate** graph file (`memory.rl`, Cypher), built for Android arm64. Every note and chat turn is saved as a message, searchable by meaning. Facts are graph nodes with an evidence quote checked against the message; a changed or corrected fact ends the old one and keeps it as history. Ask recalls from it before answering and records how each answer was reached, so a thumbs-down can show the facts it relied on. See [`docs/ontology.md`](docs/ontology.md) and [`docs/extraction-pipeline.md`](docs/extraction-pipeline.md).
- **Model proposes, code verifies:**
  - Nano proposes facts and relationships; code keeps only those grounded in an exact quote, allowed by the ontology, and supported by the wording.
  - A fact summary written in a different writing system from the note (for example Chinese characters in an English note) is replaced by your own quote. Facts stored before this check are repaired at start-up.
  - Supersession and decision traces are deterministic rules over the graph.
  - Answers that list a kept promise as still to do are corrected on the device.
- **Generative UI:** described [above](#generative-ui-the-component-catalog) and in [design §14.1](spec/design.md).
- **Agent:** the model only picks a tool and copies phrases. On-device code checks the allowlist, resolves dates in device time, shows a preview or an editable form, executes in a transaction, and writes an audit entry with an undo payload.

Spec: [`spec/requirements.md`](spec/requirements.md) · [`spec/design.md`](spec/design.md) · [`spec/agent-architecture.md`](spec/agent-architecture.md).

## Design system

The UI is native Jetpack Compose with one set of tokens (`ui/Theme.kt`), shared by the app screens and the generated-screen catalog:

| Token | Value | Used for |
|---|---|---|
| Canvas | `#F2F3F5` | Page background |
| Card | `#FFFFFF`, 28 dp corners, soft shadow | Every card, the bottom bar, round buttons |
| Ink | `#16181D` | Text, primary buttons, the selected tab, your chat bubbles |
| Accent | `#3D6BFF` | The assistant, links, focus rings, "true now" |
| Kinds | violet `#8B5CF6`, amber `#F59E0B`, mint `#10B981`, red `#E5484D` | Icon discs for people, due items, money and time, overdue items |
| Highlight | `#FFF1B8` | The exact words of yours that Kept relied on |
| Graph labels | Person `#4C8EDA`, Place `#57C7E3`, Organization `#F79767`, Project `#C990C0`, HealthItem `#F16667`, Thing `#8DCC93` | Graph nodes, avatars, legend |

- **Type:** Inter for everything. Large two-tone headlines (ink plus grey), 18/16/14 titles, 15/22 body.
- **Shapes:** cards at 28 dp, tiles and fields at 18 dp, pills fully round.
- **Motion:** only the mascot moves (a gentle float and glow, faster while Kept is thinking), and it stays still when the system turns animations off.
- **Light only.**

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
| **B16 documents**: types / appointments / top-1 retrieval / held-out top-1 (run 1) | **8/8** / **2/2** / **12/12** / 5/6 | — |
| **B14 phone actions**: exact tool + args, full pipeline / held-out / Gemini Nano alone; non-device messages routed to the device agent | **54/54** / 18/18 (17/17 still held out) / 51/54 (0 wrong tools); **0/28** | ≥ 90%, 0 wrong executions |
| Latency p50: extraction / Ask / screen writer / graph path query | 7.7 s / 5.4 s / 2.0 s / ~30 ms | ≤ 10 s / ≤ 6 s |
| Privacy: unredacted characters sent, recomputed over every real payload (25 Nov) | **10** ("Carol", twice, before the fix below); 0 in the outline after it | 0 |

**Read these honestly:**
- The data is synthetic and small.
- Several fixes were made while looking at the same sets. They are general mechanisms, not per-case rules, but treat the numbers as optimistic.
- Answer quality (B3) is the weakest area. Gemini Nano sometimes misreads a completed promise as open; Kept now catches that one on the device.
- Relationship recall misses facts that need reasoning across sentences.
- The deterministic supersession and trace rules were checked pair by pair, and every false link found was turned into a unit test.
- The benchmarks and the first real Reflect also found privacy bugs. Those were **blocked by our own assertions before anything was sent**. One later leak was not, and is described below.
- B14's main set was used to find and fix phrasing gaps (run 1: 87%). The held-out set was written before the fixes and never tuned on. In run 3 one held-out phrase went to the memory agent, because Gemini Nano's routing differs between runs. After the `save` route was added (25 Nov), the first rerun scored 53/54: Nano filed "Book a haircut…" as something to keep. Requests and questions are now never kept (Nano is asked again without that option), and run 4 scored 54/54.
- The health rules added on 23 Nov read four B14 calendar and contact phrases as food to log. A check before run 3 caught it; it is fixed and covered by tests. See [`bench/results/agent/b14.md`](bench/results/agent/b14.md).
- **A real Reflect payload leaked a first name.** On 25 Nov we read the outline sent that day: the graph knew "Aunt Carol", but a fact said just "Carol", and the redactor only matched whole names. The same outline also carried a shop name from a receipt ("Waitrose") and a café name the graph never learned. The assertions passed because they checked whole names too. Now every distinctive part of a known name is hidden and checked, shop names from documents and other capitalised names in the outline become tokens, and leaving out health also leaves out facts that mention a known health item or involve a doctor. Unit tests cover each case with different names, and the ledger metric now counts name parts too, which is why it shows 10 characters for the earlier runs. Still a limit: a line can hint at something sensitive without naming it ("driving is not permitted").
- The ledger metric counts identifying names (people, places, organisations, health items) and their distinctive parts, plus PII patterns. An earlier version also counted generic things learned later, such as "sofa" and "£950"; those appeared in one redacted Reflect outline sent before they became known entities. They identify no one, so they are no longer counted.

## Privacy model and honest limits

- **On the phone:** notes, recordings, photos, the graph, vectors, the ledger. Backups are disabled. *Delete everything* wipes it all.
- **Can leave the phone (redacted, with consent where it carries content):**
  - Reflect's quote-free outline of the graph, with names as tokens;
  - one Deep-look item;
  - answer fallback over redacted sources;
  - the GenUI writer's request, with names as tokens, plus the data **shape** (no values);
  - a **meal photo** when you log a meal from a photo (your choice, no consent step: a plate identifies no one). Only the photo goes, never your profile, weight, goals or food history;
  - a typed meal description, redacted;
  - the text of an ordinary note, for memory's fact extraction, **with every name replaced by a token**: Gemini Nano lists the names in the note on the phone, a rule adds capitalised words it missed, and a note the phone can't check is not sent. Turn this off in **You** to organise everything on the phone (less accurately: 0.37 against 0.90 facts F1 on a 28-message gold set).
- **Never leaves the phone:** your health profile, goals, food log, weight, steps and Health Connect data. Health questions are answered by code or by Gemini Nano on the phone. A note that mentions health (a wide word list, plus medical and prescription documents) is organised by Gemini Nano only.
- **Checkable:** the [privacy ledger](#the-privacy-ledger) shows every payload, exactly as sent.
- **What we don't claim:** anonymity of topic. The cloud can learn that *someone* asked about spending. Redaction relies on names Kept knows.
- **Free-tier quota:** the cloud writer can hit the Gemini API's per-minute limit. Kept then keeps its on-device screen.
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

Kept's memory library has no Maven package yet, so it is built from its own repository, expected next to this one:

```bash
git clone https://github.com/pramodthe/relate-memory ../learn_neo4j   # or anywhere: set relateMemory.dir=<path>/kotlin in local.properties
(cd ../learn_neo4j/kotlin && scripts/build-relate-android.sh)          # once, about 10 minutes: NDK r30, rustup and cargo-ndk
```

**Release build:** `./gradlew :app:assembleRelease` gives `app/build/outputs/apk/release/app-release.apk`. It is signed with your own key when a `keystore.properties` file sits at the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; never committed), otherwise with the debug key, which is fine for installing and judging but not for a store. Release builds ignore the `adb` test hooks (adding notes, loading the demo, benchmarks) unless they come from Kept's own screens.

1. **On-device only (no Firebase project):** works out of the box.
   - Open Kept. Onboarding checks Gemini Nano (downloading it if needed) and downloads EmbeddingGemma (184 MB, from Google's MediaPipe model storage, SHA-256 verified).
   - Optionally, tap **Try it with Maya's notes** on the welcome screen (or You → The AI on this phone → **Load Maya's demo memory**).
   - Without the cloud, screens use the on-device default layout.
2. **With cloud features (GenUI writer, Reflect, Deep look, cloud fallback, Remote Config):**
   - Create a Firebase project and add an Android app with package `app.kept`.
   - Enable **Firebase AI Logic** (Gemini Developer API), **App Check** and **Remote Config**.
   - Put `google-services.json` in `app/` (it is git-ignored) and rebuild.
   - Register the App Check debug token printed in Logcat (`DebugAppCheckProvider`) in the console.
3. **Optional: FunctionGemma for phone actions.** The model is gated on Hugging Face (Gemma terms), so Kept can't download it for you. Phone actions work without it.
   - Accept the terms on [litert-community/functiongemma-270m-ft-mobile-actions](https://huggingface.co/litert-community/functiongemma-270m-ft-mobile-actions).
   - Download `mobile_actions_q8_ekv1024.litertlm` (about 290 MB).
   - Add it to the phone in one of two ways:
     - Kept → **You → Add the FunctionGemma model**; or
     - `adb push mobile_actions_q8_ekv1024.litertlm /sdcard/Android/data/app.kept/files/models/`.
4. **Tests:** `./gradlew :app:testDebugUnitTest` runs 277 JVM tests:
   - health: calorie targets and the safe floor, the meal-estimate checks, health message rules and routing;
   - document reading and typed retrieval;
   - device rules, the device validator and router rules;
   - validator (including the script check), ontology, relation rules, supersession, traces, brief;
   - GenUI gate, redaction, verifier, dates;
   - memory: name spotting, restoring names, health-note rules, the graph browser's model and read-only check, graph paths.
5. **Launch shortcuts** (useful for demos and benchmarks):

   | Command | Does |
   |---|---|
   | `adb shell am start -n app.kept/.MainActivity --es ask "'Who is Priya?'"` | Opens the assistant and asks |
   | `adb shell am start -n app.kept/.MainActivity --es screen ledger` | Opens a screen (`ask`, `notes`, `memory`, `settings`, `ledger`, `actions`…) |
   | `adb shell am start -n app.kept/.MainActivity --es spike b10` | Relationship benchmark (also `b13` for generated screens, `b14` for phone actions and routing, `b16` for documents, `graph-real` for graph checks) |

   Or use Home → ⋯ → *Model lab*.

The debug build is arm64-v8a only (Kept needs a Gemini Nano phone, and Relate is built for arm64).

## Project layout

```
app/src/main/java/app/kept/
  AppGraph.kt            wiring: database, queue, models, graph, start-up maintenance
  MainActivity.kt        navigation, bottom bar, launch shortcuts
  ai/                    Firebase AI Logic client, prompts, @Generable schemas, FunctionGemma (LiteRT-LM)
  pipeline/              durable job queue, foreground drainer, OCR and embedding workers
  extract/               Validator (quotes, script check), RelationRules, Supersession, Traces, SummaryRepair, DocReader (document types)
  graph/                 Kept Life Ontology, relationships and path queries over Room
  memory/                relate-memory: adapters (EmbeddingGemma, Gemini Nano, cloud Gemini with names hidden),
                         the one memory file, note and chat ingestion, Ask recall, Cypher queries
  retrieval/             hybrid ranker, context packet, AskEngine, answer verifier, DocFinder (typed document retrieval)
  genui/                 Gatherer (dataset), GenUiEngine (writer + gate + compile), daily Brief
  agent/                 Router, GeneralAgent; Kept-action agent (allowlist, dates, audit, undo)
  agent/device/          phone actions: DeviceTools (registry, tiers), DeviceRules, DeviceValidator, DeviceExecutor, DeviceAgent
  health/                Health (meals, weight, answers), HealthMath (targets, energy), FoodCheck (estimate checks),
                         HealthRules (health messages), HealthContext (the log for Nano), ActivitySource (Health Connect, step counter)
  privacy/               Redactor, PII scanner, CloudPayload.seal, ledger metric
  ui/                    Theme (tokens), KeptHome (Home, Notes, bottom bar, mascot), AskScreen (assistant),
                         NoteDetailScreen, GraphExplorer (Neo4j-style explorer: nodes, expand, force layout, ring),
                         MemoryScreens (graph screen, person page), SettingsScreens (You), PrivacyScreens
  ui/a2ui/KeptA2ui.kt    the 21-component A2UI catalog and the surface host
  ui/AgentCards.kt       device-action and general-answer cards, live voice input
  ui/HealthScreens.kt    the Health screen, the meal card, the health answer card
docs/                    ontology, extraction pipeline, screenshots
bench/results/           benchmark reports
spec/                    requirements, design, tasks
testdata/maya/           the synthetic golden set
```

## Status

| Area | State |
|---|---|
| Capture, durable pipeline, extraction, context graph, supersession, decision traces, daily brief | Working on the reference device |
| Assistant with generated screens and forms, agent, reminders, privacy ledger | Working on the reference device |
| Router + device agent (22 phone tools, several steps per message, three tiers, undo) + general agent + voice input | Working on the reference device (FunctionGemma path built; needs the model file to run) |
| Health: profile and goals, meals from a photo (Gemini in the cloud, Nano fallback) or words, Health Connect + step counter, weight, health agent | Working on the reference device; photo estimates not yet benchmarked |
| UI v3: Home, Notes, note page, assistant, Neo4j-style graph explorer (expand / collapse / hide, ring actions, live layout, breadcrumb, time scrubber), person page, You | Working on the reference device |
| Firebase: AI Logic (Gemini Developer API), App Check (debug provider with a registered token), Remote Config, Anonymous Auth | Working on project `fb-ailogic26vrt-3254` |
| Cloud model | Remote Config selects `gemini-3.5-flash-lite`, with automatic fallback on overload |
| Not done | Plans that mix agents or need a model to plan them ("plan dinner and remind me to buy flowers"); connectors to outside tools (MCP); smart-home lights; an agent that acts on its own (observe → decide); adding or re-typing an edge by hand |

## Disclosure

- Code, specs and benchmark harnesses were written with the help of an AI coding assistant (Claude Code), directed and reviewed by the author. No app templates were used.
- Libraries:
  - Firebase AI Logic;
  - [relate-memory](https://github.com/pramodthe/relate-memory) (the author's own agent-memory library) on Relate 1.4.0, an embedded graph database, built from source for Android (see relate-memory's `kotlin/scripts/build-relate-android.sh`);
  - Jetpack A2UI (`androidx.a2ui`), Jetpack Compose / Material 3, Room, WorkManager;
  - MediaPipe Tasks Text (EmbeddingGemma), ML Kit Text Recognition, kotlinx.serialization;
  - LiteRT-LM (`com.google.ai.edge.litertlm`) for FunctionGemma. The model itself is not bundled: it is subject to the Gemma Terms of Use and added by the user.
- Font: Inter (SIL Open Font License 1.1), bundled in `app/src/main/res/font`.
- The mascot (`app/src/main/res/drawable-nodpi/mascot.png`) was created by the author with an AI image generator. It is also the app icon (`app/src/main/res/drawable/ic_launcher_*.xml`, `docs/logo/kept-logo.svg`), placed on the assistant gradient. The source files are kept out of the repository.
- Design references: the graph explorer follows the Neo4j Browser and FalkorDB Browser conventions (start from a node, expand neighbours, the ring of node actions, captioned nodes, labelled relationships, label overview with counts); the GenUI writer follows the "writer + gate" approach described by the OpenUI Sports project; the catalog started from the A2UI / Lynx GenUI catalogs.
- All demo and benchmark data (Maya's notes, questions, receipts) is synthetic. Phone numbers use the UK reserved drama range (07700 900xxx); emails use `example.com`.

## License

Apache License 2.0 — see [LICENSE](LICENSE). EmbeddingGemma is downloaded at runtime and is subject to the Gemma Terms of Use.
