package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ai.configureAppCheck
import com.example.crash.CrashReportHost
import com.example.crash.CrashReporter
import com.example.data.FirestoreModelRepository
import com.example.ui.screens.ArViewerScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ForgeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.LiveVoiceScreen
import com.example.ui.screens.VideoClipsScreen
import com.example.ui.screens.ViewerScreen
import com.example.ui.screens.signOutUser
import com.example.ui.theme.PolyForgeTheme
import com.example.viewmodel.LiveVoiceViewModel
import com.example.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private const val ROUTE_FORGE = "forge"
private const val ROUTE_VIEWER = "viewer"
private const val ROUTE_AR = "ar"
private const val ROUTE_CLIPS = "clips"
private const val ROUTE_VOICE = "voice"
private const val ROUTE_LIBRARY = "library"

private data class StudioDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val STUDIO_DESTINATIONS = listOf(
    StudioDestination(ROUTE_FORGE, "Forge", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome),
    StudioDestination(ROUTE_VIEWER, "Viewer", Icons.Filled.ViewInAr, Icons.Outlined.ViewInAr),
    StudioDestination(ROUTE_CLIPS, "Clips", Icons.Filled.MovieCreation, Icons.Outlined.MovieCreation),
    StudioDestination(ROUTE_VOICE, "Voice", Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq),
    StudioDestination(ROUTE_LIBRARY, "Library", Icons.Filled.FolderSpecial, Icons.Outlined.FolderSpecial)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Catch crashes before any other setup runs.
        CrashReporter.install(this)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            PolyForgeTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    AppContent()
                    CrashReportHost()
                }
            }
        }
    }
}

@Composable
fun AppContent() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val activeUser = currentUser
    if (activeUser == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        val uid = activeUser.uid
        key(uid) {
            val appContext = LocalContext.current.applicationContext
            val studioViewModel: StudioViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val db = FirebaseFirestore.getInstance(
                            appContext.getString(R.string.firestore_database_id)
                        )
                        StudioViewModel(
                            appContext = appContext,
                            firestoreRepository = FirestoreModelRepository(db),
                            currentUserId = uid
                        )
                    }
                }
            )
            val voiceViewModel: LiveVoiceViewModel = viewModel(key = "voice_$uid")
            PolyForgeStudioApp(
                currentUser = activeUser,
                studioViewModel = studioViewModel,
                voiceViewModel = voiceViewModel
            )
        }
    }
}

