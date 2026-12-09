package dev.spearhead.pluskey.actions

import android.content.Intent
import java.net.URISyntaxException
import java.util.Locale

/**
 * Pure summary of a parsed `intent:` URI so all security rules can be unit-tested on JVM
 * and displayed back to the user in the UI (AGENTS.md §9).
 */
data class ParsedIntentSummary(
    val action: String? = null,
    val componentPackage: String? = null,
    val componentClass: String? = null,
    val targetPackage: String? = null,
    val dataScheme: String? = null,
    val hasSelector: Boolean = false,
    val flags: Int = 0,
    val hasData: Boolean = false,
) {
    val componentDisplay: String?
        get() = if (!componentPackage.isNullOrBlank() && !componentClass.isNullOrBlank()) {
            "$componentPackage/$componentClass"
        } else {
            null
        }
}

fun interface IntentUriParser {
    /**
     * Parses an `intent:` URI or returns null if malformed.
     */
    fun parse(uri: String): ParsedIntentSummary?
}

object AndroidIntentUriParser : IntentUriParser {
    override fun parse(uri: String): ParsedIntentSummary? = try {
        val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
        ParsedIntentSummary(
            action = intent.action,
            componentPackage = intent.component?.packageName,
            componentClass = intent.component?.className,
            targetPackage = intent.`package`,
            dataScheme = intent.data?.scheme,
            hasSelector = intent.selector != null,
            flags = intent.flags,
            hasData = intent.data != null,
        )
    } catch (_: URISyntaxException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

enum class UriValidationError {
    EMPTY,
    MISSING_SCHEME,
    FORBIDDEN_SCHEME,
    INVALID_INTENT_SYNTAX,
    INTENT_SELECTOR_NOT_ALLOWED,
    INTENT_TARGETS_SELF,
    INTENT_FORBIDDEN_DATA_SCHEME,
    INTENT_GRANT_URI_PERMISSION_NOT_ALLOWED,
    INTENT_EMPTY_TARGET,
}

sealed interface UriValidationResult {
    data class ValidLink(val rawUri: String, val scheme: String) : UriValidationResult
    data class ValidIntent(val rawUri: String, val summary: ParsedIntentSummary) : UriValidationResult
    data class Invalid(val error: UriValidationError) : UriValidationResult
}

/**
 * Validates links and `intent:` URIs against every rule in AGENTS.md §9.
 * Used both in the Action Picker UI and again right before execution.
 */
object UriValidator {

    val FORBIDDEN_SCHEMES: Set<String> = setOf("file", "content", "javascript", "data")

    // Exact Android Intent.FLAG_GRANT_*_URI_PERMISSION bitmask values
    const val FLAG_GRANT_READ_URI_PERMISSION = 0x00000001
    const val FLAG_GRANT_WRITE_URI_PERMISSION = 0x00000002
    const val FLAG_GRANT_PERSISTABLE_URI_PERMISSION = 0x00000040
    const val FLAG_GRANT_PREFIX_URI_PERMISSION = 0x00000080

    private const val ALL_GRANT_URI_PERMISSION_FLAGS =
        FLAG_GRANT_READ_URI_PERMISSION or
            FLAG_GRANT_WRITE_URI_PERMISSION or
            FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            FLAG_GRANT_PREFIX_URI_PERMISSION

    private val SCHEME_REGEX = Regex("^([A-Za-z][A-Za-z0-9+.-]*):(.*)$", RegexOption.DOT_MATCHES_ALL)
    private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val CLASS_REGEX = Regex("^\\.?[A-Za-z_][A-Za-z0-9_$]*(\\.[A-Za-z_][A-Za-z0-9_$]*)*$")

    fun isValidComponent(packageName: String, activityName: String): Boolean =
        PACKAGE_REGEX.matches(packageName) && CLASS_REGEX.matches(activityName)

    fun validate(
        rawInput: String,
        ownPackageName: String,
        intentParser: IntentUriParser = AndroidIntentUriParser,
    ): UriValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return UriValidationResult.Invalid(UriValidationError.EMPTY)
        }

        // Reject whitespace/control chars in top-level URI
        if (trimmed.any { it.isISOControl() }) {
            return UriValidationResult.Invalid(UriValidationError.MISSING_SCHEME)
        }

        val match = SCHEME_REGEX.matchEntire(trimmed)
            ?: return UriValidationResult.Invalid(UriValidationError.MISSING_SCHEME)

        val scheme = match.groupValues[1].lowercase(Locale.ROOT)
        val remainder = match.groupValues[2]

        if (scheme in FORBIDDEN_SCHEMES) {
            return UriValidationResult.Invalid(UriValidationError.FORBIDDEN_SCHEME)
        }

        if (scheme == "intent") {
            return validateIntentUri(trimmed, ownPackageName, intentParser)
        }

        // Standard link: must have something meaningful after "scheme:"
        if (remainder.isBlank() || remainder == "//") {
            return UriValidationResult.Invalid(UriValidationError.MISSING_SCHEME)
        }
        if (trimmed.any { it.isWhitespace() }) {
            return UriValidationResult.Invalid(UriValidationError.MISSING_SCHEME)
        }

        return UriValidationResult.ValidLink(rawUri = trimmed, scheme = scheme)
    }

