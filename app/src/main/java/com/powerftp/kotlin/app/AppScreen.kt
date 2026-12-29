package com.powerftp.kotlin.app

sealed interface AppScreen {
    data object Main : AppScreen
    data object Sites : AppScreen
    data class SiteEditor(val siteId: String?) : AppScreen
    data object Serve : AppScreen
    data object Queue : AppScreen
    data object Compare : AppScreen
    data object Settings : AppScreen
    data class FolderChooser(
        val side: PaneSide,
        val localTransfer: LocalTransferAction? = null,
        val serveRoot: Boolean = false
    ) : AppScreen
}

/** Local items captured when opening the destination picker for Copy to / Move to. */
data class LocalTransferAction(
    val names: List<String>,
    val move: Boolean
)

enum class PaneSide { LOCAL, REMOTE }
