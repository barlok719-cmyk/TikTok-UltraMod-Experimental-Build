package app.revanced.patches.tiktok.interaction.overlays

import app.revanced.patcher.*
import app.revanced.patcher.extensions.addInstruction
import app.revanced.patcher.extensions.addInstructions
import app.revanced.patcher.extensions.addInstructionsWithLabels
import app.revanced.patcher.extensions.ExternalLabel
import app.revanced.patcher.extensions.instructions
import app.revanced.patcher.util.proxy.mutableTypes.MutableMethod
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patches.tiktok.misc.extension.sharedExtensionPatch
import app.revanced.util.getReference
import app.revanced.util.indexOfFirstInstruction
import app.revanced.util.indexOfFirstInstructionReversed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val CONTROLLER =
    "Lapp/revanced/extension/tiktok/feed/FeedActionVisibility;"

private const val LOCAL_BLACKLIST_SHARE = "Lapp/revanced/extension/tiktok/feedfilter/LocalBlacklistShareAction;"
private const val ANDROID_VIEW = "Landroid/view/View;"
private const val LONG_CLICK_LISTENER = "Landroid/view/View\$OnLongClickListener;"

/** Wrap TikTok's native Share long-click assignments so its listener remains the fallback. */
private fun MutableMethod.wrapShareLongClicks() {
    val sites = instructions.withIndex().filter { (_, instruction) ->
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@filter false
        val method = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        method?.definingClass == ANDROID_VIEW && method.name == "setOnLongClickListener" &&
            method.parameterTypes.map(CharSequence::toString) == listOf(LONG_CLICK_LISTENER)
    }.map { it.index }
    check(sites.isNotEmpty()) { "VideoShareAssem.onViewCreated has no View.setOnLongClickListener call" }
    sites.asReversed().forEach { index ->
        val call = instructions[index] as FiveRegisterInstruction
        val smali = "invoke-static { v" + call.registerC + ", v" + call.registerD + " }, " +
            LOCAL_BLACKLIST_SHARE + "->wrapLongClickListener(" + ANDROID_VIEW + LONG_CLICK_LISTENER + ")" + LONG_CLICK_LISTENER + "\n" +
            "move-result-object v" + call.registerD
        addInstructions(index, smali)
    }
}

/**
 * TikTok 48.1.3 dispatches the delayed Share hold to VideoShareAssem.jt().
 * TikTok 48.2.3 moved that callback to VideoShareAssem.Vt(), invoked by LX/0QcC
 * after the 500 ms touch delay. Intercept the version-specific callback before the
 * native long-press action is dispatched; leave the original callback as the fallback.
 */
private fun MutableMethod.routeShareTouchLongPress() {
    check(returnType == "Z" && parameterTypes.isEmpty()) {
        "Share touch long-press callback no longer has the expected jt()Z signature"
    }
    val markers = instructions.mapNotNull { it.getReference<StringReference>()?.string }.toSet()
    check("long_press_more_button" in markers && "video_share_button_long_click" in markers) {
        "VideoShareAssem.jt() no longer matches TikTok's Share long-press action markers"
    }
    val originalEntry = instructions.firstOrNull()
        ?: throw PatchException("VideoShareAssem.jt() has no instructions")
    val registerCount = implementation?.registerCount
        ?: throw PatchException("VideoShareAssem.jt() has no implementation")
    check(registerCount > parameterTypes.size + 1) {
        "VideoShareAssem.jt() has no local register for the Share hold guard"
    }

    addInstructionsWithLabels(
        0,
        """
            invoke-virtual { p0 }, Lcom/bytedance/assem/arch/reused/ReusedUISlotAssem;->getContentView()Landroid/view/View;
            move-result-object v0
            invoke-static { v0 }, ${LOCAL_BLACKLIST_SHARE}->handleShareLongPress(Landroid/view/View;)Z
            move-result v0
            if-eqz v0, :ultramod_original_share_long_press
            const/4 v0, 0x1
            return v0
        """.trimIndent(),
        ExternalLabel("ultramod_original_share_long_press", originalEntry),
    )
    println("Local blacklist Share touch-hold hook installed: VideoShareAssem callback")
}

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

internal val BytecodePatchContext.rightAreaContainerOnViewCreated483x by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/container/RightAreaContainerAssem;")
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

internal val BytecodePatchContext.shareTouchLongPressAction by gettingFirstMethodDeclaratively {
    name("jt")
    definingClass("/feed/assem/share/VideoShareAssem;")
    returnType("Z")
}

internal val BytecodePatchContext.shareTouchLongPressAction482x by gettingFirstMethodDeclaratively {
    name("Vt")
    definingClass("/feed/assem/share/VideoShareAssem;")
    returnType("Z")
    parameterTypes()
}

internal val BytecodePatchContext.shareTouchLongPressAction483x by gettingFirstMethodDeclaratively {
    name("Au")
    definingClass("/feed/assem/share/VideoShareAssem;")
    returnType("Z")
    parameterTypes()
}

internal val BytecodePatchContext.avatarComponentOnViewCreated by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/avatar/FeedAvatarAssemWrap;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

