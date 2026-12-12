package com.example.ui.components

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.view.Surface
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ar.ArFloorController
import com.example.ar.ArFloorState
import com.example.ar.ArFloorStatus
import com.example.model.CompiledMesh
import com.example.ui.screens.SensorFollower
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSuccess
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AR view backed by ARCore floor planes. The model is anchored where the user
 * taps a detected floor, so it stays in place while the phone moves.
 */
@Composable
fun FloorArView(
    mesh: CompiledMesh,
    onBack: () -> Unit,
    onUsePassthrough: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var status by remember {
        mutableStateOf(ArFloorStatus(ArFloorState.SEARCHING, "Starting floor detection..."))
    }
    var frameTick by remember { mutableIntStateOf(0) }
    var modelScale by rememberSaveable { mutableFloatStateOf(0.45f) }
    var motionEnabled by rememberSaveable { mutableStateOf(true) }
    var recenterTick by remember { mutableIntStateOf(0) }
    var deviceYaw by remember { mutableFloatStateOf(0f) }
    val displayRotation = remember { context.displayRotation() }
    val scope = rememberCoroutineScope()

    val controller = remember(mesh) {
        ArFloorController(
            context = context.applicationContext,
            mesh = mesh,
            onStatus = { status = it },
            onFrame = { frameTick += 1 }
        )
    }

    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.stop() }
    }

    // Release the camera while the app is in the background, then resume tracking.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller.pause()
                Lifecycle.Event.ON_RESUME -> controller.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A restored slider value must reach the controller before the first frame.
    LaunchedEffect(controller) {
        controller.setModelScale(modelScale)
    }

    SensorFollower(
        enabled = motionEnabled,
        restartKey = recenterTick,
        onYawChange = { deviceYaw = it }
    )

    LaunchedEffect(controller, motionEnabled, deviceYaw) {
        controller.setPhoneYaw(if (motionEnabled) deviceYaw else 0f)
    }

    val placed = status.state == ArFloorState.PLACED ||
        status.state == ArFloorState.TRACKING_LOST ||
        status.state == ArFloorState.PLACEMENT_LOST

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("ar_floor_view")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    controller.setViewport(size.width, size.height, displayRotation)
                }
                .pointerInput(controller) {
                    detectTapGestures { offset: Offset ->
                        controller.placeAt(offset.x, offset.y)
                    }
                }
                .pointerInput(controller) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (pan.x != 0f) controller.rotateModel(pan.x * 0.3f)
                        if (zoom != 1f) {
                            modelScale = (modelScale * zoom).coerceIn(0.10f, 1.50f)
                            controller.setModelScale(modelScale)
                        }
                    }
                }
                .testTag("ar_floor_canvas")
        ) {
            frameTick
            controller.drawLatest { bitmap ->
                drawImage(bitmap.asImageBitmap())
            }
        }

        Surface(
            color = Color(0xCC0B1220),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, StudioBorder),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 12.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("ar_floor_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close AR viewer",
                        tint = Color.White
                    )
                }
                Icon(
                    imageVector = Icons.Default.ViewInAr,
                    contentDescription = null,
                    tint = StudioSuccess,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AR Floor Placement",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = mesh.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF9FB2CC),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        scope.launch {
                            val bitmap = withContext(Dispatchers.IO) { controller.snapshot() }
                            if (bitmap == null) {
                                Toast.makeText(
                                    context,
                                    "Wait for the camera, then try again.",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@launch
                            }
                            val file = withContext(Dispatchers.IO) { writeScreenshot(context, bitmap) }
                            if (file == null) {
                                Toast.makeText(
                                    context,
                                    "Could not save the screenshot.",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@launch
                            }
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file
                            )
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                clipData = ClipData.newRawUri("AR screenshot", uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(
                                Intent.createChooser(share, "Share AR screenshot")
                            )
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("ar_share_screenshot_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share AR screenshot",
                        tint = Color.White
                    )
                }
                Surface(
                    color = if (placed) StudioSuccess.copy(alpha = 0.18f) else Color(0x3322D3EE),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = when (status.state) {
                            ArFloorState.PLACED -> "Anchored"
                            ArFloorState.TRACKING_LOST -> "Tracking lost"
                            ArFloorState.PLACEMENT_LOST -> "Spot lost"
                            ArFloorState.READY -> "Floor found"
                            ArFloorState.ERROR -> "Error"
                            ArFloorState.SEARCHING -> "Finding floor"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (placed) StudioSuccess else Color(0xFF9FE7F5),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Surface(
            color = Color(0xCC0B1220),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, StudioBorder),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp)
                .testTag("ar_floor_controls")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (status.state == ArFloorState.ERROR) Color(0xFFFF9AA2) else Color.White
                )

                if (status.state == ArFloorState.PLACEMENT_LOST) {
                    Button(
                        onClick = { controller.clearPlacement() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("ar_place_again_button")
                    ) {
                        Text("Place again")
                    }
                }

                if (status.state == ArFloorState.ERROR) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { controller.restart() },
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("ar_retry_floor_session_button")
                        ) {
                            Text("Try again", color = Color.White, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onUsePassthrough,
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("ar_use_passthrough_button")
                        ) {
                            Text("Use camera-only view", color = Color.White, maxLines = 2)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            recenterTick += 1
                            deviceYaw = 0f
                            controller.setPhoneYaw(0f)
                            controller.recenterRotation()
                        },
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("ar_floor_recenter_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MyLocation,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Recenter", color = Color.White, maxLines = 1)
                    }
                    FilterChip(
                        selected = motionEnabled,
                        onClick = {
                            if (motionEnabled) {
                                // Keep the current turn when tracking stops.
                                controller.rotateModel(deviceYaw)
                                controller.setPhoneYaw(0f)
                                deviceYaw = 0f
                            } else {
                                recenterTick += 1
                            }
                            motionEnabled = !motionEnabled
                        },
                        label = { Text("Phone motion", maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ar_motion_toggle")
                    )
                }
                Text(
                    text = "Drag to turn the model. Pinch to resize it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF9FB2CC)
                )

                if (placed) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Model height",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9FB2CC)
                        )
                        Text(
                            text = "${(modelScale * 100).roundToInt()} cm",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = modelScale,
                        onValueChange = {
                            modelScale = it
                            controller.setModelScale(it)
                        },
                        valueRange = 0.10f..1.50f,
                        modifier = Modifier.testTag("ar_floor_scale_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { controller.rotateModel(-15f) },
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("ar_floor_rotate_left")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.RotateLeft,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Turn", color = Color.White)
                        }
                        OutlinedButton(
                            onClick = { controller.rotateModel(15f) },
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("ar_floor_rotate_right")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Turn", color = Color.White)
                        }
                    }
                    OutlinedButton(
                        onClick = { controller.clearPlacement() },
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("ar_floor_replace_button")
                    ) {
                        Text("Place somewhere else", color = Color.White)
                    }
                } else {
                    Text(
                        text = "Point the phone at the floor. When a floor is found, tap the floor to anchor the model.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9FB2CC)
                    )
                }
            }
        }
    }
}

private fun writeScreenshot(context: Context, bitmap: Bitmap): File? {
    return try {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { file -> if (file.isFile) file.delete() }
        val file = File(dir, "polyforge_ar_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        file
    } catch (_: Exception) {
        null
    } finally {
        bitmap.recycle()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Suppress("DEPRECATION")
private fun Context.displayRotation(): Int {
    val activity = findActivity() ?: return Surface.ROTATION_0
    return activity.windowManager.defaultDisplay.rotation
}
