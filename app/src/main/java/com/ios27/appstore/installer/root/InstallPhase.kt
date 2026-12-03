package com.ios27.appstore.installer.root

/**
 * Lifecycle phases published by [InstallManager.progress].
 *
 * The order is meaningful: a normal install flows
 * IDLE -> CONNECTING -> DOWNLOADING -> (PAUSED -> CONNECTING -> DOWNLOADING) ->
 * INSTALLING -> SUCCESS (or FAILED / CANCELLED).
 */
enum class InstallPhase {
    IDLE,
    QUEUED,
    CONNECTING,
    DOWNLOADING,
    PAUSED,
    INSTALLING,
    SUCCESS,
    FAILED,
    CANCELLED
}
