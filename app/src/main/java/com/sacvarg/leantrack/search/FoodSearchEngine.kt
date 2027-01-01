package com.sacvarg.leantrack.search

import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.core.model.FoodCategory
import java.text.Normalizer
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

enum class MatchType(val label: String) {
    EXACT("Exact match"),
    ALIAS("Also known as"),
    PREFIX("Starts with"),
    PARTIAL("Contains"),
    FUZZY("Approximate"),
    CATEGORY("Category"),
}

data class FoodMatch(
    val food: Food,
    val score: Double,
    val matchType: MatchType,
    val matchedOn: String,
)

data class SearchResponse(
    val query: String,
    val normalizedQuery: String,
    val results: List<FoodMatch>,
    val approximate: Boolean = false,
    val shouldDiscover: Boolean = false,
    val message: String? = null,
)

/** One pre-normalised food. Built once per dataset by [FoodSearchEngine.index]. */
class IndexedFood(val food: Food) {
    val nameCanon: String
    val nameTokens: List<String>
    val aliasDisplay: List<String>
    val aliasCanon: List<String>
    val aliasTokens: List<List<String>>
    val allTokens: List<String>
    val categoryTokens: List<String>
    val cuisineTokens: List<String>

    init {
        val nameTokensRaw = SearchText.canonicalTokens(food.name)
        nameTokens = nameTokensRaw
        nameCanon = nameTokensRaw.joinToString(" ")
        val aliases = (food.aliases + food.regionalNames).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        aliasDisplay = aliases
        val canonList = mutableListOf<String>()
        val tokenList = mutableListOf<List<String>>()
        for (alias in aliases.take(24)) {
            val tokens = SearchText.canonicalTokens(alias)
            if (tokens.isNotEmpty()) {
                tokenList += tokens
                canonList += tokens.joinToString(" ")
            }
        }
        aliasCanon = canonList
        aliasTokens = tokenList
        allTokens = (nameTokens + tokenList.flatten()).distinct()
        val catLabel = FoodCategory.fromKey(food.category).label
        categoryTokens = SearchText.canonicalTokens(catLabel + " " + food.category.replace('_', ' ')).distinct()
        cuisineTokens = SearchText.canonicalTokens(listOfNotNull(food.cuisine.replace('_', ' '), food.region).joinToString(" ")).distinct()
    }
}

class FoodIndex(val foods: List<Food>) {
    val indexed: List<IndexedFood> = foods.map { IndexedFood(it) }
}

