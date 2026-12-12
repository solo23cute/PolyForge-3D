@file:OptIn(PublicPreviewAPI::class)

package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.model.DetailLevel
import com.example.model.ModelCategory
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private const val TAG = "LiveVoiceViewModel"
private const val LIVE_MODEL_NAME = "gemini-3.8-live"

data class VoiceTranscriptItem(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val text: String
)

sealed interface LiveVoiceUiState {
    data object Idle : LiveVoiceUiState
    data object Connecting : LiveVoiceUiState
    data object Listening : LiveVoiceUiState
    data class Error(val message: String) : LiveVoiceUiState
}

class LiveVoiceViewModel : ViewModel() {

    private val _uiState = MutableStateFlow<LiveVoiceUiState>(LiveVoiceUiState.Idle)
    val uiState: StateFlow<LiveVoiceUiState> = _uiState.asStateFlow()

    private val _transcripts = MutableStateFlow<List<VoiceTranscriptItem>>(emptyList())
    val transcripts: StateFlow<List<VoiceTranscriptItem>> = _transcripts.asStateFlow()

    private val _lastForgedPrompt = MutableStateFlow<String?>(null)
    val lastForgedPrompt: StateFlow<String?> = _lastForgedPrompt.asStateFlow()

    private var activeSession: LiveSession? = null

    private val forgeModelTool = FunctionDeclaration(
        name = "forge_3d_model",
        description = "Creates a new 3D model in the PolyForge 3D Studio from a descriptive prompt and category when the user asks to build, generate, or create a 3D model.",
        parameters = mapOf(
            "prompt" to Schema.string(description = "Detailed 3D visual description of the character, creature, prop, vehicle, or structure to generate."),
            "category" to Schema.enumeration(
                values = ModelCategory.entries.map { it.label },
                description = "3D asset category"
            )
        )
    )

    fun startVoiceSession(
        selectedVoice: String = "Aoede",
        customInstruction: String? = null,
        onTriggerForge3D: (prompt: String, category: ModelCategory, detailLevel: DetailLevel) -> Unit
    ) {
        if (_uiState.value is LiveVoiceUiState.Connecting || _uiState.value is LiveVoiceUiState.Listening) {
            return
        }

        viewModelScope.launch {
            _uiState.value = LiveVoiceUiState.Connecting
            try {
                val systemPrompt = buildString {
                    append("You are Nova, the AI 3D Creative Director inside PolyForge 3D Studio. ")
                    append("Help the user brainstorm characters, creatures, props, vehicles, and game assets in natural spoken conversation. ")
                    append("Keep responses concise, enthusiastic, and practical for 3D artists and game developers. ")
                    append("Whenever the user confirms they want to generate or build a 3D model, call the forge_3d_model tool immediately.")
                    if (!customInstruction.isNullOrBlank()) {
                        append("\nActive user style instructions: $customInstruction")
                    }
                }

                val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                    modelName = LIVE_MODEL_NAME,
                    generationConfig = liveGenerationConfig {
                        responseModality = ResponseModality.AUDIO
                        speechConfig = SpeechConfig(voice = Voice(selectedVoice))
                    },
                    tools = listOf(Tool.functionDeclarations(listOf(forgeModelTool))),
                    systemInstruction = content { text(systemPrompt) }
                )

                val session = liveModel.connect()
                activeSession = session
                _uiState.value = LiveVoiceUiState.Listening

                session.startAudioConversation(
                    functionCallHandler = { call ->
                        if (call.name == "forge_3d_model") {
                            val promptArg = call.args["prompt"]?.jsonPrimitive?.contentOrNull
                                ?: "Stylized futuristic 3D sculpture"
                            val catArg = call.args["category"]?.jsonPrimitive?.contentOrNull
                            val category = ModelCategory.entries.firstOrNull {
                                it.label.equals(catArg, ignoreCase = true)
                            } ?: ModelCategory.CHARACTER

                            _lastForgedPrompt.value = promptArg
                            appendTranscript(
                                isUser = false,
                                text = "Forging 3D Model: \"$promptArg\" (${category.label})..."
                            )
                            onTriggerForge3D(promptArg, category, DetailLevel.STYLIZED)

                            FunctionResponsePart(
                                name = call.name,
                                response = JsonObject(
                                    mapOf(
                                        "status" to JsonPrimitive("started"),
                                        "prompt" to JsonPrimitive(promptArg)
                                    )
                                ),
                                id = call.id
                            )
                        } else {
                            FunctionResponsePart(
                                name = call.name,
                                response = JsonObject(mapOf("status" to JsonPrimitive("ignored"))),
                                id = call.id
                            )
                        }
                    },
                    transcriptHandler = { userTranscription, modelTranscription ->
                        val userText = userTranscription?.text?.trim()
                        if (!userText.isNullOrEmpty()) {
                            appendTranscript(isUser = true, text = userText)
                        }
                        val modelText = modelTranscription?.text?.trim()
                        if (!modelText.isNullOrEmpty()) {
                            appendTranscript(isUser = false, text = modelText)
                        }
                    },
                    goAwayHandler = {
                        appendTranscript(isUser = false, text = "Live session wrapped up by server.")
                        stopVoiceSession()
                    },
                    enableInterruptions = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini Live session error", e)
                activeSession = null
                _uiState.value = LiveVoiceUiState.Error(
                    e.localizedMessage ?: "Failed to connect to Gemini Live voice session."
                )
            }
        }
    }

    fun sendTextPromptInLiveSession(message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        val session = activeSession ?: return
        viewModelScope.launch {
            try {
                appendTranscript(isUser = true, text = clean)
                session.send(clean)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send text to LiveSession", e)
                _uiState.value = LiveVoiceUiState.Error(
                    e.localizedMessage ?: "Failed to send message in live session."
                )
            }
        }
    }

    fun stopVoiceSession() {
        val session = activeSession
        activeSession = null
        viewModelScope.launch {
            try {
                session?.stopAudioConversation()
                session?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing live session", e)
            }
            if (_uiState.value !is LiveVoiceUiState.Error) {
                _uiState.value = LiveVoiceUiState.Idle
            }
        }
    }

    fun dismissError() {
        _uiState.value = LiveVoiceUiState.Idle
    }

    private fun appendTranscript(isUser: Boolean, text: String) {
        val current = _transcripts.value
        val updated = if (current.isNotEmpty() && current.last().isUser == isUser &&
            text.startsWith(current.last().text)
        ) {
            current.dropLast(1) + current.last().copy(text = text)
        } else {
            (current + VoiceTranscriptItem(isUser = isUser, text = text)).takeLast(30)
        }
        _transcripts.value = updated
    }

    override fun onCleared() {
        super.onCleared()
        activeSession?.let { session ->
            try {
                session.stopAudioConversation()
            } catch (_: Exception) {
            }
        }
    }
}
