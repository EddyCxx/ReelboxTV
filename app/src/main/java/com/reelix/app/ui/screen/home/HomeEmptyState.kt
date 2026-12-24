package com.reelix.app.ui.screen.home

enum class HomeEmptyMode {
    LOADING,
    DELETE_EMPTY,
    NEEDS_SETUP,
    NO_HISTORY,
}

fun resolveHomeEmptyMode(
    hasHistory: Boolean,
    initialLoading: Boolean,
    deleteMode: Boolean,
    hasConfiguredSources: Boolean,
): HomeEmptyMode = when {
    deleteMode -> HomeEmptyMode.DELETE_EMPTY
    !hasHistory && initialLoading -> HomeEmptyMode.LOADING
    !hasHistory && !hasConfiguredSources -> HomeEmptyMode.NEEDS_SETUP
    else -> HomeEmptyMode.NO_HISTORY
}

fun hasAnyMediaSourceConfigured(
    tvboxConfigUrl: String,
    alistEnabled: Boolean,
    alistUrl: String,
    webdavEnabled: Boolean,
    webdavUrl: String,
    embyEnabled: Boolean,
    embyUrl: String,
    smbEnabled: Boolean = false,
    smbHost: String = "",
    smbShare: String = "",
    onlineSiteCount: Int = 0,
    libraryItemCount: Int = 0,
): Boolean {
    if (tvboxConfigUrl.isNotBlank()) return true
    if (onlineSiteCount > 0 || libraryItemCount > 0) return true
    if (alistEnabled && alistUrl.isNotBlank()) return true
    if (webdavEnabled && webdavUrl.isNotBlank()) return true
    if (embyEnabled && embyUrl.isNotBlank()) return true
    if (smbEnabled && smbHost.isNotBlank() && smbShare.isNotBlank()) return true
    return false
}
