package snd.komf.mediaserver.kavita

import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import snd.komf.mediaserver.MediaServerClient
import snd.komf.mediaserver.kavita.model.KavitaAgeRating
import snd.komf.mediaserver.kavita.model.KavitaAgeRating.UNKNOWN
import snd.komf.mediaserver.kavita.model.KavitaAuthor
import snd.komf.mediaserver.kavita.model.KavitaChapter
import snd.komf.mediaserver.kavita.model.KavitaGenre
import snd.komf.mediaserver.kavita.model.KavitaLibrary
import snd.komf.mediaserver.kavita.model.KavitaPublicationStatus
import snd.komf.mediaserver.kavita.model.KavitaSeries
import snd.komf.mediaserver.kavita.model.KavitaSeriesId
import snd.komf.mediaserver.kavita.model.KavitaSeriesMetadata
import snd.komf.mediaserver.kavita.model.KavitaTag
import snd.komf.mediaserver.kavita.model.KavitaVolume
import snd.komf.mediaserver.kavita.model.request.KavitaChapterMetadataUpdateRequest
import snd.komf.mediaserver.kavita.model.request.KavitaSeriesMetadataUpdateRequest
import snd.komf.mediaserver.kavita.model.request.KavitaSeriesUpdateRequest
import snd.komf.mediaserver.kavita.model.toKavitaChapterId
import snd.komf.mediaserver.kavita.model.toKavitaLibraryId
import snd.komf.mediaserver.kavita.model.toKavitaSeriesId
import snd.komf.mediaserver.model.MediaServerAlternativeTitle
import snd.komf.mediaserver.model.MediaServerAuthor
import snd.komf.mediaserver.model.MediaServerBook
import snd.komf.mediaserver.model.MediaServerBookId
import snd.komf.mediaserver.model.MediaServerBookMetadata
import snd.komf.mediaserver.model.MediaServerBookMetadataUpdate
import snd.komf.mediaserver.model.MediaServerBookThumbnail
import snd.komf.mediaserver.model.MediaServerLibrary
import snd.komf.mediaserver.model.MediaServerLibraryId
import snd.komf.mediaserver.model.MediaServerSeries
import snd.komf.mediaserver.model.MediaServerSeriesId
import snd.komf.mediaserver.model.MediaServerSeriesMetadata
import snd.komf.mediaserver.model.MediaServerSeriesMetadataUpdate
import snd.komf.mediaserver.model.MediaServerSeriesThumbnail
import snd.komf.mediaserver.model.MediaServerThumbnailId
import snd.komf.mediaserver.model.Page
import snd.komf.model.AuthorRole
import snd.komf.model.Image
import snd.komf.model.SeriesStatus
import snd.komf.model.WebLink
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension

class KavitaMediaServerClientAdapter(private val kavitaClient: KavitaClient) : MediaServerClient {
    // Kavita only collects the people of the chapters into the series when it scans the series itself
    override val needsSeriesPeopleFromBooks = true
    override val supportsFieldLocks = true

    override suspend fun getSeries(seriesId: MediaServerSeriesId): MediaServerSeries {
        val kavitaSeriesId = seriesId.toKavitaSeriesId()
        val series = kavitaClient.getSeries(kavitaSeriesId)
        val metadata = kavitaClient.getSeriesMetadata(kavitaSeriesId)
        val details = kavitaClient.getSeriesDetails(kavitaSeriesId)
        return series.toMediaServerSeries(metadata, details.totalCount)
    }

    override suspend fun getSeries(libraryId: MediaServerLibraryId, pageNumber: Int): Page<MediaServerSeries> {
        val kavitaLibraryId = libraryId.toKavitaLibraryId()
        val kavitaPage = kavitaClient.getSeries(kavitaLibraryId, pageNumber)
        return Page(
            content = kavitaPage.content.map {
                val metadata = kavitaClient.getSeriesMetadata(it.id)
                val details = kavitaClient.getSeriesDetails(it.id)
                it.toMediaServerSeries(metadata, details.totalCount)
            },
            pageNumber = kavitaPage.currentPage,
            totalElements = kavitaPage.totalItems,
            totalPages = kavitaPage.totalPages
        )
    }

