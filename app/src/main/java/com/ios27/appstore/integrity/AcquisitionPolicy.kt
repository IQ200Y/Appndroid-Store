package com.ios27.appstore.integrity

import android.content.Context
import android.util.Log
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.ItemFields
import com.ios27.appstore.data.remote.play.PlayClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Hard policy gate for third-party mirror acquisition.
 *
 * A mirror candidate is only eligible when BOTH conditions hold:
 *  1. the app is FREE on Google Play (price > 0 => never query a mirror), and
 *  2. the published variant is an UNTOUCHED release (no unlocked/pro/mod
 *     claims, no ad-stripping claims, no cheat tags).
 *
 * This is the line between "acquire a clean free APK from a public mirror" and
 * "obtain a licence-unlocked build of a paid app". Only the former is allowed.
 */
object VariantPolicy {

    sealed class Verdict {
        object AllowedUntouched : Verdict()
        data class Rejected(val reason: String) : Verdict()
    }

    /** Claims that describe a modified / licence-circumvented release. */
    private val MODIFIED_CLAIMS = listOf(
        Regex("premium\\s*(unlocked|cracked|free)", RegexOption.IGNORE_CASE),
        Regex("pro\\s*(unlocked|version|cracked|free)", RegexOption.IGNORE_CASE),
        Regex("(unlocked|cracked|patched|modded|mod)\\s*(apk|version|app)", RegexOption.IGNORE_CASE),
        Regex("vip\\s*(unlocked|free|membership)", RegexOption.IGNORE_CASE),
        Regex("subscription\\s*(unlocked|free|bypass)", RegexOption.IGNORE_CASE),
        Regex("(no|remove[d]?|stripped)\\s*ads?", RegexOption.IGNORE_CASE),
        Regex("ad[\\s-]?free", RegexOption.IGNORE_CASE),
        Regex("(?:license|licence)\\s*(bypass|unlocked|free|removed)", RegexOption.IGNORE_CASE),
        Regex("full\\s*(version|app)\\s*(free|unlocked)", RegexOption.IGNORE_CASE),
        Regex("happy\\s*mod|liteapks\\s*mod", RegexOption.IGNORE_CASE)
    )

    fun evaluate(title: String, tags: List<String>): Verdict {
        val text = (listOf(title) + tags).joinToString(" ")
        ThreatSignatures.cheatTagMatch(text)?.let {
            return Verdict.Rejected("cheat tag: $it")
        }
        MODIFIED_CLAIMS.firstOrNull { it.containsMatchIn(text) }?.let {
            return Verdict.Rejected("modified/ licence-unlocked claim: ${it.pattern}")
        }
        return Verdict.AllowedUntouched
    }

    fun isUntouchedRelease(title: String, tags: List<String>): Boolean =
        evaluate(title, tags) is Verdict.AllowedUntouched
}

/**
 * Queries the official Play listing for price. Unknown / failed lookups are
 * treated as "NOT free" (fail closed) — a mirror is never used speculatively.
 */
class FreeAppPolicy(private val context: Context) {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    suspend fun isFreeOnPlay(packageName: String): Boolean = withContext(Dispatchers.IO) {
        cache[packageName]?.let { return@withContext it }
        val free = runCatching {
            PlayClientProvider.get(context).withRetry { client ->
                client.apps.details(packageName, ItemFields.of(AppField.PRICE, AppField.NAME))
            }
        }.getOrNull()?.let { app ->
            // isFree() is the library's own verdict; getPrice() is the raw
            // string ("Free", "$2.99", ...). Both must agree.
            val price = app.price.orEmpty()
            app.isFree && (price.isBlank() || price.equals("Free", true) || price == "0")
        } ?: false
        Log.d(TAG, "isFreeOnPlay($packageName)=$free")
        cache[packageName] = free
        free
    }

    private companion object { const val TAG = "FreeAppPolicy" }
}
