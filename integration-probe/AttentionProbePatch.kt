package app.morphe.patches.reddit.experimental.attentionprobe

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.morphe.patches.reddit.layout.flair.FeedElementProcessorFingerprint
import app.morphe.patches.reddit.misc.extension.sharedExtensionPatch
import app.morphe.patches.reddit.shared.Constants.COMPATIBILITY_REDDIT

/** Internal integration probe only. Does not screen, filter, enforce or count posts. */
@Suppress("unused")
val attentionIntegrationProbePatch = patch(
    name = "EXPERIMENTAL Reddit feed hook probe - NO FILTER OR QUOTA",
    description = "Internal test only. Observes a feed-page processor without filtering or enforcing quotas.",
    default = false
) {
    compatibleWith(COMPATIBILITY_REDDIT)
    dependsOn(sharedExtensionPatch)
    execute {
        FeedElementProcessorFingerprint.method.addInstructions(
            0,
            """
                invoke-static/range { p1 .. p2 }, Lapp/morphe/extension/reddit/patches/AttentionProbe;->filter(Ljava/lang/Object;Ljava/util/List;)Ljava/util/List;
                move-result-object p2
            """
        )
    }
}