    override suspend fun getSeriesThumbnail(seriesId: MediaServerSeriesId): Image? {
        return runCatching { kavitaClient.getSeriesCover(seriesId.toKavitaSeriesId()) }.getOrNull()
    }

    override suspend fun getSeriesThumbnails(seriesId: MediaServerSeriesId): Collection<MediaServerSeriesThumbnail> {
        return emptyList()
    }

    override suspend fun getBook(bookId: MediaServerBookId): MediaServerBook {
        val chapterId = bookId.toKavitaChapterId()
        val chapter = kavitaClient.getChapter(chapterId)
        val volume = kavitaClient.getVolume(chapter.volumeId)

        return chapter.toMediaServerBook(volume)
    }

    override suspend fun getBooks(seriesId: MediaServerSeriesId): Collection<MediaServerBook> {
        return kavitaClient.getVolumes(seriesId.toKavitaSeriesId())
            .flatMap { volume -> volume.chapters.map { it.toMediaServerBook(volume) } }
    }

    override suspend fun getBookThumbnails(bookId: MediaServerBookId): Collection<MediaServerBookThumbnail> {
        return emptyList()
    }

    override suspend fun getBookThumbnail(bookId: MediaServerBookId): Image? {
        return runCatching { kavitaClient.getChapterCover(bookId.toKavitaChapterId()) }.getOrNull()
    }

    override suspend fun getLibrary(libraryId: MediaServerLibraryId): MediaServerLibrary {
        return kavitaClient.getLibraries().first { it.id == libraryId.toKavitaLibraryId() }
            .toMediaServerLibrary()
    }

    override suspend fun getLibraries(): List<MediaServerLibrary> {
        return kavitaClient.getLibraries().map { it.toMediaServerLibrary() }
    }

    override suspend fun updateSeriesMetadata(
        seriesId: MediaServerSeriesId,
        metadata: MediaServerSeriesMetadataUpdate
    ) {
        val localizedName = metadata.alternativeTitles?.find { it.language != null }
        if (metadata.titleSort != null || localizedName != null) {
            val series = kavitaClient.getSeries(seriesId.toKavitaSeriesId())
            if (metadata.lockFields && (series.sortNameLocked || series.localizedNameLocked)) {
                kavitaClient.updateSeries(series.toKavitaTitleUnlockRequest())
            }
            kavitaClient.updateSeries(
                series.toKavitaTitleUpdate(
                    metadata.titleSort?.name,
                    localizedName?.name,
                    metadata.lockFields
                )
            )
        }

        val oldMetadata = kavitaClient.getSeriesMetadata(seriesId.toKavitaSeriesId())
        if (metadata.lockFields && oldMetadata.hasUpdateLocks()) {
            kavitaClient.updateSeriesMetadata(KavitaSeriesMetadataUpdateRequest(oldMetadata.withUpdateLocksRemoved()))
        }
        kavitaClient.updateSeriesMetadata(metadata.toKavitaSeriesMetadataUpdate(oldMetadata))
    }

    override suspend fun deleteSeriesThumbnail(seriesId: MediaServerSeriesId, thumbnailId: MediaServerThumbnailId) {
        val series = kavitaClient.getSeries(seriesId.toKavitaSeriesId())
        kavitaClient.updateSeries(series.toKavitaCoverResetRequest())
    }

    override suspend fun updateBookMetadata(bookId: MediaServerBookId, metadata: MediaServerBookMetadataUpdate) {
        val currentChapter = kavitaClient.getChapter(bookId.toKavitaChapterId())
        if (metadata.lockFields && currentChapter.hasUpdateLocks()) {
            val unlockRequest = MediaServerBookMetadataUpdate().toKavitaChapterMetadataUpdate(currentChapter)
            kavitaClient.updateChapterMetadata(unlockRequest.withUpdateLocksRemoved())
        }
        val request = metadata.toKavitaChapterMetadataUpdate(currentChapter)
        kavitaClient.updateChapterMetadata(request)
    }

    override suspend fun deleteBookThumbnail(bookId: MediaServerBookId, thumbnailId: MediaServerThumbnailId) {}

