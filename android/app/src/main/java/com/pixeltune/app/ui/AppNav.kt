package com.pixeltune.app.ui

import android.net.Uri
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pixeltune.app.MainViewModel
import com.pixeltune.app.data.ConversionState
import com.pixeltune.app.ui.screens.ConfigureScreen
import com.pixeltune.app.ui.screens.ExportScreen
import com.pixeltune.app.ui.screens.HistoryScreen
import com.pixeltune.app.ui.screens.HomeScreen
import com.pixeltune.app.ui.screens.ImportScreen
import com.pixeltune.app.ui.screens.PreviewScreen
import com.pixeltune.app.ui.screens.ProgressScreen

object Routes {
    const val HOME = "home"
    const val IMPORT = "import"
    const val SCORE_IMPORT = "score_import"
    const val SCORE_SEARCH = "score_search"
    const val IMAGE_SCORE = "image_score"
    const val AI_SETTINGS = "ai_settings"
    const val CONFIGURE = "configure"
    const val PROGRESS = "progress"
    const val PREVIEW = "preview/{id}"
    const val EXPORT = "export/{id}"
    const val HISTORY = "history"

    fun preview(id: Long) = "preview/$id"
    fun export(id: Long) = "export/$id"
}

@Composable
fun AppNav(vm: MainViewModel, startUri: Uri? = null) {
    val nav = rememberNavController()
    val conversion by vm.conversion.collectAsState()

    // 外部 “用 PixelTune 打开” 的文件：按扩展名区分音频 / 乐谱
    LaunchedEffect(startUri) {
        if (startUri != null) {
            val name = (startUri.lastPathSegment ?: "").lowercase()
            val isScore = name.endsWith(".mid") || name.endsWith(".midi") ||
                name.endsWith(".musicxml") || name.endsWith(".xml") ||
                name.endsWith(".txt") || name.endsWith(".jianpu") || name.endsWith(".jp")
            if (isScore) {
                runCatching { vm.pickScore(startUri) }
                nav.navigate(Routes.SCORE_IMPORT)
            } else {
                runCatching { vm.pickTrack(startUri) }
                nav.navigate(Routes.IMPORT)
            }
        }
    }

    NavHost(
        navController = nav,
        startDestination = Routes.HOME,
        enterTransition = {
            slideInHorizontally(animationSpec = tween(220), initialOffsetX = { it / 8 }) +
                fadeIn(animationSpec = tween(220))
        },
        exitTransition = { fadeOut(animationSpec = tween(150)) },
        popEnterTransition = { fadeIn(animationSpec = tween(180)) },
        popExitTransition = {
            slideOutHorizontally(animationSpec = tween(200), targetOffsetX = { it / 8 }) +
                fadeOut(animationSpec = tween(200))
        }
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                vm = vm,
                onTrackPicked = {
                    nav.navigate(Routes.IMPORT)
                },
                onOpenPreview = { id -> nav.navigate(Routes.preview(id)) },
                onOpenHistory = { nav.navigate(Routes.HISTORY) },
                onScorePicked = { nav.navigate(Routes.SCORE_IMPORT) },
                onScoreSearch = { nav.navigate(Routes.SCORE_SEARCH) },
                onImageScore = { nav.navigate(Routes.IMAGE_SCORE) }
            )
        }

        composable(Routes.SCORE_SEARCH) {
            com.pixeltune.app.ui.screens.ScoreSearchScreen(
                vm = vm,
                onImported = { nav.navigate(Routes.SCORE_IMPORT) },
                onBack = { nav.popBackStack() }
            )
        }

        composable(Routes.IMAGE_SCORE) {
            com.pixeltune.app.ui.screens.ImageScoreScreen(
                vm = vm,
                onImported = { nav.navigate(Routes.SCORE_IMPORT) },
                onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) },
                onBack = { nav.popBackStack() }
            )
        }

        composable(Routes.AI_SETTINGS) {
            com.pixeltune.app.ui.screens.AiSettingsScreen(
                vm = vm,
                onBack = { nav.popBackStack() }
            )
        }

        composable(Routes.SCORE_IMPORT) {
            com.pixeltune.app.ui.screens.ScoreImportScreen(
                vm = vm,
                onConfirm = {
                    vm.startScoreConversion()
                    nav.navigate(Routes.PROGRESS)
                },
                onBack = { nav.popBackStack() }
            )
        }

        composable(Routes.IMPORT) {
            ImportScreen(
                vm = vm,
                onConfirm = { nav.navigate(Routes.CONFIGURE) },
                onBack = { nav.popBackStack() }
            )
        }

        composable(Routes.CONFIGURE) {
            ConfigureScreen(
                vm = vm,
                onStart = {
                    vm.startConversion()
                    nav.navigate(Routes.PROGRESS)
                },
                onBack = { nav.popBackStack() }
            )
        }

        composable(Routes.PROGRESS) {
            ProgressScreen(
                vm = vm,
                state = conversion,
                onCompleted = { id ->
                    nav.navigate(Routes.preview(id)) {
                        popUpTo(Routes.HOME)
                    }
                },
                onCancelled = { nav.popBackStack() }
            )
        }

        composable(
            Routes.PREVIEW,
            arguments = listOf(navArgument("id") { type = NavType.LongType })
        ) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            PreviewScreen(
                vm = vm,
                conversionId = id,
                onExport = { nav.navigate(Routes.export(id)) },
                onBack = { nav.popBackStack() },
                onHome = { nav.popBackStack(Routes.HOME, false) }
            )
        }

        composable(
            Routes.EXPORT,
            arguments = listOf(navArgument("id") { type = NavType.LongType })
        ) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            ExportScreen(
                vm = vm,
                conversionId = id,
                onBack = { nav.popBackStack() },
                onDone = { nav.popBackStack(Routes.HOME, false) }
            )
        }

        composable(Routes.HISTORY) {
            HistoryScreen(
                vm = vm,
                onOpen = { id -> nav.navigate(Routes.preview(id)) },
                onBack = { nav.popBackStack() }
            )
        }
    }
}
