package com.telesync.wifi.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SyncPhase {
    IDLE,
    CONNECTING_TELEGRAM,
    VERIFYING_CHANNEL,
    SCANNING_FOLDERS,
    UPLOADING,
    RATE_LIMITED,
    PAUSED_WRONG_WIFI,
    STOPPED_WITH_ERROR
}

data class SyncLiveState(
    val phase: SyncPhase = SyncPhase.IDLE,
    val statusDetail: String = "Ready",
    val verifiedChannelTitle: String? = null,
    val currentFileName: String? = null,
    val currentUploadedBytes: Long = 0L,
    val currentTotalBytes: Long = 0L,
    val currentSpeedBytesPerSec: Long = 0L,
    val activeItemUploadedBytes: Map<Long, Long> = emptyMap(),
    val sessionUploadedCount: Int = 0,
    val sessionTotalCount: Int = 0,
    val rateLimitSecondsRemaining: Int = 0,
    val rateLimitTotalSeconds: Int = 0,
    val lastSyncedTimestamp: Long? = null,
    val lastSyncedSsid: String? = null,
    val lastError: String? = null
) {
    val isActive: Boolean
        get() = phase in setOf(
            SyncPhase.CONNECTING_TELEGRAM,
            SyncPhase.VERIFYING_CHANNEL,
            SyncPhase.SCANNING_FOLDERS,
            SyncPhase.UPLOADING,
            SyncPhase.RATE_LIMITED
        )
}

object SyncStateHolder {
    private val _state = MutableStateFlow(SyncLiveState())
    val state: StateFlow<SyncLiveState> = _state.asStateFlow()

    fun update(transform: (SyncLiveState) -> SyncLiveState) {
        _state.update(transform)
    }

    fun clearError() {
        _state.update {
            if (it.phase == SyncPhase.STOPPED_WITH_ERROR) {
                it.copy(phase = SyncPhase.IDLE, statusDetail = "Ready", lastError = null)
            } else {
                it.copy(lastError = null)
            }
        }
    }
}
