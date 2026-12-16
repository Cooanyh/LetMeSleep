package com.letmesleep.app

sealed interface AppSubpage {
    data object Diagnostics : AppSubpage
    data class BriefingAudit(val sessionId: String?) : AppSubpage
    data class BriefingArchive(val currentSessionId: String?) : AppSubpage
    data object SettingsSources : AppSubpage
    data object SettingsCallPolicy : AppSubpage
    data object SettingsAi : AppSubpage
    data object SettingsBuffers : AppSubpage
    data object SettingsProfile : AppSubpage
    data object SettingsPrivacy : AppSubpage
    data object SettingsSimulator : AppSubpage
    data object SettingsAbout : AppSubpage
}
