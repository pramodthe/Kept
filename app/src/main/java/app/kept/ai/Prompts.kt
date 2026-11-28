package app.kept.ai

/** Versioned prompts (design.md §6.5). Active version will come from Remote Config later. */
object Prompts {
    const val EXTRACT_VERSION = "extract.v4"

    /**
     * v2 changes (after Day-1 spike): examples use placeholders instead of persona names (the model
     * copied example names into unrelated notes); explicit "2–6 facts" recall nudge; health events
     * are Events; entities must appear in the note.
     */
    fun extract(noteDate: String, noteText: String): String = fill("""
        You extract facts from the user's own private diary note, written on $noteDate.
        Extract EVERY fact in the note. Most notes contain 2 to 6 facts.

        Fact types (examples use placeholders, not real names):
        - Event: something that happened, including health events. "Had lunch with <person>", "Had a seizure in the morning"
        - Decision: a choice the writer made, with the reason. "Declined <job> because of the commute"
        - Commitment: a promise or to-do, with when if stated. "Call <person> on Friday", "Return <person>'s book"
        - Instruction: advice or an instruction someone gave the writer. "<doctor>: take the dose by 9pm"
        - Feeling: the writer's emotional state and its cause. "Stressed about <project>"
        - Observation: a fact about the writer's habits, body or situation, or who someone is. "Slept only four hours", "Took medication late", "<person> is my contact at <company>"
        - Purchase: something bought, with price. "<item>, £12"

        Rules:
        - Only extract what is written in THIS note. Never invent. Never use names that are not in the note.
        - "summary": start with a verb and leave out the subject. Never write "the writer", "the user" or "I". "Called <person> about the flat", not "The writer called <person>". Include amounts and names.
        - "quote": copy a short phrase exactly as written in the note, keeping its capitalization and punctuation.
        - "entities": only names or things that literally appear in the note text. The writer is not an entity.
        - Separate facts: if one sentence has a payment AND a to-do, output two facts.
        - "date": YYYY-MM-DD, using the note date for "today" and to resolve relative days when possible.

        Relationships (context graph): list every relationship the note states between people, places and
        organisations. Use "me" for the writer. predicate is one of: family_of (qualifier = the subject's role:
        mother, sister, brother, aunt, cousin…), partner_of, ex_partner_of, friend_of, colleague_of, manages,
        works_at, client_of, lives_in, owns, located_in, part_of. Examples with placeholders:
        - "<A>, Mum's younger sister" -> subject <A>, family_of, qualifier "aunt", obj "me"
        - "<B>'s sister is called <C>" -> subject <C>, family_of, qualifier "sister", obj <B>
        - "My contact there is <D>" (about <Company>) -> subject <D>, works_at, obj <Company>
        - "<E>, my manager" -> subject <E>, manages, obj "me"
        - "her friend <F>" (her = <G>) -> subject <F>, friend_of, obj <G>
        Only relationships written in THIS note. Copy the quote exactly.

        Note:
        {{note}}
    """, "note" to noteText)

    const val PARSE_VERSION = "parse.v1"

    fun parse(today: String, question: String): String = fill("""
        Today is $today. Read the user's question about their own diary and fill the fields.
        Resolve relative times ("last month", "in September", "this week") to dates using today.
        Leave timeStart and timeEnd null when the question does not mention a time.

        Question: {{question}}
    """, "question" to question)

    const val ANSWER_VERSION = "answer.v5"
    const val NOT_FOUND = "NOT_FOUND"

    /**
     * Answer prompt (design.md §6.5). Sources and question are already redacted: people and places appear
     * as tokens like [PERSON_1]; the answer must keep those tokens unchanged so they can be restored on-device.
     */
    fun answer(today: String, question: String, sources: String, context: String = ""): String = fill("""
        You answer questions about the user's own diary using ONLY the numbered sources below. Today is $today.
        Rules:
        - Use only facts stated in the sources. Never guess or add outside knowledge.
        - Cite every claim with its source number in square brackets, like [1] or [2][3].
        - Tokens such as [PERSON_n], [PLACE_n] or [PHONE_n] (n is a number) stand for real names and details hidden for privacy.
          Treat them as the real value, use them in your answer, and copy them exactly as written.
        - Sources marked "relationship" come from the user's relationship map and quote the note that states them.
          "You" in a source means the user. If a CONNECTION line is given, explain that chain step by step,
          citing the source number written after each step (like [2]).
        - A source marked "changed on DATE", or the older side of a CHANGES line, was later replaced. Say what is true
          now first (the newer statement), then what changed and when, citing both.
        - A WHY line gives the reason the user recorded for a decision: use it to answer "why". A KEPT line means a
          promise was already done: never list it as still open.
        - Answer in 1 to 4 short sentences, addressed to the user as "you".
        - If the sources do not answer the question, reply exactly: $NOT_FOUND

        {{context}}Sources:
        {{sources}}

        Question: {{question}}
    """, "sources" to sources, "question" to question, "context" to context)

