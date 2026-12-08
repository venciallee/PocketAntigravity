package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.WorkspaceInfo
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProjectRenameSyncTest {

    private val testHost = RemoteHostInstance(
        instanceId = "mac-rename-01",
        hostname = "MacBook-Dev",
        channel = RemoteConnectionChannel.DIRECT_HOST,
        endpointUrl = "https://mac-dev.local:42100",
    )

    @Test
    fun reconcileProjectsMergesHistoricalLocalSummariesWithOldUriByLocalProjectId() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = ConversationSyncStore(scope = backgroundScope, projectionStorage = storage)
        val stableProjectId = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"

        // 1. Prior state before rename (OldApp workspace + historical conversation)
        store.applyHandshake(
            host = testHost,
            handshake = BackendHandshakeResult(
                latencyMs = 12,
                workspaces = listOf(
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        displayName = "OldApp",
                        activeBranch = "main",
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-old-1",
                        title = "Historical conversation",
                        projectSlug = "OldApp",
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 10,
                        updatedAtEpochMs = 1_740_000_100_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
                succeededInstanceUuids = listOf(testHost.instanceId),
                authoritativeSummaryInstanceUuids = listOf(testHost.instanceId),
            ),
        )
        assertEquals(listOf("OldApp"), store.state.value.projects.map { it.name })

        // 2. Project is renamed to NewApp; historical summary still carries the pre-rename workspaceUri
        store.applyHandshake(
            host = testHost,
            handshake = BackendHandshakeResult(
                latencyMs = 15,
                workspaces = listOf(
                    WorkspaceInfo(
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        displayName = "NewApp",
                        activeBranch = "main",
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                    ),
                ),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-new-1",
                        title = "New conversation",
                        projectSlug = "NewApp",
                        workspaceUri = "file:///Users/dev/workspace/NewApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 3,
                        updatedAtEpochMs = 1_740_000_200_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                    CascadeSummary(
                        cascadeId = "cas-old-1",
                        title = "Historical conversation",
                        projectSlug = "OldApp",
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        branchName = "main",
                        status = CortexStepStatus.DONE,
                        stepCount = 10,
                        updatedAtEpochMs = 1_740_000_100_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
                succeededInstanceUuids = listOf(testHost.instanceId),
                authoritativeSummaryInstanceUuids = listOf(testHost.instanceId),
            ),
        )

        val stateAfterRename = store.state.value
        assertEquals(
            listOf("NewApp"),
            stateAfterRename.projects.filterNot { it.isNoProject }.map { it.name },
            "Renamed project must not leave behind a duplicate OldApp group",
        )
        assertEquals(2, stateAfterRename.summaries.size)
        assertTrue(stateAfterRename.summaries.all { it.projectSlug == "NewApp" })
        assertTrue(stateAfterRename.summaries.all { it.workspaceUri == "file:///Users/dev/workspace/NewApp" })

        // 3. Incremental Jetbox stream update carrying stale OldApp URI must NOT revert projectSlug
        store.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-old-1",
                        title = "Historical conversation",
                        projectSlug = "OldApp",
                        workspaceUri = "file:///Users/dev/workspace/OldApp",
                        branchName = "main",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 11,
                        updatedAtEpochMs = 1_740_000_300_000L,
                        isCloud = false,
                        localProjectId = stableProjectId,
                        originInstanceUuid = testHost.instanceId,
                        originHostName = testHost.hostname,
                        hasResolvedTitle = true,
                    ),
                ),
            ),
        )

        val updatedOld = store.state.value.summaries.first { it.cascadeId == "cas-old-1" }
        assertEquals("NewApp", updatedOld.projectSlug)
        assertEquals("file:///Users/dev/workspace/NewApp", updatedOld.workspaceUri)
        assertEquals(CortexStepStatus.IN_PROGRESS, updatedOld.status)
    }
}
