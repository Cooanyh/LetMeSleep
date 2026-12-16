package com.letmesleep.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.briefing.BriefingThemeMode
import com.letmesleep.app.domain.policy.RestMode
import androidx.compose.foundation.lazy.rememberLazyListState
import com.letmesleep.app.feature.diagnostics.DiagnosticsScreen
import com.letmesleep.app.feature.home.HomeScreen
import com.letmesleep.app.feature.inbox.InboxScreen
import com.letmesleep.app.feature.report.ArchiveTab
import com.letmesleep.app.feature.report.BriefingArchiveScreen
import com.letmesleep.app.feature.report.BriefingArchiveUiState
import com.letmesleep.app.feature.report.BriefingAuditScreen
import com.letmesleep.app.feature.report.BriefingScreen
import com.letmesleep.app.feature.report.resolvePillowPostPalette
import com.letmesleep.app.feature.settings.SettingsAboutSubpage
import com.letmesleep.app.feature.settings.SettingsAiSubpage
import com.letmesleep.app.feature.settings.SettingsBuffersSubpage
import com.letmesleep.app.feature.settings.SettingsCallPolicySubpage
import com.letmesleep.app.feature.settings.SettingsPrivacySubpage
import com.letmesleep.app.feature.settings.SettingsProfileSubpage
import com.letmesleep.app.feature.settings.SettingsScreen
import com.letmesleep.app.feature.settings.SettingsSimulatorSubpage
import com.letmesleep.app.feature.settings.SettingsSourcesSubpage
import com.letmesleep.app.ui.theme.IosTheme
import com.letmesleep.app.ui.theme.LetMeSleepTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val deepLinkBriefingSessionId = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }
        val app = applicationContext as LetMeSleepApp
        handleNavigationIntent(intent)

        setContent {
            LetMeSleepTheme {
                val colors = IosTheme.colors
                val settings by app.container.settingsRepository.settings.collectAsState(initial = AppSettings())
                val briefingPalette = resolvePillowPostPalette(
                    BriefingThemeMode.fromName(settings.briefingThemeMode)
                )

                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                var selectedBriefingSessionId by rememberSaveable { mutableStateOf<String?>(null) }
                var userInteractedWithTabs by rememberSaveable { mutableStateOf(false) }
                var activeSubpage by rememberSaveable(stateSaver = AppSubpageSaver) { mutableStateOf<AppSubpage?>(null) }
                var archiveUiState by rememberSaveable(stateSaver = ArchiveUiStateSaver) { mutableStateOf(BriefingArchiveUiState()) }
                val archiveListState = rememberLazyListState()
                var briefingNavHidden by rememberSaveable { mutableStateOf(false) }

                val incomingBriefingId by deepLinkBriefingSessionId.collectAsState()
                LaunchedEffect(incomingBriefingId) {
                    val targetId = incomingBriefingId
                    if (!targetId.isNullOrBlank()) {
                        selectedBriefingSessionId = targetId
                        activeSubpage = null
                        selectedTab = 1
                        app.container.briefingRepository.markAutoPresented(targetId)
                        deepLinkBriefingSessionId.value = null
                    }
                }

                // One-shot auto presentation on fresh launch when an unpresented new issue awaits
                LaunchedEffect(Unit) {
                    if (deepLinkBriefingSessionId.value == null && !userInteractedWithTabs && selectedTab == 0) {
                        val unpresentedId = app.container.briefingRepository.getLatestUnpresentedSessionId()
                        if (!unpresentedId.isNullOrBlank() && !userInteractedWithTabs) {
                            selectedBriefingSessionId = unpresentedId
                            selectedTab = 1
                            app.container.briefingRepository.markAutoPresented(unpresentedId)
                        }
                    }
                }

                val isNewspaperSurface = selectedTab == 1 && activeSubpage == null
                val isArchiveSurface = activeSubpage is AppSubpage.BriefingArchive
                val useLightStatusBars = if (isNewspaperSurface || isArchiveSurface) {
                    !briefingPalette.isNightInk
                } else {
                    !colors.isDark
                }
                val useLightNavigationBars = if (isArchiveSurface || (isNewspaperSurface && briefingNavHidden)) {
                    !briefingPalette.isNightInk
                } else {
                    !colors.isDark
                }
                val view = LocalView.current
                SideEffect {
                    if (!view.isInEditMode) {
                        val controller = WindowCompat.getInsetsController(window, view)
                        controller.isAppearanceLightStatusBars = useLightStatusBars
                        controller.isAppearanceLightNavigationBars = useLightNavigationBars
                    }
                }
                val rootBackground = if (isNewspaperSurface) briefingPalette.paperBg else colors.systemBackground

                val activeSession by remember(app) {
                    app.container.database.restSessionDao().observeActiveSession()
                }.collectAsState(initial = null)
                val gaps by remember(app) {
                    app.container.database.coverageGapDao().observeUnresolved()
                }.collectAsState(initial = emptyList())

                BackHandler(enabled = activeSubpage != null) {
                    activeSubpage = null
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(rootBackground)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .statusBarsPadding()
                        ) {
                            AnimatedContent(
                                targetState = selectedTab,
                                transitionSpec = {
                                    fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                                },
                                label = "main_tab_switch"
                            ) { tab ->
                                when (tab) {
                                    0 -> HomeScreen(
                                        container = app.container,
                                        onOpenDiagnostics = { activeSubpage = AppSubpage.Diagnostics },
                                        onOpenBriefing = { endedSessionId ->
                                            selectedBriefingSessionId = endedSessionId
                                            activeSubpage = null
                                            selectedTab = 1
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    1 -> BriefingScreen(
                                        container = app.container,
                                        targetSessionId = selectedBriefingSessionId,
                                        onSelectSessionId = { selectedBriefingSessionId = it },
                                        onOpenArchive = { currentId ->
                                            briefingNavHidden = false
                                            activeSubpage = AppSubpage.BriefingArchive(currentId)
                                        },
                                        onOpenAudit = { sid ->
                                            briefingNavHidden = false
                                            activeSubpage = AppSubpage.BriefingAudit(sid)
                                        },
                                        onImmersiveNavHiddenChange = { hidden ->
                                            briefingNavHidden = hidden
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    2 -> InboxScreen(
                                        container = app.container,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    3 -> SettingsScreen(
                                        container = app.container,
                                        onOpenSubpage = { activeSubpage = it },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = !(isNewspaperSurface && briefingNavHidden),
                            enter = slideInVertically(tween(180)) { it } + fadeIn(tween(140)),
                            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(120))
                        ) {
                            IosBottomTabBar(
                                selectedTab = selectedTab,
                                isGuardActive = activeSession != null,
                                hasCoverageGap = gaps.isNotEmpty(),
                                onSelectTab = { idx ->
                                    userInteractedWithTabs = true
                                    activeSubpage = null
                                    if (idx != 1) briefingNavHidden = false
                                    selectedTab = idx
                                }
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = activeSubpage != null,
                        enter = slideInHorizontally(spring(dampingRatio = 0.88f, stiffness = 420f)) { it } + fadeIn(tween(150)),
                        exit = slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(140))
                    ) {
                        val sub = activeSubpage
                        val subBg = if (sub is AppSubpage.BriefingArchive) briefingPalette.paperBg else colors.systemBackground
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(subBg)
                                .statusBarsPadding()
                                .navigationBarsPadding()
                        ) {
                            when (sub) {
                                AppSubpage.Diagnostics -> DiagnosticsScreen(
                                    container = app.container,
                                    onBack = { activeSubpage = null },
                                    modifier = Modifier.fillMaxSize()
                                )
                                is AppSubpage.BriefingAudit -> BriefingAuditScreen(
                                    container = app.container,
                                    sessionId = sub.sessionId,
                                    onBack = { activeSubpage = null },
                                    modifier = Modifier.fillMaxSize()
                                )
                                is AppSubpage.BriefingArchive -> BriefingArchiveScreen(
                                    container = app.container,
                                    currentSessionId = sub.currentSessionId,
                                    archiveState = archiveUiState,
                                    onArchiveStateChange = { archiveUiState = it },
                                    listState = archiveListState,
                                    onSelectIssue = { sid ->
                                        selectedBriefingSessionId = sid
                                        activeSubpage = null
                                        selectedTab = 1
                                    },
                                    onJumpToLatest = {
                                        selectedBriefingSessionId = null
                                        activeSubpage = null
                                        selectedTab = 1
                                    },
                                    onBack = { activeSubpage = null },
                                    modifier = Modifier.fillMaxSize()
                                )
                                AppSubpage.SettingsSources -> SettingsSourcesSubpage(
                                    container = app.container,
                                    onBack = { activeSubpage = null }
                                )
                                AppSubpage.SettingsCallPolicy -> SettingsCallPolicySubpage(
                                    container = app.container,
                                    onBack = { activeSubpage = null }
                                )
                                AppSubpage.SettingsAi -> SettingsAiSubpage(
                                    container = app.container,
                                    onBack = { activeSubpage = null }
                                )
                                AppSubpage.SettingsBuffers -> SettingsBuffersSubpage(
                                    container = app.container,
                                    onBack = { activeSubpage = null }
                                )
                                AppSubpage.SettingsProfile -> SettingsProfileSubpage(
                                    container = app.container,
                                    onBack = { activeSubpage = null }
                                )
                                AppSubpage.SettingsPrivacy -> SettingsPrivacySubpage(
                                    container = app.container,
                                    onBack = { activeSubpage = null }
                                )
                                AppSubpage.SettingsSimulator -> SettingsSimulatorSubpage(
                                    container = app.container,
                                    onBack = { activeSubpage = null }
                                )
                                AppSubpage.SettingsAbout -> SettingsAboutSubpage(
                                    onBack = { activeSubpage = null }
                                )
                                null -> Unit
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
    }

    override fun onPause() {
        isForeground = false
        super.onPause()
    }

    private fun handleNavigationIntent(intent: Intent?) {
        val sid = intent?.getStringExtra(EXTRA_OPEN_BRIEFING_SESSION_ID)
        if (!sid.isNullOrBlank()) {
            deepLinkBriefingSessionId.value = sid
        }
    }

    companion object {
        const val EXTRA_OPEN_BRIEFING_SESSION_ID = "extra_open_briefing_session_id"

        @Volatile
        var isForeground: Boolean = false
            private set
    }
}

private data class IosTabItem(
    val label: String,
    val icon: ImageVector
)

@Composable
private fun IosBottomTabBar(
    selectedTab: Int,
    isGuardActive: Boolean,
    hasCoverageGap: Boolean,
    onSelectTab: (Int) -> Unit
) {
    val colors = IosTheme.colors
    val haptics = LocalHapticFeedback.current
    val tabs = remember {
        listOf(
            IosTabItem("睡眠", Icons.Default.Bedtime),
            IosTabItem("简报", Icons.Default.Summarize),
            IosTabItem("消息", Icons.Default.Email),
            IosTabItem("设置", Icons.Default.Settings)
        )
    }

    val barBg = colors.barBackground
    val dividerColor = colors.separator
    val activeTint = colors.accentBlue
    val inactiveTint = colors.labelSecondary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(barBg)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedTab
                val tint by animateColorAsState(
                    targetValue = if (selected) activeTint else inactiveTint,
                    animationSpec = tween(150),
                    label = "tab_tint_$index"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectTab(index)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(22.dp)
                        )
                        if (index == 0 && isGuardActive) {
                            PulsingStatusDot(
                                color = colors.green,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 5.dp, y = (-2).dp)
                            )
                        } else if (index == 2 && hasCoverageGap) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 5.dp, y = (-2).dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(colors.orange)
                            )
                        }
                    }
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PulsingStatusDot(
    color: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "tab_pulse")
    val alphaState = infinite.animateFloat(
        initialValue = 0.4f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tab_dot_pulse"
    )
    Box(
        modifier = modifier
            .size(6.dp)
            .graphicsLayer { alpha = alphaState.value }
            .clip(CircleShape)
            .background(color)
    )
}

private val AppSubpageSaver: Saver<AppSubpage?, Bundle> = Saver(
    save = { sub ->
        Bundle().apply {
            when (sub) {
                null -> putString("type", "none")
                AppSubpage.Diagnostics -> putString("type", "Diagnostics")
                is AppSubpage.BriefingAudit -> {
                    putString("type", "BriefingAudit")
                    putString("arg", sub.sessionId)
                }
                is AppSubpage.BriefingArchive -> {
                    putString("type", "BriefingArchive")
                    putString("arg", sub.currentSessionId)
                }
                AppSubpage.SettingsSources -> putString("type", "SettingsSources")
                AppSubpage.SettingsCallPolicy -> putString("type", "SettingsCallPolicy")
                AppSubpage.SettingsAi -> putString("type", "SettingsAi")
                AppSubpage.SettingsBuffers -> putString("type", "SettingsBuffers")
                AppSubpage.SettingsProfile -> putString("type", "SettingsProfile")
                AppSubpage.SettingsPrivacy -> putString("type", "SettingsPrivacy")
                AppSubpage.SettingsSimulator -> putString("type", "SettingsSimulator")
                AppSubpage.SettingsAbout -> putString("type", "SettingsAbout")
            }
        }
    },
    restore = { b ->
        when (b.getString("type")) {
            "Diagnostics" -> AppSubpage.Diagnostics
            "BriefingAudit" -> AppSubpage.BriefingAudit(b.getString("arg"))
            "BriefingArchive" -> AppSubpage.BriefingArchive(b.getString("arg"))
            "SettingsSources" -> AppSubpage.SettingsSources
            "SettingsCallPolicy" -> AppSubpage.SettingsCallPolicy
            "SettingsAi" -> AppSubpage.SettingsAi
            "SettingsBuffers" -> AppSubpage.SettingsBuffers
            "SettingsProfile" -> AppSubpage.SettingsProfile
            "SettingsPrivacy" -> AppSubpage.SettingsPrivacy
            "SettingsSimulator" -> AppSubpage.SettingsSimulator
            "SettingsAbout" -> AppSubpage.SettingsAbout
            else -> null
        }
    }
)

private val ArchiveUiStateSaver: Saver<BriefingArchiveUiState, Bundle> = Saver(
    save = { st ->
        Bundle().apply {
            putString("tab", st.activeTab.name)
            putString("q", st.searchQuery)
            putString("mode", st.modeFilter?.name)
            putString("ym", st.selectedYearMonth)
            putString("date", st.selectedDateIso)
            putBoolean("hq", st.hideQuietIssues)
        }
    },
    restore = { b ->
        BriefingArchiveUiState(
            activeTab = b.getString("tab")?.let { runCatching { ArchiveTab.valueOf(it) }.getOrNull() } ?: ArchiveTab.ALL_ISSUES,
            searchQuery = b.getString("q").orEmpty(),
            modeFilter = b.getString("mode")?.let { runCatching { RestMode.valueOf(it) }.getOrNull() },
            selectedYearMonth = b.getString("ym"),
            selectedDateIso = b.getString("date"),
            hideQuietIssues = b.getBoolean("hq", false)
        )
    }
)
