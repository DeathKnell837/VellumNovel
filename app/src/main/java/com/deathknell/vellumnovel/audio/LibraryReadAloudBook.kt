package com.deathknell.vellumnovel.audio

import com.deathknell.vellumnovel.data.local.AppPreferences
import com.deathknell.vellumnovel.data.reader.ReaderMemory
import com.deathknell.vellumnovel.data.reader.Sentence
import com.deathknell.vellumnovel.data.reader.Spot
import com.deathknell.vellumnovel.data.repository.ReaderRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A saved book as the voice sees it. It keeps the place and marks chapters read without a screen. */
class LibraryReadAloudBook(
    override val novelId: String,
    override val title: String,
    private val repository: ReaderRepository,
    private val memory: ReaderMemory,
    private val background: CoroutineScope,
    private val preferences: suspend () -> AppPreferences
) : ReadAloudBook {
    private var savedParagraph = -1 to -1

    override suspend fun chapter(index: Int): SpokenChapter? =
        repository.loadChapter(novelId, index, preferences().autoFixConfig).getOrNull()
            ?.let { SpokenChapter(it.index, it.title, it.text.paragraphs) }

    override suspend fun chapterAfter(index: Int): Int? =
        repository.titles(novelId).firstOrNull { it.chapterIndex > index }?.chapterIndex

    override fun onSentence(chapter: Int, sentence: Sentence) {
        val spot = Spot(chapter, sentence.paragraph, sentence.start)
        memory.saveSpot(novelId, spot)
        if (savedParagraph == chapter to sentence.paragraph) return
        savedParagraph = chapter to sentence.paragraph
        background.launch { repository.saveProgress(novelId, spot) }
    }

    override fun onChapterDone(chapter: Int) {
        background.launch {
            val prefs = preferences()
            val read = repository.loadChapter(novelId, chapter, prefs.autoFixConfig, onPhoneOnly = true).getOrNull() ?: return@launch
            repository.chapterRead(novelId, read.id, isLast = chapterAfter(chapter) == null, autoShelves = prefs.autoShelves)
        }
    }
}
