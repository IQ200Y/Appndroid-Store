package com.ios27.appstore.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ios27.appstore.BuildConfig
import com.ios27.appstore.R
import com.ios27.appstore.ui.theme.LocalAppColors
import java.util.Locale

internal const val SUPPORT_EMAIL_ADDRESS = "appndroid.store@gmail.com"
private const val GMAIL_PACKAGE_NAME = "com.google.android.gm"
private const val MAX_SUPPORT_ATTACHMENTS = 5
private val IOS_ACCENT_BLUE = Color(0xFF0A84FF)

private enum class SupportMessageType {
    BUG_REPORT,
    SUGGESTION
}

/**
 * Authentic modern 4-color Google Gmail "M" logo inside a crisp white rounded-square iOS app badge.
 */
@Composable
internal fun GmailBrandIcon(modifier: Modifier = Modifier) {
    val isDark = LocalAppColors.current.isDark
    val badgeShape = RoundedCornerShape(8.dp)
    val badgeBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.09f)

    Box(
        modifier = modifier
            .clip(badgeShape)
            .background(Color.White)
            .border(0.6.dp, badgeBorder, badgeShape)
            .padding(4.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 24 x 18 coordinate space centered vertically inside the square canvas
            val aspect = 18f / 24f
            val drawW = w
            val drawH = drawW * aspect
            val ox = 0f
            val oy = (h - drawH) * 0.5f
            val sx = drawW / 24f
            val sy = drawH / 18f

            fun px(x: Float) = ox + x * sx
            fun py(y: Float) = oy + y * sy

            // 1. Blue left pillar (#4285F4)
            val bluePath = Path().apply {
                moveTo(px(1.6f), py(18f))
                lineTo(px(5.4f), py(18f))
                lineTo(px(5.4f), py(8.6f))
                lineTo(px(0f), py(4.55f))
                lineTo(px(0f), py(16.4f))
                quadraticTo(px(0f), py(18f), px(1.6f), py(18f))
                close()
            }
            drawPath(bluePath, color = Color(0xFF4285F4))

            // 2. Green right pillar (#34A853)
            val greenPath = Path().apply {
                moveTo(px(18.6f), py(18f))
                lineTo(px(22.4f), py(18f))
                quadraticTo(px(24f), py(18f), px(24f), py(16.4f))
                lineTo(px(24f), py(4.55f))
                lineTo(px(18.6f), py(8.6f))
                close()
            }
            drawPath(greenPath, color = Color(0xFF34A853))

            // 3. Yellow right upper shoulder & diagonal (#FBBC04)
            val yellowPath = Path().apply {
                moveTo(px(18.6f), py(1.6f))
                lineTo(px(18.6f), py(8.6f))
                lineTo(px(24f), py(4.55f))
                lineTo(px(24f), py(2.4f))
                quadraticTo(px(24f), py(0f), px(21.45f), py(0f))
                quadraticTo(px(20.5f), py(0f), px(19.6f), py(0.68f))
                close()
            }
            drawPath(yellowPath, color = Color(0xFFFBBC04))

            // 4. Red center V (#EA4335)
            val redVPath = Path().apply {
                moveTo(px(5.4f), py(8.6f))
                lineTo(px(5.4f), py(1.6f))
                lineTo(px(12f), py(6.55f))
                lineTo(px(18.6f), py(1.6f))
                lineTo(px(18.6f), py(8.6f))
                lineTo(px(12f), py(13.55f))
                close()
            }
            drawPath(redVPath, color = Color(0xFFEA4335))

            // 5. Dark red left corner fold (#C5221F)
            val darkRedPath = Path().apply {
                moveTo(px(0f), py(2.4f))
                lineTo(px(0f), py(4.55f))
                lineTo(px(5.4f), py(8.6f))
                lineTo(px(5.4f), py(1.6f))
                lineTo(px(4.4f), py(0.68f))
                quadraticTo(px(3.5f), py(0f), px(2.55f), py(0f))
                quadraticTo(px(0f), py(0f), px(0f), py(2.4f))
                close()
            }
            drawPath(darkRedPath, color = Color(0xFFC5221F))
        }
    }
}

/**
 * Official GitHub `issue-opened` Octicon (crisp white geometric ring + centered dot)
 * inside a GitHub Issues green rounded-square badge.
 */
