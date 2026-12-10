package ye.alkamel.cardsender.ui.theme

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import ye.alkamel.cardsender.StorageConstants

/**
 * Persists the user's Dark / Light appearance preference in SharedPreferences.
 * Defaults to Dark Mode (#090D16) per «الكامل-مبيعات» design system specification.
 */
object ThemePreference {
    private const val KEY_DARK_MODE = "ui_dark_mode_enabled"

    fun isDarkMode(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DARK_MODE, true)
    }

    fun setDarkMode(context: Context, dark: Boolean) {
        context.applicationContext
            .getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_MODE, dark)
            .apply()
    }
}

@Stable
data class ThemeModeController(
    val isDark: Boolean = true,
    val onToggle: (Boolean) -> Unit = {}
)

val LocalThemeModeController = staticCompositionLocalOf { ThemeModeController() }
