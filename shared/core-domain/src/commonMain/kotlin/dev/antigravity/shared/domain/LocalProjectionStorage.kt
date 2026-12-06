package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
public enum class OutboxPayloadKind {
    USER_MESSAGE,
    INTERACTION_APPROVAL,
    PLAN_COMMENTS,
    DIFF_COMMENTS,
    AUTOMATION_TRIGGER,
}

@Serializable
public data class DurableOutboxEntry(
    public val id: String,
    public val cascadeId: String,
    public val kind: OutboxPayloadKind,
    public val messageText: String? = null,
    public val stepIndex: Int? = null,
    public val createdAtEpochMs: Long = currentTimeMillis(),
    public val workspaceUri: String = "",
    public val attachments: List<ComposerAttachmentChip> = emptyList(),
    public val isCloud: Boolean = false,
    public val cloudProjectId: String? = null,
    public val localProjectId: String? = null,
    public val permissionPreset: AgentPermissionPreset? = null,
    public val instanceUuidOverride: String? = null,
    public val isOptimisticDraft: Boolean = false,
    public val agentPersona: String = "Default",
    public val deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
    public val retryCount: Int = 0,
    public val nextRetryAtEpochMs: Long = 0L,
    public val lastErrorMessage: String? = null,
    public val modelId: String? = null,
    public val effort: ThinkingEffortLevel? = null,
    public val mode: CascadeExecutionMode? = null,
    public val isModelAlias: Boolean = false,
    public val knownStepCount: Int = 0,
    public val clientMessageId: String? = null,
    public val baselineMaxStepIndex: Int? = null,
    public val wasDispatchedOnline: Boolean = false,
)

/**
 * Per-host cached projection shard so refreshing online Macs never overwrites
 * or discards offline Macs' cached conversation lists or projects.
 */
@Serializable
public data class HostProjectionShard(
    public val hostKey: String,
    public val instanceId: String? = null,
    public val hostname: String,
    public val isCloud: Boolean = false,
    public val summaries: List<CascadeSummary> = emptyList(),
    public val projects: List<ProjectWorkspace> = emptyList(),
    public val updatedAtEpochMs: Long = currentTimeMillis(),
)

public object HostProjectionKey {
    public fun compute(
        isCloud: Boolean,
        instanceId: String?,
        hostname: String?,
        fallbackHostId: String,
        fallbackHostName: String,
    ): String {
        if (isCloud) return "cloud"
        val cleanId = instanceId?.trim().orEmpty()
        if (cleanId.isNotEmpty() && cleanId != "unpaired") return "host:$cleanId"
        val cleanHost = hostname?.trim().orEmpty()
        if (cleanHost.isNotEmpty()) return "host:$cleanHost"
        val fbId = fallbackHostId.trim()
        if (fbId.isNotEmpty() && fbId != "unpaired") return "host:$fbId"
        val fbHost = fallbackHostName.trim()
        if (fbHost.isNotEmpty()) return "host:$fbHost"
        return "host:default"
    }
}

/**
 * Platform-neutral local display projection & Durable Outbox storage contract.
 * - iOS: backed by `LocalProjectionStore` (atomic JSON files in Caches directory)
 * - Android: backed by Room / SQLDelight / DataStore
 * - Tests: [InMemoryProjectionStorage]
 */
public interface ProjectionStoragePort {
    public suspend fun loadAllHostShards(): List<HostProjectionShard>
    public suspend fun saveHostShards(shards: List<HostProjectionShard>)
    public suspend fun loadKnownHosts(): List<RemoteHostInstance>
    public suspend fun saveKnownHosts(hosts: List<RemoteHostInstance>)
    public suspend fun loadSteps(cascadeId: String): List<CascadeStep>
    public suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>)
    public fun peekCachedSteps(cascadeId: String): List<CascadeStep>? = null
    public suspend fun removeSteps(cascadeId: String) {}
    public suspend fun loadPendingOutbox(): List<DurableOutboxEntry>
    public suspend fun enqueueOutbox(entry: DurableOutboxEntry)
    public suspend fun updateOutbox(entry: DurableOutboxEntry) {
        removeOutbox(entry.id)
        enqueueOutbox(entry)
    }
    public suspend fun removeOutbox(entryId: String)
    public suspend fun loadFailedSends(): List<FailedSendRequest> = emptyList()
    public suspend fun saveFailedSend(request: FailedSendRequest) {}
    public suspend fun removeFailedSend(cascadeId: String) {}
    public suspend fun clearAll()
}

