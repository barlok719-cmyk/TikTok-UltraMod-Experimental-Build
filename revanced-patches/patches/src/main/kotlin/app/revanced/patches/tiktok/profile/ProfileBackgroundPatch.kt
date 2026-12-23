package app.revanced.patches.tiktok.profile

import app.revanced.patcher.*
import app.revanced.patcher.extensions.addInstructions
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.PatchException
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val PROFILE_BACKGROUND_HOLDER_OLD = "LX/0Ngv;"
private const val PROFILE_BACKGROUND_SNAPSHOT_OLD = "LX/0NhE;"
private const val PROFILE_BACKGROUND_HOLDER_48X = "LX/0QQJ;"
private const val PROFILE_BACKGROUND_SNAPSHOT_48X = "LX/0QQc;"
private const val PROFILE_BACKGROUND_HOLDER_482 = "LX/0KzV;"
private const val PROFILE_BACKGROUND_SNAPSHOT_482 = "LX/0Kzb;"
private const val PROFILE_BACKGROUND_HOLDER_483 = "LX/0fKy;"
private const val PROFILE_BACKGROUND_SNAPSHOT_483 = "LX/0ezR;"
private const val PROFILE_BACKGROUND_READER = "LIZ"
private const val PROFILE_BACKGROUND_ALLOW_LIST_KEY = "profile_bg_in_allow_list"

/*
 * TikTok 47.9.3 used LX/0Ngv -> LX/0NhE. TikTok 48.1.2 moved the
 * account-scoped allow-list snapshot to LX/0QQJ -> LX/0QQc. TikTok 48.2.3
 * moved the reader to LX/0KzV -> LX/0Kzb. TikTok 48.3.3 uses LX/0fKy -> LX/0ezR. Keep all fingerprints exact and
 * fail closed when none of the supported structures is present.
 */
internal val BytecodePatchContext.profileBackgroundAllowListReader by gettingFirstMethodDeclaratively {
    definingClass(PROFILE_BACKGROUND_HOLDER_OLD)
    name(PROFILE_BACKGROUND_READER)
    returnType(PROFILE_BACKGROUND_SNAPSHOT_OLD)
    parameterTypes()
}

internal val BytecodePatchContext.profileBackgroundAllowListReader48x by gettingFirstMethodDeclaratively {
    definingClass(PROFILE_BACKGROUND_HOLDER_48X)
    name(PROFILE_BACKGROUND_READER)
    returnType(PROFILE_BACKGROUND_SNAPSHOT_48X)
    parameterTypes()
}

internal val BytecodePatchContext.profileBackgroundAllowListReader482x by gettingFirstMethodDeclaratively {
    definingClass(PROFILE_BACKGROUND_HOLDER_482)
    name(PROFILE_BACKGROUND_READER)
    returnType(PROFILE_BACKGROUND_SNAPSHOT_482)
    parameterTypes()
}

internal val BytecodePatchContext.profileBackgroundAllowListReader483x by gettingFirstMethodDeclaratively {
    definingClass(PROFILE_BACKGROUND_HOLDER_483)
    name(PROFILE_BACKGROUND_READER)
    returnType(PROFILE_BACKGROUND_SNAPSHOT_483)
    parameterTypes()
}

@Suppress("unused")
val profileBackgroundPatch = bytecodePatch(
    name = "Profile background",
    description = "Enables the native TikTok profile background editor by setting its client-side " +
        "allow-list snapshot to enabled. TikTok's server may still reject saving or omit the " +
        "background from profile responses.",
) {
    compatibleWith("com.zhiliaoapp.musically")

    apply {
        val reader = runCatching { profileBackgroundAllowListReader }.getOrNull()
            ?: runCatching { profileBackgroundAllowListReader48x }.getOrNull()
            ?: runCatching { profileBackgroundAllowListReader482x }.getOrNull()
            ?: runCatching { profileBackgroundAllowListReader483x }.getOrNull()
            ?: throw PatchException("Profile background: no supported account-scoped allow-list reader was found.")

        val expectedSnapshot = when (reader.definingClass) {
            PROFILE_BACKGROUND_HOLDER_OLD -> PROFILE_BACKGROUND_SNAPSHOT_OLD
            PROFILE_BACKGROUND_HOLDER_48X -> PROFILE_BACKGROUND_SNAPSHOT_48X
            PROFILE_BACKGROUND_HOLDER_482 -> PROFILE_BACKGROUND_SNAPSHOT_482
            PROFILE_BACKGROUND_HOLDER_483 -> PROFILE_BACKGROUND_SNAPSHOT_483
            else -> throw PatchException(
                "Profile background: unsupported snapshot holder ${reader.definingClass}.",
            )
        }

        if (reader.name != PROFILE_BACKGROUND_READER ||
            reader.parameterTypes.isNotEmpty() ||
            reader.returnType != expectedSnapshot
        ) {
            throw PatchException(
                "Profile background: unexpected reader " +
                    "${reader.definingClass}->${reader.name}(${reader.parameterTypes.joinToString()})${reader.returnType}.",
            )
        }

        val implementation = reader.implementation
            ?: throw PatchException("Profile background: allow-list reader has no implementation.")
        val instructions = implementation.instructions.toList()

        val keyIndexes = instructions.indices.filter { index ->
            instructions[index].getReference<StringReference>()?.string == PROFILE_BACKGROUND_ALLOW_LIST_KEY
        }
        if (keyIndexes.size != 1) {
            throw PatchException(
                "Profile background: expected one $PROFILE_BACKGROUND_ALLOW_LIST_KEY key in " +
                    "${reader.definingClass}->${reader.name}, found ${keyIndexes.size}.",
            )
        }

        // The AB store's integer read follows this key and its result is
        // consumed by the snapshot constructor. Confirm the exact method
        // reference and result instruction before changing the snapshot value.
        val keyIndex = keyIndexes.single()
        val readCandidates = (keyIndex + 1 until instructions.size).filter { index ->
            val reference = instructions[index].getReference<MethodReference>()
            reference != null && reference.returnType == "I"
        }
        if (readCandidates.size != 1) {
            throw PatchException(
                "Profile background: expected one integer AB read after the allow-list key, found ${readCandidates.size}.",
            )
        }

        val moveResultIndex = readCandidates.single() + 1
        val moveResult = instructions.getOrNull(moveResultIndex)
        if (moveResult?.opcode != Opcode.MOVE_RESULT) {
            throw PatchException(
                "Profile background: integer AB read is not followed by move-result; refusing to patch.",
            )
        }

        val valueRegister = (moveResult as? OneRegisterInstruction)?.registerA
            ?: throw PatchException("Profile background: could not resolve the AB result register.")
        if (valueRegister !in 0..15) {
            throw PatchException(
                "Profile background: AB result register v$valueRegister is outside the supported const/4 encoding range.",
            )
        }

        // Only override the account-scoped allow-list snapshot. The separate
        // native feature/layout gate in LJFF(Z) and server-side validation
        // remain intact.
        reader.addInstructions(moveResultIndex + 1, "const/4 v$valueRegister, 0x1")
    }
}
