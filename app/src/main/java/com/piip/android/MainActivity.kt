package com.piip.android

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.piip.android.ui.AppRoute
import com.piip.android.ui.MainViewModel
import com.piip.android.ui.screens.BrowserScreen
import com.piip.android.ui.screens.HomeScreen
import com.piip.android.ui.screens.IptvOrgScreen
import com.piip.android.ui.screens.PlayerScreen
import com.piip.android.ui.screens.SettingsScreen
import com.piip.android.ui.theme.PiipTheme

class MainActivity : ComponentActivity() {

    private fun isTelevisionDevice(): Boolean {
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    private fun setFullscreen(enabled: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enabled) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = isTelevisionDevice()

        setContent {
            val vm: MainViewModel = viewModel()
            val state by vm.state.collectAsState()

            setFullscreen(state.route == AppRoute.PLAYER)

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                PiipTheme {
                    when (state.route) {
                        AppRoute.HOME -> HomeScreen(
                            state = state,
                            isTv = isTv,
                            onAddOrEditServer = vm::saveServer,
                            onDeleteServer = vm::deleteServer,
                            onOpenServer = { vm.openServer(it, AppRoute.HOME) },
                            onProbeServer = vm::probeServer,
                            onOpenIptvOrg = { vm.openIptvOrg("countries") },
                            onOpenSettings = { vm.navigate(AppRoute.SETTINGS) },
                            onDismissError = vm::clearError,
                            onDismissProbe = vm::clearProbe
                        )
                        AppRoute.BROWSER -> BrowserScreen(
                            state = state,
                            isTv = isTv,
                            onBack = vm::navigateBackFromBrowser,
                            onHome = { vm.navigate(AppRoute.HOME) },
                            onSelectTab = vm::selectTab,
                            onSelectGroup = vm::setSelectedGroup,
                            onSearchChange = vm::setSearchQuery,
                            onToggleFavorite = vm::toggleFavorite,
                            onPlayItem = vm::playItem,
                            onOpenSeries = vm::openSeries
                        )
                        AppRoute.IPTVORG -> IptvOrgScreen(
                            state = state,
                            onBack = { vm.navigate(AppRoute.HOME) },
                            onChangeKind = vm::openIptvOrg,
                            onSelectEntry = vm::openIptvOrgPlaylist
                        )
                        AppRoute.SETTINGS -> SettingsScreen(
                            settings = state.settings,
                            geminiTestStatus = state.geminiTestStatus,
                            isTestingGemini = state.isTestingGemini,
                            onTestGemini = vm::testGeminiConnection,
                            onSave = vm::updateSettings,
                            onBack = { vm.navigate(AppRoute.HOME) }
                        )
                        AppRoute.PLAYER -> PlayerScreen(
                            state = state,
                            onClose = vm::closePlayer,
                            onZap = vm::zapChannel,
                            onSaveResume = vm::saveResumePosition,
                            onSearchSubtitles = vm::searchSubtitlesForPlaying,
                            onApplySubtitle = vm::downloadAndApplySubtitle,
                            onUpdateLiveVolumes = vm::updateLiveVolumes
                        )
                    }
                }
            }
        }
    }
}
