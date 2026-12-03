package app.revanced.patches.tiktok.interaction.overlays

import app.revanced.patcher.*
import app.revanced.patcher.extensions.addInstruction
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patches.tiktok.misc.extension.sharedExtensionPatch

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
        // Install after the activity's content has been created; install() posts once more
        // through the decor view to wait for TikTok's first layout.
        mainActivityOnCreateMethod.addInstruction(
            0,
            "invoke-static/range { p0 .. p0 }, " +
                "Lapp/revanced/extension/tiktok/feed/FeedActionVisibility;->install(Landroid/app/Activity;)V",
        )
    }
}
