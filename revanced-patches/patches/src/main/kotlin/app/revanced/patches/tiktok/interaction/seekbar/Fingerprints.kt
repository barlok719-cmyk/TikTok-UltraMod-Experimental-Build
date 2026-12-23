package app.revanced.patches.tiktok.interaction.seekbar

import app.revanced.patcher.definingClass
import app.revanced.patcher.name
import app.revanced.patcher.returnType
import app.revanced.patcher.parameterTypes
import app.revanced.patcher.gettingFirstMethodDeclaratively
import app.revanced.patcher.patch.BytecodePatchContext

private const val AWEME_DESCRIPTOR = "Lcom/ss/android/ugc/aweme/feed/model/Aweme;"

internal val BytecodePatchContext.shouldShowSeekBarMethod by gettingFirstMethodDeclaratively(
    "can not show seekbar, state: 1, not in resume"
)

// TikTok 48.x renamed the controller and eligibility method. Keep a separate,
// exact fingerprint so older supported builds are not matched ambiguously.
internal val BytecodePatchContext.shouldShowSeekBarMethod48x by gettingFirstMethodDeclaratively {
    definingClass("LX/050f;")
    name("LJFF")
    returnType("Z")
    parameterTypes(AWEME_DESCRIPTOR)
}

internal val BytecodePatchContext.shouldShowSeekBarMethod482x by gettingFirstMethodDeclaratively {
    definingClass("LX/06kZ;")
    name("LJFF")
    returnType("Z")
    parameterTypes(AWEME_DESCRIPTOR)
}

internal val BytecodePatchContext.shouldShowSeekBarMethod483x by gettingFirstMethodDeclaratively {
    definingClass("LX/06ad;")
    name("LJFF")
    returnType("Z")
    parameterTypes(AWEME_DESCRIPTOR)
}

internal val BytecodePatchContext.seekBarShowTypeSelectorMethod by gettingFirstMethodDeclaratively {
    definingClass("LX/06Bt;")
    name("LJIIJJI")
    returnType("I")
    parameterTypes("Z")
}

internal val BytecodePatchContext.seekBarShowTypeSelectorMethod48x by gettingFirstMethodDeclaratively {
    definingClass("LX/050f;")
    name("LJIIJ")
    returnType("I")
    parameterTypes("Z")
}

internal val BytecodePatchContext.seekBarShowTypeSelectorMethod482x by gettingFirstMethodDeclaratively {
    definingClass("LX/06kZ;")
    name("LJIIJ")
    returnType("I")
    parameterTypes("Z")
}

internal val BytecodePatchContext.seekBarShowTypeSelectorMethod483x by gettingFirstMethodDeclaratively {
    definingClass("LX/06ad;")
    name("LJIIJ")
    returnType("I")
    parameterTypes("Z")
}