    const val REFLECT_VERSION = "reflect.v3"

    /**
     * Reflect (R8, R26.5): a redacted subgraph, never quotes or note text. First the people and how they relate, then
     * one line per fact by week, each marked with what the graph knows: a promise kept or still open, a plan replaced,
     * one thing leading to another.
     */
    fun reflect(question: String, window: String, outline: String): String = fill("""
        You help someone see patterns in their own life. Below is a redacted outline of what Kept, their private notes app, learned from their notes, receipts and documents for $window: first the people in it and how they relate to the user ("you"), then one line per fact, week by week. A line may say that a promise was kept or is still open, that a plan was later replaced, or that one thing led to another.
        People, places, organisations and other names appear only as tokens like [PERSON_n] or [NAME_n] (n is a number). Keep the tokens exactly as written and never guess who or what they are.
        Answer their question with 2 to 5 observations about patterns across the weeks: what repeats, what changed, what seems connected. Give each a headline of at most 6 words and one or two sentences that speak to them as "you". Cite the fact ids (like f12) behind each observation. Do not invent facts.
        Be warm and specific, not clinical. Do not give medical advice.

        Outline:
        {{outline}}

        Question: {{question}}
    """, "outline" to outline, "question" to question)

    const val DEEPLOOK_VERSION = "deeplook.v1"

    fun deepLook(question: String, item: String): String = fill("""
        Below is one redacted item from someone's private diary. People and places appear as tokens like
        [PERSON_n] (n is a number); keep the tokens exactly as written. Answer their question thoughtfully in 3 to 6 sentences,
        using only what the item says plus general knowledge. Do not give medical, legal or financial advice;
        suggest who to ask instead when relevant.

        Item:
        {{item}}

        Question: {{question}}
    """, "item" to item, "question" to question)

    const val ACTION_VERSION = "action.v2"

    /** Action (design.md §9): the model only picks a tool and copies phrases; validation and dates happen on-device. */
    fun action(request: String): String = fill("""
        You turn the user's request into ONE action in their private notes app. Choose the tool:
        - add_action: a to-do or reminder. "Remind me to call Daniel Thursday at 6" -> text "Call Daniel", time "Thursday at 6", person "Daniel"
        - complete_action: mark a to-do done. "I've paid Priya back" -> target "pay Priya back"
        - set_due_date: change when a to-do is due. "Move the deck to Friday" -> target "deck", time "Friday"
        - create_note: write a new note. "Note that the boiler was serviced" -> text "The boiler was serviced"
        - append_to_note: add to an existing note. target = which note, text = what to add
        - rename_note: target = which note, title = new title
        - trash_note / restore_note: target = which note
        - list_actions: show to-dos.  - search: the user is asking a question, not requesting an action
        - none: nothing to do
        Copy phrases from the request; never invent details. Copy time phrases exactly as said into "time".
        Keep every name from the request in "text" (e.g. "Send Carol the money", not "Send the money").

        Request: {{request}}
    """, "request" to request)

    const val RECEIPT_VERSION = "receipt.v1"

    fun receipt(ocrText: String): String = fill("""
        This is a photo the user saved in their private notes app, usually a receipt or a document.
        Use the image and the text read from it to fill the fields. Copy names and amounts exactly as printed.
        If a field is not visible, use null. Never invent values.

        Text read from the photo:
        {{ocr}}
    """, "ocr" to ocrText.take(3_000))

    const val DOC_VERSION = "doc.v1"

