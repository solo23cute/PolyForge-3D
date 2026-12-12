package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.CompiledMesh
import com.example.ui.components.CameraState
import com.example.ui.components.FloorArView
import com.example.ui.components.Interactive3DViewport
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSuccess
import com.google.ar.core.ArCoreApk
import kotlin.math.roundToInt

/**
 * AR preview. When ARCore is installed and the device supports it, the model is
 * anchored to a detected horizontal floor and the camera feed comes from the AR
 * session. Otherwise the screen falls back to camera passthrough with phone motion.
 */
@Composable
fun ArViewerScreen(
    mesh: CompiledMesh?,
    onBack: () -> Unit,
    onGoToForge: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    // A false rationale after a denial means the system will not show the dialog again.
    var permanentlyDenied by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var arAvailability by remember {
        mutableStateOf(checkArCoreAvailability(context))
    }
    // The floor session can be left for the camera preview when it fails.
    var passthroughOnly by rememberSaveable { mutableStateOf(false) }
    val arCoreInstalled = arAvailability == ArCoreApk.Availability.SUPPORTED_INSTALLED
    val arCoreInstallable = arAvailability == ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED ||
        arAvailability == ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD
    val arCoreSupported = arCoreInstalled || arCoreInstallable
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted) {
            permanentlyDenied = false
        } else {
            val activity = context.findActivity()
            permanentlyDenied = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.CAMERA
                )
        }
    }

    LaunchedEffect(Unit) {
        if (mesh != null && !hasPermission && !permanentlyDenied) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // If the user grants the permission in app settings and comes back, refresh the state.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                hasPermission = granted
                cameraError = null
                arAvailability = checkArCoreAvailability(context)
                if (granted) {
                    permanentlyDenied = false
                } else {
                    val activity = context.findActivity()
                    permanentlyDenied = activity != null &&
                        !ActivityCompat.shouldShowRequestPermissionRationale(
                            activity,
                            Manifest.permission.CAMERA
                        )
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var arCamera by remember {
        mutableStateOf(CameraState(yawDeg = 0f, pitchDeg = 10f, zoom = 1.0f))
    }
    var motionEnabled by rememberSaveable { mutableStateOf(true) }
    var recenterTick by remember { mutableIntStateOf(0) }
    var cameraRetryTick by remember { mutableIntStateOf(0) }
    var deviceYaw by remember { mutableFloatStateOf(0f) }

    val useFloorAr = mesh != null && hasPermission && arCoreInstalled && !passthroughOnly

    // The floor view runs its own sensor listener, so do not start a second one.
    SensorFollower(
        enabled = motionEnabled && !useFloorAr,
        restartKey = recenterTick,
        onYawChange = { deviceYaw = it }
    )

    if (useFloorAr) {
        FloorArView(
            mesh = mesh,
            onBack = onBack,
            onUsePassthrough = { passthroughOnly = true },
            modifier = modifier
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("ar_viewer_screen")
    ) {
        if (hasPermission) {
            CameraBackdrop(
                retryKey = cameraRetryTick,
                onCameraError = { cameraError = it }
            )
        }

        if (mesh == null) {
            ArEmptyState(
                onGoToForge = onGoToForge,
                modifier = Modifier.align(Alignment.Center)
            )
        } else if (hasPermission) {
            Interactive3DViewport(
                mesh = mesh,
                cameraState = arCamera,
                onCameraChange = { arCamera = it },
                renderMode = com.example.model.ViewportRenderMode.SHADED,
                isTurntableActive = false,
                isPanMode = false,
                showGrid = true,
                showAxes = false,
                showEnvironment = false,
                extraYawDeg = if (motionEnabled) deviceYaw else 0f,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("ar_model_viewport")
            )

            // Top bar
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
                            .testTag("ar_back_button")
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
                            text = "AR Preview",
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
                    Surface(
                        color = if (arCoreInstalled && !passthroughOnly) {
                            StudioSuccess.copy(alpha = 0.18f)
                        } else {
                            Color(0x3322D3EE)
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (arCoreInstalled && !passthroughOnly) "Floor anchored"
                            else "Camera only",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (arCoreInstalled && !passthroughOnly) StudioSuccess
                            else Color(0xFF9FE7F5),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Bottom controls
            Surface(
                color = Color(0xCC0B1220),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp)
                    .testTag("ar_controls")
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
                        Text(
                            text = "Model size",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        Text(
                            text = "${(arCamera.zoom * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = arCamera.zoom,
                        onValueChange = { arCamera = arCamera.copy(zoom = it) },
                        valueRange = 0.55f..2.0f,
                        modifier = Modifier.testTag("ar_size_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                recenterTick += 1
                                arCamera = CameraState(yawDeg = 0f, pitchDeg = 10f, zoom = 1.0f)
                            },
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("ar_recenter_button")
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
                                    // Keep the model where it is when tracking stops.
                                    arCamera = arCamera.copy(yawDeg = arCamera.yawDeg + deviceYaw)
                                    deviceYaw = 0f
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
                        text = if (arCoreInstalled && !passthroughOnly) {
                            "Floor placement is active. The model stays on the detected floor while you move."
                        } else {
                            "Move the phone to look around the placed model. Drag to orbit, pinch to zoom. " +
                                "This camera preview does not detect the floor."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9FB2CC)
                    )
                    if (arCoreInstallable) {
                        OutlinedButton(
                            onClick = {
                                val activity = context.findActivity()
                                if (activity != null) {
                                    runCatching {
                                        ArCoreApk.getInstance().requestInstall(activity, true)
                                    }.onFailure {
                                        cameraError = "Could not start the floor detection installer."
                                    }
                                }
                            },
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("ar_install_floor_detection_button")
                        ) {
                            Text("Turn on floor detection", color = Color.White)
                        }
                    } else if (!arCoreSupported) {
                        Text(
                            text = "Floor detection is not available on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFFB4AB)
                        )
                    }
                }
            }
        }

        if (!hasPermission && mesh != null) {
            CameraPermissionCard(
                permanentlyDenied = permanentlyDenied,
                errorMessage = cameraError,
                onRequest = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    cameraError = null
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                        .onFailure { cameraError = "Could not open the app settings screen." }
                },
                onBack = onBack,
                modifier = Modifier.align(Alignment.Center)
            )
        } else if (cameraError != null) {
            Surface(
                color = Color(0xCC2A0F14),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFFEF4444)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = cameraError ?: "Camera unavailable.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    Button(
                        onClick = {
                            cameraError = null
                            cameraRetryTick += 1
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("ar_retry_camera_button")
                    ) {
                        Text("Retry camera")
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraBackdrop(
    retryKey: Int,
    onCameraError: (String?) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(lifecycleOwner, retryKey) {
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            try {
                val resolved = future.get()
                provider = resolved
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                resolved.unbindAll()
                resolved.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview
                )
                onCameraError(null)
            } catch (e: Exception) {
                onCameraError(e.localizedMessage ?: "Could not start the camera.")
            }
        }
        future.addListener(listener, ContextCompat.getMainExecutor(context))
        onDispose {
            provider?.unbindAll()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier
            .fillMaxSize()
            .testTag("ar_camera_preview")
    )
}

@Composable
internal fun SensorFollower(
    enabled: Boolean,
    restartKey: Int,
    onYawChange: (Float) -> Unit
) {
    val context = LocalContext.current
    val sensorManager = remember {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }

    DisposableEffect(sensorManager, enabled, restartKey) {
        if (sensorManager == null || !enabled) return@DisposableEffect onDispose {}
        // Game rotation vector is relative and does not jump near metal objects.
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: return@DisposableEffect onDispose {}

        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var baseAzimuth: Float? = null
        var lastEmitNs = 0L

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.timestamp - lastEmitNs < 33_000_000L) return
                lastEmitNs = event.timestamp
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientation)
                val azimuthDeg = Math.toDegrees(orientation[0].toDouble()).toFloat()
                val base = baseAzimuth ?: azimuthDeg.also { baseAzimuth = it }
                var delta = azimuthDeg - base
                while (delta > 180f) delta -= 360f
                while (delta < -180f) delta += 360f
                // Turning the phone right turns the model left, so it stays put in the world.
                onYawChange(-delta)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sensorManager.unregisterListener(listener) }
    }
}

@Composable
private fun CameraPermissionCard(
    permanentlyDenied: Boolean,
    errorMessage: String?,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, StudioBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp)
            .testTag("ar_permission_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (permanentlyDenied) "Camera is blocked" else "Camera needed",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = if (permanentlyDenied) {
                    "Camera access is turned off for this app, so the system will not show the permission dialog again. " +
                        "Open the app settings, allow Camera, then come back."
                } else {
                    "The AR preview shows the live camera behind your model. The camera is used only for this preview."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFB4AB),
                    modifier = Modifier.testTag("ar_permission_error")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = if (permanentlyDenied) onOpenSettings else onRequest,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(
                            if (permanentlyDenied) "ar_open_settings_button"
                            else "ar_allow_camera_button"
                        )
                ) {
                    Text(if (permanentlyDenied) "Open settings" else "Allow camera")
                }
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Go back")
                }
            }
        }
    }
}

@Composable
private fun ArEmptyState(
    onGoToForge: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, StudioBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .widthIn(max = 380.dp)
            .padding(24.dp)
            .testTag("ar_empty_state")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ViewInAr,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text("No model to place", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Forge a model or open one from the Library, then press AR View.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onGoToForge,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("Go to Forge")
            }
        }
    }
}

private fun checkArCoreAvailability(context: Context): ArCoreApk.Availability =
    runCatching { ArCoreApk.getInstance().checkAvailability(context) }
        .getOrDefault(ArCoreApk.Availability.UNKNOWN_ERROR)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
