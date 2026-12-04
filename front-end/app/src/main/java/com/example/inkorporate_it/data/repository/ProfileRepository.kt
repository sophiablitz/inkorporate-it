package com.example.inkorporate_it.data.repository

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.inkorporate_it.model.Avatar
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first

// One small file in the app's private storage. Only one of these may exist per file name.
private val Context.profileStore by preferencesDataStore(name = "profile")

/**
 * Remembers the player's name and blob between launches (#277), so the
 * composables never touch storage. If Avatar gets new fields, add them here too.
 */
class ProfileRepository(context: Context) {
    private val store = context.applicationContext.profileStore

    /** The saved name and blob, or null on the first launch (or if the file can't be read). */
    suspend fun load(): Pair<String, Avatar>? {
        val prefs = store.data.catch { emit(emptyPreferences()) }.first()
        val name = prefs[NAME] ?: return null
        val default = Avatar()
        return name to Avatar(
            hatId = prefs[HAT] ?: default.hatId,
            eyesId = prefs[EYES] ?: default.eyesId,
            inkColor = prefs[INK_COLOR]?.let { Color(it) } ?: default.inkColor,
        )
    }

    suspend fun save(name: String, avatar: Avatar) {
        store.edit {
            it[NAME] = name
            it[HAT] = avatar.hatId
            it[EYES] = avatar.eyesId
            it[INK_COLOR] = avatar.inkColor.toArgb() // Color → Int, like AvatarSaver
        }
    }

    private companion object {
        val NAME = stringPreferencesKey("username")
        val HAT = stringPreferencesKey("hat_id")
        val EYES = stringPreferencesKey("eyes_id")
        val INK_COLOR = intPreferencesKey("ink_color")
    }
}
