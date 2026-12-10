package ye.alkamel.cardsender

import android.content.Context

object ContactMap {
    private const val PREFS = StorageConstants.PREF_ALTERNATE_NUMBERS
    private const val KEY_MAP = "map_"
    private const val KEY_PREFIX = "map_sim1_"
    private fun storageKey(alternate: String) = KEY_PREFIX + alternate.trim()

    fun getPhone(context: Context, alternate: String): String? = getPhone(context, alternate, SimRouting.DEFAULT_SIM)

    fun getPhone(context: Context, alternate: String, sim: Int): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = storageKey(alternate)
        val current = prefs.getString(key, null)
        if (!current.isNullOrBlank()) return current
        val legacy = prefs.getString(KEY_MAP + alternate.trim(), null)
        if (!legacy.isNullOrBlank()) {
            prefs.edit().putString(key, legacy).remove(KEY_MAP + alternate.trim()).apply()
            return legacy
        }
        return null
    }

    fun setPhone(context: Context, alternate: String, phone: String) = setPhone(context, alternate, phone, SimRouting.DEFAULT_SIM)

    fun setPhone(context: Context, alternate: String, phone: String, sim: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(storageKey(alternate), phone.trim()).remove(KEY_MAP + alternate.trim()).apply()
    }

    fun remove(context: Context, alternate: String) = remove(context, alternate, SimRouting.DEFAULT_SIM)

    fun remove(context: Context, alternate: String, sim: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(storageKey(alternate)).apply()
    }

    fun all(context: Context): Map<String, String> = all(context, SimRouting.DEFAULT_SIM)

    fun all(context: Context, sim: Int): Map<String, String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val legacy = prefs.all.filterKeys { it.startsWith(KEY_MAP) && !it.startsWith(KEY_PREFIX) && !it.startsWith("map_sim2_") }
        if (legacy.isNotEmpty()) {
            val editor = prefs.edit()
            legacy.forEach { (key, value) ->
                val alternate = key.removePrefix(KEY_MAP)
                val phone = value as? String
                if (alternate.isNotBlank() && !phone.isNullOrBlank()) editor.putString(storageKey(alternate), phone)
                editor.remove(key)
            }
            editor.apply()
        }
        return prefs.all.filterKeys { it.startsWith(KEY_PREFIX) }.mapNotNull { (key, value) ->
            val alternate = key.removePrefix(KEY_PREFIX)
            val phone = value as? String
            if (alternate.isNotBlank() && !phone.isNullOrBlank()) alternate to phone else null
        }.toMap()
    }
}
