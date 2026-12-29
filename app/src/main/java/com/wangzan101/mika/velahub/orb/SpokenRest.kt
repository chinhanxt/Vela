package com.wangzan101.mika.velahub.orb

/** What is left of an answer whose reading was interrupted. */
internal object SpokenRest {
    /**
     * The sentences from the one being said after [ms] of speaking on. How far the voice had come is not known exactly, so
     * it is taken to be slow: saying a sentence twice is better than never.
     */
    fun after(sentences: List<String>, ms: Long): List<String> {
        var said = ms.coerceAtLeast(0) * LETTERS_PER_SECOND / 1000
        var i = 0
        while (i < sentences.size && said >= sentences[i].length) said -= sentences[i++].length + 1
        return sentences.drop(i)
    }

    private const val LETTERS_PER_SECOND = 11
}
