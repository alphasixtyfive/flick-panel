package app.flickpanel.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.flickpanel.Page
import app.flickpanel.PanelUi
import app.flickpanel.PanelViewModel
import app.flickpanel.PanelViewer
import app.flickpanel.config.TileKind
import app.flickpanel.config.PanelBackupAction
import app.flickpanel.ha.Link
import app.flickpanel.ha.PersonLocation
import app.flickpanel.ha.personStatus
import app.flickpanel.ha.readContent
import app.flickpanel.updates.PanelRelease

@Composable
internal fun PanelScreen(
    state: PanelUi, model: PanelViewModel, backup: (PanelBackupAction) -> Unit,
    openInstallPermission: (PanelRelease) -> Unit,
) {
    PanelColors(state.config.theme, state.config.highContrast) {
        val snacks = remember { SnackbarHostState() }
        val dashboard = rememberSaveableStateHolder()
        val error = state.error
        LaunchedEffect(error, state.editor, state.unlocking, state.configured) {
            if (error != null && state.configured && !state.editor && !state.unlocking) {
                snacks.showSnackbar(error)
                model.clearError()
            }
        }
        val viewer = state.viewer
        val tiles = state.config.favourites
        val tile = remember(tiles, viewer?.id) {
            viewer?.let { open -> tiles.firstOrNull { it.entity == open.id } }
        }
        when {
            state.editor -> EditPanel(state, model, backup, openInstallPermission)
            state.screenBlank -> {
                Box(Modifier.fillMaxSize().background(Color.Black).clickable(
                    interactionSource = null, indication = null, onClickLabel = "Wake panel",
                    role = Role.Button, onClick = model::wake,
                ))
                BackHandler(onBack = model::wake)
            }
            viewer is PanelViewer.Camera -> {
                val camera = viewer.id
                val title = tile?.let(state::label)
                Box(Modifier.fillMaxSize()) {
                    key(camera) {
                        CameraViewer(camera, title, openedAt = viewer.openedAt, tile = tile, state = state, model = model)
                    }
                    SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp))
                }
                BackHandler(onBack = model::closeCamera)
            }
            viewer is PanelViewer.Music -> Box(Modifier.fillMaxSize()) {
                MusicPlayerScreen(viewer.id, state, model)
                SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
            }
            viewer is PanelViewer.Vacuum && tile?.kind == TileKind.VACUUM -> {
                Box(Modifier.fillMaxSize()) {
                    key(viewer.id) { OpenVacuum(tile, state, model) }
                    SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp))
                }
                BackHandler(onBack = model::closeVacuum)
            }
            viewer is PanelViewer.Agenda && tile?.kind?.isAgenda == true -> {
                key(viewer.id) { OpenAgenda(tile, state, model) }
                BackHandler(onBack = model::closeAgenda)
            }
            viewer is PanelViewer.Content && tile?.kind?.hasContentScreen == true -> key(viewer.id) {
                val title = state.label(tile)
                when (tile.kind) {
                    TileKind.PERSON -> {
                        val live = state.entities[tile.entity]?.takeIf { state.link == Link.ONLINE }
                        PersonMapScreen(title, live?.let(PersonLocation::from),
                            close = model::closeContent, status = live?.personStatus(),
                            reduceMotion = state.config.reduceMotion)
                    }
                    TileKind.READER -> ReaderScreen(title,
                        readContent(state.entities[tile.entity]?.takeIf { state.link == Link.ONLINE }, tile.readerAttribute),
                        model::closeContent)
                    else -> Unit
                }
                BackHandler(onBack = model::closeContent)
            }
            else -> dashboard.SaveableStateProvider("dashboard") {
                val insets = if (state.configured) WindowInsets.displayCutout else ScaffoldDefaults.contentWindowInsets
                Scaffold(snackbarHost = { SnackbarHost(snacks) }, contentWindowInsets = insets) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        when {
                            state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                            state.startupFailed -> SetupReadError(Modifier.align(Alignment.Center), model::retryStartup)
                            !state.configured -> ConnectionForm(state, model::connect, onInput = model::clearError)
                            state.clock -> AmbientClock(
                                state.screensaverMessage, state.config.screensaverMessageEntity != null,
                                state.config.idleAlbum?.id, state.config.reduceMotion, model,
                            )
                            else -> Dashboard(state, model)
                        }
                    }
                }
            }
        }
        if (viewer is PanelViewer.Light && !state.editor && !state.screenBlank) {
            LightControlsSheet(viewer.id, state, model)
        }
        if (state.unlocking) UnlockEditor(state, model::unlock, model::cancelUnlock) {
            model.touch()
            model.clearError()
        }
        BackHandler(state.handlesDashboardBack) {
            if (state.clock) model.wake()
            else if (state.page != Page.FAVOURITES) model.selectPage(Page.FAVOURITES)
        }
    }
}
