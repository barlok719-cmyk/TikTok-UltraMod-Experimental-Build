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
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val CONTROLLER =
    "Lapp/revanced/extension/tiktok/feed/FeedActionVisibility;"

private const val LOCAL_BLACKLIST_SHARE = "Lapp/revanced/extension/tiktok/feedfilter/LocalBlacklistShareAction;"
private const val ANDROID_VIEW = "Landroid/view/View;"
private const val LONG_CLICK_LISTENER = "Landroid/view/View\$OnLongClickListener;"

private const val IM_SHARE_SERVICE =
    "Lcom/ss/android/ugc/aweme/im/sharepanel/impl/service/IMShareService;"

/**
 * HushFeed's stable caller shape for TikTok's long-press Quick Share mode gate.
 * Resolve by bytecode shape instead of relying on obfuscated class or method names.
 */
private val longPressQuickShareCallerOpcodes = listOf(
    Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.CONST_4, Opcode.CONST_4, Opcode.IF_EQ,
    Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.CONST_4, Opcode.IF_NE,
    Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN,
)

private fun BytecodePatchContext.disableLongPressQuickShareGate() {
    val callers = classDefs.flatMap { classDef ->
        classDef.methods.filter { method ->
            method.returnType == "Z" &&
                method.parameterTypes.isEmpty() &&
                method.implementation?.instructions?.map { it.opcode } == longPressQuickShareCallerOpcodes
        }.map { classDef to it }
    }
    if (callers.size != 1) {
        val found = callers.joinToString { (classDef, method) ->
            "${classDef.type}->${method.name}"
        }
        throw PatchException(
            "Long press Quick Share: expected exactly one 14-opcode caller, found ${callers.size}" +
                if (found.isNotEmpty()) ": $found" else ".",
        )
    }

    val (callerClass, callerMethod) = callers.single()
    if (classDefs.any { it.type == IM_SHARE_SERVICE } && callerClass.type != IM_SHARE_SERVICE) {
        throw PatchException(
            "Long press Quick Share: caller ${callerClass.type}->${callerMethod.name} " +
                "does not belong to the retained IMShareService class.",
        )
    }

    val gateCalls = callerMethod.implementation!!.instructions
        .filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
        .mapNotNull { it.getReference<MethodReference>() }
        .filter { it.returnType == "I" && it.parameterTypes.isEmpty() }
        .distinctBy { "${it.definingClass}->${it.name}" }
    if (gateCalls.size != 1) {
        throw PatchException(
            "Long press Quick Share: expected one static ()I gate call, found ${gateCalls.size}.",
        )
    }

    val gateReference = gateCalls.single()
    val gateClassDef = classDefs.singleOrNull { it.type == gateReference.definingClass }
        ?: throw PatchException(
            "Long press Quick Share: gate class ${gateReference.definingClass} was not found.",
        )
    val mutableGateClass = classDefs.getOrReplaceMutable(gateClassDef)
    val gateMethod = mutableGateClass.methods.singleOrNull {
        it.name == gateReference.name && it.returnType == "I" && it.parameterTypes.isEmpty()
    } as? MutableMethod ?: throw PatchException(
        "Long press Quick Share: ${gateReference.definingClass}->${gateReference.name}()I was not found.",
    )

    val gateReferences = gateMethod.instructions.mapNotNull { it.getReference<MethodReference>() }
    val readsLazyValue = gateReferences.any {
        it.name == "getValue" && it.returnType == "Ljava/lang/Object;" && it.parameterTypes.isEmpty()
    }
    val unwrapsInteger = gateReferences.any {
        it.definingClass == "Ljava/lang/Number;" && it.name == "intValue" && it.returnType == "I"
    }
    if (!readsLazyValue || !unwrapsInteger) {
        throw PatchException(
            "Long press Quick Share: ${gateReference.definingClass}->${gateReference.name}()I " +
                "does not match the lazy integer gate shape.",
        )
    }

    val returnIndexes = gateMethod.instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN }
        .map { it.index }
    if (returnIndexes.isEmpty()) {
        throw PatchException("Long press Quick Share: resolved gate has no integer return.")
    }
    returnIndexes.sortedDescending().forEach { index ->
        val register = (gateMethod.instructions[index] as? OneRegisterInstruction)?.registerA
            ?: throw PatchException("Long press Quick Share: could not read gate return register.")
        if (register > 15) {
            throw PatchException(
                "Long press Quick Share: gate return register v$register cannot be encoded in invoke-static.",
            )
        }
        gateMethod.addInstructions(
            index,
            """
                invoke-static { v$register }, ${LOCAL_BLACKLIST_SHARE}->overrideLongPressQuickShare(I)I
                move-result v$register
            """.trimIndent(),
        )
    }
    println(
        "Long press Quick Share gate resolved: ${callerClass.type}->${callerMethod.name}; " +
            "mode gate ${gateReference.definingClass}->${gateReference.name}()I.",
    )
}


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
 * TikTok 48.1.3 handles the real Share hold through bt() -> a custom OnTouchListener ->
 * bindShareLongPress's delayed Runnable -> VideoShareAssem.jt(). The ordinary long-click
 * listeners above are not the path that opens Quick Share. Intercept jt() before its native
 * long-press action is dispatched.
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
    println("Local blacklist Share touch-hold hook installed: VideoShareAssem.jt()Z")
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
    description = "Hides feed controls and routes Share long presses to UltraMod's local blacklist.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith("com.zhiliaoapp.musically")

    apply {
        // Disable TikTok's own Quick Share mode before wrapping the feed Share listener.
        disableLongPressQuickShareGate()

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
        shareComponentOnViewCreated.wrapShareLongClicks()
        shareTouchLongPressAction.routeShareTouchLongPress()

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
