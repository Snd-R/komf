package snd.komf.mediaserver.kavita.model.request

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import snd.komf.mediaserver.kavita.model.KavitaSeries
import snd.komf.mediaserver.kavita.model.KavitaSeriesId

@Serializable
data class KavitaSeriesUpdateRequest(
    val id: KavitaSeriesId,
    val localizedName: String? = null,
    val sortName: String,
    val coverImageLocked: Boolean,
    val sortNameLocked: Boolean,
    val localizedNameLocked: Boolean,

    // Kavita's UpdateSeries overwrites all of these from every request: a missing id becomes 0, a missing
    // override is cleared and nameLocked becomes false. They are copied from the current series
    // (see withCurrentExternalIds) so that an update doesn't erase them
    val nameLocked: Boolean = false,
    val aniListId: JsonElement? = null,
    val malId: JsonElement? = null,
    val hardcoverId: JsonElement? = null,
    val metronId: JsonElement? = null,
    val comicVineId: JsonElement? = null,
    val mangaBakaId: JsonElement? = null,
    val mangaBakaEditionId: JsonElement? = null,
    val cbrId: JsonElement? = null,
    val metadataProviderOverride: JsonElement? = null,
) {
    fun withCurrentExternalIds(series: KavitaSeries) = copy(
        nameLocked = series.nameLocked,
        aniListId = series.aniListId,
        malId = series.malId,
        hardcoverId = series.hardcoverId,
        metronId = series.metronId,
        comicVineId = series.comicVineId,
        mangaBakaId = series.mangaBakaId,
        mangaBakaEditionId = series.mangaBakaEditionId,
        cbrId = series.cbrId,
        metadataProviderOverride = series.metadataProviderOverride,
    )
}