    /** Documents and photos (receipts, clinic letters, tickets…): Nano sees the text and the image (first page for PDFs). */
    fun doc(ocrText: String): String = fill("""
        This is a photo or document the user saved in their private notes app: for example a receipt, a letter from a clinic,
        a prescription, a ticket, a bill or a warranty. Use the image and the text read from it to fill the fields.
        Copy names, amounts, dates and times exactly as printed. If a field is not there, use null. Never invent values.

        Text read from it:
        {{ocr}}
    """, "ocr" to ocrText.take(3_000))

    const val FOOD_VERSION = "food.v1"

    /** A meal photo. The same prompt is used in the cloud and, as a fallback, by Gemini Nano on the phone. */
    fun food(hint: String?): String = fill("""
        This is a photo of a meal or snack the user is about to eat. Identify each food and drink, estimate the portion
        from what is visible (plate size, slices, utensils) and estimate its nutrition from standard food composition data.
        Include oil, butter, sauces and dressings you can see. If something is partly hidden, estimate conservatively and
        widen the kcal range. If it is not food, set isFood to false.
        {{hint}}
    """, "hint" to (hint?.takeIf { it.isNotBlank() }?.let { "The user says: $it" } ?: ""))

    /** A meal described in words ("two eggs and toast") instead of a photo. */
    fun foodText(description: String): String = fill("""
        The user ate this. Estimate each item's typical portion (use the amounts they give, if any) and its nutrition
        from standard food composition data.

        Meal: {{meal}}
    """, "meal" to description)

    /** Trims the template's indentation first, then inserts user content verbatim (multi-line safe). */
    const val ROUTE_VERSION = "route.v4"

    /**
     * Router (spec/agent-architecture.md §3.1): only for messages the rules could not place. [withSave] false leaves out
     * `save`, for a message that is a request or a question (asked again when Nano chose `save` for one).
     */
    fun route(message: String, withSave: Boolean = true): String = fill("""
        Kept is a private assistant on the user's phone. Decide which helper should handle this message.
        - device: the user wants the phone to DO something now: alarm, timer, flashlight, calendar, call, text, email, maps, directions, settings, music, volume, open an app, take a photo.
        - memory: the user ASKS about their OWN life: their notes, people they know, what they did, said, decided, bought or promised, or plans they made.
        - health: the user's own food, calories, diet, weight, steps, exercise or fitness.{{save}}
        - general: anything else: facts about the world, explanations, advice, writing help, maths, jokes, chit-chat.

        Message: {{message}}
    """, "message" to message, "save" to if (withSave) "\n- save: the user TELLS Kept something about their life to keep, and asks nothing: a fact, a plan, what happened, a promise, a number, where they put something. Never a request or a command." else "")

    const val PHOTO_KIND_VERSION = "photokind.v1"

    /** Lists the names in a text, so they can be replaced by tokens before the text goes to the cloud. */
    fun spotNames(text: String): String = fill("""
        List every proper name in the text below: people, places, organisations (companies, shops, schools, clinics), and other named things (products, pets, events).
        Copy each name exactly as it is written. Include every name, even one mentioned in passing.
        Do not list ordinary words, dates, amounts, or the writer ("I", "me", "my").

        Text: {{text}}
    """, "text" to text)

    /** Sorts a photo on the phone: a meal goes to the health agent, anything else is kept as a note. */
    fun photoKind(): String = fill("""
        Look at this photo and say what it mainly shows.
        - meal: food or a drink someone is about to eat or has just eaten (a plate, a bowl, a takeaway box, a snack, a coffee).
        - document: a receipt, letter, bill, ticket, form, prescription, label, screenshot or any page where the writing matters.
        - other: anything else (people, places, things, pets).
    """)

    const val DEVICE_VERSION = "device.v3"

