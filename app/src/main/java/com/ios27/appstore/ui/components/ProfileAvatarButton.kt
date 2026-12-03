package com.ios27.appstore.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.R

/**
 * Provides the active user profile avatar model (`java.io.File` for custom photo,
 * `String` URL for synced Google Play photo, or `null` for default fallback).
 */
val LocalUserAvatarModel = staticCompositionLocalOf<Any?> { null }

/**
 * Renders the circular user profile avatar inside header buttons and the account
 * hub. Displays the synced Google Play or custom photo when available, falling back
 * smoothly to [Icons.Filled.Person] while loading or on error/null.
 */
@Composable
fun ProfileAvatarContent(
    avatarModel: Any?,
    tint: Color,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    val resolvedContentDescription = contentDescription ?: stringResource(R.string.settings_account)
    val context = LocalContext.current
    val density = LocalDensity.current
    val targetPx = with(density) { (iconSize * 3f).roundToPx().coerceAtLeast(128) }

    var loaded by remember(avatarModel) { mutableStateOf(false) }
    var failed by remember(avatarModel) { mutableStateOf(false) }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (avatarModel == null || !loaded || failed) {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = resolvedContentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }

        if (avatarModel != null && !failed) {
            val request = remember(context, avatarModel, targetPx) {
                ImageRequest.Builder(context)
                    .data(avatarModel)
                    .size(targetPx, targetPx)
                    .precision(Precision.INEXACT)
                    .scale(Scale.FILL)
                    .crossfade(200)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = resolvedContentDescription,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                onSuccess = { loaded = true },
                onError = { failed = true },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }
    }
}
