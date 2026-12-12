package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class RecycledArchivedSubfolder(
    val relativePath: String,
    val name: String,
    val parentRelativePath: String?,
    val createdAt: Long
)

data class RecycledArchivedFile(
    val relativeArchivePath: String,
    val folderRelativePath: String,
    val originalName: String,
    val storedName: String,
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val importedAt: Long,
    val sourceKey: String?,
    val originalSourceUri: String?
)

data class RecycledFolderItem(
    val id: String,
    val name: String,
    val originalParentId: Long?,
    val originalParentPath: String,
    val recycledAt: Long,
    val expiryTimestamp: Long,
    val totalFilesCount: Int,
    val totalSubfoldersCount: Int,
    val totalSizeBytes: Long,
    val archiveDirPath: String,
    val subfolders: List<RecycledArchivedSubfolder>,
    val files: List<RecycledArchivedFile>
)

class RecycledFolderStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _recycledFolders = MutableStateFlow(loadAll())
    val recycledFolders: StateFlow<List<RecycledFolderItem>> = _recycledFolders.asStateFlow()

    @Synchronized
    fun getAll(): List<RecycledFolderItem> = loadAll()

    @Synchronized
    fun getById(id: String): RecycledFolderItem? = loadAll().firstOrNull { it.id == id }

    @Synchronized
    fun add(item: RecycledFolderItem) {
        val current = loadAll().filterNot { it.id == item.id }
        val updated = listOf(item) + current
        saveAll(updated)
        _recycledFolders.value = updated
    }

    @Synchronized
    fun remove(id: String): RecycledFolderItem? {
        val current = loadAll()
        val removed = current.firstOrNull { it.id == id } ?: return null
        val updated = current.filterNot { it.id == id }
        saveAll(updated)
        _recycledFolders.value = updated
        return removed
    }

    private fun loadAll(): List<RecycledFolderItem> {
        val raw = preferences.getString(KEY_ITEMS_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val subfoldersJson = obj.optJSONArray("subfolders") ?: JSONArray()
                    val subfolders = buildList(subfoldersJson.length()) {
                        for (j in 0 until subfoldersJson.length()) {
                            val sub = subfoldersJson.getJSONObject(j)
                            add(
                                RecycledArchivedSubfolder(
                                    relativePath = sub.getString("relativePath"),
                                    name = sub.getString("name"),
                                    parentRelativePath = sub.optString("parentRelativePath").takeIf { it.isNotEmpty() },
                                    createdAt = sub.optLong("createdAt", System.currentTimeMillis())
                                )
                            )
                        }
                    }
                    val filesJson = obj.optJSONArray("files") ?: JSONArray()
                    val files = buildList(filesJson.length()) {
                        for (j in 0 until filesJson.length()) {
                            val f = filesJson.getJSONObject(j)
                            add(
                                RecycledArchivedFile(
                                    relativeArchivePath = f.getString("relativeArchivePath"),
                                    folderRelativePath = f.optString("folderRelativePath", ""),
                                    originalName = f.getString("originalName"),
                                    storedName = f.getString("storedName"),
                                    mimeType = f.optString("mimeType", "application/octet-stream"),
                                    extension = f.optString("extension", ""),
                                    sizeBytes = f.optLong("sizeBytes", 0L),
                                    importedAt = f.optLong("importedAt", System.currentTimeMillis()),
                                    sourceKey = f.optString("sourceKey").takeIf { it.isNotEmpty() },
                                    originalSourceUri = f.optString("originalSourceUri").takeIf { it.isNotEmpty() }
                                )
                            )
                        }
                    }
                    add(
                        RecycledFolderItem(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            originalParentId = if (obj.has("originalParentId") && !obj.isNull("originalParentId")) {
                                obj.getLong("originalParentId")
                            } else null,
                            originalParentPath = obj.optString("originalParentPath", "Root"),
                            recycledAt = obj.getLong("recycledAt"),
                            expiryTimestamp = obj.getLong("expiryTimestamp"),
                            totalFilesCount = obj.optInt("totalFilesCount", files.size),
                            totalSubfoldersCount = obj.optInt("totalSubfoldersCount", subfolders.size),
                            totalSizeBytes = obj.optLong("totalSizeBytes", files.sumOf { it.sizeBytes }),
                            archiveDirPath = obj.getString("archiveDirPath"),
                            subfolders = subfolders,
                            files = files
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAll(items: List<RecycledFolderItem>) {
        val array = JSONArray()
        items.forEach { item ->
            val subArray = JSONArray()
            item.subfolders.forEach { sub ->
                subArray.put(
                    JSONObject().apply {
                        put("relativePath", sub.relativePath)
                        put("name", sub.name)
                        put("parentRelativePath", sub.parentRelativePath ?: "")
                        put("createdAt", sub.createdAt)
                    }
                )
            }
            val fileArray = JSONArray()
            item.files.forEach { f ->
                fileArray.put(
                    JSONObject().apply {
                        put("relativeArchivePath", f.relativeArchivePath)
                        put("folderRelativePath", f.folderRelativePath)
                        put("originalName", f.originalName)
                        put("storedName", f.storedName)
                        put("mimeType", f.mimeType)
                        put("extension", f.extension)
                        put("sizeBytes", f.sizeBytes)
                        put("importedAt", f.importedAt)
                        put("sourceKey", f.sourceKey ?: "")
                        put("originalSourceUri", f.originalSourceUri ?: "")
                    }
                )
            }
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    if (item.originalParentId != null) {
                        put("originalParentId", item.originalParentId)
                    } else {
                        put("originalParentId", JSONObject.NULL)
                    }
                    put("originalParentPath", item.originalParentPath)
                    put("recycledAt", item.recycledAt)
                    put("expiryTimestamp", item.expiryTimestamp)
                    put("totalFilesCount", item.totalFilesCount)
                    put("totalSubfoldersCount", item.totalSubfoldersCount)
                    put("totalSizeBytes", item.totalSizeBytes)
                    put("archiveDirPath", item.archiveDirPath)
                    put("subfolders", subArray)
                    put("files", fileArray)
                }
            )
        }
        preferences.edit().putString(KEY_ITEMS_JSON, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "recycled_folders_store"
        private const val KEY_ITEMS_JSON = "recycled_folders_json"
    }
}
