package com.example.data.repository

import com.example.base.FirestoreEmulatorTestBase
import com.example.data.model.TimelineClip
import com.example.data.model.VideoProject
import com.example.data.model.VoiceoverTrack
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ProjectRepositoryRuleTest : FirestoreEmulatorTestBase() {

    private fun newRepository(): ProjectRepository = ProjectRepository(
        db = firestore,
        authProvider = { auth.currentUser?.uid },
        displayNameProvider = { auth.currentUser?.email?.substringBefore("@") ?: "Tester" },
        emailProvider = { auth.currentUser?.email }
    )

    @Test
    fun createAndObserveProject_authenticatedOwner_emitsRealtimeUpdates() = runBlocking {
        val aliceUid = signInTestUser("alice_${UUID.randomUUID()}@test.com")
        val repo = newRepository()

        val projectId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.createProject(
                VideoProject(
                    title = "Klip Sinematik 4K",
                    clips = listOf(
                        TimelineClip(
                            id = "clip_1",
                            title = "Intro Pantai",
                            mediaType = "video",
                            localUri = "content://media/1",
                            startMs = 0L,
                            endMs = 4500L,
                            durationMs = 4500L
                        )
                    ),
                    voiceovers = listOf(
                        VoiceoverTrack(
                            id = "vo_1",
                            title = "Narasi Pembuka",
                            localPath = "/data/vo_1.wav",
                            timelineOffsetMs = 500L,
                            durationMs = 3000L,
                            noiseReductionLevel = "studio_clean",
                            gain = 1.0,
                            waveformPeaks = listOf(0.2, 0.7, 0.5)
                        )
                    )
                )
            ).getOrThrow()
        }

        val projects = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeUserProjects().first { list -> list.any { it.id == projectId } }
        }
        val created = projects.first { it.id == projectId }
        assertEquals(aliceUid, created.ownerId)
        assertEquals("4K", created.exportResolution)
        assertEquals(1, created.voiceovers.size)
        assertEquals("studio_clean", created.voiceovers.first().noiseReductionLevel)
    }

    @Test
    fun joinProjectByInviteCode_collaboratorCanSyncEdits_intruderBlocked() = runBlocking {
        signInTestUser("owner_${UUID.randomUUID()}@test.com")
        val ownerRepo = newRepository()
        val inviteCode = "BK" + UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
        val projectId = withTimeout(DEFAULT_TIMEOUT_MS) {
            ownerRepo.createProject(
                VideoProject(title = "Proyek Kolaborasi", inviteCode = inviteCode)
            ).getOrThrow()
        }
        val created = withTimeout(FLOW_TIMEOUT_MS) {
            ownerRepo.observeProject(projectId).first { it != null }
        }
        assertNotNull(created)

        withTimeout(DEFAULT_TIMEOUT_MS) {
            ownerRepo.publishProjectInvite(created!!).getOrThrow()
        }

        // Bob joins using invite code
        val bobUid = signInTestUser("bob_${UUID.randomUUID()}@test.com")
        val bobRepo = newRepository()
        val joinedProjectId = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobRepo.joinProjectByInviteCode(inviteCode).getOrThrow()
        }
        assertEquals(projectId, joinedProjectId)

        val bobProject = withTimeout(FLOW_TIMEOUT_MS) {
            bobRepo.observeProject(projectId).first { it != null && bobUid in it.collaboratorIds }
        }!!

        // Bob updates voiceover track on shared timeline
        val updatedResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobRepo.updateProject(
                bobProject.copy(
                    voiceovers = listOf(
                        VoiceoverTrack(
                            id = "vo_bob",
                            title = "Narasi Bob",
                            localPath = "/data/vo_bob.wav",
                            timelineOffsetMs = 0L,
                            durationMs = 2000L,
                            noiseReductionLevel = "broadcast"
                        )
                    )
                ),
                syncAction = "Bob menambahkan voiceover"
            )
        }
        assertTrue(updatedResult.isSuccess)

        // Charlie (not invited) cannot read or update
        signInTestUser("charlie_${UUID.randomUUID()}@test.com")
        val charlieRepo = newRepository()
        var denied = false
        try {
            withTimeout(FLOW_TIMEOUT_MS) {
                charlieRepo.observeProject(projectId).first()
            }
        } catch (e: Exception) {
            val fsError = e.unwrapFirestoreException()
            if (fsError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                denied = true
            }
        }
        assertTrue("Charlie must be denied access", denied)
    }

    @Test
    fun observeUserProjects_unauthenticatedUser_throwsIllegalStateOrPermissionDenied() = runBlocking {
        auth.signOut()
        val repo = newRepository()
        var failed = false
        try {
            withTimeout(FLOW_TIMEOUT_MS) {
                repo.observeUserProjects().first()
            }
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 5000L
        const val FLOW_TIMEOUT_MS = 4000L
    }
}
