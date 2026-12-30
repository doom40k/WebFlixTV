package com.tvwebdav.player.domain.model

enum class ViewMode {
    CARD,
    LIST
}

enum class SortField {
    NAME,
    DATE
}

enum class SortOrder {
    ASC,
    DESC
}

/**
 * Captures the exact focus and scroll state of a directory before leaving it,
 * enabling lossless restoration when navigating back to the parent directory.
 */
data class DirectorySnapshot(
    val path: String,
    val focusedItemPath: String? = null,
    val firstVisibleIndex: Int = 0,
    val firstVisibleOffset: Int = 0
)

/**
 * Maintains the folder navigation history stack so returning to any parent directory
 * restores both the viewport scroll offset and the exact focused item.
 */
class DirectoryNavigationStack {
    private val stack = ArrayDeque<DirectorySnapshot>()

    val depth: Int
        get() = stack.size

    fun canPop(): Boolean = stack.isNotEmpty()

    fun push(snapshot: DirectorySnapshot) {
        stack.addLast(snapshot)
    }

    fun pop(): DirectorySnapshot? = stack.removeLastOrNull()

    fun peek(): DirectorySnapshot? = stack.lastOrNull()

    fun clear() {
        stack.clear()
    }
}
