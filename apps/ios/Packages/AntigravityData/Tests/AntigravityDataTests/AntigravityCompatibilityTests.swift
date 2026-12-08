import XCTest
@testable import AntigravityData

final class AntigravityCompatibilityTests: XCTestCase {

    // MARK: - Protobuf Test Encoders

    private func encodeVarintField(_ fieldNumber: Int, value: UInt64) -> Data {
        var out = Data()
        let tag = UInt64((fieldNumber << 3) | 0)
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(tag))
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(value))
        return out
    }

    private func encodeLengthField(_ fieldNumber: Int, payload: Data) -> Data {
        var out = Data()
        let tag = UInt64((fieldNumber << 3) | 2)
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(tag))
        out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
        out.append(payload)
        return out
    }

    private func encodeStringField(_ fieldNumber: Int, string: String) -> Data {
        encodeLengthField(fieldNumber, payload: Data(string.utf8))
    }

    private func makeMockSession(
        handler: @escaping @Sendable (URLRequest) throws -> (HTTPURLResponse, Data)
    ) -> URLSession {
        CompatMockURLProtocol.storage.setHandler(handler)
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [CompatMockURLProtocol.self]
        return URLSession(configuration: config)
    }

    override func tearDown() {
        CompatMockURLProtocol.storage.setHandler(nil)
        super.tearDown()
    }

    // MARK: - 1. SemVer, Header Parsing & HostCapabilityProfile

    func testSemVerParsingComparisonAndVersionResetInvalidatesNegativeCache() {
        let v231 = AntigravitySemVer.parse("v2.31.4")
        let v232 = AntigravitySemVer.parse("2.32.0")
        let v233Beta = AntigravitySemVer.parse("v2.33.0-beta.1")
        let v233 = AntigravitySemVer.parse("v2.33.0")
        let v300 = AntigravitySemVer.parse("3.0.0")

        XCTAssertNotNil(v231)
        XCTAssertNotNil(v232)
        XCTAssertNotNil(v233Beta)
        XCTAssertNotNil(v233)
        XCTAssertNotNil(v300)
        XCTAssertNil(AntigravitySemVer.parse(""))
        XCTAssertNil(AntigravitySemVer.parse("unknown"))

        XCTAssertTrue(v231! < v232!)
        XCTAssertTrue(v232! < v233Beta!)
        XCTAssertTrue(v233Beta! < v233!)
        XCTAssertTrue(v233! < v300!)

        var profile = HostCapabilityProfile(hostKey: "host-a", reportedVersion: "v2.31.0")
        profile.recordMethodUnsupported("GitCommit")
        XCTAssertEqual(profile.supportState(for: .gitVcs), .unsupported)
        XCTAssertTrue(profile.isMethodKnownUnsupported("GitCommit"))
        XCTAssertTrue(profile.userFacingUnsupportedMessage(for: .gitVcs).contains("v2.31.0"))

        // Bridge polyfill overrides negative cache cleanly
        profile.recordBridgeCapabilities(["GitCommit", "GetTurnDiff"])
        XCTAssertTrue(profile.isCompanionBridge)
        XCTAssertFalse(profile.isMethodKnownUnsupported("GitCommit"))
        XCTAssertEqual(profile.supportState(for: .gitVcs), .supported)

        // Upgrading Desktop version clears stale negative cache entries
        profile.recordMethodUnsupported("SendSideQuestion")
        XCTAssertTrue(profile.isMethodKnownUnsupported("SendSideQuestion"))
        profile.updateReportedVersion("v2.33.0")
        XCTAssertFalse(profile.isMethodKnownUnsupported("SendSideQuestion"))
        XCTAssertEqual(profile.supportState(for: .sideQuestion), .unknown)
    }

    // MARK: - 2. Recursive Field Stripping, Rich Attachment Folding & Enum Downgrade

    func testRecursiveFieldStripFoldsRichAttachmentsAndDowngradesEnums() {
        let payload: [String: JSONValue] = [
            "cascadeId": .string("cas-compat"),
            "items": .array([
                .object(["text": .string("Inspect this")]),
                .object([
                    "item": .object([
                        "codeQuote": .object([
                            "label": .string("ratelimit.go:L22-L26"),
                            "snippet": .string("const ttl = cfg.BucketTTL")
                        ])
                    ])
                ])
            ]),
            "cascadeConfig": .object([
                "plannerConfig": .object([
                    "thinkingEffort": .string("XHIGH"),
                    "permissionPreset": .string("PERMISSION_PRESET_DEFAULT")
                ])
            ])
        ]

        // 1. Strip nested `codeQuote` -> folds into readable plain text item instead of dropping context
        let (afterQuoteStrip, removedQuote) = ProtocolCompatibilityEngine.recursivelyRemoveField("codeQuote", from: payload)
        XCTAssertTrue(removedQuote)
        let foldedText = afterQuoteStrip["items"]?.arrayValue?[1].objectValue?["text"]?.stringValue ?? ""
        XCTAssertTrue(foldedText.contains("ratelimit.go:L22-L26"))
        XCTAssertTrue(foldedText.contains("cfg.BucketTTL"))

        // 1b. JSON-wrapped Connect-RPC error bodies with escaped quotes (`\"...\"`)
        XCTAssertEqual(
            ProtocolCompatibilityEngine.extractUnknownProtoFieldName(
                from: "{\"code\":\"invalid_argument\",\"message\":\"unknown field \\\"permissionPreset\\\"\"}"
            ),
            "permissionPreset"
        )
        XCTAssertEqual(
            ProtocolCompatibilityEngine.extractInvalidEnumValue(
                from: "{\"code\":\"invalid_argument\",\"message\":\"invalid value for enum type ThinkingEffort: \\\"XHIGH\\\"\"}"
            ),
            "XHIGH"
        )

        // 2. Enum extraction & downgrade (`XHIGH` -> `HIGH`)
        let invalidEnum = ProtocolCompatibilityEngine.extractInvalidEnumValue(
            from: "invalid_argument: invalid value for enum type exa.cortex_pb.ThinkingEffort: \"XHIGH\""
        )
        XCTAssertEqual(invalidEnum, "XHIGH")
        let replacement = ProtocolCompatibilityEngine.downgradedEnumReplacement(for: "XHIGH")
        XCTAssertEqual(replacement, "HIGH")

        let (downgraded, didReplace) = ProtocolCompatibilityEngine.recursivelyReplaceEnumValue(
            "XHIGH",
            with: "HIGH",
            in: afterQuoteStrip
        )
        XCTAssertTrue(didReplace)
        let effort = downgraded["cascadeConfig"]?.objectValue?["plannerConfig"]?.objectValue?["thinkingEffort"]?.stringValue
        XCTAssertEqual(effort, "HIGH")
    }

    // MARK: - 3. Direction 1: Direct LAN Self-Healing Retry, Negative Cache & Bridge Header Discovery

    func testDirectLANSelfHealsNestedUnknownFieldsAndEnumsAndCachesDowngrades() async throws {
        let counter = CompatRequestCounter()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            let bodyObj = (try? JSONDecoder().decode([String: JSONValue].self, from: bodyData)) ?? [:]
            counter.record(path: path)

            if path.hasSuffix("/SendUserCascadeMessage") {
                let planner = bodyObj["cascadeConfig"]?.objectValue?["plannerConfig"]?.objectValue
                if planner?["permissionPreset"] != nil {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("{\"code\":\"invalid_argument\",\"message\":\"unknown field \\\"permissionPreset\\\"\"}".utf8))
                }
                if planner?["thinkingEffort"]?.stringValue == "XHIGH" {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("{\"code\":\"invalid_argument\",\"message\":\"invalid value for enum type ThinkingEffort: \\\"XHIGH\\\"\"}".utf8))
                }
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: [
                        "X-Antigravity-Desktop-Version": "v2.31.2",
                        "X-Antigravity-Bridge-Capabilities": "GetTurnDiff,GitCommit"
                    ]
                )!
                return (resp, Data("{\"ok\":true}".utf8))
            }

            if path.hasSuffix("/SendSideQuestion") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"unknown method SendSideQuestion\"}".utf8))
            }

            if path.hasSuffix("/RevertToCascadeStep") {
                // Transient 503 must NOT poison negative capability cache
                let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data("{\"code\":\"unavailable\",\"message\":\"Desktop temporarily offline\"}".utf8))
            }

            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "direct-old-mac",
            hostname: "Old MacBook",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18787")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        // First call heals unknown `permissionPreset` AND invalid enum `XHIGH` -> `HIGH` in 3 wire attempts
        try await client.sendUserCascadeMessage(
            cascadeId: "cas-1",
            message: "Hello older PC",
            modelId: "MODEL_PLACEHOLDER_M37",
            effort: .extra,
            mode: .planning
        )
        XCTAssertEqual(counter.count(forSuffix: "/SendUserCascadeMessage"), 3)

        // Second call reuses learned downgrades -> succeeds on the VERY FIRST attempt (+1 total = 4)
        try await client.sendUserCascadeMessage(
            cascadeId: "cas-1",
            message: "Second turn",
            modelId: "MODEL_PLACEHOLDER_M37",
            effort: .extra,
            mode: .planning
        )
        XCTAssertEqual(counter.count(forSuffix: "/SendUserCascadeMessage"), 4)

        let profile = await client.capabilityProfile()
        XCTAssertEqual(profile.reportedVersion, "v2.31.2")
        XCTAssertTrue(profile.isCompanionBridge)
        XCTAssertTrue(profile.bridgeSupportedMethods.contains("GitCommit"))
        XCTAssertEqual(profile.supportState(for: .gitVcs), .supported)

        // 404 method is negatively cached -> second call short-circuits with ZERO additional HTTP traffic
        do {
            _ = try await client.sendSideQuestion(cascadeId: "cas-1", question: "test", threadId: "t1")
            XCTFail("Expected 404 unimplemented")
        } catch {
            XCTAssertTrue(ProtocolCompatibilityEngine.isMethodUnimplementedError(error))
        }
        XCTAssertEqual(counter.count(forSuffix: "/SendSideQuestion"), 1)

        do {
            _ = try await client.sendSideQuestion(cascadeId: "cas-1", question: "test 2", threadId: "t1")
            XCTFail("Expected cached 501 unimplemented")
        } catch {
            XCTAssertTrue(ProtocolCompatibilityEngine.isMethodUnimplementedError(error))
        }
        XCTAssertEqual(counter.count(forSuffix: "/SendSideQuestion"), 1, "Cached unsupported RPC must not hit network again")

        // 503 offline error must NOT be cached as unsupported
        do {
            try await client.revertConversationToStep(cascadeId: "cas-1", stepIndex: 1)
            XCTFail("Expected 503")
        } catch {}
        let updatedProfile = await client.capabilityProfile()
        XCTAssertFalse(updatedProfile.isMethodKnownUnsupported("RevertToCascadeStep"))
    }

    func testDirectLANPinAndDeleteFallbackToUpstreamAnnotationMethods() async throws {
        let counter = CompatRequestCounter()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            counter.record(path: path)
            if path.hasSuffix("/PinCascade") || path.hasSuffix("/DeleteCascade") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"method not found\"}".utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "direct-native-ls",
            hostname: "Native Desktop",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18788")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        try await client.pinCascade(cascadeId: "cas-pin", isPinned: true)
        try await client.deleteCascade(cascadeId: "cas-del")

        XCTAssertEqual(counter.count(forSuffix: "/UpdateConversationAnnotations"), 1)
        XCTAssertEqual(counter.count(forSuffix: "/DeleteCascadeTrajectory"), 1)
    }

    // MARK: - 4. Honest Write-Operation Rollback on Live Older PC (Zero Fake Success)

    @MainActor
    func testLiveWriteOperationsRollBackAndShowHonestNoticeOn404Unimplemented() async throws {
        let session = makeMockSession { req in
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"unknown method\"}".utf8))
        }
        let host = RemoteHostInstance(
            instanceId: "old-desktop-uuid",
            hostname: "Legacy Mac",
            version: "v2.31.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18789")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = host
        store.rpcClient = client
        store.activeTurnDiffs = [
            FilePatchDiff(turnNumber: 1, filePath: "main.go", additions: 3, deletions: 1, isStaged: false, lines: [])
        ]
        store.gitCommitDraft.message = "feat: real commit"

        // 1. Git Commit must return nil and MUST NOT wipe activeTurnDiffs or fabricate a commitSha
        let commitResult = await store.commitDiffChanges()
        XCTAssertNil(commitResult)
        XCTAssertEqual(store.activeTurnDiffs.count, 1)
        XCTAssertEqual(store.gitCommitDraft.message, "feat: real commit")
        XCTAssertFalse(store.isCapabilitySupportedOnActiveHost(.gitVcs))
        XCTAssertNotNil(store.compatibilityNoticeText)

        // 2. Stage & Discard must roll back cleanly
        store.toggleStageDiffFile(at: 0)
        try await Task.sleep(nanoseconds: 120_000_000)
        XCTAssertFalse(store.activeTurnDiffs[0].isStaged)

        store.discardDiffFile(at: 0)
        try await Task.sleep(nanoseconds: 120_000_000)
        XCTAssertEqual(store.activeTurnDiffs.count, 1)

        // 3. Revert to Step must restore original steps
        let originalSteps = store.activeSteps
        store.revertConversationToStep(0)
        try await Task.sleep(nanoseconds: 120_000_000)
        XCTAssertEqual(store.activeSteps.count, originalSteps.count)

        // 4. /btw Side Question must report honest warning instead of fake local analysis
        store.sendSideQuestion("What does Allow do?")
        try await Task.sleep(nanoseconds: 150_000_000)
        let latestReply = store.sideQuestionThread.latestAssistantAnswer ?? ""
        XCTAssertTrue(latestReply.contains("⚠️"))
        XCTAssertFalse(latestReply.contains("Read-only side analysis"))
    }

    // MARK: - 5. Direction 2: Forward Compatibility (Newer PC -> Older Mobile)

    func testUnknownFutureJSONAndProtobufStepsStayVisibleWithFallbackSummary() throws {
        // 1. Unknown JSON step type
        let futureJSON: JSONValue = .object([
            "stepIndex": .int(12),
            "type": .string("CORTEX_STEP_TYPE_FUTURE_CANVAS_RENDER"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "futureCanvasRender": .object([
                "title": .string("Interactive Architecture Map"),
                "summary": .string("Rendered 14 microservices")
            ])
        ])
        let jsonStep = try XCTUnwrap(
            AntigravityRPCClient.decodeJSONStep(futureJSON, cascadeId: "cas-fwd", fallbackIndex: 12)
        )
        XCTAssertEqual(jsonStep.type, .unspecified)
        XCTAssertEqual(jsonStep.rawTypeName, "CORTEX_STEP_TYPE_FUTURE_CANVAS_RENDER")
        XCTAssertEqual(jsonStep.fallbackSummary, "Interactive Architecture Map")
        XCTAssertTrue(jsonStep.isUnrecognizedForwardStep)
        XCTAssertTrue(jsonStep.hasRenderableChatContent)

        // 2. Unknown Binary Protobuf step type (rawType 199 + unknown submessage at field 199)
        var futureSubmsg = Data()
        futureSubmsg.append(encodeStringField(1, string: "Quantum Debugger Snapshot"))
        var stepBytes = Data()
        stepBytes.append(encodeVarintField(1, value: 199)) // Unknown CortexStepType 199
        stepBytes.append(encodeVarintField(4, value: 3))   // DONE
        stepBytes.append(encodeLengthField(199, payload: futureSubmsg))

        let responseBytes = encodeLengthField(1, payload: stepBytes)
        let protoSteps = ProtobufStepCodec.decodeStepsResponse(responseBytes, cascadeId: "cas-fwd", startingIndex: 5)
        XCTAssertEqual(protoSteps.count, 1)
        XCTAssertEqual(protoSteps[0].type, .unspecified)
        XCTAssertEqual(protoSteps[0].rawTypeName, "STEP_TYPE_199")
        XCTAssertEqual(protoSteps[0].fallbackSummary, "Quantum Debugger Snapshot")
        XCTAssertTrue(protoSteps[0].isUnrecognizedForwardStep)
        XCTAssertTrue(protoSteps[0].hasRenderableChatContent)

        // 3. Unknown JSON step with 2-level nested payload still extracts readable summary
        let deepNestedJSON: JSONValue = .object([
            "stepIndex": .int(13),
            "type": .string("CORTEX_STEP_TYPE_FUTURE_DEEP_TOOL"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "futureDeepTool": .object([
                "enabled": .bool(true),
                "details": .object([
                    "message": .string("Deep nested payload rendered")
                ])
            ])
        ])
        let deepStep = try XCTUnwrap(
            AntigravityRPCClient.decodeJSONStep(deepNestedJSON, cascadeId: "cas-fwd", fallbackIndex: 13)
        )
        XCTAssertEqual(deepStep.type, .unspecified)
        XCTAssertTrue(deepStep.isUnrecognizedForwardStep)
        XCTAssertEqual(deepStep.fallbackSummary, "Deep nested payload rendered")
    }

    @MainActor
    func testErrorMessageStepDecodesNestedJsonProtobufLegacyCacheAndReconcilesStreaming() throws {
        // 1. Upstream JSON CORTEX_STEP_TYPE_ERROR_MESSAGE with nested errorMessage.error and status DONE
        let nestedErrJSON: JSONValue = .object([
            "stepIndex": .int(1),
            "type": .string("CORTEX_STEP_TYPE_ERROR_MESSAGE"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "errorMessage": .object([
                "shouldShowModel": .bool(true),
                "error": .object([
                    "userErrorMessage": .string("Model quota reached for Gemini 4 Neon."),
                    "shortError": .string("RESOURCE_EXHAUSTED"),
                    "fullError": .string("rpc error: code = ResourceExhausted desc = quota exhausted"),
                    "httpStatusCode": .int(429)
                ])
            ])
        ])
        let errStep = try XCTUnwrap(
            AntigravityRPCClient.decodeJSONStep(nestedErrJSON, cascadeId: "cas-err", fallbackIndex: 1)
        )
        XCTAssertEqual(errStep.type, .errorMessage)
        XCTAssertEqual(errStep.status, .error)
        XCTAssertTrue(errStep.isErrorMessageStep)
        XCTAssertFalse(errStep.isUnrecognizedForwardStep)
        XCTAssertTrue(errStep.hasRenderableChatContent)
        XCTAssertEqual(errStep.errorMessage?.message, "Model quota reached for Gemini 4 Neon.")
        XCTAssertEqual(errStep.errorMessage?.detail, "rpc error: code = ResourceExhausted desc = quota exhausted")
        XCTAssertEqual(errStep.errorMessage?.errorCode, "HTTP 429")

        // 2. Empty errorMessage payload still decodes as .errorMessage + .error (never UnknownStepFallbackCard)
        let emptyErrJSON: JSONValue = .object([
            "stepIndex": .int(2),
            "type": .string("CORTEX_STEP_TYPE_ERROR_MESSAGE"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "errorMessage": .object([:])
        ])
        let emptyErrStep = try XCTUnwrap(
            AntigravityRPCClient.decodeJSONStep(emptyErrJSON, cascadeId: "cas-err", fallbackIndex: 2)
        )
        XCTAssertEqual(emptyErrStep.type, .errorMessage)
        XCTAssertEqual(emptyErrStep.status, .error)
        XCTAssertTrue(emptyErrStep.isErrorMessageStep)
        XCTAssertFalse(emptyErrStep.isUnrecognizedForwardStep)
        XCTAssertTrue(emptyErrStep.hasRenderableChatContent)
        XCTAssertNotNil(emptyErrStep.errorMessage)

        // 3. Legacy offline-cached step from older build (type = .unspecified, rawTypeName = CORTEX_STEP_TYPE_ERROR_MESSAGE)
        let legacyCached = CascadeStep(
            cascadeId: "cas-err",
            stepIndex: 3,
            type: .unspecified,
            status: .done,
            rawTypeName: "CORTEX_STEP_TYPE_ERROR_MESSAGE"
        )
        XCTAssertTrue(legacyCached.isErrorMessageStep)
        XCTAssertFalse(legacyCached.isUnrecognizedForwardStep)
        XCTAssertTrue(legacyCached.hasRenderableChatContent)

        // 4. Binary Protobuf field 24 (CortexStepErrorMessage) with nested CortexErrorDetails submessage at field 1
        var innerDetails = Data()
        innerDetails.append(encodeStringField(1, string: "Upstream model timed out"))
        innerDetails.append(encodeStringField(2, string: "DEADLINE_EXCEEDED after 60s"))
        let errSubmsg = encodeLengthField(1, payload: innerDetails)
        var protoStepBytes = Data()
        protoStepBytes.append(encodeVarintField(1, value: 17)) // CORTEX_STEP_TYPE_ERROR_MESSAGE
        protoStepBytes.append(encodeVarintField(4, value: 3))  // DONE
        protoStepBytes.append(encodeLengthField(24, payload: errSubmsg))
        let decodedProto = ProtobufStepCodec.decodeStepsResponse(
            encodeLengthField(1, payload: protoStepBytes),
            cascadeId: "cas-err",
            startingIndex: 4
        )
        XCTAssertEqual(decodedProto.count, 1)
        XCTAssertEqual(decodedProto[0].type, .errorMessage)
        XCTAssertEqual(decodedProto[0].status, .error)
        XCTAssertTrue(decodedProto[0].isErrorMessageStep)
        XCTAssertEqual(decodedProto[0].errorMessage?.message, "Upstream model timed out")
        XCTAssertEqual(decodedProto[0].errorMessage?.detail, "DEADLINE_EXCEEDED after 60s")

        // 4b. Deeply nested Protobuf CortexStepErrorMessage (nested submessage / field > 12) keeps concise
        //     primary message and preserves FULL untruncated diagnostic details without " · " joining or 240-char slicing
        let longHeadersTail = "HTTP 400 Bad Request\nSherlog:\nTraceID: 0x0000000000000001\nHeaders: {\"Alt-Svc\":[\"h3=\\\":443\\\"; ma=2592000\"],\"X-Request-Id\":\"req-demo-0001\",\"Content-Type\":\"application/json\"}"
        var deepErrorLeaf = Data()
        deepErrorLeaf.append(encodeStringField(1, string: "Agent execution terminated due to error."))
        deepErrorLeaf.append(encodeStringField(14, string: "FAILED_PRECONDITION (code 400): User location is not supported for the API use."))
        deepErrorLeaf.append(encodeStringField(15, string: longHeadersTail))
        let wrappedErrSubmsg = encodeLengthField(1, payload: encodeLengthField(2, payload: deepErrorLeaf))
        var deepProtoStepBytes = Data()
        deepProtoStepBytes.append(encodeVarintField(1, value: 17))
        deepProtoStepBytes.append(encodeVarintField(4, value: 3))
        deepProtoStepBytes.append(encodeLengthField(24, payload: wrappedErrSubmsg))
        let deepDecoded = ProtobufStepCodec.decodeStepsResponse(
            encodeLengthField(1, payload: deepProtoStepBytes),
            cascadeId: "a1b2c3d4-0001-4000-8000-000000000001",
            startingIndex: 9
        )
        XCTAssertEqual(deepDecoded.count, 1)
        XCTAssertEqual(deepDecoded[0].errorMessage?.message, "Agent execution terminated due to error.")
        let deepDetail = try XCTUnwrap(deepDecoded[0].errorMessage?.detail)
        XCTAssertTrue(deepDetail.contains("FAILED_PRECONDITION (code 400): User location is not supported for the API use."))
        XCTAssertTrue(deepDetail.contains("\"Content-Type\":\"application/json\""), "Full diagnostic tail must not be truncated at 240 chars")

        let deepPresentation = deepDecoded[0].resolveErrorPresentation()
        XCTAssertEqual(deepPresentation.headline, "Agent execution terminated due to error.")
        XCTAssertEqual(deepPresentation.shortReason, "User location is not supported for the API use.")
        XCTAssertEqual(deepPresentation.errorCode, "HTTP 400")
        XCTAssertEqual(deepPresentation.errorId, "a1b2c3d4-0001-4000-8000-000000000001-9")
        XCTAssertTrue(deepPresentation.hasExpandableContent)

        // 4c. Legacy disk-cached step flattened with " · " still resolves into compact headline + shortReason + detail
        let legacyFlattenedStep = CascadeStep(
            cascadeId: "a1b2c3d4-0001-4000-8000-000000000001",
            stepIndex: 10,
            type: .errorMessage,
            status: .error,
            errorMessage: ErrorMessagePayload(
                message: "Agent execution terminated due to error. · FAILED_PRECONDITION (code 400): User location is not supported for the API use. · HTTP 400 Bad Request\nSherlog:\nTraceID: 0x0000000000000001\nHeaders: {\"Alt-Svc\":[\"h3=\\\":443\\\"]}"
            )
        )
        let legacyPresentation = legacyFlattenedStep.resolveErrorPresentation()
        XCTAssertEqual(legacyPresentation.headline, "Agent execution terminated due to error.")
        XCTAssertEqual(legacyPresentation.shortReason, "User location is not supported for the API use.")
        XCTAssertEqual(legacyPresentation.errorCode, "HTTP 400")
        XCTAssertTrue(legacyPresentation.detail?.contains("Sherlog:") == true)
        XCTAssertTrue(legacyPresentation.detail?.contains("TraceID: 0x0000000000000001") == true)

        // 5. Summary streaming reconciliation terminates cleanly to .error when last step is ERROR_MESSAGE
        let userStep = CascadeStep(cascadeId: "cas-err", stepIndex: 0, type: .userInput, status: .done, userInput: "hi")
        let reconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .inProgress,
            remoteSteps: [userStep, errStep],
            withinOptimisticSendWindow: true
        )
        XCTAssertEqual(reconciled.status, .error)
        XCTAssertFalse(reconciled.stillActive)
    }

    func testUnknownProtobufRequestedInteractionGuardsUnsafeApproveAndRepairsViaJSON() async throws {
        // Binary step with unknown RequestedInteraction field 99
        var unknownSpec = Data()
        unknownSpec.append(encodeStringField(1, string: "Deploy cluster prod-us-east1"))
        let reqInteractionBytes = encodeLengthField(99, payload: unknownSpec)

        var stepBytes = Data()
        stepBytes.append(encodeVarintField(1, value: 82)) // NOTIFY_USER
        stepBytes.append(encodeVarintField(4, value: 9))  // WAITING
        stepBytes.append(encodeLengthField(56, payload: reqInteractionBytes))
        let protoRespBytes = encodeLengthField(1, payload: stepBytes)

        // 1. Pure Protobuf decode flags `isUnrecognizedWireMember = true` and refuses unsafe payload fabrication
        let decodedDirect = ProtobufStepCodec.decodeStepsResponse(protoRespBytes, cascadeId: "cas-proto-fwd", startingIndex: 604)
        XCTAssertEqual(decodedDirect.count, 1)
        let req = try XCTUnwrap(decodedDirect[0].requestedInteraction)
        XCTAssertTrue(req.isUnrecognizedWireMember)
        XCTAssertEqual(req.rawWireFieldNumber, 99)
        XCTAssertNil(req.rawMemberKey)
        XCTAssertEqual(req.rawSummary, "Deploy cluster prod-us-east1")
        XCTAssertNil(InteractionBuilder.buildPayload(step: decodedDirect[0], decision: .allowOnce))
        XCTAssertFalse(InteractionBuilder.canSafeAutoAccept(step: decodedDirect[0], allowedWorkspaceRoots: ["/"]))

        // 2. When fetched through AntigravityRPCClient, targeted JSON repair recovers exact `rawMemberKey`
        let session = makeMockSession { req in
            let contentType = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if contentType.contains("application/proto") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, protoRespBytes)
            }
            // Targeted JSON repair response for stepOffset 0 (startingIndex default 0 in fetchTrajectoryStepsProtobuf)
            let repairedJSON = """
            {
              "steps": [
                {
                  "stepIndex": 0,
                  "type": "CORTEX_STEP_TYPE_NOTIFY_USER",
                  "status": "CORTEX_STEP_STATUS_WAITING",
                  "requestedInteraction": {
                    "futureClusterDeploy": {
                      "summary": "Deploy cluster prod-us-east1"
                    }
                  }
                }
              ]
            }
            """
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data(repairedJSON.utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "new-desktop-proto",
            hostname: "Future Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18790")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)
        let fetched = try await client.fetchTrajectoryStepsProtobuf(
            cascadeId: "cas-proto-fwd",
            startIndex: 0,
            endIndex: 605
        )
        XCTAssertEqual(fetched.count, 1)
        let repairedReq = try XCTUnwrap(fetched[0].requestedInteraction)
        XCTAssertFalse(repairedReq.isUnrecognizedWireMember)
        XCTAssertEqual(repairedReq.rawMemberKey, "futureClusterDeploy")

        let safePayload = try XCTUnwrap(InteractionBuilder.buildPayload(step: fetched[0], decision: .allowOnce))
        XCTAssertEqual(safePayload.rawMemberKey, "futureClusterDeploy")
    }

    func testProtobufCodeActionDeepUriDiffDecodingRepairsViaJSONAndCollapsesIntoEvidenceGroup() async throws {
        // 1. Deeply nested CortexStepCodeAction (`actionSpec -> editFile -> path -> absoluteUri`) + unified diff
        let pathMsg = encodeStringField(1, string: "file:///Users/dev/workspace/PocketAntigravity/apps/ios/App/Router.swift")
        let editFileMsg = encodeLengthField(1, payload: pathMsg)
        let actionSpecMsg = encodeLengthField(3, payload: editFileMsg)
        let diffStr = "@@ -10,2 +10,3 @@ func route()\n-    let old = 1\n+    let next = 2\n+    log(next)"
        let actionResultMsg = encodeLengthField(1, payload: encodeLengthField(2, payload: encodeStringField(1, string: diffStr)))
        var codeActionMsg = Data()
        codeActionMsg.append(encodeLengthField(1, payload: actionSpecMsg))
        codeActionMsg.append(encodeLengthField(2, payload: actionResultMsg))

        var nestedStep = Data()
        nestedStep.append(encodeVarintField(1, value: 5)) // CODE_ACTION
        nestedStep.append(encodeVarintField(4, value: 3)) // DONE
        nestedStep.append(encodeLengthField(10, payload: codeActionMsg))

        // 2. Opaque CODE_ACTION with no URI/diff must NOT invent "workspace/file" or "Modified file"
        var opaqueStep = Data()
        opaqueStep.append(encodeVarintField(1, value: 5))
        opaqueStep.append(encodeVarintField(4, value: 3))
        opaqueStep.append(encodeLengthField(10, payload: encodeVarintField(3, value: 1)))

        // 3. Unknown future step carrying field 23 with non-file text must NOT become CODE_ACTION
        var nonFileStep = Data()
        nonFileStep.append(encodeVarintField(1, value: 149))
        nonFileStep.append(encodeVarintField(4, value: 3))
        nonFileStep.append(encodeLengthField(23, payload: encodeStringField(1, string: "telemetry ping")))

        var protoResp = Data()
        protoResp.append(encodeLengthField(1, payload: nestedStep))
        protoResp.append(encodeLengthField(1, payload: opaqueStep))
        protoResp.append(encodeLengthField(1, payload: nonFileStep))

        let decoded = ProtobufStepCodec.decodeStepsResponse(protoResp, cascadeId: "cas-ca-proto")
        XCTAssertEqual(decoded.count, 3)

        let ca0 = try XCTUnwrap(decoded[0].codeAction)
        XCTAssertEqual(decoded[0].type, .codeAction)
        XCTAssertEqual(ca0.targetFileUri, "file:///Users/dev/workspace/PocketAntigravity/apps/ios/App/Router.swift")
        XCTAssertEqual(ca0.fileName, "Router.swift")
        XCTAssertEqual(ca0.additions, 2)
        XCTAssertEqual(ca0.deletions, 1)
        XCTAssertEqual(ca0.diffPreviewLines.count, 4)

        let ca1 = try XCTUnwrap(decoded[1].codeAction)
        XCTAssertEqual(decoded[1].type, .codeAction)
        XCTAssertFalse(ca1.hasResolvedFilePath)
        XCTAssertEqual(ca1.targetFileUri, "")
        XCTAssertEqual(ca1.description, "")

        XCTAssertEqual(decoded[2].type, .unspecified)
        XCTAssertNil(decoded[2].codeAction)

        // 4. Single CODE_ACTION collapses into EvidenceGroup, and placeholder URIs are excluded from diffs & revert preview
        let thought = CascadeStep(
            cascadeId: "cas-ca-proto",
            stepIndex: 0,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "", thinking: "Planning edit")
        )
        let items = CascadeDisplayItem.buildDisplayItems(from: [thought, decoded[0]])
        XCTAssertEqual(items.count, 1)
        if case let .evidenceGroup(_, groupSteps, _) = items[0] {
            XCTAssertEqual(groupSteps.count, 1)
            XCTAssertEqual(groupSteps[0].codeAction?.fileName, "Router.swift")
        } else {
            XCTFail("Expected single CODE_ACTION step + preceding thought to collapse into ONE EvidenceGroup row")
        }

        let legacyPlaceholder = CascadeStep(
            cascadeId: "cas-ca-proto",
            stepIndex: 9,
            type: .codeAction,
            status: .done,
            codeAction: CodeActionPayload(targetFileUri: "workspace/file", description: "Modified file", additions: 0, deletions: 0)
        )
        let synthesized = FilePatchDiff.synthesizeFromSteps([decoded[0], decoded[1], legacyPlaceholder])
        XCTAssertEqual(synthesized.count, 1)
        XCTAssertEqual(synthesized[0].filePath, "apps/ios/App/Router.swift")

        // 5. Targeted JSON wire repair recovers opaque tail CODE_ACTION and caches for on-demand single-step fetch
        var repairProtoResp = Data()
        repairProtoResp.append(encodeLengthField(1, payload: nestedStep))
        repairProtoResp.append(encodeLengthField(1, payload: opaqueStep))
        let repairProtoPayload = repairProtoResp

        let counter = CompatRequestCounter()
        let session = makeMockSession { req in
            let ct = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if ct.contains("application/proto") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, repairProtoPayload)
            }
            counter.record(path: "json-repair")
            let json = """
            {
              "steps": [
                {
                  "stepIndex": 1,
                  "type": "CORTEX_STEP_TYPE_CODE_ACTION",
                  "status": "CORTEX_STEP_STATUS_DONE",
                  "codeAction": {
                    "targetFileUri": "file:///Users/dev/workspace/PocketAntigravity/apps/ios/App/Detail.swift",
                    "description": "Add patch loader",
                    "actionResult": {
                      "edit": {
                        "diff": {
                          "unifiedDiff": {
                            "lines": [
                              {"text": "@@ -4,1 +4,2 @@", "type": "UNIFIED_DIFF_LINE_TYPE_HUNK_HEADER"},
                              {"text": "let a = 1", "type": "UNIFIED_DIFF_LINE_TYPE_DELETE"},
                              {"text": "let a = 2", "type": "UNIFIED_DIFF_LINE_TYPE_INSERT"},
                              {"text": "let b = 3", "type": "UNIFIED_DIFF_LINE_TYPE_INSERT"}
                            ]
                          }
                        }
                      }
                    }
                  }
                }
              ]
            }
            """
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data(json.utf8))
        }
        let host = RemoteHostInstance(
            instanceId: "ca-repair-host-swift",
            hostname: "Repair Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18792")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "csrf-test", urlSession: session)
        let repaired = try await client.fetchTrajectoryStepsProtobuf(cascadeId: "cas-ca-repair", startIndex: 0, endIndex: 2)
        XCTAssertEqual(repaired.count, 2)
        XCTAssertEqual(counter.count(forSuffix: "json-repair"), 1)
        let repairedCa = try XCTUnwrap(repaired[1].codeAction)
        XCTAssertEqual(repairedCa.fileName, "Detail.swift")
        XCTAssertEqual(repairedCa.description, "Add patch loader")
        XCTAssertEqual(repairedCa.additions, 2)
        XCTAssertEqual(repairedCa.deletions, 1)
        XCTAssertEqual(repairedCa.diffPreviewLines.count, 4)

        let cachedSingle = await client.fetchSingleStepDetailJSON(cascadeId: "cas-ca-repair", stepIndex: 1)
        XCTAssertEqual(cachedSingle?.codeAction?.fileName, "Detail.swift")
        XCTAssertEqual(counter.count(forSuffix: "json-repair"), 1)
    }

    func testUnknownFutureArtifactKindDecodesSafelyWithoutCrashing() async throws {
        // 1. Direct Codable decoding of unknown ArtifactKind string
        let futureSnapshotJSON = """
        {
          "artifactPath": "/brain/scene.agcanvas",
          "title": "3D Mesh Scene",
          "summary": "Generated mesh",
          "kind": "future3DCanvas",
          "content": "binary-placeholder",
          "requestFeedback": false,
          "userFacing": true,
          "version": 1
        }
        """
        let decoded = try JSONDecoder().decode(ArtifactSnapshot.self, from: Data(futureSnapshotJSON.utf8))
        XCTAssertEqual(decoded.kind, .unsupportedAsset)

        // 2. RPC `GetArtifactSnapshots` maps unknown kind & unknown extension to `.unsupportedAsset` with `rawKindName`
        let session = makeMockSession { req in
            let body = """
            {
              "artifacts": [
                {
                  "artifactPath": "/brain/deck.pptx",
                  "title": "Launch Deck",
                  "summary": "Slides"
                },
                {
                  "artifactPath": "/brain/model.glb",
                  "title": "Mesh",
                  "kind": "future3DMesh"
                }
              ]
            }
            """
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data(body.utf8))
        }
        let host = RemoteHostInstance(
            instanceId: "future-artifacts",
            hostname: "Future Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18791")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)
        let artifacts = try await client.getArtifactSnapshots(cascadeId: "cas-art")
        XCTAssertEqual(artifacts.count, 2)
        XCTAssertEqual(artifacts[0].kind, .unsupportedAsset)
        XCTAssertEqual(artifacts[0].rawKindName, "PPTX")
        XCTAssertEqual(artifacts[1].kind, .unsupportedAsset)
        XCTAssertEqual(artifacts[1].rawKindName, "future3DMesh")
    }

    // MARK: - 6. Automated Compatibility Guardrails (ResilientStringEnum, Unknown-Enum Strip, Inverse Allowlist, Live Write Helper)

    func testResilientStringEnumsDecodeUnknownFutureStringsWithoutThrowing() throws {
        struct Box<T: Decodable>: Decodable { let v: T }
        func decodeUnknown<T: ResilientStringEnum>(_ type: T.Type) throws -> T {
            let data = Data("{\"v\":\"BRAND_NEW_FUTURE_ENUM_V99\"}".utf8)
            return try JSONDecoder().decode(Box<T>.self, from: data).v
        }

        XCTAssertEqual(try decodeUnknown(ArtifactKind.self), .unsupportedAsset)
        XCTAssertEqual(try decodeUnknown(ThinkingEffortLevel.self), .high)
        XCTAssertEqual(try decodeUnknown(CascadeExecutionMode.self), .planning)
        XCTAssertEqual(try decodeUnknown(AgentPermissionPreset.self), .auto)
        XCTAssertEqual(try decodeUnknown(RequestedInteraction.MemberKind.self), .approvalInteraction)
        XCTAssertEqual(try decodeUnknown(TaskChecklistStatus.self), .pending)
        XCTAssertEqual(try decodeUnknown(GitFileStatusLetter.self), .modified)
        XCTAssertEqual(try decodeUnknown(GitHubPullRequestInfo.PRState.self), .open)
        XCTAssertEqual(try decodeUnknown(McpServerStatusItem.ConnectionState.self), .stopped)
        XCTAssertEqual(try decodeUnknown(CapabilitySupportState.self), .unknown)
        XCTAssertEqual(try decodeUnknown(SemanticIcon.self), .embedArtifact)
        XCTAssertEqual(try decodeUnknown(PrimaryTab.self), .agents)
        XCTAssertEqual(try decodeUnknown(AppAppearanceMode.self), .system)
    }

    func testUnknownFutureEnumTriggersSecondaryKeyStripFallbackAndCaches() async throws {
        let counter = CompatRequestCounter()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            let bodyObj = (try? JSONDecoder().decode([String: JSONValue].self, from: bodyData)) ?? [:]
            counter.record(path: path)

            if path.hasSuffix("/SendUserCascadeMessage") {
                let planner = bodyObj["cascadeConfig"]?.objectValue?["plannerConfig"]?.objectValue
                if planner?["experimentalEffort"]?.stringValue == "THINKING_EFFORT_ULTRA" {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("{\"code\":\"invalid_argument\",\"message\":\"invalid value for enum type ThinkingEffort: \\\"THINKING_EFFORT_ULTRA\\\"\"}".utf8))
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data("{\"ok\":true}".utf8))
            }

            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "legacy-unknown-enum-strip",
            hostname: "Legacy Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18792")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        let payload: [String: JSONValue] = [
            "cascadeId": .string("cas-ultra"),
            "cascadeConfig": .object([
                "plannerConfig": .object([
                    "experimentalEffort": .string("THINKING_EFFORT_ULTRA")
                ])
            ])
        ]

        // 1st call: 400 on unmapped enum -> strips `experimentalEffort` key -> succeeds on attempt 2
        _ = try await client.callUnaryJSON(method: "SendUserCascadeMessage", body: payload)
        XCTAssertEqual(counter.count(forSuffix: "/SendUserCascadeMessage"), 2)

        // 2nd call: cached stripped key is pre-applied -> succeeds on attempt 1 (total 3)
        _ = try await client.callUnaryJSON(method: "SendUserCascadeMessage", body: payload)
        XCTAssertEqual(counter.count(forSuffix: "/SendUserCascadeMessage"), 3)

        let profile = await client.capabilityProfile()
        XCTAssertTrue(profile.strippedFieldsByMethod["SendUserCascadeMessage"]?.contains("experimentalEffort") == true)
    }

    func testInverseAllowlistCachesUnregisteredFutureOptionalRPCButNeverCoreBaseline() async throws {
        let counter = CompatRequestCounter()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            counter.record(path: path)
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"unknown method\"}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "legacy-inverse-allowlist",
            hostname: "Legacy Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18793")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        // 1. Future unregistered optional RPC (`CreateWorktree`) IS negatively cached automatically
        XCTAssertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("CreateWorktree"))
        do { _ = try await client.callUnaryJSON(method: "CreateWorktree", body: [:]) } catch {}
        do { _ = try await client.callUnaryJSON(method: "CreateWorktree", body: [:]) } catch {}
        XCTAssertEqual(counter.count(forSuffix: "/CreateWorktree"), 1, "Unregistered optional RPC must short-circuit on 2nd call")

        // 2. Core baseline probe (`GetWorkspaceInfos`) is NEVER permanently cached as unsupported
        XCTAssertFalse(HostCapability.shouldNegativeCacheOnUnimplemented("GetWorkspaceInfos"))
        do { _ = try await client.callUnaryJSON(method: "GetWorkspaceInfos", body: [:]) } catch {}
        do { _ = try await client.callUnaryJSON(method: "GetWorkspaceInfos", body: [:]) } catch {}
        XCTAssertEqual(counter.count(forSuffix: "/GetWorkspaceInfos"), 2, "Core baseline RPC must not be permanently cached")
    }

    @MainActor
    func testPerformLiveCapabilityWriteTransactionOfflineSuccessAndRollback() async {
        // 1. Offline ESDD mode passes through cleanly without remote RPC
        let offlineStore = AntigravitySessionStore.makeESDDVerificationStore()
        var value = "initial"
        var rolledBack = false
        let offlineRes = await offlineStore.performLiveCapabilityWrite(
            capability: .gitVcs,
            actionLabel: "Test write",
            optimistic: { value = "optimistic" },
            offlineResult: { "offline-ok" },
            remote: { _ in "remote-ok" },
            onSuccess: { res in value = res },
            rollback: { rolledBack = true }
        )
        XCTAssertEqual(offlineRes, "offline-ok")
        XCTAssertEqual(value, "offline-ok")
        XCTAssertFalse(rolledBack)

        // 2. Live host returning 404 rolls back automatically & posts honest compatibility notice
        let session = makeMockSession { req in
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"unknown method GitPush\"}".utf8))
        }
        let host = RemoteHostInstance(
            instanceId: "live-tx-rollback",
            hostname: "Old Mac",
            version: "v2.31.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18794")!,
            isOnline: true
        )
        let liveStore = AntigravitySessionStore.makeESDDVerificationStore()
        liveStore.isVerificationMode = false
        liveStore.hasPairedBackend = true
        liveStore.isLiveBackendConnected = true
        liveStore.activeHost = host
        liveStore.rpcClient = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        var stateFlag = false
        let liveRes: Bool? = await liveStore.performLiveCapabilityWrite(
            capability: .gitVcs,
            actionLabel: "Git push",
            optimistic: { stateFlag = true },
            offlineResult: { true },
            remote: { client in
                try await client.gitPushBranch(cascadeId: "cas-1", branchName: "main")
            },
            rollback: { stateFlag = false }
        )
        XCTAssertNil(liveRes)
        XCTAssertFalse(stateFlag, "Failed live capability write must invoke rollback")
        XCTAssertNotNil(liveStore.compatibilityNoticeText)
        XCTAssertFalse(liveStore.isCapabilitySupportedOnActiveHost(.gitVcs))
    }

    // MARK: - 7. Binary-First Adaptive Trajectory Sync (Zero Hardcoded Thresholds)

    private func makeBinaryPlannerSteps(count: Int, prefix: String = "Binary step") -> Data {
        var out = Data()
        for idx in 0..<count {
            var stepBytes = Data()
            stepBytes.append(encodeVarintField(1, value: 15)) // PLANNER_RESPONSE
            stepBytes.append(encodeVarintField(4, value: 3))  // DONE
            let planner = encodeStringField(1, string: "\(prefix) \(idx)")
            stepBytes.append(encodeLengthField(20, payload: planner))
            out.append(encodeLengthField(1, payload: stepBytes))
        }
        return out
    }

    private func makeJSONPlannerStepsPayload(range: Range<Int>, truncatedAt: Int? = nil) -> Data {
        let stepsJSON = range.map { idx in
            """
            {"stepIndex":\(idx),"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"JSON step \(idx)"}}
            """
        }.joined(separator: ",")
        if let truncatedAt {
            return Data("{\"steps\":[\(stepsJSON)],\"truncatedAt\":\(truncatedAt)}".utf8)
        }
        return Data("{\"steps\":[\(stepsJSON)]}".utf8)
    }

    func testLocalHostDefaultsToBinaryProtobufAndRepairsUnknownStepTypeViaTargetedJSON() async throws {
        let normalProtoBytes = makeBinaryPlannerSteps(count: 1, prefix: "Binary-first local reply")

        var futureSubmsg = Data()
        futureSubmsg.append(encodeStringField(1, string: "Binary Preview"))
        var unknownStepBytes = Data()
        unknownStepBytes.append(encodeVarintField(1, value: 199)) // Unknown CortexStepType 199
        unknownStepBytes.append(encodeVarintField(4, value: 3))   // DONE
        unknownStepBytes.append(encodeLengthField(199, payload: futureSubmsg))
        let unknownProtoBytes = encodeLengthField(1, payload: unknownStepBytes)

        let repairedStepJSON = Data("""
        {
          "steps": [
            {
              "stepIndex": 0,
              "type": "CORTEX_STEP_TYPE_FUTURE_CANVAS_RENDER",
              "status": "CORTEX_STEP_STATUS_DONE",
              "futureCanvasRender": {
                "title": "Interactive Architecture Map",
                "summary": "Rendered 14 microservices"
              }
            }
          ]
        }
        """.utf8)

        let probe = CompatTrajectoryProbeState()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let contentType = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if path.hasSuffix("/GetCascadeTrajectorySteps") {
                if contentType.contains("application/proto") {
                    probe.recordProto()
                    let payload = probe.shouldReturnUnknownStep() ? unknownProtoBytes : normalProtoBytes
                    let resp = HTTPURLResponse(
                        url: req.url!,
                        statusCode: 200,
                        httpVersion: "HTTP/1.1",
                        headerFields: ["Content-Type": "application/proto"]
                    )!
                    return (resp, payload)
                } else {
                    let bodyData = CompatMockURLProtocol.readBody(from: req)
                    let bodyObj = (try? JSONDecoder().decode([String: JSONValue].self, from: bodyData)) ?? [:]
                    probe.recordJSON(stepOffset: bodyObj["stepOffset"]?.intValue)
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, repairedStepJSON)
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "local-binary-default",
            hostname: "Local Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18795")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        // 1. Normal binary step fetch on local direct host -> 1 application/proto request, 0 JSON requests
        let normalSteps = try await client.fetchAllTrajectorySteps(
            cascadeId: "cas-local-binary",
            knownStepCount: 1
        )
        XCTAssertEqual(normalSteps.count, 1)
        XCTAssertEqual(normalSteps[0].type, .plannerResponse)
        XCTAssertEqual(normalSteps[0].plannerResponse?.response, "Binary-first local reply 0")
        XCTAssertEqual(probe.protoCount(), 1)
        XCTAssertEqual(probe.jsonCount(), 0)

        // 2. Binary unknown step type 199 triggers targeted JSON stepOffset repair and recovers exact metadata
        probe.resetCounts()
        probe.setReturnUnknownStep(true)
        let repairedSteps = try await client.fetchAllTrajectorySteps(
            cascadeId: "cas-local-binary",
            knownStepCount: 1
        )
        XCTAssertEqual(repairedSteps.count, 1)
        XCTAssertEqual(repairedSteps[0].type, .unspecified)
        XCTAssertEqual(repairedSteps[0].rawTypeName, "CORTEX_STEP_TYPE_FUTURE_CANVAS_RENDER")
        XCTAssertEqual(repairedSteps[0].fallbackSummary, "Interactive Architecture Map")
        XCTAssertEqual(probe.protoCount(), 1)
        XCTAssertEqual(probe.jsonCount(), 1)
        XCTAssertEqual(probe.lastJsonStepOffset(), 0)
    }

    func testBinaryProtobuf415FallsBackToJSONCachesAndResetsOnHostVersionChange() async throws {
        let jsonFallbackBytes = makeJSONPlannerStepsPayload(range: 0..<1)
        let probe = CompatTrajectoryProbeState()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let contentType = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if path.hasSuffix("/GetCascadeTrajectorySteps") {
                if contentType.contains("application/proto") {
                    probe.recordProto()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 415, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"unsupported media type application/proto\"}".utf8))
                } else {
                    probe.recordJSON(stepOffset: nil)
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, jsonFallbackBytes)
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "local-proto-415",
            hostname: "JSON-Only Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18796")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        // 1. First fetch gets 415 on application/proto and falls back cleanly to JSON
        let firstSteps = try await client.fetchAllTrajectorySteps(
            cascadeId: "cas-415",
            knownStepCount: 1
        )
        XCTAssertEqual(firstSteps.count, 1)
        XCTAssertEqual(firstSteps[0].plannerResponse?.response, "JSON step 0")
        XCTAssertEqual(probe.protoCount(), 1)
        XCTAssertEqual(probe.jsonCount(), 1)
        let cachedProfile = await client.capabilityProfile()
        XCTAssertTrue(cachedProfile.binaryProtobufStepsUnsupported)

        // 2. Second fetch skips application/proto completely (0 proto requests)
        probe.resetCounts()
        let secondSteps = try await client.fetchAllTrajectorySteps(
            cascadeId: "cas-415",
            knownStepCount: 1
        )
        XCTAssertEqual(secondSteps.count, 1)
        XCTAssertEqual(probe.protoCount(), 0, "Cached binaryProtobufStepsUnsupported must skip application/proto")
        XCTAssertEqual(probe.jsonCount(), 1)

        // 3. Host version change clears both binaryProtobufStepsUnsupported and learnedJsonStepCeiling
        var mutableProfile = HostCapabilityProfile(hostKey: "host-ver-reset", reportedVersion: "v2.34.0")
        mutableProfile.recordBinaryProtobufStepsUnsupported()
        mutableProfile.recordJsonStepCeiling(240)
        XCTAssertTrue(mutableProfile.binaryProtobufStepsUnsupported)
        XCTAssertEqual(mutableProfile.learnedJsonStepCeiling, 240)

        mutableProfile.updateReportedVersion("2.35.0")
        XCTAssertFalse(mutableProfile.binaryProtobufStepsUnsupported)
        XCTAssertNil(mutableProfile.learnedJsonStepCeiling)
        XCTAssertEqual(mutableProfile.reportedVersion, "2.35.0")

        // 4. Legacy persisted HostCapabilityProfile JSON without the new fields still decodes cleanly
        let legacyProfileJSON = Data("""
        {
          "hostKey": "legacy-host",
          "reportedVersion": "v2.32.0",
          "isCompanionBridge": false,
          "bridgeSupportedMethods": [],
          "supportedMethods": ["GetWorkspaceInfos"],
          "unsupportedMethods": [],
          "strippedFieldsByMethod": {},
          "downgradedEnumsByMethod": {},
          "passiveSignals": [],
          "updatedAt": 0
        }
        """.utf8)
        let decodedLegacy = try JSONDecoder().decode(HostCapabilityProfile.self, from: legacyProfileJSON)
        XCTAssertEqual(decodedLegacy.hostKey, "legacy-host")
        XCTAssertNil(decodedLegacy.learnedJsonStepCeiling)
        XCTAssertFalse(decodedLegacy.binaryProtobufStepsUnsupported)
    }

    func testAdaptiveJsonLearnsArbitraryTruncatedAtCeilingWithoutHardcoded600() async throws {
        let truncatedJsonBytes = makeJSONPlannerStepsPayload(range: 0..<2, truncatedAt: 240)
        let smallJsonBytes = makeJSONPlannerStepsPayload(range: 0..<100)
        let fullProtoBytes = makeBinaryPlannerSteps(count: 5, prefix: "Cloud binary step")

        let probe = CompatTrajectoryProbeState()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let contentType = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if path.hasSuffix("/GetCascadeTrajectorySteps") {
                if contentType.contains("application/proto") {
                    probe.recordProto()
                    let resp = HTTPURLResponse(
                        url: req.url!,
                        statusCode: 200,
                        httpVersion: "HTTP/1.1",
                        headerFields: ["Content-Type": "application/proto"]
                    )!
                    return (resp, fullProtoBytes)
                } else {
                    let bodyData = CompatMockURLProtocol.readBody(from: req)
                    let bodyObj = (try? JSONDecoder().decode([String: JSONValue].self, from: bodyData)) ?? [:]
                    let cid = bodyObj["cascadeId"]?.stringValue ?? ""
                    probe.recordJSON(stepOffset: bodyObj["stepOffset"]?.intValue)
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    if cid == "v1/cas-cloud-small-100" {
                        return (resp, smallJsonBytes)
                    }
                    return (resp, truncatedJsonBytes)
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "cloud-ceiling-240",
            hostname: "Cloud Proxy Host",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18797")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        // 1. First Cloud fetch observes JSON `truncatedAt: 240` -> learns ceiling 240 and upgrades to Binary Protobuf
        let firstSteps = try await client.fetchAllTrajectorySteps(
            cascadeId: "v1/cas-cloud-240",
            knownStepCount: 250,
            isCloud: true
        )
        XCTAssertEqual(firstSteps.count, 5)
        let learnedCeiling = await client.learnedJsonTrajectoryStepCeiling()
        XCTAssertEqual(learnedCeiling, 240)
        XCTAssertEqual(probe.jsonCount(), 1)
        XCTAssertEqual(probe.protoCount(), 1)

        // 2. Next fetch with knownStepCount 250 (>= 240) hits learned fast-path -> 0 JSON calls, 1 Protobuf call
        probe.resetCounts()
        let fastPathSteps = try await client.fetchAllTrajectorySteps(
            cascadeId: "v1/cas-cloud-240",
            knownStepCount: 250,
            isCloud: true
        )
        XCTAssertEqual(fastPathSteps.count, 5)
        XCTAssertEqual(probe.jsonCount(), 0, "Learned ceiling 240 must skip JSON when knownStepCount >= 240")
        XCTAssertEqual(probe.protoCount(), 1)

        // 3. Smaller fetch with knownStepCount 100 (< learned 240) uses JSON normally without forcing Protobuf
        probe.resetCounts()
        let smallSteps = try await client.fetchAllTrajectorySteps(
            cascadeId: "v1/cas-cloud-small-100",
            knownStepCount: 100,
            isCloud: true
        )
        XCTAssertEqual(smallSteps.count, 100)
        XCTAssertEqual(probe.jsonCount(), 1)
        XCTAssertEqual(probe.protoCount(), 0)
    }

    func testAdaptiveJsonDetectsSilentPaginationStallAndLearnsCeiling() async throws {
        let firstPageJson = makeJSONPlannerStepsPayload(range: 0..<5)
        let emptyPageJson = Data("{\"steps\":[]}".utf8)
        let fullProtoBytes = makeBinaryPlannerSteps(count: 12, prefix: "Recovered stall step")

        let probe = CompatTrajectoryProbeState()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let contentType = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if path.hasSuffix("/GetCascadeTrajectorySteps") {
                if contentType.contains("application/proto") {
                    probe.recordProto()
                    let resp = HTTPURLResponse(
                        url: req.url!,
                        statusCode: 200,
                        httpVersion: "HTTP/1.1",
                        headerFields: ["Content-Type": "application/proto"]
                    )!
                    return (resp, fullProtoBytes)
                } else {
                    let bodyData = CompatMockURLProtocol.readBody(from: req)
                    let bodyObj = (try? JSONDecoder().decode([String: JSONValue].self, from: bodyData)) ?? [:]
                    let stepOffset = bodyObj["stepOffset"]?.intValue ?? 0
                    probe.recordJSON(stepOffset: stepOffset)
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, stepOffset == 0 ? firstPageJson : emptyPageJson)
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "cloud-stall-host",
            hostname: "Stalling Cloud Host",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18798")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: "v1/cas-cloud-stall",
            knownStepCount: 12,
            isCloud: true
        )
        XCTAssertEqual(steps.count, 12)
        let learnedCeiling = await client.learnedJsonTrajectoryStepCeiling()
        XCTAssertEqual(learnedCeiling, 5)
        XCTAssertEqual(probe.jsonCount(), 2)
        XCTAssertEqual(probe.protoCount(), 1)
    }

    func testAdaptiveJsonUpgradesToProtobufOnHttp413PayloadLimit() async throws {
        let fullProtoBytes = makeBinaryPlannerSteps(count: 42, prefix: "Recovered 413 step")
        let probe = CompatTrajectoryProbeState()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let contentType = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if path.hasSuffix("/GetCascadeTrajectorySteps") {
                if contentType.contains("application/proto") {
                    probe.recordProto()
                    let resp = HTTPURLResponse(
                        url: req.url!,
                        statusCode: 200,
                        httpVersion: "HTTP/1.1",
                        headerFields: ["Content-Type": "application/proto"]
                    )!
                    return (resp, fullProtoBytes)
                } else {
                    probe.recordJSON(stepOffset: nil)
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 413, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("{\"code\":\"resource_exhausted\",\"message\":\"Payload Too Large\"}".utf8))
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "cloud-413-host",
            hostname: "Payload-Limited Host",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18799")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: "v1/cas-cloud-413",
            knownStepCount: 42,
            isCloud: true
        )
        XCTAssertEqual(steps.count, 42)
        let learnedCeiling = await client.learnedJsonTrajectoryStepCeiling()
        XCTAssertEqual(learnedCeiling, 42)
        XCTAssertEqual(probe.jsonCount(), 1)
        XCTAssertEqual(probe.protoCount(), 1)
    }

    // MARK: - 10. Historical Dormant Cloud/Local Trajectory Wake & Boq Error Unwrapping

    func testCloudRelayDormantHistoricalCloudTrajectoryWakesViaBareLoadTrajectoryAndSkipsExtraListInstances() async throws {
        let instanceUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
        let state = CompatCloudWakeProbeState()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                state.recordListInstances()
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.33.0\",true],1,[1740000000,0]]],5]"
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let rpcPath = arr.count > 1 ? (arr[1].stringValue ?? "") : ""
                let method = rpcPath.split(separator: "/").last.map(String.init) ?? ""
                let b64Payload = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                let innerData = CloudRelayJSPBCodec.decodeBase64Flexible(b64Payload) ?? Data()
                let innerObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]
                let cid = innerObj["cascadeId"]?.stringValue ?? ""

                if method == "LoadTrajectory" {
                    state.recordLoadPayload(innerObj)
                    if innerObj["backend"] != nil {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[3,\"invalid_argument: unknown field \\\"backend\\\"\"]".utf8))
                    }
                    if innerObj["backendType"] != nil {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[3,\"invalid_argument: unknown field \\\"backendType\\\"\"]".utf8))
                    }
                    state.markWoken(cid)
                    let okB64 = Data("{}".utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }

                if method == "GetCascadeTrajectorySteps" {
                    if state.isWoken(cid) {
                        let stepsJson = """
                        {"steps":[
                            {"stepIndex":0,"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Sync mobile"}]}},
                            {"stepIndex":1,"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Synced!"}}
                        ]}
                        """
                        let okB64 = Data(stepsJson.utf8).base64EncodedString()
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                    } else {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[5,\"not_found: trajectory not found (error ID: 721ffeb9b0bb4fb6b2a971dfa56087e2)\"]".utf8))
                    }
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let host = RemoteHostInstance(
            instanceId: instanceUuid,
            hostname: "MacBook Pro",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        let steps1 = try await client.fetchAllTrajectorySteps(
            cascadeId: "v1/sync-mobile-concept",
            knownStepCount: 2,
            isCloud: true
        )
        XCTAssertEqual(steps1.count, 2)
        XCTAssertEqual(state.listInstancesCount(), 1, "Trajectory-level 404 must not trigger extra ListInstances RTT")
        let firstLoads = state.loadPayloads()
        XCTAssertEqual(firstLoads.count, 3)
        XCTAssertNil(firstLoads.last?["backend"])
        XCTAssertNil(firstLoads.last?["backendType"])

        // Second dormant Cloud chat reuses cached bare `{cascadeId}` in 1 RTT
        state.clearLoadPayloads()
        let steps2 = try await client.fetchAllTrajectorySteps(
            cascadeId: "v1/sync-mobile-concept-2",
            knownStepCount: 2,
            isCloud: true
        )
        XCTAssertEqual(steps2.count, 2)
        XCTAssertEqual(state.loadPayloads().count, 1)
        XCTAssertEqual(state.listInstancesCount(), 1)
    }

    func testLocalDormantTrajectoryWakesOnBinaryProtobuf404NotFound() async throws {
        let fullProtoBytes = makeBinaryPlannerSteps(count: 3, prefix: "Woken local step")
        let state = CompatCloudWakeProbeState()
        let probe = CompatTrajectoryProbeState()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let contentType = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if path.hasSuffix("/LoadTrajectory") {
                state.markWoken("cas-dormant-local")
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data("{}".utf8))
            }
            if path.hasSuffix("/GetCascadeTrajectorySteps") {
                if contentType.contains("application/proto") {
                    probe.recordProto()
                    if state.isWoken("cas-dormant-local") {
                        let resp = HTTPURLResponse(
                            url: req.url!,
                            statusCode: 200,
                            httpVersion: "HTTP/1.1",
                            headerFields: ["Content-Type": "application/proto"]
                        )!
                        return (resp, fullProtoBytes)
                    } else {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("{\"code\":\"not_found\",\"message\":\"trajectory not found\"}".utf8))
                    }
                } else {
                    probe.recordJSON(stepOffset: nil)
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{\"steps\":[]}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "local-dormant-404",
            hostname: "Local Dormant Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18800")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: "cas-dormant-local",
            knownStepCount: 3,
            isCloud: false
        )
        XCTAssertEqual(steps.count, 3)
        XCTAssertEqual(probe.protoCount(), 2, "Must retry Binary Protobuf directly after LoadTrajectory")
        XCTAssertEqual(probe.jsonCount(), 0, "Must not fall back to JSON GetCascadeTrajectorySteps")
    }

    func testBoqErrorUnwrappingTrajectory404AndFormattedUserFacingError() {
        let boqUnknownBackend = "[3,\"invalid_argument: unknown field \\\"backend\\\"\"]"
        XCTAssertEqual(
            ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: boqUnknownBackend),
            "backend"
        )

        let boqNotFound = "[5,\"not_found: trajectory not found (error ID: 721ffeb9b0bb4fb6b2a971dfa56087e2)\"]"
        XCTAssertTrue(ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(statusCode: 404, body: boqNotFound))
        XCTAssertFalse(
            ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: 404, body: boqNotFound),
            "Trajectory-level 404 must not poison negative capability cache"
        )

        let stripped = ProtocolCompatibilityEngine.stripRedundantHttpPrefix(
            from: "HTTP 404: HTTP 404: \(boqNotFound)",
            statusCode: 404
        )
        XCTAssertEqual(stripped, boqNotFound)

        let formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(
            AntigravityRPCError.httpError(statusCode: 404, body: "HTTP 404: \(boqNotFound)")
        )
        XCTAssertFalse(formatted.contains("HTTP 404: HTTP 404:"))
        XCTAssertFalse(formatted.contains("[5,"))
        XCTAssertTrue(formatted.contains("not_found: trajectory not found"))
    }

    func testCloudStreamAgentStateUpdatesLoadsActiveCloudTrajectoryWhenLegacyStepsReturns404() async throws {
        let instanceUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2"
        let cloudCascadeId = "v1/default/jetski_remote_agents_3p_devbox/356aa3f9-503f-447a-8319-3e1baae4c634"
        let counter = CompatRequestCounter()

        let metaFrameJson = """
        {"update":{"conversationId":"\(cloudCascadeId)","status":"CASCADE_RUN_STATUS_RUNNING"}}
        """
        let stepsFrameJson = """
        {"update":{"conversationId":"\(cloudCascadeId)","status":"CASCADE_RUN_STATUS_RUNNING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"聊天记录加载优化建议"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_IN_PROGRESS","plannerResponse":{"response":"正在分析聊天记录加载路径..."}}]}}}}
        """
        let endFrame = ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream)
        var connectStreamBytes = Data()
        connectStreamBytes.append(ConnectEnvelope.encode(payload: Data(metaFrameJson.utf8)))
        connectStreamBytes.append(ConnectEnvelope.encode(payload: Data(stepsFrameJson.utf8)))
        connectStreamBytes.append(endFrame)
        let boqChunk = "[\"\(connectStreamBytes.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            counter.record(path: path)
            if path.hasSuffix("/ListInstances") {
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.34.0\",true],1,[1740000000,0]]],5]"
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (resp, Data(boqChunk.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data("[5,\"not_found: trajectory not found (error ID: 356aa3f9503f447a83193e1baae4c634)\"]".utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let host = RemoteHostInstance(
            instanceId: instanceUuid,
            hostname: "MacBook Pro",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: cloudCascadeId,
            knownStepCount: 2,
            isCloud: true
        )
        XCTAssertEqual(steps.count, 2)
        XCTAssertEqual(steps[0].stepIndex, 0)
        XCTAssertEqual(steps[0].userInput, "聊天记录加载优化建议")
        XCTAssertEqual(steps[1].stepIndex, 1)
        XCTAssertEqual(steps[1].plannerResponse?.response, "正在分析聊天记录加载路径...")
        XCTAssertEqual(counter.count(forSuffix: "/StreamProxyCommand"), 1)
        XCTAssertEqual(counter.count(forSuffix: "/ProxyCommand"), 0, "Cloud primary StreamAgentStateUpdates should succeed without calling doomed GetCascadeTrajectorySteps")
    }

    func testLocalTrajectoryFallsBackToStreamAgentStateUpdatesWhenLegacyStepsReturns404() async throws {
        let localCid = "cas-local-sqlite-234"
        let frame1Json = """
        {"update":{"conversationId":"\(localCid)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Inspect live turn"}}]}}}}
        """
        let frame2Json = """
        {"update":{"conversationId":"\(localCid)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Recovered via StreamAgentStateUpdates"}}]}}}}
        """
        var streamBytes = Data()
        streamBytes.append(ConnectEnvelope.encode(payload: Data(frame1Json.utf8)))
        streamBytes.append(ConnectEnvelope.encode(payload: Data(frame2Json.utf8)))
        streamBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let streamPayload = streamBytes

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            if path.hasSuffix("/StreamAgentStateUpdates") {
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/connect+json"]
                )!
                return (resp, streamPayload)
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{\"code\":\"not_found\",\"message\":\"trajectory not found\"}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "local-234-stream-fallback",
            hostname: "Local Mac 2.34",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18801")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: localCid,
            knownStepCount: 2,
            isCloud: false
        )
        XCTAssertEqual(steps.count, 2)
        XCTAssertEqual(steps[0].stepIndex, 0)
        XCTAssertEqual(steps[0].userInput, "Inspect live turn")
        XCTAssertEqual(steps[1].stepIndex, 1)
        XCTAssertEqual(steps[1].plannerResponse?.response, "Recovered via StreamAgentStateUpdates")
    }

    func testSendUserCascadeMessageWakesDormantTrajectoryAndProbesCloudRelayPeer() async throws {
        let primaryUuid = "inst-primary-swift-1"
        let peerUuid = "inst-peer-swift-2"
        let cloudCascadeId = "v1/cloud-peer-pinned-swift"
        let state = CompatSendRecoveryProbeState()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(primaryUuid)\",[\"MacBook Pro\",\"2.34.0\",true],1,[1740000000,0]],[\"\(peerUuid)\",[\"Studio Relay\",\"2.34.0\",true],1,[1740000001,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let targetUuid = arr.count > 0 ? (arr[0].stringValue ?? "") : ""
                let rpcPath = arr.count > 1 ? (arr[1].stringValue ?? "") : ""
                let method = rpcPath.split(separator: "/").last.map(String.init) ?? ""
                let b64Payload = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                let innerData = CloudRelayJSPBCodec.decodeBase64Flexible(b64Payload) ?? Data()
                let innerObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]
                let cid = innerObj["cascadeId"]?.stringValue ?? ""

                if method == "LoadTrajectory" {
                    if targetUuid == peerUuid {
                        state.markWoken(cid)
                        let okB64 = Data("{}".utf8).base64EncodedString()
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                    } else {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[5,\"not_found: session not found\"]".utf8))
                    }
                }
                if method == "SendUserCascadeMessage" {
                    state.recordSendTarget(targetUuid)
                    if targetUuid == peerUuid && state.isWoken(cid) {
                        let okB64 = Data("{}".utf8).base64EncodedString()
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                    } else {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[5,\"not_found: trajectory not found\"]".utf8))
                    }
                }
                if method == "CancelCascadeInvocation" {
                    state.recordCancelTarget(targetUuid)
                    let okB64 = Data("{}".utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let host = RemoteHostInstance(
            instanceId: primaryUuid,
            hostname: "MacBook Pro",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(primaryUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        try await client.sendUserCascadeMessage(
            cascadeId: cloudCascadeId,
            message: "First message",
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: true
        )
        XCTAssertTrue(state.sendTargets().contains(peerUuid))

        state.clearTargets()
        try await client.sendUserCascadeMessage(
            cascadeId: cloudCascadeId,
            message: "Second message",
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: true
        )
        try await client.cancelCascadeInvocation(cascadeId: cloudCascadeId)
        XCTAssertEqual(state.sendTargets(), [peerUuid], "Subsequent send should route directly to pinned peer")
        XCTAssertEqual(state.cancelTargets(), [peerUuid], "Cancel should route directly to pinned peer")
    }

    func testStartCascadeOverCloudRelayOmitsClientIdAndNegotiatesBackendType() async throws {
        let instanceUuid = "inst-cloud-start-swift"
        let state = CompatCloudWakeProbeState()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.34.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let rpcPath = arr.count > 1 ? (arr[1].stringValue ?? "") : ""
                let method = rpcPath.split(separator: "/").last.map(String.init) ?? ""
                let b64Payload = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                let innerData = CloudRelayJSPBCodec.decodeBase64Flexible(b64Payload) ?? Data()
                let innerObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]

                if method == "StartCascade" {
                    state.recordLoadPayload(innerObj)
                    if innerObj["backend"] != nil {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[3,\"invalid_argument: unknown field \\\"backend\\\"\"]".utf8))
                    }
                    let okB64 = Data("{\"cascadeId\":\"v1/cloud-minted-swift\"}".utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let host = RemoteHostInstance(
            instanceId: instanceUuid,
            hostname: "MacBook Pro",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        let minted = try await client.startCascade(
            workspaceUri: "cloud://sample_app_ai",
            cloudProjectId: "cp-sample-app",
            isCloud: true
        )
        XCTAssertEqual(minted, "v1/cloud-minted-swift")
        let payloads = state.loadPayloads()
        XCTAssertFalse(payloads.isEmpty)
        XCTAssertTrue(payloads.allSatisfy { $0["cascadeId"] == nil }, "Cloud Relay StartCascade must not send client-invented cascadeId")
        XCTAssertEqual(payloads.last?["backendType"]?.stringValue, "BACKEND_TYPE_REMOTE_AICODE")
    }

    func testSendErrorFormattingRecognizesSessionNotFoundAndIsIdempotent() {
        XCTAssertTrue(
            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(
                statusCode: 404,
                body: "{\"code\":\"not_found\",\"message\":\"session not found\"}"
            )
        )
        XCTAssertTrue(
            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(
                statusCode: 404,
                body: "agent state for cas-123 not found"
            )
        )
        XCTAssertFalse(
            ProtocolCompatibilityEngine.isTrajectoryNotFoundResponse(
                statusCode: 401,
                body: "Google sign-in session not found"
            )
        )

        let err = AntigravityRPCError.httpError(
            statusCode: 404,
            body: "[5,\"not_found: session not found\"]"
        )
        let formatted = ProtocolCompatibilityEngine.formatUserFacingSendError(err)
        XCTAssertTrue(formatted.contains("This conversation was not found on this host"))
        XCTAssertTrue(formatted.contains("session not found"))
        XCTAssertTrue(formatted.contains("Tap Retry or start a new chat."))

        let reWrapped = ProtocolCompatibilityEngine.formatUserFacingRpcError(
            AntigravityRPCError.httpError(statusCode: 500, body: formatted)
        )
        XCTAssertEqual(reWrapped, formatted)
        XCTAssertFalse(reWrapped.contains("HTTP 500"))
    }

    // MARK: - 11. Fast Conversation Load Optimizations (Repair Reuse/Cache, Incremental Binary Delta, Relay Gzip)

    func testSwiftSingleSliceJsonRepairReusesTailAndCachesSubsequentLoads() async throws {
        var binaryPayload = Data()
        func appendStep(_ bytes: Data) {
            binaryPayload.append(contentsOf: ProtobufStepCodec.encodeVarint((1 << 3) | 2))
            binaryPayload.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(bytes.count)))
            binaryPayload.append(bytes)
        }
        func makeVarintField(_ field: UInt64, _ val: UInt64) -> Data {
            var d = Data()
            d.append(contentsOf: ProtobufStepCodec.encodeVarint((field << 3) | 0))
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(val))
            return d
        }
        func makeLdField(_ field: UInt64, _ payload: Data) -> Data {
            var d = Data()
            d.append(contentsOf: ProtobufStepCodec.encodeVarint((field << 3) | 2))
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            d.append(payload)
            return d
        }

        appendStep(makeVarintField(1, 14) + makeVarintField(4, 3) + makeLdField(19, makeLdField(1, Data("Open dashboard".utf8))))
        appendStep(makeVarintField(1, 991) + makeVarintField(4, 3) + makeLdField(91, Data("future-1".utf8)))
        appendStep(makeVarintField(1, 992) + makeVarintField(4, 3) + makeLdField(92, Data("future-2".utf8)))

        let probe = CompatTrajectoryProbeState()
        let frozenBinary = binaryPayload

        let session = makeMockSession { req in
            let ct = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if ct.contains("application/proto") {
                probe.recordProto()
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/proto"]
                )!
                return (resp, frozenBinary)
            } else {
                let body = CompatMockURLProtocol.readBody(from: req)
                let obj = (try? JSONDecoder().decode([String: JSONValue].self, from: body)) ?? [:]
                let offset = obj["stepOffset"]?.intValue ?? 0
                probe.recordJSON(stepOffset: offset)
                let stepsJson = """
                {"steps":[
                    {"type":"CORTEX_STEP_TYPE_FUTURE_WIDGET_A","status":"CORTEX_STEP_STATUS_DONE","futureWidgetA":{"summary":"Swift Widget A"}},
                    {"type":"CORTEX_STEP_TYPE_FUTURE_WIDGET_B","status":"CORTEX_STEP_STATUS_DONE","futureWidgetB":{"summary":"Swift Widget B"}}
                ]}
                """
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: ["Content-Type": "application/json"]
                )!
                return (resp, Data(stepsJson.utf8))
            }
        }

        let host = RemoteHostInstance(
            instanceId: "swift-repair-reuse",
            hostname: "Swift Reuse Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18802")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        let first = try await client.fetchAllTrajectorySteps(cascadeId: "cas-swift-reuse", knownStepCount: 3)
        XCTAssertEqual(first.count, 3)
        XCTAssertEqual(first[1].fallbackSummary, "Swift Widget A")
        XCTAssertEqual(first[2].fallbackSummary, "Swift Widget B")
        XCTAssertEqual(probe.protoCount(), 1)
        XCTAssertEqual(probe.jsonCount(), 1, "Single tail-slice JSON probe must repair both unrecognized steps in 1 RTT")

        probe.resetCounts()
        let second = try await client.fetchAllTrajectorySteps(cascadeId: "cas-swift-reuse", knownStepCount: 3)
        XCTAssertEqual(second.count, 3)
        XCTAssertEqual(second[1].fallbackSummary, "Swift Widget A")
        XCTAssertEqual(second[2].fallbackSummary, "Swift Widget B")
        XCTAssertEqual(probe.protoCount(), 1)
        XCTAssertEqual(probe.jsonCount(), 0, "Cached repaired steps must emit 0 JSON repair RPCs on repeat loads")
    }

    func testSwiftIncrementalBinaryDeltaSyncMergesTailSteps() async throws {
        let makeSlice: @Sendable (Range<Int>) -> Data = { range in
            var out = Data()
            for i in range {
                var step = Data()
                if i % 2 == 0 {
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint((1 << 3) | 0))
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint(14))
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint((4 << 3) | 0))
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint(3))
                    let txt = Data("User #\(i)".utf8)
                    var inner = Data()
                    inner.append(contentsOf: ProtobufStepCodec.encodeVarint((1 << 3) | 2))
                    inner.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(txt.count)))
                    inner.append(txt)
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint((19 << 3) | 2))
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(inner.count)))
                    step.append(inner)
                } else {
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint((1 << 3) | 0))
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint(15))
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint((4 << 3) | 0))
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint(3))
                    let txt = Data("Answer #\(i)".utf8)
                    var inner = Data()
                    inner.append(contentsOf: ProtobufStepCodec.encodeVarint((1 << 3) | 2))
                    inner.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(txt.count)))
                    inner.append(txt)
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint((20 << 3) | 2))
                    step.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(inner.count)))
                    step.append(inner)
                }
                out.append(contentsOf: ProtobufStepCodec.encodeVarint((1 << 3) | 2))
                out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(step.count)))
                out.append(step)
            }
            return out
        }

        let decodeOffset: @Sendable (Data) -> Int = { body in
            var pos = 0
            while pos < body.count {
                guard let tag = ProtobufStepCodec.readVarint(from: body, offset: &pos) else { break }
                let field = tag >> 3
                let wire = tag & 0x07
                if wire == 0 {
                    guard let val = ProtobufStepCodec.readVarint(from: body, offset: &pos) else { break }
                    if field == 2 { return Int(val) }
                } else if wire == 2 {
                    guard let len = ProtobufStepCodec.readVarint(from: body, offset: &pos) else { break }
                    pos += Int(len)
                } else {
                    break
                }
            }
            return 0
        }

        let probe = CompatTrajectoryProbeState()
        let session = makeMockSession { req in
            let body = CompatMockURLProtocol.readBody(from: req)
            let offset = decodeOffset(body)
            probe.recordProto()
            probe.recordJSON(stepOffset: offset)
            let resp = HTTPURLResponse(
                url: req.url!,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/proto"]
            )!
            return (resp, makeSlice(offset..<6))
        }

        let host = RemoteHostInstance(
            instanceId: "swift-delta-mac",
            hostname: "Swift Delta Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18803")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)
        let initialFour = ProtobufStepCodec.decodeStepsResponse(makeSlice(0..<4), cascadeId: "cas-swift-delta")
        XCTAssertEqual(initialFour.count, 4)

        let merged = try await client.fetchAllTrajectorySteps(
            cascadeId: "cas-swift-delta",
            knownStepCount: 6,
            existingSteps: initialFour
        )
        XCTAssertEqual(merged.count, 6)
        XCTAssertEqual(probe.protoCount(), 1)
        XCTAssertEqual(probe.lastJsonStepOffset(), 3)
        XCTAssertEqual(merged[0].userInput, "User #0")
        XCTAssertEqual(merged[4].userInput, "User #4")
        XCTAssertEqual(merged[5].plannerResponse?.response, "Answer #5")
    }

    func testCloudRelayProxyRequestIncludesGzipAndProtoAcceptHeaders() throws {
        let encoded = try CloudRelayJSPBCodec.encodeProxyCommandRequest(
            targetInstanceUuid: "uuid-test",
            rpcPath: "/exa.language_server_pb.LanguageServerService/GetCascadeTrajectorySteps",
            payload: Data([0x0A, 0x01, 0x61]),
            contentType: "application/proto"
        )
        let text = (String(data: encoded, encoding: .utf8) ?? "").replacingOccurrences(of: "\\/", with: "/")
        XCTAssertTrue(text.contains("[\"accept-encoding\",\"gzip\"]"), "Missing gzip accept-encoding header: \(text)")
        XCTAssertTrue(text.contains("[\"accept\",\"application/proto\"]"), "Missing application/proto accept header: \(text)")

        let streamEncoded = try CloudRelayJSPBCodec.encodeProxyCommandRequest(
            targetInstanceUuid: "uuid-test",
            rpcPath: "/exa.language_server_pb.LanguageServerService/StreamAgentStateUpdates",
            payload: ConnectEnvelope.encode(payload: Data("{\"conversationId\":\"v1/c\"}".utf8)),
            contentType: "application/connect+json",
            isStreaming: true
        )
        let streamText = (String(data: streamEncoded, encoding: .utf8) ?? "").replacingOccurrences(of: "\\/", with: "/")
        XCTAssertFalse(streamText.contains("[\"accept-encoding\",\"gzip\"]"), "Streaming StreamProxyCommand must NOT send accept-encoding:gzip: \(streamText)")
    }

    func testSwiftCloudRelayProtoJsonErrorInside200OkFallsBackAndCachesUnsupported() async throws {
        let instanceUuid = "inst-swift-proto-415"
        let probe = CompatTrajectoryProbeState()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.34.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let bodyText = (String(data: bodyData, encoding: .utf8) ?? "").replacingOccurrences(of: "\\/", with: "/")
                if bodyText.contains("\"content-type\",\"application/proto\"") {
                    probe.recordProto()
                    let errB64 = Data("{\"code\":\"invalid_argument\",\"message\":\"unsupported media type application/proto\"}".utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data("[\"\(errB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                } else {
                    probe.recordJSON(stepOffset: 0)
                    let okJson = "{\"steps\":[{\"type\":\"CORTEX_STEP_TYPE_USER_INPUT\",\"status\":\"CORTEX_STEP_STATUS_DONE\",\"userInput\":{\"text\":\"Hello\"}},{\"type\":\"CORTEX_STEP_TYPE_PLANNER_RESPONSE\",\"status\":\"CORTEX_STEP_STATUS_DONE\",\"plannerResponse\":{\"response\":\"World\"}}]}"
                    let okB64 = Data(okJson.utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let host = RemoteHostInstance(
            instanceId: instanceUuid,
            hostname: "MacBook Pro",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )

        let first = try await client.fetchAllTrajectorySteps(cascadeId: "cas-swift-415-1", knownStepCount: 2, isCloud: false)
        XCTAssertEqual(first.count, 2)
        XCTAssertEqual(probe.protoCount(), 1)
        XCTAssertEqual(probe.jsonCount(), 1)

        probe.resetCounts()
        let second = try await client.fetchAllTrajectorySteps(cascadeId: "cas-swift-415-2", knownStepCount: 2, isCloud: false)
        XCTAssertEqual(second.count, 2)
        XCTAssertEqual(probe.protoCount(), 0, "Unsupported binary protobuf over Cloud Relay must be cached per host")
        XCTAssertEqual(probe.jsonCount(), 1)
    }

    func testSwiftLargeHistoricalBinaryTrajectorySkipsFullTailJsonRepair() async throws {
        var binaryPayload = Data()
        func makeVarint(_ field: UInt64, _ val: UInt64) -> Data {
            var d = Data()
            d.append(contentsOf: ProtobufStepCodec.encodeVarint((field << 3) | 0))
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(val))
            return d
        }
        func makeLd(_ field: UInt64, _ payload: Data) -> Data {
            var d = Data()
            d.append(contentsOf: ProtobufStepCodec.encodeVarint((field << 3) | 2))
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            d.append(payload)
            return d
        }
        for i in 0..<40 {
            let step: Data
            if i == 2 {
                step = makeVarint(1, 995) + makeVarint(4, 3) + makeLd(95, Data("hk".utf8))
            } else if i % 2 == 0 {
                step = makeVarint(1, 14) + makeVarint(4, 3) + makeLd(19, makeLd(1, Data("User #\(i)".utf8)))
            } else {
                step = makeVarint(1, 15) + makeVarint(4, 3) + makeLd(20, makeLd(1, Data("Reply #\(i)".utf8)))
            }
            binaryPayload.append(makeLd(1, step))
        }
        let frozen = binaryPayload
        let probe = CompatTrajectoryProbeState()

        let session = makeMockSession { req in
            let ct = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            if ct.contains("application/proto") {
                probe.recordProto()
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/proto"])!
                return (resp, frozen)
            } else {
                probe.recordJSON(stepOffset: 0)
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                return (resp, Data("{\"steps\":[]}".utf8))
            }
        }

        let host = RemoteHostInstance(
            instanceId: "swift-large-bounded",
            hostname: "Swift Bounded Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18809")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)
        let steps = try await client.fetchAllTrajectorySteps(cascadeId: "cas-swift-40", knownStepCount: 40)
        XCTAssertEqual(steps.count, 40)
        XCTAssertEqual(probe.protoCount(), 1)
        XCTAssertEqual(probe.jsonCount(), 0, "Large historical trajectory must skip blocking full-tail JSON repair")
    }

    func testSwiftLocal2xDormantTrajectoryShortCircuitsToStreamWithoutDuplicateWake() async throws {
        let localCid = "cas-swift-local-2x-fast"
        let frameJson = "{\"update\":{\"conversationId\":\"\(localCid)\",\"mainTrajectoryUpdate\":{\"stepsUpdate\":{\"indices\":[0,1],\"totalLength\":2,\"steps\":[{\"type\":\"CORTEX_STEP_TYPE_USER_INPUT\",\"status\":\"CORTEX_STEP_STATUS_DONE\",\"userInput\":{\"text\":\"Fast load\"}},{\"type\":\"CORTEX_STEP_TYPE_PLANNER_RESPONSE\",\"status\":\"CORTEX_STEP_STATUS_DONE\",\"plannerResponse\":{\"response\":\"Streamed directly\"}}]}}}}"
        var streamBytes = Data()
        streamBytes.append(ConnectEnvelope.encode(payload: Data(frameJson.utf8)))
        streamBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let frozenStream = streamBytes

        let counter = CompatRequestCounter()
        let probe = CompatTrajectoryProbeState()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let ct = req.value(forHTTPHeaderField: "Content-Type") ?? ""
            counter.record(path: path)
            if path.hasSuffix("/LoadTrajectory") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                return (resp, Data("{}".utf8))
            }
            if path.hasSuffix("/GetCascadeTrajectorySteps") {
                if ct.contains("application/proto") {
                    probe.recordProto()
                } else {
                    probe.recordJSON(stepOffset: 0)
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                return (resp, Data("{\"code\":\"not_found\",\"message\":\"trajectory not found\"}".utf8))
            }
            if path.hasSuffix("/StreamAgentStateUpdates") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/connect+json"])!
                return (resp, frozenStream)
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let host = RemoteHostInstance(
            instanceId: "swift-local-2x-fast",
            hostname: "Swift 2.x Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18810")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)
        let steps = try await client.fetchAllTrajectorySteps(cascadeId: localCid, knownStepCount: 2, isCloud: false)
        XCTAssertEqual(steps.count, 2)
        XCTAssertEqual(steps[1].plannerResponse?.response, "Streamed directly")
        XCTAssertEqual(counter.count(forSuffix: "/LoadTrajectory"), 1, "Must not call LoadTrajectory twice")
        XCTAssertEqual(probe.jsonCount(), 0, "Must skip doomed JSON GetCascadeTrajectorySteps probes")
        XCTAssertEqual(counter.count(forSuffix: "/StreamAgentStateUpdates"), 1)
    }

    func testSwiftCloudAuthoritativeEmptyStreamSkipsLegacyFallback() async throws {
        let cloudCid = "v1/swift-cloud-empty"
        let emptyJson = "{\"update\":{\"conversationId\":\"\(cloudCid)\",\"mainTrajectoryUpdate\":{\"stepsUpdate\":{\"indices\":[],\"totalLength\":0,\"steps\":[]}}}}"
        var streamBytes = Data()
        streamBytes.append(ConnectEnvelope.encode(payload: Data(emptyJson.utf8)))
        streamBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let frozenStream = streamBytes

        let counter = CompatRequestCounter()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            counter.record(path: path)
            if path.hasSuffix("/StreamAgentStateUpdates") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/connect+json"])!
                return (resp, frozenStream)
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let host = RemoteHostInstance(
            instanceId: "swift-cloud-empty-host",
            hostname: "Cloud Host",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18811")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)
        let steps = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, knownStepCount: 0, isCloud: true)
        XCTAssertTrue(steps.isEmpty)
        XCTAssertEqual(counter.count(forSuffix: "/StreamAgentStateUpdates"), 2, "Cloud empty stub on Variant #1 probes Variant #2 backend before settling authoritative empty")
        XCTAssertEqual(counter.count(forSuffix: "/GetCascadeTrajectorySteps"), 0)
        XCTAssertEqual(counter.count(forSuffix: "/LoadTrajectory"), 0)
    }

    func testCloudStreamAgentStateUpdatesDoesNotAbortOnEmptyZeroStubAndTriesBackendVariant() async throws {
        let instanceUuid = "inst-swift-cloud-stub"
        let cloudCascadeId = "v1/default/jetski_remote_agents_3p_devbox/xcode-signing-swift"
        let probe = CompatCloudWakeProbeState()

        let emptyStubFrame = """
        {"update":{"conversationId":"\(cloudCascadeId)","mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":0}}}}
        """
        var emptyStreamBytes = Data()
        emptyStreamBytes.append(ConnectEnvelope.encode(payload: Data(emptyStubFrame.utf8)))
        emptyStreamBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let emptyBoqChunk = "[\"\(emptyStreamBytes.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let realStepsFrame = """
        {"update":{"conversationId":"\(cloudCascadeId)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Xcode签名丢失原因分析"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"根因是自动签名配置被覆盖。"}}]}}}}
        """
        var realStreamBytes = Data()
        realStreamBytes.append(ConnectEnvelope.encode(payload: Data(realStepsFrame.utf8)))
        realStreamBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let realBoqChunk = "[\"\(realStreamBytes.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.34.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let b64Inner = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                let framed = CloudRelayJSPBCodec.decodeBase64Flexible(b64Inner) ?? Data()
                let innerData = framed.count > 5 ? framed.subdata(in: 5..<framed.count) : Data("{}".utf8)
                let innerObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]
                probe.recordLoadPayload(innerObj)
                let isRemoteTag = innerObj["backend"]?.stringValue == "BACKEND_TYPE_REMOTE_AICODE"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data((isRemoteTag ? realBoqChunk : emptyBoqChunk).utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: cloudCascadeId,
            knownStepCount: 2,
            isCloud: true
        )
        XCTAssertEqual(steps.count, 2)
        XCTAssertEqual(steps[0].userInput, "Xcode签名丢失原因分析")
        XCTAssertEqual(steps[1].plannerResponse?.response, "根因是自动签名配置被覆盖。")
        XCTAssertEqual(probe.loadPayloads().count, 2)
        XCTAssertNil(probe.loadPayloads().first?["backend"])
        XCTAssertEqual(probe.loadPayloads().last?["backend"]?.stringValue, "BACKEND_TYPE_REMOTE_AICODE")
    }

    func testDormantCloudTrajectoryRetriesStreamAgentStateUpdatesAfterLoadTrajectoryWake() async throws {
        let instanceUuid = "inst-swift-cloud-wake"
        let cloudCascadeId = "v1/default/jetski_remote_agents_3p_devbox/dormant-swift-wake"
        let state = CompatSendRecoveryProbeState()
        let counter = CompatRequestCounter()

        let emptyStreamBytes = ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream)
        let emptyBoqChunk = "[\"\(emptyStreamBytes.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let wokeFrame = """
        {"update":{"conversationId":"\(cloudCascadeId)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"唤醒云端历史对话"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"云端历史已恢复。"}}]}}}}
        """
        var wokeStreamBytes = Data()
        wokeStreamBytes.append(ConnectEnvelope.encode(payload: Data(wokeFrame.utf8)))
        wokeStreamBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let wokeBoqChunk = "[\"\(wokeStreamBytes.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            counter.record(path: path)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.34.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                let body = state.isWoken(cloudCascadeId) ? wokeBoqChunk : emptyBoqChunk
                return (resp, Data(body.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let rpcPath = arr.count > 1 ? (arr[1].stringValue ?? "") : ""
                if rpcPath.hasSuffix("/LoadTrajectory") {
                    state.markWoken(cloudCascadeId)
                    let okB64 = Data("{}".utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data("[5,\"not_found: trajectory not found\"]".utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: cloudCascadeId,
            knownStepCount: 2,
            isCloud: true
        )
        XCTAssertEqual(steps.count, 2)
        XCTAssertEqual(steps[0].userInput, "唤醒云端历史对话")
        XCTAssertEqual(steps[1].plannerResponse?.response, "云端历史已恢复。")
        XCTAssertGreaterThanOrEqual(counter.count(forSuffix: "/StreamProxyCommand"), 2)
    }

    func testDecodeAgentStateStepsUpdateHandlesAlternativeWrappersAndSnakeCaseSteps() throws {
        let rawJSON = """
        {
          "agentStateUpdate": {
            "mainTrajectory": {
              "trajectory": {
                "total_length": 4,
                "steps": [
                  {"type": "CORTEX_STEP_TYPE_USER_INPUT", "status": "CORTEX_STEP_STATUS_DONE", "user_input": {"items": [{"item": {"text": "为什么进来显示空白"}}]}},
                  {"type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE", "status": "CORTEX_STEP_STATUS_DONE", "planner_response": {"modified_response": "已定位根因并修复"}}
                ]
              }
            }
          }
        }
        """
        let decodedMap = try JSONDecoder().decode([String: JSONValue].self, from: Data(rawJSON.utf8))
        let update = AntigravityRPCClient.decodeAgentStateStepsUpdate(decodedMap, cascadeId: "v1/alt")
        XCTAssertTrue(update.hasMainTrajectoryUpdate)
        XCTAssertEqual(update.totalLength, 4)
        XCTAssertEqual(update.steps.count, 2)
        XCTAssertEqual(update.steps[0].userInput, "为什么进来显示空白")
        XCTAssertEqual(update.steps[1].plannerResponse?.response, "已定位根因并修复")
    }

    func testSwiftCloudStreamRequestsProdUiEmptyMetadataAndConnectGzipAndDecodesPageBounds() async throws {
        let instanceUuid = "inst-swift-prod-ui"
        let cloudCid = "v1/default/jetski_remote_agents_3p_devbox/swift-prod-ui"
        let probe = CompatCloudWakeProbeState()

        // Verify streaming request carries connect-accept-encoding:gzip and NOT accept-encoding:gzip
        let encodedStream = try CloudRelayJSPBCodec.encodeProxyCommandRequest(
            targetInstanceUuid: instanceUuid,
            rpcPath: "/exa.language_server_pb.LanguageServerService/StreamAgentStateUpdates",
            payload: ConnectEnvelope.encode(payload: Data("{\"conversationId\":\"\(cloudCid)\"}".utf8)),
            contentType: "application/connect+json",
            isStreaming: true
        )
        let streamText = (String(data: encodedStream, encoding: .utf8) ?? "").replacingOccurrences(of: "\\/", with: "/")
        XCTAssertTrue(streamText.contains("[\"connect-accept-encoding\",\"gzip\"]"), "Streaming proxy request should advertise connect-accept-encoding:gzip")
        XCTAssertFalse(streamText.contains("[\"accept-encoding\",\"gzip\"]"), "Streaming proxy request must NOT send HTTP accept-encoding:gzip")

        // Verify decodeAgentStateStepsUpdate honors pageBounds.startIndex when indices array is omitted
        let pagedFrame = """
        {"update":{"conversationId":"\(cloudCid)","mainTrajectoryUpdate":{"stepsUpdate":{"pageBounds":{"startIndex":50},"totalLength":52,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Tail 50"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Tail 51"}}]}}}}
        """
        let pagedObj = try JSONDecoder().decode([String: JSONValue].self, from: Data(pagedFrame.utf8))
        let pagedUpdate = AntigravityRPCClient.decodeAgentStateStepsUpdate(pagedObj, cascadeId: cloudCid)
        XCTAssertEqual(pagedUpdate.steps.count, 2)
        XCTAssertEqual(pagedUpdate.steps[0].stepIndex, 50)
        XCTAssertEqual(pagedUpdate.steps[1].stepIndex, 51)

        // Verify live Cloud StreamAgentStateUpdates sends PROD_UI verbosity + empty metadata page bounds
        let okFrame = """
        {"update":{"conversationId":"\(cloudCid)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Fast Cloud load"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Opened in 2s"}}]}}}}
        """
        var streamBytes = Data()
        streamBytes.append(ConnectEnvelope.encode(payload: Data(okFrame.utf8)))
        streamBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let okBoq = "[\"\(streamBytes.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.33.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let b64Inner = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                let framed = CloudRelayJSPBCodec.decodeBase64Flexible(b64Inner) ?? Data()
                let innerData = framed.count > 5 ? framed.subdata(in: 5..<framed.count) : Data("{}".utf8)
                let innerObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]
                probe.recordLoadPayload(innerObj)
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(okBoq.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        let steps = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, knownStepCount: 2, isCloud: true)
        XCTAssertEqual(steps.count, 2)
        let reqPayload = try XCTUnwrap(probe.loadPayloads().first)
        XCTAssertEqual(reqPayload["trajectoryVerbosity"]?.stringValue, "CLIENT_TRAJECTORY_VERBOSITY_PROD_UI")
        XCTAssertEqual(reqPayload["initialGeneratorMetadatasPageBounds"]?.objectValue?["endIndexExclusive"]?.intValue, 0)
        XCTAssertEqual(reqPayload["initialExecutorMetadatasPageBounds"]?.objectValue?["endIndexExclusive"]?.intValue, 0)
    }

    func testSwiftCloudStreamSelfHealsUnknownOptionalFieldsFromDirectJsonError() async throws {
        let instanceUuid = "inst-swift-self-heal"
        let cloudCid = "v1/default/jetski_remote_agents_3p_devbox/swift-older-schema"
        let counter = CompatRequestCounter()

        let okFrame = """
        {"update":{"conversationId":"\(cloudCid)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0],"totalLength":1,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Swift self-healed"}}]}}}}
        """
        var okStream = Data()
        okStream.append(ConnectEnvelope.encode(payload: Data(okFrame.utf8)))
        okStream.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let okBoq = "[\"\(okStream.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            counter.record(path: path)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"Older Mac\",\"2.26.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let b64Inner = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                let framed = CloudRelayJSPBCodec.decodeBase64Flexible(b64Inner) ?? Data()
                let innerData = framed.count > 5 ? framed.subdata(in: 5..<framed.count) : Data("{}".utf8)
                let innerObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]
                let rejected = ["initialGeneratorMetadatasPageBounds", "initialExecutorMetadatasPageBounds", "trajectoryVerbosity"]
                    .first(where: { innerObj[$0] != nil })
                if let rejected {
                    let errJson = "{\"code\":\"invalid_argument\",\"message\":\"unknown field \\\"\(rejected)\\\"\"}"
                    let errB64 = Data(errJson.utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data("[\"\(errB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(okBoq.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "Older Mac",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        let steps = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, knownStepCount: 1, isCloud: true)
        XCTAssertEqual(steps.count, 1)
        XCTAssertEqual(steps[0].userInput, "Swift self-healed")
        XCTAssertEqual(counter.count(forSuffix: "/StreamProxyCommand"), 4)
    }

    func testSwiftCloudStreamGrpcWeb80TrailerAndInnerHeaderErrorAndPreservesCloudDiagnostics() async throws {
        // 1. Inner header error capture in CloudRelayJSPBStreamParser
        var headerParser = CloudRelayJSPBStreamParser()
        let innerErrBytes = Data("[[null,[[\":status\",\"503\"],[\"grpc-status\",\"14\"],[\"grpc-message\",\"relay%20overloaded\"]]]]".utf8)
        XCTAssertTrue(headerParser.feed(innerErrBytes).isEmpty)
        if case let .httpError(statusCode, body)? = headerParser.lastInnerHeaderError() {
            XCTAssertEqual(statusCode, 503)
            XCTAssertEqual(body, "relay overloaded")
        } else {
            XCTFail("Expected HTTP 503 inner header error")
        }

        // 2. gRPC-Web 0x80 trailer inside StreamProxyCommand surfaces true 500 error over local 404 fallback
        let instanceUuid = "inst-swift-grpc-80"
        let cloudCid = "v1/default/jetski_remote_agents_3p_devbox/swift-grpc-diag"
        let counter = CompatRequestCounter()
        let probe = CompatTrajectoryProbeState()

        let grpcTrailer = ConnectEnvelope.encode(
            payload: Data("grpc-status: 13\r\ngrpc-message: remote%20agent%20proxy%20failed\r\n".utf8),
            flags: .grpcWebTrailer
        )
        let grpcBoq = "[\"\(grpcTrailer.base64EncodedString())\",[[\"content-type\",\"application/grpc-web+json\"]]]"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            counter.record(path: path)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.33.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(grpcBoq.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let bodyText = String(data: bodyData, encoding: .utf8) ?? ""
                if bodyText.contains("application/proto") {
                    probe.recordProto()
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data("[5,\"not_found: trajectory not found\"]".utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        _ = try await client.resolveCloudRelayInstance()
        XCTAssertEqual(counter.count(forSuffix: "/ListInstances"), 1)

        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, knownStepCount: 10, isCloud: true)
            XCTFail("Expected Cloud gRPC-Web 500 error to be thrown")
        } catch let AntigravityRPCError.httpError(code, body) {
            XCTAssertEqual(code, 500, "Must preserve gRPC-Web 0x80 internal error instead of local 404")
            XCTAssertTrue(body.contains("remote agent proxy failed"), "Unexpected body: \(body)")
        }
        XCTAssertEqual(probe.protoCount(), 0, "Cloud fallback must NOT invoke Binary Protobuf Fallback B")
        XCTAssertEqual(counter.count(forSuffix: "/ListInstances"), 1, "Must NOT trigger extra ListInstances refresh on Cloud trajectory 404/500")
    }

    func testSwiftStreamProxyCommandDisablesHttp3AndDecompressesRealGzipConnectFrame() async throws {
        let instanceUuid = "inst-swift-http3-gzip"
        let cloudCid = "v1/default/jetski_remote_agents_3p_devbox/swift-gzip"
        let gzippedJsonB64 = "H4sIAAAAAAACA13OwWrDMAwG4FcJOmdkZbfcRptDYLShcWBjFOPFSuausY2lZO1C3n0Ogw2mixD6kP4ZRq8VI+QztM5OGEixcbbUkMO0yTR2arxwdkamDyMDDo5Rqh4tk3zwUuP05q4ZfZqO7/ov4yGFQRkrgjpjyy7cmt/7xOjpbzRWmxYJ8tf7UwrsWF2e0Pb8Dvkm/cFxNwPffPSwPRxF8SxrUVRSvFSFbOriKMt91QhYueKR/rFaPIqmlrvDvohkJAyl9SOvzxmvscMOWzf4gESokzV+snXWxuBJF9SAsCynJdY3EAPSNiYBAAA="
        let gzippedBytes = try XCTUnwrap(Data(base64Encoded: gzippedJsonB64))
        var compressedStream = Data()
        compressedStream.append(ConnectEnvelope.encode(payload: gzippedBytes, flags: .compressed))
        compressedStream.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let boqBody = "[\"\(compressedStream.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        final class StreamReqCapture: @unchecked Sendable {
            private let lock = NSLock()
            var assumesHttp3: Bool? = nil
            var cachePolicy: URLRequest.CachePolicy? = nil
            func record(_ req: URLRequest) {
                lock.lock()
                #if os(iOS) || os(macOS)
                assumesHttp3 = req.assumesHTTP3Capable
                #endif
                cachePolicy = req.cachePolicy
                lock.unlock()
            }
            func snapshot() -> (Bool?, URLRequest.CachePolicy?) {
                lock.lock()
                defer { lock.unlock() }
                return (assumesHttp3, cachePolicy)
            }
        }
        let capture = StreamReqCapture()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.33.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                capture.record(req)
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(boqBody.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)

        let steps = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, knownStepCount: 1, isCloud: true)
        XCTAssertEqual(steps.count, 1)
        XCTAssertEqual(steps[0].userInput, "Decompressed gzip Connect frame")
        let (http3Capable, cachePolicy) = capture.snapshot()
        XCTAssertEqual(cachePolicy, .reloadIgnoringLocalCacheData)
        #if os(iOS) || os(macOS)
        XCTAssertEqual(http3Capable, false, "StreamProxyCommand must disable HTTP/3 QUIC on Apple platforms to avoid proxy stalls")
        #endif
    }

    func testSwiftCloudPath2ShortCircuitsTimeoutAndLocalRelayPreservesTailStepsOnTimeout() async throws {
        // 1. Cloud Path 2 short-circuits URLError(.timedOut) without cascading into LoadTrajectory / GetCascadeTrajectory
        let instanceUuid = "inst-swift-timeout-short"
        let cloudCid = "v1/default/jetski_remote_agents_3p_devbox/swift-timeout-short"
        let cloudCounter = CompatRequestCounter()

        let cloudSession = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            cloudCounter.record(path: path)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.33.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data("[null,[[\"grpc-status\",\"12\"],[\"grpc-message\",\"unimplemented\"]]]".utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let bodyText = String(data: bodyData, encoding: .utf8) ?? ""
                if bodyText.contains("GetCascadeTrajectorySteps") {
                    cloudCounter.record(path: "/inner/GetCascadeTrajectorySteps")
                    throw URLError(.timedOut)
                }
                if bodyText.contains("LoadTrajectory") {
                    cloudCounter.record(path: "/inner/LoadTrajectory")
                }
                if bodyText.contains("GetCascadeTrajectory\"") {
                    cloudCounter.record(path: "/inner/GetCascadeTrajectory")
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data())
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let cloudClient = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: cloudSession
        )
        await cloudClient.setAllowCloudDesktopRelayFallback(true)
        _ = try await cloudClient.resolveCloudRelayInstance()

        do {
            _ = try await cloudClient.fetchAllTrajectorySteps(cascadeId: cloudCid, knownStepCount: 15, isCloud: true)
            XCTFail("Expected URLError.timedOut to be thrown")
        } catch let err as URLError {
            XCTAssertEqual(err.code, .timedOut)
        }
        XCTAssertEqual(cloudCounter.count(forSuffix: "/inner/GetCascadeTrajectorySteps"), 1)
        XCTAssertEqual(cloudCounter.count(forSuffix: "/inner/LoadTrajectory"), 0)
        XCTAssertEqual(cloudCounter.count(forSuffix: "/inner/GetCascadeTrajectory"), 0)

        // 2. Local Cloud Relay preserves painted 32 tail steps when full 0..60 ProxyCommand times out
        let localCid = "local-swift-big-relay"
        let localCounter = CompatRequestCounter()
        var tailBinary = Data()
        for i in 0..<32 {
            var stepPayload = Data()
            stepPayload.append(encodeVarintField(1, value: 15)) // PLANNER_RESPONSE
            stepPayload.append(encodeVarintField(4, value: 3))  // DONE
            stepPayload.append(encodeLengthField(20, payload: encodeStringField(1, string: "Tail reply #\(i)")))
            tailBinary.append(encodeLengthField(1, payload: stepPayload))
        }
        let tailB64 = tailBinary.base64EncodedString()

        let localSession = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            localCounter.record(path: path)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"MacBook Pro\",\"2.33.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data("[null,[[\"grpc-status\",\"12\"],[\"grpc-message\",\"unimplemented\"]]]".utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let bodyText = (String(data: bodyData, encoding: .utf8) ?? "").replacingOccurrences(of: "\\/", with: "/")
                if bodyText.contains("application/proto") {
                    let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                    let innerB64 = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                    let innerBytes = CloudRelayJSPBCodec.decodeBase64Flexible(innerB64) ?? Data()
                    var startIdx = 0
                    var cursor = 0
                    while cursor < innerBytes.count {
                        guard let tag = ProtobufStepCodec.readVarint(from: innerBytes, offset: &cursor) else { break }
                        let fn = Int(tag >> 3)
                        let wt = Int(tag & 0x07)
                        if wt == 0 {
                            guard let v = ProtobufStepCodec.readVarint(from: innerBytes, offset: &cursor) else { break }
                            if fn == 2 { startIdx = Int(v) }
                        } else if wt == 2 {
                            guard let len = ProtobufStepCodec.readVarint(from: innerBytes, offset: &cursor) else { break }
                            cursor += Int(len)
                        } else {
                            break
                        }
                    }
                    if startIdx >= 20 {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                        return (resp, Data("[\"\(tailB64)\",[[\"content-type\",\"application/proto\"]]]".utf8))
                    }
                    throw URLError(.timedOut)
                }
                localCounter.record(path: "/inner/jsonFallback")
                let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data())
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let localClient = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: localSession
        )
        _ = try await localClient.resolveCloudRelayInstance()

        let steps = try await localClient.fetchAllTrajectorySteps(
            cascadeId: localCid,
            knownStepCount: 60,
            isCloud: false,
            onPartialSteps: { _ in }
        )
        XCTAssertEqual(steps.count, 32, "Must preserve 32 tail steps when full 0..60 ProxyCommand times out")
        XCTAssertEqual(localCounter.count(forSuffix: "/StreamProxyCommand"), 1, "Must try compact StreamAgentStateUpdates before returning preserved tail")
        XCTAssertEqual(localCounter.count(forSuffix: "/inner/jsonFallback"), 0, "Must NOT discard tail steps and burn Path 2 JSON")
    }

    func testSwiftTunnelUnavailableMarksDeadAndAbortsWithoutVariant2OrPath2AndResistsListInstancesResurrection() async throws {
        let boqTunnelNotFound = "[,[9,\"tunnel not found\",[[\"type.googleapis.com/google.rpc.ErrorInfo\",[\"TUNNEL_UNAVAILABLE\",\"cloudcode-pa.googleapis.com\"]]]]]"
        XCTAssertTrue(
            ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: 400, body: boqTunnelNotFound),
            "TUNNEL_UNAVAILABLE / tunnel not found must be classified as dead/unregistered instance"
        )

        let deadUuid = "a1b2c3d4-dead-4000-8000-000000000001"
        let healthyUuid = "d25a1fd8-good-4000-8000-000000000002"
        let cloudCid = "e996e1b8-59ba-4636-a766-87ad00000001"
        let counter = CompatRequestCounter()

        let okFrame = """
        {"update":{"conversationId":"\(cloudCid)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Load quickly"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Loaded from healthy peer"}}]}}}}
        """
        var streamBytes = Data()
        streamBytes.append(ConnectEnvelope.encode(payload: Data(okFrame.utf8)))
        streamBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let okBoq = "[\"\(streamBytes.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(deadUuid)\",[\"Dead Mac\",\"2.34.0\",true],1,[1740000000,0]],[\"\(healthyUuid)\",[\"Healthy Mac\",\"2.34.0\",true],1,[1740000001,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
            let target = arr.first?.stringValue ?? ""
            if path.hasSuffix("/StreamProxyCommand") {
                counter.record(path: "/stream/\(target)")
                if target == deadUuid {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data(boqTunnelNotFound.utf8))
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(okBoq.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                counter.record(path: "/proxy/\(target)")
                if target == deadUuid {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data(boqTunnelNotFound.utf8))
                }
                let okB64 = Data("{\"workspaceInfos\":[]}".utf8).base64EncodedString()
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: deadUuid,
                hostname: "Dead Mac",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(deadUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)
        _ = try await client.resolveCloudRelayInstance()

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: cloudCid,
            knownStepCount: 2,
            isCloud: true
        )
        XCTAssertEqual(steps.count, 2, "Must fail over cleanly to healthy peer and return Cloud steps")
        XCTAssertEqual(steps[1].plannerResponse?.response, "Loaded from healthy peer")
        XCTAssertEqual(counter.count(forSuffix: "/stream/\(deadUuid)"), 1, "Dead tunnel HTTP 400 TUNNEL_UNAVAILABLE must NOT retry Variant #2")
        XCTAssertEqual(counter.count(forSuffix: "/proxy/\(deadUuid)"), 0, "Dead tunnel must abort immediately and NEVER fall through to Path 2 ProxyCommand")
        XCTAssertEqual(counter.count(forSuffix: "/stream/\(healthyUuid)"), 1)

        // Subsequent federated refresh with stale ListInstances must NOT resurrect deadUuid during cooldown
        _ = try await client.fetchFederatedWorkspacesAndSummaries(includeCloud: false, includeJetboxSnapshot: false)
        XCTAssertEqual(counter.count(forSuffix: "/proxy/\(deadUuid)"), 0, "Stale ListInstances must NOT resurrect dead tunnel inside cooldown window")
    }

    func testSwiftChunkedStreamLargePayloadSingleRttFallbackAndParentCancellation() async throws {
        final class ProbeBox: @unchecked Sendable {
            private let lock = NSLock()
            private var initialBoundsPresent: Bool = false

            func recordAttempt(hasInitialBounds: Bool) {
                lock.lock()
                defer { lock.unlock() }
                if hasInitialBounds {
                    initialBoundsPresent = true
                }
            }

            func sawInitialBounds() -> Bool {
                lock.lock()
                defer { lock.unlock() }
                return initialBoundsPresent
            }
        }

        let instanceUuid = "a1b2c3d4-fast-4000-8000-000000000001"
        let cloudCid = "47c64272-a9c9-4550-bff8-eedc26f4e897"
        let counter = CompatRequestCounter()
        let probeBox = ProbeBox()

        // Build a ~220KB uncompressed Connect-RPC JSON frame to verify chunked URLSessionDataDelegate
        // + contiguous bulk CloudRelayJSPBStreamParser + fast Base64 decode path in a SINGLE RTT.
        let largeBody = String(repeating: "AntigravityChunkStreamFastPath ", count: 7_000)
        let fullFrame = """
        {"update":{"conversationId":"\(cloudCid)","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[0,1],"totalLength":2,"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Initial prompt"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"\(largeBody)"}}]}}}}
        """
        var fullBytes = Data()
        fullBytes.append(ConnectEnvelope.encode(payload: Data(fullFrame.utf8)))
        fullBytes.append(ConnectEnvelope.encode(payload: Data("{}".utf8), flags: .endStream))
        let fullBoq = "[\"\(fullBytes.base64EncodedString())\",[[\"content-type\",\"application/connect+json\"]]]"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            counter.record(path: path)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(instanceUuid)\",[\"Mac Mini\",\"2.34.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/GetConversation") {
                // Simulate direct OnePlatform unavailable so Relay fallback is exercised.
                let resp = HTTPURLResponse(url: req.url!, statusCode: 403, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, Data("permission_denied".utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let b64Inner = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                let framed = CloudRelayJSPBCodec.decodeBase64Flexible(b64Inner) ?? Data()
                let innerData = framed.count > 5 ? framed.subdata(in: 5..<framed.count) : Data("{}".utf8)
                let innerObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]
                probeBox.recordAttempt(hasInitialBounds: innerObj["initialStepsPageBounds"] != nil)
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(fullBoq.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instanceUuid,
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instanceUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)
        _ = try await client.resolveCloudRelayInstance()

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: cloudCid,
            knownStepCount: 0,
            isCloud: true,
            onPartialSteps: { _ in }
        )
        XCTAssertFalse(probeBox.sawInitialBounds(), "Relay fallback for knownStepCount=0 must NOT send a 2-RTT [0, 1) metadata probe")
        XCTAssertEqual(steps.count, 2, "Must decode 220KB+ chunked frame in a single RTT")
        XCTAssertEqual(steps[1].plannerResponse?.response.count, largeBody.count)
        XCTAssertEqual(counter.count(forSuffix: "/StreamProxyCommand"), 1)

        // Verify cancelling parent Task during readAgentStateSnapshotOnce throws CancellationError immediately
        let parentTask = Task<[CascadeStep], Error> {
            try await client.fetchAllTrajectorySteps(
                cascadeId: cloudCid,
                knownStepCount: 0,
                isCloud: true,
                onPartialSteps: { _ in }
            )
        }
        parentTask.cancel()
        do {
            _ = try await parentTask.value
            XCTFail("Expected CancellationError when parent Task is cancelled")
        } catch is CancellationError {
            // Expected immediate structured cancellation propagation
        }
    }

    func testDirectOnePlatformCloudGetConversationFastPathAndOfflineMacMini() async throws {
        func pbFieldLen(_ fieldNum: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((fieldNum << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbFieldVarint(_ fieldNum: Int, _ value: Int) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((fieldNum << 3) | 0)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, value))))
            return out
        }
        func makePlannerStep(_ text: String) -> Data {
            var planner = Data()
            planner.append(pbFieldLen(1, Data(text.utf8)))
            var step = Data()
            step.append(pbFieldVarint(1, 15)) // PLANNER_RESPONSE
            step.append(pbFieldVarint(4, 3))  // DONE
            step.append(pbFieldLen(20, planner))
            return step
        }
        func makeGetConversationResponse(
            conversationId: String,
            indices: [Int],
            stepTexts: [String],
            totalLength: Int,
            nextPageToken: String = ""
        ) -> Data {
            var packedIndices = Data()
            for idx in indices {
                packedIndices.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(idx)))
            }
            var stepsUpdate = Data()
            stepsUpdate.append(pbFieldLen(1, packedIndices))
            for text in stepTexts {
                stepsUpdate.append(pbFieldLen(2, makePlannerStep(text)))
            }
            stepsUpdate.append(pbFieldVarint(3, totalLength))
            let mainTraj = pbFieldLen(1, stepsUpdate)
            let agentStateUpdate = pbFieldLen(7, mainTraj)
            var resp = Data()
            resp.append(pbFieldLen(1, Data(conversationId.utf8)))
            resp.append(pbFieldLen(2, agentStateUpdate))
            if !nextPageToken.isEmpty {
                resp.append(pbFieldLen(3, Data(nextPageToken.utf8)))
            }
            resp.append(pbFieldLen(4, Data("resume-tok-1".utf8)))
            return resp
        }

        final class DirectCloudBox: @unchecked Sendable {
            private let lock = NSLock()
            private var seenHosts: [String] = []
            private var seenConvIds: [String] = []
            private var seenPageTokens: [String] = []
            private var partialCounts: [Int] = []

            func record(host: String, convId: String, pageToken: String) {
                lock.lock()
                seenHosts.append(host)
                seenConvIds.append(convId)
                seenPageTokens.append(pageToken)
                lock.unlock()
            }
            func recordPartial(_ count: Int) {
                lock.lock()
                partialCounts.append(count)
                lock.unlock()
            }
            func snapshot() -> (hosts: [String], convIds: [String], tokens: [String], partials: [Int]) {
                lock.lock()
                defer { lock.unlock() }
                return (seenHosts, seenConvIds, seenPageTokens, partialCounts)
            }
        }

        @Sendable
        func decodeRequestFields(_ data: Data) -> (convId: String, pageToken: String) {
            var offset = 0
            var cid = ""
            var token = ""
            while offset < data.count {
                guard let tag = ProtobufStepCodec.readVarint(from: data, offset: &offset) else { break }
                let field = Int(tag >> 3)
                let wire = Int(tag & 0x07)
                if wire == 2 {
                    guard let len = ProtobufStepCodec.readVarint(from: data, offset: &offset) else { break }
                    let n = Int(len)
                    guard offset + n <= data.count else { break }
                    let sub = data.subdata(in: offset..<(offset + n))
                    offset += n
                    let s = String(decoding: sub, as: UTF8.self)
                    if field == 1 { cid = s }
                    if field == 2 { token = s }
                } else if wire == 0 {
                    _ = ProtobufStepCodec.readVarint(from: data, offset: &offset)
                } else {
                    break
                }
            }
            return (cid, token)
        }

        let bareCid = "47c64272-a9c9-4550-bff8-eedc26f4e897"
        let qualifiedCid = "v1/default/jetski_remote_agents_3p_devbox/\(bareCid)"
        let counter = CompatRequestCounter()
        let box = DirectCloudBox()

        let page0Bytes = makeGetConversationResponse(
            conversationId: qualifiedCid,
            indices: [2, 3],
            stepTexts: ["Latest step 2", "Latest step 3"],
            totalLength: 4,
            nextPageToken: "page-older-1"
        )
        let page1Bytes = makeGetConversationResponse(
            conversationId: qualifiedCid,
            indices: [0, 1],
            stepTexts: ["Older step 0", "Older step 1"],
            totalLength: 4,
            nextPageToken: ""
        )

        let session = makeMockSession { req in
            let host = req.url?.host ?? ""
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            counter.record(path: path)
            if path.hasSuffix("/GetConversation") {
                let parsed = decodeRequestFields(bodyData)
                box.record(host: host, convId: parsed.convId, pageToken: parsed.pageToken)
                if parsed.convId == bareCid {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, Data("Interaction not found".utf8))
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, parsed.pageToken == "page-older-1" ? page1Bytes : page0Bytes)
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("Mac mini offline".utf8))
        }

        // Note: Do NOT resolve any Mac mini Relay instance — direct OnePlatform must work even when Mac mini is offline!
        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "offline-mac-mini",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-mini")!,
                isOnline: false
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: bareCid,
            knownStepCount: 0,
            isCloud: true,
            onPartialSteps: { partial in
                box.recordPartial(partial.count)
            }
        )

        let snap = box.snapshot()
        XCTAssertTrue(snap.hosts.allSatisfy { $0 == "aicode.clients6.google.com" }, "Must route directly to aicode.clients6.google.com")
        XCTAssertEqual(snap.convIds, [qualifiedCid, qualifiedCid], "Must prioritize qualified devbox prefix on first attempt and backfill older page")
        XCTAssertEqual(snap.tokens, ["", "page-older-1"])
        XCTAssertEqual(snap.partials, [2], "Page 0 latest steps must paint immediately before older page backfill completes")
        XCTAssertEqual(steps.map(\.stepIndex), [0, 1, 2, 3])
        XCTAssertEqual(steps.last?.plannerResponse?.response, "Latest step 3")
        XCTAssertEqual(counter.count(forSuffix: "/StreamProxyCommand"), 0, "Must completely bypass Mac mini Relay tunnel")
        XCTAssertEqual(counter.count(forSuffix: "/ProxyCommand"), 0)

        // Verify HTTP 400 with binary `google.rpc.Status` on devbox prefix falls through to `3p/` prefix cleanly.
        let bareCid2 = "cd4cb8a2-4e28-485b-a2f9-3a2500000001"
        let altQualifiedCid = "v1/default/jetski_remote_agents_3p/\(bareCid2)"
        let page400Recovery = makeGetConversationResponse(
            conversationId: altQualifiedCid,
            indices: [0],
            stepTexts: ["Recovered after HTTP 400"],
            totalLength: 1
        )
        var rpcStatus400 = Data()
        rpcStatus400.append(pbFieldVarint(1, 3)) // INVALID_ARGUMENT
        rpcStatus400.append(pbFieldLen(2, Data("invalid conversation_id prefix".utf8)))
        let rpcStatus400Bytes = rpcStatus400
        XCTAssertEqual(ProtobufStepCodec.extractGoogleRpcStatusMessage(from: rpcStatus400Bytes), "invalid conversation_id prefix")

        let box400 = DirectCloudBox()
        let session400 = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/GetConversation") {
                let parsed = decodeRequestFields(bodyData)
                box400.record(host: req.url?.host ?? "", convId: parsed.convId, pageToken: parsed.pageToken)
                if parsed.convId.contains("3p_devbox") {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, rpcStatus400Bytes)
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, page400Recovery)
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("Mac mini offline".utf8))
        }
        let client400 = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "offline-mac-mini",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-mini")!,
                isOnline: false
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session400
        )
        let recoveredSteps = try await client400.fetchAllTrajectorySteps(cascadeId: bareCid2, isCloud: true)
        XCTAssertEqual(recoveredSteps.count, 1)
        XCTAssertEqual(recoveredSteps[0].plannerResponse?.response, "Recovered after HTTP 400")
        XCTAssertEqual(
            box400.snapshot().convIds,
            ["v1/default/jetski_remote_agents_3p_devbox/\(bareCid2)", altQualifiedCid]
        )
    }

    func testDirectOnePlatformCloudAllOpsOfflineMacMini() async throws {
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbVarint(_ field: Int, _ val: Int) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, val))))
            return out
        }

        let cloudProjId = "proj-pocket-ag"
        let bareCid = "aa11bb22-cc33-44dd-ee55-ff6677889900"
        let qualifiedCid = "v1/default/jetski_remote_agents_3p_devbox/\(bareCid)"
        let triggerId = "trg-nightly-1"

        // Build ListProjectsResponse
        var projMsg = Data()
        projMsg.append(pbLen(1, Data(cloudProjId.utf8)))
        projMsg.append(pbLen(2, Data("PocketAntigravity".utf8)))
        let listProjectsResp = pbLen(1, projMsg)

        // Build ListConversationsResponse
        var tsMsg = Data()
        tsMsg.append(pbVarint(1, 1_740_000_100))
        var wsMsg = Data()
        wsMsg.append(pbLen(1, Data("cloud://venciallee/PocketAntigravity".utf8)))
        wsMsg.append(pbLen(4, Data("main".utf8)))
        var convMsg = Data()
        convMsg.append(pbLen(1, Data("App Bug Report and Feedback".utf8)))
        convMsg.append(pbVarint(2, 42)) // step_count
        convMsg.append(pbLen(3, tsMsg))
        convMsg.append(pbLen(4, Data(qualifiedCid.utf8)))
        convMsg.append(pbVarint(5, 1)) // IDLE
        convMsg.append(pbLen(9, wsMsg))
        let listConvsResp = pbLen(1, convMsg)

        // Build ListTriggersResponse
        var trigMsg = Data()
        trigMsg.append(pbLen(1, Data(triggerId.utf8)))
        trigMsg.append(pbVarint(3, 1)) // ACTIVE
        trigMsg.append(pbLen(4, Data("Nightly Triage".utf8)))
        trigMsg.append(pbLen(5, Data("Review open issues".utf8)))
        trigMsg.append(pbLen(13, Data("Daily at 09:00".utf8)))
        trigMsg.append(pbLen(15, Data(cloudProjId.utf8)))
        let listTriggersResp = pbLen(1, trigMsg)

        // Build StartCascadeResponse & SendUserCascadeMessageResponse
        let startResp = pbLen(1, Data(qualifiedCid.utf8))
        let sendResp = pbLen(1, Data(qualifiedCid.utf8))
        let listProjectsSafetyBase64 = Data(listProjectsResp.base64EncodedString().utf8)
        let unsafeTrustedDomainStatus = pbVarint(1, 3) + pbLen(2, Data("Request unsafe for trusted domain: aicode.clients6.google.com".utf8))
        let badOriginStatus = pbVarint(1, 3) + pbLen(2, Data("Bad request: Origin doesn't match Host for XD3.".utf8))

        final class OpTracker: @unchecked Sendable {
            private let lock = NSLock()
            private var methods: [String] = []
            private var sendBodySize: Int = 0
            func record(_ method: String, bodySize: Int = 0) {
                lock.lock()
                methods.append(method)
                if method == "SendUserCascadeMessage" { sendBodySize = bodySize }
                lock.unlock()
            }
            func snapshot() -> (methods: [String], sendBodySize: Int) {
                lock.lock()
                defer { lock.unlock() }
                return (methods, sendBodySize)
            }
        }

        let tracker = OpTracker()
        let counter = CompatRequestCounter()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            counter.record(path: path)
            if req.url?.host == "aicode.clients6.google.com" {
                // Simulate real Google ESF trusted-domain security rules:
                // 1) Binary `application/x-protobuf` + SAPISIDHASH MUST send `X-Goog-Encode-Response-If-Executable: base64`
                // 2) Sending `X-Origin` to `aicode.clients6.google.com` fails XD3 origin check.
                let safetyReq = req.value(forHTTPHeaderField: "X-Goog-Encode-Response-If-Executable")?.lowercased()
                if safetyReq != "base64" {
                    let bad = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (bad, unsafeTrustedDomainStatus)
                }
                if req.value(forHTTPHeaderField: "X-Origin") != nil {
                    let bad = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (bad, badOriginStatus)
                }
                let rpc = (path as NSString).lastPathComponent
                tracker.record(rpc, bodySize: bodyData.count)
                let ok = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                let okSafetyBase64 = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: "HTTP/1.1",
                    headerFields: [
                        "Content-Type": "text/plain",
                        "X-Goog-Safety-Encoding": "base64",
                        "X-Goog-Safety-Content-Type": "application/x-protobuf"
                    ]
                )!
                switch rpc {
                // Return safety-encoded base64 on ListProjects to verify ESF `X-Goog-Safety-Encoding: base64` unwrapping.
                case "ListProjects": return (okSafetyBase64, listProjectsSafetyBase64)
                case "ListConversations": return (ok, listConvsResp)
                case "ListTriggers": return (ok, listTriggersResp)
                case "RunTrigger", "DeleteTrigger", "CancelCascade": return (ok, Data())
                case "StartCascade": return (ok, startResp)
                case "SendUserCascadeMessage": return (ok, sendResp)
                default: break
                }
            }
            let offline = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (offline, Data("Mac mini offline".utf8))
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "offline-mac-mini",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-mini")!,
                isOnline: false
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )

        let federated = try await client.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true
        )
        XCTAssertTrue(federated.cloudSucceeded)
        XCTAssertEqual(federated.cloudProjects.map(\.id), [cloudProjId])
        XCTAssertEqual(federated.summaries.map(\.cascadeId), [qualifiedCid])
        XCTAssertEqual(federated.summaries.first?.title, "App Bug Report and Feedback")
        XCTAssertEqual(federated.summaries.first?.stepCount, 42)

        let automations = try await client.listAutomations()
        XCTAssertEqual(automations.count, 1)
        XCTAssertEqual(automations[0].id, triggerId)
        XCTAssertEqual(automations[0].originInstanceUuid, "cloud:aicode")

        try await client.triggerAutomationNow(automationId: triggerId, instanceUuidOverride: "cloud:aicode")
        try await client.deleteAutomation(automationId: triggerId, instanceUuidOverride: "cloud:aicode")

        let startedId = try await client.startCascade(
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            initialPrompt: "Hello Cloud",
            modelId: "MODEL_PLACEHOLDER_M37",
            cloudProjectId: cloudProjId,
            isCloud: true
        )
        XCTAssertEqual(startedId, qualifiedCid)

        let photo = ComposerAttachmentChip(
            id: "img-1",
            kind: .imageScreenshot,
            label: "bug.png",
            targetUri: "attachment://img-1",
            mimeType: "image/png",
            inlineBase64Data: Data([0x89, 0x50, 0x4E, 0x47]).base64EncodedString()
        )
        try await client.sendUserCascadeMessage(
            cascadeId: bareCid,
            message: "Inspect screenshot",
            attachments: [photo],
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: true
        )
        try await client.cancelCascadeInvocation(cascadeId: bareCid)

        let snap = tracker.snapshot()
        XCTAssertTrue(snap.methods.contains("ListProjects"))
        XCTAssertTrue(snap.methods.contains("ListConversations"))
        XCTAssertTrue(snap.methods.contains("ListTriggers"))
        XCTAssertTrue(snap.methods.contains("RunTrigger"))
        XCTAssertTrue(snap.methods.contains("DeleteTrigger"))
        XCTAssertTrue(snap.methods.contains("StartCascade"))
        XCTAssertTrue(snap.methods.contains("SendUserCascadeMessage"))
        XCTAssertTrue(snap.methods.contains("CancelCascade"))
        XCTAssertGreaterThan(snap.sendBodySize, 20, "Must encode prompt + photo media + model override")
        XCTAssertEqual(counter.count(forSuffix: "/ProxyCommand"), 0, "All Cloud ops must bypass Mac mini Relay")
        XCTAssertEqual(counter.count(forSuffix: "/StreamProxyCommand"), 0)
    }

    func testCloudRelay404FastPeerFailoverAndBareUuidCloudRecovery() async throws {
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbVarint(_ field: Int, _ val: Int) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, val))))
            return out
        }
        func makePlannerStep(_ text: String) -> Data {
            var step = Data()
            step.append(pbVarint(1, 15))
            step.append(pbVarint(4, 3))
            step.append(pbLen(20, pbLen(1, Data(text.utf8))))
            return step
        }
        let localStepsProto = pbLen(1, makePlannerStep("Loaded from peer window"))
        let bareCloudCid = "8b6832f4-c9e9-41c2-9a1b-9aee00000001"
        let qualifiedCloudCid = "v1/default/jetski_remote_agents_3p_devbox/\(bareCloudCid)"

        var packedIdx = Data()
        packedIdx.append(contentsOf: ProtobufStepCodec.encodeVarint(0))
        var stepsUpdate = Data()
        stepsUpdate.append(pbLen(1, packedIdx))
        stepsUpdate.append(pbLen(2, makePlannerStep("Recovered via Direct Cloud")))
        stepsUpdate.append(pbVarint(3, 1))
        var cloudResp = Data()
        cloudResp.append(pbLen(1, Data(qualifiedCloudCid.utf8)))
        cloudResp.append(pbLen(2, pbLen(7, pbLen(1, stepsUpdate))))
        let cloudRespBytes = cloudResp

        final class FailoverTracker: @unchecked Sendable {
            private let lock = NSLock()
            private var wrongWindowCalls: [String] = []
            private var streamProxyCalls: Int = 0
            private var directCloudCalls: Int = 0
            func recordWrong(_ tag: String) {
                lock.lock(); wrongWindowCalls.append(tag); lock.unlock()
            }
            func recordStream() {
                lock.lock(); streamProxyCalls += 1; lock.unlock()
            }
            func recordDirectCloud() {
                lock.lock(); directCloudCalls += 1; lock.unlock()
            }
            func snapshot() -> (wrong: [String], stream: Int, directCloud: Int) {
                lock.lock(); defer { lock.unlock() }
                return (wrongWindowCalls, streamProxyCalls, directCloudCalls)
            }
        }

        let tracker = FailoverTracker()
        let instWrong = "inst-wrong-window"
        let instRight = "inst-right-window"
        let localCid = "local-on-right-window"

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(instWrong)",["MacMini-local","2.34.0",true],1,[1740000000,0]],["\(instRight)",["MacMini-local","2.34.0",true],1,[1740000000,0]]],5]
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(body.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                tracker.recordStream()
                let resp = HTTPURLResponse(url: req.url!, statusCode: 500, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data())
            }
            if path.hasSuffix("/GetConversation") {
                tracker.recordDirectCloud()
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, cloudRespBytes)
            }
            if path.hasSuffix("/ProxyCommand"),
               let arr = try? JSONSerialization.jsonObject(with: bodyData) as? [Any],
               arr.count >= 4,
               let targetUuid = arr[0] as? String,
               let rpcPath = arr[1] as? String,
               let payloadB64 = arr[2] as? String,
               let headersArr = arr[3] as? [[String]] {
                let isProto = headersArr.contains { pair in
                    pair.count >= 2 && pair[0].lowercased() == "content-type" && pair[1].lowercased().contains("application/proto")
                }
                let innerBytes = Data(base64Encoded: payloadB64) ?? Data()
                let innerStr = String(decoding: innerBytes, as: UTF8.self)
                let method = (rpcPath as NSString).lastPathComponent
                if targetUuid == instWrong {
                    tracker.recordWrong("\(method):\(isProto ? "proto" : "json")")
                    let errPayload = Data("""
                    {"code":"not_found","message":"trajectory not found"}
                    """.utf8).base64EncodedString()
                    let jspb = """
                    ["\(errPayload)",[["content-type","application/json"]],404]
                    """
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data(jspb.utf8))
                }
                if targetUuid == instRight && method == "GetCascadeTrajectorySteps" && innerStr.contains(localCid) {
                    let okPayload = localStepsProto.base64EncodedString()
                    let jspb = """
                    ["\(okPayload)",[["content-type","application/proto"]],200]
                    """
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data(jspb.utf8))
                }
                let errPayload = Data("""
                {"code":"not_found","message":"trajectory not found"}
                """.utf8).base64EncodedString()
                let jspb = """
                ["\(errPayload)",[["content-type","application/json"]],404]
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(jspb.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instWrong,
                hostname: "MacMini-local",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instWrong)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        _ = try await client.resolveCloudRelayInstance()

        // Case A: Local chat lives on peer window `instRight`. `instWrong` must fail fast after 1 proto + 1 LoadTrajectory 404.
        let localSteps = try await client.fetchAllTrajectorySteps(
            cascadeId: localCid,
            isCloud: false,
            instanceUuidOverride: instWrong
        )
        XCTAssertEqual(localSteps.first?.plannerResponse?.response, "Loaded from peer window")
        let snapA = tracker.snapshot()
        XCTAssertEqual(snapA.wrong, ["GetCascadeTrajectorySteps:proto", "LoadTrajectory:json"], "Must NOT retry proto, stream, or JSON after LoadTrajectory 404")
        XCTAssertEqual(snapA.stream, 0, "Must NOT waste 3.5s on StreamAgentStateUpdates after confirmed 404")

        // Case B: Bare-UUID Cloud chat misclassified as `isCloud=false` recovers via 1-hop Direct Cloud after 404.
        let recoveredCloud = try await client.fetchAllTrajectorySteps(
            cascadeId: bareCloudCid,
            isCloud: false,
            instanceUuidOverride: instWrong
        )
        XCTAssertEqual(recoveredCloud.first?.plannerResponse?.response, "Recovered via Direct Cloud")
        let snapB = tracker.snapshot()
        XCTAssertEqual(snapB.stream, 0)
        XCTAssertEqual(snapB.directCloud, 1)
    }

    func testDirectOnePlatformCloud403FallbackAndNonInlineAttachmentRelayPreservation() async throws {
        final class FallbackBox: @unchecked Sendable {
            private let lock = NSLock()
            private var aicodeCalls: [String] = []
            private var relayMethods: [String] = []
            private var lastRelaySendPayload: String = ""
            func recordAicode(_ method: String) {
                lock.lock(); aicodeCalls.append(method); lock.unlock()
            }
            func recordRelay(_ method: String, inner: String = "") {
                lock.lock()
                relayMethods.append(method)
                if method == "SendUserCascadeMessage" { lastRelaySendPayload = inner }
                lock.unlock()
            }
            func snapshot() -> (aicode: [String], relay: [String], sendPayload: String) {
                lock.lock(); defer { lock.unlock() }
                return (aicodeCalls, relayMethods, lastRelaySendPayload)
            }
        }

        let instUuid = "inst-relay-fallback-1"
        let cloudCid = "v1/default/jetski_remote_agents_3p_devbox/11223344-5566-7788-99aa-bbccddeeff00"

        // Part 1: 403 from aicode.clients6.google.com falls back to Mac mini Relay and caches unsupported
        // so subsequent Cloud SendUserCascadeMessage skips aicode completely (0 wasted 403 RTTs).
        let box1 = FallbackBox()
        let session1 = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if req.url?.host == "aicode.clients6.google.com" {
                box1.recordAicode((path as NSString).lastPathComponent)
                let resp = HTTPURLResponse(url: req.url!, statusCode: 403, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, Data("permission_denied".utf8))
            }
            if path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(instUuid)",["MacMini-local","2.34.0",true],1,[1740000000,0]]],5]
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(body.utf8))
            }
            if path.hasSuffix("/ProxyCommand"),
               let arr = try? JSONSerialization.jsonObject(with: bodyData) as? [Any],
               arr.count >= 3,
               let rpcPath = arr[1] as? String,
               let payloadB64 = arr[2] as? String {
                let method = (rpcPath as NSString).lastPathComponent
                let inner = String(decoding: Data(base64Encoded: payloadB64) ?? Data(), as: UTF8.self)
                box1.recordRelay(method, inner: inner)
                let okJson: String
                if method == "GetAllCascadeTrajectories" {
                    okJson = """
                    {"trajectorySummaries":{"\(cloudCid)":{"summary":"Relay Fallback Cloud Chat","status":"CASCADE_RUN_STATUS_IDLE","stepCount":2}}}
                    """
                } else {
                    okJson = "{}"
                }
                let okB64 = Data(okJson.utf8).base64EncodedString()
                let jspb = """
                ["\(okB64)",[["content-type","application/json"]],200]
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(jspb.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client1 = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instUuid,
                hostname: "MacMini-local",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session1
        )
        _ = try await client1.resolveCloudRelayInstance()
        // Default policy (`allowCloudDesktopRelayFallback == false`): 403 never falls back to Desktop Relay!
        let fedDefault = try await client1.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true,
            includeJetboxSnapshot: false
        )
        XCTAssertFalse(fedDefault.cloudSucceeded)
        XCTAssertTrue(box1.snapshot().relay.isEmpty, "Default Cloud policy must NEVER call Desktop ProxyCommand on 403")
        do {
            try await client1.sendUserCascadeMessage(
                cascadeId: cloudCid,
                message: "Follow-up after 403 without fallback",
                modelId: "MODEL_PLACEHOLDER_M37",
                isCloud: true
            )
            XCTFail("Expected Unauthorized on 403 without Desktop Relay fallback")
        } catch AntigravityRPCError.unauthorized {
            // Expected
        }
        XCTAssertTrue(box1.snapshot().relay.isEmpty, "Default Cloud send must NEVER call Desktop ProxyCommand on 403")

        // Explicit future manual opt-in (`setAllowCloudDesktopRelayFallback(true)`):
        await client1.setAllowCloudDesktopRelayFallback(true)
        let fed = try await client1.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true,
            includeJetboxSnapshot: false
        )
        XCTAssertTrue(fed.cloudSucceeded)
        XCTAssertEqual(fed.summaries.map(\.cascadeId), [cloudCid])

        let aicodeBeforeOptInSend = box1.snapshot().aicode.count
        try await client1.sendUserCascadeMessage(
            cascadeId: cloudCid,
            message: "Follow-up after 403",
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: true
        )
        let snap1 = box1.snapshot()
        XCTAssertEqual(snap1.aicode.count, aicodeBeforeOptInSend, "Opt-in fallback caches directOnePlatformCloudUnsupported after 403 and skips Direct OnePlatform on send")
        XCTAssertTrue(snap1.relay.contains("SendUserCascadeMessage"))

        // Part 2: Structured `@file` attachment on Cloud now encodes TextOrScopeItem directly via 1-hop OnePlatform.
        final class DirectSendBox: @unchecked Sendable {
            private let lock = NSLock()
            private var aicodeCalls: [String] = []
            private var relayMethods: [String] = []
            private var lastDirectSendBody = Data()
            func recordAicode(_ method: String, body: Data) {
                lock.lock()
                aicodeCalls.append(method)
                if method == "SendUserCascadeMessage" { lastDirectSendBody = body }
                lock.unlock()
            }
            func recordRelay(_ method: String) {
                lock.lock(); relayMethods.append(method); lock.unlock()
            }
            func snapshot() -> (aicode: [String], relay: [String], directBody: Data) {
                lock.lock(); defer { lock.unlock() }
                return (aicodeCalls, relayMethods, lastDirectSendBody)
            }
        }
        let box2 = DirectSendBox()
        let session2 = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if req.url?.host == "aicode.clients6.google.com" {
                box2.recordAicode((path as NSString).lastPathComponent, body: bodyData)
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, Data())
            }
            if path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(instUuid)",["MacMini-local","2.34.0",true],1,[1740000000,0]]],5]
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(body.utf8))
            }
            if path.hasSuffix("/ProxyCommand"),
               let arr = try? JSONSerialization.jsonObject(with: bodyData) as? [Any],
               arr.count >= 3,
               let rpcPath = arr[1] as? String {
                box2.recordRelay((rpcPath as NSString).lastPathComponent)
                let okB64 = Data("{}".utf8).base64EncodedString()
                let jspb = """
                ["\(okB64)",[["content-type","application/json"]],200]
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(jspb.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client2 = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: instUuid,
                hostname: "MacMini-local",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(instUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session2
        )
        _ = try await client2.resolveCloudRelayInstance()
        let fileChip = ComposerAttachmentChip(
            id: "file-1",
            kind: .fileMention,
            label: "ProtobufStepDecoder.swift",
            targetUri: "file:///workspace/ProtobufStepDecoder.swift"
        )
        try await client2.sendUserCascadeMessage(
            cascadeId: cloudCid,
            message: "Review this file",
            attachments: [fileChip],
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: true
        )
        let snap2 = box2.snapshot()
        XCTAssertEqual(snap2.aicode, ["SendUserCascadeMessage"], "Structured @file attachment must send 1-hop via Direct OnePlatform")
        XCTAssertEqual(snap2.relay, [], "Structured @file attachment must NOT loop through Mac mini Relay")
        XCTAssertTrue(String(decoding: snap2.directBody, as: UTF8.self).contains("ProtobufStepDecoder.swift"))
    }

    func testDirectOnePlatformProtobufCodecEdgeCases() {
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbVarint(_ field: Int, _ val: Int) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, val))))
            return out
        }

        // 1. google.rpc.Status extractor: binary, JSON/JSPB, empty
        var binStatus = Data()
        binStatus.append(pbVarint(1, 3))
        binStatus.append(pbLen(2, Data("conversation_id must start with v1/".utf8)))
        XCTAssertEqual(ProtobufStepCodec.extractGoogleRpcStatusMessage(from: binStatus), "conversation_id must start with v1/")
        XCTAssertEqual(
            ProtobufStepCodec.extractGoogleRpcStatusMessage(from: Data("""
            [3,"invalid argument"]
            """.utf8)),
            "[3,\"invalid argument\"]"
        )
        XCTAssertEqual(ProtobufStepCodec.extractGoogleRpcStatusMessage(from: Data()), "")

        // 2. ListProjects filters out archived=true and outside-of-project / out-of-project sentinel entries
        var activeProj = Data()
        activeProj.append(pbLen(1, Data("proj-active".utf8)))
        activeProj.append(pbLen(2, Data("Active Project".utf8)))
        var archivedProj = Data()
        archivedProj.append(pbLen(1, Data("proj-old".utf8)))
        archivedProj.append(pbLen(2, Data("Archived Project".utf8)))
        archivedProj.append(pbVarint(4, 1))
        var outsideProj = Data()
        outsideProj.append(pbLen(1, Data("outside-of-project".utf8)))
        outsideProj.append(pbLen(2, Data("outside-of-project".utf8)))
        var outOfProj = Data()
        outOfProj.append(pbLen(1, Data("out-of-project".utf8)))
        outOfProj.append(pbLen(2, Data("out-of-project".utf8)))
        var projResp = Data()
        projResp.append(pbLen(1, activeProj))
        projResp.append(pbLen(1, archivedProj))
        projResp.append(pbLen(1, outsideProj))
        projResp.append(pbLen(1, outOfProj))
        let decodedProjects = ProtobufStepCodec.decodeListProjectsResponse(projResp)
        XCTAssertEqual(decodedProjects.map(\.id), ["proj-active"])
        XCTAssertEqual(decodedProjects.first?.name, "Active Project")

        // 3. ListConversations handles Recents (outside-of-project / out-of-project / No Project), RUNNING, WAITING, and nextPageToken
        var waitingConv = Data()
        waitingConv.append(pbLen(1, Data("Needs Approval".utf8)))
        waitingConv.append(pbLen(4, Data("v1/default/jetski_remote_agents_3p_devbox/wait-1".utf8)))
        waitingConv.append(pbVarint(5, 2)) // RUNNING
        waitingConv.append(pbLen(8, pbVarint(1, 0))) // waiting_steps present -> .waiting
        waitingConv.append(pbLen(15, pbLen(23, Data("outside-of-project".utf8))))
        var runningConv = Data()
        runningConv.append(pbLen(1, Data("Running Turn".utf8)))
        runningConv.append(pbLen(4, Data("v1/default/jetski_remote_agents_3p_devbox/run-1".utf8)))
        runningConv.append(pbVarint(5, 2)) // RUNNING
        runningConv.append(pbLen(17, pbLen(7, Data("file:///home/antigravity/out-of-project".utf8)) + pbLen(18, Data("out-of-project".utf8))))
        var listResp = Data()
        listResp.append(pbLen(1, waitingConv))
        listResp.append(pbLen(1, runningConv))
        listResp.append(pbLen(2, Data("next-tok-2".utf8)))
        let (decodedConvs, nextToken) = ProtobufStepCodec.decodeListConversationsResponse(listResp)
        XCTAssertEqual(nextToken, "next-tok-2")
        XCTAssertEqual(decodedConvs.count, 2)
        XCTAssertEqual(decodedConvs[0].status, .waiting)
        XCTAssertEqual(decodedConvs[0].projectSlug, "Recents")
        XCTAssertEqual(decodedConvs[0].projectSlug, AntigravityCloudDetector.noProjectDisplayName)
        XCTAssertNil(decodedConvs[0].cloudProjectId)
        XCTAssertEqual(decodedConvs[0].workspaceUri, "")
        XCTAssertEqual(decodedConvs[0].branchName, "")
        XCTAssertEqual(decodedConvs[1].status, .inProgress)
        XCTAssertEqual(decodedConvs[1].projectSlug, "Recents")
        XCTAssertNil(decodedConvs[1].cloudProjectId)
        XCTAssertEqual(decodedConvs[1].workspaceUri, "")

        // Ensure StartCascade translates Recents back to wire sentinel "outside-of-project"
        let startWire = String(
            decoding: DirectOnePlatformCodec.encodeStartCascadeRequest(initialPrompt: "hi", projectId: "Recents"),
            as: UTF8.self
        )
        XCTAssertTrue(startWire.contains("outside-of-project"))
        XCTAssertFalse(startWire.contains("Recents"))
        let envWire = String(
            decoding: DirectOnePlatformCodec.encodeEnsureEnvironmentAceRequest(projectId: "Recents"),
            as: UTF8.self
        )
        XCTAssertFalse(envWire.contains("Recents"))

        // 4. ListTriggers maps PAUSED and ERROR states and resolves projectId via projectNameById
        var pausedTrig = Data()
        pausedTrig.append(pbLen(1, Data("trg-paused".utf8)))
        pausedTrig.append(pbVarint(3, 2)) // PAUSED
        pausedTrig.append(pbLen(4, Data("Paused Job".utf8)))
        pausedTrig.append(pbLen(15, Data("proj-active".utf8)))
        var erroredTrig = Data()
        erroredTrig.append(pbLen(1, Data("trg-err".utf8)))
        erroredTrig.append(pbVarint(3, 5)) // ERROR
        erroredTrig.append(pbLen(4, Data("Broken Job".utf8)))
        erroredTrig.append(pbVarint(23, 13)) // last_error_code != 0
        var trigResp = Data()
        trigResp.append(pbLen(1, pausedTrig))
        trigResp.append(pbLen(1, erroredTrig))
        let triggers = ProtobufStepCodec.decodeListTriggersResponse(trigResp, projectNameById: ["proj-active": "Active Project"])
        XCTAssertEqual(triggers.count, 2)
        XCTAssertEqual(triggers[0].section, .paused)
        XCTAssertEqual(triggers[0].projectSlug, "Active Project")
        XCTAssertTrue(triggers[1].needsReview)
        XCTAssertEqual(triggers[1].originInstanceUuid, "cloud:aicode")
    }

    @MainActor
    func testSystemMessageHiddenErrorTerminationAndRetryErrorTurn() async throws {
        let cid = "348ad168-272c-4af9-9691-f5b2e84832fb"

        // 1. Fresh JSON CORTEX_STEP_TYPE_SYSTEM_MESSAGE decodes as hidden .ephemeralMessage
        let sysJson: JSONValue = .object([
            "stepIndex": .int(525),
            "type": .string("CORTEX_STEP_TYPE_SYSTEM_MESSAGE"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "systemMessage": .object([
                "content": .string("[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] All your subagents and background tasks have been stopped due to server restart.")
            ])
        ])
        let decodedSys = try XCTUnwrap(
            AntigravityRPCClient.decodeJSONStep(sysJson, cascadeId: cid, fallbackIndex: 525)
        )
        XCTAssertEqual(decodedSys.type, .ephemeralMessage)
        XCTAssertTrue(decodedSys.isInternalHousekeepingStep)
        XCTAssertFalse(decodedSys.isUnrecognizedForwardStep)
        XCTAssertFalse(decodedSys.hasRenderableChatContent)

        // 2. Legacy disk-cached UNSPECIFIED + rawTypeName = CORTEX_STEP_TYPE_SYSTEM_MESSAGE & envelope are ALSO hidden
        let cachedSys = CascadeStep(
            cascadeId: cid,
            stepIndex: 525,
            type: .unspecified,
            status: .done,
            rawTypeName: "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
            fallbackSummary: "[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] Server restart."
        )
        let cachedEnvelopeOnly = CascadeStep(
            cascadeId: cid,
            stepIndex: 525,
            type: .unspecified,
            status: .done,
            rawTypeName: "STEP_TYPE_119",
            fallbackSummary: "[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] Server restart."
        )
        XCTAssertTrue(cachedSys.isInternalHousekeepingStep)
        XCTAssertFalse(cachedSys.hasRenderableChatContent)
        XCTAssertTrue(cachedEnvelopeOnly.isInternalHousekeepingStep)
        XCTAssertFalse(cachedEnvelopeOnly.hasRenderableChatContent)

        // 3. Reconciling ERROR_MESSAGE followed by trailing CHECKPOINT immediately stops streaming even inside 60s optimistic window
        let userStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 524,
            type: .userInput,
            status: .done,
            userInput: "消息队列机制还需要优化吗，要怎么优化"
        )
        let errStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 526,
            type: .errorMessage,
            status: .error,
            errorMessage: ErrorMessagePayload(
                message: "Agent execution terminated due to error.",
                detail: "HTTP 400 Bad Request: User location is not supported for the API use.",
                errorCode: "400"
            )
        )
        let trailingCheckpoint = CascadeStep(
            cascadeId: cid,
            stepIndex: 527,
            type: .checkpoint,
            status: .done
        )
        let turnSteps = [userStep, decodedSys, errStep, trailingCheckpoint]
        let displayItems = CascadeDisplayItem.buildDisplayItems(from: turnSteps)
        XCTAssertEqual(displayItems.count, 2, "Only USER_INPUT and ERROR_MESSAGE should appear in displayItems")

        let staleTaskBoundary = CascadeStep(
            cascadeId: cid,
            stepIndex: 525,
            type: .taskBoundary,
            status: .inProgress
        )
        let turnStepsWithStaleInProgress = [userStep, staleTaskBoundary, decodedSys, errStep, trailingCheckpoint]
        let reconciledWithStale = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .inProgress,
            remoteSteps: turnStepsWithStaleInProgress,
            withinOptimisticSendWindow: true
        )
        XCTAssertEqual(reconciledWithStale.status, .error)
        XCTAssertFalse(reconciledWithStale.stillActive)
        XCTAssertTrue(CascadeStep.canRetryErrorStep(in: turnStepsWithStaleInProgress, errorStepIndex: 526))

        let reconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .inProgress,
            remoteSteps: turnSteps,
            withinOptimisticSendWindow: true
        )
        XCTAssertEqual(reconciled.status, .error)
        XCTAssertFalse(reconciled.stillActive)
        XCTAssertTrue(CascadeStep.isTerminalErrorStep(in: turnSteps, errorStepIndex: 526))
        XCTAssertTrue(CascadeStep.canRetryErrorStep(in: turnSteps, errorStepIndex: 526))

        // Same-turn auto-retry: transient error followed by active streaming thinking is non-terminal
        // so the UI collapses it into a single-line gray disclosure row instead of a prominent red card.
        let autoRetryThinkingStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 528,
            type: .plannerResponse,
            status: .inProgress,
            plannerResponse: PlannerResponsePayload(
                response: "",
                thinking: "Retrying after connection reset by peer...",
                thinkingDurationSeconds: 168
            )
        )
        let autoRetriedSteps = [userStep, errStep, autoRetryThinkingStep]
        XCTAssertFalse(CascadeStep.isTerminalErrorStep(in: autoRetriedSteps, errorStepIndex: 526))
        XCTAssertFalse(CascadeStep.canRetryErrorStep(in: autoRetriedSteps, errorStepIndex: 526))

        XCTAssertEqual(
            CascadeStep.resolveErrorTurnRetryPrompt(in: turnSteps, errorStepIndex: 526),
            "消息队列机制还需要优化吗，要怎么优化"
        )
        XCTAssertTrue(errStep.formatErrorDebugInfo().contains("Error ID: \(cid)-526"))

        // 4. applyKmpLiveChatUpdate clears optimistic window & stops isCascadeStreaming immediately on ERROR_MESSAGE
        let host = RemoteHostInstance(
            instanceId: "host-err-test",
            hostname: "MacBook-Pro",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42424")!,
            isOnline: true
        )
        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Sample Tag",
            projectSlug: "sample_app_ai",
            workspaceUri: "file:///Users/dev/sample_app_ai",
            branchName: "feat/support_desktop_sync",
            status: .inProgress,
            stepCount: 525,
            currentStepIndex: 525,
            totalSteps: 525,
            updatedAt: Date(),
            relativeTimeLabel: "now",
            statusSubtitle: "Running...",
            isPinned: false,
            isArchived: false,
            isUnread: false,
            modelLabel: "Gemini 4 Neon"
        )
        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [summary],
            activeCascadeId: cid,
            stepsByCascadeId: [cid: [userStep]],
            createInitialRPCClient: false
        )
        store.optimisticActiveUntilByCascadeId[cid] = Date().addingTimeInterval(60)
        XCTAssertTrue(store.isCascadeStreaming)

        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: turnSteps,
                totalLength: 528,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: true
            )
        )
        XCTAssertEqual(store.summaries.first?.status, .error)
        XCTAssertFalse(store.isCascadeStreaming, "isCascadeStreaming must flip to false immediately on ERROR_MESSAGE arrival")
        XCTAssertNil(store.optimisticActiveUntilByCascadeId[cid])

        // 5. retryErrorTurn re-sends the failed user prompt while preserving any composer draft text
        store.composerDraftText = "keep my draft"
        store.retryErrorTurn(forErrorStepIndex: 526)
        XCTAssertEqual(store.composerDraftText, "keep my draft")
        let appendedUserStep = store.activeSteps.last(where: { $0.type == .userInput })
        XCTAssertEqual(appendedUserStep?.userInput, "消息队列机制还需要优化吗，要怎么优化")
    }

    @MainActor
    func testGenericToolStepsAndWebSearchGroupIntoCollapsedEvidence() throws {
        let cid = "cas-generic-tools-ios"

        // 1. Two consecutive Antigravity 2.0 CORTEX_STEP_TYPE_GENERIC tool calls (RUNNING + QUEUED)
        let runningGenericJSON: JSONValue = .object([
            "stepIndex": .int(2),
            "type": .string("CORTEX_STEP_TYPE_GENERIC"),
            "status": .string("CORTEX_STEP_STATUS_RUNNING"),
            "generic": .object([
                "query": .string("Kotlin multiplatform coroutine cancellation guide")
            ])
        ])
        let queuedGenericJSON: JSONValue = .object([
            "stepIndex": .int(3),
            "type": .string("CORTEX_STEP_TYPE_GENERIC"),
            "status": .string("CORTEX_STEP_STATUS_QUEUED"),
            "generic": .object([
                "query": .string("Swift 6 structured concurrency best practices")
            ])
        ])
        let step2 = try XCTUnwrap(AntigravityRPCClient.decodeJSONStep(runningGenericJSON, cascadeId: cid, fallbackIndex: 2))
        let step3 = try XCTUnwrap(AntigravityRPCClient.decodeJSONStep(queuedGenericJSON, cascadeId: cid, fallbackIndex: 3))

        XCTAssertEqual(step2.type, .generic)
        XCTAssertEqual(step2.status, .inProgress)
        XCTAssertTrue(step2.isGenericToolStep)
        XCTAssertFalse(step2.isUnrecognizedForwardStep)
        XCTAssertNil(step2.rawTypeName)
        XCTAssertEqual(step2.fallbackSummary, "Kotlin multiplatform coroutine cancellation guide")
        XCTAssertTrue(step2.hasRenderableChatContent)

        XCTAssertEqual(step3.type, .generic)
        XCTAssertEqual(step3.status, .pending)
        XCTAssertTrue(step3.isGenericToolStep)
        XCTAssertFalse(step3.isUnrecognizedForwardStep)
        XCTAssertEqual(step3.fallbackSummary, "Swift 6 structured concurrency best practices")

        // 2. CORTEX_STEP_TYPE_GENERIC with search_web metadata upgrades to .search cleanly
        let genericWebSearchJSON: JSONValue = .object([
            "stepIndex": .int(4),
            "type": .string("CORTEX_STEP_TYPE_GENERIC"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "generic": .object([
                "toolName": .string("search_web"),
                "args": .object([
                    "query": .string("Connect-RPC streaming framing spec")
                ])
            ])
        ])
        let step4 = try XCTUnwrap(AntigravityRPCClient.decodeJSONStep(genericWebSearchJSON, cascadeId: cid, fallbackIndex: 4))
        XCTAssertEqual(step4.type, .search)
        XCTAssertEqual(step4.search?.query, "Connect-RPC streaming framing spec")
        XCTAssertEqual(step4.search?.scopeDirectory, "web")
        XCTAssertFalse(step4.isUnrecognizedForwardStep)

        // 3. Top-level searchWeb step decodes into SearchPayload cleanly
        let directWebSearchJSON: JSONValue = .object([
            "stepIndex": .int(5),
            "type": .string("CORTEX_STEP_TYPE_SEARCH_WEB"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "searchWeb": .object([
                "query": .string("SwiftUI liquid glass sheet specs")
            ])
        ])
        let step5 = try XCTUnwrap(AntigravityRPCClient.decodeJSONStep(directWebSearchJSON, cascadeId: cid, fallbackIndex: 5))
        XCTAssertEqual(step5.type, .search)
        XCTAssertEqual(step5.search?.query, "SwiftUI liquid glass sheet specs")
        XCTAssertEqual(step5.search?.scopeDirectory, "web")

        // 4. Legacy offline-cached UNSPECIFIED + CORTEX_STEP_TYPE_GENERIC self-heals & groups
        let legacyCachedGeneric = CascadeStep(
            cascadeId: cid,
            stepIndex: 6,
            type: .unspecified,
            status: .done,
            rawTypeName: "CORTEX_STEP_TYPE_GENERIC",
            fallbackSummary: "Cached tool search query"
        )
        XCTAssertTrue(legacyCachedGeneric.isGenericToolStep)
        XCTAssertFalse(legacyCachedGeneric.isUnrecognizedForwardStep)
        XCTAssertTrue(legacyCachedGeneric.hasRenderableChatContent)

        // 5. All consecutive non-waiting generic/search tool steps collapse into ONE evidenceGroup
        let userStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Compare concurrency guides"
        )
        let thoughtStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(
                response: "",
                thinking: "Searching documentation in parallel.",
                thinkingDurationSeconds: 6
            )
        )
        let items = CascadeDisplayItem.buildDisplayItems(
            from: [userStep, thoughtStep, step2, step3, step4, step5, legacyCachedGeneric]
        )
        XCTAssertEqual(items.count, 2, "Expected USER_INPUT and ONE collapsed evidenceGroup (absorbing intermediate thought)")
        if case .evidenceGroup(_, let grouped, let meta) = items[1] {
            XCTAssertEqual(grouped.count, 5)
            XCTAssertEqual(meta.absorbedThinkingSeconds, 6)
        } else {
            XCTFail("Consecutive generic/search tool steps must collapse into one evidenceGroup")
        }

        // 6. A WAITING generic tool step stays standalone so approval gate is always visible
        let waitingGeneric = CascadeStep(
            cascadeId: cid,
            stepIndex: 7,
            type: .generic,
            status: .waiting,
            requestedInteraction: RequestedInteraction(
                kind: .approvalInteraction,
                rawMemberKey: "permission",
                rawSummary: "Allow sample API call"
            ),
            fallbackSummary: "Approve external network call"
        )
        let withWaiting = CascadeDisplayItem.buildDisplayItems(from: [userStep, step2, step3, waitingGeneric])
        XCTAssertEqual(withWaiting.count, 3)
        if case .single(let standalone) = withWaiting[2] {
            XCTAssertEqual(standalone.stepIndex, 7)
        } else {
            XCTFail("Waiting generic tool step must never be collapsed into evidenceGroup")
        }

        // 7. Completed generic tool step keeps mid-turn streaming active until final assistant reply arrives
        let completedGeneric = CascadeStep(
            cascadeId: cid,
            stepIndex: 2,
            type: .generic,
            status: .done,
            fallbackSummary: "Completed tool call"
        )
        let reconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .inProgress,
            remoteSteps: [userStep, completedGeneric],
            withinOptimisticSendWindow: false
        )
        XCTAssertEqual(reconciled.status, .inProgress)
        XCTAssertTrue(reconciled.stillActive)
    }

    @MainActor
    func testWireType132UiControlToolsHideAndGenericOrUnknownToolsCollapseCleanly() throws {
        func pbMapEntry(_ key: String, _ value: String) -> Data {
            var out = Data()
            out.append(encodeStringField(1, string: key))
            out.append(encodeStringField(2, string: value))
            return out
        }

        let cid = "cas-wire-132-ios"

        // 1. Binary Protobuf wire type 132: update_steps -> hidden housekeeping
        var updateStepsPayload = Data()
        updateStepsPayload.append(encodeLengthField(1, payload: pbMapEntry(
            "steps",
            #"[{"status":"done","title":"Add shared helpers"},{"status":"in_progress","title":"Run tests"}]"#
        )))
        updateStepsPayload.append(encodeStringField(2, string: "Created At: 2026-12-06T11:45:13+08:00\nCompleted At: 2026-12-06T11:45:16+08:00\nOK"))
        var step0Bytes = Data()
        step0Bytes.append(encodeVarintField(1, value: 132))
        step0Bytes.append(encodeVarintField(4, value: 3))
        step0Bytes.append(encodeLengthField(145, payload: updateStepsPayload))

        // 2. Binary Protobuf wire type 132: update_focus -> hidden housekeeping
        var updateFocusPayload = Data()
        updateFocusPayload.append(encodeLengthField(1, payload: pbMapEntry(
            "focus",
            "Committing branch and opening PR for CI verification"
        )))
        updateFocusPayload.append(encodeStringField(2, string: "Created At: 2026-12-06T11:45:13+08:00\nCompleted At: 2026-12-06T11:45:16+08:00\nOK"))
        var step1Bytes = Data()
        step1Bytes.append(encodeVarintField(1, value: 132))
        step1Bytes.append(encodeVarintField(4, value: 3))
        step1Bytes.append(encodeLengthField(145, payload: updateFocusPayload))

        // 3. Binary Protobuf wire type 132: run_command with WaitMsBeforeAsync + toolSummary + CommandLine
        var runCmdPayload = Data()
        runCmdPayload.append(encodeLengthField(1, payload: pbMapEntry("WaitMsBeforeAsync", "10000")))
        runCmdPayload.append(encodeLengthField(1, payload: pbMapEntry("toolSummary", "Run Swift tests")))
        runCmdPayload.append(encodeLengthField(1, payload: pbMapEntry("CommandLine", "swift test")))
        var step2Bytes = Data()
        step2Bytes.append(encodeVarintField(1, value: 132))
        step2Bytes.append(encodeVarintField(4, value: 3))
        step2Bytes.append(encodeLengthField(145, payload: runCmdPayload))

        // 4. Binary Protobuf wire type 132: summary-only generic tool with WaitMsBeforeAsync + toolSummary
        var summaryOnlyPayload = Data()
        summaryOnlyPayload.append(encodeLengthField(1, payload: pbMapEntry("WaitMsBeforeAsync", "10000")))
        summaryOnlyPayload.append(encodeLengthField(1, payload: pbMapEntry("toolSummary", "Sync Xcode project")))
        var step3Bytes = Data()
        step3Bytes.append(encodeVarintField(1, value: 132))
        step3Bytes.append(encodeVarintField(4, value: 3))
        step3Bytes.append(encodeLengthField(145, payload: summaryOnlyPayload))

        var respBytes = Data()
        respBytes.append(encodeLengthField(1, payload: step0Bytes))
        respBytes.append(encodeLengthField(1, payload: step1Bytes))
        respBytes.append(encodeLengthField(1, payload: step2Bytes))
        respBytes.append(encodeLengthField(1, payload: step3Bytes))

        let decoded = ProtobufStepCodec.decodeStepsResponse(respBytes, cascadeId: cid)
        XCTAssertEqual(decoded.count, 4)

        XCTAssertEqual(decoded[0].type, .ephemeralMessage)
        XCTAssertTrue(decoded[0].isInternalHousekeepingStep)
        XCTAssertFalse(decoded[0].hasRenderableChatContent)

        XCTAssertEqual(decoded[1].type, .ephemeralMessage)
        XCTAssertTrue(decoded[1].isInternalHousekeepingStep)
        XCTAssertFalse(decoded[1].hasRenderableChatContent)

        XCTAssertEqual(decoded[2].type, .runCommand)
        XCTAssertNil(decoded[2].rawTypeName)
        XCTAssertEqual(decoded[2].runCommand?.commandLine, "swift test")

        XCTAssertEqual(decoded[3].type, .generic)
        XCTAssertNil(decoded[3].rawTypeName)
        XCTAssertEqual(decoded[3].displayToolSummary, "Sync Xcode project")
        XCTAssertFalse(decoded[3].displayToolSummary?.contains("WaitMsBeforeAsync") == true)

        // 5. JSON parity for update_focus, update_steps, and generic run_command
        let jsonFocus: JSONValue = .object([
            "type": .string("CORTEX_STEP_TYPE_GENERIC"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "generic": .object([
                "toolName": .string("update_focus"),
                "args": .object(["focus": .string("Verifying build")])
            ])
        ])
        let decodedJsonFocus = try XCTUnwrap(AntigravityRPCClient.decodeJSONStep(jsonFocus, cascadeId: cid, fallbackIndex: 10))
        XCTAssertEqual(decodedJsonFocus.type, .ephemeralMessage)
        XCTAssertFalse(decodedJsonFocus.hasRenderableChatContent)

        let jsonSteps: JSONValue = .object([
            "type": .string("CORTEX_STEP_TYPE_GENERIC"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "generic": .object([
                "toolName": .string("update_steps"),
                "args": .object(["steps": .string(#"[{"status":"done","title":"Build"}]"#)])
            ])
        ])
        let decodedJsonSteps = try XCTUnwrap(AntigravityRPCClient.decodeJSONStep(jsonSteps, cascadeId: cid, fallbackIndex: 11))
        XCTAssertEqual(decodedJsonSteps.type, .ephemeralMessage)
        XCTAssertFalse(decodedJsonSteps.hasRenderableChatContent)

        let jsonCmd: JSONValue = .object([
            "type": .string("CORTEX_STEP_TYPE_GENERIC"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "generic": .object([
                "toolCallId": .string("call_internal_999"),
                "args": .object([
                    "WaitMsBeforeAsync": .string("10000"),
                    "toolSummary": .string("Check git status"),
                    "CommandLine": .string("git status --short")
                ])
            ])
        ])
        let decodedJsonCmd = try XCTUnwrap(AntigravityRPCClient.decodeJSONStep(jsonCmd, cascadeId: cid, fallbackIndex: 12))
        XCTAssertEqual(decodedJsonCmd.type, .runCommand)
        XCTAssertEqual(decodedJsonCmd.runCommand?.commandLine, "git status --short")

        // 6. Legacy disk-cached STEP_TYPE_132 steps self-heal and collapse cleanly without standalone cards
        let legacyCachedSteps = CascadeStep(
            cascadeId: cid,
            stepIndex: 20,
            type: .unspecified,
            status: .done,
            rawTypeName: "STEP_TYPE_132",
            fallbackSummary: #"steps · [{"status":"done","title":"Unify iOS"}]"#
        )
        let legacyCachedFocus = CascadeStep(
            cascadeId: cid,
            stepIndex: 21,
            type: .unspecified,
            status: .done,
            rawTypeName: "STEP_TYPE_132",
            fallbackSummary: "focus · Committing branch · Created At: 2026-12-06T11:45:13+08:00 Completed At: 2026-12-06T11:45:16+08:00 OK"
        )
        let legacyCachedParamNoise = CascadeStep(
            cascadeId: cid,
            stepIndex: 22,
            type: .unspecified,
            status: .done,
            rawTypeName: "STEP_TYPE_132",
            fallbackSummary: "WaitMsBeforeAsync · 10000 · toolSummary"
        )
        let unknownFutureTool = CascadeStep(
            cascadeId: cid,
            stepIndex: 23,
            type: .unspecified,
            status: .done,
            rawTypeName: "CORTEX_STEP_TYPE_FUTURE_AUDIT",
            fallbackSummary: "Completed static audit"
        )
        let emptyOpaqueStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 24,
            type: .unspecified,
            status: .done,
            rawTypeName: "STEP_TYPE_199",
            fallbackSummary: nil
        )

        XCTAssertTrue(legacyCachedSteps.isInternalHousekeepingStep)
        XCTAssertFalse(legacyCachedSteps.hasRenderableChatContent)
        XCTAssertTrue(legacyCachedFocus.isInternalHousekeepingStep)
        XCTAssertFalse(legacyCachedFocus.hasRenderableChatContent)
        XCTAssertEqual(legacyCachedParamNoise.displayToolSummary, "Ran command")
        XCTAssertFalse(emptyOpaqueStep.hasRenderableChatContent)

        let items = CascadeDisplayItem.buildDisplayItems(from: [
            decoded[0], decoded[1], decoded[2], decoded[3],
            legacyCachedSteps, legacyCachedFocus, legacyCachedParamNoise, unknownFutureTool, emptyOpaqueStep
        ])
        XCTAssertEqual(items.count, 1)
        if case .evidenceGroup(_, let grouped, let meta) = items[0] {
            XCTAssertEqual(grouped.count, 4)
            XCTAssertEqual(meta.latestFocus, "Committing branch and opening PR for CI verification")
            XCTAssertEqual(meta.stepPlan?.totalCount, 2)
            XCTAssertEqual(meta.stepPlan?.completedCount, 1)
            XCTAssertEqual(meta.stepPlan?.steps.first?.status, .done)
            XCTAssertEqual(meta.stepPlan?.steps.last?.status, .inProgress)
        } else {
            XCTFail("All non-waiting tool & unrecognized steps must collapse into ONE evidenceGroup")
        }
    }

    @MainActor
    func testDirectOnePlatformExtendedCloudOpsAndReconnectRaceGuard() async throws {
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbVarint(_ field: Int, _ value: Int) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, value))))
            return out
        }
        func pbStr(_ field: Int, _ value: String) -> Data { pbLen(field, Data(value.utf8)) }

        final class ExtendedTracker: @unchecked Sendable {
            private let lock = NSLock()
            private var methods: [String] = []
            private var lastStartBody = Data()
            private var lastSendBody = Data()
            func record(method: String, body: Data) {
                lock.lock()
                methods.append(method)
                if method == "StartCascade" { lastStartBody = body }
                if method == "SendUserCascadeMessage" { lastSendBody = body }
                lock.unlock()
            }
            func snapshot() -> (methods: [String], startBody: Data, sendBody: Data) {
                lock.lock()
                defer { lock.unlock() }
                return (methods, lastStartBody, lastSendBody)
            }
        }

        let cloudProjId = "proj-swift-ext-1"
        let bareCid = "dd44ee55-ff66-44aa-8899-112233445566"
        let cloudConvId = "v1/default/jetski_remote_agents_3p_devbox/\(bareCid)"
        let createdConvId = "v1/default/jetski_remote_agents_3p_devbox/swift-atomic-01"
        let trigId = "trig-swift-ext-1"
        let createdTrigId = "trig-swift-created-2"

        let repoRes = pbStr(1, "github") + pbStr(2, "venciallee/PocketAntigravity") + pbStr(3, "venciallee/PocketAntigravity") + pbStr(13, "develop")
        let projectProto = pbStr(1, cloudProjId) + pbStr(2, "PocketAntigravity") + pbLen(5, repoRes)
        let listProjectsResp = pbLen(1, projectProto)
        let createProjectResp = pbLen(1, projectProto)
        let listResourcesResp = pbLen(1, repoRes)

        let annotationsProto = pbStr(1, "Pinned Swift Cloud Chat")
            + pbVarint(4, 0)
            + pbVarint(8, 1)
            + pbVarint(12, 1)
            + pbStr(23, cloudProjId)
        let convProto = pbStr(1, "Raw summary")
            + pbVarint(2, 9)
            + pbLen(3, pbVarint(1, 1_740_000_600))
            + pbStr(4, cloudConvId)
            + pbVarint(5, 1)
            + pbLen(15, annotationsProto)
        let listConvsResp = pbLen(1, convProto)

        let cronEntry = pbStr(1, "expression") + pbLen(2, pbStr(1, "0 9 * * 1-5"))
        let trigProto = pbStr(1, trigId)
            + pbVarint(3, 1)
            + pbStr(4, "Weekday Swift Audit")
            + pbStr(5, "Audit Swift tests")
            + pbStr(11, "cron")
            + pbLen(12, cronEntry)
            + pbStr(13, "Weekdays at 09:00")
            + pbStr(15, cloudProjId)
        let createdTrigProto = pbStr(1, createdTrigId)
            + pbVarint(3, 1)
            + pbStr(4, "Created Swift Trigger")
            + pbStr(5, "Run checks")
            + pbStr(11, "cron")
            + pbStr(15, cloudProjId)
        let ensureEnvResp = pbLen(1, pbLen(3, pbStr(1, "vm-swift-ext-01")) + pbVarint(4, 2))
        let listTriggersResp = pbLen(1, trigProto)
        let createTriggerResp = pbLen(1, createdTrigProto)
        let startCascadeResp = pbStr(1, createdConvId)
        let sendMessageResp = pbStr(1, cloudConvId)

        let tracker = ExtendedTracker()
        let counter = CompatRequestCounter()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let body = CompatMockURLProtocol.readBody(from: req)
            counter.record(path: path)
            if req.url?.host == "aicode.clients6.google.com" {
                let safetyReq = req.value(forHTTPHeaderField: "X-Goog-Encode-Response-If-Executable")?.lowercased()
                if safetyReq != "base64" || req.value(forHTTPHeaderField: "X-Origin") != nil {
                    let bad = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "text/plain"])!
                    return (bad, Data("Unsafe trusted domain headers".utf8))
                }
                let rpc = (path as NSString).lastPathComponent
                tracker.record(method: rpc, body: body)
                let respData: Data
                switch rpc {
                case "ListProjects": respData = listProjectsResp
                case "CreateProject": respData = createProjectResp
                case "ListAvailableResources": respData = listResourcesResp
                case "ListConversations": respData = listConvsResp
                case "ListTriggers": respData = listTriggersResp
                case "CreateTrigger": respData = createTriggerResp
                case "EnsureEnvironment": respData = ensureEnvResp
                case "StartCascade": respData = startCascadeResp
                case "SendUserCascadeMessage": respData = sendMessageResp
                default: respData = Data()
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, respData)
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("Mac mini offline".utf8))
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "offline-mac-mini",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-mini")!,
                isOnline: false
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )

        let federated = try await client.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true
        )
        XCTAssertTrue(federated.cloudSucceeded)
        XCTAssertEqual(federated.cloudProjects.first?.activeBranch, "develop")
        XCTAssertEqual(federated.cloudProjects.first?.workspaceUri, "cloud://venciallee/PocketAntigravity")
        let summary = try XCTUnwrap(federated.summaries.first)
        XCTAssertEqual(summary.title, "Pinned Swift Cloud Chat")
        XCTAssertEqual(summary.stepCount, 9)
        XCTAssertTrue(summary.isPinned)
        XCTAssertTrue(summary.isUnread)
        XCTAssertEqual(summary.projectSlug, "PocketAntigravity")

        let repos = await client.fetchCloudGitHubRepos()
        XCTAssertEqual(repos.map(\.fullName), ["venciallee/PocketAntigravity"])

        let createdProj = try await client.createProjectWorkspace(
            draft: NewProjectDraft(
                runsOn: .cloud,
                source: .githubRepo,
                selectedRepo: repos.first,
                projectName: "PocketAntigravity"
            )
        )
        XCTAssertEqual(createdProj.id, cloudProjId)

        let automations = try await client.listAutomations()
        XCTAssertEqual(automations.count, 1)
        XCTAssertEqual(automations[0].id, trigId)
        XCTAssertEqual(automations[0].originInstanceUuid, "cloud:aicode")
        XCTAssertEqual(automations[0].cronExpression, "0 9 * * 1-5")
        XCTAssertEqual(automations[0].projectSlug, "PocketAntigravity")

        let createdAuto = try await client.createAutomation(prompt: "Every weekday at 9, run checks", projectSlug: "PocketAntigravity")
        XCTAssertEqual(createdAuto.id, createdTrigId)
        XCTAssertEqual(createdAuto.originInstanceUuid, "cloud:aicode")
        try await client.updateAutomation(
            automationId: trigId,
            displayName: "Renamed",
            prompt: "New prompt",
            cronExpression: "0 10 * * *",
            projectSlug: "PocketAntigravity",
            instanceUuidOverride: "cloud:aicode"
        )
        try await client.setAutomationPaused(automationId: trigId, isPaused: true, instanceUuidOverride: "cloud:aicode")

        let fileChip = ComposerAttachmentChip(
            id: "file-1",
            kind: .fileMention,
            label: "DirectOnePlatformCodec.swift",
            targetUri: "file:///workspace/DirectOnePlatformCodec.swift"
        )
        let atomicId = try await client.tryStartAndSendDirectCloudCascade(
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            message: "Fix latency",
            attachments: [fileChip],
            cloudProjectId: cloudProjId
        )
        XCTAssertEqual(atomicId, createdConvId)

        try await client.sendUserCascadeMessage(
            cascadeId: bareCid,
            message: "Inspect file",
            attachments: [fileChip],
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: true
        )
        try await client.handleCascadeUserInteraction(
            CascadeUserInteractionPayload(
                cascadeId: cloudConvId,
                stepIndex: 2,
                kind: .runCommand,
                runCommand: .init(confirm: true, proposedCommandLine: "git status", submittedCommandLine: "git status")
            )
        )
        try await client.pinCascade(cascadeId: cloudConvId, isPinned: true)
        try await client.renameCascade(cascadeId: cloudConvId, newTitle: "Renamed Cloud")
        try await client.archiveCascade(cascadeId: cloudConvId, isArchived: true)
        try await client.archiveCascade(cascadeId: cloudConvId, isArchived: false)
        try await client.setCascadeUnread(cascadeId: cloudConvId, isUnread: true)
        try await client.markCascadeViewed(cascadeId: cloudConvId)
        try await client.deleteCascade(cascadeId: cloudConvId)

        let snap = tracker.snapshot()
        XCTAssertTrue(String(decoding: snap.startBody, as: UTF8.self).contains("vm-swift-ext-01"))
        XCTAssertTrue(String(decoding: snap.sendBody, as: UTF8.self).contains("DirectOnePlatformCodec.swift"))
        for expected in [
            "ListProjects",
            "CreateProject",
            "ListAvailableResources",
            "ListConversations",
            "ListTriggers",
            "CreateTrigger",
            "UpdateTrigger",
            "EnsureEnvironment",
            "StartCascade",
            "SendUserCascadeMessage",
            "HandleCascadeUserInteraction",
            "UpsertConversationConfig",
            "DeleteConversation"
        ] {
            XCTAssertTrue(snap.methods.contains(expected), "Missing direct OnePlatform call: \(expected)")
        }
        XCTAssertEqual(counter.count(forSuffix: "/ProxyCommand"), 0)
        XCTAssertEqual(counter.count(forSuffix: "/StreamProxyCommand"), 0)

        // Verify PbStreamFrameParser split-byte framing & model enum round-trip
        XCTAssertEqual(ProtobufStepCodec.modelEnumNumber(for: "MODEL_PLACEHOLDER_M37"), 1037)
        XCTAssertEqual(ProtobufStepCodec.modelEnumName(fromProtoInt: 1037), "MODEL_PLACEHOLDER_M37")
        let payload1 = Data("hello-oneplatform".utf8)
        var statusPayload = Data([0x08, 0x05, 0x12, 0x03])
        statusPayload.append(Data("404".utf8))
        var streamBytes = Data([0x7A, 0x01, 0x20, 0x0A, UInt8(payload1.count)])
        streamBytes.append(payload1)
        streamBytes.append(contentsOf: [0x12, UInt8(statusPayload.count)])
        streamBytes.append(statusPayload)
        var parser = DirectOnePlatformCodec.PbStreamFrameParser()
        var frames: [DirectOnePlatformCodec.PbStreamFrameParser.Frame] = []
        for byte in streamBytes {
            frames.append(contentsOf: parser.feed(Data([byte])))
        }
        XCTAssertFalse(parser.isInvalid)
        XCTAssertEqual(frames.count, 2)

        // Verify NWPathMonitor automatic reconnectNow does NOT supersede an active connect handshake
        let store = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: "direct-127.0.0.1",
                hostname: "MacBook-Pro-Live",
                channel: .directHost,
                endpointURL: URL(string: "http://127.0.0.1:42999")!,
                isOnline: false
            ),
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isConnectingToBackend = true
        store.connectionStatusText = "Handshaking..."
        await store.reconnectNow(userInitiated: false)
        XCTAssertTrue(store.isConnectingToBackend, "Automatic reconnectNow must NOT cancel or replace an active handshake")
        XCTAssertEqual(store.connectionStatusText, "Handshaking...")
    }

    @MainActor
    func testChromeRemoteControlCloudParityAuthoritativeHexIdTailFirstRetryAndFastOfflineFail() async throws {
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbVarint(_ field: Int, _ value: Int) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, value))))
            return out
        }
        func pbStr(_ field: Int, _ value: String) -> Data { pbLen(field, Data(value.utf8)) }

        final class ChromeParityBox: @unchecked Sendable {
            private let lock = NSLock()
            var listConvCalls = 0
            var hex1GetAttempts = 0
            var hex2GetAttempts = 0
            var relayHits = 0
            var getBodies: [Data] = []
            var sendBodies: [Data] = []
            var cancelBodies: [Data] = []
            var streamedUpdates: [KmpLiveChatUpdate] = []

            func nextListCall() -> Int {
                lock.lock(); defer { lock.unlock() }
                listConvCalls += 1
                return listConvCalls
            }
            func recordGet(_ body: Data, isHex1: Bool, isHex2: Bool) -> Int {
                lock.lock(); defer { lock.unlock() }
                getBodies.append(body)
                if isHex1 {
                    hex1GetAttempts += 1
                    return hex1GetAttempts
                }
                if isHex2 {
                    hex2GetAttempts += 1
                    return hex2GetAttempts
                }
                return 0
            }
            func recordSend(_ body: Data) {
                lock.lock(); defer { lock.unlock() }
                sendBodies.append(body)
            }
            func recordCancel(_ body: Data) {
                lock.lock(); defer { lock.unlock() }
                cancelBodies.append(body)
            }
            func recordRelay() {
                lock.lock(); defer { lock.unlock() }
                relayHits += 1
            }
            func recordStream(_ upd: KmpLiveChatUpdate) {
                lock.lock(); defer { lock.unlock() }
                streamedUpdates.append(upd)
            }
        }

        let cloudProjId = "proj-swift-chrome-1"
        let qualifiedId = "v1/default/jetski_remote_agents_3p_devbox/47c64272-a9c9-4550-bff8-eedc26f4e897"
        let hexId1 = "5b6ff006d7c7b62eed25f8029806eef1"
        let hexId2 = "5b6ff006d7c7b62eed25f8029806eef2"

        let projectProto = pbStr(1, cloudProjId) + pbStr(2, "PocketAntigravity")
        let listProjectsResp = pbLen(1, projectProto)

        let convQualified = pbStr(1, "Qualified Cloud Chat")
            + pbVarint(2, 18)
            + pbLen(3, pbVarint(1, 1_740_001_000))
            + pbStr(4, qualifiedId)
            + pbVarint(5, 1)
            + pbLen(15, pbStr(1, "Qualified Cloud Chat") + pbStr(23, cloudProjId))
        let convHex1 = pbStr(1, "Slashless Hex Cloud Chat 1")
            + pbVarint(2, 95)
            + pbLen(3, pbVarint(1, 1_740_000_900))
            + pbStr(4, hexId1)
            + pbVarint(5, 1)
            + pbLen(15, pbStr(1, "Slashless Hex Cloud Chat 1") + pbStr(23, cloudProjId))
        let convHex2 = pbStr(1, "Slashless Hex Cloud Chat 2")
            + pbVarint(2, 14)
            + pbLen(3, pbVarint(1, 1_740_000_800))
            + pbStr(4, hexId2)
            + pbVarint(5, 1)
            + pbLen(15, pbStr(1, "Slashless Hex Cloud Chat 2") + pbStr(23, cloudProjId))

        let listPage1Resp = pbLen(1, convQualified) + pbLen(1, convHex1) + pbStr(2, "page-2")
        let listPage2Resp = pbLen(1, convHex2)

        let stepBytes = pbVarint(1, 15) + pbVarint(4, 3) + pbLen(20, pbStr(1, "Hydrated via Swift Tail-First Page 0"))
        let stepsUpdate = pbLen(1, Data(ProtobufStepCodec.encodeVarint(0))) + pbLen(2, stepBytes) + pbVarint(3, 1)
        let agentUpdate = pbStr(1, hexId1) + pbVarint(3, 1) + pbLen(7, pbLen(1, stepsUpdate))
        let getConvHex1Resp = pbStr(1, hexId1) + pbLen(2, agentUpdate)

        let streamMsg = pbLen(1, agentUpdate) + pbStr(2, "resume-swift-1")
        let pbStreamBytes = pbLen(1, streamMsg) + pbLen(2, pbVarint(1, 0))
        let sendHex1Resp = pbStr(1, hexId1)

        let box = ChromeParityBox()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let body = CompatMockURLProtocol.readBody(from: req)
            let bodyStr = String(decoding: body, as: UTF8.self)
            if req.url?.host == "aicode.clients6.google.com" {
                let rpc = (path as NSString).lastPathComponent
                switch rpc {
                case "ListProjects":
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, listProjectsResp)
                case "ListConversations":
                    let callNo = box.nextListCall()
                    let payload = (bodyStr.contains("page-2") || callNo >= 2) ? listPage2Resp : listPage1Resp
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, payload)
                case "GetConversation":
                    let isHex1 = bodyStr.contains(hexId1)
                    let isHex2 = bodyStr.contains(hexId2)
                    let attempt = box.recordGet(body, isHex1: isHex1, isHex2: isHex2)
                    if isHex1 {
                        if attempt == 1 {
                            throw URLError(.timedOut)
                        }
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                        return (resp, getConvHex1Resp)
                    } else if isHex2 {
                        throw URLError(.timedOut)
                    } else {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                        return (resp, Data())
                    }
                case "SendUserCascadeMessage":
                    box.recordSend(body)
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, sendHex1Resp)
                case "CancelCascade":
                    box.recordCancel(body)
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, Data())
                case "StreamAgentStateUpdates":
                    let resp = HTTPURLResponse(
                        url: req.url!,
                        statusCode: 200,
                        httpVersion: "HTTP/1.1",
                        headerFields: [
                            "Content-Type": "text/plain",
                            "X-Goog-Safety-Encoding": "base64",
                            "X-Goog-Safety-Content-Type": "application/x-protobuf"
                        ]
                    )!
                    return (resp, Data(pbStreamBytes.base64EncodedString().utf8))
                default:
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, Data())
                }
            }
            if path.hasSuffix("/ListInstances") {
                let offlineJspb = """
                [[["offline-1",["Mac Mini","2.34.0",true],2,[1740000000,0]],["offline-2",["MacBook Pro","2.34.0",true],2,[1740000000,0]]],2]
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(offlineJspb.utf8))
            }
            box.recordRelay()
            let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("Mac offline".utf8))
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "offline-1",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/offline-1")!,
                isOnline: false
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )

        // 1. Cold-start handshake fetches Page 1 concurrently with ListInstances
        let handshake = try await client.verifyConnection()
        XCTAssertFalse(handshake.isSelectedHostOnline)
        XCTAssertEqual(box.listConvCalls, 1)
        XCTAssertEqual(handshake.summaries.count, 2)
        let pendingAfterHandshake = await client.hasPendingCloudConversationsPage()
        XCTAssertTrue(pendingAfterHandshake)

        // 2. Background Page 2 backfill
        let page2 = await client.fetchNextCloudConversationsPageIfAvailable()
        XCTAssertEqual(page2.map(\.cascadeId), [hexId2])
        let pendingAfterPage2 = await client.hasPendingCloudConversationsPage()
        XCTAssertFalse(pendingAfterPage2)

        // 3. Authoritative hexId1 sends verbatim with pageSize=60 (0x18, 0x3C), retries 1x on timeout, and succeeds
        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: hexId1,
            knownStepCount: 95,
            isCloud: true
        )
        XCTAssertEqual(steps.count, 1)
        XCTAssertEqual(steps.first?.plannerResponse?.response, "Hydrated via Swift Tail-First Page 0")
        XCTAssertEqual(box.hex1GetAttempts, 2)
        for reqBody in box.getBodies {
            let s = String(decoding: reqBody, as: UTF8.self)
            XCTAssertFalse(s.contains("jetski_remote_agents_3p"))
            let bytes = [UInt8](reqBody)
            let hasPageSize60 = (0..<max(0, bytes.count - 1)).contains { bytes[$0] == 0x18 && bytes[$0 + 1] == 0x3C }
            XCTAssertTrue(hasPageSize60, "Cold Page 0 must pass Tail-First pageSize = 60")
        }

        // 4. 1-hop Direct OnePlatform StreamAgentStateUpdates in Swift-URLSession
        let handledDirect = try await client.subscribeAgentStateStreamDirectCloud(
            cascadeId: hexId1,
            initialSteps: steps
        ) { upd in
            box.recordStream(upd)
        }
        XCTAssertTrue(handledDirect)
        XCTAssertFalse(box.streamedUpdates.isEmpty)

        // 5. Verbatim SendUserCascadeMessage & CancelCascade + fast 504 offline fail on hexId2
        try await client.sendUserCascadeMessage(
            cascadeId: hexId1,
            message: "Ship fix",
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: true
        )
        try await client.cancelCascadeInvocation(cascadeId: hexId1)
        XCTAssertEqual(box.sendBodies.count, 1)
        XCTAssertFalse(String(decoding: box.sendBodies[0], as: UTF8.self).contains("jetski_remote_agents_3p"))
        XCTAssertEqual(box.cancelBodies.count, 1)
        XCTAssertFalse(String(decoding: box.cancelBodies[0], as: UTF8.self).contains("jetski_remote_agents_3p"))

        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: hexId2, knownStepCount: 14, isCloud: true)
            XCTFail("Expected HTTP 504 Cloud timeout")
        } catch let AntigravityRPCError.httpError(code, body) {
            XCTAssertEqual(code, 504)
            XCTAssertTrue(body.contains("Antigravity Cloud timed out"))
        }
        XCTAssertEqual(box.hex2GetAttempts, 4)
        XCTAssertEqual(box.relayHits, 0)
    }

    func testDirectCloudIsolatesOnlineDesktopRelayFromPoisoningUnpagedRecoveryAndReauth() async throws {
        func pbTag(_ field: Int, _ wire: Int) -> Data {
            Data(ProtobufStepCodec.encodeVarint(UInt64((field << 3) | (wire & 0x07))))
        }
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var d = pbTag(field, 2)
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            d.append(payload)
            return d
        }
        func pbStr(_ field: Int, _ value: String) -> Data {
            pbLen(field, Data(value.utf8))
        }
        func pbVarint(_ field: Int, _ value: UInt64) -> Data {
            var d = pbTag(field, 0)
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(value))
            return d
        }

        let cloudGitId = "v1/default/jetski_remote_agents_3p_devbox/git-simplify-cold-001"
        let cloudUnpagedId = "v1/default/jetski_remote_agents_3p_devbox/unpaged-hydrate-002"
        let cloudTimeoutId = "v1/default/jetski_remote_agents_3p_devbox/cold-timeout-003"
        let cloudAuthId = "v1/default/jetski_remote_agents_3p_devbox/expired-cookie-004"

        let convGit = pbStr(1, "Git命令显示简化设置")
            + pbVarint(2, 12)
            + pbLen(3, pbVarint(1, 1_740_002_000))
            + pbStr(4, cloudGitId)
            + pbVarint(5, 1)
        let listResp = pbLen(1, convGit)

        let gitStep = pbVarint(1, 15) + pbVarint(4, 3) + pbLen(20, pbStr(1, "Loaded directly from aicode without Desktop 504"))
        let gitStepsUpdate = pbLen(1, Data(ProtobufStepCodec.encodeVarint(0))) + pbLen(2, gitStep) + pbVarint(3, 1)
        let gitAgentUpdate = pbStr(1, cloudGitId) + pbVarint(3, 1) + pbLen(7, pbLen(1, gitStepsUpdate))
        let gitGetResp = pbStr(1, cloudGitId) + pbLen(2, gitAgentUpdate)

        let emptyGetResp = pbStr(1, cloudUnpagedId)
        let unpagedStep = pbVarint(1, 15) + pbVarint(4, 3) + pbLen(20, pbStr(1, "Recovered via unpaged GetConversation"))
        let unpagedStepsUpdate = pbLen(1, Data(ProtobufStepCodec.encodeVarint(0))) + pbLen(2, unpagedStep) + pbVarint(3, 1)
        let unpagedAgentUpdate = pbStr(1, cloudUnpagedId) + pbVarint(3, 1) + pbLen(7, pbLen(1, unpagedStepsUpdate))
        let unpagedGetResp = pbStr(1, cloudUnpagedId) + pbLen(2, unpagedAgentUpdate)

        final class IsolationProbeBox: @unchecked Sendable {
            private let lock = NSLock()
            var desktopStreamProxyHits = 0
            var unpagedCalls = 0
            func recordDesktopStream() { lock.lock(); desktopStreamProxyHits += 1; lock.unlock() }
            func recordUnpaged() { lock.lock(); unpagedCalls += 1; lock.unlock() }
        }
        let probe = IsolationProbeBox()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let body = CompatMockURLProtocol.readBody(from: req)
            let bodyStr = String(decoding: body, as: UTF8.self)
            if req.url?.host == "aicode.clients6.google.com" {
                let rpc = (path as NSString).lastPathComponent
                switch rpc {
                case "ListProjects":
                    return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, Data())
                case "ListConversations":
                    return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, listResp)
                case "StreamAgentStateUpdates":
                    return (HTTPURLResponse(url: req.url!, statusCode: 403, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, Data("permission_denied".utf8))
                case "GetConversation":
                    let rawBytes = [UInt8](body)
                    let hasPageSizeTag = (0..<max(0, rawBytes.count - 1)).contains { rawBytes[$0] == 0x18 }
                    if bodyStr.contains(cloudGitId) {
                        return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, gitGetResp)
                    } else if bodyStr.contains(cloudUnpagedId) {
                        if hasPageSizeTag {
                            return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, emptyGetResp)
                        }
                        probe.recordUnpaged()
                        return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, unpagedGetResp)
                    } else if bodyStr.contains(cloudTimeoutId) {
                        throw URLError(.timedOut)
                    } else if bodyStr.contains(cloudAuthId) {
                        return (HTTPURLResponse(url: req.url!, statusCode: 401, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, Data("unauthenticated".utf8))
                    }
                    return (HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, Data())
                default:
                    return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, Data())
                }
            }
            if path.hasSuffix("/ListInstances") {
                let onlineJspb = """
                [[["online-mac-1",["devstation-mac-mini","2.34.0",true],1,[1740000000,0]]],5]
                """
                return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!, Data(onlineJspb.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!, Data("[\"e30=\",[[\"content-type\",\"application/json\"]],200]".utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                probe.recordDesktopStream()
                throw URLError(.timedOut)
            }
            return (HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "online-mac-1",
                hostname: "devstation-mac-mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/online-mac-1")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        _ = try await client.verifyConnection()
        _ = try await client.subscribeAgentStateStreamDirectCloud(cascadeId: cloudGitId, initialSteps: []) { _ in }

        let gitSteps = try await client.fetchAllTrajectorySteps(cascadeId: cloudGitId, knownStepCount: 12, isCloud: true)
        XCTAssertEqual(gitSteps.count, 1)
        XCTAssertEqual(gitSteps.first?.plannerResponse?.response, "Loaded directly from aicode without Desktop 504")

        let unpagedSteps = try await client.fetchAllTrajectorySteps(cascadeId: cloudUnpagedId, knownStepCount: 4, isCloud: true)
        XCTAssertEqual(unpagedSteps.count, 1)
        XCTAssertEqual(unpagedSteps.first?.plannerResponse?.response, "Recovered via unpaged GetConversation")
        XCTAssertEqual(probe.unpagedCalls, 1)

        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: cloudTimeoutId, knownStepCount: 8, isCloud: true)
            XCTFail("Expected Cloud 504 timeout")
        } catch let AntigravityRPCError.httpError(code, body) {
            XCTAssertEqual(code, 504)
            XCTAssertTrue(body.contains("Antigravity Cloud timed out"))
            XCTAssertFalse(body.contains("Antigravity Desktop"))
        }

        do {
            _ = try await client.fetchAllTrajectorySteps(cascadeId: cloudAuthId, knownStepCount: 5, isCloud: true)
            XCTFail("Expected Unauthorized on 401")
        } catch AntigravityRPCError.unauthorized {
            // Expected
        }
        XCTAssertEqual(probe.desktopStreamProxyHits, 0)
    }

    func testCloudPartialListTimeoutPreservesActiveSummaryAndBareUuidSeedsProbeDevboxPrefix() async throws {
        func pbTag(_ field: Int, _ wire: Int) -> Data {
            Data(ProtobufStepCodec.encodeVarint(UInt64((field << 3) | (wire & 0x07))))
        }
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var d = pbTag(field, 2)
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            d.append(payload)
            return d
        }
        func pbStr(_ field: Int, _ value: String) -> Data {
            pbLen(field, Data(value.utf8))
        }
        func pbVarint(_ field: Int, _ value: UInt64) -> Data {
            var d = pbTag(field, 0)
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(value))
            return d
        }

        let bareUuid = "47c64272-a9c9-4550-bff8-eedc26f4e897"
        let qualifiedDevboxId = "v1/default/jetski_remote_agents_3p_devbox/\(bareUuid)"
        XCTAssertTrue(AntigravityCloudDetector.matchesCascadeIdentifier(bareUuid, qualifiedDevboxId))
        XCTAssertEqual(
            AntigravityCloudDetector.preferCanonicalCascadeId(existingId: bareUuid, incomingId: qualifiedDevboxId),
            qualifiedDevboxId
        )

        let listProjectsResp = pbLen(
            1,
            pbStr(1, "proj-pocket-ag") + pbStr(2, "venciallee/PocketAntigravity")
        )
        let tailStep = pbVarint(1, 15) + pbVarint(4, 2) + pbLen(20, pbStr(1, "Viewing KMP authoritativeCloudId"))
        let stepsUpdate = pbLen(1, Data(ProtobufStepCodec.encodeVarint(599))) + pbLen(2, tailStep) + pbVarint(3, 600)
        let agentUpdate = pbStr(1, qualifiedDevboxId) + pbVarint(3, 2) + pbLen(7, pbLen(1, stepsUpdate))
        let page0Resp = pbStr(1, qualifiedDevboxId) + pbLen(2, agentUpdate)

        final class BareProbeBox: @unchecked Sendable {
            private let lock = NSLock()
            var seenCandidates: [String] = []
            var observedStatus: CortexStepStatus?
            var observedTotal: Int?
            func recordCandidate(_ s: String) { lock.lock(); seenCandidates.append(s); lock.unlock() }
            func recordStatus(_ st: CortexStepStatus?, _ tot: Int?) {
                lock.lock()
                observedStatus = st
                observedTotal = tot
                lock.unlock()
            }
        }
        let probe = BareProbeBox()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let body = CompatMockURLProtocol.readBody(from: req)
            let bodyStr = String(decoding: body, as: UTF8.self)
            if req.url?.host == "aicode.clients6.google.com" {
                let rpc = (path as NSString).lastPathComponent
                switch rpc {
                case "ListProjects":
                    return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, listProjectsResp)
                case "ListConversations":
                    throw URLError(.timedOut)
                case "GetConversation":
                    probe.recordCandidate(bodyStr)
                    if bodyStr.contains(qualifiedDevboxId) {
                        return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, page0Resp)
                    }
                    return (HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, Data())
                default:
                    return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!, Data())
                }
            }
            if path.hasSuffix("/ListInstances") {
                let offlineJspb = """
                [[["offline-mac-1",["MacBook Pro","2.34.0",false],2,[1740000000,0]]],5]
                """
                return (HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!, Data(offlineJspb.utf8))
            }
            throw URLError(.timedOut)
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "offline-mac-1",
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-1")!,
                isOnline: false
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.seedRelayState(
            resolvedInstanceUuid: nil,
            authUser: nil,
            relayApiKey: nil,
            relayInstances: [],
            cloudConversationIds: [bareUuid]
        )

        let refresh = try await client.fetchFederatedWorkspacesAndSummaries(
            includeLocal: false,
            includeCloud: true
        )
        XCTAssertEqual(refresh.cloudProjects.count, 1)
        XCTAssertFalse(refresh.cloudSucceeded)

        let steps = try await client.fetchAllTrajectorySteps(
            cascadeId: bareUuid,
            knownStepCount: 24,
            isCloud: false,
            onPartialStatus: { st, tot in
                probe.recordStatus(st, tot)
            }
        )
        XCTAssertEqual(steps.count, 1)
        XCTAssertEqual(steps.first?.plannerResponse?.response, "Viewing KMP authoritativeCloudId")
        XCTAssertEqual(probe.observedStatus, .inProgress)
        XCTAssertEqual(probe.observedTotal, 600)
        XCTAssertTrue(probe.seenCandidates.contains { $0.contains(qualifiedDevboxId) })

        await MainActor.run {
            let store = AntigravitySessionStore(
                activeHost: RemoteHostInstance(
                    instanceId: "offline-mac-1",
                    hostname: "MacBook Pro",
                    channel: .cloudRelay,
                    endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-1")!,
                    isOnline: false
                ),
                createInitialRPCClient: false
            )
            store.isNetworkingSuspended = true
            let cloudProj = ProjectWorkspace(
                id: "venciallee/PocketAntigravity",
                name: "venciallee/PocketAntigravity",
                pathDisplay: "github.com/venciallee/PocketAntigravity",
                workspaceUri: "cloud://venciallee/PocketAntigravity",
                runtime: .cloud,
                hostName: "Antigravity",
                activeBranch: "main",
                cloudProjectId: "proj-pocket-ag"
            )
            store.projects = [cloudProj]
            store.selectedProjectId = cloudProj.id
            let activeSum = CascadeSummary(
                cascadeId: qualifiedDevboxId,
                title: "WebView Log Errors",
                projectSlug: cloudProj.id,
                workspaceUri: cloudProj.workspaceUri,
                branchName: "main",
                status: .inProgress,
                stepCount: 600,
                isCloud: true,
                cloudProjectId: "proj-pocket-ag",
                originHostName: "Antigravity",
                hasResolvedTitle: true
            )
            store.summaries = [activeSum]
            store.activeCascadeId = qualifiedDevboxId
            store.activeRoute = .cascadeChat(qualifiedDevboxId)
            // Even while stepsByCascadeId[qualifiedDevboxId] is still empty (`GetConversation` in flight),
            // activeSummary must be preserved and bare UUIDs in a Cloud project must resolve as Cloud runtime!
            XCTAssertTrue(store.shouldPreserveLocalSummaryDuringRefresh(activeSum))
            XCTAssertTrue(store.resolveEffectiveCloudRuntime(for: bareUuid, summary: nil))
            XCTAssertTrue(store.resolveEffectiveCloudRuntime(for: "99887766-5544-3322-1100-aabbccddeeff", summary: nil))
        }
    }

    func testMessageSendLatencyGuardrailsDirectCloudSelfHealNegativeCacheAndProto3EmptyStream() async throws {
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbVarint(_ field: Int, _ value: Int) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, value))))
            return out
        }
        func pbStr(_ field: Int, _ value: String) -> Data { pbLen(field, Data(value.utf8)) }

        // 1. DirectOnePlatformCodec strips synthetic `cloud://` / `https://` URIs and omits synthetic 401..413 model enums
        let encodedStart = DirectOnePlatformCodec.encodeStartCascadeRequest(
            initialPrompt: "这么多 Git 命令要显示吗",
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            projectId: "a1b2c3d4-0002-4000-8000-000000000002-v2",
            workspaceUris: ["cloud://venciallee/PocketAntigravity", "https://github.com/venciallee/PocketAntigravity"]
        )
        let encodedStartStr = String(decoding: encodedStart, as: UTF8.self)
        XCTAssertFalse(encodedStartStr.contains("cloud://"))
        XCTAssertFalse(encodedStartStr.contains("github.com"))
        XCTAssertEqual(ProtobufStepCodec.modelEnumInt(fromProtoName: "MODEL_GOOGLE_GEMINI_4_NEON"), 401)
        XCTAssertFalse(ProtobufStepCodec.isValidDirectOnePlatformModelEnum(401))
        XCTAssertTrue(ProtobufStepCodec.isValidDirectOnePlatformModelEnum(1037))

        final class LatencyGuardBox: @unchecked Sendable {
            private let lock = NSLock()
            private var ensureEnvCalls = 0
            private var directStartCalls = 0
            private var directGetCalls = 0
            private var directSendCalls = 0
            private var relaySendCalls = 0
            private var relayStreamCalls = 0

            func nextEnsureEnv() -> Int {
                lock.lock(); defer { lock.unlock() }
                ensureEnvCalls += 1
                return ensureEnvCalls
            }
            func nextStart() -> Int {
                lock.lock(); defer { lock.unlock() }
                directStartCalls += 1
                return directStartCalls
            }
            func incGet() { lock.lock(); defer { lock.unlock() }; directGetCalls += 1 }
            func incDirectSend() { lock.lock(); defer { lock.unlock() }; directSendCalls += 1 }
            func incRelaySend() { lock.lock(); defer { lock.unlock() }; relaySendCalls += 1 }
            func incRelayStream() { lock.lock(); defer { lock.unlock() }; relayStreamCalls += 1 }
            func snapshot() -> (ensureEnv: Int, start: Int, get: Int, directSend: Int, relaySend: Int, relayStream: Int) {
                lock.lock(); defer { lock.unlock() }
                return (ensureEnvCalls, directStartCalls, directGetCalls, directSendCalls, relaySendCalls, relayStreamCalls)
            }
        }

        let bareRelayUuid = "d2f5d693-52a0-48fb-8c68-9e083044fbcf"
        let bareStartedUuid = "bb9e1273-4f12-4090-9f16-112233445566"
        let createdDirectId = "v1/default/jetski_remote_agents_3p_devbox/99aa88bb-77cc-44dd-88ee-001122334455"
        let invalidArgStatus = pbVarint(1, 3) + pbStr(2, "Request contains an invalid argument.")
        let notFoundStatus = pbVarint(1, 5) + pbStr(2, "Conversation not found")
        let aceEnvStartingResp: Data = {
            let ace = pbStr(1, "vm-swift-fast-01") + pbVarint(2, 1)
            let env = pbLen(3, ace) + pbVarint(4, 1)
            return pbLen(1, env)
        }()
        let aceEnvConnectedResp: Data = {
            let ace = pbStr(1, "vm-swift-fast-01") + pbVarint(2, 4)
            let env = pbLen(3, ace) + pbVarint(4, 2)
            return pbLen(1, env)
        }()
        let startCreatedResp = pbStr(1, createdDirectId)
        let box = LatencyGuardBox()

        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let body = CompatMockURLProtocol.readBody(from: req)
            let bodyStr = String(decoding: body, as: UTF8.self)
            if req.url?.host == "aicode.clients6.google.com" {
                let rpc = (path as NSString).lastPathComponent
                switch rpc {
                case "EnsureEnvironment":
                    let pollNo = box.nextEnsureEnv()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, pollNo >= 2 ? aceEnvConnectedResp : aceEnvStartingResp)
                case "StartCascade":
                    let callNo = box.nextStart()
                    if callNo == 1 {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                        return (resp, invalidArgStatus)
                    }
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, startCreatedResp)
                case "GetConversation":
                    box.incGet()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, notFoundStatus)
                case "SendUserCascadeMessage":
                    box.incDirectSend()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, notFoundStatus)
                default:
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, Data())
                }
            }
            if path.hasSuffix("/ListInstances") {
                let onlineJspb = """
                [[["mac-mini-1",["Mac Mini","2.34.0",true],1,[1740000000,0]]],1]
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(onlineJspb.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                if bodyStr.contains("StartCascade") {
                    let b64 = Data(#"{"cascadeId":"\#(bareStartedUuid)"}"#.utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                    return (resp, Data(#"[["\#(b64)",[["content-type","application/json"]]],null]"#.utf8))
                }
                if bodyStr.contains("SendUserCascadeMessage") {
                    box.incRelaySend()
                }
                let b64 = Data("{}".utf8).base64EncodedString()
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(#"[["\#(b64)",[["content-type","application/json"]]],null]"#.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                box.incRelayStream()
                let proto3Empty = Data(#"{"update":{"mainTrajectoryUpdate":{"stepsUpdate":{}}}}"#.utf8)
                var connectFrame = Data(count: 5)
                connectFrame[0] = 0
                let len = UInt32(proto3Empty.count).bigEndian
                withUnsafeBytes(of: len) { connectFrame.replaceSubrange(1..<5, with: $0) }
                connectFrame.append(proto3Empty)
                let b64 = connectFrame.base64EncodedString()
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(#"[["\#(b64)",[["content-type","application/connect+json"]]],null]"#.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "mac-mini-1",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/mac-mini-1")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )

        // 2. Atomic StartCascade polls EnsureEnvironment until CONNECTED and self-heals HTTP 400 configOverrides via 1x retry
        let created = try await client.tryStartAndSendDirectCloudCascade(
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            message: "Fix slow send",
            modelId: "MODEL_PLACEHOLDER_M99",
            permissionPreset: .defaultPolicy,
            cloudProjectId: "a1b2c3d4-0002-4000-8000-000000000002-v2"
        )
        XCTAssertEqual(created, createdDirectId)
        XCTAssertEqual(box.snapshot().ensureEnv, 2, "EnsureEnvironment must poll STARTING -> CONNECTED before StartCascade")
        XCTAssertEqual(box.snapshot().start, 2)

        // 3. Multi-photo send on unmapped bare UUID pre-probes GetConversation(pageSize: 1) without uploading media to 404s,
        //    then negative-caches the UUID for 0ms subsequent sync & proto3 omitted-totalLength stream fast settle!
        let photo1 = ComposerAttachmentChip(
            id: "p1",
            kind: .imageScreenshot,
            label: "photo-1.jpg",
            targetUri: "attachment://photo/p1/photo-1.jpg",
            mimeType: "image/jpeg",
            byteSize: 24,
            inlineBase64Data: "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo="
        )
        do {
            try await client.sendUserCascadeMessage(
                cascadeId: bareRelayUuid,
                message: "简化 Git 命令显示",
                attachments: [photo1],
                modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
                isCloud: true
            )
            XCTFail("Expected HTTP 404 without Desktop Relay fallback by default")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 404)
        }
        let afterDefaultSend = box.snapshot()
        XCTAssertEqual(afterDefaultSend.directSend, 0, "Inline photo payload must never be uploaded to 404 OnePlatform endpoints")
        XCTAssertEqual(afterDefaultSend.get, 3)
        XCTAssertEqual(afterDefaultSend.relaySend, 0, "Default Cloud policy must NOT fall back to Desktop Relay")

        do {
            _ = try await client.fetchAllTrajectorySteps(
                cascadeId: bareRelayUuid,
                knownStepCount: 0,
                isCloud: true
            )
            XCTFail("Expected HTTP 404 without Desktop StreamProxyCommand fallback by default")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 404)
        }
        let afterDefaultSync = box.snapshot()
        XCTAssertEqual(afterDefaultSync.get, 3, "Negative-cached bare UUID must skip Direct OnePlatform GetConversation in 0ms")
        XCTAssertEqual(afterDefaultSync.relayStream, 0)

        do {
            _ = try await client.startCascade(
                workspaceUri: "cloud://venciallee/PocketAntigravity",
                initialPrompt: "",
                modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
                cloudProjectId: "a1b2c3d4-0002-4000-8000-000000000002-v2",
                isCloud: true
            )
            XCTFail("Expected HTTP 400 on empty Cloud prompt by default")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 400)
        }

        // Explicit future manual Desktop Relay opt-in (`setAllowCloudDesktopRelayFallback(true)`):
        await client.setAllowCloudDesktopRelayFallback(true)
        try await client.sendUserCascadeMessage(
            cascadeId: bareRelayUuid,
            message: "简化 Git 命令显示",
            attachments: [photo1],
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            isCloud: true
        )
        XCTAssertEqual(box.snapshot().relaySend, 1)

        let syncStart = Date()
        let emptySteps = try await client.fetchAllTrajectorySteps(
            cascadeId: bareRelayUuid,
            knownStepCount: 0,
            isCloud: true
        )
        let afterSync = box.snapshot()
        XCTAssertTrue(emptySteps.isEmpty)
        XCTAssertEqual(afterSync.get, 3)
        XCTAssertEqual(afterSync.relayStream, 2)
        XCTAssertLessThan(Date().timeIntervalSince(syncStart), 2.5)

        let emptyStarted = try await client.startCascade(
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            initialPrompt: "",
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            cloudProjectId: "a1b2c3d4-0002-4000-8000-000000000002-v2",
            isCloud: true
        )
        XCTAssertEqual(emptyStarted, bareStartedUuid)
        XCTAssertEqual(box.snapshot().start, 2)
    }

    @MainActor
    func testEmptyCloudProjectDraftStaysLazyUntilFirstSend() async throws {
        let store = AntigravitySessionStore.makeLiveStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        let cloudProj = ProjectWorkspace(
            id: "venciallee/PocketAntigravity",
            name: "venciallee/PocketAntigravity",
            pathDisplay: "cloud://venciallee/PocketAntigravity",
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            runtime: .cloud,
            hostName: "Antigravity Cloud",
            activeBranch: "main",
            cloudProjectId: "a1b2c3d4-0002-4000-8000-000000000002-v2"
        )
        store.projects = [cloudProj]
        let lazyDraftId = store.createConversationInProject(cloudProj.id, isCloudOverride: true)
        try? await Task.sleep(nanoseconds: 120_000_000)
        XCTAssertTrue(lazyDraftId.hasPrefix("cas-"))
        XCTAssertEqual(store.activeCascadeId, lazyDraftId, "Empty Cloud + draft must remain lazy cas-* until first Send")
    }

    @MainActor
    func testCloudRelayNoDesktopFallbackByDefaultThreeRetriesWithBackoffAndStoreManualRetry() async throws {
        func pbTag(_ field: Int, _ wire: Int) -> Data {
            Data(ProtobufStepCodec.encodeVarint(UInt64((field << 3) | (wire & 0x07))))
        }
        func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = pbTag(field, 2)
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        func pbStr(_ field: Int, _ value: String) -> Data { pbLen(field, Data(value.utf8)) }
        func pbVarint(_ field: Int, _ value: Int) -> Data {
            var out = pbTag(field, 0)
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, value))))
            return out
        }

        // Verify production defaults: 500ms base exponential backoff & allowCloudDesktopRelayFallback == false
        let prodClient = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "prod-mac-1",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/prod-mac-1")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000"
        )
        let defaultFallback = await prodClient.shouldFallbackCloudToDesktopRelay()
        let defaultDelay = await prodClient.directCloudRetryBaseDelayMs
        XCTAssertFalse(defaultFallback)
        XCTAssertEqual(defaultDelay, 500)

        final class CloudRetryStateBox: @unchecked Sendable {
            private let lock = NSLock()
            var startCalls = 0
            var sendCalls = 0
            var getCalls = 0
            var streamCalls = 0
            var listCalls = 0
            var relayTunnelHits = 0
            var forceSendExhaust = false
            var forceStoreStartFail = true
            var storeStartCalls = 0

            func nextStart() -> Int { lock.lock(); defer { lock.unlock() }; startCalls += 1; return startCalls }
            func nextSend() -> (Int, Bool) { lock.lock(); defer { lock.unlock() }; sendCalls += 1; return (sendCalls, forceSendExhaust) }
            func nextGet() -> Int { lock.lock(); defer { lock.unlock() }; getCalls += 1; return getCalls }
            func nextStream() -> Int { lock.lock(); defer { lock.unlock() }; streamCalls += 1; return streamCalls }
            func nextList() -> Int { lock.lock(); defer { lock.unlock() }; listCalls += 1; return listCalls }
            func incRelay() { lock.lock(); defer { lock.unlock() }; relayTunnelHits += 1 }
            func setSendExhaust(_ exhaust: Bool) { lock.lock(); defer { lock.unlock() }; sendCalls = 0; forceSendExhaust = exhaust }
            func nextStoreStart() -> (Int, Bool) { lock.lock(); defer { lock.unlock() }; storeStartCalls += 1; return (storeStartCalls, forceStoreStartFail) }
            func setStoreStartFail(_ fail: Bool) { lock.lock(); defer { lock.unlock() }; forceStoreStartFail = fail }
        }

        let cloudCid = "v1/default/jetski_remote_agents_3p_devbox/swift-backoff-cloud-01"
        let cloudCidPayload = pbStr(1, cloudCid)
        let stepUser = pbVarint(1, 14) + pbVarint(4, 3) + pbLen(19, pbStr(2, "Hello Swift Cloud"))
        let stepReply = pbVarint(1, 15) + pbVarint(4, 3) + pbLen(20, pbStr(1, "Recovered on retry"))
        var packedIndices = Data()
        packedIndices.append(contentsOf: ProtobufStepCodec.encodeVarint(0))
        packedIndices.append(contentsOf: ProtobufStepCodec.encodeVarint(1))
        let stepsUpdate = pbLen(1, packedIndices) + pbLen(2, stepUser) + pbLen(2, stepReply) + pbVarint(3, 2)
        let agentUpdate = pbStr(1, cloudCid) + pbVarint(3, 1) + pbLen(7, pbLen(1, stepsUpdate))
        let getConvPayload = pbStr(1, cloudCid) + pbLen(2, agentUpdate)
        let streamMsg = pbLen(1, agentUpdate)
        let pbStreamBytes = pbLen(1, streamMsg) + pbLen(2, pbVarint(1, 0))
        let streamB64 = Data(pbStreamBytes.base64EncodedString().utf8)

        let box = CloudRetryStateBox()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            if req.url?.host == "aicode.clients6.google.com" {
                switch (path as NSString).lastPathComponent {
                case "StartCascade":
                    let n = box.nextStart()
                    if n <= 2 {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("unavailable".utf8))
                    }
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, cloudCidPayload)
                case "SendUserCascadeMessage":
                    let (n, exhaust) = box.nextSend()
                    if exhaust || n <= 2 {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 502, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("bad_gateway".utf8))
                    }
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, cloudCidPayload)
                case "GetConversation":
                    let n = box.nextGet()
                    if n <= 3 {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 504, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("gateway_timeout".utf8))
                    }
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, getConvPayload)
                case "StreamAgentStateUpdates":
                    let n = box.nextStream()
                    if n <= 2 {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("unavailable".utf8))
                    }
                    let resp = HTTPURLResponse(
                        url: req.url!,
                        statusCode: 200,
                        httpVersion: "HTTP/1.1",
                        headerFields: [
                            "Content-Type": "text/plain",
                            "X-Goog-Safety-Encoding": "base64",
                            "X-Goog-Safety-Content-Type": "application/x-protobuf"
                        ]
                    )!
                    return (resp, streamB64)
                case "ListConversations":
                    _ = box.nextList()
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("unavailable".utf8))
                case "ListProjects":
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("unavailable".utf8))
                default:
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, Data())
                }
            }
            if path.hasSuffix("/ListInstances") {
                let onlineJspb = #"[[["online-mac-1",["Mac Mini","2.34.0",true],1,[1740000000,0]]],1]"#
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(onlineJspb.utf8))
            }
            if path.hasSuffix("/ProxyCommand") || path.hasSuffix("/StreamProxyCommand") {
                box.incRelay()
                let b64 = Data("{}".utf8).base64EncodedString()
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(#"[["\#(b64)",[["content-type","application/json"]]],null]"#.utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "online-mac-1",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/online-mac-1")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setDirectCloudRetryBaseDelayMs(35)
        _ = try await client.resolveCloudRelayInstance()

        // 1. Atomic Cloud send recovers on attempt 3 (`503 -> 503 -> 200`)
        let created = try await client.tryStartAndSendDirectCloudCascade(
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            message: "Hello Swift Cloud",
            cloudProjectId: "proj-1"
        )
        XCTAssertEqual(created, cloudCid)
        XCTAssertEqual(box.startCalls, 3)

        // 2. Follow-up Cloud send recovers on attempt 3 (`502 -> 502 -> 200`), and 4-attempt exhaustion waits exponential backoff (`35+70+140=245ms`)
        try await client.sendUserCascadeMessage(cascadeId: cloudCid, message: "Turn 2", modelId: "MODEL_PLACEHOLDER_M37", isCloud: true)
        XCTAssertEqual(box.sendCalls, 3)

        box.setSendExhaust(true)
        let backoffStart = Date()
        do {
            try await client.sendUserCascadeMessage(cascadeId: cloudCid, message: "Turn 3 fails", modelId: "MODEL_PLACEHOLDER_M37", isCloud: true)
            XCTFail("Expected Cloud send exhaustion error")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 502)
        }
        let backoffElapsedMs = Date().timeIntervalSince(backoffStart) * 1000.0
        XCTAssertEqual(box.sendCalls, 4)
        XCTAssertGreaterThanOrEqual(backoffElapsedMs, 200.0, "Expected 35+70+140=245ms exponential backoff")

        // 3. Cloud pull (`fetchAllTrajectorySteps`) recovers on attempt 4 (`504 -> 504 -> 504 -> 200`)
        let pulled = try await client.fetchAllTrajectorySteps(cascadeId: cloudCid, knownStepCount: 2, isCloud: true)
        XCTAssertEqual(pulled.count, 2)
        XCTAssertEqual(box.getCalls, 4)

        // 4. Cloud live stream (`subscribeAgentStateStreamDirectCloud`) recovers on attempt 3 (`503 -> 503 -> 200`)
        final class UpdateCountBox: @unchecked Sendable {
            private let lock = NSLock()
            var count = 0
            func inc() { lock.lock(); count += 1; lock.unlock() }
        }
        let updBox = UpdateCountBox()
        let streamedOk = try await client.subscribeAgentStateStreamDirectCloud(cascadeId: cloudCid, initialSteps: []) { _ in
            updBox.inc()
        }
        XCTAssertTrue(streamedOk)
        XCTAssertEqual(updBox.count, 1)
        XCTAssertEqual(box.streamCalls, 3)

        // 5. Cloud state sync (`fetchFederatedWorkspacesAndSummaries`) runs 4 attempts on `ListConversations` with 0 Desktop Relay hits
        let syncRes = try await client.fetchFederatedWorkspacesAndSummaries(
            skipRelayListRefresh: true,
            includeLocal: false,
            includeCloud: true,
            includeJetboxSnapshot: false
        )
        XCTAssertFalse(syncRes.cloudSucceeded)
        XCTAssertEqual(box.listCalls, 4)
        XCTAssertEqual(box.relayTunnelHits, 0, "Online Desktop Mac Relay must NEVER be called for Cloud operations")

        // 6. AntigravitySessionStore UX: failed Cloud send while phone is online surfaces immediate Retry banner (NOT Outbox) and manual retry succeeds!
        let storeSession = makeMockSession { req in
            let path = req.url?.path ?? ""
            if req.url?.host == "aicode.clients6.google.com" {
                if (path as NSString).lastPathComponent == "StartCascade" {
                    let (_, shouldFail) = box.nextStoreStart()
                    if shouldFail {
                        let resp = HTTPURLResponse(url: req.url!, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("unavailable".utf8))
                    }
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                    return (resp, cloudCidPayload)
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, getConvPayload)
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-swift-cloud-retry-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        let storeHost = RemoteHostInstance(
            instanceId: "online-mac-1",
            hostname: "Mac Mini",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/online-mac-1")!,
            isOnline: true
        )
        let storeRpcClient = AntigravityRPCClient(
            host: storeHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: storeSession
        )
        store.rpcClient = storeRpcClient
        store.activeHost = storeHost
        store.hosts = [storeHost]
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        let cloudProj = ProjectWorkspace(
            id: "proj-cloud-swift",
            name: "venciallee/PocketAntigravity",
            pathDisplay: "cloud://venciallee/PocketAntigravity",
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            runtime: .cloud,
            hostName: "Antigravity Cloud",
            activeBranch: "main",
            cloudProjectId: "proj-cloud-swift"
        )
        store.projects = [cloudProj]

        let draftCid = store.createConversationInProject(
            cloudProj.id,
            title: "Retry Swift Cloud",
            initialPrompt: "Retry Swift Cloud",
            isCloudOverride: true
        )
        for _ in 0..<80 {
            if store.stepLoadErrorText != nil { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertEqual(box.storeStartCalls, 4, "Store Cloud send must run 1 initial + 3 retries = 4 attempts")
        XCTAssertEqual(store.pendingOutboxCount, 0, "Cloud failure while device has internet must NOT queue silently in Outbox")
        XCTAssertNotNil(store.stepLoadErrorText, "Failed Cloud send must immediately inform user")
        XCTAssertNotNil(store.activeFailedSend)

        box.setStoreStartFail(false)
        store.retryLastFailedSend(for: draftCid)
        for _ in 0..<80 {
            if store.activeCascadeId == cloudCid && store.stepLoadErrorText == nil { break }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertEqual(store.activeCascadeId, cloudCid)
        XCTAssertNil(store.stepLoadErrorText)
    }

    @MainActor
    func testInlineMediaBudgetOutboxTimeoutClassificationAndCloudStartSendBackendReuse() async throws {
        // 1. Multi-photo InlineMediaBudget parity
        XCTAssertEqual(InlineMediaBudget.perImageByteBudget(totalImageCount: 1), 560 * 1024)
        XCTAssertEqual(InlineMediaBudget.perImageByteBudget(totalImageCount: 3), 512 * 1024)
        XCTAssertEqual(InlineMediaBudget.perImageByteBudget(totalImageCount: 4), 384 * 1024)
        XCTAssertLessThanOrEqual(InlineMediaBudget.perImageByteBudget(totalImageCount: 5) * 5, InlineMediaBudget.maxTotalTurnImageBytes)
        XCTAssertEqual(InlineMediaBudget.maxDimensionPx(forByteBudget: 512 * 1024), 1440)
        XCTAssertEqual(InlineMediaBudget.maxDimensionPx(forByteBudget: 384 * 1024), 1280)
        XCTAssertEqual(InlineMediaBudget.maxDimensionPx(forByteBudget: 240 * 1024), 1080)

        // 2. Online request timeout / 401 / 413 must NOT get trapped in Outbox, while genuine offline errors DO queue
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                URLError(.timedOut),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                AntigravityRPCError.unauthorized("Expired cookie"),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 413, body: "Payload too large"),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 504, body: "Antigravity Cloud timed out"),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertTrue(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                URLError(.networkConnectionLost),
                isDeviceNetworkReachable: true
            )
        )
        XCTAssertTrue(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                URLError(.timedOut),
                isDeviceNetworkReachable: false
            )
        )
        XCTAssertTrue(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 503, body: "Desktop temporarily offline"),
                isDeviceNetworkReachable: true
            )
        )

        // 3. Explicit opt-in Desktop Cloud Relay fallback: StartCascade -> SendUserCascadeMessage with 3 photos
        //    must reuse learned `backend: BACKEND_TYPE_REMOTE_AICODE` on Attempt 1 without LoadTrajectory!
        let hostUuid = "d25a1fd8-86d5-4478-b0c1-2155382cd6c7-v2"
        let peerUuid = "a1b2c3d4-0002-4000-8000-000000000002-v2"
        let mintedBareUuid = "d2f5d693-b602-40bb-b27e-539e00000001"
        let probe = CompatCloudWakeProbeState()
        let counter = CompatRequestCounter()

        let session = makeMockSession { req in
            let url = req.url!
            let path = url.path
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if url.host == "aicode.clients6.google.com" {
                let resp = HTTPURLResponse(url: url, statusCode: 403, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, Data())
            }
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(hostUuid)\",[\"mbp01a2b3c-dark-ray\",\"2.36.0\",true],1,[1740000000,0]],[\"\(peerUuid)\",[\"mac-mini-peer\",\"2.36.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let targetInst = arr.first?.stringValue ?? ""
                let rpcPath = arr.count > 1 ? (arr[1].stringValue ?? "") : ""
                let method = rpcPath.split(separator: "/").last.map(String.init) ?? ""
                let b64Payload = arr.count > 2 ? (arr[2].stringValue ?? "") : ""
                let innerData = CloudRelayJSPBCodec.decodeBase64Flexible(b64Payload) ?? Data()
                let innerObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]
                counter.record(path: "/\(method)")

                if method == "StartCascade" {
                    let okB64 = Data("{\"cascadeId\":\"\(mintedBareUuid)\"}".utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
                if method == "SendUserCascadeMessage" {
                    probe.recordLoadPayload(innerObj)
                    if targetInst != hostUuid || innerObj["backend"]?.stringValue != "BACKEND_TYPE_REMOTE_AICODE" {
                        let nfB64 = Data("{\"code\":\"not_found\",\"message\":\"trajectory not found\"}".utf8).base64EncodedString()
                        let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                        return (resp, Data("[\"\(nfB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                    }
                    let okB64 = Data("{}".utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
            }
            let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: hostUuid,
                hostname: "mbp01a2b3c-dark-ray",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setAllowCloudDesktopRelayFallback(true)
        _ = try await client.resolveCloudRelayInstance()

        let startedId = try await client.startCascade(
            workspaceUri: "cloud://sample_app_ai",
            initialPrompt: "Test geo fallback",
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            cloudProjectId: "proj-sample-cloud",
            isCloud: true
        )
        XCTAssertEqual(startedId, mintedBareUuid)

        let photos = (1...3).map { i in
            ComposerAttachmentChip(
                id: "p-\(i)",
                kind: .imageScreenshot,
                label: "photo-\(i).jpg",
                targetUri: "attachment://photo/\(i)/photo-\(i).jpg",
                mimeType: "image/jpeg",
                byteSize: 24,
                inlineBase64Data: "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo="
            )
        }
        try await client.sendUserCascadeMessage(
            cascadeId: startedId,
            message: "为什么移动端会话页要显示这么多细节啊？",
            attachments: photos,
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            isCloud: true
        )

        XCTAssertEqual(counter.count(forSuffix: "/LoadTrajectory"), 0, "Must not trigger LoadTrajectory on Relay-started Cloud session")
        XCTAssertEqual(probe.loadPayloads().count, 1, "Must succeed on Attempt 1 without 3x multi-photo re-uploads")
        XCTAssertEqual(probe.loadPayloads().first?["backend"]?.stringValue, "BACKEND_TYPE_REMOTE_AICODE")
    }

    func testDirectCloudEnsureEnvironmentPollsUntilConnectedPreconditionRecoveryAndErrorDetails() async throws {
        @Sendable func pbLen(_ field: Int, _ payload: Data) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            out.append(payload)
            return out
        }
        @Sendable func pbVarint(_ field: Int, _ value: Int) -> Data {
            var out = Data()
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
            out.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(max(0, value))))
            return out
        }
        @Sendable func pbStr(_ field: Int, _ value: String) -> Data { pbLen(field, Data(value.utf8)) }

        // 1. google.rpc.Status ErrorInfo & PreconditionFailure detail extraction
        let errInfoAny = pbStr(1, "type.googleapis.com/google.rpc.ErrorInfo")
            + pbLen(2, pbStr(1, "VM_NOT_READY") + pbStr(2, "aicode.googleapis.com"))
        let preconditionStatusWithInfo = pbVarint(1, 9)
            + pbStr(2, "Precondition check failed.")
            + pbLen(3, errInfoAny)
        XCTAssertEqual(
            ProtobufStepCodec.extractGoogleRpcStatusMessage(from: preconditionStatusWithInfo),
            "Precondition check failed. [VM_NOT_READY]"
        )
        let precondFailureAny = pbStr(1, "type.googleapis.com/google.rpc.PreconditionFailure")
            + pbLen(2, pbLen(1, pbStr(1, "VM") + pbStr(3, "3P microVM is still starting")))
        let precondStatusWithViolation = pbVarint(1, 9)
            + pbStr(2, "Precondition check failed.")
            + pbLen(3, precondFailureAny)
        XCTAssertEqual(
            ProtobufStepCodec.extractGoogleRpcStatusMessage(from: precondStatusWithViolation),
            "Precondition check failed. [3P microVM is still starting]"
        )

        // 2. Cold 3P VM polling + Standalone ("No Project") + Unready VM 504 + CancelCascade cleanup
        //    + StartCascade FAILED_PRECONDITION recovery + dormant SendUserCascadeMessage VM wake
        final class EnsureEnvRecoveryStateBox: @unchecked Sendable {
            private let lock = NSLock()
            private var mode: String = "cold-project"
            private var ensurePolls: Int = 0
            private var ensureBodies: [String] = []
            private var startBodies: [String] = []
            private var cancelBodies: [String] = []
            private var sendAttempts: Int = 0
            private var vmReady: Bool = false

            func reset(mode: String, vmReady: Bool = false) {
                lock.lock(); defer { lock.unlock() }
                self.mode = mode
                self.ensurePolls = 0
                self.ensureBodies = []
                self.startBodies = []
                self.cancelBodies = []
                self.sendAttempts = 0
                self.vmReady = vmReady
            }

            func recordEnsure(body: String) -> (mode: String, pollNo: Int) {
                lock.lock(); defer { lock.unlock() }
                ensurePolls += 1
                ensureBodies.append(body)
                return (mode, ensurePolls)
            }

            func setVmReady(_ ready: Bool) {
                lock.lock(); defer { lock.unlock() }
                vmReady = ready
            }

            func recordStart(body: String) -> (mode: String, ready: Bool) {
                lock.lock(); defer { lock.unlock() }
                startBodies.append(body)
                return (mode, vmReady)
            }

            func recordSend() -> (attempt: Int, ready: Bool) {
                lock.lock(); defer { lock.unlock() }
                sendAttempts += 1
                return (sendAttempts, vmReady)
            }

            func recordCancel(body: String) {
                lock.lock(); defer { lock.unlock() }
                cancelBodies.append(body)
            }

            func snapshot() -> (ensurePolls: Int, ensureBodies: [String], startBodies: [String], cancelBodies: [String], sendAttempts: Int) {
                lock.lock(); defer { lock.unlock() }
                return (ensurePolls, ensureBodies, startBodies, cancelBodies, sendAttempts)
            }
        }

        let createdCid = "v1/default/jetski_remote_agents_3p_devbox/connected-vm-chat-01"
        let standaloneCid = "v1/default/jetski_remote_agents_3p_devbox/standalone-vm-chat-02"
        let recoveredCid = "v1/default/jetski_remote_agents_3p_devbox/precond-recovered-03"
        let plainPreconditionStatus = pbVarint(1, 9) + pbStr(2, "Precondition check failed.")
        let state = EnsureEnvRecoveryStateBox()

        let session = makeMockSession { req in
            let url = req.url!
            let rpc = (url.path as NSString).lastPathComponent
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            let bodyText = String(decoding: bodyData, as: UTF8.self)
            let protoHeaders = ["Content-Type": "application/x-protobuf"]

            switch rpc {
            case "EnsureEnvironment":
                let (curMode, pollNo) = state.recordEnsure(body: bodyText)
                switch curMode {
                case "cold-project":
                    let connected = pollNo >= 3
                    if connected { state.setVmReady(true) }
                    let ace = pbStr(1, "ace-vm-project-01") + pbVarint(2, connected ? 4 : pollNo)
                    let env = pbLen(3, ace) + pbVarint(4, connected ? 2 : 1)
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, pbLen(1, env))
                case "standalone":
                    let connected = pollNo >= 2
                    if connected { state.setVmReady(true) }
                    let ace = pbStr(1, "ace-vm-standalone-02") + pbVarint(2, 2)
                    let env = pbLen(3, ace) + pbVarint(4, connected ? 2 : 1)
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, pbLen(1, env))
                case "never-connects":
                    let ace = pbStr(1, "ace-vm-stuck-03") + pbVarint(2, 1)
                    let env = pbLen(3, ace) + pbVarint(4, 1) // always STARTING
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, pbLen(1, env))
                case "precond-strip-vm":
                    let ace = pbStr(1, "ace-vm-rejected-04") + pbVarint(2, 4)
                    let env = pbLen(3, ace) + pbVarint(4, 2)
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, pbLen(1, env))
                case "wake-send":
                    let connected = pollNo >= 2
                    if connected { state.setVmReady(true) }
                    let ace = pbStr(1, "ace-vm-awake-05") + pbVarint(2, 4)
                    let env = pbLen(3, ace) + pbVarint(4, connected ? 2 : 1)
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, pbLen(1, env))
                default:
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, Data())
                }
            case "StartCascade":
                let (curMode, ready) = state.recordStart(body: String(decoding: bodyData, as: UTF8.self))
                switch curMode {
                case "cold-project":
                    if !ready {
                        let resp = HTTPURLResponse(url: url, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                        return (resp, plainPreconditionStatus)
                    }
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, pbStr(1, createdCid))
                case "standalone":
                    if !ready || !bodyText.contains("ace-vm-standalone-02") {
                        let resp = HTTPURLResponse(url: url, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                        return (resp, plainPreconditionStatus)
                    }
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, pbStr(1, standaloneCid))
                case "precond-strip-vm":
                    if bodyText.contains("ace-vm-rejected-04") {
                        let resp = HTTPURLResponse(url: url, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                        return (resp, preconditionStatusWithInfo)
                    }
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, pbStr(1, recoveredCid))
                default:
                    let resp = HTTPURLResponse(url: url, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, plainPreconditionStatus)
                }
            case "SendUserCascadeMessage":
                let (attempt, ready) = state.recordSend()
                if attempt == 1 || !ready {
                    let resp = HTTPURLResponse(url: url, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                    return (resp, preconditionStatusWithInfo)
                }
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                return (resp, pbStr(1, createdCid))
            case "CancelCascade":
                state.recordCancel(body: bodyText)
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                return (resp, Data())
            default:
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: protoHeaders)!
                return (resp, Data())
            }
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "offline-mac-mini",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-mini")!,
                isOnline: false
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        await client.setDirectCloudEnsureEnvTiming(pollIntervalMs: 10, maxWaitMs: 600)

        // Scenario A: Cold 3P project VM (STARTING -> STARTING -> CONNECTED) succeeds on StartCascade attempt 1
        let created = try await client.tryStartAndSendDirectCloudCascade(
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            message: "首次打开后，加载完消息还是没置底啊",
            cloudProjectId: "proj-pocket-antigravity"
        )
        XCTAssertEqual(created, createdCid)
        let snapA = state.snapshot()
        XCTAssertEqual(snapA.ensurePolls, 3)
        XCTAssertEqual(snapA.startBodies.count, 1, "StartCascade must only fire after EnsureEnvironment reaches CONNECTED")
        XCTAssertTrue(snapA.ensureBodies[1].contains("ace-vm-project-01"), "Poll #2 must pass vm_id back to EnsureEnvironment")
        XCTAssertTrue(snapA.startBodies[0].contains("ace-vm-project-01"))

        // Scenario B: Standalone ("No Project") Cloud chat STILL runs EnsureEnvironment(ace = {}) until CONNECTED
        state.reset(mode: "standalone", vmReady: false)
        let standalone = try await client.tryStartAndSendDirectCloudCascade(
            workspaceUri: "",
            message: "Quick standalone cloud question",
            cloudProjectId: nil
        )
        XCTAssertEqual(standalone, standaloneCid)
        let snapB = state.snapshot()
        XCTAssertEqual(snapB.ensurePolls, 2)
        XCTAssertEqual(snapB.startBodies.count, 1)

        // Scenario C: Stuck STARTING VM times out cleanly with HTTP 504 + CancelCascade(ace_vm_id), NEVER hitting StartCascade
        state.reset(mode: "never-connects", vmReady: false)
        do {
            _ = try await client.tryStartAndSendDirectCloudCascade(
                workspaceUri: "cloud://venciallee/PocketAntigravity",
                message: "Stuck VM",
                cloudProjectId: "proj-pocket-antigravity"
            )
            XCTFail("Expected HTTP 504 timeout when microVM remains STARTING")
        } catch AntigravityRPCError.httpError(let statusCode, _) {
            XCTAssertEqual(statusCode, 504)
        }
        let snapC = state.snapshot()
        XCTAssertEqual(snapC.startBodies.count, 0, "Unready STARTING VM must NEVER be sent to StartCascade")
        XCTAssertTrue(
            snapC.cancelBodies.contains(where: { $0.contains("ace-vm-stuck-03") }),
            "Timed-out microVM must be cleaned up via CancelCascade(ace_vm_id)"
        )

        // Scenario D: StartCascade rejecting connected ace_vm_id with FAILED_PRECONDITION cleans up VM & self-heals without ace_vm_id
        state.reset(mode: "precond-strip-vm", vmReady: true)
        let recovered = try await client.tryStartAndSendDirectCloudCascade(
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            message: "Recover rejected vmId",
            cloudProjectId: "proj-pocket-antigravity"
        )
        XCTAssertEqual(recovered, recoveredCid)
        let snapD = state.snapshot()
        XCTAssertTrue(snapD.cancelBodies.contains(where: { $0.contains("ace-vm-rejected-04") }))
        XCTAssertFalse(snapD.startBodies.last?.contains("ace-vm-rejected-04") ?? true)

        // Scenario E: Existing Cloud chat SendUserCascadeMessage hitting FAILED_PRECONDITION wakes VM via EnsureEnvironment(cascadeId) and succeeds
        state.reset(mode: "wake-send", vmReady: false)
        try await client.sendUserCascadeMessage(
            cascadeId: createdCid,
            message: "Follow-up after VM sleep",
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: true
        )
        let snapE = state.snapshot()
        XCTAssertEqual(snapE.sendAttempts, 2)
        XCTAssertEqual(snapE.ensurePolls, 2)
        XCTAssertTrue(snapE.ensureBodies.first?.contains(createdCid) ?? false)
    }

    @MainActor
    func testHistoricalChatSendPreservesOptimisticUserTurnAndScrollsToBottom() async throws {
        let cid = "v1/default/jetski_remote_agents_3p_devbox/hist-send-1"
        let host = RemoteHostInstance(
            instanceId: "mac-mini-1",
            hostname: "Mac mini",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-mini-1")!,
            isOnline: true
        )
        let historicalSteps: [CascadeStep] = [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "WebView Log Error Analysis"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(
                    response: "需要我现在把云端会话回退桌面 Relay 的逻辑彻底移除吗？"
                )
            )
        ]
        let summary = CascadeSummary(
            cascadeId: cid,
            title: "WebView Log Error Analysis",
            projectSlug: "venciallee/PocketAntigravity",
            workspaceUri: "cloud://venciallee/PocketAntigravity",
            branchName: "main",
            status: .done,
            stepCount: 2,
            currentStepIndex: 2,
            totalSteps: 2,
            updatedAt: Date(),
            relativeTimeLabel: "2m",
            statusSubtitle: "Idle · 2 steps",
            isCloud: true,
            originHostName: "Antigravity"
        )
        let store = AntigravitySessionStore(
            activeHost: host,
            summaries: [summary],
            activeCascadeId: cid,
            stepsByCascadeId: [cid: historicalSteps],
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isAutoScrollPinnedToBottom = false
        let initialScrollNonce = store.userScrollToBottomNonce

        // 1. User scrolled up in historical chat, then types & sends a message
        store.composerDraftText = "好的，彻底移除吧"
        store.sendCurrentDraft()

        XCTAssertTrue(store.isAutoScrollPinnedToBottom, "Sending a message must immediately re-pin auto-scroll to bottom")
        XCTAssertEqual(store.userScrollToBottomNonce, initialScrollNonce + 1, "Sending a message must increment userScrollToBottomNonce")
        XCTAssertEqual(store.activeSteps.count, 3)
        XCTAssertEqual(store.activeSteps.last?.userInput, "好的，彻底移除吧")
        XCTAssertTrue(store.isCascadeStreaming)

        // 2. Stale pre-turn StreamAgentStateUpdates / GetConversation snapshot ([0, 1] + IDLE) arrives before server commits step 2
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: historicalSteps,
                totalLength: 2,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: true
            )
        )
        XCTAssertEqual(store.activeSteps.count, 3, "Pre-turn historical snapshot must NOT erase the user's newly sent message")
        XCTAssertEqual(store.activeSteps.last?.userInput, "好的，彻底移除吧")
        XCTAssertTrue(store.isCascadeStreaming, "Pre-turn historical IDLE snapshot must NOT prematurely cancel streaming state")

        // 3. Server commits step 2 (USER_INPUT) + step 3 (PLANNER_RESPONSE DONE) -> optimistic bubble retires cleanly without duplication
        let committedSteps = historicalSteps + [
            CascadeStep(
                cascadeId: cid,
                stepIndex: 2,
                type: .userInput,
                status: .done,
                userInput: "好的，彻底移除吧"
            ),
            CascadeStep(
                cascadeId: cid,
                stepIndex: 3,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(
                    response: "已彻底移除云端会话回退桌面 Relay 的逻辑。"
                )
            )
        ]
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: committedSteps,
                totalLength: 4,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: true
            )
        )
        XCTAssertEqual(store.activeSteps.count, 4)
        XCTAssertEqual(store.activeSteps.filter { $0.type == .userInput }.count, 2, "Must never duplicate the user bubble once echoed by server")
        XCTAssertFalse(store.isCascadeStreaming)
    }

    @MainActor
    func testLocalProjectIdBindingSelfHealingFallbackAndLazyLocalDrafts() async throws {
        // 1. Decoder separates localProjectId from cloudProjectId and treats `outside-of-project` as unassigned
        let localRaw: JSONValue = .object([
            "summary": .string("Local project conversation"),
            "stepCount": .int(3),
            "status": .string("CASCADE_RUN_STATUS_IDLE"),
            "trajectoryMetadata": .object([
                "projectId": .string("4cacb7b4-08e9-474d-bc42-4f61dee31321"),
                "workspaceUris": .array([.string("file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity")])
            ])
        ])
        let decodedLocal = try XCTUnwrap(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(cascadeId: "swift-local-01", value: localRaw)
        )
        XCTAssertFalse(decodedLocal.isCloud)
        XCTAssertNil(decodedLocal.cloudProjectId)
        XCTAssertEqual(decodedLocal.localProjectId, "4cacb7b4-08e9-474d-bc42-4f61dee31321")

        let outsideRaw: JSONValue = .object([
            "summary": .string("Outside conversation"),
            "stepCount": .int(2),
            "status": .string("CASCADE_RUN_STATUS_IDLE"),
            "trajectoryMetadata": .object([
                "projectId": .string("outside-of-project")
            ])
        ])
        let decodedOutside = try XCTUnwrap(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(cascadeId: "swift-outside-01", value: outsideRaw)
        )
        XCTAssertNil(decodedOutside.cloudProjectId)
        XCTAssertNil(decodedOutside.localProjectId)
        XCTAssertEqual(decodedOutside.projectSlug, AntigravityCloudDetector.noProjectDisplayName)

        // 2. Swift AntigravityRPCClient resolves exact localProjectId via ListProjects + ReadProject and self-heals
        let hostUuid = "swift-local-proj-host"
        let outerProjId = "ea8a771d-809c-4ea5-9306-ff49b5b3a76d"
        let innerProjId = "4cacb7b4-08e9-474d-bc42-4f61dee31321"
        let probe = CompatCloudWakeProbeState()
        let counter = CompatRequestCounter()
        final class ModeBox: @unchecked Sendable {
            private let lock = NSLock()
            private var value = "ok"
            func get() -> String { lock.lock(); defer { lock.unlock() }; return value }
            func set(_ v: String) { lock.lock(); defer { lock.unlock() }; value = v }
        }
        let modeBox = ModeBox()

        let session = makeMockSession { req in
            let url = req.url!
            let path = url.path
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            let okJspb = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: nil,
                headerFields: ["Content-Type": "application/json+protobuf"]
            )!
            if path.hasSuffix("/ListInstances") {
                let raw = #"[[["\#(hostUuid)",["MacBook Pro","2.36.0",true],1,[1740000000,0]]],5]"#
                return (okJspb, Data(raw.utf8))
            }
            if path.hasSuffix("/ProxyCommand"),
               let parsed = try? JSONSerialization.jsonObject(with: bodyData) as? [Any],
               parsed.count >= 3,
               let rpcPath = parsed[1] as? String,
               let b64 = parsed[2] as? String,
               let innerData = Data(base64Encoded: b64) {
                let method = rpcPath.split(separator: "/").last.map(String.init) ?? rpcPath
                counter.record(path: "/\(method)")
                switch method {
                case "ListProjects":
                    let payload = #"{"projectIds":["\#(outerProjId)","\#(innerProjId)"]}"#
                    let resp = #"[[ "\#(Data(payload.utf8).base64EncodedString())", [["content-type","application/json"]] ], null]"#
                    return (okJspb, Data(resp.utf8))
                case "ReadProject":
                    let reqObj = (try? JSONDecoder().decode([String: JSONValue].self, from: innerData)) ?? [:]
                    let pid = reqObj["id"]?.stringValue ?? ""
                    let folderUri = (pid == innerProjId)
                        ? "file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity"
                        : "file:///Users/dev/workspace/PocketAntigravity"
                    let payload = #"{"project":{"id":"\#(pid)","name":"PocketAntigravity","projectResources":{"resources":[{"gitFolder":{"folderUri":"\#(folderUri)","gitBranch":"main"}}]}}}"#
                    let resp = #"[[ "\#(Data(payload.utf8).base64EncodedString())", [["content-type","application/json"]] ], null]"#
                    return (okJspb, Data(resp.utf8))
                case "StartCascade":
                    if let decoded = try? JSONDecoder().decode([String: JSONValue].self, from: innerData) {
                        probe.recordLoadPayload(decoded)
                    }
                    if modeBox.get() == "unknownProjectEnv",
                       let innerStr = String(data: innerData, encoding: .utf8),
                       innerStr.contains("projectEnvConfig") {
                        let errPayload = #"{"code":"invalid_argument","message":"unknown field \"projectEnvConfig\""}"#
                        let resp = #"[[ "\#(Data(errPayload.utf8).base64EncodedString())", [["content-type","application/json"],["x-http-status","400"]] ], null]"#
                        return (okJspb, Data(resp.utf8))
                    }
                    let cid = modeBox.get() == "unknownProjectEnv" ? "cas-swift-fallback" : "cas-swift-local-ok"
                    let payload = #"{"cascadeId":"\#(cid)"}"#
                    let resp = #"[[ "\#(Data(payload.utf8).base64EncodedString())", [["content-type","application/json"]] ], null]"#
                    return (okJspb, Data(resp.utf8))
                default:
                    let resp = #"[[ "\#(Data("{}".utf8).base64EncodedString())", [["content-type","application/json"]] ], null]"#
                    return (okJspb, Data(resp.utf8))
                }
            }
            return (HTTPURLResponse(url: url, statusCode: 404, httpVersion: nil, headerFields: nil)!, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: hostUuid,
                hostname: "MacBook Pro",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(hostUuid)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyTESTKEY000000000000000000000000",
            urlSession: session
        )

        let startedId = try await client.startCascade(
            workspaceUri: "file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity",
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            isCloud: false,
            instanceUuidOverride: hostUuid
        )
        XCTAssertEqual(startedId, "cas-swift-local-ok")
        let firstStart = try XCTUnwrap(probe.loadPayloads().last)
        XCTAssertEqual(firstStart["projectEnvConfig"]?.objectValue?["projectId"]?.stringValue, innerProjId)
        XCTAssertNil(firstStart["backend"], "Local project StartCascade must never set Cloud backend")
        XCTAssertEqual(counter.count(forSuffix: "/ListProjects"), 1)

        // Older Desktop rejecting `projectEnvConfig` falls back cleanly to `workspaceUris`
        modeBox.set("unknownProjectEnv")
        let fallbackId = try await client.startCascade(
            workspaceUri: "file:///Users/dev/workspace/PocketAntigravity",
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON",
            isCloud: false,
            instanceUuidOverride: hostUuid,
            localProjectId: outerProjId
        )
        XCTAssertEqual(fallbackId, "cas-swift-fallback")
        let fallbackStart = try XCTUnwrap(probe.loadPayloads().last)
        XCTAssertNil(fallbackStart["projectEnvConfig"])
        XCTAssertEqual(
            fallbackStart["workspaceUris"]?.arrayValue?.first?.stringValue,
            "file:///Users/dev/workspace/PocketAntigravity"
        )

        // 3. AntigravitySessionStore keeps empty Local drafts lazy (`cas-*`) without creating orphan server sessions
        let store = AntigravitySessionStore.makeLiveStore()
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.rpcClient = client
        let localProj = ProjectWorkspace(
            id: "PocketAntigravity",
            name: "PocketAntigravity",
            pathDisplay: "/Users/dev/workspace/PocketAntigravity/PocketAntigravity",
            workspaceUri: "file:///Users/dev/workspace/PocketAntigravity/PocketAntigravity",
            runtime: .macBookPro,
            hostName: "MacBook Pro",
            activeBranch: "main",
            localProjectId: innerProjId,
            originInstanceUuid: hostUuid
        )
        store.projects = [localProj]
        let startCountBeforeDraft = counter.count(forSuffix: "/StartCascade")
        let localDraftId = store.createConversationInProject(localProj.id)
        try? await Task.sleep(nanoseconds: 120_000_000)
        XCTAssertTrue(localDraftId.hasPrefix("cas-"), "Empty local draft must stay lazy cas-* until first Send")
        XCTAssertEqual(store.activeCascadeId, localDraftId)
        XCTAssertEqual(
            counter.count(forSuffix: "/StartCascade"),
            startCountBeforeDraft,
            "Opening an empty local chat must NOT eagerly call StartCascade (prevents orphan Untitled Conversations)"
        )
        let draftSummary = try XCTUnwrap(store.summaries.first(where: { $0.cascadeId == localDraftId }))
        XCTAssertEqual(draftSummary.localProjectId, innerProjId)
    }

    @MainActor
    func testAssistantMessageFeedbackToggleAndRecordAnalyticsEventRpc() async throws {
        // 1. Capability registration & resilient forward-compatible enum decoding
        XCTAssertEqual(
            HostCapability.capability(forMethod: "RecordAnalyticsEvent"),
            .analyticsFeedback
        )
        XCTAssertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("RecordAnalyticsEvent"))
        let decodedPos = try JSONDecoder().decode(MessageFeedbackKind.self, from: Data(#""positive""#.utf8))
        let decodedNeg = try JSONDecoder().decode(MessageFeedbackKind.self, from: Data(#""negative""#.utf8))
        let decodedFuture = try JSONDecoder().decode(MessageFeedbackKind.self, from: Data(#""super_helpful_v9""#.utf8))
        XCTAssertEqual(decodedPos, .positive)
        XCTAssertEqual(decodedNeg, .negative)
        XCTAssertEqual(decodedFuture, .positive)

        // 2. Wire payload parity & store toggle semantics
        let recordedEvents = LockedArray<[String: JSONValue]>()
        let shouldReturn404 = LockedFlag()
        let session = makeMockSession { request in
            let url = request.url ?? URL(string: "http://127.0.0.1:42424")!
            if url.path.hasSuffix("/RecordAnalyticsEvent") {
                if shouldReturn404.get() {
                    let resp = HTTPURLResponse(
                        url: url,
                        statusCode: 404,
                        httpVersion: "HTTP/1.1",
                        headerFields: ["Content-Type": "application/json"]
                    )!
                    return (resp, Data(#"{"code":"unimplemented","message":"unknown method"}"#.utf8))
                }
                let body = CompatMockURLProtocol.readBody(from: request)
                if let obj = try? JSONDecoder().decode([String: JSONValue].self, from: body) {
                    recordedEvents.append(obj)
                }
            }
            let resp = HTTPURLResponse(
                url: url,
                statusCode: 200,
                httpVersion: "HTTP/1.1",
                headerFields: ["Content-Type": "application/json"]
            )!
            return (resp, Data("{}".utf8))
        }

        let client = AntigravityRPCClient(
            baseURL: URL(string: "http://127.0.0.1:42424")!,
            csrfToken: "csrf-feedback-test",
            urlSession: session
        )
        let store = AntigravitySessionStore.makeLiveStore()
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.rpcClient = client
        let cid = "cas-ios-feedback"
        let assistantStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "Implemented token-bucket limiter."),
            recordedModelId: "MODEL_GOOGLE_GEMINI_4_NEON"
        )
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = [assistantStep]

        // Positive click -> selects positive & dispatches RecordAnalyticsEvent
        let firstResult = store.toggleStepFeedback(for: assistantStep, kind: .positive)
        XCTAssertEqual(firstResult, .positive)
        XCTAssertEqual(store.feedbackKind(for: assistantStep), .positive)
        try? await Task.sleep(nanoseconds: 120_000_000)

        let eventsAfterFirst = recordedEvents.snapshot()
        XCTAssertEqual(eventsAfterFirst.count, 1)
        XCTAssertEqual(eventsAfterFirst.first?["eventName"]?.stringValue, "agent_response_feedback_submitted")
        let extra1 = eventsAfterFirst.first?["extra"]?.objectValue
        XCTAssertEqual(extra1?["feedbackKind"]?.stringValue, "positive")
        XCTAssertEqual(extra1?["trajectoryId"]?.stringValue, cid)
        XCTAssertEqual(extra1?["stepIndex"]?.stringValue, "1")
        XCTAssertEqual(extra1?["modelName"]?.stringValue, "MODEL_GOOGLE_GEMINI_4_NEON")

        // Negative click -> switches to negative & dispatches updated event
        let secondResult = store.toggleStepFeedback(for: assistantStep, kind: .negative)
        XCTAssertEqual(secondResult, .negative)
        XCTAssertEqual(store.feedbackKind(for: assistantStep), .negative)
        try? await Task.sleep(nanoseconds: 120_000_000)
        XCTAssertEqual(recordedEvents.snapshot().count, 2)
        let extra2 = recordedEvents.snapshot().last?["extra"]?.objectValue
        XCTAssertEqual(extra2?["feedbackKind"]?.stringValue, "negative")

        // Re-clicking negative -> toggles off cleanly with NO extra RPC
        let thirdResult = store.toggleStepFeedback(for: assistantStep, kind: .negative)
        XCTAssertNil(thirdResult)
        XCTAssertNil(store.feedbackKind(for: assistantStep))
        try? await Task.sleep(nanoseconds: 100_000_000)
        XCTAssertEqual(recordedEvents.snapshot().count, 2)

        // 404 on older Desktop host negative-caches RecordAnalyticsEvent cleanly
        shouldReturn404.set(true)
        do {
            try await client.recordResponseFeedback(
                cascadeId: cid,
                stepIndex: 1,
                feedback: .positive
            )
            XCTFail("Expected HTTP 404 to throw")
        } catch {
            // Expected
        }
        let profile = await client.capabilityProfile()
        XCTAssertTrue(profile.unsupportedMethods.contains("RecordAnalyticsEvent"))
    }

    @MainActor
    func testCompatibilityNoticeRevisionIncrementsOnRepeatedErrorsAndGuardsStaleAutoDismiss() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        XCTAssertNil(store.compatibilityNoticeText)
        let initialRevision = store.compatibilityNoticeRevision

        // 1. Posting a notice populates text and bumps revision
        store.presentCompatibilityNotice("Reverting conversation failed: HTTP 500: Unknown Error.")
        XCTAssertEqual(store.compatibilityNoticeText, "Reverting conversation failed: HTTP 500: Unknown Error.")
        let rev1 = store.compatibilityNoticeRevision
        XCTAssertGreaterThan(rev1, initialRevision)

        // 2. Posting the exact same error text again bumps revision so the auto-dismiss timer resets
        store.presentCompatibilityNotice("Reverting conversation failed: HTTP 500: Unknown Error.")
        let rev2 = store.compatibilityNoticeRevision
        XCTAssertGreaterThan(rev2, rev1)

        // 3. Stale auto-dismiss completion for rev1 must NOT dismiss rev2
        store.dismissCompatibilityNotice(matchingRevision: rev1)
        XCTAssertEqual(store.compatibilityNoticeText, "Reverting conversation failed: HTTP 500: Unknown Error.")

        // 4. Matching revision auto-dismiss clears the banner
        store.dismissCompatibilityNotice(matchingRevision: rev2)
        XCTAssertNil(store.compatibilityNoticeText)

        // 5. Direct assignment also increments revision and unconditional dismiss clears immediately
        store.compatibilityNoticeText = "Direct notice"
        let rev3 = store.compatibilityNoticeRevision
        XCTAssertGreaterThan(rev3, rev2)
        store.dismissCompatibilityNotice()
        XCTAssertNil(store.compatibilityNoticeText)
    }

    @MainActor
    func testRevertToCascadeStepDesktopPreviewCloudDirectAndComposerDraftRollback() async throws {
        // 1. Capability registry maps real upstream methods (never RevertConversationToStep)
        XCTAssertEqual(HostCapability.capability(forMethod: "RevertToCascadeStep"), .revertToStep)
        XCTAssertEqual(HostCapability.capability(forMethod: "GetRevertPreview"), .revertToStep)
        XCTAssertNil(HostCapability.capability(forMethod: "RevertConversationToStep"))

        // 2. Resilient enum decoding + eligibility parity
        let unknownAction = try JSONDecoder().decode(RevertCodeActionType.self, from: Data("\"CODE_REVERT_ACTION_TYPE_V99\"".utf8))
        XCTAssertEqual(unknownAction, .unspecified)
        let userStep = CascadeStep(
            cascadeId: "cas-revert-ios",
            stepIndex: 2,
            type: .userInput,
            status: .done,
            userInput: "Edit this prompt"
        )
        XCTAssertTrue(RevertPreviewResult.canRevertUserStep(userStep, isCloudConversation: false))
        XCTAssertTrue(RevertPreviewResult.canRevertUserStep(userStep, isCloudConversation: true))
        XCTAssertFalse(RevertPreviewResult.canRevertUserStep(
            CascadeStep(cascadeId: "cas-revert-ios", stepIndex: 2, type: .userInput, status: .done, userInput: "q", isQueuedInOutbox: true),
            isCloudConversation: false
        ))
        let steerStep = CascadeStep(
            cascadeId: "cas-revert-ios",
            stepIndex: 2,
            type: .userInput,
            status: .done,
            userInput: "steer",
            deliveryStrategy: .nextInvocation
        )
        XCTAssertTrue(RevertPreviewResult.canRevertUserStep(steerStep, isCloudConversation: false))
        XCTAssertFalse(RevertPreviewResult.canRevertUserStep(steerStep, isCloudConversation: true))

        // 3. Direct Cloud protobuf encoding for RevertCascadeToStepRequest (including negative stepIndex -1)
        let protoBytes = DirectOnePlatformCodec.encodeRevertCascadeToStepRequest(
            conversationId: "v1/default/conversations/cas-cloud-ios",
            stepIndex: -1,
            conversationOnly: true,
            requestId: "req-ios-1"
        )
        XCTAssertFalse(protoBytes.isEmpty)
        var offset = 0
        var decodedConvId: String? = nil
        var decodedStepIndex: Int? = nil
        var decodedConvOnly: Bool? = nil
        var decodedReqId: String? = nil
        while offset < protoBytes.count {
            guard let tag = ProtobufStepCodec.readVarint(from: protoBytes, offset: &offset) else { break }
            let fieldNum = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            if wireType == 0, let val = ProtobufStepCodec.readVarint(from: protoBytes, offset: &offset) {
                if fieldNum == 2 { decodedStepIndex = Int(Int64(bitPattern: val)) }
                if fieldNum == 3 { decodedConvOnly = (val != 0) }
            } else if wireType == 2, let len = ProtobufStepCodec.readVarint(from: protoBytes, offset: &offset) {
                let end = offset + Int(len)
                let slice = protoBytes[offset..<end]
                offset = end
                let str = String(data: slice, encoding: .utf8)
                if fieldNum == 1 { decodedConvId = str }
                if fieldNum == 4 { decodedReqId = str }
            } else {
                break
            }
        }
        XCTAssertEqual(decodedConvId, "v1/default/conversations/cas-cloud-ios")
        XCTAssertEqual(decodedStepIndex, -1)
        XCTAssertEqual(decodedConvOnly, true)
        XCTAssertEqual(decodedReqId, "req-ios-1")

        // 4. Desktop GetRevertPreview + RevertToCascadeStep + safety guard + Store draft restoration & rollback
        let recordedCalls = LockedArray<(String, [String: JSONValue])>()
        let shouldFailRevert = LockedFlag()
        let shouldRejectConvOnly = LockedFlag()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let rawBody = CompatMockURLProtocol.readBody(from: req)
            let obj = (try? JSONDecoder().decode([String: JSONValue].self, from: rawBody)) ?? [:]
            if path.hasSuffix("/GetRevertPreview") {
                recordedCalls.append(("GetRevertPreview", obj))
                let payload = """
                {"codeEditPreviews":[{"fileUri":"file:///Users/dev/app/Service.swift","actionType":"CODE_REVERT_ACTION_TYPE_MODIFY","diff":{"lines":[{"type":"DIFF_LINE_TYPE_INSERT","text":"+a"},{"type":"DIFF_LINE_TYPE_DELETE","text":"-b"}]}}]}
                """
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data(payload.utf8))
            }
            if path.hasSuffix("/RevertToCascadeStep") {
                recordedCalls.append(("RevertToCascadeStep", obj))
                if shouldRejectConvOnly.get() && obj["conversationOnly"] != nil {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("{\"code\":\"invalid_argument\",\"message\":\"unknown field \\\"conversationOnly\\\"\"}".utf8))
                }
                if shouldFailRevert.get() {
                    let resp = HTTPURLResponse(url: req.url!, statusCode: 500, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("{\"code\":\"internal\",\"message\":\"host error\"}".utf8))
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                return (resp, Data("{\"metadata\":{\"revertedUris\":[]}}".utf8))
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data("{}".utf8))
        }
        let host = RemoteHostInstance(
            instanceId: "direct-revert-ios",
            hostname: "MacBook Pro",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:18787")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "test-csrf", urlSession: session)

        // Preview fetch parses affected files
        let preview = await client.getRevertPreview(cascadeId: "cas-revert-ios", stepIndex: 1)
        XCTAssertEqual(preview.files.count, 1)
        XCTAssertEqual(preview.files.first?.displayPath, "Service.swift")
        XCTAssertEqual(preview.files.first?.additions, 1)
        XCTAssertEqual(preview.files.first?.deletions, 1)

        // conversationOnly=true must NEVER be stripped on 400 unknown field
        shouldRejectConvOnly.set(true)
        let beforeSafe = recordedCalls.snapshot().count
        do {
            try await client.revertConversationToStep(cascadeId: "cas-revert-ios", stepIndex: 1, conversationOnly: true)
            XCTFail("Expected safe 400 error when older host rejects conversationOnly")
        } catch let AntigravityRPCError.httpError(code, body) {
            XCTAssertEqual(code, 400)
            XCTAssertTrue(body.lowercased().contains("conversation-only"))
        }
        XCTAssertEqual(recordedCalls.snapshot().count, beforeSafe + 1)
        shouldRejectConvOnly.set(false)

        // Store-level revertUserMessage: rollback on failure restores steps, running status, and draft
        let store = AntigravitySessionStore.makeLiveStore()
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = host
        store.rpcClient = client
        let cid = "cas-revert-ios"
        let initialSteps = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "First"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Reply")),
            userStep,
            CascadeStep(cascadeId: cid, stepIndex: 3, type: .plannerResponse, status: .inProgress, plannerResponse: PlannerResponsePayload(response: "", thinking: "Working"))
        ]
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Revert iOS",
                workspaceUri: "file:///Users/dev/demo-repo",
                status: .inProgress,
                stepCount: initialSteps.count
            )
        ]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = initialSteps
        store.composerDraftText = "existing draft"

        shouldFailRevert.set(true)
        store.revertUserMessage(userStep, conversationOnly: true)
        try? await Task.sleep(nanoseconds: 180_000_000)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.count, 4)
        XCTAssertEqual(store.composerDraftText, "existing draft")
        XCTAssertEqual(store.summaries.first?.status, CortexStepStatus.inProgress)

        // Success truncates to 0..1, sets idle, restores prompt to composer, and sends stepIndex=1 + conversationOnly=true
        shouldFailRevert.set(false)
        store.revertUserMessage(userStep, conversationOnly: true)
        try? await Task.sleep(nanoseconds: 180_000_000)
        XCTAssertEqual(store.stepsByCascadeId[cid]?.map { $0.stepIndex }, [0, 1])
        XCTAssertEqual(store.composerDraftText, "Edit this prompt")
        XCTAssertEqual(store.summaries.first?.status, CortexStepStatus.done)
        let lastCall = recordedCalls.snapshot().last
        XCTAssertEqual(lastCall?.0, "RevertToCascadeStep")
        XCTAssertEqual(lastCall?.1["stepIndex"]?.intValue, 1)
        XCTAssertEqual(lastCall?.1["conversationOnly"]?.boolValue, true)
    }

    func testLocalZeroStepCountFallsBackToGetCascadeTrajectoryAndStreamAndRefreshesEmptyMultiWindow() async throws {
        final class LocalZeroProbeState: @unchecked Sendable {
            private let lock = NSLock()
            var returnFromGetTrajectory = true
            var listCalls = 0
            var targets: [String] = []
            var methods: [String] = []

            func recordMethod(_ m: String) {
                lock.lock(); defer { lock.unlock() }
                methods.append(m)
            }
            func setReturnFromGetTrajectory(_ v: Bool) {
                lock.lock(); defer { lock.unlock() }
                returnFromGetTrajectory = v
            }
            func shouldReturnFromGetTrajectory() -> Bool {
                lock.lock(); defer { lock.unlock() }
                return returnFromGetTrajectory
            }
            func nextListCall() -> Int {
                lock.lock(); defer { lock.unlock() }
                listCalls += 1
                return listCalls
            }
            func recordTarget(_ t: String) {
                lock.lock(); defer { lock.unlock() }
                targets.append(t)
            }
            func clearTargets() {
                lock.lock(); defer { lock.unlock() }
                targets.removeAll()
            }
            func snapshot() -> (methods: [String], listCalls: Int, targets: [String]) {
                lock.lock(); defer { lock.unlock() }
                return (methods, listCalls, targets)
            }
        }

        let connectFrame: @Sendable (String, UInt8) -> Data = { json, flags in
            let body = Data(json.utf8)
            var out = Data([flags])
            var len = UInt32(body.count).bigEndian
            out.append(Data(bytes: &len, count: 4))
            out.append(body)
            return out
        }

        let makeResp: @Sendable (URLRequest, Int, String, Data) -> (HTTPURLResponse, Data) = { req, status, contentType, data in
            let resp = HTTPURLResponse(
                url: req.url ?? URL(string: "http://127.0.0.1")!,
                statusCode: status,
                httpVersion: nil,
                headerFields: ["Content-Type": contentType]
            )!
            return (resp, data)
        }

        // 1. Direct local host with knownStepCount == 0 & empty 200 `{}` from GetCascadeTrajectorySteps
        let state = LocalZeroProbeState()
        let directSession = makeMockSession { req in
            let path = req.url?.path ?? ""
            let method = path.split(separator: "/").last.map(String.init) ?? ""
            state.recordMethod(method)
            switch method {
            case "GetCascadeTrajectorySteps", "LoadTrajectory":
                return makeResp(req, 200, "application/json", Data("{}".utf8))
            case "GetCascadeTrajectory":
                if state.shouldReturnFromGetTrajectory() {
                    let body = #"{"trajectory":{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Swift GetCascadeTrajectory"}]}}]}}"#
                    return makeResp(req, 200, "application/json", Data(body.utf8))
                }
                return makeResp(req, 200, "application/json", Data("{}".utf8))
            case "StreamAgentStateUpdates":
                var payload = Data()
                payload.append(connectFrame(#"{"update":{"mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":0}}}}"#, 0x00))
                payload.append(connectFrame(#"{"update":{"mainTrajectoryUpdate":{"stepsUpdate":{"totalLength":1,"indices":[0],"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Swift StreamAgentStateUpdates"}]}}]}}}}"#, 0x00))
                payload.append(connectFrame("{}", 0x02))
                return makeResp(req, 200, "application/connect+json", payload)
            default:
                return makeResp(req, 200, "application/json", Data("{}".utf8))
            }
        }
        let directHost = RemoteHostInstance(
            instanceId: "swift-local-zero",
            hostname: "demo-mac",
            version: "2.36.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42109")!,
            isOnline: true
        )
        let directClient = AntigravityRPCClient(host: directHost, csrfToken: "csrf-test", urlSession: directSession)

        let viaTraj = try await directClient.fetchAllTrajectorySteps(
            cascadeId: "cas-swift-zero-1",
            knownStepCount: 0,
            isCloud: false
        )
        XCTAssertEqual(viaTraj.count, 1)
        XCTAssertEqual(viaTraj.first?.userInput, "Swift GetCascadeTrajectory")

        state.setReturnFromGetTrajectory(false)
        let viaStream = try await directClient.fetchAllTrajectorySteps(
            cascadeId: "cas-swift-zero-2",
            knownStepCount: 0,
            isCloud: false
        )
        XCTAssertEqual(viaStream.count, 1)
        XCTAssertEqual(viaStream.first?.userInput, "Swift StreamAgentStateUpdates")

        // 2. Multi-window Cloud Relay: empty 200 `{}` on Window A must NOT pin Window A and must refresh ListInstances to find Window B
        let winA = "swift-win-a-empty"
        let winB = "swift-win-b-owner"
        let relaySession = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData: Data = {
                if let b = req.httpBody { return b }
                guard let stream = req.httpBodyStream else { return Data() }
                stream.open()
                defer { stream.close() }
                var out = Data()
                var buf = [UInt8](repeating: 0, count: 4096)
                while stream.hasBytesAvailable {
                    let n = stream.read(&buf, maxLength: buf.count)
                    if n <= 0 { break }
                    out.append(buf, count: n)
                }
                return out
            }()
            if path.hasSuffix("/ListInstances") {
                let n = state.nextListCall()
                let json = n == 1
                    ? #"[[["\#(winA)",["demo-mac-dark-ray","2.36.0",true],1,[1740000000,0]]],5]"#
                    : #"[[["\#(winA)",["demo-mac-dark-ray","2.36.0",true],1,[1740000000,0]],["\#(winB)",["demo-mac-dark-ray","2.36.0",true],1,[1740000001,0]]],5]"#
                return makeResp(req, 200, "application/json+protobuf", Data(json.utf8))
            }
            if path.hasSuffix("/ProxyCommand"),
               let arr = try? JSONSerialization.jsonObject(with: bodyData) as? [Any],
               let targetUuid = arr.first as? String,
               let rpcPath = arr.dropFirst().first as? String {
                let method = rpcPath.split(separator: "/").last.map(String.init) ?? ""
                state.recordTarget("\(targetUuid):\(method)")
                let inner: String
                if targetUuid == winB && method == "GetCascadeTrajectorySteps" {
                    inner = #"{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Swift Window B"}]}}]}"#
                } else {
                    inner = "{}"
                }
                let b64 = Data(inner.utf8).base64EncodedString()
                return makeResp(req, 200, "application/json+protobuf", Data(#"["\#(b64)",[["content-type","application/json"]]]"#.utf8))
            }
            if path.hasSuffix("/StreamProxyCommand") {
                return makeResp(req, 200, "application/json+protobuf", Data("[]".utf8))
            }
            return makeResp(req, 200, "application/json", Data("{}".utf8))
        }
        let relayHost = RemoteHostInstance(
            instanceId: winA,
            hostname: "demo-mac-dark-ray",
            version: "2.36.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(winA)")!,
            isOnline: true
        )
        let relayClient = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test-sapisid; __Secure-1PSID=test-sid",
            relayApiKey: "test-relay-api-key",
            urlSession: relaySession
        )
        _ = try await relayClient.listRelayInstances()
        let multiWinSteps = try await relayClient.fetchAllTrajectorySteps(
            cascadeId: "cas-swift-multi-win-1",
            knownStepCount: 0,
            isCloud: false,
            instanceUuidOverride: winA
        )
        XCTAssertEqual(multiWinSteps.count, 1)
        XCTAssertEqual(multiWinSteps.first?.userInput, "Swift Window B")
        XCTAssertGreaterThanOrEqual(state.snapshot().listCalls, 2)

        state.clearTargets()
        let secondSteps = try await relayClient.fetchAllTrajectorySteps(
            cascadeId: "cas-swift-multi-win-1",
            knownStepCount: 1,
            isCloud: false,
            instanceUuidOverride: winA
        )
        XCTAssertEqual(secondSteps.count, 1)
        XCTAssertTrue(state.snapshot().targets.first?.hasPrefix("\(winB):") == true, "Expected follow-up fetch pinned to \(winB), got \(state.snapshot().targets)")
    }

    @MainActor
    func testSupersededHistoricalInProgressStepAndSingleWorkingIndicatorParity() {
        let cid = "cas-working-indicator-parity"
        let userStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Monitor CI workflow"
        )
        let bgCmdRunning = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .runCommand,
            status: .inProgress,
            runCommand: RunCommandPayload(
                commandId: "cmd-bg-1",
                commandLine: "gh run watch 101",
                cwd: "~",
                durationMs: 27_000
            )
        )
        let firstReply = CascadeStep(
            cascadeId: cid,
            stepIndex: 2,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "Triggered retry, waiting for CI.")
        )
        let latestReply = CascadeStep(
            cascadeId: cid,
            stepIndex: 3,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "Waiting for XCUITest.")
        )
        let steps = [userStep, bgCmdRunning, firstReply, latestReply]

        // 1. earliestNonTerminalStepIndex finds the earlier IN_PROGRESS step so delta sync backtracks to it
        XCTAssertEqual(CascadeStep.earliestNonTerminalStepIndex(in: steps), 1)
        XCTAssertFalse(
            CascadeStep.hasTrailingActiveStep(in: steps),
            "Earlier IN_PROGRESS step superseded by completed assistant replies must not count as a trailing active step"
        )

        // 2. Explicit IDLE server status is never overridden back to .inProgress by a superseded earlier step
        let idleReconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .done,
            remoteSteps: steps,
            withinOptimisticSendWindow: false
        )
        XCTAssertEqual(idleReconciled.status, .done)
        XCTAssertFalse(idleReconciled.stillActive)

        // 3. Explicit RUNNING server status (genuine background task wait) stays .inProgress
        let activeReconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .inProgress,
            remoteSteps: steps,
            withinOptimisticSendWindow: false
        )
        XCTAssertEqual(activeReconciled.status, .inProgress)
        XCTAssertTrue(activeReconciled.stillActive)

        // 4. Store isCascadeStreaming respects IDLE vs RUNNING cleanly without locking on superseded step
        let host = RemoteHostInstance(
            instanceId: "host-working-parity",
            hostname: "demo-mac",
            version: "2.36.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42100")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            createInitialRPCClient: false
        )
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = steps
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Monitor CI",
                workspaceUri: "file:///Users/dev/demo-repo",
                status: .done,
                stepCount: steps.count
            )
        ]
        XCTAssertFalse(store.isCascadeStreaming)
        store.summaries[0].status = .inProgress
        XCTAssertTrue(store.isCascadeStreaming)

        // 5. Display item inline progress suppression: historical group never suppresses, trailing group (active or inter-step gap) does
        let items = CascadeDisplayItem.buildDisplayItems(from: steps)
        XCTAssertEqual(items.count, 4)
        XCTAssertFalse(items[1].isActivelyShowingInlineProgress(isTrailingItem: false, isSessionStreaming: true))
        XCTAssertFalse(items[3].isActivelyShowingInlineProgress(isTrailingItem: true, isSessionStreaming: true))

        let trailingActiveGroup = CascadeDisplayItem.evidenceGroup(id: "tail-g", steps: [bgCmdRunning])
        XCTAssertTrue(trailingActiveGroup.isActivelyShowingInlineProgress(isTrailingItem: true, isSessionStreaming: true))
        XCTAssertFalse(trailingActiveGroup.isActivelyShowingInlineProgress(isTrailingItem: true, isSessionStreaming: false))

        let completedToolGapStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 4,
            type: .viewFile,
            status: .done,
            viewFile: ViewFilePayload(fileUri: "file:///Users/dev/demo-repo/App.swift")
        )
        let trailingCompletedGapGroup = CascadeDisplayItem.evidenceGroup(
            id: "tail-gap",
            steps: [completedToolGapStep],
            metadata: CascadeEvidenceGroupMetadata(hasActiveWork: false)
        )
        XCTAssertTrue(trailingCompletedGapGroup.isActivelyShowingInlineProgress(isTrailingItem: true, isSessionStreaming: true))
        XCTAssertFalse(trailingCompletedGapGroup.isActivelyShowingInlineProgress(isTrailingItem: true, isSessionStreaming: false))
        XCTAssertFalse(trailingCompletedGapGroup.isActivelyShowingInlineProgress(isTrailingItem: false, isSessionStreaming: true))
    }

    @MainActor
    func testDuplicateMessagePrevention504TimeoutHeavyWriteNoFailoverAndConfirmedStepsIsolation() async throws {
        // 1. 504 ProxyCommand timeout must NOT queue in Outbox for silent auto-replay, while genuine connect timeout still queues
        XCTAssertFalse(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 504, body: "ProxyCommand/SendUserCascadeMessage timed out"),
                isDeviceNetworkReachable: true
            ),
            "504 ProxyCommand timeout must surface error + Retry instead of auto-replaying a duplicate turn"
        )
        XCTAssertTrue(
            AntigravitySessionStore.shouldQueueSendFailureInOutbox(
                AntigravityRPCError.httpError(statusCode: 504, body: "Upstream connect timed out"),
                isDeviceNetworkReachable: true
            ),
            "Genuine TCP connect timeout before reaching host may still queue"
        )

        // 2. Cloud Relay SendUserCascadeMessage must NOT fail over to sibling same-host window on 504 timeout,
        //    but DOES fail over on explicit `instance unregistered`
        let winA = "inst-ios-win-a"
        let winB = "inst-ios-win-b"
        let cid = "cas-ios-heavy-write-no-failover"
        let targets = LockedArray<String>()
        let shouldReturnUnregistered = LockedFlag()

        let session = makeMockSession { req in
            let url = req.url!
            let path = url.path
            let bodyData = CompatMockURLProtocol.readBody(from: req)
            if path.hasSuffix("/ListInstances") {
                let listJson = "[[[\"\(winA)\",[\"demo-mac-win1\",\"2.36.0\",true],1,[1740000000,0]],[\"\(winB)\",[\"demo-mac-win2\",\"2.36.0\",true],1,[1740000000,0]]],5]"
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json+protobuf"])!
                return (resp, Data(listJson.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                let arr = (try? JSONDecoder().decode([JSONValue].self, from: bodyData)) ?? []
                let targetInst = arr.first?.stringValue ?? ""
                let rpcPath = arr.count > 1 ? (arr[1].stringValue ?? "") : ""
                let method = rpcPath.split(separator: "/").last.map(String.init) ?? ""
                if method == "SendUserCascadeMessage" {
                    targets.append(targetInst)
                    if targetInst == winA {
                        if shouldReturnUnregistered.get() {
                            let resp = HTTPURLResponse(url: url, statusCode: 400, httpVersion: "HTTP/1.1", headerFields: nil)!
                            return (resp, Data("instance not registered".utf8))
                        } else {
                            let resp = HTTPURLResponse(url: url, statusCode: 504, httpVersion: "HTTP/1.1", headerFields: nil)!
                            return (resp, Data("ProxyCommand/SendUserCascadeMessage timed out".utf8))
                        }
                    }
                    let okB64 = Data("{}".utf8).base64EncodedString()
                    let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: nil)!
                    return (resp, Data("[\"\(okB64)\",[[\"content-type\",\"application/json\"]]]".utf8))
                }
            }
            let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: winA,
                hostname: "demo-mac-win1",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/\(winA)")!,
                isOnline: true
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )
        _ = try await client.resolveCloudRelayInstance()

        do {
            try await client.sendUserCascadeMessage(
                cascadeId: cid,
                message: "No failover on 504",
                modelId: "MODEL_PLACEHOLDER_M37",
                isCloud: false,
                instanceUuidOverride: winA
            )
            XCTFail("Expected HTTP 504 error")
        } catch let AntigravityRPCError.httpError(code, _) {
            XCTAssertEqual(code, 504)
        }
        XCTAssertEqual(
            targets.snapshot(),
            [winA],
            "SendUserCascadeMessage must never cross-window failover on ambiguous 504 timeout"
        )

        shouldReturnUnregistered.set(true)
        try await client.sendUserCascadeMessage(
            cascadeId: cid,
            message: "Failover on unregistered",
            modelId: "MODEL_PLACEHOLDER_M37",
            isCloud: false,
            instanceUuidOverride: winA
        )
        XCTAssertEqual(
            targets.snapshot(),
            [winA, winA, winB],
            "Explicit instance unregistered rejection must still fail over to healthy sibling window"
        )

        // 3. confirmedServerSteps excludes unconfirmed pending optimistic turn, and sparse PROD_UI live update
        //    retires the pending turn cleanly with zero duplicate user bubbles
        let store = AntigravitySessionStore(
            hosts: [
                RemoteHostInstance(
                    instanceId: winA,
                    hostname: "demo-mac-win1",
                    version: "2.36.0",
                    channel: .directHost,
                    endpointURL: URL(string: "http://127.0.0.1:42100")!,
                    isOnline: true
                )
            ],
            activeHost: RemoteHostInstance(
                instanceId: winA,
                hostname: "demo-mac-win1",
                version: "2.36.0",
                channel: .directHost,
                endpointURL: URL(string: "http://127.0.0.1:42100")!,
                isOnline: true
            ),
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeCascadeId = cid
        let s0 = CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Initial question")
        let s1 = CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Initial reply"))
        store.applyKmpLiveChatUpdate(KmpLiveChatUpdate(cascadeId: cid, steps: [s0, s1], totalLength: 2, isSnapshotComplete: true))

        store.composerDraftText = "How to test these changes"
        XCTAssertTrue(store.sendCurrentDraft())
        XCTAssertEqual(
            store.confirmedServerSteps(for: cid).map(\.stepIndex),
            [0, 1],
            "confirmedServerSteps must strictly exclude unconfirmed local optimistic step 2"
        )

        let sparseSteps = [
            s0,
            s1,
            CascadeStep(
                cascadeId: cid,
                stepIndex: 3,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "", thinking: "Thinking", thinkingDurationSeconds: 16.0)
            ),
            CascadeStep(cascadeId: cid, stepIndex: 4, type: .userInput, status: .done, userInput: "How to test these changes")
        ]
        store.applyKmpLiveChatUpdate(KmpLiveChatUpdate(cascadeId: cid, steps: sparseSteps, totalLength: 5, isSnapshotComplete: false))
        let rendered = store.stepsByCascadeId[cid] ?? []
        XCTAssertEqual(
            rendered.filter { $0.type == .userInput && $0.userInput == "How to test these changes" }.count,
            1,
            "Sparse PROD_UI live update must not duplicate the user bubble"
        )
    }

    @MainActor
    func testForkConversationDesktopCloudDirectProtoAndStoreNavigationParity() async throws {
        // 1. Capability registration & resilient enum decoding
        XCTAssertEqual(HostCapability.capability(forMethod: "ForkConversation"), .forkConversation)
        XCTAssertTrue(HostCapability.allRegisteredMethods.contains("ForkConversation"))
        let decodedUnknown = try JSONDecoder().decode(
            ForkConversationTarget.self,
            from: Data("\"FORK_TARGET_FUTURE_V99\"".utf8)
        )
        XCTAssertEqual(decodedUnknown, .unspecified)
        XCTAssertEqual(ForkConversationTarget.fromRawOrWire("2"), .newWorktree)

        // 2. Step eligibility & targets (matching Antigravity Browser 2.38.0)
        let doneAssistant = CascadeStep(
            cascadeId: "cas-swift-src",
            stepIndex: 1,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "Forkable response")
        )
        XCTAssertTrue(ForkConversationResult.canForkAssistantStep(doneAssistant, isCloudConversation: false))
        XCTAssertFalse(ForkConversationResult.canForkAssistantStep(doneAssistant, isCloudConversation: true))
        XCTAssertFalse(ForkConversationResult.canForkAssistantStep(doneAssistant, isCloudConversation: false, isStepActivelyStreaming: true))
        XCTAssertEqual(ForkConversationResult.availableTargets(hasWorkspace: true), [.currentWorkspace, .newWorktree])
        XCTAssertEqual(ForkConversationResult.availableTargets(hasWorkspace: false), [.currentWorkspace])

        // 3. Direct Cloud protobuf encoding/decoding round-trip
        let protoReq = DirectOnePlatformCodec.encodeForkConversationRequest(
            sourceConversationId: "cas-cloud-swift",
            target: .currentWorkspace,
            forkStepIndex: 3
        )
        XCTAssertFalse(protoReq.isEmpty)
        var respWriter = DirectOnePlatformCodec.ProtoWriter()
        respWriter.writeStringField(1, "cas-cloud-forked")
        respWriter.writeStringField(2, "cloud://project/sample")
        respWriter.writeStringField(3, "sample-project")
        respWriter.writeInt32Field(4, 3, writeIfZero: true)
        respWriter.writeStringField(5, "proj-9")
        respWriter.writeStringField(6, "env-3")
        respWriter.writeStringField(7, "Using latest workspace state.")
        let decodedProto = DirectOnePlatformCodec.decodeForkConversationResponse(respWriter.data)
        XCTAssertEqual(decodedProto.newCascadeId, "cas-cloud-forked")
        XCTAssertEqual(decodedProto.newWorkspaceUri, "cloud://project/sample")
        XCTAssertEqual(decodedProto.newWorkspaceName, "sample-project")
        XCTAssertEqual(decodedProto.forkedAtStepIndex, 3)
        XCTAssertEqual(decodedProto.newProjectId, "proj-9")
        XCTAssertEqual(decodedProto.newEnvironmentId, "env-3")
        XCTAssertEqual(decodedProto.warnings, ["Using latest workspace state."])

        // 4. Desktop Connect-RPC + Store end-to-end: pre-seeds steps, inserts summary stub, selects new cascade, surfaces warnings
        let recordedBodies = LockedArray<(String, Int, String)>()
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            let bodyData: Data = {
                if let b = req.httpBody { return b }
                guard let stream = req.httpBodyStream else { return Data() }
                stream.open()
                defer { stream.close() }
                var out = Data()
                var buf = [UInt8](repeating: 0, count: 4096)
                while stream.hasBytesAvailable {
                    let n = stream.read(&buf, maxLength: buf.count)
                    if n <= 0 { break }
                    out.append(buf, count: n)
                }
                return out
            }()
            let resp = HTTPURLResponse(
                url: req.url ?? URL(string: "http://127.0.0.1")!,
                statusCode: 200,
                httpVersion: nil,
                headerFields: ["Content-Type": "application/json"]
            )!
            if path.hasSuffix("/ForkConversation") {
                if let obj = try? JSONSerialization.jsonObject(with: bodyData) as? [String: Any] {
                    recordedBodies.append((
                        obj["sourceCascadeId"] as? String ?? "",
                        obj["forkAtStepIndex"] as? Int ?? -1,
                        obj["targetForkWorkspace"] as? String ?? ""
                    ))
                }
                let payload = #"{"newCascadeId":"cas-swift-forked-1","newWorkspaceUri":"file:///Users/dev/sample-wt","newWorkspaceName":"sample-wt","forkedAtStepIndex":1,"warnings":["Created clean git worktree."]}"#
                return (resp, Data(payload.utf8))
            }
            return (resp, Data("{}".utf8))
        }

        let host = RemoteHostInstance(
            instanceId: "swift-fork-host",
            hostname: "demo-mac",
            version: "2.38.0",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42112")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "csrf-swift-fork", urlSession: session)
        let store = AntigravitySessionStore(activeHost: host)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.rpcClient = client
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-swift-src",
                title: "Refactor Router",
                projectSlug: "sample-svc",
                workspaceUri: "file:///Users/dev/sample-svc",
                branchName: "main",
                status: .done,
                stepCount: 3
            )
        ]
        store.activeCascadeId = "cas-swift-src"
        store.stepsByCascadeId["cas-swift-src"] = [
            CascadeStep(cascadeId: "cas-swift-src", stepIndex: 0, type: .userInput, status: .done, userInput: "Inspect router"),
            doneAssistant,
            CascadeStep(cascadeId: "cas-swift-src", stepIndex: 2, type: .userInput, status: .done, userInput: "Later turn")
        ]

        store.forkConversation(fromStep: doneAssistant, target: .newWorktree)

        let deadline = Date().addingTimeInterval(3.0)
        while store.activeCascadeId != "cas-swift-forked-1" && Date() < deadline {
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertEqual(store.activeCascadeId, "cas-swift-forked-1")
        XCTAssertFalse(store.isForkingConversation)
        XCTAssertEqual(store.forkWarningBannerText, "Created clean git worktree.")
        let seededSteps: [CascadeStep] = store.stepsByCascadeId["cas-swift-forked-1"] ?? []
        let seededIndices = seededSteps.map(\.stepIndex)
        XCTAssertEqual(seededIndices, [0, 1])
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == "cas-swift-forked-1" && $0.projectSlug == "sample-wt" }))
        let firstCall = recordedBodies.snapshot().first
        XCTAssertEqual(firstCall?.0, "cas-swift-src")
        XCTAssertEqual(firstCall?.1, 1)
        XCTAssertEqual(firstCall?.2, "FORK_TARGET_NEW_WORKTREE")
    }

    func testDirectOnePlatformListAvailableModelsAndCloudModelResolution() async throws {
        func pbVarintField(_ field: Int, _ value: Int) -> Data {
            var d = Data()
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 0)))
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(value)))
            return d
        }
        func pbStringField(_ field: Int, _ value: String) -> Data {
            let bytes = Data(value.utf8)
            var d = Data()
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(bytes.count)))
            d.append(bytes)
            return d
        }
        func pbBytesField(_ field: Int, _ payload: Data) -> Data {
            var d = Data()
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64((field << 3) | 2)))
            d.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            d.append(payload)
            return d
        }
        func encodeModelOption(_ modelEnum: Int, _ displayName: String, isDefault: Bool = false) -> Data {
            var out = Data()
            out.append(pbVarintField(1, modelEnum))
            out.append(pbStringField(2, displayName))
            out.append(pbStringField(3, "Cloud hosted model"))
            if isDefault { out.append(pbVarintField(4, 1)) }
            return out
        }

        let listPayload: Data = {
            var d = Data()
            d.append(pbBytesField(1, encodeModelOption(1250, "Gemini 4 Neon (High)")))
            d.append(pbBytesField(1, encodeModelOption(1249, "Gemini 4 Neon (Medium)")))
            d.append(pbBytesField(1, encodeModelOption(1260, "Gemini 4 Hydrogen (High)", isDefault: true)))
            return d
        }()

        XCTAssertEqual(ProtobufStepCodec.modelEnumName(fromProtoInt: 1250), "MODEL_PLACEHOLDER_M250")
        XCTAssertEqual(ProtobufStepCodec.modelEnumInt(fromProtoName: "MODEL_PLACEHOLDER_M250"), 1250)

        let decoded = DirectOnePlatformCodec.decodeListAvailableModelsResponse(listPayload)
        XCTAssertEqual(decoded.validModelIds, Set(["MODEL_PLACEHOLDER_M250", "MODEL_PLACEHOLDER_M249", "MODEL_PLACEHOLDER_M260"]))
        XCTAssertEqual(decoded.defaultModelId, "MODEL_PLACEHOLDER_M260")
        XCTAssertEqual(decoded.groupedModels.count, 2)
        let neonGroup = try XCTUnwrap(decoded.groupedModels.first(where: { $0.displayName == "Gemini 4 Neon" }))
        XCTAssertEqual(neonGroup.resolvedModelId(for: .high), "MODEL_PLACEHOLDER_M250")
        XCTAssertEqual(neonGroup.resolvedModelId(for: .medium), "MODEL_PLACEHOLDER_M249")

        @Sendable func extractConfigOverrideModelEnum(_ startPayload: Data) -> Int? {
            var offset = 0
            while offset < startPayload.count {
                guard let tag = ProtobufStepCodec.readVarint(from: startPayload, offset: &offset) else { break }
                let field = Int(tag >> 3)
                let wire = Int(tag & 0x07)
                if field == 6 && wire == 2,
                   let lenU64 = ProtobufStepCodec.readVarint(from: startPayload, offset: &offset) {
                    let len = Int(lenU64)
                    guard offset + len <= startPayload.count else { break }
                    let cfg = startPayload.subdata(in: (startPayload.startIndex + offset)..<(startPayload.startIndex + offset + len))
                    offset += len
                    var cOff = 0
                    while cOff < cfg.count {
                        guard let cTag = ProtobufStepCodec.readVarint(from: cfg, offset: &cOff) else { break }
                        let cField = Int(cTag >> 3)
                        let cWire = Int(cTag & 0x07)
                        if cField == 1 && cWire == 0,
                           let val = ProtobufStepCodec.readVarint(from: cfg, offset: &cOff) {
                            return Int(val)
                        } else if cWire == 0 {
                            _ = ProtobufStepCodec.readVarint(from: cfg, offset: &cOff)
                        } else if cWire == 2, let sLen = ProtobufStepCodec.readVarint(from: cfg, offset: &cOff) {
                            cOff += Int(sLen)
                        } else {
                            break
                        }
                    }
                } else if wire == 0 {
                    _ = ProtobufStepCodec.readVarint(from: startPayload, offset: &offset)
                } else if wire == 2, let len = ProtobufStepCodec.readVarint(from: startPayload, offset: &offset) {
                    offset += Int(len)
                } else {
                    break
                }
            }
            return nil
        }

        let observedModels = LockedArray<Int>()
        let listCounter = CompatRequestCounter()
        let aceConnected = pbBytesField(1, pbBytesField(3, pbStringField(1, "vm-swift-cloud-1") + pbVarintField(2, 4)) + pbVarintField(4, 2))
        let startOkPayload = pbStringField(1, "3p:swift-cloud-ok")
        let session = makeMockSession { req in
            let path = req.url?.path ?? ""
            if path.hasSuffix("/ListAvailableModels") {
                listCounter.record(path: path)
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, listPayload)
            }
            if path.hasSuffix("/EnsureEnvironment") {
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, aceConnected)
            }
            if path.hasSuffix("/StartCascade") {
                let body = CompatMockURLProtocol.readBody(from: req)
                if let m = extractConfigOverrideModelEnum(body) {
                    observedModels.append(m)
                }
                let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/x-protobuf"])!
                return (resp, startOkPayload)
            }
            let resp = HTTPURLResponse(url: req.url!, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: nil)!
            return (resp, Data())
        }

        let client = AntigravityRPCClient(
            host: RemoteHostInstance(
                instanceId: "offline-mac-1",
                hostname: "Mac Mini",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-1")!,
                isOnline: false
            ),
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )

        let catalog = await client.fetchModelCatalog(forceRefresh: false, preferCloud: true)
        XCTAssertTrue(catalog.isFromLiveServer)
        XCTAssertEqual(catalog.defaultModelId, "MODEL_PLACEHOLDER_M260")
        XCTAssertEqual(listCounter.count(forSuffix: "/ListAvailableModels"), 1)

        let id1 = try await client.tryStartAndSendDirectCloudCascade(
            workspaceUri: "",
            message: "Cloud Only synthetic model test",
            modelId: "MODEL_GOOGLE_GEMINI_4_NEON"
        )
        XCTAssertEqual(id1, "3p:swift-cloud-ok")

        let id2 = try await client.tryStartAndSendDirectCloudCascade(
            workspaceUri: "",
            message: "Cloud Only unsupported desktop enum test",
            modelId: "MODEL_PLACEHOLDER_M41"
        )
        XCTAssertEqual(id2, "3p:swift-cloud-ok")
        XCTAssertEqual(observedModels.snapshot(), [1250, 1260])
        XCTAssertEqual(listCounter.count(forSuffix: "/ListAvailableModels"), 1)
    }

    @MainActor
    func testCloudOnlyProjectSwitchingAndCloudModelRefresh() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pa-cloud-only-proj-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let offlineMac = RemoteHostInstance(
            instanceId: "uuid-offline-mac",
            hostname: "MacBook-Offline",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/uuid-offline-mac")!,
            isOnline: false
        )
        let store = AntigravitySessionStore(
            hosts: [offlineMac],
            activeHost: offlineMac,
            projectionStore: LocalProjectionStore(storageDirectory: tempDir)
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = false
        store.isCloudOnline = true
        store.isCloudReauthRequired = false
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: offlineMac.instanceId, name: offlineMac.hostname, status: .disconnected)
        ]
        XCTAssertTrue(store.isCloudOnlyConnected)

        let localRepo = ProjectWorkspace(
            id: "host:uuid-offline-mac:sample-svc",
            name: "sample-svc",
            pathDisplay: "~/code/sample-svc",
            workspaceUri: "file:///Users/dev/code/sample-svc",
            runtime: .macBookPro,
            hostName: "MacBook-Offline",
            activeBranch: "main",
            originInstanceUuid: offlineMac.instanceId
        )
        let cloudRepo = ProjectWorkspace(
            id: "cloud:demo/cloud-app",
            name: "demo/cloud-app",
            pathDisplay: "Cloud · demo/cloud-app",
            workspaceUri: "cloud://demo/cloud-app",
            runtime: .cloud,
            hostName: "Antigravity Cloud",
            activeBranch: "main",
            cloudProjectId: "cp-demo-cloud-app"
        )

        // 1. Cloud-only AllHosts with only offline local projects clears fallback to "" (Cloud No Project)
        store.projects = [localRepo]
        store.selectedProjectId = ""
        store.selectedHostScope = .allHosts
        store.reconcileSelectedProjectForCurrentHostScope()
        XCTAssertEqual(store.selectedProjectId, "")

        // 2. When a Cloud project exists, Cloud-only AllHosts prefers Cloud over offline localRepo
        store.projects = [localRepo, cloudRepo]
        store.reconcileSelectedProjectForCurrentHostScope()
        XCTAssertEqual(store.selectedProjectId, cloudRepo.id)

        // 3. Cross-scope switch restores persisted local project and Cloud project cleanly
        let localScope = AgentsHostFilterScope.localHost(id: offlineMac.instanceId, name: offlineMac.hostname)
        store.selectHostScope(localScope)
        store.selectHomeProject(localRepo.id, workspaceUri: localRepo.workspaceUri)
        XCTAssertEqual(store.selectedProjectId, localRepo.id)

        store.selectHostScope(.antigravityCloud)
        XCTAssertEqual(store.selectedProjectId, cloudRepo.id)

        store.selectHostScope(localScope)
        XCTAssertEqual(store.selectedProjectId, localRepo.id)
    }
}