@Composable
internal fun GitHubIssuesBrandIcon(modifier: Modifier = Modifier) {
    val badgeShape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .clip(badgeShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF2EA043), Color(0xFF238636))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val minDim = minOf(size.width, size.height)
            drawCircle(
                color = Color.White,
                radius = minDim * 0.29f,
                center = center,
                style = Stroke(
                    width = minDim * 0.085f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            drawCircle(
                color = Color.White,
                radius = minDim * 0.085f,
                center = center
            )
        }
    }
}

internal fun buildSupportDiagnosticsBlock(signedInEmail: String? = null): String {
    val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
    val model = Build.MODEL?.trim().orEmpty()
    val deviceLabel = if (model.startsWith(manufacturer, ignoreCase = true)) {
        model
    } else {
        "$manufacturer $model".trim()
    }.ifBlank { "Android" }

    return buildString {
        appendLine("---")
        if (!signedInEmail.isNullOrBlank()) {
            appendLine("Store Account: ${signedInEmail.trim()}")
        }
        appendLine("App: Appndroid Store v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Device: $deviceLabel")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        append("Locale: ${Locale.getDefault().toLanguageTag()}")
    }
}

internal fun launchSupportEmailIntent(
    context: Context,
    subject: String,
    body: String,
    attachments: List<Uri> = emptyList()
) {
    val recipients = arrayOf(SUPPORT_EMAIL_ADDRESS)
    val intent = when {
        attachments.isEmpty() -> {
            Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:")
                putExtra(Intent.EXTRA_EMAIL, recipients)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
            }
        }
        attachments.size == 1 -> {
            val uri = attachments.first()
            val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "*/*"
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_EMAIL, recipients)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("attachment", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        else -> {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_EMAIL, recipients)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(attachments))
                val clip = ClipData.newRawUri("attachments", attachments.first())
                attachments.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    val pm = context.packageManager
    intent.setPackage(GMAIL_PACKAGE_NAME)
    if (intent.resolveActivity(pm) != null) {
        val launchedGmail = runCatching { context.startActivity(intent) }.isSuccess
        if (launchedGmail) return
    }

    intent.setPackage(null)
    val launchedAny = if (intent.resolveActivity(pm) != null) {
        val chooser = Intent.createChooser(intent, context.getString(R.string.support_email_chooser_title))
        if (attachments.isNotEmpty()) {
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(chooser) }.isSuccess
    } else {
        false
    }

    if (!launchedAny) {
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Support Email", SUPPORT_EMAIL_ADDRESS))
        }
        Toast.makeText(
            context,
            context.getString(R.string.support_email_copied_fallback, SUPPORT_EMAIL_ADDRESS),
            Toast.LENGTH_LONG
        ).show()
    }
}

