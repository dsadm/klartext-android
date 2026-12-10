package de.dsadm.klartext.stt.meeting

/** Finds a good place to cut audio: where it is quietest, so the cut rarely splits a word. */
object QuietCut {
    /**
     * The middle of the [window] samples with the least energy between [from] and [to]
     * (stepping by half a window). If the range is shorter than a window, [to].
     */
    fun find(samples: FloatArray, from: Int, to: Int, window: Int): Int {
        require(window > 0 && from >= 0 && to <= samples.size && from <= to)
        if (to - from < window) return to
        val step = maxOf(1, window / 2)
        var best = to
        var bestEnergy = Double.MAX_VALUE
        var start = from
        while (start + window <= to) {
            var energy = 0.0
            for (i in start until start + window) energy += samples[i] * samples[i]
            if (energy < bestEnergy) {
                bestEnergy = energy
                best = start + window / 2
            }
            start += step
        }
        return best
    }
}
