import Observation
import os
import XCTest
@testable import AntigravityData

@MainActor
final class SyncRelayHostsBatchTests: XCTestCase {

    func testSyncRelayInstancesBatchesHostsMutationIntoSingleObservationAndSkipsUnchangedHeartbeats() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let instances = [
            RelayInstanceInfo(uuid: "relay-uuid-1", name: "MacBook-Pro", version: "v2.32.0", status: .connected),
            RelayInstanceInfo(uuid: "relay-uuid-2", name: "Mac-Studio", version: "v2.32.0", status: .connected),
            RelayInstanceInfo(uuid: "relay-uuid-3", name: "Linux-Build", version: "v2.32.0", status: .connected)
        ]

        let hostsChangeCount = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = store.hosts
        } onChange: {
            hostsChangeCount.withLock { $0 += 1 }
        }

        store.syncRelayInstancesToHosts(
            instances,
            latencyMs: 28,
            preferredActiveInstance: instances[0],
            persistKeychainIfChanged: false
        )

        XCTAssertEqual(hostsChangeCount.withLock { $0 }, 1, "Multiple relay instances should commit to `hosts` in a single batched write")
        XCTAssertTrue(store.hosts.contains(where: { $0.instanceId == "relay-uuid-1" && $0.isOnline }))
        XCTAssertTrue(store.hosts.contains(where: { $0.instanceId == "relay-uuid-2" && $0.isOnline }))
        XCTAssertTrue(store.hosts.contains(where: { $0.instanceId == "relay-uuid-3" && $0.isOnline }))
        XCTAssertEqual(store.activeHost.instanceId, "relay-uuid-1")

        // Identical heartbeat snapshot must emit zero `@Observable` invalidations.
        let heartbeatHostsChanged = OSAllocatedUnfairLock(initialState: false)
        let heartbeatActiveHostChanged = OSAllocatedUnfairLock(initialState: false)
        let heartbeatRelayListChanged = OSAllocatedUnfairLock(initialState: false)

        withObservationTracking {
            _ = store.hosts
        } onChange: {
            heartbeatHostsChanged.withLock { $0 = true }
        }
        withObservationTracking {
            _ = store.activeHost
        } onChange: {
            heartbeatActiveHostChanged.withLock { $0 = true }
        }
        withObservationTracking {
            _ = store.availableRelayInstances
        } onChange: {
            heartbeatRelayListChanged.withLock { $0 = true }
        }

        store.syncRelayInstancesToHosts(
            instances,
            latencyMs: 28,
            preferredActiveInstance: nil,
            persistKeychainIfChanged: false
        )

        XCTAssertFalse(heartbeatHostsChanged.withLock { $0 }, "Unchanged heartbeat must not invalidate `hosts`")
        XCTAssertFalse(heartbeatActiveHostChanged.withLock { $0 }, "Unchanged heartbeat must not invalidate `activeHost`")
        XCTAssertFalse(heartbeatRelayListChanged.withLock { $0 }, "Unchanged heartbeat must not invalidate `availableRelayInstances`")

        // Dropping a peer from the roster marks it offline in a single batched `hosts` write.
        let offlineChangeCount = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = store.hosts
        } onChange: {
            offlineChangeCount.withLock { $0 += 1 }
        }

        store.syncRelayInstancesToHosts(
            [instances[0], instances[1]],
            latencyMs: 28,
            preferredActiveInstance: nil,
            persistKeychainIfChanged: false
        )

        XCTAssertEqual(offlineChangeCount.withLock { $0 }, 1)
        XCTAssertEqual(store.hosts.first(where: { $0.instanceId == "relay-uuid-3" })?.isOnline, false)
    }
}
