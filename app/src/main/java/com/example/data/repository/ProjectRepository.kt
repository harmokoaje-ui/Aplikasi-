package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.ProjectInvite
import com.example.data.model.UserProfile
import com.example.data.model.VideoProject
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class ProjectRepository(
    private val db: FirebaseFirestore,
    private val authProvider: () -> String? = { Firebase.auth.currentUser?.uid },
    private val displayNameProvider: () -> String? = { Firebase.auth.currentUser?.displayName },
    private val emailProvider: () -> String? = { Firebase.auth.currentUser?.email }
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return authProvider()
            ?: throw IllegalStateException("Pengguna harus masuk dengan Google sebelum mengakses Cloud Studio.")
    }

    fun observeUserProjects(): Flow<List<VideoProject>> = flow {
        val uid = requireUserId()
        val path = "projects"
        emitAll(
            db.collection(path)
                .whereArrayContains("collaboratorIds", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        VideoProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && authProvider() == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeProject(projectId: String): Flow<VideoProject?> = flow {
        val uid = requireUserId()
        val docRef = db.collection("projects").document(projectId)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            VideoProject::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && authProvider() == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(darkMode: Boolean = true): Result<UserProfile> {
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            if (existing.exists()) {
                val profile = existing.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(id = uid, userId = uid)
                Result.success(profile)
            } else {
                val name = (displayNameProvider()?.takeIf { it.isNotBlank() } ?: "Kreator Bukhori").take(80)
                val email = emailProvider()?.take(120)
                val payload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "displayName" to name,
                    "darkMode" to darkMode,
                    "defaultResolution" to "4K",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!email.isNullOrBlank()) {
                    payload["email"] = email
                }
                docRef.set(payload).await()
                val created = docRef.get().await().toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(id = uid, userId = uid, displayName = name, email = email, darkMode = darkMode)
                Result.success(created)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/${authProvider()}")
            Result.failure(e)
        }
    }

    suspend fun updateUserPreferences(darkMode: Boolean, defaultResolution: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docRef.update(
                mapOf(
                    "darkMode" to darkMode,
                    "defaultResolution" to defaultResolution,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/${authProvider()}")
            Result.failure(e)
        }
    }

    suspend fun createProject(project: VideoProject): Result<String> {
        return try {
            val uid = requireUserId()
            val docRef = if (project.id.isNotBlank()) {
                db.collection("projects").document(project.id)
            } else {
                db.collection("projects").document()
            }
            val code = project.inviteCode.ifBlank { generateInviteCode() }
            val editorName = (displayNameProvider()?.takeIf { it.isNotBlank() } ?: "Kreator").take(80)

            val payload = mapOf(
                "ownerId" to uid,
                "collaboratorIds" to listOf(uid),
                "inviteCode" to code,
                "title" to project.title.ifBlank { "Proyek Baru" }.take(100),
                "projectType" to project.projectType,
                "templateId" to project.templateId.ifBlank { "tpl_cinema" },
                "aspectRatio" to project.aspectRatio,
                "exportResolution" to project.exportResolution,
                "stabilizerEnabled" to project.stabilizerEnabled,
                "stabilizerStrength" to project.stabilizerStrength.coerceIn(0.0, 1.0),
                "cinemaEffect" to project.cinemaEffect,
                "colorFilter" to project.colorFilter,
                "transitionStyle" to project.transitionStyle,
                "musicTrackId" to project.musicTrackId,
                "musicVolume" to project.musicVolume.coerceIn(0.0, 1.0),
                "beatSyncEnabled" to project.beatSyncEnabled,
                "watermarkEnabled" to project.watermarkEnabled,
                "watermarkText" to project.watermarkText.take(60),
                "watermarkPosition" to project.watermarkPosition,
                "clips" to project.clips.take(25).map { it.toMap() },
                "voiceovers" to project.voiceovers.take(25).map { it.toMap() },
                "updatedBy" to uid,
                "updatedByName" to editorName,
                "lastSyncAction" to project.lastSyncAction.ifBlank { "Proyek dibuat di Cloud Studio" }.take(140),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "projects")
            Result.failure(e)
        }
    }

    suspend fun updateProject(project: VideoProject, syncAction: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            require(project.id.isNotBlank()) { "Project ID must not be blank for update" }
            val docRef = db.collection("projects").document(project.id)
            val editorName = (displayNameProvider()?.takeIf { it.isNotBlank() } ?: "Kolaborator").take(80)

            val updates = mapOf(
                "title" to project.title.ifBlank { "Proyek Tanpa Judul" }.take(100),
                "projectType" to project.projectType,
                "templateId" to project.templateId,
                "aspectRatio" to project.aspectRatio,
                "exportResolution" to project.exportResolution,
                "stabilizerEnabled" to project.stabilizerEnabled,
                "stabilizerStrength" to project.stabilizerStrength.coerceIn(0.0, 1.0),
                "cinemaEffect" to project.cinemaEffect,
                "colorFilter" to project.colorFilter,
                "transitionStyle" to project.transitionStyle,
                "musicTrackId" to project.musicTrackId,
                "musicVolume" to project.musicVolume.coerceIn(0.0, 1.0),
                "beatSyncEnabled" to project.beatSyncEnabled,
                "watermarkEnabled" to project.watermarkEnabled,
                "watermarkText" to project.watermarkText.take(60),
                "watermarkPosition" to project.watermarkPosition,
                "clips" to project.clips.take(25).map { it.toMap() },
                "voiceovers" to project.voiceovers.take(25).map { it.toMap() },
                "updatedBy" to uid,
                "updatedByName" to editorName,
                "lastSyncAction" to syncAction.take(140),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "projects/${project.id}")
            Result.failure(e)
        }
    }

    suspend fun publishProjectInvite(project: VideoProject): Result<String> {
        return try {
            val uid = requireUserId()
            val code = project.inviteCode
            val inviteRef = db.collection("project_invites").document(code)
            val existing = inviteRef.get().await()
            if (!existing.exists()) {
                inviteRef.set(
                    mapOf(
                        "inviteCode" to code,
                        "projectId" to project.id,
                        "ownerId" to uid,
                        "projectTitle" to project.title.ifBlank { "Proyek Bersama" }.take(100),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "project_invites/${project.inviteCode}")
            Result.failure(e)
        }
    }

    suspend fun joinProjectByInviteCode(rawCode: String): Result<String> {
        return try {
            val uid = requireUserId()
            val code = rawCode.trim().uppercase()
            require(code.length in 6..16) { "Kode kolaborasi tidak valid" }
            val inviteSnap = db.collection("project_invites").document(code).get().await()
            val invite = inviteSnap.toObject(ProjectInvite::class.java)
                ?: throw IllegalArgumentException("Kode kolaborasi '$code' tidak ditemukan")
            val projectRef = db.collection("projects").document(invite.projectId)
            val editorName = (displayNameProvider()?.takeIf { it.isNotBlank() } ?: "Kolaborator").take(80)
            projectRef.update(
                mapOf(
                    "collaboratorIds" to FieldValue.arrayUnion(uid),
                    "updatedBy" to uid,
                    "updatedByName" to editorName,
                    "lastSyncAction" to "$editorName bergabung dalam kolaborasi",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(invite.projectId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "project_invites/$rawCode")
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("projects").document(projectId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "projects/$projectId")
            Result.failure(e)
        }
    }

    private fun generateInviteCode(): String {
        return "BK" + UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
    }
}
