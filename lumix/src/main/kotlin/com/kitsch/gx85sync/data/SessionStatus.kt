package com.kitsch.gx85sync.data

enum class SessionPhase {
    IDLE,
    REQUESTING,
    WAITING_CONFIRM,
    READY,
    SKIPPED,
    FAILED,
}

data class SessionStatus(
    val phase: SessionPhase = SessionPhase.IDLE,
    val message: String = "",
    val usecase: String? = null,
)