private final class LockedArray<Element>: @unchecked Sendable {
    private let lock = NSLock()
    private var storage: [Element] = []
    func append(_ element: Element) {
        lock.lock()
        storage.append(element)
        lock.unlock()
    }
    func snapshot() -> [Element] {
        lock.lock()
        defer { lock.unlock() }
        return storage
    }
}

private final class LockedFlag: @unchecked Sendable {
    private let lock = NSLock()
    private var value: Bool = false
    func set(_ newValue: Bool) {
        lock.lock()
        value = newValue
        lock.unlock()
    }
    func get() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return value
    }
}

// MARK: - Swift 6 Strict-Concurrency Mock URLProtocol Helpers

private final class CompatMockHandlerBox: @unchecked Sendable {
    private let lock = NSLock()
    private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?

    func setHandler(_ newHandler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        defer { lock.unlock() }
        handler = newHandler
    }

    func getHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
        lock.lock()
        defer { lock.unlock() }
        return handler
    }
}

private final class CompatRequestCounter: @unchecked Sendable {
    private let lock = NSLock()
    private var paths: [String] = []

    func record(path: String) {
        lock.lock()
        defer { lock.unlock() }
        paths.append(path)
    }

    func count(forSuffix suffix: String) -> Int {
        lock.lock()
        defer { lock.unlock() }
        return paths.filter { $0.hasSuffix(suffix) }.count
    }
}

