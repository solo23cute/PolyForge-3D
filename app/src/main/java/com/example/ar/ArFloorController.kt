package com.example.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.example.model.CompiledMesh
import com.google.ar.core.Anchor
import com.google.ar.core.Camera
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.DeadlineExceededException
import com.google.ar.core.exceptions.SessionPausedException
import com.google.ar.core.exceptions.UnavailableException
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.atan2

enum class ArFloorState { SEARCHING, READY, PLACED, TRACKING_LOST, PLACEMENT_LOST, ERROR }

data class ArFloorStatus(val state: ArFloorState, val message: String)

/**
 * Owns the ARCore session on a background thread. It finds horizontal floor
 * planes, anchors the model where the user taps, and renders each frame into a
 * reusable bitmap for the Compose overlay.
 */
class ArFloorController(
    private val context: Context,
    mesh: CompiledMesh,
    private val onStatus: (ArFloorStatus) -> Unit,
    private val onFrame: () -> Unit
) {
    private val renderer = ArFloorRenderer(mesh)
    private val thread = HandlerThread("PolyForgeArFloor").apply { start() }
    private val handler = Handler(thread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    private var frontBuffer: Bitmap? = null
    private var backBuffer: Bitmap? = null
    private var backCanvas: Canvas? = null

    @Volatile private var viewportWidth = 0
    @Volatile private var viewportHeight = 0
    @Volatile private var displayRotation = Surface.ROTATION_0
    @Volatile private var running = false
    @Volatile private var modelScale = 0.45f
    @Volatile private var rotateOffsetRad = 0f
    @Volatile private var phoneYawRad = 0f
    @Volatile private var recenterRequested = false
    @Volatile private var pausedByLifecycle = false
    private var modelYawRad = 0f
    // Handler-thread only: rate limit for rebuilding a stopped anchor.
    private var lastAnchorRecreateMs = 0L
    private var anchorRebuildAttempts = 0

    private var session: Session? = null
    private var anchor: Anchor? = null
    // Handler-thread only: bumps so an old render loop stops after pause/resume.
    private var loopToken = 0
    private val pendingPlace = AtomicReference<FloatArray?>(null)

    private var lastStatus: ArFloorStatus? = null

    fun start() {
        handler.post { openSession() }
    }

    fun stop() {
        running = false
        handler.post {
            anchor?.detach()
            anchor = null
            session?.close()
            session = null
            renderer.releaseTextures()
        }
        thread.quitSafely()
    }

    /** Releases the camera when the screen leaves the foreground. Keeps the anchor. */
    fun pause() {
        pausedByLifecycle = true
        handler.post {
            if (!running) return@post
            running = false
            loopToken += 1
            try {
                session?.pause()
            } catch (_: Exception) {
                // The session may already be paused or closed.
            }
        }
    }

    /** Closes the session and opens a fresh one, for the Try again button. */
    fun restart() {
        handler.post {
            running = false
            loopToken += 1
            pendingPlace.set(null)
            anchor?.detach()
            anchor = null
            lastAnchorRecreateMs = 0L
            anchorRebuildAttempts = 0
            try {
                session?.close()
            } catch (_: Exception) {
                // The session may already be closed or broken.
            }
            session = null
            setStatus(ArFloorState.SEARCHING, "Restarting floor detection...")
            openSession()
        }
    }

    /** Reacquires the camera and starts rendering again after a pause. */
    fun resume() {
        pausedByLifecycle = false
        handler.post {
            val current = session
            if (current == null) {
                openSession()
            } else if (!running && viewportWidth > 0 && viewportHeight > 0) {
                startRendering(current)
            }
        }
    }

    fun setViewport(width: Int, height: Int, rotation: Int) {
        if (width <= 0 || height <= 0) return
        if (viewportWidth == width && viewportHeight == height && displayRotation == rotation) return
        viewportWidth = width
        viewportHeight = height
        displayRotation = rotation
        handler.post {
            val current = session
            if (current == null) {
                openSession()
                return@post
            }
            current.setDisplayGeometry(rotation, width, height)
            if (!running && !pausedByLifecycle) startRendering(current)
        }
    }

    /** Taps in view pixels. The next frame tests that point against floor planes. */
    fun placeAt(x: Float, y: Float) {
        pendingPlace.set(floatArrayOf(x, y))
    }

    fun clearPlacement() {
        handler.post {
            anchor?.detach()
            anchor = null
            lastAnchorRecreateMs = 0L
            anchorRebuildAttempts = 0
            rotateOffsetRad = 0f
            setStatus(ArFloorState.SEARCHING, MSG_FIND_FLOOR)
        }
    }

    fun setModelScale(meters: Float) {
        modelScale = meters.coerceIn(0.10f, 1.50f)
    }

    fun rotateModel(degrees: Float) {
        rotateOffsetRad += Math.toRadians(degrees.toDouble()).toFloat()
    }

    /** Phone-motion turning, in degrees relative to the recenter point. */
    fun setPhoneYaw(degrees: Float) {
        phoneYawRad = Math.toRadians(degrees.toDouble()).toFloat()
    }

    /** Turns the model to face the camera again and clears the motion turn. */
    fun recenterRotation() {
        recenterRequested = true
    }

    /** Draws the newest finished frame while locking out the render thread. */
    fun drawLatest(draw: (Bitmap) -> Unit) {
        synchronized(lock) {
            frontBuffer?.let(draw)
        }
    }

    /** A copy of the newest frame, for screenshots. */
    fun snapshot(): Bitmap? {
        synchronized(lock) {
            return runCatching { frontBuffer?.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        }
    }

    private fun openSession() {
        if (session != null) return
        try {
            val created = Session(context)
            val depthSupported = runCatching {
                created.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
            }.getOrDefault(false)
            val config = Config(created).apply {
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                lightEstimationMode = Config.LightEstimationMode.DISABLED
                depthMode = if (depthSupported) Config.DepthMode.AUTOMATIC
                else Config.DepthMode.DISABLED
                focusMode = Config.FocusMode.AUTO
            }
            created.configure(config)
            session = created
            // ARCore needs the display size before the camera starts.
            if (viewportWidth > 0 && viewportHeight > 0 && !pausedByLifecycle) {
                created.setDisplayGeometry(displayRotation, viewportWidth, viewportHeight)
                startRendering(created)
            } else {
                setStatus(ArFloorState.SEARCHING, "Starting floor detection...")
            }
        } catch (e: Exception) {
            setStatus(ArFloorState.ERROR, messageFor(e))
        }
    }

    private fun startRendering(activeSession: Session) {
        if (running) return
        try {
            // Build texture bitmaps here, not on the main thread.
            renderer.ensureTexturesLoaded()
            activeSession.resume()
            running = true
            loopToken += 1
            val placed = anchor != null
            setStatus(
                if (placed) ArFloorState.PLACED else ArFloorState.SEARCHING,
                if (placed) MSG_PLACED else MSG_FIND_FLOOR
            )
            handler.post(renderLoop)
        } catch (e: CameraNotAvailableException) {
            setStatus(ArFloorState.ERROR, messageFor(e))
        } catch (e: Exception) {
            setStatus(ArFloorState.ERROR, messageFor(e))
        }
    }

    private val renderLoop = Runnable {
        val activeSession = session
        if (activeSession == null) return@Runnable
        val token = loopToken
        while (running && loopToken == token) {
            try {
                val frame = activeSession.update()
                renderFrame(frame)
            } catch (_: SessionPausedException) {
                break
            } catch (_: DeadlineExceededException) {
                // A slow frame is not fatal; the next update continues.
            } catch (e: CameraNotAvailableException) {
                setStatus(ArFloorState.ERROR, messageFor(e))
                break
            } catch (e: Exception) {
                setStatus(ArFloorState.ERROR, e.localizedMessage ?: "AR session failed.")
                break
            }
        }
    }

    private fun renderFrame(frame: Frame) {
        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        val view = FloatArray(16)
        val projection = FloatArray(16)
        camera.getViewMatrix(view, 0)
        camera.getProjectionMatrix(projection, 0, 0.05f, 40f)

        val image: Image? = try {
            frame.acquireCameraImage()
        } catch (_: Exception) {
            null
        }
        val depthImage: Image? = runCatching { frame.acquireDepthImage16Bits() }.getOrNull()
        val canvas = ensureBuffers()
        if (canvas == null) {
            image?.close()
            depthImage?.close()
            return
        }
        renderer.drawCamera(canvas, image, displayRotation, viewportWidth, viewportHeight)
        image?.close()

        // A paused session can leave the anchor stopped or paused, and the new
        // anchor can start out untracked. Rebuild it once per second until it
        // tracks, but stop after a few tries so a lost anchor cannot churn.
        val placedAnchor = anchor
        if (placedAnchor != null && tracking && placedAnchor.trackingState != TrackingState.TRACKING) {
            if (anchorRebuildAttempts < MAX_ANCHOR_REBUILDS) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastAnchorRecreateMs > 1000L) {
                    lastAnchorRecreateMs = now
                    anchorRebuildAttempts += 1
                    val pose = placedAnchor.pose
                    val created = runCatching { session?.createAnchor(pose) }.getOrNull()
                    if (created != null) {
                        placedAnchor.detach()
                        anchor = created
                    }
                }
            }
        }

        val request = pendingPlace.getAndSet(null)
        if (request != null) {
            if (!tracking) {
                setStatus(ArFloorState.SEARCHING, "Tracking is not ready. Move the phone slowly.")
            } else {
                val hit = findFloorHit(frame, request[0], request[1])
                if (hit != null) {
                    anchor?.detach()
                    anchor = hit.createAnchor()
                    lastAnchorRecreateMs = 0L
                    anchorRebuildAttempts = 0
                    modelYawRad = yawTowardCamera(camera, hit.hitPose)
                    rotateOffsetRad = 0f
                    phoneYawRad = 0f
                    setStatus(ArFloorState.PLACED, MSG_PLACED)
                } else {
                    setStatus(ArFloorState.READY, "No floor there. Tap a clear spot on the floor.")
                }
            }
        }

        // One decision per frame: the anchor state and the retry count give the
        // status, so the two cannot disagree.
        val currentAnchor = anchor
        var reticle: FloatArray? = null
        val anchorMatrix: FloatArray?
        if (currentAnchor == null) {
            anchorMatrix = null
            if (!tracking) {
                setStatus(ArFloorState.SEARCHING, MSG_FIND_FLOOR)
            } else {
                val centerHit = findFloorHit(frame, viewportWidth * 0.5f, viewportHeight * 0.5f)
                if (centerHit != null) {
                    reticle = FloatArray(16).also { centerHit.hitPose.toMatrix(it, 0) }
                    setStatus(ArFloorState.READY, "Floor found. Tap the floor to place the model.")
                } else {
                    setStatus(ArFloorState.SEARCHING, MSG_FIND_FLOOR)
                }
            }
        } else {
            anchorMatrix = FloatArray(16).also { currentAnchor.pose.toMatrix(it, 0) }
            if (recenterRequested && currentAnchor.trackingState == TrackingState.TRACKING) {
                modelYawRad = yawTowardCamera(camera, currentAnchor.pose)
                rotateOffsetRad = 0f
                phoneYawRad = 0f
                recenterRequested = false
            }
            when {
                currentAnchor.trackingState == TrackingState.TRACKING -> {
                    anchorRebuildAttempts = 0
                    setStatus(ArFloorState.PLACED, MSG_PLACED)
                }
                // The camera must see the floor before we call the spot lost.
                tracking && anchorRebuildAttempts >= MAX_ANCHOR_REBUILDS ->
                    setStatus(ArFloorState.PLACEMENT_LOST, MSG_PLACEMENT_LOST)
                else ->
                    setStatus(ArFloorState.TRACKING_LOST, MSG_TRACKING_LOST)
            }
        }

        renderer.drawScene(
            canvas = canvas,
            viewMatrix = view,
            projectionMatrix = projection,
            anchorMatrix = anchorMatrix,
            reticleMatrix = reticle,
            width = viewportWidth,
            height = viewportHeight,
            modelScale = modelScale,
            modelYawRad = modelYawRad + rotateOffsetRad + phoneYawRad,
            planePolygons = collectPlanePolygons(camera),
            depthImage = depthImage
        )
        depthImage?.close()
        publish()
    }

    /** Visible horizontal floor planes as world-space triangle fans. */
    private fun collectPlanePolygons(camera: Camera): List<FloatArray> {
        val planes = runCatching { session?.getAllTrackables(Plane::class.java) }.getOrNull()
            ?: return emptyList()
        val polygons = ArrayList<FloatArray>()
        for (plane in planes) {
            if (polygons.size >= MAX_DRAWN_PLANES) break
            if (plane.trackingState != TrackingState.TRACKING) continue
            if (plane.subsumedBy != null) continue
            if (plane.type != Plane.Type.HORIZONTAL_UPWARD_FACING) continue
            if (!plane.isPoseInPolygon(camera.pose)) continue
            val buffer = plane.polygon
            buffer.rewind()
            val count = buffer.remaining() / 2
            if (count < 3) continue
            val points = FloatArray(count * 3)
            val pose = plane.centerPose
            for (i in 0 until count) {
                val world = pose.transformPoint(
                    floatArrayOf(buffer.get(i * 2), 0f, buffer.get(i * 2 + 1))
                )
                points[i * 3] = world[0]
                points[i * 3 + 1] = world[1]
                points[i * 3 + 2] = world[2]
            }
            polygons.add(points)
        }
        return polygons
    }

    private fun findFloorHit(frame: Frame, x: Float, y: Float): HitResult? {
        val hits = try {
            frame.hitTest(x, y)
        } catch (_: Exception) {
            return null
        }
        return hits.firstOrNull { hit ->
            val trackable = hit.trackable
            trackable is Plane &&
                trackable.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                trackable.trackingState == TrackingState.TRACKING
        }
    }

    private fun yawTowardCamera(camera: Camera, floorPose: Pose): Float {
        val cameraPosition = camera.pose.translation
        val floorPosition = floorPose.translation
        return atan2(
            cameraPosition[0] - floorPosition[0],
            cameraPosition[2] - floorPosition[2]
        )
    }

    private fun ensureBuffers(): Canvas? {
        val width = viewportWidth
        val height = viewportHeight
        if (width <= 0 || height <= 0) return null
        val current = frontBuffer
        if (current != null && current.width == width && current.height == height) {
            return backCanvas
        }
        return try {
            synchronized(lock) {
                frontBuffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                backBuffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                backCanvas = Canvas(backBuffer!!)
            }
            backCanvas
        } catch (_: OutOfMemoryError) {
            setStatus(ArFloorState.ERROR, "Not enough memory for the AR preview.")
            null
        }
    }

    private fun publish() {
        synchronized(lock) {
            val previousFront = frontBuffer
            frontBuffer = backBuffer
            backBuffer = previousFront
            backCanvas?.setBitmap(backBuffer)
        }
        mainHandler.post { onFrame() }
    }

    private fun setStatus(state: ArFloorState, message: String) {
        val status = ArFloorStatus(state, message)
        if (lastStatus == status) return
        lastStatus = status
        mainHandler.post { onStatus(status) }
    }

    private fun messageFor(error: Exception): String = when (error) {
        is CameraNotAvailableException -> "The camera is busy. Close other camera apps and try again."
        is SecurityException -> "Camera access is required for AR."
        is UnavailableException -> "Floor detection is not available on this device."
        else -> error.localizedMessage ?: "AR session failed."
    }

    private companion object {
        const val MAX_ANCHOR_REBUILDS = 5
        const val MAX_DRAWN_PLANES = 4
        const val MSG_FIND_FLOOR = "Move the phone slowly to find the floor."
        const val MSG_PLACED = "Placed on the floor. Walk around to check it stays in place."
        const val MSG_TRACKING_LOST = "Tracking lost. Move the phone slowly."
        const val MSG_PLACEMENT_LOST =
            "Could not recover this floor spot. Tap Place again and pick a new spot."
    }
}
