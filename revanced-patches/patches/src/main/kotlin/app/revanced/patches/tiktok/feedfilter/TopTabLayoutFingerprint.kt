package app.revanced.patches.tiktok.feedfilter

import app.revanced.patcher.*
import app.revanced.patcher.patch.BytecodePatchContext

/**
 * Constructor of TikTok's top feed tab strip.
 */
internal val BytecodePatchContext.topTabLayoutConstructor by gettingFirstMethodDeclaratively {
    name("<init>")
    definingClass("/TopTabLayoutAbility;")
    returnType("V")
}
