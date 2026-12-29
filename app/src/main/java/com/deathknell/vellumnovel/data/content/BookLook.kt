package com.deathknell.vellumnovel.data.content

/** Reads one book for the classifier, a piece at a time, so its text is never in memory as a whole. */
object BookLook {
    /** Chapters read in a first look. */
    const val FIRST = 40
    const val PIECE = 60_000

    /**
     * [readable] holds the numbers of the chapters whose text is on the phone, [total] is how many
     * the book has. A [firstOnly] look stops after [FIRST] chapters when they are plainly clean, and
     * reads on when they are not, because one odd chapter says little by itself.
     */
    suspend fun read(
        total: Int,
        readable: List<Int>,
        marked: Set<Int>,
        firstOnly: Boolean,
        piece: suspend (chapter: Int, from: Int) -> String?
    ): ContentTally {
        val tally = ContentTally(total)
        val first = readable.indices.filter { readable[it] in marked }
        for (i in ChapterOrder.of(readable.size, first)) {
            if (tally.settled || firstOnly && tally.read >= FIRST && tally.quiet) break
            var from = 0
            var any = false
            while (true) {
                val text = piece(readable[i], from) ?: break
                if (text.isBlank()) break
                any = true
                tally.addPieces(text)
                if (text.length < PIECE) break
                from += PIECE
            }
            if (any) tally.endChapter()
        }
        return tally
    }
}