internal val BytecodePatchContext.avatarDefaultComponentOnViewCreated483x by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/avatar/FeedAvatarDefaultAssem;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

internal val BytecodePatchContext.musicComponentOnViewCreated by gettingFirstMethodDeclaratively {
    name("onViewCreated")
    definingClass("/feed/assem/music/VideoMusicCoverAssem;")
    returnType("V")
    parameterTypes("Landroid/view/View;")
}

internal val BytecodePatchContext.favoriteStateChanged482x by gettingFirstMethodDeclaratively {
    // TikTok 48.2.3 source DEX: VideoFavoriteAssem.Tt(LX/08xz;)V
    // contains the exact "VideoFavoriteAssem showFavoriteState " log marker
    // and is the state callback that updates the native favorite container.
    name("Tt")
    definingClass("/feed/favorite/VideoFavoriteAssem;")
    returnType("V")
    parameterTypes("LX/08xz;")
}

internal val BytecodePatchContext.favoriteStateChanged483x by gettingFirstMethodDeclaratively {
    // TikTok 48.3.3: the same showFavoriteState callback is Fu(LX/08nk;)V.
    name("Fu")
    definingClass("/feed/favorite/VideoFavoriteAssem;")
    returnType("V")
    parameterTypes("LX/08nk;")
}

internal val BytecodePatchContext.favoriteStateChangedLegacy by gettingFirstMethodDeclaratively {
    // Retain the previously verified 48.1.x callback as a compatibility fallback.
    name("gt")
    definingClass("/feed/favorite/VideoFavoriteAssem;")
    returnType("V")
    parameterTypes("LX/06rT;")
}

internal val BytecodePatchContext.commentPanelGeometryMethod by gettingFirstMethodDeclaratively {
    // TikTok 48.3.3 CommentServiceImpl.LJLIIIL(Context) checks that the
    // DefaultCommentPageContainerFragment is showing, then resolves its k8j body.
    name("LJLIIIL")
    definingClass("/comment/service/CommentServiceImpl;")
    returnType("Ljava/lang/Integer;")
    parameterTypes("Landroid/content/Context;")
}