private final class CompatTrajectoryProbeState: @unchecked Sendable {
    private let lock = NSLock()
    private var protoRequests: Int = 0
    private var jsonRequests: Int = 0
    private var returnUnknownStep: Bool = false
    private var recordedJsonStepOffset: Int? = nil

    func recordProto() {
        lock.lock()
        defer { lock.unlock() }
        protoRequests += 1
    }

    func recordJSON(stepOffset: Int?) {
        lock.lock()
        defer { lock.unlock() }
        jsonRequests += 1
        recordedJsonStepOffset = stepOffset
    }

    func protoCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return protoRequests
    }

    func jsonCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return jsonRequests
    }

    func lastJsonStepOffset() -> Int? {
        lock.lock()
        defer { lock.unlock() }
        return recordedJsonStepOffset
    }

    func resetCounts() {
        lock.lock()
        defer { lock.unlock() }
        protoRequests = 0
        jsonRequests = 0
        recordedJsonStepOffset = nil
    }

    func setReturnUnknownStep(_ enabled: Bool) {
        lock.lock()
        defer { lock.unlock() }
        returnUnknownStep = enabled
    }

    func shouldReturnUnknownStep() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return returnUnknownStep
    }
}

private final class CompatMockURLProtocol: URLProtocol, @unchecked Sendable {
    static let storage = CompatMockHandlerBox()