    override suspend fun resetBookMetadata(bookId: MediaServerBookId, bookName: String, bookNumber: Int?) {
        kavitaClient.resetChapterLock(bookId.toKavitaChapterId())
    }

    override suspend fun resetSeriesMetadata(seriesId: MediaServerSeriesId, seriesName: String) {
        val series = kavitaClient.getSeries(seriesId.toKavitaSeriesId())
        kavitaClient.updateSeries(series.toKavitaCoverResetRequest())
        kavitaClient.updateSeriesMetadata(kavitaSeriesResetRequest(seriesId.toKavitaSeriesId()))
    }

    override suspend fun uploadSeriesThumbnail(
        seriesId: MediaServerSeriesId,
        thumbnail: Image,
        selected: Boolean,
        lock: Boolean
    ): MediaServerSeriesThumbnail? {
        kavitaClient.uploadSeriesCover(seriesId.toKavitaSeriesId(), thumbnail, lock)
        return null
    }

    override suspend fun uploadBookThumbnail(
        bookId: MediaServerBookId,
        thumbnail: Image,
        selected: Boolean,
        lock: Boolean
    ): MediaServerBookThumbnail? {
        val chapterId = bookId.toKavitaChapterId()
        val chapter = kavitaClient.getChapter(chapterId)

        // a comic issue is a chapter and many issues share one volume, so the cover has to go to the chapter
        kavitaClient.uploadChapterCover(chapterId, thumbnail, lock)

        // a volume with a single chapter (manga volume) shows that chapter's cover, keep updating it as before
        val volume = kavitaClient.getVolume(chapter.volumeId)
        if (volume.chapters.size == 1) kavitaClient.uploadVolumeCover(chapter.volumeId, thumbnail, lock)
        return null
    }

    override suspend fun refreshMetadata(libraryId: MediaServerLibraryId, seriesId: MediaServerSeriesId) {
        kavitaClient.scanLibrary(libraryId.toKavitaLibraryId())
        kavitaClient.scanSeries(libraryId.toKavitaLibraryId(), seriesId.toKavitaSeriesId())
    }
}


private fun KavitaSeries.toMediaServerSeries(metadata: KavitaSeriesMetadata, bookCount: Int): MediaServerSeries {
    return MediaServerSeries(
        id = MediaServerSeriesId(id.value.toString()),
        libraryId = MediaServerLibraryId(libraryId.toString()),
        name = originalName,
        booksCount = bookCount,
        metadata = metadata.toMediaServerSeriesMetadata(this),
        url = folderPath,
        deleted = false,
    )
}

private fun KavitaChapter.toMediaServerBook(volume: KavitaVolume): MediaServerBook {
    val filePath = Path.of(files.first().filePath)
    val fileName = filePath.fileName.nameWithoutExtension

    return MediaServerBook(
        id = MediaServerBookId(id.value.toString()),
        seriesId = MediaServerSeriesId(volume.seriesId.toString()),
        libraryId = null,
        seriesTitle = title,
        name = fileName,
        url = filePath.toString(),
        number = number?.toIntOrNull() ?: 0,
        oneshot = false,
        metadata = toMediaServerBookMetadata(),
        deleted = false,
    )
}

private fun KavitaChapter.toMediaServerBookMetadata(): MediaServerBookMetadata {
    val authors = writers.map { MediaServerAuthor(it.name, AuthorRole.WRITER.name) } +
            coverArtists.map { MediaServerAuthor(it.name, AuthorRole.COVER.name) } +
            pencillers.map { MediaServerAuthor(it.name, AuthorRole.PENCILLER.name) } +
            letterers.map { MediaServerAuthor(it.name, AuthorRole.LETTERER.name) } +
            inkers.map { MediaServerAuthor(it.name, AuthorRole.INKER.name) } +
            colorists.map { MediaServerAuthor(it.name, AuthorRole.COLORIST.name) } +
            editors.map { MediaServerAuthor(it.name, AuthorRole.EDITOR.name) } +
            translators.map { MediaServerAuthor(it.name, AuthorRole.TRANSLATOR.name) }
    val authorsLock = sequenceOf(
        writerLocked,
        coverArtistLocked,
        pencillerLocked,
        lettererLocked,
        inkerLocked,
        coloristLocked,
        editorLocked,
        translatorLocked
    ).any { it } //TODO per role locks?

    return MediaServerBookMetadata(
        title = title,
        summary = summary?.ifBlank { null },
        number = number ?: "0",
        numberSort = number,
        releaseDate = releaseDate.date,
        authors = authors,
        tags = tags.map { it.title },
        isbn = isbn.ifBlank { null },
        links = emptyList(),

        titleLock = false,
        summaryLock = summaryLocked,
        numberLock = false,
        numberSortLock = false,
        releaseDateLock = false,
        authorsLock = authorsLock,
        tagsLock = tagsLocked,
        isbnLock = false,
        linksLock = false,
    )
}

