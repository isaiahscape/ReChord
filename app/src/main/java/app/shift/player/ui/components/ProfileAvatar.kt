package app.shift.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shift.player.R
import app.shift.player.data.ProfilePhoto
import app.shift.player.data.listentogether.ListenTogether
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import java.util.Locale

/**
 * The listener's round picture: their profile photo, or the first letter of
 * [name] on a tinted disc, or a person glyph when there is no name either.
 */
@Composable
internal fun ProfileAvatar(name: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { ProfilePhoto.ensureLoaded(context) }
    val photo by ProfilePhoto.photo.collectAsStateWithLifecycle()
    val version by ProfilePhoto.version.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(scheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val initial = name.trim().firstOrNull()?.uppercase(Locale.getDefault())
        if (initial != null) {
            Text(
                text = initial,
                color = scheme.onPrimaryContainer,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.42f).sp,
                maxLines = 1,
            )
        } else {
            Icon(
                Icons.Rounded.Person,
                contentDescription = null,
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.6f),
            )
        }
        photo?.let { file ->
            val px = with(LocalDensity.current) { size.roundToPx() }.coerceIn(48, ProfilePhoto.SIDE)
            val request = remember(file, version, px) {
                ImageRequest.Builder(context)
                    .data(file)
                    .memoryCacheKey("profile-photo-$version-$px")
                    .diskCacheKey("profile-photo-$version")
                    .size(px)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Says the listener's name changed, so what shows it reads it again. The name
 * itself stays where Listen Together keeps it.
 */
internal object ProfileNameChanges {
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()
    fun changed() {
        _count.value += 1
    }
}

/** The listener's name as Listen Together and Replay know it; re-read whenever it is saved. */
@Composable
internal fun rememberProfileName(): String {
    val changes by ProfileNameChanges.count.collectAsStateWithLifecycle()
    return remember(changes) { ListenTogether.nickname() }
}

/** Opens the profile sheet, from the right end of the top bar: the listener's own picture. */
@Composable
fun TopBarProfileButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.profile)
    IconButton(onClick = onClick, modifier = modifier.semantics { contentDescription = label }) {
        ProfileAvatar(name = rememberProfileName(), size = 30.dp)
    }
}
