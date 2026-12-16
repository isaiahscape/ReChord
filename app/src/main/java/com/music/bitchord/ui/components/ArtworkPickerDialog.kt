package com.music.bitchord.ui.components

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.music.bitchord.R
import com.music.bitchord.data.ArtworkSearchRepository
import com.music.bitchord.data.LocalFileOps
import com.music.bitchord.data.LocalTagWriter
import com.music.bitchord.data.NormalizedJpeg
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import kotlinx.coroutines.launch

/** Target payload for [ArtworkPickerDialog] — either a single local song or a whole local album. */
data class ArtworkEditRequest(
    val songs: List<Song>,
    val title: String,
    val currentCoverUrl: String?,
    val albumMode: Boolean,
)

/** Picks an image on this device as the cover of one local song or a whole local album. */
@Composable
internal fun ArtworkPickerDialog(
    request: ArtworkEditRequest,
    onApplied: (List<Song>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val useGlass = LocalLiquidGlassEnabled.current && isGlassSupported() && !reduceDynamicBlur

    var preview by remember(request) { mutableStateOf<Uri?>(null) }
    var saving by remember { mutableStateOf(false) }
    var progressDone by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(request.songs.size) }
    var pendingJpeg by remember { mutableStateOf<NormalizedJpeg?>(null) }

    val hasCustomOverride = remember(request.songs) {
        request.songs.any { LocalTagWriter.hasCustomArtworkOverride(it) }
    }

    fun executeBatchSave(
        jpeg: NormalizedJpeg,
        afterGrant: Boolean,
        launchPermission: (IntentSenderRequest) -> Unit,
    ) {
        saving = true
        progressDone = 0
        progressTotal = request.songs.size
        scope.launch {
            val res = LocalTagWriter.saveArtworkBatch(
                context = context,
                songs = request.songs,
                jpeg = jpeg,
                afterSystemGrant = afterGrant,
                onProgress = { done, total ->
                    progressDone = done
                    progressTotal = total
                },
            )
            when (res) {
                is LocalTagWriter.BatchArtworkResult.Saved -> {
                    saving = false
                    val msg = if (res.embeddedCount > 0) {
                        context.getString(R.string.artwork_updated)
                    } else {
                        context.getString(R.string.artwork_updated_app_only)
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    onApplied(res.updatedSongs)
                    onDismiss()
                }
                is LocalTagWriter.BatchArtworkResult.NeedsWritePermission -> {
                    saving = false
                    val pi = LocalFileOps.createWriteRequestIntent(context, res.mediaUris)
                    if (pi != null) {
                        pendingJpeg = jpeg
                        launchPermission(IntentSenderRequest.Builder(pi.intentSender).build())
                    } else {
                        // Fall back cleanly to app-only if system write dialog is unavailable.
                        executeBatchSave(jpeg, afterGrant = true, launchPermission = launchPermission)
                    }
                }
                is LocalTagWriter.BatchArtworkResult.Error -> {
                    saving = false
                    Toast.makeText(context, R.string.artwork_update_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun executeResetAppOnly() {
        saving = true
        scope.launch {
            when (val res = LocalTagWriter.clearCustomArtworkOverrides(context, request.songs)) {
                is LocalTagWriter.BatchArtworkResult.Saved -> {
                    saving = false
                    Toast.makeText(context, R.string.artwork_reset_done, Toast.LENGTH_SHORT).show()
                    onApplied(res.updatedSongs)
                    onDismiss()
                }
                else -> {
                    saving = false
                    Toast.makeText(context, R.string.artwork_update_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val writePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val jpeg = pendingJpeg
        pendingJpeg = null
        if (jpeg == null) return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            executeBatchSave(jpeg, afterGrant = true) {}
        } else {
            // User declined system file-write dialog: fall back safely to app-only so their choice isn't lost.
            executeBatchSave(jpeg, afterGrant = true) {}
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            preview = uri
        }
    }

    val fallbackContentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            preview = uri
        }
    }

    fun launchPhotoPicker() {
        runCatching {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }.onFailure {
            runCatching { fallbackContentLauncher.launch("image/*") }
        }
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val isLandscape = maxWidth >= 560.dp && maxHeight < maxWidth
            val dialogWidth = if (isLandscape) (maxWidth * 0.90f).coerceAtMost(680.dp) else maxWidth.coerceAtMost(500.dp)
            val dialogMaxHeight = (maxHeight * 0.92f).coerceAtMost(if (isLandscape) 520.dp else 720.dp)

            val dialogShape = RoundedCornerShape(24.dp)
            Surface(
                modifier = Modifier
                    .width(dialogWidth)
                    .heightIn(max = dialogMaxHeight)
                    .then(if (useGlass) Modifier.liquidGlassRim(dialogShape) else Modifier),
                shape = dialogShape,
                color = if (useGlass) scheme.surface.copy(alpha = 0.86f) else scheme.surface,
                contentColor = scheme.onSurface,
                border = BorderStroke(
                    if (useGlass) GLASS_EDGE_WIDTH else 1.dp,
                    if (useGlass) GLASS_EDGE_COLOR else scheme.outline,
                ),
                tonalElevation = 0.dp,
            ) {
                Column(Modifier.padding(16.dp)) {
                    // Header: current cover thumbnail + title + close
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!request.currentCoverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = request.currentCoverUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    if (request.albumMode) R.string.change_album_art else R.string.change_artwork,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = if (request.albumMode && request.songs.size > 1) {
                                "${request.title} · ${stringResource(R.string.artwork_tracks_count, request.songs.size)}"
                            } else {
                                request.title
                            }
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { if (!saving) onDismiss() }, enabled = !saving) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    val activePreview = preview
                    if (activePreview != null) {
                        // Confirmation & Apply preview screen (scrollable on short screens)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isLandscape) 156.dp else 220.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(scheme.surfaceVariant)
                                    .border(1.dp, scheme.outline, RoundedCornerShape(16.dp)),
                            ) {
                                AsyncImage(
                                    model = activePreview,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            if (saving) {
                                Spacer(Modifier.height(14.dp))
                                if (progressTotal > 1) {
                                    LinearProgressIndicator(
                                        progress = { (progressDone.toFloat() / progressTotal.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = scheme.primary,
                                        trackColor = scheme.onSurface.copy(alpha = 0.14f),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = stringResource(R.string.artwork_updating_progress, progressDone, progressTotal),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = scheme.onSurfaceVariant,
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = scheme.primary,
                                        trackColor = scheme.onSurface.copy(alpha = 0.14f),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            TextButton(
                                onClick = { preview = null },
                                enabled = !saving,
                                colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface),
                            ) {
                                Text(stringResource(R.string.back), maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    saving = true
                                    scope.launch {
                                        val normalized = ArtworkSearchRepository.decodeAndNormalizeJpeg(context, activePreview)
                                        if (normalized == null) {
                                            saving = false
                                            Toast.makeText(context, R.string.artwork_update_failed, Toast.LENGTH_SHORT).show()
                                            return@launch
                                        }
                                        executeBatchSave(
                                            jpeg = normalized,
                                            afterGrant = false,
                                            launchPermission = { writePermissionLauncher.launch(it) },
                                        )
                                    }
                                },
                                enabled = !saving,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = scheme.primary,
                                    contentColor = scheme.onPrimary,
                                ),
                            ) {
                                Text(stringResource(R.string.artwork_apply), maxLines = 1, softWrap = false)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val pillBg = if (useGlass) glassIndicatorColor() else scheme.onSurface.copy(alpha = 0.09f)
                            val pillBorder = if (useGlass) GLASS_EDGE_COLOR else scheme.outline
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .clip(CircleShape)
                                    .background(pillBg)
                                    .then(if (useGlass) Modifier.liquidGlassRim(CircleShape) else Modifier)
                                    .border(if (useGlass) GLASS_EDGE_WIDTH else 1.dp, pillBorder, CircleShape)
                                    .clickable(enabled = !saving, onClick = ::launchPhotoPicker)
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = scheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.choose_from_device),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (hasCustomOverride) {
                                TextButton(
                                    onClick = ::executeResetAppOnly,
                                    enabled = !saving,
                                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface),
                                ) {
                                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.reset_cover), maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        if (saving) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = scheme.primary,
                                trackColor = scheme.onSurface.copy(alpha = 0.14f),
                            )
                        }
                    }
                }
            }
        }
    }
}
