package com.rovia.music.data.mediastore

/**
 * Splits a raw genre tag into individual genre names.
 *
 * Genre tags from files and MediaStore often carry several genres in one
 * string, joined with commas, semicolons, slashes, pipes, or ampersands,
 * with or without spaces ("Dance; Pop", "Electro, Techno/House, Dance",
 * "Dance & EDM", "Rock/Pop"). The separators are ambiguous: a slash or
 * an ampersand is also part of established genre names ("Rap/Hip Hop",
 * "Techno/House", "R&B", "Drum & Bass"), so known names are protected
 * before splitting, following the same approach as ArtistCreditParser.
 * Slash names are protected before ampersand names, so a name such as
 * "R&B/Soul" is kept whole instead of matching the "R&B" pattern inside
 * it. Identity ignores spacing around & and / and hyphens, so "R & B"
 * and "R&B" are the same genre; the display name keeps its original
 * form.
 */
object GenreParser {

    private val protectedGenrePatterns = listOf(
        Regex("""Rap\s*/\s*Hip[-\s]?Hop""", RegexOption.IGNORE_CASE),
        Regex("""Hip[-\s]?Hop\s*/\s*Rap""", RegexOption.IGNORE_CASE),
        Regex("""Techno\s*/\s*House""", RegexOption.IGNORE_CASE),
        Regex("""House\s*/\s*Techno""", RegexOption.IGNORE_CASE),
        Regex("""Films\s*/\s*Games""", RegexOption.IGNORE_CASE),
        Regex("""R&B\s*/\s*Soul""", RegexOption.IGNORE_CASE),
        Regex("""Soul\s*/\s*R&B""", RegexOption.IGNORE_CASE),
        Regex("""R\s*&\s*B""", RegexOption.IGNORE_CASE),
        Regex("""D\s*&\s*B""", RegexOption.IGNORE_CASE),
        Regex("""Drum\s*&\s*Bass""", RegexOption.IGNORE_CASE),
        Regex("""Rhythm\s*&\s*Blues""", RegexOption.IGNORE_CASE),
        Regex("""Rock\s*&\s*Roll""", RegexOption.IGNORE_CASE),
        Regex("""Country\s*&\s*Western""", RegexOption.IGNORE_CASE),
    )

    private val separatorPattern = Regex("""\s*[,;|/&]\s*""")

    private val whitespacePattern = Regex("""\s+""")

    private val separatorSpacingPattern = Regex("""\s*([&/])\s*""")

    fun parse(rawGenre: String?): List<String> {
        val genre = rawGenre?.trim().orEmpty()

        if (genre.isEmpty()) {
            return emptyList()
        }

        val protectedGenre = protectKnownGenreNames(genre)
        val genres = separatorPattern.split(protectedGenre.value)
        val uniqueGenres = LinkedHashMap<String, String>()

        genres.forEach { name ->
            val restoredName = restoreKnownGenreNames(
                name.trim(),
                protectedGenre.names
            )

            val displayName = whitespacePattern
                .replace(restoredName, " ")
                .trim()

            if (displayName.isEmpty()) {
                return@forEach
            }

            uniqueGenres.putIfAbsent(normalizeGenreIdentity(displayName), displayName)
        }

        return uniqueGenres.values.toList()
    }

    fun parseAll(rawGenres: Iterable<String?>): List<String> {
        val uniqueGenres = LinkedHashMap<String, String>()

        rawGenres.flatMap(::parse).forEach { name ->
            uniqueGenres.putIfAbsent(normalizeGenreIdentity(name), name)
        }

        return uniqueGenres.values.toList()
    }

    private fun normalizeGenreIdentity(displayName: String): String {
        val compacted = separatorSpacingPattern.replace(displayName) { match ->
            match.groupValues[1]
        }.replace('-', ' ')

        return ArtistCreditParser.normalizeIdentity(compacted)
    }

    private fun protectKnownGenreNames(
        genre: String
    ): ProtectedGenre {
        var protectedValue = genre
        val protectedNames = linkedMapOf<String, String>()

        protectedGenrePatterns.forEach { pattern ->
            protectedValue = pattern.replace(protectedValue) { match ->
                val token = "\u0001ROVIA_GENRE_${protectedNames.size}\u0002"
                protectedNames[token] = match.value
                token
            }
        }

        return ProtectedGenre(
            value = protectedValue,
            names = protectedNames
        )
    }

    private fun restoreKnownGenreNames(
        genre: String,
        protectedNames: Map<String, String>
    ): String {
        var restoredGenre = genre

        protectedNames.forEach { (token, originalName) ->
            restoredGenre = restoredGenre.replace(token, originalName)
        }

        return restoredGenre
    }

    private data class ProtectedGenre(
        val value: String,
        val names: Map<String, String>
    )
}
