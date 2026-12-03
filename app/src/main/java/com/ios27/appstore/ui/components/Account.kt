package com.ios27.appstore.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repository.RepositoryProvider

/**
 * Thin compatibility bridge delegating legacy callers to the in-window
 * expandable [AccountSettingsSheet].
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun AccountSheet(
    updates: List<AppInfo>,
    installed: List<AppInfo>,
    onDismiss: () -> Unit,
    onUpdate: (AppInfo) -> Unit,
    onUpdateAll: () -> Unit,
    onUninstall: (AppInfo) -> Unit,
    onOpen: (AppInfo) -> Unit
) {
    val context = LocalContext.current
    val repository = remember(context) { RepositoryProvider.repository(context) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visible = true
    }

    AccountSettingsSheet(
        visible = visible,
        updates = updates,
        repository = repository,
        onDismiss = { visible = false },
        onExitAnimationFinished = onDismiss,
        onUpdate = onUpdate,
        onUpdateAll = onUpdateAll,
        onOpenApp = onOpen
    )
}