@Suppress("unused")
val feedActionVisibilityPatch = bytecodePatch(
    name = "Feed action visibility",
    description = "Hides feed controls and routes Share long presses to UltraMod's local blacklist.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith("com.zhiliaoapp.musically")

    apply {
        // Observe the actual open comment-panel body. In the 48.3.3 source DEX,
        // CommentServiceImpl.LJLIIIL(Context) checks isShowing(), gets the fragment
        // View, and calls View.findViewById(0x7f0a2da6 / k8j). Record that exact result.
        val commentPanelMethod = commentPanelGeometryMethod
        val panelLookups = commentPanelMethod.instructions.withIndex().filter { (_, instruction) ->
            if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@filter false
            val method = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            method?.definingClass == ANDROID_VIEW && method.name == "findViewById" &&
                method.parameterTypes.map(CharSequence::toString) == listOf("I")
        }.map { it.index }
        check(panelLookups.size == 1) {
            "CommentServiceImpl.LJLIIIL must contain exactly one View.findViewById(I) panel lookup"
        }
        val panelLookupIndex = panelLookups.single()
        val panelResourceId = (commentPanelMethod.instructions.getOrNull(panelLookupIndex - 1)
            as? NarrowLiteralInstruction)?.narrowLiteral
        check(panelResourceId == 0x7f0a2da6L) {
            "CommentServiceImpl.LJLIIIL no longer resolves the verified k8j comment-panel body (0x7f0a2da6)"
        }
        val panelResultIndex = (panelLookupIndex + 1 until commentPanelMethod.instructions.size)
            .firstOrNull { commentPanelMethod.instructions[it].opcode == Opcode.MOVE_RESULT_OBJECT }
            ?: throw PatchException("CommentServiceImpl.LJLIIIL panel lookup has no move-result-object")
        val panelResult = commentPanelMethod.instructions[panelResultIndex] as? OneRegisterInstruction
            ?: throw PatchException("CommentServiceImpl.LJLIIIL panel lookup result register is unavailable")
        commentPanelMethod.addInstruction(
            panelResultIndex + 1,
            "invoke-static/range { v${panelResult.registerA} .. v${panelResult.registerA} }, " +
                "${CONTROLLER}->onCommentPanelContentView(Landroid/view/View;)V",
        )
        println("Comment panel runtime observation hook installed: CommentServiceImpl.LJLIIIL -> k8j")

        // Keep TikTok's native hold trigger intact. The custom callback below consumes
        // the resulting long press; changing the Quick Share mode gate also prevents the
        // hold path itself from firing, leaving ACTION_UP to become an ordinary click.

        val likeAfterSuper = likeComponentOnViewCreated.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(likeAfterSuper > 0) { "VideoDiggAssem.onViewCreated has no superclass call" }
        likeComponentOnViewCreated.addInstruction(
            likeAfterSuper,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onLikeViewCreated(Landroid/view/View;)V",
        )

        // TikTok 48.3.3 assigns the feed_comment semantic tag inside this method.
        // Inject immediately after that exact setTag call, but pass the full Assem root
        // (p1), not the tagged child. This preserves the proven 48.1.x nested-action
        // lookup while avoiding View.post before the tag exists or the root is attached.
        val rightAreaMethod = runCatching { rightAreaContainerOnViewCreated483x }.getOrNull()
        if (rightAreaMethod != null) {
            val commentTagIndex = rightAreaMethod.instructions.indexOfFirst { instruction ->
                instruction.opcode == Opcode.CONST_STRING &&
                    (instruction as? ReferenceInstruction)?.reference.let { reference ->
                        (reference as? StringReference)?.string == "feed_comment"
                    }
            }
            check(commentTagIndex >= 0) {
                "RightAreaContainerAssem.onViewCreated has no feed_comment semantic tag"
            }
            val commentTagSetIndex = (commentTagIndex + 1 until rightAreaMethod.instructions.size)
                .firstOrNull { index ->
                    val instruction = rightAreaMethod.instructions[index]
                    if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@firstOrNull false
                    val method = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    method?.definingClass == ANDROID_VIEW && method.name == "setTag" &&
                        method.parameterTypes.map(CharSequence::toString) == listOf("I", "Ljava/lang/Object;")
                } ?: throw PatchException(
                    "RightAreaContainerAssem feed_comment tag has no matching View.setTag call.",
                )
            rightAreaMethod.addInstruction(
                commentTagSetIndex + 1,
                "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onRightAreaViewCreated(Landroid/view/View;)V",
            )
        } else {
            val commentMethod = commentComponentOnViewCreated
            val commentReturn = commentMethod.indexOfFirstInstructionReversed(Opcode.RETURN_VOID)
            check(commentReturn >= 0) { "VideoCommentAssem.onViewCreated has no return instruction" }
            commentMethod.addInstruction(
                commentReturn,
                "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onCommentViewCreated(Landroid/view/View;)V",
            )
        }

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
        shareComponentOnViewCreated.wrapShareLongClicks()
        val shareHoldCallback = runCatching { shareTouchLongPressAction483x }.getOrNull()
            ?: runCatching { shareTouchLongPressAction482x }.getOrNull()
            ?: runCatching { shareTouchLongPressAction }.getOrNull()
            ?: throw PatchException(
                "Share long-press callback was not found (expected TikTok 48.3.3 Au()Z, 48.2.3 Vt()Z or 48.1.x jt()Z).",
            )
        shareHoldCallback.routeShareTouchLongPress()

        // Prefer the 48.3.3 avatar Assem. Legacy wrapper classes may remain in
        // the APK even though the current feed binds FeedAvatarDefaultAssem.
        val avatarMethod = runCatching { avatarDefaultComponentOnViewCreated483x }.getOrNull()
            ?: runCatching { avatarComponentOnViewCreated }.getOrNull()
            ?: throw PatchException("Feed avatar component onViewCreated was not found.")
        // Register the dedicated avatar root at method entry. The component root is
        // already supplied by TikTok, and this avoids relying on a superclass call
        // (which FeedAvatarDefaultAssem does not have in 48.3.3).
        avatarMethod.addInstructions(
            0,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onAvatarViewCreated(Landroid/view/View;)V",
        )

        val musicAfterSuper = musicComponentOnViewCreated.indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
        check(musicAfterSuper > 0) { "VideoMusicCoverAssem.onViewCreated has no superclass call" }
        musicComponentOnViewCreated.addInstruction(
            musicAfterSuper,
            "invoke-static/range { p1 .. p1 }, ${CONTROLLER}->onMusicViewCreated(Landroid/view/View;)V",
        )

        // Reapply our setting after TikTok updates the native favorite container.
        // Prefer the 48.2.3 callback confirmed from source DEX; retain the 48.1.x fallback.
        val favoriteStateCallback = runCatching { favoriteStateChanged483x }.getOrNull()
            ?: runCatching { favoriteStateChanged482x }.getOrNull()
            ?: runCatching { favoriteStateChangedLegacy }.getOrNull()
            ?: throw PatchException(
                "Favorite-state callback was not found (expected TikTok 48.3.3 Fu(LX/08nk;)V, 48.2.x Tt(LX/08xz;)V or legacy gt(LX/06rT;)V).",
            )
        val favoriteStateReturn = favoriteStateCallback.indexOfFirstInstructionReversed(Opcode.RETURN_VOID)
        check(favoriteStateReturn >= 0) { "VideoFavoriteAssem favorite-state callback has no return instruction" }
        favoriteStateCallback.addInstructions(
            favoriteStateReturn,
            """
                invoke-virtual { p0 }, Lcom/bytedance/assem/arch/reused/ReusedUISlotAssem;->getContentView()Landroid/view/View;
                move-result-object v0
                invoke-static { v0 }, ${CONTROLLER}->onFavoriteStateChanged(Landroid/view/View;)V
            """.trimIndent(),
        )
    }
}
