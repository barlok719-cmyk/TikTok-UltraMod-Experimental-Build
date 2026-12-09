package app.revanced.patches.tiktok.misc.theme

import app.revanced.patcher.*
import app.revanced.patcher.extensions.addInstructions
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patcher.patch.resourcePatch
import app.revanced.patches.tiktok.misc.extension.sharedExtensionPatch
import app.revanced.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Element

private const val RESOURCE_PREFIX = "ultramod_accent_"
private const val EXTENSION_THEME =
    "Lapp/revanced/extension/tiktok/theme/AccentTheme;"

private val presets = listOf("purple", "blue", "green", "orange", "teal")
private val tokenNames = listOf(
    "ahf", "awr",
    "ahg", "aws",
    "ahh", "awt",
    "ahi", "awu",
    "ahj", "awv",
    "aj8", "ayj",
    "aj9", "ayk",
)

private fun valueAttribute(preset: String, index: Int) =
    "${RESOURCE_PREFIX}${preset}_value_${index}"

private fun styleName(preset: String) = "${RESOURCE_PREFIX}${preset}"

@Suppress("unused")
val accentThemeResourcePatch = resourcePatch(
    name = "UltraMod accent theme resources",
    description = "Adds TikTok 48.1.3 semantic accent palettes for the in-app theme picker.",
) {
    compatibleWith("com.zhiliaoapp.musically"("48.1.3"))

    apply {
        val root = get("res")
        val styleFiles = root.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith("values") }
            .map { it.resolve("styles.xml") }
            .filter { it.isFile }
        if (styleFiles.isEmpty()) {
            throw PatchException("UltraMod accent themes: TikTok styles.xml resources were not decoded.")
        }

        val taken = mutableSetOf<String>()
        for (file in styleFiles) {
            document(file.relativeTo(get(".")).invariantSeparatorsPath).use { xml ->
                val items = xml.getElementsByTagName("item")
                for (index in 0 until items.length) {
                    val item = items.item(index) as Element
                    val name = item.getAttribute("name")
                    if (name.startsWith(RESOURCE_PREFIX)) taken += name
                }
            }
        }
        val attrsPath = "res/values/attrs.xml"
        document(attrsPath).use { xml ->
            val attrs = xml.getElementsByTagName("attr")
            for (index in 0 until attrs.length) {
                val name = (attrs.item(index) as Element).getAttribute("name")
                if (name.startsWith(RESOURCE_PREFIX)) taken += name
            }
        }
        if (taken.isNotEmpty()) {
            throw PatchException("UltraMod accent themes: resources already exist (${taken.take(3)}); refusing a duplicate patch.")
        }

        val found = mutableSetOf<String>()
        for (file in styleFiles) {
            document(file.relativeTo(get(".")).invariantSeparatorsPath).use { xml ->
                val items = xml.getElementsByTagName("item")
                val originals = (0 until items.length).map { items.item(it) as Element }
                for (item in originals) {
                    val name = item.getAttribute("name")
                    val tokenIndex = tokenNames.indexOf(name)
                    if (tokenIndex < 0) continue
                    found += name
                    for (preset in presets) {
                        val sibling = xml.createElement("item")
                        sibling.setAttribute("name", valueAttribute(preset, tokenIndex))
                        sibling.textContent = item.textContent
                        item.parentNode.insertBefore(sibling, item.nextSibling)
                    }
                }
            }
        }
        if (found != tokenNames.toSet()) {
            val missing = tokenNames.toSet() - found
            throw PatchException("UltraMod accent themes: TikTok 48.1.3 semantic palette is incomplete; missing ${missing.sorted()}.")
        }

        document(attrsPath).use { xml ->
            for (preset in presets) {
                for (index in tokenNames.indices) {
                    val attr = xml.createElement("attr")
                    attr.setAttribute("name", valueAttribute(preset, index))
                    attr.setAttribute("format", "reference|color")
                    xml.documentElement.appendChild(attr)
                }
            }
        }

        val baseStyles = "res/values/styles.xml"
        document(baseStyles).use { xml ->
            for (preset in presets) {
                val style = xml.createElement("style")
                style.setAttribute("name", styleName(preset))
                for ((index, token) in tokenNames.withIndex()) {
                    val item = xml.createElement("item")
                    item.setAttribute("name", token)
                    item.textContent = "?attr/${valueAttribute(preset, index)}"
                    style.appendChild(item)
                }
                xml.documentElement.appendChild(style)
            }
        }
    }
}

internal val BytecodePatchContext.baseActivityOnCreateMethod by gettingFirstMethodDeclaratively {
    name("onCreate")
    definingClass("Lcom/bytedance/ies/foundation/activity/BaseActivity;")
    returnType("V")
    parameterTypes("Landroid/os/Bundle;")
}

internal object AppCompatSetThemeFingerprint : Fingerprint(
    name = "setTheme",
    returnType = "V",
    parameters = listOf("I"),
    filters = listOf(
        methodCall(
            opcode = Opcode.INVOKE_SUPER,
            definingClass = "Landroid/app/Activity;",
            name = "setTheme",
        ),
        methodCall(name = "getDelegate"),
    ),
)

@Suppress("unused")
val accentThemePatch = bytecodePatch(
    name = "UltraMod accent theme runtime",
    description = "Applies the saved UltraMod accent after TikTok and AppCompat finish applying each activity theme.",
) {
    dependsOn(sharedExtensionPatch, accentThemeResourcePatch)
    compatibleWith("com.zhiliaoapp.musically"("48.1.3"))

    apply {
        fun applyAfterReturns(method: app.revanced.patcher.util.proxy.mutableTypes.MutableMethod, label: String) {
            val instructions = method.implementation?.instructions?.toList()
                ?: throw PatchException("UltraMod accent themes: $label has no implementation.")
            val returns = instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_VOID }
                .map { it.index }
            if (returns.isEmpty()) {
                throw PatchException("UltraMod accent themes: $label has no return point for the runtime hook.")
            }
            // Insert from the end so earlier instruction indexes remain valid.
            for (index in returns.asReversed()) {
                method.addInstructions(
                    index,
                    "invoke-static { p0 }, ${EXTENSION_THEME}->apply(Landroid/app/Activity;)V",
                )
            }
        }

        // BaseActivity's own initialization may apply a theme after its parent call.
        applyAfterReturns(baseActivityOnCreateMethod, "BaseActivity.onCreate")

        // Match the actual AppCompat override by the calls in its body. TikTok's APK does not
        // expose it under a stable defining-class descriptor across releases.
        val appCompatMatches = AppCompatSetThemeFingerprint.matchAllOrNull().orEmpty()
        val appCompatSetTheme = appCompatMatches.singleOrNull()?.method
            ?: throw PatchException(
                "UltraMod accent themes: expected one AppCompat setTheme method, found ${appCompatMatches.size}.",
            )
        // Applying only in BaseActivity.onCreate is too early: AppCompat can replace the Theme later.
        applyAfterReturns(appCompatSetTheme, "AppCompatActivity.setTheme")
    }
}
