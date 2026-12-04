package app.revanced.patches.tiktok.interaction.overlays

import app.revanced.patcher.*
import app.revanced.patcher.extensions.addInstruction
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patches.tiktok.misc.extension.sharedExtensionPatch
import app.revanced.util.indexOfFirstInstruction
import com.android.tools.smali.dexlib2.Opcode

private const val CONTROLLER =
    "Lapp/revanced/extension/tiktok/feed/FeedActionVisibility;"

internal val BytecodePatchContext.likeComponentOnViewCreated by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/digg/VideoDiggAssem;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

internal val BytecodePatchContext.commentComponentOnViewCreated by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/videocomment/VideoCommentAssem;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

internal val BytecodePatchContext.favoriteComponentOnViewCreated by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/favorite/VideoFavoriteAssem;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

internal val BytecodePatchContext.shareComponentOnViewCreated by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/share/VideoShareAssem;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

@Suppress("unused")
val feedActionVisibilityPatch = bytecodePatch(
    name = "Feed action visibility",
    description = "Hides individual feed action controls using their owning TikTok 48.1.2 components.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith("com.zhiliaoapp.musically")

    apply {
        fun injectComponentHook(method: app.revanced.patcher.patch.MethodFingerprint, callback: String) {
            val afterSuper = method.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
            check(afterSuper > 0) { "${callback}: onViewCreated has no superclass call" }
            method.addInstruction(
                afterSuper,
                "invoke-static/range { p1 .. p1 }, " +
                    "${CONTROLLER}->${callback}(Landroid/view/View;)V",
            )
        }

        injectComponentHook(likeComponentOnViewCreated, "onLikeViewCreated")
        injectComponentHook(commentComponentOnViewCreated, "onCommentViewCreated")
        injectComponentHook(favoriteComponentOnViewCreated, "onFavoriteViewCreated")
        injectComponentHook(shareComponentOnViewCreated, "onShareViewCreated")
    }
}
