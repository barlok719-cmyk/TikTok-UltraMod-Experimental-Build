# Static APK examination — build #223

Date: 2026-12-25  
Source: GitHub Actions run 51711028245, artifact 17820705580  
Artifact file: tiktok-ultramod-apk.zip

## APK identity

- APK SHA-256: 54027c579a19e27ee1157da4e8fce527993eefaf66049f2491b4bba0355a0593
- ZIP entries: 26,615
- DEX files: 59
- Resource entries: 24,937
- Native libraries: 584

## Confirmed static facts

| Evidence | Location | Result |
|---|---|---|
| RightAreaContainerAssem class | classes36.dex | Present |
| RightAreaContainerAssem.onViewCreated(View) | classes36.dex | Present |
| feed_comment marker | classes36.dex | Present in target method |
| View.setTag call for comment marker | classes36.dex | Present |
| FeedActionVisibility.onRightAreaViewCreated(View) | classes10.dex | Present |
| Comment diagnostic implementation and text | classes10.dex | Present |

Instruction-level examination of the target method found this sequence:

1. Load the feed_comment string.
2. Invoke View.setTag.
3. Immediately invoke FeedActionVisibility.onRightAreaViewCreated(View), passing the original onViewCreated parameter p1.

**Conclusion:** the #223 final APK contains the intended hook call immediately after the semantic tag assignment. A new build that only repeats this insertion is not warranted.

## Why the user-visible diagnostic can remain at its initial value

The extension initializes COMMENT_HIERARCHY_DIAGNOSTIC to:

    Ожидается создание контейнера комментариев.

The handler has a null-root early-return branch which calls onCommentViewCreated(null) but does not update COMMENT_HIERARCHY_DIAGNOSTIC. Therefore, the unchanged initial text is consistent with at least these possibilities:

- the hook is not reached at runtime;
- the hook is reached with a null root;
- the tested screen uses another runtime path or process/class-loader context.

The current evidence does not distinguish these cases. Static strings in DEX prove that diagnostic branches are packaged, not that any branch ran.

## Next engineering step

Add a small, isolated runtime-entry probe before changing comment targeting:

- total handler-entry count;
- null-root count;
- last-entry timestamp;
- last known root class and resource ID;
- result state: not entered / entered-null / entered-root / semantic tag found / action container found.

Keep the probe OFF by default, bounded, local-only, and independent from the production visibility handler. Do not collect account data, message content, request payloads, or credentials.

## Scope and limitations

This is static analysis of an existing APK artifact. It does not prove which UI tree was visible on the user's device, whether the target method was executed, or whether the hide operation succeeded. No new APK was built and no production patch behavior was changed.
