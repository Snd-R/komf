package snd.komf.mediaserver.metadata

import io.github.oshai.kotlinlogging.KotlinLogging
import snd.komf.comicinfo.ComicInfoWriter
import snd.komf.mediaserver.MediaServerClient
import snd.komf.mediaserver.match.repository.BookThumbnailsRepository
import snd.komf.mediaserver.match.repository.SeriesThumbnailsRepository
import snd.komf.mediaserver.model.MediaServerBook
import snd.komf.mediaserver.model.MediaServerBookMetadata
import snd.komf.mediaserver.model.MediaServerSeriesMetadata
import snd.komf.mediaserver.model.MediaServerBookId
import snd.komf.mediaserver.model.MediaServerLibraryId
import snd.komf.mediaserver.model.MediaServerSeries
import snd.komf.mediaserver.model.MediaServerSeriesId
import snd.komf.mediaserver.model.MediaServerThumbnailId
import snd.komf.mediaserver.model.SeriesAndBookMetadata
import snd.komf.model.BookMetadata
import snd.komf.model.Image
import snd.komf.model.SeriesMetadata
import snd.komf.model.UpdateMode
import snd.komf.util.BookNameParser
import snd.komf.util.caseInsensitiveNatSortComparator
import kotlin.math.floor

private val logger = KotlinLogging.logger {}