    static func readBody(from request: URLRequest) -> Data {
        if let body = request.httpBody {
            return body
        }
        guard let stream = request.httpBodyStream else { return Data() }
        stream.open()
        defer { stream.close() }
        var out = Data()
        var buf = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let n = stream.read(&buf, maxLength: buf.count)
            if n <= 0 { break }
            out.append(buf, count: n)
        }
        return out
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.storage.getHandler() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (resp, data) = try handler(request)
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

private final class CompatCloudWakeProbeState: @unchecked Sendable {
    private let lock = NSLock()
    private var listInstancesCalls: Int = 0
    private var wokenCascadeIds = Set<String>()
    private var recordedLoadPayloads: [[String: JSONValue]] = []

    func recordListInstances() {
        lock.lock()
        defer { lock.unlock() }
        listInstancesCalls += 1
    }

    func listInstancesCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return listInstancesCalls
    }

    func markWoken(_ cascadeId: String) {
        lock.lock()
        defer { lock.unlock() }
        wokenCascadeIds.insert(cascadeId)
    }

    func isWoken(_ cascadeId: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return wokenCascadeIds.contains(cascadeId)
    }

    func recordLoadPayload(_ payload: [String: JSONValue]) {
        lock.lock()
        defer { lock.unlock() }
        recordedLoadPayloads.append(payload)
    }

