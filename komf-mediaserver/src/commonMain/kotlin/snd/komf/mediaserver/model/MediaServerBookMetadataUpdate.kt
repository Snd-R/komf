package snd.komf.mediaserver.model

import kotlinx.datetime.LocalDate
import snd.komf.model.WebLink

data class MediaServerBookMetadataUpdate(
    val title: String? = null,
    val summary: String? = null,
    val number: String? = null,
    val numberSort: Double? = null,
    val releaseDate: LocalDate? = null,
    val authors: List<MediaServerAuthor>? = null,
    val tags: List<String>? = null,
    val characters: List<String>? = null,
    val teams: List<String>? = null,
    val locations: List<String>? = null,
    val publishers: List<String>? = null,
    val isbn: String? = null,
    val links: Collection<WebLink>? = null,

    val titleLock: Boolean? = null,
    val summaryLock: Boolean? = null,
    val numberLock: Boolean? = null,
    val numberSortLock: Boolean? = null,
    val releaseDateLock: Boolean? = null,
    val authorsLock: Boolean? = null,
    val tagsLock: Boolean? = null,
    val isbnLock: Boolean? = null,
    val linksLock: Boolean? = null,

    // lock the fields that are updated (when the media server supports it)
    val lockFields: Boolean = false,
)