class MetadataUpdater(
    private val mediaServerClient: MediaServerClient,
    private val seriesThumbnailsRepository: SeriesThumbnailsRepository,
    private val bookThumbnailsRepository: BookThumbnailsRepository,
    private val metadataUpdateMapper: MetadataMapper,
    private val postProcessor: MetadataPostProcessor,
    private val comicInfoWriter: ComicInfoWriter,

    private val updateModes: Set<UpdateMode>,
    private val overrideExistingCovers: Boolean,
    private val uploadBookCovers: Boolean,
    private val uploadSeriesCovers: Boolean,
    private val lockCovers: Boolean,
    lockFields: Boolean,
    private val seriesPeopleFromBooks: Boolean,
    private val updateCredits: Boolean,
) {
    // komf locks the fields it updates, so the locks of an earlier run must not stop the next update
    private val lockUpdatedFields = lockFields && mediaServerClient.supportsFieldLocks
    private val requireMetadataRefresh = setOf(UpdateMode.COMIC_INFO)
    private val natSortComparator: Comparator<String> = caseInsensitiveNatSortComparator()

    suspend fun updateMetadata(series: MediaServerSeries, metadata: SeriesAndBookMetadata) {
        val processedMetadata = postProcessor.process(metadata)
        val seriesMetadata = processedMetadata.seriesMetadata.let {
            if (seriesPeopleFromBooks && mediaServerClient.needsSeriesPeopleFromBooks) it.withBookMetadata(processedMetadata.bookMetadata) else it
        }
        updateSeriesMetadata(series, seriesMetadata)
        // the series gets the credits of the books through seriesPeopleFromBooks, the books only with updateCredits
        val booksMetadata = if (updateCredits) processedMetadata else processedMetadata.withoutBookCredits()
        updateBookMetadata(unprocessedMetadata = metadata, processedMetadata = booksMetadata)

        if (updateModes.any { it in requireMetadataRefresh })
            mediaServerClient.refreshMetadata(series.libraryId, series.id)
    }

    private fun MediaServerSeriesMetadata.withoutLocks() = copy(
        statusLock = false, titleLock = false, titleSortLock = false, alternativeTitlesLock = false,
        summaryLock = false, readingDirectionLock = false, publisherLock = false, ageRatingLock = false,
        languageLock = false, genresLock = false, tagsLock = false, totalBookCountLock = false,
        authorsLock = false, releaseYearLock = false, linksLock = false,
    )

    private fun MediaServerBookMetadata.withoutLocks() = copy(
        titleLock = false, summaryLock = false, numberLock = false, numberSortLock = false,
        releaseDateLock = false, authorsLock = false, tagsLock = false, isbnLock = false, linksLock = false,
    )

    // the characters, teams, locations and objects of the books can be switched off with the updateCredits setting
    private fun SeriesAndBookMetadata.withoutBookCredits() = copy(
        bookMetadata = bookMetadata.mapValues { (_, book) ->
            book?.copy(characters = emptySet(), teams = emptySet(), locations = emptySet(), objects = emptySet())
        },
    )

    // The metadata of the books is added to the series only for the series update: the people, characters,
    // teams and locations that the provider doesn't have for the series (most frequent first) and the tags of the
    // books. The books keep the series metadata without it, so that a book without authors doesn't get the
    // authors of all other books
    private fun SeriesMetadata.withBookMetadata(books: Map<MediaServerBook, BookMetadata?>): SeriesMetadata {
        val bookMetadata = books.values.filterNotNull()

        fun <T> List<T>.mostFrequentFirst(name: (T) -> String): List<T> = groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<T, Int>> { it.value }.thenBy { name(it.key) })
            .map { it.key }

        return copy(
            authors = authors.ifEmpty { bookMetadata.flatMap { it.authors }.mostFrequentFirst { it.name } },
            characters = characters.ifEmpty { bookMetadata.flatMap { it.characters }.mostFrequentFirst { it } },
            teams = teams.ifEmpty { bookMetadata.flatMap { it.teams }.mostFrequentFirst { it } },
            locations = locations.ifEmpty { bookMetadata.flatMap { it.locations }.mostFrequentFirst { it } },
            tags = (tags + bookMetadata.flatMap { it.tags + it.objects }.mostFrequentFirst { it }).distinct(),
        )
    }

    suspend fun resetLibraryMetadata(libraryId: MediaServerLibraryId, removeComicInfo: Boolean) {
        var pageNumber = 1
        do {
            val page = mediaServerClient.getSeries(libraryId, pageNumber)
            page.content.forEach { resetSeriesMetadata(it, removeComicInfo) }
            pageNumber++
        } while (page.pageNumber != page.totalPages && page.content.isNotEmpty())
    }

    suspend fun resetSeriesMetadata(seriesId: MediaServerSeriesId, removeComicInfo: Boolean) {
        val series = mediaServerClient.getSeries(seriesId)
        resetSeriesMetadata(series, removeComicInfo)
    }

    private suspend fun updateSeriesMetadata(series: MediaServerSeries, metadata: SeriesMetadata) {
        updateModes.forEach {
            when (it) {
                UpdateMode.API -> {
                    logger.info { "updating series ${series.name}" }
                    val currentMetadata = if (lockUpdatedFields) series.metadata.withoutLocks() else series.metadata
                    val metadataUpdate = metadataUpdateMapper.toSeriesMetadataUpdate(metadata, currentMetadata)
                        .copy(lockFields = lockUpdatedFields)
                    mediaServerClient.updateSeriesMetadata(series.id, metadataUpdate)
                }

                UpdateMode.COMIC_INFO -> {}
            }
        }

        val newThumbnail = if (uploadSeriesCovers) metadata.thumbnail else null
        val thumbnailId = replaceSeriesThumbnail(series.id, newThumbnail)

        if (thumbnailId == null) {
            seriesThumbnailsRepository.delete(series.id)
        } else {
            seriesThumbnailsRepository.save(
                seriesId = series.id,
                thumbnailId = thumbnailId,
            )
        }
    }

    private suspend fun updateBookMetadata(
        unprocessedMetadata: SeriesAndBookMetadata,
        processedMetadata: SeriesAndBookMetadata
    ) {
        val bookIdToWriteSeriesMetadata = bookToWriteSeriesMetadata(unprocessedMetadata.bookMetadata)

        processedMetadata.bookMetadata.forEach { (book, metadata) ->
            updateBookMetadata(
                book,
                metadata,
                processedMetadata.seriesMetadata,
                book.id == bookIdToWriteSeriesMetadata
            )
        }
    }

    private suspend fun updateBookMetadata(
        book: MediaServerBook,
        metadata: BookMetadata?,
        seriesMeta: SeriesMetadata,
        writeSeriesMetadata: Boolean
    ) {
        logger.info { "updating book ${book.name}" }
        updateModes.forEach { mode ->
            when (mode) {
                UpdateMode.API -> {
                    val currentBook = if (lockUpdatedFields) book.copy(metadata = book.metadata.withoutLocks()) else book
                    metadataUpdateMapper.toBookMetadataUpdate(metadata, seriesMeta, currentBook)
                        .let { mediaServerClient.updateBookMetadata(book.id, it.copy(lockFields = lockUpdatedFields)) }
                }


                UpdateMode.COMIC_INFO -> {
                    if (book.deleted) return@forEach

                    val comicInfo =
                        if (writeSeriesMetadata) metadataUpdateMapper.toSeriesComicInfo(seriesMeta, metadata)
                        else metadataUpdateMapper.toComicInfo(metadata, seriesMeta)

                    comicInfo?.let { comicInfoWriter.writeMetadata(book.url, it) }
                }
            }
        }

        val newThumbnail = if (uploadBookCovers) metadata?.thumbnail else null
        val thumbnailId = replaceBookThumbnail(book.id, newThumbnail)

        if (thumbnailId == null) {
            bookThumbnailsRepository.delete(book.id)
        } else {
            bookThumbnailsRepository.save(
                seriesId = book.seriesId,
                bookId = book.id,
                thumbnailId = thumbnailId,
            )
        }
    }

    private suspend fun replaceBookThumbnail(bookId: MediaServerBookId, thumbnail: Image?): MediaServerThumbnailId? {
        val existingMatch = bookThumbnailsRepository.findFor(bookId)
        val thumbnails = mediaServerClient.getBookThumbnails(bookId)

        val selectThumbnail = overrideExistingCovers ||
                thumbnails.all { it.type == "GENERATED" || it.id == existingMatch?.thumbnailId }

        val uploadedThumbnail = thumbnail?.let {
            mediaServerClient.uploadBookThumbnail(
                bookId = bookId,
                thumbnail = thumbnail,
                selected = selectThumbnail
            )
        }

        existingMatch?.thumbnailId?.let { thumb ->
            if (thumbnails.any { it.id == thumb }) {
                mediaServerClient.deleteBookThumbnail(bookId, thumb)
            }
        }

        return uploadedThumbnail?.id
    }

    private suspend fun replaceSeriesThumbnail(
        seriesId: MediaServerSeriesId,
        thumbnail: Image?
    ): MediaServerThumbnailId? {
        val matchedSeries = seriesThumbnailsRepository.findFor(seriesId)
        val thumbnails = mediaServerClient.getSeriesThumbnails(seriesId)

        val selectThumbnail = overrideExistingCovers || thumbnails.isEmpty()

        val uploadedThumbnail = thumbnail?.let {
            mediaServerClient.uploadSeriesThumbnail(
                seriesId = seriesId,
                thumbnail = thumbnail,
                selected = selectThumbnail,
                lock = lockCovers,
            )
        }

        matchedSeries?.thumbnailId?.let { thumb ->
            if (thumbnails.any { it.id == thumb }) {
                mediaServerClient.deleteSeriesThumbnail(seriesId, thumb)
            }
        }

        return uploadedThumbnail?.id
    }

    private suspend fun resetSeriesMetadata(series: MediaServerSeries, removeComicInfo: Boolean) {
        mediaServerClient.resetSeriesMetadata(series.id, series.name)

        mediaServerClient.getBooks(series.id)
            .sortedWith(compareBy(natSortComparator) { it.name })
            .forEachIndexed { index, book ->
                if (removeComicInfo) comicInfoWriter.removeComicInfo(book.url)
                resetBookMetadata(book, index + 1)
            }

        replaceSeriesThumbnail(series.id, null)
        seriesThumbnailsRepository.delete(series.id)
    }

    private suspend fun resetBookMetadata(book: MediaServerBook, sortNumber: Int?) {
        mediaServerClient.resetBookMetadata(book.id, book.name, sortNumber)

        replaceBookThumbnail(book.id, null)
        bookThumbnailsRepository.delete(book.id)
    }

    private fun bookToWriteSeriesMetadata(bookMetadata: Map<MediaServerBook, BookMetadata?>): MediaServerBookId? {
        if (updateModes.none { it == UpdateMode.COMIC_INFO }) return null

        val books = bookMetadata.keys.sortedWith(compareBy(natSortComparator) { it.name })
        val firstBook = books.asSequence()
            .mapNotNull { book -> BookNameParser.getVolumes(book.name)?.let { book to it } }
            .map { (book, range) -> book to range.start }
            .filter { (_, number) -> floor(number) == number && number.toInt() == 1 }
            .map { (book, _) -> book }
            .firstOrNull()

        return firstBook?.id
            ?: if (bookMetadata.any { it.value != null }) null
            else books.firstOrNull()?.id
    }
}