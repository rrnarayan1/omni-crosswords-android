package com.rohanNarayan.omnicrosswords.data

import androidx.lifecycle.ViewModel
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Date

class CrosswordDataViewModel(private val dao: CrosswordDao, private val db: FirebaseFirestore) :
    ViewModel() {
    fun localInsert(crossword: Crossword) {
        CoroutineScope(Dispatchers.IO).launch {
            dao.insertAll(crossword)
        }
    }

    fun remoteQuery(fetchAfter: Long, subscribedOutlets: Set<String>): Flow<List<Crossword>> {
        val dateToFetchAfter: Date = Date.from(java.time.Instant.ofEpochSecond(fetchAfter))
        val query = db.collection("crosswords")
            .whereGreaterThanOrEqualTo("date", dateToFetchAfter)
            .whereIn("crossword_outlet_name", subscribedOutlets.toList())
            .orderBy("date", Query.Direction.DESCENDING)
            .limit(100)

        return query.snapshots()
            .map { snapshots ->
                snapshots.map { document ->
                    formatNewCrossword(
                        id = document.id,
                        outletName = document.getString("crossword_outlet_name")!!,
                        date = document.getDate("date")!!.toInstant().epochSecond,
                        title = document.getString("title")!!,
                        author = document.getString("author")!!,
                        copyright = document.getString("copyright")!!,
                        notes = document.getString("notes")!!,
                        height = document.getLong("height")!!,
                        width = document.getLong("width")!!,
                        clues = document.get("clues") as Map<String, String>,
                        solution = document.get("solution") as List<String>,
                        symbols = document.get("symbols") as List<Int>,
                        tagToCluesList = document.get("tag_to_clue_map") as List<Map<String, String>>,
                        isCustom = false
                    )
                }
            }
    }

    fun formatAndInsert(crosswordResponse: CrosswordUploadResponse) {
        val id =
            crosswordResponse.outletName + crosswordResponse.solution.joinToString(",").hashCode()
        val crossword: Crossword = formatNewCrossword(
            id = id,
            outletName = crosswordResponse.outletName,
            date = crosswordResponse.date,
            title = crosswordResponse.title,
            author = crosswordResponse.author,
            copyright = crosswordResponse.copyright,
            notes = crosswordResponse.notes,
            height = crosswordResponse.height,
            width = crosswordResponse.width,
            clues = crosswordResponse.clues,
            solution = crosswordResponse.solution,
            symbols = crosswordResponse.symbols,
            tagToCluesList = crosswordResponse.tagToClueMap,
            isCustom = true,
        )
        localInsert(crossword)
    }

    private fun formatNewCrossword(
        id: String, outletName: String, date: Long, title: String, author: String,
        copyright: String, notes: String, height: Long, width: Long,
        clues: Map<String, String>, solution: List<String>, symbols: List<Int>,
        tagToCluesList: List<Map<String, String>>, isCustom: Boolean
    ): Crossword {
        val entry = MutableList((height * width).toInt()) { "" }
        for (tag in 0..<symbols.size) {
            if (symbols[tag] == -1) {
                entry[tag] = "."
            }
        }
        val helpTracking = List(symbols.size) { false }
        val clueToTagsMap: MutableMap<String, MutableList<Int>> = mutableMapOf()
        for (tag in 0..<tagToCluesList.size) {
            for (dir in listOf("A", "D")) {
                if (tagToCluesList[tag].isNotEmpty()) {
                    val clueId: String? = tagToCluesList[tag][dir]
                    if (clueId != null) {
                        if (clueToTagsMap[clueId] == null) {
                            clueToTagsMap[clueId] = mutableListOf()
                        }
                        clueToTagsMap[clueId]?.add(tag)
                    }
                }
            }
        }

        val clueToExtraHighlightMap: MutableMap<String, MutableList<Int>> = mutableMapOf()
        for ((clueId, clue) in clues) {
            clueToExtraHighlightMap[clueId] = mutableListOf()
            extractClueReferences(clue).forEach {
                clueToExtraHighlightMap[clueId]?.addAll(clueToTagsMap[it]!!.toList())
            }
        }

        return Crossword(
            id = id,
            outletName = outletName,
            date = date,
            title = title,
            author = author,
            copyright = copyright,
            notes = notes,
            height = height,
            width = width,
            clues = clues,
            solution = solution,
            entry = entry,
            symbols = symbols,
            tagToClueMap = tagToCluesList,
            clueToTagsMap = clueToTagsMap,
            isSolved = false,
            isHidden = false,
            elapsedTime = 0,
            isCustom = isCustom,
            helpTracking = helpTracking,
            clueToExtraHighlightMap = clueToExtraHighlightMap
        )
    }

    /**
     *
     * Extracts clue ids from a clue text, if any exist
     * "17-, 49-, and 69-Across" -> ["17A","49A","69A"]
     * "1- and 5-Down" -> ["1D","4D"]
     * "12-, 14-Across" -> ["12A","14A"]
     * "23-Down" -> ["23D"]
     */
    fun extractClueReferences(clue: String): List<String> {
        val groupRegex = Regex(
            pattern = """\b(?<nums>(?:\d+\s*-\s*(?:,\s*)?(?:and\s+|&\s*)?)+)(?<dir>across|down)\b""",
            option = RegexOption.IGNORE_CASE
        )
        val numberRegex = Regex("""\d+""")

        val results = mutableListOf<String>()
        for (match in groupRegex.findAll(clue)) {
            val dir = match.groups["dir"]?.value ?: continue
            val nums = match.groups["nums"]?.value ?: continue

            val direction = dir.uppercase().first()
            val numbers = numberRegex.findAll(nums).map { it.value }

            for (num in numbers) {
                results.add("$num$direction")
            }
        }
        return results
    }

    fun localGetAllRecords(
        showSolved: Boolean,
        showOnlyHidden: Boolean = false
    ): Flow<List<Crossword>> {
        return dao.getAll(showSolved = showSolved, showOnlyHidden = showOnlyHidden)
    }

    fun localGet(id: String): Flow<Crossword> {
        return dao.get(id)
    }

    fun localDelete(crossword: Crossword) {
        CoroutineScope(Dispatchers.IO).launch {
            dao.delete(crossword = crossword)
        }
    }

}