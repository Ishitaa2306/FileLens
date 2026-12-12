package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class PendingDuplicateDownload(
    val id: String,
    val sourceKey: String,
    val sourceFilePath: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val existingFileId: Long,
    val existingFileName: String,
    val existingFolderPath: String,
    val detectedAt: Long
)

class DuplicateDownloadStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _pendingDuplicates = MutableStateFlow(loadPending())
    val pendingDuplicates: StateFlow<List<PendingDuplicateDownload>> = _pendingDuplicates.asStateFlow()

    @Synchronized
    fun addPending(entry: PendingDuplicateDownload): Boolean {
        val current = loadPending()
        if (current.any { it.sourceKey == entry.sourceKey || it.id == entry.id }) {
            return false
        }
        val updated = current + entry
        savePending(updated)
        _pendingDuplicates.value = updated
        return true
    }

    @Synchronized
    fun getById(id: String): PendingDuplicateDownload? =
        loadPending().firstOrNull { it.id == id }

    @Synchronized
    fun removePending(id: String): PendingDuplicateDownload? {
        val current = loadPending()
        val removed = current.firstOrNull { it.id == id } ?: return null
        val updated = current.filterNot { it.id == id }
        savePending(updated)
        _pendingDuplicates.value = updated
        return removed
    }

    @Synchronized
    fun promoteToFront(id: String) {
        val current = loadPending()
        val target = current.firstOrNull { it.id == id } ?: return
        val updated = listOf(target) + current.filterNot { it.id == id }
        savePending(updated)
        _pendingDuplicates.value = updated
    }

    @Synchronized
    fun markCancelled(sourceKey: String) {
        val existing = preferences.getStringSet(KEY_CANCELLED_KEYS, emptySet())?.toMutableList() ?: mutableListOf()
        if (sourceKey !in existing) {
            existing.add(sourceKey)
            if (existing.size > MAX_CANCELLED_KEYS) {
                existing.removeAt(0)
            }
            preferences.edit().putStringSet(KEY_CANCELLED_KEYS, existing.toSet()).apply()
        }
    }

    @Synchronized
    fun isCancelled(sourceKey: String): Boolean {
        val existing = preferences.getStringSet(KEY_CANCELLED_KEYS, emptySet()) ?: emptySet()
        return sourceKey in existing
    }

    private fun loadPending(): List<PendingDuplicateDownload> {
        val raw = preferences.getString(KEY_PENDING_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        PendingDuplicateDownload(
                            id = obj.getString("id"),
                            sourceKey = obj.getString("sourceKey"),
                            sourceFilePath = obj.getString("sourceFilePath"),
                            fileName = obj.getString("fileName"),
                            mimeType = obj.optString("mimeType", ""),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            existingFileId = obj.getLong("existingFileId"),
                            existingFileName = obj.optString("existingFileName", ""),
                            existingFolderPath = obj.optString("existingFolderPath", ""),
                            detectedAt = obj.optLong("detectedAt", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun savePending(list: List<PendingDuplicateDownload>) {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("sourceKey", item.sourceKey)
                    put("sourceFilePath", item.sourceFilePath)
                    put("fileName", item.fileName)
                    put("mimeType", item.mimeType)
                    put("sizeBytes", item.sizeBytes)
                    put("existingFileId", item.existingFileId)
                    put("existingFileName", item.existingFileName)
                    put("existingFolderPath", item.existingFolderPath)
                    put("detectedAt", item.detectedAt)
                }
            )
        }
        preferences.edit().putString(KEY_PENDING_JSON, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "duplicate_downloads_store"
        private const val KEY_PENDING_JSON = "pending_duplicates_json"
        private const val KEY_CANCELLED_KEYS = "cancelled_source_keys"
        private const val MAX_CANCELLED_KEYS = 500
    }
}
