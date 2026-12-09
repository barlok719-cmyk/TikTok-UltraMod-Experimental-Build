package app.revanced.patches.tiktok.misc.theme

import app.revanced.patcher.*
import app.revanced.patcher.extensions.addInstructions
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patcher.patch.decode
import app.revanced.patcher.patch.document
import app.revanced.patcher.patch.packageMetadata
import app.revanced.patcher.patch.resourceFile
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
    compatibleWith("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

    apply {
        val version = packageMetadata.versionName
        if (version != "48.1.3") {
            throw PatchException("UltraMod accent themes: expected TikTok 48.1.3, found $version.")
        }

        decode("res/values*/styles.xml", "res/values/attrs.xml")
        val root = resourceFile("res")
        val styleFiles = root.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith("values") }
            .map { it.resolve("styles.xml") }
            .filter { it.isFile }
        if (styleFiles.isEmpty()) {
            throw PatchException("UltraMod accent themes: TikTok styles.xml resources were not decoded.")
        }

        val taken = mutableSetOf<String>()
        for (file in styleFiles) {
            document(file.relativeTo(resourceFile(".")).invariantSeparatorsPath).use { xml ->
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
            document(file.relativeTo(resourceFile(".")).invariantSeparatorsPath).use { xml ->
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

internal val BytecodePatchContext.appCompatSetThemeMethod by gettingFirstMethodDeclaratively {
    name("setTheme")
    definingClass("Landroidx/appcompat/app/AppCompatActivity;")
    returnType("V")
    parameterTypes("I")
}

@Suppress("unused")
val accentThemePatch = bytecodePatch(
    name = "UltraMod accent theme runtime",
    description = "Applies the saved UltraMod accent after TikTok creates an AppCompat activity theme.",
) {
    dependsOn(sharedExtensionPatch, accentThemeResourcePatch)
    compatibleWith("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

    apply {
        val method = appCompatSetThemeMethod
        val instructions = method.implementation?.instructions?.toList()
            ?: throw PatchException("UltraMod accent themes: AppCompatActivity.setTheme has no implementation.")
        val hasActivitySuper = instructions.any { instruction ->
            instruction.opcode == Opcode.INVOKE_SUPER &&
                instruction.getReference<MethodReference>()?.let {
                    it.definingClass == "Landroid/app/Activity;" && it.name == "setTheme"
                } == true
        }
        val hasDelegate = instructions.any { instruction ->
            instruction.getReference<MethodReference>()?.name == "getDelegate"
        }
        if (!hasActivitySuper || !hasDelegate) {
            throw PatchException("UltraMod accent themes: AppCompatActivity.setTheme fingerprint changed; runtime hook was not inserted.")
        }
        val returns = instructions.indices.filter { instructions[it].opcode == Opcode.RETURN_VOID }
        if (returns.size != 1) {
            throw PatchException("UltraMod accent themes: expected one AppCompatActivity.setTheme return, found ${returns.size}.")
        }

        method.addInstructions(
            returns.single(),
            """
                invoke-virtual { p0 }, Landroid/app/Activity;->getTheme()Landroid/content/res/Resources${';
                move-result-object p1
                invoke-static { p1 }, ${EXTENSION_THEME}->apply(Landroid/content/res/Resources\$Theme;)V
            """.trimIndent(),
        )
    }
}
}Theme;
                move-result-object p1
                invoke-static { p1 }, ${EXTENSION_THEME}->apply(Landroid/content/res/Resources${';)V
            """.trimIndent(),
        )
    }
}
}Theme;)V
            """.trimIndent(),
        )
    }
}
