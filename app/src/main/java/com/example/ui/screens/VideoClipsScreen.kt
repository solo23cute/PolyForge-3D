package com.example.ui.screens

import android.content.Intent
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.SavedModelEntity
import com.example.data.SavedVideoEntity
import com.example.model.VideoAspectRatio
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSuccess
import com.example.video.VideoClipEncoder
import com.example.viewmodel.VideoGenUiState
import java.io.File

private val SCRIPT_TEMPLATES = listOf(
    "Product Launch" to "Meet the next-generation spatial workstation engineered for indie creators. Sculpt organic characters in seconds, inspect topology in real time, and export directly to Unity or Unreal.",
    "Character Lore" to "Born in the neon spires of Sector 9, Unit Zero-Seven patrols the skyline with twin plasma thrusters. Its titanium carapace deflects orbital debris while its visor scans hidden portals.",
    "Blog Summary" to "Three ways AI 3D generation speeds up indie game dev: rapid greyboxing from text prompts, instant turntable visual previews, and seamless OBJ/FBX/glTF pipeline exports."
)

@Composable
fun VideoClipsScreen(
    videoGenState: VideoGenUiState,
    savedModels: List<SavedModelEntity>,
    savedVideos: List<SavedVideoEntity>,
    preselectedModelId: Long?,
    onGenerateVideo: (String, VideoAspectRatio, SavedModelEntity?) -> Unit,
    onSelectVideo: (SavedVideoEntity) -> Unit,
    onDeleteVideo: (SavedVideoEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var scriptText by rememberSaveable { mutableStateOf("") }
    var aspectRatio by rememberSaveable { mutableStateOf(VideoAspectRatio.LANDSCAPE_16_9) }
    var selectedModelId by rememberSaveable(preselectedModelId) { mutableStateOf(preselectedModelId) }
    var downloadNotice by remember { mutableStateOf<String?>(null) }

    val attachedModel = savedModels.firstOrNull { it.id == selectedModelId }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Text-to-Video Studio",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Turn blog posts, scripts, or product descriptions into downloadable MP4 clips with optional 3D turntables.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Video Player / Progress Card
            when (videoGenState) {
                is VideoGenUiState.Scripting -> {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, StudioBorder),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            Column {
                                Text("Directing Storyboard", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    videoGenState.status,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                is VideoGenUiState.Encoding -> {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Encoding MP4: ${videoGenState.title}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            LinearProgressIndicator(
                                progress = { videoGenState.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${(videoGenState.progress * 100).toInt()}% rendered",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                is VideoGenUiState.Ready -> {
                    VideoPreviewCard(
                        video = videoGenState.video,
                        downloadNotice = downloadNotice,
                        onDownload = {
                            runCatching {
                                val file = File(videoGenState.video.filePath)
                                val (loc, _) = VideoClipEncoder.saveVideoToDownloads(context, file)
                                downloadNotice = "Saved to $loc"
                            }.onFailure { err ->
                                downloadNotice = err.localizedMessage ?: "Download failed"
                            }
                        },
                        onShare = {
                            val file = File(videoGenState.video.filePath)
                            if (file.exists()) {
                                val intent = VideoClipEncoder.createShareVideoIntent(context, file)
                                context.startActivity(Intent.createChooser(intent, "Share MP4 Clip"))
                            }
                        }
                    )
                }
                is VideoGenUiState.Error -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                    ) {
                        Text(
                            text = videoGenState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
                VideoGenUiState.Idle -> Unit
            }

            // Script / Blog / Product Description Card
            Card(
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, StudioBorder),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Script, Blog Post, or Product Copy", style = MaterialTheme.typography.titleMedium)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SCRIPT_TEMPLATES.forEach { (label, body) ->
                            FilterChip(
                                selected = scriptText == body,
                                onClick = { scriptText = body },
                                label = { Text(label) },
                                modifier = Modifier.testTag("video_template_${label.lowercase().replace(" ", "_")}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = scriptText,
                        onValueChange = { scriptText = it },
                        label = { Text("Enter text to turn into a video clip") },
                        placeholder = { Text("Paste a blog excerpt, product pitch, or scene narration...") },
                        minLines = 4,
                        maxLines = 7,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_script_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = StudioBorder
                        )
                    )

                    Text("Video Aspect Ratio", style = MaterialTheme.typography.titleMedium)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        VideoAspectRatio.entries.forEachIndexed { idx, ratio ->
                            SegmentedButton(
                                selected = aspectRatio == ratio,
                                onClick = { aspectRatio = ratio },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = idx,
                                    count = VideoAspectRatio.entries.size
                                ),
                                modifier = Modifier.testTag("video_ratio_${ratio.name.lowercase()}")
                            ) {
                                Text(ratio.label, maxLines = 1)
                            }
                        }
                    }

                    if (savedModels.isNotEmpty()) {
                        Text("Feature a 3D Model (Optional)", style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedModelId == null,
                                onClick = { selectedModelId = null },
                                label = { Text("None") },
                                modifier = Modifier.testTag("video_model_none")
                            )
                            savedModels.forEach { model ->
                                FilterChip(
                                    selected = selectedModelId == model.id,
                                    onClick = { selectedModelId = model.id },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.ViewInAr,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(model.title, maxLines = 1) },
                                    modifier = Modifier.testTag("video_attach_model_${model.id}")
                                )
                            }
                        }
                    }
                }
            }

            val isBusy = videoGenState is VideoGenUiState.Scripting || videoGenState is VideoGenUiState.Encoding
            Button(
                onClick = {
                    downloadNotice = null
                    onGenerateVideo(scriptText, aspectRatio, attachedModel)
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag("generate_video_button")
            ) {
                Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isBusy) "Creating Video Clip..." else "Generate MP4 Video Clip")
            }

            if (savedVideos.isNotEmpty()) {
                Text("Generated Clips (${savedVideos.size})", style = MaterialTheme.typography.titleMedium)
                savedVideos.forEach { vid ->
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, StudioBorder),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                downloadNotice = null
                                onSelectVideo(vid)
                            }
                            .testTag("saved_video_card_${vid.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.MovieCreation,
                                contentDescription = "Video clip",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(vid.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${vid.aspectRatio} • ${String.format("%.1fs", vid.durationSec)}" +
                                        (vid.linkedModelTitle?.let { " • 3D: $it" } ?: ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onDeleteVideo(vid) },
                                modifier = Modifier.testTag("delete_video_${vid.id}")
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete video")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPreviewCard(
    video: SavedVideoEntity,
    downloadNotice: String?,
    onDownload: () -> Unit,
    onShare: () -> Unit
) {
    var isPlaying by remember(video.filePath) { mutableStateOf(true) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(video.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${video.aspectRatio} • ${String.format("%.1fs", video.durationSec)} MP4",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = {
                        videoViewRef?.let { vv ->
                            if (vv.isPlaying) {
                                vv.pause()
                                isPlaying = false
                            } else {
                                vv.start()
                                isPlaying = true
                            }
                        }
                    },
                    modifier = Modifier.testTag("video_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause video" else "Play video"
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(
                        when {
                            video.aspectRatio.startsWith("9:16") -> 9f / 16f
                            video.aspectRatio.startsWith("1:1") -> 1f
                            else -> 16f / 9f
                        }
                    )
                    .heightIn(max = 320.dp)
            ) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setVideoPath(video.filePath)
                            setOnPreparedListener { mp ->
                                mp.isLooping = true
                                start()
                                isPlaying = true
                            }
                            videoViewRef = this
                        }
                    },
                    update = { vv ->
                        videoViewRef = vv
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onDownload,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("download_mp4_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Download MP4")
                }
                OutlinedButton(
                    onClick = onShare,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("share_mp4_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share")
                }
            }

            if (downloadNotice != null) {
                Surface(
                    color = Color(0xFF0E3328),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, StudioSuccess)
                ) {
                    Text(
                        text = downloadNotice,
                        color = StudioSuccess,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                    )
                }
            }
        }
    }
}
