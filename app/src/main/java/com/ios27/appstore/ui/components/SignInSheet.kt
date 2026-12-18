package com.ios27.appstore.ui.components

import android.accounts.AccountManager
import android.app.Activity
import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Immutable
private data class WebLoginLaunchConfig(
    val preselectedEmail: String? = null,
    val clearCookiesBeforeLoad: Boolean = preselectedEmail.isNullOrBlank()
)

/**
 * In-window iOS 27 Liquid Glass sign-in sheet.
 *
 * Presents:
 * 1. Primary `Continue with Google` button (native Android Google Account picker via
 *    `AccountManager.newChooseAccountIntent` feeding into [GoogleLoginWebViewDialog]).
 * 2. Understated `Enter a different email manually` link for fresh blank WebView login.
 * 3. Secondary `Browse Without Signing In` option for anonymous Play browsing or keeping the active session.
 */
@Composable
fun SignInSheet(
    visible: Boolean,
    isAddingAccount: Boolean,
    authState: PlayAuthState,
    onDismiss: () -> Unit,
    onExitAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val accountChangeVersion by GooglePlayAuthManager.accountChangeVersion.collectAsState()
    var webLoginTarget by remember { mutableStateOf<WebLoginLaunchConfig?>(null) }

    var openBaselineVersion by remember { mutableLongStateOf(Long.MAX_VALUE) }
    var openedWhileSignedIn by remember { mutableStateOf(true) }

    val presentation = remember { Animatable(0f) }
    val dismissDragPx = remember { Animatable(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(visible) {
        if (visible) {
            openBaselineVersion = accountChangeVersion
            openedWhileSignedIn = authState is PlayAuthState.SignedIn
            settleJob?.cancel()
            dismissDragPx.snapTo(0f)
            presentation.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 360f)
            )
        } else {
            openBaselineVersion = Long.MAX_VALUE
            openedWhileSignedIn = true
            webLoginTarget = null
            settleJob?.cancel()
            presentation.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
            )
            dismissDragPx.snapTo(0f)
            onExitAnimationFinished()
        }
    }

    // Auto-dismiss as soon as OAuth sign-in succeeds and updates GooglePlayAuthManager.
    LaunchedEffect(visible, authState, accountChangeVersion, openBaselineVersion, openedWhileSignedIn) {
        if (!visible || openBaselineVersion == Long.MAX_VALUE) return@LaunchedEffect
        val versionAdvanced = accountChangeVersion > openBaselineVersion
        val transitionedToSignedIn = !openedWhileSignedIn && authState is PlayAuthState.SignedIn
        if ((versionAdvanced && authState is PlayAuthState.SignedIn) || transitionedToSignedIn) {
            webLoginTarget = null
            onDismiss()
        }
    }

    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val pickedEmail = result.data
                ?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            if (pickedEmail != null) {
                webLoginTarget = WebLoginLaunchConfig(
                    preselectedEmail = pickedEmail,
                    clearCookiesBeforeLoad = false
                )
            }
        }
    }

    fun launchNativeGooglePicker() {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        try {
            val pickerIntent = AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf("com.google"),
                null,
                null,
                null,
                null
            )
            accountPickerLauncher.launch(pickerIntent)
        } catch (_: ActivityNotFoundException) {
            webLoginTarget = WebLoginLaunchConfig(
                preselectedEmail = null,
                clearCookiesBeforeLoad = true
            )
        } catch (_: SecurityException) {
            webLoginTarget = WebLoginLaunchConfig(
                preselectedEmail = null,
                clearCookiesBeforeLoad = true
            )
        }
    }

    BackHandler(enabled = visible) {
        if (webLoginTarget != null) {
            webLoginTarget = null
            if (isAddingAccount) {
                GooglePlayAuthManager.clearAuthErrorIfNeeded()
            }
        } else {
            onDismiss()
        }
    }

    webLoginTarget?.let { config ->
        GoogleLoginWebViewDialog(
            preselectedEmail = config.preselectedEmail,
            clearCookiesBeforeLoad = config.clearCookiesBeforeLoad,
            onDismiss = {
                webLoginTarget = null
                if (isAddingAccount) {
                    GooglePlayAuthManager.clearAuthErrorIfNeeded()
                }
            }
        )
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val layout = LocalAppWindowLayout.current
        val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val dismissThresholdPx = with(density) { 104.dp.toPx() }
        val maxSheetHeightDp = if (layout.isTablet) {
            (maxHeight * 0.86f).coerceAtLeast(360.dp)
        } else {
            with(density) { (containerHeightPx * 0.88f).toDp() }
        }
        val tabletSheetWidth = minOf(520.dp, (maxWidth - 48.dp).coerceAtLeast(320.dp))

        fun applyDragDelta(dy: Float): Float {
            if (dy == 0f) return 0f
            settleJob?.cancel()
            val next = (dismissDragPx.value + dy * 0.92f).coerceAtLeast(0f)
            val consumed = next - dismissDragPx.value
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                dismissDragPx.snapTo(next)
            }
            return consumed
        }

        fun settleAfterDrag(velocityY: Float): Boolean {
            if (dismissDragPx.value > dismissThresholdPx || velocityY > 1300f) {
                onDismiss()
                return true
            }
            if (dismissDragPx.value > 0f) {
                settleJob?.cancel()
                settleJob = scope.launch {
                    dismissDragPx.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f)
                    )
                }
                return true
            }
            return false
        }

        val sheetNestedScroll = remember(dismissThresholdPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && dismissDragPx.value > 0f) {
                        return Offset(0f, applyDragDelta(available.y))
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) {
                        return Offset(0f, applyDragDelta(available.y))
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    return if (settleAfterDrag(available.y)) available else Velocity.Zero
                }
            }
        }

        val dragFade = (1f - (dismissDragPx.value / (containerHeightPx * 0.40f))).coerceIn(0f, 1f)
        val scrimAlpha = if (layout.isTablet) {
            0.38f * presentation.value
        } else {
            0.50f * presentation.value * dragFade
        }

        // Dimmed backdrop behind the sign-in sheet
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(interactionSource = null, indication = null) {
                    if (visible) onDismiss()
                }
        )

        val canvasBackground = if (isDark) Color(0xFF0A0A0C) else Color(0xFFF2F2F7)
        val sheetShape = if (layout.isTablet) {
            RoundedCornerShape(26.dp)
        } else {
            RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        }
        val topRimColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.85f)
        val navBarBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val sheetBackdrop = rememberLayerBackdrop()
        val dragState = rememberDraggableState { delta -> applyDragDelta(delta) }
        val scrollState = rememberScrollState()

        val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
        val secondaryBg = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
        val secondaryBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)

        Box(
            modifier = Modifier
                .align(if (layout.isTablet) Alignment.Center else Alignment.BottomCenter)
                .then(
                    if (layout.isTablet) Modifier.width(tabletSheetWidth)
                    else Modifier.fillMaxWidth()
                )
                .heightIn(max = maxSheetHeightDp)
                .graphicsLayer {
                    if (layout.isTablet) {
                        val scale = 0.94f + 0.06f * presentation.value
                        scaleX = scale
                        scaleY = scale
                        alpha = presentation.value
                    } else {
                        val hiddenOffset = (size.height.takeIf { it > 0f } ?: containerHeightPx * 0.7f)
                        translationY = (1f - presentation.value) * hiddenOffset + dismissDragPx.value
                    }
                }
                .shadow(
                    elevation = if (layout.isTablet) 28.dp else 24.dp,
                    shape = sheetShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.34f),
                    spotColor = Color.Black.copy(alpha = 0.34f)
                )
                .clip(sheetShape)
                .background(canvasBackground)
                .drawWithContent {
                    drawContent()
                    val strokePx = 0.75.dp.toPx()
                    val cornerPx = if (layout.isTablet) 26.dp.toPx() else 28.dp.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to topRimColor,
                            0.18f to topRimColor.copy(alpha = 0.25f),
                            0.35f to Color.Transparent
                        ),
                        topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
                        size = Size(size.width - strokePx, size.height + cornerPx),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = strokePx)
                    )
                }
                .clickable(interactionSource = null, indication = null) {}
                .then(if (!layout.isTablet) Modifier.nestedScroll(sheetNestedScroll) else Modifier)
        ) {
            val glassConfig = LocalLiquidGlassConfig.current
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (visible && glassConfig.needsButtonsLiveBackdrop) {
                            Modifier.layerBackdrop(sheetBackdrop)
                        } else {
                            Modifier
                        }
                    )
                    .background(canvasBackground)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(
                            start = 20.dp,
                            end = 20.dp,
                            top = 74.dp,
                            bottom = if (layout.isTablet) 24.dp else navBarBottomDp + 24.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 72.dp Sleek Play Store Badge
                    PlayStoreEmblemBadge(
                        isDark = isDark,
                        modifier = Modifier.size(72.dp)
                    )

                    Spacer(Modifier.height(18.dp))

                    Text(
                        text = if (isAddingAccount) {
                            stringResource(R.string.signin_add_google_account)
                        } else {
                            stringResource(R.string.signin_to_google_play)
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 22.sp,
                        lineHeight = 27.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = stringResource(R.string.signin_subtitle),
                        color = mutedColor,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )

                    if (!isAddingAccount && authState is PlayAuthState.Error && authState.message.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(IosRed.copy(alpha = if (isDark) 0.18f else 0.10f))
                                .border(
                                    0.5.dp,
                                    IosRed.copy(alpha = 0.32f),
                                    RoundedCornerShape(14.dp)
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = authState.message,
                                color = IosRed,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // Action Container Card (rounded 22.dp iOS 27 card)
                    IosSettingsCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Primary Action: Continue with Google (native Android Account Picker)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .pressScale(0.97f)
                                    .clip(CircleShape)
                                    .background(IosBlue)
                                    .clickable(role = Role.Button) { launchNativeGooglePicker() }
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color.White),
                                    contentAlignment = Alignment.Center
                                ) {
                                    GoogleGEmblem(modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.signin_continue_with_google),
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Spacer(Modifier.height(4.dp))

                            // Understated text link for users who want a fresh manual email login
                            Text(
                                text = stringResource(R.string.signin_enter_email_manually),
                                color = IosBlue,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        webLoginTarget = WebLoginLaunchConfig(
                                            preselectedEmail = null,
                                            clearCookiesBeforeLoad = true
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )

                            Spacer(Modifier.height(8.dp))

                            // Secondary Action: Browse Without Signing In
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .pressScale(0.97f)
                                    .clip(CircleShape)
                                    .background(secondaryBg)
                                    .border(0.75.dp, secondaryBorder, CircleShape)
                                    .clickable(role = Role.Button) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (isAddingAccount) {
                                            GooglePlayAuthManager.clearAuthErrorIfNeeded()
                                        } else {
                                            GooglePlayAuthManager.continueAnonymously(context)
                                            LiquidGlassNotificationManager.show(
                                                message = context.getString(R.string.signin_continuing_anonymous),
                                                type = LiquidGlassNotificationType.Info
                                            )
                                        }
                                        onDismiss()
                                    }
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.signin_browse_without),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (!isAddingAccount) {
                        Spacer(Modifier.height(10.dp))
                        IosSettingsSectionFooter(
                            text = stringResource(R.string.signin_play_requires_confirm)
                        )
                    }
                }
            }

            // Draggable top grabber + Liquid Glass Close button
            val headerScrolled by remember(scrollState) {
                androidx.compose.runtime.derivedStateOf { scrollState.value > 8 }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to canvasBackground.copy(alpha = 0.96f),
                                0.72f to canvasBackground.copy(alpha = if (headerScrolled) 0.86f else 0.45f),
                                1.00f to Color.Transparent
                            )
                        )
                    )
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        enabled = !layout.isTablet,
                        onDragStopped = { velocity -> settleAfterDrag(velocity) }
                    )
            ) {
                if (!layout.isTablet) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 36.dp, height = 5.dp)
                                .clip(CircleShape)
                                .background(
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)
                                )
                        )
                    }
                } else {
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(Modifier.size(40.dp))

                    Text(
                        text = if (isAddingAccount) {
                            stringResource(R.string.signin_add_google_account)
                        } else {
                            stringResource(R.string.signin_to_google_play)
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                    )

                    IosSheetGlassCircleButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        backdrop = sheetBackdrop,
                        isActive = visible,
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

/**
 * Clean dark/light aware 72.dp Play Store rounded-square emblem badge.
 */
@Composable
private fun PlayStoreEmblemBadge(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val badgeShape = RoundedCornerShape(20.dp)
    val badgeBg = if (isDark) Color(0xFF1C1C1E) else Color.White
    val rimColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)

    Box(
        modifier = modifier
            .shadow(
                elevation = if (isDark) 10.dp else 14.dp,
                shape = badgeShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.14f)
            )
            .clip(badgeShape)
            .background(badgeBg)
            .border(0.75.dp, rimColor, badgeShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(38.dp)) {
            val w = size.width
            val h = size.height
            val leftX = w * 0.14f
            val rightX = w * 0.90f
            val topY = h * 0.08f
            val botY = h * 0.92f
            val midY = h * 0.50f
            val crossX = w * 0.62f

            val triangleMask = Path().apply {
                moveTo(leftX, topY + h * 0.04f)
                quadraticTo(leftX, topY, leftX + w * 0.05f, topY + h * 0.02f)
                lineTo(rightX - w * 0.05f, midY - h * 0.04f)
                quadraticTo(rightX + w * 0.02f, midY, rightX - w * 0.05f, midY + h * 0.04f)
                lineTo(leftX + w * 0.05f, botY - h * 0.02f)
                quadraticTo(leftX, botY, leftX, botY - h * 0.04f)
                close()
            }

            clipPath(triangleMask) {
                // Left cyan-blue facet
                val leftFacet = Path().apply {
                    moveTo(leftX, topY)
                    lineTo(crossX, midY)
                    lineTo(leftX, botY)
                    close()
                }
                drawPath(
                    path = leftFacet,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF00D2FF), Color(0xFF007AFF))
                    )
                )

                // Top mint-green facet
                val topFacet = Path().apply {
                    moveTo(leftX, topY)
                    lineTo(rightX, midY)
                    lineTo(crossX, midY)
                    close()
                }
                drawPath(
                    path = topFacet,
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color(0xFF00E676), Color(0xFF00C853))
                    )
                )

                // Bottom red-coral facet
                val bottomFacet = Path().apply {
                    moveTo(leftX, botY)
                    lineTo(crossX, midY)
                    lineTo(rightX, midY)
                    close()
                }
                drawPath(
                    path = bottomFacet,
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color(0xFFFF3B30), Color(0xFFFF5E3A))
                    )
                )

                // Right amber-gold tip facet
                val rightTip = Path().apply {
                    moveTo(crossX, midY)
                    lineTo(w * 0.74f, h * 0.37f)
                    lineTo(rightX + w * 0.04f, midY)
                    lineTo(w * 0.74f, h * 0.63f)
                    close()
                }
                drawPath(
                    path = rightTip,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFFD600), Color(0xFFFF9500))
                    )
                )
            }
        }
    }
}

/**
 * Vector-drawn multicolor Google `'G'` emblem for the native sign-in button.
 */
@Composable
private fun GoogleGEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.215f
        val r = (size.minDimension - stroke) * 0.5f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val topLeft = Offset(cx - r, cy - r)
        val arcSize = Size(r * 2f, r * 2f)
        val arcStyle = Stroke(width = stroke, cap = StrokeCap.Butt)

        // Red (top)
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = 213f,
            sweepAngle = 104f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = arcStyle
        )
        // Yellow (left)
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 143f,
            sweepAngle = 74f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = arcStyle
        )
        // Green (bottom)
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 41f,
            sweepAngle = 106f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = arcStyle
        )
        // Blue (lower-right arc + horizontal bar)
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -5f,
            sweepAngle = 50f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = arcStyle
        )
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(cx - stroke * 0.08f, cy),
            end = Offset(cx + r + stroke * 0.46f, cy),
            strokeWidth = stroke,
            cap = StrokeCap.Butt
        )
    }
}
