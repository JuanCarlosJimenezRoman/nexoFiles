package com.nexofiles.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.nexofiles.app.core.*
import kotlinx.coroutines.delay
import java.io.File

private fun clock(millis: Long): String {
    val s = millis / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniPlayer(audio: AudioPlayer) {
    val now = audio.now ?: return
    var expanded by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.glass, contentColor = MaterialTheme.colorScheme.onSurface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.hairline), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).clickable { expanded = true }) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.MusicNote, null)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                if (now.artist.isNotEmpty()) Text(now.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            PlayButton(audio, now)
            IconButton(onClick = audio::next, enabled = now.index < now.count - 1 || now.shuffle || now.repeat == Player.REPEAT_MODE_ALL) { Icon(Icons.Outlined.SkipNext, "Siguiente") }
            IconButton(onClick = audio::stop) { Icon(Icons.Outlined.Close, "Detener") }
        }
    }
    if (expanded) ModalBottomSheet(onDismissRequest = { expanded = false }) { NowPlayingSheet(audio, now) }
}
@Composable
private fun PlayButton(audio: AudioPlayer, now: NowPlaying) = IconButton(onClick = audio::toggle) {
    Icon(if (now.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (now.playing) "Pausar" else "Reproducir")
}

@Composable
private fun NowPlayingSheet(audio: AudioPlayer, now: NowPlaying) {
    var position by remember { mutableLongStateOf(audio.position()) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(now.path, now.playing) { while (true) { position = audio.position(); delay(500) } }
    val duration = audio.duration()
    val queue = remember(now.path, now.count) { audio.queue() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(now.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(now.artist.ifEmpty { File(now.path).parent.orEmpty() }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Slider(value = dragging ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f, onValueChange = { dragging = it }, enabled = duration > 0,
            onValueChangeFinished = { dragging?.let { position = (it * duration).toLong(); audio.seek(position) }; dragging = null })
        Row(Modifier.fillMaxWidth()) { Text(clock(dragging?.let { (it * duration).toLong() } ?: position), Modifier.weight(1f)); Text(clock(duration)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            val on = MaterialTheme.colorScheme.primary
            IconButton(onClick = audio::toggleShuffle) { Icon(Icons.Outlined.Shuffle, "Orden aleatorio", tint = if (now.shuffle) on else LocalContentColor.current) }
            IconButton(onClick = audio::previous) { Icon(Icons.Outlined.SkipPrevious, "Anterior") }
            PlayButton(audio, now)
            IconButton(onClick = audio::next) { Icon(Icons.Outlined.SkipNext, "Siguiente") }
            IconButton(onClick = audio::cycleRepeat) { Icon(if (now.repeat == Player.REPEAT_MODE_ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat, "Repetir", tint = if (now.repeat != Player.REPEAT_MODE_OFF) on else LocalContentColor.current) }
        }
        Text("Cola · ${now.index + 1} de ${now.count}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 8.dp))
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            itemsIndexed(queue) { index, (_, title) ->
                Text(title, Modifier.fillMaxWidth().clickable { audio.select(index) }.padding(vertical = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (index == now.index) FontWeight.Bold else null, color = if (index == now.index) MaterialTheme.colorScheme.primary else Color.Unspecified)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun AudioLibrary(vm: BrowserViewModel, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    LaunchedEffect(vm.permitted) { vm.loadTracks() }
    val tracks = vm.tracks
    val shown = remember(tracks, query) {
        val q = query.trim()
        tracks.orEmpty().filter { q.isEmpty() || it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) }
    }
    ToolScreen("Audio", if (tracks == null) "Leyendo la biblioteca…" else "${tracks.size} canciones y grabaciones", onClose, actions = {
        IconButton(onClick = { vm.audio.play(shown.shuffled(), 0) }, enabled = shown.isNotEmpty()) { Icon(Icons.Outlined.Shuffle, "Reproducir todo al azar") }
    }) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true, placeholder = { Text("Título, artista o álbum") }, leadingIcon = { Icon(Icons.Outlined.Search, null) })
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            if (tracks != null && shown.isEmpty()) item { Text(if (query.isNotBlank()) "Sin coincidencias" else if (vm.permitted) "No hay audio en este dispositivo" else "Permite el acceso para ver el audio del dispositivo", Modifier.padding(16.dp)) }
            itemsIndexed(shown, key = { _, t -> t.path }) { index, track ->
                Row(Modifier.fillMaxWidth().clickable { vm.audio.play(shown, index) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (vm.audio.now?.path == track.path) MaterialTheme.colorScheme.primary else Color.Unspecified)
                        Text(listOf(track.artist, track.album).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { File(track.path).parentFile?.name.orEmpty() }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    if (track.duration > 0) Text(clock(track.duration), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        MiniPlayer(vm.audio)
    }
}

private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

/** Subtitles with the same name as the video, next to it. */
private fun sideSubtitles(video: File): List<MediaItem.SubtitleConfiguration> = listOf("srt" to MimeTypes.APPLICATION_SUBRIP, "vtt" to MimeTypes.TEXT_VTT, "ass" to MimeTypes.TEXT_SSA).mapNotNull { (ext, type) ->
    File(video.parentFile, "${video.nameWithoutExtension}.$ext").takeIf { it.isFile }?.let { MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(it)).setMimeType(type).setLabel(it.name).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build() }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoScreen(vm: BrowserViewModel, item: FileItem, openWith: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.activity() }
    var error by remember { mutableStateOf<String?>(null) }
    var controls by remember { mutableStateOf(true) }
    var landscape by remember { mutableStateOf(false) }
    val player = remember {
        ExoPlayer.Builder(context).setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).setHandleAudioBecomingNoisy(true).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    error = when (e.errorCode) {
                        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "No se puede leer el archivo."
                        in 4000..4999 -> "Este dispositivo no puede decodificar el códec de este video."
                        in 3000..3999 -> "Formato de video no compatible o archivo dañado."
                        else -> "No se pudo reproducir (${e.errorCodeName})."
                    }
                }
                override fun onTracksChanged(tracks: Tracks) {
                    // Android can play the sound while silently skipping a picture it cannot decode.
                    if (tracks.containsType(C.TRACK_TYPE_VIDEO) && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)) error = "Este dispositivo no puede decodificar el códec de este video."
                }
            })
            setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(item.file)).setSubtitleConfigurations(sideSubtitles(item.file)).build(), vm.videoPosition)
            prepare(); playWhenReady = true
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    DisposableEffect(Unit) {
        val window = activity?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val previous = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            vm.videoPosition = player.currentPosition
            player.release()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = previous
        }
    }
    BackHandler(onBack = vm::closeVideo)
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(enabled = false) {}) {
        // The settings button of PlayerView picks the audio track and speed; CC picks subtitles.
        AndroidView(factory = {
            PlayerView(it).apply {
                this.player = player
                setShowSubtitleButton(true); setShowNextButton(false); setShowPreviousButton(false)
                setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility -> controls = visibility == android.view.View.VISIBLE })
            }
        }, onRelease = { it.player = null }, modifier = Modifier.fillMaxSize())
        if (controls || error != null) Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .5f)).safeDrawingPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::closeVideo) { Icon(Icons.Outlined.ArrowBack, "Volver", tint = Color.White) }
            Text(item.name, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = {
                landscape = !landscape
                activity?.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }) { Icon(Icons.Outlined.ScreenRotation, "Girar pantalla", tint = Color.White) }
        }
        error?.let {
            Column(Modifier.align(Alignment.Center).padding(24.dp).background(Color.Black.copy(alpha = .8f), RoundedCornerShape(14.dp)).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(it, color = Color.White)
                TextButton(onClick = openWith) { Text("Abrir con otra app") }
            }
        }
    }
}
