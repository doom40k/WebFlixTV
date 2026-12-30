package com.tvwebdav.player.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryNavigationStackTest {

    @Test
    fun pushAndPopRestoresNestedFolderFocusAndScrollOffsets() {
        val stack = DirectoryNavigationStack()
        assertFalse(stack.canPop())

        stack.push(DirectorySnapshot(path = "/", focusedItemPath = "/Movies/", firstVisibleIndex = 4, firstVisibleOffset = 120))
        stack.push(DirectorySnapshot(path = "/Movies/", focusedItemPath = "/Movies/SciFi/", firstVisibleIndex = 12, firstVisibleOffset = 48))

        assertTrue(stack.canPop())
        assertEquals(2, stack.depth)

        val second = stack.pop()
        assertEquals("/Movies/", second?.path)
        assertEquals("/Movies/SciFi/", second?.focusedItemPath)
        assertEquals(12, second?.firstVisibleIndex)
        assertEquals(48, second?.firstVisibleOffset)

        val first = stack.pop()
        assertEquals("/", first?.path)
        assertEquals("/Movies/", first?.focusedItemPath)
        assertEquals(4, first?.firstVisibleIndex)
        assertEquals(120, first?.firstVisibleOffset)

        assertFalse(stack.canPop())
        assertNull(stack.pop())
    }
}