/**
 * Thread-safe in-memory [ProjectionStoragePort] usable across JVM, Android, and iOS.
 */
public class InMemoryProjectionStorage : ProjectionStoragePort {
    private val mutex = Mutex()
    private val shards = linkedMapOf<String, HostProjectionShard>()
    private var hosts: List<RemoteHostInstance> = emptyList()
    private val stepsByCascade = linkedMapOf<String, List<CascadeStep>>()
    @kotlin.concurrent.Volatile
    private var stepsReadSnapshot: Map<String, List<CascadeStep>> = emptyMap()
    private val outbox = mutableListOf<DurableOutboxEntry>()
    private val failedSendsByCascade = linkedMapOf<String, FailedSendRequest>()

    override suspend fun loadAllHostShards(): List<HostProjectionShard> = mutex.withLock {
        shards.values.sortedWith(compareByDescending<HostProjectionShard> { it.updatedAtEpochMs }.thenBy { it.hostKey })
    }

    override suspend fun saveHostShards(shards: List<HostProjectionShard>) {
        mutex.withLock {
            for (shard in shards) {
                this.shards[shard.hostKey] = shard
            }
        }
    }

    override suspend fun loadKnownHosts(): List<RemoteHostInstance> = mutex.withLock { hosts }

    override suspend fun saveKnownHosts(hosts: List<RemoteHostInstance>) {
        mutex.withLock { this.hosts = hosts }
    }

    override suspend fun loadSteps(cascadeId: String): List<CascadeStep> = mutex.withLock {
        stepsByCascade[cascadeId].orEmpty()
    }

    override fun peekCachedSteps(cascadeId: String): List<CascadeStep>? =
        stepsReadSnapshot[cascadeId]?.takeIf { it.isNotEmpty() }

    override suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>) {
        mutex.withLock {
            stepsByCascade[cascadeId] = steps
            stepsReadSnapshot = stepsByCascade.toMap()
        }
    }

    override suspend fun removeSteps(cascadeId: String) {
        mutex.withLock {
            if (stepsByCascade.remove(cascadeId) != null) {
                stepsReadSnapshot = stepsByCascade.toMap()
            }
        }
    }

    override suspend fun loadPendingOutbox(): List<DurableOutboxEntry> = mutex.withLock {
        outbox.toList()
    }

    override suspend fun enqueueOutbox(entry: DurableOutboxEntry) {
        mutex.withLock {
            if (outbox.none { it.id == entry.id }) {
                outbox.add(entry)
            }
        }
    }

    override suspend fun updateOutbox(entry: DurableOutboxEntry) {
        mutex.withLock {
            val idx = outbox.indexOfFirst { it.id == entry.id }
            if (idx >= 0) {
                outbox[idx] = entry
            } else {
                outbox.add(entry)
            }
        }
    }

    override suspend fun removeOutbox(entryId: String) {
        mutex.withLock {
            outbox.removeAll { it.id == entryId }
        }
    }

    override suspend fun loadFailedSends(): List<FailedSendRequest> = mutex.withLock {
        failedSendsByCascade.values.toList()
    }

    override suspend fun saveFailedSend(request: FailedSendRequest) {
        mutex.withLock {
            failedSendsByCascade[request.cascadeId] = request
        }
    }

    override suspend fun removeFailedSend(cascadeId: String) {
        mutex.withLock {
            failedSendsByCascade.remove(cascadeId)
        }
    }

    override suspend fun clearAll() {
        mutex.withLock {
            shards.clear()
            hosts = emptyList()
            stepsByCascade.clear()
            stepsReadSnapshot = emptyMap()
            outbox.clear()
            failedSendsByCascade.clear()
        }
    }
}

