import XCTest
@testable import AntigravityData

final class DrawerSyncAndCacheProtectionTests: XCTestCase {

    @MainActor
    func testPartialScopedRefreshWithoutAuthoritativeWorkspacesPreservesCachedProjectsAndPinnedSummaries() async {
        let hostId = "mac-drawer-cache-01"
        let hostName = "MacBook-Dev"
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: hostName,
            version: "2.38.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(hostId)")!,
            isOnline: true
        )
        let alphaWs = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            displayName: "AlphaApp",
            activeBranch: "main",
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName
        )
        let zeroConvWs = WorkspaceInfo(
            workspaceUri: "file:///Users/dev/workspace/ZeroConvRepo",
            displayName: "ZeroConvRepo",
            activeBranch: "main",
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName
        )
        let pinnedSummary = CascadeSummary(
            cascadeId: "cas-pinned-1",
            title: "Pinned release checklist",
            projectSlug: "AlphaApp",
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            branchName: "main",
            status: .done,
            stepCount: 6,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_100),
            relativeTimeLabel: "2h",
            statusSubtitle: "Done",
            isPinned: true,
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName,
            hasResolvedTitle: true,
            hasAuthoritativeAnnotations: true
        )
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-drawer-cache-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            projects: [
                ProjectWorkspace(
                    id: "AlphaApp",
                    name: "AlphaApp",
                    pathDisplay: "/Users/dev/workspace/AlphaApp",
                    workspaceUri: "file:///Users/dev/workspace/AlphaApp",
                    runtime: .macBookPro,
                    hostName: hostName,
                    activeBranch: "main",
                    originInstanceUuid: hostId
                ),
                ProjectWorkspace(
                    id: "ZeroConvRepo",
                    name: "ZeroConvRepo",
                    pathDisplay: "/Users/dev/workspace/ZeroConvRepo",
                    workspaceUri: "file:///Users/dev/workspace/ZeroConvRepo",
                    runtime: .macBookPro,
                    hostName: hostName,
                    activeBranch: "main",
                    originInstanceUuid: hostId
                )
            ],
            workspaces: [alphaWs, zeroConvWs],
            selectedWorkspaceUri: "file:///Users/dev/workspace/AlphaApp",
            summaries: [pinnedSummary],
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            preferencesStore: InMemoryPreferencesStore(),
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.selectedHostScope = .allHosts

        let initialRevision = store.sidebarSnapshotRevision

        // Simulate a partial scoped refresh where GetWorkspaceInfos and GetAllCascadeTrajectories
        // both failed (empty authoritative sets), while Jetbox push snapshot delivered only 1 active chat.
        let partialLiveSummary = CascadeSummary(
            cascadeId: "cas-live-2",
            title: "Active chat",
            projectSlug: "AlphaApp",
            workspaceUri: "file:///Users/dev/workspace/AlphaApp",
            branchName: "main",
            status: .inProgress,
            stepCount: 2,
            updatedAt: Date(timeIntervalSince1970: 1_740_000_200),
            relativeTimeLabel: "now",
            statusSubtitle: "Working",
            isPinned: false,
            isCloud: false,
            originInstanceUuid: hostId,
            originHostName: hostName,
            hasResolvedTitle: true
        )
        let partialResult = ScopedWorkspaceSyncResult(
            workspaces: [],
            summaries: [partialLiveSummary],
            relayInstances: [
                RelayInstanceInfo(uuid: hostId, name: hostName, version: "2.38.0", status: .connected)
            ],
            refreshedLocalHostUuids: [hostId],
            refreshedLocalHostNames: [hostName],
            refreshedCloud: false,
            targetReachable: true,
            latencyMs: 42,
            authoritativeSummaryLocalHostUuids: [],
            authoritativeSummaryLocalHostNames: [],
            authoritativeWorkspaceLocalHostUuids: [],
            authoritativeWorkspaceLocalHostNames: []
        )

        await store.applyScopedHostRefreshResult(partialResult, for: .allHosts)

        let projectNames = Set(store.projects.filter { !$0.isNoProject }.map(\.name))
        XCTAssertEqual(projectNames, Set(["AlphaApp", "ZeroConvRepo"]))
        XCTAssertEqual(Set(store.workspaces.map(\.displayName)), Set(["AlphaApp", "ZeroConvRepo"]))
        XCTAssertEqual(Set(store.summaries.map(\.cascadeId)), Set(["cas-pinned-1", "cas-live-2"]))
        XCTAssertTrue(store.summaries.first(where: { $0.cascadeId == "cas-pinned-1" })?.isPinned == true)
        XCTAssertGreaterThan(store.sidebarSnapshotRevision, initialRevision)

        // In-place mutation (e.g. toggling pin on a non-first summary) must bump sidebarSnapshotRevision
        // so persistent drawer snapshot caches never stay stale.
        let beforePinRevision = store.sidebarSnapshotRevision
        store.summaries[1].isPinned.toggle()
        XCTAssertGreaterThan(store.sidebarSnapshotRevision, beforePinRevision)
    }
}
