package com.powerftp.kotlin.app

sealed interface AppScreen {
    data object Main : AppScreen
    data object Sites : AppScreen
    data class SiteEditor(val siteId: String?) : AppScreen
    data object Serve : AppScreen
    data object Queue : AppScreen
    data object Settings : AppScreen
    data object Benchmark : AppScreen
    data class FolderChooser(val side: PaneSide) : AppScreen
}

enum class PaneSide { LOCAL, REMOTE }
