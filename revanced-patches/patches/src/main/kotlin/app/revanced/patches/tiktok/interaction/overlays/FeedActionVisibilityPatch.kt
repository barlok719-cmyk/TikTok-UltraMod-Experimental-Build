package app.revanced.patches.tiktok.interaction.overlays

import app.revanced.patcher.*
import app.revanced.patcher.extensions.addInstruction
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patches.tiktok.misc.extension.sharedExtensionPatch
import app.revanced.util.indexOfFirstInstruction
import com.android.tools.smali.dexlib2.Opcode

internal val BytecodePatchContext.mainActivityOnCreateMethod by gettingFirstMethodDeclaratively {
    name("onCreate")
    definingClass("/main/MainActivity;")
    returnType("V")
    parameterTypes("Landroid/os/Bundle;")
}

@Suppress("unused")
val feedActionVisibilityPatch = bytecodePatch(
    name = "Feed action visibility",
    description = "Lets you hide individual buttons in the main feed's right-hand action rail.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith("com.zhiliaoapp.musically")

    apply {
        // Do not call into the Activity before its superclass has initialized the window.
        // MainActivity.onCreate can run before TikTok has attached its content view; the
        // extension posts to the decor view, so installing immediately after super is safe.
        val afterSuper = mainActivityOnCreateMethod.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(afterSuper > 0) { "MainActivity.onCreate has no superclass call" }

        mainActivityOnCreateMethod.addInstruction(
            afterSuper,
            "invoke-static/range { p0 .. p0 }, " +
                "Lapp/revanced/extension/tiktok/feed/FeedActionVisibility;->install(Landroid/app/Activity;)V",
        )
    }
}
