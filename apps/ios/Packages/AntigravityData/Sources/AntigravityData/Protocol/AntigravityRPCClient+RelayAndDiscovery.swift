import Foundation

/// Cloud Relay instance discovery, handshake/probe, federated summaries, model catalog, and Cloud projects.
extension AntigravityRPCClient {
    // MARK: - Cloud Relay `ApiService/ListInstances` & Instance Resolution

    /// Queries `POST /$rpc/devtools_jetski_boq_api_proto.ApiService/ListInstances` for a given `X-Goog-AuthUser`.
    public func listRelayInstances(
        authUserOverride: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> [RelayInstanceInfo] {
        let activeAuthUser = authUserOverride ?? authUser
        let urlString = "\(SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString))\(SAPISIDHashGenerator.apiServicePrefix)/ListInstances"
        guard let url = URL(string: urlString) else {
            throw AntigravityRPCError.invalidEndpoint
        }
        let listStart = Date()
        let primaryTimeout = timeoutInterval ?? 8.5
        func performRequest(apiKey: String?, attemptTimeout: TimeInterval = primaryTimeout) async throws -> (Data, HTTPURLResponse) {
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.cachePolicy = .reloadIgnoringLocalCacheData
            request.timeoutInterval = attemptTimeout
            #if os(iOS) || os(macOS)
            request.assumesHTTP3Capable = false
            #endif
            SAPISIDHashGenerator.applyApiServiceHeaders(
                to: &request,
                cookieHeader: sessionCookie ?? "",
                origin: relayOriginURL.absoluteString,
                authUser: activeAuthUser,
                apiKey: apiKey
            )
            request.httpBody = CloudRelayJSPBCodec.encodeListInstancesRequest()

            let (data, response) = try await Self.fetchDataWithWallClockTimeout(
                session: urlSession,
                request: request,
                timeoutSeconds: attemptTimeout + 0.5
            )
            guard let http = response as? HTTPURLResponse else {
                throw AntigravityRPCError.invalidEndpoint
            }
            await self.recordResponseSetCookies(from: http, originURL: self.relayOriginURL)
            return (data, http)
        }

        var activeApiKey = await resolveRelayApiKey()
        var triedKeys = Set<String>([activeApiKey ?? ""])
        let effectivePrimaryTimeout = remainingHandshakeBudget(min: 1.5, max: primaryTimeout)
        handshakeDiagBox.record("list(u=\(activeAuthUser)):req")
        var (data, http): (Data, HTTPURLResponse)
        do {
            (data, http) = try await performRequest(apiKey: activeApiKey, attemptTimeout: effectivePrimaryTimeout)
        } catch is CancellationError {
            throw CancellationError()
        } catch let urlErr as URLError where urlErr.code != .cancelled {
            // Self-heal half-open 5G/CG-NAT sockets on client-side transport drop/timeout by
            // resetting ONLY the unary pool and retrying once on a fresh TCP connection,
            // bounded by the shared handshake deadline so retries never blow past the hard watchdog.
            guard hasHandshakeBudgetAtLeast(2.5) else {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):err_noBudget(\(urlErr.code.rawValue))")
                throw urlErr
            }
            let retryTimeout = remainingHandshakeBudget(min: 1.5, max: primaryTimeout)
            handshakeDiagBox.record("list(u=\(activeAuthUser)):err_retry(\(urlErr.code.rawValue))")
            self.resetTransportConnectionPool(
                reason: "list_instances_transport_retry",
                force: true,
                includeStreaming: false
            )
            if !hasCustomURLSessionOverride {
                try? await Task.sleep(nanoseconds: 250_000_000)
            }
            do {
                (data, http) = try await performRequest(apiKey: activeApiKey, attemptTimeout: retryTimeout)
            } catch {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):err")
                throw error
            }
        } catch {
            handshakeDiagBox.record("list(u=\(activeAuthUser)):err")
            throw error
        }
        handshakeDiagBox.record("list(u=\(activeAuthUser)):http\(http.statusCode)")

