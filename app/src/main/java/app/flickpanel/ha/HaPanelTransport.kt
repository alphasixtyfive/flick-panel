package app.flickpanel.ha

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

internal interface DeviceCommandTarget {
    val connectionState: StateFlow<HaConnectionState>

    suspend fun command(entity: String, domain: String, service: String, values: JSONObject = JSONObject())
}

internal interface HaPanelTransport : DeviceCommandTarget {
    val panelRemoteState: StateFlow<PanelRemoteState>
    val panelCommands: Flow<PanelCommand>

    fun start()
    fun stop()
    fun retry()
    fun select(ids: Set<String>)
    fun setPanelWebhook(webhookId: String?)
    suspend fun catalogue(): Catalogue
    suspend fun history(entity: String): GraphHistory
}
