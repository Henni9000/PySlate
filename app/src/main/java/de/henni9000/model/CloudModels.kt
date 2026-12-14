package de.henni9000.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val pythonVersion: String = "Python subset",
    val gitRemoteUrl: String = "",
    val fileCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudProjectFile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val relativePath: String = "",
    val content: String = "",
    val sha256Hash: String = "",
    @get:PropertyName("isManifest") @PropertyName("isManifest")
    val isManifest: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudUserSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fontSizeSp: Long = 14L,
    val tabWidth: Long = 4L,
    val softWrap: Boolean = false,
    val showLineNumbers: Boolean = true,
    val autoIndent: Boolean = true,
    val autoCloseBrackets: Boolean = true,
    val formatOnSave: Boolean = false,
    val realTimeLinting: Boolean = true,
    val ligaturesEnabled: Boolean = true,
    val autoInstallMissingImports: Boolean = false,
    val toolbarKeyIds: List<String> = emptyList(),
    val syntaxThemeId: String = "vivid_dark",
    val customSyntaxSpec: String = "",
    val accentColorHex: String = "#38BDF8",
    val showIndentGuides: Boolean = true,
    val showWhitespace: Boolean = false,
    val boldKeywords: Boolean = true,
    val italicComments: Boolean = true,
    val autoSaveEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

fun IdeSettings.toFirestoreCreateMap(userId: String): Map<String, Any> {
    return mapOf(
        "userId" to userId,
        "fontSizeSp" to fontSizeSp.toLong(),
        "tabWidth" to tabWidth.toLong(),
        "softWrap" to softWrap,
        "showLineNumbers" to showLineNumbers,
        "autoIndent" to autoIndent,
        "autoCloseBrackets" to autoCloseBrackets,
        "formatOnSave" to formatOnSave,
        "realTimeLinting" to realTimeLinting,
        "ligaturesEnabled" to ligaturesEnabled,
        "autoInstallMissingImports" to autoInstallMissingImports,
        "toolbarKeyIds" to toolbarKeyIds.take(24),
        "syntaxThemeId" to syntaxThemeId.take(40),
        "customSyntaxSpec" to customSyntaxSpec.take(512),
        "accentColorHex" to accentColorHex.take(16),
        "showIndentGuides" to showIndentGuides,
        "showWhitespace" to showWhitespace,
        "boldKeywords" to boldKeywords,
        "italicComments" to italicComments,
        "autoSaveEnabled" to autoSaveEnabled,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

fun IdeSettings.toFirestoreUpdateMap(): Map<String, Any> {
    return mapOf(
        "fontSizeSp" to fontSizeSp.toLong(),
        "tabWidth" to tabWidth.toLong(),
        "softWrap" to softWrap,
        "showLineNumbers" to showLineNumbers,
        "autoIndent" to autoIndent,
        "autoCloseBrackets" to autoCloseBrackets,
        "formatOnSave" to formatOnSave,
        "realTimeLinting" to realTimeLinting,
        "ligaturesEnabled" to ligaturesEnabled,
        "autoInstallMissingImports" to autoInstallMissingImports,
        "toolbarKeyIds" to toolbarKeyIds.take(24),
        "syntaxThemeId" to syntaxThemeId.take(40),
        "customSyntaxSpec" to customSyntaxSpec.take(512),
        "accentColorHex" to accentColorHex.take(16),
        "showIndentGuides" to showIndentGuides,
        "showWhitespace" to showWhitespace,
        "boldKeywords" to boldKeywords,
        "italicComments" to italicComments,
        "autoSaveEnabled" to autoSaveEnabled,
        "updatedAt" to FieldValue.serverTimestamp()
    )
}
