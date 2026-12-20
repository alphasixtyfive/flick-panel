package app.flickpanel

import android.app.ActivityManager
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.flickpanel.config.PanelConfig
import app.flickpanel.config.PanelBackup
import app.flickpanel.config.PanelBackupAction
import app.flickpanel.config.PanelStore
import app.flickpanel.config.PanelStoreProblem
import app.flickpanel.config.SavedRemote
import app.flickpanel.config.TileKind
import app.flickpanel.config.CameraActionKind
import app.flickpanel.config.validPin
import app.flickpanel.ha.CameraCapabilities
import app.flickpanel.ha.CameraStream
import app.flickpanel.ha.CoverAction
import app.flickpanel.ha.Entity
import app.flickpanel.ha.HaClient
import app.flickpanel.ha.HaConnectionState
import app.flickpanel.ha.HaCredentials
import app.flickpanel.ha.HaProblem
import app.flickpanel.ha.LightColour
import app.flickpanel.ha.MEDIA_SEEK
import app.flickpanel.ha.Link
import app.flickpanel.ha.Area
import app.flickpanel.ha.VacuumAction
import app.flickpanel.ha.canRunVacuum
import app.flickpanel.ha.supportsVacuum
import app.flickpanel.ha.MEDIA_VOLUME_SET
import app.flickpanel.ha.MEDIA_VOLUME_MUTE
import app.flickpanel.ha.MediaChoice
import app.flickpanel.ha.MediaTransport
import app.flickpanel.ha.NativeCameraSignaling
import app.flickpanel.ha.PanelCommand
import app.flickpanel.ha.PanelRegistration
import app.flickpanel.ha.PanelRemoteState
import app.flickpanel.ha.PhotoAlbum
import app.flickpanel.ha.adjacentTemperature
import app.flickpanel.ha.cameraActionKind
import app.flickpanel.ha.cameraActionReady
import app.flickpanel.ha.canAddTasks
import app.flickpanel.ha.canDim
import app.flickpanel.ha.canMoveCover
import app.flickpanel.ha.canUpdateTasks
import app.flickpanel.ha.coverPosition
import app.flickpanel.ha.colourTemperatures
import app.flickpanel.ha.gateToggleAction
import app.flickpanel.ha.fanPowerService
import app.flickpanel.ha.fanSpeed
import app.flickpanel.ha.fanSpeedTarget
import app.flickpanel.ha.canTurnOnMedia
import app.flickpanel.ha.hasMediaFeature
import app.flickpanel.ha.playbackProgress
import app.flickpanel.ha.supportsColour
import app.flickpanel.updates.PanelRelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import org.json.JSONObject
import kotlin.math.abs

