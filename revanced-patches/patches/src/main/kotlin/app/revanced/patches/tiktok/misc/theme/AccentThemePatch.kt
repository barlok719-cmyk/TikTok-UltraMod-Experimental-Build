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
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import org.w3c.dom.Element

private const val RESOURCE_PREFIX = "ultramod_accent_pick_"
private const val EXTENSION_THEME = "Lapp/revanced/extension/tiktok/theme/AccentTheme;"
private const val APPCOMPAT_ACTIVITY = "Landroidx/appcompat/app/AppCompatActivity;"

private val presets = linkedMapOf(
    "purple" to "#8B5CF6",
    "blue" to "#2D7FF9",
    "green" to "#1DA153",
    "orange" to "#F26411",
    "teal" to "#0F9E8E",
)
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

private fun tokenStyleName(preset: String, index: Int) =
    "${RESOURCE_PREFIX}${preset}_token_${index}"

private fun styleName(preset: String) = "${RESOURCE_PREFIX}${preset}"

/** TikTok's 48.1.3 semantic TUX palette values are literal colors in styles.xml. */
private data class Hsl(val h: Double, val s: Double, val l: Double)

private fun literalRgb(value: String): Int? {
    val trimmed = value.trim()
    if (!trimmed.startsWith("#")) return null
    val hex = trimmed.removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return null
    if (!hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return hex.takeLast(6).toInt(16)
}

private fun toHsl(rgb: Int): Hsl {
    val r = (rgb shr 16 and 0xff) / 255.0
    val g = (rgb shr 8 and 0xff) / 255.0
    val b = (rgb and 0xff) / 255.0
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val lightness = (max + min) / 2.0
    val delta = max - min
    if (delta == 0.0) return Hsl(0.0, 0.0, lightness)
    val saturation = delta / (1.0 - abs(2.0 * lightness - 1.0))
    val hue = when (max) {
        r -> 60.0 * (((g - b) / delta) % 6.0)
        g -> 60.0 * (((b - r) / delta) + 2.0)
        else -> 60.0 * (((r - g) / delta) + 4.0)
    }
    return Hsl((hue + 360.0) % 360.0, saturation.coerceIn(0.0, 1.0), lightness)
}

private fun fromHsl(color: Hsl): Int {
    val chroma = (1.0 - abs(2.0 * color.l - 1.0)) * color.s
    val sector = color.h / 60.0
    val x = chroma * (1.0 - abs(sector % 2.0 - 1.0))
    val (r, g, b) = when {
        sector < 1.0 -> Triple(chroma, x, 0.0)
        sector < 2.0 -> Triple(x, chroma, 0.0)
        sector < 3.0 -> Triple(0.0, chroma, x)
        sector < 4.0 -> Triple(0.0, x, chroma)
        sector < 5.0 -> Triple(x, 0.0, chroma)
        else -> Triple(chroma, 0.0, x)
    }
    val m = color.l - chroma / 2.0
    fun channel(value: Double) = ((value + m) * 255.0).roundToInt().coerceIn(0, 255)
    return (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

private fun isRedLiteral(value: String): Boolean {
    val rgb = literalRgb(value) ?: return false
    val color = toHsl(rgb)
    return color.s >= 0.35 && color.l in 0.15..0.9 && (color.h >= 320.0 || color.h <= 20.0)
}

/** Move each red shade with the target accent while preserving alpha and the shade's lightness. */
private fun accentShade(value: String, target: String): String {
    val trimmed = value.trim()
    val sourceRgb = literalRgb(trimmed) ?: return trimmed
    if (!isRedLiteral(trimmed)) return trimmed

    val hex = trimmed.removePrefix("#")
    val alpha = if (hex.length == 8) hex.substring(0, 2) else ""
    val source = toHsl(sourceRgb)
    val base = toHsl(0xFE2C55)
    val destination = toHsl(literalRgb(target) ?: return trimmed)
    val hue = (destination.h + source.h - base.h + 360.0) % 360.0
    val saturation = if (base.s == 0.0) destination.s
        else (source.s * destination.s / base.s).coerceIn(0.0, 1.0)
    val lightness = (source.l + destination.l - base.l).coerceIn(0.0, 1.0)
    return "#" + alpha + String.format(Locale.ROOT, "%06X", fromHsl(Hsl(hue, saturation, lightness)))
}

@Suppress("unused")
val accentThemeResourcePatch = resourcePatch(
    name = "UltraMod accent theme resources",
    description = "Adds real per-palette TUX accent values and token styles for TikTok 48.1.3.",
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
                for (tag in listOf("item", "style")) {
                    val nodes = xml.getElementsByTagName(tag)
                    for (index in 0 until nodes.length) {
                        val name = (nodes.item(index) as Element).getAttribute("name")
                        if (name.startsWith(RESOURCE_PREFIX)) taken += name
                    }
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

        // Add a palette-specific value beside every TUX token in every palette style. The active
        // TikTok theme therefore carries the matching value for its own light/dark palette.
        val found = mutableSetOf<String>()
        for (file in styleFiles) {
            document(file.relativeTo(get(".")).invariantSeparatorsPath).use { xml ->
                val items = xml.getElementsByTagName("item")
                val originals = (0 until items.length).map { items.item(it) as Element }
                for (item in originals) {
                    val tokenIndex = tokenNames.indexOf(item.getAttribute("name"))
                    if (tokenIndex < 0) continue
                    found += tokenNames[tokenIndex]
                    for ((preset, color) in presets) {
                        val sibling = xml.createElement("item")
                        sibling.setAttribute("name", valueAttribute(preset, tokenIndex))
                        sibling.textContent = accentShade(item.textContent, color)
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
            for (preset in presets.keys) {
                for (index in tokenNames.indices) {
                    val attr = xml.createElement("attr")
                    attr.setAttribute("name", valueAttribute(preset, index))
                    attr.setAttribute("format", "reference|color")
                    xml.documentElement.appendChild(attr)
                }
            }
        }

        // A per-token style lets runtime application preserve whichever TUX palette TikTok chose.
        document("res/values/styles.xml").use { xml ->
            for (preset in presets.keys) {
                val all = xml.createElement("style")
                all.setAttribute("name", styleName(preset))
                for ((index, token) in tokenNames.withIndex()) {
                    fun tokenItem() = xml.createElement("item").apply {
                        setAttribute("name", token)
                        textContent = "?attr/${valueAttribute(preset, index)}"
                    }
                    val one = xml.createElement("style")
                    one.setAttribute("name", tokenStyleName(preset, index))
                    one.appendChild(tokenItem())
                    xml.documentElement.appendChild(one)
                    all.appendChild(tokenItem())
                }
                xml.documentElement.appendChild(all)
            }
        }
    }
}

private data class ThemeHookSite(
    val owner: ClassDef,
    val method: Method,
    val index: Int,
    val receiver: Int,
    val hookDescriptor: String,
)

private fun MethodReference.descriptor(): String =
    definingClass + "->" + name + "(" + parameterTypes.joinToString("") { it.toString() } + ")" + returnType

private fun receiverRegister(instruction: Instruction): Int = when (instruction) {
    is FiveRegisterInstruction -> instruction.registerC
    is RegisterRangeInstruction -> instruction.startRegister
    else -> throw PatchException("UltraMod accent themes: unsupported invoke register format.")
}

private fun collectThemeHookSites(
    context: BytecodePatchContext,
    targets: Map<String, String>,
): List<ThemeHookSite> {
    val sites = mutableListOf<ThemeHookSite>()
    for (owner in context.classDefs.toList()) {
        if (owner.type.startsWith("Lapp/revanced/extension/")) continue
        for (method in owner.methods) {
            val instructions = method.implementation?.instructions?.toList() ?: continue
            for ((index, instruction) in instructions.withIndex()) {
                val descriptor = instruction.getReference<MethodReference>()?.descriptor() ?: continue
                val hook = targets[descriptor] ?: continue
                sites += ThemeHookSite(owner, method, index, receiverRegister(instruction), hook)
            }
        }
    }
    return sites
}

private fun insertThemeHookSites(context: BytecodePatchContext, sites: List<ThemeHookSite>) {
    // Descending insertion order keeps the original instruction indexes stable within each method.
    for (site in sites.sortedWith(
        compareByDescending<ThemeHookSite> { it.owner.type }
            .thenByDescending { it.method.name }
            .thenByDescending { it.index },
    )) {
        val owner = context.classDefs.getOrReplaceMutable(site.owner)
        val method = owner.methods.firstOrNull {
            it.name == site.method.name &&
                it.parameterTypes == site.method.parameterTypes &&
                it.returnType == site.method.returnType
        } ?: throw PatchException("UltraMod accent themes: a theme call-site method disappeared during patching.")
        method.addInstructions(
            site.index + 1,
            "invoke-static { v${site.receiver} }, ${site.hookDescriptor}",
        )
    }
}

@Suppress("unused")
val accentThemePatch = bytecodePatch(
    name = "UltraMod accent theme runtime",
    description = "Reapplies the selected accent after TikTok creates or overlays themed contexts.",
) {
    dependsOn(sharedExtensionPatch, accentThemeResourcePatch)
    compatibleWith("com.zhiliaoapp.musically"("48.1.3"))

    apply {
        val appCompat = classDefs[APPCOMPAT_ACTIVITY]
            ?: throw PatchException("UltraMod accent themes: AppCompatActivity was not found in TikTok 48.1.3.")
        val setThemeCandidates = appCompat.methods.filter {
            it.name == "setTheme" && it.returnType == "V" && it.parameterTypes.map { type -> type.toString() } == listOf("I")
        }
        if (setThemeCandidates.size != 1) {
            throw PatchException("UltraMod accent themes: expected one AppCompatActivity.setTheme(I)V, found ${setThemeCandidates.size}.")
        }

        val setThemeOriginal = setThemeCandidates.single()
        val setThemeInstructions = setThemeOriginal.implementation?.instructions?.toList()
            ?: throw PatchException("UltraMod accent themes: AppCompatActivity.setTheme has no implementation.")
        val callsFrameworkSetTheme = setThemeInstructions.any {
            it.getReference<MethodReference>()?.descriptor() == "Landroid/app/Activity;->setTheme(I)V"
        }
        val callsDelegate = setThemeInstructions.any {
            it.getReference<MethodReference>()?.name == "getDelegate"
        }
        if (!callsFrameworkSetTheme || !callsDelegate) {
            throw PatchException("UltraMod accent themes: AppCompatActivity.setTheme fingerprint did not match TikTok 48.1.3.")
        }

        val mutableAppCompat = classDefs.getOrReplaceMutable(appCompat)
        val mutableSetTheme = mutableAppCompat.methods.first {
            it.name == setThemeOriginal.name &&
                it.parameterTypes == setThemeOriginal.parameterTypes &&
                it.returnType == setThemeOriginal.returnType
        }
        val returns = mutableSetTheme.implementation?.instructions?.toList().orEmpty()
            .withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
        if (returns.isEmpty()) {
            throw PatchException("UltraMod accent themes: AppCompatActivity.setTheme has no return point.")
        }
        for (index in returns.asReversed()) {
            mutableSetTheme.addInstructions(
                index,
                "invoke-static { p0 }, ${EXTENSION_THEME}->apply(Landroid/content/Context;)V",
            )
        }

        val targets = linkedMapOf(
            "Landroid/content/res/Resources\$Theme;->applyStyle(IZ)V" to
                "${EXTENSION_THEME}->apply(Landroid/content/res/Resources\$Theme;)V",
            "Landroid/content/Context;->setTheme(I)V" to
                "${EXTENSION_THEME}->apply(Landroid/content/Context;)V",
            "Landroid/content/ContextWrapper;->setTheme(I)V" to
                "${EXTENSION_THEME}->apply(Landroid/content/Context;)V",
            "Landroid/view/ContextThemeWrapper;->setTheme(I)V" to
                "${EXTENSION_THEME}->apply(Landroid/content/Context;)V",
            "Landroid/app/Activity;->setTheme(I)V" to
                "${EXTENSION_THEME}->apply(Landroid/content/Context;)V",
            "Landroid/view/ContextThemeWrapper;-><init>(Landroid/content/Context;I)V" to
                "${EXTENSION_THEME}->apply(Landroid/content/Context;)V",
            "Landroid/app/Dialog;-><init>(Landroid/content/Context;)V" to
                "${EXTENSION_THEME}->apply(Landroid/app/Dialog;)V",
            "Landroid/app/Dialog;-><init>(Landroid/content/Context;I)V" to
                "${EXTENSION_THEME}->apply(Landroid/app/Dialog;)V",
            "Landroid/app/Dialog;-><init>(Landroid/content/Context;ZLandroid/content/DialogInterface\$OnCancelListener;)V" to
                "${EXTENSION_THEME}->apply(Landroid/app/Dialog;)V",
        )
        val sites = collectThemeHookSites(this, targets)
        val applyStyleCount = sites.count { it.hookDescriptor.endsWith("apply(Landroid/content/res/Resources\$Theme;)V") }
        val dialogCount = sites.count { it.hookDescriptor.endsWith("apply(Landroid/app/Dialog;)V") }
        if (applyStyleCount == 0 || dialogCount == 0) {
            throw PatchException("UltraMod accent themes: TikTok 48.1.3 theme call-sites changed (applyStyle=$applyStyleCount, dialogs=$dialogCount).")
        }
        insertThemeHookSites(this, sites)
        println(
            "UltraMod theme hooks: AppCompatActivity.setTheme=1, Theme.applyStyle=$applyStyleCount, " +
                "Context.setTheme=${sites.count { it.hookDescriptor.endsWith("apply(Landroid/content/Context;)V") }}, " +
                "ContextThemeWrapper/Dialog constructors=${sites.size - applyStyleCount - dialogCount}.",
        )
    }
}
