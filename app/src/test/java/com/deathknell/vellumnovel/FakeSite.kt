package com.deathknell.vellumnovel

import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.Collections

/** Answers the app's requests without a network. Everything it says is made up. */
class FakeSite(var answer: (String) -> Answer = { Answer(404) }) {
    class Answer(val code: Int = 200, val body: String = "", val humanCheck: Boolean = false)

    /** Every address asked for, in order. */
    val asked: MutableList<String> = Collections.synchronizedList(ArrayList())

    val client = ResilientHttpClient(
        okHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            asked.add(url)
            val a = answer(url)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("x")
                .code(if (a.humanCheck) 403 else a.code)
                .apply { if (a.humanCheck) header("cf-mitigated", "challenge") }
                .body(a.body.toResponseBody("text/html; charset=utf-8".toMediaType())).build()
        }.build(),
        minGapMs = 0L
    )

    companion object {
        /** A Royal Road story as its data answer shows it. [chapters] are the site's own chapter numbers. */
        fun story(id: Int, chapters: List<Int>, status: String = "ONGOING", warning: String? = null): String = """
            {"id":$id,"slug":"made-up","title":"Made Up Story $id","description":"A clerk and a door.","averageRating":4.5,"status":"$status",
             "authorInfo":{"username":"inkwright"},
             "tags":[{"name":"Fantasy","type":"Genre"}${if (warning != null) """,{"name":"$warning","type":"Warning"}""" else ""}],
             "chapters":[${chapters.withIndex().joinToString(",") { (i, n) -> """{"id":$n,"title":"Part $n","order":$i,"visible":true}""" }}]}
        """.trimIndent()

        fun chapterPage(n: Int) = """<html><body><div class="chapter-inner chapter-content"><p>Rain ticked against the <em>tall</em> windows, part $n.</p></div></body></html>"""
    }
}