@Composable
internal fun SupportEmailComposerSheet(
    signedInEmail: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    var messageType by remember { mutableStateOf(SupportMessageType.BUG_REPORT) }
    var messageText by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(MAX_SUPPORT_ATTACHMENTS)
    ) { pickedUris ->
        if (pickedUris.isNotEmpty()) {
            attachments = (attachments + pickedUris).distinct().take(MAX_SUPPORT_ATTACHMENTS)
        }
    }

    val sheetSurface = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val cardSurface = if (isDark) Color(0xFF1C1C1E) else Color.White
    val segmentTrackColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA)
    val segmentActiveColor = if (isDark) Color(0xFF2C2C2E) else Color.White
    val hairlineColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    val grabberColor = if (isDark) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.18f)
    val closeBtnBg = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.07f)
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .clip(sheetShape)
                    .background(sheetSurface)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp, bottom = 16.dp)
            ) {
                // Drag grabber pill
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(grabberColor)
                )

                Spacer(Modifier.height(10.dp))

                // Native iOS Centered Header Row
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.support_composer_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 17.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 42.dp)
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(closeBtnBg)
                            .clickable(role = Role.Button, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Authentic iOS Segmented Control
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(segmentTrackColor)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val types = listOf(
                            SupportMessageType.BUG_REPORT to stringResource(R.string.support_type_bug),
                            SupportMessageType.SUGGESTION to stringResource(R.string.support_type_suggestion)
                        )
                        types.forEach { (type, label) ->
                            val selected = messageType == type
                            val pillShape = RoundedCornerShape(9.5.dp)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (selected && !isDark) {
                                            Modifier.shadow(2.dp, pillShape, clip = false)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clip(pillShape)
                                    .background(if (selected) segmentActiveColor else Color.Transparent)
                                    .clickable(role = Role.RadioButton) { messageType = type }
                                    .padding(vertical = 8.dp, horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        mutedColor
                                    },
                                    fontSize = 13.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Unified Borderless iOS Mail Compose Card (To: + BasicTextField)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardSurface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.support_field_to),
                                color = mutedColor,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Normal
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "\u2066$SUPPORT_EMAIL_ADDRESS\u2069",
                                color = IOS_ACCENT_BLUE,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp)
                                .height(0.5.dp)
                                .background(hairlineColor)
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 140.dp, max = 220.dp)
                                .padding(16.dp)
                        ) {
                            if (messageText.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.support_message_placeholder),
                                    color = mutedColor.copy(alpha = 0.72f),
                                    fontSize = 15.sp,
                                    lineHeight = 21.sp
                                )
                            }
                            BasicTextField(
                                value = messageText,
                                onValueChange = { messageText = it },
                                textStyle = TextStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 15.sp,
                                    lineHeight = 21.sp
                                ),
                                cursorBrush = SolidColor(IOS_ACCENT_BLUE),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 110.dp)
                            )
                        }
                    }

                    // Compact iOS Media Attachment Card
                    val canAddMore = attachments.size < MAX_SUPPORT_ATTACHMENTS
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardSurface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (canAddMore) 1f else 0.55f)
                                .clickable(enabled = canAddMore, role = Role.Button) {
                                    runCatching {
                                        mediaPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                        )
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = null,
                                tint = IOS_ACCENT_BLUE,
                                modifier = Modifier.size(21.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.support_attachments_title),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${attachments.size}/$MAX_SUPPORT_ATTACHMENTS",
                                color = mutedColor,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.support_attach_media_button),
                                tint = IOS_ACCENT_BLUE,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        if (attachments.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp)
                                    .height(0.5.dp)
                                    .background(hairlineColor)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(
                                    items = attachments,
                                    key = { _, uri -> uri.toString() }
                                ) { idx, uri ->
                                    val mime = remember(uri) {
                                        runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
                                    }
                                    val isVideo = mime.startsWith("video/", ignoreCase = true)
                                    val fallbackLabel = stringResource(R.string.support_attachment_item_fmt, idx + 1)
                                    val displayName = remember(uri, fallbackLabel) {
                                        resolveAttachmentDisplayName(context, uri) ?: fallbackLabel
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(IOS_ACCENT_BLUE.copy(alpha = if (isDark) 0.18f else 0.10f))
                                            .padding(start = 9.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Image,
                                            contentDescription = null,
                                            tint = IOS_ACCENT_BLUE,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = displayName,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 136.dp)
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.common_close),
                                            tint = mutedColor,
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    attachments = attachments.filterNot { it == uri }
                                                }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Honest Diagnostics + Gmail Account Switcher Footnote
                    Text(
                        text = stringResource(R.string.support_diagnostics_note),
                        color = mutedColor,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Crisp Full-Width iOS Primary CTA Button
                val canSend = messageText.isNotBlank()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (canSend) IOS_ACCENT_BLUE else IOS_ACCENT_BLUE.copy(alpha = 0.32f))
                        .pressScale(0.97f)
                        .clickable(enabled = canSend, role = Role.Button) {
                            val typeTag = when (messageType) {
                                SupportMessageType.BUG_REPORT -> "Bug Report"
                                SupportMessageType.SUGGESTION -> "Suggestion"
                            }
                            val subject = "[Appndroid Store v${BuildConfig.VERSION_NAME}] $typeTag"
                            val body = buildString {
                                appendLine(messageText.trim())
                                appendLine()
                                append(buildSupportDiagnosticsBlock(signedInEmail))
                            }
                            launchSupportEmailIntent(
                                context = context,
                                subject = subject,
                                body = body,
                                attachments = attachments
                            )
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.support_send_gmail),
                        color = if (canSend) Color.White else Color.White.copy(alpha = 0.50f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun resolveAttachmentDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx)?.trim()?.takeIf { it.isNotEmpty() } else null
        } else {
            null
        }
    }
}.getOrNull()
