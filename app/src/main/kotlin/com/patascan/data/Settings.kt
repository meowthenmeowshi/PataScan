package com.patascan.data

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import com.patascan.core.export.Paper
import com.patascan.core.imaging.ScanFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String) { SYSTEM("Same as phone"), LIGHT("Light"), DARK("Dark") }

@Serializable
enum class SortBy(val label: String) {
    NEWEST("Newest first"), OLDEST("Oldest first"), CHANGED("Last changed"), NAME("Name, A to Z"),
}

@Serializable
enum class ReadLanguage(val label: String, val code: String) {
    BOTH("Bangla and English", "ben+eng"), BANGLA("Bangla only", "ben"), ENGLISH("English only", "eng"),
}

@Serializable
enum class FlashMode(val label: String) { OFF("Flash off"), ON("Flash on"), AUTO("Auto flash"), TORCH("Light stays on") }

@Serializable
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val filter: ScanFilter = ScanFilter.MAGIC,
    val autoCapture: Boolean = true,
    val findEdges: Boolean = true,
    val fine: Boolean = false,
    val language: ReadLanguage = ReadLanguage.BOTH,
    val paper: Paper = Paper.FIT,
    val sort: SortBy = SortBy.NEWEST,
    val grid: Boolean = false,
    val flash: FlashMode = FlashMode.OFF,
    val stampNote: String = "",
    val wideCards: Boolean = false,
)

class Prefs(private val context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(
        store.getString(KEY, null)?.let { runCatching { Library.JSON.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings(),
    )
    val settings: StateFlow<Settings> = current

    val now: Settings get() = current.value

    fun change(block: (Settings) -> Settings) {
        val before = current.value
        val after = block(before)
        current.value = after
        store.edit { putString(KEY, Library.JSON.encodeToString(Settings.serializer(), after)) }
        if (after.theme != before.theme) tellSystem(after.theme)
    }

    /** Lets Android draw the start screen in the chosen colours too. */
    private fun tellSystem(theme: ThemeMode) {
        if (Build.VERSION.SDK_INT < 31) return
        context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
            when (theme) {
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    private companion object {
        const val KEY = "settings"
    }
}
