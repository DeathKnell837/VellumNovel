package com.deathknell.vellumnovel

import android.app.Application
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.deathknell.vellumnovel.data.content.ContentRatingRepository
import com.deathknell.vellumnovel.data.content.NsfwKinds
import com.deathknell.vellumnovel.data.local.ChapterEntity
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.FirstNsfwKinds
import com.deathknell.vellumnovel.data.local.NovelEntity
import com.deathknell.vellumnovel.data.local.NsfwKindMarkEntity
import com.deathknell.vellumnovel.data.local.VellumDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The reader's NSFW categories against a real database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NsfwKindsPhoneTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var db: VellumDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var ratings: ContentRatingRepository
    private lateinit var kinds: NsfwKinds

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(app, VellumDatabase::class.java).addCallback(VellumDatabase.FIRST_KINDS).build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        ratings = ContentRatingRepository(db, scope)
        kinds = NsfwKinds(db, ratings, scope)
    }

    @After fun close() {
        scope.cancel()
        Thread.sleep(100)
        db.close()
    }

    private suspend fun add(id: String, tags: String = "", nsfw: Boolean = true, text: String = "The rain had stopped and he walked to the old gate. Then the rain came back.") {
        db.novelDao().upsert(NovelEntity(id = id, sourceId = "local", externalId = id, title = "Book $id", tagsCsv = tags, inLibrary = true, totalChapters = 4, downloadedChapters = 4))
        db.chapterDao().upsertAll((0 until 4).map { ChapterEntity(id = "${id}_$it", novelId = id, chapterIndex = it, title = "Chapter $it", cleanedContent = text, isDownloaded = true, wordCount = 10) })
        db.contentRatingDao().saveDetected(id, if (nsfw) "NSFW" else "SAFE", 90, "", 1, 1L)
    }

    private suspend fun idOf(name: String) = db.nsfwKindDao().getKinds().single { it.name == name }.id
    private suspend fun namesOf(novelId: String): List<String> {
        val mine = db.nsfwKindDao().getMarksOf(novelId).filter { it.isIn }.map { it.kindId }
        return db.nsfwKindDao().getKinds().filter { it.id in mine }.map { it.name }
    }

    @Test fun fillsThemselvesAndKeepsAnswers() = runBlocking {
        add("a", "Harem,Yuri")
        add("b", "Harem")
        add("clean", "Harem", nsfw = false)
        assertEquals(FirstNsfwKinds.all.map { it.name }, db.nsfwKindDao().getKinds().map { it.name })
        kinds.put(listOf("b"), idOf("Harem"), false)
        kinds.put(listOf("b"), idOf("Dark"), true)
        kinds.keepFilled(flowOf(true))
        withTimeout(30_000) { while (listOf("a", "b").any { db.nsfwKindDao().getMarksOf(it).size < FirstNsfwKinds.all.size }) delay(50) }
        assertEquals(listOf("Harem", "GL"), namesOf("a"))
        assertEquals("taken out by hand", listOf("Dark"), namesOf("b"))
        assertEquals("only NSFW books", emptyList<String>(), namesOf("clean"))

        // A new category with a word finds its books in the text, a changed one looks again.
        add("c", text = "The vampire and the other vampire waited for a third vampire.")
        val vampires = kinds.add("Vampires", "vampire")
        assertEquals("the same name twice is one category", vampires, kinds.add(" vampires "))
        assertEquals("a new one goes first", "Vampires", db.nsfwKindDao().getKinds().first().name)
        withTimeout(30_000) { while (namesOf("c") != listOf("Vampires")) delay(50) }
        kinds.change(db.nsfwKindDao().getKinds().single { it.id == vampires }, "Rain", "rain")
        withTimeout(30_000) { while ("Rain" in namesOf("c") || "Rain" !in namesOf("a")) delay(50) }
        assertEquals(listOf("Dark"), namesOf("b").filter { it != "Rain" })
        kinds.findAgain()
        withTimeout(30_000) { while (namesOf("a") != listOf("Harem", "GL", "Rain")) delay(50) }
        assertEquals("NO", db.nsfwKindDao().getMarksOf("b").single { it.kindId == idOf("Harem") }.state)

        kinds.delete(vampires)
        assertEquals(listOf("Harem", "GL"), namesOf("a"))
        assertEquals("no book goes with it", 4, db.novelDao().getLibraryOnce().size)
    }

    @Test fun goingInMakesABookNsfw() = runBlocking {
        add("plain", nsfw = false)
        add("hot")
        kinds.put(listOf("plain", "hot"), idOf("Romance"), true)
        assertEquals(ContentRating.NSFW, db.contentRatingDao().getById("plain")!!.effective)
        assertNull("this one already was", db.contentRatingDao().getById("hot")!!.userChoice)
        kinds.put(listOf("plain"), idOf("Romance"), false)
        assertEquals("coming out leaves the tag", ContentRating.NSFW, db.contentRatingDao().getById("plain")!!.effective)
    }

    @Test fun orderIsTheReaders() = runBlocking {
        kinds.move(idOf("Romance"), -1)
        kinds.move(idOf("Romance"), -1)
        kinds.move(idOf("Mostly scenes"), 1)
        assertEquals(listOf("Romance", "Harem", "BL", "GL", "Dark", "A few scenes", "Mostly scenes"), db.nsfwKindDao().getKinds().map { it.name })
    }

    @Test fun answersFollowABookThatMovesOrIsJoined() = runBlocking {
        add("old")
        add("new")
        val (harem, dark, gl) = listOf("Harem", "Dark", "GL").map { idOf(it) }
        fun mark(id: String, kind: Long, state: String) = NsfwKindMarkEntity(kind, id, state)
        db.nsfwKindDao().saveMarks(listOf(mark("old", harem, "YES"), mark("old", dark, "APP"), mark("old", gl, "NO"), mark("new", harem, "MISS"), mark("new", dark, "NO"), mark("new", gl, "YES")))
        ratings.moveRating("old", "new")
        assertEquals(mapOf(harem to "YES", dark to "NO", gl to "YES"), db.nsfwKindDao().getMarksOf("new").associate { it.kindId to it.state })
        assertEquals(emptyList<NsfwKindMarkEntity>(), db.nsfwKindDao().getMarksOf("old"))
    }

    /** Opens a library as 2.0 left it. Room itself compares every table with what it should be. */
    @Test fun aLibraryFrom20KeepsEverything() = runBlocking {
        val name = "from20.db"
        app.deleteDatabase(name)
        val file = listOf("schemas", "app/schemas").map { File(it, "com.deathknell.vellumnovel.data.local.VellumDatabase/4.json") }.first { it.isFile }
        val schema = Json.parseToJsonElement(file.readText()).jsonObject.getValue("database").jsonObject
        val open = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(app).name(name).callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    for (t in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                        val table = t.getValue("tableName").jsonPrimitive.content
                        fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", table))
                        run(t.getValue("createSql").jsonPrimitive.content)
                        t["indices"]?.jsonArray?.forEach { run(it.jsonObject.getValue("createSql").jsonPrimitive.content) }
                    }
                    schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        )
        open.writableDatabase.execSQL("INSERT INTO content_ratings (novelId, detected, confidence, reasons, userChoice, rulesVersion, checkedAt) VALUES ('a', 'NSFW', 90, 'r', 'SAFE', 1, 5), ('b', 'SAFE', 90, 'r', 'NSFW', 1, 5)")
        open.writableDatabase.execSQL("INSERT INTO categories (id, name, sortOrder, isSystem) VALUES (9, 'Night reads', 7, 0)")
        open.close()

        val new = Room.databaseBuilder(app, VellumDatabase::class.java, name).addMigrations(*VellumDatabase.ALL_MIGRATIONS).addCallback(VellumDatabase.FIRST_KINDS).build()
        try {
            assertEquals(mapOf("a" to "SAFE", "b" to "NSFW"), new.contentRatingDao().getAllOnce().associate { it.novelId to it.userChoice })
            assertEquals(listOf("Night reads"), new.categoryDao().getAllOnce().map { it.name })
            assertEquals("put in once", FirstNsfwKinds.all.map { it.name to it.words }, new.nsfwKindDao().getKinds().map { it.name to it.words })
        } finally {
            new.close()
        }
    }
}
