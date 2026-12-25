package snd.komf.util

import snd.komf.model.BookRange

object BookNameParser {
    private val volumeRegexes = listOf(
        "(?i)(?:^|,?\\s)\\(?volume\\s(?<volumeStart>[0-9]+)(,?\\s?[0-9]+,)+(?<volumeEnd>\\s?[0-9]+)\\)?".toRegex(),
        "(?i)(?:^|,?\\s)\\(?([vtT]|vols\\.\\s|vol\\.\\s|volume\\s)(?<volumeStart>[0-9]+([.x#][0-9]+)?)(?<volumeEnd>-[0-9]+([.x#][0-9]+)?)?\\)?".toRegex(),
        ".*第(?<volumeStart>\\d+)-?(?<volumeEnd>\\d+)?.*巻".toRegex(),
        ".*年(?:[0-9]+月)?(?:[0-9]+日)?(?<volumeStart>\\d+)-?(?<volumeEnd>\\d+)?号".toRegex(),
    )

    private val chapterRegexes = listOf(
        "(?i)(?:^|\\s?)(c|ch\\.\\s|chapter\\s|ep\\.\\s)(?<start>[0-9]+([.x#][0-9]+)?)(?<end>-[0-9]+([.x#][0-9]+)?)?".toRegex(),
        ".*第(?<start>\\d+(\\.\\d+)?)-?(?<end>\\d+(\\.\\d+)?)?.*話".toRegex(),
    )
    private val bookNumberRegexes = listOf(
        "(?i)(?:\\s|#|no\\.)(?<start>(?:(?<=#)-)?[0-9]+[AB]?([.x#][0-9]+)?)(?<end>-[0-9]+([.x#][0-9]+)?)?(?:\\s+\\(.*\\)\\s*)*$".toRegex(),
        "Issue (?<start>[0-9]+[AB]?([.x#][0-9]+)?)(?<end>-[0-9]+([.x#][0-9]+)?)?".toRegex(),
        "Volume (?<start>[0-9]+[AB]?([.x#][0-9]+)?)(?<end>-[0-9]+([.x#][0-9]+)?)?".toRegex(),
    )
    // non-numeric issue labels such as #X, #½, #14.AU, #15AU, #PR-10, #∞ (only accepted after a '#')
    private val issueLabelRegex =
        "(?i)#(?<label>[0-9]+\\.?\\p{L}{1,6}|\\p{L}{1,4}[-.]?[0-9]+(?:\\.[0-9]+)?|[\\p{L}∞]{1,6}|[0-9]*½)(?:\\s+\\(.*\\)\\s*)*$".toRegex()
    private val extraDataRegex = "\\[(?<extra>.*?)]".toRegex()

    fun getVolumes(name: String): BookRange? {
        val matchedGroups = volumeRegexes.firstNotNullOfOrNull { it.find(name)?.groups }
        val startVolume = matchedGroups?.get("volumeStart")?.value
            ?.replace("[x#]".toRegex(), ".")
            ?.toDoubleOrNull()
        val endVolume = matchedGroups?.get("volumeEnd")?.value
            ?.replace("-", "")
            ?.replace("[x#]".toRegex(), ".")
            ?.toDoubleOrNull()

        return if (startVolume != null && endVolume != null) {
            BookRange(startVolume, endVolume)
        } else if (startVolume != null) {
            BookRange(startVolume, startVolume)
        } else null
    }

    fun getIssueLabel(name: String): String? =
        issueLabelRegex.find(name)?.groups?.get("label")?.value?.let { normalizeIssueLabel(it) }

    fun normalizeIssueLabel(label: String): String = label.trim().lowercase()
        .replace("^½".toRegex(), "0.5")
        .replace("½", ".5")
        .replace("(?<=[0-9])\\.(?=\\p{L})".toRegex(), "")
        .replace("(?<=\\p{L})[-.](?=[0-9])".toRegex(), "")
        .replace(" ", "")
        // 005AU -> 5AU, but 0AU keeps its zero
        .replace("^0+(?=[0-9]+\\p{L})".toRegex(), "")

    private val variantCoverRegex = "^([0-9]+)\\p{L}$".toRegex()

    /** Number of the plain issue for a variant cover such as #1A or #5B, null for anything else */
    fun getVariantCoverNumber(name: String): BookRange? {
        val digits = getIssueLabel(name)?.let { variantCoverRegex.find(it)?.groupValues?.get(1) } ?: return null
        return digits.toDoubleOrNull()?.let { BookRange(it) }
    }

    fun getChapters(name: String) = getBookNumber(name, chapterRegexes)
    fun getBookNumber(name: String) = getBookNumber(name, bookNumberRegexes)

    private fun getBookNumber(name: String, regexes: List<Regex>): BookRange? {
        val matchedGroups = regexes.firstNotNullOfOrNull { it.findAll(name).lastOrNull()?.groups }
        val startChapter = matchedGroups?.get("start")?.value
            ?.replace("[x#]".toRegex(), ".")
            ?.toDoubleOrNull()
        val endChapter = matchedGroups?.get("end")?.value
            ?.replace("-", "")
            ?.replace("[x#]".toRegex(), ".")
            ?.toDoubleOrNull()

        return if (startChapter != null && endChapter != null) {
            BookRange(startChapter, endChapter)
        } else if (startChapter != null) {
            BookRange(startChapter)
        } else null
    }

    fun getExtraData(name: String): List<String> {
        return extraDataRegex.findAll(name).mapNotNull { it.groups["extra"]?.value }.toList()
    }
}