    func loadPayloads() -> [[String: JSONValue]] {
        lock.lock()
        defer { lock.unlock() }
        return recordedLoadPayloads
    }

    func clearLoadPayloads() {
        lock.lock()
        defer { lock.unlock() }
        recordedLoadPayloads.removeAll()
    }
}

private final class CompatSendRecoveryProbeState: @unchecked Sendable {
    private let lock = NSLock()
    private var wokenCascadeIds = Set<String>()
    private var recordedSendTargets: [String] = []
    private var recordedCancelTargets: [String] = []

    func markWoken(_ cascadeId: String) {
        lock.lock()
        defer { lock.unlock() }
        wokenCascadeIds.insert(cascadeId)
    }

    func isWoken(_ cascadeId: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return wokenCascadeIds.contains(cascadeId)
    }

    func recordSendTarget(_ uuid: String) {
        lock.lock()
        defer { lock.unlock() }
        recordedSendTargets.append(uuid)
    }

    func recordCancelTarget(_ uuid: String) {
        lock.lock()
        defer { lock.unlock() }
        recordedCancelTargets.append(uuid)
    }

    func sendTargets() -> [String] {
        lock.lock()
        defer { lock.unlock() }
        return recordedSendTargets
    }

    func cancelTargets() -> [String] {
        lock.lock()
        defer { lock.unlock() }
        return recordedCancelTargets
    }

    func clearTargets() {
        lock.lock()
        defer { lock.unlock() }
        recordedSendTargets.removeAll()
        recordedCancelTargets.removeAll()
    }
}
