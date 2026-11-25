package com.example.intelligentfileorganizer.data.repository

import com.example.intelligentfileorganizer.data.local.entity.FileEntity
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.storage.SafFolderDeletionReport

internal data class FolderMetadataDeletionPlan(
    val folderIds: Set<Long>,
    val folderRootsToDelete: Set<Long>,
    val fileIds: Set<Long>
)

internal fun createFolderMetadataDeletionPlan(
    rootFolderId: Long,
    folders: List<FolderEntity>,
    files: List<FileEntity>,
    storageReport: SafFolderDeletionReport
): FolderMetadataDeletionPlan {
    val foldersById = folders.associateBy { it.id }
    val deletedFolderRoots = folders
        .filter { it.documentUri in storageReport.deletedFolderUris }
        .mapTo(mutableSetOf()) { it.id }
    if (storageReport.rootDeleted) deletedFolderRoots.add(rootFolderId)

    val deletedFolderIds = if (storageReport.rootDeleted) {
        folders.mapTo(mutableSetOf()) { it.id }
    } else {
        folders.filter { folder ->
            var currentId: Long? = folder.id
            var isDeleted = false
            while (currentId != null) {
                if (currentId in deletedFolderRoots) {
                    isDeleted = true
                    break
                }
                currentId = foldersById[currentId]?.parentId
            }
            isDeleted
        }.mapTo(mutableSetOf()) { it.id }
    }

    val deletedFileIds = files.asSequence()
        .filter { it.documentUri in storageReport.deletedFileUris || it.folderId in deletedFolderIds }
        .mapTo(mutableSetOf()) { it.id }

    return FolderMetadataDeletionPlan(
        folderIds = deletedFolderIds,
        folderRootsToDelete = deletedFolderRoots.intersect(deletedFolderIds),
        fileIds = deletedFileIds
    )
}
