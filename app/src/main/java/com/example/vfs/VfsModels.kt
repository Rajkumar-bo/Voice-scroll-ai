package com.example.vfs

import java.util.UUID

enum class VfsAccessMode(val label: String) {
    READ_WRITE("RW"),
    READ_ONLY("RO")
}

data class VfsMountInfo(
    val virtualRoot: String,
    val label: String,
    val description: String,
    val accessMode: VfsAccessMode,
    val hostPath: String,
    val fileCount: Int = 0,
    val usedBytes: Long = 0L
)

data class VfsEntry(
    val virtualPath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val mountRoot: String
)

data class VfsSnapshotRecord(
    val snapshotId: String,
    val label: String,
    val sourceVirtualPath: String,
    val fileCount: Int,
    val sizeBytes: Long,
    val sha256: String,
    val createdAtMs: Long
)

data class VfsActivityEvent(
    val id: String = UUID.randomUUID().toString(),
    val operation: String,
    val virtualPath: String,
    val source: String,
    val success: Boolean,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class VfsTelemetryState(
    val initialized: Boolean = false,
    val quotaBytes: Long = 256L * 1024L * 1024L,
    val usedBytes: Long = 0L,
    val totalFiles: Int = 0,
    val totalProjects: Int = 0,
    val mounts: List<VfsMountInfo> = emptyList(),
    val snapshots: List<VfsSnapshotRecord> = emptyList(),
    val recentEvents: List<VfsActivityEvent> = emptyList()
)
