package com.deathknell.vellumnovel.ui.screens.more

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import com.deathknell.vellumnovel.data.sources.NovelSource
import com.deathknell.vellumnovel.data.sources.SourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Tries sources down to a chapter, a few at a time, and knows which ones are still waiting. */
internal class SourceChecker(
    private val registry: SourceRegistry,
    private val scope: CoroutineScope,
    private val online: () -> Boolean,
    now: Long
) {
    var checking by mutableStateOf(emptySet<String>())
        private set
    var offline by mutableStateOf(!online())
        private set

    /** The time the "checked" lines count from. */
    var clock by mutableStateOf(now)
        private set
    private val gate = Semaphore(4)

    fun check(sources: List<NovelSource>) {
        offline = !online()
        if (offline) return
        val todo = sources.filter { it.meta.id !in checking }
        checking = checking + todo.map { it.meta.id }
        todo.forEach { source ->
            scope.launch {
                try {
                    gate.withPermit { if (!offline) registry.check(source) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    offline = true
                } finally {
                    clock = System.currentTimeMillis()
                    checking = checking - source.meta.id
                }
            }
        }
    }
}

@Composable
internal fun rememberSourceChecker(
    registry: SourceRegistry,
    online: () -> Boolean = { ResilientHttpClient.looksOnline() != false },
    now: Long = System.currentTimeMillis()
): SourceChecker {
    val scope = rememberCoroutineScope()
    return remember(registry) { SourceChecker(registry, scope, online, now) }
}
