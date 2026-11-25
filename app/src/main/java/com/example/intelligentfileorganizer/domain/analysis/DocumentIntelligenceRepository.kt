package com.example.intelligentfileorganizer.domain.analysis

import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisResult
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.util.AppResult

interface DocumentIntelligenceRepository {
    suspend fun analyzeFile(
        fileId: Long,
        extraction: DocumentAnalysisResult? = null
    ): AppResult<DocumentIntelligenceSnapshot>

    suspend fun getSnapshot(fileId: Long): AppResult<DocumentIntelligenceSnapshot>

    suspend fun recommendIncoming(
        extraction: DocumentAnalysisResult
    ): AppResult<FolderRecommendationResult>

    suspend fun getAvailableFolders(): List<FolderItem>

    suspend fun recordRecommendationFeedback(
        fileId: Long,
        folderId: Long,
        accepted: Boolean
    )

    suspend fun moveFileToFolder(fileId: Long, folderId: Long): AppResult<FileItem>

    suspend fun createFolderAndMove(
        fileId: Long,
        folderName: String,
        parentFolderId: Long?
    ): AppResult<FileItem>
}
