package app.shift.player.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.shift.player.BuildConfig
import app.shift.player.R
import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceRegistry
import app.shift.player.data.sources.server.MediaServerException
import app.shift.player.data.sources.server.MediaServerTokens
import app.shift.player.data.sources.server.ServerSession
import app.shift.player.data.sources.server.jellyfin.JellyfinAuth
import app.shift.player.ui.components.AlertAction
import app.shift.player.ui.components.AlertButtons
import app.shift.player.ui.components.AlertHeader
import app.shift.player.ui.components.AlertScaffold
import app.shift.player.ui.components.AlertSwitchRow
import app.shift.player.ui.components.EditorField
import app.shift.player.ui.components.ServerEditorAlert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Adding or editing a Jellyfin server: address, user name and password, with
 * Test and Save, in the same alert every other server editor uses.
 *
 * Save signs in. The password is sent to the server once and dropped from
 * this screen's state straight after; only the access token the server hands
 * back is kept, encrypted, in [MediaServerTokens]. Leaving the user name empty
 * signs in with Quick Connect instead: Shift shows a code and the listener
 * approves it in Jellyfin.
 */
@Composable
internal fun MediaServerEditor(
    config: SourceConfig,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onDelete: () -> Unit,
    scope: CoroutineScope,
) {
    val isNew = SourceRegistry.config(config.id) == null
    var baseUrl by remember { mutableStateOf(config.baseUrl) }
    var userName by remember { mutableStateOf(config.userName.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var reportPlays by remember { mutableStateOf(config.reportPlays) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsGood by remember { mutableStateOf(false) }
    /** The Quick Connect code on screen and the secret it is polled with, while one is pending. */
    var quickConnect by remember { mutableStateOf<Pair<String, String>?>(null) }

    val connected = stringResource(R.string.connected)
    val noStorage = stringResource(R.string.server_storage_unavailable)
    val quickConnectOff = stringResource(R.string.quick_connect_off)
    val version = stringResource(R.string.server_version)
    val timedOut = stringResource(R.string.quick_connect_timed_out)
    val appVersion = BuildConfig.VERSION_NAME
    // Kept for an edit, so the server sees the same device sign in again.
    val deviceId = remember {
        MediaServerTokens.session(config.id)?.deviceId?.takeIf { it.isNotBlank() }
            ?: JellyfinAuth.newDeviceId(MediaServerTokens.installId)
    }

    fun fail(e: Throwable) {
        statusIsGood = false
        status = (e as? MediaServerException)?.message ?: e.message ?: e.javaClass.simpleName
        busy = false
    }

    fun store(session: ServerSession, serverName: String) {
        val savedId = SourceRegistry.addMediaServer(
            config.copy(baseUrl = baseUrl.trim(), label = config.label.ifBlank { serverName }, reportPlays = reportPlays),
            session,
        )
        password = ""
        busy = false
        if (savedId == null) { statusIsGood = false; status = noStorage; return }
        // Edited into another account or another server: that is this entry
        // now, so the old one goes rather than being searched alongside it.
        if (!isNew && savedId != config.id) SourceRegistry.remove(config.id)
        onSaved()
    }

    fun test() {
        busy = true
        status = null
        scope.launch {
            runCatching { JellyfinAuth.serverInfo(baseUrl, deviceId, appVersion) }
                .onSuccess { info ->
                    statusIsGood = true
                    status = listOfNotNull(connected, info.name, info.version?.let { String.format(version, it) })
                        .joinToString(" · ")
                    busy = false
                }
                .onFailure(::fail)
        }
    }

    fun save() {
        if (!MediaServerTokens.canStore) { statusIsGood = false; status = noStorage; return }
        busy = true
        status = null
        scope.launch {
            runCatching {
                val info = JellyfinAuth.serverInfo(baseUrl, deviceId, appVersion)
                if (userName.isBlank()) {
                    if (!JellyfinAuth.quickConnectEnabled(baseUrl, deviceId, appVersion)) {
                        throw MediaServerException(quickConnectOff)
                    }
                    quickConnect = JellyfinAuth.quickConnectStart(baseUrl, deviceId, appVersion)
                    null
                } else {
                    JellyfinAuth.signIn(baseUrl, deviceId, appVersion, userName.trim(), password) to info
                }
            }.onSuccess { result ->
                if (result == null) busy = false
                else store(result.first.copy(serverId = result.first.serverId.ifBlank { result.second.id }), result.second.name)
            }.onFailure(::fail)
        }
    }

    val pending = quickConnect
    if (pending != null) {
        QuickConnectAlert(
            code = pending.first,
            onCancel = { quickConnect = null },
        )
        // Polled every five seconds, as Jellyfin's own clients do, for up to
        // five minutes; leaving the alert cancels it.
        LaunchedEffect(pending) {
            repeat(QUICK_CONNECT_POLLS) {
                delay(QUICK_CONNECT_POLL_MS)
                val approved = runCatching {
                    JellyfinAuth.quickConnectApproved(baseUrl, deviceId, appVersion, pending.second)
                }.getOrDefault(false)
                if (approved) {
                    runCatching {
                        val info = JellyfinAuth.serverInfo(baseUrl, deviceId, appVersion)
                        JellyfinAuth.quickConnectFinish(baseUrl, deviceId, appVersion, pending.second) to info
                    }.onSuccess { (session, info) ->
                        quickConnect = null
                        store(session.copy(serverId = session.serverId.ifBlank { info.id }), info.name)
                    }.onFailure { failure ->
                        if (failure is kotlinx.coroutines.CancellationException) throw failure
                        quickConnect = null
                        fail(failure)
                    }
                    return@LaunchedEffect
                }
            }
            quickConnect = null
            statusIsGood = false
            status = timedOut
        }
        return
    }

    ServerEditorAlert(
        title = if (isNew) stringResource(R.string.add_jellyfin) else config.displayName,
        description = stringResource(R.string.jellyfin_description),
        fields = listOf(
            EditorField(
                value = baseUrl,
                onChange = { baseUrl = it; status = null },
                placeholder = "http://192.168.1.10:8096",
                keyboardType = KeyboardType.Uri,
            ),
            EditorField(
                value = userName,
                onChange = { userName = it; status = null },
                placeholder = stringResource(R.string.server_username),
            ),
            EditorField(
                value = password,
                onChange = { password = it; status = null },
                placeholder = stringResource(R.string.server_password),
                keyboardType = KeyboardType.Password,
                isPassword = true,
            ),
        ),
        status = status,
        statusIsGood = statusIsGood,
        testing = busy,
        canSubmit = baseUrl.isNotBlank(),
        onTest = ::test,
        onSave = ::save,
        removeLabel = stringResource(R.string.remove_source),
        onRemove = if (isNew) null else onDelete,
        onDismiss = onDismiss,
        extra = {
            AlertSwitchRow(
                label = stringResource(R.string.server_report_plays),
                detail = stringResource(R.string.server_report_plays_detail),
                checked = reportPlays,
                onCheckedChange = { on ->
                    reportPlays = on
                    // A server already saved takes it at once: no new sign-in for a switch.
                    if (!isNew) SourceRegistry.config(config.id)?.let { SourceRegistry.update(it.copy(reportPlays = on)) }
                },
                first = true,
                last = true,
                enabled = !busy,
            )
        },
    )
}

/** The Quick Connect code to type into Jellyfin, shown while Shift waits for it to be approved. */
@Composable
private fun QuickConnectAlert(code: String, onCancel: () -> Unit) {
    AlertScaffold(onDismiss = onCancel) {
        AlertHeader(
            title = stringResource(R.string.quick_connect_title),
            message = stringResource(R.string.quick_connect_message, code),
        )
        AlertButtons {
            AlertAction(label = stringResource(R.string.cancel), emphasised = false, onClick = onCancel, closes = true)
        }
    }
}

private const val QUICK_CONNECT_POLL_MS = 5_000L
private const val QUICK_CONNECT_POLLS = 60
