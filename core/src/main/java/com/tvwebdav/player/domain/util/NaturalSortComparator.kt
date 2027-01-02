package com.tvwebdav.player.domain.util

import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.MediaType
import com.tvwebdav.player.domain.model.SortField
import com.tvwebdav.player.domain.model.SortOrder

/**
 * Natural string comparator that compares embedded numeric runs numerically
 * (e.g. "Episode 2" < "Episode 10", "IMG_9.jpg" < "IMG_10.jpg") without Long overflow.
 */
object NaturalSortComparator : Comparator<String> {

    override fun compare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val lenA = a.length
        val lenB = b.length

        while (ia < lenA && ib < lenB) {
            val ca = a[ia]
            val cb = b[ib]

            if (ca.isAsciiDigit() && cb.isAsciiDigit()) {
                val numEndA = findDigitEnd(a, ia)
                val numEndB = findDigitEnd(b, ib)
                val numCmp = compareNumericChunks(a, ia, numEndA, b, ib, numEndB)
                if (numCmp != 0) return numCmp
                ia = numEndA
                ib = numEndB
            } else {
                val la = ca.lowercaseChar()
                val lb = cb.lowercaseChar()
                if (la != lb) return la.compareTo(lb)
                ia++
                ib++
            }
        }
        return (lenA - ia).compareTo(lenB - ib)
    }

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'

    private fun findDigitEnd(s: String, start: Int): Int {
        var idx = start
        while (idx < s.length && s[idx].isAsciiDigit()) idx++
        return idx
    }

    private fun compareNumericChunks(
        a: String,
        startA: Int,
        endA: Int,
        b: String,
        startB: Int,
        endB: Int
    ): Int {
        // Skip leading zeros for numeric magnitude comparison
        var nzA = startA
        while (nzA < endA && a[nzA] == '0') nzA++
        var nzB = startB
        while (nzB < endB && b[nzB] == '0') nzB++

        val sigLenA = endA - nzA
        val sigLenB = endB - nzB
        if (sigLenA != sigLenB) return sigLenA.compareTo(sigLenB)

        for (i in 0 until sigLenA) {
            val diff = a[nzA + i].compareTo(b[nzB + i])
            if (diff != 0) return diff
        }

        // Tie-breaker: shorter zero-padded token comes first ("1" before "01")
        val rawLenA = endA - startA
        val rawLenB = endB - startB
        return rawLenA.compareTo(rawLenB)
    }
}

object MediaItemSorter {
    fun sort(
        items: List<MediaItem>,
        field: SortField,
        order: SortOrder,
        foldersFirst: Boolean = true
    ): List<MediaItem> {
        val comparator = Comparator<MediaItem> { left, right ->
            if (foldersFirst) {
                val leftFolder = left.type == MediaType.FOLDER
                val rightFolder = right.type == MediaType.FOLDER
                if (leftFolder != rightFolder) {
                    return@Comparator if (leftFolder) -1 else 1
                }
            }

            val primary = when (field) {
                SortField.NAME -> NaturalSortComparator.compare(left.name, right.name)
                SortField.DATE -> {
                    val dateCmp = left.lastModifiedMillis.compareTo(right.lastModifiedMillis)
                    if (dateCmp != 0) dateCmp else NaturalSortComparator.compare(left.name, right.name)
                }
            }

            if (order == SortOrder.ASC) primary else -primary
        }
        return items.sortedWith(comparator)
    }
}
