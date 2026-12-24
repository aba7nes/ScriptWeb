package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "userscripts")
data class UserscriptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val namespace: String = "https://scriptweb.local/",
    val version: String = "1.0.0",
    val description: String = "",
    val author: String = "",
    val matchPatterns: String = "",
    val excludePatterns: String = "",
    val runAt: String = "document-end",
    val grants: String = "",
    val requires: String = "",
    val sourceCode: String,
    val enabled: Boolean = true,
    val updateUrl: String = "",
    val downloadUrl: String = "",
    val homepageUrl: String = "",
    val noFrames: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val runCount: Int = 0
)

@Entity(
    tableName = "script_storage",
    primaryKeys = ["scriptId", "key"]
)
data class ScriptStorageEntity(
    val scriptId: Long,
    val key: String,
    val value: String
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "history_entries")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)
