package app.kept.memory

import android.content.Context

/** The user's memory settings, kept in the app's preferences. */
object MemoryPrefs {
    private const val FILE = "memory"
    private const val WHERE = "extractor"
    private const val CHAT_AT = "chat_saved_at"
    private const val SOURCES = "sources_migrated"
    private const val CALENDAR = "learn_calendar"
    private const val CONTACTS = "learn_contacts"
    private const val CHAT_SESSION = "chat_session"

    /**
     * Returns the memory session the chat writes to now, e.g. "chat-1764501234567": one conversation for memory, as
     * relate-memory has one per chat. "chat" until the chat is first cleared.
     */
    fun chatSession(context: Context): String = prefs(context).getString(CHAT_SESSION, null) ?: KeptMemory.CHAT

    /**
     * Starts a new chat session, because the user cleared the chat: what follows is a new conversation for memory. The
     * old session stays in memory, with the facts learned from it.
     *
     * @return The new session's id, e.g. "chat-1764501234567".
     */
    fun newChatSession(context: Context): String =
        "${KeptMemory.CHAT}-${System.currentTimeMillis()}".also { prefs(context).edit().putString(CHAT_SESSION, it).apply() }

    /**
     * Where facts are extracted: in the cloud with names hidden on the phone first (the default), or on the phone only.
     * A note that mentions health is always extracted on the phone, whatever this says.
     */
    fun where(context: Context): KeptChatModel.Where =
        runCatching { KeptChatModel.Where.valueOf(prefs(context).getString(WHERE, null).orEmpty()) }.getOrDefault(KeptChatModel.Where.CLOUD)

    /** The time of the newest chat turn already saved to memory (epoch ms); null before the first one. */
    fun chatSavedAt(context: Context): Long? = prefs(context).getLong(CHAT_AT, -1L).takeIf { it >= 0 }

    /** Records that chat turns up to [at] (epoch ms) are in memory. */
    fun setChatSavedAt(context: Context, at: Long) = prefs(context).edit().putLong(CHAT_AT, at).apply()

    /** Saves the user's choice, e.g. `Where.CLOUD`. */
    fun setWhere(context: Context, where: KeptChatModel.Where) = prefs(context).edit().putString(WHERE, where.name).apply()

    /** True once memory has moved from notes saved as chat messages to sources (see SourceMigration). */
    fun sourcesMigrated(context: Context): Boolean = prefs(context).getBoolean(SOURCES, false)

    /** Records that the move to sources is done. */
    fun setSourcesMigrated(context: Context) = prefs(context).edit().putBoolean(SOURCES, true).apply()

    /** True if memory learns from the calendar (see CalendarConnector). Off by default. */
    fun calendar(context: Context): Boolean = prefs(context).getBoolean(CALENDAR, false)

    /** Saves whether memory learns from the calendar; off forgets what it taught at the next sync. */
    fun setCalendar(context: Context, on: Boolean) = prefs(context).edit().putBoolean(CALENDAR, on).apply()

    /** True if memory learns from starred contacts (see ContactsConnector). Off by default. */
    fun contacts(context: Context): Boolean = prefs(context).getBoolean(CONTACTS, false)

    /** Saves whether memory learns from starred contacts; off forgets what they taught at the next sync. */
    fun setContacts(context: Context, on: Boolean) = prefs(context).edit().putBoolean(CONTACTS, on).apply()

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