private fun KavitaLibrary.toMediaServerLibrary() = MediaServerLibrary(
    id = MediaServerLibraryId(id.value.toString()),
    name = name,
    roots = folders
)

private fun KavitaSeriesMetadata.toMediaServerSeriesMetadata(series: KavitaSeries): MediaServerSeriesMetadata {
    val status = when (publicationStatus) {
        KavitaPublicationStatus.ONGOING -> SeriesStatus.ONGOING
        KavitaPublicationStatus.HIATUS -> SeriesStatus.HIATUS
        KavitaPublicationStatus.COMPLETED -> SeriesStatus.COMPLETED
        KavitaPublicationStatus.CANCELLED -> SeriesStatus.ABANDONED
        KavitaPublicationStatus.ENDED -> SeriesStatus.ENDED
    }
    val authors = writers.map { MediaServerAuthor(it.name, AuthorRole.WRITER.name) } +
            coverArtists.map { MediaServerAuthor(it.name, AuthorRole.COVER.name) } +
            pencillers.map { MediaServerAuthor(it.name, AuthorRole.PENCILLER.name) } +
            letterers.map { MediaServerAuthor(it.name, AuthorRole.LETTERER.name) } +
            inkers.map { MediaServerAuthor(it.name, AuthorRole.INKER.name) } +
            colorists.map { MediaServerAuthor(it.name, AuthorRole.COLORIST.name) } +
            editors.map { MediaServerAuthor(it.name, AuthorRole.EDITOR.name) } +
            translators.map { MediaServerAuthor(it.name, AuthorRole.TRANSLATOR.name) }

    val authorsLock = sequenceOf(
        writerLocked,
        coverArtistLocked,
        pencillerLocked,
        lettererLocked,
        inkerLocked,
        coloristLocked,
        editorLocked,
        translatorLocked
    ).any { it } //TODO per role locks?

    return MediaServerSeriesMetadata(
        status = status,
        title = series.name,
        titleSort = series.sortName,
        alternativeTitles = series.localizedName?.takeIf { it.isNotBlank() }
            ?.let { listOf(MediaServerAlternativeTitle("Localized", it)) }
            ?: emptyList(),
        summary = summary ?: "",
        readingDirection = null,
        publisher = null,
        alternativePublishers = publishers.map { it.name }.toSet(),
        ageRating = ageRating.ageRating,
        language = language,
        genres = genres.map { it.title },
        tags = tags.map { it.title },
        totalBookCount = if (totalCount == 0) null else totalCount,
        authors = authors,
        releaseYear = releaseYear,
        links = webLinks?.split(",")?.map { WebLink(it, it) } ?: emptyList(),

        statusLock = publicationStatusLocked,
        titleLock = false,
        titleSortLock = series.sortNameLocked,
        summaryLock = summaryLocked,
        readingDirectionLock = false,
        publisherLock = publisherLocked,
        ageRatingLock = ageRatingLocked,
        languageLock = languageLocked,
        genresLock = genresLocked,
        tagsLock = tagsLocked,
        totalBookCountLock = false,
        authorsLock = authorsLock,
        releaseYearLock = releaseYearLocked,
        alternativeTitlesLock = series.localizedNameLocked,
        linksLock = false,
    )
}

