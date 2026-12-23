package app.revanced.patches.tiktok.interaction.seekbar

import app.revanced.patcher.extensions.addInstructions
import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val OLD_SEEK_BAR_HOLDER = "LX/06Bt;"
private const val NEW_SEEK_BAR_HOLDER = "LX/050f;"
private const val TIKTOK_482_SEEK_BAR_HOLDER = "LX/06kZ;"
private const val TIKTOK_483_SEEK_BAR_HOLDER = "LX/06ad;"
private const val AWEME_DESCRIPTOR = "Lcom/ss/android/ugc/aweme/feed/model/Aweme;"
private const val OLD_INVERSE_EXPERIMENT_HOLDER = "LX/0991;"
private const val NEW_INVERSE_EXPERIMENT_HOLDER = "LX/075q;"
private const val TIKTOK_482_INVERSE_EXPERIMENT_HOLDER = "LX/09V1;"
private const val TIKTOK_483_INVERSE_EXPERIMENT_HOLDER = "LX/08rX;"
private const val CURRENT_AWEME_FIELD = "LLJLL"
private const val TIKTOK_483_CURRENT_AWEME_FIELD = "LLJZIJLIL"

@Suppress("unused")
val showSeekbarPatch = bytecodePatch(
    name = "Show seekbar",
    description = "Shows the seekbar on eligible ordinary videos while preserving TikTok's native context and hide-state checks.",
) {
    compatibleWith(
        "com.ss.android.ugc.trill",
        "com.zhiliaoapp.musically",
    )

    apply {
        // Resolve the exact known controller generation. Never fall back to a
        // broad class/name match if neither supported signature is present.
        val eligibilityMethod = runCatching { shouldShowSeekBarMethod482x }.getOrNull()
            ?: runCatching { shouldShowSeekBarMethod48x }.getOrNull()
            ?: runCatching { shouldShowSeekBarMethod }.getOrNull()
            ?: throw PatchException("Show seekbar: no supported TikTok eligibility method was found.")

        val is483x = eligibilityMethod.definingClass == TIKTOK_483_SEEK_BAR_HOLDER
        val is482x = eligibilityMethod.definingClass == TIKTOK_482_SEEK_BAR_HOLDER
        val is48x = eligibilityMethod.definingClass == NEW_SEEK_BAR_HOLDER
        val holder = when {
            is483x -> TIKTOK_483_SEEK_BAR_HOLDER
            is482x -> TIKTOK_482_SEEK_BAR_HOLDER
            is48x -> NEW_SEEK_BAR_HOLDER
            else -> OLD_SEEK_BAR_HOLDER
        }
        val inverseHolder = when {
            is483x -> TIKTOK_483_INVERSE_EXPERIMENT_HOLDER
            is482x -> TIKTOK_482_INVERSE_EXPERIMENT_HOLDER
            is48x -> NEW_INVERSE_EXPERIMENT_HOLDER
            else -> OLD_INVERSE_EXPERIMENT_HOLDER
        }
        val expectedEligibilityName = if (is483x || is482x || is48x) "LJFF" else "LJI"
        val selectorMethod = when {
            is483x -> runCatching { seekBarShowTypeSelectorMethod483x }.getOrNull()
            is482x -> runCatching { seekBarShowTypeSelectorMethod482x }.getOrNull()
            is48x -> runCatching { seekBarShowTypeSelectorMethod48x }.getOrNull()
            else -> runCatching { seekBarShowTypeSelectorMethod }.getOrNull()
        } ?: throw PatchException("Show seekbar: matching show-type selector was not found for $holder.")

        if (eligibilityMethod.definingClass != holder ||
            eligibilityMethod.name != expectedEligibilityName ||
            eligibilityMethod.parameterTypes.map { it.toString() } != listOf(AWEME_DESCRIPTOR) ||
            eligibilityMethod.returnType != "Z"
        ) {
            throw PatchException(
                "Show seekbar: unexpected eligibility method " +
                    "${eligibilityMethod.definingClass}->${eligibilityMethod.name}" +
                    "(${eligibilityMethod.parameterTypes.joinToString()})${eligibilityMethod.returnType}.",
            )
        }

        val eligibilityImplementation = eligibilityMethod.implementation
            ?: throw PatchException("Show seekbar: eligibility method has no implementation.")
        val eligibilityInstructions = eligibilityImplementation.instructions.toList()
        val inverseGateIndexes = eligibilityInstructions.indices.filter { index ->
            val reference = eligibilityInstructions[index].getReference<MethodReference>()
            reference != null &&
                reference.definingClass == inverseHolder &&
                reference.name == "LIZ" &&
                reference.parameterTypes.map { it.toString() } == listOf(AWEME_DESCRIPTOR) &&
                reference.returnType == "Z"
        }
        if (inverseGateIndexes.size != 1) {
            throw PatchException(
                "Show seekbar: expected one inverse-experiment check in $holder eligibility method, found ${inverseGateIndexes.size}.",
            )
        }

        val inverseMoveResultIndex = inverseGateIndexes.single() + 1
        val inverseMoveResult = eligibilityInstructions.getOrNull(inverseMoveResultIndex)
        if (inverseMoveResult?.opcode != Opcode.MOVE_RESULT) {
            throw PatchException("Show seekbar: inverse-experiment call is not followed by move-result.")
        }
        val inverseResultRegister = (inverseMoveResult as? OneRegisterInstruction)?.registerA
            ?: throw PatchException("Show seekbar: could not resolve inverse-experiment result register.")
        if (inverseResultRegister !in 0..15) {
            throw PatchException("Show seekbar: inverse-experiment result register is not encodable.")
        }

        // Both known controller generations use if-nez to continue past the
        // inverse-experiment gate. Force only that result to true. All other
        // native eligibility checks remain untouched.
        eligibilityMethod.addInstructions(
            inverseMoveResultIndex + 1,
            "const/4 v$inverseResultRegister, 0x1",
        )

        val expectedSelectorName = if (is483x || is482x || is48x) "LJIIJ" else "LJIIJJI"
        if (selectorMethod.definingClass != holder ||
            selectorMethod.name != expectedSelectorName ||
            selectorMethod.parameterTypes.map { it.toString() } != listOf("Z") ||
            selectorMethod.returnType != "I"
        ) {
            throw PatchException(
                "Show seekbar: unexpected show-type selector " +
                    "${selectorMethod.definingClass}->${selectorMethod.name}" +
                    "(${selectorMethod.parameterTypes.joinToString()})${selectorMethod.returnType}.",
            )
        }

        val selectorImplementation = selectorMethod.implementation
            ?: throw PatchException("Show seekbar: show-type selector has no implementation.")
        if (selectorImplementation.registerCount != 5) {
            throw PatchException(
                "Show seekbar: expected 5 registers in show-type selector, found ${selectorImplementation.registerCount}.",
            )
        }

        val selectorInstructions = selectorImplementation.instructions.toList()
        val currentAwemeFields = selectorInstructions.filter { instruction ->
            val reference = instruction.getReference<FieldReference>()
            reference != null &&
                reference.definingClass == holder &&
                reference.name == (if (is483x) TIKTOK_483_CURRENT_AWEME_FIELD else CURRENT_AWEME_FIELD) &&
                reference.type == AWEME_DESCRIPTOR
        }
        if (currentAwemeFields.size != 1) {
            throw PatchException(
                "Show seekbar: expected one current-Aweme field in show-type selector, found ${currentAwemeFields.size}.",
            )
        }

        val returnIndexes = selectorInstructions.indices.filter { index ->
            selectorInstructions[index].opcode == Opcode.RETURN
        }
        if (returnIndexes.size != 2) {
            throw PatchException(
                "Show seekbar: expected two native return paths in show-type selector, found ${returnIndexes.size}.",
            )
        }

        val returnRegisters = returnIndexes.map { index ->
            (selectorInstructions[index] as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("Show seekbar: could not resolve a show-type return register.")
        }.distinct()
        if (returnRegisters != listOf(2)) {
            throw PatchException(
                "Show seekbar: unexpected show-type return register(s): ${returnRegisters.joinToString()}.",
            )
        }

        // Preserve TikTok's native show type unless the complete eligibility
        // method accepts the current video. The special visible type 0x64 is
        // retained from the existing implementation and is applied on both
        // selector return paths only after that native gate passes.
        returnIndexes.sortedDescending().forEach { returnIndex ->
            val keepNativeTypeLabel = "show_seekbar_keep_native_type_${returnIndex}"
            selectorMethod.addInstructions(
                returnIndex,
                """
                    iget-object v1, p0, $holder->${if (is483x) TIKTOK_483_CURRENT_AWEME_FIELD else CURRENT_AWEME_FIELD}:$AWEME_DESCRIPTOR
                    if-eqz v1, :$keepNativeTypeLabel
                    invoke-virtual {p0, v1}, $holder->$expectedEligibilityName($AWEME_DESCRIPTOR)Z
                    move-result v0
                    if-eqz v0, :$keepNativeTypeLabel
                    const/16 v2, 0x64
                    :$keepNativeTypeLabel
                """,
            )
        }
    }
}
