import Foundation

/// Adaptive trajectory step sync (local-default binary Protobuf + targeted JSON repair + runtime JSON ceiling learning) and conversation lifecycle RPCs.
extension AntigravityRPCClient {
    internal static func isRemoteCloudCascade(cascadeId: String, isCloud: Bool) -> Bool {
        isCloud || AntigravityCloudDetector.isCloudWorkspaceURI("", cascadeId: cascadeId)
    }

    internal func orderedCloudBackendFields(
        for method: String,
        targetUuid: String?
    ) -> [CloudTrajectoryBackendField] {
        let hostKey = capabilityHostKey(for: targetUuid)
        let preferred = preferredCloudBackendFieldByHostAndMethod["\(hostKey)|\(method)"]
        let stripped = capabilityProfilesByHost[hostKey]?.strippedFieldsByMethod[method] ?? []
        let base: [CloudTrajectoryBackendField] = [.backend, .backendType, .none]
        let ordered: [CloudTrajectoryBackendField] = {
            if let preferred {
                return [preferred] + base.filter { $0 != preferred }
            }
            return base
        }()
        let filtered = ordered.filter { field in
            guard let key = field.jsonKey else { return true }
            return !stripped.contains(key)
        }
        return filtered.isEmpty ? [.none] : filtered
    }

    internal func recordPreferredCloudBackendField(
        _ field: CloudTrajectoryBackendField,
        for method: String,
        targetUuid: String?
    ) {
        let hostKey = capabilityHostKey(for: targetUuid)
        preferredCloudBackendFieldByHostAndMethod["\(hostKey)|\(method)"] = field
    }

    /// Returns a previously verified Cloud backend routing field (`backend` or `backendType`) for
    /// `SendUserCascadeMessage` on the target host — reusing either a prior `SendUserCascadeMessage`
    /// negotiation or the `StartCascade` field that just minted the Cloud conversation on that host.
    internal func preferredLearnedCloudSendField(targetUuid: String?) -> CloudTrajectoryBackendField? {
        let hostKey = capabilityHostKey(for: targetUuid)
        let stripped = capabilityProfilesByHost[hostKey]?.strippedFieldsByMethod["SendUserCascadeMessage"] ?? []
        let candidate = preferredCloudBackendFieldByHostAndMethod["\(hostKey)|SendUserCascadeMessage"]
            ?? preferredCloudBackendFieldByHostAndMethod["\(hostKey)|StartCascade"]
        guard let candidate, let key = candidate.jsonKey, !stripped.contains(key) else {
            return nil
        }
        return candidate
    }

    internal static func buildTrajectoryRequestBody(
        cascadeId: String,
        cloudField: CloudTrajectoryBackendField?,
        stepOffset: Int = 0
    ) -> [String: JSONValue] {
        var body: [String: JSONValue] = ["cascadeId": .string(cascadeId)]
        if stepOffset > 0 {
            body["stepOffset"] = .int(stepOffset)
        }
        if let key = cloudField?.jsonKey {
            body[key] = .string("BACKEND_TYPE_REMOTE_AICODE")
        }
        return body
    }