        if http.statusCode == 400 || http.statusCode == 403 {
            let unwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
            let text = String(data: unwrapped, encoding: .utf8)
                ?? String(data: data, encoding: .utf8)
                ?? ""
            let isExplicitKeyError = SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: text)
            let originStr = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
            if isExplicitKeyError {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):keyErr")
                if let rejected = activeApiKey?.trimmingCharacters(in: .whitespacesAndNewlines), !rejected.isEmpty {
                    rejectedRelayApiKeys.insert(rejected)
                    if relayApiKey == rejected {
                        relayApiKey = nil
                    }
                    if !SAPISIDHashGenerator.isLoopbackOrigin(originStr) {
                        await KeychainStore.shared.clearRelayWebApiKey(forOrigin: originStr)
                    }
                }
            }
            let shouldRotate = (activeApiKey?.isEmpty != false) || isExplicitKeyError
            if shouldRotate {
                let hadPriorDiscovery = didRunOriginApiKeyDiscovery
                var candidates = await discoverRelayWebApiKeysFromOrigin(originStr: originStr, forceRefresh: false)
                let hasUntried = candidates.contains { !$0.isEmpty && !triedKeys.contains($0) && !rejectedRelayApiKeys.contains($0) }
                if hadPriorDiscovery && !hasUntried && isExplicitKeyError && !didForceRefreshInvalidApiKey {
                    didForceRefreshInvalidApiKey = true
                    candidates = await discoverRelayWebApiKeysFromOrigin(originStr: originStr, forceRefresh: true)
                }
                var rotationAttempts = 0
                for candidateKey in candidates {
                    if rotationAttempts >= 2 { break }
                    if rotationAttempts > 0 && Date().timeIntervalSince(listStart) >= 16.0 { break }
                    if activeHandshakeDeadline != nil && !hasHandshakeBudgetAtLeast(1.5) { break }
                    guard !candidateKey.isEmpty,
                          !rejectedRelayApiKeys.contains(candidateKey),
                          triedKeys.insert(candidateKey).inserted else { continue }
                    rotationAttempts += 1
                    handshakeDiagBox.record("list(u=\(activeAuthUser)):rot\(rotationAttempts)")
                    let rotTimeout = remainingHandshakeBudget(min: 1.5, max: min(primaryTimeout, 4.5))
                    let retry = try await performRequest(apiKey: candidateKey, attemptTimeout: rotTimeout)
                    data = retry.0
                    http = retry.1
                    activeApiKey = candidateKey
                    handshakeDiagBox.record("list(u=\(activeAuthUser)):rot\(rotationAttempts)_http\(http.statusCode)")
                    if (200..<300).contains(http.statusCode) {
                        relayApiKey = candidateKey
                        handshakeDiagBox.setKeySource("rotated(len=\(candidateKey.count))")
                        if !SAPISIDHashGenerator.isLoopbackOrigin(originStr) {
                            await KeychainStore.shared.saveRelayWebApiKey(candidateKey, forOrigin: originStr)
                        }
                        break
                    }
                    if http.statusCode == 400 || http.statusCode == 403 {
                        let retryUnwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
                        let retryText = String(data: retryUnwrapped, encoding: .utf8)
                            ?? String(data: data, encoding: .utf8)
                            ?? ""
                        if SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: retryText) {
                            rejectedRelayApiKeys.insert(candidateKey)
                            if relayApiKey == candidateKey {
                                relayApiKey = nil
                            }
                        }
                    }
                    if http.statusCode != 400 && http.statusCode != 403 {
                        break
                    }
                }
            }
        }

        if http.statusCode == 401 || http.statusCode == 403 {
            if suppressSilentRenewalForHandshake {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):skipRenewFresh")
            } else if !hasHandshakeBudgetAtLeast(4.0) {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):skipRenewBudget")
            } else if await self.attemptSilentSessionRenewal(reason: "http-\(http.statusCode)-ListInstances") {
                let renewedKey = self.relayApiKey ?? activeApiKey
                let renewRetryTimeout = remainingHandshakeBudget(min: 2.0, max: primaryTimeout)
                let retry = try await performRequest(apiKey: renewedKey, attemptTimeout: renewRetryTimeout)
                data = retry.0
                http = retry.1
                activeApiKey = renewedKey
                handshakeDiagBox.record("list(u=\(activeAuthUser)):renew_http\(http.statusCode)")
            }
        }

        if http.statusCode == 401 || http.statusCode == 403 {
            let unwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
            let text = String(data: unwrapped, encoding: .utf8)
                ?? String(data: data, encoding: .utf8)
                ?? "Google session expired or unauthorized"
            let keyLen = activeApiKey?.isEmpty == false ? "len:\(activeApiKey!.count)" : "none"
            let ck = SAPISIDHashGenerator.summarizeCookieNames(sessionCookie ?? "")
            throw AntigravityRPCError.unauthorized("HTTP \(http.statusCode) [ListInstances u=\(activeAuthUser) key=\(keyLen) ck=\(ck)]: \(text)")
        }
        guard (200..<300).contains(http.statusCode) else {
            let text = String(data: data, encoding: .utf8) ?? ""
            throw AntigravityRPCError.httpError(statusCode: http.statusCode, body: text)
        }
        let decodedInstances = try CloudRelayJSPBCodec.decodeListInstancesResponse(
            data,
            responseHeaders: http.allHeaderFields
        )
        for inst in decodedInstances {
            mutateCapabilityProfile(for: inst.uuid) { profile in
                if !inst.version.isEmpty {
                    profile.updateReportedVersion(inst.version)
                }
                profile.recordPassiveSignal(.streamChunking, state: inst.supportsChunking ? .supported : .unsupported)
            }
        }
        return decodedInstances
    }

    /// Returns the currently active reachable Cloud Relay instance, if resolved.
    public func currentActiveRelayInstance() -> RelayInstanceInfo? {
        if let resUuid = resolvedInstanceUuid,
           let matched = cachedRelayInstances.first(where: { $0.uuid == resUuid && $0.status.isReachable }) {
            return matched
        }
        if !Self.isWildcardRelayIdentifier(targetInstanceIdentifier),
           let matched = cachedRelayInstances.first(where: { $0.matches(identifier: targetInstanceIdentifier) && $0.status.isReachable }) {
            return matched
        }
        return nil
    }

    /// Looks up a cached Cloud Relay instance by UUID or hostname slug (including offline instances).
    public func relayInstance(matching identifier: String) -> RelayInstanceInfo? {
        let trimmed = identifier.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        return cachedRelayInstances.first(where: { $0.uuid == trimmed || $0.matches(identifier: trimmed) })
    }

    /// Rebinds this Cloud Relay client's preferred target device without discarding auth cookies or cached instances.
    public func setTargetRelayInstance(uuid: String, name: String) {
        let trimmedUuid = uuid.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedName.isEmpty && !Self.isWildcardRelayIdentifier(trimmedName) {
            self.targetHostName = trimmedName
        }
        if !trimmedUuid.isEmpty && !Self.isWildcardRelayIdentifier(trimmedUuid) {
            self.resolvedInstanceUuid = trimmedUuid
            self.targetInstanceIdentifier = trimmedUuid
            self.deadInstanceUntilByUuid.removeValue(forKey: trimmedUuid)
            self.deadInstanceStrikesByUuid.removeValue(forKey: trimmedUuid)
            self.deadInstanceObservedUpdatedAtByUuid.removeValue(forKey: trimmedUuid)
            self.timedOutInstanceUntilByUuid.removeValue(forKey: trimmedUuid)
        } else if !trimmedName.isEmpty {
            self.targetInstanceIdentifier = trimmedName
        }
    }

    internal static func isWildcardRelayIdentifier(_ raw: String) -> Bool {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return trimmed.isEmpty
            || trimmed == "r"
            || trimmed == "auto"
            || trimmed == "unpaired"
            || trimmed == "antigravity-cloud"
            || trimmed == "macbook-pro-local"
    }

    internal static func isTransportOrTimeoutFailure(_ error: Error) -> Bool {
        if error is URLError {
            return true
        }
        if case let AntigravityRPCError.httpError(code, _) = error {
            return code == 504 || code == -1
        }
        return !(error is AntigravityRPCError)
    }

    /// Returns the latest Cloud Relay instance list observed from `ApiService/ListInstances`.
    public func currentCachedRelayInstances() -> [RelayInstanceInfo] {
        cachedRelayInstances
    }

    /// Returns the latest cached `ListInstances` snapshot together with the active reachable instance.
    public func currentRelayInstancesSnapshot() -> (instances: [RelayInstanceInfo], active: RelayInstanceInfo?) {
        (cachedRelayInstances, currentActiveRelayInstance())
    }

    /// Resolves a scanned Remote Control device slug (`mac09x8y7z-golden-star`) or UUID (`a1b2c3d4-...-v2`)
    /// to a `RelayInstanceInfo`. When `allowCrossHostFallback == false`, an offline explicit target returns
    /// its own offline `RelayInstanceInfo` instead of silently hijacking a different online Mac.
    public func resolveCloudRelayInstance(
        preferredIdentifier: String? = nil,
        allowCrossHostFallback: Bool = true,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> (selected: RelayInstanceInfo, allInstances: [RelayInstanceInfo], matchedAuthUser: String) {
        let rawTarget = (preferredIdentifier ?? targetInstanceIdentifier).trimmingCharacters(in: .whitespacesAndNewlines)
        let isWildcardTarget = Self.isWildcardRelayIdentifier(rawTarget)
        let fallbackFamilyName: String? = {
            let trimmed = (targetHostName.isEmpty ? initialHostName : targetHostName)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty,
                  trimmed.caseInsensitiveCompare("Antigravity Desktop") != .orderedSame,
                  trimmed.caseInsensitiveCompare("MacBook Pro") != .orderedSame,
                  trimmed.caseInsensitiveCompare("Desktop") != .orderedSame,
                  !Self.isWildcardRelayIdentifier(trimmed),
                  trimmed.caseInsensitiveCompare(rawTarget) != .orderedSame else {
                return nil
            }
            return trimmed
        }()

        // Avoid parallel `authUser = 1..4` 403 bursts: probe primary slot first, stop immediately whenever
        // instances are returned (even if offline) or primary auth fails, and only step sequentially through
        // contiguous multi-login slots (`1`, `2`) when `u=0` returned an empty HTTP 200 (`[[], 5]`).
        var candidateAuthUsers: [String] = []
        if let explicitAuthUser, !explicitAuthUser.isEmpty {
            candidateAuthUsers.append(explicitAuthUser)
            if !candidateAuthUsers.contains("0") {
                candidateAuthUsers.append("0")
            }
        } else {
            candidateAuthUsers = ["0", "1", "2"]
        }

        var firstNonEmptyResult: (instances: [RelayInstanceInfo], authUser: String)? = nil
        var bestReachableFallback: (selected: RelayInstanceInfo, instances: [RelayInstanceInfo], authUser: String)? = nil
        var bestOfflineMatch: (selected: RelayInstanceInfo, instances: [RelayInstanceInfo], authUser: String)? = nil
        var anySucceededCall = false
        var primaryError: Error? = nil
        var lastError: Error? = nil

        func evaluateCandidate(
            candidateUser: String,
            instances: [RelayInstanceInfo]
        ) -> (selected: RelayInstanceInfo, allInstances: [RelayInstanceInfo], matchedAuthUser: String)? {
            anySucceededCall = true
            if instances.isEmpty { return nil }
            if firstNonEmptyResult == nil {
                firstNonEmptyResult = (instances, candidateUser)
            }
            if !isWildcardTarget {
                if let exactOnline = instances.first(where: { $0.matches(identifier: rawTarget) && $0.status.isReachable }) {
                    self.authUser = candidateUser
                    self.resolvedInstanceUuid = exactOnline.uuid
                    self.cachedRelayInstances = instances
                    return (exactOnline, instances, candidateUser)
                }
                if let familyOnline = instances.first(where: { $0.sameHostFamily(as: rawTarget) && $0.status.isReachable }) {
                    self.authUser = candidateUser
                    self.resolvedInstanceUuid = familyOnline.uuid
                    self.cachedRelayInstances = instances
                    return (familyOnline, instances, candidateUser)
                }
                if let fallbackFamilyName,
                   let hostFamilyOnline = instances.first(where: { $0.sameHostFamily(as: fallbackFamilyName) && $0.status.isReachable }) {
                    self.authUser = candidateUser
                    self.resolvedInstanceUuid = hostFamilyOnline.uuid
                    self.cachedRelayInstances = instances
                    return (hostFamilyOnline, instances, candidateUser)
                }
                let exactTargetMatch = instances.first(where: { $0.matches(identifier: rawTarget) })
                let familyOfflineMatch = instances.first(where: { $0.sameHostFamily(as: rawTarget) })
                    ?? fallbackFamilyName.flatMap { fam in instances.first(where: { $0.sameHostFamily(as: fam) }) }
                if bestOfflineMatch == nil,
                   let offlineMatch = exactTargetMatch ?? familyOfflineMatch {
                    bestOfflineMatch = (offlineMatch, instances, candidateUser)
                }
                if bestReachableFallback == nil,
                   let anyOnline = instances.first(where: \.status.isReachable) {
                    bestReachableFallback = (anyOnline, instances, candidateUser)
                }
            } else if let online = instances.first(where: \.status.isReachable) {
                self.authUser = candidateUser
                self.resolvedInstanceUuid = online.uuid
                self.cachedRelayInstances = instances
                return (online, instances, candidateUser)
            }
            return nil
        }

        // 1. Probe primary authUser first (fastest single-RTT happy path + primes API key discovery once).
        let primaryUser = candidateAuthUsers[0]
        var stopFallbacks = false
        do {
            let primaryTimeout = min(timeoutInterval ?? 8.5, 8.5)
            let primaryInstances = try await listRelayInstances(
                authUserOverride: primaryUser,
                timeoutInterval: primaryTimeout
            )
            if let matched = evaluateCandidate(candidateUser: primaryUser, instances: primaryInstances) {
                handshakeDiagBox.record("resolve:ok(u=\(primaryUser),n=\(primaryInstances.count))")
                return matched
            }
            if !primaryInstances.isEmpty {
                stopFallbacks = true
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            primaryError = error
            lastError = error
            let isUnauthenticated401: Bool = {
                if case let AntigravityRPCError.unauthorized(msg) = error {
                    return msg.hasPrefix("HTTP 401")
                }
                return false
            }()
            if (explicitAuthUser?.isEmpty != false) || Self.isTransportOrTimeoutFailure(error) || isUnauthenticated401 {
                handshakeDiagBox.record("resolve:failFast(u=\(primaryUser))")
                stopFallbacks = true
            }
        }

        // 2. Sequential contiguous fallback (only when u=0 returned HTTP 200 empty `[]`, or explicit `/u/<N>/` got 403 -> u=0).
        let fallbackUsers = stopFallbacks ? [] : Array(candidateAuthUsers.dropFirst())
        if !fallbackUsers.isEmpty {
            handshakeDiagBox.record("resolve:fallback(\(fallbackUsers.joined(separator: ",")))")
            let fallbackTimeout = min(timeoutInterval ?? 3.5, 3.5)
            for candidateUser in fallbackUsers {
                if activeHandshakeDeadline != nil && !hasHandshakeBudgetAtLeast(1.5) {
                    handshakeDiagBox.record("resolve:fallbackSkipBudget")
                    break
                }
                let boundedFallbackTimeout = remainingHandshakeBudget(min: 1.2, max: fallbackTimeout)
                do {
                    let instances = try await listRelayInstances(
                        authUserOverride: candidateUser,
                        timeoutInterval: boundedFallbackTimeout
                    )
                    if let matched = evaluateCandidate(candidateUser: candidateUser, instances: instances) {
                        handshakeDiagBox.record("resolve:ok(u=\(candidateUser),n=\(instances.count))")
                        return matched
                    }
                    if !instances.isEmpty {
                        break
                    }
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    if !anySucceededCall {
                        if primaryError == nil { primaryError = error }
                        lastError = error
                    }
                    break
                }
            }
        }

        if !allowCrossHostFallback, let offline = bestOfflineMatch {
            self.authUser = offline.authUser
            self.resolvedInstanceUuid = offline.selected.uuid
            self.cachedRelayInstances = offline.instances
            handshakeDiagBox.record("resolve:offlineMatch(u=\(offline.authUser))")
            return (offline.selected, offline.instances, offline.authUser)
        }

        if allowCrossHostFallback, let reachable = bestReachableFallback {
            self.authUser = reachable.authUser
            self.resolvedInstanceUuid = reachable.selected.uuid
            self.cachedRelayInstances = reachable.instances
            handshakeDiagBox.record("resolve:crossHost(u=\(reachable.authUser))")
            return (reachable.selected, reachable.instances, reachable.authUser)
        }

        if let offline = bestOfflineMatch {
            self.authUser = offline.authUser
            self.resolvedInstanceUuid = offline.selected.uuid
            self.cachedRelayInstances = offline.instances
            handshakeDiagBox.record("resolve:offline(u=\(offline.authUser))")
            return (offline.selected, offline.instances, offline.authUser)
        }

        if !allowCrossHostFallback && !isWildcardTarget, let existing = firstNonEmptyResult {
            let syntheticOffline = RelayInstanceInfo(
                uuid: rawTarget,
                name: fallbackFamilyName ?? rawTarget,
                version: "",
                status: .disconnected
            )
            self.authUser = existing.authUser
            self.resolvedInstanceUuid = rawTarget
            self.cachedRelayInstances = existing.instances
            handshakeDiagBox.record("resolve:targetOffline")
            return (syntheticOffline, existing.instances, existing.authUser)
        }

        if let fallback = firstNonEmptyResult,
           let chosen = fallback.instances.first(where: \.status.isReachable) ?? fallback.instances.first {
            self.authUser = fallback.authUser
            self.resolvedInstanceUuid = chosen.uuid
            self.cachedRelayInstances = fallback.instances
            handshakeDiagBox.record("resolve:firstNonEmpty(u=\(fallback.authUser))")
            return (chosen, fallback.instances, fallback.authUser)
        }

        // Only allow direct-UUID fallback when ListInstances genuinely succeeded (HTTP 200) with empty results,
        // AND prove liveness via a ProxyCommand probe so an unregistered/offline host is never fabricated as `.connected`.
        if anySucceededCall && lastError == nil && firstNonEmptyResult == nil && !isWildcardTarget && (rawTarget.hasSuffix("-v2") || rawTarget.count >= 32) {
            let probeOutcome = try await probeRelayInstanceLiveness(
                instanceUuid: rawTarget,
                timeoutInterval: Self.livenessProbeTimeoutSeconds
            )
            let isAlive = (probeOutcome == .alive)
            let directInfo = RelayInstanceInfo(
                uuid: rawTarget,
                name: fallbackFamilyName ?? rawTarget,
                version: "",
                status: isAlive ? .connected : .disconnected
            )
            self.resolvedInstanceUuid = rawTarget
            self.cachedRelayInstances = [directInfo]
            handshakeDiagBox.record(isAlive ? "resolve:directUuid:live" : "resolve:directUuid:offline")
            return (directInfo, [directInfo], authUser)
        }

        if anySucceededCall && primaryError == nil && lastError == nil {
            handshakeDiagBox.record("resolve:empty200")
            throw AntigravityRPCError.httpError(
                statusCode: 404,
                body: "Signed in to Google, but no online Antigravity Desktop instances were found on this account. Enable Remote Control in Antigravity Desktop and verify both devices use the same Google account."
            )
        }

        handshakeDiagBox.record("resolve:failed")
        if let err = primaryError ?? lastError {
            throw err
        }
        throw AntigravityRPCError.unauthorized(
            "No online Antigravity Desktop instances found for this Google account. Ensure Remote Control is enabled on your Mac/PC."
        )
    }

    internal func isRelayInstanceRecentlyVerified(_ uuid: String, now: Date = Date()) -> Bool {
        guard let verifiedAt = lastEndToEndVerifiedAtByUuid[uuid] else { return false }
        let elapsed = now.timeIntervalSince(verifiedAt)
        return elapsed >= 0 && elapsed < Self.endToEndFreshnessWindowSeconds
    }

    private static func extractLeadingBoqStatusCode(from body: String) -> Int? {
        var cleaned = body.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.hasPrefix(")]}'") {
            cleaned = String(cleaned.dropFirst(4)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        guard let data = cleaned.data(using: .utf8),
              let arr = (try? JSONSerialization.jsonObject(with: data)) as? [Any],
              let first = arr.first else {
            return nil
        }
        if let intVal = first as? Int {
            return intVal
        }
        if let num = first as? NSNumber {
            return num.intValue
        }
        return nil
    }

    internal func probeRelayInstanceLiveness(
        instanceUuid: String,
        timeoutInterval: TimeInterval = AntigravityRPCClient.livenessProbeTimeoutSeconds
    ) async throws -> RelayLivenessOutcome {
        do {
            _ = try await callCloudRelayProxyCommand(
                method: "GetWorkspaceInfos",
                payload: Data("{}".utf8),
                contentType: "application/json",
                instanceUuidOverride: instanceUuid,
                allowCrossHostFailover: false,
                timeoutInterval: timeoutInterval,
                ignoreCachedOfflineStatus: true
            )
            lastEndToEndVerifiedAtByUuid[instanceUuid] = Date()
            consecutiveTransientProbeFailuresByUuid.removeValue(forKey: instanceUuid)
            return .alive
        } catch is CancellationError {
            throw CancellationError()
        } catch let err as AntigravityRPCError {
            if case .unauthorized = err {
                lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
                throw err
            }
            if case .httpError(let code, let body) = err {
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: code, body: body) {
                    lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
                    return .definitelyOffline
                }
                if SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: code, responseBody: body) {
                    lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
                    return .transientFailure
                }
                if [404, 405, 415, 500, 501].contains(code) {
                    lastEndToEndVerifiedAtByUuid[instanceUuid] = Date()
                    consecutiveTransientProbeFailuresByUuid.removeValue(forKey: instanceUuid)
                    return .alive
                }
                if code == 400 {
                    let boqCode = Self.extractLeadingBoqStatusCode(from: body)
                    if boqCode == 9 {
                        let lower = body.lowercased()
                        let isTunnelOffline = lower.contains("instance")
                            || lower.contains("tunnel")
                            || lower.contains("offline")
                            || lower.contains("disconnect")
                            || lower.contains("register")
                        lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
                        return isTunnelOffline ? .definitelyOffline : .transientFailure
                    }
                    if boqCode == 4 || boqCode == 14 {
                        lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
                        return .transientFailure
                    }
                    lastEndToEndVerifiedAtByUuid[instanceUuid] = Date()
                    consecutiveTransientProbeFailuresByUuid.removeValue(forKey: instanceUuid)
                    return .alive
                }
            }
            lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
            return .transientFailure
        } catch {
            lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
            return .transientFailure
        }
    }

    /// Non-fatal read-only probe against native upstream `GetUserStatus` on direct LAN hosts
    /// when neither `ListInstances` nor Companion Bridge headers supplied a version string.
    internal func probeDirectServerVersionIfNeeded(timeoutInterval: TimeInterval = 2.0) async {
        guard channel == .directHost else { return }
        if capabilityProfile().reportedVersion != nil {
            return
        }
        if let resp = try? await callUnaryJSON(
            method: "GetUserStatus",
            body: [:],
            timeoutInterval: timeoutInterval,
            respectNegativeCache: false
        ), let detected = ProtocolCompatibilityEngine.extractVersionFromHeadersOrBody(headers: [:], body: resp) {
            mutateCapabilityProfile(for: nil) { profile in
                profile.updateReportedVersion(detected)
            }
        }
    }

    /// Parses signed-in user identity (display name, email, plan tier) from an upstream `GetUserStatus` JSON payload.
    public static func parseUserProfileResponse(_ obj: [String: JSONValue]) -> LiveUserProfile? {
        let statusObj = obj["userStatus"]?.objectValue ?? obj["user_status"]?.objectValue
        var containers: [[String: JSONValue]] = []
        if let statusObj {
            containers.append(statusObj)
            if let u = statusObj["user"]?.objectValue { containers.append(u) }
            if let p = statusObj["profile"]?.objectValue { containers.append(p) }
            if let a = statusObj["account"]?.objectValue { containers.append(a) }
        }
        if let u = obj["user"]?.objectValue { containers.append(u) }
        if let p = obj["profile"]?.objectValue { containers.append(p) }
        if let a = obj["account"]?.objectValue { containers.append(a) }
        containers.append(obj)

        let givenNameKeys = ["givenName", "given_name", "firstName", "first_name"]
        let fullNameKeys = [
            "name",
            "displayName",
            "display_name",
            "fullName",
            "full_name",
            "userName",
            "user_name",
            "accountName",
            "account_name"
        ]
        let emailKeys = ["email", "userEmail", "user_email", "accountEmail", "account_email"]

        func firstString(_ keys: [String]) -> String? {
            for container in containers {
                for key in keys {
                    if let raw = container[key]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !raw.isEmpty {
                        return raw
                    }
                }
            }
            return nil
        }

        let rawName = firstString(givenNameKeys) ?? firstString(fullNameKeys)
        let rawEmail = firstString(emailKeys)
        let tierObj = statusObj?["userTier"]?.objectValue
            ?? statusObj?["user_tier"]?.objectValue
            ?? obj["userTier"]?.objectValue
        let planInfoObj = statusObj?["planStatus"]?.objectValue?["planInfo"]?.objectValue
            ?? statusObj?["plan_status"]?.objectValue?["plan_info"]?.objectValue
            ?? obj["planStatus"]?.objectValue?["planInfo"]?.objectValue
        let planDisplayName = Self.nonEmptyString(tierObj?["name"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["planName"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["plan_name"]?.stringValue)

        let displayName = UserGreetingFormatter.formatGreetingName(rawName, fallbackEmail: rawEmail)
        if displayName == nil && rawEmail == nil && planDisplayName == nil {
            return nil
        }
        return LiveUserProfile(
            displayName: displayName,
            email: rawEmail,
            planDisplayName: planDisplayName
        )
    }

    /// Queries upstream `GetUserStatus` (over Direct LAN or Cloud Relay `ProxyCommand`) for the
    /// real signed-in user's profile without blocking or failing the connection handshake.
    public func fetchUserProfile(
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval = 5.0
    ) async -> LiveUserProfile? {
        let metaReq: [String: JSONValue] = [
            "metadata": .object([
                "ideName": .string("antigravity"),
                "extensionName": .string("antigravity"),
                "locale": .string("en")
            ])
        ]
        guard let resp = try? await callUnaryJSON(
            method: "GetUserStatus",
            body: metaReq,
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval,
            respectNegativeCache: false
        ) else {
            return nil
        }
        return Self.parseUserProfileResponse(resp)
    }

    // MARK: - Handshake & Login Verification

    /// Verifies authentication (`SAPISIDHASH` + `ApiService/ListInstances` + `ProxyCommand`, or `x-codeium-csrf-token`)
    /// Probes Antigravity Cloud (`aicode.clients6.google.com` Direct OnePlatform) independently of
    /// local Desktop Cloud Relay instances. Propagates `unauthorized` on HTTP 401 so expired Google
    /// sessions still surface re-auth prompts instead of looking online.
    internal func probeDirectOnePlatformCloudLiveness(
        timeoutInterval: TimeInterval = 6.0
    ) async throws -> Bool {
        guard channel == .cloudRelay, !directOnePlatformCloudUnsupported else { return false }
        let res = try await callDirectOnePlatformUnary(
            rpcMethod: "ListProjects",
            requestBody: Data(),
            timeoutInterval: min(timeoutInterval, 6.0),
            maxRetries: 0
        )
        switch res {
        case .ok(let payload):
            let projects = ProtobufStepCodec.decodeListProjectsResponse(payload)
            for proj in projects {
                cachedCloudProjectsById[proj.id] = proj
            }
            return true
        case .unavailable(let reason):
            if reason.hasPrefix("auth-401") {
                throw AntigravityRPCError.unauthorized("Google Cloud session expired (\(reason)). Please sign in again.")
            }
            return false
        case .notFound:
            return false
        }
    }

    /// Performs a fast real RPC connectivity verification against either Cloud Relay or Direct LAN,
    /// and hydrates initial local + Antigravity Cloud workspaces & trajectories across reachable instances.
    public func verifyConnection(
        timeoutInterval: TimeInterval = 4.0,
        allowCrossHostFallback: Bool = true,
        onRelayResolved: (@Sendable (RelayInstanceInfo, [RelayInstanceInfo], String) async -> Void)? = nil
    ) async throws -> BackendHandshakeResult {
        handshakeDiagBox.reset()
        handshakeDiagBox.record("verify:start")
        let start = Date()
        if channel == .cloudRelay {
            activeHandshakeDeadline = start.addingTimeInterval(max(1.0, handshakeBudgetSeconds))
        }
        defer {
            activeHandshakeDeadline = nil
            suppressSilentRenewalForHandshake = false
        }
        let effectiveTimeout = (channel == .cloudRelay) ? max(timeoutInterval, 7.0) : timeoutInterval
        var resolvedName: String? = nil
        var selectedUuid: String? = resolvedInstanceUuid
        var isSelectedHostOnline = true
        var serverVersion = ""
        var allRelayInstances: [RelayInstanceInfo] = []
        var verifiedDirectCloudDuringResolve = false

        var prewarmedCloudTask: Task<(
            projects: (projects: [ProjectWorkspace], warmingUp: Bool),
            summaries: (summaries: [CascadeSummary], succeeded: Bool)
        ), Never>? = nil

        if channel == .cloudRelay {
            let initialAuthUser = self.authUser
            let initialRelayApiKey = self.relayApiKey
            let canPrewarmDirectCloud = (self.relayApiKey?.isEmpty == false)
                && !(self.sessionCookie?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                && !self.directOnePlatformCloudUnsupported
            if canPrewarmDirectCloud {
                prewarmedCloudTask = Task {
                    async let p = self.fetchCloudProjects(
                        candidateInstances: [],
                        timeoutInterval: 4.0,
                        allowApiKeyRefresh: false,
                        maxRetries: 0
                    )
                    async let s = self.fetchCloudSummariesAcrossInstances(
                        candidates: [],
                        timeoutInterval: 5.0,
                        includeJetboxSnapshot: false,
                        lightweightPoll: false,
                        allowApiKeyRefresh: false,
                        maxRetries: 0
                    )
                    return await (projects: p, summaries: s)
                }
            }
            let preferred = (resolvedInstanceUuid?.isEmpty == false) ? resolvedInstanceUuid : targetInstanceIdentifier
            let resolution: (selected: RelayInstanceInfo, allInstances: [RelayInstanceInfo], matchedAuthUser: String)
            do {
                resolution = try await resolveCloudRelayInstance(
                    preferredIdentifier: preferred,
                    allowCrossHostFallback: allowCrossHostFallback,
                    timeoutInterval: effectiveTimeout
                )
            } catch let err as AntigravityRPCError {
                if case let .httpError(statusCode, body) = err,
                   statusCode == 404,
                   body.lowercased().contains("no online antigravity desktop instances") {
                    do {
                        let cloudLive: Bool
                        if isDirectCloudRecentlyVerified() {
                            cloudLive = true
                        } else {
                            cloudLive = try await probeDirectOnePlatformCloudLiveness(timeoutInterval: min(effectiveTimeout, 6.0))
                        }
                        if cloudLive {
                            verifiedDirectCloudDuringResolve = true
                            resolution = (
                                selected: RelayInstanceInfo(
                                    uuid: "antigravity-cloud",
                                    name: "Antigravity Cloud",
                                    version: "",
                                    status: .disconnected
                                ),
                                allInstances: [],
                                matchedAuthUser: self.authUser
                            )
                        } else {
                            prewarmedCloudTask?.cancel()
                            throw err
                        }
                    } catch {
                        prewarmedCloudTask?.cancel()
                        throw error
                    }
                } else {
                    prewarmedCloudTask?.cancel()
                    throw err
                }
            } catch {
                prewarmedCloudTask?.cancel()
                throw error
            }
            let normalizedInitialAuth = Self.nonEmptyString(initialAuthUser) ?? "0"
            let normalizedResolvedAuth = Self.nonEmptyString(self.authUser) ?? "0"
            if normalizedResolvedAuth != normalizedInitialAuth || self.relayApiKey != initialRelayApiKey {
                prewarmedCloudTask?.cancel()
                prewarmedCloudTask = nil
                self.cachedCloudProjectsById.removeAll()
                self.directCloudMissingCascadeIds.removeAll()
                self.pendingCloudNextPageToken = nil
                self.lastCloudListHadMorePages = false
            }
            resolvedName = resolution.selected.name
            selectedUuid = resolution.selected.uuid
            isSelectedHostOnline = resolution.selected.status.isReachable
            serverVersion = resolution.selected.version
            allRelayInstances = resolution.allInstances
            self.resolvedInstanceUuid = resolution.selected.uuid
            await onRelayResolved?(resolution.selected, resolution.allInstances, resolution.matchedAuthUser)
        }

        var initialSyncCompleted = false
        let federated: (
            workspaces: [WorkspaceInfo],
            summaries: [CascadeSummary],
            cloudProjects: [ProjectWorkspace],
            cloudWarmingUp: Bool,
            availableRelayInstances: [RelayInstanceInfo],
            succeededInstanceUuids: Set<String>,
            authoritativeSummaryInstanceUuids: Set<String>,
            cloudSucceeded: Bool
        )
        if channel == .cloudRelay {
            let resolveElapsed = max(0.0, Date().timeIntervalSince(start))
            let remainingForSync = activeHandshakeDeadline?.timeIntervalSinceNow ?? 9.0
            let rawSyncBudget = min(4.5, max(2.5, 9.0 - resolveElapsed))
            let skipInitialSyncForBudget = activeHandshakeDeadline != nil && remainingForSync < 1.5
            let initialSyncBudget: TimeInterval = activeHandshakeDeadline != nil
                ? min(rawSyncBudget, max(1.0, remainingForSync - 0.5))
                : rawSyncBudget
            let capturedInstances = allRelayInstances
            let capturedPrewarmTask = prewarmedCloudTask
            let targetUuidForSync = (!allowCrossHostFallback && isSelectedHostOnline) ? selectedUuid : nil
            let includeLocalForSync = isSelectedHostOnline || allowCrossHostFallback
            enum SoftSyncOutcome: Sendable {
                case completed((
                    workspaces: [WorkspaceInfo],
                    summaries: [CascadeSummary],
                    cloudProjects: [ProjectWorkspace],
                    cloudWarmingUp: Bool,
                    availableRelayInstances: [RelayInstanceInfo],
                    succeededInstanceUuids: Set<String>,
                    authoritativeSummaryInstanceUuids: Set<String>,
                    cloudSucceeded: Bool
                ))
                case unregistered
                case deferred
            }
            let softOutcome: SoftSyncOutcome
            if skipInitialSyncForBudget {
                handshakeDiagBox.record("sync:skipBudget")
                softOutcome = .deferred
            } else {
                handshakeDiagBox.record("sync:start(\(Int(initialSyncBudget * 1000))ms)")
                softOutcome = try await withThrowingTaskGroup(of: SoftSyncOutcome.self) { group in
                    group.addTask {
                        do {
                            let res = try await self.fetchFederatedWorkspacesAndSummaries(
                                timeoutInterval: initialSyncBudget,
                                skipRelayListRefresh: !capturedInstances.isEmpty,
                                targetInstanceUuid: targetUuidForSync,
                                includeLocal: includeLocalForSync,
                                includeCloud: true,
                                includeJetboxSnapshot: false,
                                prewarmedCloudTask: capturedPrewarmTask,
                                isInitialHandshake: true
                            )
                            return .completed(res)
                        } catch let err as AntigravityRPCError {
                            if case .unauthorized = err { throw err }
                            if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err) {
                                return .unregistered
                            }
                            return .deferred
                        } catch is CancellationError {
                            throw CancellationError()
                        } catch {
                            return .deferred
                        }
                    }
                    group.addTask {
                        try await Task.sleep(nanoseconds: UInt64((initialSyncBudget + 0.75) * 1_000_000_000))
                        capturedPrewarmTask?.cancel()
                        return .deferred
                    }
                    let first = try await group.next() ?? .deferred
                    group.cancelAll()
                    return first
                }
            }
            switch softOutcome {
            case .completed(let softResult):
                let expectedReachableUuids: Set<String> = {
                    guard includeLocalForSync else { return [] }
                    if let targetUuidForSync {
                        return Set(
                            softResult.availableRelayInstances
                                .filter { $0.uuid == targetUuidForSync && $0.status.isReachable }
                                .map(\.uuid)
                        )
                    }
                    return Set(
                        softResult.availableRelayInstances
                            .filter(\.status.isReachable)
                            .map(\.uuid)
                    )
                }()
                let hydratedUuids = self.lastTrajectorySucceededInstanceUuids.isEmpty
                    ? softResult.authoritativeSummaryInstanceUuids
                    : self.lastTrajectorySucceededInstanceUuids
                let allTargetedReachableHydrated = expectedReachableUuids.isEmpty
                    || expectedReachableUuids.isSubset(of: hydratedUuids)
                initialSyncCompleted = (!hydratedUuids.isEmpty || softResult.cloudSucceeded)
                    && allTargetedReachableHydrated
                handshakeDiagBox.record("sync:ok(sum=\(softResult.summaries.count),ws=\(softResult.workspaces.count))")
                if let currentSelected = selectedUuid,
                   !softResult.succeededInstanceUuids.contains(currentSelected),
                   softResult.availableRelayInstances.contains(where: { $0.uuid == currentSelected && !$0.status.isReachable }) {
                    isSelectedHostOnline = false
                }
                federated = softResult
            case .unregistered:
                if let currentSelected = selectedUuid {
                    self.cachedRelayInstances = self.cachedRelayInstances.map { inst in
                        inst.uuid == currentSelected ? inst.withStatus(.disconnected) : inst
                    }
                    allRelayInstances = allRelayInstances.map { inst in
                        inst.uuid == currentSelected ? inst.withStatus(.disconnected) : inst
                    }
                    isSelectedHostOnline = false
                }
                handshakeDiagBox.record("sync:unregistered")
                federated = ([], [], [], false, cachedRelayInstances.isEmpty ? allRelayInstances : cachedRelayInstances, [], [], false)
            case .deferred:
                var prewarmProjects: [ProjectWorkspace] = []
                var prewarmSummaries: [CascadeSummary] = []
                var prewarmWarmingUp = false
                var prewarmSucceeded = false
                if let capturedPrewarmTask {
                    let harvested: (
                        projects: (projects: [ProjectWorkspace], warmingUp: Bool),
                        summaries: (summaries: [CascadeSummary], succeeded: Bool)
                    )? = await withTaskGroup(of: Optional<(
                        projects: (projects: [ProjectWorkspace], warmingUp: Bool),
                        summaries: (summaries: [CascadeSummary], succeeded: Bool)
                    )>.self) { group in
                        group.addTask { await capturedPrewarmTask.value }
                        group.addTask {
                            try? await Task.sleep(nanoseconds: 150_000_000)
                            return nil
                        }
                        let first = await group.next() ?? nil
                        group.cancelAll()
                        return first
                    }
                    if let harvested {
                        prewarmProjects = harvested.projects.projects
                        prewarmWarmingUp = harvested.projects.warmingUp
                        prewarmSummaries = harvested.summaries.summaries
                        prewarmSucceeded = harvested.summaries.succeeded
                    }
                    capturedPrewarmTask.cancel()
                }
                handshakeDiagBox.record("sync:deferred(cloudSum=\(prewarmSummaries.count),cloudProj=\(prewarmProjects.count))")
                federated = (
                    [],
                    prewarmSummaries,
                    prewarmProjects,
                    prewarmWarmingUp,
                    allRelayInstances,
                    [],
                    [],
                    prewarmSucceeded
                )
            }
        } else {
            initialSyncCompleted = true
            federated = try await fetchFederatedWorkspacesAndSummaries(
                timeoutInterval: effectiveTimeout,
                skipRelayListRefresh: false,
                targetInstanceUuid: nil,
                includeLocal: true,
                includeCloud: true,
                includeJetboxSnapshot: true
            )
        }
        if let selectedUuid, channel == .cloudRelay {
            self.resolvedInstanceUuid = selectedUuid
        }
        if channel == .directHost {
            await probeDirectServerVersionIfNeeded(timeoutInterval: min(timeoutInterval, 2.0))
        }
        let latestInstances = federated.availableRelayInstances.isEmpty
            ? (cachedRelayInstances.isEmpty ? allRelayInstances : cachedRelayInstances)
            : federated.availableRelayInstances
        let latestActive = currentActiveRelayInstance()
        let effectiveUuid = latestActive?.uuid.isEmpty == false ? latestActive?.uuid : (selectedUuid ?? resolvedInstanceUuid)
        if channel == .cloudRelay,
           let effectiveUuid,
           let matchedInLatest = latestInstances.first(where: { $0.uuid == effectiveUuid }),
           !matchedInLatest.status.isReachable {
            isSelectedHostOnline = false
        }
        let isCloudReachable: Bool
        if channel == .cloudRelay {
            var cloudOk = verifiedDirectCloudDuringResolve
                || federated.cloudSucceeded
                || !federated.cloudProjects.isEmpty
                || federated.summaries.contains(where: \.isCloud)
                || isDirectCloudRecentlyVerified()
                || isSelectedHostOnline
                || latestInstances.contains(where: \.status.isReachable)
            if !cloudOk && hasHandshakeBudgetAtLeast(1.2) {
                do {
                    cloudOk = try await probeDirectOnePlatformCloudLiveness(
                        timeoutInterval: remainingHandshakeBudget(min: 1.0, max: 6.0)
                    )
                } catch is CancellationError {
                    throw CancellationError()
                } catch let err as AntigravityRPCError {
                    if case .unauthorized = err { throw err }
                    cloudOk = false
                } catch {
                    cloudOk = false
                }
            }
            isCloudReachable = cloudOk
        } else {
            isCloudReachable = isSelectedHostOnline
        }
        let activeProfile = capabilityProfile(forHostKey: effectiveUuid)
        let resolvedVersion: String = {
            if let v = latestActive?.version, !v.isEmpty { return v }
            if !serverVersion.isEmpty { return serverVersion }
            return activeProfile.reportedVersion ?? ""
        }()
        let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
        handshakeDiagBox.record("verify:done")
        return BackendHandshakeResult(
            latencyMs: elapsedMs,
            workspaces: federated.workspaces,
            summaries: federated.summaries,
            cloudProjects: federated.cloudProjects,
            serverVersion: resolvedVersion,
            resolvedHostname: latestActive?.name ?? resolvedName,
            resolvedInstanceUuid: effectiveUuid,
            resolvedAuthUser: channel == .cloudRelay ? authUser : nil,
            resolvedRelayApiKey: channel == .cloudRelay ? relayApiKey : nil,
            availableRelayInstances: latestInstances,
            isSelectedHostOnline: isSelectedHostOnline,
            isCloudReachable: isCloudReachable,
            hostCapabilities: activeProfile,
            succeededInstanceUuids: Array(federated.succeededInstanceUuids).sorted(),
            initialSyncCompleted: initialSyncCompleted,
            hasMoreCloudPages: federated.cloudSucceeded && hasMoreCloudPagesInLatestSync(),
            authoritativeSummaryInstanceUuids: Array(federated.authoritativeSummaryInstanceUuids).sorted(),
            cloudSummariesSucceeded: federated.cloudSucceeded
        )
    }

    /// Single-request lightweight reachability probe used by foreground idle heartbeats
    /// and exponential-backoff offline recovery so mobile radios avoid multi-RPC fan-out.
    /// - Cloud Relay (`verifyEndToEnd == false`): sends only `ApiService/ListInstances` (a few hundred bytes, zero `ProxyCommand` fan-out),
    ///   automatically escalating to a liveness probe if a previously disconnected/zombie instance reappears as CONNECTED
    ///   or if an instance has not proven ProxyCommand liveness within `endToEndFreshnessWindowSeconds`.
    ///   Only `definitelyOffline` (`INSTANCE_NOT_REGISTERED`) downgrades on strike 1; transient timeouts require 2 consecutive failures.
    /// - Cloud Relay (`verifyEndToEnd == true`, e.g. Settings refresh / offline recovery): verifies each `status.isReachable` Relay instance
    ///   end-to-end with `GetWorkspaceInfos` (`allowCrossHostFailover: false`), retrying once after a brief backoff on transient failures.
    /// - Direct LAN: sends a single short-timeout `GetWorkspaceInfos` probe (HTTP 404 still proves server + auth liveness).
    public func probeHostReachability(
        timeoutInterval: TimeInterval? = nil,
        allowCrossHostFallback: Bool = false,
        verifyEndToEnd: Bool = false
    ) async throws -> HostReachabilityProbeResult {
        let start = Date()
        if channel == .cloudRelay {
            let effectiveTimeout = timeoutInterval ?? Self.livenessProbeTimeoutSeconds
            let prevReachableIds = Set(cachedRelayInstances.filter(\.status.isReachable).map(\.uuid))
            let prevDisconnectedIds = Set(cachedRelayInstances.filter { !$0.status.isReachable }.map(\.uuid))
            let prevNamesByUuid = Dictionary(
                cachedRelayInstances.map { ($0.uuid, $0.name) },
                uniquingKeysWith: { _, latest in latest }
            )
            let prevActiveUuid = resolvedInstanceUuid

            var instances = try await listRelayInstances(timeoutInterval: effectiveTimeout)
            let reachableNowIds = Set(instances.filter(\.status.isReachable).map(\.uuid))
            for key in Array(lastEndToEndVerifiedAtByUuid.keys) where !reachableNowIds.contains(key) {
                lastEndToEndVerifiedAtByUuid.removeValue(forKey: key)
            }
            for key in Array(consecutiveTransientProbeFailuresByUuid.keys) where !reachableNowIds.contains(key) {
                consecutiveTransientProbeFailuresByUuid.removeValue(forKey: key)
            }
            if verifyEndToEnd {
                for uuid in reachableNowIds {
                    deadInstanceUntilByUuid.removeValue(forKey: uuid)
                    timedOutInstanceUntilByUuid.removeValue(forKey: uuid)
                }
            }
            let recentlyVerifiedIds = Set(
                reachableNowIds.filter { isRelayInstanceRecentlyVerified($0, now: start) }
            )
            let instancesToVerify: [RelayInstanceInfo] = {
                guard !instances.isEmpty else { return [] }
                let candidateReachable = instances.filter(\.status.isReachable)
                if verifyEndToEnd {
                    return candidateReachable
                }
                return candidateReachable.filter { inst in
                    prevDisconnectedIds.contains(inst.uuid) || !recentlyVerifiedIds.contains(inst.uuid)
                }
            }()
            var definitelyFailedUuids = Set<String>()
            var transientFailedOnlineCandidates = Set<String>()
            if !instancesToVerify.isEmpty {
                let perHostTimeout = min(effectiveTimeout, Self.livenessProbeTimeoutSeconds)
                let probeOutcomes: [(String, RelayLivenessOutcome)] = try await withThrowingTaskGroup(
                    of: (String, RelayLivenessOutcome).self
                ) { group in
                    for inst in instancesToVerify {
                        let wasRecentlyVerified = recentlyVerifiedIds.contains(inst.uuid)
                        group.addTask {
                            var outcome = try await self.probeRelayInstanceLiveness(
                                instanceUuid: inst.uuid,
                                timeoutInterval: perHostTimeout
                            )
                            if outcome == .definitelyOffline && wasRecentlyVerified {
                                // Ride out Desktop's ~1.2-1.5s WebChannel drain/reconnect window before
                                // downgrading a host that was just verified online.
                                try await Task.sleep(nanoseconds: self.transientTunnelRetryDelayNanoseconds)
                                outcome = try await self.probeRelayInstanceLiveness(
                                    instanceUuid: inst.uuid,
                                    timeoutInterval: perHostTimeout
                                )
                            } else if outcome == .transientFailure && verifyEndToEnd {
                                try await Task.sleep(nanoseconds: Self.explicitVerifyRetryDelayNanoseconds)
                                outcome = try await self.probeRelayInstanceLiveness(
                                    instanceUuid: inst.uuid,
                                    timeoutInterval: perHostTimeout
                                )
                            }
                            return (inst.uuid, outcome)
                        }
                    }
                    var collected: [(String, RelayLivenessOutcome)] = []
                    for try await pair in group {
                        collected.append(pair)
                    }
                    return collected
                }

                var failedUuids = Set<String>()
                for (uuid, outcome) in probeOutcomes {
                    switch outcome {
                    case .alive:
                        consecutiveTransientProbeFailuresByUuid.removeValue(forKey: uuid)
                    case .definitelyOffline:
                        consecutiveTransientProbeFailuresByUuid.removeValue(forKey: uuid)
                        lastEndToEndVerifiedAtByUuid.removeValue(forKey: uuid)
                        failedUuids.insert(uuid)
                        definitelyFailedUuids.insert(uuid)
                    case .transientFailure:
                        if prevDisconnectedIds.contains(uuid) {
                            failedUuids.insert(uuid)
                        } else if verifyEndToEnd && !recentlyVerifiedIds.contains(uuid) {
                            // Explicit end-to-end verification of an unverified host failed both initial probe and retry.
                            consecutiveTransientProbeFailuresByUuid.removeValue(forKey: uuid)
                            lastEndToEndVerifiedAtByUuid.removeValue(forKey: uuid)
                            failedUuids.insert(uuid)
                            transientFailedOnlineCandidates.insert(uuid)
                        } else {
                            let nextCount = (consecutiveTransientProbeFailuresByUuid[uuid] ?? 0) + 1
                            if nextCount >= Self.transientProbeOfflineThreshold {
                                consecutiveTransientProbeFailuresByUuid.removeValue(forKey: uuid)
                                lastEndToEndVerifiedAtByUuid.removeValue(forKey: uuid)
                                failedUuids.insert(uuid)
                                transientFailedOnlineCandidates.insert(uuid)
                            } else {
                                consecutiveTransientProbeFailuresByUuid[uuid] = nextCount
                            }
                        }
                    }
                }
                if !failedUuids.isEmpty {
                    let downgradedAllFailed = instances.map { inst in
                        failedUuids.contains(inst.uuid) ? inst.withStatus(.disconnected) : inst
                    }
                    // If zero reachable hosts remain ONLY because previously-online ListInstances candidates hit
                    // transient ProxyCommand timeouts (not definitelyOffline), persist any confirmed-dead zombies
                    // without poisoning transiently-failed hosts to .disconnected, and surface a transient 504.
                    if !downgradedAllFailed.contains(where: \.status.isReachable) && !transientFailedOnlineCandidates.isEmpty {
                        if !definitelyFailedUuids.isEmpty {
                            let prunedConfirmedDead = instances.map { inst in
                                definitelyFailedUuids.contains(inst.uuid) ? inst.withStatus(.disconnected) : inst
                            }
                            self.cachedRelayInstances = prunedConfirmedDead
                        }
                        throw AntigravityRPCError.httpError(
                            statusCode: 504,
                            body: "Cloud Relay host probe timed out transiently"
                        )
                    }
                    instances = downgradedAllFailed
                }
            }

            if !instances.isEmpty {
                self.cachedRelayInstances = instances
            }

            let reachable = instances.filter(\.status.isReachable)
            if reachable.isEmpty {
                if instances.isEmpty,
                   let directUuid = resolvedInstanceUuid,
                   !directUuid.isEmpty,
                   !Self.isWildcardRelayIdentifier(directUuid) {
                    let directOutcome = try await probeRelayInstanceLiveness(
                        instanceUuid: directUuid,
                        timeoutInterval: min(effectiveTimeout, Self.livenessProbeTimeoutSeconds)
                    )
                    if directOutcome == .alive {
                        let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                        return HostReachabilityProbeResult(
                            latencyMs: elapsedMs,
                            availableRelayInstances: cachedRelayInstances,
                            activeRelayInstance: currentActiveRelayInstance(),
                            relayTopologyChanged: false,
                            relayMetadataChanged: false,
                            isSelectedHostOnline: true,
                            isCloudReachable: true
                        )
                    }
                    if directOutcome == .definitelyOffline {
                        self.cachedRelayInstances = self.cachedRelayInstances.map { inst in
                            inst.uuid == directUuid ? inst.withStatus(.disconnected) : inst
                        }
                        self.lastEndToEndVerifiedAtByUuid.removeValue(forKey: directUuid)
                        self.consecutiveTransientProbeFailuresByUuid.removeValue(forKey: directUuid)
                    } else if directOutcome == .transientFailure {
                        throw AntigravityRPCError.httpError(
                            statusCode: 504,
                            body: "Cloud Relay host probe timed out transiently"
                        )
                    }
                }
                let cloudReachable: Bool
                if !verifyEndToEnd && isDirectCloudRecentlyVerified(now: start) {
                    cloudReachable = true
                } else {
                    cloudReachable = try await probeDirectOnePlatformCloudLiveness(timeoutInterval: min(effectiveTimeout, 6.0))
                }
                if cloudReachable {
                    let effectiveInstances = instances.isEmpty ? cachedRelayInstances : instances
                    let newNamesByUuid = Dictionary(
                        effectiveInstances.map { ($0.uuid, $0.name) },
                        uniquingKeysWith: { _, latest in latest }
                    )
                    let metadataChanged = (newNamesByUuid != prevNamesByUuid)
                    let offlineTarget = effectiveInstances.first(where: { $0.uuid == prevActiveUuid })
                        ?? effectiveInstances.first(where: { $0.matches(identifier: targetInstanceIdentifier) })
                        ?? effectiveInstances.first
                    let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                    return HostReachabilityProbeResult(
                        latencyMs: elapsedMs,
                        availableRelayInstances: effectiveInstances,
                        activeRelayInstance: offlineTarget,
                        relayTopologyChanged: !prevReachableIds.isEmpty,
                        relayMetadataChanged: metadataChanged,
                        isSelectedHostOnline: false,
                        isCloudReachable: true
                    )
                }
                throw AntigravityRPCError.httpError(
                    statusCode: 503,
                    body: "No reachable Antigravity Desktop instances online"
                )
            }

            let newNamesByUuid = Dictionary(
                instances.map { ($0.uuid, $0.name) },
                uniquingKeysWith: { _, latest in latest }
            )
            let metadataChanged = (newNamesByUuid != prevNamesByUuid)

            let isWildcardTarget = Self.isWildcardRelayIdentifier(targetInstanceIdentifier)
            let prevActiveName = instances.first(where: { $0.uuid == prevActiveUuid })?.name
            let familySeed = prevActiveName ?? (isWildcardTarget ? "" : targetInstanceIdentifier)

            let onlineTargetMatch: RelayInstanceInfo? = {
                if let prevActiveUuid,
                   let stillOnline = reachable.first(where: { $0.uuid == prevActiveUuid }) {
                    return stillOnline
                }
                if !isWildcardTarget,
                   let exact = reachable.first(where: { $0.matches(identifier: targetInstanceIdentifier) }) {
                    return exact
                }
                if !familySeed.isEmpty,
                   let sameFamily = reachable.first(where: { $0.sameHostFamily(as: familySeed) }) {
                    return sameFamily
                }
                return nil
            }()

            if let chosen = onlineTargetMatch {
                self.resolvedInstanceUuid = chosen.uuid
                let newReachableIds = Set(reachable.map(\.uuid))
                let topologyChanged = (newReachableIds != prevReachableIds) || (chosen.uuid != prevActiveUuid)
                let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                return HostReachabilityProbeResult(
                    latencyMs: elapsedMs,
                    availableRelayInstances: instances,
                    activeRelayInstance: chosen,
                    relayTopologyChanged: topologyChanged,
                    relayMetadataChanged: metadataChanged,
                    isSelectedHostOnline: true,
                    isCloudReachable: true
                )
            }

            if allowCrossHostFallback || isWildcardTarget {
                let chosen = reachable[0]
                self.resolvedInstanceUuid = chosen.uuid
                let newReachableIds = Set(reachable.map(\.uuid))
                let topologyChanged = (newReachableIds != prevReachableIds) || (chosen.uuid != prevActiveUuid)
                let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                return HostReachabilityProbeResult(
                    latencyMs: elapsedMs,
                    availableRelayInstances: instances,
                    activeRelayInstance: chosen,
                    relayTopologyChanged: topologyChanged,
                    relayMetadataChanged: metadataChanged,
                    isSelectedHostOnline: true,
                    isCloudReachable: true
                )
            }

            // Explicit local device is offline while another Mac is online: report offline WITHOUT hijacking activeHost.
            let offlineTarget = instances.first(where: { $0.uuid == prevActiveUuid })
                ?? instances.first(where: { $0.matches(identifier: targetInstanceIdentifier) })
                ?? (!familySeed.isEmpty ? instances.first(where: { $0.sameHostFamily(as: familySeed) }) : nil)
            let newReachableIds = Set(reachable.map(\.uuid))
            let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
            return HostReachabilityProbeResult(
                latencyMs: elapsedMs,
                availableRelayInstances: instances,
                activeRelayInstance: offlineTarget,
                relayTopologyChanged: newReachableIds != prevReachableIds,
                relayMetadataChanged: metadataChanged,
                isSelectedHostOnline: false,
                isCloudReachable: true
            )
        }

        let effectiveTimeout = timeoutInterval ?? 3.0
        _ = try await getWorkspaceInfosOptional(timeoutInterval: effectiveTimeout)
        let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
        return HostReachabilityProbeResult(latencyMs: elapsedMs, isSelectedHostOnline: true, isCloudReachable: true)
    }

    /// Returns all currently reachable Cloud Relay Desktop instances (falling back to the resolved instance).
    public func currentReachableRelayInstances() -> [RelayInstanceInfo] {
        guard channel == .cloudRelay else { return [] }
        let reachable = cachedRelayInstances.filter(\.status.isReachable)
        if !reachable.isEmpty {
            return reachable
        }
        if let uuid = resolvedInstanceUuid,
           !uuid.isEmpty,
           !Self.isWildcardRelayIdentifier(uuid),
           cachedRelayInstances.isEmpty {
            return [RelayInstanceInfo(uuid: uuid, name: targetInstanceIdentifier.isEmpty ? "Mac" : targetInstanceIdentifier, status: .connected)]
        }
        return []
    }

    /// Returns the reachable Cloud Relay instance that most recently served Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) RPCs.
    public func currentPreferredCloudInstanceUuid() -> String? {
        if let pref = preferredCloudInstanceUuid, !pref.isEmpty {
            if cachedRelayInstances.isEmpty
                || cachedRelayInstances.contains(where: { $0.uuid == pref && $0.status.isReachable }) {
                return pref
            }
        }
        return selectReachableRelayUuid(preferred: resolvedInstanceUuid, allowCrossHostFailover: true)
    }

    /// Refreshes `ListInstances` (when on `.cloudRelay`), queries either a specific targeted local host
    /// (`targetInstanceUuid`) or all reachable hosts (`targetInstanceUuid == nil`) in deterministic priority order,
    /// and optionally queries Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) projects & conversations.
    public func fetchFederatedWorkspacesAndSummaries(
        timeoutInterval: TimeInterval? = nil,
        lightweightPoll: Bool = false,
        skipRelayListRefresh: Bool = false,
        targetInstanceUuid: String? = nil,
        includeLocal: Bool = true,
        includeCloud: Bool = true,
        includeJetboxSnapshot: Bool = true,
        prewarmedCloudTask: Task<(
            projects: (projects: [ProjectWorkspace], warmingUp: Bool),
            summaries: (summaries: [CascadeSummary], succeeded: Bool)
        ), Never>? = nil,
        isInitialHandshake: Bool = false
    ) async throws -> (
        workspaces: [WorkspaceInfo],
        summaries: [CascadeSummary],
        cloudProjects: [ProjectWorkspace],
        cloudWarmingUp: Bool,
        availableRelayInstances: [RelayInstanceInfo],
        succeededInstanceUuids: Set<String>,
        authoritativeSummaryInstanceUuids: Set<String>,
        cloudSucceeded: Bool
    ) {
        if channel == .cloudRelay && !skipRelayListRefresh {
            if let refreshedRaw = try? await listRelayInstances(timeoutInterval: timeoutInterval), !refreshedRaw.isEmpty {
                let refreshed = self.applyHealthCooldowns(to: refreshedRaw, respectDeadCooldown: targetInstanceUuid == nil)
                self.cachedRelayInstances = refreshed
                if let currentUuid = resolvedInstanceUuid,
                   !refreshed.contains(where: { $0.uuid == currentUuid && $0.status.isReachable }) {
                    let familySeed = refreshed.first(where: { $0.uuid == currentUuid })?.name ?? targetInstanceIdentifier
                    if !Self.isWildcardRelayIdentifier(familySeed),
                       let sameFamilyOnline = refreshed.first(where: { $0.status.isReachable && $0.sameHostFamily(as: familySeed) }) {
                        self.resolvedInstanceUuid = sameFamilyOnline.uuid
                    } else if Self.isWildcardRelayIdentifier(targetInstanceIdentifier),
                              let fallback = refreshed.first(where: { $0.status.isReachable }) {
                        self.resolvedInstanceUuid = fallback.uuid
                    }
                }
            }
        }

        let preferredUuid = (targetInstanceUuid?.isEmpty == false) ? targetInstanceUuid : resolvedInstanceUuid

        let reachableInstances: [RelayInstanceInfo] = {
            guard channel == .cloudRelay else { return [] }
            let raw = currentReachableRelayInstances()
            let now = Date()
            return raw
                .filter { inst in
                    if let targetUuid = targetInstanceUuid, inst.uuid == targetUuid { return true }
                    if let preferredUuid, inst.uuid == preferredUuid { return !isRelayInstanceInDeadCooldown(inst.uuid, now: now) }
                    return !isRelayInstanceInDeadCooldown(inst.uuid, now: now)
                        && !isRelayInstanceInTimeoutCooldown(inst.uuid, now: now)
                }
                .sorted { lhs, rhs in
                    if let preferredUuid {
                        if lhs.uuid == preferredUuid && rhs.uuid != preferredUuid { return true }
                        if rhs.uuid == preferredUuid && lhs.uuid != preferredUuid { return false }
                    }
                    return lhs.uuid < rhs.uuid
                }
        }()

        let localInstancesToQuery: [RelayInstanceInfo] = {
            guard channel == .cloudRelay, includeLocal else { return [] }
            if let targetUuid = targetInstanceUuid, !targetUuid.isEmpty {
                if let exact = reachableInstances.first(where: { $0.uuid == targetUuid }) {
                    return [exact]
                }
                let familySeed = cachedRelayInstances.first(where: { $0.uuid == targetUuid })?.name ?? targetInstanceIdentifier
                if !Self.isWildcardRelayIdentifier(familySeed),
                   let sameFamily = reachableInstances.first(where: { $0.sameHostFamily(as: familySeed) }) {
                    return [sameFamily]
                }
                return []
            }
            return reachableInstances
        }()

        let boundedRelayCallTimeout: TimeInterval? = (channel == .cloudRelay)
            ? min(timeoutInterval ?? 8.0, 8.0)
            : timeoutInterval
        let secondaryPeerHandshakeTimeout: TimeInterval = min(boundedRelayCallTimeout ?? 2.5, 2.5)
        let boundedTrajectoriesTimeout: TimeInterval? = (channel == .cloudRelay)
            ? min(timeoutInterval ?? 14.0, 14.0)
            : timeoutInterval
        let cloudProjectsTimeout: TimeInterval? = isInitialHandshake
            ? min(boundedRelayCallTimeout ?? 3.5, 3.5)
            : boundedRelayCallTimeout
        let cloudSummariesTimeout: TimeInterval? = isInitialHandshake
            ? min(boundedRelayCallTimeout ?? 4.0, 4.0)
            : boundedRelayCallTimeout
        let cloudMaxRetries = isInitialHandshake ? 0 : 3
        let allowCloudDesktopFallback = shouldFallbackCloudToDesktopRelay()

        // 1. Kick off Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) projects fetch concurrently
        //    (reusing any `t=0` prewarmed Direct OnePlatform task launched alongside `ListInstances`).
        let cachedCloudValues = Array(cachedCloudProjectsById.values)
        let shouldQueryCloudProjects = includeCloud && !(lightweightPoll && !cachedCloudValues.isEmpty)
        async let cloudProjectsTask: (projects: [ProjectWorkspace], warmingUp: Bool) = {
            guard shouldQueryCloudProjects else { return (cachedCloudValues, false) }
            if let prewarmedCloudTask {
                let prewarmed = await prewarmedCloudTask.value
                if !prewarmed.projects.projects.isEmpty || reachableInstances.isEmpty || !allowCloudDesktopFallback {
                    return prewarmed.projects
                }
            }
            return await self.fetchCloudProjects(
                candidateInstances: reachableInstances,
                timeoutInterval: cloudProjectsTimeout,
                maxRetries: cloudMaxRetries
            )
        }()

        var mergedWorkspacesByKey: [String: WorkspaceInfo] = [:]
        var mergedSummariesById: [String: CascadeSummary] = [:]
        var succeededInstanceUuids = Set<String>()
        var authoritativeSummaryInstanceUuids = Set<String>()
        var trajectorySucceededInstanceUuids = Set<String>()
        var cloudSucceeded = false
        let cloudProjectOutcome: (projects: [ProjectWorkspace], warmingUp: Bool)

        if channel == .cloudRelay {
            var anyInstanceSucceeded = false

            // Order Cloud candidate instances with the instance that served Cloud projects first
            let preferredCloudUuid = self.preferredCloudInstanceUuid
            let orderedCloudCandidates: [RelayInstanceInfo] = {
                guard let preferredCloudUuid,
                      let prefInst = reachableInstances.first(where: { $0.uuid == preferredCloudUuid }) else {
                    return reachableInstances
                }
                return [prefInst] + reachableInstances.filter { $0.uuid != preferredCloudUuid }
            }()

            // Run Cloud (`BACKEND_TYPE_REMOTE_AICODE`) summary fetch concurrently when requested
            // (including when all Mac mini instances are offline, via 1-hop Direct OnePlatform `ListConversations`).
            let shouldFetchCloud = includeCloud && (!orderedCloudCandidates.isEmpty || !directOnePlatformCloudUnsupported)
            async let cloudOutcomeTask: (summaries: [CascadeSummary], succeeded: Bool) = {
                guard shouldFetchCloud else { return ([], false) }
                if let prewarmedCloudTask {
                    let prewarmed = await prewarmedCloudTask.value
                    if prewarmed.summaries.succeeded || orderedCloudCandidates.isEmpty || !allowCloudDesktopFallback {
                        return prewarmed.summaries
                    }
                }
                return await self.fetchCloudSummariesAcrossInstances(
                    candidates: orderedCloudCandidates,
                    timeoutInterval: cloudSummariesTimeout,
                    includeJetboxSnapshot: includeJetboxSnapshot,
                    lightweightPoll: lightweightPoll,
                    maxRetries: cloudMaxRetries
                )
            }()

            struct LocalFetchEntry: Sendable {
                let ok: Bool
                let trajOk: Bool
                let hasAuthoritativeSummaries: Bool
                let ws: [WorkspaceInfo]
                let mem: [CascadeSummary]
                let jb: [CascadeSummary]
                let isDefinitelyUnregistered: Bool
                let unauthorizedError: AntigravityRPCError?
            }

            let primaryLocalUuid = preferredUuid ?? localInstancesToQuery.first?.uuid
            var resultsByUuid: [String: LocalFetchEntry] = [:]
            if !localInstancesToQuery.isEmpty {
                await withTaskGroup(of: (String, LocalFetchEntry).self) { group in
                    for inst in localInstancesToQuery {
                        let isPrimaryTarget = (inst.uuid == primaryLocalUuid) || localInstancesToQuery.count <= 1
                        let instTimeout: TimeInterval? = (isInitialHandshake && !isPrimaryTarget)
                            ? secondaryPeerHandshakeTimeout
                            : boundedRelayCallTimeout
                        let instTrajectoriesTimeout: TimeInterval? = (isInitialHandshake && !isPrimaryTarget)
                            ? secondaryPeerHandshakeTimeout
                            : boundedTrajectoriesTimeout
                        let instJetboxTimeout: TimeInterval = max(3.0, min(instTrajectoriesTimeout ?? 5.0, 5.0))
                        let shouldFetchLocalJetbox = includeJetboxSnapshot
                        group.addTask {
                            async let wsOutcomeTask = self.fetchWorkspaceInfosOutcome(
                                instanceUuidOverride: inst.uuid,
                                originHostName: inst.name,
                                timeoutInterval: instTimeout
                            )
                            async let memTask = self.fetchTrajectoriesResult(
                                instanceUuidOverride: inst.uuid,
                                originHostName: inst.name,
                                timeoutInterval: instTrajectoriesTimeout
                            )
                            async let jbLocalTask: JetboxSnapshotOutcome = shouldFetchLocalJetbox
                                ? self.fetchJetboxSummariesSnapshotOutcome(
                                    cloud: false,
                                    instanceUuidOverride: inst.uuid,
                                    originHostName: inst.name,
                                    snapshotTimeout: instJetboxTimeout
                                )
                                : JetboxSnapshotOutcome(summaries: [], status: .skipped)

                            let wsOutcome = await wsOutcomeTask
                            let memOutcome = await memTask
                            let jbOutcome = await jbLocalTask
                            let jbLocal = jbOutcome.summaries
                            let memList: [CascadeSummary]
                            let memOk: Bool
                            let memUnregistered: Bool
                            let memAuthError: AntigravityRPCError?
                            switch memOutcome {
                            case .success(let list):
                                memList = list
                                memOk = true
                                memUnregistered = false
                                memAuthError = nil
                            case .failure(let err):
                                memList = []
                                memOk = false
                                memUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err)
                                if let rpcErr = err as? AntigravityRPCError, case .unauthorized = rpcErr {
                                    memAuthError = rpcErr
                                } else {
                                    memAuthError = nil
                                }
                            }
                            let hasAuthoritativeSummaries = Self.isAuthoritativeLocalSummarySync(
                                trajSucceeded: memOk,
                                trajIsEmpty: memList.isEmpty,
                                jbOutcome: jbOutcome
                            )
                            let instOk = wsOutcome.ok || memOk || !jbLocal.isEmpty
                            let entry = LocalFetchEntry(
                                ok: instOk,
                                trajOk: memOk,
                                hasAuthoritativeSummaries: hasAuthoritativeSummaries,
                                ws: wsOutcome.ws,
                                mem: memList,
                                jb: jbLocal,
                                isDefinitelyUnregistered: wsOutcome.isDefinitelyUnregistered || memUnregistered,
                                unauthorizedError: wsOutcome.unauthorizedError ?? memAuthError
                            )
                            return (inst.uuid, entry)
                        }
                    }

                    for await (instUuid, entry) in group {
                        resultsByUuid[instUuid] = entry
                    }
                }
            }

            cloudProjectOutcome = await cloudProjectsTask
            let cloudProjects = cloudProjectOutcome.projects
            if includeCloud {
                for cp in cloudProjects {
                    let wsKey = "cloud|\(cp.workspaceUri)"
                    mergedWorkspacesByKey[wsKey] = WorkspaceInfo(
                        workspaceUri: cp.workspaceUri,
                        displayName: cp.name,
                        activeBranch: cp.activeBranch,
                        isCloud: true,
                        originInstanceUuid: cp.originInstanceUuid,
                        originHostName: "Antigravity"
                    )
                }
            }

            let cloudOutcome = await cloudOutcomeTask
            let updatedCloudProjects = self.cachedCloudProjectsById

            var firstAuthError: AntigravityRPCError? = nil
            if !localInstancesToQuery.isEmpty {
                // Merge in deterministic priority order (`preferredUuid` first) so shared-disk windows on the same Mac
                // never randomly steal `originInstanceUuid` from the active host.
                var definitelyOfflineUuids = Set<String>()
                var transientFailedUuids = Set<String>()
                for inst in localInstancesToQuery {
                    guard let entry = resultsByUuid[inst.uuid] else { continue }
                    if firstAuthError == nil, let authErr = entry.unauthorizedError {
                        firstAuthError = authErr
                    }
                    if entry.ok {
                        anyInstanceSucceeded = true
                        succeededInstanceUuids.insert(inst.uuid)
                        if entry.trajOk || entry.hasAuthoritativeSummaries {
                            trajectorySucceededInstanceUuids.insert(inst.uuid)
                        }
                        if entry.hasAuthoritativeSummaries {
                            authoritativeSummaryInstanceUuids.insert(inst.uuid)
                        }
                    } else {
                        let alreadyMarkedOffline = self.cachedRelayInstances.contains {
                            $0.uuid == inst.uuid && !$0.status.isReachable
                        }
                        if entry.isDefinitelyUnregistered || alreadyMarkedOffline {
                            definitelyOfflineUuids.insert(inst.uuid)
                        } else {
                            transientFailedUuids.insert(inst.uuid)
                        }
                    }
                    for ws in entry.ws {
                        let wsKey = "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? inst.uuid))|\(ws.workspaceUri)"
                        if mergedWorkspacesByKey[wsKey] == nil {
                            mergedWorkspacesByKey[wsKey] = ws
                        }
                    }
                    for s in entry.mem + entry.jb {
                        Self.mergeSummaryEntry(
                            s,
                            into: &mergedSummariesById,
                            cloudProjectsById: updatedCloudProjects,
                            preferredInstanceUuid: preferredUuid
                        )
                    }
                }
                if !definitelyOfflineUuids.isEmpty {
                    for uuid in definitelyOfflineUuids {
                        self.markRelayInstanceDead(uuid, reasonIsUnregistered: true)
                    }
                }
                for uuid in transientFailedUuids {
                    self.markRelayInstanceDead(uuid, reasonIsUnregistered: false)
                }
            }

            if includeCloud && (cloudOutcome.succeeded || !cloudOutcome.summaries.isEmpty) {
                cloudSucceeded = true
                if !cloudOutcome.summaries.isEmpty {
                    anyInstanceSucceeded = true
                    for s in cloudOutcome.summaries {
                        Self.mergeSummaryEntry(
                            s,
                            into: &mergedSummariesById,
                            cloudProjectsById: updatedCloudProjects,
                            preferredInstanceUuid: preferredUuid
                        )
                    }
                }
            }

            if !anyInstanceSucceeded && cloudOutcome.summaries.isEmpty && cloudProjects.isEmpty, let firstAuthError {
                throw firstAuthError
            }

            if targetInstanceUuid == nil && includeLocal && !anyInstanceSucceeded && cloudProjects.isEmpty && !reachableInstances.isEmpty {
                let ws = try await getWorkspaceInfosOptional(timeoutInterval: timeoutInterval)
                let sums = try await getAllCascadeTrajectories(timeoutInterval: timeoutInterval)
                if let fallbackUuid = resolvedInstanceUuid {
                    succeededInstanceUuids.insert(fallbackUuid)
                    authoritativeSummaryInstanceUuids.insert(fallbackUuid)
                }
                for w in ws {
                    let wsKey = "\(w.isCloud ? "cloud" : (w.originInstanceUuid ?? "local"))|\(w.workspaceUri)"
                    mergedWorkspacesByKey[wsKey] = w
                }
                for s in sums {
                    Self.mergeSummaryEntry(
                        s,
                        into: &mergedSummariesById,
                        cloudProjectsById: updatedCloudProjects,
                        preferredInstanceUuid: preferredUuid
                    )
                }
            }
        } else {
            // Direct LAN / Companion / Mock server mode
            async let workspacesTask = getWorkspaceInfosOptional(timeoutInterval: timeoutInterval)
            async let summariesTask = getAllCascadeTrajectories(timeoutInterval: timeoutInterval)
            let directJetboxTimeout = max(2.5, min(timeoutInterval ?? 4.0, 4.0))
            async let localJetboxTask: JetboxSnapshotOutcome = includeJetboxSnapshot
                ? self.fetchJetboxSummariesSnapshotOutcome(
                    cloud: false,
                    snapshotTimeout: directJetboxTimeout
                )
                : JetboxSnapshotOutcome(summaries: [], status: .skipped)
            async let cloudSummariesTask: [CascadeSummary] = (includeCloud && includeJetboxSnapshot)
                ? self.fetchJetboxSummariesSnapshot(
                    cloud: true,
                    originHostName: "Antigravity",
                    snapshotTimeout: 1.5
                )
                : []
            let workspaces = try await workspacesTask
            let summaries = try await summariesTask
            let localJetboxOutcome = await localJetboxTask
            let directId = resolvedInstanceUuid ?? targetInstanceIdentifier
            let directAuthoritative = Self.isAuthoritativeLocalSummarySync(
                trajSucceeded: true,
                trajIsEmpty: summaries.isEmpty,
                jbOutcome: localJetboxOutcome
            )
            if !directId.isEmpty {
                succeededInstanceUuids.insert(directId)
                trajectorySucceededInstanceUuids.insert(directId)
                if directAuthoritative {
                    authoritativeSummaryInstanceUuids.insert(directId)
                }
            }
            cloudProjectOutcome = await cloudProjectsTask
            let cloudProjects = cloudProjectOutcome.projects
            if includeCloud {
                for cp in cloudProjects {
                    let wsKey = "cloud|\(cp.workspaceUri)"
                    mergedWorkspacesByKey[wsKey] = WorkspaceInfo(
                        workspaceUri: cp.workspaceUri,
                        displayName: cp.name,
                        activeBranch: cp.activeBranch,
                        isCloud: true,
                        originInstanceUuid: cp.originInstanceUuid,
                        originHostName: "Antigravity"
                    )
                }
            }
            let cloudSummaries = await cloudSummariesTask
            cloudSucceeded = includeCloud && (!cloudSummaries.isEmpty || summaries.contains(where: \.isCloud))
            let cloudProjectsSnapshot = self.cachedCloudProjectsById
            for w in workspaces {
                let wsKey = "\(w.isCloud ? "cloud" : "direct")|\(w.workspaceUri)"
                if mergedWorkspacesByKey[wsKey] == nil {
                    mergedWorkspacesByKey[wsKey] = w
                }
            }
            for s in summaries + localJetboxOutcome.summaries + cloudSummaries {
                Self.mergeSummaryEntry(
                    s,
                    into: &mergedSummariesById,
                    cloudProjectsById: cloudProjectsSnapshot,
                    preferredInstanceUuid: preferredUuid
                )
            }
        }
        self.lastTrajectorySucceededInstanceUuids = trajectorySucceededInstanceUuids
        let cloudProjects = cloudProjectOutcome.projects

        Self.reconcileBatchUnreadStates(&mergedSummariesById)

        let sortedSummaries = mergedSummariesById.values.sorted { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }
        let sortedWorkspaces = Array(mergedWorkspacesByKey.values).sorted { $0.displayName < $1.displayName }
        recordObservedLocalProjects(workspaces: sortedWorkspaces, summaries: sortedSummaries)
        let enrichedWorkspaces = enrichLocalWorkspacesFromCache(sortedWorkspaces)
        return (
            enrichedWorkspaces,
            sortedSummaries,
            cloudProjects,
            cloudProjectOutcome.warmingUp,
            cachedRelayInstances,
            succeededInstanceUuids,
            authoritativeSummaryInstanceUuids,
            cloudSucceeded
        )
    }

    private func fetchWorkspaceInfosOutcome(
        instanceUuidOverride: String?,
        originHostName: String?,
        timeoutInterval: TimeInterval?
    ) async -> (ok: Bool, ws: [WorkspaceInfo], isDefinitelyUnregistered: Bool, unauthorizedError: AntigravityRPCError?) {
        do {
            let ws = try await getWorkspaceInfos(
                instanceUuidOverride: instanceUuidOverride,
                originHostName: originHostName,
                timeoutInterval: timeoutInterval
            )
            return (true, ws, false, nil)
        } catch let err as AntigravityRPCError {
            if case .unauthorized = err {
                return (false, [], false, err)
            }
            if case .httpError(let code, let body) = err {
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: code, body: body) {
                    return (false, [], true, nil)
                }
                if [404, 405, 415, 501].contains(code) {
                    return (true, [], false, nil)
                }
            }
            return (false, [], false, nil)
        } catch {
            return (false, [], false, nil)
        }
    }

    /// Refreshes workspaces & conversation summaries scoped to a single `AgentsHostFilterScope` target:
    /// - `.localHost(id, name)`: queries ONLY that specific Mac/PC (`allowCrossHostFailover: false`) and reconciles its live reachability.
    /// - `.antigravityCloud`: queries ONLY Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) projects & sessions.
    /// - `.allHosts`: runs full multi-host + Cloud federation and reports exactly which local hosts succeeded.
    public func fetchScopedWorkspacesAndSummaries(
        target: AgentsHostFilterScope,
        timeoutInterval: TimeInterval? = nil,
        lightweightPoll: Bool = false,
        skipRelayListRefresh: Bool = false
    ) async throws -> ScopedWorkspaceSyncResult {
        let start = Date()
        switch target {
        case .allHosts:
            let federated = try await fetchFederatedWorkspacesAndSummaries(
                timeoutInterval: timeoutInterval,
                lightweightPoll: lightweightPoll,
                skipRelayListRefresh: skipRelayListRefresh,
                targetInstanceUuid: nil,
                includeLocal: true,
                includeCloud: true
            )
            let refreshedNames = Set(
                federated.availableRelayInstances
                    .filter { federated.succeededInstanceUuids.contains($0.uuid) }
                    .map(\.name)
            )
            let authoritativeNames = Set(
                federated.availableRelayInstances
                    .filter { federated.authoritativeSummaryInstanceUuids.contains($0.uuid) }
                    .map(\.name)
            )
            let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
            let anyTargetReachable = (channel != .cloudRelay)
                || !federated.succeededInstanceUuids.isEmpty
                || federated.cloudSucceeded
            return ScopedWorkspaceSyncResult(
                workspaces: federated.workspaces,
                summaries: federated.summaries,
                cloudProjects: federated.cloudProjects,
                cloudWarmingUp: federated.cloudWarmingUp,
                relayInstances: federated.availableRelayInstances,
                refreshedLocalHostUuids: federated.succeededInstanceUuids,
                refreshedLocalHostNames: refreshedNames,
                refreshedCloud: federated.cloudSucceeded,
                targetReachable: anyTargetReachable,
                latencyMs: elapsedMs,
                hasMoreCloudPages: federated.cloudSucceeded && hasMoreCloudPagesInLatestSync(),
                authoritativeSummaryLocalHostUuids: federated.authoritativeSummaryInstanceUuids,
                authoritativeSummaryLocalHostNames: authoritativeNames
            )

        case .antigravityCloud:
            let federated = try await fetchFederatedWorkspacesAndSummaries(
                timeoutInterval: timeoutInterval,
                lightweightPoll: lightweightPoll,
                skipRelayListRefresh: skipRelayListRefresh,
                targetInstanceUuid: nil,
                includeLocal: false,
                includeCloud: true
            )
            let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
            return ScopedWorkspaceSyncResult(
                workspaces: federated.workspaces,
                summaries: federated.summaries,
                cloudProjects: federated.cloudProjects,
                cloudWarmingUp: federated.cloudWarmingUp,
                relayInstances: federated.availableRelayInstances,
                refreshedLocalHostUuids: [],
                refreshedLocalHostNames: [],
                refreshedCloud: federated.cloudSucceeded,
                targetReachable: federated.cloudSucceeded,
                latencyMs: elapsedMs,
                hasMoreCloudPages: federated.cloudSucceeded && hasMoreCloudPagesInLatestSync()
            )

        case .localHost(let requestedId, let requestedName):
            if channel == .cloudRelay {
                if !skipRelayListRefresh {
                    if let refreshed = try? await listRelayInstances(timeoutInterval: min(timeoutInterval ?? 8.0, 8.0)),
                       !refreshed.isEmpty {
                        self.cachedRelayInstances = refreshed
                    }
                }
                let matchedInst = cachedRelayInstances.first(where: { $0.uuid == requestedId })
                    ?? cachedRelayInstances.first(where: { $0.name == requestedName })
                let resolvedUuid = matchedInst?.uuid ?? requestedId
                let resolvedName = matchedInst?.name ?? requestedName
                let perHostTimeout = min(timeoutInterval ?? 8.0, 8.0)

                var instOk = false
                var definitelyUnregistered = false
                var authError: AntigravityRPCError? = nil
                let wsList: [WorkspaceInfo]
                do {
                    wsList = try await getWorkspaceInfos(
                        instanceUuidOverride: resolvedUuid,
                        originHostName: resolvedName,
                        timeoutInterval: perHostTimeout
                    )
                    instOk = true
                } catch let err as AntigravityRPCError {
                    if case .unauthorized = err {
                        authError = err
                    } else if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err) {
                        definitelyUnregistered = true
                    } else if case .httpError(let code, _) = err, [404, 405, 415, 501].contains(code) {
                        instOk = true
                    }
                    wsList = []
                } catch {
                    wsList = []
                }

                if let authError {
                    throw authError
                }

                async let memTask = self.fetchTrajectoriesResult(
                    instanceUuidOverride: resolvedUuid,
                    originHostName: resolvedName,
                    timeoutInterval: perHostTimeout
                )
                async let jbLocalTask = self.fetchJetboxSummariesSnapshotOutcome(
                    cloud: false,
                    instanceUuidOverride: resolvedUuid,
                    originHostName: resolvedName,
                    snapshotTimeout: max(3.0, min(perHostTimeout, 5.0))
                )

                let memOutcome = await memTask
                let jbOutcome = await jbLocalTask
                let jbLocal = jbOutcome.summaries
                let memList: [CascadeSummary]
                let memOk: Bool
                switch memOutcome {
                case .success(let list):
                    memList = list
                    memOk = true
                    instOk = true
                case .failure(let err):
                    if case AntigravityRPCError.unauthorized = err {
                        throw err
                    }
                    if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err) {
                        definitelyUnregistered = true
                    }
                    memList = []
                    memOk = false
                }
                let hasAuthoritativeSummaries = Self.isAuthoritativeLocalSummarySync(
                    trajSucceeded: memOk,
                    trajIsEmpty: memList.isEmpty,
                    jbOutcome: jbOutcome
                )
                if !jbLocal.isEmpty {
                    instOk = true
                }

                if instOk {
                    self.consecutiveTransientProbeFailuresByUuid.removeValue(forKey: resolvedUuid)
                    if !cachedRelayInstances.isEmpty {
                        self.cachedRelayInstances = self.cachedRelayInstances.map { inst in
                            guard inst.uuid == resolvedUuid else { return inst }
                            return inst.status.isReachable ? inst : inst.withStatus(.connected)
                        }
                    }
                } else {
                    self.lastEndToEndVerifiedAtByUuid.removeValue(forKey: resolvedUuid)
                    if definitelyUnregistered {
                        self.consecutiveTransientProbeFailuresByUuid.removeValue(forKey: resolvedUuid)
                        if !cachedRelayInstances.isEmpty {
                            self.cachedRelayInstances = self.cachedRelayInstances.map { inst in
                                guard inst.uuid == resolvedUuid else { return inst }
                                return inst.status.isReachable ? inst.withStatus(.disconnected) : inst
                            }
                        }
                    }
                }

                let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                guard instOk else {
                    return ScopedWorkspaceSyncResult(
                        workspaces: [],
                        summaries: [],
                        cloudProjects: [],
                        cloudWarmingUp: false,
                        relayInstances: cachedRelayInstances,
                        refreshedLocalHostUuids: [],
                        refreshedLocalHostNames: [],
                        refreshedCloud: false,
                        targetReachable: false,
                        latencyMs: elapsedMs
                    )
                }

                var mergedWorkspacesByKey: [String: WorkspaceInfo] = [:]
                for ws in wsList where !ws.isCloud {
                    let key = "\(ws.originInstanceUuid ?? resolvedUuid)|\(ws.workspaceUri)"
                    if mergedWorkspacesByKey[key] == nil {
                        mergedWorkspacesByKey[key] = ws
                    }
                }
                var mergedSummariesById: [String: CascadeSummary] = [:]
                let cloudProjectsSnapshot = self.cachedCloudProjectsById
                for s in (memList + jbLocal) where !s.isCloud {
                    Self.mergeSummaryEntry(
                        s,
                        into: &mergedSummariesById,
                        cloudProjectsById: cloudProjectsSnapshot,
                        preferredInstanceUuid: resolvedUuid
                    )
                }
                Self.reconcileBatchUnreadStates(&mergedSummariesById)
                let sortedSummaries = mergedSummariesById.values.sorted { lhs, rhs in
                    if lhs.updatedAt != rhs.updatedAt { return lhs.updatedAt > rhs.updatedAt }
                    return lhs.cascadeId < rhs.cascadeId
                }
                let sortedWorkspaces = Array(mergedWorkspacesByKey.values).sorted { $0.displayName < $1.displayName }
                return ScopedWorkspaceSyncResult(
                    workspaces: sortedWorkspaces,
                    summaries: sortedSummaries,
                    cloudProjects: [],
                    cloudWarmingUp: false,
                    relayInstances: cachedRelayInstances,
                    refreshedLocalHostUuids: [resolvedUuid],
                    refreshedLocalHostNames: [resolvedName],
                    refreshedCloud: false,
                    targetReachable: true,
                    latencyMs: elapsedMs,
                    authoritativeSummaryLocalHostUuids: hasAuthoritativeSummaries ? [resolvedUuid] : [],
                    authoritativeSummaryLocalHostNames: hasAuthoritativeSummaries ? [resolvedName] : []
                )
            } else {
                let federated = try await fetchFederatedWorkspacesAndSummaries(
                    timeoutInterval: timeoutInterval,
                    lightweightPoll: lightweightPoll,
                    skipRelayListRefresh: true,
                    targetInstanceUuid: requestedId,
                    includeLocal: true,
                    includeCloud: false
                )
                let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                return ScopedWorkspaceSyncResult(
                    workspaces: federated.workspaces.filter { !$0.isCloud },
                    summaries: federated.summaries.filter { !$0.isCloud },
                    cloudProjects: [],
                    cloudWarmingUp: false,
                    relayInstances: federated.availableRelayInstances,
                    refreshedLocalHostUuids: [requestedId],
                    refreshedLocalHostNames: [requestedName],
                    refreshedCloud: false,
                    targetReachable: true,
                    latencyMs: elapsedMs
                )
            }
        }
    }

    internal func fetchTrajectoriesResult(
        instanceUuidOverride: String?,
        originHostName: String?,
        timeoutInterval: TimeInterval?
    ) async -> Result<[CascadeSummary], Error> {
        do {
            let list = try await getAllCascadeTrajectories(
                instanceUuidOverride: instanceUuidOverride,
                originHostName: originHostName,
                timeoutInterval: timeoutInterval
            )
            return .success(list)
        } catch {
            return .failure(error)
        }
    }

    public func hasPendingCloudConversationsPage() -> Bool {
        pendingCloudNextPageToken?.isEmpty == false
    }

    public func hasMoreCloudPagesInLatestSync() -> Bool {
        hasPendingCloudConversationsPage() || lastCloudListHadMorePages
    }

    /// Asynchronously backfills the next page of Cloud conversations (`boq-jetski` `backfillWalk`)
    /// without blocking initial handshake or foreground pull-to-refresh.
    public func fetchNextCloudConversationsPageIfAvailable(pageSize: Int = 100) async -> [CascadeSummary] {
        guard channel == .cloudRelay,
              !directOnePlatformCloudUnsupported,
              let token = pendingCloudNextPageToken,
              !token.isEmpty else {
            return []
        }
        pendingCloudNextPageToken = nil
        let cloudProjectsSnapshot = self.cachedCloudProjectsById
        let reqBody = ProtobufStepCodec.encodeListConversationsRequest(
            pageSize: pageSize,
            pageToken: token
        )
        do {
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "ListConversations",
                requestBody: reqBody,
                timeoutInterval: 12.0
            )
            guard case let .ok(payload) = res else { return [] }
            let decoded = ProtobufStepCodec.decodeListConversationsResponse(
                payload,
                cloudProjectsById: cloudProjectsSnapshot
            )
            var combined: [String: CascadeSummary] = [:]
            for s in decoded.summaries {
                recordQualifiedCloudConversationId(s.cascadeId)
                Self.mergeSummaryEntry(s, into: &combined, cloudProjectsById: cloudProjectsSnapshot)
            }
            pendingCloudNextPageToken = decoded.nextPageToken.isEmpty ? nil : decoded.nextPageToken
            lastCloudListHadMorePages = !decoded.nextPageToken.isEmpty
            return Array(combined.values)
        } catch {
            return []
        }
    }

    internal func fetchCloudSummariesAcrossInstances(
        candidates: [RelayInstanceInfo],
        timeoutInterval: TimeInterval?,
        includeJetboxSnapshot: Bool = true,
        lightweightPoll: Bool = false,
        allowApiKeyRefresh: Bool = true,
        maxRetries: Int = 3
    ) async -> (summaries: [CascadeSummary], succeeded: Bool) {
        let cloudProjectsSnapshot = self.cachedCloudProjectsById

        // Direct OnePlatform 1-hop `ListConversations` (`aicode.clients6.google.com`, `_.sVb` parity):
        // fetches 1 single page (`pageSize = 50` initial / `20` poll) for ~1.8s first paint and saves
        // `nextPageToken` for non-blocking background backfill, working even when all Desktop Macs are offline.
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported {
            let startTs = Date()
            let callTimeout = timeoutInterval ?? 20.0
            let pageSize = lightweightPoll ? 20 : 50
            var combined: [String: CascadeSummary] = [:]
            var succeededDirect = false
            var fallbackReason = ""
            var hasMorePages = false

            let reqBody = ProtobufStepCodec.encodeListConversationsRequest(
                pageSize: pageSize,
                pageToken: nil
            )
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "ListConversations",
                    requestBody: reqBody,
                    timeoutInterval: callTimeout,
                    maxRetries: maxRetries,
                    allowApiKeyRefresh: allowApiKeyRefresh
                )
                switch res {
                case .ok(let payload):
                    let decoded = ProtobufStepCodec.decodeListConversationsResponse(
                        payload,
                        cloudProjectsById: cloudProjectsSnapshot
                    )
                    succeededDirect = true
                    hasMorePages = !decoded.nextPageToken.isEmpty
                    lastCloudListHadMorePages = hasMorePages
                    if !lightweightPoll {
                        pendingCloudNextPageToken = decoded.nextPageToken.isEmpty ? nil : decoded.nextPageToken
                    }
                    for s in decoded.summaries {
                        recordQualifiedCloudConversationId(s.cascadeId, fromDirectCloud: true)
                        Self.mergeSummaryEntry(s, into: &combined, cloudProjectsById: cloudProjectsSnapshot)
                    }
                case .notFound(let detail):
                    fallbackReason = detail
                case .unavailable(let reason):
                    fallbackReason = reason
                }
            } catch is CancellationError {
                fallbackReason = "cancelled"
            } catch {
                fallbackReason = String(error.localizedDescription.prefix(80))
            }

            if succeededDirect {
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudList(directCloud) OK count=\(combined.count) pages=1 more=\(hasMorePages) t=\(ms)ms")
                return (Array(combined.values), true)
            } else if !fallbackReason.isEmpty && fallbackReason != "cancelled" {
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudList(directCloud) failed reason=\(fallbackReason) t=\(ms)ms")
            }
        }

        guard shouldFallbackCloudToDesktopRelay() else {
            return ([], false)
        }

        for inst in candidates {
            async let jbTask: [CascadeSummary] = includeJetboxSnapshot
                ? fetchJetboxSummariesSnapshot(
                    cloud: true,
                    instanceUuidOverride: inst.uuid,
                    originHostName: "Antigravity",
                    snapshotTimeout: 2.5
                )
                : []
            async let unaryTask = getAllCascadeTrajectoriesCloud(
                instanceUuidOverride: inst.uuid,
                timeoutInterval: timeoutInterval ?? 8.0
            )
            let jbCloud = await jbTask
            let unaryCloud = await unaryTask
            var combined: [String: CascadeSummary] = [:]
            for s in unaryCloud + jbCloud {
                recordQualifiedCloudConversationId(s.cascadeId, fromDirectCloud: false)
                Self.mergeSummaryEntry(s, into: &combined, cloudProjectsById: cloudProjectsSnapshot)
            }
            if !combined.isEmpty {
                self.preferredCloudInstanceUuid = inst.uuid
                return (Array(combined.values), true)
            }
        }
        return ([], false)
    }

    /// Resolves the canonical Antigravity Cloud `ProjectWorkspace` matching `summary` by:
    /// 1. Exact or `projects/`-normalized `cloudProjectId`,
    /// 2. Case-insensitive `workspaceUri` (`cloud://owner/repo`),
    /// 3. Normalized Cloud location label (`owner/repo`), or
    /// 4. Unique repo short-name suffix when `summary.isCloud == true`.
    internal static func matchCloudProject(
        for summary: CascadeSummary,
        cloudProjects: [ProjectWorkspace]
    ) -> ProjectWorkspace? {
        let namedCloudProjects = cloudProjects.filter { !$0.isNoProject }
        guard !namedCloudProjects.isEmpty else { return nil }

        func normalizeProjectId(_ raw: String) -> String {
            var trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if trimmed.hasPrefix("projects/") {
                trimmed = String(trimmed.dropFirst("projects/".count))
            }
            return trimmed
        }

        if let rawCpid = AntigravityCloudDetector.nonSentinelCloudProjectId(summary.cloudProjectId) {
            let normCpid = normalizeProjectId(rawCpid)
            if let exact = namedCloudProjects.first(where: { cp in
                let cpId = cp.cloudProjectId ?? cp.id
                return cpId == rawCpid || cp.id == rawCpid
                    || normalizeProjectId(cpId) == normCpid
                    || normalizeProjectId(cp.id) == normCpid
            }) {
                return exact
            }
        }

        if !summary.workspaceUri.isEmpty && !AntigravityCloudDetector.isGenericContainerURI(summary.workspaceUri) {
            if let byUri = namedCloudProjects.first(where: {
                !$0.workspaceUri.isEmpty
                    && $0.workspaceUri.caseInsensitiveCompare(summary.workspaceUri) == .orderedSame
            }) {
                return byUri
            }
            if let summaryLabel = AntigravityCloudDetector.extractCloudLocationLabel(summary.workspaceUri) {
                if let byLabel = namedCloudProjects.first(where: { cp in
                    if let cpLabel = AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri),
                       cpLabel.caseInsensitiveCompare(summaryLabel) == .orderedSame {
                        return true
                    }
                    return cp.name.caseInsensitiveCompare(summaryLabel) == .orderedSame
                }) {
                    return byLabel
                }
            }
        }

        if summary.isCloud && !AntigravityCloudDetector.isNoProjectSlug(summary.projectSlug) {
            let cleanSlug = AntigravityCloudDetector.stripProjectScopePrefix(summary.projectSlug)
            if let exactName = namedCloudProjects.first(where: {
                $0.name.caseInsensitiveCompare(cleanSlug) == .orderedSame
            }) {
                return exactName
            }
            let suffixMatches = namedCloudProjects.filter { cp in
                let repoFromName = cp.name.split(separator: "/").last.map(String.init) ?? cp.name
                let repoFromUri = AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri)?
                    .split(separator: "/").last.map(String.init)
                return repoFromName.caseInsensitiveCompare(cleanSlug) == .orderedSame
                    || (repoFromUri?.caseInsensitiveCompare(cleanSlug) == .orderedSame)
            }
            if suffixMatches.count == 1 {
                return suffixMatches[0]
            }
        }

        return nil
    }

    internal static func summaryStatusPriority(_ status: CortexStepStatus) -> Int {
        switch status {
        case .waiting, .blocked: return 4
        case .inProgress, .pending: return 3
        case .error, .cancelled: return 2
        case .done: return 1
        case .unspecified: return 0
        }
    }

    internal static func mergeSummaryEntry(
        _ incoming: CascadeSummary,
        into map: inout [String: CascadeSummary],
        cloudProjectsById: [String: ProjectWorkspace],
        preferredInstanceUuid: String? = nil
    ) {
        let allCloudProjects = Array(cloudProjectsById.values).filter { !$0.isNoProject }
        var resolved = incoming
        resolved.cloudProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(resolved.cloudProjectId)
        if let cp = matchCloudProject(for: resolved, cloudProjects: allCloudProjects) {
            resolved.isCloud = true
            resolved.cloudProjectId = cp.cloudProjectId ?? cp.id
            resolved.projectSlug = cp.name
            resolved.workspaceUri = cp.workspaceUri
            resolved.originHostName = "Antigravity"
        }

        // Deduplicate bare UUID vs qualified OnePlatform Cloud ID (`v1/default/jetski_remote_agents_3p*/<uuid>`):
        // prefer the qualified ID when both exist so direct OnePlatform RPCs skip prefix probing.
        var existingKey = resolved.cascadeId
        var existing = map[existingKey]
        if existing == nil && resolved.isCloud {
            let incomingTail = resolved.cascadeId.split(separator: "/").last.map(String.init) ?? resolved.cascadeId
            if !incomingTail.isEmpty {
                if resolved.cascadeId.contains("/"), let bareExisting = map[incomingTail], bareExisting.isCloud {
                    existing = bareExisting
                    map.removeValue(forKey: incomingTail)
                    existingKey = resolved.cascadeId
                } else if !resolved.cascadeId.contains("/"),
                          let qualifiedMatch = map.first(where: { (k, v) in
                              v.isCloud && k.contains("/") && k.hasSuffix("/\(incomingTail)")
                          }) {
                    existing = qualifiedMatch.value
                    existingKey = qualifiedMatch.key
                    resolved.cascadeId = qualifiedMatch.key
                }
            }
        }

        guard let existing else {
            map[existingKey] = resolved
            return
        }

        var merged = resolved.stepCount >= existing.stepCount && resolved.updatedAt >= existing.updatedAt
            ? resolved
            : existing
        merged.cascadeId = existingKey

        // 1. Title: never let an unresolved placeholder overwrite a real/hydrated title
        if existing.hasResolvedTitle && !resolved.hasResolvedTitle {
            merged.title = existing.title
            merged.hasResolvedTitle = true
        } else if resolved.hasResolvedTitle && !existing.hasResolvedTitle {
            merged.title = resolved.title
            merged.hasResolvedTitle = true
        } else if resolved.hasResolvedTitle && resolved.updatedAt >= existing.updatedAt {
            merged.title = resolved.title
            merged.hasResolvedTitle = true
        } else {
            merged.title = existing.title
            merged.hasResolvedTitle = existing.hasResolvedTitle || resolved.hasResolvedTitle
        }

        // 2. Cloud identity & canonical project binding
        merged.isCloud = existing.isCloud || resolved.isCloud
        merged.cloudProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(resolved.cloudProjectId)
            ?? AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId)
        merged.localProjectId = nonEmptyString(resolved.localProjectId) ?? nonEmptyString(existing.localProjectId)
        if merged.isCloud {
            merged.originHostName = "Antigravity"
        }
        if !AntigravityCloudDetector.isNoProjectSlug(existing.projectSlug)
            && AntigravityCloudDetector.isNoProjectSlug(merged.projectSlug) {
            merged.projectSlug = existing.projectSlug
            if merged.workspaceUri.isEmpty {
                merged.workspaceUri = existing.workspaceUri
            }
        }
        if !AntigravityCloudDetector.isNoProjectSlug(resolved.projectSlug)
            && AntigravityCloudDetector.isNoProjectSlug(merged.projectSlug) {
            merged.projectSlug = resolved.projectSlug
            if merged.workspaceUri.isEmpty {
                merged.workspaceUri = resolved.workspaceUri
            }
        }
        if let cp = matchCloudProject(for: merged, cloudProjects: allCloudProjects) {
            merged.isCloud = true
            merged.cloudProjectId = cp.cloudProjectId ?? cp.id
            merged.projectSlug = cp.name
            merged.workspaceUri = cp.workspaceUri
            merged.originHostName = "Antigravity"
        }

        // 3. Step count & timestamps
        merged.stepCount = max(existing.stepCount, resolved.stepCount)
        merged.currentStepIndex = max(1, merged.stepCount)
        merged.totalSteps = max(1, merged.stepCount)
        if resolved.updatedAt >= existing.updatedAt {
            merged.updatedAt = resolved.updatedAt
            merged.relativeTimeLabel = resolved.relativeTimeLabel
        } else {
            merged.updatedAt = existing.updatedAt
            merged.relativeTimeLabel = existing.relativeTimeLabel
        }

        // 4. Status: prioritize live RUNNING / WAITING over stale IDLE across multi-window & Jetbox merges
        let chosenStatus: CortexStepStatus
        if resolved.stepCount > existing.stepCount {
            if resolved.status == .unspecified
                && (existing.status == .waiting || existing.status == .blocked)
                && resolved.updatedAt <= existing.updatedAt {
                chosenStatus = existing.status
            } else {
                chosenStatus = resolved.status
            }
        } else if existing.stepCount > resolved.stepCount {
            if existing.status == .unspecified
                && (resolved.status == .waiting || resolved.status == .blocked)
                && resolved.updatedAt >= existing.updatedAt {
                chosenStatus = resolved.status
            } else {
                chosenStatus = existing.status
            }
        } else {
            let pResolved = summaryStatusPriority(resolved.status)
            let pExisting = summaryStatusPriority(existing.status)
            if pResolved > pExisting {
                if (resolved.status == .inProgress || resolved.status == .pending)
                    && existing.updatedAt > resolved.updatedAt.addingTimeInterval(2.0) {
                    chosenStatus = existing.status
                } else {
                    chosenStatus = resolved.status
                }
            } else if pExisting > pResolved {
                if (existing.status == .waiting || existing.status == .blocked
                    || existing.status == .inProgress || existing.status == .pending)
                    && resolved.updatedAt <= existing.updatedAt.addingTimeInterval(2.0) {
                    chosenStatus = existing.status
                } else {
                    chosenStatus = resolved.updatedAt >= existing.updatedAt ? resolved.status : existing.status
                }
            } else {
                chosenStatus = resolved.updatedAt >= existing.updatedAt ? resolved.status : existing.status
            }
        }
        merged.status = chosenStatus

        // 5. Route origin instance to whichever peer owns the active run or higher step count,
        //    preserving `preferredInstanceUuid` when two windows on the same Mac report equal state.
        if !merged.isCloud {
            let resolvedIsMoreActive = summaryStatusPriority(resolved.status) > summaryStatusPriority(existing.status)
                || resolved.stepCount > existing.stepCount
            let existingIsMoreActive = summaryStatusPriority(existing.status) > summaryStatusPriority(resolved.status)
                || existing.stepCount > resolved.stepCount
            if resolvedIsMoreActive, let rUuid = resolved.originInstanceUuid, !rUuid.isEmpty {
                merged.originInstanceUuid = rUuid
                merged.originHostName = resolved.originHostName ?? existing.originHostName
            } else if existingIsMoreActive, let eUuid = existing.originInstanceUuid, !eUuid.isEmpty {
                merged.originInstanceUuid = eUuid
                merged.originHostName = existing.originHostName ?? resolved.originHostName
            } else if let pref = preferredInstanceUuid, !pref.isEmpty, existing.originInstanceUuid == pref {
                merged.originInstanceUuid = existing.originInstanceUuid
                merged.originHostName = existing.originHostName ?? resolved.originHostName
            } else if let pref = preferredInstanceUuid, !pref.isEmpty, resolved.originInstanceUuid == pref {
                merged.originInstanceUuid = resolved.originInstanceUuid
                merged.originHostName = resolved.originHostName ?? existing.originHostName
            } else if let eUuid = existing.originInstanceUuid, !eUuid.isEmpty {
                merged.originInstanceUuid = eUuid
                merged.originHostName = existing.originHostName ?? resolved.originHostName
            } else {
                merged.originInstanceUuid = resolved.originInstanceUuid ?? existing.originInstanceUuid
                merged.originHostName = resolved.originHostName ?? existing.originHostName
            }
        } else {
            merged.originInstanceUuid = resolved.originInstanceUuid ?? existing.originInstanceUuid
            merged.originHostName = "Antigravity"
        }

        // 6. Annotations (`isPinned`, `isArchived`, `permissionPreset`, `lastUserViewTime`, `isUnread`)
        if resolved.hasAuthoritativeAnnotations && !existing.hasAuthoritativeAnnotations {
            merged.isPinned = resolved.isPinned
            merged.isArchived = resolved.isArchived
            merged.permissionPreset = resolved.permissionPreset
        } else if existing.hasAuthoritativeAnnotations && !resolved.hasAuthoritativeAnnotations {
            merged.isPinned = existing.isPinned
            merged.isArchived = existing.isArchived
            merged.permissionPreset = existing.permissionPreset
        } else if resolved.hasAuthoritativeAnnotations && existing.hasAuthoritativeAnnotations {
            let preferResolved = resolved.stepCount >= existing.stepCount && resolved.updatedAt >= existing.updatedAt
            merged.isPinned = preferResolved ? resolved.isPinned : existing.isPinned
            merged.isArchived = preferResolved ? resolved.isArchived : existing.isArchived
            merged.permissionPreset = preferResolved ? resolved.permissionPreset : existing.permissionPreset
        } else {
            merged.isPinned = existing.isPinned || resolved.isPinned
            merged.isArchived = existing.isArchived || resolved.isArchived
            merged.permissionPreset = resolved.permissionPreset ?? existing.permissionPreset
        }
        merged.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || resolved.hasAuthoritativeAnnotations
        let latestViewed = [existing.lastUserViewTime, resolved.lastUserViewTime].compactMap { $0 }.max()
        merged.lastUserViewTime = latestViewed

        if merged.status == .inProgress || merged.status == .pending {
            merged.isUnread = false
        } else if let latestViewed {
            merged.isUnread = merged.updatedAt.timeIntervalSince(latestViewed) > 0.5
                || merged.status == .waiting
                || merged.status == .blocked
        } else {
            merged.isUnread = existing.isUnread || resolved.isUnread
                || merged.status == .waiting
                || merged.status == .blocked
        }

        merged.statusSubtitle = Self.buildLiveStatusSubtitle(
            status: merged.status,
            stepCount: merged.stepCount,
            isUnread: merged.isUnread
        )
        map[existingKey] = merged
    }

    /// Reconciles unread flags per host/cloud bucket when Desktop emits `lastUserViewTime` on viewed
    /// conversations and omits `lastUserViewTime` on newly completed conversations never opened yet.
    internal static func reconcileBatchUnreadStates(
        _ map: inout [String: CascadeSummary],
        now: Date = Date()
    ) {
        var buckets: [String: [String]] = [:]
        for (cid, summary) in map {
            let bucketKey = summary.isCloud ? "__cloud__" : (summary.originInstanceUuid ?? "__local__")
            buckets[bucketKey, default: []].append(cid)
        }
        let maxInferredUnreadAgeSeconds: TimeInterval = 7 * 86_400
        for (_, cids) in buckets {
            let bucketTracksViewTime = cids.contains { map[$0]?.lastUserViewTime != nil }
            guard bucketTracksViewTime else { continue }
            for cid in cids {
                guard var s = map[cid] else { continue }
                guard s.lastUserViewTime == nil,
                      !s.isUnread,
                      !s.isArchived,
                      s.stepCount > 0,
                      s.status != .inProgress,
                      s.status != .pending,
                      s.status != .cancelled,
                      now.timeIntervalSince(s.updatedAt) <= maxInferredUnreadAgeSeconds else {
                    continue
                }
                s.isUnread = true
                s.statusSubtitle = Self.buildLiveStatusSubtitle(
                    status: s.status,
                    stepCount: s.stepCount,
                    isUnread: true
                )
                map[cid] = s
            }
        }
    }

    internal func getWorkspaceInfosOptional(timeoutInterval: TimeInterval?) async throws -> [WorkspaceInfo] {
        do {
            return try await getWorkspaceInfos(timeoutInterval: timeoutInterval)
        } catch let AntigravityRPCError.httpError(statusCode, _) where statusCode == 404 {
            return []
        } catch {
            if channel == .cloudRelay {
                return []
            }
            throw error
        }
    }


    // MARK: - Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) Projects & Summaries

    /// Lists and reads Antigravity Cloud ("Remote Agents") projects via 1-hop Direct OnePlatform
    /// `ListProjects` (`aicode.clients6.google.com`) with fallback to Relay `ListProjects` + `ReadProject`.
    public func fetchCloudProjects(
        candidateInstances: [RelayInstanceInfo] = [],
        timeoutInterval: TimeInterval? = nil,
        allowApiKeyRefresh: Bool = true,
        maxRetries: Int = 3
    ) async -> (projects: [ProjectWorkspace], warmingUp: Bool) {
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported {
            let startTs = Date()
            let callTimeout = min(timeoutInterval ?? 8.0, 8.0)
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "ListProjects",
                    requestBody: Data(),
                    timeoutInterval: callTimeout,
                    maxRetries: maxRetries,
                    allowApiKeyRefresh: allowApiKeyRefresh
                )
                switch res {
                case .ok(let payload):
                    let projects = ProtobufStepCodec.decodeListProjectsResponse(payload)
                    for proj in projects {
                        cachedCloudProjectsById[proj.id] = proj
                    }
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudProjects(directCloud) OK count=\(projects.count) t=\(ms)ms")
                    return (projects, false)
                case .notFound(let detail):
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudProjects(directCloud) failed reason=\(detail) t=\(ms)ms")
                case .unavailable(let reason):
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudProjects(directCloud) failed reason=\(reason) t=\(ms)ms")
                }
            } catch is CancellationError {
                return ([], false)
            } catch {
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudProjects(directCloud) failed err=\(String(error.localizedDescription.prefix(80))) t=\(ms)ms")
            }
        }

        guard shouldFallbackCloudToDesktopRelay() else {
            return (Array(cachedCloudProjectsById.values), false)
        }

        if channel == .cloudRelay && candidateInstances.isEmpty && resolvedInstanceUuid == nil {
            return ([], false)
        }

        let targetUuids: [String?] = {
            if channel == .cloudRelay && !candidateInstances.isEmpty {
                if let pref = preferredCloudInstanceUuid,
                   candidateInstances.contains(where: { $0.uuid == pref }) {
                    let rest = candidateInstances.filter { $0.uuid != pref }.map { Optional($0.uuid) }
                    return [Optional(pref)] + rest
                }
                return candidateInstances.map { Optional($0.uuid) }
            }
            return [nil]
        }()

        var sawWarmingUp = false
        for targetUuid in targetUuids {
            do {
                let listResp = try await callUnaryJSON(
                    method: "ListProjects",
                    body: ["backend": .string("BACKEND_TYPE_REMOTE_AICODE")],
                    instanceUuidOverride: targetUuid,
                    timeoutInterval: timeoutInterval ?? 8.0
                )
                let ids = listResp["projectIds"]?.arrayValue?
                    .compactMap(\.stringValue)
                    .filter { !$0.isEmpty && !AntigravityCloudDetector.isNoProjectSlug($0) } ?? []
                guard !ids.isEmpty else { continue }

                var loadedByIndex: [Int: ProjectWorkspace] = [:]
                let readTimeout = timeoutInterval ?? 8.0
                await withTaskGroup(of: (Int, ProjectWorkspace?).self) { group in
                    for (idx, pid) in ids.enumerated() {
                        group.addTask {
                            guard let readResp = try? await self.callUnaryJSON(
                                method: "ReadProject",
                                body: ["id": .string(pid)],
                                instanceUuidOverride: targetUuid,
                                timeoutInterval: readTimeout
                            ),
                            let projObj = readResp["project"]?.objectValue else {
                                return (idx, nil)
                            }
                            let parsed = Self.decodeCloudProjectObject(
                                projObj,
                                fallbackId: pid,
                                originInstanceUuid: targetUuid
                            )
                            return (idx, parsed?.isNoProject == false ? parsed : nil)
                        }
                    }
                    for await (idx, parsed) in group {
                        if let parsed, !parsed.isNoProject {
                            loadedByIndex[idx] = parsed
                        }
                    }
                }
                var loaded: [ProjectWorkspace] = []
                for idx in ids.indices {
                    if let parsed = loadedByIndex[idx] {
                        cachedCloudProjectsById[parsed.id] = parsed
                        loaded.append(parsed)
                    }
                }
                if !loaded.isEmpty {
                    if let effectiveUuid = targetUuid ?? resolvedInstanceUuid, !effectiveUuid.isEmpty {
                        self.preferredCloudInstanceUuid = effectiveUuid
                    }
                    return (loaded, false)
                }
            } catch let AntigravityRPCError.httpError(_, body) {
                let lower = body.lowercased()
                if lower.contains("failed_precondition") || lower.contains("not enabled") || lower.contains("precondition") {
                    sawWarmingUp = true
                }
            } catch {
                continue
            }
        }
        return ([], sawWarmingUp)
    }

    internal static func decodeCloudProjectObject(
        _ projObj: [String: JSONValue],
        fallbackId: String,
        originInstanceUuid: String?
    ) -> ProjectWorkspace? {
        let pid = nonEmptyString(projObj["id"]?.stringValue) ?? fallbackId
        guard !pid.isEmpty, !AntigravityCloudDetector.isNoProjectSlug(pid) else { return nil }
        let name = nonEmptyString(projObj["name"]?.stringValue) ?? "Antigravity Cloud"
        let resources = projObj["projectResources"]?.objectValue?["resources"]?.arrayValue ?? []
        var repoDisplay: String? = nil
        for resEntry in resources {
            guard let resObj = resEntry.objectValue else { continue }
            let nestedCandidates: [[String: JSONValue]?] = [
                resObj["remoteResource"]?.objectValue,
                resObj["githubRepo"]?.objectValue,
                resObj["githubRepository"]?.objectValue,
                resObj["gitFolder"]?.objectValue
            ]
            if let rr = nestedCandidates.compactMap({ $0 }).first {
                let displayNameCandidates: [String?] = [
                    rr["displayName"]?.stringValue,
                    rr["fullName"]?.stringValue,
                    rr["name"]?.stringValue,
                    rr["uri"]?.stringValue,
                    rr["folderUri"]?.stringValue
                ]
                if let dn = displayNameCandidates.compactMap(nonEmptyString).first {
                    var normalized = dn
                        .replacingOccurrences(of: "https://github.com/", with: "")
                        .replacingOccurrences(of: "http://github.com/", with: "")
                        .replacingOccurrences(of: "cloud://", with: "")
                        .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                    if normalized.hasSuffix(".git") {
                        normalized = String(normalized.dropLast(4))
                    }
                    if !normalized.isEmpty {
                        repoDisplay = normalized
                        break
                    }
                }
            }
        }
        if repoDisplay == nil {
            if let fallbackRepo = nonEmptyString(projObj["repository"]?.stringValue)
                ?? nonEmptyString(projObj["repo"]?.stringValue) {
                repoDisplay = fallbackRepo
                    .replacingOccurrences(of: "https://github.com/", with: "")
                    .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            }
        }
        if (repoDisplay?.isEmpty ?? true) && AntigravityCloudDetector.isNoProjectSlug(name) {
            return nil
        }
        let cloudSlug = repoDisplay ?? name
        let workspaceUri = "cloud://\(cloudSlug)"
        return ProjectWorkspace(
            id: pid,
            name: name,
            pathDisplay: workspaceUri,
            workspaceUri: workspaceUri,
            runtime: .cloud,
            hostName: "Antigravity",
            activeBranch: "main",
            cloudProjectId: pid,
            originInstanceUuid: originInstanceUuid
        )
    }

    /// Queries connected GitHub repositories available to Antigravity Cloud (`ListAvailableResources`)
    /// via 1-hop Direct OnePlatform first, falling back to Mac mini Relay when unavailable.
    public func fetchCloudGitHubRepos() async -> [GitHubRepoItem] {
        if channel == .cloudRelay {
            if !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("ListAvailableResources") {
                let reqBytes = DirectOnePlatformCodec.encodeListAvailableResourcesRequest(resourceType: "github")
                if let res = try? await callDirectOnePlatformUnary(
                    rpcMethod: "ListAvailableResources",
                    requestBody: reqBytes,
                    timeoutInterval: 8.0
                ), case .ok(let payload) = res {
                    return DirectOnePlatformCodec.decodeListAvailableResourcesResponse(payload)
                }
            }
            if !shouldFallbackCloudToDesktopRelay() {
                return []
            }
        }

        guard let resp = try? await callUnaryJSON(
            method: "ListAvailableResources",
            body: [
                "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                "type": .string("github")
            ],
            timeoutInterval: 8.0
        ),
        let resources = resp["resources"]?.arrayValue else {
            return []
        }
        return resources.compactMap { entry -> GitHubRepoItem? in
            guard let obj = entry.objectValue else { return nil }
            guard let fullName = Self.nonEmptyString(obj["displayName"]?.stringValue)
                ?? Self.nonEmptyString(obj["name"]?.stringValue) else {
                return nil
            }
            let branch = Self.nonEmptyString(obj["defaultBranch"]?.stringValue) ?? "main"
            return GitHubRepoItem(
                id: "repo-\(fullName)",
                fullName: fullName,
                visibilityLabel: obj["isPrivate"]?.boolValue == true ? "Private" : "GitHub",
                defaultBranch: branch
            )
        }
    }

    internal enum JetboxSnapshotStatus: Sendable {
        case complete
        case methodUnsupported
        case partialOrFailed
        case skipped
    }

    internal struct JetboxSnapshotOutcome: Sendable {
        let summaries: [CascadeSummary]
        let status: JetboxSnapshotStatus
    }

    internal static func isAuthoritativeLocalSummarySync(
        trajSucceeded: Bool,
        trajIsEmpty: Bool,
        jbOutcome: JetboxSnapshotOutcome
    ) -> Bool {
        switch jbOutcome.status {
        case .complete:
            return !jbOutcome.summaries.isEmpty || (trajSucceeded && trajIsEmpty)
        case .methodUnsupported:
            return trajSucceeded
        case .partialOrFailed, .skipped:
            return false
        }
    }

    internal actor JetboxSnapshotAccumulator {
        private var byId: [String: CascadeSummary] = [:]
        private var finished: Bool = false
        private var recordedError: Error? = nil
        private var lastFrameItemCount: Int = 0
        private var lastFrameAt: Date? = nil
        private var tailSettleDeadline: Date? = nil

        func merge(
            _ items: [CascadeSummary],
            cloudProjectsById: [String: ProjectWorkspace],
            tailSettleWindow: TimeInterval = 0.15
        ) {
            guard !items.isEmpty else { return }
            for item in items {
                AntigravityRPCClient.mergeSummaryEntry(item, into: &byId, cloudProjectsById: cloudProjectsById)
            }
            let now = Date()
            lastFrameItemCount = items.count
            lastFrameAt = now
            if items.count >= 100 {
                tailSettleDeadline = nil
            } else if tailSettleDeadline == nil {
                tailSettleDeadline = now.addingTimeInterval(tailSettleWindow)
            }
        }

        func markFinished(error: Error? = nil) {
            finished = true
            if let error, recordedError == nil {
                recordedError = error
            }
        }

        func status() -> (
            hasEntries: Bool,
            isFinished: Bool,
            error: Error?,
            lastFrameItemCount: Int,
            lastFrameAt: Date?,
            tailSettleDeadline: Date?
        ) {
            (!byId.isEmpty, finished, recordedError, lastFrameItemCount, lastFrameAt, tailSettleDeadline)
        }

        func values() -> [CascadeSummary] {
            Array(byId.values)
        }
    }

    /// Unary Cloud companion query (`GetAllCascadeTrajectories` with `BACKEND_TYPE_REMOTE_AICODE`).
    /// Never silently strips `backend` so local-only trajectories cannot leak into Cloud results.
    internal func getAllCascadeTrajectoriesCloud(
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async -> [CascadeSummary] {
        let candidatePayloads: [[String: JSONValue]] = [
            ["backend": .string("BACKEND_TYPE_REMOTE_AICODE")],
            ["backendType": .string("BACKEND_TYPE_REMOTE_AICODE")]
        ]
        let cloudProjectsSnapshot = self.cachedCloudProjectsById
        let allCloudProjects = Array(cloudProjectsSnapshot.values)
        let effectiveUuid = instanceUuidOverride ?? resolvedInstanceUuid

        for (idx, payload) in candidatePayloads.enumerated() {
            do {
                let res: [String: JSONValue]
                if channel == .cloudRelay {
                    res = try await callCloudRelayUnaryJSON(
                        method: "GetAllCascadeTrajectories",
                        body: payload,
                        instanceUuidOverride: instanceUuidOverride,
                        timeoutInterval: timeoutInterval ?? 8.0,
                        allowStripUnknownFields: false
                    )
                } else {
                    res = try await callUnaryJSON(
                        method: "GetAllCascadeTrajectories",
                        body: payload,
                        instanceUuidOverride: instanceUuidOverride,
                        timeoutInterval: timeoutInterval ?? 4.0,
                        allowStripUnknownFields: false
                    )
                }
                let decoded = Self.decodeJetboxSummariesEvent(
                    res,
                    forceCloud: true,
                    originInstanceUuid: effectiveUuid,
                    originHostName: "Antigravity",
                    cloudProjectsById: cloudProjectsSnapshot,
                    authoritativeAnnotations: true
                ).upserts.map { item -> CascadeSummary in
                    var copy = item
                    if let cp = Self.matchCloudProject(for: copy, cloudProjects: allCloudProjects) {
                        copy.isCloud = true
                        copy.cloudProjectId = cp.cloudProjectId ?? cp.id
                        copy.projectSlug = cp.name
                        copy.workspaceUri = cp.workspaceUri
                        copy.originHostName = "Antigravity"
                    }
                    return copy
                }
                return decoded
            } catch let AntigravityRPCError.httpError(statusCode, body) {
                let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body)
                if idx == 0 && (unknownField?.lowercased() == "backend" || statusCode == 400) {
                    continue
                }
                return []
            } catch {
                return []
            }
        }
        return []
    }

    internal func readJetboxSnapshotOnce(
        requestPayload: [String: JSONValue],
        cloud: Bool,
        instanceUuidOverride: String?,
        originHostName: String?,
        snapshotTimeout: TimeInterval,
        cloudProjectsSnapshot: [String: ProjectWorkspace]
    ) async throws -> JetboxSnapshotOutcome {
        let stream = try subscribeEnvelopeStream(
            method: "JetboxSubscribeToSummaries",
            requestPayload: requestPayload,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: cloud
        )
        let accumulator = JetboxSnapshotAccumulator()
        let readerTask = Task {
            do {
                for try await event in stream {
                    let parsed = Self.decodeJetboxSummariesEvent(
                        event,
                        forceCloud: cloud,
                        originInstanceUuid: instanceUuidOverride,
                        originHostName: originHostName,
                        cloudProjectsById: cloudProjectsSnapshot
                    )
                    if !parsed.upserts.isEmpty {
                        await accumulator.merge(parsed.upserts, cloudProjectsById: cloudProjectsSnapshot)
                    }
                }
                await accumulator.markFinished()
            } catch {
                await accumulator.markFinished(error: error)
            }
        }
        defer { readerTask.cancel() }

        let fullChunkSettle: TimeInterval = 0.80
        let deadline = Date().addingTimeInterval(max(0.5, snapshotTimeout))
        while Date() < deadline {
            let st = await accumulator.status()
            if st.isFinished {
                if let err = st.error {
                    if st.hasEntries {
                        return JetboxSnapshotOutcome(summaries: await accumulator.values(), status: .partialOrFailed)
                    }
                    throw err
                }
                return JetboxSnapshotOutcome(summaries: await accumulator.values(), status: .complete)
            }
            if st.hasEntries {
                let now = Date()
                if let tailDeadline = st.tailSettleDeadline, now >= tailDeadline {
                    return JetboxSnapshotOutcome(summaries: await accumulator.values(), status: .complete)
                }
                if st.tailSettleDeadline == nil,
                   let lastAt = st.lastFrameAt,
                   now.timeIntervalSince(lastAt) >= fullChunkSettle {
                    return JetboxSnapshotOutcome(summaries: await accumulator.values(), status: .complete)
                }
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let finalStatus = await accumulator.status()
        let items = await accumulator.values()
        let settledTail = finalStatus.hasEntries && finalStatus.lastFrameItemCount < 100
        return JetboxSnapshotOutcome(
            summaries: items,
            status: settledTail ? .complete : .partialOrFailed
        )
    }

    internal func fetchJetboxSummariesSnapshotOutcome(
        cloud: Bool,
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil,
        snapshotTimeout: TimeInterval = 4.0
    ) async -> JetboxSnapshotOutcome {
        let cloudProjectsSnapshot = self.cachedCloudProjectsById
        let primaryPayload: [String: JSONValue] = cloud
            ? ["backend": .string("BACKEND_TYPE_REMOTE_AICODE")]
            : [:]
        do {
            let primary = try await readJetboxSnapshotOnce(
                requestPayload: primaryPayload,
                cloud: cloud,
                instanceUuidOverride: instanceUuidOverride,
                originHostName: originHostName,
                snapshotTimeout: snapshotTimeout,
                cloudProjectsSnapshot: cloudProjectsSnapshot
            )
            return primary
        } catch let AntigravityRPCError.httpError(_, body)
            where cloud && ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body)?.lowercased() == "backend" {
            if let fallback = try? await readJetboxSnapshotOnce(
                requestPayload: ["backendType": .string("BACKEND_TYPE_REMOTE_AICODE")],
                cloud: true,
                instanceUuidOverride: instanceUuidOverride,
                originHostName: originHostName,
                snapshotTimeout: snapshotTimeout,
                cloudProjectsSnapshot: cloudProjectsSnapshot
            ) {
                return fallback
            }
            return JetboxSnapshotOutcome(summaries: [], status: .partialOrFailed)
        } catch let AntigravityRPCError.httpError(code, body) {
            let isUnsupported = ([404, 405, 415, 501].contains(code)
                || ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: code, body: body))
                && !ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: code, body: body)
            return JetboxSnapshotOutcome(
                summaries: [],
                status: isUnsupported ? .methodUnsupported : .partialOrFailed
            )
        } catch {
            return JetboxSnapshotOutcome(summaries: [], status: .partialOrFailed)
        }
    }

    /// Reads the initial snapshot frame(s) emitted by `JetboxSubscribeToSummaries` (either local or `BACKEND_TYPE_REMOTE_AICODE` Cloud),
    /// skipping empty initial ack frames and retrying `backendType` if the server rejects `"backend"`, then closes the temporary stream.
    public func fetchJetboxSummariesSnapshot(
        cloud: Bool,
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil,
        snapshotTimeout: TimeInterval = 4.0
    ) async -> [CascadeSummary] {
        await fetchJetboxSummariesSnapshotOutcome(
            cloud: cloud,
            instanceUuidOverride: instanceUuidOverride,
            originHostName: originHostName,
            snapshotTimeout: snapshotTimeout
        ).summaries
    }

    /// Decodes a `JetboxSubscribeToSummariesResponse` (`updates` map + `deletes` array, `trajectorySummaries` map, or mock `summaries` array).
    public static func decodeJetboxSummariesEvent(
        _ event: [String: JSONValue],
        forceCloud: Bool = false,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil,
        cloudProjectsById: [String: ProjectWorkspace] = [:],
        authoritativeAnnotations: Bool = false
    ) -> (upserts: [CascadeSummary], deletes: [String]) {
        let now = Date()
        var upserts: [CascadeSummary] = []
        let deletes = event["deletes"]?.arrayValue?.compactMap(\.stringValue) ?? []
        let allCloudProjects = Array(cloudProjectsById.values)

        func finalizeDecodedSummary(_ rawSummary: CascadeSummary) -> CascadeSummary? {
            var summary = rawSummary
            if forceCloud {
                // Ignore local `file://` workspaces echoed by older/mock servers that do not filter by `backend`,
                // while keeping Cloud `No Project` sessions (`summary.workspaceUri.isEmpty`).
                if !summary.workspaceUri.isEmpty
                    && !AntigravityCloudDetector.isPlaygroundScratchURI(summary.workspaceUri)
                    && !summary.isCloud
                    && (summary.cloudProjectId ?? "").isEmpty {
                    return nil
                }
                summary.isCloud = true
                summary.originHostName = "Antigravity"
            } else if !summary.isCloud {
                summary.originHostName = originHostName
            }
            summary.originInstanceUuid = originInstanceUuid
            if let cp = Self.matchCloudProject(for: summary, cloudProjects: allCloudProjects) {
                summary.isCloud = true
                summary.cloudProjectId = cp.cloudProjectId ?? cp.id
                summary.projectSlug = cp.name
                summary.workspaceUri = cp.workspaceUri
                summary.originHostName = "Antigravity"
            }
            return summary
        }

        if let updatesMap = event["updates"]?.objectValue ?? event["trajectorySummaries"]?.objectValue {
            for (cid, val) in updatesMap {
                if let obj = val.objectValue,
                   obj["killed"]?.boolValue == true,
                   (obj["status"]?.stringValue ?? "").contains("UNSPECIFIED") {
                    continue
                }
                if let decoded = Self.decodeTrajectorySummaryEntry(
                    cascadeId: cid,
                    value: val,
                    now: now,
                    forceCloud: forceCloud,
                    authoritativeAnnotations: authoritativeAnnotations
                ), let finalized = finalizeDecodedSummary(decoded) {
                    upserts.append(finalized)
                }
            }
        } else if let summariesArr = event["summaries"]?.arrayValue ?? event["trajectories"]?.arrayValue {
            for val in summariesArr {
                guard let cid = val.objectValue?["cascadeId"]?.stringValue else { continue }
                if let decoded = Self.decodeTrajectorySummaryEntry(
                    cascadeId: cid,
                    value: val,
                    now: now,
                    forceCloud: forceCloud,
                    authoritativeAnnotations: authoritativeAnnotations
                ), let finalized = finalizeDecodedSummary(decoded) {
                    upserts.append(finalized)
                }
            }
        }
        return (upserts, deletes)
    }

    internal static func extractUnknownProtoFieldName(from message: String) -> String? {
        guard let markerRange = message.range(of: "unknown field \"") else { return nil }
        let rest = message[markerRange.upperBound...]
        guard let endQuote = rest.firstIndex(of: "\"") else { return nil }
        return String(rest[..<endQuote])
    }

}