/** Normalisation and synonym helpers shared by indexing, querying and tests. */
object SearchText {
    /**
     * Lower-cases, strips diacritics and punctuation (keeping Unicode letters/digits so Malayalam,
     * Tamil, Hindi and accented Latin names survive), and collapses whitespace.
     */
    fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFKD)
        val sb = StringBuilder(decomposed.length)
        var lastSpace = true
        for (ch in decomposed) {
            if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) {
                // Strip Latin diacritics but keep Indic vowel signs / virama so Malayalam, Tamil,
                // Devanagari etc. names are not mangled.
                if (ch.code in 0x0900..0x0DFF) {
                    sb.append(ch)
                    lastSpace = false
                }
                continue
            }
            if (ch.isLetterOrDigit()) {
                sb.append(ch.lowercaseChar())
                lastSpace = false
            } else if (!lastSpace) {
                sb.append(' ')
                lastSpace = true
            }
        }
        return sb.toString().trim()
    }

    /** Canonical spelling map applied token-by-token on both queries and indexed text. */
    val SYNONYMS: Map<String, String> = mapOf(
        "biriyani" to "biryani", "briyani" to "biryani", "biryanis" to "biryani", "biriyanis" to "biryani",
        "porotta" to "parotta", "parota" to "parotta", "paratha" to "parotta", "parantha" to "parotta", "parottas" to "parotta",
        "chapathi" to "chapati", "chapatti" to "chapati", "chapatis" to "chapati",
        "dosai" to "dosa", "dosas" to "dosa", "dose" to "dosa",
        "idly" to "idli", "idlis" to "idli", "iddli" to "idli",
        "vadai" to "vada", "vadas" to "vada", "wada" to "vada",
        "sambhar" to "sambar", "sambaar" to "sambar",
        "chutni" to "chutney", "chutnies" to "chutney",
        "thayir" to "curd", "dahi" to "curd", "yogurt" to "curd", "yoghurt" to "curd", "perugu" to "curd",
        "moru" to "buttermilk", "chaas" to "buttermilk", "chhas" to "buttermilk", "majjige" to "buttermilk",
        "pazham" to "banana", "kela" to "banana", "ethakka" to "banana", "bananas" to "banana",
        "kappa" to "tapioca", "kappakizhangu" to "tapioca", "cassava" to "tapioca",
        "meen" to "fish", "machli" to "fish", "matsya" to "fish",
        "kozhi" to "chicken", "kozi" to "chicken", "murgh" to "chicken", "murg" to "chicken",
        "mutton" to "goat", "bakri" to "goat", "lamb" to "goat",
        "jhinga" to "prawn", "eral" to "prawn", "chemmeen" to "prawn", "shrimp" to "prawn", "prawns" to "prawn",
        "kadugu" to "mustard", "sarson" to "mustard",
        "jeera" to "cumin", "jeerakam" to "cumin", "seeragam" to "cumin",
        "dhania" to "coriander", "kothamalli" to "coriander", "malli" to "coriander",
        "haldi" to "turmeric", "manjal" to "turmeric",
        "kali" to "black", "sabut" to "whole",
        "anda" to "egg", "mutta" to "egg", "eggs" to "egg",
        "paneer" to "paneer", "panir" to "paneer",
        "gur" to "jaggery", "sharkara" to "jaggery", "vellam" to "jaggery",
        "atta" to "whole wheat flour", "maida" to "all purpose flour",
        "sooji" to "semolina", "rava" to "semolina", "suji" to "semolina",
        "poha" to "rice flakes", "aval" to "rice flakes",
        "murmura" to "puffed rice", "pori" to "puffed rice",
        "semiya" to "vermicelli", "seviyan" to "vermicelli",
        "chawal" to "rice", "arisi" to "rice", "ari" to "rice",
        "aloo" to "potato", "batata" to "potato", "urula" to "potato", "urulakizhangu" to "potato",
        "pyaz" to "onion", "pyaaz" to "onion", "vengayam" to "onion", "savala" to "onion",
        "tamatar" to "tomato", "thakkali" to "tomato",
        "kumbalanga" to "ash gourd", "elavan" to "ash gourd", "winter melon" to "ash gourd",
        "vendakka" to "okra", "bhindi" to "okra", "ladies finger" to "okra", "bendakaya" to "okra",
        "muringakka" to "drumstick", "murungakkai" to "drumstick",
        "thenga" to "coconut", "nariyal" to "coconut", "thenkai" to "coconut",
        "kaju" to "cashew", "badam" to "almond", "moongfali" to "peanut", "groundnut" to "peanut",
        "velichenna" to "coconut oil", "ney" to "ghee", "nei" to "ghee",
        "cheeni" to "sugar", "chini" to "sugar", "sakkare" to "sugar",
        "uppu" to "salt", "namak" to "salt",
        "chai" to "tea", "kaapi" to "coffee",
    )

    private val SYNONYM_MAX_WORDS = SYNONYMS.keys.maxOf { it.split(' ').size }

    fun canonicalToken(rawToken: String): String = SYNONYMS[rawToken] ?: singularize(rawToken)

    fun canonicalTokens(input: String): List<String> {
        val normalized = normalize(input)
        if (normalized.isEmpty()) return emptyList()
        val rawTokens = normalized.split(' ')
        // Replace multi-word synonyms first (e.g. "ladies finger" -> "okra").
        val out = mutableListOf<String>()
        var i = 0
        outer@ while (i < rawTokens.size) {
            var matched = false
            for (len in min(SYNONYM_MAX_WORDS, rawTokens.size - i) downTo 2) {
                val phrase = rawTokens.subList(i, i + len).joinToString(" ")
                val replacement = SYNONYMS[phrase]
                if (replacement != null) {
                    out += expandReplacement(replacement)
                    i += len
                    matched = true
                    break
                }
            }
            if (!matched) {
                val single = rawTokens[i]
                val replacement = SYNONYMS[single]
                if (replacement != null) {
                    out += expandReplacement(replacement)
                } else {
                    out += singularize(single)
                }
                i++
            }
        }
        return out
    }

    private fun expandReplacement(replacement: String): List<String> =
        replacement.split(' ').map { singularize(it) }

    private fun singularize(token: String): String {
        if (token.length <= 3 || !token.endsWith("s")) return token
        if (token.endsWith("ss") || token.endsWith("us") || token.endsWith("is") || token.endsWith("as")) return token
        return token.dropLast(1)
    }
}

/**
 * Offline food search: deterministic, pure Kotlin, no Android dependencies.
 *
 * Ranking (before boosts):
 *  exact name 1000 · exact alias/regional 900 · name starts with query 780 · all query tokens
 *  prefix-match name 700 · phrase in name 660 · phrase in alias 580 · token prefix matches 450+
 *  · substring matches 330+ · fuzzy (Levenshtein) 380×similarity · category/cuisine 200+.
 *  Boosts: FTS hit +40, usage history up to +70, source confidence +12/+4.
 */
class FoodSearchEngine {
    fun index(foods: List<Food>): FoodIndex = FoodIndex(foods)