    /// Wakes a dormant disk/remote trajectory into `language_server` memory (`LoadTrajectory`).
    /// For Antigravity Cloud sessions, negotiates `backend` -> `backendType` -> bare `{cascadeId}`
    /// and caches the accepted variant per host so strict protojson daemons wake cleanly.
    public func loadTrajectory(
        cascadeId: String,
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval = 8.0
    ) async throws {
        let isRemoteCloud = Self.isRemoteCloudCascade(cascadeId: cascadeId, isCloud: isCloud)
        if !isRemoteCloud {
            _ = try await callUnaryJSON(
                method: "LoadTrajectory",
                body: ["cascadeId": .string(cascadeId)],
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: timeoutInterval
            )
            return
        }

        let candidates = orderedCloudBackendFields(for: "LoadTrajectory", targetUuid: instanceUuidOverride)
        var lastError: Error? = nil
        for variant in candidates {
            do {
                _ = try await callUnaryJSON(
                    method: "LoadTrajectory",
                    body: Self.buildTrajectoryRequestBody(cascadeId: cascadeId, cloudField: variant),
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: true,
                    timeoutInterval: timeoutInterval,
                    allowStripUnknownFields: false
                )
                recordPreferredCloudBackendField(variant, for: "LoadTrajectory", targetUuid: instanceUuidOverride)
                return
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch let AntigravityRPCError.httpError(statusCode, body) {
                lastError = AntigravityRPCError.httpError(statusCode: statusCode, body: body)
                let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body)
                if let unknownField {
                    mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                        profile.recordStrippedField(unknownField, forMethod: "LoadTrajectory")
                    }
                }
                let retryNext = statusCode == 400
                    || unknownField != nil
                    || ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(statusCode: statusCode, body: body)
                if !retryNext {
                    throw AntigravityRPCError.httpError(statusCode: statusCode, body: body)
                }
            } catch {
                throw error
            }
        }
        if let lastError {
            throw lastError
        }
    }

    // MARK: - Adaptive Binary Protobuf & JSON Ceiling Classifiers (Zero Hardcoded Thresholds)

    /// Extracts an explicit server-advertised JSON truncation ceiling from a `GetCascadeTrajectorySteps` response,
    /// returning `nil` when the server did not advertise truncation.
    internal static func extractJsonTruncationCeiling(
        from response: [String: JSONValue],
        fallbackStepCount: Int
    ) -> Int? {
        if let truncatedVal = response["truncatedAt"] {
            if let intVal = truncatedVal.intValue {
                return intVal > 0 ? intVal : nil
            }
            if let strVal = truncatedVal.stringValue {
                if let parsed = Int(strVal.trimmingCharacters(in: .whitespacesAndNewlines)) {
                    return parsed > 0 ? parsed : nil
                }
                if strVal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    return nil
                }
                return max(1, fallbackStepCount)
            }
            if case .null = truncatedVal {
                return nil
            }
            return max(1, fallbackStepCount)
        }
        if response["isTruncated"]?.boolValue == true || response["truncated"]?.boolValue == true {
            return max(1, fallbackStepCount)
        }
        return nil
    }

    /// Returns `true` when a JSON trajectory error indicates a server-side payload or step limit (e.g. HTTP 413 / `resource_exhausted`).
    internal static func isJsonPayloadLimitError(_ error: Error) -> Bool {
        if case let AntigravityRPCError.httpError(statusCode, body) = error {
            if statusCode == 413 {
                return true
            }
            let lower = body.lowercased()
            return lower.contains("resource_exhausted")
                || lower.contains("message too large")
                || lower.contains("max message size")
                || lower.contains("payload too large")
                || lower.contains("too many steps")
        }
        let lower = error.localizedDescription.lowercased()
        return lower.contains("resource_exhausted") || lower.contains("message too large")
    }

    /// Returns `true` when a host explicitly rejects `Content-Type: application/proto` on `GetCascadeTrajectorySteps`.
    internal static func isBinaryProtobufUnsupportedError(_ error: Error) -> Bool {
        if case let AntigravityRPCError.httpError(statusCode, body) = error {
            if statusCode == 415 || statusCode == 406 || statusCode == 501 {
                return true
            }
            if statusCode == 400 {
                let lower = body.lowercased()
                return lower.contains("unsupported media")
                    || lower.contains("application/proto")
                    || lower.contains("content-type")
                    || lower.contains("invalid json")
                    || lower.contains("unexpected character")
            }
        }
        return false
    }

    /// Fetches trajectory steps using Binary Protobuf by default on local hosts (with targeted JSON repair for
    /// unknown wire interactions/steps), falling back to JSON with runtime ceiling discovery on Cloud hosts or
    /// hosts that reject `application/proto`.
    public func fetchTrajectorySteps(
        cascadeId: String,
        startIndex: Int = 0,
        endIndex: Int = 0,
        instanceUuidOverride: String? = nil
    ) async throws -> [CascadeStep] {
        let isRemoteCloud = Self.isRemoteCloudCascade(cascadeId: cascadeId, isCloud: false)
        if !isRemoteCloud && !isBinaryProtobufStepsUnsupported(for: instanceUuidOverride) {
            do {
                let protoSteps = try await fetchTrajectoryStepsProtobuf(
                    cascadeId: cascadeId,
                    startIndex: startIndex,
                    endIndex: endIndex,
                    instanceUuidOverride: instanceUuidOverride
                )
                if !protoSteps.isEmpty {
                    return protoSteps
                }
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch {
                if Self.isBinaryProtobufUnsupportedError(error) {
                    recordBinaryProtobufStepsUnsupported(for: instanceUuidOverride)
                }
            }
        }
        return try await fetchTrajectoryStepsJSON(
            cascadeId: cascadeId,
            startIndex: startIndex,
            endIndex: endIndex,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    private static func isStepAnchorMatch(cached: CascadeStep, remote: CascadeStep) -> Bool {
        let typeMatches = cached.type == remote.type
            || (cached.isGenericToolStep && remote.isGenericToolStep)
            || (cached.type == .unspecified && cached.rawTypeName != nil && cached.rawTypeName == remote.rawTypeName)
        guard typeMatches else { return false }
        let cachedTs = cached.createdAt.timeIntervalSince1970
        let remoteTs = remote.createdAt.timeIntervalSince1970
        if cachedTs > 1_000_000_000 && remoteTs > 1_000_000_000 {
            return abs(cachedTs - remoteTs) <= 2.0
        }
        switch cached.type {
        case .userInput:
            return !(cached.userInput?.isEmpty ?? true) && cached.userInput == remote.userInput
        case .viewFile, .listDirectory, .viewContentChunk:
            return !(cached.viewFile?.fileUri.isEmpty ?? true) && cached.viewFile?.fileUri == remote.viewFile?.fileUri
        case .codeAction:
            return !(cached.codeAction?.targetFileUri.isEmpty ?? true) && cached.codeAction?.targetFileUri == remote.codeAction?.targetFileUri
        case .runCommand:
            return !(cached.runCommand?.commandLine.isEmpty ?? true) && cached.runCommand?.commandLine == remote.runCommand?.commandLine
        case .search:
            return !(cached.search?.query.isEmpty ?? true) && cached.search?.query == remote.search?.query
        case .taskBoundary:
            return !(cached.taskBoundary?.taskName.isEmpty ?? true) && cached.taskBoundary?.taskName == remote.taskBoundary?.taskName
        case .plannerResponse, .notifyUser:
            let cachedResp = cached.plannerResponse?.response ?? ""
            let remoteResp = remote.plannerResponse?.response ?? ""
            if !cachedResp.isEmpty {
                return remoteResp.hasPrefix(String(cachedResp.prefix(24)))
            }
            let cachedThinking = cached.plannerResponse?.thinking ?? ""
            let remoteThinking = remote.plannerResponse?.thinking ?? ""
            return !cachedThinking.isEmpty && remoteThinking.hasPrefix(String(cachedThinking.prefix(24)))
        default:
            let cachedSummary = (cached.fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let remoteSummary = (remote.fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return !cachedSummary.isEmpty && cachedSummary == remoteSummary
        }
    }

    private struct SingleInstanceFetchOutcome: Sendable {
        let steps: [CascadeStep]
        let authoritativeEmpty: Bool

        init(steps: [CascadeStep], authoritativeEmpty: Bool = false) {
            self.steps = steps
            self.authoritativeEmpty = authoritativeEmpty
        }
    }

    private enum AgentStateStreamOutcome: Sendable {
        case unsupported
        case snapshot(steps: [CascadeStep], authoritativeEmpty: Bool)
        case noData(lastError: Error?, timedOut: Bool, sawStreamResponse: Bool)
    }

    private enum PeerProbeOutcome: Sendable {
        case matched(uuid: String, outcome: SingleInstanceFetchOutcome)
        case empty
        case failed(Error)
    }

    private static let cloudStreamTimeoutDiagnosticPrefix = "Cloud conversation stream timed out"

    private static func isStreamFieldStripped(
        _ strippedFields: Set<String>,
        camelName: String,
        snakeName: String
    ) -> Bool {
        strippedFields.contains {
            $0.caseInsensitiveCompare(camelName) == .orderedSame
                || $0.caseInsensitiveCompare(snakeName) == .orderedSame
        }
    }

    private static func isOptionalAgentStateRequestField(_ fieldName: String) -> Bool {
        let lower = fieldName.lowercased()
        return lower == "trajectoryverbosity"
            || lower == "trajectory_verbosity"
            || lower == "initialstepspagebounds"
            || lower == "initial_steps_page_bounds"
            || lower == "initialgeneratormetadataspagebounds"
            || lower == "initial_generator_metadatas_page_bounds"
            || lower == "initialexecutormetadataspagebounds"
            || lower == "initial_executor_metadatas_page_bounds"
    }

    private static func buildAgentStateUpdatesRequestBody(
        cascadeId: String,
        subscriberId: String,
        strippedFields: Set<String>,
        tailStartIndex: Int? = nil,
        tailEndIndexExclusive: Int? = nil,
        legacyBackendField: String? = nil
    ) -> [String: JSONValue] {
        var body: [String: JSONValue] = [
            "conversationId": .string(cascadeId),
            "subscriberId": .string(subscriberId)
        ]
        if !isStreamFieldStripped(strippedFields, camelName: "trajectoryVerbosity", snakeName: "trajectory_verbosity") {
            body["trajectoryVerbosity"] = .string("CLIENT_TRAJECTORY_VERBOSITY_PROD_UI")
        }
        if !isStreamFieldStripped(
            strippedFields,
            camelName: "initialGeneratorMetadatasPageBounds",
            snakeName: "initial_generator_metadatas_page_bounds"
        ) {
            body["initialGeneratorMetadatasPageBounds"] = .object([
                "startIndex": .int(0),
                "endIndexExclusive": .int(0)
            ])
        }
        if !isStreamFieldStripped(
            strippedFields,
            camelName: "initialExecutorMetadatasPageBounds",
            snakeName: "initial_executor_metadatas_page_bounds"
        ) {
            body["initialExecutorMetadatasPageBounds"] = .object([
                "startIndex": .int(0),
                "endIndexExclusive": .int(0)
            ])
        }
        if !isStreamFieldStripped(strippedFields, camelName: "initialStepsPageBounds", snakeName: "initial_steps_page_bounds") {
            if let tailStartIndex, tailStartIndex > 0 {
                var bounds: [String: JSONValue] = ["startIndex": .int(tailStartIndex)]
                if let tailEndIndexExclusive, tailEndIndexExclusive > tailStartIndex {
                    bounds["endIndexExclusive"] = .int(tailEndIndexExclusive)
                }
                body["initialStepsPageBounds"] = .object(bounds)
            } else if let tailEndIndexExclusive, tailEndIndexExclusive > 0 {
                body["initialStepsPageBounds"] = .object([
                    "startIndex": .int(0),
                    "endIndexExclusive": .int(tailEndIndexExclusive)
                ])
            }
        }
        if let legacyBackendField {
            body[legacyBackendField] = .string("BACKEND_TYPE_REMOTE_AICODE")
        }
        return body
    }

    /// Expands the active `StreamAgentStateUpdates` step slice window via Antigravity 2.x
    /// `RequestAgentStatePageUpdate` so tail-first initial frames paint immediately while earlier
    /// history backfills seamlessly over the same open stream.
    private func requestAgentStatePageUpdate(
        cascadeId: String,
        subscriberId: String,
        startIndex: Int,
        endIndexExclusive: Int? = nil,
        isRemoteCloud: Bool,
        targetUuid: String?
    ) async throws -> Bool {
        let profile = capabilityProfile(forHostKey: capabilityHostKey(for: targetUuid))
        if profile.isMethodKnownUnsupported("RequestAgentStatePageUpdate") {
            return false
        }
        let stepPageBounds: [String: JSONValue] = {
            var bounds: [String: JSONValue] = [
                "startIndex": .int(max(0, startIndex))
            ]
            if let endIndexExclusive, endIndexExclusive > startIndex {
                bounds["endIndexExclusive"] = .int(endIndexExclusive)
            }
            return bounds
        }()
        let cidTag = String(cascadeId.prefix(16))
        let targetTag = targetUuid.map { String($0.prefix(8)) } ?? "direct"
        let reqStart = Date()

        func makePageBody(boundsKey: String) -> [String: JSONValue] {
            [
                "conversationId": .string(cascadeId),
                "subscriberId": .string(subscriberId),
                boundsKey: .object(stepPageBounds),
                "generatorMetadatasPageBounds": .object([
                    "startIndex": .int(0),
                    "endIndexExclusive": .int(0)
                ]),
                "executorMetadatasPageBounds": .object([
                    "startIndex": .int(0),
                    "endIndexExclusive": .int(0)
                ])
            ]
        }

        let strippedPageFields = profile.strippedFieldsByMethod["RequestAgentStatePageUpdate"] ?? []
        let primaryKey = Self.isStreamFieldStripped(strippedPageFields, camelName: "stepPageBounds", snakeName: "step_page_bounds")
            ? "stepsPageBounds"
            : "stepPageBounds"
        do {
            // `subscriberId` belongs strictly to the exact instance holding the open stream.
            _ = try await callUnaryJSON(
                method: "RequestAgentStatePageUpdate",
                body: makePageBody(boundsKey: primaryKey),
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                timeoutInterval: 8.0
            )
            let elapsedMs = Int(Date().timeIntervalSince(reqStart) * 1000)
            Self.logStepSyncDiagnostic(
                "StepSync PageUpdate cid=\(cidTag) target=\(targetTag) range=\(startIndex)..\(endIndexExclusive ?? -1) ok=true t=\(elapsedMs)ms"
            )
            return true
        } catch let AntigravityRPCError.unauthorized(msg) {
            throw AntigravityRPCError.unauthorized(msg)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                mutateCapabilityProfile(for: targetUuid) { p in
                    p.recordMethodUnsupported("RequestAgentStatePageUpdate")
                }
            } else if primaryKey == "stepPageBounds",
                      case let AntigravityRPCError.httpError(_, body) = error,
                      let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body),
                      unknownField.lowercased() == "steppagebounds" || unknownField.lowercased() == "step_page_bounds" {
                mutateCapabilityProfile(for: targetUuid) { p in
                    p.recordStrippedField(unknownField, forMethod: "RequestAgentStatePageUpdate")
                }
                if (try? await callUnaryJSON(
                    method: "RequestAgentStatePageUpdate",
                    body: makePageBody(boundsKey: "stepsPageBounds"),
                    instanceUuidOverride: targetUuid,
                    allowCrossHostFailover: false,
                    timeoutInterval: 8.0
                )) != nil {
                    let elapsedMs = Int(Date().timeIntervalSince(reqStart) * 1000)
                    Self.logStepSyncDiagnostic(
                        "StepSync PageUpdate cid=\(cidTag) target=\(targetTag) range=\(startIndex)..\(endIndexExclusive ?? -1) ok=true key=stepsPageBounds t=\(elapsedMs)ms"
                    )
                    return true
                }
            }
            let elapsedMs = Int(Date().timeIntervalSince(reqStart) * 1000)
            Self.logStepSyncDiagnostic(
                "StepSync PageUpdate cid=\(cidTag) target=\(targetTag) range=\(startIndex)..\(endIndexExclusive ?? -1) ok=false err=\(String(error.localizedDescription.prefix(80))) t=\(elapsedMs)ms"
            )
            return false
        }
    }

    private func tryFetchIncrementalBinaryDelta(
        cascadeId: String,
        existingSteps: [CascadeStep],
        knownStepCount: Int,
        targetUuid: String?,
        allowNonCriticalRepair: Bool = true
    ) async throws -> [CascadeStep]? {
        guard CascadeStep.hasContiguousStepRange(in: existingSteps),
              let baseIndex = existingSteps.first?.stepIndex,
              let lastIndex = existingSteps.last?.stepIndex else {
            return nil
        }
        if knownStepCount > 0 && knownStepCount < lastIndex + 1 { return nil }
        guard !isBinaryProtobufStepsUnsupported(for: targetUuid) else { return nil }
        let hostKey = capabilityHostKey(for: targetUuid)
        guard !stepOffsetIgnoredHosts.contains(hostKey) else { return nil }

        let earliestNonTerminalPos = CascadeStep.earliestNonTerminalStepIndex(in: existingSteps)
        let anchorPos = min(existingSteps.count - 1, earliestNonTerminalPos ?? (existingSteps.count - 1))
        let deltaOffset = baseIndex + anchorPos
        let deltaSteps: [CascadeStep]
        do {
            deltaSteps = try await fetchTrajectoryStepsProtobuf(
                cascadeId: cascadeId,
                startIndex: deltaOffset,
                endIndex: knownStepCount,
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                allowNonCriticalRepair: allowNonCriticalRepair
            )
        } catch let AntigravityRPCError.unauthorized(msg) {
            throw AntigravityRPCError.unauthorized(msg)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if Self.isBinaryProtobufUnsupportedError(error) {
                recordBinaryProtobufStepsUnsupported(for: targetUuid)
            }
            return nil
        }
        guard let firstDelta = deltaSteps.first else { return nil }

        let anchorStep = existingSteps[anchorPos]
        let matchesAnchor = Self.isStepAnchorMatch(cached: anchorStep, remote: firstDelta)
        let looksLikeFullUnfilteredResponse = deltaOffset > 0 && (
            (baseIndex == 0
                && deltaSteps.count >= existingSteps.count
                && Self.isStepAnchorMatch(cached: existingSteps[0], remote: firstDelta)
                && (!matchesAnchor || (knownStepCount > 0 && deltaOffset + deltaSteps.count > knownStepCount + 1)))
            || (baseIndex > 0
                && deltaSteps.count >= lastIndex + 1
                && !matchesAnchor)
        )

        if looksLikeFullUnfilteredResponse {
            stepOffsetIgnoredHosts.insert(hostKey)
            return deltaSteps.enumerated().map { idx, step in
                if step.stepIndex == idx { return step }
                var copy = step
                copy.stepIndex = idx
                return copy
            }
        }
        guard matchesAnchor else { return nil }
        if deltaSteps.count >= 2,
           anchorPos > 0,
           existingSteps[anchorPos - 1].createdAt.timeIntervalSince1970 > 1_000_000_000,
           deltaSteps[1].createdAt.timeIntervalSince1970 > 1_000_000_000,
           deltaSteps[1].createdAt.timeIntervalSince1970 + 60.0 < existingSteps[anchorPos - 1].createdAt.timeIntervalSince1970 {
            return nil
        }

        var merged = Array(existingSteps.prefix(anchorPos))
        merged.append(contentsOf: deltaSteps)
        return CascadeStep.canonicalizeSteps(merged)
    }

    internal static let directCloudConversationPrefixes: [String] = [
        "v1/default/jetski_remote_agents_3p_devbox/",
        "v1/default/jetski_remote_agents_3p/"
    ]

    internal enum DirectOnePlatformUnaryResult: Sendable {
        case ok(Data)
        case notFound(String)
        case unavailable(String)
    }

    internal static func isStandardHyphenatedUuid(_ raw: String) -> Bool {
        let utf8 = Array(raw.utf8)
        guard utf8.count == 36 else { return false }
        for (idx, b) in utf8.enumerated() {
            if idx == 8 || idx == 13 || idx == 18 || idx == 23 {
                if b != 0x2D { return false } // '-'
            } else {
                let isDigit = b >= 0x30 && b <= 0x39
                let isLowerHex = b >= 0x61 && b <= 0x66
                let isUpperHex = b >= 0x41 && b <= 0x46
                if !(isDigit || isLowerHex || isUpperHex) { return false }
            }
        }
        return true
    }

    internal func recordAuthoritativeCloudId(_ id: String) {
        guard !id.isEmpty else { return }
        directCloudMissingCascadeIds.remove(id)
        if !authoritativeCloudIds.contains(id) {
            if authoritativeCloudIds.count >= 1024, let some = authoritativeCloudIds.first {
                authoritativeCloudIds.remove(some)
            }
            authoritativeCloudIds.insert(id)
        }
    }

    internal func markDirectCloudCascadeMissing(_ cascadeId: String) {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              !trimmed.contains("/"),
              !authoritativeCloudIds.contains(trimmed),
              qualifiedCloudIdByBareId[trimmed] == nil else {
            return
        }
        if !directCloudMissingCascadeIds.contains(trimmed) {
            if directCloudMissingCascadeIds.count >= 512, let oldest = directCloudMissingCascadeIds.first {
                directCloudMissingCascadeIds.remove(oldest)
            }
            directCloudMissingCascadeIds.insert(trimmed)
        }
    }

    internal func isDirectCloudCascadeMarkedMissing(_ cascadeId: String) -> Bool {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !trimmed.contains("/") else { return false }
        guard directCloudMissingCascadeIds.contains(trimmed) else { return false }
        let allKnownDesktopsOffline = !cachedRelayInstances.isEmpty
            && !cachedRelayInstances.contains(where: \.status.isReachable)
        return !allKnownDesktopsOffline
    }

    internal static func isDirectOnePlatformPreconditionReason(_ reason: String) -> Bool {
        guard reason.hasPrefix("http-400") else { return false }
        let lower = reason.lowercased()
        return lower.contains("precondition")
            || lower.contains("not ready")
            || lower.contains("vm_not_running")
            || lower.contains("not running")
    }

    internal static func isDirectOnePlatformInvalidArgumentReason(_ reason: String) -> Bool {
        guard reason.hasPrefix("http-400") else { return false }
        if isDirectOnePlatformPreconditionReason(reason) { return false }
        let lower = reason.lowercased()
        return !lower.contains("not_found")
            && !lower.contains("not found")
            && !lower.contains("conversation")
            && !lower.contains("interaction")
    }

    internal func recordKnownCloudHint(_ id: String) {
        guard !id.isEmpty else { return }
        if !knownCloudHintIds.contains(id) {
            if knownCloudHintIds.count >= 1024, let some = knownCloudHintIds.first {
                knownCloudHintIds.remove(some)
            }
            knownCloudHintIds.insert(id)
        }
    }

    internal func recordQualifiedCloudConversationId(
        _ fullId: String,
        fromDirectCloud: Bool = true
    ) {
        let trimmed = fullId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        guard trimmed.contains("/"), let lastSlash = trimmed.lastIndex(of: "/") else {
            recordKnownCloudHint(trimmed)
            // Only treat slash-less IDs as verbatim authoritative when they are non-UUID server IDs
            // (e.g. `5b6ff006d7c7b62eed25f8029806...`) OR returned directly by `ListConversations` / `StartCascade`.
            // Bare 36-char UUIDs coming from Mac Relay `GetAllCascadeTrajectories` or disk cache MUST still
            // probe `v1/default/jetski_remote_agents_3p_devbox/<uuid>` on `aicode.clients6.google.com`.
            if fromDirectCloud || !Self.isStandardHyphenatedUuid(trimmed) {
                recordAuthoritativeCloudId(trimmed)
                directCloudMissingCascadeIds.remove(trimmed)
                qualifiedCloudIdByBareId[trimmed] = trimmed
                if qualifiedCloudIdByBareId.count > 512, let oldestKey = qualifiedCloudIdByBareId.keys.first, oldestKey != trimmed {
                    qualifiedCloudIdByBareId.removeValue(forKey: oldestKey)
                }
            }
            return
        }
        recordAuthoritativeCloudId(trimmed)
        recordKnownCloudHint(trimmed)
        let bare = String(trimmed[trimmed.index(after: lastSlash)...]).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !bare.isEmpty, bare != trimmed else { return }
        directCloudMissingCascadeIds.remove(bare)
        recordKnownCloudHint(bare)
        qualifiedCloudIdByBareId[bare] = trimmed
        if qualifiedCloudIdByBareId.count > 512, let oldestKey = qualifiedCloudIdByBareId.keys.first, oldestKey != bare {
            qualifiedCloudIdByBareId.removeValue(forKey: oldestKey)
        }
        if let matchedPrefix = Self.directCloudConversationPrefixes.first(where: { trimmed.hasPrefix($0) }) {
            preferredCloudConversationPrefix = matchedPrefix
        }
    }

    internal func buildDirectCloudConversationCandidates(for cascadeId: String) -> [String] {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        if trimmed.contains("/") {
            return [trimmed]
        }
        let isUuid = Self.isStandardHyphenatedUuid(trimmed)
        guard isUuid else {
            return [trimmed]
        }
        var ordered: [String] = []
        var seen = Set<String>()
        func appendUnique(_ value: String) {
            if !value.isEmpty && seen.insert(value).inserted {
                ordered.append(value)
            }
        }
        let cached = qualifiedCloudIdByBareId[trimmed]
        if authoritativeCloudIds.contains(trimmed) || cached == trimmed {
            appendUnique(trimmed)
            for prefix in Self.directCloudConversationPrefixes {
                appendUnique("\(prefix)\(trimmed)")
            }
            return ordered
        }
        if let cached {
            appendUnique(cached)
            appendUnique(trimmed)
            return ordered
        }
        if isDirectCloudCascadeMarkedMissing(trimmed) {
            return []
        }
        if let preferredPrefix = preferredCloudConversationPrefix {
            appendUnique(preferredPrefix.isEmpty ? trimmed : "\(preferredPrefix)\(trimmed)")
        }
        for prefix in Self.directCloudConversationPrefixes {
            appendUnique("\(prefix)\(trimmed)")
        }
        appendUnique(trimmed)
        return ordered
    }

    internal func recordDirectCloudConversationMatch(bareOrRawId: String, matchedId: String) {
        let trimmedRaw = bareOrRawId.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedMatched = matchedId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedRaw.isEmpty, !trimmedMatched.isEmpty else { return }
        recordAuthoritativeCloudId(trimmedMatched)
        directCloudMissingCascadeIds.remove(trimmedRaw)
        recordKnownCloudHint(trimmedMatched)
        recordKnownCloudHint(trimmedRaw)
        if !trimmedRaw.contains("/") {
            qualifiedCloudIdByBareId[trimmedRaw] = trimmedMatched
            if qualifiedCloudIdByBareId.count > 512, let oldestKey = qualifiedCloudIdByBareId.keys.first, oldestKey != trimmedRaw {
                qualifiedCloudIdByBareId.removeValue(forKey: oldestKey)
            }
            if trimmedMatched == trimmedRaw {
                if Self.isStandardHyphenatedUuid(trimmedRaw) {
                    preferredCloudConversationPrefix = ""
                }
            } else if let matchedPrefix = Self.directCloudConversationPrefixes.first(where: { trimmedMatched.hasPrefix($0) }) {
                preferredCloudConversationPrefix = matchedPrefix
            }
        } else {
            recordQualifiedCloudConversationId(trimmedMatched, fromDirectCloud: true)
        }
    }

    /// Probes multi-candidate unmapped bare UUIDs in parallel (~1 RTT instead of 3 sequential 404s)
    /// using a tiny 55-byte `GetConversation(pageSize: 1)` request before uploading large media payloads.
    internal func resolveMultiCandidateDirectCloudId(
        cascadeId: String,
        candidates: [String],
        timeoutInterval: TimeInterval = 5.0
    ) async throws -> (matchedId: String?, lastReason: String) {
        guard candidates.count > 1 else {
            return (candidates.first, "not-found")
        }
        enum CandidateProbeOutcome: Sendable {
            case matched(String)
            case notFound(String)
            case failed(String)
        }
        func probeCandidate(_ candidate: String) async throws -> CandidateProbeOutcome {
            let req = ProtobufStepCodec.encodeGetConversationRequest(
                conversationId: candidate,
                pageToken: nil,
                pageSize: 1,
                trajectoryVerbosity: 1
            )
            do {
                let res = try await self.callDirectOnePlatformUnary(
                    rpcMethod: "GetConversation",
                    requestBody: req,
                    timeoutInterval: timeoutInterval,
                    allowNotFoundOn400: true
                )
                switch res {
                case .ok:
                    return .matched(candidate)
                case .notFound(let detail):
                    return .notFound(detail)
                case .unavailable(let reason):
                    return .failed(reason)
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                    throw CancellationError()
                }
                return .failed(String(error.localizedDescription.prefix(80)))
            }
        }

        let firstOutcome = try await probeCandidate(candidates[0])
        if case .matched(let winner) = firstOutcome {
            recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: winner)
            return (winner, "ok")
        }
        let remaining = Array(candidates.dropFirst())
        var restOutcomes: [CandidateProbeOutcome] = []
        if !remaining.isEmpty {
            if case .notFound(let detail) = firstOutcome, detail.hasPrefix("http-404") {
                restOutcomes = try await withThrowingTaskGroup(of: CandidateProbeOutcome.self) { group in
                    for candidate in remaining {
                        group.addTask {
                            let req = ProtobufStepCodec.encodeGetConversationRequest(
                                conversationId: candidate,
                                pageToken: nil,
                                pageSize: 1,
                                trajectoryVerbosity: 1
                            )
                            do {
                                let res = try await self.callDirectOnePlatformUnary(
                                    rpcMethod: "GetConversation",
                                    requestBody: req,
                                    timeoutInterval: timeoutInterval,
                                    allowNotFoundOn400: true
                                )
                                switch res {
                                case .ok:
                                    return .matched(candidate)
                                case .notFound(let d):
                                    return .notFound(d)
                                case .unavailable(let r):
                                    return .failed(r)
                                }
                            } catch is CancellationError {
                                throw CancellationError()
                            } catch {
                                if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                                    throw CancellationError()
                                }
                                return .failed(String(error.localizedDescription.prefix(80)))
                            }
                        }
                    }
                    var collected: [CandidateProbeOutcome] = []
                    while let next = try await group.next() {
                        if case .matched(let winner) = next {
                            group.cancelAll()
                            recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: winner)
                            return [next]
                        }
                        collected.append(next)
                    }
                    return collected
                }
            } else if case .notFound = firstOutcome {
                for cand in remaining {
                    let r = try await probeCandidate(cand)
                    restOutcomes.append(r)
                    if case .matched = r { break }
                    if case .failed = r { break }
                }
            }
        }
        let outcomes = [firstOutcome] + restOutcomes
        if let firstMatch = outcomes.compactMap({ outcome -> String? in
            if case .matched(let id) = outcome { return id }
            return nil
        }).first {
            recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: firstMatch)
            return (firstMatch, "ok")
        }
        var allNotFound = !outcomes.isEmpty
        var lastReason = "not-found"
        for outcome in outcomes {
            switch outcome {
            case .matched(let id):
                return (id, "ok")
            case .notFound(let detail):
                lastReason = detail
            case .failed(let reason):
                allNotFound = false
                lastReason = reason
            }
        }
        if allNotFound && !directOnePlatformCloudUnsupported {
            markDirectCloudCascadeMissing(cascadeId)
        }
        return (nil, lastReason)
    }

    /// Shared 1-hop Google OnePlatform unary binary Protobuf transport:
    /// `POST https://aicode.clients6.google.com/$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/<rpcMethod>`
    /// using the exact same Google first-party cookies + `SAPISIDHASH` + `X-Goog-Api-Key` + `X-Goog-AuthUser`
    /// as Chrome Remote Control.
    internal func callDirectOnePlatformUnary(
        rpcMethod: String,
        requestBody: Data,
        timeoutInterval: TimeInterval = 8.0,
        allowNotFoundOn400: Bool = false,
        maxRetries: Int = 3,
        allowApiKeyRefresh: Bool = true
    ) async throws -> DirectOnePlatformUnaryResult {
        guard channel == .cloudRelay,
              !directOnePlatformCloudUnsupported,
              !unsupportedDirectOnePlatformMethods.contains(rpcMethod) else {
            return .unavailable("disabled")
        }
        let relayOrigin = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
        guard let aicodeOrigin = SAPISIDHashGenerator.aicodeFirstPartyOrigin(forRelayOrigin: relayOrigin) else {
            return .unavailable("no-origin")
        }
        let capturedCookie = sessionCookie?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !capturedCookie.isEmpty else {
            return .unavailable("no-cookie")
        }
        guard let url = URL(string: "\(aicodeOrigin)\(SAPISIDHashGenerator.remoteAgentProxyServicePrefix)/\(rpcMethod)") else {
            return .unavailable("invalid-url")
        }

        let capturedAuthUser = authUser
        let isLoopback = SAPISIDHashGenerator.isLoopbackOrigin(aicodeOrigin)
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()

        var activeApiKey: String?
        if let cachedKey = relayApiKey, !cachedKey.isEmpty {
            activeApiKey = cachedKey
        } else {
            activeApiKey = await resolveRelayApiKey()
        }

        let aicodeOriginURL = URL(string: aicodeOrigin) ?? url

        func makeRequest(apiKey: String?, cookieHeader: String) -> URLRequest {
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.cachePolicy = .reloadIgnoringLocalCacheData
            req.timeoutInterval = timeoutInterval
            #if os(iOS) || os(macOS)
            req.assumesHTTP3Capable = false
            #endif
            SAPISIDHashGenerator.applyRemoteAgentOnePlatformHeaders(
                to: &req,
                cookieHeader: cookieHeader,
                origin: relayOrigin,
                authUser: capturedAuthUser,
                apiKey: apiKey
            )
            req.httpBody = requestBody
            return req
        }

        let effectiveMaxRetries = max(0, maxRetries)
        var lastResult: DirectOnePlatformUnaryResult = .unavailable("timeout")

        for attempt in 0...effectiveMaxRetries {
            if Task.isCancelled { throw CancellationError() }
            var data: Data = Data()
            var response: URLResponse? = nil
            do {
                (data, response) = try await urlSession.data(
                    for: makeRequest(apiKey: activeApiKey, cookieHeader: sessionCookie ?? capturedCookie)
                )
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                    throw CancellationError()
                }
                let reason = Self.isDirectCloudTimeoutError(error)
                    ? "timeout"
                    : "transport:\(String(error.localizedDescription.prefix(64)))"
                lastResult = .unavailable(reason)
                if attempt < effectiveMaxRetries && Self.isRetryableDirectOnePlatformReason(reason) {
                    try await delayDirectCloudRetryBackoff(retryAttempt: attempt + 1)
                    continue
                }
                return lastResult
            }

            guard let unwrappedResp = response, var http = unwrappedResp as? HTTPURLResponse else {
                lastResult = .unavailable("non-http")
                if attempt < effectiveMaxRetries {
                    try await delayDirectCloudRetryBackoff(retryAttempt: attempt + 1)
                    continue
                }
                return lastResult
            }
            await recordResponseSetCookies(from: http, originURL: aicodeOriginURL)

            if http.statusCode == 400 || http.statusCode == 403 {
                let initialErrData: Data = {
                    if Self.hasBase64TransferHeader(http.allHeaderFields),
                       let decoded = CloudRelayJSPBCodec.decodeBase64Flexible(String(decoding: data, as: UTF8.self)) {
                        return decoded
                    }
                    return data
                }()
                let errText = String(decoding: initialErrData.prefix(2048), as: UTF8.self)
                if SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: errText) {
                    if !allowApiKeyRefresh {
                        return .unavailable("auth-403:invalid-api-key")
                    }
                    if let refreshedKey = await resolveRelayApiKey(forceRefresh: true, rejectedKey: activeApiKey),
                       refreshedKey != activeApiKey {
                        activeApiKey = refreshedKey
                        if let retryPair = try? await urlSession.data(
                            for: makeRequest(apiKey: activeApiKey, cookieHeader: sessionCookie ?? capturedCookie)
                        ), let retryHttp = retryPair.1 as? HTTPURLResponse {
                            data = retryPair.0
                            http = retryHttp
                            await recordResponseSetCookies(from: http, originURL: aicodeOriginURL)
                        }
                    }
                }
            }

            let isBase64SafetyEncoded = Self.hasBase64TransferHeader(http.allHeaderFields)
            if (200..<300).contains(http.statusCode) {
                markDirectCloudVerified()
                var payload = data
                if isBase64SafetyEncoded,
                   let decoded = CloudRelayJSPBCodec.decodeBase64Flexible(String(decoding: payload, as: UTF8.self)) {
                    payload = decoded
                }
                payload = CloudRelayJSPBCodec.decompressPayloadIfNeeded(payload)
                return .ok(payload)
            }

            let decodedErrorData: Data = {
                if isBase64SafetyEncoded,
                   let decoded = CloudRelayJSPBCodec.decodeBase64Flexible(String(decoding: data, as: UTF8.self)) {
                    return decoded
                }
                return data
            }()
            let statusMsg = ProtobufStepCodec.extractGoogleRpcStatusMessage(from: decodedErrorData)
            let errLower = statusMsg.lowercased()
            let msgTag = statusMsg.isEmpty ? "" : ":\(String(statusMsg.prefix(96)))"
            if http.statusCode == 501 || errLower.contains("unimplemented") {
                unsupportedDirectOnePlatformMethods.insert(rpcMethod)
                return .unavailable("http-\(http.statusCode)\(msgTag)")
            }
            if http.statusCode == 401 {
                invalidateDirectCloudVerification()
                return .unavailable("auth-401\(msgTag)")
            }
            if http.statusCode == 403 {
                let isExplicitAccountGate = Self.isExplicitRemoteAgentUnavailableError(
                    statusCode: http.statusCode,
                    statusMessage: statusMsg
                )
                if (allowDesktopFallback || isExplicitAccountGate) && authoritativeCloudIds.isEmpty {
                    directOnePlatformCloudUnsupported = true
                    if isExplicitAccountGate {
                        observedDirectCloudAccountUnavailable = true
                    }
                }
                return .unavailable("auth-403\(msgTag)")
            }
            if http.statusCode == 404 {
                let ct = (http.value(forHTTPHeaderField: "X-Goog-Safety-Content-Type")
                    ?? http.value(forHTTPHeaderField: "Content-Type"))?.lowercased() ?? ""
                let isEntityNotFound = errLower.contains("interaction")
                    || errLower.contains("conversation")
                    || errLower.contains("trigger")
                    || errLower.contains("project")
                    || errLower.contains("not_found")
                    || errLower.contains("not found")
                    || ct.contains("protobuf")
                if !isEntityNotFound && (isLoopback || (allowDesktopFallback && statusMsg.isEmpty)) {
                    unsupportedDirectOnePlatformMethods.insert(rpcMethod)
                    return .unavailable("route-404")
                }
                return .notFound("http-404\(msgTag)")
            }
            if http.statusCode == 400 && allowNotFoundOn400 {
                return .notFound("http-400\(msgTag)")
            }
            lastResult = .unavailable("http-\(http.statusCode)\(msgTag)")
            if Self.isRetryableDirectOnePlatformStatusCode(http.statusCode) && attempt < effectiveMaxRetries {
                try await delayDirectCloudRetryBackoff(retryAttempt: attempt + 1)
                continue
            }
            return lastResult
        }
        return lastResult
    }

    internal func isKnownCloudCascade(_ cascadeId: String, isCloudHint: Bool = false) -> Bool {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return isCloudHint }
        return Self.isRemoteCloudCascade(cascadeId: trimmed, isCloud: isCloudHint)
            || authoritativeCloudIds.contains(trimmed)
            || knownCloudHintIds.contains(trimmed)
            || qualifiedCloudIdByBareId[trimmed] != nil
    }

    internal struct DirectThreePVmOutcome: Sendable {
        let vmId: String?
        let isConnected: Bool
        let lastErrorReason: String?
        let timedOut: Bool

        init(
            vmId: String?,
            isConnected: Bool,
            lastErrorReason: String? = nil,
            timedOut: Bool = false
        ) {
            self.vmId = vmId
            self.isConnected = isConnected
            self.lastErrorReason = lastErrorReason
            self.timedOut = timedOut
        }
    }

    private func resolveCachedCloudProjectId(
        explicit cloudProjectId: String?,
        workspaceUri: String
    ) -> String? {
        if let explicit = cloudProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
           !explicit.isEmpty,
           !AntigravityCloudDetector.isNoProjectSlug(explicit),
           explicit.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) != .orderedSame {
            return explicit
        }
        let trimmedUri = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedUri.isEmpty,
              !AntigravityCloudDetector.isGenericContainerURI(trimmedUri),
              !cachedCloudProjectsById.isEmpty else {
            return nil
        }
        let projects = Array(cachedCloudProjectsById.values)
        if let exact = projects.first(where: { $0.workspaceUri.caseInsensitiveCompare(trimmedUri) == .orderedSame }) {
            return exact.cloudProjectId ?? exact.id
        }
        if let label = AntigravityCloudDetector.extractCloudLocationLabel(trimmedUri), !label.isEmpty {
            if let matched = projects.first(where: { cp in
                cp.name.caseInsensitiveCompare(label) == .orderedSame
                    || (AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri)?.caseInsensitiveCompare(label) == .orderedSame)
            }) {
                return matched.cloudProjectId ?? matched.id
            }
        }
        return nil
    }

    private func cancelOrphanedThreePVmDirect(_ vmId: String) async {
        let trimmed = vmId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              channel == .cloudRelay,
              !directOnePlatformCloudUnsupported,
              !unsupportedDirectOnePlatformMethods.contains("CancelCascade") else {
            return
        }
        let reqBody = ProtobufStepCodec.encodeCancelCascadeRequest(cascadeId: "", aceVmId: trimmed)
        _ = try? await callDirectOnePlatformUnary(
            rpcMethod: "CancelCascade",
            requestBody: reqBody,
            timeoutInterval: 4.0,
            allowNotFoundOn400: true,
            maxRetries: 0
        )
    }

    /// Provisions or resumes a 3P ACE microVM via `EnsureEnvironment(ace = { projectId, vmId, cascadeId })`
    /// and polls until `Environment.ConnectionState == CONNECTED (2)` matching Google's live
    /// `boq-jetski` client (`ensureThreePVm`). Passing a still-`STARTING` (`1`) `ace_vm_id` into
    /// `StartCascade` triggers `FAILED_PRECONDITION` (`HTTP 400: Precondition check failed.`).
    internal func ensureThreePVmDirect(
        projectId: String? = nil,
        cascadeId: String? = nil,
        initialVmId: String? = nil,
        maxWaitMs: UInt64? = nil
    ) async throws -> DirectThreePVmOutcome {
        guard channel == .cloudRelay,
              !directOnePlatformCloudUnsupported,
              !unsupportedDirectOnePlatformMethods.contains("EnsureEnvironment") else {
            return DirectThreePVmOutcome(vmId: nil, isConnected: false)
        }
        let trimmedProj: String? = {
            guard let raw = projectId?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !raw.isEmpty,
                  !AntigravityCloudDetector.isNoProjectSlug(raw),
                  raw.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) != .orderedSame else {
                return nil
            }
            return raw
        }()
        let trimmedCid: String? = {
            guard let raw = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
                return nil
            }
            return raw
        }()
        var currentVmId: String? = {
            guard let raw = initialVmId?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
                return nil
            }
            return raw
        }()

        let startDate = Date()
        let effectiveMaxWaitMs = max(UInt64(500), maxWaitMs ?? directCloudEnsureEnvMaxWaitMs)
        let deadlineDate = startDate.addingTimeInterval(Double(effectiveMaxWaitMs) / 1000.0)
        let pollIntervalMs = directCloudEnsureEnvPollIntervalMs
        let maxPolls = 140
        var consecutiveTransientErrors = 0
        var consecutiveDisconnected = 0
        var lastLoggedStep = -1
        var lastErrorReason: String? = nil

        for pollIndex in 0..<maxPolls {
            if Task.isCancelled {
                if let orphan = currentVmId, trimmedCid == nil {
                    await cancelOrphanedThreePVmDirect(orphan)
                }
                throw CancellationError()
            }
            let body = DirectOnePlatformCodec.encodeEnsureEnvironmentAceRequest(
                projectId: trimmedProj,
                vmId: currentVmId,
                cascadeId: trimmedCid
            )
            let remainingBeforeSec = max(1.5, deadlineDate.timeIntervalSinceNow)
            let res: DirectOnePlatformUnaryResult
            do {
                res = try await callDirectOnePlatformUnary(
                    rpcMethod: "EnsureEnvironment",
                    requestBody: body,
                    timeoutInterval: min(10.0, remainingBeforeSec),
                    allowNotFoundOn400: true,
                    maxRetries: 1
                )
            } catch is CancellationError {
                if let orphan = currentVmId, trimmedCid == nil {
                    await cancelOrphanedThreePVmDirect(orphan)
                }
                throw CancellationError()
            } catch {
                if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                    if let orphan = currentVmId, trimmedCid == nil {
                        await cancelOrphanedThreePVmDirect(orphan)
                    }
                    throw CancellationError()
                }
                let reason = Self.isDirectCloudTimeoutError(error)
                    ? "timeout"
                    : "transport:\(String(error.localizedDescription.prefix(64)))"
                res = .unavailable(reason)
            }

            switch res {
            case .ok(let payload):
                consecutiveTransientErrors = 0
                let outcome = DirectOnePlatformCodec.decodeEnsureEnvironmentResponse(payload)
                if !outcome.vmId.isEmpty {
                    currentVmId = outcome.vmId
                }
                guard let activeVmId = currentVmId, !activeVmId.isEmpty else {
                    return DirectThreePVmOutcome(vmId: nil, isConnected: false)
                }
                if outcome.isConnected {
                    let ms = Int(Date().timeIntervalSince(startDate) * 1000)
                    Self.logStepSyncDiagnostic(
                        "CloudEnsureEnv(directCloud) CONNECTED vm=\(String(activeVmId.prefix(16))) polls=\(pollIndex + 1) t=\(ms)ms"
                    )
                    return DirectThreePVmOutcome(vmId: activeVmId, isConnected: true)
                }
                if outcome.setupStep != lastLoggedStep || pollIndex == 0 {
                    lastLoggedStep = outcome.setupStep
                    let ms = Int(Date().timeIntervalSince(startDate) * 1000)
                    Self.logStepSyncDiagnostic(
                        "CloudEnsureEnv(directCloud) state=\(outcome.connectionState) step=\(outcome.setupStepLabel) vm=\(String(activeVmId.prefix(16))) poll=\(pollIndex + 1) t=\(ms)ms"
                    )
                }
                if outcome.connectionState == 3 {
                    consecutiveDisconnected += 1
                    if consecutiveDisconnected >= 3 {
                        lastErrorReason = "vm-disconnected"
                        break
                    }
                } else {
                    consecutiveDisconnected = 0
                }
                let remainingMs = Int64(deadlineDate.timeIntervalSinceNow * 1000.0)
                if remainingMs <= 0 {
                    lastErrorReason = "timeout"
                    break
                }
                let sleepMs = min(pollIntervalMs, UInt64(remainingMs))
                if sleepMs > 0 {
                    try await Task.sleep(nanoseconds: sleepMs * 1_000_000)
                }
                continue
            case .notFound(let detail):
                lastErrorReason = detail
                if currentVmId == nil {
                    let ms = Int(Date().timeIntervalSince(startDate) * 1000)
                    Self.logStepSyncDiagnostic("CloudEnsureEnv(directCloud) skip reason=\(detail) t=\(ms)ms")
                    return DirectThreePVmOutcome(vmId: nil, isConnected: false, lastErrorReason: detail)
                }
                let ms = Int(Date().timeIntervalSince(startDate) * 1000)
                Self.logStepSyncDiagnostic(
                    "CloudEnsureEnv(directCloud) fail vm=\(String((currentVmId ?? "").prefix(16))) reason=\(detail) t=\(ms)ms"
                )
            case .unavailable(let reason):
                lastErrorReason = reason
                if reason == "no-cookie" || reason.hasPrefix("auth-401") || reason.hasPrefix("auth-403") {
                    return DirectThreePVmOutcome(vmId: nil, isConnected: false, lastErrorReason: reason)
                }
                let remainingMs = Int64(deadlineDate.timeIntervalSinceNow * 1000.0)
                if currentVmId != nil && Self.isRetryableDirectOnePlatformReason(reason) && consecutiveTransientErrors < 5 && remainingMs > 0 {
                    consecutiveTransientErrors += 1
                    let shift = UInt64(min(4, consecutiveTransientErrors))
                    let backoffCap = max(pollIntervalMs, pollIntervalMs * 10)
                    let expDelay = pollIntervalMs * (UInt64(1) << shift)
                    let sleepMs = min(min(backoffCap, expDelay), UInt64(remainingMs))
                    if sleepMs > 0 {
                        try await Task.sleep(nanoseconds: sleepMs * 1_000_000)
                    }
                    continue
                }
                let ms = Int(Date().timeIntervalSince(startDate) * 1000)
                Self.logStepSyncDiagnostic("CloudEnsureEnv(directCloud) unavailable reason=\(reason) t=\(ms)ms")
            }
            break
        }

        let failedVmId = currentVmId
        let timedOut = lastErrorReason == "timeout" || deadlineDate.timeIntervalSinceNow <= 0
        if let failedVmId, trimmedCid == nil {
            await cancelOrphanedThreePVmDirect(failedVmId)
        }
        return DirectThreePVmOutcome(
            vmId: failedVmId,
            isConnected: false,
            lastErrorReason: lastErrorReason ?? (timedOut ? "timeout" : "unavailable"),
            timedOut: timedOut
        )
    }

    private func dispatchDirectCloudStartOnce(
        workspaceUri: String,
        message: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        isModelAlias: Bool,
        effectivePermission: AgentPermissionPreset,
        resolvedProjectId: String?,
        aceVmId: String?
    ) async throws -> DirectOnePlatformUnaryResult {
        let resolvedCloudModel = await resolveDirectCloudModelId(
            requestedModelId: modelId,
            isModelAlias: isModelAlias
        )
        let wsUris: [String] = (resolvedProjectId == nil && aceVmId == nil
            && !workspaceUri.isEmpty && !AntigravityCloudDetector.isGenericContainerURI(workspaceUri))
            ? [workspaceUri]
            : []
        let bodyWithConfig = DirectOnePlatformCodec.encodeStartCascadeRequest(
            initialPrompt: message,
            attachments: attachments,
            modelId: resolvedCloudModel,
            isModelAlias: isModelAlias && resolvedCloudModel != nil,
            permissionPreset: effectivePermission,
            projectId: resolvedProjectId,
            aceVmId: aceVmId,
            workspaceUris: wsUris,
            includeConfigOverrides: true
        )
        let bodyWithoutConfig = DirectOnePlatformCodec.encodeStartCascadeRequest(
            initialPrompt: message,
            attachments: attachments,
            modelId: nil,
            isModelAlias: false,
            permissionPreset: nil,
            projectId: resolvedProjectId,
            aceVmId: aceVmId,
            workspaceUris: wsUris,
            includeConfigOverrides: false
        )
        var res = try await callDirectOnePlatformUnary(
            rpcMethod: "StartCascade",
            requestBody: bodyWithConfig,
            timeoutInterval: 30.0
        )
        let initialReason: String? = {
            switch res {
            case .ok: return nil
            case .notFound(let d): return d
            case .unavailable(let r): return r
            }
        }()
        if let reason = initialReason,
           Self.isDirectOnePlatformInvalidArgumentReason(reason),
           bodyWithConfig != bodyWithoutConfig {
            res = try await callDirectOnePlatformUnary(
                rpcMethod: "StartCascade",
                requestBody: bodyWithoutConfig,
                timeoutInterval: 30.0
            )
        }
        return res
    }

    /// Atomic 1-hop Direct OnePlatform `StartCascade` + initial user message + attachments + permission preset.
    /// Polls `EnsureEnvironment` until `CONNECTED` before dispatching `StartCascade`, matching Chrome Remote Control.
    /// Returns the created server cascade ID when the initial prompt was delivered atomically, or `nil`
    /// to fall back to the standard `startCascade` + `sendUserCascadeMessage` path.
    public func tryStartAndSendDirectCloudCascade(
        workspaceUri: String,
        message: String,
        attachments: [ComposerAttachmentChip] = [],
        modelId: String = "MODEL_PLACEHOLDER_M37",
        permissionPreset: AgentPermissionPreset? = nil,
        cloudProjectId: String? = nil,
        isModelAlias: Bool = false
    ) async throws -> String? {
        guard channel == .cloudRelay else { return nil }
        let trimmedMsg = message.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedMsg.isEmpty || !attachments.isEmpty else {
            return nil
        }
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if directOnePlatformCloudUnsupported || unsupportedDirectOnePlatformMethods.contains("StartCascade") {
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "start conversation", reason: "disabled")
            }
            return nil
        }
        let startTs = Date()
        let effectivePermission = (permissionPreset ?? .inheritGlobal).resolvedForRuntime(isRemote: true)
        let resolvedProjectId = resolveCachedCloudProjectId(explicit: cloudProjectId, workspaceUri: workspaceUri)
        let envOutcome: DirectThreePVmOutcome
        do {
            envOutcome = try await ensureThreePVmDirect(
                projectId: resolvedProjectId,
                maxWaitMs: directCloudEnsureEnvMaxWaitMs
            )
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                throw CancellationError()
            }
            let isTimeout = Self.isDirectCloudTimeoutError(error)
            envOutcome = DirectThreePVmOutcome(
                vmId: nil,
                isConnected: false,
                lastErrorReason: isTimeout ? "timeout" : String(error.localizedDescription.prefix(80)),
                timedOut: isTimeout
            )
        }
        if let envReason = envOutcome.lastErrorReason,
           envReason == "no-cookie" || envReason.hasPrefix("auth-401") || envReason.hasPrefix("auth-403") {
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "start conversation", reason: envReason)
            }
            return nil
        }
        if envOutcome.vmId != nil && !envOutcome.isConnected {
            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
            let reason = envOutcome.lastErrorReason ?? "timeout"
            Self.logStepSyncDiagnostic("CloudStartSend(directCloud) env not ready reason=\(reason) t=\(ms)ms")
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(
                    operation: "set up cloud environment",
                    reason: reason,
                    timedOut: envOutcome.timedOut || reason == "timeout"
                )
            }
            return nil
        }

        var activeVmId: String? = envOutcome.isConnected ? envOutcome.vmId : nil
        var directFailReason = "failed"
        do {
            var res = try await dispatchDirectCloudStartOnce(
                workspaceUri: workspaceUri,
                message: message,
                attachments: attachments,
                modelId: modelId,
                isModelAlias: isModelAlias,
                effectivePermission: effectivePermission,
                resolvedProjectId: resolvedProjectId,
                aceVmId: activeVmId
            )
            var failReason: String? = {
                switch res {
                case .ok: return nil
                case .notFound(let d): return d
                case .unavailable(let r): return r
                }
            }()
            if let reason = failReason, Self.isDirectOnePlatformPreconditionReason(reason) {
                if let priorVmId = activeVmId {
                    let settleMs = min(UInt64(1_200), directCloudEnsureEnvPollIntervalMs * 2)
                    if settleMs > 0 {
                        try await Task.sleep(nanoseconds: settleMs * 1_000_000)
                    }
                    let reverified = try await ensureThreePVmDirect(
                        projectId: resolvedProjectId,
                        initialVmId: priorVmId,
                        maxWaitMs: min(directCloudEnsureEnvMaxWaitMs, 15_000)
                    )
                    if reverified.isConnected, let verifiedVmId = reverified.vmId, !verifiedVmId.isEmpty {
                        activeVmId = verifiedVmId
                        res = try await dispatchDirectCloudStartOnce(
                            workspaceUri: workspaceUri,
                            message: message,
                            attachments: attachments,
                            modelId: modelId,
                            isModelAlias: isModelAlias,
                            effectivePermission: effectivePermission,
                            resolvedProjectId: resolvedProjectId,
                            aceVmId: activeVmId
                        )
                        failReason = {
                            switch res {
                            case .ok: return nil
                            case .notFound(let d): return d
                            case .unavailable(let r): return r
                            }
                        }()
                    }
                    if let stillPrecond = failReason, Self.isDirectOnePlatformPreconditionReason(stillPrecond) {
                        if let orphan = activeVmId {
                            await cancelOrphanedThreePVmDirect(orphan)
                        }
                        activeVmId = nil
                        res = try await dispatchDirectCloudStartOnce(
                            workspaceUri: workspaceUri,
                            message: message,
                            attachments: attachments,
                            modelId: modelId,
                            isModelAlias: isModelAlias,
                            effectivePermission: effectivePermission,
                            resolvedProjectId: resolvedProjectId,
                            aceVmId: nil
                        )
                    }
                } else {
                    let retryEnv = try await ensureThreePVmDirect(
                        projectId: resolvedProjectId,
                        maxWaitMs: min(directCloudEnsureEnvMaxWaitMs, 30_000)
                    )
                    if retryEnv.isConnected, let freshVmId = retryEnv.vmId, !freshVmId.isEmpty {
                        activeVmId = freshVmId
                        res = try await dispatchDirectCloudStartOnce(
                            workspaceUri: workspaceUri,
                            message: message,
                            attachments: attachments,
                            modelId: modelId,
                            isModelAlias: isModelAlias,
                            effectivePermission: effectivePermission,
                            resolvedProjectId: resolvedProjectId,
                            aceVmId: activeVmId
                        )
                    }
                }
            }
            switch res {
            case .ok(let payload):
                if let returnedId = DirectOnePlatformCodec.decodeStartCascadeResponse(payload),
                   !returnedId.isEmpty {
                    recordQualifiedCloudConversationId(returnedId)
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic(
                        "CloudStartSend(directCloud) OK cid=\(String(returnedId.prefix(28))) att=\(attachments.count) vm=\(String((activeVmId ?? "none").prefix(12))) t=\(ms)ms"
                    )
                    return returnedId
                }
                if let orphan = activeVmId {
                    await cancelOrphanedThreePVmDirect(orphan)
                }
                directFailReason = "empty-conversation-id"
            case .notFound(let detail):
                if let orphan = activeVmId {
                    await cancelOrphanedThreePVmDirect(orphan)
                }
                directFailReason = detail
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic(
                    "CloudStartSend(directCloud) failed reason=\(detail) proj=\(String((resolvedProjectId ?? "standalone").prefix(12))) vm=\(String((activeVmId ?? "none").prefix(12))) t=\(ms)ms"
                )
            case .unavailable(let reason):
                if let orphan = activeVmId {
                    await cancelOrphanedThreePVmDirect(orphan)
                }
                directFailReason = reason
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic(
                    "CloudStartSend(directCloud) failed reason=\(reason) proj=\(String((resolvedProjectId ?? "standalone").prefix(12))) vm=\(String((activeVmId ?? "none").prefix(12))) t=\(ms)ms"
                )
            }
        } catch is CancellationError {
            if let orphan = activeVmId {
                await cancelOrphanedThreePVmDirect(orphan)
            }
            throw CancellationError()
        } catch let rpcErr as AntigravityRPCError {
            if !allowDesktopFallback { throw rpcErr }
            return nil
        } catch {
            if let orphan = activeVmId {
                await cancelOrphanedThreePVmDirect(orphan)
            }
            if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                throw CancellationError()
            }
            directFailReason = Self.isDirectCloudTimeoutError(error)
                ? "timeout"
                : String(error.localizedDescription.prefix(80))
            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
            Self.logStepSyncDiagnostic("CloudStartSend(directCloud) failed err=\(directFailReason) t=\(ms)ms")
        }
        if !allowDesktopFallback {
            throw makeDirectCloudRPCError(
                operation: "start conversation",
                reason: directFailReason,
                timedOut: directFailReason == "timeout"
            )
        }
        return nil
    }

    internal func tryHandleInteractionDirectCloud(
        _ payload: CascadeUserInteractionPayload
    ) async throws -> Bool {
        guard channel == .cloudRelay,
              isKnownCloudCascade(payload.cascadeId) else {
            return false
        }
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if directOnePlatformCloudUnsupported || unsupportedDirectOnePlatformMethods.contains("HandleCascadeUserInteraction") {
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "submit interaction", reason: "disabled")
            }
            return false
        }
        let candidates = buildDirectCloudConversationCandidates(for: payload.cascadeId)
        guard !candidates.isEmpty else {
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "submit interaction", reason: "http-404:conversation-not-found")
            }
            return false
        }
        let startTs = Date()
        var lastReason = "not-found"
        var allNotFound = true
        for candidate in candidates {
            if Task.isCancelled { throw CancellationError() }
            let reqBody = DirectOnePlatformCodec.encodeHandleCascadeUserInteractionRequest(
                conversationId: candidate,
                payload: payload
            )
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "HandleCascadeUserInteraction",
                    requestBody: reqBody,
                    timeoutInterval: 15.0,
                    allowNotFoundOn400: true
                )
                switch res {
                case .ok:
                    recordDirectCloudConversationMatch(bareOrRawId: payload.cascadeId, matchedId: candidate)
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudInteraction(directCloud) OK cid=\(String(payload.cascadeId.prefix(28))) step=\(payload.stepIndex) t=\(ms)ms")
                    return true
                case .notFound(let detail):
                    lastReason = detail
                    continue
                case .unavailable(let reason):
                    allNotFound = false
                    lastReason = reason
                    break
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                    throw CancellationError()
                }
                allNotFound = false
                lastReason = Self.isDirectCloudTimeoutError(error) ? "timeout" : String(error.localizedDescription.prefix(80))
                break
            }
            if directOnePlatformCloudUnsupported
                || unsupportedDirectOnePlatformMethods.contains("HandleCascadeUserInteraction")
                || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                allNotFound = false
                break
            }
        }
        if allNotFound && lastReason.hasPrefix("http-404") && !directOnePlatformCloudUnsupported {
            markDirectCloudCascadeMissing(payload.cascadeId)
        }
        let ms = Int(Date().timeIntervalSince(startTs) * 1000)
        Self.logStepSyncDiagnostic("CloudInteraction(directCloud) failed cid=\(String(payload.cascadeId.prefix(28))) reason=\(lastReason) t=\(ms)ms")
        if !allowDesktopFallback {
            throw makeDirectCloudRPCError(operation: "submit interaction", reason: lastReason, timedOut: lastReason == "timeout")
        }
        return false
    }

    internal func tryUpsertConversationConfigDirectCloud(
        cascadeId: String,
        title: String? = nil,
        isArchived: Bool? = nil,
        isPinned: Bool? = nil,
        lastUserViewTime: Date? = nil
    ) async throws -> Bool {
        guard channel == .cloudRelay,
              isKnownCloudCascade(cascadeId) else {
            return false
        }
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if directOnePlatformCloudUnsupported || unsupportedDirectOnePlatformMethods.contains("UpsertConversationConfig") {
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "update conversation", reason: "disabled")
            }
            return false
        }
        let candidates = buildDirectCloudConversationCandidates(for: cascadeId)
        guard !candidates.isEmpty else {
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "update conversation", reason: "http-404:conversation-not-found")
            }
            return false
        }
        let startTs = Date()
        var lastReason = "not-found"
        for candidate in candidates {
            if Task.isCancelled { throw CancellationError() }
            let reqBody = DirectOnePlatformCodec.encodeUpsertConversationConfigRequest(
                interactionId: candidate,
                pinned: isPinned,
                archived: isArchived,
                title: title,
                lastUserViewTime: lastUserViewTime
            )
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "UpsertConversationConfig",
                    requestBody: reqBody,
                    timeoutInterval: 10.0,
                    allowNotFoundOn400: true
                )
                switch res {
                case .ok:
                    recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: candidate)
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudConfig(directCloud) OK cid=\(String(cascadeId.prefix(28))) t=\(ms)ms")
                    return true
                case .notFound(let detail):
                    lastReason = detail
                    continue
                case .unavailable(let reason):
                    lastReason = reason
                    break
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                    throw CancellationError()
                }
                lastReason = Self.isDirectCloudTimeoutError(error) ? "timeout" : String(error.localizedDescription.prefix(80))
                break
            }
            if directOnePlatformCloudUnsupported
                || unsupportedDirectOnePlatformMethods.contains("UpsertConversationConfig")
                || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                break
            }
        }
        let ms = Int(Date().timeIntervalSince(startTs) * 1000)
        Self.logStepSyncDiagnostic("CloudConfig(directCloud) failed cid=\(String(cascadeId.prefix(28))) reason=\(lastReason) t=\(ms)ms")
        if !allowDesktopFallback {
            throw makeDirectCloudRPCError(operation: "update conversation", reason: lastReason, timedOut: lastReason == "timeout")
        }
        return false
    }

    internal func tryDeleteConversationDirectCloud(cascadeId: String) async throws -> Bool {
        guard channel == .cloudRelay,
              isKnownCloudCascade(cascadeId) else {
            return false
        }
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if directOnePlatformCloudUnsupported || unsupportedDirectOnePlatformMethods.contains("DeleteConversation") {
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "delete conversation", reason: "disabled")
            }
            return false
        }
        let candidates = buildDirectCloudConversationCandidates(for: cascadeId)
        guard !candidates.isEmpty else {
            if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "delete conversation", reason: "http-404:conversation-not-found")
            }
            return false
        }
        let startTs = Date()
        var lastReason = "not-found"
        for candidate in candidates {
            if Task.isCancelled { throw CancellationError() }
            let reqBody = DirectOnePlatformCodec.encodeDeleteConversationRequest(conversationId: candidate)
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "DeleteConversation",
                    requestBody: reqBody,
                    timeoutInterval: 10.0,
                    allowNotFoundOn400: true
                )
                switch res {
                case .ok:
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudDelete(directCloud) OK cid=\(String(cascadeId.prefix(28))) t=\(ms)ms")
                    return true
                case .notFound(let detail):
                    lastReason = detail
                    continue
                case .unavailable(let reason):
                    lastReason = reason
                    break
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                    throw CancellationError()
                }
                lastReason = Self.isDirectCloudTimeoutError(error) ? "timeout" : String(error.localizedDescription.prefix(80))
                break
            }
            if directOnePlatformCloudUnsupported
                || unsupportedDirectOnePlatformMethods.contains("DeleteConversation")
                || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                break
            }
        }
        let ms = Int(Date().timeIntervalSince(startTs) * 1000)
        Self.logStepSyncDiagnostic("CloudDelete(directCloud) failed cid=\(String(cascadeId.prefix(28))) reason=\(lastReason) t=\(ms)ms")
        if !allowDesktopFallback {
            throw makeDirectCloudRPCError(operation: "delete conversation", reason: lastReason, timedOut: lastReason == "timeout")
        }
        return false
    }

    /// 1-hop Direct OnePlatform `StreamAgentStateUpdates` (`aicode.clients6.google.com`) with 3x exponential-backoff retry.
    public func subscribeAgentStateStreamDirectCloud(
        cascadeId: String,
        initialSteps: [CascadeStep] = [],
        onUpdate: @Sendable (KmpLiveChatUpdate) async -> Void
    ) async throws -> Bool {
        #if os(iOS) || os(macOS)
        guard channel == .cloudRelay,
              !directOnePlatformCloudUnsupported,
              !unsupportedDirectOnePlatformMethods.contains("StreamAgentStateUpdates") else {
            return false
        }
        let relayOrigin = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
        guard let aicodeOrigin = SAPISIDHashGenerator.aicodeFirstPartyOrigin(forRelayOrigin: relayOrigin) else {
            return false
        }
        let capturedCookie = sessionCookie?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !capturedCookie.isEmpty,
              let url = URL(string: "\(aicodeOrigin)\(SAPISIDHashGenerator.remoteAgentProxyServicePrefix)/StreamAgentStateUpdates") else {
            return false
        }
        let candidates = buildDirectCloudConversationCandidates(for: cascadeId)
        guard !candidates.isEmpty else { return false }

        let isLoopback = SAPISIDHashGenerator.isLoopbackOrigin(aicodeOrigin)
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        let capturedAuthUser = authUser
        var activeApiKey: String? = (relayApiKey?.isEmpty == false) ? relayApiKey : await resolveRelayApiKey()

        var stepsByIndex: [Int: CascadeStep] = [:]
        for s in initialSteps { stepsByIndex[s.stepIndex] = s }
        var reportedTotalLength: Int? = nil
        var hasAppliedInitialStepsSnapshot = false
        let firstInitialIdx = initialSteps.first?.stepIndex ?? -1
        let lastInitialIdx = initialSteps.last?.stepIndex ?? -1
        let hasContiguousInitialSlice = initialSteps.count >= 16
            && firstInitialIdx >= 0
            && lastInitialIdx == firstInitialIdx + initialSteps.count - 1
        let startIndex: Int? = hasContiguousInitialSlice
            ? max(firstInitialIdx, lastInitialIdx - 15)
            : nil

        func wireRunStatus(_ status: CortexStepStatus?, fullyIdle: Bool) -> String? {
            switch status {
            case .inProgress, .pending: return "CASCADE_RUN_STATUS_RUNNING"
            case .waiting, .blocked: return "CASCADE_RUN_STATUS_WAITING_FOR_USER"
            case .cancelled: return "CASCADE_RUN_STATUS_CANCELED"
            case .done: return "CASCADE_RUN_STATUS_IDLE"
            default: return fullyIdle ? "CASCADE_RUN_STATUS_IDLE" : nil
            }
        }

        struct StreamingBase64Buffer {
            private var carry: [UInt8] = []
            mutating func feed(_ bytes: [UInt8]) -> Data {
                for b in bytes where b > 0x20 {
                    carry.append(b == 0x2D ? 0x2B : (b == 0x5F ? 0x2F : b))
                }
                let fullCount = (carry.count / 4) * 4
                guard fullCount > 0 else { return Data() }
                let slice = Array(carry.prefix(fullCount))
                carry.removeFirst(fullCount)
                return Data(base64Encoded: Data(slice)) ?? Data()
            }
            mutating func flush() -> Data {
                guard !carry.isEmpty else { return Data() }
                while carry.count % 4 != 0 { carry.append(0x3D) }
                let tail = carry
                carry.removeAll()
                return Data(base64Encoded: Data(tail)) ?? Data()
            }
        }

        let aicodeOriginURL = URL(string: aicodeOrigin) ?? url
        let maxStreamRetries = 3

        for candidate in candidates {
            if Task.isCancelled { throw CancellationError() }
            let reqBody = DirectOnePlatformCodec.encodeStreamAgentStateUpdatesRequest(
                conversationId: candidate,
                trajectoryVerbosity: 2,
                startIndex: startIndex
            )
            var emittedAnyFrame = false
            var tryNextCandidate = false
            var abortDirect = false

            for streamAttempt in 0...maxStreamRetries {
                if Task.isCancelled { throw CancellationError() }
                tryNextCandidate = false
                abortDirect = false
                var retryableFailure = false

                var req = URLRequest(url: url)
                req.httpMethod = "POST"
                req.cachePolicy = .reloadIgnoringLocalCacheData
                req.timeoutInterval = 120.0
                req.assumesHTTP3Capable = false
                SAPISIDHashGenerator.applyRemoteAgentOnePlatformHeaders(
                    to: &req,
                    cookieHeader: sessionCookie ?? capturedCookie,
                    origin: relayOrigin,
                    authUser: capturedAuthUser,
                    apiKey: activeApiKey
                )
                req.httpBody = reqBody

                do {
                    let streamHandle = try await AntigravityChunkStream.open(
                        session: interactiveStreamURLSession,
                        request: req
                    )
                    defer { streamHandle.cancel() }
                    let http = streamHandle.response
                    await recordResponseSetCookies(from: http, originURL: aicodeOriginURL)
                    let statusCode = http.statusCode
                    let isBase64 = Self.hasBase64TransferHeader(http.allHeaderFields)

                    if statusCode == 401 || statusCode == 403 {
                        if streamAttempt == 0, statusCode == 403, let refreshed = await resolveRelayApiKey(forceRefresh: true, rejectedKey: activeApiKey), refreshed != activeApiKey {
                            activeApiKey = refreshed
                            retryableFailure = true
                        } else {
                            if statusCode == 403 && allowDesktopFallback {
                                unsupportedDirectOnePlatformMethods.insert("StreamAgentStateUpdates")
                            }
                            return false
                        }
                    } else if statusCode == 501 {
                        unsupportedDirectOnePlatformMethods.insert("StreamAgentStateUpdates")
                        return false
                    } else if statusCode == 400 {
                        tryNextCandidate = true
                    } else if statusCode == 404 {
                        let ct = (http.value(forHTTPHeaderField: "X-Goog-Safety-Content-Type")
                            ?? http.value(forHTTPHeaderField: "Content-Type"))?.lowercased() ?? ""
                        if !ct.contains("protobuf") && isLoopback {
                            unsupportedDirectOnePlatformMethods.insert("StreamAgentStateUpdates")
                            return false
                        }
                        tryNextCandidate = true
                    } else if Self.isRetryableDirectOnePlatformStatusCode(statusCode) {
                        retryableFailure = true
                    } else if !(200..<300).contains(statusCode) {
                        return false
                    }

                    if !tryNextCandidate && !retryableFailure {
                        var b64 = StreamingBase64Buffer()
                        var pbParser = DirectOnePlatformCodec.PbStreamFrameParser()
                        var chunkIter = streamHandle.chunks.makeAsyncIterator()
                        var didFlushTail = false

                        while !pbParser.isInvalid && !abortDirect && !tryNextCandidate && !retryableFailure {
                            if Task.isCancelled { throw CancellationError() }
                            let decodedData: Data
                            if let rawChunk = try await chunkIter.next() {
                                if rawChunk.isEmpty { continue }
                                decodedData = isBase64 ? b64.feed([UInt8](rawChunk)) : rawChunk
                            } else if isBase64 && !didFlushTail {
                                didFlushTail = true
                                decodedData = b64.flush()
                                if decodedData.isEmpty { break }
                            } else {
                                break
                            }
                            if decodedData.isEmpty { continue }

                            let frames = pbParser.feed(decodedData)
                            for frame in frames {
                                switch frame {
                                case .message(let payload):
                                    let resp = DirectOnePlatformCodec.decodeStreamAgentStateUpdatesResponse(payload, cascadeId: cascadeId)
                                    guard let upd = resp.update else { continue }
                                    if let total = upd.totalLength { reportedTotalLength = total }
                                    if !hasAppliedInitialStepsSnapshot && !upd.steps.isEmpty && upd.sawMainTrajectory {
                                        hasAppliedInitialStepsSnapshot = true
                                        let windowStart = startIndex ?? 0
                                        let maxDecodedIdx = upd.steps.map(\.stepIndex).max() ?? -1
                                        let incomingIdxSet = Set(upd.steps.map(\.stepIndex))
                                        stepsByIndex = stepsByIndex.filter { key, _ in
                                            !(key >= windowStart && key <= maxDecodedIdx && !incomingIdxSet.contains(key))
                                        }
                                    }
                                    for s in upd.steps { stepsByIndex[s.stepIndex] = s }
                                    if let total = reportedTotalLength, total >= 0 {
                                        stepsByIndex = stepsByIndex.filter { $0.key < total }
                                    }
                                    if !upd.steps.isEmpty || upd.sawMainTrajectory || upd.runStatus != nil {
                                        if !emittedAnyFrame {
                                            emittedAnyFrame = true
                                            recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: candidate)
                                        }
                                        let sorted = stepsByIndex.values.sorted { $0.stepIndex < $1.stepIndex }
                                        let complete = (reportedTotalLength != nil && sorted.count >= (reportedTotalLength ?? 0))
                                            || (upd.sawMainTrajectory && (reportedTotalLength == 0 || (reportedTotalLength == nil && sorted.isEmpty)))
                                        await onUpdate(
                                            KmpLiveChatUpdate(
                                                cascadeId: cascadeId,
                                                steps: sorted,
                                                totalLength: reportedTotalLength,
                                                runStatus: wireRunStatus(upd.runStatus, fullyIdle: upd.fullyIdle),
                                                isSnapshotComplete: complete
                                            )
                                        )
                                    }
                                case .status(let status):
                                    if (status.code == 5 || status.code == 3) && !emittedAnyFrame {
                                        tryNextCandidate = true
                                    } else if [4, 8, 13, 14].contains(status.code) && !emittedAnyFrame {
                                        retryableFailure = true
                                    } else if status.code == 12 && !emittedAnyFrame {
                                        unsupportedDirectOnePlatformMethods.insert("StreamAgentStateUpdates")
                                        abortDirect = true
                                    } else if (status.code == 7 || status.code == 16) && !emittedAnyFrame {
                                        if status.code == 7 && allowDesktopFallback {
                                            unsupportedDirectOnePlatformMethods.insert("StreamAgentStateUpdates")
                                        }
                                        abortDirect = true
                                    }
                                }
                            }
                            if didFlushTail { break }
                        }
                    }
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                        throw CancellationError()
                    }
                    if emittedAnyFrame { return true }
                    retryableFailure = true
                }

                if emittedAnyFrame { return true }
                if retryableFailure && streamAttempt < maxStreamRetries {
                    try await delayDirectCloudRetryBackoff(retryAttempt: streamAttempt + 1)
                    continue
                }
                break
            }

            if emittedAnyFrame { return true }
            if abortDirect { return false }
            if !tryNextCandidate { return false }
        }
        if !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("StreamAgentStateUpdates") {
            markDirectCloudCascadeMissing(cascadeId)
        }
        return false
        #else
        return false
        #endif
    }

    private enum DirectCloudStepsOutcome: Sendable {
        case loaded(SingleInstanceFetchOutcome)
        case fallback(reason: String, timedOut: Bool)
    }

    private enum DirectCloudSinglePage0Outcome: Sendable {
        case loaded(candidate: String, page: ProtobufStepCodec.DirectCloudConversationPage)
        case notFound(String)
        case unavailable(reason: String, timedOut: Bool)
    }

    private func probeDirectCloudPage0(
        cascadeId: String,
        candidate: String,
        page0Size: Int,
        maxRetries: Int,
        timeout: TimeInterval
    ) async throws -> DirectCloudSinglePage0Outcome {
        let bodyData = ProtobufStepCodec.encodeGetConversationRequest(
            conversationId: candidate,
            pageToken: nil,
            pageSize: page0Size,
            trajectoryVerbosity: 2
        )
        do {
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "GetConversation",
                requestBody: bodyData,
                timeoutInterval: timeout,
                allowNotFoundOn400: true,
                maxRetries: maxRetries
            )
            switch res {
            case .ok(let payload):
                let page = ProtobufStepCodec.decodeGetConversationResponse(payload, cascadeId: cascadeId)
                return .loaded(candidate: candidate, page: page)
            case .notFound(let detail):
                return .notFound(detail)
            case .unavailable(let reason):
                return .unavailable(reason: reason, timedOut: reason == "timeout")
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                throw CancellationError()
            }
            if (error as? URLError)?.code == .timedOut {
                return .unavailable(reason: "timeout", timedOut: true)
            }
            return .unavailable(reason: String(error.localizedDescription.prefix(80)), timedOut: false)
        }
    }

    private final class DirectCloudStreamSnapshotCollector: @unchecked Sendable {
        private let lock = NSLock()
        private var latest: [CascadeStep] = []

        func store(_ steps: [CascadeStep]) {
            lock.lock()
            latest = steps
            lock.unlock()
        }

        func snapshot() -> [CascadeStep] {
            lock.lock()
            defer { lock.unlock() }
            return latest
        }
    }

    private func tryFetchDirectCloudStreamSnapshot(
        cascadeId: String,
        knownStepCount: Int,
        timeoutSeconds: TimeInterval = 25.0,
        onPartialSteps: (@Sendable ([CascadeStep]) async -> Void)?
    ) async -> [CascadeStep] {
        let collector = DirectCloudStreamSnapshotCollector()
        let (doneStream, doneCont) = AsyncStream<Void>.makeStream()
        await withTaskGroup(of: Void.self) { group in
            group.addTask { [self] in
                _ = try? await self.subscribeAgentStateStreamDirectCloud(
                    cascadeId: cascadeId,
                    initialSteps: []
                ) { update in
                    if !update.steps.isEmpty {
                        collector.store(update.steps)
                        if let onPartialSteps {
                            await onPartialSteps(update.steps)
                        }
                        let satisfiedKnown = knownStepCount > 0 && update.steps.count >= knownStepCount
                        if update.isSnapshotComplete || satisfiedKnown {
                            doneCont.finish()
                        }
                    } else if update.isSnapshotComplete && knownStepCount == 0 {
                        doneCont.finish()
                    }
                }
                doneCont.finish()
            }
            group.addTask {
                for await _ in doneStream {}
            }
            group.addTask {
                try? await Task.sleep(nanoseconds: UInt64(timeoutSeconds * 1_000_000_000))
                doneCont.finish()
            }
            _ = await group.next()
            group.cancelAll()
        }
        return collector.snapshot()
    }

    /// Direct Google OnePlatform fast-path matching Chrome Remote Control's `RemoteAgents` client (`Vf` / `OO`):
    /// calls `https://aicode.clients6.google.com/$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/GetConversation`
    /// directly in 1 hop with Tail-First `pageSize = 60` and 3x exponential-backoff retry,
    /// painting the latest messages immediately and backfilling older pages progressively via `onPartialSteps`.
    private func fetchStepsViaDirectOnePlatformCloud(
        cascadeId: String,
        knownStepCount: Int,
        existingSteps: [CascadeStep] = [],
        isBackgroundPreload: Bool,
        onPartialSteps: (@Sendable ([CascadeStep]) async -> Void)?,
        onPartialStatus: (@Sendable (CortexStepStatus?, Int?) async -> Void)? = nil
    ) async throws -> DirectCloudStepsOutcome {
        guard channel == .cloudRelay,
              !directOnePlatformCloudUnsupported else {
            return .fallback(reason: "disabled", timedOut: false)
        }
        let candidates = buildDirectCloudConversationCandidates(for: cascadeId)
        guard !candidates.isEmpty else {
            return .fallback(reason: "http-404:conversation-not-found", timedOut: false)
        }

        let start = Date()
        let cidTag = String(cascadeId.prefix(28))
        let hasContiguousExisting = existingSteps.count >= 2
            && existingSteps.first?.stepIndex == 0
            && existingSteps.last?.stepIndex == existingSteps.count - 1
        let page0Size: Int = isBackgroundPreload ? 30 : (hasContiguousExisting ? 24 : 60)
        let page0Timeout: TimeInterval = isBackgroundPreload
            ? 8.0
            : (candidates.count == 1 ? 25.0 : 18.0)
        let probeRetries: Int = isBackgroundPreload ? 1 : 3

        var matchedConversationId: String? = nil
        var firstPage: ProtobufStepCodec.DirectCloudConversationPage? = nil
        var lastFallbackReason = "not-found"
        var sawTimeout = false

        let firstCandidate = candidates[0]
        let firstTimeout: TimeInterval = page0Timeout
        let firstOutcome = try await probeDirectCloudPage0(
            cascadeId: cascadeId,
            candidate: firstCandidate,
            page0Size: page0Size,
            maxRetries: probeRetries,
            timeout: firstTimeout
        )
        var allNotFound = false
        switch firstOutcome {
        case .loaded(let winner, let page):
            matchedConversationId = winner
            firstPage = page
            if !page.steps.isEmpty || page.sawMainTrajectory {
                recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: winner)
            }
        case .unavailable(let reason, let timedOut):
            lastFallbackReason = reason
            if timedOut { sawTimeout = true }
        case .notFound(let firstDetail):
            lastFallbackReason = firstDetail
            allNotFound = firstDetail.hasPrefix("http-404") || firstDetail == "not-found"
            let remaining = Array(candidates.dropFirst())
            if !remaining.isEmpty && !directOnePlatformCloudUnsupported {
                if firstDetail.hasPrefix("http-404") && !hasCustomURLSessionOverride {
                    let multiTimeout: TimeInterval = isBackgroundPreload ? 6.0 : 10.0
                    let restOutcomes = try await withThrowingTaskGroup(of: DirectCloudSinglePage0Outcome.self) { group in
                        for cand in remaining {
                            group.addTask {
                                try await self.probeDirectCloudPage0(
                                    cascadeId: cascadeId,
                                    candidate: cand,
                                    page0Size: page0Size,
                                    maxRetries: probeRetries,
                                    timeout: multiTimeout
                                )
                            }
                        }
                        var collected: [DirectCloudSinglePage0Outcome] = []
                        while let next = try await group.next() {
                            if case .loaded(let winner, let pg) = next {
                                group.cancelAll()
                                if !pg.steps.isEmpty || pg.sawMainTrajectory {
                                    recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: winner)
                                }
                                return [next]
                            }
                            collected.append(next)
                        }
                        return collected
                    }
                    for outcome in restOutcomes {
                        switch outcome {
                        case .loaded(let winner, let page):
                            matchedConversationId = winner
                            firstPage = page
                            allNotFound = false
                        case .notFound(let detail):
                            lastFallbackReason = detail
                            if !detail.hasPrefix("http-404") && detail != "not-found" { allNotFound = false }
                        case .unavailable(let reason, let timedOut):
                            allNotFound = false
                            lastFallbackReason = reason
                            if timedOut { sawTimeout = true }
                        }
                    }
                } else if firstDetail.hasPrefix("http-404") || firstDetail.hasPrefix("http-400") || firstDetail == "not-found" {
                    for cand in remaining {
                        if Task.isCancelled { throw CancellationError() }
                        let outcome = try await probeDirectCloudPage0(
                            cascadeId: cascadeId,
                            candidate: cand,
                            page0Size: page0Size,
                            maxRetries: probeRetries,
                            timeout: firstTimeout
                        )
                        switch outcome {
                        case .loaded(let winner, let page):
                            matchedConversationId = winner
                            firstPage = page
                            if !page.steps.isEmpty || page.sawMainTrajectory {
                                recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: winner)
                            }
                            allNotFound = false
                        case .notFound(let detail):
                            lastFallbackReason = detail
                            if !detail.hasPrefix("http-404") && detail != "not-found" { allNotFound = false }
                        case .unavailable(let reason, let timedOut):
                            allNotFound = false
                            lastFallbackReason = reason
                            if timedOut { sawTimeout = true }
                        }
                        if firstPage != nil
                            || directOnePlatformCloudUnsupported
                            || (!lastFallbackReason.hasPrefix("http-404") && !lastFallbackReason.hasPrefix("http-400") && lastFallbackReason != "not-found") {
                            break
                        }
                    }
                }
            }
        }
        if matchedConversationId == nil && allNotFound && !sawTimeout && !directOnePlatformCloudUnsupported {
            markDirectCloudCascadeMissing(cascadeId)
        }

        guard let matchedId = matchedConversationId, var page0 = firstPage else {
            if !isBackgroundPreload {
                let elapsedMs = Int(Date().timeIntervalSince(start) * 1000)
                Self.logStepSyncDiagnostic(
                    "StepSync Path0(directCloud) fallback cid=\(cidTag) reason=\(lastFallbackReason) t=\(elapsedMs)ms"
                )
            }
            return .fallback(reason: lastFallbackReason, timedOut: sawTimeout)
        }

        var stepsByIndex: [Int: CascadeStep] = [:]
        var minPage0Index = Int.max
        for step in page0.steps {
            stepsByIndex[step.stepIndex] = step
            if step.stepIndex < minPage0Index {
                minPage0Index = step.stepIndex
            }
        }

        if stepsByIndex.isEmpty && !isBackgroundPreload && (knownStepCount > 0 || !page0.sawMainTrajectory) {
            let unpagedBody = ProtobufStepCodec.encodeGetConversationRequest(
                conversationId: matchedId,
                pageToken: nil,
                pageSize: nil,
                trajectoryVerbosity: 2
            )
            if let unpagedRes = try? await callDirectOnePlatformUnary(
                rpcMethod: "GetConversation",
                requestBody: unpagedBody,
                timeoutInterval: 45.0,
                allowNotFoundOn400: false
            ), case let .ok(unpagedPayload) = unpagedRes {
                let unpagedPage = ProtobufStepCodec.decodeGetConversationResponse(unpagedPayload, cascadeId: cascadeId)
                if !unpagedPage.steps.isEmpty || unpagedPage.sawMainTrajectory {
                    recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: matchedId)
                    page0 = unpagedPage
                    for step in unpagedPage.steps {
                        stepsByIndex[step.stepIndex] = step
                        if step.stepIndex < minPage0Index {
                            minPage0Index = step.stepIndex
                        }
                    }
                }
            }
            if stepsByIndex.isEmpty && knownStepCount > 0 {
                let streamedSteps = await tryFetchDirectCloudStreamSnapshot(
                    cascadeId: matchedId,
                    knownStepCount: knownStepCount,
                    timeoutSeconds: 25.0,
                    onPartialSteps: onPartialSteps
                )
                if !streamedSteps.isEmpty {
                    let elapsedMs = Int(Date().timeIntervalSince(start) * 1000)
                    Self.logStepSyncDiagnostic(
                        "StepSync Path0(directCloudStream) OK cid=\(cidTag) steps=\(streamedSteps.count) t=\(elapsedMs)ms"
                    )
                    return .loaded(SingleInstanceFetchOutcome(steps: streamedSteps, authoritativeEmpty: false))
                }
            }
        }

        // Fast incremental tail merge: when `existingSteps` already holds `[0 ..< minPage0Index]`,
        // reuse the cached prefix immediately with 0 extra older-page RPCs!
        let canMergeExistingPrefix = hasContiguousExisting
            && minPage0Index != Int.max
            && minPage0Index <= existingSteps.count
            && (page0.totalLength ?? existingSteps.count) >= existingSteps.count
        if canMergeExistingPrefix {
            for cached in existingSteps where stepsByIndex[cached.stepIndex] == nil {
                if let total = page0.totalLength, cached.stepIndex >= total { continue }
                stepsByIndex[cached.stepIndex] = cached
            }
        }

        if stepsByIndex.isEmpty {
            if page0.sawMainTrajectory && (page0.totalLength == 0 || page0.totalLength == nil) && page0.nextPageToken.isEmpty && knownStepCount == 0 {
                if !isBackgroundPreload {
                    let elapsedMs = Int(Date().timeIntervalSince(start) * 1000)
                    Self.logStepSyncDiagnostic(
                        "StepSync Path0(directCloud) OK cid=\(cidTag) pages=1 steps=0 authEmpty=true t=\(elapsedMs)ms"
                    )
                }
                return .loaded(SingleInstanceFetchOutcome(steps: [], authoritativeEmpty: true))
            }
            if !isBackgroundPreload {
                let elapsedMs = Int(Date().timeIntervalSince(start) * 1000)
                Self.logStepSyncDiagnostic(
                    "StepSync Path0(directCloud) fallback cid=\(cidTag) reason=empty-page0 t=\(elapsedMs)ms"
                )
            }
            return .fallback(reason: "empty-page0", timedOut: false)
        }

        var pagesFetched = 1
        var nextToken = canMergeExistingPrefix ? "" : page0.nextPageToken
        if !isBackgroundPreload,
           let onPartialStatus,
           (page0.runStatus != nil || page0.totalLength != nil) {
            await onPartialStatus(page0.runStatus, page0.totalLength)
        }
        if !nextToken.isEmpty, let onPartialSteps {
            let page0Sorted = stepsByIndex.values.sorted { $0.stepIndex < $1.stepIndex }
            if page0Sorted.contains(where: \.hasRenderableChatContent) {
                await onPartialSteps(page0Sorted)
            }
        }

        if !nextToken.isEmpty && !isBackgroundPreload {
            var extraFetched = 0
            while !nextToken.isEmpty {
                if Task.isCancelled { throw CancellationError() }
                let hasUserTurnOrOrigin = stepsByIndex[0] != nil
                    || stepsByIndex.values.contains(where: { $0.type == .userInput })
                let hasAnyRenderable = stepsByIndex.values.contains(where: \.hasRenderableChatContent)
                let dynamicMaxExtraPages = (!hasUserTurnOrOrigin || !hasAnyRenderable) ? 6 : 2
                if extraFetched >= dynamicMaxExtraPages { break }
                extraFetched += 1
                do {
                    let nextBody = ProtobufStepCodec.encodeGetConversationRequest(
                        conversationId: matchedId,
                        pageToken: nextToken,
                        pageSize: 250,
                        trajectoryVerbosity: 2
                    )
                    let nextRes = try await callDirectOnePlatformUnary(
                        rpcMethod: "GetConversation",
                        requestBody: nextBody,
                        timeoutInterval: 25.0,
                        allowNotFoundOn400: false
                    )
                    guard case let .ok(olderPayload) = nextRes else { break }
                    let olderPage = ProtobufStepCodec.decodeGetConversationResponse(olderPayload, cascadeId: cascadeId)
                    pagesFetched += 1
                    for step in olderPage.steps {
                        if stepsByIndex[step.stepIndex] == nil {
                            stepsByIndex[step.stepIndex] = step
                        }
                    }
                    if olderPage.nextPageToken == nextToken {
                        break
                    }
                    nextToken = olderPage.nextPageToken
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                        throw CancellationError()
                    }
                    // Preserve already-loaded latest page steps even if older page backfill fails.
                    break
                }
            }
        }

        let sortedSteps = stepsByIndex.values.sorted { $0.stepIndex < $1.stepIndex }
        if !isBackgroundPreload {
            let elapsedMs = Int(Date().timeIntervalSince(start) * 1000)
            Self.logStepSyncDiagnostic(
                "StepSync Path0(directCloud) OK cid=\(cidTag) qualified=\(matchedId.contains("/")) pages=\(pagesFetched) steps=\(sortedSteps.count) total=\(page0.totalLength ?? sortedSteps.count) more=\(!nextToken.isEmpty) t=\(elapsedMs)ms"
            )
        }
        return .loaded(SingleInstanceFetchOutcome(steps: sortedSteps, authoritativeEmpty: false))
    }

    /// Fetches the complete trajectory for a live or historical session using upstream `GetCascadeTrajectorySteps`,
    /// waking dormant trajectories via `LoadTrajectory`, falling back to `GetCascadeTrajectory` / Binary Protobuf,
    /// and failing over across reachable Cloud Relay instances when a conversation lives in a peer window.
    public func fetchAllTrajectorySteps(
        cascadeId: String,
        knownStepCount: Int = 0,
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil,
        existingSteps: [CascadeStep] = [],
        isBackgroundPreload: Bool = false,
        preferTailOnly: Bool = false,
        onPartialSteps: (@Sendable ([CascadeStep]) async -> Void)? = nil,
        onPartialStatus: (@Sendable (CortexStepStatus?, Int?) async -> Void)? = nil
    ) async throws -> [CascadeStep] {
        let allowNonCriticalRepair = !isBackgroundPreload
        let isRemoteCloud = isKnownCloudCascade(cascadeId, isCloudHint: isCloud)

        // Direct OnePlatform Cloud fast-path (`aicode.clients6.google.com` -> `GetConversation`):
        // Matches Chrome Remote Control's 1-hop binary Protobuf fetch directly from Google Cloud,
        // completely bypassing the Mac mini Relay tunnel (and working even if all Desktop Macs are offline).
        if channel == .cloudRelay && isRemoteCloud {
            let directOutcome = try await fetchStepsViaDirectOnePlatformCloud(
                cascadeId: cascadeId,
                knownStepCount: knownStepCount,
                existingSteps: existingSteps,
                isBackgroundPreload: isBackgroundPreload,
                onPartialSteps: onPartialSteps,
                onPartialStatus: onPartialStatus
            )
            switch directOutcome {
            case .loaded(let outcome):
                return outcome.steps
            case .fallback(let reason, let timedOut):
                if reason == "no-cookie" || reason.hasPrefix("auth-401") {
                    throw AntigravityRPCError.unauthorized(
                        "Google Sign-In session expired while loading this Cloud conversation. Please sign in again."
                    )
                }
                if timedOut || reason == "timeout" {
                    throw AntigravityRPCError.httpError(
                        statusCode: 504,
                        body: "Antigravity Cloud timed out while loading this conversation. Tap Retry — cold Cloud conversations may need an extra moment to wake up."
                    )
                }
                if !shouldFallbackCloudToDesktopRelay() {
                    if reason.hasPrefix("auth-403") {
                        // Google OnePlatform returns HTTP 401 (UNAUTHENTICATED) for expired sessions/cookies,
                        // whereas HTTP 403 (PERMISSION_DENIED) on GetConversation indicates resource-level denial
                        // (e.g. deleted Cloud Automation/conversation or mismatched ID). Do NOT trigger global re-auth
                        // unless the session has never been verified AND the error explicitly states auth expiration.
                        if lastDirectCloudVerifiedAt == nil && Self.isExplicitSessionAuthExpired403Reason(reason) {
                            throw AntigravityRPCError.unauthorized(
                                "Google Cloud session authorization failed (403) while loading this conversation. Please sign in to Google again."
                            )
                        }
                        throw AntigravityRPCError.httpError(
                            statusCode: 403,
                            body: Self.formatDirectCloud403ConversationError(
                                operation: "loading this conversation",
                                reason: reason
                            )
                        )
                    }
                    if reason.hasPrefix("http-404") || reason == "not-found" {
                        throw AntigravityRPCError.httpError(
                            statusCode: 404,
                            body: "This Cloud conversation could not be found on Antigravity Cloud (\(reason))."
                        )
                    }
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "Could not load conversation from Antigravity Cloud (\(reason)). Tap Retry to reload."
                    )
                }
            }
        }

        let pinnedTarget = (channel == .cloudRelay) ? pinnedInstance(for: cascadeId) : nil
        let primaryTarget: String? = {
            if channel == .cloudRelay {
                return selectReachableRelayUuid(
                    preferred: pinnedTarget ?? instanceUuidOverride,
                    allowCrossHostFailover: isRemoteCloud
                )
            }
            return instanceUuidOverride
        }()

        var primaryError: Error? = nil
        if channel != .cloudRelay || primaryTarget != nil {
            if !isRemoteCloud && existingSteps.count >= 2 {
                do {
                    if let incremental = try await tryFetchIncrementalBinaryDelta(
                        cascadeId: cascadeId,
                        existingSteps: existingSteps,
                        knownStepCount: knownStepCount,
                        targetUuid: primaryTarget,
                        allowNonCriticalRepair: allowNonCriticalRepair
                    ), !incremental.isEmpty {
                        let wakeKey = "\(primaryTarget ?? "direct")|\(cascadeId)"
                        wokenInstanceCascadeKeys.insert(wakeKey)
                        return incremental
                    }
                } catch let AntigravityRPCError.unauthorized(msg) {
                    throw AntigravityRPCError.unauthorized(msg)
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    // Fall through to full fetch below
                }
            }
            do {
                let outcome = try await fetchStepsFromSingleInstanceOutcome(
                    cascadeId: cascadeId,
                    knownStepCount: knownStepCount,
                    isCloud: isRemoteCloud,
                    targetUuid: primaryTarget,
                    allowNonCriticalRepair: allowNonCriticalRepair,
                    existingStepsCount: existingSteps.count,
                    isBackgroundPreload: isBackgroundPreload,
                    isPeerProbe: false,
                    preferTailOnly: preferTailOnly,
                    onPartialSteps: onPartialSteps
                )
                if !outcome.steps.isEmpty {
                    recordPinnedInstance(for: cascadeId, instanceUuid: primaryTarget)
                    return outcome.steps
                }
                if isRemoteCloud && outcome.authoritativeEmpty {
                    recordPinnedInstance(for: cascadeId, instanceUuid: primaryTarget)
                    return []
                }
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                primaryError = error
            }
        } else {
            primaryError = AntigravityRPCError.httpError(
                statusCode: 503,
                body: "Selected Antigravity Desktop host is offline"
            )
        }

        // Multi-window Cloud Relay failover:
        // - For local conversations: ONLY probe peer windows on the SAME Mac (`sameHostFamily`).
        // - For Antigravity Cloud (`isRemoteCloud`): any reachable host can proxy remote steps.
        if channel == .cloudRelay {
            var probedUuids = Set<String>()
            if let primaryTarget {
                probedUuids.insert(primaryTarget)
            }

            for pass in 0..<2 {
                let instancesToSearch: [RelayInstanceInfo]
                if pass == 0 {
                    instancesToSearch = cachedRelayInstances
                } else {
                    if isBackgroundPreload { break }
                    let isClientCloudStreamTimeout: Bool = {
                        guard isRemoteCloud,
                              let err = primaryError,
                              case let AntigravityRPCError.httpError(code, body) = err else {
                            return false
                        }
                        return code == 504 && body.contains(Self.cloudStreamTimeoutDiagnosticPrefix)
                    }()
                    let shouldRefreshInstances: Bool = {
                        if isClientCloudStreamTimeout { return false }
                        if cachedRelayInstances.isEmpty { return true }
                        if !isRemoteCloud && primaryError == nil { return true }
                        if let err = primaryError, case let AntigravityRPCError.httpError(code, _) = err {
                            return code == 502 || code == 503 || code == 504
                                || ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err)
                                || (!isRemoteCloud && code == 404)
                        }
                        return false
                    }()
                    guard shouldRefreshInstances,
                          let refreshedRaw = try? await listRelayInstances(timeoutInterval: 4.0),
                          !refreshedRaw.isEmpty else {
                        break
                    }
                    let refreshed = self.applyHealthCooldowns(to: refreshedRaw, respectDeadCooldown: true)
                    self.cachedRelayInstances = refreshed
                    instancesToSearch = refreshed
                }

                guard !instancesToSearch.isEmpty else { continue }
                let seedUuid = primaryTarget
                    ?? instanceUuidOverride
                    ?? resolvedInstanceUuid
                    ?? (instanceUuidOverride == nil && !Self.isWildcardRelayIdentifier(targetInstanceIdentifier) ? targetInstanceIdentifier : nil)
                let familySeed = instancesToSearch.first(where: { $0.uuid == seedUuid })?.name
                    ?? (instanceUuidOverride == nil
                        ? (resolvedInstanceUuid.flatMap { resId in instancesToSearch.first(where: { $0.uuid == resId })?.name }
                            ?? (!Self.isWildcardRelayIdentifier(targetInstanceIdentifier) ? targetInstanceIdentifier : ""))
                        : "")
                let now = Date()
                let peerCandidates = instancesToSearch
                    .filter { inst in
                        guard inst.status.isReachable
                            && !probedUuids.contains(inst.uuid)
                            && !self.isRelayInstanceInDeadCooldown(inst.uuid, now: now)
                            && !self.isRelayInstanceInTimeoutCooldown(inst.uuid, now: now) else {
                            return false
                        }
                        if isRemoteCloud { return true }
                        return inst.uuid == seedUuid || (!familySeed.isEmpty && inst.sameHostFamily(as: familySeed))
                    }
                    .sorted { lhs, rhs in
                        let lFam = !familySeed.isEmpty && lhs.sameHostFamily(as: familySeed)
                        let rFam = !familySeed.isEmpty && rhs.sameHostFamily(as: familySeed)
                        if lFam != rFam { return lFam && !rFam }
                        return lhs.uuid < rhs.uuid
                    }
                for peer in peerCandidates {
                    probedUuids.insert(peer.uuid)
                }

                // Probe multi-window peers in parallel batches of up to 3, cancelling losers on first hit.
                var batchStart = 0
                while batchStart < peerCandidates.count {
                    let batchEnd = min(batchStart + 3, peerCandidates.count)
                    let batch = Array(peerCandidates[batchStart..<batchEnd])
                    batchStart = batchEnd

                    if batch.count == 1, let peer = batch.first {
                        do {
                            let peerOutcome = try await fetchStepsFromSingleInstanceOutcome(
                                cascadeId: cascadeId,
                                knownStepCount: knownStepCount,
                                isCloud: isRemoteCloud,
                                targetUuid: peer.uuid,
                                allowNonCriticalRepair: allowNonCriticalRepair,
                                existingStepsCount: existingSteps.count,
                                isBackgroundPreload: isBackgroundPreload,
                                isPeerProbe: true,
                                preferTailOnly: preferTailOnly,
                                onPartialSteps: onPartialSteps
                            )
                            if !peerOutcome.steps.isEmpty {
                                recordPinnedInstance(for: cascadeId, instanceUuid: peer.uuid)
                                if instanceUuidOverride == nil && !isRemoteCloud {
                                    self.resolvedInstanceUuid = peer.uuid
                                }
                                return peerOutcome.steps
                            }
                            if isRemoteCloud && peerOutcome.authoritativeEmpty {
                                recordPinnedInstance(for: cascadeId, instanceUuid: peer.uuid)
                                return []
                            }
                        } catch let AntigravityRPCError.unauthorized(msg) {
                            throw AntigravityRPCError.unauthorized(msg)
                        } catch is CancellationError {
                            throw CancellationError()
                        } catch {
                            if primaryError == nil || primaryTarget == nil {
                                primaryError = error
                            }
                        }
                        continue
                    }

                    let groupResult: (matched: (uuid: String, outcome: SingleInstanceFetchOutcome)?, firstErr: Error?) = try await withThrowingTaskGroup(of: PeerProbeOutcome.self) { group in
                        for peer in batch {
                            let peerUuid = peer.uuid
                            group.addTask {
                                do {
                                    let peerOutcome = try await self.fetchStepsFromSingleInstanceOutcome(
                                        cascadeId: cascadeId,
                                        knownStepCount: knownStepCount,
                                        isCloud: isRemoteCloud,
                                        targetUuid: peerUuid,
                                        allowNonCriticalRepair: allowNonCriticalRepair,
                                        existingStepsCount: existingSteps.count,
                                        isBackgroundPreload: isBackgroundPreload,
                                        isPeerProbe: true,
                                        preferTailOnly: preferTailOnly,
                                        onPartialSteps: onPartialSteps
                                    )
                                    if !peerOutcome.steps.isEmpty || (isRemoteCloud && peerOutcome.authoritativeEmpty) {
                                        return .matched(uuid: peerUuid, outcome: peerOutcome)
                                    }
                                    return .empty
                                } catch let AntigravityRPCError.unauthorized(msg) {
                                    throw AntigravityRPCError.unauthorized(msg)
                                } catch is CancellationError {
                                    return .empty
                                } catch {
                                    return .failed(error)
                                }
                            }
                        }
                        var firstErr: Error? = nil
                        for try await result in group {
                            switch result {
                            case .matched(let uuid, let outcome):
                                group.cancelAll()
                                return ((uuid, outcome), nil)
                            case .failed(let err):
                                if firstErr == nil { firstErr = err }
                            case .empty:
                                break
                            }
                        }
                        return (nil, firstErr)
                    }
                    if let firstErr = groupResult.firstErr, (primaryError == nil || primaryTarget == nil) {
                        primaryError = firstErr
                    }
                    if let matchedPeer = groupResult.matched {
                        recordPinnedInstance(for: cascadeId, instanceUuid: matchedPeer.uuid)
                        if !matchedPeer.outcome.steps.isEmpty && instanceUuidOverride == nil && !isRemoteCloud {
                            self.resolvedInstanceUuid = matchedPeer.uuid
                        }
                        return matchedPeer.outcome.steps
                    }
                }
            }
        }

        // Recovery for bare-UUID Cloud conversations initially classified as local (`isCloud == false`):
        // if every reachable Mac window confirmed `404: trajectory not found`, try a single 1-hop
        // Direct OnePlatform `GetConversation` lookup (`v1/default/jetski_remote_agents_3p_devbox/<uuid>`).
        if channel == .cloudRelay,
           !isRemoteCloud,
           !directOnePlatformCloudUnsupported,
           let err = primaryError,
           ProtocolCompatibilityEngine.isTrajectoryNotFoundError(err) {
            if case .loaded(let recovered) = try await fetchStepsViaDirectOnePlatformCloud(
                cascadeId: cascadeId,
                knownStepCount: knownStepCount,
                existingSteps: existingSteps,
                isBackgroundPreload: isBackgroundPreload,
                onPartialSteps: onPartialSteps
            ) {
                return recovered.steps
            }
        }

        if let primaryError {
            throw primaryError
        }
        return []
    }

    internal final class WakeFlagBox: @unchecked Sendable {
        private let lock = NSLock()
        private var woken = false

        func markWoken() {
            lock.lock()
            woken = true
            lock.unlock()
        }

        func isWoken() -> Bool {
            lock.lock()
            defer { lock.unlock() }
            return woken
        }
    }

    internal func fetchStepsFromSingleInstance(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        targetUuid: String?,
        existingStepsCount: Int = 0,
        onPartialSteps: (@Sendable ([CascadeStep]) async -> Void)? = nil
    ) async throws -> [CascadeStep] {
        try await fetchStepsFromSingleInstanceOutcome(
            cascadeId: cascadeId,
            knownStepCount: knownStepCount,
            isCloud: isCloud,
            targetUuid: targetUuid,
            allowNonCriticalRepair: true,
            existingStepsCount: existingStepsCount,
            isBackgroundPreload: false,
            isPeerProbe: false,
            onPartialSteps: onPartialSteps
        ).steps
    }

    nonisolated private static func isTransportTimeoutError(_ error: Error?) -> Bool {
        guard let error else { return false }
        if let urlErr = error as? URLError, urlErr.code == .timedOut {
            return true
        }
        if case let AntigravityRPCError.httpError(code, _) = error, code == 504 {
            return true
        }
        let lower = error.localizedDescription.lowercased()
        return lower.contains("timed out") || lower.contains("timeout") || lower.contains("-1001")
    }

    private func fetchStepsFromSingleInstanceOutcome(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        targetUuid: String?,
        allowNonCriticalRepair: Bool,
        existingStepsCount: Int = 0,
        isBackgroundPreload: Bool = false,
        isPeerProbe: Bool = false,
        preferTailOnly: Bool = false,
        onPartialSteps: (@Sendable ([CascadeStep]) async -> Void)? = nil
    ) async throws -> SingleInstanceFetchOutcome {
        let fetchStart = Date()
        let isRemoteCloud = Self.isRemoteCloudCascade(cascadeId: cascadeId, isCloud: isCloud)
        let cidTag = String(cascadeId.prefix(28))
        let targetTag = targetUuid.map { String($0.prefix(8)) } ?? "direct"
        if !isBackgroundPreload {
            Self.logStepSyncDiagnostic(
                "StepSync start engine=Swift-URLSession cid=\(cidTag) isCloud=\(isRemoteCloud) known=\(knownStepCount) existing=\(existingStepsCount) target=\(targetTag) peer=\(isPeerProbe)"
            )
        }
        let wakeKey = "\(targetUuid ?? "direct")|\(cascadeId)"
        var lastError: Error? = nil
        var cloudStreamError: Error? = nil
        var cloudStreamTimedOut = false
        var cloudStreamSawResponse = false
        var cloudStreamWasUnsupported = false
        var didAttemptWake = false
        var didAttemptProtobuf = false
        var didAttemptAgentStream = false
        var cachedTailSteps: [CascadeStep] = []

        // Path 0 (Antigravity 2.x Cloud Primary): Remote Cloud (`v1/...`) conversations live on
        // Google's remote backend rather than local `.pb` files, so `GetCascadeTrajectorySteps` /
        // `LoadTrajectory` / `GetCascadeTrajectory` return `not_found: trajectory not found`
        // even for active Cloud chats. `StreamAgentStateUpdates` is the authoritative Antigravity 2.x
        // streaming RPC that delivers live & historical Cloud trajectories.
        if isRemoteCloud {
            didAttemptAgentStream = true
            let cloudPrimaryTimeoutSeconds: TimeInterval = isBackgroundPreload ? 5.0 : (isPeerProbe ? 6.0 : 12.0)
            let p0Start = Date()
            do {
                let streamOutcome = try await fetchStepsViaAgentStateStreamOutcome(
                    cascadeId: cascadeId,
                    isRemoteCloud: true,
                    targetUuid: targetUuid,
                    knownStepCount: knownStepCount,
                    timeoutSeconds: cloudPrimaryTimeoutSeconds,
                    isBackgroundPreload: isBackgroundPreload,
                    onPartialSteps: onPartialSteps
                )
                let p0Ms = Int(Date().timeIntervalSince(p0Start) * 1000)
                switch streamOutcome {
                case .snapshot(let steps, let authoritativeEmpty):
                    if !isBackgroundPreload {
                        Self.logStepSyncDiagnostic(
                            "StepSync Path0(stream) OK cid=\(cidTag) target=\(targetTag) steps=\(steps.count) authEmpty=\(authoritativeEmpty) t=\(p0Ms)ms"
                        )
                    }
                    if !steps.isEmpty || authoritativeEmpty {
                        wokenInstanceCascadeKeys.insert(wakeKey)
                        return SingleInstanceFetchOutcome(steps: steps, authoritativeEmpty: authoritativeEmpty)
                    }
                case .unsupported:
                    cloudStreamWasUnsupported = true
                    if !isBackgroundPreload {
                        Self.logStepSyncDiagnostic("StepSync Path0(stream) unsupported cid=\(cidTag) target=\(targetTag) t=\(p0Ms)ms")
                    }
                case .noData(let err, let timedOut, let sawStreamResponse):
                    cloudStreamTimedOut = timedOut
                    cloudStreamSawResponse = sawStreamResponse
                    if let err, !ProtocolCompatibilityEngine.isMethodUnimplementedError(err) {
                        lastError = err
                        cloudStreamError = err
                    }
                    if !isBackgroundPreload {
                        let errSummary = err.map { String($0.localizedDescription.prefix(120)) } ?? "none"
                        Self.logStepSyncDiagnostic(
                            "StepSync Path0(stream) noData cid=\(cidTag) target=\(targetTag) timedOut=\(timedOut) sawResp=\(sawStreamResponse) err=\(errSummary) t=\(p0Ms)ms"
                        )
                    }
                }
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                    throw CancellationError()
                }
                if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                    cloudStreamWasUnsupported = true
                } else {
                    lastError = error
                    cloudStreamError = error
                }
                if !isBackgroundPreload {
                    let p0Ms = Int(Date().timeIntervalSince(p0Start) * 1000)
                    Self.logStepSyncDiagnostic(
                        "StepSync Path0(stream) throw cid=\(cidTag) target=\(targetTag) err=\(String(error.localizedDescription.prefix(120))) t=\(p0Ms)ms"
                    )
                }
            }

            if let deadErr = cloudStreamError ?? lastError,
               ProtocolCompatibilityEngine.isInstanceNotRegisteredError(deadErr) {
                throw deadErr
            }

            if !cloudStreamWasUnsupported && cloudStreamTimedOut && (cloudStreamSawResponse || channel == .cloudRelay) {
                throw cloudStreamError ?? AntigravityRPCError.httpError(
                    statusCode: 504,
                    body: "\(Self.cloudStreamTimeoutDiagnosticPrefix) waiting for Antigravity Desktop to hydrate Cloud trajectory history. Tap Retry."
                )
            }
        }

        // Path 1 (Default for Local PC Hosts): Binary Protobuf (`application/proto`) first.
        // Saves ~65% mobile bandwidth, avoids any server-side JSON step truncation, paints recent
        // tail steps immediately on long uncached chats, emits before JSON repair, and wakes dormant sessions.
        let protoAllowed = !isRemoteCloud && !isBinaryProtobufStepsUnsupported(for: targetUuid)
        if protoAllowed {
            didAttemptProtobuf = true
            let hostKey = capabilityHostKey(for: targetUuid)
            var tailFastPainted = false

            let tailMinSteps = (channel == .cloudRelay) ? (preferTailOnly ? 60 : 50) : 80
            let tailWindow = (channel == .cloudRelay) ? (preferTailOnly ? 48 : 32) : 48
            let shouldAttemptTailFirst = (onPartialSteps != nil || (preferTailOnly && channel == .cloudRelay))
                && existingStepsCount == 0
                && knownStepCount >= tailMinSteps
                && !stepOffsetIgnoredHosts.contains(hostKey)
            if shouldAttemptTailFirst {
                let tailOffset = max(0, knownStepCount - tailWindow)
                let tailStart = Date()
                do {
                    let tailSteps = try await fetchTrajectoryStepsProtobuf(
                        cascadeId: cascadeId,
                        startIndex: tailOffset,
                        endIndex: knownStepCount,
                        instanceUuidOverride: targetUuid,
                        allowCrossHostFailover: false,
                        allowNonCriticalRepair: allowNonCriticalRepair,
                        repairUnknownSteps: false
                    )
                    if !tailSteps.isEmpty {
                        let serverIgnoredOffset = tailOffset > 0 && (
                            tailSteps.count >= knownStepCount
                                || tailSteps.count > tailWindow + 4
                                || (tailSteps.first?.type == .userInput && tailSteps.count > tailWindow)
                        )
                        if serverIgnoredOffset {
                            stepOffsetIgnoredHosts.insert(hostKey)
                            wokenInstanceCascadeKeys.insert(wakeKey)
                            let normalized = tailSteps.enumerated().map { idx, step -> CascadeStep in
                                if step.stepIndex == idx { return step }
                                var copy = step
                                copy.stepIndex = idx
                                return copy
                            }
                            if let onPartialSteps {
                                await onPartialSteps(normalized)
                            }
                            let repaired = await repairUnrecognizedWireInteractionsIfNeeded(
                                normalized,
                                cascadeId: cascadeId,
                                instanceUuidOverride: targetUuid,
                                allowCrossHostFailover: false,
                                allowNonCriticalRepair: allowNonCriticalRepair
                            )
                            return SingleInstanceFetchOutcome(steps: repaired)
                        }
                        tailFastPainted = true
                        cachedTailSteps = tailSteps
                        wokenInstanceCascadeKeys.insert(wakeKey)
                        if !isBackgroundPreload {
                            let tailMs = Int(Date().timeIntervalSince(tailStart) * 1000)
                            Self.logStepSyncDiagnostic(
                                "StepSync Path1(tailProto) OK cid=\(cidTag) target=\(targetTag) steps=\(tailSteps.count) offset=\(tailOffset) t=\(tailMs)ms"
                            )
                        }
                        if let onPartialSteps {
                            await onPartialSteps(tailSteps)
                        }
                        if preferTailOnly
                            && channel == .cloudRelay
                            && tailSteps.contains(where: \.hasRenderableChatContent) {
                            let repairedTail = await repairUnrecognizedWireInteractionsIfNeeded(
                                tailSteps,
                                cascadeId: cascadeId,
                                instanceUuidOverride: targetUuid,
                                allowCrossHostFailover: false,
                                allowNonCriticalRepair: allowNonCriticalRepair
                            )
                            return SingleInstanceFetchOutcome(steps: repairedTail)
                        }
                    }
                } catch let AntigravityRPCError.unauthorized(msg) {
                    throw AntigravityRPCError.unauthorized(msg)
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    if Self.isBinaryProtobufUnsupportedError(error) {
                        recordBinaryProtobufStepsUnsupported(for: targetUuid)
                    }
                }
            }

            if !isBinaryProtobufStepsUnsupported(for: targetUuid) {
                var shouldWakeAndRetryProto = false
                let p1Start = Date()
                do {
                    let protoSteps = try await fetchTrajectoryStepsProtobuf(
                        cascadeId: cascadeId,
                        startIndex: 0,
                        endIndex: knownStepCount,
                        instanceUuidOverride: targetUuid,
                        allowCrossHostFailover: false,
                        allowNonCriticalRepair: allowNonCriticalRepair,
                        onDecodedBeforeRepair: onPartialSteps
                    )
                    if !protoSteps.isEmpty {
                        wokenInstanceCascadeKeys.insert(wakeKey)
                        if !isBackgroundPreload {
                            let p1Ms = Int(Date().timeIntervalSince(p1Start) * 1000)
                            Self.logStepSyncDiagnostic(
                                "StepSync Path1(proto) OK cid=\(cidTag) target=\(targetTag) steps=\(protoSteps.count) t=\(p1Ms)ms"
                            )
                        }
                        return SingleInstanceFetchOutcome(steps: protoSteps)
                    }
                    if !tailFastPainted {
                        shouldWakeAndRetryProto = knownStepCount > 0 || !wokenInstanceCascadeKeys.contains(wakeKey)
                    }
                } catch let AntigravityRPCError.unauthorized(msg) {
                    throw AntigravityRPCError.unauthorized(msg)
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    if Self.isBinaryProtobufUnsupportedError(error) {
                        recordBinaryProtobufStepsUnsupported(for: targetUuid)
                    } else {
                        lastError = error
                        if ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                            shouldWakeAndRetryProto = true
                        }
                    }
                    if !isBackgroundPreload {
                        let p1Ms = Int(Date().timeIntervalSince(p1Start) * 1000)
                        Self.logStepSyncDiagnostic(
                            "StepSync Path1(proto) fail cid=\(cidTag) target=\(targetTag) err=\(String(error.localizedDescription.prefix(120))) t=\(p1Ms)ms"
                        )
                    }
                }

                var loadTrajectoryConfirmedNotFound = false
                if shouldWakeAndRetryProto && !isBinaryProtobufStepsUnsupported(for: targetUuid) {
                    didAttemptWake = true
                    do {
                        try await loadTrajectory(cascadeId: cascadeId, isCloud: false, instanceUuidOverride: targetUuid)
                    } catch let AntigravityRPCError.unauthorized(msg) {
                        throw AntigravityRPCError.unauthorized(msg)
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch {
                        if ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                            loadTrajectoryConfirmedNotFound = true
                            lastError = error
                        }
                        // Best-effort wake; skip redundant proto retry when LoadTrajectory confirmed 404.
                    }
                    if !loadTrajectoryConfirmedNotFound {
                        do {
                            let retryProtoSteps = try await fetchTrajectoryStepsProtobuf(
                                cascadeId: cascadeId,
                                startIndex: 0,
                                endIndex: knownStepCount,
                                instanceUuidOverride: targetUuid,
                                allowCrossHostFailover: false,
                                allowNonCriticalRepair: allowNonCriticalRepair,
                                onDecodedBeforeRepair: onPartialSteps
                            )
                            if !retryProtoSteps.isEmpty {
                                wokenInstanceCascadeKeys.insert(wakeKey)
                                return SingleInstanceFetchOutcome(steps: retryProtoSteps)
                            }
                        } catch let AntigravityRPCError.unauthorized(msg) {
                            throw AntigravityRPCError.unauthorized(msg)
                        } catch is CancellationError {
                            throw CancellationError()
                        } catch {
                            if Self.isBinaryProtobufUnsupportedError(error) {
                                recordBinaryProtobufStepsUnsupported(for: targetUuid)
                            } else {
                                lastError = error
                            }
                        }
                    }
                }

                // On Cloud Relay, when BOTH Binary Protobuf `GetCascadeTrajectorySteps` AND `LoadTrajectory`
                // confirmed `404: trajectory not found` on this window, this window does not hold the trajectory.
                // Fail fast immediately (skipping 3.5s `StreamAgentStateUpdates` timeout and `Path2(json)` 404)
                // so multi-window peer failover or bare-UUID Direct Cloud recovery runs without burning ~4.5s.
                if channel == .cloudRelay,
                   loadTrajectoryConfirmedNotFound,
                   cachedTailSteps.isEmpty,
                   !isBinaryProtobufStepsUnsupported(for: targetUuid),
                   let notFoundErr = lastError,
                   ProtocolCompatibilityEngine.isTrajectoryNotFoundError(notFoundErr) {
                    throw notFoundErr
                }
            }

            // Fast-path for Antigravity 2.x local sessions:
            // 1. If Binary Protobuf returned `not_found` AFTER `LoadTrajectory`, OR
            // 2. If full Binary Protobuf timed out / failed over Cloud Relay (e.g. giant trajectory),
            // try compact `StreamAgentStateUpdates` (`PROD_UI` + empty metadata bounds) immediately
            // before burning slow unary JSON fallbacks.
            let shouldFastTryLocalStream: Bool = {
                if didAttemptWake,
                   !isBinaryProtobufStepsUnsupported(for: targetUuid),
                   let lastError,
                   ProtocolCompatibilityEngine.isTrajectoryNotFoundError(lastError) {
                    return true
                }
                return !isBackgroundPreload && (Self.isTransportTimeoutError(lastError) || !cachedTailSteps.isEmpty)
            }()
            if shouldFastTryLocalStream {
                didAttemptAgentStream = true
                let localStreamTimeout: TimeInterval = (Self.isTransportTimeoutError(lastError) || !cachedTailSteps.isEmpty) ? 6.0 : 3.5
                do {
                    let streamOutcome = try await fetchStepsViaAgentStateStreamOutcome(
                        cascadeId: cascadeId,
                        isRemoteCloud: false,
                        targetUuid: targetUuid,
                        knownStepCount: knownStepCount,
                        timeoutSeconds: localStreamTimeout,
                        isBackgroundPreload: isBackgroundPreload,
                        onPartialSteps: onPartialSteps
                    )
                    if case let .snapshot(steps, authoritativeEmpty) = streamOutcome,
                       !steps.isEmpty || authoritativeEmpty {
                        wokenInstanceCascadeKeys.insert(wakeKey)
                        if !isBackgroundPreload {
                            let totalMs = Int(Date().timeIntervalSince(fetchStart) * 1000)
                            Self.logStepSyncDiagnostic(
                                "StepSync Path1(localStream) OK cid=\(cidTag) target=\(targetTag) steps=\(steps.count) t=\(totalMs)ms"
                            )
                        }
                        return SingleInstanceFetchOutcome(steps: steps, authoritativeEmpty: authoritativeEmpty)
                    }
                } catch let AntigravityRPCError.unauthorized(msg) {
                    throw AntigravityRPCError.unauthorized(msg)
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    // Fall through to cached tail or legacy JSON fallback below.
                }
            }

            // Never discard already-painted tail steps if full unary fetch & stream fallback both failed.
            if !cachedTailSteps.isEmpty {
                if !isBackgroundPreload {
                    let totalMs = Int(Date().timeIntervalSince(fetchStart) * 1000)
                    Self.logStepSyncDiagnostic(
                        "StepSync Path1(preserveTail) OK cid=\(cidTag) target=\(targetTag) steps=\(cachedTailSteps.count) t=\(totalMs)ms"
                    )
                }
                return SingleInstanceFetchOutcome(steps: cachedTailSteps)
            }
            if let deadErr = lastError, ProtocolCompatibilityEngine.isInstanceNotRegisteredError(deadErr) {
                throw deadErr
            }
            // If Binary Protobuf, LoadTrajectory, AND StreamAgentStateUpdates all failed with 404 on a proto-capable
            // host, do not burn another RTT on doomed JSON `GetCascadeTrajectorySteps`.
            if didAttemptWake,
               didAttemptAgentStream,
               !isBinaryProtobufStepsUnsupported(for: targetUuid),
               let notFoundErr = lastError,
               ProtocolCompatibilityEngine.isTrajectoryNotFoundError(notFoundErr) {
                throw notFoundErr
            }
        }

        // Path 2: JSON (`GetCascadeTrajectorySteps` + `LoadTrajectory` + `GetCascadeTrajectory`)
        // for Cloud fallback or when Binary Protobuf is unsupported/unavailable —
        // skipping duplicate `LoadTrajectory` / Binary Protobuf calls Path 1 already executed.
        var adaptiveError: Error? = nil
        let wakeFlag = WakeFlagBox()
        let p2Start = Date()
        let adaptiveSteps: [CascadeStep]
        do {
            adaptiveSteps = try await fetchStepsViaAdaptiveJSON(
                cascadeId: cascadeId,
                knownStepCount: knownStepCount,
                isRemoteCloud: isRemoteCloud,
                targetUuid: targetUuid,
                wakeKey: wakeKey,
                initialError: lastError,
                alreadyAttemptedWake: didAttemptWake,
                alreadyAttemptedProtobuf: didAttemptProtobuf,
                allowNonCriticalRepair: allowNonCriticalRepair,
                cloudStreamSupported: isRemoteCloud && !cloudStreamWasUnsupported,
                wakeFlag: wakeFlag
            )
        } catch let AntigravityRPCError.unauthorized(msg) {
            throw AntigravityRPCError.unauthorized(msg)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                throw error
            }
            adaptiveError = error
            adaptiveSteps = []
        }

        if !adaptiveSteps.isEmpty {
            if !isBackgroundPreload {
                let p2Ms = Int(Date().timeIntervalSince(p2Start) * 1000)
                let totalMs = Int(Date().timeIntervalSince(fetchStart) * 1000)
                Self.logStepSyncDiagnostic(
                    "StepSync Path2(json) OK cid=\(cidTag) target=\(targetTag) steps=\(adaptiveSteps.count) t=\(p2Ms)ms total=\(totalMs)ms"
                )
            }
            return SingleInstanceFetchOutcome(steps: adaptiveSteps)
        } else if !isBackgroundPreload {
            let p2Ms = Int(Date().timeIntervalSince(p2Start) * 1000)
            let errSummary = adaptiveError.map { String($0.localizedDescription.prefix(120)) } ?? "none"
            Self.logStepSyncDiagnostic(
                "StepSync Path2(json) empty cid=\(cidTag) target=\(targetTag) err=\(errSummary) t=\(p2Ms)ms"
            )
        }

        // Recovery for raw-UUID local sessions misclassified as Cloud: if `cascadeId` is not a `v1/...`
        // remote path and both Cloud Path 0 & Cloud Path 2 returned 404 (not dead tunnel / not timeout),
        // try a single fast bare Binary Protobuf fetch on this host before failing over.
        if isRemoteCloud,
           !cascadeId.lowercased().hasPrefix("v1/"),
           !didAttemptProtobuf,
           !isBinaryProtobufStepsUnsupported(for: targetUuid),
           !cloudStreamTimedOut,
           !Self.isTransportTimeoutError(adaptiveError),
           adaptiveError.map({ ProtocolCompatibilityEngine.isTrajectoryNotFoundError($0) }) ?? false {
            if let localProtoSteps = try? await fetchTrajectoryStepsProtobuf(
                cascadeId: cascadeId,
                startIndex: 0,
                endIndex: knownStepCount,
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                allowNonCriticalRepair: allowNonCriticalRepair,
                onDecodedBeforeRepair: onPartialSteps
            ), !localProtoSteps.isEmpty {
                wokenInstanceCascadeKeys.insert(wakeKey)
                return SingleInstanceFetchOutcome(steps: localProtoSteps)
            }
        }

        // Path 3 (Antigravity 2.x Stream Fallback & Post-Wake Cloud Retry):
        // - For local chats: if checkpoint RPCs failed (`not_found`) or returned empty on a session
        //   with live un-checkpointed turns or SQLite-backed state, fall back to `StreamAgentStateUpdates`.
        // - For dormant Cloud chats: if `LoadTrajectory` succeeded in waking the conversation into daemon
        //   memory during Path 2 while legacy unary RPCs still returned empty/404, retry `StreamAgentStateUpdates`.
        let shouldRetryStream = (!isRemoteCloud && !didAttemptAgentStream && (adaptiveError != nil || knownStepCount > 0 || !isBackgroundPreload))
            || (isRemoteCloud && wakeFlag.isWoken())
        if shouldRetryStream {
            do {
                let streamOutcome = try await fetchStepsViaAgentStateStreamOutcome(
                    cascadeId: cascadeId,
                    isRemoteCloud: isRemoteCloud,
                    targetUuid: targetUuid,
                    knownStepCount: knownStepCount,
                    timeoutSeconds: isRemoteCloud ? 6.0 : 4.0,
                    isBackgroundPreload: isBackgroundPreload,
                    onPartialSteps: onPartialSteps
                )
                if case let .snapshot(steps, authoritativeEmpty) = streamOutcome,
                   !steps.isEmpty || authoritativeEmpty {
                    wokenInstanceCascadeKeys.insert(wakeKey)
                    return SingleInstanceFetchOutcome(steps: steps, authoritativeEmpty: authoritativeEmpty)
                }
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                // Preserve original error below.
            }
        }

        // Preserve real `StreamAgentStateUpdates` error or timeout diagnostics on Cloud sessions instead of
        // letting local-only fallback's `not_found: trajectory not found` or fallback timeout mask the true root cause.
        let adaptiveIsNotFoundOrTimeout: Bool = {
            guard let adaptiveError else { return true }
            return ProtocolCompatibilityEngine.isTrajectoryNotFoundError(adaptiveError)
                || Self.isTransportTimeoutError(adaptiveError)
        }()
        if isRemoteCloud,
           didAttemptAgentStream,
           !cloudStreamWasUnsupported,
           adaptiveIsNotFoundOrTimeout {
            if let cloudStreamError, !ProtocolCompatibilityEngine.isTrajectoryNotFoundError(cloudStreamError) {
                throw cloudStreamError
            }
            if cloudStreamTimedOut {
                throw AntigravityRPCError.httpError(
                    statusCode: 504,
                    body: "\(Self.cloudStreamTimeoutDiagnosticPrefix) waiting for Antigravity Desktop to hydrate Cloud trajectory history. Tap Retry."
                )
            }
        }

        if let adaptiveError {
            throw adaptiveError
        }
        return SingleInstanceFetchOutcome(steps: adaptiveSteps)
    }

    /// Reads the initial trajectory snapshot from Antigravity 2.x's authoritative
    /// `StreamAgentStateUpdates` server-streaming Connect-RPC (`mainTrajectoryUpdate.stepsUpdate`),
    /// using `CLIENT_TRAJECTORY_VERBOSITY_PROD_UI`, empty metadata page bounds, and tail-first
    /// `initialStepsPageBounds` + `RequestAgentStatePageUpdate` backfill.
    /// Returns `nil` when this host does not implement `StreamAgentStateUpdates` (negative-cached).
    internal func fetchStepsViaAgentStateStream(
        cascadeId: String,
        isRemoteCloud: Bool,
        targetUuid: String?,
        knownStepCount: Int = 0,
        timeoutSeconds: TimeInterval = 12.0,
        isBackgroundPreload: Bool = false,
        onPartialSteps: (@Sendable ([CascadeStep]) async -> Void)? = nil
    ) async throws -> [CascadeStep]? {
        let outcome = try await fetchStepsViaAgentStateStreamOutcome(
            cascadeId: cascadeId,
            isRemoteCloud: isRemoteCloud,
            targetUuid: targetUuid,
            knownStepCount: knownStepCount,
            timeoutSeconds: timeoutSeconds,
            isBackgroundPreload: isBackgroundPreload,
            onPartialSteps: onPartialSteps
        )
        switch outcome {
        case .unsupported:
            return nil
        case .snapshot(let steps, _):
            return steps
        case .noData(let err, _, _):
            if let err { throw err }
            return []
        }
    }

    private func fetchStepsViaAgentStateStreamOutcome(
        cascadeId: String,
        isRemoteCloud: Bool,
        targetUuid: String?,
        knownStepCount: Int = 0,
        timeoutSeconds: TimeInterval = 12.0,
        isBackgroundPreload: Bool = false,
        onPartialSteps: (@Sendable ([CascadeStep]) async -> Void)? = nil
    ) async throws -> AgentStateStreamOutcome {
        let initialProfile = capabilityProfile(forHostKey: capabilityHostKey(for: targetUuid))
        if initialProfile.isMethodKnownUnsupported("StreamAgentStateUpdates") {
            return .unsupported
        }

        let initialStripped = initialProfile.strippedFieldsByMethod["StreamAgentStateUpdates"] ?? []
        var legacyBackendQueue: [String?] = [nil]
        if isRemoteCloud && !Self.isStreamFieldStripped(initialStripped, camelName: "backend", snakeName: "backend") {
            legacyBackendQueue.append("backend")
        } else if isRemoteCloud && !Self.isStreamFieldStripped(initialStripped, camelName: "backendType", snakeName: "backend_type") {
            legacyBackendQueue.append("backendType")
        }

        var lastError: Error? = nil
        var variantIndex = 0
        var appendedBackendTypeFallback = false
        var allowTailPagingForCanonical = knownStepCount >= 60
            && onPartialSteps != nil
            && !isBackgroundPreload
            && !initialProfile.isMethodKnownUnsupported("RequestAgentStatePageUpdate")

        while variantIndex < legacyBackendQueue.count {
            let legacyBackendField = legacyBackendQueue[variantIndex]
            let isLastVariant = (variantIndex == legacyBackendQueue.count - 1)
            variantIndex += 1

            var fieldStripRetries = 0
            var shouldBreakAllVariants = false
            var shouldReturnTimedOut = false
            var sawAnyStreamResponse = false

            while fieldStripRetries <= 4 {
                let currentProfile = capabilityProfile(forHostKey: capabilityHostKey(for: targetUuid))
                let currentStripped = currentProfile.strippedFieldsByMethod["StreamAgentStateUpdates"] ?? []
                let subscriberId = "pocket-\(UUID().uuidString.lowercased())"
                let canUsePageBounds = legacyBackendField == nil
                    && allowTailPagingForCanonical
                    && !currentProfile.isMethodKnownUnsupported("RequestAgentStatePageUpdate")
                    && !Self.isStreamFieldStripped(currentStripped, camelName: "initialStepsPageBounds", snakeName: "initial_steps_page_bounds")
                let activeTailStartIndex: Int? = {
                    guard canUsePageBounds, knownStepCount >= 60 else { return nil }
                    let start = max(0, knownStepCount - 50)
                    return start > 0 ? start : nil
                }()
                // Do not send a `[0, 1)` metadata probe when `knownStepCount == 0`: over high-RTT
                // Cloud Relay links (~3.5s/RTT), probing adds 1-2 extra sequential round trips.
                // Cloud conversations now take the direct OnePlatform `GetConversation` fast-path
                // above; Relay fallback streams fetch in a single RTT.
                let activeTailEndExclusive: Int? = nil
                let variant = Self.buildAgentStateUpdatesRequestBody(
                    cascadeId: cascadeId,
                    subscriberId: subscriberId,
                    strippedFields: currentStripped,
                    tailStartIndex: activeTailStartIndex,
                    tailEndIndexExclusive: activeTailEndExclusive,
                    legacyBackendField: legacyBackendField
                )

                do {
                    let result = try await readAgentStateSnapshotOnce(
                        cascadeId: cascadeId,
                        subscriberId: subscriberId,
                        requestPayload: variant,
                        isRemoteCloud: isRemoteCloud,
                        knownStepCount: knownStepCount,
                        activeTailStartIndex: activeTailStartIndex,
                        activeTailEndExclusive: activeTailEndExclusive,
                        targetUuid: targetUuid,
                        timeoutSeconds: timeoutSeconds,
                        onPartialSteps: onPartialSteps
                    )
                    if result.needsTailOvershootRetry {
                        allowTailPagingForCanonical = false
                        fieldStripRetries += 1
                        continue
                    }
                    if !result.steps.isEmpty {
                        mutateCapabilityProfile(for: targetUuid) { p in
                            p.recordMethodSupported("StreamAgentStateUpdates")
                        }
                        return .snapshot(steps: result.steps, authoritativeEmpty: false)
                    }
                    if result.timedOut {
                        shouldReturnTimedOut = true
                        shouldBreakAllVariants = true
                        if result.sawMainTrajectory || currentProfile.supportedMethods.contains("StreamAgentStateUpdates") {
                            sawAnyStreamResponse = true
                        }
                        break
                    }
                    let isSnapshotReportedEmpty = result.steps.isEmpty
                        && (result.reportedTotalLength == 0
                            || (result.reportedTotalLength == nil
                                && knownStepCount == 0
                                && activeTailStartIndex == nil
                                && activeTailEndExclusive == nil))
                    if result.settledByEmptyGrace && result.sawMainTrajectory && isSnapshotReportedEmpty && knownStepCount == 0 {
                        mutateCapabilityProfile(for: targetUuid) { p in
                            p.recordMethodSupported("StreamAgentStateUpdates")
                        }
                        return .snapshot(steps: [], authoritativeEmpty: true)
                    }
                    if result.sawMainTrajectory && isSnapshotReportedEmpty {
                        if !isRemoteCloud || isLastVariant {
                            mutateCapabilityProfile(for: targetUuid) { p in
                                p.recordMethodSupported("StreamAgentStateUpdates")
                            }
                            return .snapshot(steps: [], authoritativeEmpty: knownStepCount == 0)
                        }
                        // Server closed Variant #1 cleanly with `totalLength: 0` EOF: probe legacy `backend` variant.
                        break
                    }
                    // Closed cleanly with 0 frames and no error: do not burn another stream on legacy `backend`.
                    if lastError == nil {
                        shouldBreakAllVariants = true
                    }
                    break
                } catch let AntigravityRPCError.unauthorized(msg) {
                    throw AntigravityRPCError.unauthorized(msg)
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                        throw CancellationError()
                    }
                    if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                        if let deadUuid = targetUuid {
                            markRelayInstanceDead(deadUuid, reasonIsUnregistered: true)
                        }
                        lastError = error
                        shouldBreakAllVariants = true
                        break
                    }
                    if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                        mutateCapabilityProfile(for: targetUuid) { p in
                            p.recordMethodUnsupported("StreamAgentStateUpdates")
                        }
                        return .unsupported
                    }
                    var unknownField: String? = nil
                    if case let AntigravityRPCError.httpError(_, body) = error,
                       let parsedField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body) {
                        unknownField = parsedField
                        mutateCapabilityProfile(for: targetUuid) { p in
                            p.recordStrippedField(parsedField, forMethod: "StreamAgentStateUpdates")
                        }
                    }
                    lastError = error
                    if legacyBackendField == nil,
                       let unknownField,
                       Self.isOptionalAgentStateRequestField(unknownField),
                       fieldStripRetries < 4 {
                        fieldStripRetries += 1
                        continue
                    }
                    if isRemoteCloud,
                       unknownField?.caseInsensitiveCompare("backend") == .orderedSame,
                       !appendedBackendTypeFallback,
                       !Self.isStreamFieldStripped(currentStripped, camelName: "backendType", snakeName: "backend_type") {
                        appendedBackendTypeFallback = true
                        legacyBackendQueue.append("backendType")
                    }
                    let shouldTryNext: Bool = {
                        if case let AntigravityRPCError.httpError(code, body) = error {
                            return unknownField != nil
                                || ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(statusCode: code, body: body)
                        }
                        return false
                    }()
                    if !shouldTryNext {
                        shouldBreakAllVariants = true
                    }
                    break
                }
            }

            if shouldReturnTimedOut {
                return .noData(lastError: lastError, timedOut: true, sawStreamResponse: sawAnyStreamResponse)
            }
            if shouldBreakAllVariants {
                break
            }
        }
        return .noData(lastError: lastError, timedOut: false, sawStreamResponse: false)
    }

    private struct AgentStateSnapshotReadResult: Sendable {
        let steps: [CascadeStep]
        let sawMainTrajectory: Bool
        let reportedTotalLength: Int?
        let timedOut: Bool
        let settledByEmptyGrace: Bool
        let needsTailOvershootRetry: Bool
    }

    private func readAgentStateSnapshotOnce(
        cascadeId: String,
        subscriberId: String,
        requestPayload: [String: JSONValue],
        isRemoteCloud: Bool,
        knownStepCount: Int,
        activeTailStartIndex: Int?,
        activeTailEndExclusive: Int?,
        targetUuid: String?,
        timeoutSeconds: TimeInterval,
        onPartialSteps: (@Sendable ([CascadeStep]) async -> Void)? = nil
    ) async throws -> AgentStateSnapshotReadResult {
        let stream = try subscribeEnvelopeStream(
            method: "StreamAgentStateUpdates",
            requestPayload: requestPayload,
            instanceUuidOverride: targetUuid,
            allowCrossHostFailover: isRemoteCloud
        )
        let isMetadataProbe = (activeTailStartIndex == nil && activeTailEndExclusive != nil)

        enum FrameAction: Sendable {
            case completeNow
            case requestPageRange(startIndex: Int, endIndexExclusive: Int, isProbeFallbackOnFailure: Bool)
            case emitPartial(steps: [CascadeStep], backfillStartIndex: Int?, backfillEndExclusive: Int?, settleWindowSeconds: TimeInterval?)
            case requestTailOvershootExpand(totalLen: Int)
            case armEmptyZeroGrace
            case keepWaiting
        }

        final class SnapshotState: @unchecked Sendable {
            private let lock = NSLock()
            private var stepsByIndex: [Int: CascadeStep] = [:]
            private var reportedTotalLength: Int? = nil
            private var sawMainTrajectory: Bool = false
            private var settleTask: Task<Void, Never>? = nil
            private var emptyGraceArmed: Bool = false
            private var settledByEmptyGrace: Bool = false
            private var outerTimedOut: Bool = false
            private var didRequestTailSlice: Bool = false
            private var didRequestFullBackfill: Bool = false
            private var backfillFailed: Bool = false
            private var needsTailOvershootRetry: Bool = false
            private var lastPartialEmitTime: TimeInterval = 0

            func apply(
                _ update: AgentStateStepsUpdate,
                isRemoteCloud: Bool,
                knownStepCount: Int,
                activeTailStartIndex: Int?,
                isMetadataProbe: Bool,
                hasPartialCallback: Bool
            ) -> FrameAction {
                lock.lock()
                defer { lock.unlock() }
                if update.hasMainTrajectoryUpdate {
                    sawMainTrajectory = true
                }
                if let total = update.totalLength {
                    reportedTotalLength = total
                }
                for step in update.steps {
                    stepsByIndex[step.stepIndex] = step
                }
                if let total = reportedTotalLength, total >= 0 {
                    stepsByIndex = stepsByIndex.filter { $0.key < total }
                }
                if !stepsByIndex.isEmpty {
                    emptyGraceArmed = false
                    if let total = reportedTotalLength {
                        if stepsByIndex.count >= total {
                            return .completeNow
                        }
                    } else {
                        return .completeNow
                    }

                    // Metadata-probe Phase 1: Frame 1 returned only Step 0 + exact `totalLength`.
                    // Do not flash Step 0 alone; immediately pull the latest 40 steps (or all if <= 50).
                    if isMetadataProbe,
                       !didRequestTailSlice,
                       let total = reportedTotalLength,
                       total > 1,
                       stepsByIndex.count <= 1 {
                        didRequestTailSlice = true
                        let pageStart = total <= 50 ? 0 : max(0, total - 40)
                        if pageStart == 0 {
                            didRequestFullBackfill = true
                        }
                        return .requestPageRange(
                            startIndex: pageStart,
                            endIndexExclusive: total,
                            isProbeFallbackOnFailure: true
                        )
                    }

                    let sorted: [CascadeStep]
                    let now = Date().timeIntervalSince1970
                    if hasPartialCallback && (lastPartialEmitTime == 0 || (now - lastPartialEmitTime) >= 0.06) {
                        lastPartialEmitTime = now
                        sorted = stepsByIndex.values.sorted { $0.stepIndex < $1.stepIndex }
                    } else {
                        sorted = []
                    }

                    var backfillStart: Int? = nil
                    var backfillEnd: Int? = nil
                    var customSettle: TimeInterval? = nil
                    if (activeTailStartIndex != nil || (isMetadataProbe && didRequestTailSlice)),
                       !didRequestFullBackfill,
                       let total = reportedTotalLength,
                       stepsByIndex.count < total {
                        didRequestFullBackfill = true
                        backfillStart = 0
                        backfillEnd = total
                        if isMetadataProbe && total > 50 {
                            // Tail 40 steps are already painted; keep Phase 2 full-history backfill bounded
                            // so multi-MB Cloud chats settle smoothly instead of stalling.
                            customSettle = 2.5
                        }
                    }
                    let effectiveSettle: TimeInterval? = {
                        if let customSettle { return customSettle }
                        if didRequestFullBackfill && !backfillFailed { return -1 } // sentinel for backfillSettleSeconds
                        return nil
                    }()
                    return .emitPartial(
                        steps: sorted,
                        backfillStartIndex: backfillStart,
                        backfillEndExclusive: backfillEnd,
                        settleWindowSeconds: effectiveSettle
                    )
                }
                if isMetadataProbe,
                   let total = reportedTotalLength,
                   total > 0,
                   !didRequestTailSlice {
                    didRequestTailSlice = true
                    let pageStart = total <= 50 ? 0 : max(0, total - 40)
                    if pageStart == 0 {
                        didRequestFullBackfill = true
                    }
                    return .requestPageRange(
                        startIndex: pageStart,
                        endIndexExclusive: total,
                        isProbeFallbackOnFailure: true
                    )
                }
                if let tailStart = activeTailStartIndex,
                   let total = reportedTotalLength,
                   total > 0,
                   total <= tailStart,
                   !didRequestFullBackfill {
                    didRequestFullBackfill = true
                    return .requestTailOvershootExpand(totalLen: total)
                }
                // Proto3 JSON (`application/json+protobuf`) omits default scalar `uint32 totalLength = 0`,
                // so `reportedTotalLength == nil` with `sawMainTrajectory && stepsByIndex.isEmpty` on a brand-new
                // conversation (`knownStepCount == 0`) represents an authoritative 0-step snapshot.
                let isReportedEmpty = (reportedTotalLength == 0)
                    || (reportedTotalLength == nil
                        && stepsByIndex.isEmpty
                        && knownStepCount == 0
                        && !isMetadataProbe
                        && activeTailStartIndex == nil)
                if sawMainTrajectory && isReportedEmpty {
                    // Wait through `emptyZeroGraceSeconds` instead of aborting on Frame 1, because
                    // Antigravity 2.x may emit an initial empty stub while hydrating SQLite/disk steps on Frame 2.
                    // On Cloud sessions with known steps (`knownStepCount > 0`), Desktop frequently emits
                    // an initial `totalLength: 0` placeholder while hydrating remote steps (~1.5-4s).
                    // Never arm a short kill timer prematurely on an open stream.
                    if !(isRemoteCloud && knownStepCount > 0) && !emptyGraceArmed {
                        emptyGraceArmed = true
                        return .armEmptyZeroGrace
                    }
                }
                return .keepWaiting
            }

            func markBackfillFailed() {
                lock.lock()
                backfillFailed = true
                lock.unlock()
            }

            func markNeedsTailOvershootRetry() {
                lock.lock()
                needsTailOvershootRetry = true
                lock.unlock()
            }

            func markOuterTimedOut() {
                lock.lock()
                outerTimedOut = true
                lock.unlock()
            }

            func markSettledByEmptyGrace() {
                lock.lock()
                settledByEmptyGrace = true
                lock.unlock()
            }

            func armSettleTimer(
                delaySeconds: TimeInterval,
                isEmptyGrace: Bool = false,
                onSettle: @escaping @Sendable () -> Void
            ) {
                lock.lock()
                settleTask?.cancel()
                let nanos = UInt64(max(0.1, delaySeconds) * 1_000_000_000)
                settleTask = Task {
                    try? await Task.sleep(nanoseconds: nanos)
                    guard !Task.isCancelled else { return }
                    if isEmptyGrace {
                        self.markSettledByEmptyGrace()
                    }
                    onSettle()
                }
                lock.unlock()
            }

            func cancelSettleTimer() {
                lock.lock()
                settleTask?.cancel()
                settleTask = nil
                lock.unlock()
            }

            func snapshot() -> AgentStateSnapshotReadResult {
                lock.lock()
                defer { lock.unlock() }
                let sorted = stepsByIndex.values.sorted { $0.stepIndex < $1.stepIndex }
                return AgentStateSnapshotReadResult(
                    steps: sorted,
                    sawMainTrajectory: sawMainTrajectory,
                    reportedTotalLength: reportedTotalLength,
                    timedOut: outerTimedOut,
                    settledByEmptyGrace: settledByEmptyGrace,
                    needsTailOvershootRetry: needsTailOvershootRetry
                )
            }
        }

        let state = SnapshotState()
        let partialStepsSettleSeconds = isRemoteCloud
            ? min(1.2, max(0.25, timeoutSeconds / 4.0))
            : min(0.45, max(0.15, timeoutSeconds / 4.0))
        let backfillSettleSeconds = min(4.0, max(1.5, timeoutSeconds / 2.0))
        let emptyZeroGraceSeconds: TimeInterval = {
            if isRemoteCloud {
                return knownStepCount == 0
                    ? min(0.65, max(0.3, timeoutSeconds / 6.0))
                    : min(4.0, max(0.4, timeoutSeconds / 2.0))
            }
            return min(0.6, max(0.15, timeoutSeconds / 4.0))
        }()

        final class ReaderCancelBox: @unchecked Sendable {
            private let lock = NSLock()
            private var cancelAction: (@Sendable () -> Void)? = nil
            private var backfillTasks: [Task<Void, Never>] = []

            func set(_ action: @escaping @Sendable () -> Void) {
                lock.lock()
                cancelAction = action
                lock.unlock()
            }

            func trackBackfill(_ task: Task<Void, Never>) {
                lock.lock()
                backfillTasks.append(task)
                lock.unlock()
            }

            func cancelBackfillTasks() {
                lock.lock()
                let tasks = backfillTasks
                backfillTasks.removeAll()
                lock.unlock()
                for t in tasks { t.cancel() }
            }

            func cancel() {
                lock.lock()
                let action = cancelAction
                lock.unlock()
                action?()
            }
        }
        let cancelBox = ReaderCancelBox()
        let capturedSelf = self
        let readerTask = Task<Void, Error> {
            for try await frameObj in stream {
                if Task.isCancelled { break }
                let decoded = Self.decodeAgentStateStepsUpdate(
                    frameObj,
                    cascadeId: cascadeId,
                    requestedStartIndex: activeTailStartIndex
                )
                let action = state.apply(
                    decoded,
                    isRemoteCloud: isRemoteCloud,
                    knownStepCount: knownStepCount,
                    activeTailStartIndex: activeTailStartIndex,
                    isMetadataProbe: isMetadataProbe,
                    hasPartialCallback: onPartialSteps != nil
                )
                switch action {
                case .completeNow:
                    state.cancelSettleTimer()
                    return
                case .requestPageRange(let pageStart, let pageEnd, let isProbeFallbackOnFailure):
                    if isProbeFallbackOnFailure {
                        let ok = (try? await capturedSelf.requestAgentStatePageUpdate(
                            cascadeId: cascadeId,
                            subscriberId: subscriberId,
                            startIndex: pageStart,
                            endIndexExclusive: pageEnd,
                            isRemoteCloud: isRemoteCloud,
                            targetUuid: targetUuid
                        )) ?? false
                        if !ok {
                            state.markNeedsTailOvershootRetry()
                            state.cancelSettleTimer()
                            return
                        }
                        state.armSettleTimer(delaySeconds: backfillSettleSeconds, isEmptyGrace: false) {
                            cancelBox.cancel()
                        }
                    } else {
                        let pageTask = Task {
                            let ok = (try? await capturedSelf.requestAgentStatePageUpdate(
                                cascadeId: cascadeId,
                                subscriberId: subscriberId,
                                startIndex: pageStart,
                                endIndexExclusive: pageEnd,
                                isRemoteCloud: isRemoteCloud,
                                targetUuid: targetUuid
                            )) ?? false
                            if !ok {
                                state.markBackfillFailed()
                                state.cancelSettleTimer()
                                cancelBox.cancel()
                            }
                        }
                        cancelBox.trackBackfill(pageTask)
                        state.armSettleTimer(delaySeconds: backfillSettleSeconds, isEmptyGrace: false) {
                            cancelBox.cancel()
                        }
                    }
                case .emitPartial(let partialSteps, let backfillStart, let backfillEnd, let settleWindow):
                    if !partialSteps.isEmpty, let onPartialSteps {
                        await onPartialSteps(partialSteps)
                    }
                    if let backfillStart {
                        let backfillTask = Task {
                            let ok = (try? await capturedSelf.requestAgentStatePageUpdate(
                                cascadeId: cascadeId,
                                subscriberId: subscriberId,
                                startIndex: backfillStart,
                                endIndexExclusive: backfillEnd,
                                isRemoteCloud: isRemoteCloud,
                                targetUuid: targetUuid
                            )) ?? false
                            if !ok {
                                state.markBackfillFailed()
                                state.cancelSettleTimer()
                                cancelBox.cancel()
                            }
                        }
                        cancelBox.trackBackfill(backfillTask)
                    }
                    let delaySecs: TimeInterval
                    if let settleWindow {
                        delaySecs = settleWindow < 0 ? backfillSettleSeconds : settleWindow
                    } else {
                        delaySecs = partialStepsSettleSeconds
                    }
                    state.armSettleTimer(delaySeconds: delaySecs, isEmptyGrace: false) {
                        cancelBox.cancel()
                    }
                case .requestTailOvershootExpand(let totalLen):
                    let ok = try await capturedSelf.requestAgentStatePageUpdate(
                        cascadeId: cascadeId,
                        subscriberId: subscriberId,
                        startIndex: 0,
                        endIndexExclusive: totalLen,
                        isRemoteCloud: isRemoteCloud,
                        targetUuid: targetUuid
                    )
                    if !ok {
                        state.markNeedsTailOvershootRetry()
                        state.cancelSettleTimer()
                        return
                    }
                case .armEmptyZeroGrace:
                    state.armSettleTimer(delaySeconds: emptyZeroGraceSeconds, isEmptyGrace: true) {
                        cancelBox.cancel()
                    }
                case .keepWaiting:
                    break
                }
            }
        }
        cancelBox.set {
            readerTask.cancel()
        }

        let timeoutTask = Task {
            try? await Task.sleep(nanoseconds: UInt64(max(0.5, timeoutSeconds) * 1_000_000_000))
            guard !Task.isCancelled else { return }
            state.markOuterTimedOut()
            readerTask.cancel()
        }

        defer {
            state.cancelSettleTimer()
            cancelBox.cancelBackfillTasks()
            timeoutTask.cancel()
            readerTask.cancel()
        }

        do {
            try await withTaskCancellationHandler {
                try await readerTask.value
            } onCancel: {
                state.cancelSettleTimer()
                cancelBox.cancelBackfillTasks()
                timeoutTask.cancel()
                cancelBox.cancel()
            }
        } catch is CancellationError {
            if Task.isCancelled {
                throw CancellationError()
            }
            // Bounded snapshot timeout or settle elapsed cleanly; return whatever frames were collected.
        } catch {
            if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                throw CancellationError()
            }
            throw error
        }
        if Task.isCancelled {
            throw CancellationError()
        }
        return state.snapshot()
    }

    /// Fetches trajectory steps over JSON with dynamic truncation detection (`truncatedAt`, payload-limit errors,
    /// and pagination stalls) and per-host ceiling learning (`HostCapabilityProfile.learnedJsonStepCeiling`),
    /// negotiating Cloud backend fields (`backend` / `backendType` / bare `{cascadeId}`) and upgrading seamlessly
    /// to Binary Protobuf whenever a server-side JSON cap is encountered.
    internal func fetchStepsViaAdaptiveJSON(
        cascadeId: String,
        knownStepCount: Int,
        isRemoteCloud: Bool,
        targetUuid: String?,
        wakeKey: String,
        initialError: Error? = nil,
        alreadyAttemptedWake: Bool = false,
        alreadyAttemptedProtobuf: Bool = false,
        allowNonCriticalRepair: Bool = true,
        cloudStreamSupported: Bool = false,
        wakeFlag: WakeFlagBox? = nil
    ) async throws -> [CascadeStep] {
        var lastError = initialError
        let canUpgradeToProtobuf = !isBinaryProtobufStepsUnsupported(for: targetUuid)

        // Learned fast-path: if this host already revealed a JSON ceiling at or below `knownStepCount`,
        // skip the doomed JSON probe and jump straight to Binary Protobuf.
        if !alreadyAttemptedProtobuf,
           canUpgradeToProtobuf,
           let learnedCeiling = learnedJsonStepCeiling(for: targetUuid),
           knownStepCount >= learnedCeiling {
            do {
                let protoSteps = try await fetchTrajectoryStepsProtobuf(
                    cascadeId: cascadeId,
                    startIndex: 0,
                    endIndex: knownStepCount,
                    instanceUuidOverride: targetUuid,
                    allowCrossHostFailover: isRemoteCloud,
                    allowNonCriticalRepair: allowNonCriticalRepair
                )
                if !protoSteps.isEmpty {
                    wokenInstanceCascadeKeys.insert(wakeKey)
                    return protoSteps
                }
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch {
                if Self.isBinaryProtobufUnsupportedError(error) {
                    recordBinaryProtobufStepsUnsupported(for: targetUuid)
                } else {
                    lastError = error
                }
            }
        }

        let cloudCandidates: [CloudTrajectoryBackendField] = isRemoteCloud
            ? orderedCloudBackendFields(for: "GetCascadeTrajectorySteps", targetUuid: targetUuid)
            : []
        var activeCloudField: CloudTrajectoryBackendField? = cloudCandidates.first
        let stepReqBody = Self.buildTrajectoryRequestBody(cascadeId: cascadeId, cloudField: activeCloudField)

        var firstResp: [String: JSONValue]? = nil
        var firstStepsFailedNotFound = false
        var firstStepsTimedOut = false
        let skipRedundantLocalStepsProbe = !isRemoteCloud
            && alreadyAttemptedWake
            && !isBinaryProtobufStepsUnsupported(for: targetUuid)
            && (lastError.map { ProtocolCompatibilityEngine.isTrajectoryNotFoundError($0) } ?? false)
        if !skipRedundantLocalStepsProbe {
            do {
                let resp = try await callUnaryJSON(
                    method: "GetCascadeTrajectorySteps",
                    body: stepReqBody,
                    instanceUuidOverride: targetUuid,
                    allowCrossHostFailover: isRemoteCloud,
                    timeoutInterval: 10.0,
                    allowStripUnknownFields: !isRemoteCloud
                )
                firstResp = resp
                if !(resp["steps"]?.arrayValue ?? []).isEmpty {
                    lastError = nil
                }
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch {
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                    throw error
                }
                lastError = error
                firstResp = nil
                if ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                    firstStepsFailedNotFound = true
                }
                if Self.isTransportTimeoutError(error) {
                    firstStepsTimedOut = true
                }
                if isRemoteCloud, case let AntigravityRPCError.httpError(_, body) = error,
                   let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body) {
                    mutateCapabilityProfile(for: targetUuid) { profile in
                        profile.recordStrippedField(unknownField, forMethod: "GetCascadeTrajectorySteps")
                    }
                }
                if Self.isJsonPayloadLimitError(error) && !isBinaryProtobufStepsUnsupported(for: targetUuid) {
                    if let protoSteps = try? await fetchTrajectoryStepsProtobuf(
                        cascadeId: cascadeId,
                        startIndex: 0,
                        endIndex: knownStepCount,
                        instanceUuidOverride: targetUuid,
                        allowCrossHostFailover: isRemoteCloud,
                        allowNonCriticalRepair: allowNonCriticalRepair
                    ), !protoSteps.isEmpty {
                        let observed = knownStepCount > 0 ? min(knownStepCount, protoSteps.count) : protoSteps.count
                        recordLearnedJsonStepCeiling(observed, for: targetUuid)
                        wokenInstanceCascadeKeys.insert(wakeKey)
                        return protoSteps
                    }
                }
            }
        }

        if isRemoteCloud && firstStepsTimedOut, let lastError {
            throw lastError
        }

        if let resp = firstResp,
           let ceiling = Self.extractJsonTruncationCeiling(
               from: resp,
               fallbackStepCount: resp["steps"]?.arrayValue?.count ?? knownStepCount
           ) {
            recordLearnedJsonStepCeiling(ceiling, for: targetUuid)
            if !isBinaryProtobufStepsUnsupported(for: targetUuid) {
                let protoSteps = try await fetchTrajectoryStepsProtobuf(
                    cascadeId: cascadeId,
                    startIndex: 0,
                    endIndex: max(knownStepCount, ceiling),
                    instanceUuidOverride: targetUuid,
                    allowCrossHostFailover: isRemoteCloud,
                    allowNonCriticalRepair: allowNonCriticalRepair
                )
                if !protoSteps.isEmpty {
                    wokenInstanceCascadeKeys.insert(wakeKey)
                    return protoSteps
                }
            }
        }

        var rawSteps = firstResp?["steps"]?.arrayValue ?? []
        let alreadyWoken = alreadyAttemptedWake || wokenInstanceCascadeKeys.contains(wakeKey)
        var loadTrajectoryFailedNotFound = false
        if !rawSteps.isEmpty {
            wokenInstanceCascadeKeys.insert(wakeKey)
            if let activeCloudField {
                recordPreferredCloudBackendField(activeCloudField, for: "GetCascadeTrajectorySteps", targetUuid: targetUuid)
            }
        } else if !alreadyAttemptedWake && (firstResp == nil || knownStepCount > 0 || !alreadyWoken) {
            do {
                try await loadTrajectory(cascadeId: cascadeId, isCloud: isRemoteCloud, instanceUuidOverride: targetUuid)
                wakeFlag?.markWoken()
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch {
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                    throw error
                }
                if ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                    loadTrajectoryFailedNotFound = true
                }
                // Best-effort wake; still retry GetCascadeTrajectorySteps and fallbacks below unless Cloud not_found short-circuits.
            }
            let skipRedundantCloudRetriesAfterNotFound = isRemoteCloud
                && loadTrajectoryFailedNotFound
                && (firstStepsFailedNotFound || cloudStreamSupported)
            if !skipRedundantCloudRetriesAfterNotFound {
                let retryVariants: [CloudTrajectoryBackendField?] = isRemoteCloud
                    ? orderedCloudBackendFields(for: "GetCascadeTrajectorySteps", targetUuid: targetUuid).map { Optional($0) }
                    : [nil]
                for variant in retryVariants {
                    let candidateBody = Self.buildTrajectoryRequestBody(cascadeId: cascadeId, cloudField: variant)
                    do {
                        let retryResp = try await callUnaryJSON(
                            method: "GetCascadeTrajectorySteps",
                            body: candidateBody,
                            instanceUuidOverride: targetUuid,
                            allowCrossHostFailover: isRemoteCloud,
                            timeoutInterval: 10.0,
                            allowStripUnknownFields: !isRemoteCloud
                        )
                        if let ceiling = Self.extractJsonTruncationCeiling(
                            from: retryResp,
                            fallbackStepCount: retryResp["steps"]?.arrayValue?.count ?? knownStepCount
                        ) {
                            recordLearnedJsonStepCeiling(ceiling, for: targetUuid)
                            if !isBinaryProtobufStepsUnsupported(for: targetUuid) {
                                let protoSteps = try await fetchTrajectoryStepsProtobuf(
                                    cascadeId: cascadeId,
                                    startIndex: 0,
                                    endIndex: max(knownStepCount, ceiling),
                                    instanceUuidOverride: targetUuid,
                                    allowCrossHostFailover: isRemoteCloud,
                                    allowNonCriticalRepair: allowNonCriticalRepair
                                )
                                if !protoSteps.isEmpty {
                                    wokenInstanceCascadeKeys.insert(wakeKey)
                                    return protoSteps
                                }
                            }
                        }
                        let candidateSteps = retryResp["steps"]?.arrayValue ?? []
                        if !candidateSteps.isEmpty {
                            rawSteps = candidateSteps
                            lastError = nil
                            activeCloudField = variant
                            wokenInstanceCascadeKeys.insert(wakeKey)
                            if let variant {
                                recordPreferredCloudBackendField(variant, for: "GetCascadeTrajectorySteps", targetUuid: targetUuid)
                            }
                            break
                        } else {
                            if initialError == nil,
                               knownStepCount == 0,
                               let err = lastError,
                               case let AntigravityRPCError.httpError(_, errBody) = err,
                               ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: errBody) != nil {
                                lastError = nil
                            }
                            if !isRemoteCloud {
                                break
                            }
                        }
                    } catch let AntigravityRPCError.unauthorized(msg) {
                        throw AntigravityRPCError.unauthorized(msg)
                    } catch {
                        lastError = error
                        if isRemoteCloud, case let AntigravityRPCError.httpError(_, body) = error,
                           let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body) {
                            mutateCapabilityProfile(for: targetUuid) { profile in
                                profile.recordStrippedField(unknownField, forMethod: "GetCascadeTrajectorySteps")
                            }
                        }
                        if Self.isJsonPayloadLimitError(error) && !isBinaryProtobufStepsUnsupported(for: targetUuid) {
                            if let protoSteps = try? await fetchTrajectoryStepsProtobuf(
                                cascadeId: cascadeId,
                                startIndex: 0,
                                endIndex: knownStepCount,
                                instanceUuidOverride: targetUuid,
                                allowCrossHostFailover: isRemoteCloud,
                                allowNonCriticalRepair: allowNonCriticalRepair
                            ), !protoSteps.isEmpty {
                                let observed = knownStepCount > 0 ? min(knownStepCount, protoSteps.count) : protoSteps.count
                                recordLearnedJsonStepCeiling(observed, for: targetUuid)
                                wokenInstanceCascadeKeys.insert(wakeKey)
                                return protoSteps
                            }
                        }
                        if !isRemoteCloud { break }
                        let retryNext: Bool = {
                            if case let AntigravityRPCError.httpError(code, body) = error {
                                return code == 400
                                    || ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body) != nil
                                    || ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(statusCode: code, body: body)
                            }
                            return false
                        }()
                        if !retryNext { break }
                    }
                }
            }
        }

        // Fallback A: Query `GetCascadeTrajectory` (`{"trajectory": {"steps": [...]}}`) when `GetCascadeTrajectorySteps`
        // returns empty or `not_found` (skipped on Cloud when both steps & LoadTrajectory returned `not_found`).
        let skipCloudTrajectoryFallback = isRemoteCloud
            && loadTrajectoryFailedNotFound
            && (firstStepsFailedNotFound || cloudStreamSupported)
        let shouldTryGetCascadeTrajectory = !skipCloudTrajectoryFallback
            && rawSteps.isEmpty
            && (!isRemoteCloud || firstResp == nil || lastError != nil || knownStepCount > 0 || !alreadyWoken)
        if shouldTryGetCascadeTrajectory {
            let trajVariants: [CloudTrajectoryBackendField?] = isRemoteCloud
                ? orderedCloudBackendFields(for: "GetCascadeTrajectory", targetUuid: targetUuid).map { Optional($0) }
                : [nil]
            for variant in trajVariants {
                let trajBody = Self.buildTrajectoryRequestBody(cascadeId: cascadeId, cloudField: variant)
                do {
                    let trajResp = try await callUnaryJSON(
                        method: "GetCascadeTrajectory",
                        body: trajBody,
                        instanceUuidOverride: targetUuid,
                        allowCrossHostFailover: isRemoteCloud,
                        timeoutInterval: 10.0,
                        allowStripUnknownFields: !isRemoteCloud
                    )
                    let fallbackArr = trajResp["trajectory"]?.objectValue?["steps"]?.arrayValue
                        ?? trajResp["steps"]?.arrayValue
                        ?? []
                    if !fallbackArr.isEmpty {
                        rawSteps = fallbackArr
                        lastError = nil
                        activeCloudField = variant
                        wokenInstanceCascadeKeys.insert(wakeKey)
                        if let variant {
                            recordPreferredCloudBackendField(variant, for: "GetCascadeTrajectory", targetUuid: targetUuid)
                        }
                        break
                    } else if !isRemoteCloud {
                        break
                    }
                } catch let AntigravityRPCError.unauthorized(msg) {
                    throw AntigravityRPCError.unauthorized(msg)
                } catch {
                    if isRemoteCloud, case let AntigravityRPCError.httpError(_, body) = error,
                       let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body) {
                        mutateCapabilityProfile(for: targetUuid) { profile in
                            profile.recordStrippedField(unknownField, forMethod: "GetCascadeTrajectory")
                        }
                    }
                    if lastError == nil { lastError = error }
                    if !isRemoteCloud { break }
                    let retryNext: Bool = {
                        if case let AntigravityRPCError.httpError(code, body) = error {
                            return code == 400
                                || ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body) != nil
                                || ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(statusCode: code, body: body)
                        }
                        return false
                    }()
                    if !retryNext { break }
                }
            }
        }

        // Fallback B: Try Binary Protobuf ONLY for local sessions if Path 1 did not already try Binary Protobuf
        if !isRemoteCloud
            && !alreadyAttemptedProtobuf
            && rawSteps.isEmpty
            && (firstResp == nil || lastError != nil || knownStepCount > 0)
            && !isBinaryProtobufStepsUnsupported(for: targetUuid) {
            if let protoFallback = try? await fetchTrajectoryStepsProtobuf(
                cascadeId: cascadeId,
                startIndex: 0,
                endIndex: knownStepCount,
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                allowNonCriticalRepair: allowNonCriticalRepair
            ), !protoFallback.isEmpty {
                let observed = knownStepCount > 0 ? min(knownStepCount, protoFallback.count) : protoFallback.count
                recordLearnedJsonStepCeiling(observed, for: targetUuid)
                wokenInstanceCascadeKeys.insert(wakeKey)
                return protoFallback
            }
        }

        if rawSteps.isEmpty, let lastError {
            throw lastError
        }

        var seenIndices = Set<Int>()
        var collected: [CascadeStep] = []
        for (idxOffset, item) in rawSteps.enumerated() {
            if let step = Self.decodeJSONStep(item, cascadeId: cascadeId, fallbackIndex: idxOffset) {
                if seenIndices.insert(step.stepIndex).inserted {
                    collected.append(step)
                }
            }
        }

        // If `knownStepCount` was omitted (0) on a host whose JSON ceiling was already learned and we hit that ceiling,
        // probe Binary Protobuf to check whether more steps exist beyond the cap.
        if knownStepCount == 0,
           !isBinaryProtobufStepsUnsupported(for: targetUuid),
           let learnedCeiling = learnedJsonStepCeiling(for: targetUuid),
           collected.count >= learnedCeiling {
            if let protoSteps = try? await fetchTrajectoryStepsProtobuf(
                cascadeId: cascadeId,
                startIndex: 0,
                endIndex: collected.count,
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: isRemoteCloud
            ), protoSteps.count > collected.count {
                wokenInstanceCascadeKeys.insert(wakeKey)
                return protoSteps
            }
        }

        // Dynamic JSON pagination with automatic stall detection (no hardcoded step ceiling)
        var offset = collected.count
        var pagesFetched = 0
        let maxPaginationRounds = 32
        while offset > 0 && knownStepCount > 0 && collected.count < knownStepCount && pagesFetched < maxPaginationRounds {
            pagesFetched += 1
            let pageBody = Self.buildTrajectoryRequestBody(
                cascadeId: cascadeId,
                cloudField: activeCloudField,
                stepOffset: offset
            )
            let pageResp: [String: JSONValue]
            do {
                pageResp = try await callUnaryJSON(
                    method: "GetCascadeTrajectorySteps",
                    body: pageBody,
                    instanceUuidOverride: targetUuid,
                    allowCrossHostFailover: isRemoteCloud
                )
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch {
                if Self.isJsonPayloadLimitError(error) {
                    recordLearnedJsonStepCeiling(max(1, collected.count), for: targetUuid)
                }
                if !isBinaryProtobufStepsUnsupported(for: targetUuid),
                   let protoSteps = try? await fetchTrajectoryStepsProtobuf(
                       cascadeId: cascadeId,
                       startIndex: 0,
                       endIndex: knownStepCount,
                       instanceUuidOverride: targetUuid,
                       allowCrossHostFailover: isRemoteCloud
                   ), protoSteps.count > collected.count {
                    recordLearnedJsonStepCeiling(max(1, collected.count), for: targetUuid)
                    return protoSteps
                }
                break
            }

            if let ceiling = Self.extractJsonTruncationCeiling(from: pageResp, fallbackStepCount: collected.count) {
                recordLearnedJsonStepCeiling(max(collected.count, ceiling), for: targetUuid)
                if !isBinaryProtobufStepsUnsupported(for: targetUuid),
                   let protoSteps = try? await fetchTrajectoryStepsProtobuf(
                       cascadeId: cascadeId,
                       startIndex: 0,
                       endIndex: max(knownStepCount, ceiling),
                       instanceUuidOverride: targetUuid,
                       allowCrossHostFailover: isRemoteCloud
                   ), protoSteps.count >= collected.count {
                    return protoSteps
                }
                break
            }

            let pageSteps = pageResp["steps"]?.arrayValue ?? []
            var addedNew = false
            for (idxOffset, item) in pageSteps.enumerated() {
                if let step = Self.decodeJSONStep(item, cascadeId: cascadeId, fallbackIndex: offset + idxOffset) {
                    if seenIndices.insert(step.stepIndex).inserted {
                        collected.append(step)
                        addedNew = true
                    }
                }
            }
            if pageSteps.isEmpty || !addedNew {
                // Pagination stall: server refused to advance past `collected.count` while `knownStepCount > collected.count`.
                // Learn this host's true JSON ceiling dynamically and upgrade to Binary Protobuf.
                recordLearnedJsonStepCeiling(max(1, collected.count), for: targetUuid)
                if !isBinaryProtobufStepsUnsupported(for: targetUuid),
                   let protoSteps = try? await fetchTrajectoryStepsProtobuf(
                       cascadeId: cascadeId,
                       startIndex: 0,
                       endIndex: knownStepCount,
                       instanceUuidOverride: targetUuid,
                       allowCrossHostFailover: isRemoteCloud
                   ), protoSteps.count > collected.count {
                    return protoSteps
                }
                break
            }
            offset = max(offset + pageSteps.count, collected.count)
        }

        return collected.sorted { $0.stepIndex < $1.stepIndex }
    }

    /// Fetches trajectory steps over JSON (`GetCascadeTrajectorySteps`) with dynamic truncation detection
    /// and automatic upgrade to Binary Protobuf when the server advertises or triggers a JSON ceiling.
    public func fetchTrajectoryStepsJSON(
        cascadeId: String,
        startIndex: Int = 0,
        endIndex: Int = 0,
        instanceUuidOverride: String? = nil
    ) async throws -> [CascadeStep] {
        let isRemoteCloud = Self.isRemoteCloudCascade(cascadeId: cascadeId, isCloud: false)
        let cloudField: CloudTrajectoryBackendField? = isRemoteCloud
            ? orderedCloudBackendFields(for: "GetCascadeTrajectorySteps", targetUuid: instanceUuidOverride).first
            : nil
        let body = Self.buildTrajectoryRequestBody(
            cascadeId: cascadeId,
            cloudField: cloudField,
            stepOffset: startIndex
        )
        let res: [String: JSONValue]
        do {
            res = try await callUnaryJSON(
                method: "GetCascadeTrajectorySteps",
                body: body,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: isRemoteCloud
            )
        } catch {
            if Self.isJsonPayloadLimitError(error) && !isBinaryProtobufStepsUnsupported(for: instanceUuidOverride) {
                let protoSteps = try await fetchTrajectoryStepsProtobuf(
                    cascadeId: cascadeId,
                    startIndex: startIndex,
                    endIndex: endIndex,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: isRemoteCloud
                )
                if !protoSteps.isEmpty {
                    let observed = endIndex > 0 ? min(endIndex, protoSteps.count) : protoSteps.count
                    recordLearnedJsonStepCeiling(observed, for: instanceUuidOverride)
                }
                return protoSteps
            }
            throw error
        }
        let rawSteps = res["steps"]?.arrayValue ?? []
        if let ceiling = Self.extractJsonTruncationCeiling(
            from: res,
            fallbackStepCount: max(rawSteps.count, endIndex)
        ) {
            recordLearnedJsonStepCeiling(ceiling, for: instanceUuidOverride)
            if !isBinaryProtobufStepsUnsupported(for: instanceUuidOverride) {
                return try await fetchTrajectoryStepsProtobuf(
                    cascadeId: cascadeId,
                    startIndex: startIndex,
                    endIndex: max(endIndex, ceiling),
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: isRemoteCloud
                )
            }
        }
        return rawSteps.enumerated().compactMap { offset, item in
            Self.decodeJSONStep(item, cascadeId: cascadeId, fallbackIndex: startIndex + offset)
        }
    }

    private static func extractProxyProtobufError(
        unwrapped: Data,
        respHeaders: [String: String],
        method: String
    ) -> AntigravityRPCError? {
        let rawStatus = respHeaders[":status"] ?? respHeaders["x-http-status"] ?? respHeaders["status"]
        let innerStatus = rawStatus.flatMap { Int($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
        let innerContentType = (respHeaders["content-type"] ?? "").lowercased()
        let firstNonWs = unwrapped.first(where: { b in
            b != 0x20 && b != 0x09 && b != 0x0D && b != 0x0A
        })

        if firstNonWs == UInt8(ascii: "{") || innerContentType.contains("application/json") {
            if let decoded = try? JSONDecoder().decode(JSONValue.self, from: unwrapped),
               let obj = decoded.objectValue,
               obj["steps"] == nil,
               let code = obj["code"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
               !code.isEmpty {
                let message = obj["message"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines)
                if message != nil || obj.count <= 3 {
                    let combined = (message?.isEmpty == false) ? "\(code): \(message!)" : code
                    let lowerCode = code.lowercased()
                    let lowerCombined = combined.lowercased()
                    if lowerCode == "unauthenticated" || lowerCode == "permission_denied" {
                        return .unauthorized("ProxyCommand/\(method): \(combined)")
                    }
                    if lowerCode == "unimplemented" || ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: 400, body: combined) {
                        return .httpError(statusCode: 501, body: combined)
                    }
                    if lowerCode == "not_found" {
                        return .httpError(statusCode: 404, body: combined)
                    }
                    if lowerCode == "resource_exhausted" {
                        return .httpError(statusCode: 413, body: combined)
                    }
                    if lowerCombined.contains("unsupported media")
                        || lowerCombined.contains("application/proto")
                        || lowerCombined.contains("content-type") {
                        return .httpError(statusCode: 415, body: combined)
                    }
                    let status = (innerStatus ?? 400) >= 400 ? (innerStatus ?? 400) : 400
                    return .httpError(statusCode: status, body: combined)
                }
            }
        }

        if let innerStatus, !(200..<300).contains(innerStatus) {
            let text = String(data: unwrapped, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if innerStatus == 401 || innerStatus == 403 {
                return .unauthorized("HTTP \(innerStatus) [\(method)]: \(text)")
            }
            return .httpError(statusCode: innerStatus, body: text.isEmpty ? "Binary step fetch failed (HTTP \(innerStatus))" : text)
        }

        if innerContentType.hasPrefix("text/"), !unwrapped.isEmpty {
            let text = String(data: unwrapped, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let lower = text.lowercased()
            if lower.contains("unsupported media") || lower.contains("application/proto") {
                return .httpError(statusCode: 415, body: text)
            }
            if ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: 400, body: text) {
                return .httpError(statusCode: 501, body: text)
            }
            if ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(statusCode: 404, body: text) {
                return .httpError(statusCode: 404, body: text)
            }
        }
        return nil
    }

    /// Fetches trajectory steps using compact Binary Protobuf (`application/proto`) and performs targeted
    /// JSON repair for any unknown wire interaction members or unrecognized future step types.
    public func fetchTrajectoryStepsProtobuf(
        cascadeId: String,
        startIndex: Int,
        endIndex: Int = 0,
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false,
        allowNonCriticalRepair: Bool = true,
        repairUnknownSteps: Bool = true,
        onDecodedBeforeRepair: (@Sendable ([CascadeStep]) async -> Void)? = nil
    ) async throws -> [CascadeStep] {
        let protoReqBytes = ProtobufStepCodec.encodeGetStepsRequest(
            cascadeId: cascadeId,
            startIndex: startIndex,
            endIndex: endIndex
        )
        if channel == .cloudRelay {
            let (rawBytes, respHeaders) = try await callCloudRelayProxyCommand(
                method: "GetCascadeTrajectorySteps",
                payload: protoReqBytes,
                contentType: "application/proto",
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: allowCrossHostFailover
            )
            let unwrapped = Self.unwrapConnectFramedPayloadIfNeeded(rawBytes)
            if let proxyErr = Self.extractProxyProtobufError(
                unwrapped: unwrapped,
                respHeaders: respHeaders,
                method: "GetCascadeTrajectorySteps"
            ) {
                throw proxyErr
            }
            let decoded = ProtobufStepCodec.decodeStepsResponse(
                unwrapped,
                cascadeId: cascadeId,
                startingIndex: startIndex
            )
            if !repairUnknownSteps { return decoded }
            if !decoded.isEmpty,
               let onDecodedBeforeRepair,
               Self.hasStepsNeedingWireRepair(decoded, allowNonCriticalRepair: allowNonCriticalRepair) {
                await onDecodedBeforeRepair(decoded)
            }
            return await repairUnrecognizedWireInteractionsIfNeeded(
                decoded,
                cascadeId: cascadeId,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: allowCrossHostFailover,
                allowNonCriticalRepair: allowNonCriticalRepair
            )
        }

        let url = endpointURL.appendingPathComponent("\(Self.servicePrefix)/GetCascadeTrajectorySteps")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/proto", forHTTPHeaderField: "Content-Type")
        request.setValue("application/proto", forHTTPHeaderField: "Accept")
        request.setValue("1", forHTTPHeaderField: "Connect-Protocol-Version")
        applyAuthHeaders(to: &request)
        request.httpBody = protoReqBytes

        let (data, response) = try await urlSession.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            let status = (response as? HTTPURLResponse)?.statusCode ?? -1
            let bodyText = String(data: data, encoding: .utf8) ?? "Binary step fetch failed"
            if status == 401 || status == 403 {
                throw AntigravityRPCError.unauthorized(bodyText)
            }
            throw AntigravityRPCError.httpError(statusCode: status, body: bodyText)
        }
        let unwrapped = Self.unwrapConnectFramedPayloadIfNeeded(data)
        let decoded = ProtobufStepCodec.decodeStepsResponse(
            unwrapped,
            cascadeId: cascadeId,
            startingIndex: startIndex
        )
        if !repairUnknownSteps { return decoded }
        if !decoded.isEmpty,
           let onDecodedBeforeRepair,
           Self.hasStepsNeedingWireRepair(decoded, allowNonCriticalRepair: allowNonCriticalRepair) {
            await onDecodedBeforeRepair(decoded)
        }
        return await repairUnrecognizedWireInteractionsIfNeeded(
            decoded,
            cascadeId: cascadeId,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: allowCrossHostFailover,
            allowNonCriticalRepair: allowNonCriticalRepair
        )
    }

    private static func needsCodeActionWireRepair(_ step: CascadeStep) -> Bool {
        guard step.type == .codeAction, let ca = step.codeAction else { return false }
        if !ca.hasResolvedFilePath { return true }
        return ca.diffPreviewLines.isEmpty
            && (ca.fileContent?.isEmpty ?? true)
            && ca.additions == 0
            && ca.deletions == 0
    }

    private static func needsInteractionWireRepair(_ step: CascadeStep) -> Bool {
        guard step.isWaitingForUser else { return false }
        guard let req = step.requestedInteraction else { return true }
        if req.isUnrecognizedWireMember { return true }
        if req.kind == .runCommand {
            let cmd = [
                req.runCommand?.proposedCommandLine,
                step.runCommand?.proposedCommandLine,
                step.runCommand?.commandLine
            ].compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }.first(where: { !$0.isEmpty }) ?? ""
            if cmd.isEmpty || cmd == "/workspace" { return true }
        }
        if req.kind == .permission {
            let target = req.permission?.target.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if target.isEmpty || target == "*" { return true }
        }
        return false
    }

    private static func hasStepsNeedingWireRepair(
        _ steps: [CascadeStep],
        allowNonCriticalRepair: Bool
    ) -> Bool {
        let totalStepCount = steps.count
        for idx in steps.indices {
            let step = steps[idx]
            let needsInteractionRepair = needsInteractionWireRepair(step)
            let needsErrorRepair = step.type == .errorMessage
                && (step.errorMessage?.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            let tailSpan = totalStepCount - idx
            let needsStepTypeRepair = allowNonCriticalRepair
                && tailSpan <= 24
                && step.type == .unspecified
                && step.rawTypeName != nil
            let needsCodeActionRepair = allowNonCriticalRepair
                && tailSpan <= 24
                && needsCodeActionWireRepair(step)
            if needsInteractionRepair
                || (needsErrorRepair && (allowNonCriticalRepair || tailSpan <= 16))
                || needsStepTypeRepair
                || needsCodeActionRepair {
                return true
            }
        }
        return false
    }

    private static func isHousekeepingStepType(_ type: CortexStepType) -> Bool {
        switch type {
        case .checkpoint, .ephemeralMessage, .conversationHistory, .codeAcknowledgement, .commandStatus, .knowledgeArtifacts:
            return true
        default:
            return false
        }
    }

    private static func isHousekeepingRawTypeName(_ rawTypeName: String?) -> Bool {
        CascadeStep.isInternalHousekeepingRawTypeName(rawTypeName)
    }

    private static func mergeRepairedStep(current: CascadeStep, matched: CascadeStep) -> CascadeStep {
        var updated = current
        if current.type == .unspecified && current.rawTypeName != nil {
            if matched.type != .unspecified
                || matched.plannerResponse != nil
                || matched.errorMessage != nil
                || matched.requestedInteraction != nil
                || (matched.fallbackSummary?.isEmpty == false)
                || (matched.rawTypeName?.isEmpty == false && matched.rawTypeName != current.rawTypeName) {
                var next = matched
                if (next.fallbackSummary?.isEmpty ?? true), let existingFallback = current.fallbackSummary, !existingFallback.isEmpty {
                    next.fallbackSummary = existingFallback
                }
                updated = next
            }
        } else if current.type == .errorMessage,
                  (current.errorMessage?.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
                  !(matched.errorMessage?.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true) {
            updated = matched
        } else if current.type == .codeAction {
            if let matchedCa = matched.codeAction {
                let curCa = current.codeAction
                let improvesPath = (curCa == nil || curCa?.hasResolvedFilePath == false) && matchedCa.hasResolvedFilePath
                let improvesDiff = ((curCa?.diffPreviewLines.isEmpty ?? true) && !matchedCa.diffPreviewLines.isEmpty)
                    || ((curCa?.fileContent?.isEmpty ?? true) && !(matchedCa.fileContent?.isEmpty ?? true))
                    || ((curCa?.additions ?? 0) == 0 && (curCa?.deletions ?? 0) == 0 && (matchedCa.additions > 0 || matchedCa.deletions > 0))
                let improvesDesc = (curCa == nil || curCa?.hasMeaningfulDescription == false) && matchedCa.hasMeaningfulDescription
                if improvesPath || improvesDiff || improvesDesc {
                    updated = matched
                }
            } else if matched.type != .unspecified,
                      matched.type != .codeAction,
                      current.codeAction?.hasResolvedFilePath != true {
                updated = matched
            }
        }
        if let recoveredInteraction = matched.requestedInteraction,
           !recoveredInteraction.isUnrecognizedWireMember,
           (recoveredInteraction.rawMemberKey?.isEmpty == false || recoveredInteraction.kind != .approvalInteraction) {
            var mergedInteraction = recoveredInteraction
            if (mergedInteraction.rawSummary?.isEmpty ?? true),
               let existingSummary = current.requestedInteraction?.rawSummary,
               !existingSummary.isEmpty {
                mergedInteraction.rawSummary = existingSummary
            }
            updated.requestedInteraction = mergedInteraction
        }
        if (updated.sourceTrajectoryId?.isEmpty ?? true), let srcTid = matched.sourceTrajectoryId, !srcTid.isEmpty {
            updated.sourceTrajectoryId = srcTid
        }
        if updated.sourceStepIndex == nil, let srcIdx = matched.sourceStepIndex {
            updated.sourceStepIndex = srcIdx
        }
        if (updated.runCommand == nil || updated.runCommand?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == true),
           let matchedRc = matched.runCommand {
            updated.runCommand = matchedRc
        }
        return updated
    }

    private func cacheRepairedStep(_ step: CascadeStep, forKey key: String) {
        if repairedStepCache[key] == nil {
            repairedStepCacheOrder.append(key)
        }
        repairedStepCache[key] = step
        while repairedStepCacheOrder.count > 512 {
            let evicted = repairedStepCacheOrder.removeFirst()
            repairedStepCache.removeValue(forKey: evicted)
        }
    }

    private func markRepairAttempted(forKey key: String) {
        if attemptedRepairStepKeys.count >= 1024 {
            attemptedRepairStepKeys.removeAll(keepingCapacity: true)
        }
        attemptedRepairStepKeys.insert(key)
    }

    /// Forward-compatibility repair: if a Binary Protobuf trajectory contains either:
    /// 1. A `WAITING` step whose `RequestedInteraction` used a brand-new wire field number unknown to this build, OR
    /// 2. An unrecognized future `CortexStepType` (`.unspecified` with a non-nil `rawTypeName`) near the tail, OR
    /// 3. A `CORTEX_STEP_TYPE_ERROR_MESSAGE` step whose binary payload omitted its error message body,
    /// issues targeted JSON `GetCascadeTrajectorySteps(stepOffset:)` probes (reusing any tail slice already
    /// fetched in the same pass and caching repaired steps + learned housekeeping wire types per host).
    internal func repairUnrecognizedWireInteractionsIfNeeded(
        _ steps: [CascadeStep],
        cascadeId: String,
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false,
        allowNonCriticalRepair: Bool = true
    ) async -> [CascadeStep] {
        let totalStepCount = steps.count
        let targets = steps.indices.filter { idx in
            let step = steps[idx]
            let needsInteractionRepair = Self.needsInteractionWireRepair(step)
            let needsErrorRepair = step.type == .errorMessage
                && (step.errorMessage?.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            let tailSpan = totalStepCount - idx
            let needsStepTypeRepair = allowNonCriticalRepair
                && tailSpan <= 24
                && step.type == .unspecified
                && step.rawTypeName != nil
            let needsCodeActionRepair = allowNonCriticalRepair
                && tailSpan <= 24
                && Self.needsCodeActionWireRepair(step)
            return needsInteractionRepair
                || (needsErrorRepair && (allowNonCriticalRepair || tailSpan <= 16))
                || needsStepTypeRepair
                || needsCodeActionRepair
        }
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        var repaired = steps
        if targets.isEmpty {
            applyLearnedWireStepTypesLocally(to: &repaired, hostKey: hostKey)
            return repaired
        }
        var fetchedJsonByStepIndex: [Int: CascadeStep] = [:]
        var networkProbes = 0

        for idx in targets {
            let current = repaired[idx]
            let stepIndex = current.stepIndex
            let needsInteractionRepair = Self.needsInteractionWireRepair(current)
            let cacheKey = "\(hostKey)|\(cascadeId)|\(stepIndex)"
            let wireTypeKey = current.rawTypeName.map { "\(hostKey)|\($0)" }

            if let cached = repairedStepCache[cacheKey],
               (!needsInteractionRepair || cached.requestedInteraction?.isUnrecognizedWireMember != true) {
                repaired[idx] = Self.mergeRepairedStep(current: current, matched: cached)
                continue
            }
            if !needsInteractionRepair,
               let wireTypeKey,
               let learnedType = learnedWireStepTypeByHost[wireTypeKey],
               (Self.isHousekeepingStepType(learnedType) || learnedType == .generic) {
                var normalized = current
                normalized.type = learnedType
                normalized.rawTypeName = nil
                repaired[idx] = normalized
                continue
            }
            if !needsInteractionRepair,
               let wireTypeKey,
               learnedHousekeepingWireKeys.contains(wireTypeKey) {
                var normalized = current
                normalized.type = .checkpoint
                normalized.rawTypeName = nil
                repaired[idx] = normalized
                continue
            }
            if !needsInteractionRepair && attemptedRepairStepKeys.contains(cacheKey) {
                continue
            }

            var matched = fetchedJsonByStepIndex[stepIndex]
            if matched == nil {
                if !needsInteractionRepair && networkProbes >= 1 { continue }
                if networkProbes >= 4 { break }
                networkProbes += 1

                var reqBody: [String: JSONValue] = [
                    "cascadeId": .string(cascadeId),
                    "stepOffset": .int(stepIndex)
                ]
                if cascadeId.hasPrefix("v1/") {
                    reqBody["backend"] = .string("BACKEND_TYPE_REMOTE_AICODE")
                }
                do {
                    let jsonResp = try await callUnaryJSON(
                        method: "GetCascadeTrajectorySteps",
                        body: reqBody,
                        instanceUuidOverride: instanceUuidOverride,
                        allowCrossHostFailover: allowCrossHostFailover,
                        timeoutInterval: needsInteractionRepair ? 4.0 : 2.0
                    )
                    if let rawSteps = jsonResp["steps"]?.arrayValue, !rawSteps.isEmpty {
                        for (offset, item) in rawSteps.enumerated() {
                            if let dec = Self.decodeJSONStep(item, cascadeId: cascadeId, fallbackIndex: stepIndex + offset) {
                                fetchedJsonByStepIndex[dec.stepIndex] = dec
                            }
                        }
                    }
                    matched = fetchedJsonByStepIndex[stepIndex]
                } catch {
                    markRepairAttempted(forKey: cacheKey)
                    let isHeavyFailure: Bool = {
                        if Self.isJsonPayloadLimitError(error) { return true }
                        if case let AntigravityRPCError.httpError(code, _) = error {
                            return code == 502 || code == 503 || code == 504
                        }
                        return false
                    }()
                    if isHeavyFailure && !needsInteractionRepair { break }
                    continue
                }
            }

            guard let resolvedMatch = matched else {
                if !needsInteractionRepair {
                    markRepairAttempted(forKey: cacheKey)
                }
                continue
            }

            let updated = Self.mergeRepairedStep(current: current, matched: resolvedMatch)
            repaired[idx] = updated
            cacheRepairedStep(updated, forKey: cacheKey)
            markRepairAttempted(forKey: cacheKey)
            if let wireTypeKey, current.type == .unspecified {
                if resolvedMatch.type != .unspecified {
                    learnedWireStepTypeByHost[wireTypeKey] = resolvedMatch.type
                } else if Self.isHousekeepingRawTypeName(resolvedMatch.rawTypeName) {
                    learnedHousekeepingWireKeys.insert(wireTypeKey)
                }
            }
        }
        applyLearnedWireStepTypesLocally(to: &repaired, hostKey: hostKey)
        return repaired
    }

    /// On-demand targeted JSON repair for a single step (for example when tapping a historical
    /// Protobuf-decoded `codeAction` step in `SingleFileDiffSheetView` whose diff lines or file URI
    /// were outside the automatic tail repair window).
    public func fetchSingleStepDetailJSON(
        cascadeId: String,
        stepIndex: Int,
        instanceUuidOverride: String? = nil,
        allowCrossHostFailover: Bool = false
    ) async -> CascadeStep? {
        guard !cascadeId.isEmpty, stepIndex >= 0 else { return nil }
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        let cacheKey = "\(hostKey)|\(cascadeId)|\(stepIndex)"
        if let cached = repairedStepCache[cacheKey], !Self.needsCodeActionWireRepair(cached) {
            return cached
        }

        var reqBody: [String: JSONValue] = [
            "cascadeId": .string(cascadeId),
            "stepOffset": .int(stepIndex)
        ]
        if cascadeId.hasPrefix("v1/") {
            reqBody["backend"] = .string("BACKEND_TYPE_REMOTE_AICODE")
        }
        guard let jsonResp = try? await callUnaryJSON(
            method: "GetCascadeTrajectorySteps",
            body: reqBody,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: allowCrossHostFailover,
            timeoutInterval: 4.0
        ),
        let rawSteps = jsonResp["steps"]?.arrayValue, !rawSteps.isEmpty else {
            return nil
        }

        var target: CascadeStep?
        var decodedBatch: [CascadeStep] = []
        for (offset, item) in rawSteps.enumerated() {
            if let dec = Self.decodeJSONStep(item, cascadeId: cascadeId, fallbackIndex: stepIndex + offset) {
                decodedBatch.append(dec)
                if dec.stepIndex == stepIndex {
                    target = dec
                }
            }
        }
        for step in decodedBatch.prefix(32) {
            cacheRepairedStep(step, forKey: "\(hostKey)|\(cascadeId)|\(step.stepIndex)")
        }
        return target
    }

    private func applyLearnedWireStepTypesLocally(to steps: inout [CascadeStep], hostKey: String) {
        guard !learnedWireStepTypeByHost.isEmpty || !learnedHousekeepingWireKeys.isEmpty else { return }
        for idx in steps.indices {
            let current = steps[idx]
            guard current.type == .unspecified else { continue }
            if current.isWaitingForUser && current.requestedInteraction?.isUnrecognizedWireMember == true {
                continue
            }
            guard let rawType = current.rawTypeName else { continue }
            let wireTypeKey = "\(hostKey)|\(rawType)"
            if let learnedType = learnedWireStepTypeByHost[wireTypeKey],
               (Self.isHousekeepingStepType(learnedType) || learnedType == .generic) {
                var normalized = current
                normalized.type = learnedType
                normalized.rawTypeName = nil
                steps[idx] = normalized
            } else if learnedHousekeepingWireKeys.contains(wireTypeKey) {
                var normalized = current
                normalized.type = .checkpoint
                normalized.rawTypeName = nil
                steps[idx] = normalized
            }
        }
    }


    // MARK: - Conversation & Trajectory Operations (`UE01`, `UE03`, `UE07`)

    /// Fetches all sessions from either Desktop `language_server` (`trajectorySummaries` map)
    /// or Companion/Mock (`trajectories` array).
    public func getAllCascadeTrajectories(
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> [CascadeSummary] {
        let res = try await callUnaryJSON(
            method: "GetAllCascadeTrajectories",
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval
        )
        let now = Date()
        let allCloudProjects = Array(self.cachedCloudProjectsById.values)
        let effectiveUuid = instanceUuidOverride ?? resolvedInstanceUuid

        // Format A: Native Desktop `language_server` map `{"trajectorySummaries": {"<cascadeId>": {...}}}`
        if let summaryMap = res["trajectorySummaries"]?.objectValue {
            let decoded = summaryMap.compactMap { cascadeId, value -> CascadeSummary? in
                guard var s = Self.decodeTrajectorySummaryEntry(
                    cascadeId: cascadeId,
                    value: value,
                    now: now,
                    authoritativeAnnotations: true
                ) else {
                    return nil
                }
                s.originInstanceUuid = effectiveUuid
                s.originHostName = s.isCloud ? "Antigravity" : originHostName
                if let cp = Self.matchCloudProject(for: s, cloudProjects: allCloudProjects) {
                    s.isCloud = true
                    s.cloudProjectId = cp.cloudProjectId ?? cp.id
                    s.projectSlug = cp.name
                    s.workspaceUri = cp.workspaceUri
                    s.originHostName = "Antigravity"
                }
                return s
            }
            return decoded.sorted { lhs, rhs in
                if lhs.updatedAt != rhs.updatedAt {
                    return lhs.updatedAt > rhs.updatedAt
                }
                return lhs.cascadeId < rhs.cascadeId
            }
        }

        // Format B: Array `{"trajectories": [...]}`
        guard let list = res["trajectories"]?.arrayValue else { return [] }
        return list.compactMap { item -> CascadeSummary? in
            guard let obj = item.objectValue,
                  let id = obj["cascadeId"]?.stringValue,
                  let title = obj["title"]?.stringValue else { return nil }
            let rawUri = (obj["workspaceUri"]?.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let sourceHint = [obj["runtime"]?.stringValue, obj["source"]?.stringValue]
                .compactMap { $0 }
                .joined(separator: " ")
            let isCloud = (obj["isCloud"]?.boolValue ?? false)
                || (obj["cloud"]?.boolValue ?? false)
                || AntigravityCloudDetector.isCloudWorkspaceURI(rawUri, cascadeId: id, sourceHint: sourceHint)
            let isUnassigned = rawUri.isEmpty
                || AntigravityCloudDetector.isGenericContainerURI(rawUri)
                || AntigravityCloudDetector.isPlaygroundScratchURI(rawUri)
            let uri = isUnassigned
                ? (AntigravityCloudDetector.isPlaygroundScratchURI(rawUri) ? rawUri : "")
                : AntigravityCloudDetector.normalizeWorkspaceURI(rawUri, isCloud: isCloud)
            let explicitSlug = obj["projectSlug"]?.stringValue ?? obj["project"]?.stringValue
            let slug: String
            if let explicitSlug, !AntigravityCloudDetector.isNoProjectSlug(explicitSlug) {
                slug = explicitSlug
            } else if isUnassigned {
                slug = AntigravityCloudDetector.noProjectDisplayName
            } else {
                let comp = (rawUri as NSString).lastPathComponent
                slug = (comp.isEmpty || AntigravityCloudDetector.isNoProjectSlug(comp))
                    ? AntigravityCloudDetector.noProjectDisplayName
                    : comp
            }
            let statusName = obj["status"]?.stringValue ?? "CORTEX_STEP_STATUS_DONE"
            let stepCount = obj["stepCount"]?.intValue ?? 0
            let branch = isUnassigned ? "" : (obj["branchName"]?.stringValue ?? "main")
            let subtitle = obj["statusSubtitle"]?.stringValue ?? ""
            let updatedAt = Self.parseProtoTimestamp(obj["updatedAt"] ?? obj["lastModifiedTime"]) ?? now
            let relativeLabel = obj["relativeTimeLabel"]?.stringValue ?? Self.formatRelativeTimeLabel(from: updatedAt, now: now)
            return CascadeSummary(
                cascadeId: id,
                title: title,
                projectSlug: slug,
                workspaceUri: uri,
                branchName: branch,
                status: CortexStepStatus.from(jsonName: statusName),
                stepCount: stepCount,
                updatedAt: updatedAt,
                relativeTimeLabel: relativeLabel,
                statusSubtitle: subtitle,
                isPinned: obj["isPinned"]?.boolValue ?? false,
                isArchived: obj["isArchived"]?.boolValue ?? false,
                isUnread: obj["isUnread"]?.boolValue ?? false,
                isCloud: isCloud,
                originInstanceUuid: effectiveUuid,
                originHostName: isCloud ? "Antigravity" : originHostName,
                hasAuthoritativeAnnotations: true
            )
        }
    }

    public static func normalizeProtoModelEnum(_ modelId: String) -> String {
        let trimmed = modelId.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("MODEL_") {
            return trimmed
        }
        let lower = trimmed.lowercased()
        if lower.contains("orchestrator") {
            if lower.contains("carbon") { return "MODEL_ORCHESTRATOR_CARBON" }
            if lower.contains("argon") { return "MODEL_ORCHESTRATOR_ARGON" }
            return "MODEL_ORCHESTRATOR_NEON"
        }
        if lower.contains("neon") { return "MODEL_GOOGLE_GEMINI_4_NEON" }
        if lower.contains("carbon") { return "MODEL_GOOGLE_GEMINI_4_CARBON" }
        if lower.contains("argon") { return "MODEL_GOOGLE_GEMINI_4_ARGON" }
        if lower.contains("hydrogen") { return "MODEL_GOOGLE_GEMINI_4_HYDROGEN" }
        if lower.contains("flash") {
            return "MODEL_PLACEHOLDER_M18"
        }
        if lower.contains("sonnet") {
            return "MODEL_PLACEHOLDER_M35"
        }
        if lower.contains("opus") {
            return "MODEL_PLACEHOLDER_M26"
        }
        if lower.contains("low") {
            return "MODEL_PLACEHOLDER_M36"
        }
        if lower.contains("gemini") || lower.contains("pro") {
            return "MODEL_PLACEHOLDER_M37"
        }
        return "MODEL_PLACEHOLDER_M37"
    }

    /// Creates a new Cascade session (`StartCascade`) on either Local or Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`),
    /// supporting both project-bound workspaces and unassigned `No Project` sessions.
    public func startCascade(
        workspaceUri: String,
        initialPrompt: String = "",
        modelId: String = "MODEL_PLACEHOLDER_M37",
        cloudProjectId: String? = nil,
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil,
        localProjectId: String? = nil
    ) async throws -> String {
        let effectiveCloudProjectId: String? = {
            guard let raw = cloudProjectId?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !raw.isEmpty,
                  !AntigravityCloudDetector.isNoProjectSlug(raw) else {
                return nil
            }
            return raw
        }()
        let protoModel = Self.normalizeProtoModelEnum(modelId)
        let clientCid = UUID().uuidString.lowercased()
        let isCloudRequest = isCloud || (effectiveCloudProjectId != nil)

        // Direct OnePlatform 1-hop `StartCascade` for Antigravity Cloud:
        // completely bypasses the Mac mini Relay tunnel and never falls back to Desktop Relay
        // unless `shouldFallbackCloudToDesktopRelay()` is true.
        let trimmedInitialPrompt = initialPrompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let allowDesktopFallbackForStart = shouldFallbackCloudToDesktopRelay()
        if channel == .cloudRelay && isCloudRequest {
            if trimmedInitialPrompt.isEmpty {
                if !allowDesktopFallbackForStart {
                    throw AntigravityRPCError.httpError(
                        statusCode: 400,
                        body: "Antigravity Cloud requires an initial message prompt to start a conversation."
                    )
                }
            } else if directOnePlatformCloudUnsupported {
                if !allowDesktopFallbackForStart {
                    throw makeDirectCloudRPCError(operation: "start conversation", reason: "disabled")
                }
            } else {
                if let directId = try await tryStartAndSendDirectCloudCascade(
                    workspaceUri: workspaceUri,
                    message: initialPrompt,
                    attachments: [],
                    modelId: protoModel,
                    permissionPreset: nil,
                    cloudProjectId: effectiveCloudProjectId,
                    isModelAlias: false
                ), !directId.isEmpty {
                    return directId
                }
            }
        }

        let explicitLocal: String? = {
            guard !isCloudRequest,
                  let candidate = Self.nonEmptyString(localProjectId),
                  candidate.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) != .orderedSame,
                  !AntigravityCloudDetector.isNoProjectSlug(candidate) else {
                return nil
            }
            return candidate
        }()
        let isScratchOrContainerWorkspace = !workspaceUri.isEmpty && (
            AntigravityCloudDetector.isGenericContainerURI(workspaceUri)
                || AntigravityCloudDetector.isPlaygroundScratchURI(workspaceUri)
        )
        let effectiveLocalProjectId: String?
        if isCloudRequest || isScratchOrContainerWorkspace {
            effectiveLocalProjectId = nil
        } else if let explicitLocal {
            effectiveLocalProjectId = explicitLocal
        } else if !workspaceUri.isEmpty {
            effectiveLocalProjectId = await resolveLocalProjectIdForWorkspace(
                workspaceUri,
                instanceUuidOverride: instanceUuidOverride
            )
        } else {
            effectiveLocalProjectId = nil
        }
        let localProjEnvUnsupported: Bool = {
            guard !isCloudRequest, effectiveLocalProjectId != nil else { return false }
            let hostKey = capabilityHostKey(for: instanceUuidOverride)
            return capabilityProfilesByHost[hostKey]?
                .strippedFieldsByMethod["StartCascade"]?
                .contains(where: { $0.caseInsensitiveCompare("projectEnvConfig") == .orderedSame }) ?? false
        }()
        let shouldTryLocalProjectEnv = !isCloudRequest && effectiveLocalProjectId != nil && !localProjEnvUnsupported

        func buildStartPayload(
            cloudField: CloudTrajectoryBackendField?,
            useLocalProjectEnv: Bool = shouldTryLocalProjectEnv
        ) -> [String: JSONValue] {
            var payload: [String: JSONValue] = [
                "metadata": .object([
                    "ideName": .string("antigravity-ios"),
                    "ideVersion": .string(Self.clientAppVersion)
                ]),
                "modelId": .string(protoModel)
            ]
            if channel != .cloudRelay {
                payload["cascadeId"] = .string(clientCid)
            }
            if let effectiveCloudProjectId, !effectiveCloudProjectId.isEmpty {
                if let key = cloudField?.jsonKey {
                    payload[key] = .string("BACKEND_TYPE_REMOTE_AICODE")
                }
                payload["projectEnvConfig"] = .object([
                    "projectId": .string(effectiveCloudProjectId),
                    "defaultProjectEnvironment": .object([:])
                ])
            } else if isCloud {
                if let key = cloudField?.jsonKey {
                    payload[key] = .string("BACKEND_TYPE_REMOTE_AICODE")
                }
            } else if useLocalProjectEnv, let effectiveLocalProjectId {
                payload["projectEnvConfig"] = .object([
                    "projectId": .string(effectiveLocalProjectId),
                    "defaultProjectEnvironment": .object([:])
                ])
            } else if !workspaceUri.isEmpty && !AntigravityCloudDetector.isGenericContainerURI(workspaceUri) {
                payload["workspaceUris"] = .array([.string(workspaceUri)])
            }
            if !initialPrompt.isEmpty {
                payload["initialUserInput"] = .string(initialPrompt)
            }
            return payload
        }

        let candidates: [CloudTrajectoryBackendField?] = isCloudRequest
            ? orderedCloudBackendFields(for: "StartCascade", targetUuid: instanceUuidOverride).map { Optional($0) }
            : [nil]

        var lastError: Error? = nil
        var res: [String: JSONValue]? = nil
        var succeededCloudVariant: CloudTrajectoryBackendField? = nil
        for variant in candidates {
            if !isCloudRequest && shouldTryLocalProjectEnv {
                var localEnvError: AntigravityRPCError? = nil
                var attempt = 0
                while attempt < 2 {
                    attempt += 1
                    do {
                        res = try await callUnaryJSON(
                            method: "StartCascade",
                            body: buildStartPayload(cloudField: nil, useLocalProjectEnv: true),
                            instanceUuidOverride: instanceUuidOverride,
                            allowCrossHostFailover: false,
                            timeoutInterval: 45.0,
                            allowStripUnknownFields: false
                        )
                        localEnvError = nil
                        break
                    } catch let AntigravityRPCError.unauthorized(msg) {
                        throw AntigravityRPCError.unauthorized(msg)
                    } catch let AntigravityRPCError.httpError(statusCode, errBody) {
                        let httpErr = AntigravityRPCError.httpError(statusCode: statusCode, body: errBody)
                        if ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: statusCode, body: errBody)
                            || ![400, 404, 422].contains(statusCode) {
                            throw httpErr
                        }
                        if let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: errBody) {
                            mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                                profile.recordStrippedField(unknownField, forMethod: "StartCascade")
                            }
                            if unknownField.caseInsensitiveCompare("projectEnvConfig") != .orderedSame && attempt < 2 {
                                continue
                            }
                        } else if let effectiveLocalProjectId {
                            evictLocalProjectId(effectiveLocalProjectId, instanceUuidOverride: instanceUuidOverride)
                        }
                        localEnvError = httpErr
                        break
                    } catch {
                        throw error
                    }
                }
                if res != nil {
                    break
                }
                if let localEnvError {
                    if !workspaceUri.isEmpty && !AntigravityCloudDetector.isGenericContainerURI(workspaceUri) {
                        res = try await callUnaryJSON(
                            method: "StartCascade",
                            body: buildStartPayload(cloudField: nil, useLocalProjectEnv: false),
                            instanceUuidOverride: instanceUuidOverride,
                            allowCrossHostFailover: false,
                            timeoutInterval: 45.0,
                            allowStripUnknownFields: true
                        )
                        break
                    } else {
                        throw localEnvError
                    }
                }
            }
            do {
                res = try await callUnaryJSON(
                    method: "StartCascade",
                    body: buildStartPayload(cloudField: variant, useLocalProjectEnv: false),
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: isCloudRequest,
                    timeoutInterval: 45.0,
                    allowStripUnknownFields: !isCloudRequest || variant?.jsonKey == nil
                )
                if let variant {
                    succeededCloudVariant = variant
                    recordPreferredCloudBackendField(variant, for: "StartCascade", targetUuid: instanceUuidOverride)
                }
                break
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch let AntigravityRPCError.httpError(statusCode, errBody) {
                lastError = AntigravityRPCError.httpError(statusCode: statusCode, body: errBody)
                if let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: errBody) {
                    mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                        profile.recordStrippedField(unknownField, forMethod: "StartCascade")
                    }
                    let isBackendKey = unknownField.caseInsensitiveCompare("backend") == .orderedSame
                        || unknownField.caseInsensitiveCompare("backendType") == .orderedSame
                    if isBackendKey, let variant, variant != .none {
                        continue
                    }
                    if !isBackendKey, isCloudRequest, let variant, variant != .none {
                        res = try await callUnaryJSON(
                            method: "StartCascade",
                            body: buildStartPayload(cloudField: variant, useLocalProjectEnv: false),
                            instanceUuidOverride: instanceUuidOverride,
                            allowCrossHostFailover: true,
                            timeoutInterval: 45.0,
                            allowStripUnknownFields: true
                        )
                        succeededCloudVariant = variant
                        recordPreferredCloudBackendField(variant, for: "StartCascade", targetUuid: instanceUuidOverride)
                        break
                    }
                }
                throw AntigravityRPCError.httpError(statusCode: statusCode, body: errBody)
            } catch {
                throw error
            }
        }

        guard let responseObj = res else {
            throw lastError ?? AntigravityRPCError.httpError(statusCode: 502, body: "StartCascade failed")
        }
        if let returnedId = Self.extractServerCascadeId(from: responseObj) {
            if let succeededCloudVariant,
               let pinnedUuid = pinnedInstance(for: returnedId),
               pinnedUuid != instanceUuidOverride {
                recordPreferredCloudBackendField(succeededCloudVariant, for: "StartCascade", targetUuid: pinnedUuid)
            }
            if channel == .cloudRelay && isCloudRequest && !returnedId.contains("/") {
                // Bare UUID allocated by Desktop `language_server` Relay fallback does not exist in
                // OnePlatform's `JetskiRemoteAgentProxyService` table; mark missing so subsequent
                // `SendUserCascadeMessage` and `fetchAllTrajectorySteps` skip 3x 404 probes in 0ms.
                markDirectCloudCascadeMissing(returnedId)
            }
            return returnedId
        }
        if channel == .cloudRelay {
            throw AntigravityRPCError.httpError(statusCode: 502, body: "StartCascade did not return a conversation ID")
        }
        return clientCid
    }

    private func sendUserCascadeMessageToSingleInstance(
        cascadeId: String,
        baseBody: [String: JSONValue],
        isRemoteCloud: Bool,
        targetUuid: String?,
        allowCrossHostFailover: Bool
    ) async throws {
        let learnedCloudField = isRemoteCloud ? preferredLearnedCloudSendField(targetUuid: targetUuid) : nil
        let initialBody: [String: JSONValue] = {
            guard let key = learnedCloudField?.jsonKey else { return baseBody }
            var tagged = baseBody
            tagged[key] = .string("BACKEND_TYPE_REMOTE_AICODE")
            return tagged
        }()
        let hasInlineMedia = baseBody["media"] != nil

        do {
            _ = try await callUnaryJSON(
                method: "SendUserCascadeMessage",
                body: initialBody,
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: allowCrossHostFailover,
                timeoutInterval: 60.0
            )
            if let learnedCloudField,
               let key = learnedCloudField.jsonKey,
               !(capabilityProfilesByHost[capabilityHostKey(for: targetUuid)]?.strippedFieldsByMethod["SendUserCascadeMessage"]?.contains(key) ?? false) {
                recordPreferredCloudBackendField(learnedCloudField, for: "SendUserCascadeMessage", targetUuid: targetUuid)
            }
            return
        } catch let AntigravityRPCError.unauthorized(msg) {
            throw AntigravityRPCError.unauthorized(msg)
        } catch {
            if error is CancellationError || !ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                throw error
            }
            // Wake dormant disk/remote trajectory into language_server memory before retrying.
            do {
                try await loadTrajectory(
                    cascadeId: cascadeId,
                    isCloud: isRemoteCloud,
                    instanceUuidOverride: targetUuid,
                    timeoutInterval: 5.5
                )
            } catch let AntigravityRPCError.unauthorized(msg) {
                throw AntigravityRPCError.unauthorized(msg)
            } catch {
                if error is CancellationError { throw error }
                // Best-effort wake; still retry SendUserCascadeMessage (and Cloud backend variants below).
            }

            var retryError: Error? = nil
            if !(isRemoteCloud && hasInlineMedia) {
                do {
                    _ = try await callUnaryJSON(
                        method: "SendUserCascadeMessage",
                        body: baseBody,
                        instanceUuidOverride: targetUuid,
                        allowCrossHostFailover: allowCrossHostFailover,
                        timeoutInterval: 60.0
                    )
                    return
                } catch let AntigravityRPCError.unauthorized(msg) {
                    throw AntigravityRPCError.unauthorized(msg)
                } catch {
                    if error is CancellationError || !ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                        throw error
                    }
                    retryError = error
                }
            }

            if isRemoteCloud {
                let cloudVariants = orderedCloudBackendFields(for: "SendUserCascadeMessage", targetUuid: targetUuid)
                    .filter { $0.jsonKey != nil }
                for variant in cloudVariants {
                    guard let key = variant.jsonKey else { continue }
                    var taggedBody = baseBody
                    taggedBody[key] = .string("BACKEND_TYPE_REMOTE_AICODE")
                    do {
                        _ = try await callUnaryJSON(
                            method: "SendUserCascadeMessage",
                            body: taggedBody,
                            instanceUuidOverride: targetUuid,
                            allowCrossHostFailover: allowCrossHostFailover,
                            timeoutInterval: 60.0,
                            allowStripUnknownFields: false
                        )
                        recordPreferredCloudBackendField(variant, for: "SendUserCascadeMessage", targetUuid: targetUuid)
                        return
                    } catch let AntigravityRPCError.unauthorized(msg) {
                        throw AntigravityRPCError.unauthorized(msg)
                    } catch let AntigravityRPCError.httpError(statusCode, errBody) {
                        let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: errBody)
                        if let unknownField {
                            mutateCapabilityProfile(for: targetUuid) { profile in
                                profile.recordStrippedField(unknownField, forMethod: "SendUserCascadeMessage")
                            }
                            let isBackendKey = unknownField.caseInsensitiveCompare("backend") == .orderedSame
                                || unknownField.caseInsensitiveCompare("backendType") == .orderedSame
                            if !isBackendKey {
                                do {
                                    _ = try await callUnaryJSON(
                                        method: "SendUserCascadeMessage",
                                        body: taggedBody,
                                        instanceUuidOverride: targetUuid,
                                        allowCrossHostFailover: allowCrossHostFailover,
                                        timeoutInterval: 60.0,
                                        allowStripUnknownFields: true
                                    )
                                    recordPreferredCloudBackendField(variant, for: "SendUserCascadeMessage", targetUuid: targetUuid)
                                    return
                                } catch let AntigravityRPCError.unauthorized(msg) {
                                    throw AntigravityRPCError.unauthorized(msg)
                                } catch let AntigravityRPCError.httpError(healStatus, healBody) {
                                    if ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(statusCode: healStatus, body: healBody) {
                                        continue
                                    }
                                    throw AntigravityRPCError.httpError(statusCode: healStatus, body: healBody)
                                }
                            }
                        }
                        if unknownField != nil
                            || statusCode == 400
                            || ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(statusCode: statusCode, body: errBody) {
                            continue
                        }
                        throw AntigravityRPCError.httpError(statusCode: statusCode, body: errBody)
                    } catch {
                        throw error
                    }
                }
                if hasInlineMedia {
                    do {
                        _ = try await callUnaryJSON(
                            method: "SendUserCascadeMessage",
                            body: baseBody,
                            instanceUuidOverride: targetUuid,
                            allowCrossHostFailover: allowCrossHostFailover,
                            timeoutInterval: 60.0
                        )
                        return
                    } catch let AntigravityRPCError.unauthorized(msg) {
                        throw AntigravityRPCError.unauthorized(msg)
                    } catch {
                        if error is CancellationError || !ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                            throw error
                        }
                        retryError = error
                    }
                }
            }
            throw retryError ?? error
        }
    }

    /// Builds the upstream `cascadeConfig.plannerConfig.toolConfig` dictionary for a resolved `AgentPermissionPreset`.
    /// Explicitly encodes local `Auto` (`CASCADE_COMMANDS_AUTO_EXECUTION_AUTO`) distinct from `Default`, `Request Review`, and `Turbo`.
    public static func buildToolConfig(for preset: AgentPermissionPreset) -> [String: JSONValue] {
        switch preset {
        case .requestReview:
            return [
                "runCommand": .object([
                    "autoCommandConfig": .object([
                        "autoExecutionPolicy": .string("CASCADE_COMMANDS_AUTO_EXECUTION_OFF")
                    ])
                ]),
                "notifyUser": .object([
                    "artifactReviewMode": .string("ARTIFACT_REVIEW_MODE_ALWAYS")
                ])
            ]
        case .auto:
            return [
                "runCommand": .object([
                    "autoCommandConfig": .object([
                        "autoExecutionPolicy": .string("CASCADE_COMMANDS_AUTO_EXECUTION_AUTO")
                    ])
                ]),
                "notifyUser": .object([
                    "artifactReviewMode": .string("ARTIFACT_REVIEW_MODE_AUTO")
                ])
            ]
        case .turbo:
            return [
                "runCommand": .object([
                    "autoCommandConfig": .object([
                        "autoExecutionPolicy": .string("CASCADE_COMMANDS_AUTO_EXECUTION_EAGER")
                    ])
                ]),
                "notifyUser": .object([
                    "artifactReviewMode": .string("ARTIFACT_REVIEW_MODE_TURBO")
                ])
            ]
        case .defaultPolicy, .inheritGlobal:
            return [
                "notifyUser": .object([
                    "artifactReviewMode": .string("ARTIFACT_REVIEW_MODE_AUTO")
                ])
            ]
        }
    }

    /// Sends a user prompt + rich multimodal/context items + model/mode/effort/permission config (`SendUserCascadeMessage`).
    /// Encodes `Planning` vs `Fast` via `conversational.agenticMode` (`CONVERSATIONAL_PLANNER_MODE_DEFAULT`),
    /// applies the selected `AgentPermissionPreset` via `plannerConfig.toolConfig`,
    /// and sets `planModel` alongside `requestedModel` for Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) sessions.
    public func sendUserCascadeMessage(
        cascadeId: String,
        message: String,
        attachments: [ComposerAttachmentChip] = [],
        modelId: String,
        effort: ThinkingEffortLevel = .high,
        mode: CascadeExecutionMode = .planning,
        agentPersona: String = "Default",
        isModelAlias: Bool = false,
        isCloud: Bool = false,
        permissionPreset: AgentPermissionPreset? = nil,
        instanceUuidOverride: String? = nil,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        clientMessageId: String? = nil
    ) async throws {
        let resolvedClientMessageId: String? = {
            if let explicit = clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            return "msg-\(UUID().uuidString.lowercased())"
        }()
        var items: [JSONValue] = [.object(["text": .string(message)])]
        var mediaItems: [JSONValue] = []
        for chip in attachments {
            if let b64 = chip.inlineBase64Data, !b64.isEmpty {
                let resolvedMime: String = {
                    if let explicit = chip.mimeType, !explicit.isEmpty { return explicit }
                    switch chip.kind {
                    case .imageScreenshot: return "image/jpeg"
                    case .pdfDocument: return "application/pdf"
                    case .audioRecording: return "audio/m4a"
                    case .videoClip: return "video/mp4"
                    default: return "application/octet-stream"
                    }
                }()
                var mediaObj: [String: JSONValue] = [
                    "mimeType": .string(resolvedMime),
                    "inlineData": .string(b64)
                ]
                if !chip.label.isEmpty {
                    mediaObj["description"] = .string(chip.label)
                }
                mediaItems.append(.object(mediaObj))
                continue
            }
            switch chip.kind {
            case .imageScreenshot, .audioRecording, .videoClip, .pdfDocument, .archiveZip, .genericFile, .fileMention:
                items.append(
                    .object([
                        "item": .object([
                            "file": .object([
                                "absoluteUri": .string(chip.targetUri)
                            ])
                        ])
                    ])
                )
            case .folder:
                items.append(
                    .object([
                        "item": .object([
                            "directory": .object([
                                "absoluteUri": .string(chip.targetUri)
                            ])
                        ])
                    ])
                )
            case .ruleMention:
                var ruleName = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
                if ruleName.hasPrefix("@rule:") {
                    ruleName = String(ruleName.dropFirst("@rule:".count))
                } else if ruleName.hasPrefix("@") {
                    ruleName = String(ruleName.dropFirst())
                }
                ruleName = ruleName.trimmingCharacters(in: .whitespacesAndNewlines)
                var ruleObj: [String: JSONValue] = ["rulePath": .string(chip.targetUri)]
                if !ruleName.isEmpty { ruleObj["ruleName"] = .string(ruleName) }
                items.append(.object(["item": .object(["rule": .object(ruleObj)])]))
            case .conversationMention:
                var convTitle = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
                if convTitle.hasPrefix("@") { convTitle = String(convTitle.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines) }
                var convObj: [String: JSONValue] = ["id": .string(chip.targetUri)]
                if !convTitle.isEmpty { convObj["title"] = .string(convTitle) }
                items.append(.object(["item": .object(["conversation": .object(convObj)])]))
            case .pluginMention:
                var displayName = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
                if displayName.hasPrefix("@") { displayName = String(displayName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines) }
                let rawPluginName = chip.targetUri.hasPrefix("plugin://")
                    ? String(chip.targetUri.dropFirst("plugin://".count)).trimmingCharacters(in: .whitespacesAndNewlines)
                    : chip.targetUri.trimmingCharacters(in: .whitespacesAndNewlines)
                let pluginName = rawPluginName.isEmpty ? displayName : rawPluginName
                var pluginObj: [String: JSONValue] = [
                    "name": .string(pluginName),
                    "path": .string(chip.targetUri)
                ]
                if !displayName.isEmpty { pluginObj["displayName"] = .string(displayName) }
                items.append(.object(["item": .object(["plugin": .object(pluginObj)])]))
            case .skill, .action:
                var cmdName = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
                if cmdName.hasPrefix("/") || cmdName.hasPrefix("@") {
                    cmdName = String(cmdName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
                }
                let cmdType = chip.kind == .skill ? "SLASH_COMMAND_TYPE_SKILL" : "SLASH_COMMAND_TYPE_SYSTEM"
                items.append(
                    .object([
                        "item": .object([
                            "slashCommand": .object([
                                "info": .object([
                                    "name": .string(cmdName.isEmpty ? chip.targetUri : cmdName),
                                    "type": .string(cmdType)
                                ])
                            ])
                        ])
                    ])
                )
            case .terminalLog:
                let procId = chip.targetUri.hasPrefix("terminal://")
                    ? String(chip.targetUri.dropFirst("terminal://".count)).trimmingCharacters(in: .whitespacesAndNewlines)
                    : chip.targetUri.trimmingCharacters(in: .whitespacesAndNewlines)
                let termName = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
                var termObj: [String: JSONValue] = [:]
                if !procId.isEmpty { termObj["processId"] = .string(procId) }
                if !termName.isEmpty { termObj["name"] = .string(termName) }
                items.append(.object(["item": .object(["terminal": .object(termObj)])]))
            case .codeQuote:
                let rawUri = chip.targetUri
                var baseUri = rawUri
                var startLine: Int? = nil
                var endLine: Int? = nil
                if let regex = try? NSRegularExpression(pattern: #"^(.*?)(?:#L(\d+)(?:-L?(\d+))?|:(\d+)(?:-(\d+))?)$"#),
                   let match = regex.firstMatch(in: rawUri, range: NSRange(rawUri.startIndex..., in: rawUri)) {
                    if let r = Range(match.range(at: 1), in: rawUri), !rawUri[r].isEmpty {
                        baseUri = String(rawUri[r])
                    }
                    if let r = Range(match.range(at: 2), in: rawUri), let v = Int(rawUri[r]) {
                        startLine = v
                    } else if let r = Range(match.range(at: 4), in: rawUri), let v = Int(rawUri[r]) {
                        startLine = v
                    }
                    if let r = Range(match.range(at: 3), in: rawUri), let v = Int(rawUri[r]) {
                        endLine = v
                    } else if let r = Range(match.range(at: 5), in: rawUri), let v = Int(rawUri[r]) {
                        endLine = v
                    } else {
                        endLine = startLine
                    }
                }
                if baseUri.hasPrefix("file://") || baseUri.hasPrefix("/") {
                    var rangeObj: [String: JSONValue] = ["absoluteUri": .string(baseUri)]
                    if let startLine { rangeObj["startLine"] = .int(startLine) }
                    if let endLine { rangeObj["endLine"] = .int(endLine) }
                    items.append(.object(["item": .object(["fileLineRange": .object(rangeObj)])]))
                } else {
                    items.append(
                        .object([
                            "item": .object([
                                "textBlock": .object([
                                    "label": .string(chip.label),
                                    "content": .string(rawUri)
                                ])
                            ])
                        ])
                    )
                }
            }
        }

        let protoModel = Self.normalizeProtoModelEnum(modelId)
        let requestedModelPayload: JSONValue = isModelAlias
            ? .object(["alias": .string(modelId)])
            : .object(["model": .string(protoModel)])

        let isRemoteCloud = isKnownCloudCascade(cascadeId, isCloudHint: isCloud)
        let effectivePermission = (permissionPreset ?? .inheritGlobal).resolvedForRuntime(isRemote: isRemoteCloud)
        let toolConfig = Self.buildToolConfig(for: effectivePermission)

        // Direct OnePlatform 1-hop `SendUserCascadeMessage` for Antigravity Cloud:
        // sends prompt + @file/@folder/@code scope items + inline media + model override directly to
        // `aicode.clients6.google.com` with 3x backoff retry and never falls back to Desktop Relay
        // unless `shouldFallbackCloudToDesktopRelay()` is true.
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if channel == .cloudRelay && isRemoteCloud {
            if directOnePlatformCloudUnsupported || unsupportedDirectOnePlatformMethods.contains("SendUserCascadeMessage") {
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(operation: "send message", reason: "disabled")
                }
            } else {
                var candidates = buildDirectCloudConversationCandidates(for: cascadeId)
                if candidates.isEmpty {
                    if !allowDesktopFallback {
                        throw makeDirectCloudRPCError(
                            operation: "send message",
                            reason: "http-404:conversation-not-found"
                        )
                    }
                } else {
                    let sendStart = Date()
                    let cidTag = String(cascadeId.prefix(28))
                    var lastReason = "not-found"
                    let trimmedCascadeId = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
                    let hasMappedCloudId = trimmedCascadeId.contains("/")
                        || authoritativeCloudIds.contains(trimmedCascadeId)
                        || qualifiedCloudIdByBareId[trimmedCascadeId] != nil
                    let hasInlineMedia = attachments.contains(where: { !($0.inlineBase64Data ?? "").isEmpty })
                    if !hasMappedCloudId && candidates.count > 1 && hasInlineMedia {
                        // Resolve unmapped bare UUIDs via 55-byte `GetConversation(pageSize: 1)` probes
                        // BEFORE uploading multi-MB photo payloads 3 times sequentially to 404 endpoints.
                        let resolved = try await resolveMultiCandidateDirectCloudId(
                            cascadeId: cascadeId,
                            candidates: candidates
                        )
                        if let matched = resolved.matchedId {
                            candidates = [matched]
                        } else {
                            candidates = []
                            lastReason = resolved.lastReason
                        }
                    }
                    let resolvedCloudModel = await resolveDirectCloudModelId(
                        requestedModelId: isModelAlias ? modelId : protoModel,
                        isModelAlias: isModelAlias,
                        fetchCatalogIfMissing: false
                    )
                    var allNotFound = !candidates.isEmpty
                    for candidate in candidates {
                        if Task.isCancelled { throw CancellationError() }
                        let bodyWithConfig = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
                            cascadeId: candidate,
                            messageText: message,
                            attachments: attachments,
                            modelId: resolvedCloudModel,
                            isModelAlias: isModelAlias && resolvedCloudModel != nil,
                            deliveryStrategy: deliveryStrategy.protoInt,
                            clientMessageId: resolvedClientMessageId,
                            includeConfigOverrides: true
                        )
                        let bodyWithoutConfig = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
                            cascadeId: candidate,
                            messageText: message,
                            attachments: attachments,
                            modelId: nil,
                            isModelAlias: false,
                            deliveryStrategy: 0,
                            clientMessageId: nil,
                            includeConfigOverrides: false
                        )
                        var stopCandidateLoop = false
                        do {
                            var res = try await callDirectOnePlatformUnary(
                                rpcMethod: "SendUserCascadeMessage",
                                requestBody: bodyWithConfig,
                                timeoutInterval: 30.0,
                                allowNotFoundOn400: true
                            )
                            var initialReason: String? = {
                                switch res {
                                case .ok: return nil
                                case .notFound(let d): return d
                                case .unavailable(let r): return r
                                }
                            }()
                            if let reason = initialReason, Self.isDirectOnePlatformPreconditionReason(reason) {
                                let wakeOutcome = try await ensureThreePVmDirect(
                                    cascadeId: candidate,
                                    maxWaitMs: directCloudEnsureEnvMaxWaitMs
                                )
                                if wakeOutcome.isConnected {
                                    res = try await callDirectOnePlatformUnary(
                                        rpcMethod: "SendUserCascadeMessage",
                                        requestBody: bodyWithConfig,
                                        timeoutInterval: 30.0,
                                        allowNotFoundOn400: true
                                    )
                                    initialReason = {
                                        switch res {
                                        case .ok: return nil
                                        case .notFound(let d): return d
                                        case .unavailable(let r): return r
                                        }
                                    }()
                                }
                            }
                            if let reason = initialReason,
                               Self.isDirectOnePlatformInvalidArgumentReason(reason),
                               bodyWithConfig != bodyWithoutConfig {
                                res = try await callDirectOnePlatformUnary(
                                    rpcMethod: "SendUserCascadeMessage",
                                    requestBody: bodyWithoutConfig,
                                    timeoutInterval: 30.0,
                                    allowNotFoundOn400: true
                                )
                            }
                            switch res {
                            case .ok(let payload):
                                let returnedId = DirectOnePlatformCodec.decodeSendUserCascadeMessageResponse(payload) ?? candidate
                                recordDirectCloudConversationMatch(bareOrRawId: cascadeId, matchedId: returnedId)
                                let ms = Int(Date().timeIntervalSince(sendStart) * 1000)
                                Self.logStepSyncDiagnostic("CloudSend(directCloud) OK cid=\(cidTag) att=\(attachments.count) t=\(ms)ms")
                                return
                            case .notFound(let detail):
                                lastReason = detail
                                if Self.isDirectOnePlatformInvalidArgumentReason(detail)
                                    || Self.isDirectOnePlatformPreconditionReason(detail) {
                                    allNotFound = false
                                    stopCandidateLoop = true
                                }
                            case .unavailable(let reason):
                                allNotFound = false
                                lastReason = reason
                                stopCandidateLoop = true
                            }
                        } catch is CancellationError {
                            throw CancellationError()
                        } catch {
                            if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                                throw CancellationError()
                            }
                            allNotFound = false
                            lastReason = (error as? URLError)?.code == .timedOut
                                ? "timeout"
                                : String(error.localizedDescription.prefix(80))
                            stopCandidateLoop = true
                        }
                        if stopCandidateLoop {
                            break
                        }
                        if directOnePlatformCloudUnsupported
                            || unsupportedDirectOnePlatformMethods.contains("SendUserCascadeMessage")
                            || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                            allNotFound = false
                            break
                        }
                    }
                    if allNotFound && lastReason.hasPrefix("http-404") && !directOnePlatformCloudUnsupported {
                        markDirectCloudCascadeMissing(cascadeId)
                    }
                    let ms = Int(Date().timeIntervalSince(sendStart) * 1000)
                    Self.logStepSyncDiagnostic("CloudSend(directCloud) failed cid=\(cidTag) reason=\(lastReason) t=\(ms)ms")
                    if !allowDesktopFallback {
                        throw makeDirectCloudRPCError(
                            operation: "send message",
                            reason: lastReason,
                            timedOut: lastReason == "timeout"
                        )
                    }
                    let allKnownDesktopsOffline = !cachedRelayInstances.isEmpty
                        && !cachedRelayInstances.contains(where: \.status.isReachable)
                    if allKnownDesktopsOffline && !directOnePlatformCloudUnsupported {
                        throw AntigravityRPCError.httpError(
                            statusCode: 502,
                            body: "Antigravity Cloud could not send message (\(lastReason)). Tap Retry."
                        )
                    }
                }
            }
        }

        var plannerConfig: [String: JSONValue] = [
            "conversational": .object([
                "plannerMode": .string("CONVERSATIONAL_PLANNER_MODE_DEFAULT"),
                "agenticMode": .bool(mode == .planning)
            ]),
            "toolConfig": .object(toolConfig),
            "requestedModel": requestedModelPayload,
            "thinkingEffort": .string(effort.protoWireValue)
        ]
        if agentPersona != "Default" && !agentPersona.isEmpty {
            plannerConfig["agentPersona"] = .string(agentPersona)
        }
        plannerConfig["permissionPreset"] = .string(effectivePermission.rawValue)
        if isRemoteCloud && !isModelAlias && protoModel.hasPrefix("MODEL_") {
            plannerConfig["planModel"] = .string(protoModel)
        }

        let modelCfgObj: [String: JSONValue] = [
            "modelId": .string(modelId),
            "thinkingEffort": .string(effort.protoWireValue),
            "mode": .string(mode.rawValue.uppercased()),
            "agentPersona": .string(agentPersona),
            "permissionPreset": .string(effectivePermission.rawValue)
        ]

        var requestBody: [String: JSONValue] = [
            "cascadeId": .string(cascadeId),
            "items": .array(items),
            "userResponse": .string(message),
            "metadata": .object([
                "ideName": .string("antigravity-ios"),
                "ideVersion": .string(Self.clientAppVersion)
            ]),
            "cascadeConfig": .object([
                "plannerConfig": .object(plannerConfig)
            ]),
            "modelConfig": .object(modelCfgObj)
        ]
        if !mediaItems.isEmpty {
            requestBody["media"] = .array(mediaItems)
        }
        if deliveryStrategy != .unspecified {
            requestBody["deliveryStrategy"] = .string(deliveryStrategy.protoWireName)
        }
        if let resolvedClientMessageId, !resolvedClientMessageId.isEmpty {
            requestBody["clientMessageId"] = .string(resolvedClientMessageId)
        }

        if channel != .cloudRelay {
            try await sendUserCascadeMessageToSingleInstance(
                cascadeId: cascadeId,
                baseBody: requestBody,
                isRemoteCloud: isRemoteCloud,
                targetUuid: instanceUuidOverride,
                allowCrossHostFailover: false
            )
            return
        }

        let pinnedTarget = pinnedInstance(for: cascadeId)
        let primaryTarget = selectReachableRelayUuid(
            preferred: pinnedTarget ?? instanceUuidOverride,
            allowCrossHostFailover: isRemoteCloud
        )
        let initialTarget = (primaryTarget?.isEmpty == false) ? primaryTarget : instanceUuidOverride

        let primaryError: Error
        do {
            try await sendUserCascadeMessageToSingleInstance(
                cascadeId: cascadeId,
                baseBody: requestBody,
                isRemoteCloud: isRemoteCloud,
                targetUuid: initialTarget,
                allowCrossHostFailover: isRemoteCloud
            )
            return
        } catch let AntigravityRPCError.unauthorized(msg) {
            throw AntigravityRPCError.unauthorized(msg)
        } catch {
            if error is CancellationError || !ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                throw error
            }
            primaryError = error
        }

        // Primary instance confirmed `not_found`. Probe reachable peer instances (all reachable
        // peers for Cloud; same-host-family peers for Local).
        let resolvedPrimary = initialTarget ?? resolvedInstanceUuid ?? ""
        var probedUuids: Set<String> = []
        if !resolvedPrimary.isEmpty {
            probedUuids.insert(resolvedPrimary)
        }
        for pass in 0..<2 {
            let instancesToSearch: [RelayInstanceInfo]
            if pass == 0 {
                instancesToSearch = cachedRelayInstances
            } else {
                guard let refreshed = try? await listRelayInstances(timeoutInterval: 4.0),
                      !refreshed.isEmpty else {
                    break
                }
                self.cachedRelayInstances = refreshed
                instancesToSearch = refreshed
            }
            guard !instancesToSearch.isEmpty else { continue }
            let seedUuid = resolvedPrimary.isEmpty ? (instanceUuidOverride ?? resolvedInstanceUuid) : resolvedPrimary
            let familySeed = instancesToSearch.first(where: { $0.uuid == seedUuid })?.name
                ?? (instanceUuidOverride == nil && !Self.isWildcardRelayIdentifier(targetInstanceIdentifier) ? targetInstanceIdentifier : "")
            let peers = instancesToSearch.filter { inst in
                guard inst.status.isReachable && !probedUuids.contains(inst.uuid) else { return false }
                if isRemoteCloud { return true }
                return !familySeed.isEmpty && inst.sameHostFamily(as: familySeed)
            }
            for peer in peers {
                probedUuids.insert(peer.uuid)
                do {
                    try await sendUserCascadeMessageToSingleInstance(
                        cascadeId: cascadeId,
                        baseBody: requestBody,
                        isRemoteCloud: isRemoteCloud,
                        targetUuid: peer.uuid,
                        allowCrossHostFailover: false
                    )
                    recordPinnedInstance(for: cascadeId, instanceUuid: peer.uuid)
                    if instanceUuidOverride == nil && !isRemoteCloud {
                        self.resolvedInstanceUuid = peer.uuid
                    }
                    return
                } catch let AntigravityRPCError.unauthorized(msg) {
                    throw AntigravityRPCError.unauthorized(msg)
                } catch {
                    if error is CancellationError || !ProtocolCompatibilityEngine.isTrajectoryNotFoundError(error) {
                        throw error
                    }
                }
            }
        }

        throw primaryError
    }

    public func handleCascadeUserInteraction(
        _ payload: CascadeUserInteractionPayload,
        instanceUuidOverride: String? = nil
    ) async throws {
        if try await tryHandleInteractionDirectCloud(payload) {
            return
        }

        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: payload.cascadeId) ?? instanceUuidOverride)
            : instanceUuidOverride
        let effectiveTrajectoryId = payload.effectiveTrajectoryId
        var interactionObj: [String: JSONValue] = [
            "trajectoryId": .string(effectiveTrajectoryId),
            "stepIndex": .int(payload.stepIndex)
        ]

        if let rc = payload.runCommand {
            var rcObj: [String: JSONValue] = [
                "confirm": .bool(rc.confirm),
                "proposedCommandLine": .string(rc.proposedCommandLine),
                "submittedCommandLine": .string(rc.submittedCommandLine)
            ]
            if channel != .cloudRelay && rc.faceIdVerified {
                rcObj["faceIdVerified"] = .bool(true)
            }
            interactionObj["runCommand"] = .object(rcObj)
        } else if let perm = payload.permission {
            var permObj: [String: JSONValue] = [
                "allow": .bool(perm.allow),
                "scope": .string(perm.scope)
            ]
            if !perm.grantPatterns.isEmpty && perm.scope != "PERMISSION_SCOPE_ONCE" {
                permObj["persistGrants"] = .object([
                    "allow": .array(perm.grantPatterns.map(JSONValue.string)),
                    "deny": .array([])
                ])
            }
            interactionObj["permission"] = .object(permObj)
        } else if let fp = payload.filePermission {
            var fpObj: [String: JSONValue] = [
                "allow": .bool(fp.allow),
                "scope": .string(fp.scope)
            ]
            if let uri = fp.absolutePathUri, !uri.isEmpty {
                fpObj["absolutePathUri"] = .string(uri)
            }
            interactionObj["filePermission"] = .object(fpObj)
        } else if let qa = payload.askQuestion {
            let entryObj: [String: JSONValue] = [
                "selectedOptionIds": .array(qa.selectedOptions.map(JSONValue.string)),
                "writeInResponse": .string(qa.customResponse ?? ""),
                "skipped": .bool(false)
            ]
            interactionObj["askQuestion"] = .object([
                "responses": .array([.object(entryObj)]),
                "cancelled": .bool(false)
            ])
        } else if let confirm = payload.genericConfirm {
            let memberKey = payload.rawMemberKey ?? payload.kind.rawValue
            if payload.kind == .deploy {
                interactionObj[memberKey] = .object(["cancel": .bool(!confirm)])
            } else {
                var genericObj: [String: JSONValue] = ["confirm": .bool(confirm)]
                let kindsWithoutScope: Set<RequestedInteraction.MemberKind> = [
                    .approvalInteraction, .mcp, .sendCommandInput, .readUrlContent,
                    .openBrowserUrl, .browserAction, .runExtensionCode
                ]
                if !kindsWithoutScope.contains(payload.kind), let scope = payload.approvalScope {
                    genericObj["scope"] = .string(scope)
                }
                interactionObj[memberKey] = .object(genericObj)
            }
        }

        let requestBody: [String: JSONValue] = [
            "cascadeId": .string(payload.cascadeId),
            "interaction": .object(interactionObj)
        ]

        do {
            _ = try await callUnaryJSON(
                method: "HandleCascadeUserInteraction",
                body: requestBody,
                instanceUuidOverride: effectiveInstanceUuid
            )
        } catch let AntigravityRPCError.httpError(statusCode, errorBody)
            where statusCode == 400
                || errorBody.lowercased().contains("unknown field")
                || errorBody.lowercased().contains("invalid_argument") {
            // Retry with strict upstream-minimal proto3 fields matching `cortex.proto`
            var fallbackObj: [String: JSONValue] = [
                "trajectoryId": .string(effectiveTrajectoryId),
                "stepIndex": .int(payload.stepIndex)
            ]
            if let rc = payload.runCommand {
                fallbackObj["runCommand"] = .object([
                    "confirm": .bool(rc.confirm),
                    "proposedCommandLine": .string(rc.proposedCommandLine),
                    "submittedCommandLine": .string(rc.submittedCommandLine)
                ])
            } else if let perm = payload.permission {
                fallbackObj["permission"] = .object([
                    "allow": .bool(perm.allow),
                    "scope": .string(perm.allow ? "PERMISSION_SCOPE_ONCE" : "PERMISSION_SCOPE_UNSPECIFIED")
                ])
            } else if let fp = payload.filePermission {
                var minFp: [String: JSONValue] = [
                    "allow": .bool(fp.allow),
                    "scope": .string(fp.allow ? "PERMISSION_SCOPE_ONCE" : "PERMISSION_SCOPE_UNSPECIFIED")
                ]
                if let uri = fp.absolutePathUri, !uri.isEmpty {
                    minFp["absolutePathUri"] = .string(uri)
                }
                fallbackObj["filePermission"] = .object(minFp)
            } else if let qa = payload.askQuestion {
                var qaObj: [String: JSONValue] = [
                    "selectedOptions": .array(qa.selectedOptions.map(JSONValue.string))
                ]
                if let custom = qa.customResponse {
                    qaObj["customResponse"] = .string(custom)
                }
                fallbackObj["askQuestion"] = .object(qaObj)
            } else if let confirm = payload.genericConfirm {
                let memberKey = payload.rawMemberKey ?? payload.kind.rawValue
                let useAllowKey = errorBody.lowercased().contains("\"confirm\"")
                fallbackObj[memberKey] = .object([
                    (useAllowKey ? "allow" : "confirm"): .bool(confirm)
                ])
            } else {
                throw AntigravityRPCError.httpError(statusCode: statusCode, body: errorBody)
            }

            _ = try await callUnaryJSON(
                method: "HandleCascadeUserInteraction",
                body: [
                    "cascadeId": .string(payload.cascadeId),
                    "interaction": .object(fallbackObj)
                ],
                instanceUuidOverride: effectiveInstanceUuid
            )
        }
    }

    public func handleCascadeUserInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        instanceUuidOverride: String? = nil
    ) async throws {
        guard let payload = InteractionBuilder.buildPayload(step: step, decision: decision) else {
            throw AntigravityRPCError.interactionRejected
        }
        try await handleCascadeUserInteraction(payload, instanceUuidOverride: instanceUuidOverride)
    }

    public func cancelCascadeInvocation(
        cascadeId: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isRemoteCloud = isKnownCloudCascade(trimmed, isCloudHint: false)
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if channel == .cloudRelay && isRemoteCloud {
            if directOnePlatformCloudUnsupported {
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(operation: "cancel conversation", reason: "disabled")
                }
            } else {
                let candidates = buildDirectCloudConversationCandidates(for: trimmed)
                if candidates.isEmpty && !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "cancel conversation",
                        reason: "http-404:conversation-not-found"
                    )
                }
                let startTs = Date()
                var lastReason = "not-found"
                for candidate in candidates {
                    if Task.isCancelled { throw CancellationError() }
                    let bodyData = ProtobufStepCodec.encodeCancelCascadeRequest(cascadeId: candidate)
                    do {
                        let res = try await callDirectOnePlatformUnary(
                            rpcMethod: "CancelCascade",
                            requestBody: bodyData,
                            timeoutInterval: 8.0,
                            allowNotFoundOn400: true
                        )
                        switch res {
                        case .ok:
                            recordDirectCloudConversationMatch(bareOrRawId: trimmed, matchedId: candidate)
                            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                            Self.logStepSyncDiagnostic("CloudCancel(directCloud) OK cid=\(String(trimmed.prefix(28))) t=\(ms)ms")
                            return
                        case .notFound(let detail):
                            lastReason = detail
                            continue
                        case .unavailable(let reason):
                            lastReason = reason
                            break
                        }
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch {
                        if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                            throw CancellationError()
                        }
                        lastReason = (error as? URLError)?.code == .timedOut
                            ? "timeout"
                            : String(error.localizedDescription.prefix(80))
                        break
                    }
                    if directOnePlatformCloudUnsupported
                        || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                        break
                    }
                }
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudCancel(directCloud) failed cid=\(String(trimmed.prefix(28))) reason=\(lastReason) t=\(ms)ms")
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "cancel conversation",
                        reason: lastReason,
                        timedOut: lastReason == "timeout"
                    )
                }
                let allKnownDesktopsOffline = !cachedRelayInstances.isEmpty
                    && !cachedRelayInstances.contains(where: \.status.isReachable)
                if allKnownDesktopsOffline && !directOnePlatformCloudUnsupported {
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "Antigravity Cloud could not cancel conversation (\(lastReason))."
                    )
                }
            }
        }

        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: cascadeId) ?? instanceUuidOverride)
            : instanceUuidOverride
        _ = try await callUnaryJSON(
            method: "CancelCascadeInvocation",
            body: ["cascadeId": .string(cascadeId)],
            instanceUuidOverride: effectiveInstanceUuid
        )
    }

    public func pinCascade(
        cascadeId: String,
        isPinned: Bool,
        instanceUuidOverride: String? = nil
    ) async throws {
        if try await tryUpsertConversationConfigDirectCloud(cascadeId: cascadeId, isPinned: isPinned) {
            return
        }
        let annotationsBody: [String: JSONValue] = [
            "cascadeId": .string(cascadeId),
            "annotations": .object(["pinned": .bool(isPinned)]),
            "mergeAnnotations": .bool(true)
        ]
        if channel == .cloudRelay {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: annotationsBody,
                instanceUuidOverride: instanceUuidOverride
            )
            return
        }
        do {
            _ = try await callUnaryJSON(
                method: "PinCascade",
                body: [
                    "cascadeId": .string(cascadeId),
                    "isPinned": .bool(isPinned)
                ],
                instanceUuidOverride: instanceUuidOverride
            )
        } catch where ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: annotationsBody,
                instanceUuidOverride: instanceUuidOverride
            )
        }
    }

    public func renameCascade(
        cascadeId: String,
        newTitle: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        if try await tryUpsertConversationConfigDirectCloud(cascadeId: cascadeId, title: newTitle) {
            return
        }
        let annotationsBody: [String: JSONValue] = [
            "cascadeId": .string(cascadeId),
            "annotations": .object(["title": .string(newTitle)]),
            "mergeAnnotations": .bool(true)
        ]
        if channel == .cloudRelay {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: annotationsBody,
                instanceUuidOverride: instanceUuidOverride
            )
            return
        }
        do {
            _ = try await callUnaryJSON(
                method: "RenameCascade",
                body: [
                    "cascadeId": .string(cascadeId),
                    "title": .string(newTitle)
                ],
                instanceUuidOverride: instanceUuidOverride
            )
        } catch where ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: annotationsBody,
                instanceUuidOverride: instanceUuidOverride
            )
        }
    }

    public func moveCascadeToWorkspace(
        cascadeId: String,
        workspaceUri: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        _ = try await callUnaryJSON(
            method: "MoveCascadeToWorkspace",
            body: [
                "cascadeId": .string(cascadeId),
                "workspaceUri": .string(workspaceUri)
            ],
            instanceUuidOverride: instanceUuidOverride
        )
    }

    public func archiveCascade(
        cascadeId: String,
        isArchived: Bool = true,
        instanceUuidOverride: String? = nil
    ) async throws {
        if try await tryUpsertConversationConfigDirectCloud(cascadeId: cascadeId, isArchived: isArchived) {
            return
        }
        let annotationsBody: [String: JSONValue] = [
            "cascadeId": .string(cascadeId),
            "annotations": .object(["archived": .bool(isArchived)]),
            "mergeAnnotations": .bool(true)
        ]
        if channel == .cloudRelay {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: annotationsBody,
                instanceUuidOverride: instanceUuidOverride
            )
            return
        }
        do {
            _ = try await callUnaryJSON(
                method: "ArchiveCascade",
                body: [
                    "cascadeId": .string(cascadeId),
                    "isArchived": .bool(isArchived)
                ],
                instanceUuidOverride: instanceUuidOverride
            )
        } catch where ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: annotationsBody,
                instanceUuidOverride: instanceUuidOverride
            )
        }
    }

    public func deleteCascade(
        cascadeId: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        if try await tryDeleteConversationDirectCloud(cascadeId: cascadeId) {
            return
        }
        if channel == .cloudRelay {
            _ = try await callUnaryJSON(
                method: "DeleteCascadeTrajectory",
                body: ["cascadeId": .string(cascadeId)],
                instanceUuidOverride: instanceUuidOverride
            )
            return
        }
        do {
            _ = try await callUnaryJSON(
                method: "DeleteCascade",
                body: ["cascadeId": .string(cascadeId)],
                instanceUuidOverride: instanceUuidOverride
            )
        } catch where ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            _ = try await callUnaryJSON(
                method: "DeleteCascadeTrajectory",
                body: ["cascadeId": .string(cascadeId)],
                instanceUuidOverride: instanceUuidOverride
            )
        }
    }

    /// Synchronizes conversation read/unread state to Direct OnePlatform Cloud
    /// (`UpsertConversationConfig.last_user_view_time`) or Desktop / Cloud Relay
    /// (`UpdateConversationAnnotations` with `markedAsUnread` + `lastUserViewTime` fallback).
    public func setCascadeUnread(
        cascadeId: String,
        isUnread: Bool,
        updatedAt: Date? = nil,
        instanceUuidOverride: String? = nil
    ) async throws {
        guard !cascadeId.isEmpty else { return }
        let now = Date()
        let minValidSeconds: TimeInterval = 946_685_000.0 // 2000-01-01T00:03:20Z (> 946_684_800 decoder floor)
        let targetViewDate: Date
        if isUnread {
            let base = (updatedAt?.timeIntervalSince1970 ?? 0) > 946_745_000.0 ? updatedAt! : now
            let shifted = max(minValidSeconds, base.timeIntervalSince1970 - 60.0)
            targetViewDate = Date(timeIntervalSince1970: shifted)
        } else {
            let latest = max(now.timeIntervalSince1970, (updatedAt?.timeIntervalSince1970 ?? 0) + 1.0)
            targetViewDate = Date(timeIntervalSince1970: latest)
        }
        if try await tryUpsertConversationConfigDirectCloud(cascadeId: cascadeId, lastUserViewTime: targetViewDate) {
            return
        }
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let timestamp = formatter.string(from: targetViewDate)
        let primaryAnnotations: [String: JSONValue] = isUnread
            ? ["markedAsUnread": .bool(true)]
            : ["lastUserViewTime": .string(timestamp), "markedAsUnread": .bool(false)]
        do {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: [
                    "cascadeId": .string(cascadeId),
                    "annotations": .object(primaryAnnotations),
                    "mergeAnnotations": .bool(true)
                ],
                instanceUuidOverride: instanceUuidOverride,
                timeoutInterval: 8.0
            )
        } catch let err as AntigravityRPCError {
            if case .httpError(let code, _) = err, code == 400 {
                _ = try await callUnaryJSON(
                    method: "UpdateConversationAnnotations",
                    body: [
                        "cascadeId": .string(cascadeId),
                        "annotations": .object(["lastUserViewTime": .string(timestamp)]),
                        "mergeAnnotations": .bool(true)
                    ],
                    instanceUuidOverride: instanceUuidOverride,
                    timeoutInterval: 8.0
                )
            } else {
                throw err
            }
        }
    }

    /// Updates `annotations.lastUserViewTime` on Antigravity Desktop (`UpdateConversationAnnotations`)
    /// or 1-hop Direct OnePlatform (`UpsertConversationConfig`) for Cloud conversations
    /// so opening or marking a conversation as read on iOS clears the unread indicator everywhere.
    public func markCascadeViewed(
        cascadeId: String,
        viewedAt: Date = Date(),
        instanceUuidOverride: String? = nil
    ) async throws {
        guard !cascadeId.isEmpty else { return }
        if try await tryUpsertConversationConfigDirectCloud(cascadeId: cascadeId, lastUserViewTime: viewedAt) {
            return
        }
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let timestamp = formatter.string(from: viewedAt)
        _ = try await callUnaryJSON(
            method: "UpdateConversationAnnotations",
            body: [
                "cascadeId": .string(cascadeId),
                "annotations": .object(["lastUserViewTime": .string(timestamp)]),
                "mergeAnnotations": .bool(true)
            ],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: 6.0
        )
    }

}