@Composable
fun PolyForgeStudioApp(
    currentUser: FirebaseUser,
    studioViewModel: StudioViewModel,
    voiceViewModel: LiveVoiceViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_FORGE

    val forgeState by studioViewModel.forgeState.collectAsStateWithLifecycle()
    val currentBlueprint by studioViewModel.currentBlueprint.collectAsStateWithLifecycle()
    val currentMesh by studioViewModel.currentMesh.collectAsStateWithLifecycle()
    val cameraState by studioViewModel.cameraState.collectAsStateWithLifecycle()
    val exportState by studioViewModel.exportState.collectAsStateWithLifecycle()
    val aiTextureState by studioViewModel.aiTextureState.collectAsStateWithLifecycle()
    val generatedTextures by studioViewModel.generatedTextures.collectAsStateWithLifecycle()
    val textureUpscaleState by studioViewModel.textureUpscaleState.collectAsStateWithLifecycle()
    val lodVariants by studioViewModel.lodVariants.collectAsStateWithLifecycle()
    val activeLodTier by studioViewModel.activeLodTier.collectAsStateWithLifecycle()
    val customLodRatio by studioViewModel.customLodRatio.collectAsStateWithLifecycle()
    val lodConfig by studioViewModel.lodConfig.collectAsStateWithLifecycle()
    val isGeneratingLod by studioViewModel.isGeneratingLod.collectAsStateWithLifecycle()
    val videoGenState by studioViewModel.videoGenState.collectAsStateWithLifecycle()
    val cloudModelsState by studioViewModel.cloudModelsState.collectAsStateWithLifecycle()
    val cloudSyncError by studioViewModel.cloudSyncError.collectAsStateWithLifecycle()
    val savedModels by studioViewModel.savedModels.collectAsStateWithLifecycle()
    val savedVideos by studioViewModel.savedVideos.collectAsStateWithLifecycle()
    val customInstructions by studioViewModel.customInstructions.collectAsStateWithLifecycle()
    val navigateToViewer by studioViewModel.navigateToViewerEvent.collectAsStateWithLifecycle()

    val voiceState by voiceViewModel.uiState.collectAsStateWithLifecycle()
    val voiceTranscripts by voiceViewModel.transcripts.collectAsStateWithLifecycle()
    val lastForgedPrompt by voiceViewModel.lastForgedPrompt.collectAsStateWithLifecycle()

    var preselectedVideoModelId by rememberSaveable { mutableStateOf<Long?>(null) }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(navigateToViewer) {
        if (navigateToViewer) {
            studioViewModel.consumeNavigateToViewer()
            navigateTo(ROUTE_VIEWER)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 4.dp
                    ) {
                        STUDIO_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        STUDIO_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_FORGE,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_FORGE) {
                        ForgeScreen(
                            forgeState = forgeState,
                            customInstructions = customInstructions,
                            onForgeModel = { prompt, cat, detail, bmp ->
                                studioViewModel.forgeModel(prompt, cat, detail, bmp, openViewerOnDone = true)
                            },
                            onDismissForgeError = { studioViewModel.resetForgeState() },
                            onToggleCustomInstruction = { studioViewModel.toggleCustomInstruction(it) },
                            onSaveCustomInstruction = { name, rule, active ->
                                studioViewModel.saveCustomInstruction(name, rule, active)
                            },
                            onDeleteCustomInstruction = { studioViewModel.deleteCustomInstruction(it) }
                        )
                    }

                    composable(ROUTE_VIEWER) {
                        ViewerScreen(
                            mesh = currentMesh,
                            blueprint = currentBlueprint,
                            cameraState = cameraState,
                            exportState = exportState,
                            onCameraChange = { studioViewModel.updateCamera(it) },
                            onResetCamera = { studioViewModel.resetCamera() },
                            onExportDownloads = { studioViewModel.exportCurrentModelToDownloads(it) },
                            onExportCustomUri = { uri, fmt -> studioViewModel.exportCurrentModelToUri(uri, fmt) },
                            onClearExportState = { studioViewModel.clearExportState() },
                            onGoToForge = { navigateTo(ROUTE_FORGE) },
                            onMakeVideoFromModel = {
                                val matching = savedModels.firstOrNull { it.title == currentMesh?.title }
                                preselectedVideoModelId = matching?.id
                                navigateTo(ROUTE_CLIPS)
                            },
                            onApplyMaterial = { partIdx, shader, tex, metallic, roughness, hex, emissive, persist ->
                                studioViewModel.applyMaterialCustomization(
                                    targetPartIndex = partIdx,
                                    shaderStyle = shader,
                                    texturePattern = tex,
                                    metallic = metallic,
                                    roughness = roughness,
                                    colorHex = hex,
                                    emissive = emissive,
                                    persistToDb = persist
                                )
                            },
                            onPaintVertices = { hits, argb, eraser ->
                                studioViewModel.paintMeshVertices(hits, argb, eraser)
                            },
                            onFillVertexColor = { partIdx, argb ->
                                studioViewModel.fillMeshVertexColor(partIdx, argb)
                            },
                            onAutoUnwrapUvs = { method ->
                                studioViewModel.unwrapMeshUvs(method)
                            },
                            aiTextureState = aiTextureState,
                            generatedTextures = generatedTextures,
                            onGenerateAiTexture = { prompt, partIdx, tileScale ->
                                studioViewModel.generateAiTexture(prompt, partIdx, tileScale)
                            },
                            onApplyCustomTexture = { texture, partIdx ->
                                studioViewModel.applyCustomTextureToSection(texture, partIdx)
                            },
                            onUpdateTextureTileScale = { partIdx, tileScale ->
                                studioViewModel.updateSectionTextureTileScale(partIdx, tileScale)
                            },
                            onClearSectionTexture = { partIdx ->
                                studioViewModel.clearCustomTextureForSection(partIdx)
                            },
                            onDismissAiTextureError = {
                                studioViewModel.dismissAiTextureError()
                            },
                            textureUpscaleState = textureUpscaleState,
                            onUpscaleTexture = { texture, factor, partIdx, mode ->
                                studioViewModel.upscaleTexture(texture, factor, partIdx, mode)
                            },
                            onDismissTextureUpscaleState = {
                                studioViewModel.dismissTextureUpscaleState()
                            },
                            lodVariants = lodVariants,
                            activeLodTier = activeLodTier,
                            customLodRatio = customLodRatio,
                            lodConfig = lodConfig,
                            isGeneratingLod = isGeneratingLod,
                            onUpdateLodConfig = { studioViewModel.updateLodConfig(it) },
                            onGenerateLodChain = { studioViewModel.generateLodChain(it) },
                            onSelectLodTier = { studioViewModel.selectLodTier(it) },
                            onApplyCustomLodRatio = { studioViewModel.applyCustomLodRatio(it) },
                            onExportLodPack = { studioViewModel.exportLodPackToDownloads() },
                            onOpenArViewer = { navigateTo(ROUTE_AR) }
                        )
                    }

                    composable(ROUTE_AR) {
                        ArViewerScreen(
                            mesh = currentMesh,
                            onBack = { navController.popBackStack() },
                            onGoToForge = { navigateTo(ROUTE_FORGE) }
                        )
                    }

                    composable(ROUTE_CLIPS) {
                        VideoClipsScreen(
                            videoGenState = videoGenState,
                            savedModels = savedModels,
                            savedVideos = savedVideos,
                            preselectedModelId = preselectedVideoModelId,
                            onGenerateVideo = { text, ratio, attachedModel ->
                                studioViewModel.generateVideoClip(text, ratio, attachedModel)
                            },
                            onSelectVideo = { studioViewModel.selectSavedVideo(it) },
                            onDeleteVideo = { studioViewModel.deleteSavedVideo(it) }
                        )
                    }

                    composable(ROUTE_VOICE) {
                        val activeCustomText = customInstructions.firstOrNull { it.isActive }?.instructionText
                        LiveVoiceScreen(
                            voiceState = voiceState,
                            transcripts = voiceTranscripts,
                            lastForgedPrompt = lastForgedPrompt,
                            activeCustomInstruction = activeCustomText,
                            onStartSession = { voiceName, forgeCallback ->
                                voiceViewModel.startVoiceSession(
                                    selectedVoice = voiceName,
                                    customInstruction = activeCustomText,
                                    onTriggerForge3D = forgeCallback
                                )
                            },
                            onStopSession = { voiceViewModel.stopVoiceSession() },
                            onSendTextNudge = { voiceViewModel.sendTextPromptInLiveSession(it) },
                            onDismissError = { voiceViewModel.dismissError() },
                            onTriggerForge3D = { prompt, cat, detail ->
                                studioViewModel.forgeModel(
                                    prompt = prompt,
                                    category = cat,
                                    detailLevel = detail,
                                    referenceBitmap = null,
                                    openViewerOnDone = false
                                )
                            },
                            onOpenViewer = { navigateTo(ROUTE_VIEWER) }
                        )
                    }

                    composable(ROUTE_LIBRARY) {
                        LibraryScreen(
                            models = savedModels,
                            cloudModelsState = cloudModelsState,
                            userDisplayName = currentUser.displayName,
                            userEmail = currentUser.email,
                            syncErrorMessage = cloudSyncError,
                            onDismissSyncError = { studioViewModel.clearCloudSyncError() },
                            onSignOut = {
                                voiceViewModel.stopVoiceSession()
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope
                                )
                            },
                            onOpenModel = { studioViewModel.loadSavedModel(it, openViewer = true) },
                            onDeleteModel = { studioViewModel.deleteSavedModel(it) },
                            onGoToForge = { navigateTo(ROUTE_FORGE) }
                        )
                    }
                }
            }
        }
    }
}
