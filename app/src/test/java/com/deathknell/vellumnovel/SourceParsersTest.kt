package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.GutenbergSource
import com.deathknell.vellumnovel.data.sources.InternetArchiveSource
import com.deathknell.vellumnovel.data.sources.LibriVoxSource
import com.deathknell.vellumnovel.data.sources.RssSerialSource
import com.deathknell.vellumnovel.data.sources.StandardEbooksSource
import com.deathknell.vellumnovel.data.sources.WikisourceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceParsersTest {

    private val client = ResilientHttpClient()

    @Test
    fun parsesGutenbergOpdsFeed() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>https://www.gutenberg.org/ebooks/1342.opds</id>
                <title>Pride and Prejudice</title>
                <link rel="subsection" href="/ebooks/1342.opds"/>
                <content>Jane Austen</content>
              </entry>
            </feed>"""
        val items = GutenbergSource(client).parseOpdsFeed(xml)
        assertEquals(1, items.size)
        assertEquals("1342", items[0].externalId)
        assertEquals("Pride and Prejudice", items[0].title)
        assertTrue(items[0].coverUrl!!.contains("pg1342.cover.medium.jpg"))
    }

    @Test
    fun parsesStandardEbooksAtomAndCatalogHtml() {
        val atom = """<feed xmlns="http://www.w3.org/2005/Atom" xmlns:media="http://search.yahoo.com/mrss/">
            <entry>
              <id>https://standardebooks.org/ebooks/jane-austen/emma</id>
              <title>Emma</title>
              <author><name>Jane Austen</name></author>
              <media:thumbnail url="https://standardebooks.org/cover.jpg"/>
              <link rel="enclosure" type="application/epub+zip" href="https://standardebooks.org/emma.epub"/>
            </entry>
        </feed>"""
        val atomItems = StandardEbooksSource(client).parseAtomReleases(atom)
        assertEquals(1, atomItems.size)
        assertEquals("Emma", atomItems[0].title)
        assertEquals("https://standardebooks.org/emma.epub", atomItems[0].epubUrl)

        val html = """<ol class="ebooks-list grid">
            <li typeof="schema:Book" about="/ebooks/arthur-conan-doyle/his-last-bow">
              <img src="/images/covers/bow.jpg"/>
              <p><a href="/ebooks/arthur-conan-doyle/his-last-bow"><span property="schema:name">His Last Bow</span></a></p>
              <p class="author"><span property="schema:name">Arthur Conan Doyle</span></p>
            </li></ol>"""
        val htmlItems = StandardEbooksSource(client).parseCatalogHtml(html)
        assertEquals(1, htmlItems.size)
        assertEquals("His Last Bow", htmlItems[0].title)
        assertEquals("Arthur Conan Doyle", htmlItems[0].author)
    }

    @Test
    fun wikisourceSortsChaptersNaturally() {
        val titles = listOf(
            "Pride and Prejudice/Chapter 10",
            "Pride and Prejudice/Chapter 2",
            "Pride and Prejudice/Chapter 1"
        )
        val sorted = titles.sortedWith(compareBy { WikisourceSource.chapterNaturalSortKey(it) })
        assertEquals(
            listOf("Pride and Prejudice/Chapter 1", "Pride and Prejudice/Chapter 2", "Pride and Prejudice/Chapter 10"),
            sorted
        )
    }

    @Test
    fun archivePicksImagesEpubFirst() {
        val json = """{"result":[{"name":"book.txt"},{"name":"book.epub"},{"name":"book-images.epub"}]}"""
        val picked = InternetArchiveSource(client).pickBestFilename(json, preferEpub = true)
        assertEquals("book-images.epub", picked)
    }

    @Test
    fun librivoxParsesAudioSectionsAndGutenbergCover() {
        val json = """{"books":[{"id":"47","title":"Count of Monte Cristo","description":"<i>Adventure</i>","url_text_source":"https://www.gutenberg.org/ebooks/1184","authors":[{"first_name":"Alexandre","last_name":"Dumas"}],"sections":[{"title":"Chapter 1","listen_url":"https://archive.org/ch1.mp3","playtime":"1200"}]}]}"""
        val (books, sections) = LibriVoxSource(client).parseBooksJson(json)
        assertEquals(1, books.size)
        assertEquals("Alexandre Dumas", books[0].author)
        assertTrue(books[0].coverUrl!!.contains("pg1184"))
        assertEquals(1, sections["47"]?.size)
        assertEquals("https://archive.org/ch1.mp3", sections["47"]?.first()?.audioUrl)
    }

    @Test
    fun normalizesRoyalRoadUrlToOfficialSyndicationFeed() {
        val normalized = RssSerialSource.normalizeFeedUrl("https://www.royalroad.com/fiction/21220/mother-of-learning")
        assertEquals("https://www.royalroad.com/fiction/syndication/21220", normalized)
    }
}
