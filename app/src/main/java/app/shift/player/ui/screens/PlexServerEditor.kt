package app.shift.player.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.shift.player.BuildConfig
import app.shift.player.R
import app.shift.player.data.sources.SourceConfig
import app.shift.player.data.sources.SourceKind
import app.shift.player.data.sources.SourceRegistry
import app.shift.player.data.sources.server.MediaServerException
import app.shift.player.data.sources.server.MediaServerIds
import app.shift.player.data.sources.server.MediaServerTokens
import app.shift.player.data.sources.server.ServerSession
import app.shift.player.data.sources.server.plex.PlexAuth
import app.shift.player.data.sources.server.plex.PlexClient
import app.shift.player.data.sources.server.plex.PlexConnections
import app.shift.player.ui.components.AlertAction
import app.shift.player.ui.components.AlertBody
import app.shift.player.ui.components.AlertButtons
import app.shift.player.ui.components.AlertChoiceRow
import app.shift.player.ui.components.AlertHeader
import app.shift.player.ui.components.AlertScaffold
import app.shift.player.ui.components.AlertSwitchRow
import app.shift.player.ui.components.EditorField
import app.shift.player.ui.components.ServerEditorAlert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Adding or editing a Plex server.
 *
 * Two ways in, as the listener chooses:
 * - "Sign in with Plex": Plex's own sign-in page opens in the browser; once
 *   approved, the account's servers are listed, and the chosen one is reached
 *   at the first of its addresses that answers. Only the server's own token is
 *   kept, encrypted; the Plex password never passes through Shift.
 * - "Use a server token": an address and a token typed in, with no contact
 *   with Plex's account service at all.
 *
 * A saved server opens on its switches (report plays, and the relay for one
 * found through an account), with "Sign in again" to start over.
 */
