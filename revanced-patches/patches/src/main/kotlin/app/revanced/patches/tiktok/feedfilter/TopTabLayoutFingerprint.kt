package app.revanced.patches.tiktok.feedfilter

import app.revanced.patcher.Fingerprint

/**
 * TikTok's top tab layout constructor. The first argument is the tab-strip view;
 * the second is its FrameLayout parent.
 */
internal object TopTabLayoutConstructorFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/homepage/ui/view/tab/top/TopTabLayoutAbility;",
    returnType = "V",
    custom = { method, _ ->
        method.name == "<init>" &&
            method.parameterTypes.size == 2 &&
            method.parameterTypes[0].startsWith("L") &&
            method.parameterTypes[1] == "Landroid/widget/FrameLayout;"
    },
)
