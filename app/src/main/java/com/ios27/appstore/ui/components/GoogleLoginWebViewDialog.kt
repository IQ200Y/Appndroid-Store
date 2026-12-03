package com.ios27.appstore.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ios27.appstore.R
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.ui.theme.LocalAppColors
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Embedded Google Account login sheet (`https://accounts.google.com/EmbeddedSetup`).
 *
 * Monitors [CookieManager] for the `oauth_token` cookie, captures the user's email
 * from the sign-in flow (or seeds it from [preselectedEmail]), hands the token to
 * [GooglePlayAuthManager.signInWithOAuthToken] on `Dispatchers.IO`, and closes
 * automatically once the encrypted Play session is minted.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GoogleLoginWebViewDialog(
    preselectedEmail: String? = null,
    clearCookiesBeforeLoad: Boolean = preselectedEmail.isNullOrBlank(),
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val scope = rememberCoroutineScope()

    val normalizedPreselected = remember(preselectedEmail) {
        preselectedEmail?.trim()?.takeIf { it.isNotEmpty() }
    }
    val targetUrl = remember(normalizedPreselected) {
        buildEmbeddedSetupUrl(normalizedPreselected)
    }
    val prefillJs = remember(normalizedPreselected) {
        normalizedPreselected?.let(::buildEmailPrefillJs)
    }

    var pageLoading by remember { mutableStateOf(true) }
    var exchangingToken by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    val tokenCaptured = remember { AtomicBoolean(false) }
    val detectedEmail = remember(normalizedPreselected) {
        AtomicReference(normalizedPreselected.orEmpty())
    }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
                webViewRef = null
            }
        }
    }

    fun inspectCookiesAndExchange(currentUrl: String?, view: WebView?) {
        if (tokenCaptured.get()) return
        val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        val primaryCookies = currentUrl?.let { runCatching { cookieManager.getCookie(it) }.getOrNull() }
        val rootCookies = runCatching { cookieManager.getCookie(GOOGLE_ACCOUNTS_ORIGIN) }.getOrNull()
        val setupCookies = runCatching { cookieManager.getCookie(EMBEDDED_SETUP_URL) }.getOrNull()

        val oauthToken = extractCookieValue(primaryCookies, OAUTH_TOKEN_COOKIE)
            ?: extractCookieValue(rootCookies, OAUTH_TOKEN_COOKIE)
            ?: extractCookieValue(setupCookies, OAUTH_TOKEN_COOKIE)
            ?: return

        if (!tokenCaptured.compareAndSet(false, true)) return
        runCatching { view?.stopLoading() }
        exchangingToken = true
        errorMessage = null

        scope.launch {
            val result = GooglePlayAuthManager.signInWithOAuthToken(
                context = context,
                emailHint = detectedEmail.get(),
                oauthToken = oauthToken
            )
            if (result.isSuccess) {
                onDismiss()
            } else {
                exchangingToken = false
                errorMessage = result.exceptionOrNull()?.message
                    ?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.signin_auth_error)
            }
        }
    }

    fun injectEmailScripts(view: WebView?) {
        if (view == null) return
        runCatching {
            if (prefillJs != null) {
                view.evaluateJavascript(prefillJs, null)
            }
            view.evaluateJavascript(EMAIL_CAPTURE_JS, null)
        }
    }

    Dialog(
        onDismissRequest = {
            if (!exchangingToken) onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !exchangingToken,
            dismissOnClickOutside = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(appColors.systemBackground)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // iOS-style modal header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = if (exchangingToken) appColors.tertiaryLabel else appColors.blue,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !exchangingToken) { onDismiss() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.signin_to_google_play),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!normalizedPreselected.isNullOrBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    appColors.blue.copy(alpha = if (appColors.isDark) 0.20f else 0.11f)
                                )
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = normalizedPreselected,
                                color = appColors.blue,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.size(52.dp, 24.dp))
            }

            if (pageLoading && !exchangingToken && errorMessage == null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = appColors.blue,
                    trackColor = appColors.fill
                )
            } else {
                HorizontalDivider(thickness = 0.5.dp, color = appColors.separator)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (errorMessage != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 28.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.signin_failed),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(20.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(appColors.blue)
                                .pressScale()
                                .clickable {
                                    errorMessage = null
                                    exchangingToken = false
                                    tokenCaptured.set(false)
                                    reloadNonce += 1
                                }
                                .padding(horizontal = 24.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.detail_try_again),
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    userAgentString = sanitizeEmbeddedSetupUserAgent(userAgentString)
                                }
                                addJavascriptInterface(
                                    EmailCaptureBridge { email ->
                                        if (email.contains("@")) {
                                            detectedEmail.set(email.trim())
                                        }
                                    },
                                    JS_BRIDGE_NAME
                                )
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: Bitmap?
                                    ) {
                                        super.onPageStarted(view, url, favicon)
                                        pageLoading = true
                                        inspectCookiesAndExchange(url, view)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        pageLoading = false
                                        injectEmailScripts(view)
                                        inspectCookiesAndExchange(url, view)
                                    }

                                    override fun onLoadResource(view: WebView?, url: String?) {
                                        super.onLoadResource(view, url)
                                        inspectCookiesAndExchange(url, view)
                                    }

                                    override fun doUpdateVisitedHistory(
                                        view: WebView?,
                                        url: String?,
                                        isReload: Boolean
                                    ) {
                                        super.doUpdateVisitedHistory(view, url, isReload)
                                        injectEmailScripts(view)
                                        inspectCookiesAndExchange(url, view)
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        inspectCookiesAndExchange(request?.url?.toString(), view)
                                        return false
                                    }
                                }
                                webViewRef = this
                            }
                        },
                        update = { webView ->
                            val loadKey = Triple(reloadNonce, targetUrl, clearCookiesBeforeLoad)
                            if (webView.tag != loadKey) {
                                webView.tag = loadKey
                                tokenCaptured.set(false)
                                pageLoading = true
                                val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                                cm?.setAcceptCookie(true)
                                cm?.setAcceptThirdPartyCookies(webView, true)

                                if (clearCookiesBeforeLoad) {
                                    GooglePlayAuthManager.clearWebViewCookies {
                                        webView.post {
                                            runCatching {
                                                val freshCm = CookieManager.getInstance()
                                                freshCm.setAcceptCookie(true)
                                                freshCm.setAcceptThirdPartyCookies(webView, true)
                                                webView.loadUrl(targetUrl)
                                            }
                                        }
                                    }
                                } else {
                                    // Preserve saved Google session/autofill cookies while expiring
                                    // any leftover oauth_token so an old token never triggers early.
                                    runCatching {
                                        cm?.setCookie(
                                            GOOGLE_ACCOUNTS_ORIGIN,
                                            "$OAUTH_TOKEN_COOKIE=; Max-Age=0"
                                        )
                                        cm?.setCookie(
                                            GOOGLE_ACCOUNTS_ORIGIN,
                                            "$OAUTH_TOKEN_COOKIE=; Max-Age=0; Path=/"
                                        )
                                        cm?.setCookie(
                                            EMBEDDED_SETUP_URL,
                                            "$OAUTH_TOKEN_COOKIE=; Max-Age=0"
                                        )
                                        cm?.flush()
                                        webView.loadUrl(targetUrl)
                                    }
                                }
                            }
                        }
                    )
                }

                if (exchangingToken) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(appColors.systemBackground.copy(alpha = 0.92f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 32.dp)
                        ) {
                            CircularProgressIndicator(
                                color = appColors.blue,
                                modifier = Modifier.size(36.dp),
                                strokeWidth = 3.dp
                            )
                            Text(
                                text = stringResource(R.string.signin_connecting_account),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            if (!normalizedPreselected.isNullOrBlank()) {
                                Text(
                                    text = normalizedPreselected,
                                    color = appColors.blue,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Text(
                                text = stringResource(R.string.signin_registering_gsf),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Keep
internal class EmailCaptureBridge(
    private val onEmail: (String) -> Unit
) {
    @Keep
    @JavascriptInterface
    fun onEmailDetected(email: String?) {
        val cleaned = email?.trim().orEmpty()
        if (cleaned.contains("@")) {
            onEmail(cleaned)
        }
    }
}

internal const val EMBEDDED_SETUP_URL = "https://accounts.google.com/EmbeddedSetup"
private const val GOOGLE_ACCOUNTS_ORIGIN = "https://accounts.google.com"
internal const val OAUTH_TOKEN_COOKIE = "oauth_token"
private const val JS_BRIDGE_NAME = "AndroidAuthBridge"

internal fun buildEmbeddedSetupUrl(preselectedEmail: String?): String {
    val trimmed = preselectedEmail?.trim().orEmpty()
    if (trimmed.isEmpty()) return EMBEDDED_SETUP_URL
    val encoded = runCatching { Uri.encode(trimmed) }
        .getOrElse { URLEncoder.encode(trimmed, "UTF-8").replace("+", "%20") }
    return "$EMBEDDED_SETUP_URL?Email=$encoded&login_hint=$encoded"
}

internal fun buildEmailPrefillJs(email: String): String {
    val quoted = JSONObject.quote(email.trim())
    return """
        (function() {
            try {
                var target = $quoted;
                var input = document.querySelector('input[type="email"], input#identifierId');
                if (input && (!input.value || input.value.trim().length === 0)) {
                    var descriptor = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
                    if (descriptor && descriptor.set) {
                        descriptor.set.call(input, target);
                    } else {
                        input.value = target;
                    }
                    input.dispatchEvent(new Event('input', { bubbles: true }));
                    input.dispatchEvent(new Event('change', { bubbles: true }));
                }
            } catch (e) {}
        })();
    """.trimIndent()
}

private val EMAIL_CAPTURE_JS = """
    (function() {
        try {
            function report(val) {
                if (val && val.indexOf('@') > 0 && window.AndroidAuthBridge) {
                    window.AndroidAuthBridge.onEmailDetected(val);
                }
            }
            var input = document.querySelector('input[type="email"]');
            if (input) {
                report(input.value);
                input.addEventListener('change', function() { report(input.value); });
                input.addEventListener('blur', function() { report(input.value); });
            }
            var dataEl = document.querySelector('[data-email],[data-identifier]');
            if (dataEl) {
                report(dataEl.getAttribute('data-email') || dataEl.getAttribute('data-identifier'));
            }
        } catch (e) {}
    })();
""".trimIndent()

/**
 * Extracts a named cookie value from an HTTP `Cookie` header string (`"k1=v1; oauth_token=xyz"`).
 */
internal fun extractCookieValue(cookieHeader: String?, targetName: String): String? {
    if (cookieHeader.isNullOrBlank() || targetName.isBlank()) return null
    for (segment in cookieHeader.split(';')) {
        val trimmed = segment.trim()
        val eq = trimmed.indexOf('=')
        if (eq <= 0) continue
        val name = trimmed.substring(0, eq).trim()
        if (name.equals(targetName, ignoreCase = true)) {
            val value = trimmed.substring(eq + 1).trim().trim('"')
            if (value.isNotBlank()) return value
        }
    }
    return null
}

internal fun sanitizeEmbeddedSetupUserAgent(rawUa: String?): String {
    val base = rawUa?.takeIf { it.isNotBlank() } ?: return ""
    return base
        .replace("; wv)", ")")
        .replace(" wv)", ")")
}