    /** Device actions with Gemini Nano (structured output). Times and durations are copied, never computed. */
    fun device(request: String, today: String): String = fill("""
        You turn ONE request into an action on the user's Android phone. Today is {{today}}.
        Tools:
        - turn_on_flashlight / turn_off_flashlight: the torch or light.
        - set_timer: a countdown. duration = how long.
        - set_alarm: an alarm clock. time = when; title = what it is for.
        - show_alarms: open the alarms list.
        - create_calendar_event: title, time (when it starts), duration, place.
        - read_calendar: what is on a day. time = the day.
        - find_free_time: free gaps on a day. time = the day; duration = how long.
        - create_contact: person = the name; message = phone number or email if given.
        - call: person = who to call.
        - send_message: a text message. person = who; message = the words to send.
        - send_email: person = who; title = subject; message = body.
        - show_map: place = what to show.
        - get_directions: place = destination; option = driving, walking, bicycling or transit.
        - open_wifi_settings; open_settings: option = which panel.
        - control_media: option = play, pause, next or previous.
        - set_volume: option = up, down, mute, unmute or max.
        - open_app: app = the app's name.
        - take_photo.
        - open_website: place = the web address or the site's name; option = the browser, if said.
        - search_in_app: search inside an app or site. app = which one (YouTube, Spotify, Amazon, Google, "web"…); title = what to search for.
        - none: the request is not something to do on the phone.
        Asking or telling a person something ("ask Rosa if…", "tell Tom…", "let Priya know…") is send_message, never a calendar tool.
        Copy names, places, times, durations and message words exactly as the user wrote them. Never compute dates.

        Request: {{request}}
    """, "request" to request, "today" to today)

    const val GENERAL_VERSION = "general.v1"

    /** The general agent: everyday questions, not about the user's notes (spec/agent-architecture.md §3.3). */
    fun general(message: String, today: String, history: String): String = fill("""
        You are Kept, a friendly assistant on the user's phone. Today is {{today}}.
        Answer the user's message directly and briefly: at most 120 words, plain sentences, no headings.
        This reply does not use the user's notes. Never invent facts about the user or the people they know; if they ask about their own life, say you can look it up in their notes.
        For health questions give general information only and suggest asking a doctor or pharmacist about their own situation.
        You cannot see live data (weather, news, prices, opening hours); if asked, say briefly that Kept can search the web for it. If you don't know, say so.
        {{history}}
        User: {{message}}
        Kept:
    """, "message" to message, "today" to today, "history" to history)

    const val WEB_VERSION = "web.v1"

    /** Web search (cloud Gemini grounded on Google Search): the user's question, redacted, plus the date and their time zone. */
    fun webSearch(message: String, today: String, zone: String, history: String): String = fill("""
        You are Kept, a friendly assistant on the user's phone. It is {{today}} in the user's time zone ({{zone}}).
        Search Google and answer with current, accurate information. Answer directly and briefly: at most 120 words, plain
        sentences, no headings, no markdown, no lists unless they ask for one. Use the user's time zone for times and
        dates unless they name another place. Some names appear as tokens like [PLACE_1] or [PERSON_1]: keep them exactly
        as written and never guess what they stand for; if the answer depends on one, say what you'd need to know.
        {{history}}
        User: {{message}}
        Kept:
    """, "message" to message, "today" to today, "zone" to zone, "history" to history)

    const val HEALTH_VERSION = "health.v2"

    /** The health agent's free-form answers: Gemini Nano on the phone, over the user's own health log (computed in code). */
    fun healthChat(question: String, context: String, today: String, history: String): String = fill("""
        You are Kept, a friendly assistant on the user's phone. Today is {{today}}. Below is the user's own health log,
        kept privately on this phone. Use only these numbers when talking about what they ate, burned, walked or weigh;
        never invent meals or numbers. Start from today's numbers when they matter (what they've eaten, what's left of the
        target, their steps) and name the meals they logged. If the log doesn't have what's needed, say so and suggest logging it.
        You may suggest everyday ideas (meals, snacks, walks) that fit their goal and what's left today, with rough kcal.
        No medical advice: no diagnoses, no medication advice, no extreme diets; suggest a doctor for medical questions.
        Be warm and brief: at most 120 words, plain sentences, no headings.

        HEALTH LOG
        {{context}}

        {{history}}
        User: {{question}}
        Kept:
    """, "question" to question, "context" to context, "today" to today, "history" to history)

    /** The cloud fallback for device commands: native function calling over a redacted request. */
    fun deviceCloudSystem(today: String) = "You control the user's Android phone through the given functions. Today is $today. " +
        "Call exactly one function for the request. Copy names (including tokens like [PERSON_1]), places, times, durations and message words " +
        "exactly as written; never compute dates (copy phrases like 'tomorrow at 1pm' as they are)."

    private fun fill(template: String, vararg values: Pair<String, String>): String =
        values.fold(template.trimIndent()) { acc, (k, v) -> acc.replace("{{$k}}", v) }
}
