package com.deathknell.vellumnovel.ui.screens.novel

import com.deathknell.vellumnovel.data.edits.BookDetails
import com.deathknell.vellumnovel.data.local.ContentRating
import com.deathknell.vellumnovel.data.local.NovelEntity

/** Everything the page of a book can ask for. The defaults do nothing, for previews and pictures. */
class NovelPageActions(
    val back: () -> Unit = {},
    val read: (chapterIndex: Int) -> Unit = {},
    val chooseFile: () -> Unit = {},
    val move: () -> Unit = {},
    val addToLibrary: () -> Unit = {},
    val openShelves: () -> Unit = {},
    val openOffline: () -> Unit = {},
    /** Null saves every chapter that is not saved yet. */
    val saveOffline: (chapterIds: List<String>?) -> Unit = {},
    val stopSaving: () -> Unit = {},
    val dismissDownload: () -> Unit = {},
    val removeSaved: (chapterIds: List<String>) -> Unit = {},
    val openMenu: () -> Unit = {},
    val openCheck: (SiteState.NeedsCheck) -> Unit = {},
    val refresh: () -> Unit = {},
    val searchTag: (String) -> Unit = {},
    val openTags: () -> Unit = {},
    val markRead: (chapterIds: List<String>, isRead: Boolean) -> Unit = { _, _ -> },
    val loadReviews: (again: Boolean) -> Unit = {},
    val openSimilar: (NovelEntity) -> Unit = {},
    val openNotes: () -> Unit = {},
    val openEdit: () -> Unit = {},
    val openSite: () -> Unit = {},
    val setRating: (ContentRating?) -> Unit = {},
    val setAlreadyRead: (Boolean) -> Unit = {},
    val markFinished: () -> Unit = {},
    val markNotStarted: () -> Unit = {},
    val fixText: () -> Unit = {},
    val saveAsFile: () -> Unit = {},
    val sharePicture: () -> Unit = {},
    val shareLink: () -> Unit = {},
    val removeFromLibrary: () -> Unit = {},
    val deleteBook: () -> Unit = {},
    val saveDetails: (BookDetails) -> Unit = {},
    val resetDetails: () -> Unit = {},
    val pickCover: () -> Unit = {},
    val saveNotes: (String) -> Unit = {}
)
