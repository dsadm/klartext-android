package de.dsadm.klartext.llm.labor

import de.dsadm.klartext.ai.ModeRewriter
import de.dsadm.klartext.ai.RewriteResult
import de.dsadm.klartext.llm.LocalChatClient
import de.dsadm.klartext.llm.TextGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Runs every lab sample in every mode through the production [ModeRewriter] (prompts, guards,
 * filters) on [generator], one after another, and emits each result as soon as it is there.
 *
 * @param pssBytes Reads the app's current memory use; called after each run.
 */
class LaborRunner(
    private val generator: TextGenerator,
    private val pssBytes: () -> Long,
    private val samples: List<LaborSample> = LaborSamples.all,
) {
    fun run(): Flow<LaborRun> = flow {
        val client = LocalChatClient(generator)
        val rewriter = ModeRewriter(client)
        for (sample in samples) {
            for (mode in LaborSamples.modes) {
                val result = rewriter.rewrite(sample.transcript, mode, customTerms = emptyList())
                emit(
                    LaborRun(
                        sample = sample,
                        mode = mode,
                        output = (result as? RewriteResult.Rewritten)?.text,
                        completion = client.last,
                        pssBytes = pssBytes(),
                    ),
                )
            }
        }
    }
}