/**
 * Minimal synchronous UTF-8 blob persistence bridge so Swift/iOS can back KMP's
 * [ProjectionStoragePort] (`pending_outbox.json`, `failed_sends.json`, and local steps)
 * with atomic disk files without ObjC `suspend` completion-handler boilerplate.
 */
public interface SyncFileBlobStore {
    public fun readTextSync(name: String): String?
    public fun writeTextSync(name: String, content: String)
    public fun deleteSync(name: String)
    public fun clearAllSync()
}

/**
 * Disk-backed [ProjectionStoragePort] delegating durable outbox, failed-send records,
 * and step snapshots to a platform [SyncFileBlobStore] while keeping fast in-memory caching.
 */
public class FileBackedProjectionStorage(
    private val blobStore: SyncFileBlobStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ProjectionStoragePort {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
    private val shards = linkedMapOf<String, HostProjectionShard>()
    private var hosts: List<RemoteHostInstance> = emptyList()
    private val stepsByCascade = linkedMapOf<String, List<CascadeStep>>()
    private var outboxLoaded: Boolean = false
    private val outbox = mutableListOf<DurableOutboxEntry>()
    private var failedLoaded: Boolean = false
    private val failedSendsByCascade = linkedMapOf<String, FailedSendRequest>()

    private fun sanitizedStepsFileName(cascadeId: String): String {
        val safe = cascadeId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "steps_$safe.json"
    }

    private fun ensureOutboxLoadedLocked() {
        if (outboxLoaded) return
        outboxLoaded = true
        val raw = runCatching { blobStore.readTextSync(FILE_PENDING_OUTBOX) }.getOrNull() ?: return
        val decoded = runCatching { json.decodeFromString<List<DurableOutboxEntry>>(raw) }.getOrNull().orEmpty()
        outbox.clear()
        outbox.addAll(decoded)
    }

    private fun persistOutboxLocked() {
        if (outbox.isEmpty()) {
            runCatching { blobStore.deleteSync(FILE_PENDING_OUTBOX) }
        } else {
            runCatching { blobStore.writeTextSync(FILE_PENDING_OUTBOX, json.encodeToString(outbox.toList())) }
        }
    }

    private fun ensureFailedLoadedLocked() {
        if (failedLoaded) return
        failedLoaded = true
        val raw = runCatching { blobStore.readTextSync(FILE_FAILED_SENDS) }.getOrNull() ?: return
        val decoded = runCatching { json.decodeFromString<List<FailedSendRequest>>(raw) }.getOrNull().orEmpty()
        failedSendsByCascade.clear()
        for (req in decoded) {
            if (req.cascadeId.isNotBlank()) {
                failedSendsByCascade[req.cascadeId] = req
            }
        }
    }

    private fun persistFailedLocked() {
        if (failedSendsByCascade.isEmpty()) {
            runCatching { blobStore.deleteSync(FILE_FAILED_SENDS) }
        } else {
            runCatching {
                blobStore.writeTextSync(
                    FILE_FAILED_SENDS,
                    json.encodeToString(failedSendsByCascade.values.toList()),
                )
            }
        }
    }

    override suspend fun loadAllHostShards(): List<HostProjectionShard> = mutex.withLock {
        shards.values.sortedWith(compareByDescending<HostProjectionShard> { it.updatedAtEpochMs }.thenBy { it.hostKey })
    }

    override suspend fun saveHostShards(shards: List<HostProjectionShard>) {
        mutex.withLock {
            for (shard in shards) {
                this.shards[shard.hostKey] = shard
            }
        }
    }

    override suspend fun loadKnownHosts(): List<RemoteHostInstance> = mutex.withLock { hosts }

    override suspend fun saveKnownHosts(hosts: List<RemoteHostInstance>) {
        mutex.withLock { this.hosts = hosts }
    }

    override suspend fun loadSteps(cascadeId: String): List<CascadeStep> = withContext(ioDispatcher) {
        mutex.withLock {
            stepsByCascade[cascadeId]?.let { return@withLock it }
            if (cascadeId.isBlank()) return@withLock emptyList()
            val raw = runCatching { blobStore.readTextSync(sanitizedStepsFileName(cascadeId)) }.getOrNull()
                ?: return@withLock emptyList()
            val decoded = runCatching { json.decodeFromString<List<CascadeStep>>(raw) }.getOrNull().orEmpty()
            if (decoded.isNotEmpty()) {
                stepsByCascade[cascadeId] = decoded
            }
            decoded
        }
    }

    override suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>) {
        if (cascadeId.isBlank()) return
        withContext(ioDispatcher) {
            mutex.withLock {
                stepsByCascade[cascadeId] = steps
                if (steps.isEmpty()) {
                    runCatching { blobStore.deleteSync(sanitizedStepsFileName(cascadeId)) }
                } else {
                    runCatching { blobStore.writeTextSync(sanitizedStepsFileName(cascadeId), json.encodeToString(steps)) }
                }
            }
        }
    }

    override suspend fun removeSteps(cascadeId: String) {
        if (cascadeId.isBlank()) return
        withContext(ioDispatcher) {
            mutex.withLock {
                stepsByCascade.remove(cascadeId)
                runCatching { blobStore.deleteSync(sanitizedStepsFileName(cascadeId)) }
            }
        }
    }

    override suspend fun loadPendingOutbox(): List<DurableOutboxEntry> = withContext(ioDispatcher) {
        mutex.withLock {
            ensureOutboxLoadedLocked()
            outbox.toList()
        }
    }

    override suspend fun enqueueOutbox(entry: DurableOutboxEntry) {
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureOutboxLoadedLocked()
                if (outbox.none { it.id == entry.id }) {
                    outbox.add(entry)
                    persistOutboxLocked()
                }
            }
        }
    }

    override suspend fun updateOutbox(entry: DurableOutboxEntry) {
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureOutboxLoadedLocked()
                val idx = outbox.indexOfFirst { it.id == entry.id }
                if (idx >= 0) {
                    outbox[idx] = entry
                } else {
                    outbox.add(entry)
                }
                persistOutboxLocked()
            }
        }
    }

    override suspend fun removeOutbox(entryId: String) {
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureOutboxLoadedLocked()
                if (outbox.removeAll { it.id == entryId }) {
                    persistOutboxLocked()
                }
            }
        }
    }

    override suspend fun loadFailedSends(): List<FailedSendRequest> = withContext(ioDispatcher) {
        mutex.withLock {
            ensureFailedLoadedLocked()
            failedSendsByCascade.values.toList()
        }
    }

    override suspend fun saveFailedSend(request: FailedSendRequest) {
        if (request.cascadeId.isBlank()) return
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureFailedLoadedLocked()
                failedSendsByCascade[request.cascadeId] = request
                persistFailedLocked()
            }
        }
    }

    override suspend fun removeFailedSend(cascadeId: String) {
        if (cascadeId.isBlank()) return
        withContext(ioDispatcher) {
            mutex.withLock {
                ensureFailedLoadedLocked()
                if (failedSendsByCascade.remove(cascadeId) != null) {
                    persistFailedLocked()
                }
            }
        }
    }

    override suspend fun clearAll() {
        withContext(ioDispatcher) {
            mutex.withLock {
                shards.clear()
                hosts = emptyList()
                stepsByCascade.clear()
                outbox.clear()
                outboxLoaded = true
                failedSendsByCascade.clear()
                failedLoaded = true
                runCatching { blobStore.clearAllSync() }
            }
        }
    }

    private companion object {
        private const val FILE_PENDING_OUTBOX = "kmp_pending_outbox.json"
        private const val FILE_FAILED_SENDS = "kmp_failed_sends.json"
    }
}
