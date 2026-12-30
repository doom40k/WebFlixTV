package com.tvwebdav.player.domain.util

import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.MediaType
import com.tvwebdav.player.domain.model.SortField
import com.tvwebdav.player.domain.model.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalSortComparatorTest {

    @Test
    fun naturalSortOrdersNumericSuffixesNumerically() {
        val names = listOf("ep10.mp4", "ep2.mp4", "ep1.mp4", "ep20.mp4", "ep3.mp4")
        val sorted = names.sortedWith(NaturalSortComparator)
        assertEquals(listOf("ep1.mp4", "ep2.mp4", "ep3.mp4", "ep10.mp4", "ep20.mp4"), sorted)
    }

    @Test
    fun naturalSortHandlesChineseEpisodeNumbers() {
        val names = listOf("第10集.mkv", "第2集.mkv", "第1集.mkv")
        val sorted = names.sortedWith(NaturalSortComparator)
        assertEquals(listOf("第1集.mkv", "第2集.mkv", "第10集.mkv"), sorted)
    }

    @Test
    fun mediaItemSorterKeepsFoldersFirstAndSortsByDate() {
        val folderB = MediaItem("/b/", "http://x/b/", "B_Folder", MediaType.FOLDER, 0, 1000)
        val folderA = MediaItem("/a/", "http://x/a/", "A_Folder", MediaType.FOLDER, 0, 2000)
        val oldVideo = MediaItem("/v1.mp4", "http://x/v1.mp4", "v1.mp4", MediaType.VIDEO, 100, 500)
        val newImage = MediaItem("/p1.jpg", "http://x/p1.jpg", "p1.jpg", MediaType.IMAGE, 50, 9000)

        val sortedDescDate = MediaItemSorter.sort(
            items = listOf(oldVideo, folderB, newImage, folderA),
            field = SortField.DATE,
            order = SortOrder.DESC,
            foldersFirst = true
        )

        assertEquals(listOf("A_Folder", "B_Folder", "p1.jpg", "v1.mp4"), sortedDescDate.map { it.name })
    }
}
