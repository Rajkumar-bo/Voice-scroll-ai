package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface CloudUiState<out T> {
    data object Loading : CloudUiState<Nothing>
    data class Success<T>(val data: T) : CloudUiState<T>
    data class Error(val message: String) : CloudUiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val privacyEnabled: Boolean = true,
    val restoreOnType: Boolean = true,
    val readOnlyMode: Boolean = false,
    val tokenOptimization: String = TokenOptimizationLevel.BALANCED.name,
    val customKeywords: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AutomationMacroDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val prompt: String = "",
    val provider: String = AiProvider.GEMINI_BUILT_IN.id,
    val category: String = "automation",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudAuditLogDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val source: String = "",
    val method: String = "",
    val toolName: String? = null,
    val requestSummary: String = "",
    val responseSummary: String = "",
    val durationMs: Long = 0L,
    val succeeded: Boolean = true,
    val piiRedactions: Long = 0L,
    val tokensSaved: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)
