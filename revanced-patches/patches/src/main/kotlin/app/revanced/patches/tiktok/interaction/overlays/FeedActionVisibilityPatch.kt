package app.revanced.patches.tiktok.interaction.overlays

import app.revanced.patcher.*
import app.revanced.patcher.extensions.addInstruction
import app.revanced.patcher.extensions.addInstructions
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patches.tiktok.misc.extension.sharedExtensionPatch
import app.revanced.util.indexOfFirstInstruction
import app.revanced.util.indexOfFirstInstructionReversed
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

internal val BytecodePatchContext.avatarComponentOnViewCreated by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/avatar/FeedAvatarAssemWrap;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

internal val BytecodePatchContext.musicComponentOnViewCreated by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/music/VideoMusicCoverAssem;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

internal val BytecodePatchContext.favoriteStateChanged by gettingFirstMethodDeclaratively {
    // TikTok 48.1.3 renamed the favorite-state callback to gt(state).
    // Confirmed in VideoFavoriteAssem: gt(LX/06rT;)V ("showFavoriteState").
    name("gt")
    definingClass("/feed/favorite/VideoFavoriteAssem;")
    returnType("V")
    parameterTypes("LX/06rT;")
}

@Suppress("unused")
val feedActionVisibilityPatch = bytecodePatch(
    name = "Feed action visibility",
    description = "Hides individual feed controls and reapplies favorite visibility after TikTok state updates.",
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

        val avatarAfterSuper = avatarComponentOnViewCreated.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(avatarAfterSuper > 0) { "FeedAvatarAssemWrap.onViewCreated has no superclass call" }
        avatarComponentOnViewCreated.addInstruction(
            avatarAfterSuper,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onAvatarViewCreated(Landroid/view/View;)V",
        )

        val musicAfterSuper = musicComponentOnViewCreated.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(musicAfterSuper > 0) { "VideoMusicCoverAssem.onViewCreated has no superclass call" }
        musicComponentOnViewCreated.addInstruction(
            musicAfterSuper,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onMusicViewCreated(Landroid/view/View;)V",
        )

        // VideoFavoriteAssem.pt(state) changes the native favorite container
        // visibility. Reapply our setting after its final normal-return path.
        val favoriteStateReturn = favoriteStateChanged.indexOfFirstInstructionReversed(Opcode.RETURN_VOID)
        check(favoriteStateReturn >= 0) { "VideoFavoriteAssem.pt(state) has no return instruction" }
        favoriteStateChanged.addInstructions(
            favoriteStateReturn,
            """
                invoke-virtual { p0 }, Lcom/bytedance/assem/arch/reused/ReusedUISlotAssem;->getContentView()Landroid/view/View;
                move-result-object v0
                invoke-static { v0 }, ${CONTROLLER}->onFavoriteStateChanged(Landroid/view/View;)V
            """.trimIndent(),
        )
    }
}
