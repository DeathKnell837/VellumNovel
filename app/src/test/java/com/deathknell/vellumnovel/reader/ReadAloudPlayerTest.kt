package com.deathknell.vellumnovel.reader

import com.deathknell.vellumnovel.audio.ListenProblem
import com.deathknell.vellumnovel.audio.ListenStatus
import com.deathknell.vellumnovel.audio.ReadAloudBook
import com.deathknell.vellumnovel.audio.ReadAloudPlayer
import com.deathknell.vellumnovel.audio.SpeechEngine
import com.deathknell.vellumnovel.audio.SpokenChapter
import com.deathknell.vellumnovel.data.reader.Sentence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player with an engine that speaks when the test says so. It is not a test of a real voice. */
class ReadAloudPlayerTest {

    private class FakeEngine : SpeechEngine {
        val line = ArrayDeque<Pair<String, String>>()
        val said = ArrayList<String>()
        var works = true
        override fun speak(text: String, id: String, dropQueue: Boolean): Boolean {
            if (dropQueue) line.clear()
            if (works) line.add(id to text)
            return works
        }
        override fun silence() = line.clear()
        override fun setSpeed(speed: Float) = Unit
        override fun setPitch(pitch: Float) = Unit
        override fun setVoice(id: String) = Unit

        fun sayOne(p: ReadAloudPlayer) {
            val (id, text) = line.removeFirst()
            p.onStart(id)
            said.add(text)
            p.onDone(id)
        }
    }

    private class FakeBook(private val chapters: Map<Int, List<String>?>) : ReadAloudBook {
        override val novelId = "n"
        override val title = "A book"
        val done = ArrayList<Int>()
        var last: Sentence? = null
        override suspend fun chapter(index: Int) = chapters[index]?.let { SpokenChapter(index, "Chapter $index", it) }
        override suspend fun chapterAfter(index: Int) = chapters.keys.filter { it > index }.minOrNull()
        override fun onSentence(chapter: Int, sentence: Sentence) { last = sentence }
        override fun onChapterDone(chapter: Int) { done.add(chapter) }
    }

    private val engine = FakeEngine()
    private val player = ReadAloudPlayer(engine, CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun readsOnIntoTheNextChapterAndStopsAtTheEnd() {
        val book = FakeBook(mapOf(0 to listOf("One. Two. Three."), 1 to listOf("* * *"), 4 to listOf("Four.")))
        player.start(book, 0, 0, 5)
        assertEquals("Two.", player.state.value.sentence?.text)
        while (engine.line.isNotEmpty()) engine.sayOne(player)
        assertEquals(listOf("Two.", "Three.", "Four."), engine.said)
        assertEquals("a chapter with nothing to say is passed", listOf(0, 1, 4), book.done)
        assertEquals(ListenStatus.OFF, player.state.value.status)
    }

    @Test
    fun oldReportsAfterASkipAreIgnored() {
        player.start(FakeBook(mapOf(0 to listOf("One. Two.", "Three. Four."))), 0, 0, 0)
        val old = engine.line.first().first
        player.next()
        player.onDone(old)
        assertEquals("a skip goes to the next paragraph", "Three.", player.state.value.sentence?.text)
        player.previous()
        assertEquals("One.", player.state.value.sentence?.text)
        assertEquals("one more waits in line", 2, engine.line.size)
    }

    @Test
    fun pauseKeepsThePlace() {
        val book = FakeBook(mapOf(0 to listOf("One. Two. Three.")))
        player.start(book, 0, 0, 0)
        engine.sayOne(player)
        engine.line.first().first.let(player::onStart)
        player.pause()
        assertEquals(ListenStatus.PAUSED, player.state.value.status)
        assertTrue(engine.line.isEmpty())
        player.resume()
        assertEquals("Two.", engine.line.first().second)
        player.setSpeed(1.5f)
        assertEquals("said again at the new speed", "Two.", engine.line.first().second)
    }

    @Test
    fun stopsAtTheChapterEndWhenAsked() {
        val book = FakeBook(mapOf(0 to listOf("One."), 1 to listOf("Two.")))
        player.start(book, 0, 0, 0)
        player.sleepAtChapterEnd()
        engine.sayOne(player)
        assertEquals(ListenStatus.OFF, player.state.value.status)
        assertEquals(listOf(0), book.done)
        assertTrue(!player.state.value.stopAtChapterEnd)
    }

    @Test
    fun saysWhatWentWrong() {
        player.start(FakeBook(mapOf(0 to listOf("One."), 1 to null)), 0, 0, 0)
        engine.sayOne(player)
        assertEquals(ListenProblem.NO_CHAPTER, player.state.value.problem)

        engine.works = false
        player.start(FakeBook(mapOf(0 to listOf("One."))), 0, 0, 0)
        assertEquals(ListenProblem.NO_VOICE, player.state.value.problem)

        engine.works = true
        player.start(FakeBook(mapOf(0 to listOf("One. Two. Three. Four. Five."))), 0, 0, 0)
        repeat(3) { engine.line.first().first.let(player::onError) }
        assertEquals("gives up after a few errors in a row", ListenProblem.NO_VOICE, player.state.value.problem)
    }
}