internal class PanelViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val store = PanelStore(application)
    private val _ui = MutableStateFlow(PanelUi())
    val ui = _ui.asStateFlow()
    val agenda = PanelAgenda(viewModelScope)
    private val session = PanelHaSession<HaClient>(
        viewModelScope, ::updateConnection,
        onRemoteState = { status -> _ui.update { it.copy(remoteState = status) } },
        onRemoteCommand = ::applyRemoteCommand,
        onCatalogue = { catalogue ->
            _ui.update { it.copy(layout = it.layout.copy(catalogue = catalogue)) }
            updateSelection()
        },
        onCatalogueLoading = { loading -> _ui.update { it.copy(loadingCatalogue = loading) } },
        reportFailure = ::reportFailure,
        publishTelemetry = { active, id -> publishPanelTelemetry(application, active, id, _ui) },
    )
    private val client get() = session.client
    private val foreground get() = session.foreground
    private val dashboardIdle = InactivityTimer(viewModelScope, SystemClock::elapsedRealtime) {
        if (foreground) showIdleScreen()
    }
    private val setupIdle = InactivityTimer(viewModelScope, SystemClock::elapsedRealtime) {
        if (foreground) {
            if (_ui.value.unlocking) cancelUnlock() else if (_ui.value.editor) relock()
        }
    }
    private val _setupDraft = mutableStateOf<PanelConfig?>(null)
    val setupDraft: State<PanelConfig?> = _setupDraft
    private val _restorePreview = MutableStateFlow<PanelConfig?>(null)
    val restorePreview = _restorePreview.asStateFlow()
    private val commands = DeviceCommandQueue(
        viewModelScope, { session.onlineClient },
        onPending = { pending ->
            _ui.update { it.copy(pending = pending) }
            updateLiveSelection()
        },
        onResult = { result -> (result.exceptionOrNull() as? Exception)?.let(::reportFailure) },
    )
    private val trends = PanelTrends(viewModelScope, SystemClock::elapsedRealtime, { session.onlineClient }) { graphs ->
        _ui.update { it.copy(graphs = graphs) }
    }
    private val lowImageMemory = application.getSystemService(ActivityManager::class.java)
        ?.let { it.isLowRamDevice || it.memoryClass <= 128 } == true
    private var images = PanelImages(viewModelScope, lowImageMemory)
    private data class MusicFolder(val player: String, val type: String?, val id: String?)
    private data class MusicPage(val choices: List<MediaChoice>, val fetchedAt: Long)
    private val musicPages = LruCache<MusicFolder, MusicPage>(16)
    private var roomControlsRequested = false
    private var securityEpoch = 0
    private var unlockConnection = false
    private var pendingBackup: Pair<PanelBackupAction, PanelConfig>? = null
    var resumedUpdate: PanelRelease? = null
        private set

    init {
        loadPanel()
    }

    fun retryStartup() {
        if (_ui.value.startupFailed) loadPanel()
    }

    private fun loadPanel() {
        _ui.update { it.copy(loading = true, startupFailed = false) }
        viewModelScope.launch {
            val saved = try {
                withContext(Dispatchers.IO) { store.read() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _ui.update { it.copy(loading = false, startupFailed = true) }
                return@launch
            }
            safely {
                _ui.update { it.copy(
                    loading = false,
                    configured = saved.configured,
                    layout = RoomLayout(saved.config),
                    error = if (saved.layoutUnreadable) "Saved layout couldn't be read. Create a new layout in Setup." else null,
                ) }
                if (saved.credentials != null) setupClient(saved.credentials, saved.remote)
            }
            touch()
            offerUpdateUnlock()
        }
    }

    fun visible(value: Boolean) {
        if (foreground == value) return
        if (value) {
            updateLiveSelection()
            session.visible(true)
            touch()
            offerUpdateUnlock()
        } else {
            session.visible(false)
            cancelIdle()
            commands.cancel()
            trends.pause()
            agenda.pause()
            relock()
            _ui.update { it.copy(viewer = null, screenBlank = false) }
        }
    }

    fun resumed(value: Boolean) {
        session.resumed(value)
        if (value) refreshTaskMode() else relock()
    }

    fun touch() {
        if (!foreground) return
        val current = _ui.value
        val timeout = current.setupTimeoutMillis
        if (timeout != null) {
            setupIdle.restart(timeout)
        } else if (current.showingDashboard && current.config.idleSeconds > 0) {
            dashboardIdle.restart(current.config.idleSeconds * 1_000L)
        }
    }

    private fun cancelIdle() {
        dashboardIdle.cancel()
    }

    fun wake() {
        val current = _ui.value
        val next = current.wakeDisplay()
        if (next === current) return
        _ui.value = next
        if (current.screenBlank) updateLiveSelection()
        touch()
    }

    fun showIdleScreen() {
        if (!_ui.value.showingDashboard) return
        cancelIdle()
        _ui.update { it.copy(clock = true) }
    }

    fun updateClockPeriod(night: Boolean) {
        _ui.update { if (it.clock && it.night != night) it.copy(night = night) else it }
    }

    fun selectPage(page: Page) {
        _ui.update { it.copy(page = page) }
        if (page == Page.ROOMS) showRoomControls()
        touch()
    }

    private fun showRoomControls() {
        if (!roomControlsRequested) {
            roomControlsRequested = true
            updateSelection()
        }
        if (_ui.value.catalogue.entries.isEmpty()) loadCatalogue()
    }

    fun retryConnection() {
        if (!foreground || !_ui.value.showingDashboard) return
        client?.retry()
    }

    fun refreshTaskMode() {
        val mode = getApplication<Application>().panelTaskMode
        if (mode == _ui.value.taskMode) return
        _ui.update { it.copy(taskMode = mode) }
        if (_ui.value.editor || _ui.value.unlocking) relock()
    }

    fun showUnlock() = showUnlock(openConnection = false)

    fun showConnectionUnlock() = showUnlock(openConnection = true)

    private fun showUnlock(openConnection: Boolean) {
        if (!foreground || !_ui.value.showingDashboard) return
        refreshTaskMode()
        cancelIdle()
        unlockConnection = openConnection
        _ui.update { it.copy(unlocking = true, error = null) }
        touch()
    }

    fun unlock(pin: String) {
        if (!_ui.value.unlocking) return
        val epoch = securityEpoch
        val app = _ui.value.appUnlockPackage
        submitSettingsOperation {
            if (!validPin(pin)) throw HaProblem("Enter your 4 to 8 digit PIN")
            val correct = withContext(Dispatchers.IO) { store.verify(pin) }
            if (epoch != securityEpoch || !foreground) return@submitSettingsOperation
            if (!correct) throw HaProblem("Incorrect setup PIN")
            if (app == null) openEditor(connection = unlockConnection)
            else {
                relock()
                _ui.value.appShortcut(app)?.let { launchApp(app, _ui.value.label(it)) }
            }
        }
    }

    fun cancelUnlock() {
        if (_ui.value.appUnlockPackage == null) {
            _restorePreview.value = null
            savedState.remove<Bundle>(pendingUpdateKey)
        }
        relock()
    }

    fun relock() {
        securityEpoch++
        unlockConnection = false
        setupIdle.cancel()
        resumedUpdate = null
        _ui.update { it.copy(unlocking = false, appUnlockPackage = null, editor = false, connectionEditor = false,
            reopeningUpdates = false, error = null) }
        touch()
    }

    fun updateSetupDraft(config: PanelConfig) {
        if (!foreground || !_ui.value.editor) return
        _setupDraft.value = config.takeUnless { it == _ui.value.config }
        touch()
    }

    fun discardSetup() {
        _setupDraft.value = null
        _restorePreview.value = null
        relock()
    }

    private fun openEditor(connection: Boolean = false) {
        unlockConnection = false
        setupIdle.cancel()
        resumedUpdate = savedState.remove<Bundle>(pendingUpdateKey)?.pendingPanelRelease()?.takeUnless { connection }
        _ui.update { it.copy(
            unlocking = false, editor = true, connectionEditor = connection,
            reopeningUpdates = resumedUpdate != null, error = null,
        ) }
        touch()
        if (_ui.value.catalogue.entries.isEmpty()) loadCatalogue()
    }

    fun openInstallPermission(release: PanelRelease, launch: () -> Unit) {
        savedState[pendingUpdateKey] = release.toPendingUpdate()
        try {
            launch()
        } catch (failure: Exception) {
            savedState.remove<Bundle>(pendingUpdateKey)
            throw failure
        }
    }

    fun installPermissionReturned() {
        if (_ui.value.editor) savedState.remove<Bundle>(pendingUpdateKey)
        else offerUpdateUnlock()
    }

    private fun offerUpdateUnlock() {
        if (foreground && savedState.contains(pendingUpdateKey)) showUnlock()
    }

    fun changeConnection() {
        if (_ui.value.editor) _ui.update { it.copy(connectionEditor = true, error = null) }
    }

    fun cancelConnectionChange() {
        _ui.update { if (it.connectionEditor) it.copy(connectionEditor = false, error = null) else it }
    }

    fun linkPanel(name: String) {
        val active = client ?: return
        val current = _ui.value
        if (!foreground || !current.editor || current.link != Link.ONLINE ||
            current.remoteName != null && current.remoteState != PanelRemoteState.UNAVAILABLE) return
        submitSettingsOperation {
            val label = name.trim()
            if (label.isEmpty() || label.length > 48 || label.any(Char::isISOControl)) {
                throw HaProblem("Enter a tablet name of up to 48 characters")
            }
            val device = withContext(Dispatchers.IO) { store.deviceId() }
            val id = active.registerPanel(PanelRegistration(
                device, label, BuildConfig.VERSION_NAME, Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE,
            ))
            withContext(Dispatchers.IO) { store.saveRemote(SavedRemote(id, label)) }
            _ui.update { it.copy(remoteName = label, remoteState = PanelRemoteState.CONNECTING) }
            if (client === active) session.setWebhook(id)
        }
    }

    fun unlinkPanel() {
        val current = _ui.value
        if (!current.editor || current.remoteName == null) return
        submitSettingsOperation {
            withContext(Dispatchers.IO) { store.clearRemote() }
            _ui.update { it.copy(
                remoteName = null, remoteState = PanelRemoteState.DISABLED,
                brightnessPercent = null, keepAwakeOverride = null,
            ) }
            session.setWebhook(null)
        }
    }

    fun connect(address: String, token: String, pin: String, confirmation: String) {
        val current = _ui.value
        if (current.loading || current.startupFailed || (current.configured && !current.editor)) return
        val epoch = securityEpoch
        submitSettingsOperation {
            val input = validateConnectionInput(address, token, pin, confirmation, needsPin = !current.configured)
            input.errors.values.firstOrNull()?.let { throw HaProblem(it) }
            val credentials = HaCredentials(checkNotNull(input.server), token.trim())
            HaClient.validate(credentials)
            if (epoch != securityEpoch || !foreground) return@submitSettingsOperation
            val remote = withContext(Dispatchers.IO) {
                store.connect(credentials, current.config, if (current.configured) null else pin)
            }
            _ui.update { it.copy(configured = true, connectionEditor = false, clock = false, error = null) }
            setupClient(credentials, remote)
            if (epoch == securityEpoch && foreground) openEditor()
        }
    }

    fun save(config: PanelConfig, saved: () -> Unit) {
        if (!_ui.value.editor) return
        touch()
        submitSettingsOperation {
            saveDraft(config)
            if (_ui.value.editor) saved()
        }
    }

    fun beginBackup(action: PanelBackupAction, saveChanges: Boolean = false, openFilePicker: (PanelBackupAction) -> Unit) {
        val current = _ui.value
        if (!foreground || !current.editor || current.busy || pendingBackup != null) return
        touch()
        fun openPicker() {
            pendingBackup = action to _ui.value.config
            openFilePicker(action)
        }
        val draft = _setupDraft.value.takeIf { action == PanelBackupAction.BACK_UP && saveChanges }
        if (draft == null) {
            openPicker()
        } else {
            val epoch = securityEpoch
            submitSettingsOperation {
                saveDraft(draft)
                if (foreground && _ui.value.editor && securityEpoch == epoch) openPicker()
            }
        }
    }

    fun backupDocument(action: PanelBackupAction, uri: Uri?, done: (String) -> Unit) {
        val requested = pendingBackup?.takeIf { it.first == action }
        if (requested == null) {
            if (uri != null) done("File selection was interrupted. Unlock setup and try again.")
            return
        }
        pendingBackup = null
        if (uri == null) return
        val resolver = getApplication<Application>().contentResolver
        submitSettingsOperation {
            when (action) {
                PanelBackupAction.BACK_UP -> {
                    withContext(Dispatchers.IO) {
                        resolver.openOutputStream(uri, "wt")?.use { PanelBackup.write(requested.second, it) }
                            ?: throw PanelStoreProblem("Couldn't save the backup")
                    }
                    done("Backup saved")
                }
                PanelBackupAction.RESTORE -> {
                    val config = withContext(Dispatchers.IO) {
                        resolver.openInputStream(uri)?.use(PanelBackup::read)
                            ?: throw PanelStoreProblem("Couldn't open the backup")
                    }
                    _restorePreview.value = config
                    if (!_ui.value.editor) {
                        if (foreground) showUnlock()
                        if (!_ui.value.unlocking) done("Unlock setup to review the backup")
                    }
                }
            }
        }
    }

    fun cancelRestore() {
        _restorePreview.value = null
        touch()
    }

    fun restoreBackup(restored: () -> Unit) {
        val config = _restorePreview.value ?: return
        if (!foreground || !_ui.value.editor) return
        touch()
        submitSettingsOperation {
            saveLayout(config)
            _setupDraft.value = null
            _restorePreview.value = null
            if (_ui.value.editor) restored()
        }
    }

    private suspend fun saveDraft(config: PanelConfig) {
        saveLayout(config)
        if (_setupDraft.value == config) _setupDraft.value = null
    }

    private suspend fun saveLayout(config: PanelConfig) {
        withContext(Dispatchers.IO) { store.save(config) }
        _ui.update { it.copy(layout = it.layout.copy(config = config)) }
        updateSelection()
    }

    private fun submitSettingsOperation(operation: suspend () -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                safely { operation() }
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    fun clearError() {
        _ui.update { it.copy(error = null) }
    }

    fun openCamera(id: String) {
        val current = _ui.value
        if (!current.showingDashboard) return
        val next = current.showCamera(id, SystemClock.elapsedRealtime())
        if (next === current) return
        cancelIdle()
        _ui.value = next
    }

    fun closeCamera() = closeViewer<PanelViewer.Camera>()

    fun runCameraAction(camera: String, entityId: String) {
        val current = _ui.value
        if (current.camera != camera || current.link != Link.ONLINE || !foreground) return
        val tile = current.config.favourites.firstOrNull { it.entity == camera && it.kind == TileKind.CAMERA } ?: return
        if (tile.cameraActions.none { it.entity == entityId } || entityId in current.pending) return
        val entity = current.entities[entityId]?.takeIf { it.cameraActionReady } ?: return
        when (entity.cameraActionKind) {
            CameraActionKind.TOGGLE -> toggle(entity, entity.state != "on")
            CameraActionKind.OPEN_GATE -> moveCover(entity, CoverAction.OPEN)
            CameraActionKind.RUN -> action(entity)
            null -> Unit
        }
    }

    fun openMusic(id: String) {
        val current = _ui.value
        if (!current.showingDashboard) return
        if (current.link != Link.ONLINE || current.entities[id]?.available != true) return
        val availableTiles = if (current.page == Page.ROOMS) current.roomSections.asSequence().flatMap { it.tiles.asSequence() }
            else current.config.favourites.asSequence()
        if (availableTiles.none { it.entity == id && it.kind == TileKind.MEDIA }) return
        openViewer(PanelViewer.Music(id))
    }

    fun closeMusic() = closeViewer<PanelViewer.Music>()

    fun openLight(id: String) {
        val current = _ui.value
        val light = current.entities[id] ?: return
        if (current.showingDashboard && current.link == Link.ONLINE && light.available && light.canDim) {
            openViewer(PanelViewer.Light(id))
        }
    }

    fun closeLight() = closeViewer<PanelViewer.Light>()

    fun openContent(id: String) {
        val current = _ui.value
        if (!current.showingDashboard || current.config.favourites.none { it.entity == id && it.kind.hasContentScreen }) return
        openViewer(PanelViewer.Content(id))
    }

    fun closeContent() = closeViewer<PanelViewer.Content>()

    fun loadAgenda(id: String, force: Boolean = false) {
        val active = client ?: return
        val tile = agendaTile(id) ?: return
        val current = _ui.value
        if (!foreground || current.link != Link.ONLINE || current.entities[id]?.available != true) return
        agenda.refresh(active, tile, force)
    }

    fun openAgenda(id: String) {
        if (!_ui.value.showingDashboard || agendaTile(id) == null) return
        openViewer(PanelViewer.Agenda(id))
        loadAgenda(id)
    }

    fun closeAgenda() = closeViewer<PanelViewer.Agenda>()

    fun openVacuum(id: String) {
        val current = _ui.value
        if (current.showingDashboard && current.config.vacuumTile?.entity == id) {
            openViewer(PanelViewer.Vacuum(id))
        }
    }

    fun closeVacuum() = closeViewer<PanelViewer.Vacuum>()

    suspend fun loadVacuumRooms(id: String): List<Area> {
        val current = _ui.value
        val vacuum = current.entities[id]
        val active = client ?: return emptyList()
        if (!foreground || current.viewer != PanelViewer.Vacuum(id) ||
            current.config.vacuumTile?.entity != id || current.link != Link.ONLINE ||
            vacuum?.supportsVacuum(VacuumAction.CLEAN_AREA) != true
        ) return emptyList()
        return active.vacuumRooms(id)
    }

    fun controlVacuum(id: String, action: VacuumAction, rooms: List<String>) {
        val current = _ui.value
        if (!foreground || current.viewer != PanelViewer.Vacuum(id) ||
            current.config.vacuumTile?.entity != id || current.link != Link.ONLINE || id in current.pending
        ) return
        val vacuum = current.entities[id]?.takeIf { it.canRunVacuum(action) } ?: return
        if (action == VacuumAction.CLEAN_AREA && rooms.isEmpty()) return
        commands.send(vacuum, action.service, action.data(rooms), matches = action::confirmed)
    }

    private fun openViewer(viewer: PanelViewer) {
        cancelIdle()
        _ui.update { it.showViewer(viewer) }
        if (viewer is PanelViewer.Vacuum) updateLiveSelection()
    }

    private inline fun <reified T : PanelViewer> closeViewer() {
        if (_ui.value.viewer !is T) return
        val wasVacuum = _ui.value.viewer is PanelViewer.Vacuum
        _ui.update { it.copy(viewer = null) }
        if (wasVacuum) updateLiveSelection()
        touch()
    }

    fun completeTask(id: String, uid: String, completed: Boolean) {
        val active = taskClient(id) ?: return
        if (_ui.value.entities[id]?.canUpdateTasks != true) return
        val tasks = (agenda.cached(id)?.content as? AgendaContent.Tasks)?.items ?: return
        val task = tasks.firstOrNull { it.uid == uid && it.completed != completed } ?: return
        val optimistic = AgendaContent.Tasks(tasks.map { if (it.uid == uid) task.copy(completed = completed) else it })
        agenda.changeTasks(active, id, optimistic,
            confirmed = { updated -> updated.any { it.uid == uid && it.completed == completed } },
        ) { setTaskCompleted(id, uid, completed) }
    }

    fun addTask(id: String, summary: String): Boolean {
        val active = taskClient(id) ?: return false
        if (_ui.value.entities[id]?.canAddTasks != true) return false
        val existing = (agenda.cached(id)?.content as? AgendaContent.Tasks)?.items
            ?.mapTo(hashSetOf()) { it.uid }.orEmpty()
        val title = summary.trim()
        return agenda.changeTasks(active, id,
            confirmed = { updated -> updated.any { it.uid !in existing && it.summary == title } },
        ) { addTask(id, title) }
    }

    private fun agendaTile(id: String) = _ui.value.config.favourites.firstOrNull { it.entity == id && it.kind.isAgenda }

    private fun taskClient(id: String): HaClient? {
        val current = _ui.value
        return client.takeIf { foreground && current.link == Link.ONLINE && current.agendaOpen == id &&
            agendaTile(id)?.kind == TileKind.TASKS && current.entities[id]?.available == true }
    }

    suspend fun browseMusic(id: String, folder: MediaChoice?): List<MediaChoice> {
        val key = MusicFolder(id, folder?.type, folder?.id)
        musicPages[key]?.takeIf { SystemClock.elapsedRealtime() - it.fetchedAt < 120_000 }?.let { return it.choices }
        val active = client ?: throw HaProblem("Home Assistant isn't connected")
        return withContext(Dispatchers.Default) { active.browseMusic(id, folder) }.also { choices ->
            if (client === active) musicPages.put(key, MusicPage(choices, SystemClock.elapsedRealtime()))
        }
    }

    fun turnOnMusic(id: String) {
        val current = _ui.value
        if (current.musicOpen != id) return
        val entity = current.entities[id]?.takeIf { it.canTurnOnMedia } ?: return
        commands.send(entity, "turn_on", pending = "Turning on…", confirmWithinMillis = 15_000,
            matches = { it.available && it.state != "off" })
    }

    fun mediaTransport(id: String, transport: MediaTransport) {
        val entity = _ui.value.entities[id] ?: return
        if (entity.domain != "media_player" || !entity.mediaFeatures.hasMediaFeature(transport.bit)) return
        if (transport == MediaTransport.PREVIOUS || transport == MediaTransport.NEXT) {
            commands.send(entity, transport.service, pending = "Changing track…")
            return
        }
        val play = transport == MediaTransport.PLAY
        if (entity.playingMedia == play) return
        commands.send(entity, transport.service, pending = if (play) "Starting…" else "Pausing…",
            matches = { it.available && it.playingMedia == play })
    }

    fun seekMusic(id: String, seconds: Double) {
        val entity = _ui.value.entities[id] ?: return
        val duration = entity.playbackProgress()?.duration ?: return
        if (!entity.mediaFeatures.hasMediaFeature(MEDIA_SEEK) || !seconds.isFinite()) return
        commands.send(entity, "media_seek", JSONObject().put("seek_position", seconds.coerceIn(0.0, duration)),
            pending = "Seeking…")
    }

    fun setVolume(entity: Entity, percent: Int) {
        if (entity.domain != "media_player" || !entity.mediaFeatures.hasMediaFeature(MEDIA_VOLUME_SET)) return
        val value = percent.coerceIn(0, 100)
        commands.send(entity, "volume_set", JSONObject().put("volume_level", value / 100.0), pending = "$value%",
            matches = { it.volumePercent?.let { reported -> abs(reported - value) <= 1 } == true })
    }

    fun setSpeakerMuted(entity: Entity, muted: Boolean) {
        if (entity.domain != "media_player" || !entity.mediaFeatures.hasMediaFeature(MEDIA_VOLUME_MUTE)) return
        commands.send(entity, "volume_mute", JSONObject().put("is_volume_muted", muted),
            pending = if (muted) "Muting…" else "Unmuting…", matches = { it.volumeMuted == muted })
    }

    suspend fun playMusic(id: String, media: MediaChoice) {
        if (!media.playable || _ui.value.musicOpen != id) return
        val active = client ?: throw HaProblem("Home Assistant isn't connected")
        active.command(id, "media_player", "play_media",
            JSONObject().put("media_content_type", media.type).put("media_content_id", media.id))
    }

    fun toggle(entity: Entity, checked: Boolean) = commands.send(entity, if (checked) "turn_on" else "turn_off",
        pending = if (checked) "Turning on…" else "Turning off…", matches = { it.state == if (checked) "on" else "off" })

    fun dim(entity: Entity, level: Int) {
        val value = level.coerceIn(0, 100)
        if (value == 0) toggle(entity, false)
        else commands.send(entity, "turn_on", JSONObject().put("brightness_pct", value),
            pending = "$value%", matches = { state -> state.brightness?.let { abs(it - value) <= 1 } == true })
    }

    fun fanPower(id: String, turnOn: Boolean) {
        val fan = _ui.value.entities[id] ?: return
        val service = fan.fanPowerService(turnOn) ?: return
        commands.send(fan, service, pending = if (turnOn) "Turning on…" else "Turning off…",
            matches = { it.state == if (turnOn) "on" else "off" })
    }

    fun setFanSpeed(id: String, value: Int) {
        val fan = _ui.value.entities[id] ?: return
        val target = fan.fanSpeedTarget(value) ?: return
        if (fan.fanSpeed == target) return
        commands.send(fan, "set_percentage", JSONObject().put("percentage", target), pending = "$target%",
            matches = { it.fanSpeed?.let { actual -> abs(actual - target) <= 1 } == true })
    }

    fun setLightColour(id: String, colour: LightColour) {
        val light = _ui.value.entities[id]?.takeIf { it.supportsColour } ?: return
        commands.send(light, "turn_on", JSONObject().put("rgb_color", colour.toJson()), pending = "Setting colour…")
    }

    fun setLightTemperature(id: String, kelvin: Int) {
        val light = _ui.value.entities[id] ?: return
        if (kelvin !in (light.colourTemperatures ?: return)) return
        commands.send(light, "turn_on", JSONObject().put("color_temp_kelvin", kelvin), pending = "Setting white tone…")
    }

    fun stepTemperature(id: String, increase: Boolean) {
        val entity = _ui.value.entities[id] ?: return
        val value = entity.adjacentTemperature(increase) ?: return
        commands.send(entity, "set_temperature", JSONObject().put("temperature", value), pending = "$value°",
            matches = { abs(it.attributes.optDouble("temperature") - value) < .05 })
    }

    fun action(entity: Entity) {
        when (entity.domain) {
            "button", "input_button" -> commands.send(entity, "press")
            "scene", "script" -> commands.send(entity, "turn_on")
        }
    }

    fun controlCover(id: String, action: CoverAction) {
        val state = _ui.value
        val configured = state.config.favourites.any { it.entity == id && it.kind == TileKind.COVER } ||
            state.roomSections.any { room -> room.tiles.any { it.entity == id && it.kind == TileKind.COVER } }
        if (!configured) return
        val cover = state.entities[id] ?: return
        if (cover.isGate && cover.gateToggleAction(state.pending[id]) != action) return
        moveCover(cover, action)
    }

    private fun moveCover(cover: Entity, action: CoverAction) {
        if (!cover.canMoveCover(action, _ui.value.pending[cover.id])) return
        val matches: ((Entity) -> Boolean)? = when (action) {
            CoverAction.OPEN -> { result ->
                result.state == "opening" || result.state == "open" && (result.coverPosition() ?: 100) == 100
            }
            CoverAction.CLOSE -> { result -> result.state == "closing" || result.state == "closed" }
            CoverAction.STOP -> null
        }
        commands.send(cover, action.service, pending = action.progress, matches = matches, interruptPending = action == CoverAction.STOP)
    }

    fun selectOption(entity: Entity, option: String) {
        val current = _ui.value.entities[entity.id] ?: return
        if (option == current.state || option !in current.options) return
        commands.send(current, "select_option", JSONObject().put("option", option), pending = option, matches = { it.state == option })
    }

    fun stepNumber(entity: Entity, increase: Boolean) {
        val current = _ui.value.entities[entity.id] ?: return
        val value = current.numberValue ?: return
        val next = current.numberRange?.adjacent(value, increase) ?: return
        val label = listOf(next.toPlainString(), current.unit).filter(String::isNotEmpty).joinToString(" ")
        commands.send(current, "set_value", JSONObject().put("value", next.toDouble()), pending = label,
            matches = { it.numberValue?.compareTo(next) == 0 })
    }

    fun cachedSnapshot(id: String, revision: String = ""): Bitmap? = images.snapshots.cached("$id@$revision")

    suspend fun snapshot(id: String, revision: String = ""): Bitmap? {
        if (!foreground) return null
        val active = client ?: return null
        return images.snapshots.load("$id@$revision") { active.snapshot(id) }
    }

    val cameraPreviews get() = images.cameraPreviews

    suspend fun refreshCameraPreview(id: String): Bitmap? {
        if (!foreground) return null
        val active = client ?: return null
        val width = if (lowImageMemory) 480 else 640
        return images.cameraPreviews.load(id) { active.snapshot(id, width) }
    }

    fun cachedArtwork(reference: String): Bitmap? = images.artwork.fresh(reference)

    suspend fun browsePhotos(id: String?): PhotoAlbum {
        val active = client ?: throw HaProblem("Home Assistant isn't connected")
        return withContext(Dispatchers.Default) { active.photoAlbum(id) }
    }

    suspend fun loadPhoto(id: String): Bitmap? {
        val active = client ?: return null
        return images.photos.load(id) { active.photo(id) }
    }

    suspend fun loadArtwork(reference: String): Bitmap? {
        val active = client ?: return null
        return images.artwork.load(reference) { active.artwork(reference) }
    }

    fun cachedPersonAvatar(reference: String): Bitmap? = images.artwork.fresh("person:$reference")

    suspend fun loadPersonAvatar(reference: String): Bitmap? {
        if (!foreground) return null
        val active = client ?: return null
        return images.artwork.load("person:$reference", decodeEdge = 192) { active.personAvatar(reference) }
    }

    suspend fun cameraCapabilities(id: String): CameraCapabilities {
        val active = client ?: return CameraCapabilities.None
        return try {
            active.cameraCapabilities(id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            CameraCapabilities.None
        }
    }

    suspend fun nativeCamera(id: String, talk: Boolean): NativeCameraSignaling {
        val active = client ?: throw HaProblem("Home Assistant isn't connected")
        return active.nativeCamera(id, talk)
    }

    suspend fun cameraIntercom(stream: String): HttpUrl {
        val active = client ?: throw HaProblem("Home Assistant isn't connected")
        return active.intercomSource(stream)
    }

    suspend fun cameraStream(id: String): CameraStream {
        val active = client ?: throw HaProblem("Home Assistant isn't connected")
        val stream = active.cameraStream(id)
        if (client !== active) throw HaProblem("The Home Assistant connection changed")
        return stream
    }

    fun loadGraph(id: String, force: Boolean) = trends.refresh(id, force)

    fun loadCatalogue() = session.loadCatalogue()

    private fun setupClient(credentials: HaCredentials, remote: SavedRemote? = null) {
        commands.cancel()
        agenda.keep(emptySet())
        trends.keep(emptySet())
        images.close()
        val previewFolder = getApplication<Application>().cacheDir.resolve("camera-previews")
        val account = previewKey(credentials.server.toString(), credentials.token)
        val previewBudget = (if (lowImageMemory) 4 else 8) * 1024 * 1024L
        images = PanelImages(viewModelScope, lowImageMemory, CameraPreviewFiles(previewFolder, account, previewBudget))
        musicPages.evictAll()
        roomControlsRequested = _ui.value.page == Page.ROOMS
        _ui.update { it.copy(
            entities = emptyMap(), lastKnown = emptyMap(), lastUpdateMillis = null, layout = RoomLayout(it.config),
            link = Link.CONNECTING, serverAddress = credentials.server.toString(),
            remoteName = remote?.name,
            brightnessPercent = null,
            keepAwakeOverride = null,
            remoteState = if (remote == null) PanelRemoteState.DISABLED else PanelRemoteState.CONNECTING,
        ) }
        val active = HaClient(credentials, viewModelScope)
        session.replace(active, _ui.value.liveEntityIds(roomControlsRequested), remote?.webhookId)
        updateSelection()
    }

    private fun updateConnection(state: HaConnectionState) {
        val (link, entities) = state
        val previous = _ui.value
        _ui.update { it.copy(link = link, entities = entities, lastKnown = state.lastKnown, lastUpdateMillis = state.lastUpdateMillis) }
        if (link != Link.ONLINE) {
            if (previous.link == Link.ONLINE) {
                commands.cancel()
                trends.pause()
            }
            return
        }
        if (previous.link != Link.ONLINE && previous.catalogue.entries.isEmpty() &&
            (previous.editor || previous.page == Page.ROOMS || previous.config.roomIds?.isNotEmpty() == true)
        ) loadCatalogue()
        val list = previous.agendaOpen?.takeIf { it.startsWith("todo.") }
        if (list != null && (previous.link != Link.ONLINE || previous.entities[list]?.state != entities[list]?.state)) {
            loadAgenda(list, force = true)
        }
    }

    private fun applyRemoteCommand(command: PanelCommand) {
        val current = _ui.value
        if (command is PanelCommand.LaunchApp) {
            if (!current.acceptsRemoteCommands) return
            requestAppLaunch(command.packageName)
            return
        }
        val next = current.remoteCommand(command, SystemClock.elapsedRealtime())
        if (next == current) return
        _ui.value = next
        if (command is PanelCommand.SetBrightness || command is PanelCommand.KeepAwake) return
        if (next.page == Page.ROOMS && !next.hasViewer && !next.clock && !next.screenBlank) showRoomControls()
        if (next.screenBlank != current.screenBlank ||
            (next.viewer is PanelViewer.Vacuum) != (current.viewer is PanelViewer.Vacuum)
        ) updateLiveSelection()
        if (next.showingDashboard) touch() else cancelIdle()
    }

    fun openApp(packageName: String) {
        if (_ui.value.showingDashboard) requestAppLaunch(packageName)
    }

    private fun requestAppLaunch(packageName: String) {
        val current = _ui.value
        val shortcut = current.appShortcut(packageName) ?: return
        if (!shortcut.requiresAppPin) {
            launchApp(packageName, current.label(shortcut))
        } else if (current.showingDashboard && !appLaunchBlocked()) {
            cancelIdle()
            _ui.update { it.copy(unlocking = true, appUnlockPackage = packageName, error = null) }
            touch()
        }
    }

    private fun appLaunchBlocked(): Boolean {
        if (!session.interactive) return true
        val message = getApplication<Application>().panelTaskMode.restriction("open another app") ?: return false
        _ui.update { it.copy(error = message) }
        return true
    }

    private fun launchApp(packageName: String, label: String) {
        if (appLaunchBlocked()) return
        runCatching { getApplication<Application>().openPanelApp(packageName) }
            .onFailure { _ui.update { it.copy(error = "$label couldn't open") } }
    }

    private fun updateSelection() {
        val current = _ui.value
        val agendas = mutableSetOf<String>()
        val trends = mutableSetOf<String>()
        for (tile in current.config.favourites) {
            if (tile.kind.isAgenda) agendas += tile.entity
            if (tile.kind == TileKind.TREND) trends += tile.entity
        }
        agenda.keep(agendas)
        this.trends.keep(trends)
        updateLiveSelection()
    }

    private fun updateLiveSelection() {
        client?.select(_ui.value.liveEntityIds(roomControlsRequested))
    }

    private suspend inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            reportFailure(error)
        }
    }

    private fun reportFailure(error: Exception) {
        val message = when (error) {
            is HaProblem, is PanelStoreProblem, is IllegalArgumentException -> error.message
            else -> null
        } ?: "Flick Panel couldn't complete this request"
        _ui.update { it.copy(error = message) }
    }
}
