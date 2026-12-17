package com.dexo.downloader

import android.content.ContentValues
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat

private val DexoRed = Color(0xFFFF2438)
private val DexoBg = Color(0xFF08090D)
private val DexoPanel = Color(0xFF171920)
private val DexoText = Color(0xFFE8EAF0)

data class SavedMedia(
    val name: String,
    val uri: Uri,
    val size: Long,
    val mime: String,
    val resolution: String,
    val duration: String,
    val fps: String
)

class MainActivity : ComponentActivity() {
    private var incomingText by mutableStateOf("")
    private var incomingUri by mutableStateOf<Uri?>(null)
    private var incomingMime by mutableStateOf("video/mp4")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        receiveIntent(intent)
        setContent {
            DexoApp(
                initialText = incomingText,
                incomingMedia = incomingUri,
                incomingMime = incomingMime,
                onImport = { uri, name, mime -> importMedia(uri, name, mime) },
                onOpenTikTok = { text ->
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(text)))
                    }
                },
                onShare = { uri ->
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = contentResolver.getType(uri) ?: "*/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(share, "Share with"))
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveIntent(intent)
    }

    private fun receiveIntent(intent: Intent?) {
        if (intent == null) return
        incomingText = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            Intent.ACTION_VIEW -> intent.data?.toString().orEmpty()
            else -> ""
        }
        incomingUri = if (intent.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        } else null
        incomingMime = incomingUri?.let { contentResolver.getType(it) } ?: "video/mp4"
    }

    private suspend fun importMedia(uri: Uri, displayName: String, mime: String): SavedMedia =
        withContext(Dispatchers.IO) {
            val safeName = displayName
                .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                .ifBlank { "DEXO_media_${System.currentTimeMillis()}" }
            val extension = when {
                mime.startsWith("video/") -> if (mime.contains("webm")) ".webm" else ".mp4"
                mime.startsWith("audio/") -> if (mime.contains("mpeg")) ".mp3" else ".m4a"
                else -> ""
            }
            val finalName = if (safeName.contains(".")) safeName else safeName + extension

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/DEXO/TikTok"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val outputUri = contentResolver.insert(collection, values)
                ?: error("Could not create destination file")
            try {
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Cannot read the shared media" }
                    contentResolver.openOutputStream(outputUri).use { output ->
                        requireNotNull(output) { "Cannot write destination file" }
                        input.copyTo(output)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    contentResolver.update(outputUri, done, null, null)
                }
            } catch (e: Exception) {
                contentResolver.delete(outputUri, null, null)
                throw e
            }
            readDetails(outputUri, finalName, mime)
        }

    private fun readDetails(uri: Uri, name: String, mime: String): SavedMedia {
        val retriever = MediaMetadataRetriever()
        var resolution = "Not available"
        var duration = "Not available"
        var fps = "Not available"
        try {
            retriever.setDataSource(this, uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (width != null && height != null) resolution = "${width} × ${height}"
            val millis = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (millis != null) duration = "%d:%02d".format(millis / 60000, (millis / 1000) % 60)
            fps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?: "Not available"
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }
        val size = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        return SavedMedia(name, uri, size, mime, resolution, duration, fps)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DexoApp(
    initialText: String,
    incomingMedia: Uri?,
    incomingMime: String,
    onImport: suspend (Uri, String, String) -> SavedMedia,
    onOpenTikTok: (String) -> Unit,
    onShare: (Uri) -> Unit
) {
    var link by remember { mutableStateOf(initialText) }
    var status by remember { mutableStateOf("Share a TikTok link or an allowed media file to DEXO.") }
    var busy by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf("Video") }
    var quality by remember { mutableStateOf("Original") }
    var showQuality by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<SavedMedia?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(initialText) { if (initialText.isNotBlank()) link = initialText }
    LaunchedEffect(incomingMedia) {
        val uri = incomingMedia ?: return@LaunchedEffect
        busy = true
        status = "Importing shared media…"
        try {
            val result = onImport(uri, "DEXO_${System.currentTimeMillis()}", incomingMime)
            saved = result
            status = "Saved to Download/DEXO/TikTok"
        } catch (e: Exception) {
            status = "Import failed: ${e.message ?: "Unknown error"}"
        } finally {
            busy = false
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = DexoRed,
            background = DexoBg,
            surface = DexoPanel,
            onBackground = DexoText,
            onSurface = DexoText
        )
    ) {
        Scaffold(containerColor = DexoBg) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = DexoRed, shape = RoundedCornerShape(15.dp)) {
                            Icon(
                                Icons.Default.Download, null, tint = Color.White,
                                modifier = Modifier.padding(12.dp).size(30.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("DEXO", style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black, color = Color.White)
                            Text("TIKTOK MEDIA MANAGER", color = DexoRed,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = DexoPanel),
                        shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("TikTok link", fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = link, onValueChange = { link = it },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("Paste TikTok link here") },
                                minLines = 2, maxLines = 3,
                                leadingIcon = { Icon(Icons.Default.Link, null) }
                            )
                            Button(
                                onClick = {
                                    if (link.contains("tiktok.com", true)) {
                                        onOpenTikTok(link)
                                        status = "Opened TikTok link. Use TikTok's Save video option, then Share the saved file to DEXO."
                                    } else status = "Please enter a valid TikTok link."
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = DexoRed)
                            ) {
                                Text("OPEN TIKTOK")
                            }
                            Text(
                                "DEXO does not scrape TikTok or bypass creator download settings. " +
                                    "Use TikTok's built-in Save video option when available, then share the saved video to DEXO.",
                                color = Color.LightGray,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = DexoPanel),
                        shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Media preferences", fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selectedTab == "Video", { selectedTab = "Video" },
                                    label = { Text("Video") })
                                FilterChip(selectedTab == "Audio", { selectedTab = "Audio" },
                                    label = { Text("Audio") })
                            }
                            if (selectedTab == "Video") {
                                Text("Quality preference")
                                Box {
                                    OutlinedButton(onClick = { showQuality = true }) {
                                        Text(quality)
                                        Icon(Icons.Default.ArrowDropDown, null)
                                    }
                                    DropdownMenu(showQuality, { showQuality = false }) {
                                        listOf("Original", "1080p", "720p", "480p", "360p").forEach {
                                            DropdownMenuItem(text = { Text(it) }, onClick = {
                                                quality = it
                                                showQuality = false
                                            })
                                        }
                                    }
                                }
                                Text("Imported files are kept at their original quality. This selector does not re-encode media.",
                                    color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("Audio files can be shared to DEXO and stored separately by their original format.",
                                    color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = DexoPanel),
                        shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Folder, null, tint = DexoRed)
                                Spacer(Modifier.width(8.dp))
                                Text("Download folder", fontWeight = FontWeight.Bold)
                            }
                            Text("Internal storage / Download / DEXO / TikTok",
                                color = Color.LightGray)
                            HorizontalDivider(color = Color.DarkGray)
                            Text(status, color = if (status.startsWith("Saved")) Color(0xFF83D99D) else Color.LightGray)
                            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = DexoRed)
                        }
                    }
                }
                item {
                    saved?.let { media ->
                        Card(colors = CardDefaults.cardColors(containerColor = DexoPanel),
                            shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("FILE DETAILS", color = DexoRed, fontWeight = FontWeight.Bold)
                                Text(media.name, fontWeight = FontWeight.SemiBold)
                                DetailLine("Resolution", media.resolution)
                                DetailLine("FPS", media.fps)
                                DetailLine("Duration", media.duration)
                                DetailLine("Size", readableSize(media.size))
                                DetailLine("Format", media.mime)
                                OutlinedButton(onClick = { onShare(media.uri) }) {
                                    Icon(Icons.Default.Share, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Share saved file")
                                }
                            }
                        }
                    }
                }
                item {
                    Text(
                        "DEXO stores media you share into it. It does not remove watermarks, defeat private-video controls, or guarantee that TikTok permits downloading every video.",
                        color = Color.Gray, style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.Gray)
        Text(value, color = DexoText)
    }
}

private fun readableSize(bytes: Long): String {
    if (bytes <= 0) return "Unknown"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 1) "${bytes / 1024} KB" else "${DecimalFormat("#,##0.00").format(mb)} MB"
}
