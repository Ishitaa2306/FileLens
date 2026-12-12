package com.example.intelligentfileorganizer.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.intelligentfileorganizer.data.local.entity.OrganizationActivityEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OrganizationActivityDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(activity: OrganizationActivityEntity): Long

    @Update
    suspend fun update(activity: OrganizationActivityEntity)

    @Query("SELECT * FROM organization_activity WHERE sourceKey = :sourceKey LIMIT 1")
    suspend fun getBySourceKey(sourceKey: String): OrganizationActivityEntity?

    @Query("SELECT * FROM organization_activity WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): OrganizationActivityEntity?

    @Query("SELECT * FROM organization_activity ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<OrganizationActivityEntity>>

    @Query("SELECT * FROM organization_activity ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<OrganizationActivityEntity>

    @Query(
        "SELECT * FROM organization_activity " +
            "WHERE status = 'ORGANIZED' AND reviewStatus = 'PENDING' " +
            "ORDER BY createdAt ASC"
    )
    fun observePendingReviews(): Flow<List<OrganizationActivityEntity>>

    @Query(
        "SELECT * FROM organization_activity " +
            "WHERE status = 'ORGANIZED' " +
            "ORDER BY createdAt DESC LIMIT :limit"
    )
    fun observeHistory(limit: Int = 200): Flow<List<OrganizationActivityEntity>>

    @Query("UPDATE organization_activity SET reviewStatus = 'CONFIRMED', updatedAt = :updatedAt WHERE id = :id")
    suspend fun confirmReview(id: Long, updatedAt: Long): Int

    @Query(
        "DELETE FROM organization_activity " +
            "WHERE createdAt < :cutoffTimestamp AND status != 'PROCESSING'"
    )
    suspend fun deleteOlderThan(cutoffTimestamp: Long): Int

    @Query(
        "UPDATE organization_activity SET destinationFileId = NULL, status = 'NEEDS_ATTENTION', " +
            "detail = 'The organized copy is no longer available.' " +
            "WHERE destinationFileId IS NOT NULL AND destinationFileId NOT IN (:existingFileIds)"
    )
    suspend fun markMissingFiles(existingFileIds: List<Long>)

    @Query(
        "UPDATE organization_activity SET destinationFileId = NULL, status = 'NEEDS_ATTENTION', " +
            "detail = 'The organized copy is no longer available.' WHERE destinationFileId IS NOT NULL"
    )
    suspend fun markAllFilesMissing()

    @Query(
        "UPDATE organization_activity SET destinationFileId = NULL, status = 'NEEDS_ATTENTION', " +
            "detail = 'The organized copy was removed.' WHERE destinationFileId IN (:fileIds)"
    )
    suspend fun markFilesMissing(fileIds: List<Long>)

    @Query("UPDATE organization_activity SET destinationFolderPath = :newPath WHERE destinationFolderId = :folderId")
    suspend fun updateDestinationPathForFolder(folderId: Long, newPath: String)
}