    fun search(
        query: String,
        foods: List<Food>,
        limit: Int = 60,
        ftsIds: Set<String> = emptySet(),
    ): SearchResponse = search(index(foods), query, limit, ftsIds)

    fun search(
        index: FoodIndex,
        query: String,
        limit: Int = 60,
        ftsIds: Set<String> = emptySet(),
    ): SearchResponse {
        val rawQuery = SearchText.normalize(query)
        if (rawQuery.isEmpty()) return SearchResponse(query, "", emptyList())
        val canonical = SearchText.canonicalTokens(query)
        val queryPhrase = canonical.joinToString(" ")
        if (canonical.isEmpty()) return SearchResponse(query, rawQuery, emptyList())

        val matches = ArrayList<FoodMatch>(min(limit, 160))
        val fullPhrase = queryPhrase.contains(' ')
        val singleToken = canonical.first()

        for (entry in index.indexed) {
            val hit = scoreEntry(entry, rawQuery, queryPhrase, canonical, fullPhrase, singleToken, ftsIds)
            if (hit != null) matches += hit
        }

        matches.sortWith(
            compareByDescending<FoodMatch> { it.score }
                .thenByDescending { it.food.timesSelected }
                .thenBy { it.food.name.length }
                .thenBy { it.food.name.lowercase() }
        )
        val limited = matches.take(limit)
        val best = limited.firstOrNull()
        val approximate = best?.matchType == MatchType.FUZZY
        val shouldDiscover = rawQuery.length >= 3 &&
            (best == null || (best.score < DISCOVERY_THRESHOLD && best.matchType !in STRONG_MATCHES))
        val message = when {
            limited.isEmpty() -> "No match in the offline database for “${query.trim()}”."
            approximate -> "No exact match for “${query.trim()}” — showing approximate results."
            best?.matchType == MatchType.CATEGORY -> "Showing foods in a matching category."
            else -> null
        }
        return SearchResponse(
            query = query,
            normalizedQuery = rawQuery,
            results = limited,
            approximate = approximate,
            shouldDiscover = shouldDiscover,
            message = message,
        )
    }

    private fun scoreEntry(
        entry: IndexedFood,
        rawQuery: String,
        queryPhrase: String,
        qTokens: List<String>,
        queryHasSpace: Boolean,
        singleToken: String,
        ftsIds: Set<String>,
    ): FoodMatch? {
        val food = entry.food
        var base = 0.0
        var type = MatchType.PARTIAL
        var matchedOn = food.name

        // 1. Exact matches
        if (queryPhrase == entry.nameCanon) {
            base = 1000.0; type = MatchType.EXACT; matchedOn = food.name
        } else {
            val aliasIdx = entry.aliasCanon.indexOf(queryPhrase)
            if (aliasIdx >= 0) {
                base = 900.0; type = MatchType.ALIAS; matchedOn = entry.aliasDisplay.getOrElse(aliasIdx) { food.name }
            } else if (entry.nameCanon.startsWith("$queryPhrase ")) {
                base = 780.0; type = MatchType.PREFIX; matchedOn = food.name
            } else if (entry.nameCanon.contains(" $queryPhrase")) {
                base = 660.0; type = MatchType.PARTIAL; matchedOn = food.name
            } else {
                val aliasContains = entry.aliasCanon.indexOfFirst { it.contains(" $queryPhrase") || it.startsWith("$queryPhrase ") }
                if (aliasContains >= 0) {
                    base = 580.0; type = MatchType.PARTIAL; matchedOn = entry.aliasDisplay.getOrElse(aliasContains) { food.name }
                }
            }
        }

        // 2. Token-level prefix / substring matching
        if (base == 0.0 && qTokens.all { it.length >= 1 }) {
            val tokenHits = matchTokens(qTokens, entry)
            if (tokenHits.allPrefix) {
                val exactTokenHits = tokenHits.hits.count { it.second }
                base = 450.0 + 70.0 * exactTokenHits / qTokens.size + (if (queryHasSpace) 20.0 else 0.0)
                type = MatchType.PREFIX
                matchedOn = food.name
            } else if (tokenHits.allSubstring) {
                base = 330.0 + 30.0 * tokenHits.hits.count { it.second } / qTokens.size
                type = MatchType.PARTIAL
                matchedOn = food.name
            }
        }

        // 3. Fuzzy matching (typos) — only when nothing else matched and tokens are long enough.
        if (base == 0.0 && qTokens.any { it.length >= 3 }) {
            val fuzzy = fuzzyMatch(qTokens, queryPhrase, entry)
            if (fuzzy != null) {
                base = fuzzy.first
                type = MatchType.FUZZY
                matchedOn = fuzzy.second
            }
        }

        // 4. Category / cuisine fallback (e.g. "kerala breakfast", "snacks")
        if (base == 0.0) {
            val catHits = qTokens.count { qt -> entry.categoryTokens.any { it == qt || it.startsWith(qt) } }
            val cuisineHits = qTokens.count { qt -> entry.cuisineTokens.any { it == qt } }
            val allCat = qTokens.all { qt -> entry.categoryTokens.any { it == qt || it.startsWith(qt) } || entry.cuisineTokens.any { it == qt } }
            if (catHits + cuisineHits > 0 && (allCat || qTokens.size == 1)) {
                base = 170.0 + 30.0 * catHits + 40.0 * cuisineHits + (if (cuisineHits == qTokens.size) 60.0 else 0.0)
                type = MatchType.CATEGORY
                matchedOn = "${FoodCategory.fromKey(food.category).label} · ${food.cuisine.replaceFirstChar { it.uppercase() }}"
            }
        }

        if (base <= 0.0) return null

        // 5. Boosts
        var score = base
        if (food.id in ftsIds) score += 40.0
        score += min(70.0, ln(1.0 + food.timesSelected) * 18.0)
        score += when (food.confidence) {
            "high" -> 12.0
            "medium" -> 4.0
            else -> 0.0
        }
        if (food.origin.name == "CUSTOM") score += 25.0
        return FoodMatch(food, score, type, matchedOn)
    }