@Composable
internal fun PlexServerEditor(
    config: SourceConfig,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onDelete: () -> Unit,
    scope: CoroutineScope,
) {
    val isNew = SourceRegistry.config(config.id) == null
    val saved = remember { MediaServerTokens.session(config.id) }
    var step by remember { mutableStateOf(if (isNew) PlexStep.CHOOSE else PlexStep.SETTINGS) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsGood by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf<PlexAuth.Pin?>(null) }
    var account by remember { mutableStateOf<PlexAuth.Account?>(null) }
    var servers by remember { mutableStateOf<List<PlexAuth.Server>>(emptyList()) }
    var baseUrl by remember { mutableStateOf(config.baseUrl.takeIf { saved?.connections.isNullOrEmpty() }.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var reportPlays by remember { mutableStateOf(config.reportPlays) }
    var allowRelay by remember { mutableStateOf(config.allowRelay) }

    val uriHandler = LocalUriHandler.current
    val appVersion = BuildConfig.VERSION_NAME
    // One client id per install, as Plex asks: it names this phone in the account's device list.
    val clientId = remember { saved?.deviceId?.takeIf { it.isNotBlank() } ?: MediaServerTokens.installId }
    val noStorage = stringResource(R.string.server_storage_unavailable)
    val noServers = stringResource(R.string.plex_no_servers)
    val unreachable = stringResource(R.string.plex_unreachable)
    val timedOut = stringResource(R.string.plex_sign_in_timed_out)
    val connected = stringResource(R.string.connected)
    val version = stringResource(R.string.server_version)

    fun fail(e: Throwable) {
        if (e is CancellationException) throw e
        statusIsGood = false
        status = (e as? MediaServerException)?.message ?: e.message ?: e.javaClass.simpleName
        busy = false
    }

    fun store(session: ServerSession, address: String, serverName: String) {
        val savedId = SourceRegistry.addMediaServer(
            config.copy(
                kind = SourceKind.PLEX,
                baseUrl = address,
                label = config.label.ifBlank { serverName },
                reportPlays = reportPlays,
                allowRelay = allowRelay,
            ),
            session,
        )
        token = ""
        busy = false
        if (savedId == null) { statusIsGood = false; status = noStorage; return }
        // Signed in to another account or server: that is this entry now.
        if (!isNew && savedId != config.id) SourceRegistry.remove(config.id)
        onSaved()
    }

    fun connect(server: PlexAuth.Server) {
        val who = account ?: return
        busy = true
        status = null
        scope.launch {
            runCatching {
                val headers = PlexClient.headers(clientId, appVersion, server.accessToken)
                PlexConnections.choose(server.connections, allowRelay, server.machineId, headers)
                    ?: throw MediaServerException(unreachable)
            }.onSuccess { connection ->
                store(
                    ServerSession(
                        token = server.accessToken,
                        userId = who.id,
                        userName = who.name,
                        serverId = server.machineId,
                        deviceId = clientId,
                        connections = server.connections,
                    ),
                    connection.uri,
                    server.name,
                )
            }.onFailure(::fail)
        }
    }

    fun startSignIn() {
        if (!MediaServerTokens.canStore) { statusIsGood = false; status = noStorage; return }
        busy = true
        status = null
        scope.launch {
            runCatching { PlexAuth.startPin(clientId, appVersion) }
                .onSuccess { started ->
                    pin = started
                    busy = false
                    step = PlexStep.WAITING
                    runCatching { uriHandler.openUri(PlexAuth.signInPage(clientId, started)) }
                }
                .onFailure(::fail)
        }
    }

    /** A token-mode client for what is typed, before anything is saved. */
    fun typedClient() = PlexClient(
        baseUrl,
        ServerSession(token = token.trim(), userId = "", userName = "", serverId = "", deviceId = clientId),
        appVersion,
        allowRelay = false,
    )

    when (step) {
        PlexStep.CHOOSE -> AlertScaffold(onDismiss = { if (!busy) onDismiss() }) {
            AlertHeader(
                title = stringResource(R.string.add_plex),
                message = status ?: stringResource(R.string.plex_add_description),
                messageColor = if (status != null) androidx.compose.material3.MaterialTheme.colorScheme.error
                else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AlertBody {
                AlertChoiceRow(
                    label = stringResource(R.string.plex_sign_in),
                    detail = stringResource(R.string.plex_sign_in_detail),
                    checked = false,
                    onClick = ::startSignIn,
                    first = true,
                    last = false,
                    enabled = !busy,
                )
                AlertChoiceRow(
                    label = stringResource(R.string.plex_use_token),
                    detail = stringResource(R.string.plex_use_token_detail),
                    checked = false,
                    onClick = { status = null; step = PlexStep.TOKEN },
                    first = false,
                    last = true,
                    enabled = !busy,
                )
            }
            AlertButtons {
                AlertAction(label = stringResource(R.string.cancel), emphasised = false, onClick = onDismiss, enabled = !busy, closes = true)
            }
        }

        PlexStep.WAITING -> {
            val waiting = pin
            AlertScaffold(onDismiss = { pin = null; step = PlexStep.CHOOSE }) {
                AlertHeader(
                    title = stringResource(R.string.plex_waiting_title),
                    message = stringResource(R.string.plex_waiting),
                )
                AlertButtons {
                    AlertAction(
                        label = stringResource(R.string.cancel),
                        emphasised = false,
                        onClick = { pin = null; step = PlexStep.CHOOSE },
                    )
                    if (waiting != null) {
                        AlertAction(
                            label = stringResource(R.string.plex_open_again),
                            emphasised = true,
                            onClick = { runCatching { uriHandler.openUri(PlexAuth.signInPage(clientId, waiting)) } },
                        )
                    }
                }
            }
            // Polled every two seconds for up to five minutes, as long as this
            // alert is up; leaving it stops the polling. The PIN expires on
            // Plex's side, which ends it too.
            if (waiting != null) {
                LaunchedEffect(waiting) {
                    repeat(PIN_POLLS) {
                        delay(PIN_POLL_MS)
                        val granted = try {
                            PlexAuth.pinToken(clientId, appVersion, waiting)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: MediaServerException) {
                            if (e.notFound) { pin = null; step = PlexStep.CHOOSE; statusIsGood = false; status = timedOut; return@LaunchedEffect }
                            null
                        }
                        if (granted != null) {
                            // Fetched on the screen's scope, not this effect's:
                            // leaving the waiting step ends this effect, and must
                            // not cut the lookup short.
                            busy = true
                            step = PlexStep.PICK
                            pin = null
                            scope.launch {
                                runCatching {
                                    PlexAuth.account(clientId, appVersion, granted) to PlexAuth.servers(clientId, appVersion, granted)
                                }.onSuccess { (who, found) ->
                                    account = who
                                    servers = found
                                    busy = false
                                    when (found.size) {
                                        0 -> { step = PlexStep.CHOOSE; statusIsGood = false; status = noServers }
                                        1 -> connect(found.single())
                                        else -> Unit
                                    }
                                }.onFailure { failure ->
                                    if (failure is CancellationException) throw failure
                                    step = PlexStep.CHOOSE
                                    fail(failure)
                                }
                            }
                            return@LaunchedEffect
                        }
                    }
                    pin = null
                    step = PlexStep.CHOOSE
                    statusIsGood = false
                    status = timedOut
                }
            }
        }

        PlexStep.PICK -> AlertScaffold(onDismiss = { if (!busy) onDismiss() }) {
            AlertHeader(
                title = stringResource(R.string.plex_pick_server),
                message = status,
                messageColor = androidx.compose.material3.MaterialTheme.colorScheme.error,
            )
            AlertBody {
                servers.forEachIndexed { index, server ->
                    AlertChoiceRow(
                        label = server.name,
                        detail = if (server.owned) null else stringResource(R.string.plex_shared),
                        checked = false,
                        onClick = { connect(server) },
                        first = index == 0,
                        last = index == servers.lastIndex,
                        enabled = !busy,
                    )
                }
            }
            AlertButtons {
                AlertAction(label = stringResource(R.string.cancel), emphasised = false, onClick = onDismiss, enabled = !busy, closes = true)
            }
        }

        PlexStep.TOKEN -> ServerEditorAlert(
            title = stringResource(R.string.add_plex),
            description = stringResource(R.string.plex_token_description),
            fields = listOf(
                EditorField(
                    value = baseUrl,
                    onChange = { baseUrl = it; status = null },
                    placeholder = "http://192.168.1.10:32400",
                    keyboardType = KeyboardType.Uri,
                ),
                EditorField(
                    value = token,
                    onChange = { token = it; status = null },
                    placeholder = stringResource(R.string.plex_token),
                    keyboardType = KeyboardType.Password,
                    isPassword = true,
                ),
            ),
            status = status,
            statusIsGood = statusIsGood,
            testing = busy,
            canSubmit = baseUrl.isNotBlank(),
            onTest = {
                busy = true
                status = null
                scope.launch {
                    runCatching { typedClient().serverInfo() }
                        .onSuccess { info ->
                            statusIsGood = true
                            status = listOfNotNull(connected, info.name, info.version?.let { String.format(version, it) })
                                .joinToString(" · ")
                            busy = false
                        }
                        .onFailure(::fail)
                }
            },
            onSave = {
                if (!MediaServerTokens.canStore) {
                    statusIsGood = false
                    status = noStorage
                } else {
                    busy = true
                    status = null
                    scope.launch {
                        runCatching {
                            val client = typedClient()
                            val info = client.serverInfo()
                            // The library list needs whatever access the token gives.
                            client.checkSession()
                            info
                        }.onSuccess { info ->
                            val typed = token.trim()
                            store(
                                ServerSession(
                                    token = typed,
                                    userId = MediaServerIds.tokenAccountId(typed),
                                    userName = "",
                                    serverId = info.id,
                                    deviceId = clientId,
                                ),
                                baseUrl.trim(),
                                info.name,
                            )
                        }.onFailure(::fail)
                    }
                }
            },
            removeLabel = stringResource(R.string.remove_source),
            onRemove = if (isNew) null else onDelete,
            onDismiss = onDismiss,
        )

        PlexStep.SETTINGS -> AlertScaffold(onDismiss = onDismiss) {
            AlertHeader(
                title = config.displayName,
                message = listOfNotNull(SourceKind.PLEX.label, config.userName?.ifBlank { null }).joinToString(" · "),
            )
            AlertBody {
                val viaAccount = !saved?.connections.isNullOrEmpty()
                AlertSwitchRow(
                    label = stringResource(R.string.server_report_plays),
                    detail = stringResource(R.string.server_report_plays_detail),
                    checked = reportPlays,
                    onCheckedChange = { on ->
                        reportPlays = on
                        SourceRegistry.config(config.id)?.let { SourceRegistry.update(it.copy(reportPlays = on)) }
                    },
                    first = true,
                    last = !viaAccount,
                )
                // Only a server found through an account has relay addresses to use.
                if (viaAccount) {
                    AlertSwitchRow(
                        label = stringResource(R.string.plex_allow_relay),
                        detail = stringResource(R.string.plex_allow_relay_detail),
                        checked = allowRelay,
                        onCheckedChange = { on ->
                            allowRelay = on
                            SourceRegistry.config(config.id)?.let { SourceRegistry.update(it.copy(allowRelay = on)) }
                        },
                        first = false,
                        last = true,
                    )
                }
            }
            AlertButtons {
                AlertAction(
                    label = stringResource(R.string.remove_source),
                    emphasised = false,
                    destructive = true,
                    onClick = onDelete,
                    closes = true,
                )
                AlertAction(
                    label = stringResource(R.string.server_sign_in_again),
                    emphasised = false,
                    onClick = { status = null; step = PlexStep.CHOOSE },
                )
                AlertAction(label = stringResource(R.string.done), emphasised = true, onClick = onDismiss, closes = true)
            }
        }
    }
}

private enum class PlexStep { CHOOSE, WAITING, PICK, TOKEN, SETTINGS }

private const val PIN_POLL_MS = 2_000L
private const val PIN_POLLS = 150
