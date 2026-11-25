package app.kept.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouterRulesTest {
    private val names = listOf("priya", "daniel", "tom", "rosa", "dr okafor", "okafor", "keppra", "leeds")
    private fun r(s: String) = RouterRules.quick(s, names)

    @Test fun deviceCommands() {
        listOf("Turn on the flashlight", "turn on a light", "Set an alarm for 6:30", "What's on my calendar tomorrow?", "Call my mum",
            "Text Daniel I'm running late", "navigate to the station", "pause the music", "write an email to Tom about Friday",
            "Let Priya know I'm 10 minutes late", "ask Tom if he's free on Friday")
            .forEach { assertEquals(it, Intent.DEVICE, r(it)) }
    }

    @Test fun keptActionsStayWithTheExistingAgent() {
        listOf("Remind me to call Daniel tomorrow at 6", "Note that the boiler was serviced", "I've paid Priya back")
            .forEach { assertEquals(it, Intent.KEPT_ACTION, r(it)) }
    }

    @Test fun retrievalIsMemoryNeverDevice() {
        listOf("Find the photo of my blood test letter", "Show me the receipt for the kettle", "Where's my Argos receipt",
            "pull up the scan of my prescription", "show me my voice notes from Friday", "open the letter from the clinic")
            .forEach { assertEquals(it, Intent.MEMORY, r(it)) }
        assertEquals(Intent.DEVICE, r("Take a photo"))
        assertEquals(Intent.DEVICE, r("Show Brighton Pier on the map"))
        assertEquals(Intent.DEVICE, r("show me my alarms"))
    }

    @Test fun memoryQuestions() {
        listOf("Why did I turn down the Leeds job?", "Who is Priya?", "When did I call Daniel?", "How is Tom connected to Rosa?",
            "What did I spend money on recently?", "What is Keppra for?")
            .forEach { assertEquals(it, Intent.MEMORY, r(it)) }
    }

    @Test fun generalQuestions() {
        listOf("What's the capital of Peru?", "Tell me a joke", "hi", "Thanks!", "Who invented the telephone?", "how many ml in a cup",
            "Write a poem about the sea", "Translate good morning into Spanish", "12*7")
            .forEach { assertEquals(it, Intent.GENERAL, r(it)) }
    }

    @Test fun ambiguousGoesToTheModel() {
        assertNull(r("When is the dentist?"))
        assertNull("a statement, not a question", r("Priya's birthday is on the 3rd of March"))
        assertEquals(Intent.DEVICE, r("I want to wake up at half six"))
        assertNull(r("Is it going to rain"))
    }

    @Test fun notesAboutCallingAreNotesNotCalls() {
        listOf("Add a note to call my parents", "Take a note: boiler serviced today", "New to-do: renew passport", "Remind me to call my parents tonight at 7")
            .forEach { assertEquals(it, Intent.KEPT_ACTION, r(it)) }
    }

    @Test fun addingToTheCalendarOrContactsIsNotLoggingFood() {
        listOf("Add lunch with Priya tomorrow at 1pm at Bond Street café to my calendar", "Add a meeting with Gemma on Monday at 2pm to my calendar",
            "Add Jonah Reid to my contacts with the email jonah@example.com", "add Rosa to my contacts with the email rosa@example.com")
            .forEach { assertEquals(it, Intent.DEVICE, r(it)) }
        assertEquals(Intent.HEALTH, r("Add a flat white to my food diary"))
        assertEquals(Intent.HEALTH, r("Log two eggs and toast for breakfast"))
    }

    @Test fun websitesSearchesAndMultiStepGoToTheDeviceAgent() {
        listOf("Open Chrome and go to YouTube", "Go to youtube.com", "Find a kettle on Amazon", "Search YouTube for lo-fi music",
            "Turn on the flashlight and set a timer for 5 minutes")
            .forEach { assertEquals(it, Intent.DEVICE, r(it)) }
        assertEquals(Intent.MEMORY, r("What did I buy on Amazon?"))
        assertEquals(Intent.MEMORY, r("Find the receipt on Amazon"))
    }

    @Test fun savedNotesDropTheCommandWords() {
        assertEquals("Call my parents", Agent.cleanText("Add a note to call my parents"))
        assertEquals("Boiler serviced today", Agent.cleanText("Take a note: boiler serviced today"))
        assertEquals("Renew passport", Agent.cleanText("New to-do: renew passport"))
        assertEquals("The boiler was serviced", Agent.cleanText("Note that the boiler was serviced."))
        assertEquals("already clean text is left alone", "Call Daniel", Agent.cleanText("Call Daniel"))
        assertEquals("Notebook for Priya", Agent.cleanText("Notebook for Priya"))
    }
}
