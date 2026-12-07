package org.ratelog.customlist.official

/**
 * The tab an official list sits under on `/lists/official` (fork, user approved 2026-12-06). Declared in tab order.
 * Stored on the official marking (`official_lists.category`, V1146); when nobody picked one it is derived from the
 * list's name by [OfficialCategoryRule], so nothing is set per list by hand.
 */
enum class OfficialCategory(
    /** The value in URLs (`/lists/official?category=series`), the database and the API. */
    val key: String,
) {
    BEST("best"),
    GENRES("genres"),
    PEOPLE("people"),
    SERIES("series"),
    TV("tv");

    /** Tab label (`official.category.tab.series` = "Series in order"). */
    val tabKey: String get() = "official.category.tab.$key"

    /** Row heading and menu label (`official.category.title.genres` = "Genres & themes"). */
    val titleKey: String get() = "official.category.title.$key"

    companion object {
        /** The category for a URL / API / stored value, or null when it is missing or unknown. */
        fun parse(raw: String?): OfficialCategory? {
            val value = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            return entries.find { it.key == value }
        }
    }
}

/**
 * Which category a list falls under when no admin picked one: one small rule on the name, first match wins.
 *
 * 1. **Series in order**: "in Order", "in Release Order", "Chronological", "Timeline Order", "Trilogy"
 *    ("Star Wars Movies in Order", "MCU Chronological Order - Films + Series", "The Godfather Trilogy").
 * 2. **TV**: TV, television, shows, sitcoms, series, miniseries, docuseries ("Best TV Shows of All Time", "Best Sitcoms").
 *    After series, so "MCU ... Films + Series" stays a series list.
 * 3. **Genres & themes**: a genre or theme word (horror, comedies, Christmas, Hallmark, Disney, Pixar, animated...).
 * 4. **People**: a person's name, two or three capitalised words, as "Best Tom Hanks Movies", "Top 10 Robin Williams
 *    Films" or "Tom Hanks' Best Movies". After genres, so "Best Hallmark Christmas Movies" isn't read as a person.
 * 5. Everything else is **Best of all time** (AFI 100, IMDb Top 250, consensus lists, Movies Every Guy Needs to See).
 *
 * A name the rule gets wrong is fixed by an admin picking the category ("Category…" in the list's menu, or the API).
 */
object OfficialCategoryRule {

    private val SERIES = Regex(
        """\b(in\s+(?:[\w-]+\s+){0,2}order|chronological(?:ly)?|timeline\s+order|release\s+order|trilogy|saga\s+in\s+order)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val TV = Regex(
        """\b(tv|television|shows|sitcoms?|series|miniseries|mini-series|docuseries|k-dramas?)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Genres and themes people browse by. Whole words, so "Star Wars" isn't "war" and "Live-Action" isn't "action". */
    private val GENRES = Regex(
        """(?<![\w-])(horror|scary|slashers?|zombies?|comed(?:y|ies)|laughs|rom-?coms?|romance|romantic|love\s+stor(?:y|ies)|""" +
            """christmas|holiday|halloween|thanksgiving|hallmark|disney|pixar|dreamworks|ghibli|animated|animation|cartoons?|""" +
            """family|kids|children'?s|musicals?|thrillers?|action|adventure|sci-fi|science\s+fiction|fantasy|mystery|""" +
            """mysteries|crime|heists?|gangsters?|westerns?|war|documentar(?:y|ies)|dramas?|noir|superheroe?s?|sports|""" +
            """teen|coming-of-age|anime|spy|martial\s+arts|feel-good|date\s+night|cult)(?![\w-])""",
        RegexOption.IGNORE_CASE,
    )

    /** A capitalised name word ("Tom", "O'Hara", "Jr.", "DiCaprio"). */
    private const val NAME_WORD = """\p{Lu}[\p{L}'’.-]*"""
    private const val NAME = """$NAME_WORD(?:\s+$NAME_WORD){1,2}"""

    /** "Best Tom Hanks Movies", "Top 25 Robin Williams Films", "Essential Meryl Streep Performances". */
    private val PERSON_BEFORE = Regex(
        """^(?i:the\s+)?(?:\d+\s+)?(?i:best|top|greatest|essential|ranked)(?:\s+\d+)?\s+($NAME)\s+(?i:movies|films|performances|roles)\b""",
    )

    /** "Tom Hanks' Best Movies", "Robin Williams's Greatest Films", "Every Nicolas Cage Movie, Ranked". The name stays case-sensitive. */
    private val PERSON_POSSESSIVE = Regex("""^($NAME)['’]s?\s+(?i:best|top|greatest|essential)\b""")
    private val PERSON_EVERY = Regex("""^(?i:every)\s+($NAME)\s+(?i:movie|film)\b""")

    /** Capitalised words that start list names but are never a person ("Best Movies Every Guy...", "IMDb Top 250"). */
    private val NOT_A_NAME = setOf(
        "movies", "movie", "films", "film", "tv", "the", "of", "all", "time", "every", "imdb", "afi", "bbc", "best",
        "top", "greatest", "classic", "classics", "new", "old", "modern", "great", "must", "see", "mcu", "dc", "marvel",
        "oscar", "oscars", "academy", "award", "winners", "rotten", "tomatoes", "letterboxd", "consensus", "critics",
        "sight", "sound", "american", "british", "french", "korean", "japanese", "indian", "italian", "foreign", "indie",
    )

    fun derive(name: String): OfficialCategory {
        val text = name.trim()
        if (SERIES.containsMatchIn(text)) return OfficialCategory.SERIES
        if (TV.containsMatchIn(text)) return OfficialCategory.TV
        if (GENRES.containsMatchIn(text)) return OfficialCategory.GENRES
        if (isPerson(text)) return OfficialCategory.PEOPLE
        return OfficialCategory.BEST
    }

    private fun isPerson(text: String): Boolean {
        val match = PERSON_BEFORE.find(text) ?: PERSON_POSSESSIVE.find(text) ?: PERSON_EVERY.find(text) ?: return false
        val words = match.groupValues[1].split(Regex("""\s+"""))
        return words.none { it.trimEnd('\'', '’', '.').lowercase() in NOT_A_NAME }
    }
}

/** The category a list is shown under: the one an admin picked, else the one its name suggests. */
fun effectiveCategory(stored: OfficialCategory?, listName: String): OfficialCategory = stored ?: OfficialCategoryRule.derive(listName)
