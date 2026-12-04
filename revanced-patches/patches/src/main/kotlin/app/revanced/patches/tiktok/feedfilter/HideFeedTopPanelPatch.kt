package app.revanced.patches.tiktok.feedfilter

import app.revanced.patcher.extensions.addInstruction
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patches.tiktok.misc.extension.sharedExtensionPatch
import com.android.tools.smali.dexlib2.Opcode

private const val CONTROLLER =
    "Lapp/revanced/extension/tiktok/feed/FeedTopPanelVisibility;"

@Suppress("unused")
val hideFeedTopPanelPatch = bytecodePatch(
    name = "Hide feed top panel",
    description = "Hides the top feed-tab strip while keeping search and feed swiping available.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith("com.zhiliaoapp.musically")

    apply {
        val constructor = TopTabLayoutConstructorFingerprint.method
        val instructions = constructor.implementation!!.instructions
        val returnIndex = instructions.indexOfFirst { it.opcode == Opcode.RETURN_VOID }
        check(returnIndex >= 0) {
            "TopTabLayoutAbility constructor has no normal return instruction"
        }

        // p1 is the tab-strip view; TikTok keeps search in a separate sibling container.
        constructor.addInstruction(
            returnIndex,
            "invoke-static { p1 }, ${CONTROLLER}->install(Landroid/view/View;)V",
        )
    }
}
