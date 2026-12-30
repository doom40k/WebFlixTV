package com.tvwebdav.player.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tvwebdav.player.domain.model.SortField
import com.tvwebdav.player.domain.model.SortOrder
import com.tvwebdav.player.domain.model.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "webflix_tv_prefs"
)

data class BrowserPreferences(
    val viewMode: ViewMode = ViewMode.CARD,
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val lastServerId: Long? = null
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val SORT_FIELD = stringPreferencesKey("sort_field")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val LAST_SERVER_ID = longPreferencesKey("last_server_id")
    }

    val preferencesFlow: Flow<BrowserPreferences> = context.userPreferencesDataStore.data.map { prefs ->
        BrowserPreferences(
            viewMode = prefs[Keys.VIEW_MODE]?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() }
                ?: ViewMode.CARD,
            sortField = prefs[Keys.SORT_FIELD]?.let { runCatching { SortField.valueOf(it) }.getOrNull() }
                ?: SortField.NAME,
            sortOrder = prefs[Keys.SORT_ORDER]?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() }
                ?: SortOrder.ASC,
            lastServerId = prefs[Keys.LAST_SERVER_ID]
        )
    }

    suspend fun setViewMode(mode: ViewMode) {
        context.userPreferencesDataStore.edit { it[Keys.VIEW_MODE] = mode.name }
    }

    suspend fun setSort(field: SortField, order: SortOrder) {
        context.userPreferencesDataStore.edit {
            it[Keys.SORT_FIELD] = field.name
            it[Keys.SORT_ORDER] = order.name
        }
    }

    suspend fun setLastServerId(serverId: Long?) {
        context.userPreferencesDataStore.edit {
            if (serverId == null) {
                it.remove(Keys.LAST_SERVER_ID)
            } else {
                it[Keys.LAST_SERVER_ID] = serverId
            }
        }
    }
}
