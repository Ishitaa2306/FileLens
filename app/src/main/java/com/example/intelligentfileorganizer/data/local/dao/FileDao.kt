package com.example.intelligentfileorganizer.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.intelligentfileorganizer.data.local.entity.FileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FileDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFile(file: FileEntity): Long

    @Query("SELECT * FROM files WHERE id = :id LIMIT 1")
    suspend fun getFileById(id: Long): FileEntity?

    @Query("SELECT * FROM files WHERE id = :id LIMIT 1")
    fun observeFileById(id: Long): Flow<FileEntity?>

    @Query("SELECT * FROM files WHERE documentUri = :documentUri LIMIT 1")
    suspend fun getFileByDocumentUri(documentUri: String): FileEntity?

    @Query("SELECT * FROM files WHERE documentUri = :documentUri LIMIT 1")
    fun observeFileByDocumentUri(documentUri: String): Flow<FileEntity?>

    @Query("SELECT * FROM files WHERE sourceKey = :sourceKey LIMIT 1")
    suspend fun getFileBySourceKey(sourceKey: String): FileEntity?

    @Query("SELECT * FROM files WHERE originalSourceUri = :sourceUri LIMIT 1")
    suspend fun getFileByOriginalSourceUri(sourceUri: String): FileEntity?

    @Query("SELECT * FROM files WHERE folderId = :folderId AND isInRecycleBin = 0 ORDER BY storedName COLLATE NOCASE ASC")
    fun observeFilesByFolder(folderId: Long): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE folderId = :folderId AND isInRecycleBin = 0 ORDER BY storedName COLLATE NOCASE ASC")
    suspend fun getFilesByFolder(folderId: Long): List<FileEntity>

    @Query("SELECT * FROM files WHERE isInRecycleBin = 0 ORDER BY importedAt DESC LIMIT :limit")
    fun observeRecentFiles(limit: Int = 10): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE isInRecycleBin = 0 ORDER BY importedAt DESC")
    fun observeAllFiles(): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE isInRecycleBin = 0 ORDER BY importedAt DESC")
    suspend fun getAllFiles(): List<FileEntity>

    @Query("SELECT * FROM files WHERE isInRecycleBin = 1 ORDER BY recycledAt DESC")
    fun observeRecycleBinFiles(): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE isInRecycleBin = 1 ORDER BY recycledAt DESC")
    suspend fun getRecycleBinFiles(): List<FileEntity>

    @Query("SELECT * FROM files WHERE isInRecycleBin = 0 AND expiryTimestamp IS NOT NULL AND expiryTimestamp <= :currentTimestamp")
    suspend fun getExpiredFiles(currentTimestamp: Long): List<FileEntity>

    @Query("SELECT * FROM files WHERE isInRecycleBin = 0 AND expiryTimestamp IS NOT NULL AND expiryTimestamp > :currentTimestamp")
    suspend fun getActiveTimedFiles(currentTimestamp: Long): List<FileEntity>

    @Update
    suspend fun updateFile(file: FileEntity)

    @Query("DELETE FROM files WHERE id = :id")
    suspend fun deleteFileById(id: Long)

    @Query("SELECT storedName FROM files WHERE folderId = :folderId AND isInRecycleBin = 0")
    suspend fun getExistingFileNamesInFolder(folderId: Long): List<String>
}