    private fun validateIntentUri(
        trimmedUri: String,
        ownPackageName: String,
        intentParser: IntentUriParser,
    ): UriValidationResult {
        val summary = intentParser.parse(trimmedUri)
            ?: return UriValidationResult.Invalid(UriValidationError.INVALID_INTENT_SYNTAX)

        if (summary.hasSelector) {
            return UriValidationResult.Invalid(UriValidationError.INTENT_SELECTOR_NOT_ALLOWED)
        }

        if ((summary.flags and ALL_GRANT_URI_PERMISSION_FLAGS) != 0) {
            return UriValidationResult.Invalid(UriValidationError.INTENT_GRANT_URI_PERMISSION_NOT_ALLOWED)
        }

        val ownLower = ownPackageName.lowercase(Locale.ROOT)
        val targetsSelfByPackage = summary.targetPackage?.lowercase(Locale.ROOT) == ownLower
        val targetsSelfByComponent = summary.componentPackage?.lowercase(Locale.ROOT) == ownLower
        if (targetsSelfByPackage || targetsSelfByComponent) {
            return UriValidationResult.Invalid(UriValidationError.INTENT_TARGETS_SELF)
        }

        val innerScheme = summary.dataScheme?.lowercase(Locale.ROOT)
        if (innerScheme != null && innerScheme in FORBIDDEN_SCHEMES) {
            return UriValidationResult.Invalid(UriValidationError.INTENT_FORBIDDEN_DATA_SCHEME)
        }

        val hasAnyTarget = !summary.action.isNullOrBlank() ||
            !summary.componentDisplay.isNullOrBlank() ||
            !summary.targetPackage.isNullOrBlank() ||
            summary.hasData
        if (!hasAnyTarget) {
            return UriValidationResult.Invalid(UriValidationError.INTENT_EMPTY_TARGET)
        }

        return UriValidationResult.ValidIntent(rawUri = trimmedUri, summary = summary)
    }

    /**
     * Parses an `intent:` URI into an Android [Intent] and strips all launch flags so only
     * [Intent.FLAG_ACTIVITY_NEW_TASK] is set (AGENTS.md §9).
     */
    fun buildSafeAndroidIntent(
        rawInput: String,
        ownPackageName: String,
    ): Pair<Intent?, UriValidationResult> {
        val result = validate(rawInput, ownPackageName, AndroidIntentUriParser)
        return when (result) {
            is UriValidationResult.Invalid -> null to result
            is UriValidationResult.ValidLink -> {
                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(result.rawUri)).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                intent to result
            }
            is UriValidationResult.ValidIntent -> {
                val parsed = try {
                    Intent.parseUri(result.rawUri, Intent.URI_INTENT_SCHEME)
                } catch (_: Exception) {
                    return null to UriValidationResult.Invalid(UriValidationError.INVALID_INTENT_SYNTAX)
                }
                // Strip any launchFlags from the URI and enforce NEW_TASK only.
                parsed.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                parsed to result
            }
        }
    }
}
