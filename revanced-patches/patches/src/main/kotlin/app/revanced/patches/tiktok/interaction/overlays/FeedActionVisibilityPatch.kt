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
        val likeAfterSuper = likeComponentOnViewCreated.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(likeAfterSuper > 0) { "VideoDiggAssem.onViewCreated has no superclass call" }
        likeComponentOnViewCreated.addInstruction(
            likeAfterSuper,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onLikeViewCreated(Landroid/view/View;)V",
        )

        val commentAfterSuper = commentComponentOnViewCreated.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(commentAfterSuper > 0) { "VideoCommentAssem.onViewCreated has no superclass call" }
        commentComponentOnViewCreated.addInstruction(
            commentAfterSuper,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onCommentViewCreated(Landroid/view/View;)V",
        )

        val favoriteAfterSuper = favoriteComponentOnViewCreated.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(favoriteAfterSuper > 0) { "VideoFavoriteAssem.onViewCreated has no superclass call" }
        favoriteComponentOnViewCreated.addInstruction(
            favoriteAfterSuper,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onFavoriteViewCreated(Landroid/view/View;)V",
        )

        val shareAfterSuper = shareComponentOnViewCreated.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(shareAfterSuper > 0) { "VideoShareAssem.onViewCreated has no superclass call" }
        shareComponentOnViewCreated.addInstruction(
            shareAfterSuper,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onShareViewCreated(Landroid/view/View;)V",
        )
    }
}