private fun MediaServerSeriesMetadataUpdate.toKavitaSeriesMetadataUpdate(currentMetadata: KavitaSeriesMetadata): KavitaSeriesMetadataUpdateRequest {
    val status = when (status) {
        SeriesStatus.ENDED -> KavitaPublicationStatus.ENDED
        SeriesStatus.ONGOING -> KavitaPublicationStatus.ONGOING
        SeriesStatus.ABANDONED -> KavitaPublicationStatus.CANCELLED
        SeriesStatus.HIATUS -> KavitaPublicationStatus.HIATUS
        SeriesStatus.COMPLETED -> KavitaPublicationStatus.COMPLETED
        null -> null
    }
    val publishers =
        if (publisher == null && alternativePublishers == null) currentMetadata.publishers
        else ((alternativePublishers ?: emptyList()) + listOfNotNull(publisher))
            .map { KavitaAuthor(id = 0, name = it) }.toSet()

    val authors = authors?.groupBy { it.role.lowercase() }
    val ageRating = ageRating
        ?.let { metadataRating ->
            KavitaAgeRating.entries
                .filter { it.ageRating != null }
                .sortedBy { it.ageRating }
                .firstOrNull { it.ageRating == it.ageRating!!.coerceAtLeast(metadataRating) }
                ?: KavitaAgeRating.ADULTS_ONLY
        }

    fun hasRole(role: AuthorRole) = authors?.get(role.name.lowercase())?.isNotEmpty() == true
    fun lock(updated: Boolean, current: Boolean) = if (lockFields) updated || current else current

    val metadata = KavitaSeriesMetadata(
        publicationStatus = status ?: currentMetadata.publicationStatus,
        summary = summary ?: currentMetadata.summary,
        publishers = publishers,
        genres = genres?.let { deduplicate(it) }?.map { KavitaGenre(id = 0, title = it) }?.toSet()
            ?: currentMetadata.genres,
        tags = tags?.let { deduplicate(it) }?.map { KavitaTag(id = 0, title = it) }?.toSet() ?: currentMetadata.tags,
        writers = authors
            ?.get(AuthorRole.WRITER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentMetadata.writers } ?: currentMetadata.writers,
        coverArtists = authors
            ?.get(AuthorRole.COVER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentMetadata.coverArtists } ?: currentMetadata.coverArtists,
        pencillers = authors
            ?.get(AuthorRole.PENCILLER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentMetadata.pencillers } ?: currentMetadata.pencillers,
        inkers = authors
            ?.get(AuthorRole.INKER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentMetadata.inkers } ?: currentMetadata.inkers,
        colorists = authors
            ?.get(AuthorRole.COLORIST.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentMetadata.colorists } ?: currentMetadata.colorists,
        letterers = authors
            ?.get(AuthorRole.LETTERER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentMetadata.letterers } ?: currentMetadata.letterers,
        editors = authors
            ?.get(AuthorRole.EDITOR.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet() ?: currentMetadata.editors,
        translators = authors
            ?.get(AuthorRole.TRANSLATOR.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet() ?: currentMetadata.translators,
        ageRating = ageRating ?: currentMetadata.ageRating,
        language = language ?: currentMetadata.language,
        releaseYear = releaseYear ?: currentMetadata.releaseYear,
        webLinks = links?.joinToString(separator = ",") { it.url } ?: currentMetadata.webLinks,
        id = currentMetadata.id,
        seriesId = currentMetadata.seriesId,
        characters = characters?.let { deduplicate(it) }?.map { KavitaAuthor(id = 0, name = it) }?.toSet()
            ?.ifEmpty { currentMetadata.characters } ?: currentMetadata.characters,
        imprints = currentMetadata.imprints,
        teams = teams?.let { deduplicate(it) }?.map { KavitaAuthor(id = 0, name = it) }?.toSet()
            ?.ifEmpty { currentMetadata.teams } ?: currentMetadata.teams,
        locations = locations?.let { deduplicate(it) }?.map { KavitaAuthor(id = 0, name = it) }?.toSet()
            ?.ifEmpty { currentMetadata.locations } ?: currentMetadata.locations,
        maxCount = currentMetadata.maxCount,
        totalCount = currentMetadata.totalCount,
        languageLocked = lock(language != null, currentMetadata.languageLocked),
        summaryLocked = lock(summary != null, currentMetadata.summaryLocked),
        ageRatingLocked = lock(ageRating != null, currentMetadata.ageRatingLocked),
        publicationStatusLocked = lock(status != null, currentMetadata.publicationStatusLocked),
        genresLocked = lock(genres != null, currentMetadata.genresLocked),
        tagsLocked = lock(tags != null, currentMetadata.tagsLocked),
        writerLocked = lock(hasRole(AuthorRole.WRITER), currentMetadata.writerLocked),
        characterLocked = lock(!characters.isNullOrEmpty(), currentMetadata.characterLocked),
        coloristLocked = lock(hasRole(AuthorRole.COLORIST), currentMetadata.coloristLocked),
        editorLocked = lock(hasRole(AuthorRole.EDITOR), currentMetadata.editorLocked),
        inkerLocked = lock(hasRole(AuthorRole.INKER), currentMetadata.inkerLocked),
        imprintLocked = currentMetadata.imprintLocked,
        lettererLocked = lock(hasRole(AuthorRole.LETTERER), currentMetadata.lettererLocked),
        pencillerLocked = lock(hasRole(AuthorRole.PENCILLER), currentMetadata.pencillerLocked),
        publisherLocked = lock(publisher != null || alternativePublishers != null, currentMetadata.publisherLocked),
        translatorLocked = lock(hasRole(AuthorRole.TRANSLATOR), currentMetadata.translatorLocked),
        teamLocked = lock(!teams.isNullOrEmpty(), currentMetadata.teamLocked),
        locationLocked = lock(!locations.isNullOrEmpty(), currentMetadata.locationLocked),
        coverArtistLocked = lock(hasRole(AuthorRole.COVER), currentMetadata.coverArtistLocked),
        releaseYearLocked = lock(releaseYear != null, currentMetadata.releaseYearLocked)
    )
    return KavitaSeriesMetadataUpdateRequest(metadata)
}

private val normalizeRegex = "[^\\p{L}0-9+!]".toRegex()
private fun deduplicate(values: Collection<String>) = values
    .map { normalizeRegex.replace(it, "").trim().lowercase() to it }
    .distinctBy { (normalized, _) -> normalized }
    .map { (_, value) -> value }

private fun kavitaSeriesResetRequest(seriesId: KavitaSeriesId): KavitaSeriesMetadataUpdateRequest {
    val metadata = KavitaSeriesMetadata(
        id = 0,
        seriesId = seriesId,
        summary = "",
        genres = emptySet(),
        tags = emptySet(),
        writers = emptySet(),
        coverArtists = emptySet(),
        publishers = emptySet(),
        characters = emptySet(),
        pencillers = emptySet(),
        inkers = emptySet(),
        imprints = emptySet(),
        colorists = emptySet(),
        letterers = emptySet(),
        editors = emptySet(),
        translators = emptySet(),
        teams = emptySet(),
        locations = emptySet(),
        ageRating = UNKNOWN,
        releaseYear = 0,
        language = "",
        maxCount = 0,
        totalCount = 0,
        publicationStatus = KavitaPublicationStatus.ONGOING,
        webLinks = "",

        languageLocked = false,
        summaryLocked = false,
        ageRatingLocked = false,
        publicationStatusLocked = false,
        genresLocked = false,
        tagsLocked = false,
        writerLocked = false,
        characterLocked = false,
        coloristLocked = false,
        editorLocked = false,
        inkerLocked = false,
        imprintLocked = false,
        lettererLocked = false,
        pencillerLocked = false,
        publisherLocked = false,
        translatorLocked = false,
        teamLocked = false,
        locationLocked = false,
        coverArtistLocked = false,
        releaseYearLocked = false,
    )
    return KavitaSeriesMetadataUpdateRequest(metadata)
}

private fun KavitaSeries.toKavitaTitleUpdate(newSortName: String?, newLocalizedName: String?, lockFields: Boolean) =
    KavitaSeriesUpdateRequest(
        id = id,
        sortName = newSortName?.trim() ?: sortName,
        localizedName = newLocalizedName?.trim() ?: localizedName,
        sortNameLocked = if (lockFields) newSortName != null || sortNameLocked else sortNameLocked,
        localizedNameLocked = if (lockFields) newLocalizedName != null || localizedNameLocked else localizedNameLocked,

        coverImageLocked = coverImageLocked
    ).withCurrentExternalIds(this)

private fun KavitaSeries.toKavitaTitleUnlockRequest() =
    KavitaSeriesUpdateRequest(
        id = id,
        sortName = sortName,
        localizedName = localizedName,
        sortNameLocked = false,
        localizedNameLocked = false,

        coverImageLocked = coverImageLocked
    ).withCurrentExternalIds(this)

private fun KavitaSeries.toKavitaCoverResetRequest() = KavitaSeriesUpdateRequest(
    id = id,
    localizedName = localizedName,
    sortName = sortName,
    sortNameLocked = false,
    localizedNameLocked = false,

    coverImageLocked = false
).withCurrentExternalIds(this)

private fun MediaServerBookMetadataUpdate.toKavitaChapterMetadataUpdate(currentChapter: KavitaChapter): KavitaChapterMetadataUpdateRequest {
    val authors = authors?.groupBy { it.role.lowercase() }
    fun hasRole(role: AuthorRole) = authors?.get(role.name.lowercase())?.isNotEmpty() == true
    fun lock(updated: Boolean, current: Boolean) = if (lockFields) updated || current else current

    return KavitaChapterMetadataUpdateRequest(
        id = currentChapter.id,
        summary = summary ?: currentChapter.summary,
        genres = currentChapter.genres,
        tags = tags?.let { deduplicate(it) }?.map { KavitaTag(id = 0, title = it) } ?: currentChapter.tags,
        ageRating = currentChapter.ageRating,
        language = currentChapter.language,
        weblinks = links?.joinToString(",") { it.url } ?: currentChapter.webLinks,
        isbn = isbn ?: currentChapter.isbn,
        releaseDate = releaseDate?.atTime(LocalTime(0, 0, 0)) ?: currentChapter.releaseDate,
        titleName = title ?: currentChapter.titleName,
        sortOrder = numberSort ?: currentChapter.sortOrder,
        writers = authors
            ?.get(AuthorRole.WRITER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentChapter.writers } ?: currentChapter.writers,
        coverArtists = authors
            ?.get(AuthorRole.COVER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentChapter.coverArtists } ?: currentChapter.coverArtists,
        pencillers = authors
            ?.get(AuthorRole.PENCILLER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentChapter.pencillers } ?: currentChapter.pencillers,
        inkers = authors
            ?.get(AuthorRole.INKER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentChapter.inkers } ?: currentChapter.inkers,
        colorists = authors
            ?.get(AuthorRole.COLORIST.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentChapter.colorists } ?: currentChapter.colorists,
        letterers = authors
            ?.get(AuthorRole.LETTERER.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentChapter.letterers } ?: currentChapter.letterers,
        editors = authors
            ?.get(AuthorRole.EDITOR.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentChapter.editors } ?: currentChapter.editors,
        translators = authors
            ?.get(AuthorRole.TRANSLATOR.name.lowercase())
            ?.map { KavitaAuthor(id = 0, name = it.name) }?.toSet()
            ?.ifEmpty { currentChapter.translators } ?: currentChapter.translators,
        imprints = currentChapter.imprints,
        publishers = publishers?.let { deduplicate(it) }?.map { KavitaAuthor(id = 0, name = it) }?.toSet()
            ?.ifEmpty { currentChapter.publishers } ?: currentChapter.publishers,
        characters = characters?.let { deduplicate(it) }?.map { KavitaAuthor(id = 0, name = it) }?.toSet()
            ?.ifEmpty { currentChapter.characters } ?: currentChapter.characters,
        teams = teams?.let { deduplicate(it) }?.map { KavitaAuthor(id = 0, name = it) }?.toSet()
            ?.ifEmpty { currentChapter.teams } ?: currentChapter.teams,
        locations = locations?.let { deduplicate(it) }?.map { KavitaAuthor(id = 0, name = it) }?.toSet()
            ?.ifEmpty { currentChapter.locations } ?: currentChapter.locations,
        ageRatingLocked = currentChapter.ageRatingLocked,
        genresLocked = currentChapter.genresLocked,
        tagsLocked = lock(tags != null, currentChapter.tagsLocked),
        writerLocked = lock(hasRole(AuthorRole.WRITER), currentChapter.writerLocked),
        characterLocked = lock(!characters.isNullOrEmpty(), currentChapter.characterLocked),
        coloristLocked = lock(hasRole(AuthorRole.COLORIST), currentChapter.coloristLocked),
        editorLocked = lock(hasRole(AuthorRole.EDITOR), currentChapter.editorLocked),
        inkerLocked = lock(hasRole(AuthorRole.INKER), currentChapter.inkerLocked),
        imprintLocked = currentChapter.imprintLocked,
        lettererLocked = lock(hasRole(AuthorRole.LETTERER), currentChapter.lettererLocked),
        pencillerLocked = lock(hasRole(AuthorRole.PENCILLER), currentChapter.pencillerLocked),
        publisherLocked = lock(!publishers.isNullOrEmpty(), currentChapter.publisherLocked),
        translatorLocked = lock(hasRole(AuthorRole.TRANSLATOR), currentChapter.translatorLocked),
        teamLocked = lock(!teams.isNullOrEmpty(), currentChapter.teamLocked),
        locationLocked = lock(!locations.isNullOrEmpty(), currentChapter.locationLocked),
        coverArtistLocked = lock(hasRole(AuthorRole.COVER), currentChapter.coverArtistLocked),
        languageLocked = currentChapter.languageLocked,
        summaryLocked = lock(summary != null, currentChapter.summaryLocked),
        // Kavita doesn't return these locks, they are only set when the field is updated
        titleNameLocked = lockFields && title != null,
        isbnLocked = lockFields && isbn != null,
        releaseDateLocked = lockFields && releaseDate != null,
        sortOrderLocked = lockFields && numberSort != null,
        aniListId = currentChapter.aniListId,
        malId = currentChapter.malId,
        hardcoverId = currentChapter.hardcoverId,
        metronId = currentChapter.metronId,
        comicVineId = currentChapter.comicVineId,
        mangaBakaId = currentChapter.mangaBakaId,
        cbrId = currentChapter.cbrId,
    )
}

private fun KavitaChapter.hasUpdateLocks() = listOf(
    tagsLocked, summaryLocked, writerLocked, coverArtistLocked, pencillerLocked, inkerLocked, coloristLocked,
    lettererLocked, editorLocked, translatorLocked, publisherLocked, characterLocked, teamLocked, locationLocked
).any { it }

private fun KavitaChapterMetadataUpdateRequest.withUpdateLocksRemoved() = copy(
    tagsLocked = false, summaryLocked = false, writerLocked = false, coverArtistLocked = false,
    pencillerLocked = false, inkerLocked = false, coloristLocked = false, lettererLocked = false,
    editorLocked = false, translatorLocked = false, publisherLocked = false, characterLocked = false,
    teamLocked = false, locationLocked = false,
    titleNameLocked = false, isbnLocked = false, releaseDateLocked = false, sortOrderLocked = false,
)

private fun KavitaSeriesMetadata.hasUpdateLocks() = listOf(
    languageLocked, summaryLocked, ageRatingLocked, publicationStatusLocked, genresLocked, tagsLocked, writerLocked,
    characterLocked, coloristLocked, editorLocked, inkerLocked, lettererLocked, pencillerLocked, publisherLocked,
    translatorLocked, teamLocked, locationLocked, coverArtistLocked, releaseYearLocked
).any { it }

private fun KavitaSeriesMetadata.withUpdateLocksRemoved() = copy(
    languageLocked = false, summaryLocked = false, ageRatingLocked = false, publicationStatusLocked = false,
    genresLocked = false, tagsLocked = false, writerLocked = false, characterLocked = false,
    coloristLocked = false, editorLocked = false, inkerLocked = false, lettererLocked = false,
    pencillerLocked = false, publisherLocked = false, translatorLocked = false, teamLocked = false,
    locationLocked = false, coverArtistLocked = false, releaseYearLocked = false,
)
