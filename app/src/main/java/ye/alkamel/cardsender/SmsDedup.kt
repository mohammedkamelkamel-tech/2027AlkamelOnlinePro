package ye.alkamel.cardsender

import android.content.Context

object SmsDedup {
    private const val PREFS = StorageConstants.PREF_PROCESSED_SMS
    private const val WINDOW = 7L * 24L * 60L * 60L * 1000L
    private val lock = Any()

    fun wasProcessed(context: Context, fingerprint: String): Boolean = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val previous = prefs.getLong(fingerprint, 0L)
        val editor = prefs.edit()
        var removedExpired = false
        prefs.all.forEach { (key, value) ->
            val time = value as? Long
            if (time == null || now - time > WINDOW) {
                editor.remove(key)
                removedExpired = true
            }
        }
        if (removedExpired) editor.commit()
        previous > 0L && now - previous <= WINDOW
    }

    fun markProcessed(context: Context, fingerprint: String) = synchronized(lock) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(fingerprint, System.currentTimeMillis())
            .commit()
    }

    /** Atomically checks and marks [fingerprint] as processed; returns false if already processed within [WINDOW]. */
    fun tryMarkProcessed(context: Context, fingerprint: String): Boolean = synchronized(lock) {
        if (wasProcessed(context, fingerprint)) return@synchronized false
        markProcessed(context, fingerprint)
        true
    }
}
