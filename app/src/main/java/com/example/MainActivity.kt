package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.model.SubtitleSourceType
import com.example.ui.editor.SubtitleEditorScreen
import com.example.ui.editor.SubtitleEditorViewModel
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.stringsFor
import com.example.ui.player.PlayerScreen
import com.example.ui.player.PlayerViewModel
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.theme.ParsaPlayerTheme

class MainActivity : ComponentActivity() {

    private var externalOpenedUri by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            LaunchedEffect(Unit) {
                com.example.service.SubtitleAutoResumeScheduler.scheduleIfPendingJobsExist(
                    context = applicationContext,
                    delayMs = 2_000L
                )
            }
            val settingsViewModel: SettingsViewModel = viewModel()
            val homeViewModel: HomeViewModel = viewModel()
            val playerViewModel: PlayerViewModel = viewModel()
            val editorViewModel: SubtitleEditorViewModel = viewModel()
            val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
            val appStrings = stringsFor(settings.uiLanguage)

            CompositionLocalProvider(
                LocalAppStrings provides appStrings,
                LocalLayoutDirection provides appStrings.layoutDirection
            ) {
                ParsaPlayerTheme(
                    themeMode = settings.themeMode,
                    accentPalette = settings.accentPalette
                ) {
                    val navController = rememberNavController()

                    LaunchedEffect(externalOpenedUri) {
                        val uriStr = externalOpenedUri
                        if (!uriStr.isNullOrBlank()) {
                            externalOpenedUri = null
                            val encoded = Uri.encode(uriStr)
                            navController.navigate("player?uri=$encoded") {
                                launchSingleTop = true
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = "home",
                        enterTransition = { fadeIn() },
                        exitTransition = { fadeOut() }
                    ) {
                        composable("home") {
                            MainTabbedShell(
                                homeViewModel = homeViewModel,
                                editorViewModel = editorViewModel,
                                onOpenVideo = { uriString ->
                                    val encoded = Uri.encode(uriString)
                                    navController.navigate("player?uri=$encoded")
                                },
                                onOpenSettings = {
                                    navController.navigate("settings")
                                }
                            )
                        }

                        composable(
                            route = "player?uri={uri}",
                            arguments = listOf(
                                navArgument("uri") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                }
                            )
                        ) { backStackEntry ->
                            val encodedUri = backStackEntry.arguments?.getString("uri").orEmpty()
                            val decodedUri = Uri.decode(encodedUri)
                            PlayerScreen(
                                videoUri = decodedUri,
                                viewModel = playerViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenSettings = { navController.navigate("settings") },
                                onOpenSubtitleEditor = {
                                    playerViewModel.pauseAndPersistPlayback()
                                    val pState = playerViewModel.uiState.value
                                    val (cues, slot, isTranslated) = when {
                                        pState.subtitleSource == SubtitleSourceType.AI_TRANSLATED && pState.aiTranslatedCues.isNotEmpty() ->
                                            Triple(pState.aiTranslatedCues, SubtitleSourceType.AI_TRANSLATED, true)
                                        pState.subtitleSource == SubtitleSourceType.AI_TRANSCRIBED && pState.aiTranscribedCues.isNotEmpty() ->
                                            Triple(pState.aiTranscribedCues, SubtitleSourceType.AI_TRANSCRIBED, false)
                                        pState.subtitleSource == SubtitleSourceType.EXTERNAL && pState.externalCues.isNotEmpty() ->
                                            Triple(pState.externalCues, SubtitleSourceType.EXTERNAL, false)
                                        pState.subtitleSource == SubtitleSourceType.EXTERNAL_SECONDARY && pState.secondaryExternalCues.isNotEmpty() ->
                                            Triple(pState.secondaryExternalCues, SubtitleSourceType.EXTERNAL_SECONDARY, false)
                                        pState.secondarySubtitleSource == SubtitleSourceType.EXTERNAL_SECONDARY && pState.secondaryExternalCues.isNotEmpty() ->
                                            Triple(pState.secondaryExternalCues, SubtitleSourceType.EXTERNAL_SECONDARY, false)
                                        pState.aiTranslatedCues.isNotEmpty() ->
                                            Triple(pState.aiTranslatedCues, SubtitleSourceType.AI_TRANSLATED, true)
                                        pState.aiTranscribedCues.isNotEmpty() ->
                                            Triple(pState.aiTranscribedCues, SubtitleSourceType.AI_TRANSCRIBED, false)
                                        pState.externalCues.isNotEmpty() ->
                                            Triple(pState.externalCues, SubtitleSourceType.EXTERNAL, false)
                                        else -> Triple(emptyList(), SubtitleSourceType.EXTERNAL, false)
                                    }
                                    editorViewModel.loadFromCues(
                                        cues = cues,
                                        videoTitle = pState.videoTitle.ifBlank { "Video" },
                                        targetLanguage = settings.defaultTargetLanguage,
                                        slot = slot,
                                        isTranslated = isTranslated,
                                        fromPlayer = true
                                    )
                                    navController.navigate("subtitle_editor?fromPlayer=true")
                                },
                                onUpdateSubtitleStyle = settingsViewModel::updateSubtitleStyle
                            )
                        }

                        composable(
                            route = "subtitle_editor?fromPlayer={fromPlayer}",
                            arguments = listOf(
                                navArgument("fromPlayer") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                }
                            )
                        ) { backStackEntry ->
                            val fromPlayer = backStackEntry.arguments?.getBoolean("fromPlayer") ?: false
                            SubtitleEditorScreen(
                                viewModel = editorViewModel,
                                showBackButton = true,
                                hasBottomBar = false,
                                onBack = { navController.popBackStack() },
                                onOpenSettings = { navController.navigate("settings") },
                                onApplyToPlayer = if (fromPlayer) { editedCues, targetSlot ->
                                    playerViewModel.applyEditedSubtitles(
                                        cues = editedCues,
                                        targetSlot = targetSlot ?: SubtitleSourceType.EXTERNAL
                                    )
                                    navController.popBackStack()
                                } else {
                                    null
                                }
                            )
                        }

                        composable("settings") {
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return
            externalOpenedUri = uri.toString()
        }
    }
}

@Composable
private fun MainTabbedShell(
    homeViewModel: HomeViewModel,
    editorViewModel: SubtitleEditorViewModel,
    onOpenVideo: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = LocalAppStrings.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    BackHandler(enabled = selectedTab != 0) {
        selectedTab = 0
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp
        if (useRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.windowInsetsPadding(
                        WindowInsets.statusBars.union(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start)
                        )
                    )
                ) {
                    NavigationRailItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = strings.navVideosTab) },
                        label = { Text(strings.navVideosTab, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("nav_tab_videos")
                    )
                    NavigationRailItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Rounded.EditNote, contentDescription = strings.navEditorTab) },
                        label = { Text(strings.navEditorTab, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("nav_tab_editor")
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    if (selectedTab == 0) {
                        HomeScreen(
                            viewModel = homeViewModel,
                            onOpenVideo = onOpenVideo,
                            onOpenSettings = onOpenSettings,
                            hasBottomBar = false
                        )
                    } else {
                        SubtitleEditorScreen(
                            viewModel = editorViewModel,
                            showBackButton = false,
                            hasBottomBar = false,
                            onOpenSettings = onOpenSettings
                        )
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (selectedTab == 0) {
                        HomeScreen(
                            viewModel = homeViewModel,
                            onOpenVideo = onOpenVideo,
                            onOpenSettings = onOpenSettings,
                            hasBottomBar = true
                        )
                    } else {
                        SubtitleEditorScreen(
                            viewModel = editorViewModel,
                            showBackButton = false,
                            hasBottomBar = true,
                            onOpenSettings = onOpenSettings
                        )
                    }
                }
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    windowInsets = WindowInsets.navigationBars
                ) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = strings.navVideosTab) },
                        label = { Text(strings.navVideosTab, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("nav_tab_videos")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Rounded.EditNote, contentDescription = strings.navEditorTab) },
                        label = { Text(strings.navEditorTab, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("nav_tab_editor")
                    )
                }
            }
        }
    }
}
