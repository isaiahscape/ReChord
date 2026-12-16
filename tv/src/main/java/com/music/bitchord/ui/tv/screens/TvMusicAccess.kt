package com.music.bitchord.ui.tv.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.session.MediaController
import com.music.bitchord.R
import com.music.bitchord.data.LocalMediaRepository
import com.music.bitchord.data.model.Song
import com.music.bitchord.download.Downloads
import com.music.bitchord.playback.playSongs
import com.music.bitchord.ui.isUnavailable
import kotlinx.coroutines.launch

/** Whether the app may read the music on this TV, and how to ask for it. */
internal class TvMusicAccess(val granted: Boolean, val request: () -> Unit)

/**
 * The music permission. [onAnswered] runs after every answer, a refusal
 * included: a USB drive can be readable without it. Once Android stops showing
 * its own prompt, asking again opens the app's page in the TV's settings, and a
 * change made there is picked up on the way back.
 */
@Composable
internal fun rememberTvMusicAccess(onAnswered: () -> Unit): TvMusicAccess {
    val context = LocalContext.current
    val answered by rememberUpdatedState(onAnswered)
    var granted by remember { mutableStateOf(LocalMediaRepository.hasStoragePermission(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        refused = !allowed
        answered()
    }
    LifecycleResumeEffect(Unit) {
        val allowed = LocalMediaRepository.hasStoragePermission(context)
        if (allowed && !granted) {
            granted = true
            answered()
        }
        onPauseOrDispose { }
    }
    return TvMusicAccess(granted) {
        val promptGone = refused &&
            (context as? Activity)?.shouldShowRequestPermissionRationale(permission) == false
        when {
            granted -> answered()
            promptGone -> runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ),
                )
            }
            else -> launcher.launch(permission)
        }
    }
}

/**
 * Plays a list from one of its rows and opens the player. Rows kept from an
 * online catalogue, with no copy on this device, are left out of the queue;
 * selecting one says so instead of starting something else.
 */
@Composable
internal fun rememberTvPlay(
    mediaController: MediaController?,
    onNavigateToNowPlaying: () -> Unit,
): (List<Song>, Int) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return play@{ songs, index ->
        val saved = Downloads.saved.value.keys
        val selected = songs.getOrNull(index) ?: return@play
        if (isUnavailable(selected, saved)) {
            Toast.makeText(context, R.string.song_info_unavailable, Toast.LENGTH_SHORT).show()
            return@play
        }
        // Counted rather than searched for: the same song can be listed twice.
        val start = songs.take(index).count { !isUnavailable(it, saved) }
        val playable = songs.filterNot { isUnavailable(it, saved) }
        scope.launch { mediaController?.playSongs(playable, start) }
        onNavigateToNowPlaying()
    }
}
