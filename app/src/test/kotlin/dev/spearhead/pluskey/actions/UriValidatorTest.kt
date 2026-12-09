package dev.spearhead.pluskey.actions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UriValidatorTest {

    private val ownPkg = "dev.spearhead.pluskey"

    @Test
    fun acceptsValidWebAndCustomSchemeLinksCaseInsensitively() {
        val httpsResult = UriValidator.validate("https://example.com/notes?a=1", ownPkg)
        assertTrue(httpsResult is UriValidationResult.ValidLink)
        assertEquals("https", (httpsResult as UriValidationResult.ValidLink).scheme)

        val upperScheme = UriValidator.validate("HTTPS://example.com", ownPkg)
        assertTrue(upperScheme is UriValidationResult.ValidLink)
        assertEquals("https", (upperScheme as UriValidationResult.ValidLink).scheme)

        val customScheme = UriValidator.validate("tg://resolve?domain=example", ownPkg)
        assertTrue(customScheme is UriValidationResult.ValidLink)
        assertEquals("tg", (customScheme as UriValidationResult.ValidLink).scheme)
    }

    @Test
    fun rejectsEmptyAndMissingScheme() {
        assertEquals(
            UriValidationResult.Invalid(UriValidationError.EMPTY),
            UriValidator.validate("   ", ownPkg),
        )
        assertEquals(
            UriValidationResult.Invalid(UriValidationError.MISSING_SCHEME),
            UriValidator.validate("example.com/notes", ownPkg),
        )
        assertEquals(
            UriValidationResult.Invalid(UriValidationError.MISSING_SCHEME),
            UriValidator.validate("https://", ownPkg),
        )
    }

    @Test
    fun rejectsForbiddenTopLevelSchemesCaseInsensitively() {
        val forbidden = listOf(
            "file:///sdcard/secret.txt",
            "FILE:///etc/hosts",
            "content://com.example.provider/items/1",
            "Content://contacts/people",
            "javascript:alert(1)",
            "JavaScript:void(0)",
            "data:text/html,<h1>hi</h1>",
            "DATA:text/plain;base64,SGVsbG8=",
        )
        for (uri in forbidden) {
            assertEquals(
                "Expected FORBIDDEN_SCHEME for $uri",
                UriValidationResult.Invalid(UriValidationError.FORBIDDEN_SCHEME),
                UriValidator.validate(uri, ownPkg),
            )
        }
    }

    @Test
    fun acceptsValidIntentUriAndReturnsParsedSummary() {
        val summary = ParsedIntentSummary(
            action = "android.intent.action.VIEW",
            componentPackage = "com.example.notes",
            componentClass = "com.example.notes.NewNoteActivity",
            targetPackage = "com.example.notes",
            dataScheme = "https",
            hasSelector = false,
            flags = 0x10000000, // non-grant launch flag allowed here (stripped at launch)
            hasData = true,
        )
        val raw = "intent://note#Intent;scheme=https;package=com.example.notes;end"
        val result = UriValidator.validate(raw, ownPkg) { summary }
        assertTrue(result is UriValidationResult.ValidIntent)
        val valid = result as UriValidationResult.ValidIntent
        assertEquals(raw, valid.rawUri)
        assertEquals("com.example.notes/com.example.notes.NewNoteActivity", valid.summary.componentDisplay)
    }

    @Test
    fun acceptsIntentSchemeCaseInsensitively() {
        val summary = ParsedIntentSummary(
            action = "android.media.action.STILL_IMAGE_CAMERA",
        )
        val result = UriValidator.validate("INTENT:#Intent;action=android.media.action.STILL_IMAGE_CAMERA;end", ownPkg) {
            summary
        }
        assertTrue(result is UriValidationResult.ValidIntent)
    }

    @Test
    fun rejectsMalformedIntentUri() {
        val result = UriValidator.validate("intent:#Intent;broken", ownPkg) { null }
        assertEquals(
            UriValidationResult.Invalid(UriValidationError.INVALID_INTENT_SYNTAX),
            result,
        )
    }

    @Test
    fun rejectsIntentUriWithSelector() {
        val result = UriValidator.validate("intent:#Intent;SEL;end", ownPkg) {
            ParsedIntentSummary(
                action = "android.intent.action.MAIN",
                hasSelector = true,
            )
        }
        assertEquals(
            UriValidationResult.Invalid(UriValidationError.INTENT_SELECTOR_NOT_ALLOWED),
            result,
        )
    }

    @Test
    fun rejectsIntentUriTargetingOwnPackage() {
        val byPackage = UriValidator.validate("intent:#Intent;package=$ownPkg;end", ownPkg) {
            ParsedIntentSummary(targetPackage = ownPkg)
        }
        assertEquals(
            UriValidationResult.Invalid(UriValidationError.INTENT_TARGETS_SELF),
            byPackage,
        )

        val byComponent = UriValidator.validate("intent:#Intent;component=$ownPkg/.MainActivity;end", ownPkg) {
            ParsedIntentSummary(
                componentPackage = ownPkg,
                componentClass = "$ownPkg.MainActivity",
            )
        }
        assertEquals(
            UriValidationResult.Invalid(UriValidationError.INTENT_TARGETS_SELF),
            byComponent,
        )
    }

    @Test
    fun rejectsIntentUriWithForbiddenInnerDataSchemes() {
        for (badScheme in listOf("file", "FILE", "content", "javascript", "data")) {
            val result = UriValidator.validate("intent://x#Intent;scheme=$badScheme;end", ownPkg) {
                ParsedIntentSummary(
                    action = "android.intent.action.VIEW",
                    dataScheme = badScheme,
                    hasData = true,
                )
            }
            assertEquals(
                "Expected INTENT_FORBIDDEN_DATA_SCHEME for $badScheme",
                UriValidationResult.Invalid(UriValidationError.INTENT_FORBIDDEN_DATA_SCHEME),
                result,
            )
        }
    }

    @Test
    fun rejectsIntentUriWithAnyGrantUriPermissionFlag() {
        val grantFlags = listOf(
            UriValidator.FLAG_GRANT_READ_URI_PERMISSION,
            UriValidator.FLAG_GRANT_WRITE_URI_PERMISSION,
            UriValidator.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            UriValidator.FLAG_GRANT_PREFIX_URI_PERMISSION,
        )
        for (flag in grantFlags) {
            val result = UriValidator.validate("intent:#Intent;launchFlags=$flag;end", ownPkg) {
                ParsedIntentSummary(
                    action = "android.intent.action.VIEW",
                    flags = flag,
                )
            }
            assertEquals(
                "Expected INTENT_GRANT_URI_PERMISSION_NOT_ALLOWED for flag $flag",
                UriValidationResult.Invalid(UriValidationError.INTENT_GRANT_URI_PERMISSION_NOT_ALLOWED),
                result,
            )
        }
    }

    @Test
    fun rejectsEmptyIntentUriWithNoActionComponentPackageOrData() {
        val result = UriValidator.validate("intent:#Intent;end", ownPkg) {
            ParsedIntentSummary()
        }
        assertEquals(
            UriValidationResult.Invalid(UriValidationError.INTENT_EMPTY_TARGET),
            result,
        )
    }

    @Test
    fun validatesLaunchAppPackageAndClassNames() {
        assertTrue(UriValidator.isValidComponent("com.oneplus.camera", "com.oneplus.camera.OPCameraActivity"))
        assertTrue(UriValidator.isValidComponent("dev.spearhead.pluskey", ".MainActivity"))
        assertFalse(UriValidator.isValidComponent("bad pkg; rm -rf /", ".MainActivity"))
        assertFalse(UriValidator.isValidComponent("com.example.app", "Activity;id"))
        assertFalse(UriValidator.isValidComponent("singleword", "MainActivity"))
    }
}
