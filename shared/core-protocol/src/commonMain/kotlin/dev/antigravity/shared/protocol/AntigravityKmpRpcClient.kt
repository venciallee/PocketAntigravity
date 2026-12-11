package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeUserInteractionPayload
import dev.antigravity.shared.model.CloudTriggerAuthState
import dev.antigravity.shared.model.CloudTriggerOption
import dev.antigravity.shared.model.CloudTriggerRenewCredentialsResult
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.CustomizationsCatalog
import dev.antigravity.shared.model.DiffCompareMode
import dev.antigravity.shared.model.DiffLineComment
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.ForkConversationResult
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.GitCommitDraft
import dev.antigravity.shared.model.GitCommitResult
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.LiveModelCatalogResult
import dev.antigravity.shared.model.LiveUserProfile
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.ModelUsageQuota
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.PlanInlineComment
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteDirectoryEntry
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RemotePathStat
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.RevertCodeActionType
import dev.antigravity.shared.model.RevertFilePreview
import dev.antigravity.shared.model.RevertPreviewResult
import dev.antigravity.shared.model.SidecarManageAction
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.SyncedPermissionSettingsSnapshot
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.WorkspaceInfo
import dev.antigravity.shared.model.deriveLocalRevertFilePreviews
import dev.antigravity.shared.platform.SilentCookieRenewalResult
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.Throws
import kotlin.math.max
import kotlin.random.Random

@Serializable
public data class BackendHandshakeResult(
    public val latencyMs: Int,
    public val workspaces: List<WorkspaceInfo>,
    public val summaries: List<CascadeSummary>,
    public val cloudProjects: List<ProjectWorkspace> = emptyList(),
    public val serverVersion: String = "v2.33.0",
    public val resolvedHostname: String? = null,
    public val resolvedInstanceUuid: String? = null,
    public val resolvedAuthUser: String? = null,
    public val resolvedRelayApiKey: String? = null,
    public val availableRelayInstances: List<RelayInstanceInfo> = emptyList(),
    public val isSelectedHostOnline: Boolean = true,
    public val isCloudReachable: Boolean = false,
    public val succeededInstanceUuids: List<String> = emptyList(),
    public val initialSyncCompleted: Boolean = true,
    public val hasMoreCloudPages: Boolean = false,
    public val authoritativeSummaryInstanceUuids: List<String>? = null,
    public val cloudSummariesSucceeded: Boolean? = null,
    public val authoritativeWorkspaceInstanceUuids: List<String>? = null,
) {
    public fun effectiveAuthoritativeSummaryInstanceUuids(): List<String> =
        authoritativeSummaryInstanceUuids ?: succeededInstanceUuids

    public fun effectiveAuthoritativeWorkspaceInstanceUuids(): List<String> =
        authoritativeWorkspaceInstanceUuids ?: succeededInstanceUuids

    public fun effectiveCloudSummariesSucceeded(): Boolean =
        cloudSummariesSucceeded ?: summaries.any { it.isCloud }
}

@Serializable
public data class HostReachabilityProbeResult(
    public val latencyMs: Int,
    public val availableRelayInstances: List<RelayInstanceInfo> = emptyList(),
    public val activeRelayInstance: RelayInstanceInfo? = null,
    public val relayTopologyChanged: Boolean = false,
    public val relayMetadataChanged: Boolean = false,
    public val isSelectedHostOnline: Boolean = true,
    public val isCloudReachable: Boolean = false,
)

@Serializable
public data class FederatedWorkspaceSyncResult(
    public val workspaces: List<WorkspaceInfo>,
    public val summaries: List<CascadeSummary>,
    public val cloudProjects: List<ProjectWorkspace> = emptyList(),
    public val cloudWarmingUp: Boolean = false,
    public val availableRelayInstances: List<RelayInstanceInfo> = emptyList(),
    public val succeededInstanceUuids: List<String> = emptyList(),
    public val cloudSucceeded: Boolean = false,
    public val latencyMs: Int = 0,
    public val hasMoreCloudPages: Boolean = false,
    public val authoritativeSummaryInstanceUuids: List<String>? = null,
    public val authoritativeWorkspaceInstanceUuids: List<String>? = null,
) {
    public fun effectiveAuthoritativeSummaryInstanceUuids(): List<String> =
        authoritativeSummaryInstanceUuids ?: succeededInstanceUuids

    public fun effectiveAuthoritativeWorkspaceInstanceUuids(): List<String> =
        authoritativeWorkspaceInstanceUuids ?: succeededInstanceUuids
}

@Serializable
public data class RelayResolutionResult(
    public val selected: RelayInstanceInfo,
    public val allInstances: List<RelayInstanceInfo>,
    public val matchedAuthUser: String,
)

/**
 * Incremental frame emitted by [AntigravityKmpRpcClient.streamAgentStateUpdates] for real-time
 * message and run-status synchronization.
 */
@Serializable
public data class AgentStateLiveUpdate(
    public val cascadeId: String,
    public val steps: List<CascadeStep>,
    public val totalLength: Int? = null,
    public val runStatus: String? = null,
    public val isSnapshotComplete: Boolean = false,
    public val pendingWaitingSteps: List<CascadeStep> = emptyList(),
    public val hasWaitingStepsUpdate: Boolean = false,
)

/**
 * Kotlin Multiplatform Connect-RPC & Google Cloud Relay transport client powered by Ktor
 * (`ktor-client-okhttp` on JVM/Android, `ktor-client-darwin` on iOS with SHA-256 pinning & LAN TOFU).
 *
 * Connects either to:
 * 1. Direct LAN / Tailscale `language_server` or `mac-companion-bridge.py` (`x-codeium-csrf-token`)
 * 2. Official Google Cloud Remote Control Relay (`SAPISIDHASH` + `ApiService/ListInstances` + `ProxyCommand` + `StreamProxyCommand`)
 */
public class AntigravityKmpRpcClient(
    public val host: RemoteHostInstance,
    private val csrfToken: String? = null,
    private val sessionCookie: String? = null,
    authUser: String? = null,
    resolvedInstanceUuid: String? = null,
    relayApiKey: String? = null,
    private val tlsConfig: TlsEngineConfig = TlsEngineConfig(
        pinnedFingerprintSha256 = host.certificateFingerprintSha256
            .takeIf { it.isNotBlank() && it != "TOFU-LOCAL-TLS" && !it.startsWith("SHA256:9F:86:D0") },
        allowLocalSelfSignedTofu = host.channel == RemoteConnectionChannel.DIRECT_HOST,
    ),
    httpClientOverride: HttpClient? = null,
    private val onSetCookieReceived: (suspend (String, List<String>) -> Unit)? = null,
    private val onSilentSessionRenew: (suspend (originUrl: String, reason: String) -> SilentCookieRenewalResult?)? = null,
) {
    public companion object {
        public const val SERVICE_PREFIX: String = "/exa.language_server_pb.LanguageServerService"
        internal const val END_TO_END_FRESHNESS_WINDOW_MS: Long = 120_000L
        internal const val LIVENESS_PROBE_TIMEOUT_MS: Long = 10_000L
        internal const val TRANSIENT_PROBE_OFFLINE_THRESHOLD: Int = 2
        internal const val EXPLICIT_VERIFY_RETRY_DELAY_MS: Long = 1_000L
        internal val DEAD_INSTANCE_COOLDOWN_SCHEDULE_MS: LongArray = longArrayOf(4_000L, 10_000L, 25_000L)
        internal const val DEAD_INSTANCE_COOLDOWN_MS: Long = 4_000L
        internal const val TIMED_OUT_INSTANCE_COOLDOWN_MS: Long = 10_000L
        internal const val CLOUD_STREAM_TIMEOUT_DIAGNOSTIC_PREFIX: String = "Cloud conversation stream timed out"
        internal val DIRECT_CLOUD_CONVERSATION_PREFIXES: List<String> = listOf(
            "v1/default/jetski_remote_agents_3p_devbox/",
            "v1/default/jetski_remote_agents_3p/",
        )

        private val localDesktopOnlyMethods = setOf("OpenWorkspaceInFinder", "ReadArtifactFile")
        internal val IDEMPOTENT_READ_ONLY_PROXY_METHODS: Set<String> = setOf(
            "GetWorkspaceInfos",
            "GetAllCascadeTrajectories",
            "GetWorkingDirectories",
            "GetCascadeTrajectorySteps",
            "GetCascadeTrajectory",
            "GetUserStatus",
            "RetrieveUserQuotaSummary",
            "GetPermissionSettings",
            "GetCascadeModelConfigs",
            "GetAvailableModels",
            "GetAllCustomAgentConfigs",
        )
        // Only lightweight liveness/sync probe RPCs self-heal client-side timeouts via a 1-shot
        // unary pool reset + retry; heavy trajectory reads short-circuit timeouts and non-critical
        // metadata RPCs avoid double-firing.
        internal val TIMEOUT_RETRYABLE_PROXY_METHODS: Set<String> = setOf(
            "GetWorkspaceInfos",
            "GetAllCascadeTrajectories",
            "GetWorkingDirectories",
        )
        internal val NON_CRITICAL_METADATA_RPC_METHODS: Set<String> = setOf(
            "GetUserStatus",
            "RetrieveUserQuotaSummary",
            "GetCascadeModelConfigs",
            "GetCascadeModelConfigData",
            "GetAvailableModels",
            "GetAllCustomAgentConfigs",
            "GetCommandModelConfigs",
            "GetUnleashData",
            "JetboxReadUserConfig",
            "GetPermissionSettings",
        )
        private val TRAJECTORY_READ_METHODS: Set<String> = setOf(
            "GetCascadeTrajectorySteps",
            "GetCascadeTrajectory",
            "LoadTrajectory",
        )

        /**
         * Builds the 4 sequential single-field `JetboxWriteState` payloads matching Antigravity Web's
         * `Settings > General > Permissions > This computer` preset write sequence.
         * Uses canonical proto3 enum integers so Go `protojson` accepts them regardless of enum string prefix.
         */
        public fun buildJetboxUserSettingsPayloads(
            preset: AgentPermissionPreset,
        ): List<Pair<String, JsonObject>> {
            val resolved = preset.resolveForRuntime(isRemote = false)
            val sandboxEnabled: Boolean
            val autoExecEnum: Int
            val nonWorkspacePolicyEnum: Int
            val presetEnum: Int
            when (resolved) {
                AgentPermissionPreset.REQUEST_REVIEW -> {
                    sandboxEnabled = false
                    autoExecEnum = 1 // CascadeCommandsAutoExecution.OFF
                    nonWorkspacePolicyEnum = 2 // AgentSettingPolicy.ASK
                    presetEnum = 2 // AgentPermissionPreset.REQUEST_REVIEW
                }
                AgentPermissionPreset.DEFAULT_POLICY,
                AgentPermissionPreset.INHERIT_GLOBAL,
                -> {
                    sandboxEnabled = true
                    autoExecEnum = 4 // CascadeCommandsAutoExecution.PROCEED_IN_SANDBOX
                    nonWorkspacePolicyEnum = 2 // AgentSettingPolicy.ASK
                    presetEnum = 1 // AgentPermissionPreset.DEFAULT
                }
                AgentPermissionPreset.AUTO -> {
                    sandboxEnabled = true
                    autoExecEnum = 2 // CascadeCommandsAutoExecution.AUTO
                    nonWorkspacePolicyEnum = 2 // AgentSettingPolicy.ASK
                    presetEnum = 6 // AgentPermissionPreset.AUTO
                }
                AgentPermissionPreset.TURBO -> {
                    sandboxEnabled = false
                    autoExecEnum = 3 // CascadeCommandsAutoExecution.EAGER
                    nonWorkspacePolicyEnum = 1 // AgentSettingPolicy.ALLOW
                    presetEnum = 3 // AgentPermissionPreset.TURBO
                }
            }
            fun wrap(fieldName: String, value: JsonElement): Pair<String, JsonObject> =
                fieldName to buildJsonObject {
                    put(
                        "userConfig",
                        buildJsonObject {
                            put(
                                "userSettings",
                                buildJsonObject {
                                    put(fieldName, value)
                                },
                            )
                        },
                    )
                }
            return listOf(
                wrap("enableTerminalSandbox", JsonPrimitive(sandboxEnabled)),
                wrap("autoExecutionPolicy", JsonPrimitive(autoExecEnum)),
                wrap("nonWorkspaceFileAccessPolicy", JsonPrimitive(nonWorkspacePolicyEnum)),
                wrap("permissionPreset", JsonPrimitive(presetEnum)),
            )
        }

        public fun extractUnknownProtoFieldName(message: String): String? =
            ProtocolCompatibilityEngine.extractUnknownProtoFieldName(message)

        internal fun isExplicitRemoteAgentUnavailableError(statusCode: Int, statusMessage: String): Boolean {
            if (statusCode != 403) return false
            val lower = statusMessage.lowercase()
            return lower.contains("remote_agent_not_available") ||
                lower.contains("remote agents are not available")
        }

        public fun buildToolConfigForPermissionPreset(preset: AgentPermissionPreset): JsonObject = buildJsonObject {
            put("code", buildJsonObject { put("allowEditGitignore", true) })
            put("viewFile", buildJsonObject { put("allowViewGitignore", true) })
            put("grep", buildJsonObject { put("allowAccessGitignore", true) })
            when (preset) {
                AgentPermissionPreset.REQUEST_REVIEW -> {
                    put("runCommand", buildJsonObject {
                        put("autoCommandConfig", buildJsonObject {
                            put("autoExecutionPolicy", "CASCADE_COMMANDS_AUTO_EXECUTION_OFF")
                        })
                    })
                    put("notifyUser", buildJsonObject { put("artifactReviewMode", "ARTIFACT_REVIEW_MODE_ALWAYS") })
                }
                AgentPermissionPreset.AUTO -> {
                    put("runCommand", buildJsonObject {
                        put("autoCommandConfig", buildJsonObject {
                            put("autoExecutionPolicy", "CASCADE_COMMANDS_AUTO_EXECUTION_AUTO")
                        })
                    })
                    put("notifyUser", buildJsonObject { put("artifactReviewMode", "ARTIFACT_REVIEW_MODE_AUTO") })
                }
                AgentPermissionPreset.TURBO -> {
                    put("runCommand", buildJsonObject {
                        put("autoCommandConfig", buildJsonObject {
                            put("autoExecutionPolicy", "CASCADE_COMMANDS_AUTO_EXECUTION_EAGER")
                        })
                    })
                    put("notifyUser", buildJsonObject { put("artifactReviewMode", "ARTIFACT_REVIEW_MODE_TURBO") })
                }
                AgentPermissionPreset.DEFAULT_POLICY,
                AgentPermissionPreset.INHERIT_GLOBAL,
                -> {
                    put("notifyUser", buildJsonObject { put("artifactReviewMode", "ARTIFACT_REVIEW_MODE_AUTO") })
                }
            }
        }

        internal fun extractJsonTruncationCeiling(response: JsonObject, fallbackStepCount: Int): Int? {
            val truncatedPrim = response["truncatedAt"] as? JsonPrimitive
            if (truncatedPrim != null && truncatedPrim !is JsonNull) {
                val parsed = truncatedPrim.intOrNull ?: truncatedPrim.contentOrNull?.toIntOrNull()
                if (parsed != null) {
                    if (parsed > 0) return parsed
                } else if (truncatedPrim.booleanOrNull == true) {
                    return max(1, fallbackStepCount)
                }
            }
            val isTruncated = (response["isTruncated"] as? JsonPrimitive)?.booleanOrNull == true
            val truncated = (response["truncated"] as? JsonPrimitive)?.booleanOrNull == true
            if (isTruncated || truncated) {
                return max(1, fallbackStepCount)
            }
            return null
        }

        internal fun isJsonPayloadLimitError(error: Throwable): Boolean {
            if (error is AntigravityRpcError.HttpError) {
                if (error.statusCode == 413) return true
                val lower = error.body.lowercase()
                return lower.contains("resource_exhausted") ||
                    lower.contains("message too large") ||
                    lower.contains("max message size") ||
                    lower.contains("payload too large") ||
                    lower.contains("too many steps")
            }
            val lower = error.message?.lowercase().orEmpty()
            return lower.contains("resource_exhausted") ||
                lower.contains("message too large") ||
                lower.contains("max message size") ||
                lower.contains("payload too large") ||
                lower.contains("too many steps")
        }

        internal fun isBinaryProtobufUnsupportedError(error: Throwable): Boolean {
            if (error is AntigravityRpcError.HttpError) {
                if (error.statusCode == 415 || error.statusCode == 406 || error.statusCode == 501) {
                    return true
                }
                if (error.statusCode == 400) {
                    val lower = error.body.lowercase()
                    return lower.contains("unsupported media") ||
                        lower.contains("application/proto") ||
                        lower.contains("content-type") ||
                        lower.contains("invalid json") ||
                        lower.contains("unexpected character")
                }
            }
            return false
        }

        public fun isWildcardRelayIdentifier(raw: String): Boolean {
            val trimmed = raw.trim().lowercase()
            return trimmed.isEmpty() ||
                trimmed == "r" ||
                trimmed == "auto" ||
                trimmed == "unpaired" ||
                trimmed == "antigravity-cloud" ||
                trimmed == "macbook-pro-local"
        }

        public fun unwrapConnectFramedPayloadIfNeeded(data: ByteArray): ByteArray {
            if (data.size < 5) return data
            val first = data[0].toInt() and 0xFF
            if (first != 0x00 && first != 0x01) return data
            val parser = ConnectStreamParser()
            val frames = parser.feed(data).filter { !it.isEndStream }
            if (frames.isEmpty()) return data
            if (frames.size == 1) {
                val frame = frames[0]
                val decoded = if (frame.isCompressed) {
                    CloudRelayJspbCodec.decompressPayloadIfNeeded(frame.payload)
                } else {
                    frame.payload
                }
                return if (decoded.isEmpty()) data else decoded
            }
            val decodedParts = ArrayList<ByteArray>(frames.size)
            var totalSize = 0
            for (frame in frames) {
                val decoded = if (frame.isCompressed) {
                    CloudRelayJspbCodec.decompressPayloadIfNeeded(frame.payload)
                } else {
                    frame.payload
                }
                if (decoded.isNotEmpty()) {
                    decodedParts.add(decoded)
                    totalSize += decoded.size
                }
            }
            if (totalSize == 0) return data
            val out = ByteArray(totalSize)
            var pos = 0
            for (part in decodedParts) {
                part.copyInto(out, destinationOffset = pos)
                pos += part.size
            }
            return out
        }

        internal fun randomUuidV4(): String {
            val bytes = Random.nextBytes(16)
            bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
            bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
            val hex = "0123456789abcdef"
            val sb = StringBuilder(36)
            for (i in 0 until 16) {
                if (i == 4 || i == 6 || i == 8 || i == 10) sb.append('-')
                val v = bytes[i].toInt() and 0xFF
                sb.append(hex[v ushr 4])
                sb.append(hex[v and 0x0F])
            }
            return sb.toString()
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val stateMutex = Mutex()
    private val ownsHttpClients: Boolean = (httpClientOverride == null)
    private val endpointBaseUrl: String = host.endpointUrl.trimEnd('/')
    private val parsedTarget = RemoteHostInstance.parseRemoteControlTarget(host.endpointUrl)
    private val relayOrigin: String = SapisidHashGenerator.normalizeOrigin(
        parsedTarget?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN
    )
    private val endpointHost: String = extractHostFromUrl(host.endpointUrl)

    private val explicitAuthUser: String? = authUser ?: parsedTarget?.authUser
    private var currentAuthUser: String = explicitAuthUser ?: "0"
    @kotlin.concurrent.Volatile
    private var activeSessionCookie: String? = if (host.channel == RemoteConnectionChannel.CLOUD_RELAY) {
        sessionCookie?.let { SapisidHashGenerator.sanitizeGoogleRelayCookieHeader(it) }?.takeIf { it.isNotEmpty() }
    } else {
        sessionCookie
    }
    private var targetInstanceIdentifier: String =
        parsedTarget?.instanceId?.takeIf { it.isNotEmpty() } ?: host.instanceId
    private var targetHostName: String = host.hostname
    private var resolvedInstanceUuidState: String? = resolvedInstanceUuid
    private var currentRelayApiKey: String? = relayApiKey?.trim()?.takeIf { it.isNotEmpty() }
    private var discoveredRelayApiKeyCandidates: List<String> = emptyList()
    private val rejectedRelayApiKeys = mutableSetOf<String>()
    private var attemptedApiKeyDiscovery: Boolean = false
    private var didRunOriginApiKeyDiscovery: Boolean = false
    private val apiKeyDiscoveryMutex = Mutex()
    internal var apiKeyDiscoveryTimeoutMs: Long = 10_000L
    internal var handshakeBudgetMs: Long = 20_000L
    @kotlin.concurrent.Volatile
    private var activeHandshakeDeadlineMs: Long = 0L
    @kotlin.concurrent.Volatile
    private var suppressSilentRenewalForHandshake: Boolean = false
    private val silentRenewalMutex = Mutex()
    private var lastSilentRenewalAttemptAtMs: Long = 0L
    private var lastCookieFreshAtMs: Long = currentTimeMillis()
    private var earliestCookieExpiryAtMs: Long? = null
    internal var silentRenewalCooldownMs: Long = 60_000L
    private var cachedRelayInstances: List<RelayInstanceInfo> = emptyList()
    private val lastEndToEndVerifiedAtMsByUuid = linkedMapOf<String, Long>()
    private val consecutiveTransientProbeFailuresByUuid = linkedMapOf<String, Int>()
    private val deadInstanceUntilMsByUuid = linkedMapOf<String, Long>()
    private val deadInstanceStrikesByUuid = linkedMapOf<String, Int>()
    private val deadInstanceObservedUpdatedAtMsByUuid = linkedMapOf<String, Long>()
    private val timedOutInstanceUntilMsByUuid = linkedMapOf<String, Long>()
    private var preferredCloudInstanceUuid: String? = null
    private val cachedCloudProjectsById = linkedMapOf<String, ProjectWorkspace>()
    private var cachedValidUpstreamModels: Set<String>? = null
    private var cachedDefaultUpstreamModel: String? = null
    private val cachedDesktopModelsById = linkedMapOf<String, CascadeModelConfig>()
    private var cachedCloudValidUpstreamModels: Set<String> = emptySet()
    private var cachedCloudDefaultUpstreamModel: String? = null
    private var cachedCloudGroupedModels: List<CascadeModelConfig> = emptyList()
    private var cachedCloudModelsFetchedAtMs: Long = 0L
    private val wokenInstanceCascadeKeys = mutableSetOf<String>()
    private data class ReadDirWorkspaceFileCacheEntry(
        val items: List<dev.antigravity.shared.model.WorkspaceFileSearchItem>,
        val fetchedAtMs: Long,
    )
    private val readDirWorkspaceFileCache = linkedMapOf<String, ReadDirWorkspaceFileCacheEntry>()
    private val pinnedInstanceByCascadeId = linkedMapOf<String, String>()
    private val capabilityProfilesByHost = linkedMapOf<String, HostCapabilityProfile>()
    @kotlin.concurrent.Volatile
    private var onStrippedFieldLearned: ((hostKey: String, method: String, field: String) -> Unit)? = null
    private val repairedStepCache = linkedMapOf<String, CascadeStep>()
    private val attemptedRepairStepKeys = linkedSetOf<String>()
    private val learnedWireStepTypeByHost = linkedMapOf<String, CortexStepType>()
    private val learnedHousekeepingWireKeys = mutableSetOf<String>()
    private val stepOffsetIgnoredHosts = mutableSetOf<String>()

    private enum class RelayLivenessOutcome {
        ALIVE,
        DEFINITELY_OFFLINE,
        TRANSIENT_FAILURE,
    }

    private enum class CloudTrajectoryBackendField(val jsonKey: String?) {
        BACKEND("backend"),
        BACKEND_TYPE("backendType"),
        NONE(null),
    }

    private val preferredCloudBackendFieldByHostAndMethod = linkedMapOf<String, CloudTrajectoryBackendField>()

    private suspend fun recordPinnedInstanceForCascade(cascadeId: String, instanceUuid: String?) {
        val cid = cascadeId.trim()
        val uuid = instanceUuid?.trim().orEmpty()
        if (cid.isEmpty() || uuid.isEmpty()) return
        stateMutex.withLock {
            pinnedInstanceByCascadeId[cid] = uuid
            if (pinnedInstanceByCascadeId.size > 256) {
                val oldest = pinnedInstanceByCascadeId.keys.firstOrNull()
                if (oldest != null) pinnedInstanceByCascadeId.remove(oldest)
            }
        }
    }

    private suspend fun pinnedInstanceForCascade(cascadeId: String): String? {
        val cid = cascadeId.trim()
        if (cid.isEmpty()) return null
        return stateMutex.withLock {
            val pinned = pinnedInstanceByCascadeId[cid]?.takeIf { it.isNotBlank() } ?: return@withLock null
            if (isRelayInstanceInDeadCooldownLocked(pinned)) return@withLock null
            if (cachedRelayInstances.isEmpty() || cachedRelayInstances.any { it.uuid == pinned && it.status.isReachable }) {
                pinned
            } else {
                null
            }
        }
    }

    private fun extractServerCascadeId(res: JsonObject): String? {
        val directKeys = listOf("cascadeId", "conversationId", "trajectoryId")
        for (key in directKeys) {
            (res[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        for (nestedKey in listOf("cascade", "conversation", "trajectory")) {
            val nested = res[nestedKey] as? JsonObject ?: continue
            for (key in directKeys) {
                (nested[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return null
    }

    @kotlin.concurrent.Volatile
    private var handshakeStartMs: Long = currentTimeMillis()

    @kotlin.concurrent.Volatile
    private var handshakeKeySource: String = if (relayApiKey?.trim()?.isNotEmpty() == true) {
        "provided(${relayApiKey.trim().length})"
    } else {
        "none"
    }

    @kotlin.concurrent.Volatile
    private var handshakeTraceEvents: List<String> = emptyList()

    private fun resetHandshakeTrace() {
        handshakeStartMs = currentTimeMillis()
        handshakeTraceEvents = emptyList()
    }

    private fun recordHandshakeTrace(event: String) {
        val elapsed = max(0L, currentTimeMillis() - handshakeStartMs)
        val entry = "$event@${elapsed}ms"
        val current = handshakeTraceEvents
        handshakeTraceEvents = if (current.size >= 16) current.drop(1) + entry else current + entry
    }

    /**
     * Zero-secret stage-by-stage handshake diagnostic breadcrumb (never prints cookie values or API key text).
     */
    public fun currentHandshakeDiagnostic(): String {
        val originHost = extractHostFromUrl(relayOrigin).ifEmpty { relayOrigin }
        val ck = SapisidHashGenerator.summarizeCookieNames(activeSessionCookie.orEmpty())
        val trace = handshakeTraceEvents.joinToString("->").ifEmpty { "init" }
        return "engine=${platformTransportEngineName()} origin=$originHost key=$handshakeKeySource ck=$ck trace=$trace"
    }

    public suspend fun currentSessionCookieHeader(): String? =
        stateMutex.withLock { activeSessionCookie }

    @Throws(Throwable::class)
    public suspend fun lastCookieFreshEpochMs(): Long =
        stateMutex.withLock { lastCookieFreshAtMs }

    @Throws(Throwable::class)
    public suspend fun earliestCookieExpiryEpochMs(): Long? =
        stateMutex.withLock { earliestCookieExpiryAtMs }

    /**
     * Applies freshly rotated Google cookies (and optional refreshed `X-Goog-Api-Key` / `authUser`)
     * captured from a headless WebView renewal directly into the in-memory session state.
     */
    @Throws(Throwable::class)
    public suspend fun applyRenewedSession(
        cookieHeader: String,
        relayApiKey: String? = null,
        authUser: String? = null,
        earliestCookieExpiresAtEpochMs: Long? = null,
    ): Boolean {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return false
        val sanitized = SapisidHashGenerator.sanitizeGoogleRelayCookieHeader(cookieHeader)
        if (!SapisidHashGenerator.hasRequiredGoogleAuthCookies(sanitized)) return false
        val trimmedKey = relayApiKey?.trim()?.takeIf { it.isNotEmpty() }
        val trimmedUser = authUser?.trim()?.takeIf { it.isNotEmpty() }
        val nowMs = currentTimeMillis()
        stateMutex.withLock {
            activeSessionCookie = sanitized
            lastCookieFreshAtMs = nowMs
            val existingExpiry = earliestCookieExpiryAtMs
            if (earliestCookieExpiresAtEpochMs != null && earliestCookieExpiresAtEpochMs > nowMs) {
                earliestCookieExpiryAtMs = earliestCookieExpiresAtEpochMs
            } else if (existingExpiry != null && existingExpiry <= nowMs + 60L * 60L * 1_000L) {
                // Cleared stale near-expiry marker until fresh Set-Cookie or Cookie Jar reports a new expiry.
                earliestCookieExpiryAtMs = null
            }
            if (trimmedKey != null && trimmedKey !in rejectedRelayApiKeys) {
                currentRelayApiKey = trimmedKey
                handshakeKeySource = "renewed(len=${trimmedKey.length})"
            }
            if (explicitAuthUser == null && trimmedUser != null) {
                currentAuthUser = trimmedUser
            }
            directOnePlatformCloudUnsupported = false
        }
        return true
    }

    public fun setSuppressSilentRenewalDuringHandshake(suppress: Boolean) {
        suppressSilentRenewalForHandshake = suppress
    }

    private fun hasHandshakeBudgetAtLeast(minMs: Long): Boolean {
        val deadline = activeHandshakeDeadlineMs
        if (deadline <= 0L) return true
        return (deadline - currentTimeMillis()) >= minMs
    }

    private fun remainingHandshakeBudgetMs(minMs: Long, maxMs: Long): Long {
        val safeMax = maxOf(1L, maxMs)
        val safeMin = minOf(maxOf(1L, minMs), safeMax)
        val deadline = activeHandshakeDeadlineMs
        if (deadline <= 0L) return safeMax
        val remaining = deadline - currentTimeMillis()
        return remaining.coerceIn(safeMin, safeMax)
    }

    /**
     * Single-flight, cooldown-bounded silent headless browser renewal triggered on HTTP 401/403
     * (or proactive foreground keep-alive). Concurrent callers coalesce behind `silentRenewalMutex`:
     * if another caller already refreshed `activeSessionCookie`, waiting callers immediately return `true`
     * without launching a second headless WebView.
     */
    internal suspend fun attemptSilentSessionRenewal(
        reason: String,
        force: Boolean = false,
    ): Boolean {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return false
        if (!force && suppressSilentRenewalForHandshake) {
            recordHandshakeTrace("silentRenew:skipFresh")
            return false
        }
        if (!force && activeHandshakeDeadlineMs > 0L && !hasHandshakeBudgetAtLeast(4_000L)) {
            recordHandshakeTrace("silentRenew:skipBudget")
            return false
        }
        val renewer = onSilentSessionRenew ?: return false
        val cookieBeforeWait = currentSessionCookieHeader()
        return silentRenewalMutex.withLock {
            val currentCookie = currentSessionCookieHeader()
            if (!force && !currentCookie.isNullOrEmpty() && currentCookie != cookieBeforeWait) {
                return@withLock true
            }
            val nowMs = currentTimeMillis()
            if (!force && lastSilentRenewalAttemptAtMs > 0L && (nowMs - lastSilentRenewalAttemptAtMs) < silentRenewalCooldownMs) {
                return@withLock false
            }
            lastSilentRenewalAttemptAtMs = nowMs
            recordHandshakeTrace("silentRenew:$reason")
            val outcome = try {
                renewer(relayOrigin, reason)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val renewedCookie = outcome?.cookieHeader?.trim()?.takeIf { it.isNotEmpty() }
            if (outcome != null && !outcome.requiresInteractiveSignIn && renewedCookie != null) {
                val applied = applyRenewedSession(
                    cookieHeader = renewedCookie,
                    relayApiKey = outcome.relayApiKey,
                    authUser = outcome.authUser,
                    earliestCookieExpiresAtEpochMs = outcome.earliestCookieExpiresAtEpochMs,
                )
                recordHandshakeTrace("silentRenew:${if (applied) "ok" else "invalid"}")
                applied
            } else {
                recordHandshakeTrace(
                    "silentRenew:${if (outcome?.requiresInteractiveSignIn == true) "interactive" else "fail"}"
                )
                false
            }
        }
    }

    private suspend fun recordResponseSetCookies(originUrl: String, response: HttpResponse) {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return
        val rawSetCookies = response.headers.getAll(io.ktor.http.HttpHeaders.SetCookie)
            ?.filter { it.isNotBlank() }
            .orEmpty()
        if (rawSetCookies.isEmpty()) return
        val setCookies = rawSetCookies.flatMap(SapisidHashGenerator::splitFoldedSetCookieHeader)
        if (setCookies.isEmpty()) return
        val nowMs = currentTimeMillis()
        val observedExpiryMs = SapisidHashGenerator.earliestAuthCookieExpiryEpochMs(setCookies, nowEpochMs = nowMs)
        stateMutex.withLock {
            val previous = activeSessionCookie.orEmpty()
            val updated = SapisidHashGenerator.applySetCookieHeaders(previous, setCookies)
            if (updated.isNotEmpty()) {
                activeSessionCookie = updated
                // Only bump full session freshness when Google rotates PSIDTS directly; SIDCC-only
                // rotations still need periodic headless RotateCookies keep-alive for __Secure-1PSIDTS.
                val rotatedPsidts = setCookies.any { raw ->
                    val name = raw.substringBefore('=').trim()
                    name == "__Secure-1PSIDTS" || name == "__Secure-3PSIDTS"
                }
                if (rotatedPsidts && updated != previous) {
                    lastCookieFreshAtMs = nowMs
                }
            }
            if (observedExpiryMs != null) {
                val existing = earliestCookieExpiryAtMs
                earliestCookieExpiryAtMs = if (existing == null || existing <= nowMs) {
                    observedExpiryMs
                } else {
                    minOf(existing, observedExpiryMs)
                }
            }
        }
        try {
            onSetCookieReceived?.invoke(originUrl, setCookies)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort propagation to live platform cookie store.
        }
    }

    /**
     * Controls whether Antigravity Cloud conversations and Cloud sync are allowed to fall back to a
     * Desktop `ProxyCommand` Relay host. Disabled (`false`) by default: Cloud conversations stay strictly
     * on 1-hop Direct OnePlatform (`aicode.clients6.google.com`) with 3x exponential-backoff retries unless
     * a user explicitly selects Desktop Relay in the future (or when running against a `127.0.0.1` loopback mock).
     */
    public var allowCloudDesktopRelayFallback: Boolean = false
    internal var directCloudRetryBaseDelayMs: Long = if (!ownsHttpClients) 10L else 500L
    internal var transientTunnelRetryDelayMs: Long = if (!ownsHttpClients) 25L else 1_600L
    internal var directCloudEnsureEnvPollIntervalMs: Long = if (!ownsHttpClients) 15L else 1_000L
    internal var directCloudEnsureEnvMaxWaitMs: Long = if (!ownsHttpClients) 3_000L else 120_000L
    internal var transportRetryDelayMs: Long = if (!ownsHttpClients) 0L else 250L

    private var directOnePlatformCloudUnsupported: Boolean = false
    @kotlin.concurrent.Volatile
    private var observedDirectCloudAccountUnavailable: Boolean = false
    private var lastDirectCloudVerifiedAtMs: Long? = null

    public fun hasObservedDirectCloudAccountUnavailable(): Boolean = observedDirectCloudAccountUnavailable

    @Throws(Throwable::class)
    public suspend fun seedDirectCloudAccountUnavailable(unavailable: Boolean) {
        stateMutex.withLock {
            directOnePlatformCloudUnsupported = unavailable
            observedDirectCloudAccountUnavailable = unavailable
        }
    }

    @Throws(Throwable::class)
    public suspend fun clearDirectCloudAccountUnavailable() {
        stateMutex.withLock {
            directOnePlatformCloudUnsupported = false
            observedDirectCloudAccountUnavailable = false
            unsupportedDirectOnePlatformMethods.remove("ListAvailableModels")
            cachedCloudValidUpstreamModels = emptySet()
            cachedCloudDefaultUpstreamModel = null
            cachedCloudGroupedModels = emptyList()
            cachedCloudModelsFetchedAtMs = 0L
        }
    }
    private val unsupportedDirectOnePlatformMethods: MutableSet<String> = linkedSetOf()
    private var preferredCloudConversationPrefix: String? = null
    private val qualifiedCloudIdByBareId: LinkedHashMap<String, String> = linkedMapOf()
    private val authoritativeCloudIds: LinkedHashSet<String> = linkedSetOf()
    private val directCloudMissingCascadeIds: LinkedHashSet<String> = linkedSetOf()
    private val knownCloudHintIds: LinkedHashSet<String> = linkedSetOf()
    private var pendingCloudNextPageToken: String? = null
    private val cachedDirectCloudTriggerIds: MutableSet<String> = linkedSetOf()
    private data class CachedLocalProjectInfo(
        val id: String,
        val name: String,
        val workspaceUri: String,
        val normalizedUriKey: String,
        val activeBranch: String,
        val updatedAtMs: Long,
    )
    private val cachedLocalProjectNameById: LinkedHashMap<String, String> = linkedMapOf()
    private val cachedLocalProjectIdByName: LinkedHashMap<String, String> = linkedMapOf()
    private val cachedLocalProjectIdByHostAndUri: LinkedHashMap<String, String> = linkedMapOf()
    private val cachedLocalProjectIdByHostAndName: LinkedHashMap<String, String> = linkedMapOf()
    private val cachedLocalProjectsByHostAndId: LinkedHashMap<String, CachedLocalProjectInfo> = linkedMapOf()
    private val observedLocalProjectUpdatedMsByHostAndUri: LinkedHashMap<String, Long> = linkedMapOf()
    private val lastLocalProjectFetchMsByHost: LinkedHashMap<String, Long> = linkedMapOf()
    private var lastLocalProjectFetchMs: Long = 0L

    public fun shouldFallbackCloudToDesktopRelay(): Boolean {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return true
        if (allowCloudDesktopRelayFallback) return true
        return SapisidHashGenerator.isLoopbackOrigin(SapisidHashGenerator.normalizeOrigin(relayOrigin))
    }

    private fun isRetryableDirectOnePlatformStatusCode(statusCode: Int): Boolean =
        statusCode == 408 || statusCode == 429 || statusCode in 500..504

    private fun isRetryableDirectOnePlatformReason(reason: String): Boolean =
        reason == "timeout" ||
            reason == "non-http" ||
            reason.startsWith("transport:") ||
            reason.startsWith("http-408") ||
            reason.startsWith("http-429") ||
            reason.startsWith("http-500") ||
            reason.startsWith("http-502") ||
            reason.startsWith("http-503") ||
            reason.startsWith("http-504")

    private suspend fun delayDirectCloudRetryBackoff(retryAttempt: Int) {
        val base = maxOf(0L, directCloudRetryBaseDelayMs)
        if (base <= 0L) return
        val expMs = base * (1L shl maxOf(0, retryAttempt - 1).coerceAtMost(4))
        val jitterMs = if (hasCustomHttpClientOverride) 0L else kotlin.random.Random.nextLong(0L, maxOf(1L, base / 4L + 1L))
        delay(expMs + jitterMs)
    }

    private suspend fun hasDirectCloudSessionBeenVerified(): Boolean =
        stateMutex.withLock { lastDirectCloudVerifiedAtMs != null }

    private fun isExplicitSessionAuthExpired403Reason(reason: String): Boolean {
        val lower = reason.lowercase()
        return lower.contains("unauthenticated") ||
            lower.contains("not signed in") ||
            lower.contains("sign in") ||
            lower.contains("session expired") ||
            lower.contains("login required") ||
            lower.contains("invalid credentials") ||
            lower.contains("authuser")
    }

    private fun formatDirectCloud403ConversationError(
        operation: String,
        reason: String,
    ): String {
        val detail = reason.substringAfter(':', "").trim()
        val lower = detail.lowercase()
        val isGenericPermissionDenied = detail.isEmpty() ||
            lower == "permission_denied" ||
            lower == "permission denied" ||
            lower == "the caller does not have permission" ||
            lower == "the caller does not have permission."
        return if (!isGenericPermissionDenied) {
            "Antigravity Cloud denied access (403) while $operation: $detail"
        } else {
            "This Cloud conversation is no longer accessible or may have been deleted (403). Pull to refresh conversations."
        }
    }

    private suspend fun toDirectCloudRpcError(
        operation: String,
        reason: String,
        timedOut: Boolean = false,
    ): AntigravityRpcError {
        if (reason == "no-cookie" || reason.startsWith("auth-401")) {
            return AntigravityRpcError.Unauthorized(
                "Google Sign-In session expired while trying to $operation on Antigravity Cloud. Please sign in again.",
            )
        }
        if (reason.startsWith("auth-403")) {
            // Once the Google Cloud session has been verified (e.g. ListConversations/ListProjects succeeded),
            // a 403 PERMISSION_DENIED on a single conversation/resource is resource-level (e.g. deleted trigger
            // or inaccessible conversation) and must NEVER kick the user out globally.
            if (hasDirectCloudSessionBeenVerified() && !isExplicitSessionAuthExpired403Reason(reason)) {
                return AntigravityRpcError.HttpError(
                    403,
                    formatDirectCloud403ConversationError(operation, reason),
                )
            }
            return AntigravityRpcError.Unauthorized(
                "Google Cloud permission denied (403) while trying to $operation ($reason). Please sign in again.",
            )
        }
        if (timedOut || reason == "timeout") {
            return AntigravityRpcError.HttpError(
                504,
                "Antigravity Cloud timed out while trying to $operation. Tap Retry.",
            )
        }
        if (reason.startsWith("http-404") || reason == "not-found") {
            return AntigravityRpcError.HttpError(
                404,
                "This Cloud conversation could not be found on Antigravity Cloud ($reason).",
            )
        }
        if (reason.startsWith("http-400")) {
            return AntigravityRpcError.HttpError(
                400,
                "Antigravity Cloud rejected the request ($reason). Tap Retry.",
            )
        }
        return AntigravityRpcError.HttpError(
            502,
            "Antigravity Cloud failed to $operation ($reason). Tap Retry.",
        )
    }

    private val hasCustomHttpClientOverride: Boolean = httpClientOverride != null
    private var managedHttpClient: ManagedPlatformHttpClient? = if (httpClientOverride == null) {
        createManagedPlatformHttpClient(
            endpointHost = endpointHost,
            config = tlsConfig.copy(
                requestTimeoutMs = max(tlsConfig.requestTimeoutMs, 30_000L),
                isStreaming = false,
            ),
        )
    } else {
        null
    }
    private var managedStreamingHttpClient: ManagedPlatformHttpClient? = if (httpClientOverride == null) {
        createManagedPlatformHttpClient(
            endpointHost = endpointHost,
            config = tlsConfig.copy(
                requestTimeoutMs = max(tlsConfig.requestTimeoutMs, 600_000L),
                isStreaming = true,
            ),
        )
    } else {
        null
    }
    @kotlin.concurrent.Volatile
    private var httpClient: HttpClient = httpClientOverride ?: managedHttpClient!!.client
    @kotlin.concurrent.Volatile
    private var streamingHttpClient: HttpClient = httpClientOverride ?: managedStreamingHttpClient!!.client
    // Route interactive chat streams (`StreamAgentStateUpdates`) onto `streamingHttpClient`
    // (which configures long-lived streaming timeouts: 600s/3600s on Darwin, infinite read/call +
    // 30s HTTP/2 ping on OkHttp) so active turns never self-abort at 95s/180s and are never torn
    // down when a unary RPC timeout resets `httpClient` (`includeStreaming = false`).
    @kotlin.concurrent.Volatile
    private var interactiveStreamHttpClient: HttpClient = streamingHttpClient
    private val retiredUnaryHttpClients = mutableListOf<HttpClient>()
    private val retiredStreamingHttpClients = mutableListOf<HttpClient>()
    private var lastTransportPoolResetAtMs: Long = 0L
    @kotlin.concurrent.Volatile
    public var transportPoolResetCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    public var unaryPoolResetCount: Int = 0
        private set
    @kotlin.concurrent.Volatile
    public var streamingPoolResetCount: Int = 0
        private set

    /**
     * Evicts idle / half-open HTTP/2 keep-alive connections after mobile background suspension,
     * explicit `Reconnect Now`, or core RPC transport timeouts so follow-up probes do not stall
     * on a zombie TCP socket until `-1001`.
     *
     * Pass `includeStreaming = false` on unary RPC timeouts/retries so draining a stalled unary
     * socket never tears down an active long-lived `JetboxSubscribeToSummaries` stream.
     */
    @Throws(Throwable::class)
    public suspend fun resetTransportConnectionPool(
        reason: String = "reconnect",
        force: Boolean = false,
        includeStreaming: Boolean = true,
    ) {
        val nowMs = currentTimeMillis()
        val clientsToClose = mutableListOf<HttpClient>()
        var didReset = false
        stateMutex.withLock {
            if (!force && nowMs - lastTransportPoolResetAtMs < 3_000L) {
                return
            }
            lastTransportPoolResetAtMs = nowMs
            transportPoolResetCount += 1
            unaryPoolResetCount += 1
            if (includeStreaming) {
                streamingPoolResetCount += 1
            }
            didReset = true
            if (!ownsHttpClients) {
                return@withLock
            }
            val unary = managedHttpClient
            val stream = managedStreamingHttpClient
            if (unary?.canEvictInPlace == true && (!includeStreaming || stream?.canEvictInPlace == true)) {
                unary.evictIdleConnections()
                if (includeStreaming) {
                    stream?.evictIdleConnections()
                }
            } else {
                // Close any previously retired unary Darwin sessions (now drained past the debounce
                // window) before retiring the current unary session and constructing a fresh pool.
                clientsToClose.addAll(retiredUnaryHttpClients)
                retiredUnaryHttpClients.clear()
                retiredUnaryHttpClients.add(httpClient)
                val nextUnary = createManagedPlatformHttpClient(
                    endpointHost = endpointHost,
                    config = tlsConfig.copy(
                        requestTimeoutMs = max(tlsConfig.requestTimeoutMs, 30_000L),
                        isStreaming = false,
                    ),
                )
                managedHttpClient = nextUnary
                httpClient = nextUnary.client

                if (includeStreaming) {
                    clientsToClose.addAll(retiredStreamingHttpClients)
                    retiredStreamingHttpClients.clear()
                    if (streamingHttpClient !== httpClient) {
                        retiredStreamingHttpClients.add(streamingHttpClient)
                    }
                    val nextStream = createManagedPlatformHttpClient(
                        endpointHost = endpointHost,
                        config = tlsConfig.copy(
                            requestTimeoutMs = max(tlsConfig.requestTimeoutMs, 600_000L),
                            isStreaming = true,
                        ),
                    )
                    managedStreamingHttpClient = nextStream
                    streamingHttpClient = nextStream.client
                    interactiveStreamHttpClient = nextStream.client
                }
            }
        }
        for (stale in clientsToClose) {
            runCatching { stale.close() }
        }
        if (didReset) {
            logProtocolDiagnostic(
                "Transport pool reset reason=$reason includeStreaming=$includeStreaming owns=$ownsHttpClients count=$transportPoolResetCount",
            )
        }
    }

    public val channel: RemoteConnectionChannel
        get() = host.channel

    public suspend fun currentCachedRelayInstances(): List<RelayInstanceInfo> =
        stateMutex.withLock { cachedRelayInstances }

    @Throws(Throwable::class)
    public suspend fun seedRelayState(
        resolvedInstanceUuid: String? = null,
        authUser: String? = null,
        relayApiKey: String? = null,
        relayInstances: List<RelayInstanceInfo> = emptyList(),
        cloudConversationIds: List<String> = emptyList(),
    ) {
        stateMutex.withLock {
            val trimmedUuid = resolvedInstanceUuid?.trim().orEmpty()
            if (trimmedUuid.isNotEmpty() && !isWildcardRelayIdentifier(trimmedUuid)) {
                resolvedInstanceUuidState = trimmedUuid
            }
            val trimmedAuth = authUser?.trim().orEmpty()
            if (trimmedAuth.isNotEmpty()) {
                currentAuthUser = trimmedAuth
            }
            val trimmedKey = relayApiKey?.trim().orEmpty()
            if (trimmedKey.isNotEmpty()) {
                currentRelayApiKey = trimmedKey
            }
            if (relayInstances.isNotEmpty()) {
                cachedRelayInstances = relayInstances
            }
        }
        for (cid in cloudConversationIds) {
            recordQualifiedCloudConversationId(cid, fromDirectCloud = false)
        }
    }

    public suspend fun currentResolvedInstanceUuid(): String? =
        stateMutex.withLock { resolvedInstanceUuidState }

    public suspend fun currentAuthUser(): String =
        stateMutex.withLock { currentAuthUser }

    public suspend fun currentRelayApiKey(): String? =
        stateMutex.withLock { currentRelayApiKey }

    private fun hostCapabilityKey(instanceUuidOverride: String?): String =
        instanceUuidOverride?.takeIf { it.isNotBlank() }
            ?: resolvedInstanceUuidState?.takeIf { it.isNotBlank() }
            ?: host.instanceId.takeIf { it.isNotBlank() }
            ?: endpointBaseUrl

    private fun getOrCreateProfileLocked(key: String): HostCapabilityProfile =
        capabilityProfilesByHost.getOrPut(key) {
            val defaultKey = hostCapabilityKey(null)
            val initialVer = if (key == defaultKey) {
                HostCapabilityProfile.normalizedVersionString(host.version)
            } else {
                null
            }
            HostCapabilityProfile(hostKey = key, reportedVersion = initialVer)
        }

    /**
     * Returns the runtime-discovered [HostCapabilityProfile] for [hostKey] (or the active host when `null`).
     */
    public suspend fun capabilityProfile(hostKey: String? = null): HostCapabilityProfile =
        stateMutex.withLock {
            val key = hostKey?.takeIf { it.isNotBlank() } ?: hostCapabilityKey(null)
            getOrCreateProfileLocked(key)
        }

    /**
     * Returns all per-host [HostCapabilityProfile] snapshots observed during this client's lifetime.
     */
    public suspend fun allCapabilityProfiles(): Map<String, HostCapabilityProfile> =
        stateMutex.withLock { capabilityProfilesByHost.toMap() }

    /**
     * Registers an optional callback invoked whenever a host rejects an unknown proto field on a
     * method so callers can persist learned stripped fields across cold restarts and reconnects.
     */
    public fun setOnStrippedFieldLearned(
        listener: ((hostKey: String, method: String, field: String) -> Unit)?,
    ) {
        onStrippedFieldLearned = listener
    }

    /**
     * Seeds previously persisted `strippedFieldsByMethod` rules per host key so cold launches
     * skip sequential HTTP 400 `unknown field` self-healing round-trips on the first send/RPC.
     */
    @Throws(Throwable::class)
    public suspend fun seedStrippedFieldsByHost(
        strippedByHost: Map<String, Map<String, Set<String>>>,
    ) {
        if (strippedByHost.isEmpty()) return
        stateMutex.withLock {
            for ((rawHostKey, methodMap) in strippedByHost) {
                val hostKey = rawHostKey.trim()
                if (hostKey.isEmpty() || methodMap.isEmpty()) continue
                var profile = getOrCreateProfileLocked(hostKey)
                for ((method, fields) in methodMap) {
                    val trimmedMethod = method.trim()
                    if (trimmedMethod.isEmpty()) continue
                    for (field in fields) {
                        val trimmedField = field.trim()
                        if (trimmedField.isNotEmpty()) {
                            profile = profile.recordStrippedField(trimmedField, forMethod = trimmedMethod)
                        }
                    }
                }
                capabilityProfilesByHost[hostKey] = profile
            }
        }
    }

    private suspend fun mutateCapabilityProfile(
        instanceUuidOverride: String? = null,
        transform: (HostCapabilityProfile) -> HostCapabilityProfile,
    ) {
        var learnedEntries: List<Triple<String, String, String>> = emptyList()
        stateMutex.withLock {
            val key = hostCapabilityKey(instanceUuidOverride)
            val current = getOrCreateProfileLocked(key)
            val updated = transform(current)
            capabilityProfilesByHost[key] = updated
            if (onStrippedFieldLearned != null && updated.strippedFieldsByMethod != current.strippedFieldsByMethod) {
                val diffs = mutableListOf<Triple<String, String, String>>()
                for ((method, fields) in updated.strippedFieldsByMethod) {
                    val prevFields = current.strippedFieldsByMethod[method].orEmpty()
                    for (field in fields) {
                        if (field !in prevFields) {
                            diffs.add(Triple(key, method, field))
                        }
                    }
                }
                learnedEntries = diffs
            }
        }
        val listener = onStrippedFieldLearned
        if (listener != null && learnedEntries.isNotEmpty()) {
            for ((hostKey, method, field) in learnedEntries) {
                runCatching { listener(hostKey, method, field) }
            }
        }
    }

    public suspend fun learnedJsonStepCeiling(instanceUuidOverride: String? = null): Int? =
        stateMutex.withLock {
            getOrCreateProfileLocked(hostCapabilityKey(instanceUuidOverride)).learnedJsonStepCeiling
        }

    public suspend fun isBinaryProtobufStepsUnsupported(instanceUuidOverride: String? = null): Boolean =
        stateMutex.withLock {
            getOrCreateProfileLocked(hostCapabilityKey(instanceUuidOverride)).binaryProtobufStepsUnsupported
        }

    public suspend fun canUseDirectOnePlatformCloud(): Boolean =
        channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !stateMutex.withLock { activeSessionCookie }.isNullOrBlank() &&
            !stateMutex.withLock { directOnePlatformCloudUnsupported }

    public suspend fun updateReportedHostVersion(version: String, instanceUuidOverride: String? = null) {
        val trimmed = version.trim()
        if (trimmed.isEmpty()) return
        stateMutex.withLock {
            updateReportedHostVersionLocked(hostCapabilityKey(instanceUuidOverride), trimmed)
        }
    }

    private fun updateReportedHostVersionLocked(key: String, version: String) {
        val trimmed = version.trim()
        if (trimmed.isEmpty()) return
        val current = getOrCreateProfileLocked(key)
        capabilityProfilesByHost[key] = current.updateReportedVersion(trimmed)
    }

    private fun recordRelayInstanceVersionsLocked(instances: List<RelayInstanceInfo>) {
        for (inst in instances) {
            if (inst.uuid.isNotBlank()) {
                var profile = getOrCreateProfileLocked(inst.uuid)
                if (inst.version.isNotBlank()) {
                    profile = profile.updateReportedVersion(inst.version)
                }
                profile = profile.recordPassiveSignal(
                    HostCapability.STREAM_CHUNKING,
                    if (inst.supportsChunking) CapabilitySupportState.SUPPORTED else CapabilitySupportState.UNSUPPORTED,
                )
                capabilityProfilesByHost[inst.uuid] = profile
            }
        }
    }

    private suspend fun recordLearnedJsonStepCeiling(ceiling: Int, instanceUuidOverride: String?) {
        if (ceiling <= 0) return
        mutateCapabilityProfile(instanceUuidOverride) { it.recordJsonStepCeiling(ceiling) }
    }

    private suspend fun recordBinaryProtobufStepsUnsupported(instanceUuidOverride: String?) {
        mutateCapabilityProfile(instanceUuidOverride) { it.recordBinaryProtobufStepsUnsupported() }
    }

    private suspend fun observeResponseMetadata(
        headers: Map<String, String>,
        body: JsonObject?,
        method: String,
        instanceUuidOverride: String?,
    ) {
        val bridgeCaps = ProtocolCompatibilityEngine.extractBridgeCapabilities(headers)
        val detectedVersion = ProtocolCompatibilityEngine.extractVersionFromHeadersOrBody(headers, body)
        mutateCapabilityProfile(instanceUuidOverride) { profile ->
            var updated = profile.recordMethodSupported(method)
            if (bridgeCaps.isNotEmpty()) {
                updated = updated.recordBridgeCapabilities(bridgeCaps)
            }
            if (detectedVersion != null) {
                updated = updated.updateReportedVersion(detectedVersion)
            }
            updated
        }
    }

    /**
     * Applies one self-healing compatibility mutation (`unknown field` recursive strip with rich item
     * folding, or `invalid enum` downgrade / holding-key strip) when a Desktop host returns HTTP 400
     * or `invalid_argument`, caching the learned rule per host + method for future round-trips.
     */
    private suspend fun attemptSelfHealingDowngrade(
        errorMessage: String,
        method: String,
        body: JsonObject,
        instanceUuidOverride: String?,
    ): JsonObject? {
        val unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(errorMessage)
        if (unknownField != null) {
            val (updated, removed) = ProtocolCompatibilityEngine.recursivelyRemoveField(unknownField, body)
            if (removed) {
                mutateCapabilityProfile(instanceUuidOverride) { p ->
                    p.recordStrippedField(unknownField, forMethod = method)
                }
                return updated
            }
        }
        val invalidEnum = ProtocolCompatibilityEngine.extractInvalidEnumValue(errorMessage)
        if (invalidEnum != null) {
            val replacement = ProtocolCompatibilityEngine.downgradedEnumReplacement(invalidEnum)
            if (replacement != null) {
                val (updated, replaced) = ProtocolCompatibilityEngine.recursivelyReplaceEnumValue(
                    invalidValue = invalidEnum,
                    replacement = replacement,
                    body = body,
                )
                if (replaced) {
                    mutateCapabilityProfile(instanceUuidOverride) { p ->
                        p.recordDowngradedEnum(from = invalidEnum, to = replacement, forMethod = method)
                    }
                    return updated
                }
            }
            val (strippedBody, removedKeys) = ProtocolCompatibilityEngine.recursivelyRemoveKeysWithValue(
                targetValue = invalidEnum,
                body = body,
            )
            if (removedKeys.isNotEmpty()) {
                mutateCapabilityProfile(instanceUuidOverride) { p ->
                    var next = p
                    for (key in removedKeys) {
                        next = next.recordStrippedField(key, forMethod = method)
                    }
                    next
                }
                return strippedBody
            }
        }
        return null
    }

    /**
     * KTOR-9183-safe timeout wrapper: Ktor 3.1.x can occasionally surface a plain [CancellationException]
     * when a request aborts on timeout instead of `TimeoutCancellationException`. Only rethrow when the
     * enclosing coroutine itself is no longer active.
     */
    private suspend fun <T> withSafeTimeoutOrNull(
        timeoutMs: Long,
        block: suspend () -> T,
    ): T? = try {
        withTimeoutOrNull(timeoutMs) { block() }
    } catch (e: CancellationException) {
        if (!currentCoroutineContext().isActive) throw e
        null
    }

    private suspend fun ensureRelayWebApiKey(
        forceRefresh: Boolean = false,
        rejectedKey: String? = null,
    ): String? {
        val normalizedRejected = rejectedKey?.trim()?.takeIf { it.isNotEmpty() }
        val fastPath = stateMutex.withLock {
            if (normalizedRejected != null) {
                rejectedRelayApiKeys.add(normalizedRejected)
                if (currentRelayApiKey == normalizedRejected) {
                    currentRelayApiKey = null
                }
            }
            if (forceRefresh) {
                currentRelayApiKey?.takeIf { it.isNotEmpty() }?.let { rejectedRelayApiKeys.add(it) }
                currentRelayApiKey = null
                val nextCached = discoveredRelayApiKeyCandidates.firstOrNull { it.isNotBlank() && it !in rejectedRelayApiKeys }
                if (nextCached != null) {
                    currentRelayApiKey = nextCached
                    return@withLock nextCached
                }
                return@withLock null
            }
            if (!currentRelayApiKey.isNullOrEmpty() && currentRelayApiKey !in rejectedRelayApiKeys) {
                return@withLock currentRelayApiKey
            }
            val nextCandidate = discoveredRelayApiKeyCandidates.firstOrNull { it.isNotBlank() && it !in rejectedRelayApiKeys }
            if (nextCandidate != null) {
                currentRelayApiKey = nextCandidate
                return@withLock nextCandidate
            }
            if (attemptedApiKeyDiscovery || didRunOriginApiKeyDiscovery) {
                return@withLock currentRelayApiKey
            }
            null
        }
        if (fastPath != null) return fastPath

        // Single-flight coalescing: concurrent 403s across ListInstances / Direct Cloud prewarm share one origin crawl.
        return apiKeyDiscoveryMutex.withLock {
            val rechecked = stateMutex.withLock {
                if (!currentRelayApiKey.isNullOrEmpty() && currentRelayApiKey !in rejectedRelayApiKeys) {
                    return@withLock currentRelayApiKey
                }
                val nextCached = discoveredRelayApiKeyCandidates.firstOrNull { it.isNotBlank() && it !in rejectedRelayApiKeys }
                if (nextCached != null) {
                    currentRelayApiKey = nextCached
                    return@withLock nextCached
                }
                if (didRunOriginApiKeyDiscovery) {
                    return@withLock ""
                }
                attemptedApiKeyDiscovery = true
                null
            }
            if (rechecked != null) {
                return@withLock rechecked.takeIf { it.isNotEmpty() }
            }

            val discovered = discoverRelayWebApiKeysFromOrigin()
            stateMutex.withLock {
                attemptedApiKeyDiscovery = true
                didRunOriginApiKeyDiscovery = true
                if (discovered.isNotEmpty()) {
                    discoveredRelayApiKeyCandidates = (discoveredRelayApiKeyCandidates + discovered).distinct()
                }
                val nextValid = discoveredRelayApiKeyCandidates.firstOrNull { it.isNotBlank() && it !in rejectedRelayApiKeys }
                if (!nextValid.isNullOrEmpty()) {
                    currentRelayApiKey = nextValid
                }
                nextValid
            }
        }
    }

    private suspend fun discoverCandidateRelayApiKeys(forceRefresh: Boolean = false): List<String> {
        val fastCached = stateMutex.withLock {
            // Never re-crawl HTML/JS a second time within the same client handshake once origin discovery has run.
            if (didRunOriginApiKeyDiscovery || (!forceRefresh && discoveredRelayApiKeyCandidates.isNotEmpty())) {
                discoveredRelayApiKeyCandidates
            } else {
                null
            }
        }
        if (fastCached != null) return fastCached

        return apiKeyDiscoveryMutex.withLock {
            val rechecked = stateMutex.withLock {
                if (didRunOriginApiKeyDiscovery || (!forceRefresh && discoveredRelayApiKeyCandidates.isNotEmpty())) {
                    discoveredRelayApiKeyCandidates
                } else {
                    null
                }
            }
            if (rechecked != null) return@withLock rechecked

            val fresh = discoverRelayWebApiKeysFromOrigin()
            stateMutex.withLock {
                attemptedApiKeyDiscovery = true
                didRunOriginApiKeyDiscovery = true
                if (fresh.isNotEmpty()) {
                    discoveredRelayApiKeyCandidates = (discoveredRelayApiKeyCandidates + fresh).distinct()
                }
                discoveredRelayApiKeyCandidates
            }
        }
    }

    private suspend fun discoverRelayWebApiKeysFromOrigin(): List<String> {
        val originHost = extractHostFromUrl(relayOrigin).lowercase()
        val candidatePages = buildList {
            if (extractHostFromUrl(endpointBaseUrl).lowercase() == originHost && endpointBaseUrl.isNotEmpty()) {
                add(endpointBaseUrl)
            }
            val rootUrl = "${relayOrigin.trimEnd('/')}/"
            if (rootUrl !in this) {
                add(rootUrl)
            }
        }

        val cleanedCookie = currentSessionCookieHeader()?.takeIf { it.isNotEmpty() }
        val effectiveUa = PlatformRelayUserAgentRegistry.effectiveUserAgent(
            SapisidHashGenerator.MOBILE_REMOTE_USER_AGENT
        )

        val collectedKeys = linkedSetOf<String>()
        val scriptUrlsToInspect = linkedSetOf<String>()
        val discoveryStartMs = currentTimeMillis()
        recordHandshakeTrace("discoverKey:start")

        val configuredBudgetMs = apiKeyDiscoveryTimeoutMs.coerceAtLeast(200L)
        val totalBudgetMs = if (activeHandshakeDeadlineMs > 0L) {
            if (!hasHandshakeBudgetAtLeast(500L)) {
                recordHandshakeTrace("discoverKey:skipBudget")
                return emptyList()
            }
            remainingHandshakeBudgetMs(minMs = 200L, maxMs = minOf(configuredBudgetMs, 8_000L))
        } else {
            configuredBudgetMs
        }
        val page0TimeoutMs = minOf(4_500L, maxOf(150L, (totalBudgetMs * 45L) / 100L))
        val page1TimeoutMs = minOf(3_000L, maxOf(150L, (totalBudgetMs * 30L) / 100L))
        val page1CutoffMs = minOf(5_500L, (totalBudgetMs * 55L) / 100L)
        val scriptCutoffMs = maxOf(100L, totalBudgetMs - 500L)
        val scriptCapMs = minOf(6_500L, maxOf(150L, (totalBudgetMs * 65L) / 100L))

        // Enforce a hard wall-clock ceiling across HTML (typically 1.8–3.2s over VPN) +
        // the gzipped ~1.5MB boq-jetski base bundle (typically 2.0–5.5s over VPN) so discovery
        // succeeds reliably on mobile VPN while still leaving room for key rotation & sync.
        withSafeTimeoutOrNull(totalBudgetMs) {
            for ((pageIdx, pageUrl) in candidatePages.withIndex()) {
                val elapsedBeforePage = currentTimeMillis() - discoveryStartMs
                if (pageIdx > 0 && (collectedKeys.isNotEmpty() || scriptUrlsToInspect.isNotEmpty() || elapsedBeforePage >= page1CutoffMs)) {
                    break
                }
                val pageHost = extractHostFromUrl(pageUrl).lowercase()
                val pageTimeoutMs = if (pageIdx == 0) page0TimeoutMs else page1TimeoutMs
                val fetchedPage = try {
                    withSafeTimeoutOrNull(pageTimeoutMs) {
                        val pageResp = httpClient.get(pageUrl) {
                            header("Accept", "text/html,application/xhtml+xml,application/javascript,*/*;q=0.8")
                            header("User-Agent", effectiveUa)
                            header("Referer", "${relayOrigin.trimEnd('/')}/")
                            if (pageHost == originHost && cleanedCookie != null) {
                                header("Cookie", cleanedCookie)
                            }
                        }
                        if (pageHost == originHost) {
                            recordResponseSetCookies(relayOrigin, pageResp)
                        }
                        if (pageResp.status.value !in 200..399) {
                            return@withSafeTimeoutOrNull null
                        }
                        val finalUrl = pageResp.call.request.url.toString()
                        val finalHost = extractHostFromUrl(finalUrl).lowercase()
                        if (finalHost.isNotEmpty() &&
                            originHost.isNotEmpty() &&
                            finalHost != originHost &&
                            !RemoteHostInstance.isAntigravityRelayHost(finalHost)
                        ) {
                            return@withSafeTimeoutOrNull null
                        }
                        val headerKey = pageResp.headers["X-Goog-Api-Key"]?.trim()?.takeIf { it.isNotEmpty() }
                        val html = runCatching { pageResp.bodyAsText() }.getOrDefault("")
                        Triple(finalUrl.ifBlank { pageUrl }, headerKey, html)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                } ?: continue

                val (effectiveBaseUrl, headerKey, html) = fetchedPage
                headerKey?.let { collectedKeys.add(it) }
                collectedKeys.addAll(SapisidHashGenerator.extractAllWebApiKeys(html))
                scriptUrlsToInspect.addAll(
                    SapisidHashGenerator.extractBootstrapScriptUrls(
                        html = html,
                        baseUrl = effectiveBaseUrl,
                        limit = 2,
                    )
                )
                if (collectedKeys.size >= 2) break
            }
            recordHandshakeTrace("discoverKey:html(s=${scriptUrlsToInspect.size},k=${collectedKeys.size})")

            // Inspect at most 2 prioritized bootstrap script bundles IN PARALLEL with a VPN-safe remaining budget.
            val elapsedBeforeScripts = currentTimeMillis() - discoveryStartMs
            if (collectedKeys.size < 2 && scriptUrlsToInspect.isNotEmpty() && elapsedBeforeScripts < scriptCutoffMs) {
                val perScriptTimeoutMs = (totalBudgetMs - 200L - elapsedBeforeScripts).coerceIn(100L, scriptCapMs)
                val batch = scriptUrlsToInspect.take(2)
                val scriptResults = coroutineScope {
                    batch.map { scriptUrl ->
                        async {
                            val scriptHost = extractHostFromUrl(scriptUrl).lowercase()
                            try {
                                withSafeTimeoutOrNull(perScriptTimeoutMs) {
                                    val sResp = httpClient.get(scriptUrl) {
                                        header("Accept", "application/javascript,*/*;q=0.8")
                                        header("User-Agent", effectiveUa)
                                        header("Referer", "${relayOrigin.trimEnd('/')}/")
                                        if (scriptHost == originHost && cleanedCookie != null) {
                                            header("Cookie", cleanedCookie)
                                        }
                                    }
                                    if (sResp.status.value in 200..299) {
                                        SapisidHashGenerator.extractAllWebApiKeys(sResp.bodyAsText())
                                    } else {
                                        emptyList()
                                    }
                                }.orEmpty()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                emptyList()
                            }
                        }
                    }.awaitAll()
                }
                for (keys in scriptResults) {
                    collectedKeys.addAll(keys)
                    if (collectedKeys.size >= 4) break
                }
            }
        }
        val result = collectedKeys.toList()
        if (result.isNotEmpty() && handshakeKeySource == "none") {
            handshakeKeySource = "discovered(n=${result.size},len=${result.first().length})"
        }
        recordHandshakeTrace("discoverKey:n=${result.size}")
        return result
    }

    private fun unwrapErrorBodyText(rawBytes: ByteArray, responseHeaders: Map<String, String>): String {
        val unwrapped = runCatching {
            CloudRelayJspbCodec.unwrapGoogleRpcBody(rawBytes, responseHeaders)
        }.getOrDefault(rawBytes)
        return runCatching { unwrapped.decodeToString() }
            .getOrElse { runCatching { rawBytes.decodeToString() }.getOrDefault("") }
            .trim()
    }

    private fun buildUnauthorizedDiagnostic(
        operation: String,
        statusCode: Int,
        responseHeaders: Map<String, String>,
        rawBytes: ByteArray,
        apiKey: String?,
        authUser: String,
    ): String {
        val decoded = unwrapErrorBodyText(rawBytes, responseHeaders)
            .replace("\r", " ")
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val snippet = if (decoded.length > 160) decoded.take(160) + "…" else decoded
        val keyState = if (apiKey.isNullOrEmpty()) "none" else "len:${apiKey.length}"
        val ckState = SapisidHashGenerator.summarizeCookieNames(activeSessionCookie.orEmpty())
        val base = "HTTP $statusCode [$operation u=$authUser key=$keyState ck=$ckState]"
        return if (snippet.isEmpty()) base else "$base: $snippet"
    }

    public suspend fun currentActiveRelayInstance(): RelayInstanceInfo? = stateMutex.withLock {
        val resUuid = resolvedInstanceUuidState
        if (resUuid != null) {
            cachedRelayInstances.firstOrNull { it.uuid == resUuid && it.status.isReachable }?.let { return@withLock it }
        }
        if (!isWildcardRelayIdentifier(targetInstanceIdentifier)) {
            cachedRelayInstances.firstOrNull { it.matches(targetInstanceIdentifier) && it.status.isReachable }?.let { return@withLock it }
        }
        null
    }

    public suspend fun setTargetRelayInstance(uuid: String, name: String) {
        stateMutex.withLock {
            val trimmedUuid = uuid.trim()
            val trimmedName = name.trim()
            if (trimmedName.isNotEmpty() && !isWildcardRelayIdentifier(trimmedName)) {
                targetHostName = trimmedName
            }
            if (trimmedUuid.isNotEmpty() && !isWildcardRelayIdentifier(trimmedUuid)) {
                resolvedInstanceUuidState = trimmedUuid
                targetInstanceIdentifier = trimmedUuid
                deadInstanceUntilMsByUuid.remove(trimmedUuid)
                deadInstanceStrikesByUuid.remove(trimmedUuid)
                deadInstanceObservedUpdatedAtMsByUuid.remove(trimmedUuid)
                timedOutInstanceUntilMsByUuid.remove(trimmedUuid)
            } else if (trimmedName.isNotEmpty()) {
                targetInstanceIdentifier = trimmedName
            }
        }
    }

    // MARK: - Cloud Relay `ListInstances` & Resolution

    @Throws(Throwable::class)
    public suspend fun listRelayInstances(
        authUserOverride: String? = null,
        timeoutMs: Long = 8_500L,
    ): List<RelayInstanceInfo> {
        val activeAuthUser = authUserOverride ?: stateMutex.withLock { currentAuthUser }
        val url = "$relayOrigin${SapisidHashGenerator.API_SERVICE_PREFIX}/ListInstances"
        val listStartMs = currentTimeMillis()

        suspend fun performRaw(apiKey: String?, attemptTimeoutMs: Long = timeoutMs): Pair<HttpResponse, ByteArray>? {
            val headers = SapisidHashGenerator.buildApiServiceHeaders(
                cookieHeader = currentSessionCookieHeader().orEmpty(),
                origin = relayOrigin,
                authUser = activeAuthUser,
                apiKey = apiKey,
                timestampSeconds = currentTimeMillis() / 1000L,
            )
            return withSafeTimeoutOrNull(attemptTimeoutMs) {
                val response = httpClient.post(url) {
                    for ((k, v) in headers) {
                        if (!k.equals("Content-Type", ignoreCase = true)) {
                            header(k, v)
                        }
                    }
                    setBody(
                        ByteArrayContent(
                            CloudRelayJspbCodec.encodeListInstancesRequest(),
                            ContentType.parse("application/json+protobuf"),
                        )
                    )
                }
                val bytes = response.bodyAsBytes()
                recordResponseSetCookies(relayOrigin, response)
                response to bytes
            }
        }

        suspend fun perform(apiKey: String?, attemptTimeoutMs: Long = timeoutMs): Pair<HttpResponse, ByteArray> {
            return performRaw(apiKey, attemptTimeoutMs) ?: run {
                recordHandshakeTrace("list(u=$activeAuthUser):timeout(${attemptTimeoutMs}ms)")
                throw AntigravityRpcError.HttpError(
                    504,
                    "ListInstances timed out after ${attemptTimeoutMs}ms (u=$activeAuthUser) [${currentHandshakeDiagnostic()}]",
                )
            }
        }

        var activeApiKey = ensureRelayWebApiKey()
        val triedKeys = mutableSetOf<String>()
        triedKeys.add(activeApiKey.orEmpty())

        val effectivePrimaryTimeoutMs = remainingHandshakeBudgetMs(minMs = 1_500L, maxMs = timeoutMs)
        recordHandshakeTrace("list(u=$activeAuthUser):req")
        // Self-heal half-open 5G/CG-NAT HTTP/2 sockets on client-side transport drop or client
        // timeout by resetting ONLY the unary pool and retrying once on a fresh TCP connection,
        // bounded by the shared handshake deadline budget so retries never blow past the hard timeout.
        // Real server HTTP responses (including server-returned 504) are returned directly by
        // `performRaw` without throwing and never trigger this retry.
        var (response, rawBytes) = try {
            val firstAttempt = performRaw(activeApiKey, effectivePrimaryTimeoutMs)
            if (firstAttempt != null) {
                firstAttempt
            } else {
                if (!hasHandshakeBudgetAtLeast(2_500L)) {
                    recordHandshakeTrace("list(u=$activeAuthUser):timeout_noBudget(${effectivePrimaryTimeoutMs}ms)")
                    throw AntigravityRpcError.HttpError(
                        504,
                        "ListInstances timed out after ${effectivePrimaryTimeoutMs}ms (u=$activeAuthUser) [${currentHandshakeDiagnostic()}]",
                    )
                }
                val retryTimeoutMs = remainingHandshakeBudgetMs(minMs = 1_500L, maxMs = timeoutMs)
                recordHandshakeTrace("list(u=$activeAuthUser):timeout_retry(${retryTimeoutMs}ms)")
                resetTransportConnectionPool(
                    reason = "list_instances_timeout_retry",
                    force = true,
                    includeStreaming = false,
                )
                if (transportRetryDelayMs > 0L) delay(transportRetryDelayMs)
                perform(activeApiKey, retryTimeoutMs)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AntigravityRpcError) {
            throw e
        } catch (e: Throwable) {
            if (!hasHandshakeBudgetAtLeast(2_500L)) {
                recordHandshakeTrace("list(u=$activeAuthUser):err_noBudget(${e::class.simpleName})")
                throw e
            }
            val retryTimeoutMs = remainingHandshakeBudgetMs(minMs = 1_500L, maxMs = timeoutMs)
            recordHandshakeTrace("list(u=$activeAuthUser):err_retry(${e::class.simpleName})")
            resetTransportConnectionPool(
                reason = "list_instances_transport_retry",
                force = true,
                includeStreaming = false,
            )
            if (transportRetryDelayMs > 0L) delay(transportRetryDelayMs)
            try {
                perform(activeApiKey, retryTimeoutMs)
            } catch (retryErr: CancellationException) {
                throw retryErr
            } catch (retryErr: AntigravityRpcError) {
                throw retryErr
            } catch (retryErr: Throwable) {
                recordHandshakeTrace("list(u=$activeAuthUser):err(${retryErr::class.simpleName})")
                throw retryErr
            }
        }
        var statusCode = response.status.value
        var respHeaders = response.flattenHeaders()
        recordHandshakeTrace("list(u=$activeAuthUser):http$statusCode")

        if (statusCode == 400 || statusCode == 403) {
            val unwrappedText = unwrapErrorBodyText(rawBytes, respHeaders)
            val isExplicitKeyError = SapisidHashGenerator.isInvalidApiKeyError(statusCode, unwrappedText)
            if (isExplicitKeyError) {
                recordHandshakeTrace("list(u=$activeAuthUser):keyErr")
                if (!activeApiKey.isNullOrEmpty()) {
                    stateMutex.withLock {
                        rejectedRelayApiKeys.add(activeApiKey!!)
                        if (currentRelayApiKey == activeApiKey) {
                            currentRelayApiKey = null
                        }
                    }
                }
            }
            // Only rotate/discover API keys when no key was provided or Google explicitly reported an
            // invalid/blocked API key — never crawl JS or retry on generic 403 account permission errors.
            val shouldRotateApiKey = activeApiKey.isNullOrEmpty() || isExplicitKeyError
            if (shouldRotateApiKey) {
                val candidates = discoverCandidateRelayApiKeys(forceRefresh = false)
                val knownRejected = stateMutex.withLock { rejectedRelayApiKeys.toSet() }
                var rotationAttempts = 0
                for (candidateKey in candidates) {
                    if (rotationAttempts >= 2) break
                    if (rotationAttempts > 0 && currentTimeMillis() - listStartMs >= 16_000L) break
                    if (activeHandshakeDeadlineMs > 0L && !hasHandshakeBudgetAtLeast(1_500L)) break
                    if (candidateKey.isBlank() || candidateKey in knownRejected || !triedKeys.add(candidateKey)) continue
                    rotationAttempts += 1
                    recordHandshakeTrace("list(u=$activeAuthUser):rot$rotationAttempts")
                    val rotTimeoutMs = remainingHandshakeBudgetMs(minMs = 1_500L, maxMs = 4_500L)
                    val retry = perform(candidateKey, attemptTimeoutMs = rotTimeoutMs)
                    response = retry.first
                    rawBytes = retry.second
                    statusCode = response.status.value
                    respHeaders = response.flattenHeaders()
                    activeApiKey = candidateKey
                    recordHandshakeTrace("list(u=$activeAuthUser):rot${rotationAttempts}_http$statusCode")
                    if (statusCode in 200..299) {
                        stateMutex.withLock { currentRelayApiKey = candidateKey }
                        handshakeKeySource = "rotated(len=${candidateKey.length})"
                        break
                    }
                    if ((statusCode == 400 || statusCode == 403) &&
                        SapisidHashGenerator.isInvalidApiKeyError(statusCode, unwrapErrorBodyText(rawBytes, respHeaders))
                    ) {
                        stateMutex.withLock {
                            rejectedRelayApiKeys.add(candidateKey)
                            if (currentRelayApiKey == candidateKey) {
                                currentRelayApiKey = null
                            }
                        }
                    }
                    if (statusCode != 400 && statusCode != 403) {
                        break
                    }
                }
            }
        }

        if (statusCode == 401 || statusCode == 403) {
            if (suppressSilentRenewalForHandshake) {
                recordHandshakeTrace("list(u=$activeAuthUser):skipRenewFresh")
            } else if (!hasHandshakeBudgetAtLeast(4_000L)) {
                recordHandshakeTrace("list(u=$activeAuthUser):skipRenewBudget")
            } else if (attemptSilentSessionRenewal(reason = "http-$statusCode-ListInstances")) {
                val renewedKey = stateMutex.withLock { currentRelayApiKey } ?: activeApiKey
                val renewRetryTimeoutMs = remainingHandshakeBudgetMs(minMs = 2_000L, maxMs = timeoutMs)
                val retry = perform(renewedKey, attemptTimeoutMs = renewRetryTimeoutMs)
                response = retry.first
                rawBytes = retry.second
                statusCode = response.status.value
                respHeaders = response.flattenHeaders()
                activeApiKey = renewedKey
                recordHandshakeTrace("list(u=$activeAuthUser):renew_http$statusCode")
            }
        }

        if (statusCode == 401 || statusCode == 403) {
            throw AntigravityRpcError.Unauthorized(
                buildUnauthorizedDiagnostic(
                    operation = "ListInstances",
                    statusCode = statusCode,
                    responseHeaders = respHeaders,
                    rawBytes = rawBytes,
                    apiKey = activeApiKey,
                    authUser = activeAuthUser,
                )
            )
        }
        if (statusCode !in 200..299) {
            throw AntigravityRpcError.HttpError(statusCode, unwrapErrorBodyText(rawBytes, respHeaders))
        }
        if (!activeApiKey.isNullOrEmpty()) {
            stateMutex.withLock { currentRelayApiKey = activeApiKey }
        }
        return CloudRelayJspbCodec.decodeListInstancesResponse(rawBytes, respHeaders)
    }

    @Throws(Throwable::class)
    public suspend fun resolveCloudRelayInstance(
        preferredIdentifier: String? = null,
        allowCrossHostFallback: Boolean = true,
    ): RelayResolutionResult {
        val (rawTarget, currentTargetHostName) = stateMutex.withLock {
            (preferredIdentifier ?: targetInstanceIdentifier).trim() to targetHostName.trim()
        }
        val isWildcard = isWildcardRelayIdentifier(rawTarget)
        val fallbackFamilyName = currentTargetHostName.ifEmpty { host.hostname.trim() }.takeIf {
            it.isNotEmpty() &&
                !it.equals("Antigravity Desktop", ignoreCase = true) &&
                !it.equals("MacBook Pro", ignoreCase = true) &&
                !it.equals("Desktop", ignoreCase = true) &&
                !isWildcardRelayIdentifier(it) &&
                !it.equals(rawTarget, ignoreCase = true)
        }

        // Avoid parallel `authUser = 1..4` 403 bursts: probe primary slot first, stop immediately whenever
        // instances are returned (even if offline) or primary auth fails, and only step sequentially through
        // contiguous multi-login slots (`1`, `2`) when `u=0` returned an empty HTTP 200 (`[[], 5]`).
        val candidateAuthUsers = buildList {
            if (!explicitAuthUser.isNullOrEmpty()) {
                add(explicitAuthUser)
                if ("0" !in this) add("0")
            } else {
                add("0")
                add("1")
                add("2")
            }
        }

        var firstNonEmpty: Pair<List<RelayInstanceInfo>, String>? = null
        var bestReachableFallback: Triple<RelayInstanceInfo, List<RelayInstanceInfo>, String>? = null
        var bestOfflineMatch: Triple<RelayInstanceInfo, List<RelayInstanceInfo>, String>? = null
        var anySucceededCall = false
        var primaryError: Throwable? = null
        var lastError: Throwable? = null

        suspend fun evaluateCandidateResult(
            candidateUser: String,
            instances: List<RelayInstanceInfo>,
        ): RelayResolutionResult? {
            anySucceededCall = true
            if (instances.isEmpty()) return null
            if (firstNonEmpty == null) firstNonEmpty = instances to candidateUser

            if (!isWildcard) {
                instances.firstOrNull { it.matches(rawTarget) && it.status.isReachable }?.let { exact ->
                    updateRelayCache(candidateUser, exact.uuid, instances)
                    return RelayResolutionResult(exact, instances, candidateUser)
                }
                instances.firstOrNull { it.sameHostFamily(rawTarget) && it.status.isReachable }?.let { fam ->
                    updateRelayCache(candidateUser, fam.uuid, instances)
                    return RelayResolutionResult(fam, instances, candidateUser)
                }
                if (fallbackFamilyName != null) {
                    instances.firstOrNull { it.sameHostFamily(fallbackFamilyName) && it.status.isReachable }?.let { hostFam ->
                        updateRelayCache(candidateUser, hostFam.uuid, instances)
                        return RelayResolutionResult(hostFam, instances, candidateUser)
                    }
                }
                val exactTargetMatch = instances.firstOrNull { it.matches(rawTarget) }
                if (bestOfflineMatch == null) {
                    val offline = exactTargetMatch
                        ?: instances.firstOrNull { it.sameHostFamily(rawTarget) }
                        ?: fallbackFamilyName?.let { fam -> instances.firstOrNull { it.sameHostFamily(fam) } }
                    if (offline != null) bestOfflineMatch = Triple(offline, instances, candidateUser)
                }
                if (bestReachableFallback == null) {
                    instances.firstOrNull { it.status.isReachable }?.let { anyOnline ->
                        bestReachableFallback = Triple(anyOnline, instances, candidateUser)
                    }
                }
            } else {
                instances.firstOrNull { it.status.isReachable }?.let { online ->
                    updateRelayCache(candidateUser, online.uuid, instances)
                    return RelayResolutionResult(online, instances, candidateUser)
                }
            }
            return null
        }

        // 1. Probe primary authUser first (fastest single-RTT happy path + primes API key discovery once).
        val primaryUser = candidateAuthUsers.first()
        var stopFallbacks = false
        try {
            val primaryInstances = listRelayInstances(authUserOverride = primaryUser, timeoutMs = 8_500L)
            evaluateCandidateResult(primaryUser, primaryInstances)?.let {
                recordHandshakeTrace("resolve:ok(u=$primaryUser,n=${primaryInstances.size})")
                return it
            }
            // If primary account already owns registered instances (even if currently offline), never probe other slots.
            if (primaryInstances.isNotEmpty()) {
                stopFallbacks = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            primaryError = e
            lastError = e
            val isUnauthenticated401 = e is AntigravityRpcError.Unauthorized && e.detail.startsWith("HTTP 401")
            val isTransportOrTimeout = (e is AntigravityRpcError.HttpError && (e.statusCode == 504 || e.statusCode == -1)) ||
                (e !is AntigravityRpcError)
            if (explicitAuthUser.isNullOrEmpty() || isTransportOrTimeout || isUnauthenticated401) {
                recordHandshakeTrace("resolve:failFast(u=$primaryUser)")
                stopFallbacks = true
            }
        }

        // 2. Sequential contiguous fallback (only when u=0 returned HTTP 200 empty `[]`, or explicit `/u/<N>/` got 403 -> u=0).
        // Stops immediately on the first non-empty instance list or the first unlogged multi-login slot error.
        val fallbackUsers = if (stopFallbacks) emptyList() else candidateAuthUsers.drop(1)
        if (fallbackUsers.isNotEmpty()) {
            recordHandshakeTrace("resolve:fallback(${fallbackUsers.joinToString(",")})")
            for (candidateUser in fallbackUsers) {
                if (activeHandshakeDeadlineMs > 0L && !hasHandshakeBudgetAtLeast(1_500L)) {
                    recordHandshakeTrace("resolve:fallbackSkipBudget")
                    break
                }
                val fallbackTimeoutMs = remainingHandshakeBudgetMs(minMs = 1_200L, maxMs = 3_500L)
                val instances = try {
                    withSafeTimeoutOrNull(fallbackTimeoutMs + 500L) {
                        listRelayInstances(authUserOverride = candidateUser, timeoutMs = fallbackTimeoutMs)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (!anySucceededCall) {
                        if (primaryError == null) primaryError = e
                        lastError = e
                    }
                    break
                } ?: break

                evaluateCandidateResult(candidateUser, instances)?.let {
                    recordHandshakeTrace("resolve:ok(u=$candidateUser,n=${instances.size})")
                    return it
                }
                if (instances.isNotEmpty()) {
                    break
                }
            }
        }

        if (!allowCrossHostFallback && bestOfflineMatch != null) {
            updateRelayCache(bestOfflineMatch.third, bestOfflineMatch.first.uuid, bestOfflineMatch.second)
            recordHandshakeTrace("resolve:offlineMatch(u=${bestOfflineMatch.third})")
            return RelayResolutionResult(bestOfflineMatch.first, bestOfflineMatch.second, bestOfflineMatch.third)
        }
        if (allowCrossHostFallback && bestReachableFallback != null) {
            updateRelayCache(bestReachableFallback.third, bestReachableFallback.first.uuid, bestReachableFallback.second)
            recordHandshakeTrace("resolve:crossHost(u=${bestReachableFallback.third})")
            return RelayResolutionResult(bestReachableFallback.first, bestReachableFallback.second, bestReachableFallback.third)
        }
        if (bestOfflineMatch != null) {
            updateRelayCache(bestOfflineMatch.third, bestOfflineMatch.first.uuid, bestOfflineMatch.second)
            recordHandshakeTrace("resolve:offline(u=${bestOfflineMatch.third})")
            return RelayResolutionResult(bestOfflineMatch.first, bestOfflineMatch.second, bestOfflineMatch.third)
        }
        if (!allowCrossHostFallback && !isWildcard && firstNonEmpty != null) {
            val syntheticOffline = RelayInstanceInfo(
                uuid = rawTarget,
                name = fallbackFamilyName ?: rawTarget,
                status = RelayInstanceStatus.DISCONNECTED,
            )
            updateRelayCache(firstNonEmpty.second, rawTarget, firstNonEmpty.first)
            recordHandshakeTrace("resolve:targetOffline")
            return RelayResolutionResult(syntheticOffline, firstNonEmpty.first, firstNonEmpty.second)
        }
        if (firstNonEmpty != null) {
            val chosen = firstNonEmpty.first.firstOrNull { it.status.isReachable } ?: firstNonEmpty.first.first()
            updateRelayCache(firstNonEmpty.second, chosen.uuid, firstNonEmpty.first)
            recordHandshakeTrace("resolve:firstNonEmpty(u=${firstNonEmpty.second})")
            return RelayResolutionResult(chosen, firstNonEmpty.first, firstNonEmpty.second)
        }
        // Only allow direct-UUID fallback when ListInstances genuinely succeeded (HTTP 200) with empty results,
        // AND prove liveness via a short ProxyCommand probe before reporting CONNECTED so an unregistered/offline
        // host (like `devstation-mac-mini-local-swift-vapor`) is never fabricated as `.CONNECTED`.
        if (anySucceededCall && lastError == null && !isWildcard && (rawTarget.endsWith("-v2") || rawTarget.length >= 32)) {
            val auth = stateMutex.withLock { currentAuthUser }
            val probeOutcome = probeRelayInstanceLiveness(rawTarget, timeoutMs = LIVENESS_PROBE_TIMEOUT_MS)
            val isAlive = probeOutcome == RelayLivenessOutcome.ALIVE
            val direct = RelayInstanceInfo(
                uuid = rawTarget,
                name = fallbackFamilyName ?: rawTarget,
                status = if (isAlive) RelayInstanceStatus.CONNECTED else RelayInstanceStatus.DISCONNECTED,
            )
            updateRelayCache(auth, rawTarget, listOf(direct))
            recordHandshakeTrace(if (isAlive) "resolve:directUuid:live" else "resolve:directUuid:offline")
            return RelayResolutionResult(direct, listOf(direct), auth)
        }
        if (anySucceededCall && primaryError == null && lastError == null) {
            recordHandshakeTrace("resolve:empty200")
            throw AntigravityRpcError.HttpError(
                404,
                "Signed in to Google, but no online Antigravity Desktop instances were found on this account. Enable Remote Control in Antigravity Desktop and verify both devices use the same Google account.",
            )
        }
        recordHandshakeTrace("resolve:failed")
        throw primaryError ?: lastError ?: AntigravityRpcError.Unauthorized("No reachable Cloud Relay instance resolved")
    }

    private suspend fun updateRelayCache(authUser: String, resolvedUuid: String, instances: List<RelayInstanceInfo>) {
        stateMutex.withLock {
            this.currentAuthUser = authUser
            this.resolvedInstanceUuidState = resolvedUuid
            instances.firstOrNull { it.uuid == resolvedUuid }?.name?.trim()?.takeIf {
                it.isNotEmpty() && !isWildcardRelayIdentifier(it)
            }?.let { resolvedName ->
                this.targetHostName = resolvedName
            }
            this.cachedRelayInstances = instances
            recordRelayInstanceVersionsLocked(instances)
        }
    }

    private fun deadCooldownDurationMsLocked(strikeCount: Int): Long {
        val idx = (strikeCount - 1).coerceIn(0, DEAD_INSTANCE_COOLDOWN_SCHEDULE_MS.lastIndex)
        return DEAD_INSTANCE_COOLDOWN_SCHEDULE_MS[idx]
    }

    private fun isRelayInstanceInDeadCooldownLocked(uuid: String, nowMs: Long = currentTimeMillis()): Boolean {
        val until = deadInstanceUntilMsByUuid[uuid] ?: return false
        if (nowMs < until) return true
        deadInstanceUntilMsByUuid.remove(uuid)
        return false
    }

    private fun isRelayInstanceInTimeoutCooldownLocked(uuid: String, nowMs: Long = currentTimeMillis()): Boolean {
        val until = timedOutInstanceUntilMsByUuid[uuid] ?: return false
        if (nowMs < until) return true
        timedOutInstanceUntilMsByUuid.remove(uuid)
        return false
    }

    private fun applyHealthCooldownsLocked(
        instances: List<RelayInstanceInfo>,
        respectDeadCooldown: Boolean = true,
        nowMs: Long = currentTimeMillis(),
    ): List<RelayInstanceInfo> {
        if (!respectDeadCooldown) return instances
        return instances.map { inst ->
            if (isRelayInstanceInDeadCooldownLocked(inst.uuid, nowMs)) {
                val observedUpdatedAt = deadInstanceObservedUpdatedAtMsByUuid[inst.uuid]
                val incomingUpdatedAt = inst.updatedAtEpochMs
                if (inst.status.isReachable &&
                    observedUpdatedAt != null &&
                    incomingUpdatedAt != null &&
                    incomingUpdatedAt > observedUpdatedAt
                ) {
                    deadInstanceUntilMsByUuid.remove(inst.uuid)
                    deadInstanceStrikesByUuid.remove(inst.uuid)
                    deadInstanceObservedUpdatedAtMsByUuid.remove(inst.uuid)
                    inst
                } else {
                    inst.copy(status = RelayInstanceStatus.DISCONNECTED)
                }
            } else {
                inst
            }
        }
    }

    private suspend fun markRelayInstanceDead(uuid: String, reasonIsUnregistered: Boolean) {
        val clean = uuid.trim()
        if (clean.isEmpty()) return
        val nowMs = currentTimeMillis()
        stateMutex.withLock {
            lastEndToEndVerifiedAtMsByUuid.remove(clean)
            if (reasonIsUnregistered) {
                consecutiveTransientProbeFailuresByUuid.remove(clean)
                val nextStrike = (deadInstanceStrikesByUuid[clean] ?: 0) + 1
                deadInstanceStrikesByUuid[clean] = nextStrike
                deadInstanceUntilMsByUuid[clean] = nowMs + deadCooldownDurationMsLocked(nextStrike)
                cachedRelayInstances.firstOrNull { it.uuid == clean }?.updatedAtEpochMs?.let { ts ->
                    deadInstanceObservedUpdatedAtMsByUuid[clean] = ts
                }
                timedOutInstanceUntilMsByUuid.remove(clean)
                cachedRelayInstances = cachedRelayInstances.map { inst ->
                    if (inst.uuid == clean) inst.copy(status = RelayInstanceStatus.DISCONNECTED) else inst
                }
            } else {
                val failures = (consecutiveTransientProbeFailuresByUuid[clean] ?: 0) + 1
                consecutiveTransientProbeFailuresByUuid[clean] = failures
                val isNonPrimaryPeer = resolvedInstanceUuidState != null && resolvedInstanceUuidState != clean
                if (isNonPrimaryPeer || failures >= TRANSIENT_PROBE_OFFLINE_THRESHOLD) {
                    timedOutInstanceUntilMsByUuid[clean] = nowMs + TIMED_OUT_INSTANCE_COOLDOWN_MS
                }
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun markRelayInstancesDisconnected(uuids: Set<String>): List<RelayInstanceInfo> {
        if (uuids.isEmpty()) return currentCachedRelayInstances()
        val nowMs = currentTimeMillis()
        return stateMutex.withLock {
            for (uuid in uuids) {
                lastEndToEndVerifiedAtMsByUuid.remove(uuid)
                consecutiveTransientProbeFailuresByUuid.remove(uuid)
                val nextStrike = (deadInstanceStrikesByUuid[uuid] ?: 0) + 1
                deadInstanceStrikesByUuid[uuid] = nextStrike
                deadInstanceUntilMsByUuid[uuid] = nowMs + deadCooldownDurationMsLocked(nextStrike)
                cachedRelayInstances.firstOrNull { it.uuid == uuid }?.updatedAtEpochMs?.let { ts ->
                    deadInstanceObservedUpdatedAtMsByUuid[uuid] = ts
                }
                timedOutInstanceUntilMsByUuid.remove(uuid)
            }
            val updated = cachedRelayInstances.map { inst ->
                if (inst.uuid in uuids) inst.copy(status = RelayInstanceStatus.DISCONNECTED) else inst
            }
            cachedRelayInstances = updated
            updated
        }
    }

    private suspend fun markRelayInstanceVerified(uuid: String, nowMs: Long = currentTimeMillis()) {
        if (uuid.isBlank()) return
        stateMutex.withLock {
            lastEndToEndVerifiedAtMsByUuid[uuid] = nowMs
            consecutiveTransientProbeFailuresByUuid.remove(uuid)
            deadInstanceUntilMsByUuid.remove(uuid)
            deadInstanceStrikesByUuid.remove(uuid)
            deadInstanceObservedUpdatedAtMsByUuid.remove(uuid)
            timedOutInstanceUntilMsByUuid.remove(uuid)
        }
    }

    private suspend fun invalidateRelayInstanceVerification(uuid: String) {
        if (uuid.isBlank()) return
        stateMutex.withLock {
            lastEndToEndVerifiedAtMsByUuid.remove(uuid)
        }
    }

    private suspend fun isRelayInstanceRecentlyVerified(uuid: String, nowMs: Long = currentTimeMillis()): Boolean =
        stateMutex.withLock {
            val verifiedAt = lastEndToEndVerifiedAtMsByUuid[uuid] ?: return@withLock false
            nowMs >= verifiedAt && (nowMs - verifiedAt) < END_TO_END_FRESHNESS_WINDOW_MS
        }

    private suspend fun markDirectCloudVerified(nowMs: Long = currentTimeMillis()) {
        stateMutex.withLock {
            lastDirectCloudVerifiedAtMs = nowMs
            observedDirectCloudAccountUnavailable = false
        }
    }

    private suspend fun invalidateDirectCloudVerification() {
        stateMutex.withLock {
            lastDirectCloudVerifiedAtMs = null
        }
    }

    private suspend fun isDirectCloudRecentlyVerified(nowMs: Long = currentTimeMillis()): Boolean =
        stateMutex.withLock {
            if (directOnePlatformCloudUnsupported) return@withLock false
            val verifiedAt = lastDirectCloudVerifiedAtMs ?: return@withLock false
            nowMs >= verifiedAt && (nowMs - verifiedAt) < END_TO_END_FRESHNESS_WINDOW_MS
        }

    private suspend fun probeDirectOnePlatformCloudLiveness(
        timeoutMs: Long = 6_000L,
    ): Boolean {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return false
        val unsupported = stateMutex.withLock { directOnePlatformCloudUnsupported }
        if (unsupported) return false
        return try {
            when (
                val res = callDirectOnePlatformUnary(
                    rpcMethod = "ListProjects",
                    requestBody = ByteArray(0),
                    perCallTimeoutMs = timeoutMs,
                    maxRetries = 0,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    val projects = runCatching { ProtobufStepCodec.decodeListProjectsResponse(res.payload) }
                        .getOrDefault(emptyList())
                    stateMutex.withLock {
                        lastDirectCloudVerifiedAtMs = currentTimeMillis()
                        for (proj in projects) cachedCloudProjectsById[proj.id] = proj
                    }
                    true
                }
                is DirectOnePlatformUnaryResult.Unavailable -> {
                    if (res.reason.startsWith("auth-401")) {
                        invalidateDirectCloudVerification()
                        throw AntigravityRpcError.Unauthorized("Direct Cloud session expired (${res.reason})")
                    }
                    false
                }
                is DirectOnePlatformUnaryResult.NotFound -> false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AntigravityRpcError.Unauthorized) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private fun extractLeadingBoqStatusCode(body: String): Int? {
        var cleaned = body.trim()
        if (cleaned.startsWith(")]}'")) {
            cleaned = cleaned.drop(4).trim()
        }
        val arr = runCatching { json.parseToJsonElement(cleaned) as? JsonArray }.getOrNull() ?: return null
        return (arr.firstOrNull() as? JsonPrimitive)?.intOrNull
    }

    private suspend fun probeRelayInstanceLiveness(
        instanceUuid: String,
        timeoutMs: Long = LIVENESS_PROBE_TIMEOUT_MS,
    ): RelayLivenessOutcome {
        return try {
            callCloudRelayProxyCommand(
                method = "GetWorkspaceInfos",
                payload = "{}".encodeToByteArray(),
                contentType = "application/json",
                instanceUuidOverride = instanceUuid,
                allowCrossHostFailover = false,
                perCallTimeoutMs = timeoutMs,
                ignoreCachedOfflineStatus = true,
            )
            markRelayInstanceVerified(instanceUuid)
            RelayLivenessOutcome.ALIVE
        } catch (e: CancellationException) {
            throw e
        } catch (e: AntigravityRpcError.Unauthorized) {
            invalidateRelayInstanceVerification(instanceUuid)
            throw e
        } catch (e: AntigravityRpcError.HttpError) {
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                invalidateRelayInstanceVerification(instanceUuid)
                return RelayLivenessOutcome.DEFINITELY_OFFLINE
            }
            if (SapisidHashGenerator.isInvalidApiKeyError(e.statusCode, e.body)) {
                invalidateRelayInstanceVerification(instanceUuid)
                return RelayLivenessOutcome.TRANSIENT_FAILURE
            }
            if (e.statusCode in setOf(404, 405, 415, 500, 501)) {
                markRelayInstanceVerified(instanceUuid)
                return RelayLivenessOutcome.ALIVE
            }
            if (e.statusCode == 400) {
                val boqCode = extractLeadingBoqStatusCode(e.body)
                if (boqCode == 9) {
                    val lower = e.body.lowercase()
                    val isTunnelOffline = lower.contains("instance") ||
                        lower.contains("tunnel") ||
                        lower.contains("offline") ||
                        lower.contains("disconnect") ||
                        lower.contains("register")
                    invalidateRelayInstanceVerification(instanceUuid)
                    return if (isTunnelOffline) RelayLivenessOutcome.DEFINITELY_OFFLINE else RelayLivenessOutcome.TRANSIENT_FAILURE
                }
                if (boqCode == 4 || boqCode == 14) {
                    invalidateRelayInstanceVerification(instanceUuid)
                    return RelayLivenessOutcome.TRANSIENT_FAILURE
                }
                markRelayInstanceVerified(instanceUuid)
                return RelayLivenessOutcome.ALIVE
            }
            invalidateRelayInstanceVerification(instanceUuid)
            RelayLivenessOutcome.TRANSIENT_FAILURE
        } catch (_: Throwable) {
            invalidateRelayInstanceVerification(instanceUuid)
            RelayLivenessOutcome.TRANSIENT_FAILURE
        }
    }

    // MARK: - Handshake & Reachability Probe

    @Throws(Throwable::class)
    public suspend fun verifyConnection(
        allowCrossHostFallback: Boolean = true,
        onRelayResolved: (suspend (RelayResolutionResult) -> Unit)? = null,
    ): BackendHandshakeResult {
        resetHandshakeTrace()
        recordHandshakeTrace("verify:start")
        val startMs = currentTimeMillis()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            activeHandshakeDeadlineMs = startMs + handshakeBudgetMs.coerceAtLeast(1_000L)
        }
        try {
            return verifyConnectionInternal(
                startMs = startMs,
                allowCrossHostFallback = allowCrossHostFallback,
                onRelayResolved = onRelayResolved,
            )
        } finally {
            activeHandshakeDeadlineMs = 0L
            suppressSilentRenewalForHandshake = false
        }
    }

    private suspend fun verifyConnectionInternal(
        startMs: Long,
        allowCrossHostFallback: Boolean,
        onRelayResolved: (suspend (RelayResolutionResult) -> Unit)?,
    ): BackendHandshakeResult {
        var resolvedName: String? = null
        var selectedUuid: String? = currentResolvedInstanceUuid()
        var isSelectedOnline = true
        var serverVersion = "v2.33.0"
        var allRelayInstances = emptyList<RelayInstanceInfo>()
        var initialSyncCompleted = false

        val federated = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            coroutineScope {
                val (initialAuthUser, initialRelayApiKey, canPrewarmDirectCloud) = stateMutex.withLock {
                    Triple(
                        currentAuthUser,
                        currentRelayApiKey,
                        !currentRelayApiKey.isNullOrEmpty() &&
                            !activeSessionCookie.isNullOrBlank() &&
                            !directOnePlatformCloudUnsupported,
                    )
                }
                var prewarmProjectsDeferred = if (canPrewarmDirectCloud) {
                    async {
                        withSafeTimeoutOrNull(4_500L) {
                            fetchCloudProjectsInternalWithStatus(
                                candidateInstances = emptyList(),
                                allowApiKeyRefresh = false,
                                perCallTimeoutMs = 4_000L,
                                maxRetries = 0,
                            )
                        }
                    }
                } else {
                    null
                }
                var prewarmSummariesDeferred = if (canPrewarmDirectCloud) {
                    async {
                        withSafeTimeoutOrNull(5_500L) {
                            fetchCloudSummariesAcrossInstancesWithStatus(
                                candidates = emptyList(),
                                includeJetboxSnapshot = false,
                                lightweightPoll = false,
                                allowApiKeyRefresh = false,
                                perCallTimeoutMs = 5_000L,
                                maxRetries = 0,
                            )
                        }
                    }
                } else {
                    null
                }

                try {
                    val preferred = selectedUuid?.takeIf { it.isNotEmpty() } ?: stateMutex.withLock { targetInstanceIdentifier }
                    val resolution = try {
                        resolveCloudRelayInstance(
                            preferredIdentifier = preferred,
                            allowCrossHostFallback = allowCrossHostFallback,
                        )
                    } catch (e: AntigravityRpcError.HttpError) {
                        if (e.statusCode == 404 && e.body.contains("no online Antigravity Desktop instances", ignoreCase = true)) {
                            val prewarmCloudOk = prewarmSummariesDeferred?.let { def ->
                                runCatching { withSafeTimeoutOrNull(3_000L) { def.await() } }.getOrNull()?.second == true
                            } == true || prewarmProjectsDeferred?.let { def ->
                                runCatching { withSafeTimeoutOrNull(2_000L) { def.await() } }.getOrNull()?.second == true
                            } == true
                            val directCloudLive = prewarmCloudOk || probeDirectOnePlatformCloudLiveness(timeoutMs = 5_000L)
                            if (directCloudLive) {
                                recordHandshakeTrace("resolve:cloudOnly")
                                RelayResolutionResult(
                                    selected = RelayInstanceInfo(
                                        uuid = "antigravity-cloud",
                                        name = "Antigravity Cloud",
                                        version = serverVersion,
                                        status = RelayInstanceStatus.DISCONNECTED,
                                    ),
                                    allInstances = emptyList(),
                                    matchedAuthUser = currentAuthUser(),
                                )
                            } else {
                                throw e
                            }
                        } else {
                            throw e
                        }
                    }
                    val normalizedInitialAuth = initialAuthUser.trim().ifEmpty { "0" }
                    val normalizedMatchedAuth = resolution.matchedAuthUser.trim().ifEmpty { "0" }
                    val resolvedRelayApiKey = stateMutex.withLock { currentRelayApiKey }
                    if (normalizedMatchedAuth != normalizedInitialAuth || resolvedRelayApiKey != initialRelayApiKey) {
                        prewarmProjectsDeferred?.cancel()
                        prewarmSummariesDeferred?.cancel()
                        prewarmProjectsDeferred = null
                        prewarmSummariesDeferred = null
                        stateMutex.withLock {
                            cachedCloudProjectsById.clear()
                            directCloudMissingCascadeIds.clear()
                            pendingCloudNextPageToken = null
                        }
                    }
                    resolvedName = resolution.selected.name
                    selectedUuid = resolution.selected.uuid
                    isSelectedOnline = resolution.selected.status.isReachable
                    serverVersion = resolution.selected.version
                    allRelayInstances = resolution.allInstances
                    if (onRelayResolved != null) {
                        try {
                            onRelayResolved(resolution)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            // Never fail handshake on progress notification listener.
                        }
                    }

                    val resolveElapsedMs = max(0L, currentTimeMillis() - startMs)
                    val remainingForSyncMs = if (activeHandshakeDeadlineMs > 0L) {
                        activeHandshakeDeadlineMs - currentTimeMillis()
                    } else {
                        9_000L
                    }
                    val rawSyncBudgetMs = (9_000L - resolveElapsedMs).coerceIn(2_500L, 4_500L)
                    val skipInitialSyncForBudget = activeHandshakeDeadlineMs > 0L && remainingForSyncMs < 1_500L
                    val initialSyncBudgetMs = if (activeHandshakeDeadlineMs > 0L) {
                        minOf(rawSyncBudgetMs, (remainingForSyncMs - 500L).coerceAtLeast(1_000L))
                    } else {
                        rawSyncBudgetMs
                    }
                    var syncUnregisteredError = false
                    val targetUuidForSync = if (!allowCrossHostFallback && isSelectedOnline) selectedUuid else null
                    val includeLocalForSync = isSelectedOnline || allowCrossHostFallback
                    val handshakeTrajectoryUuids = mutableSetOf<String>()
                    val synced = if (skipInitialSyncForBudget) {
                        recordHandshakeTrace("sync:skipBudget")
                        null
                    } else {
                        recordHandshakeTrace("sync:start(${initialSyncBudgetMs}ms)")
                        try {
                            withSafeTimeoutOrNull(initialSyncBudgetMs + 750L) {
                                fetchFederatedWorkspacesAndSummariesInternal(
                                    skipRelayListRefresh = allRelayInstances.isNotEmpty(),
                                    targetInstanceUuid = targetUuidForSync,
                                    includeLocal = includeLocalForSync,
                                    includeCloud = true,
                                    includeJetboxSnapshot = false,
                                    perCallTimeoutMs = initialSyncBudgetMs,
                                    lightweightPoll = false,
                                    prewarmProjectsDeferred = prewarmProjectsDeferred,
                                    prewarmSummariesDeferred = prewarmSummariesDeferred,
                                    isInitialHandshake = true,
                                    outTrajectorySucceededUuids = handshakeTrajectoryUuids,
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: AntigravityRpcError.Unauthorized) {
                            throw e
                        } catch (e: Throwable) {
                            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                                syncUnregisteredError = true
                            }
                            null
                        }
                    }
                    if (synced != null) {
                        val expectedReachableUuids = if (!includeLocalForSync) {
                            emptySet()
                        } else if (targetUuidForSync != null) {
                            synced.availableRelayInstances
                                .filter { it.uuid == targetUuidForSync && it.status.isReachable }
                                .map { it.uuid }
                                .toSet()
                        } else {
                            synced.availableRelayInstances
                                .filter { it.status.isReachable }
                                .map { it.uuid }
                                .toSet()
                        }
                        val hydratedSet = handshakeTrajectoryUuids.ifEmpty {
                            synced.effectiveAuthoritativeSummaryInstanceUuids().toSet()
                        }
                        val allTargetedReachableHydrated = expectedReachableUuids.isEmpty() ||
                            expectedReachableUuids.all { it in hydratedSet }
                        initialSyncCompleted = (hydratedSet.isNotEmpty() || synced.cloudSucceeded) &&
                            allTargetedReachableHydrated
                        recordHandshakeTrace("sync:ok(sum=${synced.summaries.size},ws=${synced.workspaces.size})")
                        val currentSelected = selectedUuid
                        if (currentSelected != null &&
                            currentSelected !in synced.succeededInstanceUuids &&
                            synced.availableRelayInstances.any { it.uuid == currentSelected && !it.status.isReachable }
                        ) {
                            isSelectedOnline = false
                        }
                        synced
                    } else {
                        var prewarmProjects = emptyList<ProjectWorkspace>()
                        var prewarmSummaries = emptyList<CascadeSummary>()
                        var prewarmSucceeded = false
                        var prewarmHasMorePages = false
                        if (syncUnregisteredError && selectedUuid != null) {
                            val downgraded = markRelayInstancesDisconnected(setOf(selectedUuid!!))
                            if (downgraded.isNotEmpty()) {
                                allRelayInstances = downgraded
                            } else {
                                allRelayInstances = allRelayInstances.map { inst ->
                                    if (inst.uuid == selectedUuid) inst.copy(status = RelayInstanceStatus.DISCONNECTED) else inst
                                }
                            }
                            isSelectedOnline = false
                            recordHandshakeTrace("sync:unregistered")
                        } else {
                            prewarmProjects = prewarmProjectsDeferred?.let { def ->
                                runCatching { withSafeTimeoutOrNull(150L) { def.await() } }.getOrNull()?.first
                            }.orEmpty()
                            val prewarmSumRes = prewarmSummariesDeferred?.let { def ->
                                runCatching { withSafeTimeoutOrNull(150L) { def.await() } }.getOrNull()
                            }
                            if (prewarmSumRes != null) {
                                prewarmSummaries = prewarmSumRes.first
                                prewarmSucceeded = prewarmSumRes.second
                                prewarmHasMorePages = prewarmSumRes.third
                            }
                            recordHandshakeTrace("sync:deferred(cloudSum=${prewarmSummaries.size},cloudProj=${prewarmProjects.size})")
                        }
                        FederatedWorkspaceSyncResult(
                            workspaces = emptyList(),
                            summaries = prewarmSummaries,
                            cloudProjects = prewarmProjects,
                            availableRelayInstances = allRelayInstances,
                            cloudSucceeded = prewarmSucceeded,
                            latencyMs = max(1L, currentTimeMillis() - startMs).toInt(),
                            hasMoreCloudPages = prewarmSucceeded && (prewarmHasMorePages || hasPendingCloudConversationsPage()),
                            authoritativeSummaryInstanceUuids = emptyList(),
                            authoritativeWorkspaceInstanceUuids = emptyList(),
                        )
                    }
                } finally {
                    prewarmProjectsDeferred?.cancel()
                    prewarmSummariesDeferred?.cancel()
                }
            }
        } else {
            initialSyncCompleted = true
            fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = false,
                targetInstanceUuid = null,
                includeLocal = true,
                includeCloud = true,
                includeJetboxSnapshot = true,
            )
        }

        val latestInstances = federated.availableRelayInstances.ifEmpty {
            currentCachedRelayInstances().ifEmpty { allRelayInstances }
        }
        val latestActive = currentActiveRelayInstance()
        val effectiveUuid = latestActive?.uuid?.takeIf { it.isNotBlank() } ?: selectedUuid ?: currentResolvedInstanceUuid()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && effectiveUuid != null) {
            val matchedInLatest = latestInstances.firstOrNull { it.uuid == effectiveUuid }
            if (matchedInLatest != null && !matchedInLatest.status.isReachable) {
                isSelectedOnline = false
            }
        }
        val cloudReachable = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val anyLocalOnline = isSelectedOnline || latestInstances.any { it.status.isReachable }
            val verifiedDirectCloud = federated.cloudSucceeded ||
                federated.cloudProjects.isNotEmpty() ||
                federated.summaries.any { it.isCloud } ||
                isDirectCloudRecentlyVerified()
            when {
                verifiedDirectCloud -> true
                anyLocalOnline -> true
                else -> if (hasHandshakeBudgetAtLeast(1_200L)) {
                    probeDirectOnePlatformCloudLiveness(
                        timeoutMs = remainingHandshakeBudgetMs(minMs = 1_000L, maxMs = 5_000L),
                    )
                } else {
                    false
                }
            }
        } else {
            isSelectedOnline
        }
        val elapsedMs = max(1L, currentTimeMillis() - startMs).toInt()
        recordHandshakeTrace("verify:done(local=$isSelectedOnline,cloud=$cloudReachable)")
        return BackendHandshakeResult(
            latencyMs = elapsedMs,
            workspaces = federated.workspaces,
            summaries = federated.summaries,
            cloudProjects = federated.cloudProjects,
            serverVersion = latestActive?.version?.takeIf { it.isNotBlank() } ?: serverVersion,
            resolvedHostname = latestActive?.name ?: resolvedName ?: host.hostname,
            resolvedInstanceUuid = effectiveUuid,
            resolvedAuthUser = if (channel == RemoteConnectionChannel.CLOUD_RELAY) currentAuthUser() else null,
            resolvedRelayApiKey = if (channel == RemoteConnectionChannel.CLOUD_RELAY) currentRelayApiKey() else null,
            availableRelayInstances = latestInstances,
            isSelectedHostOnline = isSelectedOnline,
            isCloudReachable = cloudReachable,
            succeededInstanceUuids = federated.succeededInstanceUuids,
            initialSyncCompleted = initialSyncCompleted,
            hasMoreCloudPages = federated.hasMoreCloudPages,
            authoritativeSummaryInstanceUuids = federated.effectiveAuthoritativeSummaryInstanceUuids(),
            cloudSummariesSucceeded = federated.cloudSucceeded,
            authoritativeWorkspaceInstanceUuids = federated.effectiveAuthoritativeWorkspaceInstanceUuids(),
        )
    }

    @Throws(Throwable::class)
    public suspend fun probeHostReachability(
        allowCrossHostFallback: Boolean = true,
        verifyEndToEnd: Boolean = false,
    ): HostReachabilityProbeResult {
        val startMs = currentTimeMillis()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val prev = currentCachedRelayInstances()
            val prevDisconnectedUuids = prev.filter { !it.status.isReachable }.map { it.uuid }.toSet()
            val currentActiveUuid = currentResolvedInstanceUuid()
                ?.takeIf { it.isNotBlank() && !isWildcardRelayIdentifier(it) }
            val resolution = try {
                resolveCloudRelayInstance(
                    preferredIdentifier = currentActiveUuid,
                    allowCrossHostFallback = allowCrossHostFallback,
                )
            } catch (e: AntigravityRpcError.HttpError) {
                if (e.statusCode == 404 && e.body.contains("no online Antigravity Desktop instances", ignoreCase = true)) {
                    val cloudAlive = (!verifyEndToEnd && isDirectCloudRecentlyVerified(startMs)) ||
                        probeDirectOnePlatformCloudLiveness(timeoutMs = 6_000L)
                    if (cloudAlive) {
                        val elapsedMs = max(1L, currentTimeMillis() - startMs).toInt()
                        return HostReachabilityProbeResult(
                            latencyMs = elapsedMs,
                            availableRelayInstances = emptyList(),
                            activeRelayInstance = null,
                            relayTopologyChanged = prev.isNotEmpty(),
                            relayMetadataChanged = false,
                            isSelectedHostOnline = false,
                            isCloudReachable = true,
                        )
                    }
                }
                throw e
            }
            var updatedInstances = resolution.allInstances
            var selectedInst = resolution.selected

            // Prune end-to-end liveness timestamps & transient failure counters for instances no longer reported reachable.
            // On explicit end-to-end verification (e.g. manual reconnect, foreground resume, or backoff recovery probe),
            // clear stale dead/timeout cooldowns for instances ListInstances reports reachable so a recovered Mac is
            // probed immediately instead of remaining suppressed.
            val reachableNowIds = updatedInstances.filter { it.status.isReachable }.map { it.uuid }.toSet()
            val recentlyVerifiedIds = stateMutex.withLock {
                lastEndToEndVerifiedAtMsByUuid.keys.retainAll(reachableNowIds)
                consecutiveTransientProbeFailuresByUuid.keys.retainAll(reachableNowIds)
                if (verifyEndToEnd) {
                    for (uuid in reachableNowIds) {
                        deadInstanceUntilMsByUuid.remove(uuid)
                        timedOutInstanceUntilMsByUuid.remove(uuid)
                    }
                }
                reachableNowIds.filter { uuid ->
                    val verifiedAt = lastEndToEndVerifiedAtMsByUuid[uuid]
                    verifiedAt != null && startMs >= verifiedAt && (startMs - verifiedAt) < END_TO_END_FRESHNESS_WINDOW_MS
                }.toSet()
            }

            // Verify end-to-end when explicitly requested (e.g. offline recovery / settings refresh / foreground resume),
            // when a previously disconnected/failed instance reappears as CONNECTED in stale ListInstances, OR
            // when a reported-CONNECTED instance has not proven real ProxyCommand liveness within END_TO_END_FRESHNESS_WINDOW_MS.
            // Crucially, only DEFINITELY_OFFLINE (INSTANCE_NOT_REGISTERED) downgrades on strike 1; transient timeouts/blips
            // require 2 consecutive failures for freshly verified hosts and never poison all cachedRelayInstances into a fake 503.
            val candidateReachable = updatedInstances.filter { it.status.isReachable }
            val toProbe = if (verifyEndToEnd) {
                candidateReachable
            } else {
                candidateReachable.filter { inst ->
                    inst.uuid in prevDisconnectedUuids || inst.uuid !in recentlyVerifiedIds
                }
            }
            if (toProbe.isNotEmpty()) {
                val probeOutcomes = coroutineScope {
                    toProbe.map { inst ->
                        async {
                            var outcome = probeRelayInstanceLiveness(inst.uuid, timeoutMs = LIVENESS_PROBE_TIMEOUT_MS)
                            if (outcome == RelayLivenessOutcome.DEFINITELY_OFFLINE && inst.uuid in recentlyVerifiedIds) {
                                // Ride out Desktop's ~1.2-1.5s WebChannel drain/reconnect window before
                                // downgrading a host that was just verified online.
                                delay(transientTunnelRetryDelayMs)
                                outcome = probeRelayInstanceLiveness(inst.uuid, timeoutMs = LIVENESS_PROBE_TIMEOUT_MS)
                            } else if (outcome == RelayLivenessOutcome.TRANSIENT_FAILURE && verifyEndToEnd) {
                                delay(EXPLICIT_VERIFY_RETRY_DELAY_MS)
                                outcome = probeRelayInstanceLiveness(inst.uuid, timeoutMs = LIVENESS_PROBE_TIMEOUT_MS)
                            }
                            inst.uuid to outcome
                        }
                    }.awaitAll()
                }

                val failedUuids = mutableSetOf<String>()
                val definitelyFailedUuids = mutableSetOf<String>()
                val transientFailedOnlineCandidates = mutableSetOf<String>()
                stateMutex.withLock {
                    for ((uuid, outcome) in probeOutcomes) {
                        when (outcome) {
                            RelayLivenessOutcome.ALIVE -> {
                                consecutiveTransientProbeFailuresByUuid.remove(uuid)
                            }
                            RelayLivenessOutcome.DEFINITELY_OFFLINE -> {
                                consecutiveTransientProbeFailuresByUuid.remove(uuid)
                                failedUuids.add(uuid)
                                definitelyFailedUuids.add(uuid)
                            }
                            RelayLivenessOutcome.TRANSIENT_FAILURE -> {
                                if (uuid in prevDisconnectedUuids) {
                                    failedUuids.add(uuid)
                                } else if (verifyEndToEnd && uuid !in recentlyVerifiedIds) {
                                    // Explicit end-to-end verification of an unverified host failed both initial probe and retry.
                                    consecutiveTransientProbeFailuresByUuid.remove(uuid)
                                    failedUuids.add(uuid)
                                    transientFailedOnlineCandidates.add(uuid)
                                } else {
                                    val nextCount = (consecutiveTransientProbeFailuresByUuid[uuid] ?: 0) + 1
                                    if (nextCount >= TRANSIENT_PROBE_OFFLINE_THRESHOLD) {
                                        consecutiveTransientProbeFailuresByUuid.remove(uuid)
                                        failedUuids.add(uuid)
                                        transientFailedOnlineCandidates.add(uuid)
                                    } else {
                                        consecutiveTransientProbeFailuresByUuid[uuid] = nextCount
                                    }
                                }
                            }
                        }
                    }
                }

                if (failedUuids.isNotEmpty()) {
                    val downgradedAllFailed = updatedInstances.map { inst ->
                        if (inst.uuid in failedUuids) inst.copy(status = RelayInstanceStatus.DISCONNECTED) else inst
                    }
                    // If zero reachable hosts remain ONLY because previously-online ListInstances candidates hit
                    // transient ProxyCommand timeouts (not DEFINITELY_OFFLINE), persist any confirmed-dead zombies
                    // without poisoning the transiently-failed hosts to DISCONNECTED, and surface a transient 504.
                    if (downgradedAllFailed.none { it.status.isReachable } && transientFailedOnlineCandidates.isNotEmpty()) {
                        if (definitelyFailedUuids.isNotEmpty()) {
                            val prunedConfirmedDead = updatedInstances.map { inst ->
                                if (inst.uuid in definitelyFailedUuids) inst.copy(status = RelayInstanceStatus.DISCONNECTED) else inst
                            }
                            val fallbackSelected = prunedConfirmedDead.firstOrNull { it.uuid == selectedInst.uuid && it.status.isReachable }
                                ?: prunedConfirmedDead.firstOrNull { it.status.isReachable }
                                ?: selectedInst
                            updateRelayCache(resolution.matchedAuthUser, fallbackSelected.uuid, prunedConfirmedDead)
                        }
                        throw AntigravityRpcError.HttpError(
                            504,
                            "Cloud Relay host probe timed out transiently",
                        )
                    }
                    updatedInstances = downgradedAllFailed
                    val nextSelected = updatedInstances.firstOrNull { it.uuid == selectedInst.uuid && it.status.isReachable }
                        ?: updatedInstances.firstOrNull { it.sameHostFamily(selectedInst.name) && it.status.isReachable }
                        ?: (if (allowCrossHostFallback) updatedInstances.firstOrNull { it.status.isReachable } else null)
                        ?: updatedInstances.firstOrNull { it.uuid == selectedInst.uuid }
                        ?: selectedInst.copy(status = RelayInstanceStatus.DISCONNECTED)
                    selectedInst = nextSelected
                    updateRelayCache(resolution.matchedAuthUser, selectedInst.uuid, updatedInstances)
                }
            }

            val anyLocalOnline = selectedInst.status.isReachable || updatedInstances.any { it.status.isReachable }
            val cloudReachable = when {
                anyLocalOnline -> true
                !verifyEndToEnd && isDirectCloudRecentlyVerified(startMs) -> true
                else -> probeDirectOnePlatformCloudLiveness(timeoutMs = 6_000L)
            }
            val elapsedMs = max(1L, currentTimeMillis() - startMs).toInt()
            val prevUuids = prev.map { it.uuid to it.status }.toSet()
            val nextUuids = updatedInstances.map { it.uuid to it.status }.toSet()
            val prevNames = prev.map { it.uuid to it.name }.toSet()
            val nextNames = updatedInstances.map { it.uuid to it.name }.toSet()
            return HostReachabilityProbeResult(
                latencyMs = elapsedMs,
                availableRelayInstances = updatedInstances,
                activeRelayInstance = selectedInst,
                relayTopologyChanged = prevUuids != nextUuids,
                relayMetadataChanged = prevNames != nextNames,
                isSelectedHostOnline = selectedInst.status.isReachable,
                isCloudReachable = cloudReachable,
            )
        }
        // Direct LAN lightweight reachability check
        getWorkspaceInfos()
        val elapsedMs = max(1L, currentTimeMillis() - startMs).toInt()
        return HostReachabilityProbeResult(
            latencyMs = elapsedMs,
            isSelectedHostOnline = true,
            isCloudReachable = true,
        )
    }

    // MARK: - Core Unary JSON & Binary Protobuf Transport

    public suspend fun callUnaryJson(
        method: String,
        body: JsonObject = JsonObject(emptyMap()),
        instanceUuidOverride: String? = null,
        allowCrossHostFailover: Boolean = false,
        respectNegativeCache: Boolean = true,
        allowStripUnknownFields: Boolean = true,
        perCallTimeoutMs: Long? = null,
    ): JsonObject {
        // Inverse-allowlist negative cache: fast-fail any non-core RPC previously rejected as
        // unimplemented by this host (including future optional RPCs not yet assigned a HostCapability).
        if (respectNegativeCache && HostCapability.shouldNegativeCacheOnUnimplemented(method)) {
            val cachedProfile = capabilityProfile(hostKey = stateMutex.withLock { hostCapabilityKey(instanceUuidOverride) })
            if (cachedProfile.isMethodKnownUnsupported(method)) {
                throw AntigravityRpcError.HttpError(501, "unimplemented (cached): $method")
            }
        }

        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            return callCloudRelayUnaryJson(
                method = method,
                body = body,
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = allowCrossHostFailover,
                allowStripUnknownFields = allowStripUnknownFields,
                perCallTimeoutMs = perCallTimeoutMs,
            )
        }

        val url = "$endpointBaseUrl$SERVICE_PREFIX/$method"
        val currentProfile = capabilityProfile(hostKey = stateMutex.withLock { hostCapabilityKey(instanceUuidOverride) })
        var workingBody = if (allowStripUnknownFields) {
            ProtocolCompatibilityEngine.applyKnownDowngrades(body, method, currentProfile)
        } else {
            body
        }

        for (attempt in 1..8) {
            val bodyBytes = workingBody.toString().encodeToByteArray()
            val response = httpClient.post(url) {
                header("Connect-Protocol-Version", "1")
                csrfToken?.takeIf { it.isNotEmpty() }?.let { header("x-codeium-csrf-token", it) }
                sessionCookie?.takeIf { it.isNotEmpty() }?.let { header("Cookie", it) }
                setBody(ByteArrayContent(bodyBytes, ContentType.Application.Json))
            }
            val rawBytes = response.bodyAsBytes()
            val statusCode = response.status.value
            val respHeaders = response.flattenHeaders()

            // Capture Bridge capability & version headers even on non-2xx responses
            val bridgeCaps = ProtocolCompatibilityEngine.extractBridgeCapabilities(respHeaders)
            val headerVer = ProtocolCompatibilityEngine.extractVersionFromHeadersOrBody(respHeaders, null)
            if (bridgeCaps.isNotEmpty() || headerVer != null) {
                mutateCapabilityProfile(instanceUuidOverride) { p ->
                    var next = p
                    if (bridgeCaps.isNotEmpty()) next = next.recordBridgeCapabilities(bridgeCaps)
                    if (headerVer != null) next = next.updateReportedVersion(headerVer)
                    next
                }
            }

            if (statusCode == 401 || statusCode == 403) {
                throw AntigravityRpcError.Unauthorized("HTTP $statusCode [$method]")
            }
            if (statusCode !in 200..299) {
                val errText = rawBytes.decodeToString()
                if (allowStripUnknownFields && statusCode == 400 && attempt < 8) {
                    val healed = attemptSelfHealingDowngrade(errText, method, workingBody, instanceUuidOverride)
                    if (healed != null) {
                        workingBody = healed
                        continue
                    }
                }
                if (ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode, errText) &&
                    HostCapability.shouldNegativeCacheOnUnimplemented(method)
                ) {
                    mutateCapabilityProfile(instanceUuidOverride) { it.recordMethodUnsupported(method) }
                }
                throw AntigravityRpcError.HttpError(statusCode, errText)
            }
            if (rawBytes.isEmpty()) {
                observeResponseMetadata(respHeaders, null, method, instanceUuidOverride)
                return JsonObject(emptyMap())
            }
            val parsed = runCatching { json.parseToJsonElement(rawBytes.decodeToString()) as? JsonObject }.getOrNull()
                ?: throw AntigravityRpcError.DecodingError("Expected JSON object from $method")
            observeResponseMetadata(respHeaders, parsed, method, instanceUuidOverride)
            return parsed
        }
        return JsonObject(emptyMap())
    }

    private suspend fun callCloudRelayUnaryJson(
        method: String,
        body: JsonObject,
        instanceUuidOverride: String? = null,
        allowCrossHostFailover: Boolean = false,
        allowStripUnknownFields: Boolean = true,
        perCallTimeoutMs: Long? = null,
    ): JsonObject {
        if (method in localDesktopOnlyMethods) {
            mutateCapabilityProfile(instanceUuidOverride) { it.recordMethodUnsupported(method) }
            throw AntigravityRpcError.HttpError(501, "$method is only available on direct local desktop hosts.")
        }
        val isCloudBackend = (body["backend"] as? JsonPrimitive)?.contentOrNull == "BACKEND_TYPE_REMOTE_AICODE" ||
            (body["backendType"] as? JsonPrimitive)?.contentOrNull == "BACKEND_TYPE_REMOTE_AICODE"
        val effectiveFailover = allowCrossHostFailover || isCloudBackend

        val sanitized = sanitizeCloudRelayPayload(method, body)
        val currentProfile = capabilityProfile(hostKey = stateMutex.withLock { hostCapabilityKey(instanceUuidOverride) })
        var workingBody = ProtocolCompatibilityEngine.applyKnownDowngrades(sanitized, method, currentProfile).let { downgraded ->
            if (!allowStripUnknownFields) {
                val probedBackend = sanitized["backend"]
                val probedBackendType = sanitized["backendType"]
                if (probedBackend != null || probedBackendType != null) {
                    JsonObject(
                        downgraded.toMutableMap().apply {
                            if (probedBackend != null) put("backend", probedBackend)
                            if (probedBackendType != null) put("backendType", probedBackendType)
                        }
                    )
                } else {
                    downgraded
                }
            } else {
                downgraded
            }
        }
        val requestCascadeId = (body["cascadeId"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            .ifEmpty {
                ((body["interaction"] as? JsonObject)?.get("trajectoryId") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            }

        for (attempt in 1..8) {
            val encodedPayload = workingBody.toString().encodeToByteArray()
            val (decodedProxy, actualTargetUuid) = try {
                callCloudRelayProxyCommandWithTarget(
                    method = method,
                    payload = encodedPayload,
                    contentType = "application/json",
                    instanceUuidOverride = instanceUuidOverride,
                    allowCrossHostFailover = effectiveFailover,
                    perCallTimeoutMs = perCallTimeoutMs,
                )
            } catch (err: Throwable) {
                if (err is AntigravityRpcError.HttpError &&
                    allowStripUnknownFields &&
                    attempt < 8 &&
                    (err.statusCode == 400 ||
                        ProtocolCompatibilityEngine.extractUnknownProtoFieldName(err.body) != null ||
                        ProtocolCompatibilityEngine.extractInvalidEnumValue(err.body) != null)
                ) {
                    val healed = attemptSelfHealingDowngrade(err.body, method, workingBody, instanceUuidOverride)
                    if (healed != null) {
                        workingBody = healed
                        continue
                    }
                }
                if (ProtocolCompatibilityEngine.isMethodUnimplementedError(err) &&
                    HostCapability.shouldNegativeCacheOnUnimplemented(method)
                ) {
                    mutateCapabilityProfile(instanceUuidOverride) { it.recordMethodUnsupported(method) }
                }
                throw err
            }
            val rawRespBytes = decodedProxy.payload
            val respHeaders = decodedProxy.headers
            val respData = unwrapConnectFramedPayloadIfNeeded(rawRespBytes)
            if (respData.isEmpty()) {
                observeResponseMetadata(respHeaders, null, method, actualTargetUuid)
                if (requestCascadeId.isNotEmpty() &&
                    method != "StartCascade" &&
                    method !in TRAJECTORY_READ_METHODS
                ) {
                    recordPinnedInstanceForCascade(requestCascadeId, actualTargetUuid)
                }
                return JsonObject(emptyMap())
            }

            val respText = respData.decodeToString()
            val decoded = runCatching { json.parseToJsonElement(respText) as? JsonObject }.getOrNull()
            if (decoded != null) {
                val code = (decoded["code"] as? JsonPrimitive)?.contentOrNull
                val message = (decoded["message"] as? JsonPrimitive)?.contentOrNull
                if (code != null && message != null && decoded.size <= 3) {
                    val combinedError = "$code: $message"
                    if (allowStripUnknownFields && attempt < 8) {
                        val healed = attemptSelfHealingDowngrade(combinedError, method, workingBody, actualTargetUuid)
                        if (healed != null) {
                            workingBody = healed
                            continue
                        }
                    }
                    val statusCode = when {
                        ProtocolCompatibilityEngine.isMethodUnimplementedResponse(400, combinedError) -> 501
                        code.equals("not_found", ignoreCase = true) -> 404
                        else -> 400
                    }
                    if (statusCode == 501 && HostCapability.shouldNegativeCacheOnUnimplemented(method)) {
                        mutateCapabilityProfile(actualTargetUuid) { it.recordMethodUnsupported(method) }
                    }
                    throw AntigravityRpcError.HttpError(statusCode, combinedError)
                }
                observeResponseMetadata(respHeaders, decoded, method, actualTargetUuid)
                val pinCascadeId = if (method == "StartCascade") {
                    extractServerCascadeId(decoded).orEmpty()
                } else {
                    requestCascadeId
                }
                if (pinCascadeId.isNotEmpty() && method !in TRAJECTORY_READ_METHODS) {
                    recordPinnedInstanceForCascade(pinCascadeId, actualTargetUuid)
                }
                return decoded
            }
            if (allowStripUnknownFields && attempt < 8) {
                val healed = attemptSelfHealingDowngrade(respText, method, workingBody, actualTargetUuid)
                if (healed != null) {
                    workingBody = healed
                    continue
                }
            }
            if (ProtocolCompatibilityEngine.isMethodUnimplementedResponse(400, respText)) {
                if (HostCapability.shouldNegativeCacheOnUnimplemented(method)) {
                    mutateCapabilityProfile(actualTargetUuid) { it.recordMethodUnsupported(method) }
                }
                throw AntigravityRpcError.HttpError(501, respText)
            }
            throw AntigravityRpcError.DecodingError("Expected JSON object from Cloud Relay $method")
        }
        return JsonObject(emptyMap())
    }

    private suspend fun selectReachableRelayUuid(
        preferred: String?,
        allowCrossHostFailover: Boolean,
    ): String? = stateMutex.withLock {
        val explicit = preferred?.takeIf { it.isNotEmpty() }
        val candidate = explicit ?: resolvedInstanceUuidState
        if (cachedRelayInstances.isEmpty()) return@withLock candidate
        if (candidate != null && cachedRelayInstances.any { it.uuid == candidate && it.status.isReachable }) {
            return@withLock candidate
        }
        val familySeed = cachedRelayInstances.firstOrNull { it.uuid == candidate }?.name
            ?: if (explicit == null && !isWildcardRelayIdentifier(targetInstanceIdentifier)) targetInstanceIdentifier else ""
        if (familySeed.isNotEmpty()) {
            cachedRelayInstances.firstOrNull { it.status.isReachable && it.sameHostFamily(familySeed) }?.let { fam ->
                if (explicit == null) resolvedInstanceUuidState = fam.uuid
                return@withLock fam.uuid
            }
        }
        if (allowCrossHostFailover) {
            val preferredLive = resolvedInstanceUuidState?.takeIf { res ->
                cachedRelayInstances.any { it.uuid == res && it.status.isReachable }
            }
            val anyLive = cachedRelayInstances.firstOrNull { it.status.isReachable }?.uuid
            (preferredLive ?: anyLive)?.let { return@withLock it }
        }
        if (candidate != null && cachedRelayInstances.any { it.uuid == candidate && !it.status.isReachable }) {
            return@withLock null
        }
        candidate
    }

    private suspend fun callCloudRelayProxyCommand(
        method: String,
        payload: ByteArray,
        contentType: String,
        instanceUuidOverride: String? = null,
        allowCrossHostFailover: Boolean = false,
        perCallTimeoutMs: Long? = null,
        ignoreCachedOfflineStatus: Boolean = false,
    ): DecodedProxyCommandResponse = callCloudRelayProxyCommandWithTarget(
        method = method,
        payload = payload,
        contentType = contentType,
        instanceUuidOverride = instanceUuidOverride,
        allowCrossHostFailover = allowCrossHostFailover,
        perCallTimeoutMs = perCallTimeoutMs,
        ignoreCachedOfflineStatus = ignoreCachedOfflineStatus,
    ).first

    private suspend fun callCloudRelayProxyCommandWithTarget(
        method: String,
        payload: ByteArray,
        contentType: String,
        instanceUuidOverride: String? = null,
        allowCrossHostFailover: Boolean = false,
        perCallTimeoutMs: Long? = null,
        ignoreCachedOfflineStatus: Boolean = false,
    ): Pair<DecodedProxyCommandResponse, String> {
        val needsResolve = !ignoreCachedOfflineStatus && stateMutex.withLock { instanceUuidOverride == null && resolvedInstanceUuidState == null }
        if (needsResolve) {
            resolveCloudRelayInstance(allowCrossHostFallback = allowCrossHostFailover)
        } else if (!ignoreCachedOfflineStatus && currentCachedRelayInstances().isEmpty()) {
            runCatching { listRelayInstances() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { refreshed ->
                stateMutex.withLock {
                    cachedRelayInstances = refreshed
                    recordRelayInstanceVersionsLocked(refreshed)
                }
            }
        }

        val initialTargetUuid = if (ignoreCachedOfflineStatus && !instanceUuidOverride.isNullOrEmpty()) {
            instanceUuidOverride
        } else {
            selectReachableRelayUuid(instanceUuidOverride, allowCrossHostFailover)
                ?.takeIf { it.isNotEmpty() }
                ?: throw AntigravityRpcError.HttpError(503, "Selected Antigravity Desktop host is offline")
        }

        val url = "$relayOrigin${SapisidHashGenerator.API_SERVICE_PREFIX}/ProxyCommand?\$unique=$method"
        val effectiveTimeoutMs = perCallTimeoutMs ?: 12_000L

        suspend fun sendOnce(targetUuid: String, authUserOverride: String? = null): Pair<DecodedProxyCommandResponse, String> {
            val activeAuth = authUserOverride ?: currentAuthUser()

            suspend fun postWithKeyRaw(apiKey: String?, timeoutMs: Long = effectiveTimeoutMs): Pair<HttpResponse, ByteArray>? {
                val headers = SapisidHashGenerator.buildApiServiceHeaders(
                    cookieHeader = currentSessionCookieHeader().orEmpty(),
                    origin = relayOrigin,
                    authUser = activeAuth,
                    apiKey = apiKey,
                    isStreaming = false,
                    timestampSeconds = currentTimeMillis() / 1000L,
                )
                val jspbBody = CloudRelayJspbCodec.encodeProxyCommandRequest(
                    targetInstanceUuid = targetUuid,
                    rpcPath = "$SERVICE_PREFIX/$method",
                    payload = payload,
                    contentType = contentType,
                    isStreaming = false,
                )
                return withSafeTimeoutOrNull(timeoutMs) {
                    val response = httpClient.post(url) {
                        for ((k, v) in headers) {
                            if (!k.equals("Content-Type", ignoreCase = true)) header(k, v)
                        }
                        setBody(ByteArrayContent(jspbBody, ContentType.parse("application/json+protobuf")))
                    }
                    val bytes = response.bodyAsBytes()
                    recordResponseSetCookies(relayOrigin, response)
                    response to bytes
                }
            }

            suspend fun postWithKey(apiKey: String?, timeoutMs: Long = effectiveTimeoutMs): Pair<HttpResponse, ByteArray> {
                return postWithKeyRaw(apiKey, timeoutMs)
                    ?: throw AntigravityRpcError.HttpError(504, "ProxyCommand/$method timed out")
            }

            var activeApiKey = ensureRelayWebApiKey()
            val triedKeys = mutableSetOf<String>()
            triedKeys.add(activeApiKey.orEmpty())

            // Self-heal half-open 5G/VPN/CG-NAT HTTP/2 sockets on transport drops (any idempotent read)
            // and client-side timeouts (lightweight core sync/liveness probes) by resetting ONLY the
            // unary pool and retrying once on a fresh TCP/TLS connection. Server-returned HTTP responses
            // (including server 504) are returned directly by `postWithKeyRaw` without triggering this retry.
            var (response, rawBytes) = try {
                val firstAttempt = postWithKeyRaw(activeApiKey)
                if (firstAttempt != null) {
                    firstAttempt
                } else if (method in TIMEOUT_RETRYABLE_PROXY_METHODS) {
                    resetTransportConnectionPool(
                        reason = "proxy_timeout_retry_$method",
                        force = true,
                        includeStreaming = false,
                    )
                    if (transportRetryDelayMs > 0L) delay(transportRetryDelayMs)
                    postWithKey(activeApiKey, timeoutMs = minOf(effectiveTimeoutMs, 8_000L))
                } else {
                    throw AntigravityRpcError.HttpError(504, "ProxyCommand/$method timed out")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityRpcError) {
                throw e
            } catch (e: Throwable) {
                if (method in IDEMPOTENT_READ_ONLY_PROXY_METHODS) {
                    resetTransportConnectionPool(
                        reason = "proxy_transport_retry_$method",
                        force = true,
                        includeStreaming = false,
                    )
                    if (transportRetryDelayMs > 0L) delay(transportRetryDelayMs)
                    postWithKey(activeApiKey)
                } else {
                    throw e
                }
            }
            var code = response.status.value
            var respHeaders = response.flattenHeaders()

            if (code == 400 || code == 403) {
                val unwrappedText = unwrapErrorBodyText(rawBytes, respHeaders)
                val isExplicitKeyError = SapisidHashGenerator.isInvalidApiKeyError(code, unwrappedText)
                if (isExplicitKeyError && !activeApiKey.isNullOrEmpty()) {
                    stateMutex.withLock { rejectedRelayApiKeys.add(activeApiKey!!) }
                }
                val shouldRotate = activeApiKey.isNullOrEmpty() || isExplicitKeyError
                if (shouldRotate) {
                    val candidates = discoverCandidateRelayApiKeys(forceRefresh = false)
                    val knownRejected = stateMutex.withLock { rejectedRelayApiKeys.toSet() }
                    var rotationAttempts = 0
                    for (candidateKey in candidates) {
                        if (rotationAttempts >= 2) break
                        if (candidateKey.isBlank() || candidateKey in knownRejected || !triedKeys.add(candidateKey)) continue
                        rotationAttempts += 1
                        val retry = postWithKey(candidateKey, timeoutMs = minOf(effectiveTimeoutMs, 4_000L))
                        response = retry.first
                        rawBytes = retry.second
                        code = response.status.value
                        respHeaders = response.flattenHeaders()
                        activeApiKey = candidateKey
                        if (code in 200..299) {
                            stateMutex.withLock { currentRelayApiKey = candidateKey }
                            break
                        }
                        if ((code == 400 || code == 403) &&
                            SapisidHashGenerator.isInvalidApiKeyError(code, unwrapErrorBodyText(rawBytes, respHeaders))
                        ) {
                            stateMutex.withLock { rejectedRelayApiKeys.add(candidateKey) }
                        }
                        if (code != 400 && code != 403) {
                            break
                        }
                    }
                }
            }

            if ((code == 401 || code == 403) &&
                attemptSilentSessionRenewal(reason = "http-$code-ProxyCommand/$method")
            ) {
                val renewedKey = stateMutex.withLock { currentRelayApiKey } ?: activeApiKey
                val retry = postWithKey(renewedKey)
                response = retry.first
                rawBytes = retry.second
                code = response.status.value
                respHeaders = response.flattenHeaders()
                activeApiKey = renewedKey
            }

            if (code == 401 || code == 403) {
                throw AntigravityRpcError.Unauthorized(
                    buildUnauthorizedDiagnostic(
                        operation = "ProxyCommand/$method",
                        statusCode = code,
                        responseHeaders = respHeaders,
                        rawBytes = rawBytes,
                        apiKey = activeApiKey,
                        authUser = activeAuth,
                    )
                )
            }
            if (code !in 200..299) throw AntigravityRpcError.HttpError(code, unwrapErrorBodyText(rawBytes, respHeaders))
            val decoded = CloudRelayJspbCodec.decodeProxyCommandResponse(rawBytes, respHeaders)
            markRelayInstanceVerified(targetUuid)
            return decoded to targetUuid
        }

        return try {
            sendOnce(initialTargetUuid)
        } catch (e: AntigravityRpcError.Unauthorized) {
            val isShortBoundedProbe = perCallTimeoutMs != null && perCallTimeoutMs <= 10_000L
            if (isShortBoundedProbe || ignoreCachedOfflineStatus) throw e
            val prevAuth = currentAuthUser()
            val resolved = runCatching {
                withSafeTimeoutOrNull(6_000L) {
                    resolveCloudRelayInstance(
                        preferredIdentifier = instanceUuidOverride ?: stateMutex.withLock {
                            resolvedInstanceUuidState?.takeIf { it.isNotBlank() && !isWildcardRelayIdentifier(it) }
                                ?: targetInstanceIdentifier
                        },
                        allowCrossHostFallback = allowCrossHostFailover,
                    )
                }
            }.getOrNull()
            if (resolved != null && resolved.selected.status.isReachable &&
                (resolved.matchedAuthUser != prevAuth || resolved.selected.uuid != initialTargetUuid)
            ) {
                sendOnce(resolved.selected.uuid, resolved.matchedAuthUser)
            } else {
                throw e
            }
        } catch (firstErr: Throwable) {
            if (firstErr is CancellationException) throw firstErr
            val isHeavyInteractiveWrite = method == "SendUserCascadeMessage" || method == "StartCascade"
            val firstIsUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(firstErr)
            val firstIsRelay502Or503 = firstErr is AntigravityRpcError.HttpError && firstErr.statusCode in setOf(502, 503)
            val canGraceRetrySameHost = !ignoreCachedOfflineStatus &&
                isRelayInstanceRecentlyVerified(initialTargetUuid) &&
                (firstIsUnregistered || (!isHeavyInteractiveWrite && firstIsRelay502Or503))
            val e: Throwable = if (canGraceRetrySameHost) {
                // Absorb Desktop's ~1.2-1.5s WebChannel drain/reconnect gap transparently without
                // poisoning a live host into dead-instance cooldown or flapping UI to Offline.
                delay(transientTunnelRetryDelayMs)
                try {
                    return sendOnce(initialTargetUuid)
                } catch (retryErr: Throwable) {
                    if (retryErr is CancellationException) throw retryErr
                    retryErr
                }
            } else {
                firstErr
            }
            val isInstanceUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
            val isTransportTimeout = isTransportTimeoutError(e)
            val isNonCriticalMetadataRpc = method in NON_CRITICAL_METADATA_RPC_METHODS
            if (isInstanceUnregistered) {
                markRelayInstanceDead(initialTargetUuid, reasonIsUnregistered = true)
            } else if (isTransportTimeout && !ignoreCachedOfflineStatus && !isHeavyInteractiveWrite && !isNonCriticalMetadataRpc) {
                markRelayInstanceDead(initialTargetUuid, reasonIsUnregistered = false)
            } else if (!isNonCriticalMetadataRpc && (
                isTransportTimeout ||
                    e !is AntigravityRpcError ||
                    (e is AntigravityRpcError.HttpError && e.statusCode in setOf(502, 503, 504))
                )
            ) {
                invalidateRelayInstanceVerification(initialTargetUuid)
            }
            if (isTransportTimeout && !isNonCriticalMetadataRpc) {
                resetTransportConnectionPool(
                    reason = "proxy_timeout_$method",
                    force = false,
                    includeStreaming = false,
                )
            }
            if (ignoreCachedOfflineStatus) throw e
            if (isNonCriticalMetadataRpc && isTransportTimeout) throw e
            val isShortBoundedProbe = perCallTimeoutMs != null && perCallTimeoutMs <= 10_000L
            if (isShortBoundedProbe && !isInstanceUnregistered) throw e
            val isHttp404 = e is AntigravityRpcError.HttpError && e.statusCode == 404
            val isTrajectoryNotFound = ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)
            // Never cross-window failover non-idempotent write RPCs (`SendUserCascadeMessage`, `StartCascade`,
            // `HandleCascadeUserInteraction`) on ambiguous 502/503/504/transport errors where the primary
            // Desktop host may already have accepted the write; only failover when the Relay explicitly
            // rejected routing (`instance unregistered`).
            val isNonIdempotentWrite = isHeavyInteractiveWrite || method == "HandleCascadeUserInteraction"
            val shouldFailover = !isTrajectoryNotFound && if (isNonIdempotentWrite) {
                isInstanceUnregistered
            } else {
                isInstanceUnregistered ||
                    e !is AntigravityRpcError ||
                    (e is AntigravityRpcError.HttpError && e.statusCode in setOf(404, 502, 503, 504))
            }
            if (shouldFailover) {
                val prevNameForTarget = currentCachedRelayInstances().firstOrNull { it.uuid == initialTargetUuid }?.name
                val refreshTimeoutMs = if (perCallTimeoutMs != null) minOf(perCallTimeoutMs, 3_500L) else 7_000L
                val refreshedRaw = runCatching { listRelayInstances(timeoutMs = refreshTimeoutMs) }.getOrNull().orEmpty()
                if (refreshedRaw.isNotEmpty()) {
                    val refreshed = stateMutex.withLock {
                        val filtered = applyHealthCooldownsLocked(refreshedRaw, respectDeadCooldown = true)
                        cachedRelayInstances = filtered
                        recordRelayInstanceVersionsLocked(filtered)
                        filtered
                    }
                    if (isHttp404 && !isInstanceUnregistered && refreshed.any { it.uuid == initialTargetUuid && it.status.isReachable }) {
                        throw e
                    }
                    val familySeed = refreshed.firstOrNull { it.uuid == initialTargetUuid }?.name
                        ?: prevNameForTarget
                        ?: stateMutex.withLock {
                            if (instanceUuidOverride == null && !isWildcardRelayIdentifier(targetInstanceIdentifier)) targetInstanceIdentifier else ""
                        }.ifBlank {
                            host.hostname.takeIf {
                                it.isNotBlank() &&
                                    !it.equals("Antigravity Desktop", ignoreCase = true) &&
                                    !it.equals("MacBook Pro", ignoreCase = true) &&
                                    !it.equals("Desktop", ignoreCase = true) &&
                                    !isWildcardRelayIdentifier(it)
                            }.orEmpty()
                        }
                    val alt = stateMutex.withLock {
                        val nowMs = currentTimeMillis()
                        val sameFamAlt = if (familySeed.isNotEmpty()) {
                            refreshed.firstOrNull {
                                it.uuid != initialTargetUuid &&
                                    it.status.isReachable &&
                                    !isRelayInstanceInTimeoutCooldownLocked(it.uuid, nowMs) &&
                                    it.sameHostFamily(familySeed)
                            }
                        } else null
                        val crossAlt = if (allowCrossHostFailover) {
                            refreshed.firstOrNull {
                                it.uuid != initialTargetUuid &&
                                    it.status.isReachable &&
                                    !isRelayInstanceInTimeoutCooldownLocked(it.uuid, nowMs)
                            }
                        } else null
                        sameFamAlt ?: crossAlt
                    }
                    if (alt != null) {
                        stateMutex.withLock {
                            if (instanceUuidOverride == null || resolvedInstanceUuidState == initialTargetUuid) {
                                resolvedInstanceUuidState = alt.uuid
                            }
                        }
                        return sendOnce(alt.uuid)
                    }
                }
            }
            throw e
        }
    }

    internal fun sanitizeCloudRelayPayload(method: String, body: JsonObject): JsonObject {
        val desktopMetadata = buildJsonObject {
            put("ideName", "antigravity")
            put("extensionName", "antigravity")
            put("locale", "en")
        }
        return when (method) {
            "StartCascade" -> buildJsonObject {
                put("metadata", desktopMetadata)
                put("source", "CORTEX_TRAJECTORY_SOURCE_CASCADE_CLIENT")
                (body["backend"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { put("backend", it) }
                (body["backendType"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { put("backendType", it) }
                body["projectEnvConfig"]?.let { put("projectEnvConfig", it) }
                    ?: body["workspaceUris"]?.let { put("workspaceUris", it) }
            }
            "SendUserCascadeMessage" -> buildJsonObject {
                put("cascadeId", body["cascadeId"] ?: JsonPrimitive(""))
                (body["backend"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { put("backend", it) }
                (body["backendType"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { put("backendType", it) }
                (body["deliveryStrategy"] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { it.isNotEmpty() && it != "MESSAGE_DELIVERY_STRATEGY_UNSPECIFIED" }
                    ?.let { put("deliveryStrategy", it) }
                (body["clientMessageId"] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { put("clientMessageId", it) }
                val rawItems = (body["items"] as? JsonArray) ?: buildJsonArray {
                    val fallbackText = (body["userResponse"] as? JsonPrimitive)?.contentOrNull
                    if (!fallbackText.isNullOrEmpty()) add(buildJsonObject { put("text", fallbackText) })
                }
                put("items", rawItems)
                val rawMedia = body["media"] as? JsonArray
                if (rawMedia != null && rawMedia.isNotEmpty()) {
                    val cleanMedia = buildJsonArray {
                        for (entry in rawMedia) {
                            val m = entry as? JsonObject ?: continue
                            val inlineData = (m["inlineData"] as? JsonPrimitive)?.contentOrNull
                                ?: (m["inlineBase64Data"] as? JsonPrimitive)?.contentOrNull
                            val mimeType = (m["mimeType"] as? JsonPrimitive)?.contentOrNull
                            val uri = (m["uri"] as? JsonPrimitive)?.contentOrNull
                            if (inlineData.isNullOrEmpty() && uri.isNullOrEmpty()) continue
                            add(buildJsonObject {
                                put("mimeType", mimeType ?: "image/jpeg")
                                if (!inlineData.isNullOrEmpty()) {
                                    put("inlineData", inlineData)
                                }
                                (m["description"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                                    put("description", it)
                                }
                                if (!uri.isNullOrEmpty() && (uri.startsWith("https://") || uri.startsWith("http://"))) {
                                    put("uri", uri)
                                }
                                (m["thumbnail"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                                    put("thumbnail", it)
                                }
                                m["durationSeconds"]?.let { put("durationSeconds", it) }
                            })
                        }
                    }
                    if (cleanMedia.isNotEmpty()) {
                        put("media", cleanMedia)
                    }
                }
                put("metadata", desktopMetadata)
                val cascadeCfg = body["cascadeConfig"] as? JsonObject
                val plannerCfg = cascadeCfg?.get("plannerConfig") as? JsonObject
                if (cascadeCfg != null && plannerCfg != null) {
                    val plannerMap = plannerCfg.toMutableMap()
                    val convObj = plannerMap["conversational"] as? JsonObject
                    if (convObj != null) {
                        val rawMode = (convObj["plannerMode"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        if (rawMode != "CONVERSATIONAL_PLANNER_MODE_DEFAULT" && rawMode != "CONVERSATIONAL_PLANNER_MODE_READ_ONLY") {
                            plannerMap["conversational"] = JsonObject(
                                convObj.toMutableMap().apply {
                                    put("plannerMode", JsonPrimitive("CONVERSATIONAL_PLANNER_MODE_DEFAULT"))
                                }
                            )
                        }
                    }
                    val modelCfgObj = body["modelConfig"] as? JsonObject
                    if (modelCfgObj != null) {
                        (modelCfgObj["thinkingEffort"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                            plannerMap.putIfAbsentCompat("thinkingEffort", JsonPrimitive(it))
                        }
                        (modelCfgObj["agentPersona"] as? JsonPrimitive)?.contentOrNull
                            ?.takeIf { it.isNotEmpty() && it != "Default" }
                            ?.let { plannerMap.putIfAbsentCompat("agentPersona", JsonPrimitive(it)) }
                        (modelCfgObj["permissionPreset"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                            plannerMap.putIfAbsentCompat("permissionPreset", JsonPrimitive(it))
                        }
                    }
                    val nextCascade = JsonObject(cascadeCfg.toMutableMap().apply {
                        put("plannerConfig", JsonObject(plannerMap))
                    })
                    put("cascadeConfig", nextCascade)
                } else {
                    body["cascadeConfig"]?.let { put("cascadeConfig", it) }
                }
            }
            "HandleCascadeUserInteraction" -> {
                val interaction = body["interaction"] as? JsonObject ?: return body
                val rc = interaction["runCommand"] as? JsonObject
                if (rc != null && rc.containsKey("faceIdVerified")) {
                    val cleanedRc = JsonObject(rc.filterKeys { it != "faceIdVerified" })
                    val cleanedInteraction = JsonObject(interaction.toMutableMap().apply { put("runCommand", cleanedRc) })
                    JsonObject(body.toMutableMap().apply { put("interaction", cleanedInteraction) })
                } else {
                    body
                }
            }
            else -> body
        }
    }

    private fun MutableMap<String, JsonElement>.putIfAbsentCompat(key: String, value: JsonElement) {
        if (!containsKey(key)) put(key, value)
    }

    // MARK: - Workspaces & Conversation Summaries

    public suspend fun getWorkspaceInfos(
        instanceUuidOverride: String? = null,
        originHostName: String? = null,
        perCallTimeoutMs: Long? = null,
    ): List<WorkspaceInfo> {
        val res = callUnaryJson(
            "GetWorkspaceInfos",
            instanceUuidOverride = instanceUuidOverride,
            perCallTimeoutMs = perCallTimeoutMs,
        )
        val arr = (res["workspaces"] as? JsonArray) ?: (res["workspaceInfos"] as? JsonArray) ?: return emptyList()
        val effectiveUuid = instanceUuidOverride ?: currentResolvedInstanceUuid()
        return arr.mapNotNull {
            JsonStepAndSummaryDecoder.decodeWorkspaceInfo(
                element = it,
                originInstanceUuid = effectiveUuid,
                originHostName = originHostName ?: host.hostname,
            )
        }
    }

    public suspend fun getAllCascadeTrajectories(
        instanceUuidOverride: String? = null,
        originHostName: String? = null,
        perCallTimeoutMs: Long? = null,
    ): List<CascadeSummary> {
        val res = callUnaryJson(
            "GetAllCascadeTrajectories",
            instanceUuidOverride = instanceUuidOverride,
            perCallTimeoutMs = perCallTimeoutMs,
        )
        val nowMs = currentTimeMillis()
        val effectiveUuid = instanceUuidOverride ?: currentResolvedInstanceUuid()
        val effectiveHost = originHostName ?: host.hostname

        val (decodedSummaries, _) = JsonStepAndSummaryDecoder.decodeTrajectorySummariesResponse(
            responseObj = res,
            nowEpochMs = nowMs,
            forceCloud = false,
            originInstanceUuid = effectiveUuid,
            originHostName = effectiveHost,
            authoritativeAnnotations = true,
        )
        return decodedSummaries
    }

    @Throws(Throwable::class)
    public suspend fun fetchFederatedWorkspacesAndSummaries(
        skipRelayListRefresh: Boolean = false,
        targetInstanceUuid: String? = null,
        includeLocal: Boolean = true,
        includeCloud: Boolean = true,
        includeJetboxSnapshot: Boolean = true,
        perCallTimeoutMs: Long? = null,
        lightweightPoll: Boolean = false,
    ): FederatedWorkspaceSyncResult = fetchFederatedWorkspacesAndSummariesInternal(
        skipRelayListRefresh = skipRelayListRefresh,
        targetInstanceUuid = targetInstanceUuid,
        includeLocal = includeLocal,
        includeCloud = includeCloud,
        includeJetboxSnapshot = includeJetboxSnapshot,
        perCallTimeoutMs = perCallTimeoutMs,
        lightweightPoll = lightweightPoll,
    )

    private suspend fun fetchFederatedWorkspacesAndSummariesInternal(
        skipRelayListRefresh: Boolean,
        targetInstanceUuid: String?,
        includeLocal: Boolean,
        includeCloud: Boolean,
        includeJetboxSnapshot: Boolean,
        perCallTimeoutMs: Long?,
        lightweightPoll: Boolean,
        prewarmProjectsDeferred: kotlinx.coroutines.Deferred<Pair<List<ProjectWorkspace>, Boolean>?>? = null,
        prewarmSummariesDeferred: kotlinx.coroutines.Deferred<Triple<List<CascadeSummary>, Boolean, Boolean>?>? = null,
        isInitialHandshake: Boolean = false,
        outTrajectorySucceededUuids: MutableSet<String>? = null,
    ): FederatedWorkspaceSyncResult {
        val startMs = currentTimeMillis()
        if (channel == RemoteConnectionChannel.DIRECT_HOST) {
            val (wsOk, workspaces, trajSummaries, jbOutcome) = coroutineScope {
                val wsDeferred = async {
                    try {
                        true to getWorkspaceInfos(originHostName = host.hostname, perCallTimeoutMs = perCallTimeoutMs)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: AntigravityRpcError.Unauthorized) {
                        throw e
                    } catch (_: Throwable) {
                        false to emptyList()
                    }
                }
                val sumDeferred = async {
                    getAllCascadeTrajectories(originHostName = host.hostname, perCallTimeoutMs = perCallTimeoutMs)
                }
                val directJetboxTimeoutMs = minOf(perCallTimeoutMs ?: 4_000L, 4_000L).coerceAtLeast(2_500L)
                val jbDeferred = async {
                    if (includeJetboxSnapshot) {
                        fetchJetboxSummariesSnapshot(
                            cloud = false,
                            instanceUuidOverride = null,
                            originHostName = host.hostname,
                            timeoutMs = directJetboxTimeoutMs,
                        )
                    } else {
                        JetboxSnapshotOutcome(emptyList(), JetboxSnapshotStatus.SKIPPED)
                    }
                }
                val localProjBudgetMs = minOf(perCallTimeoutMs ?: 3_000L, 3_000L).coerceAtLeast(1_000L)
                val localProjDeferred = async {
                    if (!lightweightPoll) {
                        try {
                            withSafeTimeoutOrNull(localProjBudgetMs + 150L) {
                                ensureLocalProjectIndex(
                                    instanceUuidOverride = null,
                                    forceRefresh = false,
                                    perCallTimeoutMs = localProjBudgetMs,
                                    totalBudgetMs = localProjBudgetMs,
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Best-effort authoritative local project metadata refresh.
                        }
                    }
                }
                val (wsSucceeded, wsResult) = wsDeferred.await()
                val sumResult = sumDeferred.await()
                val jbResult = jbDeferred.await()
                localProjDeferred.await()
                DirectHostFetchOutcome(wsSucceeded, wsResult, sumResult, jbResult)
            }
            val mergedDirectSummaries = linkedMapOf<String, CascadeSummary>()
            for (s in trajSummaries + jbOutcome.summaries) {
                mergeSummaryInto(s, mergedDirectSummaries)
            }
            val summaries = mergedDirectSummaries.values.sortedWith(
                compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId }
            )
            val hasAuthoritativeSummaries = isAuthoritativeLocalSummarySync(
                trajSucceeded = true,
                trajIsEmpty = trajSummaries.isEmpty(),
                jbOutcome = jbOutcome,
            )
            outTrajectorySucceededUuids?.add(host.instanceId)
            val elapsedMs = max(1L, currentTimeMillis() - startMs).toInt()
            recordObservedLocalProjects(workspaces = workspaces, summaries = summaries, defaultInstanceUuid = host.instanceId)
            val enrichedWorkspaces = enrichLocalWorkspacesFromCache(
                workspaces = workspaces,
                defaultInstanceUuid = host.instanceId,
                hostNamesByInstanceUuid = mapOf(host.instanceId to host.hostname),
            )
            val enrichedSummaries = enrichLocalSummariesFromCache(summaries, defaultInstanceUuid = host.instanceId)
            return FederatedWorkspaceSyncResult(
                workspaces = enrichedWorkspaces,
                summaries = enrichedSummaries,
                succeededInstanceUuids = listOf(host.instanceId),
                cloudSucceeded = enrichedSummaries.any { it.isCloud },
                latencyMs = elapsedMs,
                authoritativeSummaryInstanceUuids = if (hasAuthoritativeSummaries) listOf(host.instanceId) else emptyList(),
                authoritativeWorkspaceInstanceUuids = if (wsOk) listOf(host.instanceId) else emptyList(),
            )
        }

        val relayInstances = if (!skipRelayListRefresh) {
            try {
                val refreshedRaw = listRelayInstances()
                if (refreshedRaw.isNotEmpty()) {
                    stateMutex.withLock {
                        val filtered = applyHealthCooldownsLocked(
                            refreshedRaw,
                            respectDeadCooldown = targetInstanceUuid == null,
                        )
                        cachedRelayInstances = filtered
                        recordRelayInstanceVersionsLocked(filtered)
                        filtered
                    }
                } else {
                    currentCachedRelayInstances()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (_: Throwable) {
                currentCachedRelayInstances()
            }
        } else {
            currentCachedRelayInstances()
        }

        val preferredUuid = targetInstanceUuid?.takeIf { it.isNotBlank() } ?: currentResolvedInstanceUuid()
        val reachableInstances = stateMutex.withLock {
            val nowMs = currentTimeMillis()
            relayInstances.filter { inst ->
                if (!inst.status.isReachable) return@filter false
                if (targetInstanceUuid != null && inst.uuid == targetInstanceUuid) return@filter true
                if (preferredUuid != null && inst.uuid == preferredUuid) {
                    return@filter !isRelayInstanceInDeadCooldownLocked(inst.uuid, nowMs)
                }
                !isRelayInstanceInDeadCooldownLocked(inst.uuid, nowMs) &&
                    !isRelayInstanceInTimeoutCooldownLocked(inst.uuid, nowMs)
            }.sortedWith(
                compareByDescending<RelayInstanceInfo> { it.uuid == preferredUuid }.thenBy { it.uuid }
            )
        }
        val targets = when {
            !includeLocal -> emptyList()
            targetInstanceUuid != null -> {
                val matched = reachableInstances.filter { it.uuid == targetInstanceUuid }
                if (matched.isNotEmpty()) {
                    matched
                } else {
                    val familySeed = relayInstances.firstOrNull { it.uuid == targetInstanceUuid }?.name
                        ?: stateMutex.withLock { targetInstanceIdentifier }
                    val sameFamily = if (!isWildcardRelayIdentifier(familySeed)) {
                        reachableInstances.firstOrNull { it.sameHostFamily(familySeed) }
                    } else null
                    when {
                        sameFamily != null -> listOf(sameFamily)
                        relayInstances.isEmpty() && targetInstanceUuid.isNotBlank() && !isWildcardRelayIdentifier(targetInstanceUuid) ->
                            listOf(
                                RelayInstanceInfo(
                                    uuid = targetInstanceUuid,
                                    name = host.hostname.ifBlank { targetInstanceUuid },
                                    version = host.version,
                                    status = RelayInstanceStatus.CONNECTED,
                                )
                            )
                        else -> emptyList()
                    }
                }
            }
            else -> reachableInstances
        }

        val mergedWorkspaces = linkedMapOf<String, WorkspaceInfo>()
        val mergedSummaries = linkedMapOf<String, CascadeSummary>()
        val succeededUuids = mutableListOf<String>()
        val authoritativeSummaryUuids = mutableListOf<String>()
        val authoritativeWorkspaceUuids = mutableListOf<String>()
        var firstLocalError: Throwable? = null
        var authError: AntigravityRpcError.Unauthorized? = null

        data class LocalInstanceFetchOutcome(
            val inst: RelayInstanceInfo,
            val wsOk: Boolean,
            val workspaces: List<WorkspaceInfo>,
            val trajResult: Result<List<CascadeSummary>>,
            val jbOutcome: JetboxSnapshotOutcome,
            val wsError: Throwable?,
        )

        val boundedRelayCallTimeoutMs = minOf(perCallTimeoutMs ?: 8_000L, 8_000L)
        val secondaryPeerHandshakeBudgetMs = minOf(boundedRelayCallTimeoutMs, 2_500L)
        val boundedTrajectoriesTimeoutMs = minOf(perCallTimeoutMs ?: 14_000L, 14_000L)
        val isMixedLocalAndCloudSync = includeLocal && includeCloud && targets.isNotEmpty()
        val cloudProjectsBudgetMs = if (isInitialHandshake) {
            minOf(boundedRelayCallTimeoutMs, 3_500L)
        } else if (isMixedLocalAndCloudSync) {
            minOf(perCallTimeoutMs ?: 12_000L, 12_000L)
        } else if (perCallTimeoutMs != null) {
            minOf(28_000L, maxOf(perCallTimeoutMs, 12_000L))
        } else {
            28_000L
        }
        val cloudSummariesBudgetMs = if (isInitialHandshake) {
            minOf(boundedRelayCallTimeoutMs, 4_000L)
        } else if (isMixedLocalAndCloudSync) {
            minOf(perCallTimeoutMs ?: 15_000L, 15_000L)
        } else if (perCallTimeoutMs != null) {
            minOf(45_000L, maxOf(perCallTimeoutMs, 18_000L))
        } else {
            45_000L
        }
        val cloudMaxRetries = when {
            isInitialHandshake -> 0
            isMixedLocalAndCloudSync -> 1
            else -> 3
        }
        val primaryLocalUuid = preferredUuid ?: targets.firstOrNull()?.uuid
        val cachedCloudProjects = stateMutex.withLock { cachedCloudProjectsById.values.toList() }
        val canDirectCloud = !stateMutex.withLock { directOnePlatformCloudUnsupported }
        val (perInstanceResults, cloudProjects, cloudSummariesPair) = coroutineScope {
            val cloudProjectsDeferred = async {
                if (!includeCloud) return@async emptyList()
                if (lightweightPoll && cachedCloudProjects.isNotEmpty()) return@async cachedCloudProjects
                if (prewarmProjectsDeferred != null) {
                    val prewarmed = withSafeTimeoutOrNull(cloudProjectsBudgetMs) {
                        prewarmProjectsDeferred.await()
                    }
                    if (prewarmed != null) {
                        if (prewarmed.second || prewarmed.first.isNotEmpty() || reachableInstances.isEmpty() || !shouldFallbackCloudToDesktopRelay()) {
                            return@async prewarmed.first
                        }
                    } else if (isInitialHandshake) {
                        return@async emptyList()
                    }
                }
                if (reachableInstances.isNotEmpty() || canDirectCloud) {
                    withSafeTimeoutOrNull(cloudProjectsBudgetMs) {
                        fetchCloudProjectsInternalWithStatus(
                            candidateInstances = reachableInstances,
                            allowApiKeyRefresh = true,
                            perCallTimeoutMs = cloudProjectsBudgetMs,
                            maxRetries = cloudMaxRetries,
                        ).first
                    }.orEmpty()
                } else {
                    emptyList()
                }
            }
            val cloudSummariesDeferred = async {
                if (!includeCloud) return@async Triple(emptyList<CascadeSummary>(), false, false)
                if (prewarmSummariesDeferred != null) {
                    val prewarmed = withSafeTimeoutOrNull(cloudSummariesBudgetMs) {
                        prewarmSummariesDeferred.await()
                    }
                    if (prewarmed != null) {
                        if (prewarmed.second || reachableInstances.isEmpty() || !shouldFallbackCloudToDesktopRelay()) {
                            return@async prewarmed
                        }
                    } else if (isInitialHandshake) {
                        return@async Triple(emptyList<CascadeSummary>(), false, false)
                    }
                }
                if (reachableInstances.isNotEmpty() || canDirectCloud) {
                    withSafeTimeoutOrNull(cloudSummariesBudgetMs) {
                        fetchCloudSummariesAcrossInstancesWithStatus(
                            candidates = reachableInstances,
                            includeJetboxSnapshot = includeJetboxSnapshot,
                            lightweightPoll = lightweightPoll,
                            perCallTimeoutMs = cloudSummariesBudgetMs,
                            maxRetries = cloudMaxRetries,
                        )
                    } ?: Triple(emptyList<CascadeSummary>(), false, false)
                } else {
                    Triple(emptyList<CascadeSummary>(), false, false)
                }
            }
            val localDeferreds = targets.map { inst ->
                val isPrimaryTarget = (inst.uuid == primaryLocalUuid) || targets.size <= 1
                val instCallTimeoutMs = if (isInitialHandshake && !isPrimaryTarget) {
                    secondaryPeerHandshakeBudgetMs
                } else {
                    boundedRelayCallTimeoutMs
                }
                val instTrajectoriesTimeoutMs = if (isInitialHandshake && !isPrimaryTarget) {
                    secondaryPeerHandshakeBudgetMs
                } else {
                    boundedTrajectoriesTimeoutMs
                }
                val instJetboxTimeoutMs = minOf(instTrajectoriesTimeoutMs, 5_000L).coerceAtLeast(3_000L)
                val shouldFetchLocalJetbox = includeJetboxSnapshot
                async {
                    val fetchedOutcome = withSafeTimeoutOrNull(maxOf(instCallTimeoutMs, instTrajectoriesTimeoutMs) + 250L) {
                        coroutineScope {
                            val wsDeferred = async {
                                try {
                                    Triple(
                                        true,
                                        getWorkspaceInfos(
                                            instanceUuidOverride = inst.uuid,
                                            originHostName = inst.name,
                                            perCallTimeoutMs = instCallTimeoutMs,
                                        ),
                                        null as Throwable?,
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: AntigravityRpcError.Unauthorized) {
                                    Triple(false, emptyList(), e as Throwable)
                                } catch (e: AntigravityRpcError.HttpError) {
                                    val methodUnsupportedButLive = e.statusCode in setOf(404, 405, 415, 501) &&
                                        !ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
                                    Triple(
                                        methodUnsupportedButLive,
                                        emptyList(),
                                        if (methodUnsupportedButLive) null else e as Throwable,
                                    )
                                } catch (e: Throwable) {
                                    Triple(false, emptyList(), e)
                                }
                            }
                            val trajDeferred = async {
                                try {
                                    Result.success(
                                        getAllCascadeTrajectories(
                                            instanceUuidOverride = inst.uuid,
                                            originHostName = inst.name,
                                            perCallTimeoutMs = instTrajectoriesTimeoutMs,
                                        )
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    Result.failure(e)
                                }
                            }
                            val jbDeferred = async {
                                if (shouldFetchLocalJetbox) {
                                    fetchJetboxSummariesSnapshot(
                                        cloud = false,
                                        instanceUuidOverride = inst.uuid,
                                        originHostName = inst.name,
                                        timeoutMs = instJetboxTimeoutMs,
                                    )
                                } else {
                                    JetboxSnapshotOutcome(emptyList(), JetboxSnapshotStatus.SKIPPED)
                                }
                            }
                            val localProjBudgetMs = if (isInitialHandshake) {
                                minOf(instCallTimeoutMs / 2L, 1_500L).coerceAtLeast(600L)
                            } else {
                                minOf(instCallTimeoutMs, 3_000L).coerceAtLeast(1_000L)
                            }
                            val localProjDeferred = async {
                                if (!lightweightPoll && (!isInitialHandshake || isPrimaryTarget)) {
                                    try {
                                        withSafeTimeoutOrNull(localProjBudgetMs + 150L) {
                                            ensureLocalProjectIndex(
                                                instanceUuidOverride = inst.uuid,
                                                forceRefresh = false,
                                                perCallTimeoutMs = minOf(instCallTimeoutMs, 2_500L),
                                                totalBudgetMs = localProjBudgetMs,
                                            )
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        // Best-effort authoritative local project metadata refresh;
                                        // bounded independently so ReadProject batches never starve or cancel
                                        // GetWorkspaceInfos / GetAllCascadeTrajectories.
                                    }
                                }
                            }
                            val (wsOk, wsList, wsErr) = wsDeferred.await()
                            val trajRes = trajDeferred.await()
                            val jbResult = jbDeferred.await()
                            localProjDeferred.await()
                            LocalInstanceFetchOutcome(inst, wsOk, wsList, trajRes, jbResult, wsErr)
                        }
                    }
                    fetchedOutcome ?: LocalInstanceFetchOutcome(
                        inst = inst,
                        wsOk = false,
                        workspaces = emptyList(),
                        trajResult = Result.failure(
                            AntigravityRpcError.HttpError(504, "ProxyCommand timed out for ${inst.name}")
                        ),
                        jbOutcome = JetboxSnapshotOutcome(emptyList(), JetboxSnapshotStatus.PARTIAL_OR_FAILED),
                        wsError = AntigravityRpcError.HttpError(504, "ProxyCommand timed out for ${inst.name}"),
                    )
                }
            }
            Triple(localDeferreds.awaitAll(), cloudProjectsDeferred.await(), cloudSummariesDeferred.await())
        }
        val (cloudSummaries, cloudSummariesSucceeded, cloudHasMorePages) = cloudSummariesPair

        val definitelyOfflineUuids = mutableSetOf<String>()
        val transientFailedUuids = mutableSetOf<String>()
        val latestAfterFetch = currentCachedRelayInstances()
        for (outcome in perInstanceResults) {
            if (outcome.wsError is AntigravityRpcError.Unauthorized) {
                authError = outcome.wsError
            }
            val trajErr = outcome.trajResult.exceptionOrNull()
            if (trajErr is AntigravityRpcError.Unauthorized) {
                authError = trajErr
            } else if (trajErr != null && firstLocalError == null) {
                firstLocalError = trajErr
            } else if (outcome.wsError != null && firstLocalError == null) {
                firstLocalError = outcome.wsError
            }

            val trajList = outcome.trajResult.getOrNull()
            val jbSummaries = outcome.jbOutcome.summaries
            val hasAuthoritativeSummaries = isAuthoritativeLocalSummarySync(
                trajSucceeded = trajList != null,
                trajIsEmpty = trajList?.isEmpty() == true,
                jbOutcome = outcome.jbOutcome,
            )
            val instOk = outcome.wsOk || trajList != null || jbSummaries.isNotEmpty()
            val originalMarkedOffline = latestAfterFetch.any { it.uuid == outcome.inst.uuid && !it.status.isReachable }
            val activeAfterFailover = if (originalMarkedOffline) {
                currentActiveRelayInstance()?.takeIf { it.status.isReachable && it.uuid != outcome.inst.uuid }
            } else {
                null
            }
            val effectiveInstUuid = activeAfterFailover?.uuid ?: outcome.inst.uuid
            val effectiveInstName = activeAfterFailover?.name ?: outcome.inst.name

            if (instOk) {
                succeededUuids.add(effectiveInstUuid)
                if (trajList != null || hasAuthoritativeSummaries) {
                    outTrajectorySucceededUuids?.add(effectiveInstUuid)
                }
                if (hasAuthoritativeSummaries) {
                    authoritativeSummaryUuids.add(effectiveInstUuid)
                }
                if (outcome.wsOk) {
                    authoritativeWorkspaceUuids.add(effectiveInstUuid)
                }
            } else {
                val isDefinitelyUnregistered = originalMarkedOffline ||
                    (outcome.wsError != null && ProtocolCompatibilityEngine.isInstanceNotRegisteredError(outcome.wsError)) ||
                    (trajErr != null && ProtocolCompatibilityEngine.isInstanceNotRegisteredError(trajErr))
                if (isDefinitelyUnregistered) {
                    definitelyOfflineUuids.add(outcome.inst.uuid)
                } else {
                    transientFailedUuids.add(outcome.inst.uuid)
                }
            }
            for (ws in outcome.workspaces) {
                val remappedWs = if (activeAfterFailover != null && !ws.isCloud) {
                    ws.copy(originInstanceUuid = effectiveInstUuid, originHostName = effectiveInstName)
                } else {
                    ws
                }
                val wsKey = "${if (remappedWs.isCloud) "cloud" else (remappedWs.originInstanceUuid ?: effectiveInstUuid)}|${remappedWs.workspaceUri}"
                if (!mergedWorkspaces.containsKey(wsKey)) {
                    mergedWorkspaces[wsKey] = remappedWs
                }
            }
            for (s in (trajList.orEmpty() + jbSummaries)) {
                val remapped = if (activeAfterFailover != null && !s.isCloud) {
                    s.copy(originInstanceUuid = effectiveInstUuid, originHostName = effectiveInstName)
                } else {
                    s
                }
                mergeSummaryInto(remapped, mergedSummaries)
            }
        }

        if (definitelyOfflineUuids.isNotEmpty()) {
            markRelayInstancesDisconnected(definitelyOfflineUuids)
        }
        for (transientUuid in transientFailedUuids) {
            invalidateRelayInstanceVerification(transientUuid)
        }

        if (includeCloud) {
            val cloudProjById = linkedMapOf<String, ProjectWorkspace>()
            stateMutex.withLock { cloudProjById.putAll(cachedCloudProjectsById) }
            for (cp in cloudProjects) {
                cloudProjById[cp.id] = cp
                val wsKey = "cloud|${cp.workspaceUri}"
                if (!mergedWorkspaces.containsKey(wsKey)) {
                    mergedWorkspaces[wsKey] = WorkspaceInfo(
                        workspaceUri = cp.workspaceUri,
                        displayName = cp.name,
                        activeBranch = cp.activeBranch,
                        isCloud = true,
                        originInstanceUuid = cp.originInstanceUuid,
                        originHostName = "Antigravity",
                    )
                }
            }
            for (rawCloud in cloudSummaries) {
                val enriched = enrichSummaryWithCloudProjects(rawCloud, cloudProjById)
                mergeSummaryInto(enriched, mergedSummaries)
            }
        }

        if (authError != null && succeededUuids.isEmpty() && cloudSummaries.isEmpty() && cloudProjects.isEmpty()) {
            throw authError
        }
        if (targets.isNotEmpty() && succeededUuids.isEmpty() && !cloudSummariesSucceeded && cloudSummaries.isEmpty() && cloudProjects.isEmpty() && firstLocalError != null) {
            throw firstLocalError
        }

        val syncedLocalHostNames = linkedMapOf<String, String>()
        for (outcome in perInstanceResults) {
            if (outcome.wsOk || outcome.trajResult.isSuccess || outcome.jbOutcome.summaries.isNotEmpty()) {
                val originalMarkedOffline = latestAfterFetch.any { it.uuid == outcome.inst.uuid && !it.status.isReachable }
                val activeAfterFailover = if (originalMarkedOffline) {
                    currentActiveRelayInstance()?.takeIf { it.status.isReachable && it.uuid != outcome.inst.uuid }
                } else {
                    null
                }
                val effectiveUuid = activeAfterFailover?.uuid ?: outcome.inst.uuid
                val effectiveName = activeAfterFailover?.name ?: outcome.inst.name
                syncedLocalHostNames[effectiveUuid] = effectiveName
            }
        }
        val sortedSummaries = mergedSummaries.values.sortedWith(
            compareByDescending<CascadeSummary> { it.updatedAtEpochMs }.thenBy { it.cascadeId }
        )
        val rawMergedWorkspaces = mergedWorkspaces.values.toList()
        recordObservedLocalProjects(workspaces = rawMergedWorkspaces, summaries = sortedSummaries)
        val enrichedMergedWorkspaces = enrichLocalWorkspacesFromCache(
            workspaces = rawMergedWorkspaces,
            hostNamesByInstanceUuid = syncedLocalHostNames,
        )
        val enrichedSortedSummaries = enrichLocalSummariesFromCache(sortedSummaries)
        val latestRelaySnapshot = currentCachedRelayInstances().ifEmpty {
            if (definitelyOfflineUuids.isEmpty()) {
                relayInstances
            } else {
                relayInstances.map { inst ->
                    if (inst.uuid in definitelyOfflineUuids) inst.copy(status = RelayInstanceStatus.DISCONNECTED) else inst
                }
            }
        }
        val elapsedMs = max(1L, currentTimeMillis() - startMs).toInt()
        val resolvedCloudSucceeded = includeCloud && (cloudSummariesSucceeded || cloudSummaries.isNotEmpty())
        return FederatedWorkspaceSyncResult(
            workspaces = enrichedMergedWorkspaces,
            summaries = enrichedSortedSummaries,
            cloudProjects = cloudProjects,
            availableRelayInstances = latestRelaySnapshot,
            succeededInstanceUuids = succeededUuids,
            cloudSucceeded = resolvedCloudSucceeded,
            latencyMs = elapsedMs,
            hasMoreCloudPages = resolvedCloudSucceeded && (cloudHasMorePages || hasPendingCloudConversationsPage()),
            authoritativeSummaryInstanceUuids = authoritativeSummaryUuids,
            authoritativeWorkspaceInstanceUuids = authoritativeWorkspaceUuids,
        )
    }

    private fun enrichSummaryWithCloudProjects(
        summary: CascadeSummary,
        cloudProjectsById: Map<String, ProjectWorkspace>,
    ): CascadeSummary {
        val sanitizedCid = AntigravityCloudDetector.nonSentinelCloudProjectId(summary.cloudProjectId)
        val cleanedSummary = if (summary.cloudProjectId != null && sanitizedCid == null) {
            summary.copy(cloudProjectId = null)
        } else {
            summary
        }
        if (!cleanedSummary.isCloud || cloudProjectsById.isEmpty()) return cleanedSummary
        val namedProjects = cloudProjectsById.values.filter { !it.isNoProject }
        if (namedProjects.isEmpty()) return cleanedSummary
        val matched = when {
            !sanitizedCid.isNullOrEmpty() -> cloudProjectsById[sanitizedCid]?.takeIf { !it.isNoProject } ?: namedProjects.firstOrNull { cp ->
                val normTarget = sanitizedCid.removePrefix("projects/").lowercase()
                val cpId = (cp.cloudProjectId ?: cp.id).removePrefix("projects/").lowercase()
                cpId == normTarget || cp.id.removePrefix("projects/").lowercase() == normTarget
            }
            cleanedSummary.workspaceUri.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(cleanedSummary.workspaceUri) -> namedProjects.firstOrNull { cp ->
                cp.workspaceUri.equals(cleanedSummary.workspaceUri, ignoreCase = true) ||
                    (!AntigravityCloudDetector.isNoProjectSlug(cleanedSummary.projectSlug) && cp.name.equals(cleanedSummary.projectSlug, ignoreCase = true))
            }
            else -> null
        } ?: return cleanedSummary
        return cleanedSummary.copy(
            projectSlug = matched.name,
            workspaceUri = matched.workspaceUri,
            branchName = cleanedSummary.branchName.ifBlank { matched.activeBranch },
            cloudProjectId = matched.cloudProjectId ?: matched.id,
        )
    }

    private fun mergeSummaryInto(incoming: CascadeSummary, map: MutableMap<String, CascadeSummary>) {
        var resolvedIncoming = incoming
        var existingKey = incoming.cascadeId
        var existing = map[existingKey]
        if (existing == null && incoming.isCloud) {
            val tail = incoming.cascadeId.substringAfterLast('/')
            if (tail.isNotEmpty()) {
                if ('/' in incoming.cascadeId) {
                    val bareExisting = map[tail]
                    if (bareExisting != null && bareExisting.isCloud) {
                        existing = bareExisting
                        map.remove(tail)
                        existingKey = incoming.cascadeId
                    }
                } else {
                    val qualifiedMatch = map.entries.firstOrNull { (k, v) ->
                        v.isCloud && '/' in k && k.endsWith("/$tail")
                    }
                    if (qualifiedMatch != null) {
                        existing = qualifiedMatch.value
                        existingKey = qualifiedMatch.key
                        resolvedIncoming = incoming.copy(cascadeId = qualifiedMatch.key)
                    }
                }
            }
        }
        if (existing == null) {
            map[existingKey] = resolvedIncoming
            return
        }
        val base = if (resolvedIncoming.stepCount >= existing.stepCount && resolvedIncoming.updatedAtEpochMs >= existing.updatedAtEpochMs) {
            resolvedIncoming
        } else {
            existing
        }
        val resolvedTitle = when {
            existing.hasResolvedTitle && !resolvedIncoming.hasResolvedTitle -> existing.title
            resolvedIncoming.hasResolvedTitle && !existing.hasResolvedTitle -> resolvedIncoming.title
            else -> base.title
        }
        val resolvedHasTitle = existing.hasResolvedTitle || resolvedIncoming.hasResolvedTitle
        val resolvedPinned = when {
            resolvedIncoming.hasAuthoritativeAnnotations && !existing.hasAuthoritativeAnnotations -> resolvedIncoming.isPinned
            existing.hasAuthoritativeAnnotations && !resolvedIncoming.hasAuthoritativeAnnotations -> existing.isPinned
            resolvedIncoming.hasAuthoritativeAnnotations && existing.hasAuthoritativeAnnotations -> base.isPinned
            else -> existing.isPinned || resolvedIncoming.isPinned
        }
        val resolvedArchived = when {
            resolvedIncoming.hasAuthoritativeAnnotations && !existing.hasAuthoritativeAnnotations -> resolvedIncoming.isArchived
            existing.hasAuthoritativeAnnotations && !resolvedIncoming.hasAuthoritativeAnnotations -> existing.isArchived
            resolvedIncoming.hasAuthoritativeAnnotations && existing.hasAuthoritativeAnnotations -> base.isArchived
            else -> existing.isArchived || resolvedIncoming.isArchived
        }
        val resolvedPermissionPreset = when {
            resolvedIncoming.hasAuthoritativeAnnotations && !existing.hasAuthoritativeAnnotations -> resolvedIncoming.permissionPreset
            existing.hasAuthoritativeAnnotations && !resolvedIncoming.hasAuthoritativeAnnotations -> existing.permissionPreset
            resolvedIncoming.hasAuthoritativeAnnotations && existing.hasAuthoritativeAnnotations -> base.permissionPreset
            else -> resolvedIncoming.permissionPreset ?: existing.permissionPreset
        }
        val incomingHasNamedProj = !AntigravityCloudDetector.isNoProjectSlug(resolvedIncoming.projectSlug)
        val existingHasNamedProj = !AntigravityCloudDetector.isNoProjectSlug(existing.projectSlug)
        val resolvedProjectSlug = when {
            incomingHasNamedProj -> resolvedIncoming.projectSlug
            existingHasNamedProj -> existing.projectSlug
            else -> AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        }
        val resolvedWorkspaceUri = when {
            incomingHasNamedProj && resolvedIncoming.workspaceUri.isNotBlank() -> resolvedIncoming.workspaceUri
            existingHasNamedProj && existing.workspaceUri.isNotBlank() -> existing.workspaceUri
            else -> resolvedIncoming.workspaceUri.ifBlank { existing.workspaceUri }
        }
        val resolvedCloudProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(resolvedIncoming.cloudProjectId)
            ?: AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId)
        map[existingKey] = base.copy(
            cascadeId = existingKey,
            title = resolvedTitle,
            hasResolvedTitle = resolvedHasTitle,
            projectSlug = resolvedProjectSlug,
            workspaceUri = resolvedWorkspaceUri,
            stepCount = maxOf(existing.stepCount, resolvedIncoming.stepCount),
            totalSteps = maxOf(existing.totalSteps, resolvedIncoming.totalSteps),
            updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, resolvedIncoming.updatedAtEpochMs),
            isPinned = resolvedPinned,
            isArchived = resolvedArchived,
            isCloud = existing.isCloud || resolvedIncoming.isCloud,
            cloudProjectId = resolvedCloudProjectId,
            localProjectId = resolvedIncoming.localProjectId ?: existing.localProjectId,
            permissionPreset = resolvedPermissionPreset,
            hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || resolvedIncoming.hasAuthoritativeAnnotations,
        )
    }

    private enum class JetboxSnapshotStatus {
        COMPLETE,
        METHOD_UNSUPPORTED,
        PARTIAL_OR_FAILED,
        SKIPPED,
    }

    private data class JetboxSnapshotOutcome(
        val summaries: List<CascadeSummary>,
        val status: JetboxSnapshotStatus,
    )

    private data class DirectHostFetchOutcome(
        val wsOk: Boolean,
        val workspaces: List<WorkspaceInfo>,
        val trajSummaries: List<CascadeSummary>,
        val jbOutcome: JetboxSnapshotOutcome,
    )

    private sealed class JetboxFrameSignal {
        class Batch(val summaries: List<CascadeSummary>) : JetboxFrameSignal()
        object Completed : JetboxFrameSignal()
        class Failed(val error: Throwable) : JetboxFrameSignal()
    }

    private fun isAuthoritativeLocalSummarySync(
        trajSucceeded: Boolean,
        trajIsEmpty: Boolean,
        jbOutcome: JetboxSnapshotOutcome,
    ): Boolean = when (jbOutcome.status) {
        JetboxSnapshotStatus.COMPLETE ->
            jbOutcome.summaries.isNotEmpty() || (trajSucceeded && trajIsEmpty)
        JetboxSnapshotStatus.METHOD_UNSUPPORTED ->
            trajSucceeded
        JetboxSnapshotStatus.PARTIAL_OR_FAILED,
        JetboxSnapshotStatus.SKIPPED ->
            false
    }

    private suspend fun fetchJetboxSummariesSnapshot(
        cloud: Boolean,
        instanceUuidOverride: String? = null,
        originHostName: String? = null,
        timeoutMs: Long = 4_000L,
    ): JetboxSnapshotOutcome {
        val collected = linkedMapOf<String, CascadeSummary>()
        val body = if (cloud) {
            buildJsonObject { put("backend", "BACKEND_TYPE_REMOTE_AICODE") }
        } else {
            JsonObject(emptyMap())
        }
        val effectiveUuid = instanceUuidOverride ?: currentResolvedInstanceUuid()
        val effectiveHost = if (cloud) "Antigravity" else (originHostName ?: host.hostname)
        val fullChunkSettleMs = 800L
        val tailChunkSettleMs = 150L
        val deadlineMs = currentTimeMillis() + max(500L, timeoutMs)
        var status = JetboxSnapshotStatus.PARTIAL_OR_FAILED

        coroutineScope {
            val frames = Channel<JetboxFrameSignal>(Channel.UNLIMITED)
            val collectorJob = launch {
                try {
                    subscribeEnvelopeStream(
                        method = "JetboxSubscribeToSummaries",
                        body = body,
                        instanceUuidOverride = instanceUuidOverride,
                        allowCrossHostFailover = cloud,
                    ).collect { jsonObj ->
                        val event = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
                            obj = jsonObj,
                            forceCloud = cloud,
                            originInstanceUuid = effectiveUuid,
                            originHostName = effectiveHost,
                        )
                        if (event.summaries.isNotEmpty()) {
                            frames.trySend(JetboxFrameSignal.Batch(event.summaries))
                        }
                    }
                    frames.trySend(JetboxFrameSignal.Completed)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    frames.trySend(JetboxFrameSignal.Failed(e))
                } finally {
                    frames.close()
                }
            }
            try {
                var receivedAny = false
                var lastChunkSize = 0
                var tailSettleDeadlineMs: Long? = null
                while (true) {
                    val nowMs = currentTimeMillis()
                    val remainingMs = deadlineMs - nowMs
                    if (remainingMs <= 0L) {
                        status = if (receivedAny && lastChunkSize < 100) {
                            JetboxSnapshotStatus.COMPLETE
                        } else {
                            JetboxSnapshotStatus.PARTIAL_OR_FAILED
                        }
                        break
                    }
                    val waitMs: Long
                    val idleBounded: Boolean
                    if (!receivedAny) {
                        waitMs = remainingMs
                        idleBounded = false
                    } else if (tailSettleDeadlineMs != null) {
                        val tailRemaining = tailSettleDeadlineMs - nowMs
                        if (tailRemaining <= 0L) {
                            status = JetboxSnapshotStatus.COMPLETE
                            break
                        }
                        waitMs = minOf(remainingMs, tailRemaining)
                        idleBounded = tailRemaining <= remainingMs
                    } else {
                        waitMs = minOf(remainingMs, fullChunkSettleMs)
                        idleBounded = fullChunkSettleMs <= remainingMs
                    }
                    val received = withSafeTimeoutOrNull(waitMs) {
                        frames.receiveCatching()
                    }
                    if (received == null) {
                        status = if (receivedAny && (idleBounded || lastChunkSize < 100)) {
                            JetboxSnapshotStatus.COMPLETE
                        } else {
                            JetboxSnapshotStatus.PARTIAL_OR_FAILED
                        }
                        break
                    }
                    val signal = received.getOrNull()
                    if (signal == null) {
                        status = JetboxSnapshotStatus.COMPLETE
                        break
                    }
                    when (signal) {
                        is JetboxFrameSignal.Batch -> {
                            for (s in signal.summaries) {
                                mergeSummaryInto(s, collected)
                            }
                            receivedAny = true
                            lastChunkSize = signal.summaries.size
                            if (signal.summaries.size >= 100) {
                                tailSettleDeadlineMs = null
                            } else if (tailSettleDeadlineMs == null) {
                                tailSettleDeadlineMs = currentTimeMillis() + tailChunkSettleMs
                            }
                        }
                        JetboxFrameSignal.Completed -> {
                            status = JetboxSnapshotStatus.COMPLETE
                            break
                        }
                        is JetboxFrameSignal.Failed -> {
                            val err = signal.error
                            val isUnsupported = err is AntigravityRpcError.HttpError &&
                                (err.statusCode in setOf(404, 405, 415, 501) ||
                                    ProtocolCompatibilityEngine.isMethodUnimplementedResponse(err.statusCode, err.body)) &&
                                !ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err)
                            status = if (isUnsupported && !receivedAny) {
                                JetboxSnapshotStatus.METHOD_UNSUPPORTED
                            } else {
                                JetboxSnapshotStatus.PARTIAL_OR_FAILED
                            }
                            break
                        }
                    }
                }
            } finally {
                collectorJob.cancel()
                frames.close()
            }
        }
        return JetboxSnapshotOutcome(
            summaries = collected.values.toList(),
            status = status,
        )
    }

    private class SnapshotCompleteSignal : Exception()
    private class SnapshotSettleCancel : CancellationException("stream snapshot settled")
    private class TailOvershootRetrySignal : Exception()

    private suspend fun getAllCascadeTrajectoriesCloud(instanceUuidOverride: String?): List<CascadeSummary> {
        val candidatePayloads = listOf(
            buildJsonObject { put("backend", "BACKEND_TYPE_REMOTE_AICODE") },
            buildJsonObject { put("backendType", "BACKEND_TYPE_REMOTE_AICODE") },
        )
        var res: JsonObject? = null
        for ((idx, payload) in candidatePayloads.withIndex()) {
            try {
                res = callUnaryJson(
                    method = "GetAllCascadeTrajectories",
                    body = payload,
                    instanceUuidOverride = instanceUuidOverride,
                    allowCrossHostFailover = true,
                    allowStripUnknownFields = false,
                )
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityRpcError.HttpError) {
                val unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)
                if (idx == 0 && (unknownField.equals("backend", ignoreCase = true) || e.statusCode == 400)) {
                    continue
                }
                return emptyList()
            } catch (_: Throwable) {
                return emptyList()
            }
        }
        val responseObj = res ?: return emptyList()
        val nowMs = currentTimeMillis()
        val (decodedSummaries, _) = JsonStepAndSummaryDecoder.decodeTrajectorySummariesResponse(
            responseObj = responseObj,
            nowEpochMs = nowMs,
            forceCloud = true,
            originInstanceUuid = instanceUuidOverride,
            originHostName = "Antigravity",
            authoritativeAnnotations = true,
        )
        return decodedSummaries
    }

    @Throws(Throwable::class)
    public suspend fun hasPendingCloudConversationsPage(): Boolean =
        stateMutex.withLock { !pendingCloudNextPageToken.isNullOrEmpty() }

    /**
     * Asynchronously backfills the next page of Cloud conversations (`boq-jetski` `backfillWalk`)
     * without blocking initial handshake or foreground pull-to-refresh.
     */
    @Throws(Throwable::class)
    public suspend fun fetchNextCloudConversationsPageIfAvailable(pageSize: Int = 100): List<CascadeSummary> {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return emptyList()
        val (token, cloudProjectsSnapshot) = stateMutex.withLock {
            if (directOnePlatformCloudUnsupported || pendingCloudNextPageToken.isNullOrEmpty()) {
                return@withLock null to emptyMap()
            }
            val tok = pendingCloudNextPageToken
            pendingCloudNextPageToken = null
            tok to cachedCloudProjectsById.toMap()
        }
        if (token.isNullOrEmpty()) return emptyList()
        val reqBody = ProtobufStepCodec.encodeListConversationsRequest(
            pageSize = pageSize,
            pageToken = token,
        )
        return try {
            when (
                val res = callDirectOnePlatformUnary(
                    rpcMethod = "ListConversations",
                    requestBody = reqBody,
                    perCallTimeoutMs = 12_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    val (summaries, nextTok) = ProtobufStepCodec.decodeListConversationsResponse(
                        data = res.payload,
                        cloudProjectsById = cloudProjectsSnapshot,
                    )
                    val combined = linkedMapOf<String, CascadeSummary>()
                    for (s in summaries) {
                        recordQualifiedCloudConversationId(s.cascadeId)
                        mergeSummaryInto(enrichSummaryWithCloudProjects(s, cloudProjectsSnapshot), combined)
                    }
                    stateMutex.withLock {
                        pendingCloudNextPageToken = nextTok.takeIf { it.isNotEmpty() }
                    }
                    combined.values.toList()
                }
                else -> emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun fetchCloudSummariesAcrossInstancesWithStatus(
        candidates: List<RelayInstanceInfo>,
        includeJetboxSnapshot: Boolean = true,
        lightweightPoll: Boolean = false,
        allowApiKeyRefresh: Boolean = true,
        perCallTimeoutMs: Long = 20_000L,
        maxRetries: Int = 3,
    ): Triple<List<CascadeSummary>, Boolean, Boolean> {
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            val startMs = currentTimeMillis()
            val cloudProjectsSnapshot = stateMutex.withLock { cachedCloudProjectsById.toMap() }
            val combined = linkedMapOf<String, CascadeSummary>()
            val pageSize = if (lightweightPoll) 20 else 50
            var succeededDirect = false
            var fallbackReason = ""
            var hasMorePages = false

            val reqBody = ProtobufStepCodec.encodeListConversationsRequest(
                pageSize = pageSize,
                pageToken = null,
            )
            try {
                when (
                    val res = callDirectOnePlatformUnary(
                        rpcMethod = "ListConversations",
                        requestBody = reqBody,
                        perCallTimeoutMs = perCallTimeoutMs,
                        maxRetries = maxRetries,
                        allowApiKeyRefresh = allowApiKeyRefresh,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        val (summaries, token) = ProtobufStepCodec.decodeListConversationsResponse(
                            data = res.payload,
                            cloudProjectsById = cloudProjectsSnapshot,
                        )
                        succeededDirect = true
                        hasMorePages = token.isNotEmpty()
                        if (!lightweightPoll) {
                            stateMutex.withLock {
                                pendingCloudNextPageToken = token.takeIf { it.isNotEmpty() }
                            }
                        }
                        for (s in summaries) {
                            recordQualifiedCloudConversationId(s.cascadeId, fromDirectCloud = true)
                            mergeSummaryInto(s, combined)
                        }
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> {
                        fallbackReason = res.detail
                    }
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        fallbackReason = res.reason
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fallbackReason = (e.message ?: e::class.simpleName ?: "error").take(80)
            }

            if (succeededDirect) {
                logStepSyncDiag("CloudList(directCloud) OK count=${combined.size} pages=1 more=$hasMorePages t=${currentTimeMillis() - startMs}ms")
                return Triple(combined.values.toList(), true, hasMorePages)
            } else if (fallbackReason.isNotEmpty()) {
                logStepSyncDiag("CloudList(directCloud) failed reason=$fallbackReason t=${currentTimeMillis() - startMs}ms")
            }
        }

        if (!shouldFallbackCloudToDesktopRelay()) {
            return Triple(emptyList(), false, false)
        }

        for (inst in candidates) {
            val (unaryCloud, jbCloud) = coroutineScope {
                val u = async { getAllCascadeTrajectoriesCloud(inst.uuid) }
                val j = async {
                    if (includeJetboxSnapshot) {
                        fetchJetboxSummariesSnapshot(
                            cloud = true,
                            instanceUuidOverride = inst.uuid,
                            originHostName = "Antigravity",
                            timeoutMs = 3_500L,
                        ).summaries
                    } else {
                        emptyList()
                    }
                }
                u.await() to j.await()
            }
            val combined = linkedMapOf<String, CascadeSummary>()
            for (s in unaryCloud + jbCloud) {
                recordQualifiedCloudConversationId(s.cascadeId, fromDirectCloud = false)
                mergeSummaryInto(s, combined)
            }
            if (combined.isNotEmpty()) {
                return Triple(combined.values.toList(), true, false)
            }
        }
        return Triple(emptyList(), false, false)
    }

    // MARK: - Trajectory Steps (Binary-First + Adaptive JSON Ceiling)

    private fun isRemoteCloudCascade(cascadeId: String, isCloud: Boolean): Boolean =
        isCloud || AntigravityCloudDetector.isCloudWorkspaceUri("", cascadeId = cascadeId)

    private suspend fun orderedCloudBackendFields(
        method: String,
        targetUuid: String?,
    ): List<CloudTrajectoryBackendField> {
        val (preferred, stripped) = stateMutex.withLock {
            val hostKey = hostCapabilityKey(targetUuid)
            val pref = preferredCloudBackendFieldByHostAndMethod["$hostKey|$method"]
            val strippedFields = capabilityProfilesByHost[hostKey]?.strippedFieldsByMethod?.get(method).orEmpty()
            pref to strippedFields
        }
        val base = listOf(
            CloudTrajectoryBackendField.BACKEND,
            CloudTrajectoryBackendField.BACKEND_TYPE,
            CloudTrajectoryBackendField.NONE,
        )
        val ordered = if (preferred != null) {
            listOf(preferred) + base.filter { it != preferred }
        } else {
            base
        }
        val filtered = ordered.filter { field -> field.jsonKey == null || field.jsonKey !in stripped }
        return filtered.ifEmpty { listOf(CloudTrajectoryBackendField.NONE) }
    }

    private suspend fun recordPreferredCloudBackendField(
        method: String,
        targetUuid: String?,
        field: CloudTrajectoryBackendField,
    ) {
        stateMutex.withLock {
            val hostKey = hostCapabilityKey(targetUuid)
            preferredCloudBackendFieldByHostAndMethod["$hostKey|$method"] = field
        }
    }

    /**
     * Returns a previously verified Cloud backend routing field (`backend` or `backendType`) for
     * `SendUserCascadeMessage` on the target host — reusing either a prior `SendUserCascadeMessage`
     * negotiation or the `StartCascade` field that just minted the Cloud conversation on that host.
     */
    private suspend fun preferredLearnedCloudSendField(targetUuid: String?): CloudTrajectoryBackendField? =
        stateMutex.withLock {
            val hostKey = hostCapabilityKey(targetUuid)
            val stripped = capabilityProfilesByHost[hostKey]?.strippedFieldsByMethod?.get("SendUserCascadeMessage").orEmpty()
            val candidate = preferredCloudBackendFieldByHostAndMethod["$hostKey|SendUserCascadeMessage"]
                ?: preferredCloudBackendFieldByHostAndMethod["$hostKey|StartCascade"]
            val key = candidate?.jsonKey
            if (candidate != null && key != null && key !in stripped) candidate else null
        }

    private fun buildTrajectoryRequestBody(
        cascadeId: String,
        cloudField: CloudTrajectoryBackendField?,
        stepOffset: Int = 0,
    ): JsonObject = buildJsonObject {
        put("cascadeId", cascadeId)
        if (stepOffset > 0) put("stepOffset", stepOffset)
        cloudField?.jsonKey?.let { put(it, "BACKEND_TYPE_REMOTE_AICODE") }
    }

    public suspend fun loadTrajectory(
        cascadeId: String,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        perCallTimeoutMs: Long = 8_000L,
    ) {
        val isRemoteCloud = isRemoteCloudCascade(cascadeId, isCloud)
        if (!isRemoteCloud) {
            callUnaryJson(
                method = "LoadTrajectory",
                body = buildJsonObject { put("cascadeId", cascadeId) },
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = false,
                perCallTimeoutMs = perCallTimeoutMs,
            )
            return
        }
        val candidates = orderedCloudBackendFields("LoadTrajectory", instanceUuidOverride)
        var lastError: Throwable? = null
        for (variant in candidates) {
            try {
                callUnaryJson(
                    method = "LoadTrajectory",
                    body = buildTrajectoryRequestBody(cascadeId, variant),
                    instanceUuidOverride = instanceUuidOverride,
                    allowCrossHostFailover = true,
                    allowStripUnknownFields = false,
                    perCallTimeoutMs = perCallTimeoutMs,
                )
                recordPreferredCloudBackendField("LoadTrajectory", instanceUuidOverride, variant)
                return
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityRpcError.HttpError) {
                lastError = e
                val unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)
                if (unknownField != null) {
                    mutateCapabilityProfile(instanceUuidOverride) { p ->
                        p.recordStrippedField(unknownField, forMethod = "LoadTrajectory")
                    }
                }
                val retryNextVariant = e.statusCode == 400 ||
                    unknownField != null ||
                    ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(e.statusCode, e.body)
                if (!retryNextVariant) throw e
            } catch (e: Throwable) {
                lastError = e
                throw e
            }
        }
        lastError?.let { throw it }
    }

    public suspend fun fetchTrajectoryStepsJson(
        cascadeId: String,
        startIndex: Int = 0,
        endIndex: Int = 0,
        instanceUuidOverride: String? = null,
    ): List<CascadeStep> {
        val isRemoteCloud = isRemoteCloudCascade(cascadeId, isCloud = false)
        val cloudField = if (isRemoteCloud) {
            orderedCloudBackendFields("GetCascadeTrajectorySteps", instanceUuidOverride).first()
        } else {
            null
        }
        val body = buildTrajectoryRequestBody(cascadeId, cloudField, stepOffset = startIndex)
        val res = try {
            callUnaryJson(
                method = "GetCascadeTrajectorySteps",
                body = body,
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = isRemoteCloud,
            )
        } catch (e: AntigravityRpcError.Unauthorized) {
            throw e
        } catch (e: Throwable) {
            if (isJsonPayloadLimitError(e) && !isBinaryProtobufStepsUnsupported(instanceUuidOverride)) {
                val protoSteps = fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = startIndex,
                    endIndex = endIndex,
                    instanceUuidOverride = instanceUuidOverride,
                    allowCrossHostFailover = isRemoteCloud,
                )
                if (protoSteps.isNotEmpty()) {
                    val observed = if (endIndex > 0) minOf(endIndex, protoSteps.size) else protoSteps.size
                    recordLearnedJsonStepCeiling(observed, instanceUuidOverride)
                }
                return protoSteps
            }
            throw e
        }

        val rawSteps = res["steps"] as? JsonArray
        val ceiling = extractJsonTruncationCeiling(
            response = res,
            fallbackStepCount = max(rawSteps?.size ?: 0, endIndex),
        )
        if (ceiling != null) {
            recordLearnedJsonStepCeiling(ceiling, instanceUuidOverride)
            if (!isBinaryProtobufStepsUnsupported(instanceUuidOverride)) {
                return fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = startIndex,
                    endIndex = max(endIndex, ceiling),
                    instanceUuidOverride = instanceUuidOverride,
                    allowCrossHostFailover = isRemoteCloud,
                )
            }
        }
        val stepsArray = rawSteps ?: return emptyList()
        return stepsArray.mapIndexedNotNull { idx, item ->
            JsonStepAndSummaryDecoder.decodeJsonStep(item, cascadeId, startIndex + idx)
        }
    }

    private fun extractProxyProtobufError(
        unwrapped: ByteArray,
        respHeaders: Map<String, String>,
        method: String,
    ): AntigravityRpcError? {
        val innerStatus = (respHeaders[":status"] ?: respHeaders["x-http-status"] ?: respHeaders["status"])
            ?.trim()
            ?.toIntOrNull()
        val innerContentType = respHeaders["content-type"]?.lowercase().orEmpty()
        val firstNonWs = unwrapped.firstOrNull { b ->
            val c = b.toInt() and 0xFF
            c != ' '.code && c != '\t'.code && c != '\r'.code && c != '\n'.code
        }?.toInt()?.and(0xFF)

        if (firstNonWs == '{'.code || innerContentType.contains("application/json")) {
            val text = runCatching { unwrapped.decodeToString() }.getOrDefault("").trim()
            val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            if (obj != null && obj["steps"] == null) {
                val code = (obj["code"] as? JsonPrimitive)?.contentOrNull?.trim()
                val message = (obj["message"] as? JsonPrimitive)?.contentOrNull?.trim()
                if (!code.isNullOrEmpty() && (message != null || obj.size <= 3)) {
                    val combined = if (!message.isNullOrEmpty()) "$code: $message" else code
                    val lowerCode = code.lowercase()
                    val lowerCombined = combined.lowercase()
                    return when {
                        lowerCode == "unauthenticated" || lowerCode == "permission_denied" ->
                            AntigravityRpcError.Unauthorized("ProxyCommand/$method: $combined")
                        lowerCode == "unimplemented" || ProtocolCompatibilityEngine.isMethodUnimplementedResponse(400, combined) ->
                            AntigravityRpcError.HttpError(501, combined)
                        lowerCode == "not_found" ->
                            AntigravityRpcError.HttpError(404, combined)
                        lowerCode == "resource_exhausted" ->
                            AntigravityRpcError.HttpError(413, combined)
                        lowerCombined.contains("unsupported media") ||
                            lowerCombined.contains("application/proto") ||
                            lowerCombined.contains("content-type") ->
                            AntigravityRpcError.HttpError(415, combined)
                        else ->
                            AntigravityRpcError.HttpError(innerStatus?.takeIf { it >= 400 } ?: 400, combined)
                    }
                }
            }
        }

        if (innerStatus != null && innerStatus !in 200..299) {
            val text = runCatching { unwrapped.decodeToString() }.getOrDefault("").trim()
            if (innerStatus == 401 || innerStatus == 403) {
                return AntigravityRpcError.Unauthorized("HTTP $innerStatus [$method]: $text")
            }
            return AntigravityRpcError.HttpError(innerStatus, text.ifBlank { "Binary step fetch failed (HTTP $innerStatus)" })
        }

        if (innerContentType.startsWith("text/") && unwrapped.isNotEmpty()) {
            val text = runCatching { unwrapped.decodeToString() }.getOrDefault("").trim()
            val lower = text.lowercase()
            if (lower.contains("unsupported media") || lower.contains("application/proto")) {
                return AntigravityRpcError.HttpError(415, text)
            }
            if (ProtocolCompatibilityEngine.isMethodUnimplementedResponse(400, text)) {
                return AntigravityRpcError.HttpError(501, text)
            }
            if (ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(404, text)) {
                return AntigravityRpcError.HttpError(404, text)
            }
        }
        return null
    }

    public suspend fun fetchTrajectoryStepsProtobuf(
        cascadeId: String,
        startIndex: Int = 0,
        endIndex: Int = 0,
        instanceUuidOverride: String? = null,
        allowCrossHostFailover: Boolean = false,
        allowNonCriticalRepair: Boolean = true,
        repairUnknownSteps: Boolean = true,
        onDecodedBeforeRepair: (suspend (List<CascadeStep>) -> Unit)? = null,
    ): List<CascadeStep> {
        val reqBytes = ProtobufStepCodec.encodeGetStepsRequest(cascadeId, startIndex, endIndex)
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val (rawBytes, respHeaders) = callCloudRelayProxyCommand(
                method = "GetCascadeTrajectorySteps",
                payload = reqBytes,
                contentType = "application/proto",
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = allowCrossHostFailover,
            )
            val unwrapped = unwrapConnectFramedPayloadIfNeeded(rawBytes)
            extractProxyProtobufError(unwrapped, respHeaders, "GetCascadeTrajectorySteps")?.let { throw it }
            val decoded = ProtobufStepCodec.decodeStepsResponse(unwrapped, cascadeId, startingIndex = startIndex)
            if (!repairUnknownSteps) {
                if (decoded.isEmpty()) return decoded
                val hostKey = stateMutex.withLock { hostCapabilityKey(instanceUuidOverride) }
                val locallyRepaired = decoded.toMutableList()
                applyLearnedWireStepTypesLocally(locallyRepaired, hostKey)
                return locallyRepaired
            }
            if (decoded.isNotEmpty() && onDecodedBeforeRepair != null && hasStepsNeedingWireRepair(decoded, allowNonCriticalRepair)) {
                onDecodedBeforeRepair(decoded)
            }
            return repairUnrecognizedWireStepsIfNeeded(
                steps = decoded,
                cascadeId = cascadeId,
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = allowCrossHostFailover,
                allowNonCriticalRepair = allowNonCriticalRepair,
            )
        }

        val url = "$endpointBaseUrl$SERVICE_PREFIX/GetCascadeTrajectorySteps"
        val response = httpClient.post(url) {
            header("Accept", "application/proto")
            header("Connect-Protocol-Version", "1")
            csrfToken?.takeIf { it.isNotEmpty() }?.let { header("x-codeium-csrf-token", it) }
            sessionCookie?.takeIf { it.isNotEmpty() }?.let { header("Cookie", it) }
            setBody(ByteArrayContent(reqBytes, ContentType.parse("application/proto")))
        }
        val data = response.bodyAsBytes()
        val code = response.status.value
        if (code == 401 || code == 403) throw AntigravityRpcError.Unauthorized("HTTP $code [GetCascadeTrajectorySteps]")
        if (code !in 200..299) {
            val bodyText = runCatching { data.decodeToString() }.getOrDefault("")
            throw AntigravityRpcError.HttpError(code, bodyText.ifBlank { "Binary step fetch failed" })
        }
        val unwrapped = unwrapConnectFramedPayloadIfNeeded(data)
        val decoded = ProtobufStepCodec.decodeStepsResponse(unwrapped, cascadeId, startingIndex = startIndex)
        if (!repairUnknownSteps) {
            if (decoded.isEmpty()) return decoded
            val hostKey = stateMutex.withLock { hostCapabilityKey(instanceUuidOverride) }
            val locallyRepaired = decoded.toMutableList()
            applyLearnedWireStepTypesLocally(locallyRepaired, hostKey)
            return locallyRepaired
        }
        if (decoded.isNotEmpty() && onDecodedBeforeRepair != null && hasStepsNeedingWireRepair(decoded, allowNonCriticalRepair)) {
            onDecodedBeforeRepair(decoded)
        }
        return repairUnrecognizedWireStepsIfNeeded(
            steps = decoded,
            cascadeId = cascadeId,
            instanceUuidOverride = instanceUuidOverride,
            allowCrossHostFailover = allowCrossHostFailover,
            allowNonCriticalRepair = allowNonCriticalRepair,
        )
    }

    private fun needsCodeActionWireRepair(step: CascadeStep): Boolean {
        if (step.type != CortexStepType.CODE_ACTION) return false
        val ca = step.codeAction ?: return false
        if (!ca.hasResolvedFilePath) return true
        return ca.diffPreviewLines.isEmpty() &&
            ca.fileContent.isNullOrEmpty() &&
            ca.additions == 0 &&
            ca.deletions == 0
    }

    private fun needsInteractionWireRepair(step: CascadeStep): Boolean {
        if (step.status != CortexStepStatus.WAITING && step.status != CortexStepStatus.BLOCKED) return false
        val req = step.requestedInteraction ?: return true
        if (req.isUnrecognizedWireMember) return true
        if (req.kind == RequestedInteraction.MemberKind.RUN_COMMAND) {
            val cmd = req.runCommand?.proposedCommandLine?.trim().orEmpty()
                .ifEmpty { step.runCommand?.proposedCommandLine?.trim().orEmpty() }
                .ifEmpty { step.runCommand?.commandLine?.trim().orEmpty() }
            if (cmd.isEmpty() || cmd == "/workspace") return true
        }
        if (req.kind == RequestedInteraction.MemberKind.PERMISSION) {
            val target = req.permission?.target?.trim().orEmpty()
            if (target.isEmpty() || target == "*") return true
        }
        return false
    }

    private fun hasStepsNeedingWireRepair(
        steps: List<CascadeStep>,
        allowNonCriticalRepair: Boolean,
    ): Boolean {
        val totalStepCount = steps.size
        for (idx in steps.indices) {
            val step = steps[idx]
            val needsInteractionRepair = needsInteractionWireRepair(step)
            val needsErrorRepair =
                step.type == CortexStepType.ERROR_MESSAGE && step.errorMessage?.message.isNullOrBlank()
            val tailSpan = totalStepCount - idx
            val needsStepTypeRepair =
                allowNonCriticalRepair &&
                    tailSpan <= 24 &&
                    step.type == CortexStepType.UNSPECIFIED &&
                    !step.rawTypeName.isNullOrBlank()
            val needsCodeActionRepair =
                allowNonCriticalRepair &&
                    tailSpan <= 24 &&
                    needsCodeActionWireRepair(step)
            if (needsInteractionRepair ||
                (needsErrorRepair && (allowNonCriticalRepair || tailSpan <= 16)) ||
                needsStepTypeRepair ||
                needsCodeActionRepair
            ) {
                return true
            }
        }
        return false
    }

    private fun isHousekeepingStepType(type: CortexStepType): Boolean = when (type) {
        CortexStepType.CHECKPOINT,
        CortexStepType.EPHEMERAL_MESSAGE,
        CortexStepType.CONVERSATION_HISTORY,
        CortexStepType.CODE_ACKNOWLEDGEMENT,
        CortexStepType.COMMAND_STATUS,
        CortexStepType.KNOWLEDGE_ARTIFACTS,
        -> true
        else -> false
    }

    private fun isHousekeepingRawTypeName(rawTypeName: String?): Boolean =
        CascadeStep.isInternalHousekeepingRawTypeName(rawTypeName)

    private fun mergeRepairedStep(current: CascadeStep, matched: CascadeStep): CascadeStep {
        var updated = current
        if (current.type == CortexStepType.UNSPECIFIED && !current.rawTypeName.isNullOrBlank()) {
            if (matched.type != CortexStepType.UNSPECIFIED ||
                matched.plannerResponse != null ||
                matched.errorMessage != null ||
                matched.requestedInteraction != null ||
                !matched.fallbackSummary.isNullOrBlank() ||
                (!matched.rawTypeName.isNullOrBlank() && matched.rawTypeName != current.rawTypeName)
            ) {
                updated = if (matched.fallbackSummary.isNullOrBlank() && !current.fallbackSummary.isNullOrBlank()) {
                    matched.copy(fallbackSummary = current.fallbackSummary)
                } else {
                    matched
                }
            }
        } else if (current.type == CortexStepType.ERROR_MESSAGE &&
            current.errorMessage?.message.isNullOrBlank() &&
            !matched.errorMessage?.message.isNullOrBlank()
        ) {
            updated = matched
        } else if (current.type == CortexStepType.CODE_ACTION) {
            val matchedCa = matched.codeAction
            if (matchedCa != null) {
                val curCa = current.codeAction
                val improvesPath = (curCa == null || !curCa.hasResolvedFilePath) && matchedCa.hasResolvedFilePath
                val improvesDiff = (curCa?.diffPreviewLines.isNullOrEmpty() && matchedCa.diffPreviewLines.isNotEmpty()) ||
                    (curCa?.fileContent.isNullOrEmpty() && !matchedCa.fileContent.isNullOrEmpty()) ||
                    ((curCa?.additions ?: 0) == 0 && (curCa?.deletions ?: 0) == 0 && (matchedCa.additions > 0 || matchedCa.deletions > 0))
                val improvesDesc = (curCa == null || !curCa.hasMeaningfulDescription) && matchedCa.hasMeaningfulDescription
                if (improvesPath || improvesDiff || improvesDesc) {
                    updated = matched
                }
            } else if (matched.type != CortexStepType.UNSPECIFIED &&
                matched.type != CortexStepType.CODE_ACTION &&
                current.codeAction?.hasResolvedFilePath != true
            ) {
                updated = matched
            }
        }

        val recoveredInteraction = matched.requestedInteraction
        if (recoveredInteraction != null &&
            !recoveredInteraction.isUnrecognizedWireMember &&
            !recoveredInteraction.rawMemberKey.isNullOrEmpty()
        ) {
            val mergedInteraction = if (recoveredInteraction.rawSummary.isNullOrBlank() &&
                !current.requestedInteraction?.rawSummary.isNullOrBlank()
            ) {
                recoveredInteraction.copy(rawSummary = current.requestedInteraction?.rawSummary)
            } else {
                recoveredInteraction
            }
            updated = updated.copy(requestedInteraction = mergedInteraction)
        }
        if (updated.sourceTrajectoryId.isNullOrBlank() && !matched.sourceTrajectoryId.isNullOrBlank()) {
            updated = updated.copy(sourceTrajectoryId = matched.sourceTrajectoryId)
        }
        if (updated.sourceStepIndex == null && matched.sourceStepIndex != null) {
            updated = updated.copy(sourceStepIndex = matched.sourceStepIndex)
        }
        if ((updated.runCommand == null || updated.runCommand?.commandLine.isNullOrBlank()) &&
            matched.runCommand != null
        ) {
            updated = updated.copy(runCommand = matched.runCommand)
        }
        return updated
    }

    internal suspend fun repairUnrecognizedWireStepsIfNeeded(
        steps: List<CascadeStep>,
        cascadeId: String,
        instanceUuidOverride: String? = null,
        allowCrossHostFailover: Boolean = false,
        allowNonCriticalRepair: Boolean = true,
    ): List<CascadeStep> {
        val totalStepCount = steps.size
        val targetIndices = steps.indices.filter { idx ->
            val step = steps[idx]
            val needsInteractionRepair = needsInteractionWireRepair(step)
            val needsErrorRepair =
                step.type == CortexStepType.ERROR_MESSAGE && step.errorMessage?.message.isNullOrBlank()
            // Avoid blocking large historical conversations with multi-MB full-tail JSON downloads
            // solely to label old non-waiting unknown wire step types (`GetCascadeTrajectorySteps`
            // has no limit parameter and serializes all remaining steps from `stepOffset` to tail).
            val tailSpan = totalStepCount - idx
            val needsStepTypeRepair =
                allowNonCriticalRepair &&
                    tailSpan <= 24 &&
                    step.type == CortexStepType.UNSPECIFIED &&
                    !step.rawTypeName.isNullOrBlank()
            val needsCodeActionRepair =
                allowNonCriticalRepair &&
                    tailSpan <= 24 &&
                    needsCodeActionWireRepair(step)
            needsInteractionRepair ||
                (needsErrorRepair && (allowNonCriticalRepair || tailSpan <= 16)) ||
                needsStepTypeRepair ||
                needsCodeActionRepair
        }
        val hostKey = stateMutex.withLock { hostCapabilityKey(instanceUuidOverride) }
        val repaired = steps.toMutableList()
        if (targetIndices.isEmpty()) {
            // Even when no tail probe is scheduled, still apply already-learned 0-RPC wire types
            // (e.g. GENERIC or housekeeping steps discovered on earlier turns) across the whole slice.
            applyLearnedWireStepTypesLocally(repaired, hostKey)
            return repaired
        }
        val fetchedJsonByStepIndex = linkedMapOf<Int, CascadeStep>()
        var networkProbes = 0

        for (idx in targetIndices) {
            val current = repaired[idx]
            val stepIndex = current.stepIndex
            val needsInteractionRepair = needsInteractionWireRepair(current)
            val cacheKey = "$hostKey|$cascadeId|$stepIndex"
            val wireTypeKey = current.rawTypeName?.let { "$hostKey|$it" }

            // 1. Check per-step repair cache & learned housekeeping / generic tool wire types (0 RPCs)
            val (cachedStep, learnedType, isLearnedHousekeeping, alreadyAttempted) = stateMutex.withLock {
                val cached = repairedStepCache[cacheKey]
                val lType = wireTypeKey?.let { learnedWireStepTypeByHost[it] }
                val lHouse = wireTypeKey != null && wireTypeKey in learnedHousekeepingWireKeys
                val attempted = cacheKey in attemptedRepairStepKeys
                Quadruple(cached, lType, lHouse, attempted)
            }
            if (cachedStep != null && (!needsInteractionRepair || cachedStep.requestedInteraction?.isUnrecognizedWireMember != true)) {
                repaired[idx] = mergeRepairedStep(current, cachedStep)
                continue
            }
            if (!needsInteractionRepair && learnedType != null &&
                (isHousekeepingStepType(learnedType) || learnedType == CortexStepType.GENERIC)
            ) {
                repaired[idx] = current.copy(type = learnedType, rawTypeName = null)
                continue
            }
            if (!needsInteractionRepair && isLearnedHousekeeping) {
                repaired[idx] = current.copy(type = CortexStepType.CHECKPOINT, rawTypeName = null)
                continue
            }
            if (!needsInteractionRepair && alreadyAttempted) {
                continue
            }

            // 2. Reuse any step already returned by an earlier tail-slice JSON probe in this pass (0 extra RPCs)
            var matched = fetchedJsonByStepIndex[stepIndex]
            if (matched == null) {
                if (!needsInteractionRepair && networkProbes >= 1) continue
                if (networkProbes >= 4) break
                networkProbes += 1

                val reqBody = buildJsonObject {
                    put("cascadeId", cascadeId)
                    put("stepOffset", stepIndex)
                    if (cascadeId.startsWith("v1/")) {
                        put("backend", "BACKEND_TYPE_REMOTE_AICODE")
                    }
                }
                val jsonResp = try {
                    callUnaryJson(
                        method = "GetCascadeTrajectorySteps",
                        body = reqBody,
                        instanceUuidOverride = instanceUuidOverride,
                        allowCrossHostFailover = allowCrossHostFailover,
                        perCallTimeoutMs = if (needsInteractionRepair) 4_000L else 2_000L,
                    )
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    stateMutex.withLock {
                        if (attemptedRepairStepKeys.size >= 1024) {
                            attemptedRepairStepKeys.firstOrNull()?.let { attemptedRepairStepKeys.remove(it) }
                        }
                        attemptedRepairStepKeys.add(cacheKey)
                    }
                    // Abort remaining repair probes immediately on payload-limit or timeout errors
                    val isHeavyFailure = isJsonPayloadLimitError(e) ||
                        (e is AntigravityRpcError.HttpError && e.statusCode in setOf(502, 503, 504))
                    if (isHeavyFailure && !needsInteractionRepair) break
                    continue
                }

                val rawSteps = jsonResp["steps"] as? JsonArray
                if (!rawSteps.isNullOrEmpty()) {
                    rawSteps.forEachIndexed { offset, item ->
                        JsonStepAndSummaryDecoder.decodeJsonStep(item, cascadeId, stepIndex + offset)?.let { dec ->
                            fetchedJsonByStepIndex[dec.stepIndex] = dec
                        }
                    }
                }
                matched = fetchedJsonByStepIndex[stepIndex]
            }

            if (matched == null) {
                if (!needsInteractionRepair) {
                    stateMutex.withLock {
                        if (attemptedRepairStepKeys.size >= 1024) {
                            attemptedRepairStepKeys.firstOrNull()?.let { attemptedRepairStepKeys.remove(it) }
                        }
                        attemptedRepairStepKeys.add(cacheKey)
                    }
                }
                continue
            }

            val updated = mergeRepairedStep(current, matched)
            repaired[idx] = updated
            stateMutex.withLock {
                if (repairedStepCache.size >= 512) {
                    repairedStepCache.keys.firstOrNull()?.let { repairedStepCache.remove(it) }
                }
                repairedStepCache[cacheKey] = updated
                if (attemptedRepairStepKeys.size >= 1024) {
                    attemptedRepairStepKeys.firstOrNull()?.let { attemptedRepairStepKeys.remove(it) }
                }
                attemptedRepairStepKeys.add(cacheKey)
                if (wireTypeKey != null && current.type == CortexStepType.UNSPECIFIED) {
                    if (matched.type != CortexStepType.UNSPECIFIED) {
                        learnedWireStepTypeByHost[wireTypeKey] = matched.type
                    } else if (isHousekeepingRawTypeName(matched.rawTypeName)) {
                        learnedHousekeepingWireKeys.add(wireTypeKey)
                    }
                }
            }
        }
        applyLearnedWireStepTypesLocally(repaired, hostKey)
        return repaired
    }

    /**
     * On-demand targeted JSON repair for a single step (for example when opening a historical
     * Protobuf-decoded `CODE_ACTION` step in `SingleFileDiffSheet` whose diff lines or file URI
     * were outside the automatic tail repair window).
     */
    @Throws(Throwable::class)
    public suspend fun fetchSingleStepDetailJson(
        cascadeId: String,
        stepIndex: Int,
        instanceUuidOverride: String? = null,
        allowCrossHostFailover: Boolean = false,
    ): CascadeStep? {
        if (cascadeId.isBlank() || stepIndex < 0) return null
        val hostKey = stateMutex.withLock { hostCapabilityKey(instanceUuidOverride) }
        val cacheKey = "$hostKey|$cascadeId|$stepIndex"
        stateMutex.withLock { repairedStepCache[cacheKey] }?.let { cached ->
            if (!needsCodeActionWireRepair(cached)) return cached
        }

        val reqBody = buildJsonObject {
            put("cascadeId", cascadeId)
            put("stepOffset", stepIndex)
            if (cascadeId.startsWith("v1/")) {
                put("backend", "BACKEND_TYPE_REMOTE_AICODE")
            }
        }
        val jsonResp = try {
            callUnaryJson(
                method = "GetCascadeTrajectorySteps",
                body = reqBody,
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = allowCrossHostFailover,
                perCallTimeoutMs = 4_000L,
            )
        } catch (e: AntigravityRpcError.Unauthorized) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }

        val rawSteps = jsonResp["steps"] as? JsonArray ?: return null
        var target: CascadeStep? = null
        val decodedBatch = mutableListOf<CascadeStep>()
        rawSteps.forEachIndexed { offset, item ->
            JsonStepAndSummaryDecoder.decodeJsonStep(item, cascadeId, stepIndex + offset)?.let { dec ->
                decodedBatch.add(dec)
                if (dec.stepIndex == stepIndex) {
                    target = dec
                }
            }
        }
        if (decodedBatch.isNotEmpty()) {
            stateMutex.withLock {
                for (step in decodedBatch.take(32)) {
                    val key = "$hostKey|$cascadeId|${step.stepIndex}"
                    if (repairedStepCache.size >= 512) {
                        repairedStepCache.keys.firstOrNull()?.let { repairedStepCache.remove(it) }
                    }
                    repairedStepCache[key] = step
                }
            }
        }
        return target
    }

    private suspend fun applyLearnedWireStepTypesLocally(
        steps: MutableList<CascadeStep>,
        hostKey: String,
    ) {
        val (learnedTypes, learnedHousekeeping) = stateMutex.withLock {
            learnedWireStepTypeByHost.toMap() to learnedHousekeepingWireKeys.toSet()
        }
        if (learnedTypes.isEmpty() && learnedHousekeeping.isEmpty()) return
        for (idx in steps.indices) {
            val current = steps[idx]
            if (current.type != CortexStepType.UNSPECIFIED) continue
            if (current.isWaitingForUser && current.requestedInteraction?.isUnrecognizedWireMember == true) continue
            val rawType = current.rawTypeName ?: continue
            val wireTypeKey = "$hostKey|$rawType"
            val learnedType = learnedTypes[wireTypeKey]
            when {
                learnedType != null && (isHousekeepingStepType(learnedType) || learnedType == CortexStepType.GENERIC) ->
                    steps[idx] = current.copy(type = learnedType, rawTypeName = null)
                wireTypeKey in learnedHousekeeping ->
                    steps[idx] = current.copy(type = CortexStepType.CHECKPOINT, rawTypeName = null)
            }
        }
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun isStepAnchorMatch(cached: CascadeStep, remote: CascadeStep): Boolean {
        val typeMatches = cached.type == remote.type ||
            (cached.isGenericToolStep && remote.isGenericToolStep) ||
            (cached.type == CortexStepType.UNSPECIFIED && cached.rawTypeName != null && cached.rawTypeName == remote.rawTypeName)
        if (!typeMatches) return false
        if (cached.createdAtEpochMs > 0L && remote.createdAtEpochMs > 0L) {
            val deltaMs = kotlin.math.abs(cached.createdAtEpochMs - remote.createdAtEpochMs)
            return deltaMs <= 2_000L
        }
        return when (cached.type) {
            CortexStepType.USER_INPUT ->
                !cached.userInput.isNullOrBlank() && cached.userInput == remote.userInput
            CortexStepType.VIEW_FILE, CortexStepType.LIST_DIRECTORY, CortexStepType.VIEW_CONTENT_CHUNK ->
                !cached.viewFile?.fileUri.isNullOrBlank() && cached.viewFile?.fileUri == remote.viewFile?.fileUri
            CortexStepType.CODE_ACTION ->
                !cached.codeAction?.targetFileUri.isNullOrBlank() && cached.codeAction?.targetFileUri == remote.codeAction?.targetFileUri
            CortexStepType.RUN_COMMAND ->
                !cached.runCommand?.commandLine.isNullOrBlank() && cached.runCommand?.commandLine == remote.runCommand?.commandLine
            CortexStepType.SEARCH ->
                !cached.search?.query.isNullOrBlank() && cached.search?.query == remote.search?.query
            CortexStepType.TASK_BOUNDARY ->
                !cached.taskBoundary?.taskName.isNullOrBlank() && cached.taskBoundary?.taskName == remote.taskBoundary?.taskName
            CortexStepType.PLANNER_RESPONSE, CortexStepType.NOTIFY_USER -> {
                val cachedResp = cached.plannerResponse?.response.orEmpty()
                val remoteResp = remote.plannerResponse?.response.orEmpty()
                if (cachedResp.isNotEmpty()) {
                    remoteResp.startsWith(cachedResp.take(24))
                } else {
                    val cachedThinking = cached.plannerResponse?.thinking.orEmpty()
                    val remoteThinking = remote.plannerResponse?.thinking.orEmpty()
                    cachedThinking.isNotEmpty() && remoteThinking.startsWith(cachedThinking.take(24))
                }
            }
            else -> {
                val cachedSummary = cached.fallbackSummary?.trim().orEmpty()
                val remoteSummary = remote.fallbackSummary?.trim().orEmpty()
                cachedSummary.isNotEmpty() && cachedSummary == remoteSummary
            }
        }
    }

    private suspend fun tryFetchIncrementalBinaryDelta(
        cascadeId: String,
        existingSteps: List<CascadeStep>,
        knownStepCount: Int,
        targetUuid: String?,
        allowNonCriticalRepair: Boolean = true,
    ): List<CascadeStep>? {
        if (!CascadeStep.hasContiguousStepRange(existingSteps)) return null
        val baseIndex = existingSteps.first().stepIndex
        val lastIndex = existingSteps.last().stepIndex
        if (knownStepCount > 0 && knownStepCount < lastIndex + 1) return null
        if (isBinaryProtobufStepsUnsupported(targetUuid)) return null
        val hostKey = stateMutex.withLock { hostCapabilityKey(targetUuid) }
        val offsetIgnored = stateMutex.withLock { hostKey in stepOffsetIgnoredHosts }
        if (offsetIgnored) return null

        val earliestNonTerminalPos = CascadeStep.earliestNonTerminalStepIndex(existingSteps)
        val anchorPos = if (earliestNonTerminalPos >= 0) {
            minOf(existingSteps.size - 1, earliestNonTerminalPos)
        } else {
            existingSteps.size - 1
        }
        val deltaOffset = baseIndex + anchorPos
        val deltaSteps = try {
            fetchTrajectoryStepsProtobuf(
                cascadeId = cascadeId,
                startIndex = deltaOffset,
                endIndex = knownStepCount,
                instanceUuidOverride = targetUuid,
                allowCrossHostFailover = false,
                allowNonCriticalRepair = allowNonCriticalRepair,
            )
        } catch (e: AntigravityRpcError.Unauthorized) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (isBinaryProtobufUnsupportedError(e)) {
                recordBinaryProtobufStepsUnsupported(targetUuid)
            }
            return null
        }
        if (deltaSteps.isEmpty()) return null

        val firstDelta = deltaSteps.first()
        val anchorStep = existingSteps[anchorPos]
        val matchesAnchor = isStepAnchorMatch(anchorStep, firstDelta)
        val looksLikeFullUnfilteredResponse = deltaOffset > 0 && (
            (baseIndex == 0 &&
                deltaSteps.size >= existingSteps.size &&
                isStepAnchorMatch(existingSteps.first(), firstDelta) &&
                (!matchesAnchor || (knownStepCount > 0 && deltaOffset + deltaSteps.size > knownStepCount + 1))) ||
                (baseIndex > 0 &&
                    deltaSteps.size >= lastIndex + 1 &&
                    !matchesAnchor)
            )

        if (looksLikeFullUnfilteredResponse) {
            stateMutex.withLock { stepOffsetIgnoredHosts.add(hostKey) }
            return deltaSteps.mapIndexed { idx, step ->
                if (step.stepIndex == idx) step else step.copy(stepIndex = idx)
            }
        }
        if (!matchesAnchor) {
            return null
        }
        val chronologyRegressed = deltaSteps.size >= 2 &&
            anchorPos > 0 &&
            existingSteps[anchorPos - 1].createdAtEpochMs > 1_000_000_000_000L &&
            deltaSteps[1].createdAtEpochMs > 1_000_000_000_000L &&
            deltaSteps[1].createdAtEpochMs + 60_000L < existingSteps[anchorPos - 1].createdAtEpochMs
        if (chronologyRegressed) {
            return null
        }

        val merged = ArrayList<CascadeStep>(anchorPos + deltaSteps.size)
        for (i in 0 until anchorPos) {
            merged.add(existingSteps[i])
        }
        merged.addAll(deltaSteps)
        return CascadeStep.canonicalizeSteps(merged)
    }

    private data class SingleInstanceFetchOutcome(
        val steps: List<CascadeStep>,
        val authoritativeEmpty: Boolean = false,
    )

    private sealed interface AgentStateStreamOutcome {
        data object Unsupported : AgentStateStreamOutcome
        data class Snapshot(
            val steps: List<CascadeStep>,
            val authoritativeEmpty: Boolean = false,
        ) : AgentStateStreamOutcome
        data class NoData(
            val lastError: Throwable? = null,
            val timedOut: Boolean = false,
            val sawStreamResponse: Boolean = false,
        ) : AgentStateStreamOutcome
    }

    private sealed interface DirectOnePlatformUnaryResult {
        data class Ok(val payload: ByteArray) : DirectOnePlatformUnaryResult
        data class NotFound(val detail: String) : DirectOnePlatformUnaryResult
        data class Unavailable(val reason: String) : DirectOnePlatformUnaryResult
    }

    private fun isStandardHyphenatedUuid(raw: String): Boolean {
        if (raw.length != 36) return false
        for (idx in 0 until 36) {
            val ch = raw[idx]
            if (idx == 8 || idx == 13 || idx == 18 || idx == 23) {
                if (ch != '-') return false
            } else {
                val isHex = (ch in '0'..'9') || (ch in 'a'..'f') || (ch in 'A'..'F')
                if (!isHex) return false
            }
        }
        return true
    }

    private fun recordAuthoritativeCloudIdLocked(id: String) {
        if (id.isEmpty()) return
        directCloudMissingCascadeIds.remove(id)
        if (id !in authoritativeCloudIds) {
            if (authoritativeCloudIds.size >= 1024) {
                authoritativeCloudIds.firstOrNull()?.let { authoritativeCloudIds.remove(it) }
            }
            authoritativeCloudIds.add(id)
        }
    }

    private suspend fun markDirectCloudCascadeMissing(cascadeId: String) {
        val trimmed = cascadeId.trim()
        if (trimmed.isEmpty() || '/' in trimmed) return
        stateMutex.withLock {
            if (trimmed in authoritativeCloudIds || qualifiedCloudIdByBareId.containsKey(trimmed)) {
                return@withLock
            }
            if (trimmed !in directCloudMissingCascadeIds) {
                if (directCloudMissingCascadeIds.size >= 512) {
                    directCloudMissingCascadeIds.firstOrNull()?.let { directCloudMissingCascadeIds.remove(it) }
                }
                directCloudMissingCascadeIds.add(trimmed)
            }
        }
    }

    private fun isDirectCloudCascadeMarkedMissingLocked(trimmedId: String): Boolean {
        if (trimmedId.isEmpty() || '/' in trimmedId) return false
        if (trimmedId !in directCloudMissingCascadeIds) return false
        val allKnownDesktopsOffline = cachedRelayInstances.isNotEmpty() &&
            cachedRelayInstances.none { it.status.isReachable }
        return !allKnownDesktopsOffline
    }

    private fun isDirectOnePlatformPreconditionReason(reason: String): Boolean {
        if (!reason.startsWith("http-400")) return false
        val lower = reason.lowercase()
        return lower.contains("precondition") ||
            lower.contains("not ready") ||
            lower.contains("vm_not_running") ||
            lower.contains("not running")
    }

    private fun isDirectOnePlatformInvalidArgumentReason(reason: String): Boolean {
        if (!reason.startsWith("http-400")) return false
        if (isDirectOnePlatformPreconditionReason(reason)) return false
        val lower = reason.lowercase()
        return !lower.contains("not_found") &&
            !lower.contains("not found") &&
            !lower.contains("conversation") &&
            !lower.contains("interaction")
    }

    private fun recordKnownCloudHintLocked(id: String) {
        if (id.isEmpty()) return
        if (id !in knownCloudHintIds) {
            if (knownCloudHintIds.size >= 1024) {
                knownCloudHintIds.firstOrNull()?.let { knownCloudHintIds.remove(it) }
            }
            knownCloudHintIds.add(id)
        }
    }

    private suspend fun recordQualifiedCloudConversationId(
        fullId: String,
        fromDirectCloud: Boolean = true,
    ) {
        val trimmed = fullId.trim()
        if (trimmed.isEmpty()) return
        val lastSlash = trimmed.lastIndexOf('/')
        if (lastSlash < 0 || lastSlash >= trimmed.lastIndex) {
            stateMutex.withLock {
                recordKnownCloudHintLocked(trimmed)
                // Only treat slash-less IDs as verbatim authoritative when they are non-UUID server IDs
                // (e.g. `5b6ff006d7c7b62eed25f8029806...`) OR returned directly by `ListConversations` / `StartCascade`.
                // Bare 36-char UUIDs coming from Mac Relay `GetAllCascadeTrajectories` or disk cache MUST still
                // probe `v1/default/jetski_remote_agents_3p_devbox/<uuid>` on `aicode.clients6.google.com`.
                if (fromDirectCloud || !isStandardHyphenatedUuid(trimmed)) {
                    recordAuthoritativeCloudIdLocked(trimmed)
                    directCloudMissingCascadeIds.remove(trimmed)
                    qualifiedCloudIdByBareId[trimmed] = trimmed
                    if (qualifiedCloudIdByBareId.size > 512) {
                        val oldestKey = qualifiedCloudIdByBareId.keys.firstOrNull { it != trimmed }
                        if (oldestKey != null) qualifiedCloudIdByBareId.remove(oldestKey)
                    }
                }
            }
            return
        }
        val bare = trimmed.substring(lastSlash + 1).trim()
        stateMutex.withLock {
            recordAuthoritativeCloudIdLocked(trimmed)
            recordKnownCloudHintLocked(trimmed)
            if (bare.isNotEmpty() && bare != trimmed) {
                directCloudMissingCascadeIds.remove(bare)
                recordKnownCloudHintLocked(bare)
                qualifiedCloudIdByBareId[bare] = trimmed
                if (qualifiedCloudIdByBareId.size > 512) {
                    val oldestKey = qualifiedCloudIdByBareId.keys.firstOrNull { it != bare }
                    if (oldestKey != null) qualifiedCloudIdByBareId.remove(oldestKey)
                }
            }
            DIRECT_CLOUD_CONVERSATION_PREFIXES.firstOrNull { trimmed.startsWith(it) }?.let {
                preferredCloudConversationPrefix = it
            }
        }
    }

    private suspend fun buildDirectCloudConversationCandidates(cascadeId: String): List<String> {
        val trimmed = cascadeId.trim()
        if (trimmed.isEmpty()) return emptyList()
        if ('/' in trimmed) return listOf(trimmed)
        val state = stateMutex.withLock {
            val isAuth = trimmed in authoritativeCloudIds
            val cached = qualifiedCloudIdByBareId[trimmed]
            val markedMissing = isDirectCloudCascadeMarkedMissingLocked(trimmed)
            val prefix = preferredCloudConversationPrefix
            listOf(isAuth, cached, markedMissing, prefix)
        }
        val isAuthoritative = state[0] as Boolean
        val cached = state[1] as String?
        val markedMissing = state[2] as Boolean
        val preferredPrefix = state[3] as String?
        val isUuid = isStandardHyphenatedUuid(trimmed)
        if (!isUuid) {
            return listOf(trimmed)
        }
        val ordered = ArrayList<String>(4)
        val seen = HashSet<String>()
        fun appendUnique(value: String) {
            if (value.isNotEmpty() && seen.add(value)) ordered.add(value)
        }
        if (isAuthoritative || cached == trimmed) {
            // Try verbatim first (1 RPC when server accepts bare UUID), with devbox prefix fallback on 404.
            appendUnique(trimmed)
            for (prefix in DIRECT_CLOUD_CONVERSATION_PREFIXES) {
                appendUnique("$prefix$trimmed")
            }
            return ordered
        }
        if (cached != null) {
            appendUnique(cached)
            appendUnique(trimmed)
            return ordered
        }
        if (markedMissing) return emptyList()
        if (preferredPrefix != null) {
            appendUnique(if (preferredPrefix.isEmpty()) trimmed else "$preferredPrefix$trimmed")
        }
        for (prefix in DIRECT_CLOUD_CONVERSATION_PREFIXES) {
            appendUnique("$prefix$trimmed")
        }
        appendUnique(trimmed)
        return ordered
    }

    private suspend fun recordDirectCloudConversationMatch(bareOrRawId: String, matchedId: String) {
        val trimmedRaw = bareOrRawId.trim()
        val trimmedMatched = matchedId.trim()
        if (trimmedRaw.isEmpty() || trimmedMatched.isEmpty()) return
        if ('/' !in trimmedRaw) {
            stateMutex.withLock {
                recordAuthoritativeCloudIdLocked(trimmedMatched)
                directCloudMissingCascadeIds.remove(trimmedRaw)
                recordKnownCloudHintLocked(trimmedMatched)
                recordKnownCloudHintLocked(trimmedRaw)
                qualifiedCloudIdByBareId[trimmedRaw] = trimmedMatched
                if (qualifiedCloudIdByBareId.size > 512) {
                    val oldestKey = qualifiedCloudIdByBareId.keys.firstOrNull { it != trimmedRaw }
                    if (oldestKey != null) qualifiedCloudIdByBareId.remove(oldestKey)
                }
                if (trimmedMatched == trimmedRaw) {
                    if (isStandardHyphenatedUuid(trimmedRaw)) {
                        preferredCloudConversationPrefix = ""
                    }
                } else {
                    DIRECT_CLOUD_CONVERSATION_PREFIXES.firstOrNull { trimmedMatched.startsWith(it) }?.let {
                        preferredCloudConversationPrefix = it
                    }
                }
            }
        } else {
            recordQualifiedCloudConversationId(trimmedMatched, fromDirectCloud = true)
        }
    }

    private sealed interface CandidateProbeResult {
        data class Matched(val candidate: String) : CandidateProbeResult
        data class NotFound(val detail: String) : CandidateProbeResult
        data class Failed(val reason: String) : CandidateProbeResult
    }

    /**
     * Probes multi-candidate unmapped bare UUIDs in parallel (~1 RTT instead of 3 sequential 404s)
     * using a tiny 55-byte `GetConversation(pageSize = 1)` request before uploading large media payloads.
     */
    private suspend fun resolveMultiCandidateDirectCloudId(
        cascadeId: String,
        candidates: List<String>,
        timeoutMs: Long = 5_000L,
    ): Pair<String?, String> {
        if (candidates.size <= 1) return candidates.firstOrNull() to "not-found"
        suspend fun probeOne(candidate: String): CandidateProbeResult {
            val reqBytes = ProtobufStepCodec.encodeGetConversationRequest(
                conversationId = candidate,
                pageToken = null,
                pageSize = 1,
                trajectoryVerbosity = 1,
            )
            return try {
                when (
                    val res = callDirectOnePlatformUnary(
                        rpcMethod = "GetConversation",
                        requestBody = reqBytes,
                        perCallTimeoutMs = timeoutMs,
                        allowNotFoundOn400 = true,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> CandidateProbeResult.Matched(candidate)
                    is DirectOnePlatformUnaryResult.NotFound -> CandidateProbeResult.NotFound(res.detail)
                    is DirectOnePlatformUnaryResult.Unavailable -> CandidateProbeResult.Failed(res.reason)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                CandidateProbeResult.Failed((e.message ?: e::class.simpleName ?: "error").take(80))
            }
        }

        val firstRes = probeOne(candidates.first())
        if (firstRes is CandidateProbeResult.Matched) {
            recordDirectCloudConversationMatch(cascadeId, firstRes.candidate)
            return firstRes.candidate to "ok"
        }
        val remaining = candidates.drop(1)
        val restResults: List<CandidateProbeResult> = if (remaining.isEmpty() || firstRes is CandidateProbeResult.Failed) {
            emptyList()
        } else if (hasCustomHttpClientOverride || !(firstRes as? CandidateProbeResult.NotFound)?.detail.orEmpty().startsWith("http-404")) {
            val seq = ArrayList<CandidateProbeResult>(remaining.size)
            for (cand in remaining) {
                val r = probeOne(cand)
                seq.add(r)
                if (r is CandidateProbeResult.Matched || r is CandidateProbeResult.Failed) break
            }
            seq
        } else {
            coroutineScope {
                val winnerSignal = CompletableDeferred<String>()
                val jobs = remaining.map { candidate ->
                    async {
                        val r = probeOne(candidate)
                        if (r is CandidateProbeResult.Matched) winnerSignal.complete(r.candidate)
                        r
                    }
                }
                val watcher = launch {
                    val winner = winnerSignal.await()
                    if (winner.isNotEmpty()) {
                        jobs.forEach { job -> if (!job.isCompleted) job.cancel() }
                    }
                }
                val collected = jobs.mapNotNull { job ->
                    try {
                        job.await()
                    } catch (e: CancellationException) {
                        if (!currentCoroutineContext().isActive) throw e
                        null
                    }
                }
                watcher.cancel()
                collected
            }
        }
        val results = listOf(firstRes) + restResults
        val matched = results.filterIsInstance<CandidateProbeResult.Matched>().firstOrNull()?.candidate
        if (matched != null) {
            recordDirectCloudConversationMatch(cascadeId, matched)
            return matched to "ok"
        }
        var allNotFound = results.isNotEmpty()
        var lastReason = "not-found"
        for (res in results) {
            when (res) {
                is CandidateProbeResult.Matched -> return res.candidate to "ok"
                is CandidateProbeResult.NotFound -> lastReason = res.detail
                is CandidateProbeResult.Failed -> {
                    allNotFound = false
                    lastReason = res.reason
                }
            }
        }
        if (allNotFound && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            markDirectCloudCascadeMissing(cascadeId)
        }
        return null to lastReason
    }

    /**
     * Shared 1-hop Google OnePlatform unary binary Protobuf transport:
     * `POST https://aicode.clients6.google.com/$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/<rpcMethod>`
     * using the exact same Google first-party cookies + `SAPISIDHASH` + `X-Goog-Api-Key` + `X-Goog-AuthUser`
     * as Chrome Remote Control.
     */
    private suspend fun callDirectOnePlatformUnary(
        rpcMethod: String,
        requestBody: ByteArray,
        perCallTimeoutMs: Long = 8_000L,
        allowNotFoundOn400: Boolean = false,
        maxRetries: Int = 3,
        allowApiKeyRefresh: Boolean = true,
    ): DirectOnePlatformUnaryResult {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) {
            return DirectOnePlatformUnaryResult.Unavailable("disabled")
        }
        val isDisabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported || rpcMethod in unsupportedDirectOnePlatformMethods
        }
        if (isDisabled) {
            return DirectOnePlatformUnaryResult.Unavailable("disabled")
        }
        val normalizedRelayOrigin = SapisidHashGenerator.normalizeOrigin(relayOrigin)
        val aicodeOrigin = SapisidHashGenerator.aicodeFirstPartyOrigin(normalizedRelayOrigin)
            ?: return DirectOnePlatformUnaryResult.Unavailable("no-origin")
        val initialCookie = currentSessionCookieHeader()?.trim().orEmpty()
        if (initialCookie.isEmpty()) {
            return DirectOnePlatformUnaryResult.Unavailable("no-cookie")
        }
        val url = "$aicodeOrigin${SapisidHashGenerator.REMOTE_AGENT_PROXY_SERVICE_PREFIX}/$rpcMethod"
        val isLoopback = SapisidHashGenerator.isLoopbackOrigin(aicodeOrigin)
        var activeApiKey = stateMutex.withLock { currentRelayApiKey }?.takeIf { it.isNotEmpty() }
            ?: ensureRelayWebApiKey()
        val authUser = stateMutex.withLock { currentAuthUser }

        suspend fun executeOnce(apiKey: String?): HttpResponse {
            val headersMap = SapisidHashGenerator.buildRemoteAgentOnePlatformHeaders(
                cookieHeader = currentSessionCookieHeader().orEmpty(),
                origin = normalizedRelayOrigin,
                authUser = authUser,
                apiKey = apiKey,
                timestampSeconds = currentTimeMillis() / 1000L,
            )
            return httpClient.post(url) {
                headersMap.forEach { (k, v) ->
                    if (!k.equals("Content-Type", ignoreCase = true)) {
                        header(k, v)
                    }
                }
                setBody(ByteArrayContent(requestBody, ContentType.parse("application/x-protobuf")))
            }
        }

        val effectiveMaxRetries = maxOf(0, maxRetries)
        var lastResult: DirectOnePlatformUnaryResult = DirectOnePlatformUnaryResult.Unavailable("timeout")
        var attemptedSilentRenewal = false

        for (attempt in 0..effectiveMaxRetries) {
            var response: HttpResponse? = null
            var transportError: Throwable? = null
            try {
                response = withSafeTimeoutOrNull(perCallTimeoutMs) { executeOnce(activeApiKey) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                transportError = e
            }

            if (response == null) {
                val err = transportError
                lastResult = if (err == null || isTransportTimeoutError(err)) {
                    DirectOnePlatformUnaryResult.Unavailable("timeout")
                } else {
                    DirectOnePlatformUnaryResult.Unavailable(
                        "transport:${(err.message ?: err::class.simpleName ?: "error").take(64)}"
                    )
                }
                if (attempt < effectiveMaxRetries) {
                    val reason = (lastResult as DirectOnePlatformUnaryResult.Unavailable).reason
                    if (isRetryableDirectOnePlatformReason(reason)) {
                        delayDirectCloudRetryBackoff(attempt + 1)
                        continue
                    }
                }
                return lastResult
            }

            recordResponseSetCookies(aicodeOrigin, response)
            var statusCode = response.status.value
            var data = try {
                response.bodyAsBytes()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastResult = if (isTransportTimeoutError(e)) {
                    DirectOnePlatformUnaryResult.Unavailable("timeout")
                } else {
                    DirectOnePlatformUnaryResult.Unavailable(
                        "transport:${(e.message ?: e::class.simpleName ?: "error").take(64)}"
                    )
                }
                if (attempt < effectiveMaxRetries) {
                    delayDirectCloudRetryBackoff(attempt + 1)
                    continue
                }
                return lastResult
            }

            if (statusCode == 400 || statusCode == 403) {
                val initialHeaders = response.flattenHeaders()
                val initialBase64 = initialHeaders["x-goog-safety-encoding"]?.contains("base64", ignoreCase = true) == true ||
                    initialHeaders["content-transfer-encoding"]?.contains("base64", ignoreCase = true) == true ||
                    initialHeaders["x-content-transfer-encoding"]?.contains("base64", ignoreCase = true) == true
                val initialErrData = if (initialBase64) {
                    CloudRelayJspbCodec.decodeBase64Flexible(data.decodeToString()) ?: data
                } else {
                    data
                }
                val errText = initialErrData.decodeToString(0, minOf(initialErrData.size, 2048))
                if (SapisidHashGenerator.isInvalidApiKeyError(statusCode, errText)) {
                    if (!allowApiKeyRefresh) {
                        return DirectOnePlatformUnaryResult.Unavailable("auth-403:invalid-api-key")
                    }
                    val refreshedKey = ensureRelayWebApiKey(forceRefresh = true, rejectedKey = activeApiKey)
                    if (!refreshedKey.isNullOrEmpty() && refreshedKey != activeApiKey) {
                        activeApiKey = refreshedKey
                        val retryResp = try {
                            withSafeTimeoutOrNull(perCallTimeoutMs) { executeOnce(activeApiKey) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        if (retryResp != null) {
                            recordResponseSetCookies(aicodeOrigin, retryResp)
                            response = retryResp
                            statusCode = retryResp.status.value
                            data = retryResp.bodyAsBytes()
                        }
                    }
                }
            }

            if ((statusCode == 401 || statusCode == 403) &&
                !attemptedSilentRenewal &&
                attemptSilentSessionRenewal(reason = "http-$statusCode-DirectCloud/$rpcMethod")
            ) {
                attemptedSilentRenewal = true
                activeApiKey = stateMutex.withLock { currentRelayApiKey } ?: activeApiKey
                val renewedResp = try {
                    withSafeTimeoutOrNull(perCallTimeoutMs) { executeOnce(activeApiKey) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                if (renewedResp != null) {
                    recordResponseSetCookies(aicodeOrigin, renewedResp)
                    response = renewedResp
                    statusCode = renewedResp.status.value
                    data = renewedResp.bodyAsBytes()
                }
            }

            val flatHeaders = response.flattenHeaders()
            val isBase64Transfer = flatHeaders["x-goog-safety-encoding"]?.contains("base64", ignoreCase = true) == true ||
                flatHeaders["content-transfer-encoding"]?.contains("base64", ignoreCase = true) == true ||
                flatHeaders["x-content-transfer-encoding"]?.contains("base64", ignoreCase = true) == true

            if (statusCode in 200..299) {
                var payload = data
                if (isBase64Transfer) {
                    CloudRelayJspbCodec.decodeBase64Flexible(payload.decodeToString())?.let {
                        payload = it
                    }
                }
                payload = CloudRelayJspbCodec.decompressPayloadIfNeeded(payload)
                markDirectCloudVerified()
                return DirectOnePlatformUnaryResult.Ok(payload)
            }

            val decodedErrorData = if (isBase64Transfer) {
                CloudRelayJspbCodec.decodeBase64Flexible(data.decodeToString()) ?: data
            } else {
                data
            }
            val statusMsg = ProtobufStepCodec.extractGoogleRpcStatusMessage(decodedErrorData)
            val errLower = statusMsg.lowercase()
            val msgTag = if (statusMsg.isEmpty()) "" else ":${statusMsg.take(96)}"
            if (statusCode == 501 || errLower.contains("unimplemented")) {
                stateMutex.withLock { unsupportedDirectOnePlatformMethods.add(rpcMethod) }
                return DirectOnePlatformUnaryResult.Unavailable("http-$statusCode$msgTag")
            }
            if (statusCode == 401) {
                invalidateDirectCloudVerification()
                return DirectOnePlatformUnaryResult.Unavailable("auth-401$msgTag")
            }
            if (statusCode == 403) {
                val isExplicitAccountGate = isExplicitRemoteAgentUnavailableError(statusCode, statusMsg)
                if (shouldFallbackCloudToDesktopRelay() || isExplicitAccountGate) {
                    stateMutex.withLock {
                        if (authoritativeCloudIds.isEmpty()) {
                            directOnePlatformCloudUnsupported = true
                            if (isExplicitAccountGate) {
                                observedDirectCloudAccountUnavailable = true
                            }
                        }
                    }
                }
                return DirectOnePlatformUnaryResult.Unavailable("auth-403$msgTag")
            }
            if (statusCode == 404) {
                val ct = (flatHeaders["x-goog-safety-content-type"] ?: flatHeaders["content-type"])
                    ?.lowercase().orEmpty()
                val isEntityNotFound = errLower.contains("interaction") ||
                    errLower.contains("conversation") ||
                    errLower.contains("trigger") ||
                    errLower.contains("project") ||
                    errLower.contains("not_found") ||
                    errLower.contains("not found") ||
                    ct.contains("protobuf")
                if (!isEntityNotFound && (isLoopback || (shouldFallbackCloudToDesktopRelay() && statusMsg.isEmpty()))) {
                    stateMutex.withLock { unsupportedDirectOnePlatformMethods.add(rpcMethod) }
                    return DirectOnePlatformUnaryResult.Unavailable("route-404")
                }
                return DirectOnePlatformUnaryResult.NotFound("http-404$msgTag")
            }
            if (statusCode == 400 && allowNotFoundOn400) {
                return DirectOnePlatformUnaryResult.NotFound("http-400$msgTag")
            }
            lastResult = DirectOnePlatformUnaryResult.Unavailable("http-$statusCode$msgTag")
            if (isRetryableDirectOnePlatformStatusCode(statusCode) && attempt < effectiveMaxRetries) {
                delayDirectCloudRetryBackoff(attempt + 1)
                continue
            }
            return lastResult
        }
        return lastResult
    }

    private sealed interface DirectCloudStepsOutcome {
        data class Loaded(val outcome: SingleInstanceFetchOutcome) : DirectCloudStepsOutcome
        data class Fallback(val reason: String, val timedOut: Boolean) : DirectCloudStepsOutcome
    }

    private suspend fun tryFetchDirectCloudStreamSnapshot(
        cascadeId: String,
        knownStepCount: Int,
        timeoutMs: Long = 25_000L,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)? = null,
    ): List<CascadeStep> {
        var latestSteps: List<CascadeStep> = emptyList()
        val completed = CompletableDeferred<List<CascadeStep>>()
        withSafeTimeoutOrNull(timeoutMs) {
            coroutineScope {
                val streamJob = launch {
                    tryStreamAgentStateUpdatesDirectCloud(
                        cascadeId = cascadeId,
                        initialSteps = emptyList(),
                    ) { update ->
                        if (update.steps.isNotEmpty()) {
                            latestSteps = update.steps
                            onPartialSteps?.invoke(update.steps)
                            val satisfiedKnown = knownStepCount > 0 && update.steps.size >= knownStepCount
                            if (update.isSnapshotComplete || satisfiedKnown) {
                                completed.complete(update.steps)
                            }
                        } else if (update.isSnapshotComplete && knownStepCount == 0) {
                            completed.complete(emptyList())
                        }
                    }
                    if (!completed.isCompleted) {
                        completed.complete(latestSteps)
                    }
                }
                val resolved = completed.await()
                streamJob.cancel()
                resolved
            }
        }
        return latestSteps
    }

    /**
     * Direct Google OnePlatform fast-path matching Chrome Remote Control's `RemoteAgents` client (`Vf` / `OO`):
     * calls `https://aicode.clients6.google.com/$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/GetConversation`
     * directly in 1 hop with Tail-First `pageSize = 60` and 3x exponential-backoff retries,
     * painting the latest messages immediately and backfilling older pages progressively via `onPartialSteps`.
     */
    private suspend fun fetchStepsViaDirectOnePlatformCloud(
        cascadeId: String,
        knownStepCount: Int,
        existingSteps: List<CascadeStep> = emptyList(),
        isBackgroundPreload: Boolean,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)?,
        onPartialStatus: (suspend (CortexStepStatus?, Int?) -> Unit)? = null,
    ): DirectCloudStepsOutcome {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) {
            return DirectCloudStepsOutcome.Fallback("disabled", timedOut = false)
        }
        if (stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            return DirectCloudStepsOutcome.Fallback("disabled", timedOut = false)
        }

        val candidates = buildDirectCloudConversationCandidates(cascadeId)
        if (candidates.isEmpty()) {
            return DirectCloudStepsOutcome.Fallback("http-404:conversation-not-found", timedOut = false)
        }

        val startMs = currentTimeMillis()
        val cidTag = cascadeId.take(28)
        val hasContiguousExisting = existingSteps.size >= 2 &&
            existingSteps.first().stepIndex == 0 &&
            existingSteps.last().stepIndex == existingSteps.size - 1
        val page0Size = when {
            isBackgroundPreload -> 30
            hasContiguousExisting -> 24
            else -> 60
        }
        val page0TimeoutMs = when {
            isBackgroundPreload -> 8_000L
            candidates.size == 1 -> 25_000L
            else -> 18_000L
        }
        val probeRetries = if (isBackgroundPreload) 1 else 3

        var matchedConversationId: String? = null
        var firstPage: ProtobufStepCodec.DirectCloudConversationPage? = null
        var lastFallbackReason = "not-found"
        var sawTimeout = false

        suspend fun probeSinglePage0(candidate: String, maxAttempts: Int, timeoutMs: Long): Triple<String?, ProtobufStepCodec.DirectCloudConversationPage?, String> {
            val reqBytes = ProtobufStepCodec.encodeGetConversationRequest(
                conversationId = candidate,
                pageToken = null,
                pageSize = page0Size,
                trajectoryVerbosity = 2,
            )
            return try {
                when (
                    val res = callDirectOnePlatformUnary(
                        rpcMethod = "GetConversation",
                        requestBody = reqBytes,
                        perCallTimeoutMs = timeoutMs,
                        allowNotFoundOn400 = true,
                        maxRetries = if (maxAttempts > 1) probeRetries else probeRetries,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        val page = ProtobufStepCodec.decodeGetConversationResponse(res.payload, cascadeId)
                        Triple(candidate, page, "")
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> {
                        Triple(null, null, res.detail)
                    }
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        Triple(null, null, "unavail:${res.reason}")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val detail = if (isTransportTimeoutError(e)) {
                    "unavail:timeout"
                } else {
                    "unavail:${(e.message ?: e::class.simpleName ?: "error").take(80)}"
                }
                Triple(null, null, detail)
            }
        }

        val firstCandidate = candidates.first()
        val firstAttempts = 1
        val firstTimeoutMs = page0TimeoutMs
        val (firstWin, firstDecoded, firstDetail) = probeSinglePage0(firstCandidate, firstAttempts, firstTimeoutMs)
        var allNotFound = false
        if (firstWin != null && firstDecoded != null) {
            matchedConversationId = firstWin
            firstPage = firstDecoded
            if (firstDecoded.steps.isNotEmpty() || firstDecoded.sawMainTrajectory) {
                recordDirectCloudConversationMatch(cascadeId, firstWin)
            }
        } else if (firstDetail.startsWith("unavail:")) {
            val raw = firstDetail.removePrefix("unavail:")
            lastFallbackReason = raw
            if (raw == "timeout") sawTimeout = true
        } else {
            lastFallbackReason = firstDetail
            allNotFound = firstDetail.startsWith("http-404") || firstDetail == "not-found"
            val remaining = candidates.drop(1)
            if (remaining.isNotEmpty() && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
                if (firstDetail.startsWith("http-404") && !hasCustomHttpClientOverride) {
                    // Candidate #1 (`3p_devbox`) returned 404: race remaining fallback prefixes concurrently (~1 extra RTT).
                    val multiTimeoutMs = if (isBackgroundPreload) 6_000L else 10_000L
                    val restOutcomes = coroutineScope {
                        val winnerSignal = CompletableDeferred<String>()
                        val jobs = remaining.map { cand ->
                            async {
                                val r = probeSinglePage0(cand, maxAttempts = 1, timeoutMs = multiTimeoutMs)
                                if (r.first != null) winnerSignal.complete(r.first!!)
                                r
                            }
                        }
                        val watcher = launch {
                            val winner = winnerSignal.await()
                            if (winner.isNotEmpty()) {
                                jobs.forEach { job -> if (!job.isCompleted) job.cancel() }
                            }
                        }
                        val collected = jobs.mapNotNull { job ->
                            try {
                                job.await()
                            } catch (e: CancellationException) {
                                if (!currentCoroutineContext().isActive) throw e
                                null
                            }
                        }
                        watcher.cancel()
                        collected
                    }
                    for ((win, pg, det) in restOutcomes) {
                        if (win != null && pg != null) {
                            matchedConversationId = win
                            firstPage = pg
                            if (pg.steps.isNotEmpty() || pg.sawMainTrajectory) {
                                recordDirectCloudConversationMatch(cascadeId, win)
                            }
                            allNotFound = false
                            break
                        } else if (det.startsWith("unavail:")) {
                            allNotFound = false
                            val raw = det.removePrefix("unavail:")
                            lastFallbackReason = raw
                            if (raw == "timeout") sawTimeout = true
                        } else if (det.isNotEmpty()) {
                            lastFallbackReason = det
                            if (!det.startsWith("http-404") && det != "not-found") allNotFound = false
                        }
                    }
                } else if (firstDetail.startsWith("http-404") || firstDetail.startsWith("http-400") || firstDetail == "not-found") {
                    for (cand in remaining) {
                        val (win, pg, det) = probeSinglePage0(cand, maxAttempts = 1, timeoutMs = firstTimeoutMs)
                        if (win != null && pg != null) {
                            matchedConversationId = win
                            firstPage = pg
                            if (pg.steps.isNotEmpty() || pg.sawMainTrajectory) {
                                recordDirectCloudConversationMatch(cascadeId, win)
                            }
                            allNotFound = false
                            break
                        } else if (det.startsWith("unavail:")) {
                            allNotFound = false
                            val raw = det.removePrefix("unavail:")
                            lastFallbackReason = raw
                            if (raw == "timeout") sawTimeout = true
                            break
                        } else {
                            lastFallbackReason = det
                            if (!det.startsWith("http-404") && det != "not-found") allNotFound = false
                            if (!det.startsWith("http-404") && !det.startsWith("http-400") && det != "not-found") break
                        }
                        if (stateMutex.withLock { directOnePlatformCloudUnsupported }) break
                    }
                }
            }
        }
        if (matchedConversationId == null && allNotFound && !sawTimeout && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            markDirectCloudCascadeMissing(cascadeId)
        }

        val matchedId = matchedConversationId
        var page0 = firstPage
        if (matchedId == null || page0 == null) {
            if (!isBackgroundPreload) {
                logStepSyncDiag(
                    "StepSync Path0(directCloud) fallback cid=$cidTag reason=$lastFallbackReason t=${currentTimeMillis() - startMs}ms"
                )
            }
            return DirectCloudStepsOutcome.Fallback(lastFallbackReason, timedOut = sawTimeout)
        }

        val stepsByIndex = linkedMapOf<Int, CascadeStep>()
        var minPage0Index = Int.MAX_VALUE
        for (step in page0.steps) {
            stepsByIndex[step.stepIndex] = step
            if (step.stepIndex < minPage0Index) minPage0Index = step.stepIndex
        }

        if (stepsByIndex.isEmpty() && !isBackgroundPreload && (knownStepCount > 0 || !page0.sawMainTrajectory)) {
            val retryUnpagedBytes = ProtobufStepCodec.encodeGetConversationRequest(
                conversationId = matchedId,
                pageToken = null,
                pageSize = null,
                trajectoryVerbosity = 2,
            )
            val unpagedRes = runCatching {
                callDirectOnePlatformUnary(
                    rpcMethod = "GetConversation",
                    requestBody = retryUnpagedBytes,
                    perCallTimeoutMs = 45_000L,
                    allowNotFoundOn400 = false,
                )
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                null
            }
            if (unpagedRes is DirectOnePlatformUnaryResult.Ok) {
                val unpagedPage = ProtobufStepCodec.decodeGetConversationResponse(unpagedRes.payload, cascadeId)
                if (unpagedPage.steps.isNotEmpty() || unpagedPage.sawMainTrajectory) {
                    recordDirectCloudConversationMatch(cascadeId, matchedId)
                    page0 = unpagedPage
                    for (step in unpagedPage.steps) {
                        stepsByIndex[step.stepIndex] = step
                        if (step.stepIndex < minPage0Index) minPage0Index = step.stepIndex
                    }
                }
            }
            if (stepsByIndex.isEmpty() && knownStepCount > 0) {
                val streamedSteps = tryFetchDirectCloudStreamSnapshot(
                    cascadeId = matchedId,
                    knownStepCount = knownStepCount,
                    timeoutMs = 25_000L,
                    onPartialSteps = onPartialSteps,
                )
                if (streamedSteps.isNotEmpty()) {
                    logStepSyncDiag(
                        "StepSync Path0(directCloudStream) OK cid=$cidTag steps=${streamedSteps.size} t=${currentTimeMillis() - startMs}ms"
                    )
                    return DirectCloudStepsOutcome.Loaded(
                        SingleInstanceFetchOutcome(steps = streamedSteps, authoritativeEmpty = false)
                    )
                }
            }
        }

        val canMergeExistingPrefix = hasContiguousExisting &&
            minPage0Index != Int.MAX_VALUE &&
            minPage0Index <= existingSteps.size &&
            (page0.totalLength ?: existingSteps.size) >= existingSteps.size
        if (canMergeExistingPrefix) {
            val totalCap = page0.totalLength
            for (cached in existingSteps) {
                if (totalCap != null && cached.stepIndex >= totalCap) continue
                if (!stepsByIndex.containsKey(cached.stepIndex)) {
                    stepsByIndex[cached.stepIndex] = cached
                }
            }
        }

        if (stepsByIndex.isEmpty()) {
            if (page0.sawMainTrajectory && (page0.totalLength == 0 || page0.totalLength == null) && page0.nextPageToken.isEmpty() && knownStepCount == 0) {
                if (!isBackgroundPreload) {
                    logStepSyncDiag(
                        "StepSync Path0(directCloud) OK cid=$cidTag pages=1 steps=0 authEmpty=true t=${currentTimeMillis() - startMs}ms"
                    )
                }
                return DirectCloudStepsOutcome.Loaded(
                    SingleInstanceFetchOutcome(steps = emptyList(), authoritativeEmpty = true)
                )
            }
            if (!isBackgroundPreload) {
                logStepSyncDiag(
                    "StepSync Path0(directCloud) fallback cid=$cidTag reason=empty-page0 t=${currentTimeMillis() - startMs}ms"
                )
            }
            return DirectCloudStepsOutcome.Fallback("empty-page0", timedOut = false)
        }

        var pagesFetched = 1
        var nextToken = if (canMergeExistingPrefix) "" else page0.nextPageToken
        if (!isBackgroundPreload && onPartialStatus != null && (page0.runStatus != null || page0.totalLength != null)) {
            onPartialStatus(page0.runStatus, page0.totalLength)
        }
        if (nextToken.isNotEmpty() && onPartialSteps != null) {
            val page0Sorted = stepsByIndex.values.sortedBy { it.stepIndex }
            if (page0Sorted.any { it.hasRenderableChatContent }) {
                onPartialSteps(page0Sorted)
            }
        }

        if (nextToken.isNotEmpty() && !isBackgroundPreload) {
            var extraFetched = 0
            while (nextToken.isNotEmpty()) {
                val hasUserTurnOrOrigin = stepsByIndex.containsKey(0) ||
                    stepsByIndex.values.any { it.type == CortexStepType.USER_INPUT }
                val hasAnyRenderable = stepsByIndex.values.any { it.hasRenderableChatContent }
                val dynamicMaxExtraPages = if (!hasUserTurnOrOrigin || !hasAnyRenderable) 6 else 2
                if (extraFetched >= dynamicMaxExtraPages) break
                extraFetched += 1
                try {
                    val reqBytes = ProtobufStepCodec.encodeGetConversationRequest(
                        conversationId = matchedId,
                        pageToken = nextToken,
                        pageSize = 250,
                        trajectoryVerbosity = 2,
                    )
                    val nextRes = callDirectOnePlatformUnary(
                        rpcMethod = "GetConversation",
                        requestBody = reqBytes,
                        perCallTimeoutMs = 25_000L,
                        allowNotFoundOn400 = false,
                    )
                    if (nextRes !is DirectOnePlatformUnaryResult.Ok) break
                    val olderPage = ProtobufStepCodec.decodeGetConversationResponse(nextRes.payload, cascadeId)
                    pagesFetched += 1
                    for (step in olderPage.steps) {
                        if (!stepsByIndex.containsKey(step.stepIndex)) {
                            stepsByIndex[step.stepIndex] = step
                        }
                    }
                    if (olderPage.nextPageToken == nextToken) break
                    nextToken = olderPage.nextPageToken
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Preserve already-loaded latest page steps even if older page backfill fails.
                    break
                }
            }
        }

        val sortedSteps = stepsByIndex.values.sortedBy { it.stepIndex }
        if (!isBackgroundPreload) {
            logStepSyncDiag(
                "StepSync Path0(directCloud) OK cid=$cidTag qualified=${'/' in matchedId} pages=$pagesFetched steps=${sortedSteps.size} total=${page0.totalLength ?: sortedSteps.size} more=${nextToken.isNotEmpty()} t=${currentTimeMillis() - startMs}ms"
            )
        }
        return DirectCloudStepsOutcome.Loaded(
            SingleInstanceFetchOutcome(steps = sortedSteps, authoritativeEmpty = false)
        )
    }

    private suspend fun isKnownCloudCascade(cascadeId: String, isCloud: Boolean = false): Boolean {
        val trimmed = cascadeId.trim()
        if (trimmed.isEmpty()) return isCloud
        if (isRemoteCloudCascade(trimmed, isCloud)) return true
        return stateMutex.withLock {
            trimmed in authoritativeCloudIds ||
                trimmed in knownCloudHintIds ||
                qualifiedCloudIdByBareId.containsKey(trimmed)
        }
    }

    private data class DirectThreePVmOutcome(
        val vmId: String?,
        val isConnected: Boolean,
        val lastErrorReason: String? = null,
        val timedOut: Boolean = false,
    )

    private suspend fun resolveCachedCloudProjectId(
        cloudProjectId: String?,
        workspaceUri: String,
    ): String? {
        val explicit = cloudProjectId?.trim()?.takeIf {
            it.isNotEmpty() &&
                !AntigravityCloudDetector.isNoProjectSlug(it) &&
                !it.equals(DirectOnePlatformCodec.STANDALONE_PROJECT_ID, ignoreCase = true)
        }
        if (explicit != null) return explicit
        val trimmedUri = workspaceUri.trim()
        if (trimmedUri.isEmpty() || AntigravityCloudDetector.isGenericContainerUri(trimmedUri)) return null
        val cloudProjects = stateMutex.withLock { cachedCloudProjectsById.values.toList() }
        if (cloudProjects.isEmpty()) return null
        cloudProjects.firstOrNull { cp ->
            cp.workspaceUri.equals(trimmedUri, ignoreCase = true)
        }?.let { return it.cloudProjectId ?: it.id }
        val label = AntigravityCloudDetector.extractCloudLocationLabel(trimmedUri)
        if (!label.isNullOrEmpty()) {
            cloudProjects.firstOrNull { cp ->
                cp.name.equals(label, ignoreCase = true) ||
                    AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri).equals(label, ignoreCase = true)
            }?.let { return it.cloudProjectId ?: it.id }
        }
        return null
    }

    private suspend fun cancelOrphanedThreePVmDirect(vmId: String) {
        val trimmed = vmId.trim()
        if (trimmed.isEmpty() || channel != RemoteConnectionChannel.CLOUD_RELAY) return
        val disabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported || "CancelCascade" in unsupportedDirectOnePlatformMethods
        }
        if (disabled) return
        try {
            val reqBytes = ProtobufStepCodec.encodeCancelCascadeRequest(
                cascadeId = "",
                aceVmId = trimmed,
            )
            callDirectOnePlatformUnary(
                rpcMethod = "CancelCascade",
                requestBody = reqBytes,
                perCallTimeoutMs = 4_000L,
                allowNotFoundOn400 = true,
                maxRetries = 0,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best-effort cleanup matching Chrome Remote Control's microVM teardown
        }
    }

    /**
     * Provisions or resumes a 3P ACE microVM via `EnsureEnvironment(ace = { projectId, vmId, cascadeId })`
     * and polls until `Environment.ConnectionState == CONNECTED (2)` matching Google's live
     * `boq-jetski` client (`ensureThreePVm`). Passing a still-`STARTING` (`1`) `ace_vm_id` into
     * `StartCascade` triggers `FAILED_PRECONDITION` (`HTTP 400: Precondition check failed.`).
     */
    private suspend fun ensureThreePVmDirect(
        projectId: String? = null,
        cascadeId: String? = null,
        initialVmId: String? = null,
        maxWaitMs: Long = directCloudEnsureEnvMaxWaitMs,
    ): DirectThreePVmOutcome {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) {
            return DirectThreePVmOutcome(vmId = null, isConnected = false)
        }
        val disabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported || "EnsureEnvironment" in unsupportedDirectOnePlatformMethods
        }
        if (disabled) {
            return DirectThreePVmOutcome(vmId = null, isConnected = false)
        }
        val trimmedProj = projectId?.trim()?.takeIf {
            it.isNotEmpty() &&
                !AntigravityCloudDetector.isNoProjectSlug(it) &&
                !it.equals(DirectOnePlatformCodec.STANDALONE_PROJECT_ID, ignoreCase = true)
        }
        val trimmedCid = cascadeId?.trim()?.takeIf { it.isNotEmpty() }
        var currentVmId = initialVmId?.trim()?.takeIf { it.isNotEmpty() }
        val startMs = currentTimeMillis()
        val effectiveMaxWaitMs = maxOf(500L, maxWaitMs)
        val deadlineMs = startMs + effectiveMaxWaitMs
        val pollIntervalMs = maxOf(0L, directCloudEnsureEnvPollIntervalMs)
        val maxPolls = 140
        var consecutiveTransientErrors = 0
        var consecutiveDisconnected = 0
        var lastLoggedStep = -1
        var lastErrorReason: String? = null

        for (pollIndex in 0 until maxPolls) {
            val reqBytes = DirectOnePlatformCodec.encodeEnsureEnvironmentAceRequest(
                projectId = trimmedProj,
                vmId = currentVmId,
                cascadeId = trimmedCid,
            )
            val remainingBeforeCallMs = maxOf(1_500L, deadlineMs - currentTimeMillis())
            val res = try {
                callDirectOnePlatformUnary(
                    rpcMethod = "EnsureEnvironment",
                    requestBody = reqBytes,
                    perCallTimeoutMs = minOf(10_000L, remainingBeforeCallMs),
                    allowNotFoundOn400 = true,
                    maxRetries = 1,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val reason = if (isTransportTimeoutError(e)) {
                    "timeout"
                } else {
                    "transport:${(e.message ?: e::class.simpleName ?: "error").take(64)}"
                }
                DirectOnePlatformUnaryResult.Unavailable(reason)
            }

            when (res) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    consecutiveTransientErrors = 0
                    val outcome = DirectOnePlatformCodec.decodeEnsureEnvironmentResponse(res.payload)
                    if (outcome.vmId.isNotEmpty()) {
                        currentVmId = outcome.vmId
                    }
                    val activeVmId = currentVmId
                    if (activeVmId.isNullOrEmpty()) {
                        return DirectThreePVmOutcome(vmId = null, isConnected = false)
                    }
                    if (outcome.isConnected) {
                        logStepSyncDiag(
                            "CloudEnsureEnv(directCloud) CONNECTED vm=${activeVmId.take(16)} polls=${pollIndex + 1} t=${currentTimeMillis() - startMs}ms"
                        )
                        return DirectThreePVmOutcome(vmId = activeVmId, isConnected = true)
                    }
                    if (outcome.setupStep != lastLoggedStep || pollIndex == 0) {
                        lastLoggedStep = outcome.setupStep
                        logStepSyncDiag(
                            "CloudEnsureEnv(directCloud) state=${outcome.connectionState} step=${outcome.setupStepLabel} vm=${activeVmId.take(16)} poll=${pollIndex + 1} t=${currentTimeMillis() - startMs}ms"
                        )
                    }
                    if (outcome.connectionState == 3) {
                        consecutiveDisconnected += 1
                        if (consecutiveDisconnected >= 3) {
                            lastErrorReason = "vm-disconnected"
                            break
                        }
                    } else {
                        consecutiveDisconnected = 0
                    }
                    val remainingMs = deadlineMs - currentTimeMillis()
                    if (remainingMs <= 0L) {
                        lastErrorReason = "timeout"
                        break
                    }
                    val sleepMs = minOf(pollIntervalMs, remainingMs)
                    if (sleepMs > 0L) delay(sleepMs)
                }
                is DirectOnePlatformUnaryResult.NotFound -> {
                    lastErrorReason = res.detail
                    // Matches Chrome `if (!vmId && code === FAILED_PRECONDITION) break;`:
                    // when no VM was allocated yet, let StartCascade run without `ace_vm_id`.
                    if (currentVmId == null) {
                        logStepSyncDiag("CloudEnsureEnv(directCloud) skip reason=${res.detail} t=${currentTimeMillis() - startMs}ms")
                        return DirectThreePVmOutcome(vmId = null, isConnected = false, lastErrorReason = res.detail)
                    }
                    logStepSyncDiag("CloudEnsureEnv(directCloud) fail vm=${currentVmId.take(16)} reason=${res.detail} t=${currentTimeMillis() - startMs}ms")
                    break
                }
                is DirectOnePlatformUnaryResult.Unavailable -> {
                    lastErrorReason = res.reason
                    if (res.reason == "no-cookie" || res.reason.startsWith("auth-401") || res.reason.startsWith("auth-403")) {
                        return DirectThreePVmOutcome(vmId = null, isConnected = false, lastErrorReason = res.reason)
                    }
                    val remainingMs = deadlineMs - currentTimeMillis()
                    if (currentVmId != null && isRetryableDirectOnePlatformReason(res.reason) && consecutiveTransientErrors < 5 && remainingMs > 0L) {
                        consecutiveTransientErrors += 1
                        val backoffCap = maxOf(pollIntervalMs, pollIntervalMs * 10L)
                        val expDelay = pollIntervalMs * (1L shl consecutiveTransientErrors.coerceAtMost(4))
                        val sleepMs = minOf(minOf(backoffCap, expDelay), remainingMs)
                        if (sleepMs > 0L) delay(sleepMs)
                        continue
                    }
                    logStepSyncDiag("CloudEnsureEnv(directCloud) unavailable reason=${res.reason} t=${currentTimeMillis() - startMs}ms")
                    break
                }
            }
        }

        val failedVmId = currentVmId
        val timedOut = lastErrorReason == "timeout" || currentTimeMillis() >= deadlineMs
        if (failedVmId != null && trimmedCid == null) {
            cancelOrphanedThreePVmDirect(failedVmId)
        }
        return DirectThreePVmOutcome(
            vmId = failedVmId,
            isConnected = false,
            lastErrorReason = lastErrorReason ?: if (timedOut) "timeout" else "unavailable",
            timedOut = timedOut,
        )
    }

    /**
     * Atomic 1-hop Direct OnePlatform Cloud start+send matching Chrome Remote Control:
     * ensures the 3P devbox microVM reaches `CONNECTED` via `EnsureEnvironment`, then dispatches
     * `StartCascade(initialPrompt, attachments, configOverrides, projectId, aceVmId)` in a single
     * round-trip (eliminating the 2-RTT StartCascade + SendUserCascadeMessage sequence and Mac mini Relay hop).
     * Returns the created qualified conversation ID on success, or `null` to fall back cleanly.
     */
    @Throws(Throwable::class)
    public suspend fun tryStartAndSendDirectCloudCascade(
        workspaceUri: String,
        message: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = "MODEL_PLACEHOLDER_M37",
        permissionPreset: AgentPermissionPreset? = null,
        cloudProjectId: String? = null,
        isModelAlias: Boolean = false,
    ): String? {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return null
        if (message.isBlank() && attachments.isEmpty()) return null
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        val disabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported || "StartCascade" in unsupportedDirectOnePlatformMethods
        }
        if (disabled) {
            if (!allowDesktopFallback) {
                throw toDirectCloudRpcError("start conversation", "disabled")
            }
            return null
        }
        val startMs = currentTimeMillis()
        val resolvedProjectId = resolveCachedCloudProjectId(cloudProjectId, workspaceUri)
        val envOutcome = try {
            ensureThreePVmDirect(projectId = resolvedProjectId, maxWaitMs = directCloudEnsureEnvMaxWaitMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            DirectThreePVmOutcome(
                vmId = null,
                isConnected = false,
                lastErrorReason = if (isTransportTimeoutError(e)) "timeout" else (e.message ?: e::class.simpleName),
                timedOut = isTransportTimeoutError(e),
            )
        }
        val envReason = envOutcome.lastErrorReason.orEmpty()
        if (envReason == "no-cookie" || envReason.startsWith("auth-401") || envReason.startsWith("auth-403")) {
            if (!allowDesktopFallback) {
                throw toDirectCloudRpcError("start conversation", envReason)
            }
            return null
        }
        if (envOutcome.vmId != null && !envOutcome.isConnected) {
            logStepSyncDiag(
                "CloudStartSend(directCloud) env not ready reason=${envOutcome.lastErrorReason ?: "timeout"} t=${currentTimeMillis() - startMs}ms"
            )
            if (!allowDesktopFallback) {
                throw toDirectCloudRpcError(
                    operation = "set up cloud environment",
                    reason = envOutcome.lastErrorReason ?: "timeout",
                    timedOut = envOutcome.timedOut || envOutcome.lastErrorReason == "timeout",
                )
            }
            return null
        }

        var activeVmId: String? = if (envOutcome.isConnected) envOutcome.vmId else null
        val effectivePermission = (permissionPreset ?: AgentPermissionPreset.INHERIT_GLOBAL)
            .resolveForRuntime(isRemote = true)
        val resolvedCloudModelId = resolveDirectCloudModelId(
            requestedModelId = modelId,
            isModelAlias = isModelAlias,
        )

        fun buildRequestBodies(vmId: String?): Pair<ByteArray, ByteArray> {
            // Match Chrome `threePOnly`: omit `workspace_uris` when routing via Cloud `project_id` or `ace_vm_id`
            // so stale local/virtual paths never trigger HTTP 400 on OnePlatform.
            val wsUris = if (resolvedProjectId == null && vmId == null &&
                workspaceUri.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(workspaceUri)
            ) {
                listOf(workspaceUri)
            } else {
                emptyList()
            }
            val withConfig = DirectOnePlatformCodec.encodeStartCascadeRequest(
                initialPrompt = message,
                attachments = attachments,
                modelId = resolvedCloudModelId,
                isModelAlias = isModelAlias && resolvedCloudModelId != null,
                permissionPreset = effectivePermission,
                projectId = resolvedProjectId,
                aceVmId = vmId,
                workspaceUris = wsUris,
                includeConfigOverrides = true,
            )
            val withoutConfig = DirectOnePlatformCodec.encodeStartCascadeRequest(
                initialPrompt = message,
                attachments = attachments,
                modelId = null,
                isModelAlias = false,
                permissionPreset = null,
                projectId = resolvedProjectId,
                aceVmId = vmId,
                workspaceUris = wsUris,
                includeConfigOverrides = false,
            )
            return withConfig to withoutConfig
        }

        suspend fun dispatchStartOnce(vmId: String?): DirectOnePlatformUnaryResult {
            val (reqWithConfig, reqWithoutConfig) = buildRequestBodies(vmId)
            var res = callDirectOnePlatformUnary(
                rpcMethod = "StartCascade",
                requestBody = reqWithConfig,
                perCallTimeoutMs = 30_000L,
            )
            val initialReason = when (val first = res) {
                is DirectOnePlatformUnaryResult.Ok -> null
                is DirectOnePlatformUnaryResult.NotFound -> first.detail
                is DirectOnePlatformUnaryResult.Unavailable -> first.reason
            }
            if (initialReason != null &&
                isDirectOnePlatformInvalidArgumentReason(initialReason) &&
                !reqWithConfig.contentEquals(reqWithoutConfig)
            ) {
                res = callDirectOnePlatformUnary(
                    rpcMethod = "StartCascade",
                    requestBody = reqWithoutConfig,
                    perCallTimeoutMs = 30_000L,
                )
            }
            return res
        }

        return try {
            var res = dispatchStartOnce(activeVmId)
            var failReason = when (val current = res) {
                is DirectOnePlatformUnaryResult.Ok -> null
                is DirectOnePlatformUnaryResult.NotFound -> current.detail
                is DirectOnePlatformUnaryResult.Unavailable -> current.reason
            }
            if (failReason != null && isDirectOnePlatformPreconditionReason(failReason)) {
                val priorVmId = activeVmId
                if (priorVmId != null) {
                    val settleMs = minOf(1_200L, maxOf(0L, directCloudEnsureEnvPollIntervalMs * 2L))
                    if (settleMs > 0L) delay(settleMs)
                    val reverified = ensureThreePVmDirect(
                        projectId = resolvedProjectId,
                        initialVmId = priorVmId,
                        maxWaitMs = minOf(directCloudEnsureEnvMaxWaitMs, 15_000L),
                    )
                    if (reverified.isConnected && !reverified.vmId.isNullOrEmpty()) {
                        activeVmId = reverified.vmId
                        res = dispatchStartOnce(activeVmId)
                        failReason = when (val retryRes = res) {
                            is DirectOnePlatformUnaryResult.Ok -> null
                            is DirectOnePlatformUnaryResult.NotFound -> retryRes.detail
                            is DirectOnePlatformUnaryResult.Unavailable -> retryRes.reason
                        }
                    }
                    if (failReason != null && isDirectOnePlatformPreconditionReason(failReason)) {
                        activeVmId?.let { cancelOrphanedThreePVmDirect(it) }
                        activeVmId = null
                        res = dispatchStartOnce(null)
                    }
                } else {
                    val retryEnv = ensureThreePVmDirect(
                        projectId = resolvedProjectId,
                        maxWaitMs = minOf(directCloudEnsureEnvMaxWaitMs, 30_000L),
                    )
                    if (retryEnv.isConnected && !retryEnv.vmId.isNullOrEmpty()) {
                        activeVmId = retryEnv.vmId
                        res = dispatchStartOnce(activeVmId)
                    }
                }
            }
            when (res) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    val returnedId = DirectOnePlatformCodec.decodeStartCascadeResponse(res.payload)
                    if (!returnedId.isNullOrEmpty()) {
                        recordQualifiedCloudConversationId(returnedId)
                        logStepSyncDiag(
                            "CloudStartSend(directCloud) OK cid=${returnedId.take(28)} att=${attachments.size} vm=${activeVmId?.take(12) ?: "none"} t=${currentTimeMillis() - startMs}ms"
                        )
                        returnedId
                    } else {
                        activeVmId?.let { cancelOrphanedThreePVmDirect(it) }
                        if (!allowDesktopFallback) {
                            throw toDirectCloudRpcError("start conversation", "empty-conversation-id")
                        }
                        null
                    }
                }
                is DirectOnePlatformUnaryResult.NotFound -> {
                    activeVmId?.let { cancelOrphanedThreePVmDirect(it) }
                    logStepSyncDiag(
                        "CloudStartSend(directCloud) failed reason=${res.detail} proj=${resolvedProjectId?.take(12) ?: "standalone"} vm=${activeVmId?.take(12) ?: "none"} t=${currentTimeMillis() - startMs}ms"
                    )
                    if (!allowDesktopFallback) {
                        throw toDirectCloudRpcError("start conversation", res.detail)
                    }
                    null
                }
                is DirectOnePlatformUnaryResult.Unavailable -> {
                    activeVmId?.let { cancelOrphanedThreePVmDirect(it) }
                    logStepSyncDiag(
                        "CloudStartSend(directCloud) failed reason=${res.reason} proj=${resolvedProjectId?.take(12) ?: "standalone"} vm=${activeVmId?.take(12) ?: "none"} t=${currentTimeMillis() - startMs}ms"
                    )
                    if (!allowDesktopFallback) {
                        throw toDirectCloudRpcError("start conversation", res.reason, timedOut = res.reason == "timeout")
                    }
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AntigravityRpcError) {
            if (!allowDesktopFallback) throw e
            null
        } catch (e: Throwable) {
            activeVmId?.let { cancelOrphanedThreePVmDirect(it) }
            val detail = (e.message ?: e::class.simpleName ?: "error").take(80)
            logStepSyncDiag("CloudStartSend(directCloud) failed err=$detail t=${currentTimeMillis() - startMs}ms")
            if (!allowDesktopFallback) {
                throw toDirectCloudRpcError("start conversation", detail, timedOut = isTransportTimeoutError(e))
            }
            null
        }
    }

    private suspend fun tryHandleInteractionDirectCloud(
        payload: CascadeUserInteractionPayload,
        isCloudHint: Boolean = false,
    ): Boolean {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return false
        if (!isKnownCloudCascade(payload.cascadeId, isCloud = isCloudHint)) return false
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        val disabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported || "HandleCascadeUserInteraction" in unsupportedDirectOnePlatformMethods
        }
        if (disabled) {
            if (!allowDesktopFallback) throw toDirectCloudRpcError("submit interaction", "disabled")
            return false
        }
        val candidates = buildDirectCloudConversationCandidates(payload.cascadeId)
        if (candidates.isEmpty()) {
            if (!allowDesktopFallback) throw toDirectCloudRpcError("submit interaction", "http-404:conversation-not-found")
            return false
        }
        val startMs = currentTimeMillis()
        var lastReason = "not-found"
        var allNotFound = true
        for (candidate in candidates) {
            val reqBytes = DirectOnePlatformCodec.encodeHandleCascadeUserInteractionRequest(
                conversationId = candidate,
                payload = payload,
            )
            try {
                when (
                    val res = callDirectOnePlatformUnary(
                        rpcMethod = "HandleCascadeUserInteraction",
                        requestBody = reqBytes,
                        perCallTimeoutMs = 15_000L,
                        allowNotFoundOn400 = true,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        recordDirectCloudConversationMatch(payload.cascadeId, candidate)
                        logStepSyncDiag("CloudInteraction(directCloud) OK cid=${payload.cascadeId.take(28)} step=${payload.stepIndex} t=${currentTimeMillis() - startMs}ms")
                        return true
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> lastReason = res.detail
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        allNotFound = false
                        lastReason = res.reason
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                allNotFound = false
                lastReason = (e.message ?: e::class.simpleName ?: "error").take(80)
                break
            }
        }
        if (allNotFound && lastReason.startsWith("http-404") && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            markDirectCloudCascadeMissing(payload.cascadeId)
        }
        logStepSyncDiag("CloudInteraction(directCloud) failed cid=${payload.cascadeId.take(28)} reason=$lastReason t=${currentTimeMillis() - startMs}ms")
        if (!allowDesktopFallback) {
            throw toDirectCloudRpcError("submit interaction", lastReason, timedOut = lastReason == "timeout")
        }
        return false
    }

    private suspend fun tryUpsertConversationConfigDirectCloud(
        cascadeId: String,
        pinned: Boolean? = null,
        archived: Boolean? = null,
        title: String? = null,
        lastUserViewTimeEpochMs: Long? = null,
    ): Boolean {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return false
        if (!isKnownCloudCascade(cascadeId)) return false
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        val disabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported || "UpsertConversationConfig" in unsupportedDirectOnePlatformMethods
        }
        if (disabled) {
            if (!allowDesktopFallback) throw toDirectCloudRpcError("update conversation", "disabled")
            return false
        }
        val candidates = buildDirectCloudConversationCandidates(cascadeId)
        if (candidates.isEmpty()) {
            if (!allowDesktopFallback) throw toDirectCloudRpcError("update conversation", "http-404:conversation-not-found")
            return false
        }
        val startMs = currentTimeMillis()
        var lastReason = "not-found"
        for (candidate in candidates) {
            val reqBytes = DirectOnePlatformCodec.encodeUpsertConversationConfigRequest(
                interactionId = candidate,
                pinned = pinned,
                archived = archived,
                title = title,
                lastUserViewTimeEpochMs = lastUserViewTimeEpochMs,
            )
            try {
                when (
                    val res = callDirectOnePlatformUnary(
                        rpcMethod = "UpsertConversationConfig",
                        requestBody = reqBytes,
                        perCallTimeoutMs = 8_000L,
                        allowNotFoundOn400 = true,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        recordDirectCloudConversationMatch(cascadeId, candidate)
                        logStepSyncDiag("CloudConfig(directCloud) OK cid=${cascadeId.take(28)} t=${currentTimeMillis() - startMs}ms")
                        return true
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> lastReason = res.detail
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        lastReason = res.reason
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastReason = (e.message ?: e::class.simpleName ?: "error").take(80)
                break
            }
        }
        logStepSyncDiag("CloudConfig(directCloud) failed cid=${cascadeId.take(28)} reason=$lastReason t=${currentTimeMillis() - startMs}ms")
        if (!allowDesktopFallback) {
            throw toDirectCloudRpcError("update conversation", lastReason, timedOut = lastReason == "timeout")
        }
        return false
    }

    private suspend fun tryDeleteConversationDirectCloud(cascadeId: String): Boolean {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return false
        if (!isKnownCloudCascade(cascadeId)) return false
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        val disabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported || "DeleteConversation" in unsupportedDirectOnePlatformMethods
        }
        if (disabled) {
            if (!allowDesktopFallback) throw toDirectCloudRpcError("delete conversation", "disabled")
            return false
        }
        val candidates = buildDirectCloudConversationCandidates(cascadeId)
        if (candidates.isEmpty()) {
            if (!allowDesktopFallback) throw toDirectCloudRpcError("delete conversation", "http-404:conversation-not-found")
            return false
        }
        val startMs = currentTimeMillis()
        var lastReason = "not-found"
        for (candidate in candidates) {
            val reqBytes = DirectOnePlatformCodec.encodeDeleteConversationRequest(conversationId = candidate)
            try {
                when (
                    val res = callDirectOnePlatformUnary(
                        rpcMethod = "DeleteConversation",
                        requestBody = reqBytes,
                        perCallTimeoutMs = 8_000L,
                        allowNotFoundOn400 = true,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        recordDirectCloudConversationMatch(cascadeId, candidate)
                        logStepSyncDiag("CloudDelete(directCloud) OK cid=${cascadeId.take(28)} t=${currentTimeMillis() - startMs}ms")
                        return true
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> lastReason = res.detail
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        lastReason = res.reason
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastReason = (e.message ?: e::class.simpleName ?: "error").take(80)
                break
            }
        }
        logStepSyncDiag("CloudDelete(directCloud) failed cid=${cascadeId.take(28)} reason=$lastReason t=${currentTimeMillis() - startMs}ms")
        if (!allowDesktopFallback) {
            throw toDirectCloudRpcError("delete conversation", lastReason, timedOut = lastReason == "timeout")
        }
        return false
    }

    private suspend fun tryStreamAgentStateUpdatesDirectCloud(
        cascadeId: String,
        initialSteps: List<CascadeStep>,
        onUpdate: suspend (AgentStateLiveUpdate) -> Unit,
    ): Boolean {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return false
        val disabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported || "StreamAgentStateUpdates" in unsupportedDirectOnePlatformMethods
        }
        if (disabled) return false
        val normalizedRelayOrigin = SapisidHashGenerator.normalizeOrigin(relayOrigin)
        val aicodeOrigin = SapisidHashGenerator.aicodeFirstPartyOrigin(normalizedRelayOrigin) ?: return false
        val initialCookie = currentSessionCookieHeader()?.trim().orEmpty()
        if (initialCookie.isEmpty()) return false
        val isLoopback = SapisidHashGenerator.isLoopbackOrigin(aicodeOrigin)
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        val url = "$aicodeOrigin${SapisidHashGenerator.REMOTE_AGENT_PROXY_SERVICE_PREFIX}/StreamAgentStateUpdates"
        val candidates = buildDirectCloudConversationCandidates(cascadeId)
        if (candidates.isEmpty()) return false

        var activeApiKey = stateMutex.withLock { currentRelayApiKey }?.takeIf { it.isNotEmpty() }
            ?: ensureRelayWebApiKey()
        val authUser = stateMutex.withLock { currentAuthUser }

        val stepsByIndex = LinkedHashMap<Int, CascadeStep>(initialSteps.size + 16)
        for (s in initialSteps) stepsByIndex[s.stepIndex] = s
        var reportedTotalLength: Int? = null
        var hasAppliedInitialStepsSnapshot = false
        val firstInitialIdx = initialSteps.firstOrNull()?.stepIndex ?: -1
        val lastInitialIdx = initialSteps.lastOrNull()?.stepIndex ?: -1
        val hasContiguousInitialSlice = initialSteps.size >= 16 &&
            firstInitialIdx >= 0 &&
            lastInitialIdx == firstInitialIdx + initialSteps.size - 1
        val startIndex = if (hasContiguousInitialSlice) {
            max(firstInitialIdx, lastInitialIdx - 15)
        } else {
            null
        }

        fun wireRunStatus(status: CortexStepStatus?, fullyIdle: Boolean): String? = when (status) {
            CortexStepStatus.IN_PROGRESS, CortexStepStatus.PENDING -> "CASCADE_RUN_STATUS_RUNNING"
            CortexStepStatus.WAITING, CortexStepStatus.BLOCKED -> "CASCADE_RUN_STATUS_WAITING_FOR_USER"
            CortexStepStatus.CANCELLED -> "CASCADE_RUN_STATUS_CANCELED"
            CortexStepStatus.DONE -> "CASCADE_RUN_STATUS_IDLE"
            else -> if (fullyIdle) "CASCADE_RUN_STATUS_IDLE" else null
        }

        for (candidate in candidates) {
            val reqBytes = DirectOnePlatformCodec.encodeStreamAgentStateUpdatesRequest(
                conversationId = candidate,
                trajectoryVerbosity = 2,
                startIndex = startIndex,
            )
            var emittedAnyFrame = false
            var tryNextCandidate = false
            var abortDirect = false
            var retryWithNewKey = false
            var retryWithRenewedSession = false
            var retryableFailure = false

            suspend fun runOnce(apiKey: String?, allowKeyRefresh: Boolean, allowSilentRenewal: Boolean) {
                val headersMap = SapisidHashGenerator.buildRemoteAgentOnePlatformHeaders(
                    cookieHeader = currentSessionCookieHeader().orEmpty(),
                    origin = normalizedRelayOrigin,
                    authUser = authUser,
                    apiKey = apiKey,
                    timestampSeconds = currentTimeMillis() / 1000L,
                )
                interactiveStreamHttpClient.preparePost(url) {
                    headersMap.forEach { (k, v) ->
                        if (!k.equals("Content-Type", ignoreCase = true)) header(k, v)
                    }
                    setBody(ByteArrayContent(reqBytes, ContentType.parse("application/x-protobuf")))
                }.execute { response ->
                    recordResponseSetCookies(aicodeOrigin, response)
                    val statusCode = response.status.value
                    val flatHeaders = response.flattenHeaders()
                    val isBase64 = flatHeaders["x-goog-safety-encoding"]?.contains("base64", ignoreCase = true) == true ||
                        flatHeaders["content-transfer-encoding"]?.contains("base64", ignoreCase = true) == true ||
                        flatHeaders["x-content-transfer-encoding"]?.contains("base64", ignoreCase = true) == true
                    if (allowKeyRefresh && (statusCode == 400 || statusCode == 403)) {
                        val rawErrBytes = runCatching { response.bodyAsBytes() }.getOrDefault(ByteArray(0))
                        val errBytes = if (isBase64) {
                            CloudRelayJspbCodec.decodeBase64Flexible(rawErrBytes.decodeToString()) ?: rawErrBytes
                        } else {
                            rawErrBytes
                        }
                        val errText = errBytes.decodeToString(0, minOf(errBytes.size, 2048))
                        if (SapisidHashGenerator.isInvalidApiKeyError(statusCode, errText)) {
                            val refreshedKey = ensureRelayWebApiKey(forceRefresh = true, rejectedKey = apiKey)
                            if (!refreshedKey.isNullOrEmpty() && refreshedKey != apiKey) {
                                activeApiKey = refreshedKey
                                retryWithNewKey = true
                                return@execute
                            }
                        }
                        if (statusCode == 403) {
                            if (allowSilentRenewal && attemptSilentSessionRenewal(reason = "http-403-DirectCloudStream")) {
                                activeApiKey = stateMutex.withLock { currentRelayApiKey } ?: activeApiKey
                                retryWithRenewedSession = true
                                return@execute
                            }
                            if (allowDesktopFallback) {
                                stateMutex.withLock { unsupportedDirectOnePlatformMethods.add("StreamAgentStateUpdates") }
                            }
                            abortDirect = true
                            return@execute
                        }
                        if (statusCode == 400) {
                            tryNextCandidate = true
                            return@execute
                        }
                    }
                    if (statusCode == 403) {
                        if (allowSilentRenewal && attemptSilentSessionRenewal(reason = "http-403-DirectCloudStream")) {
                            activeApiKey = stateMutex.withLock { currentRelayApiKey } ?: activeApiKey
                            retryWithRenewedSession = true
                            return@execute
                        }
                        if (allowDesktopFallback) {
                            stateMutex.withLock { unsupportedDirectOnePlatformMethods.add("StreamAgentStateUpdates") }
                        }
                        abortDirect = true
                        return@execute
                    }
                    if (statusCode == 401) {
                        if (allowSilentRenewal && attemptSilentSessionRenewal(reason = "http-401-DirectCloudStream")) {
                            activeApiKey = stateMutex.withLock { currentRelayApiKey } ?: activeApiKey
                            retryWithRenewedSession = true
                            return@execute
                        }
                        abortDirect = true
                        return@execute
                    }
                    if (statusCode == 501) {
                        stateMutex.withLock { unsupportedDirectOnePlatformMethods.add("StreamAgentStateUpdates") }
                        abortDirect = true
                        return@execute
                    }
                    if (statusCode == 400) {
                        tryNextCandidate = true
                        return@execute
                    }
                    if (statusCode == 404) {
                        val rawErrBytes = runCatching { response.bodyAsBytes() }.getOrDefault(ByteArray(0))
                        val errBytes = if (isBase64) {
                            CloudRelayJspbCodec.decodeBase64Flexible(rawErrBytes.decodeToString()) ?: rawErrBytes
                        } else {
                            rawErrBytes
                        }
                        val statusMsg = ProtobufStepCodec.extractGoogleRpcStatusMessage(errBytes)
                        val errLower = statusMsg.lowercase()
                        val ct = (flatHeaders["x-goog-safety-content-type"] ?: flatHeaders["content-type"])
                            ?.lowercase().orEmpty()
                        val isConvNotFound = errLower.contains("interaction") || errLower.contains("conversation") ||
                            errLower.contains("not_found") || errLower.contains("not found") || ct.contains("protobuf")
                        if (!isConvNotFound && (isLoopback || (allowDesktopFallback && statusMsg.isEmpty()))) {
                            stateMutex.withLock { unsupportedDirectOnePlatformMethods.add("StreamAgentStateUpdates") }
                            abortDirect = true
                        } else {
                            tryNextCandidate = true
                        }
                        return@execute
                    }
                    if (isRetryableDirectOnePlatformStatusCode(statusCode)) {
                        retryableFailure = true
                        return@execute
                    }
                    if (statusCode !in 200..299) {
                        abortDirect = true
                        return@execute
                    }

                    val b64Decoder = StreamingBase64Decoder()
                    val pbParser = DirectOnePlatformCodec.PbStreamFrameParser()
                    val byteChannel = response.bodyAsChannel()
                    val readBuf = ByteArray(16 * 1024)
                    val subtrajWaitingByKey = linkedMapOf<String, List<CascadeStep>>()
                    var latestMainWaiting: List<CascadeStep> = emptyList()

                    fun buildMergedPendingWaiting(sortedSteps: List<CascadeStep>): List<CascadeStep> {
                        val existingMainKeys = sortedSteps
                            .filter { it.isWaitingForUser }
                            .mapTo(HashSet()) { it.waitingInteractionKey }
                        val merged = linkedMapOf<String, CascadeStep>()
                        for (ws in latestMainWaiting) {
                            if (ws.isWaitingForUser && ws.waitingInteractionKey !in existingMainKeys) {
                                merged[ws.waitingInteractionKey] = ws
                            }
                        }
                        for (list in subtrajWaitingByKey.values) {
                            for (ws in list) {
                                if (ws.isWaitingForUser) {
                                    merged[ws.waitingInteractionKey] = ws
                                }
                            }
                        }
                        return merged.values.toList()
                    }

                    while (!byteChannel.isClosedForRead) {
                        val n = byteChannel.readAvailable(readBuf, 0, readBuf.size)
                        if (n <= 0) {
                            if (n < 0) break
                            continue
                        }
                        val decodedChunk = if (isBase64) {
                            b64Decoder.feed(readBuf.copyOf(n))
                        } else {
                            readBuf.copyOf(n)
                        }
                        if (decodedChunk.isEmpty()) continue
                        for (frame in pbParser.feed(decodedChunk)) {
                            when (frame) {
                                is DirectOnePlatformCodec.PbStreamFrameParser.Frame.Message -> {
                                    val resp = DirectOnePlatformCodec.decodeStreamAgentStateUpdatesResponse(
                                        data = frame.payload,
                                        cascadeId = cascadeId,
                                    )
                                    val upd = resp.update ?: continue
                                    if (upd.totalLength != null) reportedTotalLength = upd.totalLength
                                    if (!hasAppliedInitialStepsSnapshot && upd.steps.isNotEmpty() && upd.sawMainTrajectory) {
                                        hasAppliedInitialStepsSnapshot = true
                                        val windowStart = startIndex ?: 0
                                        val maxDecodedIdx = upd.steps.maxOf { it.stepIndex }
                                        val incomingIdxSet = upd.steps.mapTo(HashSet(upd.steps.size * 2)) { it.stepIndex }
                                        stepsByIndex.keys.removeAll { key ->
                                            key in windowStart..maxDecodedIdx && key !in incomingIdxSet
                                        }
                                    }
                                    for (s in upd.steps) {
                                        val prev = stepsByIndex[s.stepIndex]
                                        stepsByIndex[s.stepIndex] = if (s.createdAtEpochMs <= 0L && prev != null && prev.createdAtEpochMs > 0L) {
                                            s.copy(createdAtEpochMs = prev.createdAtEpochMs)
                                        } else {
                                            s
                                        }
                                    }
                                    if (upd.mainWaitingSteps.isNotEmpty() || upd.sawMainTrajectory) {
                                        latestMainWaiting = upd.mainWaitingSteps
                                    }
                                    if (upd.hasSubtrajectoryUpdates) {
                                        for ((k, list) in upd.subtrajectoryWaitingStepsByKey) {
                                            if (list.isEmpty()) subtrajWaitingByKey.remove(k) else subtrajWaitingByKey[k] = list
                                        }
                                    }
                                    val totalLen = reportedTotalLength
                                    if (totalLen != null && totalLen >= 0) {
                                        stepsByIndex.keys.removeAll { it >= totalLen }
                                    }
                                    val waitingUpdated = upd.hasSubtrajectoryUpdates || upd.mainWaitingSteps.isNotEmpty()
                                    if (upd.steps.isNotEmpty() || upd.sawMainTrajectory || upd.runStatus != null || waitingUpdated) {
                                        if (!emittedAnyFrame) {
                                            emittedAnyFrame = true
                                            recordDirectCloudConversationMatch(cascadeId, candidate)
                                        }
                                        val sorted = stepsByIndex.values.sortedBy { it.stepIndex }
                                        val complete = (totalLen != null && sorted.size >= totalLen) ||
                                            (upd.sawMainTrajectory && (totalLen == 0 || (totalLen == null && sorted.isEmpty())))
                                        val pendingWaiting = buildMergedPendingWaiting(sorted)
                                        onUpdate(
                                            AgentStateLiveUpdate(
                                                cascadeId = cascadeId,
                                                steps = sorted,
                                                totalLength = totalLen,
                                                runStatus = if (pendingWaiting.isNotEmpty()) {
                                                    "CASCADE_RUN_STATUS_WAITING_FOR_USER"
                                                } else {
                                                    wireRunStatus(upd.runStatus, upd.fullyIdle)
                                                },
                                                isSnapshotComplete = complete,
                                                pendingWaitingSteps = pendingWaiting,
                                                hasWaitingStepsUpdate = waitingUpdated || upd.sawMainTrajectory,
                                            )
                                        )
                                    }
                                }
                                is DirectOnePlatformCodec.PbStreamFrameParser.Frame.Status -> {
                                    if ((frame.status.code == 5 || frame.status.code == 3) && !emittedAnyFrame) {
                                        tryNextCandidate = true
                                    } else if (frame.status.code in setOf(4, 8, 13, 14) && !emittedAnyFrame) {
                                        retryableFailure = true
                                    } else if (frame.status.code == 12 && !emittedAnyFrame) {
                                        stateMutex.withLock { unsupportedDirectOnePlatformMethods.add("StreamAgentStateUpdates") }
                                        abortDirect = true
                                    } else if ((frame.status.code == 7 || frame.status.code == 16) && !emittedAnyFrame) {
                                        if (frame.status.code == 7 && allowDesktopFallback) {
                                            stateMutex.withLock { unsupportedDirectOnePlatformMethods.add("StreamAgentStateUpdates") }
                                        }
                                        abortDirect = true
                                    }
                                }
                            }
                        }
                        if (pbParser.isInvalid) {
                            abortDirect = true
                            break
                        }
                    }
                    if (isBase64) {
                        val trailing = b64Decoder.flush()
                        if (trailing.isNotEmpty()) {
                            for (frame in pbParser.feed(trailing)) {
                                if (frame is DirectOnePlatformCodec.PbStreamFrameParser.Frame.Message) {
                                    val resp = DirectOnePlatformCodec.decodeStreamAgentStateUpdatesResponse(frame.payload, cascadeId)
                                    val upd = resp.update ?: continue
                                    if (upd.totalLength != null) reportedTotalLength = upd.totalLength
                                    for (s in upd.steps) stepsByIndex[s.stepIndex] = s
                                    if (upd.steps.isNotEmpty() || upd.sawMainTrajectory || upd.runStatus != null) {
                                        if (!emittedAnyFrame) {
                                            emittedAnyFrame = true
                                            recordDirectCloudConversationMatch(cascadeId, candidate)
                                        }
                                        val sorted = stepsByIndex.values.sortedBy { it.stepIndex }
                                        onUpdate(
                                            AgentStateLiveUpdate(
                                                cascadeId = cascadeId,
                                                steps = sorted,
                                                totalLength = reportedTotalLength,
                                                runStatus = wireRunStatus(upd.runStatus, upd.fullyIdle),
                                                isSnapshotComplete = (reportedTotalLength != null && sorted.size >= (reportedTotalLength ?: 0)) ||
                                                    (upd.sawMainTrajectory && (reportedTotalLength == 0 || (reportedTotalLength == null && sorted.isEmpty()))),
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val maxStreamRetries = 3
            for (streamAttempt in 0..maxStreamRetries) {
                tryNextCandidate = false
                abortDirect = false
                retryableFailure = false
                retryWithRenewedSession = false
                try {
                    runOnce(
                        apiKey = activeApiKey,
                        allowKeyRefresh = streamAttempt == 0,
                        allowSilentRenewal = streamAttempt == 0,
                    )
                    if (retryWithNewKey || retryWithRenewedSession) {
                        val wasKeyRetry = retryWithNewKey
                        retryWithNewKey = false
                        retryWithRenewedSession = false
                        runOnce(
                            apiKey = activeApiKey,
                            allowKeyRefresh = false,
                            allowSilentRenewal = wasKeyRetry,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    if (emittedAnyFrame) return true
                    retryableFailure = true
                }
                if (emittedAnyFrame) return true
                if (retryableFailure && streamAttempt < maxStreamRetries) {
                    delayDirectCloudRetryBackoff(streamAttempt + 1)
                    continue
                }
                break
            }

            if (emittedAnyFrame) return true
            if (abortDirect) return false
            if (!tryNextCandidate) return false
        }
        val shouldMarkMissing = stateMutex.withLock {
            !directOnePlatformCloudUnsupported && "StreamAgentStateUpdates" !in unsupportedDirectOnePlatformMethods
        }
        if (shouldMarkMissing) {
            markDirectCloudCascadeMissing(cascadeId)
        }
        return false
    }

    public suspend fun fetchAllTrajectorySteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        existingSteps: List<CascadeStep> = emptyList(),
        isBackgroundPreload: Boolean = false,
        preferTailOnly: Boolean = false,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)? = null,
        onPartialStatus: (suspend (CortexStepStatus?, Int?) -> Unit)? = null,
    ): List<CascadeStep> {
        val allowNonCriticalRepair = !isBackgroundPreload
        val isRemoteCloud = isKnownCloudCascade(cascadeId, isCloud = isCloud)

        // Direct OnePlatform Cloud (`aicode.clients6.google.com` -> `GetConversation` with 3x backoff retry):
        // Cloud conversations never fall back to Desktop Relay unless `shouldFallbackCloudToDesktopRelay()` is true.
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isRemoteCloud) {
            val directOutcome = fetchStepsViaDirectOnePlatformCloud(
                cascadeId = cascadeId,
                knownStepCount = knownStepCount,
                existingSteps = existingSteps,
                isBackgroundPreload = isBackgroundPreload,
                onPartialSteps = onPartialSteps,
                onPartialStatus = onPartialStatus,
            )
            when (directOutcome) {
                is DirectCloudStepsOutcome.Loaded -> return directOutcome.outcome.steps
                is DirectCloudStepsOutcome.Fallback -> {
                    val reason = directOutcome.reason
                    if (reason == "no-cookie" || reason.startsWith("auth-401")) {
                        throw AntigravityRpcError.Unauthorized(
                            "Google Sign-In session expired while loading this Cloud conversation. Please sign in again.",
                        )
                    }
                    if (directOutcome.timedOut || reason == "timeout") {
                        throw AntigravityRpcError.HttpError(
                            504,
                            "Antigravity Cloud timed out while loading this conversation. Tap Retry — cold Cloud conversations may need an extra moment to wake up.",
                        )
                    }
                    if (!shouldFallbackCloudToDesktopRelay()) {
                        if (reason.startsWith("auth-403")) {
                            // Google OnePlatform returns HTTP 401 (UNAUTHENTICATED) for expired sessions/cookies,
                            // whereas HTTP 403 (PERMISSION_DENIED) on GetConversation indicates resource-level denial
                            // (e.g. deleted Cloud Automation/conversation or mismatched ID). Do NOT trigger global re-auth
                            // unless the session has never been verified AND the error explicitly states auth expiration.
                            if (!hasDirectCloudSessionBeenVerified() && isExplicitSessionAuthExpired403Reason(reason)) {
                                throw AntigravityRpcError.Unauthorized(
                                    "Google Cloud session authorization failed (403) while loading this conversation. Please sign in to Google again.",
                                )
                            }
                            throw AntigravityRpcError.HttpError(
                                403,
                                formatDirectCloud403ConversationError("loading this conversation", reason),
                            )
                        }
                        if (reason.startsWith("http-404") || reason == "not-found") {
                            throw AntigravityRpcError.HttpError(
                                404,
                                "This Cloud conversation could not be found on Antigravity Cloud ($reason).",
                            )
                        }
                        throw AntigravityRpcError.HttpError(
                            502,
                            "Could not load conversation from Antigravity Cloud ($reason). Tap Retry to reload.",
                        )
                    }
                }
            }
        }

        val pinnedTarget = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId)
        } else {
            null
        }
        val primaryTarget = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            selectReachableRelayUuid(pinnedTarget ?: instanceUuidOverride, allowCrossHostFailover = isRemoteCloud)
        } else {
            instanceUuidOverride
        }

        var primaryError: Throwable? = null
        if (channel != RemoteConnectionChannel.CLOUD_RELAY || primaryTarget != null) {
            if (!isRemoteCloud && existingSteps.size >= 2) {
                try {
                    val incremental = tryFetchIncrementalBinaryDelta(
                        cascadeId = cascadeId,
                        existingSteps = existingSteps,
                        knownStepCount = knownStepCount,
                        targetUuid = primaryTarget,
                        allowNonCriticalRepair = allowNonCriticalRepair,
                    )
                    if (!incremental.isNullOrEmpty()) {
                        val wakeKey = "${primaryTarget ?: "direct"}|$cascadeId"
                        stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                        return incremental
                    }
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Fall through to full fetch below
                }
            }
            try {
                val outcome = fetchStepsFromSingleInstance(
                    cascadeId = cascadeId,
                    knownStepCount = knownStepCount,
                    isRemoteCloud = isRemoteCloud,
                    targetUuid = primaryTarget,
                    allowNonCriticalRepair = allowNonCriticalRepair,
                    existingStepsCount = existingSteps.size,
                    isBackgroundPreload = isBackgroundPreload,
                    isPeerProbe = false,
                    preferTailOnly = preferTailOnly,
                    onPartialSteps = onPartialSteps,
                )
                if (outcome.steps.isNotEmpty()) {
                    recordPinnedInstanceForCascade(cascadeId, primaryTarget)
                    return outcome.steps
                }
                if (isRemoteCloud && outcome.authoritativeEmpty) {
                    recordPinnedInstanceForCascade(cascadeId, primaryTarget)
                    return emptyList()
                }
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                primaryError = e
            }
        } else {
            primaryError = AntigravityRpcError.HttpError(503, "Selected Antigravity Desktop host is offline")
        }

        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val probedUuids = mutableSetOf<String>()
            primaryTarget?.let { probedUuids.add(it) }

            suspend fun probePeers(instances: List<RelayInstanceInfo>): List<CascadeStep>? {
                val seedUuid = primaryTarget ?: instanceUuidOverride ?: currentResolvedInstanceUuid()
                    ?: targetInstanceIdentifier.takeIf { instanceUuidOverride == null && !isWildcardRelayIdentifier(it) }
                val familySeed = instances.firstOrNull { it.uuid == seedUuid }?.name
                    ?: if (instanceUuidOverride == null) {
                        currentResolvedInstanceUuid()?.let { resId -> instances.firstOrNull { it.uuid == resId }?.name }
                            ?: targetInstanceIdentifier.takeIf { !isWildcardRelayIdentifier(it) }.orEmpty()
                    } else {
                        ""
                    }
                val peers = stateMutex.withLock {
                    val nowMs = currentTimeMillis()
                    instances.filter { inst ->
                        inst.status.isReachable &&
                            inst.uuid !in probedUuids &&
                            !isRelayInstanceInDeadCooldownLocked(inst.uuid, nowMs) &&
                            !isRelayInstanceInTimeoutCooldownLocked(inst.uuid, nowMs) &&
                            (isRemoteCloud || inst.uuid == seedUuid || (familySeed.isNotEmpty() && inst.sameHostFamily(familySeed)))
                    }
                }
                if (peers.isEmpty()) return null
                for (peer in peers) probedUuids.add(peer.uuid)

                // Probe multi-window peers in parallel (bounded batch of 3), cancelling losers as soon as
                // the first peer returns steps so multi-window Macs never serialize 3x fallback chains.
                for (batch in peers.chunked(3)) {
                    if (batch.size == 1) {
                        val peer = batch.first()
                        try {
                            val peerOutcome = fetchStepsFromSingleInstance(
                                cascadeId = cascadeId,
                                knownStepCount = knownStepCount,
                                isRemoteCloud = isRemoteCloud,
                                targetUuid = peer.uuid,
                                allowNonCriticalRepair = allowNonCriticalRepair,
                                existingStepsCount = existingSteps.size,
                                isBackgroundPreload = isBackgroundPreload,
                                isPeerProbe = true,
                                preferTailOnly = preferTailOnly,
                                onPartialSteps = onPartialSteps,
                            )
                            if (peerOutcome.steps.isNotEmpty()) {
                                recordPinnedInstanceForCascade(cascadeId, peer.uuid)
                                if (instanceUuidOverride == null && !isRemoteCloud) {
                                    stateMutex.withLock { resolvedInstanceUuidState = peer.uuid }
                                }
                                return peerOutcome.steps
                            }
                            if (isRemoteCloud && peerOutcome.authoritativeEmpty) {
                                recordPinnedInstanceForCascade(cascadeId, peer.uuid)
                                return emptyList()
                            }
                        } catch (e: AntigravityRpcError.Unauthorized) {
                            throw e
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (primaryError == null || primaryTarget == null) primaryError = e
                        }
                        continue
                    }

                    val winner = CompletableDeferred<Pair<String, SingleInstanceFetchOutcome>>()
                    var unauthorizedErr: AntigravityRpcError.Unauthorized? = null
                    var batchFallbackErr: Throwable? = null
                    val errMutex = Mutex()
                    coroutineScope {
                        val jobs = batch.map { peer ->
                            launch {
                                try {
                                    val peerOutcome = fetchStepsFromSingleInstance(
                                        cascadeId = cascadeId,
                                        knownStepCount = knownStepCount,
                                        isRemoteCloud = isRemoteCloud,
                                        targetUuid = peer.uuid,
                                        allowNonCriticalRepair = allowNonCriticalRepair,
                                        existingStepsCount = existingSteps.size,
                                        isBackgroundPreload = isBackgroundPreload,
                                        isPeerProbe = true,
                                        preferTailOnly = preferTailOnly,
                                        onPartialSteps = onPartialSteps,
                                    )
                                    if (peerOutcome.steps.isNotEmpty() || (isRemoteCloud && peerOutcome.authoritativeEmpty)) {
                                        winner.complete(peer.uuid to peerOutcome)
                                    }
                                } catch (e: AntigravityRpcError.Unauthorized) {
                                    errMutex.withLock { if (unauthorizedErr == null) unauthorizedErr = e }
                                    winner.completeExceptionally(e)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    errMutex.withLock { if (batchFallbackErr == null) batchFallbackErr = e }
                                }
                            }
                        }
                        val watcher = launch {
                            jobs.forEach { it.join() }
                            if (!winner.isCompleted) {
                                winner.cancel()
                            }
                        }
                        val won = try {
                            winner.await()
                        } catch (e: AntigravityRpcError.Unauthorized) {
                            jobs.forEach { it.cancel() }
                            watcher.cancel()
                            throw e
                        } catch (_: CancellationException) {
                            if (!currentCoroutineContext().isActive) {
                                jobs.forEach { it.cancel() }
                                watcher.cancel()
                                throw CancellationException("Peer probe cancelled")
                            }
                            null
                        }
                        jobs.forEach { it.cancel() }
                        watcher.cancel()

                        unauthorizedErr?.let { throw it }
                        if (won != null) {
                            val (winUuid, winOutcome) = won
                            recordPinnedInstanceForCascade(cascadeId, winUuid)
                            if (winOutcome.steps.isNotEmpty() && instanceUuidOverride == null && !isRemoteCloud) {
                                stateMutex.withLock { resolvedInstanceUuidState = winUuid }
                            }
                            return@coroutineScope winOutcome.steps
                        }
                        if (batchFallbackErr != null && (primaryError == null || primaryTarget == null)) {
                            primaryError = batchFallbackErr
                        }
                        null
                    }?.let { return it }
                }
                return null
            }

            val cachedInstances = currentCachedRelayInstances()
            if (cachedInstances.isNotEmpty()) {
                probePeers(cachedInstances)?.let { return it }
            }

            val isClientCloudStreamTimeout = isRemoteCloud &&
                primaryError is AntigravityRpcError.HttpError &&
                (primaryError as AntigravityRpcError.HttpError).statusCode == 504 &&
                (primaryError as AntigravityRpcError.HttpError).body.contains(CLOUD_STREAM_TIMEOUT_DIAGNOSTIC_PREFIX)
            val shouldRefreshInstances = !isBackgroundPreload && !isClientCloudStreamTimeout && (
                cachedInstances.isEmpty() ||
                    (!isRemoteCloud && primaryError == null) ||
                    (primaryError is AntigravityRpcError.HttpError && (
                        (primaryError as AntigravityRpcError.HttpError).statusCode in setOf(502, 503, 504) ||
                            ProtocolCompatibilityEngine.isInstanceNotRegisteredError(primaryError!!) ||
                            (!isRemoteCloud && (primaryError as AntigravityRpcError.HttpError).statusCode == 404)
                        ))
                )
            if (shouldRefreshInstances) {
                val refreshedRaw = runCatching {
                    withSafeTimeoutOrNull(4_000L) { listRelayInstances(timeoutMs = 3_500L) }
                }.getOrNull().orEmpty()
                if (refreshedRaw.isNotEmpty()) {
                    val refreshed = stateMutex.withLock {
                        val filtered = applyHealthCooldownsLocked(refreshedRaw, respectDeadCooldown = true)
                        cachedRelayInstances = filtered
                        recordRelayInstanceVersionsLocked(filtered)
                        filtered
                    }
                    probePeers(refreshed)?.let { return it }
                }
            }
        }
        // Recovery for bare-UUID Cloud conversations initially classified as local (`isCloud == false`):
        // if every reachable Mac window confirmed `404: trajectory not found`, try a single 1-hop
        // Direct OnePlatform `GetConversation` lookup (`v1/default/jetski_remote_agents_3p_devbox/<uuid>`).
        val finalErr = primaryError
        if (channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !isRemoteCloud &&
            !stateMutex.withLock { directOnePlatformCloudUnsupported } &&
            finalErr != null &&
            ProtocolCompatibilityEngine.isTrajectoryNotFoundError(finalErr)
        ) {
            val recovered = fetchStepsViaDirectOnePlatformCloud(
                cascadeId = cascadeId,
                knownStepCount = knownStepCount,
                existingSteps = existingSteps,
                isBackgroundPreload = isBackgroundPreload,
                onPartialSteps = onPartialSteps,
            )
            if (recovered is DirectCloudStepsOutcome.Loaded) {
                return recovered.outcome.steps
            }
        }
        finalErr?.let { throw it }
        return emptyList()
    }

    private fun isTransportTimeoutError(error: Throwable?): Boolean {
        if (error == null) return false
        if (error is AntigravityRpcError.HttpError && error.statusCode == 504) return true
        val clsName = error::class.simpleName.orEmpty().lowercase()
        val msg = error.message.orEmpty().lowercase()
        return clsName.contains("timeout") ||
            msg.contains("timed out") ||
            msg.contains("timeout") ||
            msg.contains("-1001")
    }

    private fun logStepSyncDiag(message: String) {
        if (ownsHttpClients) {
            logProtocolDiagnostic(message)
        }
    }

    private suspend fun fetchStepsFromSingleInstance(
        cascadeId: String,
        knownStepCount: Int,
        isRemoteCloud: Boolean,
        targetUuid: String?,
        allowNonCriticalRepair: Boolean = true,
        existingStepsCount: Int = 0,
        isBackgroundPreload: Boolean = false,
        isPeerProbe: Boolean = false,
        preferTailOnly: Boolean = false,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)? = null,
    ): SingleInstanceFetchOutcome {
        val fetchStartMs = currentTimeMillis()
        val cidTag = cascadeId.take(28)
        val targetTag = targetUuid?.take(8) ?: "direct"
        if (!isBackgroundPreload) {
            logStepSyncDiag(
                "StepSync start engine=${platformTransportEngineName()} cid=$cidTag isCloud=$isRemoteCloud known=$knownStepCount existing=$existingStepsCount target=$targetTag peer=$isPeerProbe"
            )
        }
        val wakeKey = "${targetUuid ?: "direct"}|$cascadeId"
        var lastError: Throwable? = null
        var cloudStreamError: Throwable? = null
        var cloudStreamTimedOut = false
        var cloudStreamSawResponse = false
        var cloudStreamWasUnsupported = false
        var didAttemptWake = false
        var didAttemptProtobuf = false
        var didAttemptAgentStream = false
        var cachedTailSteps: List<CascadeStep> = emptyList()

        // Path 0 (Antigravity 2.x Cloud Primary): Remote Cloud (`v1/...`) conversations live on
        // Google's remote backend rather than local `.pb` files, so `GetCascadeTrajectorySteps` /
        // `LoadTrajectory` / `GetCascadeTrajectory` return `not_found: trajectory not found`
        // even for active Cloud chats. `StreamAgentStateUpdates` is the authoritative Antigravity 2.x
        // streaming RPC that delivers live & historical Cloud trajectories.
        if (isRemoteCloud) {
            didAttemptAgentStream = true
            val cloudPrimaryTimeoutMs = when {
                isBackgroundPreload -> 5_000L
                isPeerProbe -> 6_000L
                else -> 12_000L
            }
            val p0StartMs = currentTimeMillis()
            try {
                when (
                    val streamOutcome = fetchStepsViaAgentStateStream(
                        cascadeId = cascadeId,
                        isRemoteCloud = true,
                        targetUuid = targetUuid,
                        knownStepCount = knownStepCount,
                        timeoutMs = cloudPrimaryTimeoutMs,
                        isBackgroundPreload = isBackgroundPreload,
                        onPartialSteps = onPartialSteps,
                    )
                ) {
                    is AgentStateStreamOutcome.Snapshot -> {
                        if (!isBackgroundPreload) {
                            logStepSyncDiag(
                                "StepSync Path0(stream) OK cid=$cidTag target=$targetTag steps=${streamOutcome.steps.size} authEmpty=${streamOutcome.authoritativeEmpty} t=${currentTimeMillis() - p0StartMs}ms"
                            )
                        }
                        if (streamOutcome.steps.isNotEmpty() || streamOutcome.authoritativeEmpty) {
                            stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                            return SingleInstanceFetchOutcome(
                                steps = streamOutcome.steps,
                                authoritativeEmpty = streamOutcome.authoritativeEmpty,
                            )
                        }
                    }
                    is AgentStateStreamOutcome.Unsupported -> {
                        cloudStreamWasUnsupported = true
                        if (!isBackgroundPreload) {
                            logStepSyncDiag("StepSync Path0(stream) unsupported cid=$cidTag target=$targetTag t=${currentTimeMillis() - p0StartMs}ms")
                        }
                    }
                    is AgentStateStreamOutcome.NoData -> {
                        cloudStreamTimedOut = streamOutcome.timedOut
                        cloudStreamSawResponse = streamOutcome.sawStreamResponse
                        streamOutcome.lastError?.let { err ->
                            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(err)) {
                                lastError = err
                                cloudStreamError = err
                            }
                        }
                        if (!isBackgroundPreload) {
                            logStepSyncDiag(
                                "StepSync Path0(stream) noData cid=$cidTag target=$targetTag timedOut=${streamOutcome.timedOut} sawResp=${streamOutcome.sawStreamResponse} err=${streamOutcome.lastError?.message?.take(120) ?: "none"} t=${currentTimeMillis() - p0StartMs}ms"
                            )
                        }
                    }
                }
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                    cloudStreamWasUnsupported = true
                } else {
                    lastError = e
                    cloudStreamError = e
                }
                if (!isBackgroundPreload) {
                    logStepSyncDiag(
                        "StepSync Path0(stream) throw cid=$cidTag target=$targetTag err=${e.message?.take(120)} t=${currentTimeMillis() - p0StartMs}ms"
                    )
                }
            }

            val deadErr = cloudStreamError ?: lastError
            if (deadErr != null && ProtocolCompatibilityEngine.isInstanceNotRegisteredError(deadErr)) {
                throw deadErr
            }

            if (!cloudStreamWasUnsupported && cloudStreamTimedOut && (cloudStreamSawResponse || channel == RemoteConnectionChannel.CLOUD_RELAY)) {
                throw cloudStreamError ?: AntigravityRpcError.HttpError(
                    504,
                    "$CLOUD_STREAM_TIMEOUT_DIAGNOSTIC_PREFIX waiting for Antigravity Desktop to hydrate Cloud trajectory history. Tap Retry.",
                )
            }
        }

        // Path 1 (Local PC Default): Binary Protobuf (`application/proto`) first.
        // Saves ~65% mobile bandwidth, avoids server-side JSON truncation dynamically,
        // paints recent tail steps immediately on long uncached chats, emits before JSON repair,
        // and wakes dormant disk sessions on empty OR 404 `not_found`.
        if (!isRemoteCloud && !isBinaryProtobufStepsUnsupported(targetUuid)) {
            didAttemptProtobuf = true
            val hostKey = stateMutex.withLock { hostCapabilityKey(targetUuid) }
            val offsetIgnored = stateMutex.withLock { hostKey in stepOffsetIgnoredHosts }
            var tailFastPainted = false
            var tailHitTrajectoryNotFound = false
            var tailHitTimeout = false

            // Tail-first fast paint for uncached long conversations:
            // Over Cloud Relay, fetching `stepOffset = 0` on a 300-900 step chat downloads 1-3+ MB
            // gzipped (10-20s+); fetch the recent 48-step tail (~75 KB, ~1.5-2.5s) first, and when
            // `preferTailOnly` is enabled (initial open / background preload), return immediately
            // with on-demand earlier history rather than blocking on a multi-megabyte full download.
            val tailMinSteps = when {
                channel != RemoteConnectionChannel.CLOUD_RELAY -> 80
                preferTailOnly -> 60
                else -> 30
            }
            val tailWindow = when {
                channel != RemoteConnectionChannel.CLOUD_RELAY -> 48
                preferTailOnly -> 48
                else -> 24
            }
            val shouldAttemptTailFirst = (onPartialSteps != null || (preferTailOnly && channel == RemoteConnectionChannel.CLOUD_RELAY)) &&
                existingStepsCount == 0 &&
                knownStepCount >= tailMinSteps &&
                !offsetIgnored
            if (shouldAttemptTailFirst) {
                val tailOffset = max(0, knownStepCount - tailWindow)
                val tailStartMs = currentTimeMillis()
                try {
                    val tailSteps = fetchTrajectoryStepsProtobuf(
                        cascadeId = cascadeId,
                        startIndex = tailOffset,
                        endIndex = knownStepCount,
                        instanceUuidOverride = targetUuid,
                        allowCrossHostFailover = false,
                        allowNonCriticalRepair = allowNonCriticalRepair,
                        repairUnknownSteps = false,
                    )
                    if (tailSteps.isNotEmpty()) {
                        val serverIgnoredOffset = tailOffset > 0 && (
                            tailSteps.size >= knownStepCount ||
                                tailSteps.size > tailWindow + 4 ||
                                (tailSteps.first().type == CortexStepType.USER_INPUT && tailSteps.size > tailWindow)
                            )
                        if (serverIgnoredOffset) {
                            stateMutex.withLock {
                                stepOffsetIgnoredHosts.add(hostKey)
                                wokenInstanceCascadeKeys.add(wakeKey)
                            }
                            val normalized = tailSteps.mapIndexed { idx, step ->
                                if (step.stepIndex == idx) step else step.copy(stepIndex = idx)
                            }
                            onPartialSteps?.invoke(normalized)
                            val repaired = repairUnrecognizedWireStepsIfNeeded(
                                steps = normalized,
                                cascadeId = cascadeId,
                                instanceUuidOverride = targetUuid,
                                allowCrossHostFailover = false,
                                allowNonCriticalRepair = allowNonCriticalRepair,
                            )
                            return SingleInstanceFetchOutcome(repaired)
                        }
                        tailFastPainted = true
                        cachedTailSteps = tailSteps
                        stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                        if (!isBackgroundPreload) {
                            logStepSyncDiag(
                                "StepSync Path1(tailProto) OK cid=$cidTag target=$targetTag steps=${tailSteps.size} offset=$tailOffset t=${currentTimeMillis() - tailStartMs}ms"
                            )
                        }
                        onPartialSteps?.invoke(tailSteps)
                        if (preferTailOnly &&
                            channel == RemoteConnectionChannel.CLOUD_RELAY &&
                            tailSteps.any { it.hasRenderableChatContent }
                        ) {
                            val repairedTail = repairUnrecognizedWireStepsIfNeeded(
                                steps = tailSteps,
                                cascadeId = cascadeId,
                                instanceUuidOverride = targetUuid,
                                allowCrossHostFailover = false,
                                allowNonCriticalRepair = allowNonCriticalRepair,
                            )
                            return SingleInstanceFetchOutcome(repairedTail)
                        }
                    }
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (isBinaryProtobufUnsupportedError(e)) {
                        recordBinaryProtobufStepsUnsupported(targetUuid)
                    } else if (ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)) {
                        // Do not silently swallow 404 on tail fetch and repeat a doomed 0..N fetch
                        // against the same window; jump straight to LoadTrajectory wake / peer failover.
                        lastError = e
                        tailHitTrajectoryNotFound = true
                    } else if (isTransportTimeoutError(e)) {
                        // If a small tail slice already timed out, skip the even larger 0..N unary
                        // fetch and fall straight through to compact StreamAgentStateUpdates.
                        lastError = e
                        tailHitTimeout = true
                    }
                    // Fall through cleanly to wake / stream / fallback path below.
                }
            }

            if (!isBinaryProtobufStepsUnsupported(targetUuid)) {
                var shouldWakeAndRetryProto = tailHitTrajectoryNotFound
                val p1StartMs = currentTimeMillis()
                if (!tailHitTrajectoryNotFound && !tailHitTimeout) {
                    try {
                        val protoSteps = fetchTrajectoryStepsProtobuf(
                            cascadeId = cascadeId,
                            startIndex = 0,
                            endIndex = knownStepCount,
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = false,
                            allowNonCriticalRepair = allowNonCriticalRepair,
                            onDecodedBeforeRepair = onPartialSteps,
                        )
                        if (protoSteps.isNotEmpty()) {
                            stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                            if (!isBackgroundPreload) {
                                logStepSyncDiag(
                                    "StepSync Path1(proto) OK cid=$cidTag target=$targetTag steps=${protoSteps.size} t=${currentTimeMillis() - p1StartMs}ms"
                                )
                            }
                            return SingleInstanceFetchOutcome(protoSteps)
                        }
                        if (!tailFastPainted) {
                            val alreadyWoken = stateMutex.withLock { wakeKey in wokenInstanceCascadeKeys }
                            shouldWakeAndRetryProto = knownStepCount > 0 || !alreadyWoken
                        }
                    } catch (e: AntigravityRpcError.Unauthorized) {
                        throw e
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        if (isBinaryProtobufUnsupportedError(e)) {
                            recordBinaryProtobufStepsUnsupported(targetUuid)
                        } else {
                            lastError = e
                            if (ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)) {
                                shouldWakeAndRetryProto = true
                            }
                        }
                        if (!isBackgroundPreload) {
                            logStepSyncDiag(
                                "StepSync Path1(proto) fail cid=$cidTag target=$targetTag err=${e.message?.take(120)} t=${currentTimeMillis() - p1StartMs}ms"
                            )
                        }
                    }
                }

                var loadTrajectoryConfirmedNotFound = false
                if (shouldWakeAndRetryProto && !isBinaryProtobufStepsUnsupported(targetUuid)) {
                    didAttemptWake = true
                    try {
                        loadTrajectory(cascadeId, isCloud = false, instanceUuidOverride = targetUuid)
                    } catch (e: AntigravityRpcError.Unauthorized) {
                        throw e
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        if (ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)) {
                            loadTrajectoryConfirmedNotFound = true
                            lastError = e
                        }
                        // Best-effort wake; skip redundant proto retry when LoadTrajectory confirmed 404.
                    }
                    if (!loadTrajectoryConfirmedNotFound) {
                        try {
                            val retryProtoSteps = fetchTrajectoryStepsProtobuf(
                                cascadeId = cascadeId,
                                startIndex = 0,
                                endIndex = knownStepCount,
                                instanceUuidOverride = targetUuid,
                                allowCrossHostFailover = false,
                                allowNonCriticalRepair = allowNonCriticalRepair,
                                onDecodedBeforeRepair = onPartialSteps,
                            )
                            if (retryProtoSteps.isNotEmpty()) {
                                stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                                return SingleInstanceFetchOutcome(retryProtoSteps)
                            }
                        } catch (e: AntigravityRpcError.Unauthorized) {
                            throw e
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (isBinaryProtobufUnsupportedError(e)) {
                                recordBinaryProtobufStepsUnsupported(targetUuid)
                            } else {
                                lastError = e
                            }
                        }
                    }
                }

                // On Cloud Relay, when BOTH Binary Protobuf `GetCascadeTrajectorySteps` AND `LoadTrajectory`
                // confirmed `404: trajectory not found` on this window, this window does not hold the trajectory.
                // Fail fast immediately (skipping 3.5s `StreamAgentStateUpdates` timeout and `Path2(json)` 404)
                // so multi-window peer failover or bare-UUID Direct Cloud recovery runs without burning ~4.5s.
                val confirmedNotFoundErr = lastError
                if (channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    loadTrajectoryConfirmedNotFound &&
                    cachedTailSteps.isEmpty() &&
                    !isBinaryProtobufStepsUnsupported(targetUuid) &&
                    confirmedNotFoundErr != null &&
                    ProtocolCompatibilityEngine.isTrajectoryNotFoundError(confirmedNotFoundErr)
                ) {
                    throw confirmedNotFoundErr
                }
            }

            // Fast-path for Antigravity 2.x local sessions:
            // 1. If Binary Protobuf returned `not_found` AFTER `LoadTrajectory`, OR
            // 2. If full Binary Protobuf timed out / failed over Cloud Relay (e.g. giant trajectory),
            // try compact `StreamAgentStateUpdates` (`PROD_UI` + empty metadata bounds) immediately
            // before burning slow unary JSON fallbacks.
            val shouldFastTryLocalStream = (
                didAttemptWake &&
                    !isBinaryProtobufStepsUnsupported(targetUuid) &&
                    lastError != null &&
                    ProtocolCompatibilityEngine.isTrajectoryNotFoundError(lastError!!)
                ) || (
                !isBackgroundPreload &&
                    (isTransportTimeoutError(lastError) || cachedTailSteps.isNotEmpty())
                )
            if (shouldFastTryLocalStream) {
                didAttemptAgentStream = true
                val localStreamTimeoutMs = if (isTransportTimeoutError(lastError) || cachedTailSteps.isNotEmpty()) {
                    6_000L
                } else {
                    3_500L
                }
                try {
                    when (
                        val streamOutcome = fetchStepsViaAgentStateStream(
                            cascadeId = cascadeId,
                            isRemoteCloud = false,
                            targetUuid = targetUuid,
                            knownStepCount = knownStepCount,
                            timeoutMs = localStreamTimeoutMs,
                            isBackgroundPreload = isBackgroundPreload,
                            onPartialSteps = onPartialSteps,
                        )
                    ) {
                        is AgentStateStreamOutcome.Snapshot -> {
                            if (streamOutcome.steps.isNotEmpty() || streamOutcome.authoritativeEmpty) {
                                stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                                if (!isBackgroundPreload) {
                                    logStepSyncDiag(
                                        "StepSync Path1(localStream) OK cid=$cidTag target=$targetTag steps=${streamOutcome.steps.size} t=${currentTimeMillis() - fetchStartMs}ms"
                                    )
                                }
                                return SingleInstanceFetchOutcome(
                                    steps = streamOutcome.steps,
                                    authoritativeEmpty = streamOutcome.authoritativeEmpty,
                                )
                            }
                        }
                        else -> Unit
                    }
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Fall through to cached tail or legacy JSON fallback below.
                }
            }

            // Never discard already-painted tail steps if full unary fetch & stream fallback both failed.
            if (cachedTailSteps.isNotEmpty()) {
                if (!isBackgroundPreload) {
                    logStepSyncDiag(
                        "StepSync Path1(preserveTail) OK cid=$cidTag target=$targetTag steps=${cachedTailSteps.size} t=${currentTimeMillis() - fetchStartMs}ms"
                    )
                }
                return SingleInstanceFetchOutcome(cachedTailSteps)
            }
            val path1DeadErr = lastError
            if (path1DeadErr != null && ProtocolCompatibilityEngine.isInstanceNotRegisteredError(path1DeadErr)) {
                throw path1DeadErr
            }
            // If Binary Protobuf, LoadTrajectory, AND StreamAgentStateUpdates all failed with 404 on a proto-capable
            // host, do not burn another RTT on doomed JSON `GetCascadeTrajectorySteps`.
            if (didAttemptWake &&
                didAttemptAgentStream &&
                !isBinaryProtobufStepsUnsupported(targetUuid) &&
                path1DeadErr != null &&
                ProtocolCompatibilityEngine.isTrajectoryNotFoundError(path1DeadErr)
            ) {
                throw path1DeadErr
            }
        }

        // Path 2: Adaptive JSON (`GetCascadeTrajectorySteps` + `LoadTrajectory` + `GetCascadeTrajectory`)
        // for Cloud fallback or local sessions, skipping duplicate `LoadTrajectory` / Binary Protobuf calls
        // that Path 1 already executed.
        var adaptiveError: Throwable? = null
        var didWakeViaLoadTrajectory = false
        val p2StartMs = currentTimeMillis()
        val adaptiveSteps = try {
            fetchStepsViaAdaptiveJson(
                cascadeId = cascadeId,
                knownStepCount = knownStepCount,
                isRemoteCloud = isRemoteCloud,
                targetUuid = targetUuid,
                wakeKey = wakeKey,
                initialError = lastError,
                alreadyAttemptedWake = didAttemptWake,
                alreadyAttemptedProtobuf = didAttemptProtobuf,
                allowNonCriticalRepair = allowNonCriticalRepair,
                cloudStreamSupported = isRemoteCloud && !cloudStreamWasUnsupported,
                onLoadTrajectorySucceeded = { didWakeViaLoadTrajectory = true },
            )
        } catch (e: AntigravityRpcError.Unauthorized) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                throw e
            }
            adaptiveError = e
            emptyList()
        }

        if (adaptiveSteps.isNotEmpty()) {
            if (!isBackgroundPreload) {
                logStepSyncDiag(
                    "StepSync Path2(json) OK cid=$cidTag target=$targetTag steps=${adaptiveSteps.size} t=${currentTimeMillis() - p2StartMs}ms total=${currentTimeMillis() - fetchStartMs}ms"
                )
            }
            return SingleInstanceFetchOutcome(adaptiveSteps)
        } else if (!isBackgroundPreload) {
            logStepSyncDiag(
                "StepSync Path2(json) empty cid=$cidTag target=$targetTag err=${adaptiveError?.message?.take(120) ?: "none"} t=${currentTimeMillis() - p2StartMs}ms"
            )
        }

        // Recovery for raw-UUID local sessions misclassified as Cloud: if `cascadeId` is not a `v1/...`
        // remote path and both Cloud Path 0 & Cloud Path 2 returned 404 (not dead tunnel / not timeout),
        // try a single fast bare Binary Protobuf fetch on this host before failing over.
        if (isRemoteCloud &&
            !cascadeId.lowercase().startsWith("v1/") &&
            !didAttemptProtobuf &&
            !isBinaryProtobufStepsUnsupported(targetUuid) &&
            !cloudStreamTimedOut &&
            !isTransportTimeoutError(adaptiveError) &&
            adaptiveError?.let { ProtocolCompatibilityEngine.isTrajectoryNotFoundError(it) } == true
        ) {
            val localProtoSteps = runCatching {
                fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = 0,
                    endIndex = knownStepCount,
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = allowNonCriticalRepair,
                    onDecodedBeforeRepair = onPartialSteps,
                )
            }.getOrNull().orEmpty()
            if (localProtoSteps.isNotEmpty()) {
                stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                return SingleInstanceFetchOutcome(localProtoSteps)
            }
        }

        // Path 3 (Antigravity 2.x Stream Fallback & Post-Wake Cloud Retry):
        // - For local chats: if checkpoint RPCs failed (`not_found`) or returned empty on a session
        //   with live un-checkpointed turns or SQLite-backed state, fall back to `StreamAgentStateUpdates`.
        // - For dormant Cloud chats: if `LoadTrajectory` just succeeded in waking the conversation into
        //   daemon memory during Path 2 while legacy unary RPCs still returned empty/404, retry
        //   `StreamAgentStateUpdates` now that the trajectory is warm.
        val shouldRetryAgentStateStream = (!isRemoteCloud && !didAttemptAgentStream && (adaptiveError != null || knownStepCount > 0 || !isBackgroundPreload)) ||
            (isRemoteCloud && didWakeViaLoadTrajectory)
        if (shouldRetryAgentStateStream) {
            try {
                when (
                    val streamOutcome = fetchStepsViaAgentStateStream(
                        cascadeId = cascadeId,
                        isRemoteCloud = isRemoteCloud,
                        targetUuid = targetUuid,
                        knownStepCount = knownStepCount,
                        timeoutMs = if (isRemoteCloud) 6_000L else 4_000L,
                        isBackgroundPreload = isBackgroundPreload,
                        onPartialSteps = onPartialSteps,
                    )
                ) {
                    is AgentStateStreamOutcome.Snapshot -> {
                        if (streamOutcome.steps.isNotEmpty() || streamOutcome.authoritativeEmpty) {
                            stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                            return SingleInstanceFetchOutcome(
                                steps = streamOutcome.steps,
                                authoritativeEmpty = streamOutcome.authoritativeEmpty,
                            )
                        }
                    }
                    else -> Unit
                }
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Preserve original error below.
            }
        }

        // Preserve real `StreamAgentStateUpdates` error or timeout diagnostics on Cloud sessions instead of
        // letting local-only fallback's `not_found: trajectory not found` or fallback timeout mask the true root cause.
        if (isRemoteCloud &&
            didAttemptAgentStream &&
            !cloudStreamWasUnsupported &&
            (
                adaptiveError == null ||
                    ProtocolCompatibilityEngine.isTrajectoryNotFoundError(adaptiveError) ||
                    isTransportTimeoutError(adaptiveError)
                )
        ) {
            if (cloudStreamError != null && !ProtocolCompatibilityEngine.isTrajectoryNotFoundError(cloudStreamError)) {
                throw cloudStreamError
            }
            if (cloudStreamTimedOut) {
                throw AntigravityRpcError.HttpError(
                    504,
                    "$CLOUD_STREAM_TIMEOUT_DIAGNOSTIC_PREFIX waiting for Antigravity Desktop to hydrate Cloud trajectory history. Tap Retry.",
                )
            }
        }

        adaptiveError?.let { throw it }
        return SingleInstanceFetchOutcome(adaptiveSteps)
    }

    private fun isStreamFieldStripped(
        strippedFields: Set<String>,
        camelName: String,
        snakeName: String,
    ): Boolean = strippedFields.any {
        it.equals(camelName, ignoreCase = true) || it.equals(snakeName, ignoreCase = true)
    }

    private fun isOptionalAgentStateRequestField(fieldName: String): Boolean {
        val lower = fieldName.lowercase()
        return lower == "trajectoryverbosity" ||
            lower == "trajectory_verbosity" ||
            lower == "initialstepspagebounds" ||
            lower == "initial_steps_page_bounds" ||
            lower == "initialgeneratormetadataspagebounds" ||
            lower == "initial_generator_metadatas_page_bounds" ||
            lower == "initialexecutormetadataspagebounds" ||
            lower == "initial_executor_metadatas_page_bounds"
    }

    private fun buildAgentStateUpdatesRequestBody(
        cascadeId: String,
        subscriberId: String,
        strippedFields: Set<String>,
        tailStartIndex: Int? = null,
        tailEndIndexExclusive: Int? = null,
        legacyBackendField: String? = null,
    ): JsonObject = buildJsonObject {
        put("conversationId", cascadeId)
        put("subscriberId", subscriberId)
        if (!isStreamFieldStripped(strippedFields, "trajectoryVerbosity", "trajectory_verbosity")) {
            put("trajectoryVerbosity", "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI")
        }
        if (!isStreamFieldStripped(
                strippedFields,
                "initialGeneratorMetadatasPageBounds",
                "initial_generator_metadatas_page_bounds",
            )
        ) {
            put(
                "initialGeneratorMetadatasPageBounds",
                buildJsonObject {
                    put("startIndex", 0)
                    put("endIndexExclusive", 0)
                },
            )
        }
        if (!isStreamFieldStripped(
                strippedFields,
                "initialExecutorMetadatasPageBounds",
                "initial_executor_metadatas_page_bounds",
            )
        ) {
            put(
                "initialExecutorMetadatasPageBounds",
                buildJsonObject {
                    put("startIndex", 0)
                    put("endIndexExclusive", 0)
                },
            )
        }
        if (!isStreamFieldStripped(strippedFields, "initialStepsPageBounds", "initial_steps_page_bounds")) {
            if (tailStartIndex != null && tailStartIndex > 0) {
                put(
                    "initialStepsPageBounds",
                    buildJsonObject {
                        put("startIndex", tailStartIndex)
                        if (tailEndIndexExclusive != null && tailEndIndexExclusive > tailStartIndex) {
                            put("endIndexExclusive", tailEndIndexExclusive)
                        }
                    },
                )
            } else if (tailEndIndexExclusive != null && tailEndIndexExclusive > 0) {
                put(
                    "initialStepsPageBounds",
                    buildJsonObject {
                        put("startIndex", 0)
                        put("endIndexExclusive", tailEndIndexExclusive)
                    },
                )
            }
        }
        if (legacyBackendField != null) {
            put(legacyBackendField, "BACKEND_TYPE_REMOTE_AICODE")
        }
    }

    /**
     * Expands the active `StreamAgentStateUpdates` step slice window via Antigravity 2.x
     * `RequestAgentStatePageUpdate` so tail-first initial frames paint immediately while earlier
     * history backfills seamlessly over the same open stream.
     */
    private suspend fun requestAgentStatePageUpdate(
        cascadeId: String,
        subscriberId: String,
        startIndex: Int,
        endIndexExclusive: Int? = null,
        isRemoteCloud: Boolean,
        targetUuid: String?,
    ): Boolean {
        val profile = stateMutex.withLock {
            getOrCreateProfileLocked(hostCapabilityKey(targetUuid))
        }
        if (profile.isMethodKnownUnsupported("RequestAgentStatePageUpdate")) {
            return false
        }
        val cidTag = cascadeId.take(16)
        val targetTag = targetUuid?.take(8) ?: "direct"
        val reqStartMs = currentTimeMillis()

        suspend fun sendWithBoundsKey(boundsKey: String) {
            val body = buildJsonObject {
                put("conversationId", cascadeId)
                put("subscriberId", subscriberId)
                put(
                    boundsKey,
                    buildJsonObject {
                        put("startIndex", max(0, startIndex))
                        if (endIndexExclusive != null && endIndexExclusive > startIndex) {
                            put("endIndexExclusive", endIndexExclusive)
                        }
                    },
                )
                put(
                    "generatorMetadatasPageBounds",
                    buildJsonObject {
                        put("startIndex", 0)
                        put("endIndexExclusive", 0)
                    },
                )
                put(
                    "executorMetadatasPageBounds",
                    buildJsonObject {
                        put("startIndex", 0)
                        put("endIndexExclusive", 0)
                    },
                )
            }
            // `subscriberId` belongs strictly to the exact instance holding the open stream.
            callUnaryJson(
                method = "RequestAgentStatePageUpdate",
                body = body,
                instanceUuidOverride = targetUuid,
                allowCrossHostFailover = false,
                perCallTimeoutMs = 8_000L,
            )
        }

        val strippedPageFields = profile.strippedFieldsByMethod["RequestAgentStatePageUpdate"].orEmpty()
        val primaryKey = if (isStreamFieldStripped(strippedPageFields, "stepPageBounds", "step_page_bounds")) {
            "stepsPageBounds"
        } else {
            "stepPageBounds"
        }
        return try {
            sendWithBoundsKey(primaryKey)
            logStepSyncDiag(
                "StepSync PageUpdate cid=$cidTag target=$targetTag range=$startIndex..${endIndexExclusive ?: -1} ok=true t=${currentTimeMillis() - reqStartMs}ms"
            )
            true
        } catch (e: AntigravityRpcError.Unauthorized) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                mutateCapabilityProfile(targetUuid) { it.recordMethodUnsupported("RequestAgentStatePageUpdate") }
            } else if (primaryKey == "stepPageBounds" && e is AntigravityRpcError.HttpError) {
                val unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)
                if (unknownField != null &&
                    (unknownField.equals("stepPageBounds", ignoreCase = true) ||
                        unknownField.equals("step_page_bounds", ignoreCase = true))
                ) {
                    mutateCapabilityProfile(targetUuid) {
                        it.recordStrippedField(unknownField, "RequestAgentStatePageUpdate")
                    }
                    val retriedOk = runCatching { sendWithBoundsKey("stepsPageBounds") }.isSuccess
                    if (retriedOk) {
                        logStepSyncDiag(
                            "StepSync PageUpdate cid=$cidTag target=$targetTag range=$startIndex..${endIndexExclusive ?: -1} ok=true key=stepsPageBounds t=${currentTimeMillis() - reqStartMs}ms"
                        )
                        return true
                    }
                }
            }
            logStepSyncDiag(
                "StepSync PageUpdate cid=$cidTag target=$targetTag range=$startIndex..${endIndexExclusive ?: -1} ok=false err=${e.message?.take(80)} t=${currentTimeMillis() - reqStartMs}ms"
            )
            false
        }
    }

    /**
     * Subscribes to Antigravity 2.x's live `StreamAgentStateUpdates` server-streaming RPC for [cascadeId],
     * merging sparse `indices` + `steps` on top of [initialSteps] and emitting [AgentStateLiveUpdate]
     * on every incoming frame for real-time message and run-status synchronization.
     */
    public fun streamAgentStateUpdates(
        cascadeId: String,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        initialSteps: List<CascadeStep> = emptyList(),
    ): Flow<AgentStateLiveUpdate> = flow {
        val isRemoteCloud = isKnownCloudCascade(cascadeId, isCloud)
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isRemoteCloud) {
            val handledDirect = tryStreamAgentStateUpdatesDirectCloud(
                cascadeId = cascadeId,
                initialSteps = initialSteps,
                onUpdate = { emit(it) },
            )
            if (handledDirect) return@flow
            if (!shouldFallbackCloudToDesktopRelay()) {
                throw AntigravityRpcError.HttpError(502, "Antigravity Cloud live stream unavailable")
            }
        }
        val pinnedTarget = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId)
        } else {
            null
        }
        val targetUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            selectReachableRelayUuid(pinnedTarget ?: instanceUuidOverride, allowCrossHostFailover = isRemoteCloud)
                ?: throw AntigravityRpcError.HttpError(503, "Selected Antigravity Desktop host is offline")
        } else {
            instanceUuidOverride
        }

        val initialProfile = stateMutex.withLock {
            getOrCreateProfileLocked(hostCapabilityKey(targetUuid))
        }
        if (initialProfile.isMethodKnownUnsupported("StreamAgentStateUpdates")) {
            throw AntigravityRpcError.HttpError(501, "StreamAgentStateUpdates is not supported on this host")
        }

        val hasContiguousInitialSteps = initialSteps.size >= 60 &&
            initialSteps.firstOrNull()?.stepIndex == 0 &&
            initialSteps.lastOrNull()?.stepIndex == initialSteps.size - 1
        val liveTailStartIndex = if (hasContiguousInitialSteps) {
            val defaultTailStart = max(0, initialSteps.size - 16)
            val earliestNonTerminal = CascadeStep.earliestNonTerminalStepIndex(initialSteps)
            when {
                earliestNonTerminal == 0 -> null
                earliestNonTerminal in 1 until defaultTailStart -> earliestNonTerminal
                else -> defaultTailStart
            }
        } else {
            null
        }

        val legacyBackendSequence = mutableListOf<String?>(null)
        if (isRemoteCloud && !isStreamFieldStripped(initialProfile.strippedFieldsByMethod["StreamAgentStateUpdates"].orEmpty(), "backend", "backend")) {
            legacyBackendSequence.add("backend")
        }

        var lastError: Throwable? = null
        for (legacyBackendField in legacyBackendSequence) {
            var fieldStripRetries = 0
            while (fieldStripRetries <= 4) {
                val strippedFields = stateMutex.withLock {
                    getOrCreateProfileLocked(hostCapabilityKey(targetUuid))
                        .strippedFieldsByMethod["StreamAgentStateUpdates"]
                        .orEmpty()
                }
                val variant = buildAgentStateUpdatesRequestBody(
                    cascadeId = cascadeId,
                    subscriberId = "pocket-${randomUuidV4()}",
                    strippedFields = strippedFields,
                    tailStartIndex = if (legacyBackendField == null) liveTailStartIndex else null,
                    legacyBackendField = legacyBackendField,
                )
                val stepsByIndex = linkedMapOf<Int, CascadeStep>()
                for (step in initialSteps) {
                    stepsByIndex[step.stepIndex] = step
                }
                val streamWindowStart = if (legacyBackendField == null) (liveTailStartIndex ?: 0) else 0
                var hasAppliedInitialStepsSnapshot = false
                var reportedTotalLength: Int? = null
                var emittedAnyFrame = false
                val subtrajWaitingByKey = linkedMapOf<String, List<CascadeStep>>()
                var latestMainWaiting: List<CascadeStep> = emptyList()
                try {
                    subscribeEnvelopeStream(
                        method = "StreamAgentStateUpdates",
                        body = variant,
                        instanceUuidOverride = targetUuid,
                        allowCrossHostFailover = isRemoteCloud,
                    ).collect { frameObj ->
                        val decoded = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(
                            obj = frameObj,
                            cascadeId = cascadeId,
                            requestedStartIndex = if (legacyBackendField == null) liveTailStartIndex else null,
                        )
                        if (decoded.totalLength != null) {
                            reportedTotalLength = decoded.totalLength
                        }
                        if (!hasAppliedInitialStepsSnapshot && decoded.steps.isNotEmpty() && decoded.hasMainTrajectoryUpdate) {
                            hasAppliedInitialStepsSnapshot = true
                            val maxDecodedIdx = decoded.steps.maxOf { it.stepIndex }
                            val incomingIdxSet = decoded.steps.mapTo(HashSet(decoded.steps.size * 2)) { it.stepIndex }
                            stepsByIndex.keys.removeAll { key ->
                                key in streamWindowStart..maxDecodedIdx && key !in incomingIdxSet
                            }
                        }
                        for (step in decoded.steps) {
                            val prev = stepsByIndex[step.stepIndex]
                            stepsByIndex[step.stepIndex] = if (step.createdAtEpochMs <= 0L && prev != null && prev.createdAtEpochMs > 0L) {
                                step.copy(createdAtEpochMs = prev.createdAtEpochMs)
                            } else {
                                step
                            }
                        }
                        if (decoded.hasMainWaitingStepsField) {
                            latestMainWaiting = decoded.mainWaitingSteps
                        }
                        if (decoded.hasSubtrajectoryUpdates) {
                            for ((subKey, list) in decoded.subtrajectoryWaitingStepsByKey) {
                                if (list.isEmpty()) {
                                    subtrajWaitingByKey.remove(subKey)
                                } else {
                                    subtrajWaitingByKey[subKey] = list
                                }
                            }
                        }
                        val totalLen = reportedTotalLength
                        if (totalLen != null && totalLen >= 0) {
                            stepsByIndex.keys.removeAll { it >= totalLen }
                        }
                        val waitingUpdated = decoded.hasSubtrajectoryUpdates || decoded.hasMainWaitingStepsField
                        if (decoded.steps.isNotEmpty() || decoded.hasMainTrajectoryUpdate || decoded.runStatus != null || waitingUpdated) {
                            if (!emittedAnyFrame) {
                                emittedAnyFrame = true
                                mutateCapabilityProfile(targetUuid) { it.recordMethodSupported("StreamAgentStateUpdates") }
                                recordPinnedInstanceForCascade(cascadeId, targetUuid)
                            }
                            val sorted = stepsByIndex.values.sortedBy { it.stepIndex }
                            val existingMainKeys = sorted
                                .filter { it.isWaitingForUser }
                                .mapTo(HashSet()) { it.waitingInteractionKey }
                            val mergedWaiting = linkedMapOf<String, CascadeStep>()
                            for (ws in latestMainWaiting) {
                                if (ws.isWaitingForUser && ws.waitingInteractionKey !in existingMainKeys) {
                                    mergedWaiting[ws.waitingInteractionKey] = ws
                                }
                            }
                            for (list in subtrajWaitingByKey.values) {
                                for (ws in list) {
                                    if (ws.isWaitingForUser) {
                                        mergedWaiting[ws.waitingInteractionKey] = ws
                                    }
                                }
                            }
                            val pendingWaiting = mergedWaiting.values.toList()
                            val complete = (totalLen != null && sorted.size >= totalLen) ||
                                (decoded.hasMainTrajectoryUpdate && totalLen == 0)
                            emit(
                                AgentStateLiveUpdate(
                                    cascadeId = cascadeId,
                                    steps = sorted,
                                    totalLength = totalLen,
                                    runStatus = if (pendingWaiting.isNotEmpty()) {
                                        "CASCADE_RUN_STATUS_WAITING_FOR_USER"
                                    } else {
                                        decoded.runStatus
                                    },
                                    isSnapshotComplete = complete,
                                    pendingWaitingSteps = pendingWaiting,
                                    hasWaitingStepsUpdate = waitingUpdated,
                                )
                            )
                        }
                    }
                    if (emittedAnyFrame) return@flow
                    break
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                        mutateCapabilityProfile(targetUuid) { it.recordMethodUnsupported("StreamAgentStateUpdates") }
                        throw e
                    }
                    var unknownField: String? = null
                    if (e is AntigravityRpcError.HttpError) {
                        unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)
                        unknownField?.let { field ->
                            mutateCapabilityProfile(targetUuid) {
                                it.recordStrippedField(field, forMethod = "StreamAgentStateUpdates")
                            }
                        }
                    }
                    lastError = e
                    if (!emittedAnyFrame && unknownField != null && isOptionalAgentStateRequestField(unknownField) && fieldStripRetries < 4) {
                        fieldStripRetries += 1
                        continue
                    }
                    val shouldTryNext = !emittedAnyFrame && e is AntigravityRpcError.HttpError && (
                        e.statusCode == 400 ||
                            unknownField != null ||
                            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(e.statusCode, e.body)
                        )
                    if (!shouldTryNext) throw e
                    break
                }
            }
        }
        lastError?.let { throw it }
    }

    /**
     * Reads the initial trajectory snapshot from Antigravity 2.x's authoritative
     * `StreamAgentStateUpdates` server-streaming Connect-RPC (`mainTrajectoryUpdate.stepsUpdate`),
     * using `CLIENT_TRAJECTORY_VERBOSITY_PROD_UI`, empty metadata page bounds, and tail-first
     * `initialStepsPageBounds` + `RequestAgentStatePageUpdate` backfill for fast ~2s Cloud & long-chat opens.
     * Invokes [onPartialSteps] progressively as frames arrive so UI renders immediately on Frame 1.
     * Returns [AgentStateStreamOutcome.Unsupported] when this host does not implement
     * `StreamAgentStateUpdates` (negative-cached).
     */
    private suspend fun fetchStepsViaAgentStateStream(
        cascadeId: String,
        isRemoteCloud: Boolean,
        targetUuid: String?,
        knownStepCount: Int = 0,
        timeoutMs: Long = 12_000L,
        isBackgroundPreload: Boolean = false,
        onPartialSteps: (suspend (List<CascadeStep>) -> Unit)? = null,
    ): AgentStateStreamOutcome {
        val initialProfile = stateMutex.withLock {
            getOrCreateProfileLocked(hostCapabilityKey(targetUuid))
        }
        if (initialProfile.isMethodKnownUnsupported("StreamAgentStateUpdates")) {
            return AgentStateStreamOutcome.Unsupported
        }

        val initialStripped = initialProfile.strippedFieldsByMethod["StreamAgentStateUpdates"].orEmpty()
        val legacyBackendQueue = mutableListOf<String?>(null)
        if (isRemoteCloud && !isStreamFieldStripped(initialStripped, "backend", "backend")) {
            legacyBackendQueue.add("backend")
        } else if (isRemoteCloud && !isStreamFieldStripped(initialStripped, "backendType", "backend_type")) {
            legacyBackendQueue.add("backendType")
        }

        val partialStepsSettleWindowMs = if (isRemoteCloud) {
            minOf(1_200L, maxOf(250L, timeoutMs / 4))
        } else {
            minOf(180L, maxOf(80L, timeoutMs / 8))
        }
        val backfillSettleWindowMs = minOf(4_000L, maxOf(1_500L, timeoutMs / 2))
        val emptyZeroGraceWindowMs = if (isRemoteCloud) {
            if (knownStepCount == 0) {
                minOf(650L, maxOf(300L, timeoutMs / 6))
            } else {
                minOf(4_000L, maxOf(400L, timeoutMs / 2))
            }
        } else {
            minOf(600L, maxOf(150L, timeoutMs / 4))
        }

        var lastError: Throwable? = null
        var variantIndex = 0
        var appendedBackendTypeFallback = false
        var allowTailPagingForCanonical = knownStepCount >= 60 &&
            onPartialSteps != null &&
            !isBackgroundPreload &&
            !initialProfile.isMethodKnownUnsupported("RequestAgentStatePageUpdate")

        while (variantIndex < legacyBackendQueue.size) {
            val legacyBackendField = legacyBackendQueue[variantIndex]
            val isLastVariant = variantIndex == legacyBackendQueue.lastIndex
            variantIndex += 1

            var fieldStripRetries = 0
            var shouldBreakAllVariants = false
            var shouldReturnTimedOut = false
            var sawAnyStreamResponse = false

            while (fieldStripRetries <= 4) {
                val currentProfile = stateMutex.withLock {
                    getOrCreateProfileLocked(hostCapabilityKey(targetUuid))
                }
                val currentStripped = currentProfile.strippedFieldsByMethod["StreamAgentStateUpdates"].orEmpty()
                val subscriberId = "pocket-${randomUuidV4()}"
                val canUsePageBounds = legacyBackendField == null &&
                    allowTailPagingForCanonical &&
                    !currentProfile.isMethodKnownUnsupported("RequestAgentStatePageUpdate") &&
                    !isStreamFieldStripped(currentStripped, "initialStepsPageBounds", "initial_steps_page_bounds")
                val activeTailStartIndex: Int? = if (canUsePageBounds && knownStepCount >= 60) {
                    max(0, knownStepCount - 50).takeIf { it > 0 }
                } else {
                    null
                }
                // Do not send a `[0, 1)` metadata probe when `knownStepCount == 0`: over high-RTT
                // Cloud Relay links (~3.5s/RTT), probing adds 1-2 extra sequential round trips.
                // Cloud conversations now take the direct OnePlatform `GetConversation` fast-path
                // above; Relay fallback streams fetch in a single RTT.
                val activeTailEndExclusive: Int? = null
                val isMetadataProbe = activeTailStartIndex == null && activeTailEndExclusive != null
                val variant = buildAgentStateUpdatesRequestBody(
                    cascadeId = cascadeId,
                    subscriberId = subscriberId,
                    strippedFields = currentStripped,
                    tailStartIndex = activeTailStartIndex,
                    tailEndIndexExclusive = activeTailEndExclusive,
                    legacyBackendField = legacyBackendField,
                )

                val stepsByIndex = linkedMapOf<Int, CascadeStep>()
                var reportedTotalLength: Int? = null
                var sawMainTrajectory = false
                var settledByEmptyGrace = false
                var didRequestTailSlice = false
                var didRequestFullBackfill = false
                var backfillFailed = false
                var probeFallbackRequired = false
                var settleJob: Job? = null
                var lastPartialEmitMs = 0L

                try {
                    val timedOut = withSafeTimeoutOrNull(timeoutMs) {
                        coroutineScope {
                            var collectorJob: Job? = null
                            fun armSettle(delayMs: Long, isEmptyGrace: Boolean = false) {
                                settleJob?.cancel()
                                val targetCollector = collectorJob
                                settleJob = launch {
                                    delay(delayMs)
                                    if (isEmptyGrace) settledByEmptyGrace = true
                                    targetCollector?.cancel(SnapshotSettleCancel())
                                }
                            }
                            collectorJob = launch {
                                subscribeEnvelopeStream(
                                    method = "StreamAgentStateUpdates",
                                    body = variant,
                                    instanceUuidOverride = targetUuid,
                                    allowCrossHostFailover = isRemoteCloud,
                                ).collect { frameObj ->
                                    val decoded = JsonStepAndSummaryDecoder.decodeAgentStateStepsUpdate(
                                        obj = frameObj,
                                        cascadeId = cascadeId,
                                        requestedStartIndex = if (!didRequestFullBackfill && !didRequestTailSlice) activeTailStartIndex else null,
                                    )
                                    if (decoded.hasMainTrajectoryUpdate) {
                                        sawMainTrajectory = true
                                    }
                                    if (decoded.totalLength != null) {
                                        reportedTotalLength = decoded.totalLength
                                    }
                                    for (step in decoded.steps) {
                                        stepsByIndex[step.stepIndex] = step
                                    }
                                    val totalLen = reportedTotalLength
                                    if (totalLen != null && totalLen >= 0) {
                                        stepsByIndex.keys.removeAll { it >= totalLen }
                                    }
                                    if (stepsByIndex.isNotEmpty() && (totalLen == null || stepsByIndex.size >= totalLen)) {
                                        settleJob?.cancel()
                                        throw SnapshotCompleteSignal()
                                    }
                                    if (stepsByIndex.isNotEmpty()) {
                                        // Metadata-probe Phase 1: Frame 1 returned only Step 0 + exact `totalLength`.
                                        // Do not flash Step 0 alone; immediately pull the latest 40 steps (or all if <= 50).
                                        if (isMetadataProbe && !didRequestTailSlice && totalLen != null && totalLen > 1 && stepsByIndex.size <= 1) {
                                            didRequestTailSlice = true
                                            val pageStart = if (totalLen <= 50) 0 else max(0, totalLen - 40)
                                            if (pageStart == 0) {
                                                didRequestFullBackfill = true
                                            }
                                            val ok = requestAgentStatePageUpdate(
                                                cascadeId = cascadeId,
                                                subscriberId = subscriberId,
                                                startIndex = pageStart,
                                                endIndexExclusive = totalLen,
                                                isRemoteCloud = isRemoteCloud,
                                                targetUuid = targetUuid,
                                            )
                                            if (!ok) {
                                                probeFallbackRequired = true
                                                settleJob?.cancel()
                                                throw SnapshotSettleCancel()
                                            }
                                            armSettle(backfillSettleWindowMs, isEmptyGrace = false)
                                            return@collect
                                        }
                                        if (onPartialSteps != null) {
                                            val nowMs = currentTimeMillis()
                                            if (lastPartialEmitMs == 0L || (nowMs - lastPartialEmitMs) >= 60L) {
                                                lastPartialEmitMs = nowMs
                                                onPartialSteps(stepsByIndex.values.sortedBy { it.stepIndex })
                                            }
                                        }
                                        var customSettleMs: Long? = null
                                        // Expand window to `[0, totalLen)` on the same open stream immediately.
                                        if ((activeTailStartIndex != null || (isMetadataProbe && didRequestTailSlice)) &&
                                            !didRequestFullBackfill &&
                                            totalLen != null &&
                                            stepsByIndex.size < totalLen
                                        ) {
                                            didRequestFullBackfill = true
                                            if (isMetadataProbe && totalLen > 50) {
                                                customSettleMs = 2_500L
                                            }
                                            val targetCollector = collectorJob
                                            launch {
                                                val ok = requestAgentStatePageUpdate(
                                                    cascadeId = cascadeId,
                                                    subscriberId = subscriberId,
                                                    startIndex = 0,
                                                    endIndexExclusive = totalLen,
                                                    isRemoteCloud = isRemoteCloud,
                                                    targetUuid = targetUuid,
                                                )
                                                if (!ok) {
                                                    backfillFailed = true
                                                    settleJob?.cancel()
                                                    targetCollector?.cancel(SnapshotSettleCancel())
                                                }
                                            }
                                        }
                                        val windowMs = customSettleMs ?: if (didRequestFullBackfill && !backfillFailed) {
                                            backfillSettleWindowMs
                                        } else {
                                            partialStepsSettleWindowMs
                                        }
                                        armSettle(windowMs, isEmptyGrace = false)
                                    } else if (isMetadataProbe && totalLen != null && totalLen > 0 && !didRequestTailSlice) {
                                        didRequestTailSlice = true
                                        val pageStart = if (totalLen <= 50) 0 else max(0, totalLen - 40)
                                        if (pageStart == 0) {
                                            didRequestFullBackfill = true
                                        }
                                        val targetCollector = collectorJob
                                        launch {
                                            val ok = requestAgentStatePageUpdate(
                                                cascadeId = cascadeId,
                                                subscriberId = subscriberId,
                                                startIndex = pageStart,
                                                endIndexExclusive = totalLen,
                                                isRemoteCloud = isRemoteCloud,
                                                targetUuid = targetUuid,
                                            )
                                            if (!ok) {
                                                probeFallbackRequired = true
                                                settleJob?.cancel()
                                                targetCollector?.cancel(SnapshotSettleCancel())
                                            }
                                        }
                                        armSettle(backfillSettleWindowMs, isEmptyGrace = false)
                                    } else if (activeTailStartIndex != null && totalLen != null && totalLen > 0 && totalLen <= activeTailStartIndex) {
                                        // Stale summary stepCount overshot actual totalLength: immediately expand window to 0.
                                        if (!didRequestFullBackfill) {
                                            didRequestFullBackfill = true
                                            val ok = requestAgentStatePageUpdate(
                                                cascadeId = cascadeId,
                                                subscriberId = subscriberId,
                                                startIndex = 0,
                                                endIndexExclusive = totalLen,
                                                isRemoteCloud = isRemoteCloud,
                                                targetUuid = targetUuid,
                                            )
                                            if (!ok) {
                                                throw TailOvershootRetrySignal()
                                            }
                                        }
                                    } else {
                                        // Proto3 JSON (`application/json+protobuf`) omits default scalar `uint32 totalLength = 0`,
                                        // so `totalLen == null` with `sawMainTrajectory && stepsByIndex.isEmpty()` on a brand-new
                                        // conversation (`knownStepCount == 0`) represents an authoritative 0-step snapshot.
                                        val isReportedEmpty = totalLen == 0 ||
                                            (totalLen == null && stepsByIndex.isEmpty() && knownStepCount == 0 && !isMetadataProbe && activeTailStartIndex == null)
                                        if (sawMainTrajectory && isReportedEmpty) {
                                            // Wait through `emptyZeroGraceWindowMs` (150-600ms local / 300-650ms Cloud)
                                            // instead of aborting on Frame 1, because Antigravity 2.x may emit an initial
                                            // empty stub while hydrating SQLite/disk steps on Frame 2.
                                            // On Cloud sessions with known steps (`knownStepCount > 0`), Desktop frequently
                                            // emits an immediate `totalLength: 0` stub while hydrating remote steps from
                                            // Google RemoteAgentProxy (~1.5-4s). NEVER cancel an open stream prematurely at
                                            // 1.5s — wait for Frame 2, explicit server EndStream EOF, or outer `timeoutMs`.
                                            if (!(isRemoteCloud && knownStepCount > 0)) {
                                                if (settleJob == null || settleJob?.isActive != true) {
                                                    armSettle(emptyZeroGraceWindowMs, isEmptyGrace = true)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            collectorJob.join()
                            settleJob?.cancel()
                        }
                        true
                    } == null

                    if (probeFallbackRequired) {
                        allowTailPagingForCanonical = false
                        fieldStripRetries += 1
                        continue
                    }
                    if (stepsByIndex.isNotEmpty()) {
                        mutateCapabilityProfile(targetUuid) { it.recordMethodSupported("StreamAgentStateUpdates") }
                        return AgentStateStreamOutcome.Snapshot(stepsByIndex.values.sortedBy { it.stepIndex })
                    }
                    if (timedOut) {
                        shouldReturnTimedOut = true
                        shouldBreakAllVariants = true
                        val confirmedSupported = sawMainTrajectory ||
                            ("StreamAgentStateUpdates" in currentProfile.supportedMethods)
                        if (confirmedSupported) {
                            sawAnyStreamResponse = true
                        }
                        break
                    }
                    val isSnapshotReportedEmpty = stepsByIndex.isEmpty() && (
                        reportedTotalLength == 0 ||
                            (reportedTotalLength == null && knownStepCount == 0 && !isMetadataProbe && activeTailStartIndex == null)
                        )
                    if (settledByEmptyGrace && sawMainTrajectory && isSnapshotReportedEmpty && knownStepCount == 0) {
                        mutateCapabilityProfile(targetUuid) { it.recordMethodSupported("StreamAgentStateUpdates") }
                        return AgentStateStreamOutcome.Snapshot(steps = emptyList(), authoritativeEmpty = true)
                    }
                    if (sawMainTrajectory && isSnapshotReportedEmpty) {
                        if (!isRemoteCloud || isLastVariant) {
                            mutateCapabilityProfile(targetUuid) { it.recordMethodSupported("StreamAgentStateUpdates") }
                            return AgentStateStreamOutcome.Snapshot(
                                steps = emptyList(),
                                authoritativeEmpty = knownStepCount == 0,
                            )
                        }
                        // Server closed Variant #1 cleanly with `totalLength: 0` EOF: probe legacy `backend` variant.
                        break
                    }
                    // Closed cleanly with 0 frames and no error: do not burn a second stream on legacy `backend`.
                    if (lastError == null) {
                        shouldBreakAllVariants = true
                    }
                    break
                } catch (_: SnapshotCompleteSignal) {
                    mutateCapabilityProfile(targetUuid) { it.recordMethodSupported("StreamAgentStateUpdates") }
                    val sorted = stepsByIndex.values.sortedBy { it.stepIndex }
                    val isEmptyZero = sorted.isEmpty() && sawMainTrajectory && knownStepCount == 0 && (
                        reportedTotalLength == 0 ||
                            (reportedTotalLength == null && !isMetadataProbe && activeTailStartIndex == null)
                        )
                    if (sorted.isNotEmpty() || !isRemoteCloud || isLastVariant) {
                        return AgentStateStreamOutcome.Snapshot(
                            steps = sorted,
                            authoritativeEmpty = isEmptyZero,
                        )
                    }
                    break
                } catch (_: TailOvershootRetrySignal) {
                    allowTailPagingForCanonical = false
                    fieldStripRetries += 1
                    continue
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                        targetUuid?.let { markRelayInstanceDead(it, reasonIsUnregistered = true) }
                        lastError = e
                        shouldBreakAllVariants = true
                        break
                    }
                    if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                        mutateCapabilityProfile(targetUuid) { it.recordMethodUnsupported("StreamAgentStateUpdates") }
                        return AgentStateStreamOutcome.Unsupported
                    }
                    var unknownField: String? = null
                    if (e is AntigravityRpcError.HttpError) {
                        unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)
                        unknownField?.let { field ->
                            mutateCapabilityProfile(targetUuid) {
                                it.recordStrippedField(field, forMethod = "StreamAgentStateUpdates")
                            }
                        }
                    }
                    lastError = e
                    // Self-heal older Desktop hosts rejecting newer optional optimization fields
                    // (`trajectoryVerbosity`, `initial*PageBounds`) on the canonical variant.
                    if (legacyBackendField == null &&
                        unknownField != null &&
                        isOptionalAgentStateRequestField(unknownField) &&
                        fieldStripRetries < 4
                    ) {
                        fieldStripRetries += 1
                        continue
                    }
                    if (isRemoteCloud &&
                        unknownField.equals("backend", ignoreCase = true) &&
                        !appendedBackendTypeFallback &&
                        !isStreamFieldStripped(currentStripped, "backendType", "backend_type")
                    ) {
                        appendedBackendTypeFallback = true
                        legacyBackendQueue.add("backendType")
                    }
                    val shouldTryNext = e is AntigravityRpcError.HttpError && (
                        unknownField != null ||
                            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(e.statusCode, e.body)
                        )
                    if (!shouldTryNext) {
                        shouldBreakAllVariants = true
                    }
                    break
                } finally {
                    settleJob?.cancel()
                }
            }

            if (shouldReturnTimedOut) {
                return AgentStateStreamOutcome.NoData(
                    lastError = lastError,
                    timedOut = true,
                    sawStreamResponse = sawAnyStreamResponse,
                )
            }
            if (shouldBreakAllVariants) {
                break
            }
        }
        return AgentStateStreamOutcome.NoData(lastError = lastError, timedOut = false)
    }

    private suspend fun fetchStepsViaAdaptiveJson(
        cascadeId: String,
        knownStepCount: Int,
        isRemoteCloud: Boolean,
        targetUuid: String?,
        wakeKey: String,
        initialError: Throwable? = null,
        alreadyAttemptedWake: Boolean = false,
        alreadyAttemptedProtobuf: Boolean = false,
        allowNonCriticalRepair: Boolean = true,
        cloudStreamSupported: Boolean = false,
        onLoadTrajectorySucceeded: () -> Unit = {},
    ): List<CascadeStep> {
        var lastError: Throwable? = initialError
        val learnedCeiling = learnedJsonStepCeiling(targetUuid)

        // Learned fast-path: skip JSON when host previously revealed a ceiling <= knownStepCount
        if (!alreadyAttemptedProtobuf &&
            !isBinaryProtobufStepsUnsupported(targetUuid) &&
            learnedCeiling != null &&
            knownStepCount >= learnedCeiling
        ) {
            try {
                val protoSteps = fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = 0,
                    endIndex = knownStepCount,
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = isRemoteCloud,
                    allowNonCriticalRepair = allowNonCriticalRepair,
                )
                if (protoSteps.isNotEmpty()) {
                    stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                    return protoSteps
                }
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (isBinaryProtobufUnsupportedError(e)) {
                    recordBinaryProtobufStepsUnsupported(targetUuid)
                } else {
                    lastError = e
                }
            }
        }

        val cloudCandidates: List<CloudTrajectoryBackendField> = if (isRemoteCloud) {
            orderedCloudBackendFields("GetCascadeTrajectorySteps", targetUuid)
        } else {
            emptyList()
        }
        var activeCloudField: CloudTrajectoryBackendField? = cloudCandidates.firstOrNull()
        val reqBody = buildTrajectoryRequestBody(cascadeId, activeCloudField)

        suspend fun tryProtobufOnCeiling(ceiling: Int): List<CascadeStep>? {
            recordLearnedJsonStepCeiling(ceiling, targetUuid)
            if (isBinaryProtobufStepsUnsupported(targetUuid)) return null
            return try {
                val protoSteps = fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = 0,
                    endIndex = max(knownStepCount, ceiling),
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = isRemoteCloud,
                    allowNonCriticalRepair = allowNonCriticalRepair,
                )
                if (protoSteps.isNotEmpty()) {
                    stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                    protoSteps
                } else {
                    null
                }
            } catch (pe: AntigravityRpcError.Unauthorized) {
                throw pe
            } catch (pe: CancellationException) {
                throw pe
            } catch (pe: Throwable) {
                if (isBinaryProtobufUnsupportedError(pe)) {
                    recordBinaryProtobufStepsUnsupported(targetUuid)
                } else {
                    lastError = pe
                }
                null
            }
        }

        var firstResp: JsonObject? = null
        var firstStepsFailedNotFound = false
        var firstStepsTimedOut = false
        // Skip duplicate `GetCascadeTrajectorySteps` JSON probe when Path 1 already proved `not_found`
        // after `LoadTrajectory` on a host that supports Binary Protobuf — go straight to `GetCascadeTrajectory`.
        val skipRedundantLocalStepsProbe = !isRemoteCloud &&
            alreadyAttemptedWake &&
            !isBinaryProtobufStepsUnsupported(targetUuid) &&
            lastError != null &&
            ProtocolCompatibilityEngine.isTrajectoryNotFoundError(lastError!!)
        if (!skipRedundantLocalStepsProbe) {
            try {
                val resp = callUnaryJson(
                    method = "GetCascadeTrajectorySteps",
                    body = reqBody,
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = isRemoteCloud,
                    allowStripUnknownFields = !isRemoteCloud,
                )
                firstResp = resp
                if ((resp["steps"] as? JsonArray)?.isNotEmpty() == true) {
                    lastError = null
                }
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                    throw e
                }
                lastError = e
                firstResp = null
                if (ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)) {
                    firstStepsFailedNotFound = true
                }
                if (isTransportTimeoutError(e)) {
                    firstStepsTimedOut = true
                }
                if (isRemoteCloud && e is AntigravityRpcError.HttpError) {
                    ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)?.let { unknownField ->
                        mutateCapabilityProfile(targetUuid) { it.recordStrippedField(unknownField, forMethod = "GetCascadeTrajectorySteps") }
                    }
                }
                if (isJsonPayloadLimitError(e) && !isBinaryProtobufStepsUnsupported(targetUuid)) {
                    try {
                        val protoSteps = fetchTrajectoryStepsProtobuf(
                            cascadeId = cascadeId,
                            startIndex = 0,
                            endIndex = knownStepCount,
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = isRemoteCloud,
                            allowNonCriticalRepair = allowNonCriticalRepair,
                        )
                        if (protoSteps.isNotEmpty()) {
                            val observed = if (knownStepCount > 0) minOf(knownStepCount, protoSteps.size) else protoSteps.size
                            recordLearnedJsonStepCeiling(observed, targetUuid)
                            stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                            return protoSteps
                        }
                    } catch (pe: AntigravityRpcError.Unauthorized) {
                        throw pe
                    } catch (pe: CancellationException) {
                        throw pe
                    } catch (pe: Throwable) {
                        if (isBinaryProtobufUnsupportedError(pe)) {
                            recordBinaryProtobufStepsUnsupported(targetUuid)
                        }
                    }
                }
            }
        }

        if (isRemoteCloud && firstStepsTimedOut) {
            lastError?.let { throw it }
        }

        if (firstResp != null) {
            val firstStepCount = (firstResp["steps"] as? JsonArray)?.size ?: knownStepCount
            val ceiling = extractJsonTruncationCeiling(firstResp, fallbackStepCount = firstStepCount)
            if (ceiling != null) {
                tryProtobufOnCeiling(ceiling)?.let { return it }
            }
        }

        var rawSteps = (firstResp?.get("steps") as? JsonArray)?.toList().orEmpty()
        val alreadyWoken = alreadyAttemptedWake || stateMutex.withLock { wakeKey in wokenInstanceCascadeKeys }
        var loadTrajectoryFailedNotFound = false
        if (rawSteps.isNotEmpty()) {
            stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
            activeCloudField?.let { recordPreferredCloudBackendField("GetCascadeTrajectorySteps", targetUuid, it) }
        } else if (!alreadyAttemptedWake && (firstResp == null || knownStepCount > 0 || !alreadyWoken)) {
            try {
                loadTrajectory(cascadeId, isRemoteCloud, targetUuid)
                onLoadTrajectorySucceeded()
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                    throw e
                }
                if (ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)) {
                    loadTrajectoryFailedNotFound = true
                }
                // Best-effort wake; still retry GetCascadeTrajectorySteps and fallbacks below unless Cloud not_found short-circuits.
            }
            val skipRedundantCloudRetriesAfterNotFound = isRemoteCloud &&
                loadTrajectoryFailedNotFound &&
                (firstStepsFailedNotFound || cloudStreamSupported)
            if (!skipRedundantCloudRetriesAfterNotFound) {
                val retryVariants: List<CloudTrajectoryBackendField?> = if (isRemoteCloud) {
                    orderedCloudBackendFields("GetCascadeTrajectorySteps", targetUuid)
                } else {
                    listOf(null)
                }
                for (variant in retryVariants) {
                    val candidateBody = buildTrajectoryRequestBody(cascadeId, variant)
                    try {
                        val retryResp = callUnaryJson(
                            method = "GetCascadeTrajectorySteps",
                            body = candidateBody,
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = isRemoteCloud,
                            allowStripUnknownFields = !isRemoteCloud,
                        )
                        val retryCount = (retryResp["steps"] as? JsonArray)?.size ?: knownStepCount
                        val retryCeiling = extractJsonTruncationCeiling(retryResp, fallbackStepCount = retryCount)
                        if (retryCeiling != null) {
                            tryProtobufOnCeiling(retryCeiling)?.let { return it }
                        }
                        val candidateSteps = (retryResp["steps"] as? JsonArray)?.toList().orEmpty()
                        if (candidateSteps.isNotEmpty()) {
                            rawSteps = candidateSteps
                            lastError = null
                            activeCloudField = variant
                            stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                            variant?.let { recordPreferredCloudBackendField("GetCascadeTrajectorySteps", targetUuid, it) }
                            break
                        } else {
                            val onlyUnknownFieldError = initialError == null &&
                                knownStepCount == 0 &&
                                lastError is AntigravityRpcError.HttpError &&
                                ProtocolCompatibilityEngine.extractUnknownProtoFieldName(
                                    (lastError as AntigravityRpcError.HttpError).body
                                ) != null
                            if (onlyUnknownFieldError) {
                                lastError = null
                            }
                            if (!isRemoteCloud) {
                                break
                            }
                        }
                    } catch (e: AntigravityRpcError.Unauthorized) {
                        throw e
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        lastError = e
                        if (isRemoteCloud && e is AntigravityRpcError.HttpError) {
                            ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)?.let { unknownField ->
                                mutateCapabilityProfile(targetUuid) {
                                    it.recordStrippedField(unknownField, forMethod = "GetCascadeTrajectorySteps")
                                }
                            }
                        }
                        if (isJsonPayloadLimitError(e) && !isBinaryProtobufStepsUnsupported(targetUuid)) {
                            val protoSteps = runCatching {
                                fetchTrajectoryStepsProtobuf(
                                    cascadeId = cascadeId,
                                    startIndex = 0,
                                    endIndex = knownStepCount,
                                    instanceUuidOverride = targetUuid,
                                    allowCrossHostFailover = isRemoteCloud,
                                    allowNonCriticalRepair = allowNonCriticalRepair,
                                )
                            }.getOrNull()
                            if (!protoSteps.isNullOrEmpty()) {
                                val observed = if (knownStepCount > 0) minOf(knownStepCount, protoSteps.size) else protoSteps.size
                                recordLearnedJsonStepCeiling(observed, targetUuid)
                                stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                                return protoSteps
                            }
                        }
                        if (!isRemoteCloud) break
                        val retryNext = e is AntigravityRpcError.HttpError && (
                            e.statusCode == 400 ||
                                ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body) != null ||
                                ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(e.statusCode, e.body)
                            )
                        if (!retryNext) break
                    }
                }
            }
        }

        // Fallback A: Query `GetCascadeTrajectory` (`{"trajectory": {"steps": [...]}}`) when `GetCascadeTrajectorySteps`
        // returns empty or `not_found` — mirrors Swift fallback & canonical Antigravity 2.0 daemon trajectory retrieval.
        // Skip on Cloud when both `GetCascadeTrajectorySteps` (or supported stream) AND `LoadTrajectory` failed with `not_found`.
        val skipCloudTrajectoryFallback = isRemoteCloud &&
            loadTrajectoryFailedNotFound &&
            (firstStepsFailedNotFound || cloudStreamSupported)
        val shouldTryGetCascadeTrajectory = !skipCloudTrajectoryFallback &&
            rawSteps.isEmpty() &&
            (!isRemoteCloud || firstResp == null || lastError != null || knownStepCount > 0 || !alreadyWoken)
        if (shouldTryGetCascadeTrajectory) {
            val trajVariants: List<CloudTrajectoryBackendField?> = if (isRemoteCloud) {
                orderedCloudBackendFields("GetCascadeTrajectory", targetUuid)
            } else {
                listOf(null)
            }
            for (variant in trajVariants) {
                val trajBody = buildTrajectoryRequestBody(cascadeId, variant)
                try {
                    val trajResp = callUnaryJson(
                        method = "GetCascadeTrajectory",
                        body = trajBody,
                        instanceUuidOverride = targetUuid,
                        allowCrossHostFailover = isRemoteCloud,
                        allowStripUnknownFields = !isRemoteCloud,
                    )
                    val fallbackArr = ((trajResp["trajectory"] as? JsonObject)?.get("steps") as? JsonArray)
                        ?: (trajResp["steps"] as? JsonArray)
                    val candidateSteps = fallbackArr?.toList().orEmpty()
                    if (candidateSteps.isNotEmpty()) {
                        rawSteps = candidateSteps
                        lastError = null
                        activeCloudField = variant
                        stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                        variant?.let { recordPreferredCloudBackendField("GetCascadeTrajectory", targetUuid, it) }
                        break
                    } else if (!isRemoteCloud) {
                        break
                    }
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (isRemoteCloud && e is AntigravityRpcError.HttpError) {
                        ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)?.let { unknownField ->
                            mutateCapabilityProfile(targetUuid) {
                                it.recordStrippedField(unknownField, forMethod = "GetCascadeTrajectory")
                            }
                        }
                    }
                    if (lastError == null) lastError = e
                    if (!isRemoteCloud) break
                    val retryNext = e is AntigravityRpcError.HttpError && (
                        e.statusCode == 400 ||
                            ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body) != null ||
                            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(e.statusCode, e.body)
                        )
                    if (!retryNext) break
                }
            }
        }

        // Fallback B: Try Binary Protobuf ONLY for local sessions when Path 1 did not already try Binary Protobuf
        if (!isRemoteCloud &&
            !alreadyAttemptedProtobuf &&
            rawSteps.isEmpty() &&
            (firstResp == null || lastError != null || knownStepCount > 0) &&
            !isBinaryProtobufStepsUnsupported(targetUuid)
        ) {
            val protoFallback = runCatching {
                fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = 0,
                    endIndex = knownStepCount,
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = allowNonCriticalRepair,
                )
            }.getOrNull()
            if (!protoFallback.isNullOrEmpty()) {
                val observed = if (knownStepCount > 0) minOf(knownStepCount, protoFallback.size) else protoFallback.size
                recordLearnedJsonStepCeiling(observed, targetUuid)
                stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                return protoFallback
            }
        }

        val finalError = lastError
        if (rawSteps.isEmpty() && finalError != null) throw finalError

        val seen = mutableSetOf<Int>()
        val collected = mutableListOf<CascadeStep>()
        rawSteps.forEachIndexed { idx, el ->
            JsonStepAndSummaryDecoder.decodeJsonStep(el, cascadeId, idx)?.let { step ->
                if (seen.add(step.stepIndex)) collected.add(step)
            }
        }

        // If knownStepCount was omitted (0) and we hit a previously learned JSON ceiling, probe Binary Protobuf
        val postInitialCeiling = learnedJsonStepCeiling(targetUuid)
        if (knownStepCount == 0 &&
            !isBinaryProtobufStepsUnsupported(targetUuid) &&
            postInitialCeiling != null &&
            collected.size >= postInitialCeiling
        ) {
            val protoSteps = runCatching {
                fetchTrajectoryStepsProtobuf(
                    cascadeId = cascadeId,
                    startIndex = 0,
                    endIndex = collected.size,
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = isRemoteCloud,
                )
            }.getOrNull()
            if (protoSteps != null && protoSteps.size > collected.size) {
                stateMutex.withLock { wokenInstanceCascadeKeys.add(wakeKey) }
                return protoSteps
            }
        }

        // Dynamic stepOffset pagination with automatic truncation & stall detection (no hardcoded ceiling)
        var offset = collected.size
        var pagesFetched = 0
        val maxPaginationRounds = 32
        while (offset > 0 && knownStepCount > 0 && collected.size < knownStepCount && pagesFetched < maxPaginationRounds) {
            pagesFetched += 1
            val pageBody = buildTrajectoryRequestBody(cascadeId, activeCloudField, stepOffset = offset)
            val pageResp = try {
                callUnaryJson(
                    method = "GetCascadeTrajectorySteps",
                    body = pageBody,
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = isRemoteCloud,
                )
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: Throwable) {
                if (isJsonPayloadLimitError(e)) {
                    recordLearnedJsonStepCeiling(max(1, collected.size), targetUuid)
                }
                if (!isBinaryProtobufStepsUnsupported(targetUuid)) {
                    val protoSteps = runCatching {
                        fetchTrajectoryStepsProtobuf(
                            cascadeId = cascadeId,
                            startIndex = 0,
                            endIndex = knownStepCount,
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = isRemoteCloud,
                        )
                    }.getOrNull()
                    if (protoSteps != null && protoSteps.size > collected.size) {
                        recordLearnedJsonStepCeiling(max(1, collected.size), targetUuid)
                        return protoSteps
                    }
                }
                break
            }

            val pageCeiling = extractJsonTruncationCeiling(pageResp, fallbackStepCount = collected.size)
            if (pageCeiling != null) {
                recordLearnedJsonStepCeiling(max(collected.size, pageCeiling), targetUuid)
                if (!isBinaryProtobufStepsUnsupported(targetUuid)) {
                    val protoSteps = runCatching {
                        fetchTrajectoryStepsProtobuf(
                            cascadeId = cascadeId,
                            startIndex = 0,
                            endIndex = max(knownStepCount, pageCeiling),
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = isRemoteCloud,
                        )
                    }.getOrNull()
                    if (protoSteps != null && protoSteps.size >= collected.size) {
                        return protoSteps
                    }
                }
                break
            }

            val pageSteps = (pageResp["steps"] as? JsonArray)?.toList().orEmpty()
            var addedNew = false
            pageSteps.forEachIndexed { idxOffset, el ->
                JsonStepAndSummaryDecoder.decodeJsonStep(el, cascadeId, offset + idxOffset)?.let { step ->
                    if (seen.add(step.stepIndex)) {
                        collected.add(step)
                        addedNew = true
                    }
                }
            }
            if (pageSteps.isEmpty() || !addedNew) {
                recordLearnedJsonStepCeiling(max(1, collected.size), targetUuid)
                if (!isBinaryProtobufStepsUnsupported(targetUuid)) {
                    val protoSteps = runCatching {
                        fetchTrajectoryStepsProtobuf(
                            cascadeId = cascadeId,
                            startIndex = 0,
                            endIndex = knownStepCount,
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = isRemoteCloud,
                        )
                    }.getOrNull()
                    if (protoSteps != null && protoSteps.size > collected.size) {
                        return protoSteps
                    }
                }
                break
            }
            offset = max(offset + pageSteps.size, collected.size)
        }

        return collected.sortedBy { it.stepIndex }
    }

    // MARK: - PC Core Interactions (StartCascade, SendMessage, Approve/Reject, Cancel)

    public suspend fun startCascade(
        workspaceUri: String,
        initialPrompt: String = "",
        modelId: String = "MODEL_PLACEHOLDER_M37",
        cloudProjectId: String? = null,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
        localProjectId: String? = null,
    ): String {
        val effectiveCloudProjectId = cloudProjectId?.trim()?.takeIf {
            it.isNotEmpty() && !AntigravityCloudDetector.isNoProjectSlug(it)
        }
        val protoModel = JsonStepAndSummaryDecoder.normalizeProtoModelEnum(modelId)
        val clientCid = randomUuidV4()
        val isCloudRequest = isCloud || !effectiveCloudProjectId.isNullOrEmpty()
        val startMs = currentTimeMillis()

        // Direct OnePlatform 1-hop `StartCascade` for Antigravity Cloud:
        // completely bypasses the Mac mini Relay tunnel and works even when Mac mini is offline.
        // Skip Direct OnePlatform when `initialPrompt` is blank (OnePlatform requires a non-empty prompt).
        val allowDesktopFallbackForStart = shouldFallbackCloudToDesktopRelay()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isCloudRequest) {
            if (initialPrompt.isBlank()) {
                if (!allowDesktopFallbackForStart) {
                    throw AntigravityRpcError.HttpError(
                        400,
                        "Antigravity Cloud conversation requires an initial prompt. Tap Retry.",
                    )
                }
            } else if (stateMutex.withLock { directOnePlatformCloudUnsupported }) {
                if (!allowDesktopFallbackForStart) {
                    throw toDirectCloudRpcError("start conversation", "disabled")
                }
            } else {
                val directId = tryStartAndSendDirectCloudCascade(
                    workspaceUri = workspaceUri,
                    message = initialPrompt,
                    attachments = emptyList(),
                    modelId = protoModel,
                    permissionPreset = null,
                    cloudProjectId = effectiveCloudProjectId,
                    isModelAlias = false,
                )
                if (!directId.isNullOrEmpty()) {
                    return directId
                }
            }
        }

        val explicitLocal = if (!isCloudRequest) {
            localProjectId?.trim()?.takeIf {
                it.isNotEmpty() &&
                    !it.equals(DirectOnePlatformCodec.STANDALONE_PROJECT_ID, ignoreCase = true) &&
                    !AntigravityCloudDetector.isNoProjectSlug(it)
            }
        } else {
            null
        }
        val isScratchOrContainerWorkspace = workspaceUri.isNotEmpty() && (
            AntigravityCloudDetector.isGenericContainerUri(workspaceUri) ||
                AntigravityCloudDetector.isPlaygroundScratchUri(workspaceUri)
            )
        val effectiveLocalProjectId: String? = when {
            isCloudRequest || isScratchOrContainerWorkspace -> null
            explicitLocal != null -> explicitLocal
            workspaceUri.isNotEmpty() -> resolveLocalProjectIdForWorkspace(
                workspaceUri = workspaceUri,
                instanceUuidOverride = instanceUuidOverride,
            )
            else -> null
        }
        val localProjEnvUnsupported = if (!isCloudRequest && effectiveLocalProjectId != null) {
            stateMutex.withLock {
                capabilityProfilesByHost[hostCapabilityKey(instanceUuidOverride)]
                    ?.strippedFieldsByMethod
                    ?.get("StartCascade")
                    ?.any { it.equals("projectEnvConfig", ignoreCase = true) } == true
            }
        } else {
            false
        }
        val shouldTryLocalProjectEnv = !isCloudRequest && effectiveLocalProjectId != null && !localProjEnvUnsupported

        fun buildStartBody(
            cloudField: CloudTrajectoryBackendField?,
            useLocalProjectEnv: Boolean = shouldTryLocalProjectEnv,
        ): JsonObject = buildJsonObject {
            if (channel != RemoteConnectionChannel.CLOUD_RELAY) {
                put("cascadeId", clientCid)
            }
            put("metadata", buildJsonObject {
                put("ideName", "antigravity-kmp")
                put("ideVersion", "2.33.0")
            })
            put("modelId", protoModel)
            if (!effectiveCloudProjectId.isNullOrEmpty()) {
                cloudField?.jsonKey?.let { put(it, "BACKEND_TYPE_REMOTE_AICODE") }
                put("projectEnvConfig", buildJsonObject {
                    put("projectId", effectiveCloudProjectId)
                    put("defaultProjectEnvironment", JsonObject(emptyMap()))
                })
            } else if (isCloud) {
                cloudField?.jsonKey?.let { put(it, "BACKEND_TYPE_REMOTE_AICODE") }
            } else if (useLocalProjectEnv && effectiveLocalProjectId != null) {
                put("projectEnvConfig", buildJsonObject {
                    put("projectId", effectiveLocalProjectId)
                    put("defaultProjectEnvironment", JsonObject(emptyMap()))
                })
            } else if (workspaceUri.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(workspaceUri)) {
                put("workspaceUris", buildJsonArray { add(JsonPrimitive(workspaceUri)) })
            }
            if (initialPrompt.isNotEmpty()) {
                put("initialUserInput", initialPrompt)
            }
        }

        val candidates: List<CloudTrajectoryBackendField?> = if (isCloudRequest) {
            orderedCloudBackendFields("StartCascade", instanceUuidOverride)
        } else {
            listOf(null)
        }

        var lastError: Throwable? = null
        var res: JsonObject? = null
        var succeededCloudVariant: CloudTrajectoryBackendField? = null
        for (variant in candidates) {
            if (!isCloudRequest && shouldTryLocalProjectEnv) {
                var localEnvError: AntigravityRpcError.HttpError? = null
                var attempt = 0
                while (attempt < 2) {
                    attempt += 1
                    try {
                        res = callUnaryJson(
                            method = "StartCascade",
                            body = buildStartBody(null, useLocalProjectEnv = true),
                            instanceUuidOverride = instanceUuidOverride,
                            allowCrossHostFailover = false,
                            allowStripUnknownFields = false,
                            perCallTimeoutMs = 45_000L,
                        )
                        localEnvError = null
                        break
                    } catch (e: AntigravityRpcError.Unauthorized) {
                        logProtocolDiagnostic("ChatSend StartCascade unauthorized isCloud=false t=${currentTimeMillis() - startMs}ms")
                        throw e
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: AntigravityRpcError.HttpError) {
                        if (ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e) ||
                            e.statusCode !in setOf(400, 404, 422)
                        ) {
                            logProtocolDiagnostic("ChatSend StartCascade fail isCloud=false hasLocalProj=true status=${e.statusCode} err=${e.body.take(140)} t=${currentTimeMillis() - startMs}ms")
                            throw e
                        }
                        val unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)
                        if (unknownField != null) {
                            mutateCapabilityProfile(instanceUuidOverride) { p ->
                                p.recordStrippedField(unknownField, forMethod = "StartCascade")
                            }
                            if (!unknownField.equals("projectEnvConfig", ignoreCase = true) && attempt < 2) {
                                continue
                            }
                        } else {
                            evictLocalProjectId(effectiveLocalProjectId, instanceUuidOverride)
                        }
                        localEnvError = e
                        break
                    } catch (e: Throwable) {
                        logProtocolDiagnostic("ChatSend StartCascade throw isCloud=false err=${(e.message ?: e::class.simpleName).orEmpty().take(140)} t=${currentTimeMillis() - startMs}ms")
                        throw e
                    }
                }
                if (res != null) {
                    break
                }
                if (localEnvError != null && workspaceUri.isNotEmpty() && !AntigravityCloudDetector.isGenericContainerUri(workspaceUri)) {
                    logProtocolDiagnostic("ChatSend StartCascade localProjectEnv fallback->workspaceUris status=${localEnvError.statusCode} err=${localEnvError.body.take(100)}")
                    res = callUnaryJson(
                        method = "StartCascade",
                        body = buildStartBody(null, useLocalProjectEnv = false),
                        instanceUuidOverride = instanceUuidOverride,
                        allowCrossHostFailover = false,
                        allowStripUnknownFields = true,
                        perCallTimeoutMs = 45_000L,
                    )
                    break
                } else if (localEnvError != null) {
                    throw localEnvError
                }
            }
            try {
                res = callUnaryJson(
                    method = "StartCascade",
                    body = buildStartBody(variant, useLocalProjectEnv = false),
                    instanceUuidOverride = instanceUuidOverride,
                    allowCrossHostFailover = isCloudRequest,
                    allowStripUnknownFields = !isCloudRequest || variant == null || variant == CloudTrajectoryBackendField.NONE,
                    perCallTimeoutMs = 45_000L,
                )
                if (variant != null) {
                    succeededCloudVariant = variant
                    recordPreferredCloudBackendField("StartCascade", instanceUuidOverride, variant)
                }
                break
            } catch (e: AntigravityRpcError.Unauthorized) {
                logProtocolDiagnostic("ChatSend StartCascade unauthorized isCloud=$isCloudRequest t=${currentTimeMillis() - startMs}ms")
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityRpcError.HttpError) {
                lastError = e
                val unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)
                if (unknownField != null) {
                    mutateCapabilityProfile(instanceUuidOverride) { p ->
                        p.recordStrippedField(unknownField, forMethod = "StartCascade")
                    }
                    // If the unknown field is `backend` or `backendType`, let the outer loop try the
                    // alternate Cloud backend field (`backendType` / bare). If it's another field such as
                    // `projectEnvConfig`, retry immediately with self-healing enabled on the same variant.
                    val isBackendKey = unknownField.equals("backend", ignoreCase = true) ||
                        unknownField.equals("backendType", ignoreCase = true)
                    if (isBackendKey && variant != null && variant != CloudTrajectoryBackendField.NONE) {
                        continue
                    }
                    if (!isBackendKey && isCloudRequest && variant != null && variant != CloudTrajectoryBackendField.NONE) {
                        res = callUnaryJson(
                            method = "StartCascade",
                            body = buildStartBody(variant, useLocalProjectEnv = false),
                            instanceUuidOverride = instanceUuidOverride,
                            allowCrossHostFailover = true,
                            allowStripUnknownFields = true,
                            perCallTimeoutMs = 45_000L,
                        )
                        succeededCloudVariant = variant
                        recordPreferredCloudBackendField("StartCascade", instanceUuidOverride, variant)
                        break
                    }
                }
                logProtocolDiagnostic("ChatSend StartCascade fail isCloud=$isCloudRequest hasCloudProj=${!cloudProjectId.isNullOrEmpty()} status=${e.statusCode} err=${e.body.take(140)} t=${currentTimeMillis() - startMs}ms")
                throw e
            } catch (e: Throwable) {
                logProtocolDiagnostic("ChatSend StartCascade throw isCloud=$isCloudRequest err=${(e.message ?: e::class.simpleName).orEmpty().take(140)} t=${currentTimeMillis() - startMs}ms")
                throw e
            }
        }

        val responseObj = res ?: throw (lastError ?: AntigravityRpcError.HttpError(502, "StartCascade failed"))
        val returnedId = extractServerCascadeId(responseObj)
        if (!returnedId.isNullOrEmpty()) {
            val pinnedUuid = pinnedInstanceForCascade(returnedId)
            if (succeededCloudVariant != null && !pinnedUuid.isNullOrEmpty() && pinnedUuid != instanceUuidOverride) {
                recordPreferredCloudBackendField("StartCascade", pinnedUuid, succeededCloudVariant)
            }
            if (channel == RemoteConnectionChannel.CLOUD_RELAY && isCloudRequest && '/' !in returnedId) {
                // Bare UUID allocated by Desktop `language_server` Relay fallback does not exist in
                // OnePlatform's `JetskiRemoteAgentProxyService` table; mark missing so subsequent
                // `SendUserCascadeMessage` and `fetchAllTrajectorySteps` skip 3x 404 probes in 0ms.
                markDirectCloudCascadeMissing(returnedId)
            }
            logProtocolDiagnostic("ChatSend StartCascade ok cid=${returnedId.take(8)} isCloud=$isCloudRequest hasCloudProj=${!cloudProjectId.isNullOrEmpty()} t=${currentTimeMillis() - startMs}ms")
            return returnedId
        }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            logProtocolDiagnostic("ChatSend StartCascade emptyId isCloud=$isCloudRequest t=${currentTimeMillis() - startMs}ms")
            throw AntigravityRpcError.HttpError(502, "StartCascade did not return a conversation ID")
        }
        return clientCid
    }

    public suspend fun sendUserCascadeMessage(
        cascadeId: String,
        message: String,
        attachments: List<ComposerAttachmentChip> = emptyList(),
        modelId: String = "MODEL_PLACEHOLDER_M37",
        effort: ThinkingEffortLevel = ThinkingEffortLevel.HIGH,
        mode: CascadeExecutionMode = CascadeExecutionMode.PLANNING,
        agentPersona: String = "Default",
        isCloud: Boolean = false,
        permissionPreset: AgentPermissionPreset? = null,
        instanceUuidOverride: String? = null,
        isModelAlias: Boolean = false,
        deliveryStrategy: MessageDeliveryStrategy = MessageDeliveryStrategy.UNSPECIFIED,
        clientMessageId: String? = null,
    ) {
        val isRemoteCloud = isKnownCloudCascade(cascadeId, isCloud = isCloud)
        val protoModel = JsonStepAndSummaryDecoder.normalizeProtoModelEnum(modelId)
        val effectivePermission = (permissionPreset ?: AgentPermissionPreset.INHERIT_GLOBAL)
            .resolveForRuntime(isRemote = isRemoteCloud)
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        val resolvedClientMessageId = clientMessageId?.trim()?.takeIf { it.isNotEmpty() }
            ?: "msg-${currentTimeMillis()}-${Random.nextInt(100_000, 999_999)}"

        // Direct OnePlatform 1-hop `SendUserCascadeMessage` for Antigravity Cloud:
        // sends prompt + inline media + @file/@folder/@code scope items + model override directly
        // to `aicode.clients6.google.com` with 3x backoff retry and never falls back to Desktop Relay
        // unless `shouldFallbackCloudToDesktopRelay()` is true.
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isRemoteCloud) {
            val directDisabled = stateMutex.withLock {
                directOnePlatformCloudUnsupported || "SendUserCascadeMessage" in unsupportedDirectOnePlatformMethods
            }
            if (directDisabled) {
                if (!allowDesktopFallback) {
                    throw toDirectCloudRpcError("send message", "disabled")
                }
            } else {
                var candidates = buildDirectCloudConversationCandidates(cascadeId)
                if (candidates.isEmpty()) {
                    if (!allowDesktopFallback) {
                        throw toDirectCloudRpcError("send message", "http-404:conversation-not-found")
                    }
                } else {
                    val sendStartMs = currentTimeMillis()
                    val cidTag = cascadeId.take(28)
                    var lastReason = "not-found"
                    val trimmedCascadeId = cascadeId.trim()
                    val hasMappedCloudId = '/' in trimmedCascadeId || stateMutex.withLock {
                        trimmedCascadeId in authoritativeCloudIds || qualifiedCloudIdByBareId.containsKey(trimmedCascadeId)
                    }
                    val hasInlineMedia = attachments.any { !it.inlinePayload.isNullOrEmpty() }
                    if (!hasMappedCloudId && candidates.size > 1 && hasInlineMedia) {
                        // Resolve unmapped bare UUIDs via 55-byte `GetConversation(pageSize = 1)` probes
                        // BEFORE uploading multi-MB photo payloads 3 times sequentially to 404 endpoints.
                        val (matched, reason) = resolveMultiCandidateDirectCloudId(
                            cascadeId = cascadeId,
                            candidates = candidates,
                        )
                        if (matched != null) {
                            candidates = listOf(matched)
                        } else {
                            candidates = emptyList()
                            lastReason = reason
                        }
                    }
                    val resolvedCloudModelId = resolveDirectCloudModelId(
                        requestedModelId = if (isModelAlias) modelId else protoModel,
                        isModelAlias = isModelAlias,
                        fetchCatalogIfMissing = false,
                    )
                    var allNotFound = candidates.isNotEmpty()
                    for (candidate in candidates) {
                        val reqWithConfig = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
                            cascadeId = candidate,
                            messageText = message,
                            attachments = attachments,
                            modelId = resolvedCloudModelId,
                            isModelAlias = isModelAlias && resolvedCloudModelId != null,
                            deliveryStrategy = deliveryStrategy.protoInt,
                            clientMessageId = resolvedClientMessageId,
                            includeConfigOverrides = true,
                        )
                        val reqWithoutConfig = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
                            cascadeId = candidate,
                            messageText = message,
                            attachments = attachments,
                            modelId = null,
                            isModelAlias = false,
                            deliveryStrategy = 0,
                            clientMessageId = null,
                            includeConfigOverrides = false,
                        )
                        try {
                            var res = callDirectOnePlatformUnary(
                                rpcMethod = "SendUserCascadeMessage",
                                requestBody = reqWithConfig,
                                perCallTimeoutMs = 30_000L,
                                allowNotFoundOn400 = true,
                            )
                            var initialReason = when (val first = res) {
                                is DirectOnePlatformUnaryResult.Ok -> null
                                is DirectOnePlatformUnaryResult.NotFound -> first.detail
                                is DirectOnePlatformUnaryResult.Unavailable -> first.reason
                            }
                            if (initialReason != null && isDirectOnePlatformPreconditionReason(initialReason)) {
                                // Existing 3P Cloud conversation's microVM may be dormant/suspended:
                                // wake via EnsureEnvironment(cascadeId) until CONNECTED and retry once.
                                val wakeOutcome = ensureThreePVmDirect(
                                    cascadeId = candidate,
                                    maxWaitMs = directCloudEnsureEnvMaxWaitMs,
                                )
                                if (wakeOutcome.isConnected) {
                                    res = callDirectOnePlatformUnary(
                                        rpcMethod = "SendUserCascadeMessage",
                                        requestBody = reqWithConfig,
                                        perCallTimeoutMs = 30_000L,
                                        allowNotFoundOn400 = true,
                                    )
                                    initialReason = when (val retried = res) {
                                        is DirectOnePlatformUnaryResult.Ok -> null
                                        is DirectOnePlatformUnaryResult.NotFound -> retried.detail
                                        is DirectOnePlatformUnaryResult.Unavailable -> retried.reason
                                    }
                                }
                            }
                            if (initialReason != null &&
                                isDirectOnePlatformInvalidArgumentReason(initialReason) &&
                                !reqWithConfig.contentEquals(reqWithoutConfig)
                            ) {
                                res = callDirectOnePlatformUnary(
                                    rpcMethod = "SendUserCascadeMessage",
                                    requestBody = reqWithoutConfig,
                                    perCallTimeoutMs = 30_000L,
                                    allowNotFoundOn400 = true,
                                )
                            }
                            when (res) {
                                is DirectOnePlatformUnaryResult.Ok -> {
                                    val returnedId = DirectOnePlatformCodec.decodeSendUserCascadeMessageResponse(res.payload) ?: candidate
                                    recordDirectCloudConversationMatch(cascadeId, returnedId)
                                    logStepSyncDiag("CloudSend(directCloud) OK cid=$cidTag att=${attachments.size} t=${currentTimeMillis() - sendStartMs}ms")
                                    return
                                }
                                is DirectOnePlatformUnaryResult.NotFound -> {
                                    lastReason = res.detail
                                    if (isDirectOnePlatformInvalidArgumentReason(res.detail) ||
                                        isDirectOnePlatformPreconditionReason(res.detail)
                                    ) {
                                        allNotFound = false
                                        break
                                    }
                                }
                                is DirectOnePlatformUnaryResult.Unavailable -> {
                                    allNotFound = false
                                    lastReason = res.reason
                                    break
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            allNotFound = false
                            lastReason = if (isTransportTimeoutError(e)) {
                                "timeout"
                            } else {
                                (e.message ?: e::class.simpleName ?: "error").take(80)
                            }
                            break
                        }
                        if (stateMutex.withLock { directOnePlatformCloudUnsupported }) {
                            allNotFound = false
                            break
                        }
                    }
                    if (allNotFound && lastReason.startsWith("http-404") && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
                        markDirectCloudCascadeMissing(cascadeId)
                    }
                    logStepSyncDiag("CloudSend(directCloud) failed cid=$cidTag reason=$lastReason t=${currentTimeMillis() - sendStartMs}ms")
                    if (!allowDesktopFallback) {
                        throw toDirectCloudRpcError("send message", lastReason, timedOut = lastReason == "timeout")
                    }
                    val (allKnownDesktopsOffline, isDisabledNow) = stateMutex.withLock {
                        (cachedRelayInstances.isNotEmpty() && cachedRelayInstances.none { it.status.isReachable }) to
                            directOnePlatformCloudUnsupported
                    }
                    if (allKnownDesktopsOffline && !isDisabledNow) {
                        throw AntigravityRpcError.HttpError(
                            502,
                            "Antigravity Cloud could not send message ($lastReason). Tap Retry.",
                        )
                    }
                }
            }
        }

        val mediaEntries = mutableListOf<JsonObject>()
        val items = buildJsonArray {
            add(buildJsonObject { put("text", message) })
            for (chip in attachments) {
                val uri = chip.targetUri ?: chip.label
                if (!chip.inlinePayload.isNullOrEmpty()) {
                    mediaEntries.add(buildJsonObject {
                        put("mimeType", chip.mimeType ?: when (chip.kind) {
                            ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT -> "image/jpeg"
                            ComposerAttachmentChip.Kind.PDF_DOCUMENT -> "application/pdf"
                            ComposerAttachmentChip.Kind.AUDIO_CLIP -> "audio/m4a"
                            ComposerAttachmentChip.Kind.VIDEO_CLIP -> "video/mp4"
                            else -> "application/octet-stream"
                        })
                        put("inlineData", chip.inlinePayload)
                        if (chip.label.isNotBlank()) {
                            put("description", chip.label)
                        }
                    })
                    continue
                }
                when (chip.kind) {
                    ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                    ComposerAttachmentChip.Kind.AUDIO_CLIP,
                    ComposerAttachmentChip.Kind.VIDEO_CLIP,
                    ComposerAttachmentChip.Kind.PDF_DOCUMENT,
                    ComposerAttachmentChip.Kind.FILE_MENTION -> {
                        add(buildJsonObject {
                            put("item", buildJsonObject {
                                put("file", buildJsonObject {
                                    put("absoluteUri", uri)
                                })
                            })
                        })
                    }
                    ComposerAttachmentChip.Kind.FOLDER -> {
                        add(buildJsonObject {
                            put("item", buildJsonObject {
                                put("directory", buildJsonObject {
                                    put("absoluteUri", uri)
                                })
                            })
                        })
                    }
                    ComposerAttachmentChip.Kind.RULE_MENTION -> {
                        val ruleName = chip.label.trim().removePrefix("@rule:").removePrefix("@").trim()
                        add(buildJsonObject {
                            put("item", buildJsonObject {
                                put("rule", buildJsonObject {
                                    put("rulePath", uri)
                                    if (ruleName.isNotEmpty()) put("ruleName", ruleName)
                                })
                            })
                        })
                    }
                    ComposerAttachmentChip.Kind.CONVERSATION_MENTION -> {
                        val convTitle = chip.label.trim().removePrefix("@").trim()
                        add(buildJsonObject {
                            put("item", buildJsonObject {
                                put("conversation", buildJsonObject {
                                    put("id", uri)
                                    if (convTitle.isNotEmpty()) put("title", convTitle)
                                })
                            })
                        })
                    }
                    ComposerAttachmentChip.Kind.PLUGIN_MENTION -> {
                        val displayName = chip.label.trim().removePrefix("@").trim()
                        val pluginName = uri.removePrefix("plugin://").trim().ifEmpty { displayName }
                        add(buildJsonObject {
                            put("item", buildJsonObject {
                                put("plugin", buildJsonObject {
                                    put("name", pluginName)
                                    if (displayName.isNotEmpty()) put("displayName", displayName)
                                    put("path", uri)
                                })
                            })
                        })
                    }
                    ComposerAttachmentChip.Kind.SKILL,
                    ComposerAttachmentChip.Kind.WORKFLOW -> {
                        val cmdName = chip.label.trim().removePrefix("/").removePrefix("@").trim()
                        val cmdType = if (chip.kind == ComposerAttachmentChip.Kind.SKILL) {
                            "SLASH_COMMAND_TYPE_SKILL"
                        } else {
                            "SLASH_COMMAND_TYPE_SYSTEM"
                        }
                        add(buildJsonObject {
                            put("item", buildJsonObject {
                                put("slashCommand", buildJsonObject {
                                    put("info", buildJsonObject {
                                        put("name", cmdName.ifEmpty { uri })
                                        put("type", cmdType)
                                    })
                                })
                            })
                        })
                    }
                    ComposerAttachmentChip.Kind.TERMINAL_LOG -> {
                        val procId = uri.removePrefix("terminal://").trim()
                        val termName = chip.label.trim()
                        add(buildJsonObject {
                            put("item", buildJsonObject {
                                put("terminal", buildJsonObject {
                                    if (procId.isNotEmpty()) put("processId", procId)
                                    if (termName.isNotEmpty()) put("name", termName)
                                })
                            })
                        })
                    }
                    ComposerAttachmentChip.Kind.DIFF_QUOTE -> {
                        val lineRangeRegex = Regex("""^(.*?)(?:#L(\d+)(?:-L?(\d+))?|:(\d+)(?:-(\d+))?)$""")
                        val match = lineRangeRegex.matchEntire(uri)
                        val baseUri = match?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: uri
                        val startLine = (match?.groupValues?.getOrNull(2)?.takeIf { it.isNotEmpty() }
                            ?: match?.groupValues?.getOrNull(4)?.takeIf { it.isNotEmpty() })?.toIntOrNull()
                        val endLine = (match?.groupValues?.getOrNull(3)?.takeIf { it.isNotEmpty() }
                            ?: match?.groupValues?.getOrNull(5)?.takeIf { it.isNotEmpty() })?.toIntOrNull()
                            ?: startLine
                        if (baseUri.startsWith("file://") || baseUri.startsWith("/")) {
                            add(buildJsonObject {
                                put("item", buildJsonObject {
                                    put("fileLineRange", buildJsonObject {
                                        put("absoluteUri", baseUri)
                                        if (startLine != null) put("startLine", startLine)
                                        if (endLine != null) put("endLine", endLine)
                                    })
                                })
                            })
                        } else {
                            add(buildJsonObject {
                                put("item", buildJsonObject {
                                    put("textBlock", buildJsonObject {
                                        put("label", chip.label)
                                        put("content", uri)
                                    })
                                })
                            })
                        }
                    }
                }
            }
        }

        val toolConfig = buildToolConfigForPermissionPreset(effectivePermission)

        val requestedModelObj = if (isModelAlias) {
            buildJsonObject { put("alias", modelId) }
        } else {
            buildJsonObject { put("model", protoModel) }
        }

        val plannerConfig = buildJsonObject {
            put("conversational", buildJsonObject {
                put("plannerMode", "CONVERSATIONAL_PLANNER_MODE_DEFAULT")
                put("agenticMode", mode == CascadeExecutionMode.PLANNING)
            })
            put("toolConfig", toolConfig)
            put("requestedModel", requestedModelObj)
            put("thinkingEffort", effort.protoWireValue)
            if (agentPersona != "Default" && agentPersona.isNotEmpty()) {
                put("agentPersona", agentPersona)
            }
            put("permissionPreset", effectivePermission.rawValue)
            if (isRemoteCloud && !isModelAlias && protoModel.startsWith("MODEL_")) {
                put("planModel", protoModel)
            }
        }

        val baseBody = buildJsonObject {
            put("cascadeId", cascadeId)
            put("items", items)
            if (mediaEntries.isNotEmpty()) {
                put("media", JsonArray(mediaEntries))
            }
            put("userResponse", message)
            if (deliveryStrategy != MessageDeliveryStrategy.UNSPECIFIED) {
                put("deliveryStrategy", deliveryStrategy.protoWireName)
            }
            if (!resolvedClientMessageId.isNullOrBlank()) {
                put("clientMessageId", resolvedClientMessageId)
            }
            put("metadata", buildJsonObject {
                put("ideName", "antigravity-kmp")
                put("ideVersion", "2.33.0")
            })
            put("cascadeConfig", buildJsonObject { put("plannerConfig", plannerConfig) })
            put("modelConfig", buildJsonObject {
                put("modelId", modelId)
                put("thinkingEffort", effort.protoWireValue)
                put("mode", mode.displayTitle.uppercase())
                put("agentPersona", agentPersona)
                put("permissionPreset", effectivePermission.rawValue)
            })
        }

        suspend fun sendToSingleInstance(
            targetUuid: String?,
            allowCrossHostFailover: Boolean,
        ) {
            val learnedCloudField = if (isRemoteCloud) preferredLearnedCloudSendField(targetUuid) else null
            val initialBody = learnedCloudField?.jsonKey?.let { key ->
                JsonObject(baseBody.toMutableMap().apply {
                    put(key, JsonPrimitive("BACKEND_TYPE_REMOTE_AICODE"))
                })
            } ?: baseBody
            val hasInlineMedia = mediaEntries.isNotEmpty()

            try {
                callUnaryJson(
                    method = "SendUserCascadeMessage",
                    body = initialBody,
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = allowCrossHostFailover,
                    perCallTimeoutMs = 60_000L,
                )
                val key = learnedCloudField?.jsonKey
                if (learnedCloudField != null && key != null) {
                    val wasStripped = stateMutex.withLock {
                        key in capabilityProfilesByHost[hostCapabilityKey(targetUuid)]
                            ?.strippedFieldsByMethod?.get("SendUserCascadeMessage").orEmpty()
                    }
                    if (!wasStripped) {
                        recordPreferredCloudBackendField("SendUserCascadeMessage", targetUuid, learnedCloudField)
                    }
                }
                return
            } catch (e: AntigravityRpcError.Unauthorized) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)) {
                    throw e
                }
                // Wake dormant disk/remote trajectory into language_server memory before retrying SendUserCascadeMessage.
                var wakeConfirmedNotFound = false
                try {
                    loadTrajectory(
                        cascadeId = cascadeId,
                        isCloud = isRemoteCloud,
                        instanceUuidOverride = targetUuid,
                        perCallTimeoutMs = 5_500L,
                    )
                } catch (wakeErr: AntigravityRpcError.Unauthorized) {
                    throw wakeErr
                } catch (wakeErr: CancellationException) {
                    throw wakeErr
                } catch (wakeErr: Throwable) {
                    if (ProtocolCompatibilityEngine.isTrajectoryNotFoundError(wakeErr)) {
                        wakeConfirmedNotFound = true
                    }
                    // Best-effort wake; still retry SendUserCascadeMessage (and Cloud backend variants below)
                    // unless LoadTrajectory confirmed 404 on a local window.
                }

                var retryError: Throwable? = null
                val skipDoomedLocalRetry = !isRemoteCloud && wakeConfirmedNotFound
                if (!(isRemoteCloud && hasInlineMedia) && !skipDoomedLocalRetry) {
                    try {
                        callUnaryJson(
                            method = "SendUserCascadeMessage",
                            body = baseBody,
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = allowCrossHostFailover,
                            perCallTimeoutMs = 60_000L,
                        )
                        return
                    } catch (re: AntigravityRpcError.Unauthorized) {
                        throw re
                    } catch (re: CancellationException) {
                        throw re
                    } catch (re: Throwable) {
                        if (!ProtocolCompatibilityEngine.isTrajectoryNotFoundError(re)) {
                            throw re
                        }
                        retryError = re
                    }
                }

                // For Cloud cascades that still return `not_found` after LoadTrajectory (or immediately for
                // multi-photo Cloud turns to avoid re-uploading MBs of untagged media), try explicit
                // `backend` / `backendType` routing hints if the host supports them.
                if (isRemoteCloud) {
                    val cloudVariants = orderedCloudBackendFields("SendUserCascadeMessage", targetUuid)
                        .filter { it.jsonKey != null }
                    for (variant in cloudVariants) {
                        val key = variant.jsonKey ?: continue
                        val taggedBody = JsonObject(baseBody.toMutableMap().apply {
                            put(key, JsonPrimitive("BACKEND_TYPE_REMOTE_AICODE"))
                        })
                        try {
                            callUnaryJson(
                                method = "SendUserCascadeMessage",
                                body = taggedBody,
                                instanceUuidOverride = targetUuid,
                                allowCrossHostFailover = allowCrossHostFailover,
                                allowStripUnknownFields = false,
                                perCallTimeoutMs = 60_000L,
                            )
                            recordPreferredCloudBackendField("SendUserCascadeMessage", targetUuid, variant)
                            return
                        } catch (ve: AntigravityRpcError.Unauthorized) {
                            throw ve
                        } catch (ve: CancellationException) {
                            throw ve
                        } catch (ve: AntigravityRpcError.HttpError) {
                            val unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(ve.body)
                            if (unknownField != null) {
                                mutateCapabilityProfile(targetUuid) { p ->
                                    p.recordStrippedField(unknownField, forMethod = "SendUserCascadeMessage")
                                }
                                val isBackendKey = unknownField.equals("backend", ignoreCase = true) ||
                                    unknownField.equals("backendType", ignoreCase = true)
                                if (!isBackendKey) {
                                    // Unrelated unknown field (e.g. thinkingEffort / permissionPreset) on a cold
                                    // capability profile: retry on the SAME Cloud backend variant with self-healing.
                                    try {
                                        callUnaryJson(
                                            method = "SendUserCascadeMessage",
                                            body = taggedBody,
                                            instanceUuidOverride = targetUuid,
                                            allowCrossHostFailover = allowCrossHostFailover,
                                            allowStripUnknownFields = true,
                                            perCallTimeoutMs = 60_000L,
                                        )
                                        recordPreferredCloudBackendField("SendUserCascadeMessage", targetUuid, variant)
                                        return
                                    } catch (healErr: AntigravityRpcError.Unauthorized) {
                                        throw healErr
                                    } catch (healErr: CancellationException) {
                                        throw healErr
                                    } catch (healErr: AntigravityRpcError.HttpError) {
                                        if (ProtocolCompatibilityEngine.isTrajectoryNotFoundError(healErr)) {
                                            continue
                                        }
                                        throw healErr
                                    }
                                }
                            }
                            if (unknownField != null || ve.statusCode == 400 || ProtocolCompatibilityEngine.isTrajectoryNotFoundError(ve)) {
                                continue
                            }
                            throw ve
                        }
                    }
                    if (hasInlineMedia) {
                        try {
                            callUnaryJson(
                                method = "SendUserCascadeMessage",
                                body = baseBody,
                                instanceUuidOverride = targetUuid,
                                allowCrossHostFailover = allowCrossHostFailover,
                                perCallTimeoutMs = 60_000L,
                            )
                            return
                        } catch (re: AntigravityRpcError.Unauthorized) {
                            throw re
                        } catch (re: CancellationException) {
                            throw re
                        } catch (re: Throwable) {
                            if (!ProtocolCompatibilityEngine.isTrajectoryNotFoundError(re)) {
                                throw re
                            }
                            retryError = re
                        }
                    }
                }
                throw retryError ?: e
            }
        }

        val sendStartMs = currentTimeMillis()
        val mediaCount = mediaEntries.size
        val mediaChars = mediaEntries.sumOf { (it["inlineData"] as? JsonPrimitive)?.contentOrNull?.length ?: 0 }
        val cidTag = cascadeId.take(8)

        if (channel != RemoteConnectionChannel.CLOUD_RELAY) {
            try {
                sendToSingleInstance(instanceUuidOverride, allowCrossHostFailover = false)
                logProtocolDiagnostic("ChatSend SendMsg ok cid=$cidTag direct isCloud=$isRemoteCloud media=$mediaCount mediaKB=${mediaChars / 1024} t=${currentTimeMillis() - sendStartMs}ms")
                return
            } catch (e: Throwable) {
                if (e !is CancellationException) {
                    logProtocolDiagnostic("ChatSend SendMsg fail cid=$cidTag direct isCloud=$isRemoteCloud media=$mediaCount err=${(e.message ?: e::class.simpleName).orEmpty().take(140)} t=${currentTimeMillis() - sendStartMs}ms")
                }
                throw e
            }
        }

        val pinnedTarget = pinnedInstanceForCascade(cascadeId)
        val primaryTarget = selectReachableRelayUuid(
            preferred = pinnedTarget ?: instanceUuidOverride,
            allowCrossHostFailover = isRemoteCloud,
        )
        val primaryError: Throwable = try {
            sendToSingleInstance(primaryTarget ?: instanceUuidOverride, allowCrossHostFailover = isRemoteCloud)
            logProtocolDiagnostic("ChatSend SendMsg ok cid=$cidTag relay isCloud=$isRemoteCloud media=$mediaCount mediaKB=${mediaChars / 1024} t=${currentTimeMillis() - sendStartMs}ms")
            return
        } catch (e: AntigravityRpcError.Unauthorized) {
            logProtocolDiagnostic("ChatSend SendMsg unauthorized cid=$cidTag isCloud=$isRemoteCloud t=${currentTimeMillis() - sendStartMs}ms")
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)) {
                logProtocolDiagnostic("ChatSend SendMsg fail cid=$cidTag relay isCloud=$isRemoteCloud media=$mediaCount mediaKB=${mediaChars / 1024} err=${(e.message ?: e::class.simpleName).orEmpty().take(140)} t=${currentTimeMillis() - sendStartMs}ms")
                throw e
            }
            e
        }

        // Primary instance confirmed `not_found` (never executed the turn). Probe reachable peer
        // instances — all reachable peers for Cloud cascades, or same-host-family peers (e.g. another
        // Antigravity window / restarted language_server on the same machine) for local cascades.
        val resolvedPrimary = (primaryTarget ?: instanceUuidOverride ?: currentResolvedInstanceUuid()).orEmpty()
        val probedUuids = mutableSetOf<String>()
        if (resolvedPrimary.isNotEmpty()) {
            probedUuids.add(resolvedPrimary)
        }

        suspend fun probePeers(instances: List<RelayInstanceInfo>): Boolean {
            val seedUuid = resolvedPrimary.ifEmpty { instanceUuidOverride ?: currentResolvedInstanceUuid().orEmpty() }
            val familySeed = instances.firstOrNull { it.uuid == seedUuid }?.name.orEmpty()
            val peers = instances.filter { inst ->
                inst.status.isReachable && inst.uuid !in probedUuids &&
                    (isRemoteCloud || (familySeed.isNotEmpty() && inst.sameHostFamily(familySeed)))
            }
            for (peer in peers) {
                probedUuids.add(peer.uuid)
                try {
                    sendToSingleInstance(peer.uuid, allowCrossHostFailover = false)
                    recordPinnedInstanceForCascade(cascadeId, peer.uuid)
                    if (instanceUuidOverride == null && !isRemoteCloud) {
                        stateMutex.withLock { resolvedInstanceUuidState = peer.uuid }
                    }
                    logProtocolDiagnostic("ChatSend SendMsg ok-peer cid=$cidTag peer=${peer.uuid.take(8)} isCloud=$isRemoteCloud media=$mediaCount t=${currentTimeMillis() - sendStartMs}ms")
                    return true
                } catch (e: AntigravityRpcError.Unauthorized) {
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (!ProtocolCompatibilityEngine.isTrajectoryNotFoundError(e)) {
                        logProtocolDiagnostic("ChatSend SendMsg fail-peer cid=$cidTag peer=${peer.uuid.take(8)} err=${(e.message ?: e::class.simpleName).orEmpty().take(140)} t=${currentTimeMillis() - sendStartMs}ms")
                        throw e
                    }
                }
            }
            return false
        }

        val cachedInstances = currentCachedRelayInstances()
        if (cachedInstances.isNotEmpty() && probePeers(cachedInstances)) {
            return
        }

        val refreshed = runCatching {
            withSafeTimeoutOrNull(4_000L) { listRelayInstances(timeoutMs = 3_500L) }
        }.getOrNull().orEmpty()
        if (refreshed.isNotEmpty()) {
            stateMutex.withLock {
                cachedRelayInstances = refreshed
                recordRelayInstanceVersionsLocked(refreshed)
            }
            if (probePeers(refreshed)) {
                return
            }
        }

        logProtocolDiagnostic("ChatSend SendMsg exhausted cid=$cidTag isCloud=$isRemoteCloud err=${(primaryError.message ?: primaryError::class.simpleName).orEmpty().take(140)} t=${currentTimeMillis() - sendStartMs}ms")
        throw primaryError
    }

    public suspend fun handleCascadeUserInteraction(
        payload: CascadeUserInteractionPayload,
        instanceUuidOverride: String? = null,
        isCloud: Boolean = false,
    ) {
        if (tryHandleInteractionDirectCloud(payload, isCloudHint = isCloud)) {
            return
        }
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(payload.cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val rc = payload.runCommand
        val perm = payload.permission
        val fp = payload.filePermission
        val qa = payload.askQuestion
        val genericConfirm = payload.genericConfirm

        val effectiveTrajectoryId = payload.effectiveTrajectoryId
        val interactionObj = buildJsonObject {
            put("trajectoryId", effectiveTrajectoryId)
            put("stepIndex", payload.stepIndex)
            when {
                rc != null -> {
                    put("runCommand", buildJsonObject {
                        put("confirm", rc.confirm)
                        put("proposedCommandLine", rc.proposedCommandLine)
                        put("submittedCommandLine", rc.submittedCommandLine)
                        if (channel != RemoteConnectionChannel.CLOUD_RELAY && rc.biometricVerified) {
                            put("faceIdVerified", true)
                        }
                    })
                }
                perm != null -> {
                    put("permission", buildJsonObject {
                        put("allow", perm.allow)
                        put("scope", perm.scope)
                        if (perm.grantPatterns.isNotEmpty() && perm.scope != "PERMISSION_SCOPE_ONCE") {
                            put("persistGrants", buildJsonObject {
                                put("allow", buildJsonArray { perm.grantPatterns.forEach { add(JsonPrimitive(it)) } })
                                put("deny", JsonArray(emptyList()))
                            })
                        }
                    })
                }
                fp != null -> {
                    put("filePermission", buildJsonObject {
                        put("allow", fp.allow)
                        put("scope", fp.scope)
                        fp.absolutePathUri?.takeIf { it.isNotEmpty() }?.let { put("absolutePathUri", it) }
                    })
                }
                qa != null -> {
                    put("askQuestion", buildJsonObject {
                        put(
                            "responses",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("selectedOptionIds", buildJsonArray { qa.selectedOptions.forEach { add(JsonPrimitive(it)) } })
                                        put("writeInResponse", qa.customResponse.orEmpty())
                                        put("skipped", false)
                                    },
                                )
                            },
                        )
                        put("cancelled", false)
                    })
                }
                genericConfirm != null -> {
                    val memberKey = payload.rawMemberKey ?: payload.kind.wireKey
                    if (payload.kind == RequestedInteraction.MemberKind.DEPLOY) {
                        put(memberKey, buildJsonObject { put("cancel", !genericConfirm) })
                    } else {
                        put(memberKey, buildJsonObject {
                            put("confirm", genericConfirm)
                            if (payload.kind != RequestedInteraction.MemberKind.APPROVAL_INTERACTION &&
                                payload.kind != RequestedInteraction.MemberKind.MCP &&
                                payload.kind != RequestedInteraction.MemberKind.SEND_COMMAND_INPUT &&
                                payload.kind != RequestedInteraction.MemberKind.READ_URL_CONTENT &&
                                payload.kind != RequestedInteraction.MemberKind.OPEN_BROWSER_URL &&
                                payload.kind != RequestedInteraction.MemberKind.BROWSER_ACTION &&
                                payload.kind != RequestedInteraction.MemberKind.RUN_EXTENSION_CODE
                            ) {
                                payload.approvalScope?.let { put("scope", it) }
                            }
                        })
                    }
                }
            }
        }

        val requestBody = buildJsonObject {
            put("cascadeId", payload.cascadeId)
            put("interaction", interactionObj)
        }

        try {
            callUnaryJson(
                method = "HandleCascadeUserInteraction",
                body = requestBody,
                instanceUuidOverride = effectiveInstanceUuid,
            )
        } catch (e: AntigravityRpcError.HttpError) {
            val lowerBody = e.body.lowercase()
            if (e.statusCode != 400 && !lowerBody.contains("unknown field") && !lowerBody.contains("invalid_argument")) {
                throw e
            }
            // Retry with minimal proto3-compatible fields matching exact upstream `cortex.proto`
            val fallbackObj = buildJsonObject {
                put("trajectoryId", effectiveTrajectoryId)
                put("stepIndex", payload.stepIndex)
                when {
                    rc != null -> {
                        put("runCommand", buildJsonObject {
                            put("confirm", rc.confirm)
                            put("proposedCommandLine", rc.proposedCommandLine)
                            put("submittedCommandLine", rc.submittedCommandLine)
                        })
                    }
                    perm != null -> {
                        put("permission", buildJsonObject {
                            put("allow", perm.allow)
                            put("scope", if (perm.allow) "PERMISSION_SCOPE_ONCE" else "PERMISSION_SCOPE_UNSPECIFIED")
                        })
                    }
                    fp != null -> {
                        put("filePermission", buildJsonObject {
                            put("allow", fp.allow)
                            put("scope", if (fp.allow) "PERMISSION_SCOPE_ONCE" else "PERMISSION_SCOPE_UNSPECIFIED")
                            fp.absolutePathUri?.takeIf { it.isNotEmpty() }?.let { put("absolutePathUri", it) }
                        })
                    }
                    qa != null -> {
                        put("askQuestion", buildJsonObject {
                            put("selectedOptions", buildJsonArray { qa.selectedOptions.forEach { add(JsonPrimitive(it)) } })
                            qa.customResponse?.let { put("customResponse", it) }
                        })
                    }
                    genericConfirm != null -> {
                        val memberKey = payload.rawMemberKey ?: payload.kind.wireKey
                        val useAllow = lowerBody.contains("\"confirm\"")
                        put(memberKey, buildJsonObject {
                            put(if (useAllow) "allow" else "confirm", genericConfirm)
                        })
                    }
                    else -> throw e
                }
            }
            callUnaryJson(
                method = "HandleCascadeUserInteraction",
                body = buildJsonObject {
                    put("cascadeId", payload.cascadeId)
                    put("interaction", fallbackObj)
                },
                instanceUuidOverride = effectiveInstanceUuid,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun cancelCascadeInvocation(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ) {
        val trimmed = cascadeId.trim()
        val isRemoteCloud = isKnownCloudCascade(trimmed, isCloud = false)
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isRemoteCloud) {
            if (stateMutex.withLock { directOnePlatformCloudUnsupported }) {
                if (!allowDesktopFallback) {
                    throw toDirectCloudRpcError("cancel conversation", "disabled")
                }
            } else {
                val candidates = buildDirectCloudConversationCandidates(trimmed)
                if (candidates.isEmpty() && !allowDesktopFallback) {
                    throw toDirectCloudRpcError("cancel conversation", "http-404:conversation-not-found")
                }
                val startMs = currentTimeMillis()
                var lastReason = "not-found"
                for (candidate in candidates) {
                    val reqBytes = ProtobufStepCodec.encodeCancelCascadeRequest(cascadeId = candidate)
                    try {
                        when (
                            val res = callDirectOnePlatformUnary(
                                rpcMethod = "CancelCascade",
                                requestBody = reqBytes,
                                perCallTimeoutMs = 8_000L,
                                allowNotFoundOn400 = true,
                            )
                        ) {
                            is DirectOnePlatformUnaryResult.Ok -> {
                                recordDirectCloudConversationMatch(trimmed, candidate)
                                logStepSyncDiag("CloudCancel(directCloud) OK cid=${trimmed.take(28)} t=${currentTimeMillis() - startMs}ms")
                                return
                            }
                            is DirectOnePlatformUnaryResult.NotFound -> {
                                lastReason = res.detail
                            }
                            is DirectOnePlatformUnaryResult.Unavailable -> {
                                lastReason = res.reason
                                break
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        lastReason = if (isTransportTimeoutError(e)) "timeout" else (e.message ?: e::class.simpleName ?: "error").take(80)
                        break
                    }
                    if (stateMutex.withLock { directOnePlatformCloudUnsupported }) break
                }
                logStepSyncDiag("CloudCancel(directCloud) failed cid=${trimmed.take(28)} reason=$lastReason t=${currentTimeMillis() - startMs}ms")
                if (!allowDesktopFallback) {
                    throw toDirectCloudRpcError("cancel conversation", lastReason, timedOut = lastReason == "timeout")
                }
                val (allKnownDesktopsOffline, directDisabled) = stateMutex.withLock {
                    (cachedRelayInstances.isNotEmpty() && cachedRelayInstances.none { it.status.isReachable }) to
                        directOnePlatformCloudUnsupported
                }
                if (allKnownDesktopsOffline && !directDisabled) {
                    throw AntigravityRpcError.HttpError(
                        502,
                        "Antigravity Cloud could not cancel conversation ($lastReason).",
                    )
                }
            }
        }

        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        callUnaryJson(
            method = "CancelCascadeInvocation",
            body = buildJsonObject { put("cascadeId", cascadeId) },
            instanceUuidOverride = effectiveInstanceUuid,
        )
    }

    @Throws(Throwable::class)
    public suspend fun pinCascade(cascadeId: String, isPinned: Boolean, instanceUuidOverride: String? = null) {
        if (tryUpsertConversationConfigDirectCloud(cascadeId = cascadeId, pinned = isPinned)) {
            return
        }
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val annotationsBody = buildJsonObject {
            put("cascadeId", cascadeId)
            put("annotations", buildJsonObject { put("pinned", isPinned) })
            put("mergeAnnotations", true)
        }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            callUnaryJson("UpdateConversationAnnotations", annotationsBody, instanceUuidOverride = effectiveInstanceUuid)
            return
        }
        try {
            callUnaryJson(
                method = "PinCascade",
                body = buildJsonObject {
                    put("cascadeId", cascadeId)
                    put("isPinned", isPinned)
                },
                instanceUuidOverride = effectiveInstanceUuid,
            )
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                callUnaryJson("UpdateConversationAnnotations", annotationsBody, instanceUuidOverride = effectiveInstanceUuid)
            } else {
                throw e
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun renameCascade(cascadeId: String, newTitle: String, instanceUuidOverride: String? = null) {
        if (tryUpsertConversationConfigDirectCloud(cascadeId = cascadeId, title = newTitle)) {
            return
        }
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val annotationsBody = buildJsonObject {
            put("cascadeId", cascadeId)
            put("annotations", buildJsonObject { put("title", newTitle) })
            put("mergeAnnotations", true)
        }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            callUnaryJson("UpdateConversationAnnotations", annotationsBody, instanceUuidOverride = effectiveInstanceUuid)
            return
        }
        try {
            callUnaryJson(
                method = "RenameCascade",
                body = buildJsonObject {
                    put("cascadeId", cascadeId)
                    put("title", newTitle)
                },
                instanceUuidOverride = effectiveInstanceUuid,
            )
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                callUnaryJson("UpdateConversationAnnotations", annotationsBody, instanceUuidOverride = effectiveInstanceUuid)
            } else {
                throw e
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun moveCascadeToWorkspace(
        cascadeId: String,
        workspaceUri: String,
        instanceUuidOverride: String? = null,
    ) {
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        callUnaryJson(
            method = "MoveCascadeToWorkspace",
            body = buildJsonObject {
                put("cascadeId", cascadeId)
                put("workspaceUri", workspaceUri)
            },
            instanceUuidOverride = effectiveInstanceUuid,
        )
    }

    @Throws(Throwable::class)
    public suspend fun archiveCascade(cascadeId: String, isArchived: Boolean = true, instanceUuidOverride: String? = null) {
        if (tryUpsertConversationConfigDirectCloud(cascadeId = cascadeId, archived = isArchived)) {
            return
        }
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val annotationsBody = buildJsonObject {
            put("cascadeId", cascadeId)
            put("annotations", buildJsonObject { put("archived", isArchived) })
            put("mergeAnnotations", true)
        }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            callUnaryJson("UpdateConversationAnnotations", annotationsBody, instanceUuidOverride = effectiveInstanceUuid)
            return
        }
        try {
            callUnaryJson(
                method = "ArchiveCascade",
                body = buildJsonObject {
                    put("cascadeId", cascadeId)
                    put("isArchived", isArchived)
                },
                instanceUuidOverride = effectiveInstanceUuid,
            )
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                callUnaryJson("UpdateConversationAnnotations", annotationsBody, instanceUuidOverride = effectiveInstanceUuid)
            } else {
                throw e
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun deleteCascade(cascadeId: String, instanceUuidOverride: String? = null) {
        if (tryDeleteConversationDirectCloud(cascadeId = cascadeId)) {
            return
        }
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val body = buildJsonObject { put("cascadeId", cascadeId) }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            callUnaryJson("DeleteCascadeTrajectory", body, instanceUuidOverride = effectiveInstanceUuid)
            return
        }
        try {
            callUnaryJson("DeleteCascade", body, instanceUuidOverride = effectiveInstanceUuid)
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                callUnaryJson("DeleteCascadeTrajectory", body, instanceUuidOverride = effectiveInstanceUuid)
            } else {
                throw e
            }
        }
    }

    /**
     * Synchronizes conversation read/unread state to Direct OnePlatform Cloud
     * (`UpsertConversationConfig.last_user_view_time`) or Desktop / Cloud Relay
     * (`UpdateConversationAnnotations` with `markedAsUnread` + `lastUserViewTime` fallback).
     */
    @Throws(Throwable::class)
    public suspend fun setCascadeUnread(
        cascadeId: String,
        isUnread: Boolean,
        updatedAtEpochMs: Long? = null,
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        val nowMs = currentTimeMillis()
        val targetViewEpochMs = if (isUnread) {
            // Strictly older than `updatedAtEpochMs` by 60s (and > Jan 1 2000 so Timestamp decodes)
            val baseMs = updatedAtEpochMs?.takeIf { it > 946_745_000_000L } ?: nowMs
            maxOf(946_685_000_000L, baseMs - 60_000L)
        } else {
            maxOf(nowMs, (updatedAtEpochMs ?: 0L) + 1_000L)
        }
        if (tryUpsertConversationConfigDirectCloud(cascadeId = cascadeId, lastUserViewTimeEpochMs = targetViewEpochMs)) {
            return
        }
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val timestampIso = JsonStepAndSummaryDecoder.formatIso8601Utc(targetViewEpochMs)
        val primaryAnnotations = buildJsonObject {
            if (isUnread) {
                put("markedAsUnread", true)
            } else {
                put("lastUserViewTime", timestampIso)
                put("markedAsUnread", false)
            }
        }
        val primaryBody = buildJsonObject {
            put("cascadeId", cascadeId)
            put("annotations", primaryAnnotations)
            put("mergeAnnotations", true)
        }
        try {
            callUnaryJson(
                method = "UpdateConversationAnnotations",
                body = primaryBody,
                instanceUuidOverride = effectiveInstanceUuid,
                perCallTimeoutMs = 8_000L,
            )
        } catch (e: AntigravityRpcError.HttpError) {
            if (e.statusCode == 400) {
                val fallbackBody = buildJsonObject {
                    put("cascadeId", cascadeId)
                    put("annotations", buildJsonObject { put("lastUserViewTime", timestampIso) })
                    put("mergeAnnotations", true)
                }
                callUnaryJson(
                    method = "UpdateConversationAnnotations",
                    body = fallbackBody,
                    instanceUuidOverride = effectiveInstanceUuid,
                    perCallTimeoutMs = 8_000L,
                )
            } else {
                throw e
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun markCascadeViewed(
        cascadeId: String,
        viewedAtEpochMs: Long = currentTimeMillis(),
        instanceUuidOverride: String? = null,
    ) {
        if (cascadeId.isBlank()) return
        if (tryUpsertConversationConfigDirectCloud(cascadeId = cascadeId, lastUserViewTimeEpochMs = viewedAtEpochMs)) {
            return
        }
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val timestampIso = JsonStepAndSummaryDecoder.formatIso8601Utc(viewedAtEpochMs)
        callUnaryJson(
            method = "UpdateConversationAnnotations",
            body = buildJsonObject {
                put("cascadeId", cascadeId)
                put("annotations", buildJsonObject { put("lastUserViewTime", timestampIso) })
                put("mergeAnnotations", true)
            },
            instanceUuidOverride = effectiveInstanceUuid,
            perCallTimeoutMs = 6_000L,
        )
    }

    // MARK: - Signed-In User Profile (`GetUserStatus`)

    @Throws(Throwable::class)
    public suspend fun fetchUserProfile(instanceUuidOverride: String? = null): LiveUserProfile? {
        val metaReq = buildJsonObject {
            put(
                "metadata",
                buildJsonObject {
                    put("ideName", "antigravity")
                    put("extensionName", "antigravity")
                    put("locale", "en")
                },
            )
        }
        val resp = try {
            callUnaryJson(
                method = "GetUserStatus",
                body = metaReq,
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = instanceUuidOverride == null,
                respectNegativeCache = false,
                perCallTimeoutMs = 10_000L,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        return V233RpcPayloadCodec.parseUserProfileResponse(resp)
    }

    // MARK: - Models, Quota & Custom Agents (`GetUserStatus` / `GetCascadeModelConfigData` / `GetCascadeModelConfigs` / `GetAvailableModels` / Cloud `ListAvailableModels`)

    private val cloudModelsTtlMs: Long = 300_000L

    /**
     * Fetches the live Antigravity Cloud model catalog via 1-hop Direct OnePlatform
     * `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/ListAvailableModels`.
     */
    @Throws(Throwable::class)
    public suspend fun fetchDirectCloudModelCatalog(forceRefresh: Boolean = false): LiveModelCatalogResult? {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return null
        val nowMs = currentTimeMillis()
        val cachedSnapshot = stateMutex.withLock {
            if (!forceRefresh &&
                cachedCloudGroupedModels.isNotEmpty() &&
                (nowMs - cachedCloudModelsFetchedAtMs) in 0L..cloudModelsTtlMs
            ) {
                Triple(cachedCloudGroupedModels, cachedCloudDefaultUpstreamModel, cachedCloudValidUpstreamModels)
            } else {
                null
            }
        }
        if (cachedSnapshot != null) {
            return LiveModelCatalogResult(
                models = cachedSnapshot.first,
                quota = null,
                customAgents = listOf("Default"),
                defaultModelId = cachedSnapshot.second ?: cachedSnapshot.first.firstOrNull { !it.isDisabled }?.modelId,
                isFromLiveServer = true,
            )
        }
        val disabled = stateMutex.withLock {
            directOnePlatformCloudUnsupported ||
                (!forceRefresh && "ListAvailableModels" in unsupportedDirectOnePlatformMethods)
        }
        if (disabled) return null
        val reqBytes = DirectOnePlatformCodec.encodeListAvailableModelsRequest()
        val res = try {
            callDirectOnePlatformUnary(
                rpcMethod = "ListAvailableModels",
                requestBody = reqBytes,
                perCallTimeoutMs = 7_000L,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        return when (res) {
            is DirectOnePlatformUnaryResult.Ok -> {
                val decoded = DirectOnePlatformCodec.decodeListAvailableModelsResponse(res.payload)
                if (decoded.groupedModels.isEmpty() || decoded.validModelIds.isEmpty()) {
                    null
                } else {
                    stateMutex.withLock {
                        cachedCloudValidUpstreamModels = decoded.validModelIds
                        cachedCloudDefaultUpstreamModel = decoded.defaultModelId
                        cachedCloudGroupedModels = decoded.groupedModels
                        cachedCloudModelsFetchedAtMs = currentTimeMillis()
                    }
                    LiveModelCatalogResult(
                        models = decoded.groupedModels,
                        quota = null,
                        customAgents = listOf("Default"),
                        defaultModelId = decoded.defaultModelId ?: decoded.groupedModels.firstOrNull()?.modelId,
                        isFromLiveServer = true,
                    )
                }
            }
            is DirectOnePlatformUnaryResult.NotFound -> {
                stateMutex.withLock {
                    unsupportedDirectOnePlatformMethods.add("ListAvailableModels")
                }
                null
            }
            is DirectOnePlatformUnaryResult.Unavailable -> null
        }
    }

    /**
     * Resolves a client-selected model ID to a model enum accepted by Antigravity Cloud
     * (`JetskiRemoteAgentProxyService/ListAvailableModels`), preventing immediate
     * `agent executor error: generic::not_found: model not found` failures when a Desktop-only
     * or synthetic fallback model ID is active in the composer.
     */
    internal suspend fun resolveDirectCloudModelId(
        requestedModelId: String,
        isModelAlias: Boolean = false,
        fetchCatalogIfMissing: Boolean = true,
    ): String? {
        if (isModelAlias) return null
        val trimmed = requestedModelId.trim()
        val normalized = if (trimmed.isEmpty()) "" else JsonStepAndSummaryDecoder.normalizeProtoModelEnum(trimmed)
        if (fetchCatalogIfMissing && channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val needFetch = stateMutex.withLock {
                cachedCloudValidUpstreamModels.isEmpty() &&
                    !directOnePlatformCloudUnsupported &&
                    "ListAvailableModels" !in unsupportedDirectOnePlatformMethods
            }
            if (needFetch) {
                fetchDirectCloudModelCatalog(forceRefresh = false)
            }
        }
        val (cloudValid, cloudDefault, cloudModels, desktopInfo) = stateMutex.withLock {
            Quad(
                cachedCloudValidUpstreamModels,
                cachedCloudDefaultUpstreamModel,
                cachedCloudGroupedModels,
                cachedDesktopModelsById[trimmed] ?: cachedDesktopModelsById[normalized],
            )
        }
        if (cloudValid.isEmpty()) {
            return normalized.ifEmpty { null }
        }
        if (normalized.isNotEmpty() && normalized in cloudValid) {
            return normalized
        }
        // Try matching by canonical family + effort (e.g. Desktop Gemini 4 Neon High -> Cloud Gemini 4 Neon High)
        val targetCanonicalName = desktopInfo?.canonicalDisplayName
            ?: inferCanonicalNameFromModelId(normalized)
        val targetEffort = desktopInfo?.effortForVariantModelId(trimmed)
            ?: desktopInfo?.effortForVariantModelId(normalized)
            ?: desktopInfo?.thinkingEffort
        if (!targetCanonicalName.isNullOrBlank()) {
            val familyMatch = cloudModels.firstOrNull { cloudModel ->
                cloudModel.canonicalDisplayName.equals(targetCanonicalName, ignoreCase = true) ||
                    cloudModel.canonicalDisplayName.contains(targetCanonicalName, ignoreCase = true) ||
                    targetCanonicalName.contains(cloudModel.canonicalDisplayName, ignoreCase = true)
            }
            if (familyMatch != null) {
                val matchedId = targetEffort?.let { familyMatch.resolvedModelId(it) } ?: familyMatch.modelId
                if (matchedId in cloudValid) {
                    return matchedId
                }
            }
        }
        return cloudDefault?.takeIf { it in cloudValid }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun inferCanonicalNameFromModelId(protoName: String): String? {
        val upper = protoName.trim().uppercase()
        return when {
            upper.contains("GEMINI_4_NEON") -> "Gemini 4 Neon"
            upper.contains("GEMINI_4_CARBON") -> "Gemini 4 Carbon"
            upper.contains("GEMINI_4_ARGON") -> "Gemini 4 Argon"
            upper.contains("GEMINI_4_HYDROGEN") -> "Gemini 4 Hydrogen"
            upper.contains("GEMINI_2_5_PRO") -> "Gemini 2.5 Pro"
            upper.contains("GEMINI_2_5_FLASH") -> "Gemini 2.5 Flash"
            else -> null
        }
    }

    public suspend fun fetchModelCatalog(
        forceRefresh: Boolean = false,
        preferCloud: Boolean = false,
    ): LiveModelCatalogResult {
        if (forceRefresh) {
            stateMutex.withLock {
                cachedValidUpstreamModels = null
                cachedDefaultUpstreamModel = null
                cachedCloudModelsFetchedAtMs = 0L
            }
        }
        suspend fun callCatalogRpc(
            method: String,
            body: JsonObject,
            respectNegativeCache: Boolean = false,
        ): JsonObject? = try {
            callUnaryJson(
                method = method,
                body = body,
                allowCrossHostFailover = true,
                respectNegativeCache = respectNegativeCache,
                perCallTimeoutMs = 7_000L,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }

        val quotaSummaryReq = buildJsonObject {
            put("request", JsonObject(emptyMap()))
            put("forceRefresh", forceRefresh)
        }

        if (preferCloud && channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val (cloudCatalog, quotaResp) = coroutineScope {
                val cloudDeferred = async { fetchDirectCloudModelCatalog(forceRefresh = forceRefresh) }
                val quotaDeferred = async {
                    if (currentActiveRelayInstance() != null || currentCachedRelayInstances().any { it.status.isReachable }) {
                        callCatalogRpc(
                            method = "RetrieveUserQuotaSummary",
                            body = quotaSummaryReq,
                            respectNegativeCache = !forceRefresh,
                        )
                    } else {
                        null
                    }
                }
                cloudDeferred.await() to quotaDeferred.await()
            }
            if (cloudCatalog != null) {
                val parsedSummaryQuota = quotaResp?.let {
                    V233RpcPayloadCodec.parseRetrieveUserQuotaSummaryResponse(
                        resp = it,
                        fallbackPlanName = cloudCatalog.accountPlanDisplayName,
                    )
                }
                return if (parsedSummaryQuota != null) {
                    cloudCatalog.copy(quota = parsedSummaryQuota)
                } else {
                    cloudCatalog
                }
            }
        }

        val parsedModels = mutableListOf<CascadeModelConfig>()
        val validIds = linkedSetOf<String>()
        var defaultModelId: String? = null
        var parsedQuota: ModelUsageQuota? = null
        var accountTier: V233RpcPayloadCodec.UserAccountTierInfo? = null
        val agents = mutableListOf("Default")

        val metadataObj = buildJsonObject {
            put("ideName", "antigravity")
            put("extensionName", "antigravity")
            put("locale", "en")
        }
        val cleanMetaReq = buildJsonObject {
            put("metadata", metadataObj)
        }
        val refreshMetaReq = buildJsonObject {
            put("forceRefresh", forceRefresh)
            put("metadata", metadataObj)
        }

        fun adoptSlice(slice: V233RpcPayloadCodec.DecodedModelCatalogSlice) {
            parsedModels.clear()
            parsedModels.addAll(slice.models)
            validIds.clear()
            validIds.addAll(slice.validIds)
            defaultModelId = slice.defaultModelId
            if (slice.quota != null) {
                parsedQuota = slice.quota
            }
            if (slice.accountTier != null) {
                accountTier = slice.accountTier
            }
            for (name in slice.inlineAgents) {
                if (name !in agents) agents.add(name)
            }
        }

        // 1. Query `GetUserStatus`, `RetrieveUserQuotaSummary` (authoritative weekly + 5h dual-pool
        // quota with `forceRefresh` support), and `GetAllCustomAgentConfigs` IN PARALLEL so
        // initial load and Refresh complete in a single round-trip.
        val (statusResp, quotaSummaryResp, agentResp) = coroutineScope {
            val statusDef = async { callCatalogRpc(method = "GetUserStatus", body = cleanMetaReq) }
            val quotaDef = async {
                callCatalogRpc(
                    method = "RetrieveUserQuotaSummary",
                    body = quotaSummaryReq,
                    respectNegativeCache = !forceRefresh,
                )
            }
            val agentsDef = async { callCatalogRpc(method = "GetAllCustomAgentConfigs", body = JsonObject(emptyMap())) }
            Triple(statusDef.await(), quotaDef.await(), agentsDef.await())
        }

        var userStatusSlice: V233RpcPayloadCodec.DecodedModelCatalogSlice? = null
        statusResp?.let { resp ->
            accountTier = V233RpcPayloadCodec.parseUserAccountTierInfo(resp)
            userStatusSlice = V233RpcPayloadCodec.parseClientModelConfigsResponse(
                obj = resp,
                accountTier = accountTier,
            )
        }

        // 2. Only fall back to `GetCascadeModelConfigData` / `GetCascadeModelConfigs` / `GetAvailableModels`
        // when `GetUserStatus` did not embed `cascadeModelConfigData` (e.g. older LS / Companion Bridge / mock).
        if (userStatusSlice == null || userStatusSlice?.models.isNullOrEmpty()) {
            var fetchedSlice: V233RpcPayloadCodec.DecodedModelCatalogSlice? = null

            callCatalogRpc(method = "GetCascadeModelConfigData", body = cleanMetaReq)?.let { cfgObj ->
                val slice = V233RpcPayloadCodec.parseClientModelConfigsResponse(
                    obj = cfgObj,
                    accountTier = accountTier,
                )
                if (slice != null && slice.models.isNotEmpty()) {
                    fetchedSlice = slice
                }
            }

            if (fetchedSlice == null) {
                callCatalogRpc(method = "GetCascadeModelConfigs", body = refreshMetaReq)?.let { cfgObj ->
                    val slice = V233RpcPayloadCodec.parseClientModelConfigsResponse(
                        obj = cfgObj,
                        accountTier = accountTier,
                    )
                    if (slice != null && slice.models.isNotEmpty()) {
                        fetchedSlice = slice
                    }
                }
            }

            if (fetchedSlice == null && userStatusSlice?.models.isNullOrEmpty()) {
                callCatalogRpc(
                    method = "GetAvailableModels",
                    body = buildJsonObject { put("forceRefresh", forceRefresh) },
                )?.let { availWrapper ->
                    val slice = V233RpcPayloadCodec.parseAvailableModelsResponse(
                        wrapper = availWrapper,
                        accountTier = accountTier,
                    )
                    if (slice.models.isNotEmpty()) {
                        fetchedSlice = slice
                    } else if (parsedQuota == null) {
                        parsedQuota = slice.quota
                    }
                }
            }

            (fetchedSlice ?: userStatusSlice)?.takeIf { it.models.isNotEmpty() }?.let(::adoptSlice)
        } else {
            userStatusSlice?.let(::adoptSlice)
        }

        // Prefer authoritative `RetrieveUserQuotaSummary` over synthesized 5h-only per-model fallback.
        quotaSummaryResp?.let { qResp ->
            V233RpcPayloadCodec.parseRetrieveUserQuotaSummaryResponse(
                resp = qResp,
                fallbackPlanName = accountTier?.planDisplayName ?: parsedQuota?.planTierLabel,
            )?.let { authoritativeQuota ->
                parsedQuota = authoritativeQuota
            }
        }

        val isFromLiveServer = parsedModels.isNotEmpty()

        stateMutex.withLock {
            if (validIds.isNotEmpty()) {
                cachedValidUpstreamModels = validIds
                cachedDefaultUpstreamModel = defaultModelId
                    ?: parsedModels.firstOrNull { !it.isDisabled }?.modelId
                cachedDesktopModelsById.clear()
                for (model in parsedModels) {
                    cachedDesktopModelsById[model.modelId] = model
                    for ((_, variantId) in model.effortVariantModelIds) {
                        cachedDesktopModelsById[variantId] = model
                    }
                }
            } else {
                cachedValidUpstreamModels = emptySet()
                cachedDefaultUpstreamModel = null
            }
        }

        if (!isFromLiveServer && !preferCloud && channel == RemoteConnectionChannel.CLOUD_RELAY) {
            fetchDirectCloudModelCatalog(forceRefresh = forceRefresh)?.let { cloudCatalog ->
                return if (parsedQuota != null) cloudCatalog.copy(quota = parsedQuota) else cloudCatalog
            }
        }

        agentResp?.let { resp ->
            for (name in V233RpcPayloadCodec.parseCustomAgentNames(resp)) {
                if (name !in agents) agents.add(name)
            }
        }

        if (isFromLiveServer) {
            val enabledModels = parsedModels.filterNot { it.isDisabled }
            val hasOrchestrator = enabledModels.any { it.isOrchestrator }
            val hasExtraEffort = enabledModels.any { ThinkingEffortLevel.EXTRA in it.supportedEfforts }
            val hasQuota = (parsedQuota != null)
            mutateCapabilityProfile(null) { profile ->
                profile
                    .recordPassiveSignal(
                        HostCapability.ORCHESTRATOR_MODELS,
                        if (hasOrchestrator) CapabilitySupportState.SUPPORTED else CapabilitySupportState.UNSUPPORTED,
                    )
                    .recordPassiveSignal(
                        HostCapability.THINKING_EFFORT_EXTRA,
                        if (hasExtraEffort) CapabilitySupportState.SUPPORTED else CapabilitySupportState.UNSUPPORTED,
                    )
                    .recordPassiveSignal(
                        HostCapability.USAGE_QUOTA,
                        if (hasQuota) CapabilitySupportState.SUPPORTED else CapabilitySupportState.UNSUPPORTED,
                    )
            }
        }

        val finalModels = parsedModels.ifEmpty { CascadeModelConfig.liveDefaultCatalog }
        val resolvedDefaultId = defaultModelId
            ?: finalModels.firstOrNull { !it.isDisabled }?.modelId
            ?: finalModels.firstOrNull()?.modelId
        return LiveModelCatalogResult(
            models = finalModels,
            quota = parsedQuota,
            customAgents = agents,
            defaultModelId = resolvedDefaultId,
            isFromLiveServer = isFromLiveServer,
            accountPlanDisplayName = accountTier?.planDisplayName ?: parsedQuota?.planTierLabel,
            isStarterOrFreeTier = accountTier?.isStarterOrFreeTier == true,
            upgradeSubscriptionUri = accountTier?.upgradeSubscriptionUri,
        )
    }

    // MARK: - Artifacts, Plan Review, Turn Diff Review & Git VCS (`UE11`, `UE12`)

    public suspend fun getArtifactSnapshots(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ): List<ArtifactSnapshot> {
        val res = callUnaryJson(
            method = "GetArtifactSnapshots",
            body = buildJsonObject { put("cascadeId", cascadeId) },
            instanceUuidOverride = instanceUuidOverride,
        )
        return V233RpcPayloadCodec.parseArtifactSnapshots(res)
    }

    private fun isTextualEmbedMime(mime: String): Boolean {
        val lower = mime.lowercase()
        return lower.startsWith("text/") ||
            lower.contains("svg") ||
            lower.contains("json") ||
            lower.contains("javascript") ||
            // `application/xml` & `+xml`, but not Office `vnd.openxmlformats-*` binaries.
            lower.endsWith("/xml") ||
            lower.endsWith("+xml")
    }

    private class ReadFileChunkResult(
        val bytes: ByteArray,
        val isTruncated: Boolean,
        val nextByteOffset: Long?,
    )

    private fun buildResolvedEmbedResource(
        uri: String,
        normalizedTarget: String,
        mime: String,
        bytes: ByteArray,
        source: EmbedResourceSource,
        isTruncated: Boolean = false,
        nextByteOffset: Long? = null,
    ): ResolvedEmbedResource {
        val isTextual = isTextualEmbedMime(mime)
        val trimCount = if (isTextual && isTruncated) {
            ResolvedEmbedResource.trimIncompleteTrailingUtf8Count(bytes)
        } else {
            0
        }
        val cleanBytes = if (trimCount > 0 && trimCount < bytes.size) {
            bytes.copyOf(bytes.size - trimCount)
        } else {
            bytes
        }
        val adjustedNextOffset = if (isTruncated && nextByteOffset != null) {
            (nextByteOffset - trimCount.toLong()).coerceAtLeast(0L)
        } else {
            nextByteOffset
        }
        val text = if (isTextual) ResolvedEmbedResource.decodePreviewTextOrNull(cleanBytes) else null
        return ResolvedEmbedResource(
            uri = uri,
            normalizedPath = normalizedTarget,
            mimeType = mime,
            textContent = text,
            binaryData = cleanBytes,
            source = source,
            isTruncated = isTruncated && (adjustedNextOffset ?: 0L) > 0L,
            nextByteOffset = adjustedNextOffset?.takeIf { isTruncated && it > 0L },
        )
    }

    private suspend fun readDesktopFileViaReadFileRpc(
        fileUri: String,
        cascadeId: String,
        maxBytes: Int,
        instanceUuidOverride: String?,
        startOffset: Long = 0L,
    ): ReadFileChunkResult? {
        val chunks = mutableListOf<ByteArray>()
        var totalBytes = 0
        var offset = startOffset.coerceAtLeast(0L)
        var lastTruncated = false
        for (attempt in 0 until 16) {
            val res = runCatching {
                callUnaryJson(
                    method = "ReadFile",
                    body = buildJsonObject {
                        put("uri", fileUri)
                        put("userInitiated", true)
                        if (cascadeId.isNotEmpty()) put("conversationId", cascadeId)
                        if (offset > 0L) put("offset", offset)
                    },
                    instanceUuidOverride = instanceUuidOverride,
                    perCallTimeoutMs = 15_000L,
                )
            }.getOrNull() ?: break
            val rawContent = (res["content"] as? JsonPrimitive)?.contentOrNull
            if (rawContent.isNullOrEmpty()) break
            val encoding = (res["encoding"] as? JsonPrimitive)?.contentOrNull?.lowercase()
            val chunk = CloudRelayJspbCodec.decodeBase64Flexible(rawContent)
                ?.takeIf { it.isNotEmpty() }
                ?: if (encoding == "utf-8") rawContent.encodeToByteArray() else null
            if (chunk == null || chunk.isEmpty()) break
            chunks.add(chunk)
            totalBytes += chunk.size
            val truncated = (res["truncated"] as? JsonPrimitive)?.booleanOrNull ?: false
            lastTruncated = truncated
            offset = startOffset.coerceAtLeast(0L) + totalBytes.toLong()
            if (!truncated || totalBytes >= maxBytes) break
        }
        if (totalBytes == 0) return null
        val merged = if (chunks.size == 1) {
            chunks[0]
        } else {
            ByteArray(totalBytes).also { out ->
                var pos = 0
                for (c in chunks) {
                    c.copyInto(out, pos)
                    pos += c.size
                }
            }
        }
        return ReadFileChunkResult(
            bytes = merged,
            isTruncated = lastTruncated,
            nextByteOffset = if (lastTruncated) offset else null,
        )
    }

    private suspend fun readDirectCloudFileViaOnePlatform(
        fileUri: String,
        cascadeId: String,
        maxBytes: Int,
        startOffset: Long = 0L,
    ): ReadFileChunkResult? {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY) return null
        if (stateMutex.withLock { directOnePlatformCloudUnsupported }) return null
        val trimmedCid = cascadeId.trim()
        val candidates = if (trimmedCid.isEmpty()) listOf("") else buildDirectCloudConversationCandidates(trimmedCid)
        if (candidates.isEmpty()) return null

        for (candidate in candidates) {
            val chunks = mutableListOf<ByteArray>()
            var totalBytes = 0
            var offset = startOffset.coerceAtLeast(0L)
            var foundMatch = false
            var lastTruncated = false
            for (attempt in 0 until 16) {
                val reqBytes = DirectOnePlatformCodec.encodeReadFileRequest(
                    uri = fileUri,
                    conversationId = candidate,
                    userInitiated = true,
                    offset = offset,
                )
                val res = runCatching {
                    callDirectOnePlatformUnary(
                        rpcMethod = "ReadFile",
                        requestBody = reqBytes,
                        perCallTimeoutMs = 15_000L,
                        allowNotFoundOn400 = true,
                    )
                }.getOrNull() ?: break
                when (res) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        foundMatch = true
                        if (trimmedCid.isNotEmpty() && candidate.isNotEmpty()) {
                            recordDirectCloudConversationMatch(trimmedCid, candidate)
                        }
                        val decoded = DirectOnePlatformCodec.decodeReadFileResponse(res.payload)
                        if (decoded.content.isEmpty()) break
                        chunks.add(decoded.content)
                        totalBytes += decoded.content.size
                        lastTruncated = decoded.truncated
                        offset = startOffset.coerceAtLeast(0L) + totalBytes.toLong()
                        if (!decoded.truncated || totalBytes >= maxBytes) break
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> break
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        if (totalBytes > 0) break
                        return null
                    }
                }
                if (!foundMatch) break
            }
            if (totalBytes > 0) {
                val merged = if (chunks.size == 1) {
                    chunks[0]
                } else {
                    ByteArray(totalBytes).also { out ->
                        var pos = 0
                        for (c in chunks) {
                            c.copyInto(out, pos)
                            pos += c.size
                        }
                    }
                }
                return ReadFileChunkResult(
                    bytes = merged,
                    isTruncated = lastTruncated,
                    nextByteOffset = if (lastTruncated) offset else null,
                )
            }
        }
        return null
    }

    public suspend fun fetchRemoteArtifactResource(
        uri: String,
        cascadeId: String,
        instanceUuidOverride: String? = null,
        startOffset: Long = 0L,
        maxBytesOverride: Int? = null,
    ): ResolvedEmbedResource? {
        val normalizedTarget = ResolvedEmbedResource.normalizePath(uri)
        if (normalizedTarget.isEmpty()) return null
        val targetBaseName = normalizedTarget.trimEnd('/').substringAfterLast('/').lowercase()
        val fileUri = ResolvedEmbedResource.toFileUriIfLocalPath(uri)
        val mime = ResolvedEmbedResource.inferredMimeType(uri)
        val maxBytes = (maxBytesOverride ?: ResolvedEmbedResource.maxPreviewBytes(uri)).coerceAtLeast(1)
        val safeOffset = startOffset.coerceAtLeast(0L)
        val isKnownCloud = channel == RemoteConnectionChannel.CLOUD_RELAY &&
            cascadeId.isNotEmpty() &&
            isKnownCloudCascade(cascadeId, isCloud = false)

        // 1. Direct Cloud OnePlatform `JetskiRemoteAgentProxyService/ReadFile` for known Cloud conversations
        var triedDirectCloud = false
        if (isKnownCloud) {
            triedDirectCloud = true
            readDirectCloudFileViaOnePlatform(fileUri, cascadeId, maxBytes, startOffset = safeOffset)?.let { chunk ->
                return buildResolvedEmbedResource(
                    uri = uri,
                    normalizedTarget = normalizedTarget,
                    mime = mime,
                    bytes = chunk.bytes,
                    source = EmbedResourceSource.REMOTE_HOST,
                    isTruncated = chunk.isTruncated,
                    nextByteOffset = chunk.nextByteOffset,
                )
            }
        }

        // 2. Upstream `LanguageServerService/ReadFile` (works over Direct LAN & Official Cloud Relay!)
        readDesktopFileViaReadFileRpc(fileUri, cascadeId, maxBytes, instanceUuidOverride, startOffset = safeOffset)?.let { chunk ->
            return buildResolvedEmbedResource(
                uri = uri,
                normalizedTarget = normalizedTarget,
                mime = mime,
                bytes = chunk.bytes,
                source = EmbedResourceSource.REMOTE_HOST,
                isTruncated = chunk.isTruncated,
                nextByteOffset = chunk.nextByteOffset,
            )
        }

        // Offset-based continuation only works with `ReadFile`; never fall back to offset-unaware endpoints
        // that would duplicate the start of the file.
        if (safeOffset > 0L) {
            if (channel == RemoteConnectionChannel.CLOUD_RELAY && !triedDirectCloud && cascadeId.isNotEmpty()) {
                readDirectCloudFileViaOnePlatform(fileUri, cascadeId, maxBytes, startOffset = safeOffset)?.let { chunk ->
                    return buildResolvedEmbedResource(
                        uri = uri,
                        normalizedTarget = normalizedTarget,
                        mime = mime,
                        bytes = chunk.bytes,
                        source = EmbedResourceSource.REMOTE_HOST,
                        isTruncated = chunk.isTruncated,
                        nextByteOffset = chunk.nextByteOffset,
                    )
                }
            }
            return null
        }

        // 3. Companion Bridge / Direct LAN `ReadArtifactFile` fallback
        if (channel == RemoteConnectionChannel.DIRECT_HOST) {
            val res = runCatching {
                callUnaryJson(
                    method = "ReadArtifactFile",
                    body = buildJsonObject {
                        put("uri", fileUri)
                        put("path", normalizedTarget)
                        put("cascadeId", cascadeId)
                    },
                    instanceUuidOverride = instanceUuidOverride,
                )
            }.getOrNull()
            if (res != null) {
                V233RpcPayloadCodec.parseReadArtifactFileResponse(uri, normalizedTarget, res)?.let { return it }
            }
        }

        // 4. Upstream `GetArtifactSnapshots`
        if (cascadeId.isNotEmpty()) {
            val snapshots = runCatching { getArtifactSnapshots(cascadeId, instanceUuidOverride) }.getOrNull().orEmpty()
            val matched = snapshots.firstOrNull { snap ->
                val snapNorm = ResolvedEmbedResource.normalizePath(snap.artifactPath)
                snapNorm == normalizedTarget ||
                    (targetBaseName.isNotEmpty() && snapNorm.trimEnd('/').substringAfterLast('/').lowercase() == targetBaseName)
            }
            if (matched != null && matched.content.isNotEmpty()) {
                return ResolvedEmbedResource(
                    uri = uri,
                    normalizedPath = normalizedTarget,
                    mimeType = mime,
                    textContent = matched.content,
                    binaryData = matched.content.encodeToByteArray(),
                    source = EmbedResourceSource.ARTIFACT_SNAPSHOT,
                )
            }
        }

        // 5. Fallback Direct Cloud `ReadFile` on Cloud Relay if Desktop paths failed
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && !triedDirectCloud && cascadeId.isNotEmpty()) {
            readDirectCloudFileViaOnePlatform(fileUri, cascadeId, maxBytes, startOffset = safeOffset)?.let { chunk ->
                return buildResolvedEmbedResource(
                    uri = uri,
                    normalizedTarget = normalizedTarget,
                    mime = mime,
                    bytes = chunk.bytes,
                    source = EmbedResourceSource.REMOTE_HOST,
                    isTruncated = chunk.isTruncated,
                    nextByteOffset = chunk.nextByteOffset,
                )
            }
        }

        // 6. Legacy `GetRevisionArtifact` fallback
        if (cascadeId.isNotEmpty()) {
            val revBodies = listOf(
                buildJsonObject {
                    put("cascadeId", cascadeId)
                    put("artifactPath", normalizedTarget)
                },
                buildJsonObject {
                    put("trajectoryId", cascadeId)
                    put("fileUri", fileUri)
                },
            )
            for (reqBody in revBodies) {
                val res = runCatching {
                    callUnaryJson(
                        method = "GetRevisionArtifact",
                        body = reqBody,
                        instanceUuidOverride = instanceUuidOverride,
                    )
                }.getOrNull() ?: continue
                val content = (res["content"] as? JsonPrimitive)?.contentOrNull
                    ?: ((res["artifact"] as? JsonObject)?.get("content") as? JsonPrimitive)?.contentOrNull
                    ?: (res["text"] as? JsonPrimitive)?.contentOrNull
                if (!content.isNullOrEmpty()) {
                    return ResolvedEmbedResource(
                        uri = uri,
                        normalizedPath = normalizedTarget,
                        mimeType = mime,
                        textContent = content,
                        binaryData = content.encodeToByteArray(),
                        source = EmbedResourceSource.ARTIFACT_SNAPSHOT,
                    )
                }
            }
        }
        return null
    }

    public suspend fun sendPlanReviewComments(
        cascadeId: String,
        comments: List<PlanInlineComment>,
        instanceUuidOverride: String? = null,
    ) {
        callUnaryJson(
            method = "SendPlanReviewComments",
            body = V233RpcPayloadCodec.encodePlanReviewCommentsBody(cascadeId, comments),
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    public suspend fun getTurnDiff(
        cascadeId: String,
        turnNumber: Int? = null,
        mode: DiffCompareMode = DiffCompareMode.TURN,
        instanceUuidOverride: String? = null,
        stepIndex: Int? = null,
        isCloudHint: Boolean = false,
    ): List<FilePatchDiff> {
        val trimmedCid = cascadeId.trim()
        val isCloud = channel == RemoteConnectionChannel.CLOUD_RELAY &&
            trimmedCid.isNotEmpty() &&
            isKnownCloudCascade(trimmedCid, isCloud = isCloudHint)

        // 1. Direct Cloud OnePlatform `JetskiRemoteAgentProxyService/GetTurnDiff` for Cloud conversations
        if (isCloud && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            val candidates = buildDirectCloudConversationCandidates(trimmedCid)
            var lastErrorDetail: String? = null
            for (candidate in candidates) {
                val reqBytes = DirectOnePlatformCodec.encodeGetTurnDiffRequest(
                    conversationId = candidate,
                    stepIndex = stepIndex,
                    statsOnly = false,
                )
                val directRes = callDirectOnePlatformUnary(
                    rpcMethod = "GetTurnDiff",
                    requestBody = reqBytes,
                    perCallTimeoutMs = 15_000L,
                    allowNotFoundOn400 = true,
                )
                when (directRes) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        if (candidate.isNotEmpty()) {
                            recordDirectCloudConversationMatch(trimmedCid, candidate)
                        }
                        val decoded = DirectOnePlatformCodec.decodeGetTurnDiffResponse(directRes.payload)
                        return decoded.fileDiffs.mapNotNull { entry ->
                            if (entry.isArtifactFile) return@mapNotNull null
                            V233RpcPayloadCodec.buildFilePatchDiffFromContents(
                                path = entry.uri,
                                originalContents = entry.originalContents,
                                modifiedContents = entry.modifiedContents,
                                explicitAdditions = entry.additions,
                                explicitDeletions = entry.deletions,
                                defaultTurn = turnNumber ?: 1,
                                defaultScope = mode,
                            )
                        }
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> {
                        lastErrorDetail = directRes.detail
                        continue
                    }
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        lastErrorDetail = directRes.reason
                        break
                    }
                }
            }
            val hasReachableDesktop = selectReachableRelayUuid(instanceUuidOverride, allowCrossHostFailover = true) != null
            if (!hasReachableDesktop) {
                throw AntigravityRpcError.HttpError(
                    503,
                    lastErrorDetail ?: "Cloud GetTurnDiff unavailable",
                )
            }
        }

        // 2. Upstream Desktop `LanguageServerService/GetTrajectoryFileDiffs` for full-conversation changed files
        if (stepIndex == null) {
            try {
                val trajectoryRes = callUnaryJson(
                    method = "GetTrajectoryFileDiffs",
                    body = buildJsonObject {
                        put("conversationId", trimmedCid)
                    },
                    instanceUuidOverride = instanceUuidOverride,
                    allowCrossHostFailover = isCloud,
                )
                return V233RpcPayloadCodec.parseFilePatchDiffs(
                    trajectoryRes,
                    defaultTurn = turnNumber ?: 1,
                    defaultScope = mode,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (e: Throwable) {
                if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                    throw e
                }
            }
        }

        // 3. Upstream `LanguageServerService/GetTurnDiff` (or Companion Bridge / older host fallback)
        //    Uses verified proto fields `conversationId` + optional `stepIndex` only (never invented keys).
        val body = buildJsonObject {
            put("conversationId", trimmedCid)
            if (stepIndex != null && stepIndex >= 0) {
                put("stepIndex", stepIndex)
            }
        }
        val res = callUnaryJson(
            method = "GetTurnDiff",
            body = body,
            instanceUuidOverride = instanceUuidOverride,
            allowCrossHostFailover = isCloud,
        )
        return V233RpcPayloadCodec.parseFilePatchDiffs(res, defaultTurn = turnNumber ?: 1, defaultScope = mode)
    }

    public suspend fun revertDiffHunk(
        cascadeId: String,
        filePath: String,
        hunkHeader: String? = null,
        instanceUuidOverride: String? = null,
    ) {
        val body = buildJsonObject {
            put("cascadeId", cascadeId)
            put("filePath", filePath)
            if (hunkHeader != null) put("hunkHeader", hunkHeader)
        }
        callUnaryJson("RevertDiffHunk", body, instanceUuidOverride = instanceUuidOverride)
    }

    public suspend fun sendDiffReviewComments(
        cascadeId: String,
        comments: List<DiffLineComment>,
        instanceUuidOverride: String? = null,
    ) {
        callUnaryJson(
            method = "SendDiffReviewComments",
            body = V233RpcPayloadCodec.encodeDiffReviewCommentsBody(cascadeId, comments),
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    private fun toFileUriForGit(filePath: String): String {
        val trimmed = filePath.trim()
        return if (trimmed.startsWith("file://", ignoreCase = true)) trimmed
        else if (trimmed.startsWith("/")) "file://$trimmed"
        else trimmed
    }

    public suspend fun gitStageFile(
        cascadeId: String,
        filePath: String,
        instanceUuidOverride: String? = null,
    ) {
        try {
            callUnaryJson(
                method = "GitStage",
                body = buildJsonObject {
                    put("conversationId", cascadeId)
                    put("uris", buildJsonArray { add(JsonPrimitive(toFileUriForGit(filePath))) })
                },
                instanceUuidOverride = instanceUuidOverride,
            )
            return
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) throw e
        }
        callUnaryJson(
            method = "GitStageFile",
            body = buildJsonObject {
                put("cascadeId", cascadeId)
                put("filePath", filePath)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    public suspend fun gitUnstageFile(
        cascadeId: String,
        filePath: String,
        instanceUuidOverride: String? = null,
    ) {
        try {
            callUnaryJson(
                method = "GitUnstage",
                body = buildJsonObject {
                    put("conversationId", cascadeId)
                    put("uris", buildJsonArray { add(JsonPrimitive(toFileUriForGit(filePath))) })
                },
                instanceUuidOverride = instanceUuidOverride,
            )
            return
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) throw e
        }
        callUnaryJson(
            method = "GitUnstageFile",
            body = buildJsonObject {
                put("cascadeId", cascadeId)
                put("filePath", filePath)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    public suspend fun gitDiscardFile(
        cascadeId: String,
        filePath: String,
        instanceUuidOverride: String? = null,
    ) {
        try {
            callUnaryJson(
                method = "GitDiscard",
                body = buildJsonObject {
                    put("conversationId", cascadeId)
                    put("uris", buildJsonArray { add(JsonPrimitive(toFileUriForGit(filePath))) })
                },
                instanceUuidOverride = instanceUuidOverride,
            )
            return
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) throw e
        }
        callUnaryJson(
            method = "GitDiscardFile",
            body = buildJsonObject {
                put("cascadeId", cascadeId)
                put("filePath", filePath)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    public suspend fun gitCommitChanges(
        cascadeId: String,
        draft: GitCommitDraft,
        instanceUuidOverride: String? = null,
    ): GitCommitResult {
        val res = callUnaryJson(
            method = "GitCommit",
            body = buildJsonObject {
                put("conversationId", cascadeId)
                put("cascadeId", cascadeId)
                put("message", draft.message)
                put("includeUnstaged", draft.includeUnstaged)
                put("amend", draft.amendLastCommit)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
        return V233RpcPayloadCodec.parseGitCommitResult(res, draft)
    }

    public suspend fun gitPushBranch(
        cascadeId: String,
        branchName: String,
        instanceUuidOverride: String? = null,
    ): Boolean {
        val res = callUnaryJson(
            method = "GitPush",
            body = buildJsonObject {
                put("conversationId", cascadeId)
                put("cascadeId", cascadeId)
                put("branchName", branchName)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
        return (res["pushed"] as? JsonPrimitive)?.booleanOrNull
            ?: (res["ok"] as? JsonPrimitive)?.booleanOrNull
            ?: true
    }

    // MARK: - v2.33 Orchestration, Side Questions, Permissions, Customizations & Search

    public suspend fun fetchConversationOverview(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ): ConversationOverviewSnapshot {
        val res = callUnaryJson(
            method = "GetConversationOverview",
            body = buildJsonObject { put("cascadeId", cascadeId) },
            instanceUuidOverride = instanceUuidOverride,
        )
        return V233RpcPayloadCodec.parseConversationOverview(res)
    }

    public suspend fun cancelBackgroundTask(
        cascadeId: String,
        taskId: String,
        instanceUuidOverride: String? = null,
    ) {
        callUnaryJson(
            method = "CancelBackgroundTask",
            body = buildJsonObject {
                put("cascadeId", cascadeId)
                put("taskId", taskId)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    public suspend fun stopSubagent(
        cascadeId: String,
        subagentId: String,
        instanceUuidOverride: String? = null,
    ) {
        val targetId = subagentId.trim().ifEmpty { cascadeId }
        try {
            callUnaryJson(
                method = "ForceStopCascadeTree",
                body = buildJsonObject { put("conversationId", targetId) },
                instanceUuidOverride = instanceUuidOverride,
            )
            return
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) throw e
        }
        callUnaryJson(
            method = "StopSubagent",
            body = buildJsonObject {
                put("cascadeId", cascadeId)
                put("subagentId", subagentId)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    public suspend fun sendSideQuestion(
        cascadeId: String,
        question: String,
        threadId: String = "btw-${randomUuidV4().take(8)}",
        instanceUuidOverride: String? = null,
    ): String {
        val res = callUnaryJson(
            method = "SendSideQuestion",
            body = buildJsonObject {
                put("cascadeId", cascadeId)
                put("threadId", threadId)
                put("question", question)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
        return (res["answer"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: (res["response"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Read-only side answer for: $question"
    }

    /**
     * Fetches the code-edit revert preview for rewinding a conversation to [stepIndex]
     * (the last kept step index; pass `clickedUserStepIndex - 1` to undo a user message).
     *
     * - Cloud sessions derive affected files locally from [cachedSteps] (matching Antigravity
     *   Browser `/remote`, as `JetskiRemoteAgentProxyService` has no `GetRevertPreview` RPC).
     * - Desktop sessions invoke `LanguageServerService/GetRevertPreview` and gracefully fall back
     *   to local step-derived previews when unavailable.
     */
    @Throws(Throwable::class)
    public suspend fun getRevertPreview(
        cascadeId: String,
        stepIndex: Int,
        cachedSteps: List<CascadeStep> = emptyList(),
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): RevertPreviewResult {
        val trimmed = cascadeId.trim()
        val isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloud = isCloud)
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isRemoteCloud) {
            return RevertPreviewResult(
                files = deriveLocalRevertFilePreviews(cachedSteps, stepIndex),
                supportsConversationOnly = true,
                isDerivedLocally = true,
            )
        }
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(trimmed) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val profile = capabilityProfile(hostKey = stateMutex.withLock { hostCapabilityKey(effectiveInstanceUuid) })
        val supportsConversationOnly = profile.parsedVersion?.let { it >= AntigravitySemVer(2, 15, 0) } ?: true
        return try {
            val res = callUnaryJson(
                method = "GetRevertPreview",
                body = buildJsonObject {
                    put("cascadeId", trimmed)
                    put("stepIndex", stepIndex)
                },
                instanceUuidOverride = effectiveInstanceUuid,
                perCallTimeoutMs = 8_000L,
            )
            val rawPreviews = res["codeEditPreviews"] as? JsonArray ?: JsonArray(emptyList())
            val files = rawPreviews.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val uri = (obj["fileUri"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (uri.isEmpty()) return@mapNotNull null
                val actionRaw = (obj["actionType"] as? JsonPrimitive)?.contentOrNull
                val action = RevertCodeActionType.fromRawOrWire(actionRaw)
                var additions = 0
                var deletions = 0
                val diffObj = obj["diff"] as? JsonObject
                val diffLines = diffObj?.get("lines") as? JsonArray
                if (diffLines != null) {
                    for (lineElem in diffLines) {
                        val lineObj = lineElem as? JsonObject ?: continue
                        val lineType = (lineObj["type"] as? JsonPrimitive)?.contentOrNull?.uppercase().orEmpty()
                        when {
                            lineType.contains("INSERT") || lineType.contains("ADD") || lineType == "1" -> additions += 1
                            lineType.contains("DELETE") || lineType.contains("REMOVE") || lineType == "2" -> deletions += 1
                        }
                    }
                }
                val displayName = uri
                    .removePrefix("file://")
                    .substringAfterLast('/')
                    .ifBlank { uri }
                RevertFilePreview(
                    fileUri = uri,
                    displayPath = displayName,
                    actionType = action,
                    additions = additions,
                    deletions = deletions,
                )
            }
            RevertPreviewResult(
                files = files,
                supportsConversationOnly = supportsConversationOnly,
                isDerivedLocally = false,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            val localFallback = deriveLocalRevertFilePreviews(cachedSteps, stepIndex)
            val errMsg = formatRevertPreviewFallbackError(e, hasLocalFiles = localFallback.isNotEmpty())
            RevertPreviewResult(
                files = localFallback,
                errorMessage = errMsg,
                supportsConversationOnly = supportsConversationOnly,
                isDerivedLocally = true,
            )
        }
    }

    private fun formatRevertPreviewFallbackError(
        error: Throwable,
        hasLocalFiles: Boolean,
    ): String? {
        if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) return null
        val raw = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        val lower = raw.lowercase()
        if (lower.contains("step_index out of bounds") || lower.contains("out of bounds")) {
            return if (hasLocalFiles) null else "Preview unavailable while this turn is syncing."
        }
        val cleaned = raw
            .replace(Regex("""\s*\(error ID:[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^HTTP\s+\d+:\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^failed to get revert preview:\s*""", RegexOption.IGNORE_CASE), "")
            .trim()
        return cleaned.ifEmpty { "Preview unavailable." }
    }

    /**
     * Rewinds a conversation so [stepIndex] is the last kept step index (passing
     * `clickedUserStepIndex - 1` removes the clicked user message and all subsequent steps,
     * matching Antigravity Browser).
     *
     * - Cloud sessions dispatch 1-hop Direct OnePlatform
     *   `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/RevertCascadeToStep`.
     * - Desktop sessions dispatch `exa.language_server_pb.LanguageServerService/RevertToCascadeStep`.
     *   When [conversationOnly] is `true`, unknown-field stripping is disabled so older Desktop
     *   hosts never silently strip `conversationOnly` and unexpectedly revert workspace files.
     */
    @Throws(Throwable::class)
    public suspend fun revertConversationToStep(
        cascadeId: String,
        stepIndex: Int,
        conversationOnly: Boolean = false,
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ) {
        val trimmed = cascadeId.trim()
        val isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloud = isCloud)
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isRemoteCloud) {
            if (stateMutex.withLock { directOnePlatformCloudUnsupported }) {
                if (!allowDesktopFallback) {
                    throw toDirectCloudRpcError("revert conversation", "disabled")
                }
            } else {
                val candidates = buildDirectCloudConversationCandidates(trimmed)
                if (candidates.isEmpty() && !allowDesktopFallback) {
                    throw toDirectCloudRpcError("revert conversation", "http-404:conversation-not-found")
                }
                val startMs = currentTimeMillis()
                val requestId = "revert-$startMs-${Random.nextInt(100_000, 999_999)}"
                var lastReason = "not-found"
                for (candidate in candidates) {
                    val reqBytes = DirectOnePlatformCodec.encodeRevertCascadeToStepRequest(
                        conversationId = candidate,
                        stepIndex = stepIndex,
                        conversationOnly = conversationOnly,
                        requestId = requestId,
                    )
                    try {
                        when (
                            val res = callDirectOnePlatformUnary(
                                rpcMethod = "RevertCascadeToStep",
                                requestBody = reqBytes,
                                perCallTimeoutMs = 15_000L,
                                allowNotFoundOn400 = true,
                            )
                        ) {
                            is DirectOnePlatformUnaryResult.Ok -> {
                                recordDirectCloudConversationMatch(trimmed, candidate)
                                logStepSyncDiag("CloudRevert(directCloud) OK cid=${trimmed.take(28)} step=$stepIndex convOnly=$conversationOnly t=${currentTimeMillis() - startMs}ms")
                                return
                            }
                            is DirectOnePlatformUnaryResult.NotFound -> {
                                lastReason = res.detail
                            }
                            is DirectOnePlatformUnaryResult.Unavailable -> {
                                lastReason = res.reason
                                break
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        lastReason = if (isTransportTimeoutError(e)) "timeout" else (e.message ?: e::class.simpleName ?: "error").take(80)
                        break
                    }
                    if (stateMutex.withLock { directOnePlatformCloudUnsupported }) break
                }
                logStepSyncDiag("CloudRevert(directCloud) failed cid=${trimmed.take(28)} reason=$lastReason t=${currentTimeMillis() - startMs}ms")
                if (!allowDesktopFallback) {
                    throw toDirectCloudRpcError("revert conversation", lastReason, timedOut = lastReason == "timeout")
                }
                val (allKnownDesktopsOffline, directDisabled) = stateMutex.withLock {
                    (cachedRelayInstances.isNotEmpty() && cachedRelayInstances.none { it.status.isReachable }) to
                        directOnePlatformCloudUnsupported
                }
                if (allKnownDesktopsOffline && !directDisabled) {
                    throw AntigravityRpcError.HttpError(
                        502,
                        "Antigravity Cloud could not revert conversation ($lastReason).",
                    )
                }
            }
        }

        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(trimmed) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val body = buildJsonObject {
            put("cascadeId", trimmed)
            put("stepIndex", stepIndex)
            if (conversationOnly) {
                put("conversationOnly", true)
            }
        }
        try {
            callUnaryJson(
                method = "RevertToCascadeStep",
                body = body,
                instanceUuidOverride = effectiveInstanceUuid,
                // Safety by default: NEVER silently strip `conversationOnly=true` on older hosts,
                // which would unexpectedly revert workspace files when the user opted out!
                allowStripUnknownFields = !conversationOnly,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: AntigravityRpcError.HttpError) {
            val unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(e.body)
            if (conversationOnly && (
                    unknownField.equals("conversationOnly", ignoreCase = true) ||
                        unknownField.equals("conversation_only", ignoreCase = true)
                    )
            ) {
                throw AntigravityRpcError.HttpError(
                    statusCode = 400,
                    body = "This Antigravity Desktop version does not support conversation-only undo. Update Antigravity Desktop or enable 'Revert file changes'.",
                )
            }
            throw e
        }
    }

    /**
     * Forks an existing conversation from [forkAtStepIndex] into a new conversation, matching
     * Antigravity Browser 2.38.0 (`Yhd` / `ForkConversation`).
     *
     * - Cloud sessions dispatch 1-hop Direct OnePlatform
     *   `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/ForkConversation`.
     * - Desktop / Relay sessions dispatch `exa.language_server_pb.LanguageServerService/ForkConversation`
     *   with `allowStripUnknownFields = false` so older hosts never silently drop `targetForkWorkspace`
     *   or `forkAtStepIndex`.
     */
    @Throws(Throwable::class)
    public suspend fun forkConversation(
        sourceCascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget = ForkConversationTarget.CURRENT_WORKSPACE,
        sourceWorkspaceUris: List<String> = emptyList(),
        isCloud: Boolean = false,
        instanceUuidOverride: String? = null,
    ): ForkConversationResult {
        val trimmed = sourceCascadeId.trim()
        val isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloud = isCloud)
        val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isRemoteCloud) {
            if (stateMutex.withLock { directOnePlatformCloudUnsupported }) {
                if (!allowDesktopFallback) {
                    throw toDirectCloudRpcError("fork conversation", "disabled")
                }
            } else {
                val candidates = buildDirectCloudConversationCandidates(trimmed)
                if (candidates.isEmpty() && !allowDesktopFallback) {
                    throw toDirectCloudRpcError("fork conversation", "http-404:conversation-not-found")
                }
                val startMs = currentTimeMillis()
                var lastReason = "not-found"
                for (candidate in candidates) {
                    val reqBytes = DirectOnePlatformCodec.encodeForkConversationRequest(
                        sourceConversationId = candidate,
                        target = target,
                        forkStepIndex = forkAtStepIndex.takeIf { it >= 0 },
                    )
                    try {
                        when (
                            val res = callDirectOnePlatformUnary(
                                rpcMethod = "ForkConversation",
                                requestBody = reqBytes,
                                perCallTimeoutMs = 30_000L,
                                allowNotFoundOn400 = true,
                            )
                        ) {
                            is DirectOnePlatformUnaryResult.Ok -> {
                                val decoded = DirectOnePlatformCodec.decodeForkConversationResponse(res.payload)
                                val newId = decoded.newCascadeId.trim()
                                if (newId.isEmpty()) {
                                    throw AntigravityRpcError.HttpError(
                                        502,
                                        "The server returned no conversation to fork into.",
                                    )
                                }
                                recordDirectCloudConversationMatch(trimmed, candidate)
                                logStepSyncDiag("CloudFork(directCloud) OK cid=${trimmed.take(28)} -> ${newId.take(28)} step=$forkAtStepIndex target=${target.wireValue} t=${currentTimeMillis() - startMs}ms")
                                return decoded.copy(newCascadeId = newId)
                            }
                            is DirectOnePlatformUnaryResult.NotFound -> {
                                lastReason = res.detail
                            }
                            is DirectOnePlatformUnaryResult.Unavailable -> {
                                lastReason = res.reason
                                break
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: AntigravityRpcError) {
                        throw e
                    } catch (e: Throwable) {
                        lastReason = if (isTransportTimeoutError(e)) "timeout" else (e.message ?: e::class.simpleName ?: "error").take(80)
                        break
                    }
                    if (stateMutex.withLock { directOnePlatformCloudUnsupported }) break
                }
                logStepSyncDiag("CloudFork(directCloud) failed cid=${trimmed.take(28)} reason=$lastReason t=${currentTimeMillis() - startMs}ms")
                if (!allowDesktopFallback) {
                    throw toDirectCloudRpcError("fork conversation", lastReason, timedOut = lastReason == "timeout")
                }
                val (allKnownDesktopsOffline, directDisabled) = stateMutex.withLock {
                    (cachedRelayInstances.isNotEmpty() && cachedRelayInstances.none { it.status.isReachable }) to
                        directOnePlatformCloudUnsupported
                }
                if (allKnownDesktopsOffline && !directDisabled) {
                    throw AntigravityRpcError.HttpError(
                        502,
                        "Antigravity Cloud could not fork conversation ($lastReason).",
                    )
                }
            }
        }

        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(trimmed) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val cleanWorkspaceUris = sourceWorkspaceUris
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val body = buildJsonObject {
            put("sourceCascadeId", trimmed)
            if (forkAtStepIndex >= 0) {
                put("forkAtStepIndex", forkAtStepIndex)
            }
            if (target != ForkConversationTarget.UNSPECIFIED) {
                put("targetForkWorkspace", target.wireValue)
            }
            if (cleanWorkspaceUris.isNotEmpty()) {
                put(
                    "sourceWorkspaceUris",
                    buildJsonArray {
                        for (uri in cleanWorkspaceUris) add(JsonPrimitive(uri))
                    },
                )
            }
        }
        val res = callUnaryJson(
            method = "ForkConversation",
            body = body,
            instanceUuidOverride = effectiveInstanceUuid,
            // Safety by default: NEVER silently strip `targetForkWorkspace` or `forkAtStepIndex`.
            allowStripUnknownFields = false,
        )
        val newCascadeId = (
            (res["newCascadeId"] as? JsonPrimitive)?.contentOrNull
                ?: (res["new_cascade_id"] as? JsonPrimitive)?.contentOrNull
                ?: (res["newConversationId"] as? JsonPrimitive)?.contentOrNull
                ?: (res["new_conversation_id"] as? JsonPrimitive)?.contentOrNull
            )?.trim().orEmpty()
        if (newCascadeId.isEmpty()) {
            throw AntigravityRpcError.HttpError(
                502,
                "The server returned no conversation to fork into.",
            )
        }
        val newWorkspaceUri = (
            (res["newWorkspaceUri"] as? JsonPrimitive)?.contentOrNull
                ?: (res["new_workspace_uri"] as? JsonPrimitive)?.contentOrNull
            )?.trim().orEmpty()
        val newWorkspaceName = (
            (res["newWorkspaceName"] as? JsonPrimitive)?.contentOrNull
                ?: (res["new_workspace_name"] as? JsonPrimitive)?.contentOrNull
                ?: (res["newWorkspaceDisplayName"] as? JsonPrimitive)?.contentOrNull
                ?: (res["new_workspace_display_name"] as? JsonPrimitive)?.contentOrNull
            )?.trim().orEmpty()
        val forkedAt = (res["forkedAtStepIndex"] as? JsonPrimitive)?.intOrNull
            ?: (res["forked_at_step_index"] as? JsonPrimitive)?.intOrNull
            ?: (res["forkedStepIndex"] as? JsonPrimitive)?.intOrNull
            ?: (res["forked_step_index"] as? JsonPrimitive)?.intOrNull
            ?: forkAtStepIndex
        val newProjectId = (
            (res["newProjectId"] as? JsonPrimitive)?.contentOrNull
                ?: (res["new_project_id"] as? JsonPrimitive)?.contentOrNull
            )?.trim().orEmpty()
        val newEnvironmentId = (
            (res["newEnvironmentId"] as? JsonPrimitive)?.contentOrNull
                ?: (res["new_environment_id"] as? JsonPrimitive)?.contentOrNull
            )?.trim().orEmpty()
        val warnings = (res["warnings"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?: emptyList()
        return ForkConversationResult(
            newCascadeId = newCascadeId,
            newWorkspaceUri = newWorkspaceUri,
            newWorkspaceName = newWorkspaceName,
            forkedAtStepIndex = forkedAt,
            newProjectId = newProjectId,
            newEnvironmentId = newEnvironmentId,
            warnings = warnings,
        )
    }

    /**
     * Dispatches assistant message thumbs-up / thumbs-down feedback via
     * `LanguageServerService/RecordAnalyticsEvent`, matching Antigravity Browser's
     * `agent_response_feedback_submitted` telemetry payload.
     */
    public suspend fun recordResponseFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind,
        modelName: String = "",
        executionId: String = "",
        instanceUuidOverride: String? = null,
    ) {
        callUnaryJson(
            method = "RecordAnalyticsEvent",
            body = buildJsonObject {
                put(
                    "metadata",
                    buildJsonObject {
                        put("ideName", "antigravity")
                    },
                )
                put("eventName", "agent_response_feedback_submitted")
                put(
                    "extra",
                    buildJsonObject {
                        put("feedbackKind", feedback.wireValue)
                        put("trajectoryId", cascadeId)
                        put("executionId", executionId)
                        put("modelName", modelName)
                        put("stepIndex", if (stepIndex >= 0) stepIndex.toString() else "")
                    },
                )
            },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    /**
     * Reads synced global permission settings from the paired Antigravity Desktop host:
     * - `This Computer` (`localPreset`): unary `JetboxReadUserConfig({})`, falling back to a 1-frame
     *   `JetboxSubscribeToState({})` snapshot when `JetboxReadUserConfig` is absent/empty.
     * - `Remote` (`remotePreset`): unary `GetPermissionSettings({})`.
     * Never swallows `401`/`403` Unauthorized errors.
     */
    @Throws(Throwable::class)
    public suspend fun fetchSyncedPermissionSettings(
        instanceUuidOverride: String? = null,
        originHostName: String? = null,
    ): SyncedPermissionSettingsSnapshot {
        val effectiveUuid = instanceUuidOverride ?: currentResolvedInstanceUuid()
        val effectiveHostName = originHostName?.takeIf { it.isNotBlank() } ?: host.hostname

        var localPreset: AgentPermissionPreset? = null
        var localSynced = false
        try {
            val resp = callUnaryJson(
                method = "JetboxReadUserConfig",
                body = JsonObject(emptyMap()),
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = false,
                perCallTimeoutMs = 6_000L,
            )
            val parsed = JsonStepAndSummaryDecoder.decodeLocalPermissionPresetFromUserConfig(resp)
            if (parsed != null) {
                localPreset = parsed
                localSynced = true
            }
        } catch (c: CancellationException) {
            throw c
        } catch (auth: AntigravityRpcError.Unauthorized) {
            throw auth
        } catch (_: Throwable) {
            // Fall through to 1-frame JetboxSubscribeToState snapshot below.
        }

        if (!localSynced) {
            try {
                withSafeTimeoutOrNull(3_000L) {
                    subscribeEnvelopeStream(
                        method = "JetboxSubscribeToState",
                        body = JsonObject(emptyMap()),
                        instanceUuidOverride = instanceUuidOverride,
                        allowCrossHostFailover = false,
                    ).collect { stateFrame ->
                        val parsed = JsonStepAndSummaryDecoder.decodeLocalPermissionPresetFromUserConfig(stateFrame)
                        if (parsed != null) {
                            localPreset = parsed
                            localSynced = true
                            throw SnapshotCompleteSignal()
                        }
                    }
                }
            } catch (_: SnapshotCompleteSignal) {
                // Received initial state snapshot; close stream cleanly.
            } catch (c: CancellationException) {
                throw c
            } catch (auth: AntigravityRpcError.Unauthorized) {
                throw auth
            } catch (_: Throwable) {
                // Best-effort read; leave localSynced = false so UI knows local settings were not read.
            }
        }

        var remotePreset: AgentPermissionPreset? = null
        var remoteSynced = false
        try {
            val remoteResp = callUnaryJson(
                method = "GetPermissionSettings",
                body = JsonObject(emptyMap()),
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = false,
                perCallTimeoutMs = 6_000L,
            )
            remotePreset = JsonStepAndSummaryDecoder.decodeRemotePermissionPresetFromSettings(remoteResp)
            remoteSynced = true
        } catch (c: CancellationException) {
            throw c
        } catch (auth: AntigravityRpcError.Unauthorized) {
            throw auth
        } catch (_: Throwable) {
            // Older hosts without GetPermissionSettings leave remoteSynced = false.
        }

        return SyncedPermissionSettingsSnapshot(
            localPreset = localPreset,
            remotePreset = remotePreset,
            localSyncedFromHost = localSynced,
            remoteSyncedFromHost = remoteSynced,
            hostInstanceId = effectiveUuid,
            hostName = effectiveHostName,
        )
    }

    /**
     * Writes the paired Desktop (`This Computer`) global permission preset via sequential
     * `JetboxWriteState` updates matching Antigravity Web (`enableTerminalSandbox`,
     * `autoExecutionPolicy`, `nonWorkspaceFileAccessPolicy`, `permissionPreset`).
     */
    @Throws(Throwable::class)
    public suspend fun writeLocalPermissionPreset(
        preset: AgentPermissionPreset,
        instanceUuidOverride: String? = null,
    ) {
        val payloads = buildJetboxUserSettingsPayloads(preset)
        val optionalNewFields = setOf("nonWorkspaceFileAccessPolicy", "permissionPreset")
        var coreFieldsSucceeded = 0
        for ((fieldName, body) in payloads) {
            try {
                callUnaryJson(
                    method = "JetboxWriteState",
                    body = body,
                    instanceUuidOverride = instanceUuidOverride,
                    allowCrossHostFailover = false,
                    allowStripUnknownFields = false,
                    perCallTimeoutMs = 10_000L,
                )
                if (fieldName !in optionalNewFields) {
                    coreFieldsSucceeded += 1
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Throwable) {
                val unknownField = extractUnknownProtoFieldName(e.message.orEmpty())
                if (fieldName in optionalNewFields &&
                    coreFieldsSucceeded > 0 &&
                    unknownField != null &&
                    unknownField.equals(fieldName, ignoreCase = true)
                ) {
                    // Older Desktop host lacks this newer optional UserSettings field while core policy succeeded.
                    continue
                }
                throw e
            }
        }
    }

    /**
     * Writes the `Remote` global permission preset via `UpdatePermissionSettings({ "preset": <int> })`
     * matching Antigravity Web.
     */
    @Throws(Throwable::class)
    public suspend fun writeRemotePermissionPreset(
        preset: AgentPermissionPreset,
        instanceUuidOverride: String? = null,
    ) {
        val resolved = preset.resolveForRuntime(isRemote = true)
        callUnaryJson(
            method = "UpdatePermissionSettings",
            body = buildJsonObject {
                put("preset", resolved.protoEnumInt)
            },
            instanceUuidOverride = instanceUuidOverride,
            allowCrossHostFailover = false,
            allowStripUnknownFields = false,
            perCallTimeoutMs = 10_000L,
        )
    }

    /**
     * Updates a conversation's per-conversation `annotations.permissionPreset` via
     * `UpdateConversationAnnotations` (matching Antigravity Web's `cascadeIds` + `mergeAnnotations: true`),
     * falling back to singular `cascadeId` if an older host rejects `cascadeIds`, and to legacy
     * `SetPermissionPreset` if `UpdateConversationAnnotations` is unimplemented.
     * Pass `preset = null` or `AgentPermissionPreset.INHERIT_GLOBAL` to clear the override (`UNSPECIFIED = 0`).
     */
    @Throws(Throwable::class)
    public suspend fun setConversationPermissionPresetAnnotation(
        cascadeId: String,
        preset: AgentPermissionPreset?,
        instanceUuidOverride: String? = null,
    ) {
        val effectiveInstanceUuid = if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            pinnedInstanceForCascade(cascadeId) ?: instanceUuidOverride
        } else {
            instanceUuidOverride
        }
        val presetEnumInt = when (preset) {
            null, AgentPermissionPreset.INHERIT_GLOBAL -> 0
            else -> preset.protoEnumInt
        }
        val bodyWithCascadeIds = buildJsonObject {
            put("cascadeIds", buildJsonArray { add(JsonPrimitive(cascadeId)) })
            put("annotations", buildJsonObject { put("permissionPreset", presetEnumInt) })
            put("mergeAnnotations", true)
        }
        try {
            callUnaryJson(
                method = "UpdateConversationAnnotations",
                body = bodyWithCascadeIds,
                instanceUuidOverride = effectiveInstanceUuid,
                allowStripUnknownFields = false,
            )
            return
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            val unknownField = extractUnknownProtoFieldName(e.message.orEmpty())
            if (unknownField != null && unknownField.equals("cascadeIds", ignoreCase = true)) {
                val singularBody = buildJsonObject {
                    put("cascadeId", cascadeId)
                    put("annotations", buildJsonObject { put("permissionPreset", presetEnumInt) })
                    put("mergeAnnotations", true)
                }
                callUnaryJson(
                    method = "UpdateConversationAnnotations",
                    body = singularBody,
                    instanceUuidOverride = effectiveInstanceUuid,
                    allowStripUnknownFields = false,
                )
                return
            }
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                val fallbackPreset = preset ?: AgentPermissionPreset.INHERIT_GLOBAL
                callUnaryJson(
                    method = "SetPermissionPreset",
                    body = buildJsonObject {
                        put("cascadeId", cascadeId)
                        put("preset", fallbackPreset.wireValue)
                        put("label", fallbackPreset.rawValue)
                    },
                    instanceUuidOverride = effectiveInstanceUuid,
                )
                return
            }
            throw e
        }
    }

    @Throws(Throwable::class)
    public suspend fun setConversationPermissionPreset(
        cascadeId: String,
        preset: AgentPermissionPreset,
        instanceUuidOverride: String? = null,
    ) {
        setConversationPermissionPresetAnnotation(
            cascadeId = cascadeId,
            preset = preset,
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun fetchCustomizationsCatalog(
        workspaceUris: List<String> = emptyList(),
        instanceUuidOverride: String? = null,
    ): CustomizationsCatalog {
        val cleanedWorkspaceUris = workspaceUris
            .map { it.trim() }
            .filter { it.isNotEmpty() && !AntigravityCloudDetector.isCloudWorkspaceUri(it) }
            .distinct()

        val pluginsBody = if (cleanedWorkspaceUris.isEmpty()) {
            JsonObject(emptyMap())
        } else {
            buildJsonObject {
                put(
                    "workspaceUris",
                    buildJsonArray {
                        cleanedWorkspaceUris.forEach { add(JsonPrimitive(it)) }
                    },
                )
            }
        }

        // Best-effort custom agents via real Antigravity `GetAllCustomAgentConfigs`
        val customAgents = try {
            val agentResp = callUnaryJson(
                method = "GetAllCustomAgentConfigs",
                body = JsonObject(emptyMap()),
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = false,
                perCallTimeoutMs = 6_000L,
            )
            V233RpcPayloadCodec.parseCustomAgentNames(agentResp)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            emptyList()
        }

        // Primary path: real Antigravity Language Server `GetAllPlugins` RPC
        val getAllPluginsError: Throwable? = try {
            val pluginsResp = callUnaryJson(
                method = "GetAllPlugins",
                body = pluginsBody,
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = false,
                perCallTimeoutMs = 12_000L,
            )
            return V233RpcPayloadCodec.parseGetAllPluginsResponse(
                res = pluginsResp,
                extraCustomAgents = customAgents,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                throw e
            }
            e
        }

        // Fallback path: Companion Bridge / legacy host `GetCustomizationsCatalog` RPC
        val legacyBody = if (cleanedWorkspaceUris.isEmpty()) {
            JsonObject(emptyMap())
        } else {
            buildJsonObject {
                put("workspaceUri", cleanedWorkspaceUris.first())
                put(
                    "workspaceUris",
                    buildJsonArray {
                        cleanedWorkspaceUris.forEach { add(JsonPrimitive(it)) }
                    },
                )
            }
        }
        return try {
            val res = callUnaryJson(
                method = "GetCustomizationsCatalog",
                body = legacyBody,
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = false,
                perCallTimeoutMs = 10_000L,
            )
            V233RpcPayloadCodec.parseCustomizationsCatalog(
                res = res,
                extraCustomAgents = customAgents,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (fallbackErr: Throwable) {
            throw (getAllPluginsError ?: fallbackErr)
        }
    }

    /**
     * Fetches live Desktop slash commands by merging upstream `GetSlashCommands`,
     * `GetAllWorkflows`, and `ListMcpPrompts` (matching Antigravity Browser 2.38.0).
     * Returns `null` if all three RPCs fail or are unsupported on an older host so callers
     * can retain a clean fallback.
     */
    @Throws(Throwable::class)
    public suspend fun fetchSlashCommands(
        workspaceUris: List<String> = emptyList(),
        cascadeId: String? = null,
        instanceUuidOverride: String? = null,
    ): List<SlashCommandItem>? {
        val cleanedWorkspaceUris = workspaceUris
            .map { it.trim() }
            .filter { it.isNotEmpty() && !AntigravityCloudDetector.isCloudWorkspaceUri(it) }
            .distinct()
            .sorted()
        val cleanCascadeId = cascadeId?.trim()?.takeIf { it.isNotEmpty() }

        val slashReqBody = buildJsonObject {
            if (cleanCascadeId != null) put("cascadeId", cleanCascadeId)
            if (cleanedWorkspaceUris.isNotEmpty()) {
                put(
                    "workspaceUris",
                    buildJsonArray { cleanedWorkspaceUris.forEach { add(JsonPrimitive(it)) } },
                )
            }
        }
        val workflowsReqBody = if (cleanedWorkspaceUris.isEmpty()) {
            JsonObject(emptyMap())
        } else {
            buildJsonObject {
                put(
                    "workspaceUris",
                    buildJsonArray { cleanedWorkspaceUris.forEach { add(JsonPrimitive(it)) } },
                )
            }
        }

        val (slashRes, workflowsRes, mcpRes) = coroutineScope {
            val slashDeferred = async {
                try {
                    val resp = callUnaryJson(
                        method = "GetSlashCommands",
                        body = slashReqBody,
                        instanceUuidOverride = instanceUuidOverride,
                        allowCrossHostFailover = false,
                        perCallTimeoutMs = 6_000L,
                    )
                    V233RpcPayloadCodec.parseGetSlashCommandsResponse(resp)
                } catch (c: CancellationException) {
                    throw c
                } catch (u: AntigravityRpcError.Unauthorized) {
                    throw u
                } catch (_: Throwable) {
                    null
                }
            }
            val workflowsDeferred = async {
                try {
                    val resp = callUnaryJson(
                        method = "GetAllWorkflows",
                        body = workflowsReqBody,
                        instanceUuidOverride = instanceUuidOverride,
                        allowCrossHostFailover = false,
                        perCallTimeoutMs = 6_000L,
                    )
                    V233RpcPayloadCodec.parseGetAllWorkflowsResponse(resp)
                } catch (c: CancellationException) {
                    throw c
                } catch (u: AntigravityRpcError.Unauthorized) {
                    throw u
                } catch (_: Throwable) {
                    null
                }
            }
            val mcpDeferred = async {
                try {
                    val resp = callUnaryJson(
                        method = "ListMcpPrompts",
                        body = JsonObject(emptyMap()),
                        instanceUuidOverride = instanceUuidOverride,
                        allowCrossHostFailover = false,
                        perCallTimeoutMs = 6_000L,
                    )
                    V233RpcPayloadCodec.parseListMcpPromptsResponse(resp)
                } catch (c: CancellationException) {
                    throw c
                } catch (u: AntigravityRpcError.Unauthorized) {
                    throw u
                } catch (_: Throwable) {
                    null
                }
            }
            Triple(slashDeferred.await(), workflowsDeferred.await(), mcpDeferred.await())
        }

        if (slashRes == null && workflowsRes == null && mcpRes == null) {
            return null
        }
        return V233RpcPayloadCodec.mergeLiveSlashCommands(
            slashCommands = slashRes.orEmpty(),
            workflows = workflowsRes.orEmpty(),
            mcpPrompts = mcpRes.orEmpty(),
        )
    }

    @Throws(Throwable::class)
    public suspend fun restartMcpServer(
        serverName: String,
        instanceUuidOverride: String? = null,
    ) {
        try {
            callUnaryJson(
                method = "RefreshMcpServers",
                body = buildJsonObject {
                    put("serverName", serverName)
                    put("shallow", false)
                },
                instanceUuidOverride = instanceUuidOverride,
            )
            return
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) throw e
        }
        callUnaryJson(
            method = "RestartMcpServer",
            body = buildJsonObject { put("serverName", serverName) },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun togglePlugin(
        pluginId: String,
        isEnabled: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        callUnaryJson(
            method = "TogglePlugin",
            body = buildJsonObject {
                put("pluginId", pluginId)
                put("isEnabled", isEnabled)
            },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    @Throws(Throwable::class)
    public suspend fun installMarketplacePlugin(
        pluginId: String,
        instanceUuidOverride: String? = null,
    ) {
        try {
            callUnaryJson(
                method = "InstallCascadePlugin",
                body = buildJsonObject {
                    put("metadata", buildJsonObject { put("ideName", "antigravity") })
                    put("pluginId", pluginId)
                },
                instanceUuidOverride = instanceUuidOverride,
            )
            return
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) throw e
        }
        callUnaryJson(
            method = "InstallPlugin",
            body = buildJsonObject { put("pluginId", pluginId) },
            instanceUuidOverride = instanceUuidOverride,
        )
    }

    public suspend fun searchAllConversations(
        query: String,
        instanceUuidOverride: String? = null,
    ): List<CascadeSummary> {
        val res = try {
            callUnaryJson(
                method = "SearchConversations",
                body = buildJsonObject {
                    put("query", query)
                    put("limit", 20)
                },
                instanceUuidOverride = instanceUuidOverride,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) throw e
            callUnaryJson(
                method = "SearchAllConversations",
                body = buildJsonObject { put("query", query) },
                instanceUuidOverride = instanceUuidOverride,
            )
        }
        return V233RpcPayloadCodec.parseSearchConversations(
            res = res,
            nowEpochMs = currentTimeMillis(),
            originInstanceUuid = instanceUuidOverride ?: currentResolvedInstanceUuid(),
            originHostName = host.hostname,
        )
    }

    // MARK: - Cloud Projects, Repositories & Automations (`UE05`, `UE06`)

    public suspend fun fetchCloudProjects(
        candidateInstances: List<RelayInstanceInfo> = emptyList(),
    ): List<ProjectWorkspace> = fetchCloudProjectsInternalWithStatus(
        candidateInstances = candidateInstances,
        allowApiKeyRefresh = true,
    ).first

    private suspend fun fetchCloudProjectsInternalWithStatus(
        candidateInstances: List<RelayInstanceInfo> = emptyList(),
        allowApiKeyRefresh: Boolean = true,
        perCallTimeoutMs: Long = 8_000L,
        maxRetries: Int = 3,
    ): Pair<List<ProjectWorkspace>, Boolean> {
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            val startMs = currentTimeMillis()
            try {
                when (
                    val res = callDirectOnePlatformUnary(
                        rpcMethod = "ListProjects",
                        requestBody = ByteArray(0),
                        perCallTimeoutMs = perCallTimeoutMs,
                        maxRetries = maxRetries,
                        allowApiKeyRefresh = allowApiKeyRefresh,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        val projects = ProtobufStepCodec.decodeListProjectsResponse(res.payload)
                        stateMutex.withLock {
                            for (proj in projects) cachedCloudProjectsById[proj.id] = proj
                        }
                        logStepSyncDiag("CloudProjects(directCloud) OK count=${projects.size} t=${currentTimeMillis() - startMs}ms")
                        return projects to true
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> {
                        logStepSyncDiag("CloudProjects(directCloud) failed reason=${res.detail} t=${currentTimeMillis() - startMs}ms")
                    }
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        logStepSyncDiag("CloudProjects(directCloud) failed reason=${res.reason} t=${currentTimeMillis() - startMs}ms")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logStepSyncDiag("CloudProjects(directCloud) failed err=${(e.message ?: e::class.simpleName ?: "error").take(80)} t=${currentTimeMillis() - startMs}ms")
            }
        }

        if (!shouldFallbackCloudToDesktopRelay()) {
            return stateMutex.withLock { cachedCloudProjectsById.values.toList() } to false
        }

        val (pref, resolvedUuid) = stateMutex.withLock { preferredCloudInstanceUuid to resolvedInstanceUuidState }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && candidateInstances.isEmpty() && resolvedUuid.isNullOrEmpty()) {
            return emptyList<ProjectWorkspace>() to false
        }
        val targetUuids: List<String?> = if (channel == RemoteConnectionChannel.CLOUD_RELAY && candidateInstances.isNotEmpty()) {
            if (pref != null && candidateInstances.any { it.uuid == pref }) {
                listOf(pref) + candidateInstances.filter { it.uuid != pref }.map { it.uuid }
            } else {
                candidateInstances.map { it.uuid }
            }
        } else {
            listOf(null)
        }

        for (targetUuid in targetUuids) {
            val listResp = runCatching {
                callUnaryJson(
                    method = "ListProjects",
                    body = buildJsonObject { put("backend", "BACKEND_TYPE_REMOTE_AICODE") },
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = true,
                )
            }.getOrNull() ?: continue

            val ids = ((listResp["projectIds"] ?: listResp["project_ids"]) as? JsonArray)
                ?.mapNotNull {
                    (it as? JsonPrimitive)?.contentOrNull?.takeIf { s ->
                        s.isNotEmpty() && !AntigravityCloudDetector.isNoProjectSlug(s)
                    }
                }
                ?: emptyList()
            if (ids.isEmpty()) continue

            val loaded = coroutineScope {
                ids.map { pid ->
                    async {
                        val readResp = runCatching {
                            callUnaryJson(
                                method = "ReadProject",
                                body = buildJsonObject { put("id", pid) },
                                instanceUuidOverride = targetUuid,
                                allowCrossHostFailover = true,
                            )
                        }.getOrNull() ?: return@async null
                        val projObj = readResp["project"] as? JsonObject ?: return@async null
                        V233RpcPayloadCodec.decodeCloudProjectObject(projObj, fallbackId = pid, originInstanceUuid = targetUuid)
                            ?.takeIf { !it.isNoProject }
                    }
                }.awaitAll().filterNotNull().filter { !it.isNoProject }
            }

            if (loaded.isNotEmpty()) {
                stateMutex.withLock {
                    for (proj in loaded) cachedCloudProjectsById[proj.id] = proj
                    val effectiveUuid = targetUuid ?: resolvedInstanceUuidState
                    if (!effectiveUuid.isNullOrEmpty()) preferredCloudInstanceUuid = effectiveUuid
                }
                return loaded to true
            }
        }
        return emptyList<ProjectWorkspace>() to false
    }

    public suspend fun fetchCloudGitHubRepos(instanceUuidOverride: String? = null): List<GitHubRepoItem> =
        listAvailableResources(resourceType = "github", instanceUuidOverride = instanceUuidOverride)

    public suspend fun listAvailableResources(
        resourceType: String = "github",
        instanceUuidOverride: String? = null,
    ): List<GitHubRepoItem> {
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val reqBytes = DirectOnePlatformCodec.encodeListAvailableResourcesRequest(resourceType)
            when (
                val res = callDirectOnePlatformUnary(
                    rpcMethod = "ListAvailableResources",
                    requestBody = reqBytes,
                    perCallTimeoutMs = 8_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    return DirectOnePlatformCodec.decodeListAvailableResourcesResponse(res.payload)
                }
                else -> Unit
            }
            if (!shouldFallbackCloudToDesktopRelay()) {
                return emptyList()
            }
        }
        val resp = runCatching {
            callUnaryJson(
                method = "ListAvailableResources",
                body = buildJsonObject {
                    put("backend", "BACKEND_TYPE_REMOTE_AICODE")
                    put("type", resourceType)
                },
                instanceUuidOverride = instanceUuidOverride,
                allowCrossHostFailover = true,
            )
        }.getOrNull() ?: return emptyList()
        return V233RpcPayloadCodec.parseCloudGitHubRepos(resp)
    }

    @Throws(Throwable::class)
    public suspend fun createProjectWorkspace(draft: NewProjectDraft): ProjectWorkspace {
        val isCloud = draft.runsOn == ProjectRuntimeTarget.CLOUD
        val slug = draft.resolvedProjectName()
        val effectiveGithubRepo = when {
            !isCloud -> null
            draft.source == ProjectSourceKind.NONE || draft.source == ProjectSourceKind.DRIVE_FOLDER -> null
            else -> draft.selectedRepo
        }
        val effectiveDriveLinks = when {
            !isCloud -> emptyList()
            draft.source == ProjectSourceKind.NONE -> emptyList()
            draft.source == ProjectSourceKind.GITHUB_REPO && draft.driveResourceLinks.isEmpty() -> emptyList()
            else -> draft.driveResourceLinks.map { it.trim() }.filter { it.isNotEmpty() }
        }
        val repoName = effectiveGithubRepo?.fullName ?: slug
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && isCloud) {
            val allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
            val newProjectId = randomUuidV4()
            val directReq = DirectOnePlatformCodec.encodeCreateProjectRequest(
                projectId = newProjectId,
                title = slug,
                setupScript = draft.envSetupScript,
                githubRepoFullName = effectiveGithubRepo?.fullName,
                driveLinks = effectiveDriveLinks,
            )
            val failReason: String? = when (
                val directRes = callDirectOnePlatformUnary(
                    rpcMethod = "CreateProject",
                    requestBody = directReq,
                    perCallTimeoutMs = 12_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    val decoded = DirectOnePlatformCodec.decodeCreateProjectResponse(directRes.payload)
                    val cloudUri = "cloud://$repoName"
                    val created = decoded ?: ProjectWorkspace(
                        id = newProjectId,
                        name = slug,
                        pathDisplay = cloudUri,
                        workspaceUri = cloudUri,
                        runtime = ProjectRuntimeTarget.CLOUD,
                        hostName = "Antigravity",
                        activeBranch = effectiveGithubRepo?.defaultBranch ?: "main",
                        cloudProjectId = newProjectId,
                        originInstanceUuid = null,
                    )
                    stateMutex.withLock { cachedCloudProjectsById[created.id] = created }
                    logStepSyncDiag("CloudCreateProject(directCloud) OK id=${created.id.take(24)}")
                    return created
                }
                is DirectOnePlatformUnaryResult.NotFound -> directRes.detail
                is DirectOnePlatformUnaryResult.Unavailable -> directRes.reason
            }
            if (!allowDesktopFallback) {
                throw toDirectCloudRpcError(
                    operation = "create project",
                    reason = failReason ?: "unavailable",
                    timedOut = failReason == "timeout",
                )
            }
            val resourceEntries = buildJsonArray {
                effectiveGithubRepo?.let { repo ->
                    add(
                        buildJsonObject {
                            put(
                                "remoteResource",
                                buildJsonObject {
                                    put("type", "github")
                                    put("name", repo.fullName)
                                    put("displayName", repo.fullName)
                                },
                            )
                        }
                    )
                }
                for (link in effectiveDriveLinks) {
                    add(
                        buildJsonObject {
                            put(
                                "remoteResource",
                                buildJsonObject {
                                    put("type", "google_drive")
                                    put("name", link)
                                    put("displayName", link)
                                },
                            )
                        }
                    )
                }
            }
            val projectObj = buildJsonObject {
                put("id", newProjectId)
                put("name", slug)
                put("backendType", "BACKEND_TYPE_REMOTE_AICODE")
                if (resourceEntries.isNotEmpty()) {
                    put("projectResources", buildJsonObject { put("resources", resourceEntries) })
                }
                if (draft.envSetupScript.isNotBlank()) {
                    put("envSetupScript", draft.envSetupScript)
                }
            }
            val res = callUnaryJson(
                method = "CreateProject",
                body = buildJsonObject {
                    put("backend", "BACKEND_TYPE_REMOTE_AICODE")
                    put("project", projectObj)
                },
                allowCrossHostFailover = true,
            )
            val returnedProj = res["project"] as? JsonObject
            val finalId = (returnedProj?.get("id") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: newProjectId
            val finalName = (returnedProj?.get("name") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: slug
            val cloudUri = "cloud://$repoName"
            val created = ProjectWorkspace(
                id = finalId,
                name = finalName,
                pathDisplay = cloudUri,
                workspaceUri = cloudUri,
                runtime = ProjectRuntimeTarget.CLOUD,
                hostName = "Antigravity",
                activeBranch = effectiveGithubRepo?.defaultBranch ?: "main",
                cloudProjectId = finalId,
                originInstanceUuid = currentResolvedInstanceUuid(),
            )
            stateMutex.withLock { cachedCloudProjectsById[finalId] = created }
            return created
        }

        val targetInstanceOverride = if (isCloud) null else draft.targetHostId?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedHostName = if (isCloud) {
            "Antigravity"
        } else {
            draft.targetHostName.trim().ifBlank { host.hostname }
        }
        val trimmedFolder = if (isCloud) "" else draft.localFolderPath.trim()
        val folderUri = if (!isCloud && trimmedFolder.isNotEmpty()) {
            RemoteFolderPathUtils.pathToFileUri(trimmedFolder)
        } else {
            null
        }

        // Real Antigravity Desktop LanguageServerService uses `CreateProject` (`BACKEND_TYPE_LOCAL`).
        // Try it first and fall back to Companion Bridge `CreateProjectWorkspace` only on 404/501/unimplemented.
        if (!isCloud) {
            val newProjectId = randomUuidV4()
            val resourceEntries = buildJsonArray {
                if (folderUri != null) {
                    add(
                        buildJsonObject {
                            put("folderUri", folderUri)
                        },
                    )
                }
            }
            val projectObj = buildJsonObject {
                put("id", newProjectId)
                put("name", slug)
                put("backendType", "BACKEND_TYPE_LOCAL")
                if (resourceEntries.isNotEmpty()) {
                    put("projectResources", buildJsonObject { put("resources", resourceEntries) })
                }
            }
            try {
                val res = callUnaryJson(
                    method = "CreateProject",
                    body = buildJsonObject {
                        put("backend", "BACKEND_TYPE_LOCAL")
                        put("project", projectObj)
                    },
                    instanceUuidOverride = targetInstanceOverride,
                )
                val returnedProj = res["project"] as? JsonObject
                val finalId = (returnedProj?.get("id") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: newProjectId
                val finalName = (returnedProj?.get("name") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: slug
                val resolvedUri = folderUri ?: draft.resolvedLocalWorkspaceUri(slug)
                val resolvedPath = if (trimmedFolder.isNotEmpty()) {
                    RemoteFolderPathUtils.fileUriToPath(resolvedUri)
                } else {
                    draft.resolvedLocalPathDisplay(slug)
                }
                return ProjectWorkspace(
                    id = finalId,
                    name = finalName,
                    pathDisplay = resolvedPath,
                    workspaceUri = resolvedUri,
                    runtime = draft.runsOn,
                    hostName = resolvedHostName,
                    activeBranch = "main",
                    localProjectId = finalId,
                    originInstanceUuid = targetInstanceOverride ?: currentResolvedInstanceUuid(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                    throw e
                }
            }
        }

        val body = buildJsonObject {
            put("name", slug)
            put("runtime", if (isCloud) "cloud" else "local")
            if (isCloud) {
                put("source", draft.source.displayTitle)
                put("repository", repoName)
                if (effectiveDriveLinks.isNotEmpty()) {
                    put("googleDriveLinks", buildJsonArray { effectiveDriveLinks.forEach { add(JsonPrimitive(it)) } })
                }
                if (draft.uploadedFilePaths.isNotEmpty()) {
                    put("uploadedFilePaths", buildJsonArray { draft.uploadedFilePaths.forEach { add(JsonPrimitive(it)) } })
                }
                if (draft.envSetupScript.isNotBlank()) {
                    put("envSetupScript", draft.envSetupScript)
                }
            } else {
                if (trimmedFolder.isNotEmpty()) {
                    put("folderPath", trimmedFolder)
                }
            }
        }
        val res = callUnaryJson(
            method = "CreateProjectWorkspace",
            body = body,
            instanceUuidOverride = targetInstanceOverride,
        )
        val workspaceUri = (res["workspaceUri"] as? JsonPrimitive)?.contentOrNull
            ?: if (isCloud) "cloud://$repoName" else (folderUri ?: draft.resolvedLocalWorkspaceUri(slug))
        return ProjectWorkspace(
            id = slug,
            name = slug,
            pathDisplay = if (isCloud) "cloud://$repoName" else draft.resolvedLocalPathDisplay(slug),
            workspaceUri = workspaceUri,
            runtime = draft.runsOn,
            hostName = resolvedHostName,
            activeBranch = effectiveGithubRepo?.defaultBranch ?: "main",
            originInstanceUuid = if (isCloud) null else (targetInstanceOverride ?: currentResolvedInstanceUuid()),
        )
    }

    /**
     * Queries the target desktop host's home directory via `LanguageServerService/GetLocalUserInfo`.
     * Returns `null` when unavailable or unimplemented so callers can gracefully fall back to `/`.
     */
    @Throws(Throwable::class)
    public suspend fun fetchRemoteHomeDirectory(instanceUuidOverride: String? = null): String? {
        val targetUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        return try {
            val res = callUnaryJson(
                method = "GetLocalUserInfo",
                body = buildJsonObject {},
                instanceUuidOverride = targetUuid,
                perCallTimeoutMs = 8_000L,
            )
            val rawUri = (res["homeDirUri"] as? JsonPrimitive)?.contentOrNull
                ?: (res["home_dir_uri"] as? JsonPrimitive)?.contentOrNull
            rawUri?.trim()?.takeIf { it.isNotEmpty() }?.let { RemoteFolderPathUtils.fileUriToPath(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) null else throw e
        }
    }

    /**
     * Lists immediate subdirectories of [pathOrUri] on the target desktop host via `LanguageServerService/ReadDir`.
     * Matches Antigravity Browser's `InteractiveFolderPicker` (directories only, excluding `.` / `..` / self).
     */
    @Throws(Throwable::class)
    public suspend fun readRemoteDirectory(
        pathOrUri: String,
        instanceUuidOverride: String? = null,
    ): List<RemoteDirectoryEntry> {
        val targetUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        val requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        val res = callUnaryJson(
            method = "ReadDir",
            body = buildJsonObject {
                put("uri", requestUri)
                put("userInitiated", true)
            },
            instanceUuidOverride = targetUuid,
            perCallTimeoutMs = 10_000L,
        )
        val entries = (res["entries"] as? JsonArray).orEmpty()
        return entries.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawType = obj["fileType"] ?: obj["file_type"]
            if (!isDirectoryFileType(rawType)) return@mapNotNull null
            val entryUri = (obj["uri"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (entryUri.isEmpty()) return@mapNotNull null
            val entryPath = RemoteFolderPathUtils.fileUriToPath(entryUri)
            val entryName = RemoteFolderPathUtils.basename(entryUri)
            if (entryName.isEmpty() || entryName == "." || entryName == ".." || entryPath == normalizedPath) {
                return@mapNotNull null
            }
            RemoteDirectoryEntry(
                uri = entryUri,
                path = entryPath,
                name = entryName,
                isDirectory = true,
            )
        }.sortedWith(
            compareBy<RemoteDirectoryEntry> { it.isHidden }
                .thenBy { it.name.lowercase() },
        )
    }

    /**
     * Checks whether [pathOrUri] exists and is a directory on the target desktop host via `LanguageServerService/StatUri`.
     */
    @Throws(Throwable::class)
    public suspend fun resolveRemotePathStat(
        pathOrUri: String,
        instanceUuidOverride: String? = null,
    ): RemotePathStat {
        val targetUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        val requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        return try {
            val res = callUnaryJson(
                method = "StatUri",
                body = buildJsonObject {
                    put("uri", requestUri)
                    put("userInitiated", true)
                },
                instanceUuidOverride = targetUuid,
                perCallTimeoutMs = 8_000L,
            )
            val rawType = res["fileType"] ?: res["file_type"]
            val returnedUri = (res["normalizedUri"] as? JsonPrimitive)?.contentOrNull
                ?: (res["normalized_uri"] as? JsonPrimitive)?.contentOrNull
                ?: requestUri
            RemotePathStat(
                exists = true,
                isDirectory = isDirectoryFileType(rawType),
                normalizedUri = returnedUri,
                path = RemoteFolderPathUtils.fileUriToPath(returnedUri),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (isMissingFilesystemPathError(e)) {
                RemotePathStat(
                    exists = false,
                    isDirectory = false,
                    normalizedUri = requestUri,
                    path = normalizedPath,
                )
            } else {
                throw e
            }
        }
    }

    /**
     * Creates a new directory on the target desktop host via `LanguageServerService/CreateDirectory`.
     */
    @Throws(Throwable::class)
    public suspend fun createRemoteDirectory(
        pathOrUri: String,
        instanceUuidOverride: String? = null,
    ): String {
        val targetUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        val requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        callUnaryJson(
            method = "CreateDirectory",
            body = buildJsonObject {
                put("uri", requestUri)
            },
            instanceUuidOverride = targetUuid,
            perCallTimeoutMs = 10_000L,
        )
        return normalizedPath
    }

    private fun isDirectoryFileType(element: JsonElement?): Boolean {
        val prim = element as? JsonPrimitive ?: return false
        prim.intOrNull?.let { return it == 2 }
        val text = prim.contentOrNull?.trim()?.uppercase() ?: return false
        return text == "2" || text == "FILE_TYPE_DIRECTORY" || text == "DIRECTORY"
    }

    private fun isMissingFilesystemPathError(error: Throwable): Boolean {
        if (ProtocolCompatibilityEngine.isMethodUnimplementedError(error)) return false
        val msg = error.message?.lowercase().orEmpty()
        return msg.contains("not_found") ||
            msg.contains("no such file") ||
            msg.contains("enoent") ||
            msg.contains("does not exist") ||
            msg.contains("cannot find the path") ||
            msg.contains("cannot find the file")
    }

    public suspend fun openWorkspaceInFinder(workspaceUri: String) {
        callUnaryJson(
            method = "OpenWorkspaceInFinder",
            body = buildJsonObject {
                put("workspaceUri", workspaceUri)
            },
        )
    }

    private fun normalizeLocalWorkspaceUriKey(rawUri: String): String {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.startsWith("/")) "file://$trimmed" else trimmed
        if (AntigravityCloudDetector.isCloudWorkspaceUri(withScheme) ||
            AntigravityCloudDetector.isGenericContainerUri(withScheme) ||
            AntigravityCloudDetector.isPlaygroundScratchUri(withScheme)
        ) {
            return ""
        }
        val decoded = percentDecodeGrpcMessage(withScheme).trimEnd('/')
        return decoded.lowercase()
    }

    private fun extractLocalWorkspaceBasename(normalizedUri: String): String {
        val clean = normalizedUri.removePrefix("file://").trimEnd('/')
        val base = clean.substringAfterLast('/').trim()
        return if (base.isNotEmpty() && !AntigravityCloudDetector.isNoProjectSlug(base)) base else ""
    }

    private data class ExtractedLocalProjectFolder(
        val workspaceUri: String,
        val normalizedUriKey: String,
        val activeBranch: String,
    )

    private fun extractLocalProjectFolderInfo(projObj: JsonObject): ExtractedLocalProjectFolder? {
        if ((projObj["isCloud"] as? JsonPrimitive)?.booleanOrNull == true ||
            (projObj["cloud"] as? JsonPrimitive)?.booleanOrNull == true ||
            (projObj["archived"] as? JsonPrimitive)?.booleanOrNull == true ||
            (projObj["isArchived"] as? JsonPrimitive)?.booleanOrNull == true ||
            (projObj["deleted"] as? JsonPrimitive)?.booleanOrNull == true ||
            (projObj["isDeleted"] as? JsonPrimitive)?.booleanOrNull == true
        ) {
            return null
        }
        for (metaKey in listOf("runtime", "environment", "executionEnvironment", "hostType", "projectType", "target")) {
            val v = (projObj[metaKey] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
            if (v.isNotEmpty() && listOf("cloud", "remote", "jetski", "vm", "github").any { it in v }) {
                return null
            }
        }
        fun normalizeDisplayUri(raw: String): String {
            val trimmed = raw.trim()
            val withScheme = if (trimmed.startsWith("/")) "file://$trimmed" else trimmed
            return percentDecodeGrpcMessage(withScheme).trimEnd('/')
        }
        val rawResources = projObj["projectResources"]
        val resources: JsonArray = when (rawResources) {
            is JsonObject -> rawResources["resources"] as? JsonArray ?: JsonArray(emptyList())
            is JsonArray -> rawResources
            else -> projObj["resources"] as? JsonArray ?: JsonArray(emptyList())
        }
        for (entry in resources) {
            val resObj = entry as? JsonObject ?: continue
            val folderObj = (resObj["gitFolder"] as? JsonObject)
                ?: (resObj["localFolder"] as? JsonObject)
                ?: (resObj["workspaceFolder"] as? JsonObject)
                ?: continue
            val candidate = listOf(
                (folderObj["folderUri"] as? JsonPrimitive)?.contentOrNull,
                (folderObj["workspaceUri"] as? JsonPrimitive)?.contentOrNull,
                (folderObj["path"] as? JsonPrimitive)?.contentOrNull,
            ).firstOrNull { !it.isNullOrBlank() }?.trim() ?: continue
            val normalized = normalizeLocalWorkspaceUriKey(candidate)
            if (normalized.isNotEmpty()) {
                val branch = listOf(
                    (folderObj["gitBranch"] as? JsonPrimitive)?.contentOrNull,
                    (folderObj["activeBranch"] as? JsonPrimitive)?.contentOrNull,
                    (folderObj["branch"] as? JsonPrimitive)?.contentOrNull,
                ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
                return ExtractedLocalProjectFolder(
                    workspaceUri = normalizeDisplayUri(candidate),
                    normalizedUriKey = normalized,
                    activeBranch = branch,
                )
            }
        }
        val topLevel = listOf(
            (projObj["folderUri"] as? JsonPrimitive)?.contentOrNull,
            (projObj["workspaceUri"] as? JsonPrimitive)?.contentOrNull,
            (projObj["path"] as? JsonPrimitive)?.contentOrNull,
        ).firstOrNull { !it.isNullOrBlank() }?.trim()
        if (topLevel != null) {
            val normalized = normalizeLocalWorkspaceUriKey(topLevel)
            if (normalized.isNotEmpty()) {
                val branch = listOf(
                    (projObj["gitBranch"] as? JsonPrimitive)?.contentOrNull,
                    (projObj["activeBranch"] as? JsonPrimitive)?.contentOrNull,
                ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
                return ExtractedLocalProjectFolder(
                    workspaceUri = normalizeDisplayUri(topLevel),
                    normalizedUriKey = normalized,
                    activeBranch = branch,
                )
            }
        }
        return null
    }

    private fun extractLocalProjectFolderUri(projObj: JsonObject): String? =
        extractLocalProjectFolderInfo(projObj)?.normalizedUriKey

    private suspend fun recordObservedLocalProjects(
        workspaces: List<WorkspaceInfo>,
        summaries: List<CascadeSummary>,
        defaultInstanceUuid: String? = null,
    ) {
        stateMutex.withLock {
            for (s in summaries) {
                if (s.isCloud) continue
                val pid = s.localProjectId?.trim()?.takeIf {
                    it.isNotEmpty() && !it.equals(DirectOnePlatformCodec.STANDALONE_PROJECT_ID, ignoreCase = true)
                } ?: continue
                val normUri = normalizeLocalWorkspaceUriKey(s.workspaceUri)
                if (normUri.isEmpty()) continue
                val hostKey = hostCapabilityKey(s.originInstanceUuid ?: defaultInstanceUuid)
                val hostPrefix = "$hostKey|"
                val authoritativeIdsForUri = cachedLocalProjectsByHostAndId.entries
                    .filter { (k, v) -> k.startsWith(hostPrefix) && v.normalizedUriKey == normUri }
                    .map { it.value.id }
                    .toSet()
                if (authoritativeIdsForUri.isNotEmpty() && pid !in authoritativeIdsForUri) {
                    continue
                }
                val uriKey = "$hostKey|$normUri"
                val prevUpdated = observedLocalProjectUpdatedMsByHostAndUri[uriKey] ?: Long.MIN_VALUE
                if (s.updatedAtEpochMs >= prevUpdated) {
                    cachedLocalProjectIdByHostAndUri[uriKey] = pid
                    observedLocalProjectUpdatedMsByHostAndUri[uriKey] = s.updatedAtEpochMs
                    val base = extractLocalWorkspaceBasename(normUri)
                    if (base.isNotEmpty()) {
                        cachedLocalProjectIdByHostAndName["$hostKey|$base"] = pid
                    }
                }
            }
            for (ws in workspaces) {
                if (ws.isCloud) continue
                val pid = ws.localProjectId?.trim()?.takeIf {
                    it.isNotEmpty() && !it.equals(DirectOnePlatformCodec.STANDALONE_PROJECT_ID, ignoreCase = true)
                } ?: continue
                val normUri = normalizeLocalWorkspaceUriKey(ws.workspaceUri)
                if (normUri.isEmpty()) continue
                val hostKey = hostCapabilityKey(ws.originInstanceUuid ?: defaultInstanceUuid)
                val uriKey = "$hostKey|$normUri"
                if (!cachedLocalProjectIdByHostAndUri.containsKey(uriKey)) {
                    cachedLocalProjectIdByHostAndUri[uriKey] = pid
                }
                val base = extractLocalWorkspaceBasename(normUri)
                if (base.isNotEmpty() && !cachedLocalProjectIdByHostAndName.containsKey("$hostKey|$base")) {
                    cachedLocalProjectIdByHostAndName["$hostKey|$base"] = pid
                }
            }
        }
    }

    private suspend fun enrichLocalWorkspacesFromCache(
        workspaces: List<WorkspaceInfo>,
        defaultInstanceUuid: String? = null,
        hostNamesByInstanceUuid: Map<String, String> = emptyMap(),
    ): List<WorkspaceInfo> {
        return stateMutex.withLock {
            val seenProjectIds = hashSetOf<String>()
            val seenHostAndUris = hashSetOf<String>()
            val enriched = workspaces.map { ws ->
                if (ws.isCloud) return@map ws
                val normUri = normalizeLocalWorkspaceUriKey(ws.workspaceUri)
                val hostKey = hostCapabilityKey(ws.originInstanceUuid ?: defaultInstanceUuid)
                val resolvedId = ws.localProjectId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (normUri.isNotEmpty()) {
                        cachedLocalProjectIdByHostAndUri["$hostKey|$normUri"]
                            ?: extractLocalWorkspaceBasename(normUri).takeIf { it.isNotEmpty() }?.let { base ->
                                cachedLocalProjectIdByHostAndName["$hostKey|$base"]
                            }
                            ?: ws.displayName.trim().lowercase().takeIf { it.isNotEmpty() }?.let { name ->
                                cachedLocalProjectIdByHostAndName["$hostKey|$name"]
                            }
                    } else {
                        null
                    }
                val authoritative = resolvedId?.let { cachedLocalProjectsByHostAndId["$hostKey|${it.lowercase()}"] }
                val updated = if (authoritative != null) {
                    ws.copy(
                        workspaceUri = authoritative.workspaceUri.ifBlank { ws.workspaceUri },
                        displayName = authoritative.name.takeIf {
                            it.isNotBlank() && !AntigravityCloudDetector.isNoProjectSlug(it)
                        } ?: ws.displayName,
                        activeBranch = ws.activeBranch.ifBlank { authoritative.activeBranch.ifBlank { "main" } },
                        localProjectId = authoritative.id,
                    )
                } else if (resolvedId != null && ws.localProjectId.isNullOrBlank()) {
                    ws.copy(localProjectId = resolvedId)
                } else {
                    ws
                }
                updated.localProjectId?.takeIf { it.isNotBlank() }?.let { seenProjectIds.add("$hostKey|${it.lowercase()}") }
                val updatedNormUri = normalizeLocalWorkspaceUriKey(updated.workspaceUri)
                if (updatedNormUri.isNotEmpty()) {
                    seenHostAndUris.add("$hostKey|$updatedNormUri")
                }
                updated
            }.toMutableList()

            for ((instanceUuid, hostName) in hostNamesByInstanceUuid) {
                val hostKey = hostCapabilityKey(instanceUuid.takeIf { it.isNotBlank() })
                val prefix = "$hostKey|"
                for ((cacheKey, proj) in cachedLocalProjectsByHostAndId) {
                    if (!cacheKey.startsWith(prefix)) continue
                    if (proj.name.isBlank() || AntigravityCloudDetector.isNoProjectSlug(proj.name)) continue
                    if (proj.workspaceUri.isBlank() || proj.normalizedUriKey.isBlank()) continue
                    if (cacheKey in seenProjectIds || "$hostKey|${proj.normalizedUriKey}" in seenHostAndUris) continue
                    seenProjectIds.add(cacheKey)
                    seenHostAndUris.add("$hostKey|${proj.normalizedUriKey}")
                    enriched.add(
                        WorkspaceInfo(
                            workspaceUri = proj.workspaceUri,
                            displayName = proj.name,
                            activeBranch = proj.activeBranch.ifBlank { "main" },
                            isCloud = false,
                            localProjectId = proj.id,
                            originInstanceUuid = instanceUuid.takeIf { it.isNotBlank() } ?: defaultInstanceUuid,
                            originHostName = hostName.ifBlank { host.hostname },
                        )
                    )
                }
            }
            enriched
        }
    }

    private suspend fun enrichLocalSummariesFromCache(
        summaries: List<CascadeSummary>,
        defaultInstanceUuid: String? = null,
    ): List<CascadeSummary> {
        if (summaries.isEmpty()) return summaries
        return stateMutex.withLock {
            if (cachedLocalProjectsByHostAndId.isEmpty()) return@withLock summaries
            summaries.map { s ->
                if (s.isCloud) return@map s
                val pid = s.localProjectId?.trim()?.takeIf { it.isNotEmpty() } ?: return@map s
                val hostKey = hostCapabilityKey(s.originInstanceUuid ?: defaultInstanceUuid)
                val authoritative = cachedLocalProjectsByHostAndId["$hostKey|${pid.lowercase()}"] ?: return@map s
                if (authoritative.name.isBlank() || AntigravityCloudDetector.isNoProjectSlug(authoritative.name)) {
                    return@map s
                }
                val resolvedUri = authoritative.workspaceUri.ifBlank { s.workspaceUri }
                val resolvedBranch = s.branchName.ifBlank { authoritative.activeBranch }
                if (s.projectSlug == authoritative.name && s.workspaceUri == resolvedUri && s.branchName == resolvedBranch) {
                    s
                } else {
                    s.copy(
                        projectSlug = authoritative.name,
                        workspaceUri = resolvedUri,
                        branchName = resolvedBranch,
                    )
                }
            }
        }
    }

    private suspend fun evictLocalProjectId(projectId: String, instanceUuidOverride: String? = null) {
        val hostKey = hostCapabilityKey(instanceUuidOverride)
        stateMutex.withLock {
            cachedLocalProjectIdByHostAndUri.entries.removeAll { (k, v) ->
                k.startsWith("$hostKey|") && v == projectId
            }
            cachedLocalProjectIdByHostAndName.entries.removeAll { (k, v) ->
                k.startsWith("$hostKey|") && v == projectId
            }
            lastLocalProjectFetchMsByHost.remove(hostKey)
        }
    }

    private suspend fun resolveLocalProjectIdForWorkspace(
        workspaceUri: String,
        instanceUuidOverride: String? = null,
    ): String? {
        val normUri = normalizeLocalWorkspaceUriKey(workspaceUri)
        if (normUri.isEmpty()) return null
        val hostKey = hostCapabilityKey(instanceUuidOverride)
        val uriKey = "$hostKey|$normUri"
        val base = extractLocalWorkspaceBasename(normUri)
        val nameKey = if (base.isNotEmpty()) "$hostKey|$base" else null

        val (cachedExact, hasAuthoritativeIndex) = stateMutex.withLock {
            val lastFetch = lastLocalProjectFetchMsByHost[hostKey] ?: 0L
            val fresh = lastFetch > 0L && (currentTimeMillis() - lastFetch) < 30_000L
            cachedLocalProjectIdByHostAndUri[uriKey] to fresh
        }
        if (!cachedExact.isNullOrBlank() && hasAuthoritativeIndex) return cachedExact

        ensureLocalProjectIndex(
            instanceUuidOverride = instanceUuidOverride,
            forceRefresh = false,
            perCallTimeoutMs = 6_000L,
        )
        return stateMutex.withLock {
            cachedLocalProjectIdByHostAndUri[uriKey]
                ?: nameKey?.let { cachedLocalProjectIdByHostAndName[it] }
        }
    }

    private suspend fun ensureLocalProjectIndex(
        instanceUuidOverride: String? = null,
        forceRefresh: Boolean = false,
        perCallTimeoutMs: Long = 6_000L,
        totalBudgetMs: Long? = null,
    ) {
        val hostKey = hostCapabilityKey(instanceUuidOverride)
        val nowMs = currentTimeMillis()
        val deadlineMs = totalBudgetMs?.let { nowMs + it }
        val shouldSkip = stateMutex.withLock {
            val profile = capabilityProfilesByHost[hostKey]
            val listUnsupported = profile != null && profile.isMethodKnownUnsupported("ListProjects")
            val lastHostFetch = lastLocalProjectFetchMsByHost[hostKey] ?: 0L
            val hostFresh = !forceRefresh && lastHostFetch > 0L && (nowMs - lastHostFetch) < 30_000L
            val legacyFresh = !forceRefresh &&
                instanceUuidOverride == null &&
                lastLocalProjectFetchMs > 0L &&
                (nowMs - lastLocalProjectFetchMs) < 30_000L &&
                cachedLocalProjectNameById.isNotEmpty()
            listUnsupported || hostFresh || (legacyFresh && lastHostFetch > 0L)
        }
        if (shouldSkip) return
        val listTimeoutMs = if (deadlineMs != null) {
            val rem = deadlineMs - currentTimeMillis()
            if (rem <= 150L) return
            minOf(perCallTimeoutMs, rem)
        } else {
            perCallTimeoutMs
        }
        val listResp = try {
            callUnaryJson(
                method = "ListProjects",
                body = JsonObject(emptyMap()),
                instanceUuidOverride = instanceUuidOverride,
                perCallTimeoutMs = listTimeoutMs,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        val fetchedAtMs = currentTimeMillis()
        if (listResp == null) {
            // Do not negative-cache transient timeouts or network errors for 30s;
            // unsupported 501 hosts are already cached in `capabilityProfilesByHost`.
            return
        }
        val ids = ((listResp["projectIds"] ?: listResp["project_ids"]) as? JsonArray)
            ?.mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull?.takeIf { s ->
                    s.isNotBlank() && !AntigravityCloudDetector.isNoProjectSlug(s)
                }
            }
            ?.take(64)
            .orEmpty()
        if (ids.isEmpty()) {
            stateMutex.withLock { lastLocalProjectFetchMsByHost[hostKey] = fetchedAtMs }
            return
        }

        data class ResolvedLocalProject(
            val id: String,
            val name: String,
            val workspaceUri: String?,
            val normalizedFolderUri: String?,
            val activeBranch: String,
            val updatedAtMs: Long,
        )

        val resolvedEntries = mutableListOf<ResolvedLocalProject>()
        var completedAllBatches = true
        for (batch in ids.chunked(4)) {
            val batchCallTimeoutMs = if (deadlineMs != null) {
                val rem = deadlineMs - currentTimeMillis()
                if (rem <= 150L) {
                    completedAllBatches = false
                    break
                }
                minOf(perCallTimeoutMs, rem)
            } else {
                perCallTimeoutMs
            }
            val batchResults = withSafeTimeoutOrNull(batchCallTimeoutMs + 100L) {
                coroutineScope {
                    batch.map { pid ->
                        async {
                            val readResp = try {
                                callUnaryJson(
                                    method = "ReadProject",
                                    body = buildJsonObject { put("id", pid) },
                                    instanceUuidOverride = instanceUuidOverride,
                                    perCallTimeoutMs = batchCallTimeoutMs,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            } ?: return@async null
                            val projObj = readResp["project"] as? JsonObject ?: return@async null
                            val resolvedId = (projObj["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: pid
                            val name = (projObj["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: resolvedId
                            val folderInfo = extractLocalProjectFolderInfo(projObj)
                            val updatedMs = listOfNotNull(
                                JsonStepAndSummaryDecoder.parseProtoTimestampEpochMs(projObj["updatedTime"]),
                                JsonStepAndSummaryDecoder.parseProtoTimestampEpochMs(projObj["lastModifiedTime"]),
                                JsonStepAndSummaryDecoder.parseProtoTimestampEpochMs(projObj["createdTime"]),
                            ).maxOrNull() ?: 0L
                            ResolvedLocalProject(
                                id = resolvedId,
                                name = name,
                                workspaceUri = folderInfo?.workspaceUri,
                                normalizedFolderUri = folderInfo?.normalizedUriKey,
                                activeBranch = folderInfo?.activeBranch.orEmpty(),
                                updatedAtMs = updatedMs,
                            )
                        }
                    }.awaitAll().filterNotNull()
                }
            }
            if (batchResults == null) {
                completedAllBatches = false
                break
            }
            resolvedEntries.addAll(batchResults)
        }
        stateMutex.withLock {
            val bestReadByUri = linkedMapOf<String, ResolvedLocalProject>()
            val idsByNormUri = linkedMapOf<String, MutableSet<String>>()
            val activeHostProjectKeys = hashSetOf<String>()
            for (entry in resolvedEntries) {
                cachedLocalProjectNameById[entry.id] = entry.name
                cachedLocalProjectIdByName[entry.name.lowercase()] = entry.id
                val normUri = entry.normalizedFolderUri
                if (!normUri.isNullOrEmpty()) {
                    val hostProjKey = "$hostKey|${entry.id.lowercase()}"
                    activeHostProjectKeys.add(hostProjKey)
                    cachedLocalProjectsByHostAndId[hostProjKey] = CachedLocalProjectInfo(
                        id = entry.id,
                        name = entry.name,
                        workspaceUri = entry.workspaceUri.orEmpty(),
                        normalizedUriKey = normUri,
                        activeBranch = entry.activeBranch,
                        updatedAtMs = entry.updatedAtMs,
                    )
                    idsByNormUri.getOrPut(normUri) { linkedSetOf() }.add(entry.id)
                    val existingBest = bestReadByUri[normUri]
                    if (existingBest == null || entry.updatedAtMs >= existingBest.updatedAtMs) {
                        bestReadByUri[normUri] = entry
                    }
                }
            }
            if (completedAllBatches && resolvedEntries.isNotEmpty()) {
                val hostPrefix = "$hostKey|"
                cachedLocalProjectsByHostAndId.entries.removeAll { (k, _) ->
                    k.startsWith(hostPrefix) && k !in activeHostProjectKeys
                }
            }
            for ((normUri, entry) in bestReadByUri) {
                val uriKey = "$hostKey|$normUri"
                val existingObservedId = cachedLocalProjectIdByHostAndUri[uriKey]
                val matchingIdsForUri = idsByNormUri[normUri].orEmpty()
                val hasActiveObserved = existingObservedId != null &&
                    existingObservedId in matchingIdsForUri &&
                    observedLocalProjectUpdatedMsByHostAndUri.containsKey(uriKey)
                val chosenId = if (hasActiveObserved) existingObservedId!! else entry.id
                cachedLocalProjectIdByHostAndUri[uriKey] = chosenId
                val base = extractLocalWorkspaceBasename(normUri)
                if (base.isNotEmpty() && (!cachedLocalProjectIdByHostAndName.containsKey("$hostKey|$base") || !hasActiveObserved)) {
                    cachedLocalProjectIdByHostAndName["$hostKey|$base"] = chosenId
                }
                val lowerName = entry.name.trim().lowercase()
                if (lowerName.isNotEmpty() && (!cachedLocalProjectIdByHostAndName.containsKey("$hostKey|$lowerName") || !hasActiveObserved)) {
                    cachedLocalProjectIdByHostAndName["$hostKey|$lowerName"] = chosenId
                }
            }
            if (completedAllBatches && resolvedEntries.isNotEmpty()) {
                val finishedAtMs = currentTimeMillis()
                lastLocalProjectFetchMsByHost[hostKey] = finishedAtMs
                lastLocalProjectFetchMs = finishedAtMs
            }
        }
    }

    private suspend fun fetchDirectCloudTriggers(
        projectNameById: Map<String, String>,
        cloudProjectsById: Map<String, ProjectWorkspace>,
    ): Pair<List<AutomationItem>, Boolean> {
        if (channel != RemoteConnectionChannel.CLOUD_RELAY || stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            return emptyList<AutomationItem>() to false
        }
        val startMs = currentTimeMillis()
        val combined = mutableListOf<AutomationItem>()
        var pageToken: String? = null
        var succeeded = false
        var fallbackReason = ""
        for (page in 0 until 2) {
            val reqBytes = DirectOnePlatformCodec.encodeListTriggersRequest(pageSize = 50, pageToken = pageToken)
            try {
                when (
                    val res = callDirectOnePlatformUnary(
                        rpcMethod = "ListTriggers",
                        requestBody = reqBytes,
                        perCallTimeoutMs = 8_000L,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        val decoded = DirectOnePlatformCodec.decodeListTriggersResponse(
                            data = res.payload,
                            cloudProjectsById = cloudProjectsById,
                            projectNameById = projectNameById,
                        )
                        succeeded = true
                        combined.addAll(decoded.automations)
                        pageToken = decoded.nextPageToken.takeIf { it.isNotEmpty() && it != pageToken }
                    }
                    is DirectOnePlatformUnaryResult.NotFound -> {
                        fallbackReason = res.detail
                        pageToken = null
                    }
                    is DirectOnePlatformUnaryResult.Unavailable -> {
                        fallbackReason = res.reason
                        pageToken = null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                fallbackReason = (e.message ?: e::class.simpleName ?: "error").take(80)
                pageToken = null
            }
            if (pageToken == null) break
        }
        if (succeeded) {
            stateMutex.withLock {
                for (t in combined) cachedDirectCloudTriggerIds.add(t.id)
            }
            logStepSyncDiag("CloudTriggers(directCloud) OK count=${combined.size} t=${currentTimeMillis() - startMs}ms")
            return combined to true
        }
        if (fallbackReason.isNotEmpty()) {
            logStepSyncDiag("CloudTriggers(directCloud) fallback reason=$fallbackReason t=${currentTimeMillis() - startMs}ms")
        }
        return emptyList<AutomationItem>() to false
    }

    private fun decodeLocalSidecarItem(
        obj: JsonObject,
        projectNameById: Map<String, String>,
        originInstanceUuid: String?,
    ): AutomationItem? {
        val sidecarId = (obj["sidecarId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: (obj["sidecar_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: (obj["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null
        val cfg = obj["config"] as? JsonObject ?: JsonObject(emptyMap())
        val uiCfg = (obj["uiConfig"] ?: obj["ui_config"] ?: cfg["uiConfig"] ?: cfg["ui_config"]) as? JsonObject
        val uiViews = uiCfg?.get("views") as? JsonArray
        val hasWebUi = ((cfg["hasWebUi"] ?: cfg["has_web_ui"]) as? JsonPrimitive)?.booleanOrNull == true ||
            (uiViews != null && uiViews.isNotEmpty())
        val isBundled = ((obj["isBundled"] ?: obj["is_bundled"]) as? JsonPrimitive)?.booleanOrNull == true
        val builtin = ((cfg["builtin"] ?: obj["builtin"]) as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
        val args = (cfg["args"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        val isSchedule = builtin == "schedule" || (args.size >= 3 && "agentapi" in args && "new-conversation" in args)
        if (!isSchedule && (hasWebUi || isBundled)) return null

        val displayName = ((cfg["displayName"] ?: cfg["display_name"] ?: obj["name"]) as? JsonPrimitive)
            ?.contentOrNull?.takeIf { it.isNotBlank() } ?: sidecarId
        val descriptionText = ((cfg["description"] ?: obj["description"]) as? JsonPrimitive)?.contentOrNull.orEmpty()
        val statusRaw = (obj["status"] as? JsonPrimitive)?.contentOrNull?.uppercase().orEmpty()
        val lastError = ((obj["lastError"] ?: obj["last_error"]) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val userCfg = (obj["userConfig"] ?: obj["user_config"]) as? JsonObject
        val userProjectId = ((userCfg?.get("projectId") ?: userCfg?.get("project_id")) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val allProjects = ((userCfg?.get("allProjects") ?: userCfg?.get("all_projects")) as? JsonPrimitive)?.booleanOrNull == true
        val configDisabled = (cfg["disabled"] as? JsonPrimitive)?.booleanOrNull == true
        val isEnabled = when {
            (userCfg?.get("enabled") as? JsonPrimitive)?.booleanOrNull != null ->
                (userCfg["enabled"] as JsonPrimitive).booleanOrNull == true
            configDisabled -> false
            statusRaw.contains("RUNNING") || statusRaw.contains("STARTING") || statusRaw == "1" || statusRaw == "5" -> true
            userCfg != null -> false
            else -> !statusRaw.contains("STOPPED") && statusRaw != "2"
        }
        val section = when {
            !isEnabled -> AutomationSectionKind.PAUSED
            isSchedule -> AutomationSectionKind.SCHEDULED
            else -> AutomationSectionKind.ALWAYS_ON
        }
        val cronExpr = if (isSchedule) args.firstOrNull().orEmpty() else ""
        val dashIdx = args.indexOf("--")
        val promptText = if (dashIdx >= 0 && dashIdx + 1 < args.size) {
            args.drop(dashIdx + 1).joinToString(" ").trim()
        } else {
            descriptionText.ifEmpty { displayName }
        }
        val agentPerms = (cfg["agentPermissions"] ?: cfg["agent_permissions"]) as? JsonObject
        val permWorkspaceUris = ((agentPerms?.get("workspaceUris") ?: agentPerms?.get("workspace_uris")) as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            .orEmpty()
        val firstWorkspaceName = permWorkspaceUris.firstOrNull()
            ?.removePrefix("file://")
            ?.trimEnd('/')
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
        val projectSlug = userProjectId?.let { projectNameById[it]?.takeIf { n -> n.isNotBlank() } }
            ?: firstWorkspaceName
            ?: userProjectId?.takeIf { pid ->
                !isRawUuidString(pid) && AntigravityCloudDetector.nonSentinelCloudProjectId(pid) != null
            }
            ?: if (allProjects) "All projects" else "This Computer"
        val hasRuntimeError = statusRaw.contains("ERROR") || statusRaw.contains("BACKOFF") || lastError != null
        val scheduleLabel = if (isSchedule) {
            if (cronExpr.isNotEmpty()) DirectOnePlatformCodec.humanCronSummary(cronExpr) else "Scheduled"
        } else {
            "Always On"
        }
        return AutomationItem(
            id = sidecarId,
            title = displayName,
            projectSlug = projectSlug,
            scheduleSummary = "$projectSlug · $scheduleLabel · Flash",
            section = section,
            nextRunText = if (!isEnabled) "Paused" else if (isSchedule) "Scheduled" else "Listening",
            lastRunText = when {
                lastError != null -> "Error · ${lastError.take(28)}"
                hasRuntimeError -> "Failed · Needs review"
                !isEnabled -> "Paused"
                else -> if (isSchedule) "Scheduled · Ready" else "Active"
            },
            needsReview = hasRuntimeError,
            isRunningNow = false,
            descriptionText = descriptionText,
            prompt = promptText.ifEmpty { displayName },
            cronExpression = cronExpr,
            projectId = userProjectId,
            allProjects = allProjects,
            modelLabel = if (isSchedule) "Flash" else null,
            lastError = lastError,
            isEnabled = isEnabled,
            isScheduleBuiltin = isSchedule,
            originInstanceUuid = originInstanceUuid,
        )
    }

    private suspend fun listLegacyAutomations(): List<AutomationItem> {
        val res = callUnaryJson("ListAutomations")
        val list = res["automations"] as? JsonArray ?: return emptyList()
        return list.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val state = ((obj["state"] ?: obj["section"]) as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
            val section = when {
                state.contains("pause") -> AutomationSectionKind.PAUSED
                state.contains("always") -> AutomationSectionKind.ALWAYS_ON
                else -> AutomationSectionKind.SCHEDULED
            }
            AutomationItem(
                id = id,
                title = title,
                projectSlug = ((obj["project"] ?: obj["projectSlug"]) as? JsonPrimitive)?.contentOrNull ?: "ledger-svc",
                scheduleSummary = ((obj["schedule"] ?: obj["scheduleSummary"]) as? JsonPrimitive)?.contentOrNull ?: "Scheduled",
                section = section,
                nextRunText = ((obj["nextRun"] ?: obj["nextRunText"]) as? JsonPrimitive)?.contentOrNull ?: "",
                lastRunText = ((obj["lastRun"] ?: obj["lastRunText"]) as? JsonPrimitive)?.contentOrNull ?: "",
                modelLabel = (obj["model"] as? JsonPrimitive)?.contentOrNull,
            )
        }
    }

    @Throws(Throwable::class)
    public suspend fun listAutomations(includeAllOnlineLocalHosts: Boolean = false): List<AutomationItem> {
        val (cloudProjectsSnapshot, cachedLocalNames) = stateMutex.withLock {
            cachedCloudProjectsById.toMap() to cachedLocalProjectNameById.toMap()
        }
        val projectNames = LinkedHashMap<String, String>(cachedLocalNames)
        for ((pid, proj) in cloudProjectsSnapshot) {
            if (!projectNames.containsKey(pid)) projectNames[pid] = proj.name
        }
        val activeOrigin = currentResolvedInstanceUuid()
        val activeRelayInstance = currentActiveRelayInstance()
        val relayRosterSnapshot = stateMutex.withLock { cachedRelayInstances.toList() }
        val hasKnownRelayRoster = relayRosterSnapshot.isNotEmpty()
        val localTargetUuids: List<String?> = if (channel != RemoteConnectionChannel.CLOUD_RELAY) {
            listOf(activeOrigin)
        } else if (includeAllOnlineLocalHosts && hasKnownRelayRoster) {
            val reachable = relayRosterSnapshot
                .filter { it.status.isReachable && it.uuid.isNotBlank() }
                .distinctBy { it.uuid }
                .sortedWith(
                    compareByDescending<RelayInstanceInfo> { it.uuid == activeOrigin }
                        .thenBy { it.name.lowercase() }
                )
                .take(6)
                .map { it.uuid }
            reachable
        } else if (activeRelayInstance != null && activeRelayInstance.status.isReachable) {
            listOf(activeRelayInstance.uuid)
        } else if (activeOrigin != null && !hasKnownRelayRoster) {
            listOf(activeOrigin)
        } else {
            emptyList()
        }

        suspend fun querySingleLocalHost(targetUuid: String?): Result<List<AutomationItem>> {
            return try {
                ensureLocalProjectIndex(instanceUuidOverride = targetUuid)
                val mergedNames = stateMutex.withLock {
                    val m = LinkedHashMap<String, String>(cachedLocalProjectNameById)
                    for ((pid, proj) in cachedCloudProjectsById) {
                        if (!m.containsKey(pid)) m[pid] = proj.name
                    }
                    m
                }
                val res = callUnaryJson(
                    method = "GetSidecars",
                    instanceUuidOverride = targetUuid,
                    allowCrossHostFailover = false,
                    perCallTimeoutMs = 8_000L,
                )
                val rawSidecars = res["sidecars"] as? JsonArray
                if (rawSidecars != null) {
                    val decoded = rawSidecars.mapNotNull { el ->
                        (el as? JsonObject)?.let { decodeLocalSidecarItem(it, mergedNames, targetUuid ?: activeOrigin) }
                    }.toMutableList()
                    if (decoded.isNotEmpty()) {
                        val eventsResp = runCatching {
                            callUnaryJson(
                                method = "GetSidecarEvents",
                                body = JsonObject(emptyMap()),
                                instanceUuidOverride = targetUuid,
                                allowCrossHostFailover = false,
                                perCallTimeoutMs = 5_000L,
                            )
                        }.getOrNull()
                        val events = eventsResp?.get("events") as? JsonArray
                        if (events != null) {
                            val latestBySidecar = hashMapOf<String, Pair<String?, String?>>()
                            for (ev in events) {
                                val evObj = ev as? JsonObject ?: continue
                                val sid = ((evObj["sidecarId"] ?: evObj["sidecar_id"]) as? JsonPrimitive)?.contentOrNull
                                    ?.takeIf { it.isNotBlank() } ?: continue
                                val cid = ((evObj["conversationId"] ?: evObj["conversation_id"] ?: evObj["cascadeId"]) as? JsonPrimitive)
                                    ?.contentOrNull?.takeIf { it.isNotBlank() }
                                val err = ((evObj["error"] ?: evObj["errorMessage"]) as? JsonPrimitive)
                                    ?.contentOrNull?.takeIf { it.isNotBlank() }
                                if (!latestBySidecar.containsKey(sid)) {
                                    latestBySidecar[sid] = cid to err
                                }
                            }
                            for (i in decoded.indices) {
                                val ev = latestBySidecar[decoded[i].id] ?: continue
                                val (cid, err) = ev
                                decoded[i] = decoded[i].copy(
                                    lastRunCascadeId = cid ?: decoded[i].lastRunCascadeId,
                                    lastError = err ?: decoded[i].lastError,
                                    needsReview = decoded[i].needsReview || err != null,
                                    lastRunText = if (err != null) "Failed · recently" else decoded[i].lastRunText,
                                )
                            }
                        }
                    }
                    Result.success(decoded)
                } else if (channel == RemoteConnectionChannel.DIRECT_HOST) {
                    Result.success(listLegacyAutomations())
                } else {
                    Result.success(emptyList())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (channel == RemoteConnectionChannel.DIRECT_HOST &&
                    ProtocolCompatibilityEngine.isMethodUnimplementedError(e)
                ) {
                    runCatching { listLegacyAutomations() }
                } else {
                    Result.failure(e)
                }
            }
        }

        val (cloudResult, localOutcomes) = coroutineScope {
            val cloudDeferred = async { fetchDirectCloudTriggers(projectNames, cloudProjectsSnapshot) }
            val localDeferreds = localTargetUuids.map { targetUuid ->
                async { querySingleLocalHost(targetUuid) }
            }
            cloudDeferred.await() to localDeferreds.map { it.await() }
        }

        val (cloudItems, _) = cloudResult
        val localItems = mutableListOf<AutomationItem>()
        var firstLocalErr: Throwable? = null
        for (outcome in localOutcomes) {
            if (outcome.isSuccess) {
                localItems.addAll(outcome.getOrNull().orEmpty())
            } else if (firstLocalErr == null) {
                firstLocalErr = outcome.exceptionOrNull()
            }
        }
        // Never swallow a real local Desktop `GetSidecars` failure into an empty list just because
        // Direct Cloud `ListTriggers` returned 0 cloud triggers (`cloudSucceeded == true`) or
        // a peer host returned 0 sidecars — doing so silently wipes cached local automations.
        // Only client-side known-offline fast-skip (`503 Selected Antigravity Desktop host is offline`)
        // may legitimately resolve to `cloudItems` (which can be empty).
        val isLocalOfflineShortCircuit = firstLocalErr is AntigravityRpcError.HttpError &&
            firstLocalErr.statusCode == 503 &&
            firstLocalErr.body.contains("Selected Antigravity Desktop host is offline", ignoreCase = true)
        if (localItems.isEmpty() && cloudItems.isEmpty() && firstLocalErr != null && !isLocalOfflineShortCircuit) {
            throw firstLocalErr
        }

        val seenKeys = hashSetOf<String>()
        val merged = mutableListOf<AutomationItem>()
        for (item in cloudItems) {
            if (seenKeys.add("cloud:${item.id}")) merged.add(item)
        }
        for (item in localItems) {
            val key = "${item.originInstanceUuid.orEmpty()}:${item.id}"
            if (seenKeys.add(key)) merged.add(item)
        }
        return merged.sortedWith(
            compareBy<AutomationItem> {
                when (it.section) {
                    AutomationSectionKind.SCHEDULED -> 0
                    AutomationSectionKind.ALWAYS_ON -> 1
                    AutomationSectionKind.PAUSED -> 2
                }
            }.thenBy { it.title.lowercase() }
        )
    }

    private suspend fun resolveCloudProjectIdForAutomation(
        projectSlug: String,
        explicitProjectId: String? = null,
    ): String? {
        if (!explicitProjectId.isNullOrBlank()) {
            val match = stateMutex.withLock { cachedCloudProjectsById[explicitProjectId] }
            if (match != null) return match.cloudProjectId ?: match.id
        }
        val cleaned = AntigravityCloudDetector.stripProjectScopePrefix(projectSlug).trim()
        if (cleaned.isEmpty()) return null
        return stateMutex.withLock {
            cachedCloudProjectsById.values.firstOrNull { cp ->
                cp.name.equals(cleaned, ignoreCase = true) ||
                    cp.id.equals(cleaned, ignoreCase = true) ||
                    AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri).equals(cleaned, ignoreCase = true)
            }?.let { it.cloudProjectId ?: it.id }
        }
    }

    @Throws(Throwable::class)
    public suspend fun createAutomation(
        prompt: String,
        projectSlug: String = "ledger-svc",
        instanceUuidOverride: String? = null,
    ): AutomationItem {
        val trimmedTitle = prompt.trim().take(64).ifEmpty { "Scheduled Automation" }
        val sidecarId = V233RpcPayloadCodec.makeSidecarId(trimmedTitle)
        val (cronExpr, humanSchedule) = V233RpcPayloadCodec.inferCronAndScheduleLabel(prompt)

        // Route Cloud-scoped automations (or when no local Mac mini is online) 1-hop direct to OnePlatform `CreateTrigger`.
        if (channel == RemoteConnectionChannel.CLOUD_RELAY && !stateMutex.withLock { directOnePlatformCloudUnsupported }) {
            val matchedCloudProjId = resolveCloudProjectIdForAutomation(projectSlug)
            val hasReachableLocal = selectReachableRelayUuid(instanceUuidOverride, allowCrossHostFailover = true) != null
            val targetsCloud = instanceUuidOverride == DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID ||
                projectSlug.startsWith("cloud:", ignoreCase = true) ||
                projectSlug.equals("Antigravity Cloud", ignoreCase = true) ||
                matchedCloudProjId != null ||
                !hasReachableLocal
            if (targetsCloud) {
                val startMs = currentTimeMillis()
                val reqBytes = DirectOnePlatformCodec.encodeCreateTriggerRequest(
                    displayName = trimmedTitle,
                    prompt = prompt.trim(),
                    cronExpression = cronExpr,
                    projectId = matchedCloudProjId,
                    enabled = true,
                )
                when (
                    val directRes = callDirectOnePlatformUnary(
                        rpcMethod = "CreateTrigger",
                        requestBody = reqBytes,
                        perCallTimeoutMs = 15_000L,
                    )
                ) {
                    is DirectOnePlatformUnaryResult.Ok -> {
                        val cloudProjectsSnapshot = stateMutex.withLock { cachedCloudProjectsById.toMap() }
                        val decoded = DirectOnePlatformCodec.decodeSingleTriggerResponse(
                            data = directRes.payload,
                            cloudProjectsById = cloudProjectsSnapshot,
                        )
                        val created = decoded ?: AutomationItem(
                            id = sidecarId,
                            title = trimmedTitle,
                            projectSlug = matchedCloudProjId?.let { cloudProjectsSnapshot[it]?.name } ?: "Antigravity Cloud",
                            scheduleSummary = "$humanSchedule · Flash",
                            section = AutomationSectionKind.SCHEDULED,
                            nextRunText = humanSchedule,
                            lastRunText = "Cloud · Ready",
                            descriptionText = prompt.trim(),
                            prompt = prompt.trim(),
                            cronExpression = cronExpr,
                            projectId = matchedCloudProjId,
                            allProjects = matchedCloudProjId == null,
                            modelLabel = "Flash",
                            isEnabled = true,
                            isScheduleBuiltin = true,
                            originInstanceUuid = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID,
                        )
                        stateMutex.withLock { cachedDirectCloudTriggerIds.add(created.id) }
                        logStepSyncDiag("CloudTrigger(directCloud) create OK id=${created.id.take(24)} t=${currentTimeMillis() - startMs}ms")
                        return created
                    }
                    else -> Unit
                }
            }
        }

        val relayUuid = instanceUuidOverride?.takeIf { it != DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID }
        val sidecarBody = buildJsonObject {
            put("sidecarId", sidecarId)
            put("action", SidecarManageAction.CREATE.wireValue)
            put(
                "config",
                buildJsonObject {
                    put("builtin", "schedule")
                    put("restartPolicy", "always")
                    put("displayName", trimmedTitle)
                    put("description", "$humanSchedule: $prompt")
                    put(
                        "args",
                        buildJsonArray {
                            add(JsonPrimitive(cronExpr))
                            add(JsonPrimitive("agentapi"))
                            add(JsonPrimitive("new-conversation"))
                            add(JsonPrimitive("--"))
                            add(JsonPrimitive(prompt.trim()))
                        },
                    )
                },
            )
            if (projectSlug.isBlank() || projectSlug.equals("All projects", ignoreCase = true)) {
                put("allProjects", true)
            }
        }

        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val createResp = callUnaryJson("ManageSidecar", sidecarBody, instanceUuidOverride = relayUuid)
            val createdId = (createResp["sidecarId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: (createResp["sidecar_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: sidecarId
            runCatching {
                callUnaryJson(
                    method = "ManageSidecar",
                    body = buildJsonObject {
                        put("sidecarId", createdId)
                        put("action", SidecarManageAction.ENABLE.wireValue)
                    },
                    instanceUuidOverride = relayUuid,
                )
            }
            return V233RpcPayloadCodec.parseCreatedAutomation(
                res = createResp,
                prompt = prompt,
                projectSlug = projectSlug,
                fallbackId = createdId,
                originInstanceUuid = relayUuid ?: currentResolvedInstanceUuid(),
            )
        }

        return try {
            val res = callUnaryJson(
                method = "CreateAutomation",
                body = buildJsonObject {
                    put("prompt", prompt)
                    put("project", projectSlug)
                    put("projectSlug", projectSlug)
                    put("schedule", humanSchedule)
                },
                instanceUuidOverride = relayUuid,
            )
            V233RpcPayloadCodec.parseCreatedAutomation(
                res = res,
                prompt = prompt,
                projectSlug = projectSlug,
                fallbackId = sidecarId,
                originInstanceUuid = relayUuid ?: currentResolvedInstanceUuid(),
            )
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                val createResp = callUnaryJson("ManageSidecar", sidecarBody, instanceUuidOverride = relayUuid)
                V233RpcPayloadCodec.parseCreatedAutomation(
                    res = createResp,
                    prompt = prompt,
                    projectSlug = projectSlug,
                    fallbackId = sidecarId,
                    originInstanceUuid = relayUuid ?: currentResolvedInstanceUuid(),
                )
            } else {
                throw e
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun updateAutomation(
        automationId: String,
        displayName: String,
        prompt: String,
        cronExpression: String = "",
        projectSlug: String = "",
        paused: Boolean? = null,
        modelArg: String? = null,
        instanceUuidOverride: String? = null,
    ) {
        val isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(automationId, instanceUuidOverride) ||
            stateMutex.withLock { automationId in cachedDirectCloudTriggerIds }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY &&
            isCloudTrigger &&
            !stateMutex.withLock { directOnePlatformCloudUnsupported }
        ) {
            val startMs = currentTimeMillis()
            val matchedCloudProjId = if (projectSlug.isNotBlank()) resolveCloudProjectIdForAutomation(projectSlug) else null
            val reqBytes = DirectOnePlatformCodec.encodeUpdateTriggerRequest(
                triggerId = automationId,
                displayName = displayName.takeIf { it.isNotBlank() },
                prompt = prompt.takeIf { it.isNotBlank() },
                cronExpression = cronExpression.takeIf { it.isNotBlank() },
                projectId = matchedCloudProjId,
                paused = paused,
            )
            when (
                val res = callDirectOnePlatformUnary(
                    rpcMethod = "UpdateTrigger",
                    requestBody = reqBytes,
                    perCallTimeoutMs = 12_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    logStepSyncDiag("CloudTrigger(directCloud) update OK id=${automationId.take(24)} t=${currentTimeMillis() - startMs}ms")
                    return
                }
                is DirectOnePlatformUnaryResult.NotFound -> {
                    if (instanceUuidOverride == DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID) {
                        throw AntigravityRpcError.HttpError(404, res.detail)
                    }
                }
                is DirectOnePlatformUnaryResult.Unavailable -> Unit
            }
        }

        val relayUuid = instanceUuidOverride?.takeIf { it != DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID }
        val resolvedCron = cronExpression.ifBlank { V233RpcPayloadCodec.inferCronAndScheduleLabel(prompt).first }
        val normalizedModelArg = modelArg?.trim()?.takeIf { it.isNotEmpty() }
        val sidecarBody = buildJsonObject {
            put("sidecarId", automationId)
            put("action", SidecarManageAction.UPDATE.wireValue)
            put(
                "config",
                buildJsonObject {
                    put("builtin", "schedule")
                    put("restartPolicy", "always")
                    put("displayName", displayName)
                    put("description", prompt)
                    put(
                        "args",
                        buildJsonArray {
                            add(JsonPrimitive(resolvedCron))
                            add(JsonPrimitive("agentapi"))
                            add(JsonPrimitive("new-conversation"))
                            if (normalizedModelArg != null) {
                                add(JsonPrimitive("--model=$normalizedModelArg"))
                            }
                            add(JsonPrimitive("--"))
                            add(JsonPrimitive(prompt.trim()))
                        },
                    )
                },
            )
        }
        callUnaryJson("ManageSidecar", sidecarBody, instanceUuidOverride = relayUuid)
        if (paused != null) {
            setAutomationPaused(automationId = automationId, paused = paused, instanceUuidOverride = relayUuid)
        }
    }

    @Throws(Throwable::class)
    public suspend fun setAutomationPaused(
        automationId: String,
        paused: Boolean,
        instanceUuidOverride: String? = null,
    ) {
        val isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(automationId, instanceUuidOverride) ||
            stateMutex.withLock { automationId in cachedDirectCloudTriggerIds }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY &&
            isCloudTrigger &&
            !stateMutex.withLock { directOnePlatformCloudUnsupported }
        ) {
            val startMs = currentTimeMillis()
            val reqBytes = DirectOnePlatformCodec.encodeUpdateTriggerStateRequest(
                triggerId = automationId,
                paused = paused,
            )
            when (
                val res = callDirectOnePlatformUnary(
                    rpcMethod = "UpdateTrigger",
                    requestBody = reqBytes,
                    perCallTimeoutMs = 10_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    logStepSyncDiag("CloudTrigger(directCloud) state=${if (paused) "paused" else "active"} OK id=${automationId.take(24)} t=${currentTimeMillis() - startMs}ms")
                    return
                }
                is DirectOnePlatformUnaryResult.NotFound -> {
                    if (instanceUuidOverride == DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID) {
                        throw AntigravityRpcError.HttpError(404, res.detail)
                    }
                }
                is DirectOnePlatformUnaryResult.Unavailable -> Unit
            }
        }

        val relayUuid = instanceUuidOverride?.takeIf { it != DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID }
        val action = if (paused) SidecarManageAction.DISABLE else SidecarManageAction.ENABLE
        val sidecarBody = buildJsonObject {
            put("sidecarId", automationId)
            put("action", action.wireValue)
        }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            callUnaryJson("ManageSidecar", sidecarBody, instanceUuidOverride = relayUuid)
            return
        }
        try {
            callUnaryJson(
                method = "SetAutomationPaused",
                body = buildJsonObject {
                    put("automationId", automationId)
                    put("isPaused", paused)
                    put("paused", paused)
                },
                instanceUuidOverride = relayUuid,
            )
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                callUnaryJson("ManageSidecar", sidecarBody, instanceUuidOverride = relayUuid)
            } else {
                throw e
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun triggerAutomationNow(
        automationId: String,
        instanceUuidOverride: String? = null,
    ) {
        val isCloudTrigger = instanceUuidOverride == "cloud:aicode" ||
            stateMutex.withLock { automationId in cachedDirectCloudTriggerIds }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY &&
            isCloudTrigger &&
            !stateMutex.withLock { directOnePlatformCloudUnsupported }
        ) {
            val startMs = currentTimeMillis()
            val reqBytes = ProtobufStepCodec.encodeRunTriggerRequest(triggerId = automationId)
            when (
                val res = callDirectOnePlatformUnary(
                    rpcMethod = "RunTrigger",
                    requestBody = reqBytes,
                    perCallTimeoutMs = 10_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    logStepSyncDiag("CloudTrigger(directCloud) run OK id=${automationId.take(24)} t=${currentTimeMillis() - startMs}ms")
                    return
                }
                is DirectOnePlatformUnaryResult.NotFound -> {
                    if (instanceUuidOverride == "cloud:aicode") {
                        throw AntigravityRpcError.HttpError(404, res.detail)
                    }
                }
                is DirectOnePlatformUnaryResult.Unavailable -> Unit
            }
        }

        val relayUuid = instanceUuidOverride?.takeIf { it != "cloud:aicode" }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            callUnaryJson(
                method = "ManageSidecar",
                body = buildJsonObject {
                    put("sidecarId", automationId)
                    put("action", SidecarManageAction.RUN_NOW.wireValue)
                },
                instanceUuidOverride = relayUuid,
            )
            return
        }
        try {
            callUnaryJson(
                method = "TriggerAutomationNow",
                body = buildJsonObject { put("automationId", automationId) },
                instanceUuidOverride = relayUuid,
            )
        } catch (e: Throwable) {
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                callUnaryJson(
                    method = "ManageSidecar",
                    body = buildJsonObject {
                        put("sidecarId", automationId)
                        put("action", SidecarManageAction.RUN_NOW.wireValue)
                    },
                    instanceUuidOverride = relayUuid,
                )
            } else {
                throw e
            }
        }
    }

    @Throws(Throwable::class)
    public suspend fun deleteAutomation(
        automationId: String,
        instanceUuidOverride: String? = null,
    ) {
        val isCloudTrigger = instanceUuidOverride == "cloud:aicode" ||
            stateMutex.withLock { automationId in cachedDirectCloudTriggerIds }
        if (channel == RemoteConnectionChannel.CLOUD_RELAY &&
            isCloudTrigger &&
            !stateMutex.withLock { directOnePlatformCloudUnsupported }
        ) {
            val startMs = currentTimeMillis()
            val reqBytes = ProtobufStepCodec.encodeDeleteTriggerRequest(triggerId = automationId)
            when (
                val res = callDirectOnePlatformUnary(
                    rpcMethod = "DeleteTrigger",
                    requestBody = reqBytes,
                    perCallTimeoutMs = 10_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    stateMutex.withLock { cachedDirectCloudTriggerIds.remove(automationId) }
                    logStepSyncDiag("CloudTrigger(directCloud) delete OK id=${automationId.take(24)} t=${currentTimeMillis() - startMs}ms")
                    return
                }
                is DirectOnePlatformUnaryResult.NotFound -> {
                    if (instanceUuidOverride == "cloud:aicode") {
                        throw AntigravityRpcError.HttpError(404, res.detail)
                    }
                }
                is DirectOnePlatformUnaryResult.Unavailable -> Unit
            }
        }

        val relayUuid = instanceUuidOverride?.takeIf { it != "cloud:aicode" }
        callUnaryJson(
            method = "ManageSidecar",
            body = buildJsonObject {
                put("sidecarId", automationId)
                put("action", SidecarManageAction.DELETE.wireValue)
            },
            instanceUuidOverride = relayUuid,
        )
    }

    @Throws(Throwable::class)
    public suspend fun restartAutomation(
        automationId: String,
        instanceUuidOverride: String? = null,
    ) {
        val relayUuid = instanceUuidOverride?.takeIf { it != "cloud:aicode" }
        callUnaryJson(
            method = "ManageSidecar",
            body = buildJsonObject {
                put("sidecarId", automationId)
                put("action", SidecarManageAction.RESTART.wireValue)
            },
            instanceUuidOverride = relayUuid,
        )
    }

    /**
     * Queries available Cloud Automation (Remote Trigger) options and offline Google OAuth consent state
     * via 1-hop Direct OnePlatform `JetskiRemoteAgentProxyService/ListTriggerOptions` (falling back to
     * Desktop `LanguageServerService/ListTriggerOptions` when Direct OnePlatform is unavailable).
     *
     * Security: Never logs `oauthAuthorizeUri` (which may carry one-time OAuth `state` parameters).
     */
    @Throws(Throwable::class)
    public suspend fun listCloudTriggerOptions(agentId: String? = null): CloudTriggerAuthState {
        val startMs = currentTimeMillis()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !stateMutex.withLock { directOnePlatformCloudUnsupported || "ListTriggerOptions" in unsupportedDirectOnePlatformMethods }
        ) {
            val reqBytes = DirectOnePlatformCodec.encodeListTriggerOptionsRequest(agentId = agentId)
            when (
                val directRes = callDirectOnePlatformUnary(
                    rpcMethod = "ListTriggerOptions",
                    requestBody = reqBytes,
                    perCallTimeoutMs = 8_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    val decoded = DirectOnePlatformCodec.decodeListTriggerOptionsResponse(directRes.payload)
                    logStepSyncDiag(
                        "CloudTriggerOptions(directCloud) OK options=${decoded.options.size} " +
                            "consentRequired=${decoded.oauthConsentRequired} t=${currentTimeMillis() - startMs}ms"
                    )
                    return decoded
                }
                is DirectOnePlatformUnaryResult.NotFound -> {
                    stateMutex.withLock { unsupportedDirectOnePlatformMethods.add("ListTriggerOptions") }
                }
                is DirectOnePlatformUnaryResult.Unavailable -> Unit
            }
        }

        val canQueryDesktop = channel != RemoteConnectionChannel.CLOUD_RELAY ||
            selectReachableRelayUuid(null, allowCrossHostFailover = true) != null
        if (!canQueryDesktop) {
            return CloudTriggerAuthState()
        }

        val res = try {
            callUnaryJson(
                method = "ListTriggerOptions",
                body = buildJsonObject {
                    put("backend", "BACKEND_TYPE_REMOTE_AICODE")
                    agentId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("agentId", it) }
                },
                perCallTimeoutMs = 8_000L,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is AntigravityRpcError.Unauthorized) throw e
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e) ||
                ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)
            ) {
                return CloudTriggerAuthState()
            }
            throw e
        }
        return decodeTriggerOptionsJson(res)
    }

    /**
     * Renews credentials for active Cloud Automations via 1-hop Direct OnePlatform
     * `JetskiRemoteAgentProxyService/RenewTriggerCredentials` (with Desktop `LanguageServerService` fallback).
     */
    @Throws(Throwable::class)
    public suspend fun renewCloudTriggerCredentials(
        triggerIds: List<String> = emptyList(),
        agentId: String? = null,
    ): CloudTriggerRenewCredentialsResult {
        val startMs = currentTimeMillis()
        if (channel == RemoteConnectionChannel.CLOUD_RELAY &&
            !stateMutex.withLock { directOnePlatformCloudUnsupported || "RenewTriggerCredentials" in unsupportedDirectOnePlatformMethods }
        ) {
            val reqBytes = DirectOnePlatformCodec.encodeRenewTriggerCredentialsRequest(
                triggerIds = triggerIds,
                agentId = agentId,
            )
            when (
                val directRes = callDirectOnePlatformUnary(
                    rpcMethod = "RenewTriggerCredentials",
                    requestBody = reqBytes,
                    perCallTimeoutMs = 15_000L,
                )
            ) {
                is DirectOnePlatformUnaryResult.Ok -> {
                    val decoded = DirectOnePlatformCodec.decodeRenewTriggerCredentialsResponse(directRes.payload)
                    logStepSyncDiag(
                        "CloudTriggerRenew(directCloud) OK renewed=${decoded.renewedCount}/${decoded.triggerCount} " +
                            "t=${currentTimeMillis() - startMs}ms"
                    )
                    return decoded
                }
                is DirectOnePlatformUnaryResult.NotFound -> {
                    throw AntigravityRpcError.HttpError(404, directRes.detail)
                }
                is DirectOnePlatformUnaryResult.Unavailable -> Unit
            }
        }

        val res = callUnaryJson(
            method = "RenewTriggerCredentials",
            body = buildJsonObject {
                put("backend", "BACKEND_TYPE_REMOTE_AICODE")
                if (triggerIds.isNotEmpty()) {
                    put(
                        "triggerIds",
                        buildJsonArray {
                            for (id in triggerIds) {
                                val clean = DirectOnePlatformCodec.stripCloudTriggerPrefix(id).trim()
                                if (clean.isNotEmpty()) add(JsonPrimitive(clean))
                            }
                        },
                    )
                }
                agentId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("agentId", it) }
            },
            perCallTimeoutMs = 15_000L,
        )
        val renewed = ((res["renewedCount"] ?: res["renewed_count"]) as? JsonPrimitive)?.intOrNull ?: 0
        val total = ((res["triggerCount"] ?: res["trigger_count"]) as? JsonPrimitive)?.intOrNull ?: 0
        val refreshReq = ((res["agentCredentialRefreshRequired"] ?: res["agent_credential_refresh_required"]) as? JsonPrimitive)
            ?.booleanOrNull == true
        return CloudTriggerRenewCredentialsResult(
            renewedCount = renewed,
            triggerCount = total,
            agentCredentialRefreshRequired = refreshReq,
        )
    }

    private fun decodeTriggerOptionsJson(obj: JsonObject): CloudTriggerAuthState {
        val rawOptions = (obj["options"] ?: obj["triggerOptions"] ?: obj["trigger_options"]) as? JsonArray
        val options = rawOptions?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (id.isEmpty()) return@mapNotNull null
            val displayName = ((o["displayName"] ?: o["display_name"]) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val description = (o["description"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val catRaw = (o["category"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val category = catRaw.toIntOrNull() ?: if (catRaw.contains("EVENT", ignoreCase = true)) 2 else 1
            val optConsent = ((o["oauthConsentRequired"] ?: o["oauth_consent_required"]) as? JsonPrimitive)?.booleanOrNull == true
            val optUri = ((o["oauthAuthorizeUri"] ?: o["oauth_authorize_uri"]) as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
            CloudTriggerOption(
                id = id,
                displayName = displayName.ifEmpty { id },
                description = description,
                category = category,
                oauthConsentRequired = optConsent,
                oauthAuthorizeUri = if (optConsent) optUri else null,
            )
        }.orEmpty()
        val consent = ((obj["oauthConsentRequired"] ?: obj["oauth_consent_required"]) as? JsonPrimitive)?.booleanOrNull == true
        val uri = ((obj["oauthAuthorizeUri"] ?: obj["oauth_authorize_uri"]) as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        return CloudTriggerAuthState(
            options = options,
            oauthConsentRequired = consent,
            oauthAuthorizeUri = if (consent) uri else null,
        )
    }

    private fun isRawUuidString(raw: String): Boolean {
        val s = raw.trim()
        if (s.length != 36) return false
        for (i in s.indices) {
            val ch = s[i]
            if (i == 8 || i == 13 || i == 18 || i == 23) {
                if (ch != '-') return false
            } else {
                val isHex = ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
                if (!isHex) return false
            }
        }
        return true
    }

    // MARK: - 5-Byte Connect-RPC Server Streaming (`JetboxSubscribeToSummaries`, `StreamCascadeReactiveUpdates`)

    public fun subscribeCascadeReactiveUpdates(
        cascadeId: String,
        instanceUuidOverride: String? = null,
    ): Flow<JsonObject> = subscribeEnvelopeStream(
        method = "StreamCascadeReactiveUpdates",
        body = buildJsonObject {
            put("cascadeId", cascadeId)
            put("protocolVersion", 1)
        },
        instanceUuidOverride = instanceUuidOverride,
    )

    private fun extractConnectEndStreamError(frameBytes: ByteArray): AntigravityRpcError? {
        if (frameBytes.isEmpty()) return null
        val text = frameBytes.decodeToString().trim()
        if (text.isEmpty()) return null

        // 1. Connect-RPC JSON EndStream / direct error object (`{"error":{"code":...}}` or `{"code":...,"message":...}`)
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        if (obj != null) {
            val errObj = obj["error"] as? JsonObject
            val rawCode = ((errObj?.get("code") ?: obj["code"]) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val rawMessage = ((errObj?.get("message") ?: obj["message"]) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (rawCode.isEmpty() && rawMessage.isEmpty()) return null
            val combined = listOf(rawCode, rawMessage).filter { it.isNotEmpty() }.joinToString(": ")
            val lowerCode = rawCode.lowercase()
            return when {
                lowerCode == "unauthenticated" || lowerCode == "permission_denied" ->
                    AntigravityRpcError.Unauthorized(combined)
                lowerCode == "unimplemented" ||
                    ProtocolCompatibilityEngine.isMethodUnimplementedResponse(400, combined) ->
                    AntigravityRpcError.HttpError(501, combined)
                lowerCode == "not_found" ->
                    AntigravityRpcError.HttpError(404, combined)
                lowerCode == "deadline_exceeded" ->
                    AntigravityRpcError.HttpError(504, combined)
                lowerCode == "unavailable" ->
                    AntigravityRpcError.HttpError(503, combined)
                lowerCode == "resource_exhausted" ->
                    AntigravityRpcError.HttpError(429, combined)
                lowerCode == "internal" || lowerCode == "data_loss" ->
                    AntigravityRpcError.HttpError(500, combined)
                else ->
                    AntigravityRpcError.HttpError(400, combined)
            }
        }

        // 2. gRPC-Web 0x80 trailer frame (`grpc-status: <N>\r\ngrpc-message: <msg>`)
        var grpcStatus: Int? = null
        var grpcMessage: String? = null
        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val key = line.substring(0, colonIdx).trim().lowercase()
            val value = line.substring(colonIdx + 1).trim()
            when (key) {
                "grpc-status" -> value.toIntOrNull()?.let { grpcStatus = it }
                "grpc-message" -> if (value.isNotEmpty()) grpcMessage = percentDecodeGrpcMessage(value)
            }
        }
        val statusCode = grpcStatus
        if (statusCode != null && statusCode != 0) {
            return mapGrpcStatusCodeToError(statusCode, grpcMessage ?: "gRPC status $statusCode")
        }
        return null
    }

    private fun isLikelyDirectConnectErrorObject(obj: JsonObject): Boolean {
        val dataKeys = listOf(
            "update", "agentStateUpdate", "agent_state_update", "stateUpdate", "state_update",
            "mainTrajectoryUpdate", "main_trajectory_update", "stepsUpdate", "steps_update",
            "steps", "summaryUpdates", "summary_updates", "updates", "diff", "project",
            "projects", "trajectories", "trajectory",
        )
        if (dataKeys.any { obj.containsKey(it) }) return false
        return (obj["error"] is JsonObject) || (obj["code"] is JsonPrimitive)
    }

    public fun subscribeEnvelopeStream(
        method: String,
        body: JsonObject = JsonObject(emptyMap()),
        instanceUuidOverride: String? = null,
        allowCrossHostFailover: Boolean = false,
    ): Flow<JsonObject> = flow {
        val innerPayload = ConnectEnvelope.encode(body.toString().encodeToByteArray())
        if (channel == RemoteConnectionChannel.CLOUD_RELAY) {
            val isCloudStream = allowCrossHostFailover ||
                (body["backend"] as? JsonPrimitive)?.contentOrNull == "BACKEND_TYPE_REMOTE_AICODE" ||
                (body["backendType"] as? JsonPrimitive)?.contentOrNull == "BACKEND_TYPE_REMOTE_AICODE"
            if (instanceUuidOverride == null && currentResolvedInstanceUuid() == null) {
                resolveCloudRelayInstance(
                    preferredIdentifier = null,
                    allowCrossHostFallback = isCloudStream,
                )
            }
            val targetUuid = selectReachableRelayUuid(instanceUuidOverride, allowCrossHostFailover = isCloudStream)
                ?.takeIf { it.isNotEmpty() }
                ?: throw AntigravityRpcError.HttpError(503, "Selected Antigravity Desktop host is offline")
            val uniqueTag = "$method-${randomUuidV4().take(8)}"
            val url = "$relayOrigin${SapisidHashGenerator.API_SERVICE_PREFIX}/StreamProxyCommand?\$unique=$uniqueTag"
            var activeApiKey = ensureRelayWebApiKey()
            val activeAuth = currentAuthUser()
            val reqBytes = CloudRelayJspbCodec.encodeProxyCommandRequest(
                targetInstanceUuid = targetUuid,
                rpcPath = "$SERVICE_PREFIX/$method",
                payload = innerPayload,
                contentType = "application/connect+json",
                isStreaming = true,
            )

            val streamClient = if (method == "StreamAgentStateUpdates") interactiveStreamHttpClient else streamingHttpClient
            val cidTag = ((body["conversationId"] as? JsonPrimitive)?.contentOrNull ?: "-").take(16)

            suspend fun executeCloudStreamOnce(
                apiKey: String?,
                allowKeyRefreshRetry: Boolean,
                allowSilentRenewalRetry: Boolean,
            ): Pair<Boolean, Boolean> {
                val traceStream = method == "StreamAgentStateUpdates"
                val streamStartMs = currentTimeMillis()
                val headers = SapisidHashGenerator.buildApiServiceHeaders(
                    cookieHeader = currentSessionCookieHeader().orEmpty(),
                    origin = relayOrigin,
                    authUser = activeAuth,
                    apiKey = apiKey,
                    isStreaming = true,
                    timestampSeconds = currentTimeMillis() / 1000L,
                )
                var retryWithRefreshedKey = false
                var retryWithRenewedSession = false
                try {
                    streamClient.preparePost(url) {
                        for ((k, v) in headers) {
                            if (!k.equals("Content-Type", ignoreCase = true)) header(k, v)
                        }
                        setBody(ByteArrayContent(reqBytes, ContentType.parse("application/json+protobuf")))
                    }.execute { response ->
                        recordResponseSetCookies(relayOrigin, response)
                        val code = response.status.value
                        val respHeaders = response.flattenHeaders()
                        val headerBase64 = respHeaders.any { (k, v) ->
                            (k.equals("x-goog-safety-encoding", ignoreCase = true) ||
                                k.equals("content-transfer-encoding", ignoreCase = true)) &&
                                v.contains("base64", ignoreCase = true)
                        }
                        if (traceStream) {
                            val ct = respHeaders.entries.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value ?: "?"
                            logStepSyncDiag(
                                "StepSync StreamProxy open cid=$cidTag method=$method target=${targetUuid.take(8)} http=$code ct=$ct b64Hdr=$headerBase64 t=${currentTimeMillis() - streamStartMs}ms"
                            )
                        }
                        if (allowKeyRefreshRetry && (code == 400 || code == 403)) {
                            val errBytes = runCatching { response.bodyAsBytes() }.getOrDefault(ByteArray(0))
                            val errText = unwrapErrorBodyText(errBytes, respHeaders)
                            if (SapisidHashGenerator.isInvalidApiKeyError(code, errText)) {
                                val refreshedKey = ensureRelayWebApiKey(forceRefresh = true, rejectedKey = apiKey)
                                if (!refreshedKey.isNullOrEmpty() && refreshedKey != apiKey) {
                                    activeApiKey = refreshedKey
                                    retryWithRefreshedKey = true
                                    return@execute
                                }
                            }
                            if (code == 403) {
                                if (allowSilentRenewalRetry &&
                                    attemptSilentSessionRenewal(reason = "http-403-StreamProxyCommand/$method")
                                ) {
                                    activeApiKey = stateMutex.withLock { currentRelayApiKey } ?: activeApiKey
                                    retryWithRenewedSession = true
                                    return@execute
                                }
                                throw AntigravityRpcError.Unauthorized(
                                    buildUnauthorizedDiagnostic(
                                        operation = "StreamProxyCommand/$method",
                                        statusCode = code,
                                        responseHeaders = respHeaders,
                                        rawBytes = errBytes,
                                        apiKey = apiKey,
                                        authUser = activeAuth,
                                    )
                                )
                            }
                            throw AntigravityRpcError.HttpError(
                                code,
                                errText.ifBlank { "StreamProxyCommand HTTP $code" },
                            )
                        }
                        if (code == 401 || code == 403) {
                            if (allowSilentRenewalRetry &&
                                attemptSilentSessionRenewal(reason = "http-$code-StreamProxyCommand/$method")
                            ) {
                                activeApiKey = stateMutex.withLock { currentRelayApiKey } ?: activeApiKey
                                retryWithRenewedSession = true
                                return@execute
                            }
                            val errBytes = runCatching { response.bodyAsBytes() }.getOrDefault(ByteArray(0))
                            throw AntigravityRpcError.Unauthorized(
                                buildUnauthorizedDiagnostic(
                                    operation = "StreamProxyCommand/$method",
                                    statusCode = code,
                                    responseHeaders = respHeaders,
                                    rawBytes = errBytes,
                                    apiKey = apiKey,
                                    authUser = activeAuth,
                                )
                            )
                        }
                        if (code !in 200..299) {
                            val errBytes = runCatching { response.bodyAsBytes() }.getOrDefault(ByteArray(0))
                            val errText = unwrapErrorBodyText(errBytes, respHeaders)
                            throw AntigravityRpcError.HttpError(
                                code,
                                errText.ifBlank { "StreamProxyCommand HTTP $code" },
                            )
                        }
                        val jspbParser = CloudRelayJspbStreamParser()
                        val connectParser = ConnectStreamParser()
                        val b64Decoder = StreamingBase64Decoder()
                        // 0 = auto-detect outer base64 vs raw UTF-8 JSPB, 1 = raw, 2 = base64
                        var outerMode = if (headerBase64) 2 else 0
                        val sniffBuffer = ArrayList<Byte>(4)
                        var yieldedAny = false
                        var done = false
                        var totalBytesRead = 0L
                        var totalJspbChunks = 0
                        var totalEmittedFrames = 0
                        var droppedFrames = 0
                        var firstChunkLen = 0
                        var firstChunkHex = "-"
                        var firstFrameKeys: String? = null
                        var terminalDiag: String? = null

                        suspend fun processDecodedBytes(decodedSlice: ByteArray) {
                            if (decodedSlice.isEmpty() || done) return
                            val innerChunks = jspbParser.feed(decodedSlice)
                            for (rawChunk in innerChunks) {
                                totalJspbChunks += 1
                                val chunkData = CloudRelayJspbCodec.decompressPayloadIfNeeded(rawChunk)
                                if (totalJspbChunks == 1) {
                                    firstChunkLen = chunkData.size
                                    firstChunkHex = chunkData.take(8).joinToString("") { b ->
                                        val v = b.toInt() and 0xFF
                                        val hi = "0123456789abcdef"[v ushr 4]
                                        val lo = "0123456789abcdef"[v and 0x0F]
                                        "$hi$lo"
                                    }
                                }
                                if (!connectParser.hasBufferedBytes &&
                                    chunkData.isNotEmpty() &&
                                    (chunkData[0].toInt() and 0xFF) == '{'.code
                                ) {
                                    val directObj = runCatching {
                                        json.parseToJsonElement(chunkData.decodeToString()) as? JsonObject
                                    }.getOrNull()
                                    if (directObj != null) {
                                        if (isLikelyDirectConnectErrorObject(directObj)) {
                                            extractConnectEndStreamError(chunkData)?.let {
                                                terminalDiag = it.message?.take(120)
                                                throw it
                                            }
                                        }
                                        if (firstFrameKeys == null) {
                                            firstFrameKeys = directObj.keys.take(6).joinToString(",")
                                        }
                                        yieldedAny = true
                                        totalEmittedFrames += 1
                                        markRelayInstanceVerified(targetUuid)
                                        emit(directObj)
                                        continue
                                    }
                                }
                                val frames = connectParser.feed(chunkData)
                                for (frame in frames) {
                                    val frameBytes = if (frame.isCompressed) {
                                        CloudRelayJspbCodec.decompressPayloadIfNeeded(frame.payload)
                                    } else {
                                        frame.payload
                                    }
                                    if (frame.isEndStream) {
                                        extractConnectEndStreamError(frameBytes)?.let {
                                            terminalDiag = it.message?.take(120)
                                            throw it
                                        }
                                        done = true
                                        break
                                    }
                                    val obj = runCatching {
                                        json.parseToJsonElement(frameBytes.decodeToString()) as? JsonObject
                                    }.getOrNull()
                                    if (obj != null) {
                                        if (firstFrameKeys == null) {
                                            firstFrameKeys = obj.keys.take(6).joinToString(",")
                                        }
                                        yieldedAny = true
                                        totalEmittedFrames += 1
                                        markRelayInstanceVerified(targetUuid)
                                        emit(obj)
                                    } else {
                                        droppedFrames += 1
                                    }
                                }
                                if (done) break
                            }
                        }

                        try {
                            val channelReader = response.bodyAsChannel()
                            val buf = ByteArray(32768)
                            while (!done) {
                                val read = channelReader.readAvailable(buf, 0, buf.size)
                                if (read < 0) break
                                if (read == 0) continue
                                totalBytesRead += read
                                when (outerMode) {
                                    1 -> processDecodedBytes(buf.copyOf(read))
                                    2 -> processDecodedBytes(b64Decoder.feed(buf.copyOf(read)))
                                    else -> {
                                        var idx = 0
                                        while (idx < read && outerMode == 0 && !done) {
                                            val b = buf[idx]
                                            val c = b.toInt() and 0xFF
                                            if (sniffBuffer.isEmpty() &&
                                                (c == ' '.code || c == '\t'.code || c == '\r'.code || c == '\n'.code)
                                            ) {
                                                idx += 1
                                                continue
                                            }
                                            if (sniffBuffer.isEmpty() &&
                                                (c == '['.code || c == '{'.code || c == ')'.code || c == '('.code || c in '0'.code..'9'.code)
                                            ) {
                                                outerMode = 1
                                                processDecodedBytes(buf.copyOfRange(idx, read))
                                                idx = read
                                                break
                                            }
                                            sniffBuffer.add(b)
                                            idx += 1
                                            if (sniffBuffer.size == 4) {
                                                val candidateStr = sniffBuffer.toByteArray().decodeToString()
                                                val decodedPrefix = CloudRelayJspbCodec.decodeBase64Flexible(candidateStr)
                                                val firstDecoded = decodedPrefix?.firstOrNull()?.toInt()?.and(0xFF)
                                                if (decodedPrefix != null &&
                                                    (firstDecoded == ')'.code || firstDecoded == '['.code ||
                                                        firstDecoded == '{'.code || firstDecoded == ' '.code ||
                                                        firstDecoded == '\n'.code)
                                                ) {
                                                    outerMode = 2
                                                    processDecodedBytes(decodedPrefix)
                                                    if (idx < read && !done) {
                                                        processDecodedBytes(b64Decoder.feed(buf.copyOfRange(idx, read)))
                                                    }
                                                } else {
                                                    outerMode = 1
                                                    processDecodedBytes(sniffBuffer.toByteArray())
                                                    if (idx < read && !done) {
                                                        processDecodedBytes(buf.copyOfRange(idx, read))
                                                    }
                                                }
                                                sniffBuffer.clear()
                                                idx = read
                                            }
                                        }
                                    }
                                }
                            }

                            if (!done) {
                                if (outerMode == 2) {
                                    processDecodedBytes(b64Decoder.flush())
                                } else if (sniffBuffer.isNotEmpty()) {
                                    processDecodedBytes(sniffBuffer.toByteArray())
                                    sniffBuffer.clear()
                                }
                            }

                            if (!yieldedAny && !done) {
                                jspbParser.lastInnerHeaderError()?.let {
                                    terminalDiag = it.message?.take(120)
                                    throw it
                                }
                                jspbParser.lastErrorTrailer?.let { boqErr ->
                                    terminalDiag = boqErr.take(120)
                                    throw AntigravityRpcError.HttpError(502, boqErr)
                                }
                            }
                        } finally {
                            if (traceStream) {
                                val innerErr = jspbParser.lastInnerHeaderError()?.message?.take(80)
                                val boqErr = jspbParser.lastErrorTrailer?.take(80)
                                logStepSyncDiag(
                                    "StepSync StreamProxy end cid=$cidTag method=$method target=${targetUuid.take(8)} mode=$outerMode bytes=$totalBytesRead chunks=$totalJspbChunks c1Len=$firstChunkLen c1Hex=$firstChunkHex buf=${connectParser.bufferedByteCount} frames=$totalEmittedFrames drop=$droppedFrames keys=${firstFrameKeys ?: "-"} err=${terminalDiag ?: innerErr ?: boqErr ?: "none"} t=${currentTimeMillis() - streamStartMs}ms"
                                )
                            }
                        }
                    }
                } catch (e: Throwable) {
                    if (e !is CancellationException && ProtocolCompatibilityEngine.isInstanceNotRegisteredError(e)) {
                        markRelayInstanceDead(targetUuid, reasonIsUnregistered = true)
                    }
                    if (traceStream) {
                        logStepSyncDiag(
                            "StepSync StreamProxy throw cid=$cidTag method=$method target=${targetUuid.take(8)} err=${(e.message ?: e::class.simpleName ?: "error").take(120)} t=${currentTimeMillis() - streamStartMs}ms"
                        )
                    }
                    throw e
                }
                return retryWithRefreshedKey to retryWithRenewedSession
            }

            val (needsKeyRetry, needsRenewalRetry) = executeCloudStreamOnce(
                apiKey = activeApiKey,
                allowKeyRefreshRetry = true,
                allowSilentRenewalRetry = true,
            )
            if (needsKeyRetry || needsRenewalRetry) {
                executeCloudStreamOnce(
                    apiKey = activeApiKey,
                    allowKeyRefreshRetry = false,
                    allowSilentRenewalRetry = needsKeyRetry && !needsRenewalRetry,
                )
            }
        } else {
            val url = "$endpointBaseUrl$SERVICE_PREFIX/$method"
            val directStreamClient = if (method == "StreamAgentStateUpdates") interactiveStreamHttpClient else streamingHttpClient
            directStreamClient.preparePost(url) {
                header("Connect-Protocol-Version", "1")
                header("Connect-Accept-Encoding", "gzip")
                csrfToken?.takeIf { it.isNotEmpty() }?.let { header("x-codeium-csrf-token", it) }
                sessionCookie?.takeIf { it.isNotEmpty() }?.let { header("Cookie", it) }
                setBody(ByteArrayContent(innerPayload, ContentType.parse("application/connect+json")))
            }.execute { response ->
                val code = response.status.value
                if (code == 401 || code == 403) throw AntigravityRpcError.Unauthorized("HTTP $code [Stream/$method]")
                if (code !in 200..299) {
                    val errText = runCatching { response.bodyAsBytes().decodeToString() }.getOrDefault("")
                    throw AntigravityRpcError.HttpError(code, errText.ifBlank { "Stream HTTP $code" })
                }
                val connectParser = ConnectStreamParser()
                val channelReader = response.bodyAsChannel()
                val buf = ByteArray(32768)

                var done = false
                while (!done) {
                    val read = channelReader.readAvailable(buf, 0, buf.size)
                    if (read < 0) break
                    if (read == 0) continue
                    val frames = connectParser.feed(buf.copyOf(read))
                    for (frame in frames) {
                        val frameBytes = if (frame.isCompressed) {
                            CloudRelayJspbCodec.decompressPayloadIfNeeded(frame.payload)
                        } else {
                            frame.payload
                        }
                        if (frame.isEndStream) {
                            extractConnectEndStreamError(frameBytes)?.let { throw it }
                            done = true
                            break
                        }
                        val obj = runCatching {
                            json.parseToJsonElement(frameBytes.decodeToString()) as? JsonObject
                        }.getOrNull()
                        if (obj != null) emit(obj)
                    }
                }
            }
        }
    }

    /**
     * Searches files in the active Desktop workspace via `SearchWorkspaceFiles`, falling back
     * transparently to upstream `LanguageServerService/ReadDir` (with bounded 2-level BFS + 60s cache)
     * when the paired Desktop host does not implement `SearchWorkspaceFiles` (including Google Cloud
     * Relay's Boq HTTP 500 `[2,"Unknown Error."]` wrapper).
     */
    @Throws(Throwable::class)
    public suspend fun searchWorkspaceFiles(
        query: String,
        workspaceUri: String? = null,
        limit: Int = 20,
        instanceUuidOverride: String? = null,
    ): dev.antigravity.shared.model.WorkspaceFileSearchResult {
        val cleanedWorkspace = workspaceUri?.trim().orEmpty()
        if (cleanedWorkspace.startsWith("cloud://")) {
            return dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
        }
        val clampedLimit = limit.coerceIn(1, 50)
        val hostKey = stateMutex.withLock { hostCapabilityKey(instanceUuidOverride) }
        val currentProfile = capabilityProfile(hostKey = hostKey)
        if (currentProfile.isMethodKnownUnsupported("SearchFiles") &&
            currentProfile.isMethodKnownUnsupported("SearchWorkspaceFiles")
        ) {
            searchWorkspaceFilesViaReadDir(
                query = query,
                workspaceUri = cleanedWorkspace,
                limit = clampedLimit,
                hostKey = hostKey,
                instanceUuidOverride = instanceUuidOverride,
            )?.let { fallbackItems ->
                return dev.antigravity.shared.model.WorkspaceFileSearchResult(files = fallbackItems)
            }
            return dev.antigravity.shared.model.WorkspaceFileSearchResult(
                files = emptyList(),
                isHostUnsupported = true,
                unsupportedMessage = currentProfile.userFacingUnsupportedMessage(HostCapability.WORKSPACE_FILE_SEARCH),
            )
        }
        val searchFilesBody = buildJsonObject {
            put("query", query.trim())
            if (cleanedWorkspace.isNotEmpty()) {
                put("workspaceUri", cleanedWorkspace)
            }
            put("maxResults", clampedLimit)
            put("includeDirectories", true)
        }
        val legacyBody = buildJsonObject {
            put("query", query.trim())
            if (cleanedWorkspace.isNotEmpty()) {
                put("workspaceUri", cleanedWorkspace)
            }
            put("limit", clampedLimit)
        }
        return try {
            val res = if (currentProfile.isMethodKnownUnsupported("SearchFiles")) {
                callUnaryJson(
                    method = "SearchWorkspaceFiles",
                    body = legacyBody,
                    instanceUuidOverride = instanceUuidOverride,
                    perCallTimeoutMs = 4_000L,
                )
            } else {
                try {
                    callUnaryJson(
                        method = "SearchFiles",
                        body = searchFilesBody,
                        instanceUuidOverride = instanceUuidOverride,
                        perCallTimeoutMs = 4_000L,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val searchFilesUnsupported = ProtocolCompatibilityEngine.isMethodUnimplementedError(e) ||
                        (channel == RemoteConnectionChannel.CLOUD_RELAY &&
                            ProtocolCompatibilityEngine.isRelayUnknownMethodFallbackError(e))
                    if (!searchFilesUnsupported) throw e
                    mutateCapabilityProfile(instanceUuidOverride) { it.recordMethodUnsupported("SearchFiles") }
                    callUnaryJson(
                        method = "SearchWorkspaceFiles",
                        body = legacyBody,
                        instanceUuidOverride = instanceUuidOverride,
                        perCallTimeoutMs = 4_000L,
                    )
                }
            }
            val items = V233RpcPayloadCodec.parseSearchWorkspaceFilesResponse(
                resp = res,
                workspaceUri = cleanedWorkspace,
            )
            dev.antigravity.shared.model.WorkspaceFileSearchResult(files = items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val isUnsupported = ProtocolCompatibilityEngine.isMethodUnimplementedError(e) ||
                (channel == RemoteConnectionChannel.CLOUD_RELAY &&
                    ProtocolCompatibilityEngine.isRelayUnknownMethodFallbackError(e))
            if (isUnsupported) {
                mutateCapabilityProfile(instanceUuidOverride) {
                    it.recordMethodUnsupported("SearchFiles")
                        .recordMethodUnsupported("SearchWorkspaceFiles")
                }
                searchWorkspaceFilesViaReadDir(
                    query = query,
                    workspaceUri = cleanedWorkspace,
                    limit = clampedLimit,
                    hostKey = hostKey,
                    instanceUuidOverride = instanceUuidOverride,
                )?.let { fallbackItems ->
                    return dev.antigravity.shared.model.WorkspaceFileSearchResult(files = fallbackItems)
                }
                val updatedProfile = capabilityProfile(hostKey = hostKey)
                dev.antigravity.shared.model.WorkspaceFileSearchResult(
                    files = emptyList(),
                    isHostUnsupported = true,
                    unsupportedMessage = updatedProfile.userFacingUnsupportedMessage(HostCapability.WORKSPACE_FILE_SEARCH),
                )
            } else {
                dev.antigravity.shared.model.WorkspaceFileSearchResult(
                    files = emptyList(),
                    errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e),
                )
            }
        }
    }

    /**
     * Bounded `LanguageServerService/ReadDir` fallback (root + up to 6 non-ignored top-level
     * subdirectories, cached 60s per host + workspace) so `@` Mention Context works on official
     * Antigravity Desktop over Cloud Relay without Companion Bridge's `SearchWorkspaceFiles` polyfill.
     * Returns `null` when `ReadDir` is unavailable or does not return an `entries` array.
     */
    private suspend fun searchWorkspaceFilesViaReadDir(
        query: String,
        workspaceUri: String,
        limit: Int,
        hostKey: String,
        instanceUuidOverride: String?,
    ): List<dev.antigravity.shared.model.WorkspaceFileSearchItem>? {
        val cleanedWs = workspaceUri.trim()
        if (cleanedWs.isEmpty() || cleanedWs.startsWith("cloud://")) return null
        val profile = capabilityProfile(hostKey = hostKey)
        if (profile.isMethodKnownUnsupported("ReadDir")) return null

        val workspacePath = RemoteFolderPathUtils.fileUriToPath(cleanedWs).trimEnd('/')
        if (workspacePath.isEmpty()) return null
        val cacheKey = "$hostKey|${workspacePath.lowercase()}"
        val nowMs = currentTimeMillis()
        val cachedItems = stateMutex.withLock {
            readDirWorkspaceFileCache[cacheKey]?.takeIf { nowMs - it.fetchedAtMs < 60_000L }?.items
        }
        val allItems: List<dev.antigravity.shared.model.WorkspaceFileSearchItem> = if (cachedItems != null) {
            cachedItems
        } else {
            val rootEntries = fetchReadDirMentionEntries(
                dirPath = workspacePath,
                workspaceRootPath = workspacePath,
                instanceUuidOverride = instanceUuidOverride,
            ) ?: return null
            val collected = linkedMapOf<String, dev.antigravity.shared.model.WorkspaceFileSearchItem>()
            for (item in rootEntries) {
                val key = item.path.lowercase()
                if (!collected.containsKey(key)) collected[key] = item
            }
            val subdirs = rootEntries.filter { item ->
                item.isDirectory &&
                    !item.displayName.startsWith(".") &&
                    item.displayName.trimEnd('/').lowercase() !in READ_DIR_IGNORED_DIRS
            }.take(6)
            if (subdirs.isNotEmpty() && collected.size < 250) {
                val childBatches = coroutineScope {
                    subdirs.map { dir ->
                        async {
                            runCatching {
                                fetchReadDirMentionEntries(
                                    dirPath = RemoteFolderPathUtils.fileUriToPath(dir.uri).trimEnd('/'),
                                    workspaceRootPath = workspacePath,
                                    instanceUuidOverride = instanceUuidOverride,
                                )
                            }.getOrNull().orEmpty()
                        }
                    }.awaitAll()
                }
                for (batch in childBatches) {
                    for (item in batch) {
                        if (collected.size >= 250) break
                        val key = item.path.lowercase()
                        if (!collected.containsKey(key)) collected[key] = item
                    }
                }
            }
            val built = collected.values.toList()
            stateMutex.withLock {
                if (readDirWorkspaceFileCache.size >= 24) {
                    readDirWorkspaceFileCache.keys.firstOrNull()?.let { readDirWorkspaceFileCache.remove(it) }
                }
                readDirWorkspaceFileCache[cacheKey] = ReadDirWorkspaceFileCacheEntry(built, currentTimeMillis())
            }
            built
        }

        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            return allItems.take(limit)
        }
        return allItems.mapNotNull { item ->
            val rank = dev.antigravity.shared.model.MentionContextEngine.matchRank(
                queryLower = q,
                title = item.displayName,
                subtitle = item.path,
            ) ?: return@mapNotNull null
            rank to item
        }.sortedWith(
            compareBy<Pair<Int, dev.antigravity.shared.model.WorkspaceFileSearchItem>> { it.first }
                .thenBy { it.second.path.length }
                .thenBy { it.second.path.lowercase() },
        ).take(limit).map { it.second }
    }

    private suspend fun fetchReadDirMentionEntries(
        dirPath: String,
        workspaceRootPath: String,
        instanceUuidOverride: String?,
    ): List<dev.antigravity.shared.model.WorkspaceFileSearchItem>? {
        val targetUuid = instanceUuidOverride?.trim()?.takeIf { it.isNotEmpty() }
        val requestUri = RemoteFolderPathUtils.pathToFileUri(dirPath)
        val res = try {
            callUnaryJson(
                method = "ReadDir",
                body = buildJsonObject {
                    put("uri", requestUri)
                    put("userInitiated", true)
                },
                instanceUuidOverride = targetUuid,
                perCallTimeoutMs = 4_000L,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        val entries = res["entries"] as? JsonArray ?: return null
        val rootPrefix = "$workspaceRootPath/"
        return entries.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val entryUri = (obj["uri"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (entryUri.isEmpty()) return@mapNotNull null
            val entryPath = RemoteFolderPathUtils.fileUriToPath(entryUri).trimEnd('/')
            val entryName = RemoteFolderPathUtils.basename(entryUri)
            if (entryName.isEmpty() || entryName == "." || entryName == ".." || entryPath == dirPath) {
                return@mapNotNull null
            }
            val isDir = isDirectoryFileType(obj["fileType"] ?: obj["file_type"])
            if (isDir && entryName.lowercase() in READ_DIR_IGNORED_DIRS) {
                return@mapNotNull null
            }
            val relBase = if (entryPath.startsWith(rootPrefix)) {
                entryPath.removePrefix(rootPrefix)
            } else {
                entryName
            }
            val relPath = if (isDir) "$relBase/" else relBase
            val displayName = if (isDir) "$entryName/" else entryName
            dev.antigravity.shared.model.WorkspaceFileSearchItem(
                path = relPath,
                displayName = displayName,
                uri = entryUri,
                isDirectory = isDir,
                isRecent = false,
            )
        }.sortedWith(
            compareBy<dev.antigravity.shared.model.WorkspaceFileSearchItem> { it.displayName.startsWith(".") }
                .thenBy { !it.isDirectory }
                .thenBy { it.displayName.lowercase() },
        )
    }

    private val READ_DIR_IGNORED_DIRS: Set<String> = setOf(
        ".git",
        "node_modules",
        ".build",
        ".gradle",
        "build",
        "deriveddata",
        ".venv",
        "__pycache__",
        "pods",
        "dist",
        "target",
        ".idea",
        ".swiftpm",
        ".next",
        ".nuxt",
        "out",
        "vendor",
        ".cache",
    )

    public fun close() {
        if (ownsHttpClients) {
            runCatching { httpClient.close() }
            runCatching { streamingHttpClient.close() }
            if (interactiveStreamHttpClient !== httpClient && interactiveStreamHttpClient !== streamingHttpClient) {
                runCatching { interactiveStreamHttpClient.close() }
            }
            for (retired in retiredUnaryHttpClients) {
                runCatching { retired.close() }
            }
            retiredUnaryHttpClients.clear()
            for (retired in retiredStreamingHttpClients) {
                runCatching { retired.close() }
            }
            retiredStreamingHttpClients.clear()
        }
    }

    private fun HttpResponse.flattenHeaders(): Map<String, String> {
        val map = linkedMapOf<String, String>()
        headers.forEach { name, values ->
            map[name.lowercase()] = values.joinToString(", ")
        }
        return map
    }

    private fun extractHostFromUrl(rawUrl: String): String {
        val afterScheme = rawUrl.substringAfter("://", rawUrl)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return if (authority.startsWith("[")) {
            authority.substringBefore(']') + "]"
        } else {
            authority.substringBefore(':')
        }
    }
}
