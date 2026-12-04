package app.revanced.patches.tiktok.feedfilter

import app.revanced.patcher.BytecodePatchContext
import app.revanced.patcher.gettingFirstMethodDeclaratively

/**
 * TikTok's top tab layout constructor. The class name is stable in the inspected
 * 48.1.2 DEX; matching by constructor and class avoids depending on a custom
 * Fingerprint subclass (the current patcher API exposes declarative matchers).
 */
internal val BytecodePatchContext.topTabLayoutConstructor by gettingFirstMethodDeclaratively {
    definingClass("/TopTabLayoutAbility;")
    name("<init>")
    returnType("V")
}