    private class TokenHits(val allPrefix: Boolean, val allSubstring: Boolean, val hits: List<Pair<String, Boolean>>)

    /** For each query token, looks for an exact (=true) or prefix match in name/alias tokens. */
    private fun matchTokens(qTokens: List<String>, entry: IndexedFood): TokenHits {
        var allPrefix = true
        var allSubstring = true
        val hits = ArrayList<Pair<String, Boolean>>(qTokens.size)
        for (qt in qTokens) {
            val exact = entry.allTokens.any { it == qt }
            val prefix = exact || (qt.length >= 2 && entry.allTokens.any { it.startsWith(qt) })
            val substring = prefix || (qt.length >= 3 && entry.allTokens.any { it.contains(qt) })
            if (!prefix) allPrefix = false
            if (!substring) allSubstring = false
            hits += qt to exact
        }
        return TokenHits(allPrefix, allSubstring, hits)
    }

    private fun fuzzyMatch(qTokens: List<String>, queryPhrase: String, entry: IndexedFood): Pair<Double, String>? {
        // Phrase-level similarity (covers swapped letters in the whole name, e.g. "biriyani").
        if (qTokens.size == 1) {
            val q = qTokens.first()
            if (q.length < 3) return null
            var bestSim = 0.0
            var bestText = entry.food.name
            fun consider(text: String) {
                if (text.isEmpty()) return
                val diff = kotlin.math.abs(text.length - q.length)
                if (diff > max(2, q.length / 2)) return
                val sim = similarity(q, text)
                if (sim > bestSim) { bestSim = sim; bestText = text }
            }
            consider(entry.nameCanon)
            for (i in entry.aliasCanon.indices) consider(entry.aliasCanon[i])
            if (bestSim < 0.74) return null
            return 300.0 + 180.0 * bestSim to bestText
        }

        // Multi-token queries: every token must fuzzily match some food token.
        var totalSim = 0.0
        var matchedPhrase = entry.food.name
        for (qt in qTokens) {
            if (qt.length < 3 && qt !in entry.allTokens) return null
            var best = 0.0
            for (tt in entry.allTokens) {
                if (kotlin.math.abs(tt.length - qt.length) > max(1, qt.length / 3)) continue
                val sim = similarity(qt, tt)
                if (sim > best) best = sim
                if (best >= 0.96) break
            }
            if (best < 0.72) return null
            totalSim += best
        }
        val avg = totalSim / qTokens.size
        return 240.0 + 160.0 * avg to matchedPhrase
    }

    companion object {
        const val DISCOVERY_THRESHOLD = 500.0
        val STRONG_MATCHES = setOf(MatchType.EXACT, MatchType.ALIAS)

        /** Normalised Levenshtein similarity in [0, 1]. */
        fun similarity(a: String, b: String): Double {
            if (a == b) return 1.0
            val maxLen = max(a.length, b.length)
            if (maxLen == 0) return 1.0
            return 1.0 - levenshtein(a, b).toDouble() / maxLen
        }

        fun levenshtein(a: String, b: String): Int {
            if (a.length < b.length) return levenshtein(b, a)
            var previous = IntArray(b.length + 1) { it }
            var current = IntArray(b.length + 1)
            for (i in 1..a.length) {
                current[0] = i
                val ca = a[i - 1]
                for (j in 1..b.length) {
                    val cost = if (ca == b[j - 1]) 0 else 1
                    current[j] = min(min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost)
                }
                val tmp = previous; previous = current; current = tmp
            }
            return previous[b.length]
        }
    }
}
