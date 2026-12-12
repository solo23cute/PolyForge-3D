package com.example.data

import android.util.Log
import com.example.model.DetailLevel
import com.example.model.ModelBlueprint
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = Firebase.auth.currentUser
    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

class FirestoreModelRepository(
    private val db: FirebaseFirestore
) {
    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeUserModels(): Flow<List<CloudModelProject>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/models"
        emitAll(
            db.collection("users").document(uid).collection("models")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudModelProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createModel(
        blueprint: ModelBlueprint,
        prompt: String,
        category: String,
        detailLevel: DetailLevel,
        vertexCount: Int,
        triangleCount: Int
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/models"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("models").document()
            docPath = docRef.path

            val boundedParts = blueprint.parts.take(40)
                .ifEmpty { listOf(CloudPartData().toBlueprintPart()) }
            val partsPayload = boundedParts.map {
                CloudPartData.fromBlueprintPart(it).toFirestoreMap()
            }
            val safeTitle = blueprint.title.trim().take(120).ifBlank { "Untitled 3D Model" }
            val safeDescription = blueprint.description.trim().take(600)
            val safePrompt = prompt.trim().take(1000).ifBlank { "Image-to-3D Reference" }
            val safeCategory = category.trim().take(40).ifBlank { "Prop & Gear" }
            val safeColorHex = boundedParts.first().colorHex.trim().take(12).ifBlank { "#22D3EE" }

            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "description" to safeDescription,
                "prompt" to safePrompt,
                "category" to safeCategory,
                "detailLevel" to detailLevel.name,
                "primaryColorHex" to safeColorHex,
                "vertexCount" to vertexCount.coerceIn(0, 500_000).toLong(),
                "triangleCount" to triangleCount.coerceIn(0, 500_000).toLong(),
                "partCount" to boundedParts.size.coerceIn(1, 40).toLong(),
                "parts" to partsPayload,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateModelMaterials(
        modelId: String,
        updatedBlueprint: ModelBlueprint
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/models/$modelId"
        return try {
            val uid = requireUserId()
            require(modelId.isNotBlank()) { "Model ID must not be blank for update" }
            val docRef = db.collection("users").document(uid).collection("models").document(modelId)
            docPath = docRef.path

            val boundedParts = updatedBlueprint.parts.take(40)
                .ifEmpty { listOf(CloudPartData().toBlueprintPart()) }
            val partsPayload = boundedParts.map {
                CloudPartData.fromBlueprintPart(it).toFirestoreMap()
            }
            val safePrimaryHex = boundedParts.first().colorHex.trim().take(12).ifBlank { "#22D3EE" }

            docRef.update(
                mapOf(
                    "parts" to partsPayload,
                    "primaryColorHex" to safePrimaryHex,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteModel(modelId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/models/$modelId"
        return try {
            val uid = requireUserId()
            require(modelId.isNotBlank()) { "Model ID must not be blank for delete" }
            val docRef = db.collection("users").document(uid).collection("models").document(modelId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
