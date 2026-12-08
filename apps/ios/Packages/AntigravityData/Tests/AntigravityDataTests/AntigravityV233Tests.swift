import XCTest
@testable import AntigravityData

final class AntigravityV233Tests: XCTestCase {

    // MARK: - Protobuf Wire Test Helpers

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

    // MARK: - TC-17: Cloud Relay Payload Integrity & Real Diff Parser

    func testTC17_CloudRelaySanitizerPreservesV233FieldsAndParsesUnifiedDiff() async throws {
        let host = RemoteHostInstance(
            instanceId: "relay-v233",
            hostname: "Antigravity Cloud",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/relay-v233")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test-cookie-value"
        )

        let rawMessageBody: [String: JSONValue] = [
            "cascadeId": .string("cas-rate-limiter"),
            "items": .array([
                .object(["text": .string("Run load test")]),
                .object(["file": .object(["absolutePathUri": .string("file:///code/ratelimit.go")])]),
                .object(["media": .object(["mimeType": .string("image/png"), "inlineDataBase64": .string("iVBORw0KGgo=")])]),
                .object(["codeQuote": .object(["filePath": .string("ratelimit.go"), "snippet": .string("const ttl = cfg.BucketTTL")])])
            ]),
            "cascadeConfig": .object([
                "plannerConfig": .object([
                    "requestedModel": .object(["model": .string("MODEL_GOOGLE_GEMINI_4_NEON")]),
                    "thinkingEffort": .string("xhigh"),
                    "agentPersona": .string("go-reviewer"),
                    "permissionPreset": .string("PERMISSION_PRESET_DEFAULT")
                ])
            ])
        ]

        let sanitized = try await client.sanitizeCloudRelayPayload(
            method: "SendUserCascadeMessage",
            body: rawMessageBody
        )
        let items = try XCTUnwrap(sanitized["items"]?.arrayValue)
        XCTAssertEqual(items.count, 4, "Cloud Relay sanitizer must preserve text, file, media, and codeQuote items")
        let plannerCfg = sanitized["cascadeConfig"]?.objectValue?["plannerConfig"]?.objectValue
        XCTAssertEqual(plannerCfg?["thinkingEffort"]?.stringValue, "xhigh")
        XCTAssertEqual(plannerCfg?["agentPersona"]?.stringValue, "go-reviewer")
        XCTAssertEqual(plannerCfg?["permissionPreset"]?.stringValue, "PERMISSION_PRESET_DEFAULT")

        // Local-only OpenWorkspaceInFinder must return HTTP 501 instead of faking {"ok": true}
        do {
            try await client.openWorkspaceInFinder(workspaceUri: "file:///Users/dev/code/ledger-svc")
            XCTFail("OpenWorkspaceInFinder must throw 501 on Cloud Relay")
        } catch AntigravityRPCError.httpError(let statusCode, _) {
            XCTAssertEqual(statusCode, 501)
        } catch {
            XCTFail("Unexpected error for OpenWorkspaceInFinder on Cloud Relay: \(error)")
        }

        // Real unified diff parsing
        let unified = """
        --- a/middleware/ratelimit.go
        +++ b/middleware/ratelimit.go
        @@ -22,4 +22,5 @@ Allow
         func (l *Limiter) Allow(tenant string) bool {
        -    const ttl = 5 * time.Minute
        +    const ttl = cfg.BucketTTL
        +    now := l.clock.Now()
        """
        let lines = AntigravityRPCClient.parseUnifiedDiffText(unified)
        XCTAssertEqual(lines.filter { $0.kind == .hunkHeader }.count, 1)
        XCTAssertEqual(lines.filter { $0.kind == .deletion }.count, 1)
        XCTAssertEqual(lines.filter { $0.kind == .addition }.count, 2)
        XCTAssertEqual(lines.filter { $0.kind == .context }.count, 1)
    }

    // MARK: - TC-18: Gemini 4, Orchestrator, Extra Thinking & Dual-Pool Quota

    func testTC18_Gemini4AndOrchestratorCatalogWithExtraThinkingAndDualQuota() throws {
        let liveModels = CascadeModelConfig.liveDefaultCatalog
        XCTAssertTrue(liveModels.contains(where: { $0.id == "MODEL_GOOGLE_GEMINI_4_NEON" }))
        XCTAssertTrue(liveModels.contains(where: { $0.id == "MODEL_GOOGLE_GEMINI_4_CARBON" }))
        XCTAssertTrue(liveModels.contains(where: { $0.id == "MODEL_GOOGLE_GEMINI_4_ARGON" }))
        XCTAssertTrue(liveModels.contains(where: { $0.id == "MODEL_GOOGLE_GEMINI_4_HYDROGEN" }))

        let orchestrator = liveModels.first(where: { $0.isOrchestrator })
        XCTAssertNotNil(orchestrator)
        XCTAssertEqual(orchestrator?.plannerModelName, "Gemini 4 Neon")
        XCTAssertEqual(orchestrator?.executorModelName, "Gemini 4 Hydrogen")

        XCTAssertEqual(ThinkingEffortLevel.extra.cliValue, "xhigh")
        XCTAssertEqual(ThinkingEffortLevel.extra.protoWireValue, "XHIGH")
        XCTAssertEqual(ThinkingEffortLevel.allCases.count, 4)

        // Preserve ESDD verification catalog unchanged
        XCTAssertGreaterThanOrEqual(CascadeModelConfig.catalog.count, 3)

        // Dual-pool quota calculation & clamping
        let quota = ModelUsageQuota(
            geminiWeeklyRemaining: 0.84,
            geminiFiveHourRemaining: 1.4,
            partnerWeeklyRemaining: 0.68,
            partnerFiveHourRemaining: -0.2,
            aiCreditOveragesEnabled: true,
            planDisplayName: "Google AI Ultra"
        )
        XCTAssertEqual(quota.geminiWeeklyPercent, 84)
        XCTAssertEqual(quota.geminiFiveHourPercent, 100)
        XCTAssertEqual(quota.partnerWeeklyPercent, 68)
        XCTAssertEqual(quota.partnerFiveHourPercent, 0)
        XCTAssertTrue(quota.aiCreditOveragesEnabled)

        // Reset countdown formatting, localization, legacy Codable decoding & per-model quotaInfo synthesis
        let fixedNow = Date(timeIntervalSince1970: 1_764_800_000) // 2025-12-03T22:13:20Z
        let quotaPayload: [String: JSONValue] = [
            "geminiWeeklyRemaining": .double(0.87),
            "geminiFiveHourRemaining": .double(0.64),
            "partnerWeeklyRemaining": .double(0.88),
            "partnerFiveHourRemaining": .double(0.75),
            "geminiWeeklyResetTime": .string("2025-12-10T14:13:20Z"),
            "geminiFiveHourResetTime": .string("2025-12-04T00:17:20Z"),
            "partnerWeeklyResetLabel": .string("6d 21h"),
            "partnerFiveHourResetLabel": .string("Resets in 2h 47m"),
            "planDisplayName": .string("Google AI Ultra")
        ]
        let parsedQuota = AntigravityRPCClient.parseUsageQuota(quotaPayload, now: fixedNow)
        XCTAssertEqual(parsedQuota.geminiWeeklyPercent, 87)
        XCTAssertEqual(parsedQuota.geminiFiveHourPercent, 64)
        XCTAssertEqual(parsedQuota.partnerWeeklyPercent, 88)
        XCTAssertEqual(parsedQuota.partnerFiveHourPercent, 75)
        XCTAssertEqual(parsedQuota.geminiWeeklyResetLabel, "6d 16h")
        XCTAssertEqual(parsedQuota.geminiFiveHourResetLabel, "2h 4m")
        XCTAssertEqual(parsedQuota.resolvedGeminiWeeklyResetText(for: .english), "Resets in 6d 16h")
        XCTAssertEqual(parsedQuota.resolvedGeminiWeeklyResetText(for: .zhHans), "6天16小时后重置")
        XCTAssertEqual(parsedQuota.resolvedPartnerFiveHourResetText(for: .english), "Resets in 2h 47m")

        // Legacy persisted ModelUsageQuota JSON without reset fields must still decode cleanly
        let legacyJSON = Data("""
        {"geminiWeeklyRemaining":0.72,"geminiFiveHourRemaining":0.55,"partnerWeeklyRemaining":0.8,"partnerFiveHourRemaining":0.9,"aiCreditOveragesEnabled":false,"planDisplayName":"Google AI Pro","updatedAt":0}
        """.utf8)
        let decodedLegacy = try JSONDecoder().decode(ModelUsageQuota.self, from: legacyJSON)
        XCTAssertEqual(decodedLegacy.geminiWeeklyPercent, 72)
        XCTAssertEqual(decodedLegacy.geminiWeeklyResetLabel, "")
        XCTAssertNil(decodedLegacy.resolvedGeminiWeeklyResetText(for: .english))

        // Per-model quotaInfo fallback synthesis when top-level usageQuota is absent
        let rawConfigs: [JSONValue] = [
            .object([
                "label": .string("Gemini 4 Neon"),
                "modelOrAlias": .object(["model": .string("MODEL_GOOGLE_GEMINI_4_NEON")]),
                "quotaInfo": .object([
                    "remainingFraction": .double(0.64),
                    "resetTime": .string("2025-12-04T00:17:20Z")
                ]),
                "weeklyQuotaInfo": .object([
                    "remainingFraction": .double(0.87),
                    "resetTime": .string("2025-12-10T14:13:20Z")
                ])
            ]),
            .object([
                "label": .string("Claude Opus 5.5"),
                "modelOrAlias": .object(["model": .string("MODEL_CLAUDE_5_5_OPUS_THINKING")]),
                "quotaInfo": .object([
                    "remainingFraction": .double(0.75),
                    "resetLabel": .string("2h 47m")
                ]),
                "weeklyQuotaInfo": .object([
                    "remainingFraction": .double(0.88),
                    "resetLabel": .string("6d 21h")
                ])
            ])
        ]
        let synthesized = AntigravityRPCClient.synthesizeUsageQuota(fromClientModelConfigs: rawConfigs, now: fixedNow)
        XCTAssertNotNil(synthesized)
        XCTAssertEqual(synthesized?.geminiWeeklyPercent, 87)
        XCTAssertEqual(synthesized?.geminiFiveHourPercent, 64)
        XCTAssertEqual(synthesized?.partnerWeeklyPercent, 88)
        XCTAssertEqual(synthesized?.partnerFiveHourPercent, 75)
        XCTAssertEqual(synthesized?.geminiWeeklyResetLabel, "6d 16h")
        XCTAssertEqual(synthesized?.partnerFiveHourResetLabel, "2h 47m")

        let slice = AntigravityRPCClient.parseClientModelConfigsResponse(["clientModelConfigs": .array(rawConfigs)])
        XCTAssertEqual(slice?.usageQuota?.geminiWeeklyPercent, 87)
        XCTAssertEqual(slice?.usageQuota?.geminiFiveHourPercent, 64)
        XCTAssertEqual(slice?.usageQuota?.partnerWeeklyPercent, 88)
        XCTAssertEqual(slice?.usageQuota?.partnerFiveHourPercent, 75)

        let summaryPayload: [String: JSONValue] = [
            "response": .object([
                "groups": .array([
                    .object([
                        "displayName": .string("Gemini Models"),
                        "buckets": .array([
                            .object([
                                "bucketId": .string("gemini-weekly"),
                                "displayName": .string("Weekly limit"),
                                "window": .string("weekly"),
                                "remainingFraction": .double(0.36),
                                "resetTime": .string("2025-12-09T19:13:20Z")
                            ]),
                            .object([
                                "bucketId": .string("gemini-5h"),
                                "displayName": .string("5h limit"),
                                "window": .string("5h"),
                                "remainingFraction": .double(0.82),
                                "resetTime": .string("2025-12-03T22:53:20Z")
                            ])
                        ])
                    ]),
                    .object([
                        "displayName": .string("Claude and GPT models"),
                        "buckets": .array([
                            .object([
                                "bucketId": .string("partner-weekly"),
                                "displayName": .string("Weekly limit"),
                                "window": .string("weekly"),
                                "remainingFraction": .double(0.02),
                                "resetTime": .string("2025-12-07T09:13:20Z")
                            ]),
                            .object([
                                "bucketId": .string("partner-5h"),
                                "displayName": .string("5h limit"),
                                "window": .string("5h"),
                                "remainingFraction": .double(1.0),
                                "resetTime": .string("2025-12-04T03:12:20Z")
                            ])
                        ])
                    ])
                ])
            ])
        ]
        let parsedSummary = AntigravityRPCClient.parseRetrieveUserQuotaSummaryResponse(
            summaryPayload,
            fallbackPlanName: "Google AI Ultra",
            now: fixedNow
        )
        XCTAssertNotNil(parsedSummary)
        XCTAssertEqual(parsedSummary?.planDisplayName, "Google AI Ultra")
        XCTAssertEqual(parsedSummary?.geminiWeeklyPercent, 36)
        XCTAssertEqual(parsedSummary?.geminiFiveHourPercent, 82)
        XCTAssertEqual(parsedSummary?.partnerWeeklyPercent, 2)
        XCTAssertEqual(parsedSummary?.partnerFiveHourPercent, 100)
        XCTAssertEqual(parsedSummary?.geminiWeeklyResetLabel, "5d 21h")
        XCTAssertEqual(parsedSummary?.geminiFiveHourResetLabel, "40m")
        XCTAssertEqual(parsedSummary?.partnerWeeklyResetLabel, "3d 11h")
        XCTAssertEqual(parsedSummary?.partnerFiveHourResetLabel, "4h 59m")
    }

    // MARK: - TC-19: Protobuf Step Decoder v2.33 Steps & Real Permission Fields

    func testTC19_ProtobufStepCodecDecodesV233StepsAndRealPermissionInteractions() throws {
        // Step 0: Subagent (field 130) + PermissionInteraction (field 56 -> 21)
        var permSpec = Data()
        permSpec.append(encodeStringField(1, string: "write_file"))
        permSpec.append(encodeStringField(2, string: "/etc/hosts"))
        permSpec.append(encodeStringField(3, string: "Outside workspace"))
        permSpec.append(encodeStringField(4, string: "GitHub"))
        permSpec.append(encodeVarintField(5, value: 1))

        let reqInteractionPerm = encodeLengthField(21, payload: permSpec)

        var subagentMsg = Data()
        subagentMsg.append(encodeStringField(1, string: "sub-01"))
        subagentMsg.append(encodeStringField(2, string: "Security Auditor"))
        subagentMsg.append(encodeStringField(3, string: "research"))
        subagentMsg.append(encodeStringField(4, string: "Auditing CSP headers"))
        subagentMsg.append(encodeStringField(5, string: "Gemini 4 Argon"))

        var step0 = Data()
        step0.append(encodeVarintField(4, value: 9)) // WAITING
        step0.append(encodeLengthField(56, payload: reqInteractionPerm))
        step0.append(encodeLengthField(130, payload: subagentMsg))

        // Step 1: DynamicWorkflow (field 131) + WorkflowScriptInteraction (field 56 -> 27)
        var wfScriptSpec = Data()
        wfScriptSpec.append(encodeStringField(1, string: "Release Pipeline"))
        wfScriptSpec.append(encodeStringField(2, string: "import agy\nagy.run('tests')"))
        wfScriptSpec.append(encodeStringField(3, string: "Build"))
        wfScriptSpec.append(encodeStringField(3, string: "Verify"))

        var wfMsg = Data()
        wfMsg.append(encodeStringField(1, string: "wf-release"))
        wfMsg.append(encodeStringField(2, string: "Multi-phase CI verification"))
        wfMsg.append(encodeStringField(3, string: "import agy\nagy.run('tests')"))
        wfMsg.append(encodeStringField(4, string: "Build"))
        wfMsg.append(encodeStringField(4, string: "Verify"))

        var step1 = Data()
        step1.append(encodeVarintField(4, value: 9)) // WAITING
        step1.append(encodeLengthField(56, payload: encodeLengthField(27, payload: wfScriptSpec)))
        step1.append(encodeLengthField(131, payload: wfMsg))

        // Step 2: SwarmBoard (field 132) + DownloadUrlInteraction (field 56 -> 25)
        var dlSpec = Data()
        dlSpec.append(encodeStringField(1, string: "https://artifacts.example.com/report.pdf"))
        dlSpec.append(encodeStringField(2, string: "artifacts.example.com"))
        dlSpec.append(encodeStringField(3, string: "report.pdf"))
        dlSpec.append(encodeStringField(4, string: "application/pdf"))
        dlSpec.append(encodeStringField(5, string: "~/Downloads"))

        var swarmMsg = Data()
        swarmMsg.append(encodeStringField(1, string: "swarm-1"))
        swarmMsg.append(encodeStringField(2, string: "Checkout Migration Swarm"))
        swarmMsg.append(encodeStringField(3, string: "Frontend Specialist"))
        swarmMsg.append(encodeStringField(3, string: "Security Reviewer"))

        var step2 = Data()
        step2.append(encodeVarintField(4, value: 9)) // WAITING
        step2.append(encodeLengthField(56, payload: encodeLengthField(25, payload: dlSpec)))
        step2.append(encodeLengthField(132, payload: swarmMsg))

        // Step 3: McpToolCall (field 133) + BrowserUploadInteraction (field 56 -> 26)
        var uploadSpec = Data()
        uploadSpec.append(encodeStringField(1, string: "https://portal.example.com"))
        uploadSpec.append(encodeStringField(2, string: "invoice.pdf"))

        var mcpMsg = Data()
        mcpMsg.append(encodeStringField(1, string: "github"))
        mcpMsg.append(encodeStringField(2, string: "create_pull_request"))
        mcpMsg.append(encodeStringField(3, string: "{\"title\":\"v2.33\"}"))
        mcpMsg.append(encodeStringField(4, string: "{\"number\":42}"))
        mcpMsg.append(encodeStringField(5, string: "GitHub"))

        var step3 = Data()
        step3.append(encodeVarintField(4, value: 3)) // DONE
        step3.append(encodeLengthField(56, payload: encodeLengthField(26, payload: uploadSpec)))
        step3.append(encodeLengthField(133, payload: mcpMsg))

        var response = Data()
        response.append(encodeLengthField(1, payload: step0))
        response.append(encodeLengthField(1, payload: step1))
        response.append(encodeLengthField(1, payload: step2))
        response.append(encodeLengthField(1, payload: step3))

        let decoded = ProtobufStepCodec.decodeStepsResponse(response, cascadeId: "cas-v233")
        XCTAssertEqual(decoded.count, 4)

        XCTAssertEqual(decoded[0].type, .subagentInvocation)
        XCTAssertEqual(decoded[0].subagent?.role, "Security Auditor")
        XCTAssertEqual(decoded[0].requestedInteraction?.kind, .permission)
        XCTAssertEqual(decoded[0].requestedInteraction?.permission?.action, "write_file")
        XCTAssertEqual(decoded[0].requestedInteraction?.permission?.target, "/etc/hosts")
        XCTAssertEqual(decoded[0].requestedInteraction?.permission?.pluginName, "GitHub")

        XCTAssertEqual(decoded[1].type, .dynamicWorkflow)
        XCTAssertEqual(decoded[1].dynamicWorkflow?.phases.map(\.name), ["Build", "Verify"])
        XCTAssertEqual(decoded[1].requestedInteraction?.kind, .workflowScript)
        XCTAssertEqual(decoded[1].requestedInteraction?.workflowScript?.title, "Release Pipeline")

        XCTAssertEqual(decoded[2].type, .swarmBoard)
        XCTAssertEqual(decoded[2].swarmBoard?.members.count, 2)
        XCTAssertEqual(decoded[2].requestedInteraction?.kind, .downloadUrl)
        XCTAssertEqual(decoded[2].requestedInteraction?.downloadUrl?.fileName, "report.pdf")

        XCTAssertEqual(decoded[3].type, .mcpToolCall)
        XCTAssertEqual(decoded[3].mcpToolCall?.serverName, "github")
        XCTAssertEqual(decoded[3].mcpToolCall?.toolName, "create_pull_request")
        XCTAssertEqual(decoded[3].requestedInteraction?.kind, .browserUpload)
        XCTAssertEqual(decoded[3].requestedInteraction?.browserUpload?.fileNames, ["invoice.pdf"])
    }

    func testUpstreamField133NestedSubmessageDecodesCleanBrowserStepAndSelfHealsCachedCorruption() throws {
        // Exact upstream field 133 binary wire layout observed on iPhone screenshot:
        // field 133 -> field 2 (nested submessage) -> { 1: { 1: "execute_url", 2: "github.com" }, 5: "execute_url", 6: "github.com" }
        var permKey = Data()
        permKey.append(encodeStringField(1, string: "execute_url"))
        permKey.append(encodeStringField(2, string: "github.com"))

        var field2Submessage = Data()
        field2Submessage.append(encodeLengthField(1, payload: permKey))
        field2Submessage.append(encodeStringField(5, string: "execute_url"))
        field2Submessage.append(encodeStringField(6, string: "github.com"))

        var field133Payload = Data()
        field133Payload.append(encodeVarintField(1, value: 1))
        field133Payload.append(encodeLengthField(2, payload: field2Submessage))

        var browserStep = Data()
        browserStep.append(encodeVarintField(1, value: 120))
        browserStep.append(encodeVarintField(4, value: 3)) // DONE
        browserStep.append(encodeLengthField(133, payload: field133Payload))

        var nonBrowserInner = Data()
        nonBrowserInner.append(encodeStringField(1, string: "write_file"))
        nonBrowserInner.append(encodeStringField(2, string: "/etc/hosts"))

        var nonBrowserStep = Data()
        nonBrowserStep.append(encodeVarintField(1, value: 133))
        nonBrowserStep.append(encodeVarintField(4, value: 3))
        nonBrowserStep.append(encodeLengthField(133, payload: encodeLengthField(2, payload: nonBrowserInner)))

        var nonSubagent130 = Data()
        nonSubagent130.append(encodeVarintField(1, value: 130))
        nonSubagent130.append(encodeVarintField(4, value: 3))
        nonSubagent130.append(encodeLengthField(130, payload: encodeLengthField(2, payload: encodeStringField(1, string: "audit_check"))))

        var response = Data()
        response.append(encodeLengthField(1, payload: browserStep))
        response.append(encodeLengthField(1, payload: nonBrowserStep))
        response.append(encodeLengthField(1, payload: nonSubagent130))

        let decoded = ProtobufStepCodec.decodeStepsResponse(response, cascadeId: "cas-field133")
        XCTAssertEqual(decoded.count, 3)

        // Step 0: Clean browser action — never misdecoded as `mcp · \n\nexecute_url\ngithub.com*execute_url2\ngithub.com`
        XCTAssertEqual(decoded[0].type, .browserSubagent)
        XCTAssertNil(decoded[0].mcpToolCall)
        XCTAssertEqual(decoded[0].plannerResponse?.response, "execute_url · github.com")

        // Step 1: Non-browser field 133 does not fabricate MCP payload
        XCTAssertEqual(decoded[1].type, .unspecified)
        XCTAssertNil(decoded[1].mcpToolCall)
        XCTAssertEqual(decoded[1].rawTypeName, "STEP_TYPE_133")
        XCTAssertEqual(decoded[1].fallbackSummary, "write_file · /etc/hosts")

        // Step 2: Non-subagent field 130 does not fabricate SubagentPayload
        XCTAssertEqual(decoded[2].type, .unspecified)
        XCTAssertNil(decoded[2].subagent)
        XCTAssertEqual(decoded[2].fallbackSummary, "audit_check")

        // Legacy disk-cached corrupted MCP step self-heals immediately
        let corruptedToolName = try XCTUnwrap(String(data: field2Submessage, encoding: .utf8))
        let legacyCorrupted = CascadeStep(
            cascadeId: "cas-field133",
            stepIndex: 9,
            type: .mcpToolCall,
            status: .done,
            mcpToolCall: McpToolCallPayload(
                serverName: "mcp",
                toolName: corruptedToolName,
                argumentsPreview: "{}"
            )
        )
        let healed = legacyCorrupted.sanitizingLegacyCorruptedMcpStep()
        XCTAssertEqual(healed.type, .browserSubagent)
        XCTAssertNil(healed.mcpToolCall)
        XCTAssertEqual(healed.plannerResponse?.response, "execute_url · github.com")

        let displayItems = CascadeDisplayItem.buildDisplayItems(from: [legacyCorrupted])
        XCTAssertEqual(displayItems.count, 1)
        if case .single(let step) = displayItems[0] {
            XCTAssertEqual(step.type, .browserSubagent)
            XCTAssertEqual(step.plannerResponse?.response, "execute_url · github.com")
        } else {
            XCTFail("Expected single healed browser step display item")
        }

        // Legacy disk-cached synthetic placeholder `mcp · call {}` step is stripped and hidden from chat display
        let legacyPlaceholderMcp = CascadeStep(
            cascadeId: "cas-field133",
            stepIndex: 11,
            type: .mcpToolCall,
            status: .done,
            mcpToolCall: McpToolCallPayload(
                serverName: "mcp",
                toolName: "call",
                argumentsPreview: "{}"
            )
        )
        let healedPlaceholder = legacyPlaceholderMcp.sanitizingLegacyCorruptedMcpStep()
        XCTAssertEqual(healedPlaceholder.type, .unspecified)
        XCTAssertNil(healedPlaceholder.mcpToolCall)
        XCTAssertFalse(healedPlaceholder.hasRenderableChatContent)
        XCTAssertTrue(CascadeDisplayItem.buildDisplayItems(from: [legacyPlaceholderMcp]).isEmpty)

        // Genuine MCP call (even with empty `{}` args) is preserved
        let genuineMcp = CascadeStep(
            cascadeId: "cas-field133",
            stepIndex: 12,
            type: .mcpToolCall,
            status: .done,
            mcpToolCall: McpToolCallPayload(
                serverName: "github",
                toolName: "list_pull_requests",
                argumentsPreview: "{}"
            )
        )
        XCTAssertEqual(genuineMcp.sanitizingLegacyCorruptedMcpStep().mcpToolCall?.serverName, "github")
        XCTAssertTrue(genuineMcp.sanitizingLegacyCorruptedMcpStep().hasRenderableChatContent)
    }

    // MARK: - TC-20: InteractionBuilder Scopes & Non-Auto-Accept Safety

    func testTC20_InteractionBuilderV233ScopesAndSafetyGates() throws {
        let permStep = CascadeStep(
            cascadeId: "cas-perm",
            stepIndex: 3,
            type: .runCommand,
            status: .waiting,
            requestedInteraction: RequestedInteraction(
                kind: .permission,
                permission: PermissionInteractionSpec(
                    action: "write_file",
                    target: "/tmp/out.json",
                    suggestedPersistPattern: "/tmp/*",
                    persistSuggestionType: .suggested
                )
            )
        )
        let convPayload = try XCTUnwrap(InteractionBuilder.buildPayload(step: permStep, decision: .allowInConversation))
        XCTAssertEqual(convPayload.permission?.scope, "PERMISSION_SCOPE_CONVERSATION")
        XCTAssertEqual(convPayload.permission?.grantPatterns, ["write_file(/tmp/*)"])

        let alwaysPayload = try XCTUnwrap(InteractionBuilder.buildPayload(step: permStep, decision: .alwaysAllow))
        XCTAssertEqual(alwaysPayload.permission?.scope, "PERMISSION_SCOPE_GLOBAL")

        // Sensitive v2.33 gates must NEVER auto-accept and browserUpload/workflowScript force ONCE scope
        let dangerousKinds: [RequestedInteraction] = [
            RequestedInteraction(kind: .executeUrl, executeUrl: ExecuteUrlInteractionSpec(url: "https://bank.example", domain: "bank.example")),
            RequestedInteraction(kind: .downloadUrl, downloadUrl: DownloadUrlInteractionSpec(url: "https://x.test/a.dmg", origin: "x.test", fileName: "a.dmg")),
            RequestedInteraction(kind: .browserUpload, browserUpload: BrowserUploadInteractionSpec(origin: "https://x.test", fileNames: ["secret.csv"])),
            RequestedInteraction(kind: .workflowScript, workflowScript: WorkflowScriptInteractionSpec(title: "wf", pythonScript: "print(1)")),
            RequestedInteraction(kind: .mcp, mcpServerName: "github", mcpToolName: "delete_branch")
        ]
        for req in dangerousKinds {
            let step = CascadeStep(
                cascadeId: "cas-safe",
                stepIndex: 4,
                type: .ephemeralMessage,
                status: .waiting,
                requestedInteraction: req
            )
            XCTAssertFalse(
                InteractionBuilder.canSafeAutoAccept(step: step, allowedWorkspaceRoots: ["file:///"]),
                "Kind \(req.kind.rawValue) must NEVER be eligible for Safe Auto-Accept"
            )
        }

        let uploadStep = CascadeStep(
            cascadeId: "cas-up",
            stepIndex: 6,
            type: .ephemeralMessage,
            status: .waiting,
            requestedInteraction: dangerousKinds[2]
        )
        let uploadPayload = try XCTUnwrap(InteractionBuilder.buildPayload(step: uploadStep, decision: .alwaysAllow))
        XCTAssertEqual(uploadPayload.approvalScope, "PERMISSION_SCOPE_ONCE")
    }

    // MARK: - TC-21: Side Questions (/btw), Queued Messages & Revert

    @MainActor
    func testTC21_SideQuestionBTWQueuedMessagesAndRevert() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let initialStepCount = store.activeSteps.count

        // /btw side question must NOT mutate main trajectory
        store.openSideQuestion()
        store.sendSideQuestion("Does Limiter.Allow hold mutex across clock calls?")
        XCTAssertEqual(store.activeSteps.count, initialStepCount)
        XCTAssertFalse(store.sideQuestionThread.messages.isEmpty)

        // Insert side-question answer into composer draft
        store.sideQuestionThread.messages.append(
            SideQuestionMessage(isUser: false, text: "Yes, mutex wraps clock.Now().")
        )
        store.composerDraftText = ""
        store.insertSideQuestionAnswerIntoMain()
        XCTAssertTrue(store.composerDraftText.contains("mutex wraps clock.Now()"))

        // Queued follow-up message edit, remove & flush
        store.enqueueFollowUpMessage("First queued follow-up")
        store.enqueueFollowUpMessage("Second queued follow-up")
        XCTAssertEqual(store.queuedMessages.count, 2)
        let firstId = store.queuedMessages[0].id
        store.updateQueuedMessage(id: firstId, newText: "Edited queued follow-up")
        XCTAssertEqual(store.queuedMessages[0].text, "Edited queued follow-up")
        store.removeQueuedMessage(id: store.queuedMessages[1].id)
        XCTAssertEqual(store.queuedMessages.count, 1)

        // Revert conversation to earlier step index
        store.revertConversationToStep(2)
        XCTAssertTrue(store.activeSteps.allSatisfy { $0.stepIndex <= 2 })
    }

    // MARK: - TC-22: Markdown Frontmatter, Diagrams, Images, GitHub PR Pills & Jupyter Parser

    func testTC22_MarkdownFrontmatterImagesPRLinksAndJupyterParser() throws {
        let md = """
        ---
        title: Settlement Architecture
        owner: platform-core
        ---

        # Overview

        Track PR https://github.com/venciallee/iOSAntigravity/pull/42 before merging.

        ![Latency Graph](https://cdn.example.com/p99.png)

        ```mermaid
        flowchart LR
          A[iOS] --> B[Cloud Relay]
        ```
        """
        let blocks = AntigravityMarkdownParser.parse(md)
        if case .frontmatter(_, let entries) = blocks.first {
            XCTAssertEqual(entries.first?.key, "title")
            XCTAssertEqual(entries.first?.value, "Settlement Architecture")
        } else {
            XCTFail("Expected leading YAML frontmatter block")
        }

        let hasMermaid = blocks.contains(where: \.isMermaidDiagram)
        XCTAssertTrue(hasMermaid)

        let prs = AntigravityMarkdownParser.extractGitHubPRLinks(from: md)
        XCTAssertEqual(prs.count, 1)
        XCTAssertEqual(prs[0].ownerRepo, "venciallee/iOSAntigravity")
        XCTAssertEqual(prs[0].number, 42)
        XCTAssertEqual(prs[0].state, .unknown, "Extracted PR links must start as .unknown until live status is verified")

        let ipynb = """
        {
          "metadata": { "kernelspec": { "display_name": "Python 3.11" } },
          "cells": [
            { "id": "m1", "cell_type": "markdown", "source": ["# Benchmark"] },
            {
              "id": "c1",
              "cell_type": "code",
              "execution_count": 3,
              "source": ["print(42)\\n"],
              "outputs": [
                { "output_type": "stream", "text": ["42\\n"] }
              ]
            }
          ]
        }
        """
        let doc = try XCTUnwrap(JupyterNotebookDocument.parse(jsonString: ipynb))
        XCTAssertEqual(doc.kernelName, "Python 3.11")
        XCTAssertEqual(doc.cells.count, 2)
        XCTAssertEqual(doc.cells[1].executionCount, 3)
        XCTAssertEqual(doc.cells[1].outputs.first?.text, "42\n")
    }

    @MainActor
    func testLiveGitHubPullRequestStatusParsingAndStoreResolution() throws {
        let fallback = GitHubPullRequestInfo(
            ownerRepo: "venciallee/PocketAntigravity",
            number: 111,
            title: "Pull Request #111",
            state: .unknown,
            checksSummary: "",
            url: "https://github.com/venciallee/PocketAntigravity/pull/111"
        )

        let mergedJSON = Data("""
        {"state":"closed","merged":true,"merged_at":"2026-11-30T16:06:11Z","draft":false,"title":"fix(voice): remove bar","html_url":"https://github.com/venciallee/PocketAntigravity/pull/111","additions":8,"deletions":24}
        """.utf8)
        let merged = try XCTUnwrap(
            GitHubPullRequestStatusResolver.parseGitHubPullRequestJSON(
                data: mergedJSON,
                ownerRepo: fallback.ownerRepo,
                fallback: fallback
            )
        )
        XCTAssertEqual(merged.state, .merged)
        XCTAssertEqual(merged.title, "fix(voice): remove bar")
        XCTAssertEqual(merged.additions, 8)
        XCTAssertEqual(merged.deletions, 24)

        let draftJSON = Data("""
        {"state":"open","merged":false,"draft":true,"title":"WIP draft"}
        """.utf8)
        let draft = try XCTUnwrap(
            GitHubPullRequestStatusResolver.parseGitHubPullRequestJSON(
                data: draftJSON,
                ownerRepo: fallback.ownerRepo,
                fallback: fallback
            )
        )
        XCTAssertEqual(draft.state, .draft)

        let closedJSON = Data("""
        {"state":"closed","merged":false,"merged_at":null,"draft":false,"title":"Closed PR"}
        """.utf8)
        let closed = try XCTUnwrap(
            GitHubPullRequestStatusResolver.parseGitHubPullRequestJSON(
                data: closedJSON,
                ownerRepo: fallback.ownerRepo,
                fallback: fallback
            )
        )
        XCTAssertEqual(closed.state, .closed)

        let store = AntigravitySessionStore.makeLiveStore()
        store.conversationOverview.pullRequests = [fallback]
        XCTAssertEqual(store.resolvedPullRequest(fallback).state, .unknown)

        store.applyResolvedPullRequests([merged])
        XCTAssertEqual(store.resolvedPullRequest(fallback).state, .merged)
        XCTAssertEqual(store.conversationOverview.pullRequests.first?.state, .merged)
    }

    @MainActor
    func testConversationOverviewFiltersUploadedMediaAndResetsOnConversationSwitch() async {
        // 1. Extensionless uploaded media must never be classified as .implementationPlan or shown as user-visible
        let uploadedKind = ArtifactSnapshot.inferKind(
            rawKindStr: nil,
            path: "file:///Users/dev/.gemini/antigravity/brain/cas-a/.user_uploaded/uploaded_media_0_1796574724655"
        )
        XCTAssertEqual(uploadedKind.kind, .unsupportedAsset)
        XCTAssertTrue(ArtifactSnapshot.isInternalOrUploadedPath("uploaded_media_0_1796574724655"))
        XCTAssertTrue(ArtifactSnapshot.isInternalOrUploadedPath("/Users/dev/.gemini/antigravity/brain/cas-a/scratch/tmp"))

        let uploadedSnap = ArtifactSnapshot(
            artifactPath: "file:///Users/dev/.gemini/antigravity/brain/cas-a/.user_uploaded/uploaded_media_0_1796574724655",
            title: "uploaded_media_0_1796574724655",
            summary: "",
            kind: .unsupportedAsset,
            content: "",
            userFacing: true
        )
        XCTAssertFalse(uploadedSnap.isUserVisibleArtifact)

        let realPlanSnap = ArtifactSnapshot(
            artifactPath: "file:///Users/dev/.gemini/antigravity/brain/cas-a/implementation_plan.md",
            title: "implementation_plan.md",
            summary: "Plan",
            kind: .implementationPlan,
            content: "# Real Plan",
            userFacing: true
        )
        XCTAssertTrue(realPlanSnap.isUserVisibleArtifact)

        let merged = ArtifactSnapshot.mergeUserVisible(remote: [uploadedSnap, realPlanSnap], steps: [])
        XCTAssertEqual(merged.map(\.artifactPath), [realPlanSnap.artifactPath])

        // 2. Switching conversations clears activeArtifacts, selectedArtifactPath, planComments & conversationOverview
        let store = AntigravitySessionStore.makeLiveStore()
        store.summaries = [
            CascadeSummary(cascadeId: "cas-a", title: "First Chat", workspaceUri: "file:///Users/dev/app", status: .done, stepCount: 1),
            CascadeSummary(cascadeId: "cas-b", title: "Second Chat", workspaceUri: "file:///Users/dev/app", status: .done, stepCount: 1)
        ]
        store.activeCascadeId = "cas-a"
        store.activeArtifacts = [realPlanSnap]
        store.selectedArtifactPath = realPlanSnap.artifactPath
        _ = store.addPlanComment(targetFilePath: realPlanSnap.artifactPath, quotedSpan: "Plan", body: "Looks good")
        store.conversationOverview = ConversationOverviewSnapshot(
            reviewAdditions: 42,
            reviewDeletions: 5,
            modifiedFiles: ["Sources/Foo.swift"],
            subagents: [SubagentPayload(subagentId: "sub-1", role: "Helper", typeName: "self", modelLabel: "Gemini", status: .done, summary: "Done")],
            backgroundTasks: [BackgroundTaskItem(id: "bg-1", title: "Task", commandSummary: "cmd", status: .done, elapsedLabel: "1s")],
            goals: [ConversationGoalItem(id: "g-1", title: "Goal", status: .done, progressText: "1/1")],
            artifacts: [realPlanSnap],
            documentLinks: [],
            pullRequests: []
        )

        store.selectCascade("cas-b")
        XCTAssertTrue(store.activeArtifacts.isEmpty)
        XCTAssertEqual(store.selectedArtifactPath, "")
        XCTAssertTrue(store.planComments.isEmpty)
        XCTAssertTrue(store.conversationOverview.modifiedFiles.isEmpty)
        XCTAssertTrue(store.conversationOverview.artifacts.isEmpty)
        XCTAssertTrue(store.conversationOverview.backgroundTasks.isEmpty)
        XCTAssertTrue(store.conversationOverview.goals.isEmpty)

        // 3. Refreshing overview on empty chat stays cleanly empty without resurrecting stale data
        await store.refreshConversationOverview()
        XCTAssertTrue(store.conversationOverview.modifiedFiles.isEmpty)
        XCTAssertTrue(store.conversationOverview.artifacts.isEmpty)
        XCTAssertTrue(store.conversationOverview.backgroundTasks.isEmpty)
        XCTAssertTrue(store.conversationOverview.goals.isEmpty)
    }

    // MARK: - TC-23: Slash Commands, Typo-Tolerant Mentions & Persisted Preferences

    @MainActor
    func testTC23_SlashCommandsTypoTolerantMentionsAndLocalProjectionPersistence() async {
        let localCmds = SlashCommandItem.commands(
            isRemoteAgent: false,
            customSkills: [SkillSummary(name: "antigravity-doc-sync", description: "Sync docs", scope: "Workspace")]
        )
        XCTAssertFalse(localCmds.contains(where: { $0.command == "/btw" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/compact" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/plugin" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/new" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/model" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/permissions" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/conversations" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/mcp-app-development" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/swarm" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/run-workflow" }))
        XCTAssertFalse(localCmds.contains(where: { $0.command == "/voice" }))
        XCTAssertTrue(localCmds.contains(where: { $0.command == "/antigravity-doc-sync" }))

        // Remote agent hides local-only commands; new conversation hides thread-only commands
        let remoteCmds = SlashCommandItem.commands(isRemoteAgent: true)
        XCTAssertFalse(remoteCmds.contains(where: { $0.command == "/browser" }))
        XCTAssertFalse(remoteCmds.contains(where: { $0.command == "/conversations" }))
        XCTAssertTrue(remoteCmds.contains(where: { $0.command == "/compact" }))

        let homeCmds = SlashCommandItem.commands(isRemoteAgent: false, isNewConversation: true)
        XCTAssertFalse(homeCmds.contains(where: { $0.command == "/compact" }))
        XCTAssertFalse(homeCmds.contains(where: { $0.command == "/new" }))

        // Prefix ranking, alias resolution, trailing-space dismissal & composable chaining
        let compactMatches = SlashCommandItem.filterForDraft("/co", isRemoteAgent: false)
        XCTAssertEqual(compactMatches.first?.command, "/compact")
        XCTAssertEqual(SlashCommandItem.filterForDraft("/clear", isRemoteAgent: false).first?.command, "/new")
        XCTAssertEqual(SlashCommandItem.matchImmediateClientAction(for: "/clear")?.command, "/new")
        XCTAssertEqual(SlashCommandItem.matchImmediateClientAction(for: "/permissions")?.command, "/permissions")
        XCTAssertTrue(SlashCommandItem.filterForDraft("/plan ", isRemoteAgent: false).isEmpty)
        XCTAssertTrue(SlashCommandItem.filterForDraft("/plan fix auth", isRemoteAgent: false).isEmpty)

        let chained = SlashCommandItem.filterForDraft("/plan /gr", isRemoteAgent: false)
        XCTAssertEqual(chained.first?.command, "/grill-me")
        XCTAssertFalse(chained.contains(where: { $0.command == "/plan" }))
        XCTAssertFalse(chained.contains(where: { $0.executionKind == .clientAction }))
        XCTAssertEqual(
            SlashCommandItem.applySelection(chained[0], toDraft: "/plan /gr"),
            "/plan /grill-me "
        )

        // Live paired host suppresses offline ESDD fixture skills until real customizations hydrate
        let liveStore = AntigravitySessionStore.makeESDDVerificationStore()
        liveStore.isVerificationMode = false
        liveStore.hasPairedBackend = true
        liveStore.hasLiveCustomizationsCatalog = false
        XCTAssertTrue(liveStore.effectiveCustomSkillsForSlashMenu.isEmpty)
        liveStore.hasLiveCustomizationsCatalog = true
        XCTAssertFalse(liveStore.effectiveCustomSkillsForSlashMenu.isEmpty)

        let store = AntigravitySessionStore.makeESDDVerificationStore()
        // Typo-tolerant subsequence match: "rtlm" matches ratelimit.go
        let matches = store.filteredMentionCandidates(for: "rtlm")
        XCTAssertTrue(matches.contains(where: { $0.title.lowercased().contains("ratelimit") }))

        // LocalProjectionStore persistence round-trip for v2.33 prefs, quota, customizations
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityV233Prefs-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projStore = LocalProjectionStore(storageDirectory: tempDir)
        let prefs = AppAppearancePreferences(
            interfaceLayout: .knowledgeWork,
            fontSizePt: 16,
            collapsedProjectIds: ["ledger-svc"],
            notificationsEnabled: true,
            suppressManualStopNotification: true,
            globalPermissionPreset: .auto,
            terminalSandboxEnabled: true
        )
        await projStore.saveAppearancePreferences(prefs)
        let loadedPrefs = await projStore.loadAppearancePreferences()
        XCTAssertEqual(loadedPrefs, prefs)

        let quota = ModelUsageQuota(geminiWeeklyRemaining: 0.72, partnerWeeklyRemaining: 0.55)
        await projStore.saveUsageQuota(quota)
        let loadedQuota = await projStore.loadUsageQuota()
        XCTAssertEqual(loadedQuota?.geminiWeeklyPercent, 72)
        XCTAssertEqual(loadedQuota?.partnerWeeklyPercent, 55)

        await projStore.saveCustomizations(.defaultCatalog)
        let loadedCatalog = await projStore.loadCustomizations()
        XCTAssertEqual(loadedCatalog?.plugins.count, CustomizationsCatalog.defaultCatalog.plugins.count)
    }

    // MARK: - TC-24: SharedAppGroupBridge Round-Trip (Live Activity & Share Extension)

    func testTC24_SharedAppGroupBridgeLiveActivityAndShareRoundTrip() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravitySharedBridge-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let bridge = SharedAppGroupBridge(
            suiteName: "group.com.thousandtimes.pocketion.test.\(UUID().uuidString)",
            storageDirectory: tempDir
        )

        let action = PendingLiveActivityAction(
            cascadeId: "cas-rate-limiter",
            stepIndex: 5,
            kind: .approveWithFaceID
        )
        await bridge.enqueueLiveActivityAction(action)
        let drained = await bridge.drainLiveActivityActions()
        XCTAssertEqual(drained.count, 1)
        XCTAssertEqual(drained[0].cascadeId, "cas-rate-limiter")
        XCTAssertEqual(drained[0].kind, .approveWithFaceID)
        let drainedAgain = await bridge.drainLiveActivityActions()
        XCTAssertTrue(drainedAgain.isEmpty)

        let share = PendingSharePayload(
            id: "share-42",
            text: "panic: runtime error: slice bounds out of range",
            urlString: "https://github.com/venciallee/iOSAntigravity/pull/42",
            fileName: "crash.log"
        )
        await bridge.saveSharePayload(share)
        let consumed = await bridge.consumeSharePayload(id: "share-42")
        XCTAssertEqual(consumed, share)
        let consumedAgain = await bridge.consumeSharePayload(id: "share-42")
        XCTAssertNil(consumedAgain)

        // SharedAppGroupLanguageStore prioritizes explicit tag > App Group stored app language > system locale
        let testSuite = "group.com.thousandtimes.pocketion.lang.\(UUID().uuidString)"
        defer { UserDefaults(suiteName: testSuite)?.removePersistentDomain(forName: testSuite) }
        SharedAppGroupLanguageStore.save(.zhHans, suiteName: testSuite)
        XCTAssertEqual(SharedAppGroupLanguageStore.loadLanguageTag(suiteName: testSuite), AppLanguage.zhHans.rawValue)
        XCTAssertTrue(
            SharedAppGroupLanguageStore.resolveIsChinese(
                explicitLanguageTag: nil,
                suiteName: testSuite,
                systemPreferredLanguages: ["en-US"]
            ),
            "Stored in-app Chinese preference must override English OS locale in Live Activity / Watch widgets"
        )
        XCTAssertFalse(
            SharedAppGroupLanguageStore.resolveIsChinese(
                explicitLanguageTag: AppLanguage.english.rawValue,
                suiteName: testSuite,
                systemPreferredLanguages: ["zh-Hans-CN"]
            ),
            "Explicit ContentState/snapshot language tag must take highest priority"
        )
        SharedAppGroupLanguageStore.save(.english, suiteName: testSuite)
        XCTAssertFalse(
            SharedAppGroupLanguageStore.resolveIsChinese(
                explicitLanguageTag: nil,
                suiteName: testSuite,
                systemPreferredLanguages: ["zh-Hans-CN"]
            ),
            "Stored in-app English preference must override Chinese OS locale"
        )
    }

    // MARK: - TC-25: Notification Policy Suppresses Manual Stop & Honors Toggle

    func testTC25_NotificationPolicySuppressesManualStopAndHonorsPreferences() {
        let defaultPrefs = AppAppearancePreferences(
            notificationsEnabled: true,
            suppressManualStopNotification: true
        )
        XCTAssertTrue(
            NotificationPolicy.shouldNotify(
                previousStatus: .inProgress,
                newStatus: .waiting,
                wasManuallyCancelled: false,
                preferences: defaultPrefs
            )
        )
        XCTAssertTrue(
            NotificationPolicy.shouldNotify(
                previousStatus: .inProgress,
                newStatus: .done,
                wasManuallyCancelled: false,
                preferences: defaultPrefs
            )
        )
        XCTAssertFalse(
            NotificationPolicy.shouldNotify(
                previousStatus: .inProgress,
                newStatus: .cancelled,
                wasManuallyCancelled: true,
                preferences: defaultPrefs
            ),
            "Manual Stop must never emit a noisy completion notification"
        )
        XCTAssertFalse(
            NotificationPolicy.shouldNotify(
                previousStatus: .inProgress,
                newStatus: .done,
                wasManuallyCancelled: true,
                preferences: defaultPrefs
            )
        )
        let mutedPrefs = AppAppearancePreferences(notificationsEnabled: false)
        XCTAssertFalse(
            NotificationPolicy.shouldNotify(
                previousStatus: .inProgress,
                newStatus: .waiting,
                wasManuallyCancelled: false,
                preferences: mutedPrefs
            )
        )

        // Blocked approvals and active-run -> unspecified natural completions should notify
        XCTAssertTrue(
            NotificationPolicy.shouldNotify(
                previousStatus: .inProgress,
                newStatus: .blocked,
                wasManuallyCancelled: false,
                preferences: defaultPrefs
            )
        )
        XCTAssertTrue(
            NotificationPolicy.shouldNotify(
                previousStatus: .inProgress,
                newStatus: .unspecified,
                wasManuallyCancelled: false,
                preferences: defaultPrefs
            )
        )

        // Surgical per-cascade notification cleanup must NEVER remove notifications for sibling tasks
        let delivered: [NotificationPolicy.DeliveredNotificationMeta] = [
            .init(identifier: "notif-a-1", threadIdentifier: "cas-a", userInfoCascadeId: "cas-a"),
            .init(identifier: "notif-a-2", threadIdentifier: "cas-a", userInfoCascadeId: nil),
            .init(identifier: "notif-b-1", threadIdentifier: "cas-b", userInfoCascadeId: "cas-b"),
            .init(identifier: "notif-c-1", threadIdentifier: "", userInfoCascadeId: "cas-c")
        ]
        let toClearForA = NotificationPolicy.matchingIdentifiersToClear(
            forCascadeId: "cas-a",
            delivered: delivered
        )
        XCTAssertEqual(toClearForA, ["notif-a-1", "notif-a-2"])
        XCTAssertFalse(toClearForA.contains("notif-b-1"))
        XCTAssertFalse(toClearForA.contains("notif-c-1"))
    }

    // MARK: - TC-26: Appearance Mode Switching, Cold-Start Persistence & Legacy Migration

    @MainActor
    func testTC26_AppearanceModeSwitchingPersistenceAndLegacyMigration() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityV233Appearance-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projStore = LocalProjectionStore(storageDirectory: tempDir)

        // 1. Round-trip .system, .dark, .light through LocalProjectionStore
        for mode in [AppAppearanceMode.system, .dark, .light] {
            let prefs = AppAppearancePreferences(
                interfaceLayout: .softwareEngineering,
                appearanceMode: mode
            )
            await projStore.saveAppearancePreferences(prefs)
            let loaded = await projStore.loadAppearancePreferences()
            XCTAssertEqual(loaded?.appearanceMode, mode)
            XCTAssertEqual(loaded, prefs)
        }

        // 2. Legacy JSON with removed `theme` field and without `appearanceMode` decodes safely
        //    and migrates Everforest Light -> .light while other presets migrate -> .system
        let legacyLightJSON = Data("""
        {
          "interfaceLayout": "Software Engineering",
          "theme": "Everforest Light",
          "fontSizePt": 14,
          "collapsedProjectIds": [],
          "notificationsEnabled": true,
          "suppressManualStopNotification": true,
          "globalPermissionPreset": "default",
          "terminalSandboxEnabled": true
        }
        """.utf8)
        let migratedLight = try JSONDecoder().decode(AppAppearancePreferences.self, from: legacyLightJSON)
        XCTAssertEqual(migratedLight.appearanceMode, .light)

        let legacyObsidianJSON = Data("""
        {
          "interfaceLayout": "Software Engineering",
          "theme": "Nord Dark",
          "fontSizePt": 14,
          "collapsedProjectIds": [],
          "notificationsEnabled": true,
          "suppressManualStopNotification": true,
          "globalPermissionPreset": "default",
          "terminalSandboxEnabled": true
        }
        """.utf8)
        let migratedSystem = try JSONDecoder().decode(AppAppearancePreferences.self, from: legacyObsidianJSON)
        XCTAssertEqual(migratedSystem.appearanceMode, .system)

        // 3. Synchronous persistence & cold-start anti-flash hydration on frame 1
        let prefsStore = InMemoryPreferencesStore()
        let liveStore1 = AntigravitySessionStore.makeLiveStore(
            projectionStore: projStore,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: prefsStore
        )
        XCTAssertEqual(liveStore1.appearancePreferences.appearanceMode, .system)

        liveStore1.setAppearanceMode(.light)
        XCTAssertEqual(liveStore1.appearancePreferences.appearanceMode, .light)
        XCTAssertEqual(
            prefsStore.string(forKey: AntigravitySessionStore.appearanceModeDefaultsKey),
            AppAppearanceMode.light.rawValue
        )

        let liveStore2 = AntigravitySessionStore.makeLiveStore(
            projectionStore: projStore,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: prefsStore
        )
        XCTAssertEqual(
            liveStore2.appearancePreferences.appearanceMode,
            .light,
            "Cold-start makeLiveStore must synchronously hydrate .light from preferencesStore on frame 1"
        )

        // 4. Switching .light -> .dark -> .system updates both store and preferencesStore synchronously
        liveStore2.setAppearanceMode(.dark)
        XCTAssertEqual(liveStore2.appearancePreferences.appearanceMode, .dark)
        XCTAssertEqual(
            prefsStore.string(forKey: AntigravitySessionStore.appearanceModeDefaultsKey),
            AppAppearanceMode.dark.rawValue
        )

        liveStore2.setAppearanceMode(.system)
        XCTAssertEqual(liveStore2.appearancePreferences.appearanceMode, .system)
        XCTAssertEqual(
            prefsStore.string(forKey: AntigravitySessionStore.appearanceModeDefaultsKey),
            AppAppearanceMode.system.rawValue
        )
    }

    // MARK: - TC-25: UE v2.1 19-Scene Alignment, Automation Detail/Retry, Rules & Skills, Language

    @MainActor
    func testTC25_UeV21Alignment19ScenesAutomationDetailAndLanguagePreferences() async {
        XCTAssertEqual(ESDDVerifySceneCase.allCases.count, 19)
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        XCTAssertEqual(store.hosts.count, 3)
        XCTAssertEqual(store.selectedModelConfig.displayName, "Gemini 4 Neon")
        XCTAssertEqual(store.selectedModelConfig.effort, .extra)
        XCTAssertEqual(store.customizations.loadedTokensLabel, "6.2k tokens")
        XCTAssertEqual(store.customizations.skills.count, 5)
        XCTAssertEqual(store.customizations.rules.count, 4)

        // Sidebar, Automation Detail, Edit, Retry, Delete
        store.configureForVerifyScene(.sidebarDrawer)
        XCTAssertTrue(store.isSidebarPresented)

        store.openAutomationDetail("auto-nightly-audit")
        XCTAssertEqual(store.activeRoute, .automationDetail("auto-nightly-audit"))
        XCTAssertEqual(store.selectedAutomation?.recentRuns.count, 3)

        store.retryAutomationRun(automationId: "auto-nightly-audit", runId: "run-4")
        XCTAssertTrue(store.selectedAutomation?.isRunningNow == true)

        let updated = await store.updateAutomation(
            automationId: "auto-nightly-audit",
            displayName: "Nightly security audit",
            prompt: "Run govulncheck and open a PR for high CVEs.",
            cronExpression: "CRON_TZ=UTC 0 3 * * 1-5",
            projectSlug: "ledger-svc",
            modelArg: "Gemini 4 Neon"
        )
        XCTAssertTrue(updated)
        XCTAssertEqual(store.selectedAutomation?.title, "Nightly security audit")

        // Language preference switch
        XCTAssertEqual(store.appearancePreferences.language, .english)
        store.setAppLanguage(.zhHans)
        XCTAssertEqual(store.appearancePreferences.language, .zhHans)
    }

    // MARK: - TC-26: Mobile Photo Attachments (`SendUserCascadeMessage.media`) & Home Image-Only Send

    @MainActor
    func testTC26_TopLevelMediaSanitizationDecodingAndHomeImageAttachmentSend() async throws {
        // 1. Cloud Relay sanitizer preserves top-level `media` array (`mimeType`, `inlineData`, `description`)
        //    and strips device-local `file://` URIs that remote hosts cannot read.
        let host = RemoteHostInstance(
            instanceId: "relay-media-ios",
            hostname: "Antigravity Cloud",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/relay-media-ios")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test-cookie-value"
        )
        let rawBody: [String: JSONValue] = [
            "cascadeId": .string("cas-photo"),
            "items": .array([.object(["text": .string("Inspect UI bug")])]),
            "media": .array([
                .object([
                    "mimeType": .string("image/jpeg"),
                    "inlineData": .string("iVBORw0KGgo="),
                    "description": .string("photo-1.jpg"),
                    "uri": .string("file:///private/var/mobile/photo-1.jpg")
                ])
            ])
        ]
        let sanitized = try await client.sanitizeCloudRelayPayload(
            method: "SendUserCascadeMessage",
            body: rawBody
        )
        let mediaArr = try XCTUnwrap(sanitized["media"]?.arrayValue)
        XCTAssertEqual(mediaArr.count, 1)
        let mediaObj = try XCTUnwrap(mediaArr[0].objectValue)
        XCTAssertEqual(mediaObj["mimeType"]?.stringValue, "image/jpeg")
        XCTAssertEqual(mediaObj["inlineData"]?.stringValue, "iVBORw0KGgo=")
        XCTAssertEqual(mediaObj["description"]?.stringValue, "photo-1.jpg")
        XCTAssertNil(mediaObj["uri"], "Device-local file:// URI must not leak to Cloud Relay media entry")

        // 2. JSON step decoder extracts `userInput.media` labels into `attachedMentions` AND structured `attachedMedia`
        let stepJson: JSONValue = .object([
            "stepIndex": .int(0),
            "type": .string("CORTEX_STEP_TYPE_USER_INPUT"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "userInput": .object([
                "userResponse": .string("Inspect UI bug"),
                "media": .array([
                    .object([
                        "mimeType": .string("image/jpeg"),
                        "inlineData": .string("iVBORw0KGgo="),
                        "description": .string("photo-1.jpg")
                    ])
                ])
            ])
        ])
        let decoded = AntigravityRPCClient.decodeJSONStep(stepJson, cascadeId: "cas-photo", fallbackIndex: 0)
        XCTAssertEqual(decoded?.attachedMentions, ["photo-1.jpg"])
        XCTAssertEqual(decoded?.attachedMedia.count, 1)
        XCTAssertEqual(decoded?.attachedMedia.first?.label, "photo-1.jpg")
        XCTAssertEqual(decoded?.attachedMedia.first?.mimeType, "image/jpeg")
        XCTAssertEqual(decoded?.attachedMedia.first?.inlineBase64Data, "iVBORw0KGgo=")
        XCTAssertEqual(decoded?.attachedMedia.first?.isImage, true)

        // 2b. Protobuf step decoder extracts CortexStepUserInput field 6 media into `attachedMedia`
        func pbVarint(_ v: UInt64) -> Data {
            var n = v
            var out = Data()
            repeat {
                var b = UInt8(n & 0x7F)
                n >>= 7
                if n != 0 { b |= 0x80 }
                out.append(b)
            } while n != 0
            return out
        }
        func pbLd(_ field: UInt64, _ payload: Data) -> Data {
            pbVarint((field << 3) | 2) + pbVarint(UInt64(payload.count)) + payload
        }
        let pngHeader = Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A])
        let mediaPayload = pbLd(1, Data("image/png".utf8)) + pbLd(2, pngHeader) + pbLd(4, Data("proto-shot.png".utf8))
        let uiPayload = pbLd(2, Data("Inspect proto shot".utf8)) + pbLd(6, mediaPayload)
        let stepPayload = pbVarint((1 << 3) | 0) + pbVarint(14) + pbVarint((4 << 3) | 0) + pbVarint(3) + pbLd(19, uiPayload)
        let protoDecoded = ProtobufStepCodec.decodeStepsResponse(pbLd(1, stepPayload), cascadeId: "cas-proto-media")
        XCTAssertEqual(protoDecoded.count, 1)
        XCTAssertEqual(protoDecoded.first?.attachedMedia.first?.label, "proto-shot.png")
        XCTAssertEqual(protoDecoded.first?.attachedMedia.first?.inlineBase64Data, "iVBORw0KGgo=")
        XCTAssertTrue(protoDecoded.first?.attachedMentions.contains("proto-shot.png") == true)

        // 2c. Upstream CortexStepUserInput field 9 Media (`5 = uri`, `6 = thumbnail`, `9 = display_name`)
        let upstreamMediaPayload = pbLd(1, Data("image/jpeg".utf8))
            + pbLd(3, pbLd(1, Data("blob-123".utf8)))
            + pbLd(5, Data("file:///Users/dev/brain/uploaded_media.jpg".utf8))
            + pbLd(6, pngHeader)
            + pbLd(9, Data("model-picker.jpg".utf8))
        let upstreamUiPayload = pbLd(2, Data("Check attachment".utf8)) + pbLd(9, upstreamMediaPayload)
        let upstreamStepPayload = pbVarint((1 << 3) | 0) + pbVarint(14) + pbVarint((4 << 3) | 0) + pbVarint(3) + pbLd(19, upstreamUiPayload)
        let upstreamDecoded = ProtobufStepCodec.decodeStepsResponse(pbLd(1, upstreamStepPayload), cascadeId: "cas-upstream-media")
        XCTAssertEqual(upstreamDecoded.count, 1)
        XCTAssertEqual(upstreamDecoded.first?.attachedMedia.first?.label, "model-picker.jpg")
        XCTAssertEqual(upstreamDecoded.first?.attachedMedia.first?.uri, "file:///Users/dev/brain/uploaded_media.jpg")
        XCTAssertEqual(upstreamDecoded.first?.attachedMedia.first?.thumbnailBase64Data, "iVBORw0KGgo=")

        // 2d. DirectOnePlatform ReadFile codec + video/pdf/html previewable path helpers
        let readReq = DirectOnePlatformCodec.encodeReadFileRequest(
            uri: "file:///Users/dev/brain/model_picker_redesign.html",
            conversationId: "cas-html-1",
            userInitiated: true,
            offset: 1024
        )
        XCTAssertFalse(readReq.isEmpty)
        let htmlBytes = Data("<html><body><h1>Model Picker</h1></body></html>".utf8)
        let readRespPayload = pbLd(1, htmlBytes) + pbVarint((3 << 3) | 0) + pbVarint(1)
        let decodedReadResp = DirectOnePlatformCodec.decodeReadFileResponse(readRespPayload)
        XCTAssertEqual(String(data: decodedReadResp.content, encoding: .utf8), "<html><body><h1>Model Picker</h1></body></html>")
        XCTAssertTrue(decodedReadResp.truncated)
        XCTAssertTrue(ResolvedEmbedResource.isPreviewableArtifactPath("/Users/dev/demo.mp4"))
        XCTAssertTrue(ResolvedEmbedResource.isPreviewableArtifactPath("/Users/dev/spec.pdf"))
        XCTAssertEqual(ResolvedEmbedResource.inferredMimeType(for: "/Users/dev/demo.mp4"), "video/mp4")
        XCTAssertEqual(ResolvedEmbedResource.inferredMimeType(for: "/Users/dev/spec.pdf"), "application/pdf")
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "file:///Users/dev/demo.mp4"), .video)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "file:///Users/dev/spec.pdf"), .pdf)
        XCTAssertEqual(
            ResolvedEmbedResource.toFileURIIfLocalPath("/Users/dev/brain/model_picker_redesign.html"),
            "file:///Users/dev/brain/model_picker_redesign.html"
        )

        // 3. Creating a conversation from Home with image attachment only (empty text) dispatches message & retains media
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let photoChip = ComposerAttachmentChip(
            id: "photo-chip-1",
            kind: .imageScreenshot,
            label: "photo-1.jpg",
            targetUri: "attachment://photo/photo-chip-1/photo-1.jpg",
            mimeType: "image/jpeg",
            byteSize: 16,
            inlineBase64Data: "iVBORw0KGgo="
        )
        let newId = store.createConversationInProject(
            "ledger-svc",
            title: "photo-1.jpg",
            initialPrompt: "",
            initialAttachments: [photoChip]
        )
        try? await Task.sleep(nanoseconds: 120_000_000)
        let sentSteps = store.stepsByCascadeId[newId] ?? []
        XCTAssertTrue(
            sentSteps.contains(where: {
                $0.type == .userInput
                    && $0.attachedMentions.contains("photo-1.jpg")
                    && $0.attachedMedia.first?.inlineBase64Data == "iVBORw0KGgo="
            }),
            "Home image-only send must materialize and attach the picked photo thumbnail data on the created conversation"
        )

        // 4. Merging remote steps that strip `inlineData` preserves local thumbnail bytes
        if let localUser = sentSteps.first(where: { $0.type == .userInput }) {
            let remoteWithoutBytes = CascadeStep(
                cascadeId: newId,
                stepIndex: localUser.stepIndex,
                type: .userInput,
                status: .done,
                userInput: localUser.userInput,
                attachedMentions: ["photo-1.jpg"],
                attachedMedia: [StepMediaAttachment(id: "srv-0", label: "photo-1.jpg", mimeType: "image/jpeg")]
            )
            let merged = store.mergeRemoteStepsPreservingOptimisticTurn(
                cascadeId: newId,
                remoteSteps: [remoteWithoutBytes]
            )
            XCTAssertEqual(merged.first?.attachedMedia.first?.inlineBase64Data, "iVBORw0KGgo=")
        }
    }

    // MARK: - TC-25: Model-First Grouping & Effort-Variant Resolution

    @MainActor
    func testTC25_FlatDesktopModelCatalogGroupingAndModelFirstEffortSelection() throws {
        let rawPayload: [String: JSONValue] = [
            "clientModelConfigs": .array([
                .object([
                    "label": .string("Gemini 4 Neon (High)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M41")]),
                    "tagTitle": .string("New"),
                    "isRecommended": .bool(true)
                ]),
                .object([
                    "label": .string("Gemini 4 Neon (XHigh)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M42")]),
                    "tagTitle": .string("New")
                ]),
                .object([
                    "label": .string("Gemini 4 Neon (Medium)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M40")]),
                    "tagTitle": .string("New")
                ]),
                .object([
                    "label": .string("Gemini 4 Neon (Low)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M39")]),
                    "tagTitle": .string("New")
                ]),
                .object([
                    "label": .string("Gemini 4 Carbon (Medium)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M44")]),
                    "tagTitle": .string("New")
                ]),
                .object([
                    "label": .string("Gemini 4 Carbon (High)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M45")]),
                    "tagTitle": .string("New")
                ]),
                .object([
                    "label": .string("Gemini 4 Carbon (Low)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M43")]),
                    "tagTitle": .string("New")
                ]),
                .object([
                    "label": .string("Gemini 4 Argon (Medium)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M47")]),
                    "tagTitle": .string("Leaving Soon")
                ]),
                .object([
                    "label": .string("Gemini 4 Argon (High)"),
                    "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M48")]),
                    "tagTitle": .string("Leaving Soon")
                ]),
                .object([
                    "label": .string("Orchestrator (Neon)"),
                    "modelOrAlias": .object(["alias": .string("ORCHESTRATOR_NEON")]),
                    "isOrchestrator": .bool(true),
                    "tagTitle": .string("New")
                ]),
                .object([
                    "label": .string("Orchestrator (Carbon)"),
                    "modelOrAlias": .object(["alias": .string("ORCHESTRATOR_CARBON")]),
                    "isOrchestrator": .bool(true),
                    "tagTitle": .string("New")
                ]),
                .object([
                    "label": .string("GPT-OSS 120B (Medium)"),
                    "modelOrAlias": .object(["model": .string("MODEL_OPENAI_GPT_OSS_120B_MEDIUM")]),
                    "tagTitle": .string("Notice")
                ])
            ]),
            "defaultOverrideModelConfig": .object([
                "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M41")])
            ])
        ]

        let slice = try XCTUnwrap(AntigravityRPCClient.parseClientModelConfigsResponse(rawPayload))
        XCTAssertEqual(slice.validIds.count, 12)
        XCTAssertEqual(
            slice.models.map(\.displayName),
            [
                "Gemini 4 Neon",
                "Gemini 4 Carbon",
                "Gemini 4 Argon",
                "Orchestrator (Neon)",
                "Orchestrator (Carbon)",
                "GPT-OSS 120B (Medium)"
            ]
        )

        let neon = try XCTUnwrap(slice.models.first(where: { $0.displayName == "Gemini 4 Neon" }))
        XCTAssertEqual(neon.supportedEfforts, [.low, .medium, .high, .extra])
        XCTAssertEqual(neon.effort, .high)
        XCTAssertEqual(neon.modelId, "MODEL_PLACEHOLDER_M41")
        XCTAssertEqual(neon.resolvedModelId(for: .extra), "MODEL_PLACEHOLDER_M42")
        XCTAssertEqual(neon.resolvedModelId(for: .low), "MODEL_PLACEHOLDER_M39")

        let carbon = try XCTUnwrap(slice.models.first(where: { $0.displayName == "Gemini 4 Carbon" }))
        XCTAssertEqual(carbon.supportedEfforts, [.low, .medium, .high])
        XCTAssertEqual(carbon.effort, .medium)
        XCTAssertEqual(carbon.modelId, "MODEL_PLACEHOLDER_M44")
        XCTAssertEqual(carbon.resolvedModelId(for: .high), "MODEL_PLACEHOLDER_M45")

        let argon = try XCTUnwrap(slice.models.first(where: { $0.displayName == "Gemini 4 Argon" }))
        XCTAssertEqual(argon.badgeTitle, "Leaving Soon")
        XCTAssertFalse(argon.isNewBadge)

        let gptOss = try XCTUnwrap(slice.models.first(where: { $0.displayName == "GPT-OSS 120B (Medium)" }))
        XCTAssertTrue(gptOss.supportedEfforts.isEmpty)
        XCTAssertFalse(gptOss.supportsEffortAdjustment)

        // Partition works with live MODEL_PLACEHOLDER_Mxx IDs
        let partitioned = CascadeModelConfig.partitionPrimaryAndExtraModels(slice.models)
        XCTAssertEqual(
            partitioned.primary.map(\.displayName),
            ["Gemini 4 Neon", "Gemini 4 Carbon", "Gemini 4 Argon", "GPT-OSS 120B (Medium)"]
        )

        // Store model-first -> effort selection updates BOTH effort and variant modelId
        let store = AntigravitySessionStore.makeLiveStore()
        store.applyModelCatalogResult(
            AntigravityRPCClient.LiveModelCatalogResult(
                models: slice.models,
                defaultModelId: slice.defaultModelId,
                agents: ["Default"],
                usageQuota: slice.usageQuota
            )
        )
        XCTAssertEqual(store.selectedModelConfig.displayName, "Gemini 4 Neon")
        XCTAssertEqual(store.selectedModelConfig.modelId, "MODEL_PLACEHOLDER_M41")
        XCTAssertEqual(store.selectedModelConfig.effort, .high)

        // Change Neon effort to Extra High -> resolves to M42
        store.selectThinkingEffort(.extra)
        XCTAssertEqual(store.selectedModelConfig.effort, .extra)
        XCTAssertEqual(store.selectedModelConfig.modelId, "MODEL_PLACEHOLDER_M42")

        // Switch model to Carbon -> resets to Carbon's default Medium (M44), rejects Extra High
        store.selectModel(carbon)
        XCTAssertEqual(store.selectedModelConfig.displayName, "Gemini 4 Carbon")
        XCTAssertEqual(store.selectedModelConfig.effort, .medium)
        XCTAssertEqual(store.selectedModelConfig.modelId, "MODEL_PLACEHOLDER_M44")

        store.selectThinkingEffort(.extra)
        XCTAssertEqual(store.selectedModelConfig.effort, .medium)
        XCTAssertEqual(store.selectedModelConfig.modelId, "MODEL_PLACEHOLDER_M44")

        store.selectThinkingEffort(.high)
        XCTAssertEqual(store.selectedModelConfig.effort, .high)
        XCTAssertEqual(store.selectedModelConfig.modelId, "MODEL_PLACEHOLDER_M45")

        // Re-applying recorded conversation config with M42 restores Neon + Extra High
        let recordedStep = CascadeStep(
            cascadeId: "cid-recorded-neon",
            stepIndex: 0,
            type: .userInput,
            status: .done,
            recordedExecutionMode: .planning,
            recordedModelId: "MODEL_PLACEHOLDER_M42"
        )
        store.applyRecordedConversationConfig(from: recordedStep)
        XCTAssertEqual(store.selectedModelConfig.displayName, "Gemini 4 Neon")
        XCTAssertEqual(store.selectedModelConfig.effort, .extra)
        XCTAssertEqual(store.selectedModelConfig.modelId, "MODEL_PLACEHOLDER_M42")
    }

    // MARK: - TC-27: Real-Time Bilingual Localization, Synchronous Frame 0 Hydration & Race Protection

    @MainActor
    func testTC27_RealtimeBilingualLocalizationAndColdStartLanguagePersistence() async {
        // 1. Tag parsing, locale identifiers & bilingual helper
        XCTAssertEqual(AppLanguage.fromTag(nil), .english)
        XCTAssertEqual(AppLanguage.fromTag("en"), .english)
        XCTAssertEqual(AppLanguage.fromTag("zh-Hans"), .zhHans)
        XCTAssertEqual(AppLanguage.fromTag("zh_CN"), .zhHans)
        XCTAssertEqual(AppLanguage.english.localeIdentifier, "en")
        XCTAssertEqual(AppLanguage.zhHans.localeIdentifier, "zh-Hans")
        XCTAssertEqual(AppLanguage.english.t("Settings", "设置"), "Settings")
        XCTAssertEqual(AppLanguage.zhHans.t("Settings", "设置"), "设置")

        // 2. Model localization & formatters
        XCTAssertEqual(PrimaryTab.settings.localizedTitle(for: .zhHans), "设置")
        XCTAssertEqual(AppAppearanceMode.system.localizedTitle(for: .zhHans), "跟随系统")
        XCTAssertEqual(DiffCompareMode.uncommitted.localizedTitle(for: .zhHans), "未提交")
        XCTAssertEqual(AgentPermissionPreset.turbo.localizedTitle(for: .zhHans), "极速")
        XCTAssertEqual(CortexStepStatus.inProgress.localizedTitle(for: .zhHans), "运行中")
        XCTAssertEqual(CortexStepStatus.waiting.localizedTitle(for: .english), "WAITING")
        XCTAssertEqual(DisplayGroupBy.host.localizedTitle(for: .english), "Local / Cloud")
        XCTAssertEqual(DisplayGroupBy.host.localizedTitle(for: .zhHans), "本地 / 云端")
        XCTAssertEqual(
            AppLocalizationFormatter.localizeConnectionStatus("Offline · MacBook Pro", language: .zhHans),
            "离线 · MacBook Pro"
        )
        XCTAssertEqual(
            AppLocalizationFormatter.localizeRelativeTime("4m ago", language: .zhHans),
            "4分钟前"
        )
        XCTAssertEqual(
            AppLocalizationFormatter.localizeAgentPersona("Default", language: .zhHans),
            "默认"
        )

        // 3. Cold-start synchronous Frame 0 hydration & stale-disk race protection
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityV233Lang-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projStore = LocalProjectionStore(storageDirectory: tempDir)
        let prefsStore = InMemoryPreferencesStore()

        // Seed stale disk JSON with English while UserDefaults has zh-Hans (simulating immediate kill)
        await projStore.saveAppearancePreferences(AppAppearancePreferences(language: .english))
        let liveStore1 = AntigravitySessionStore.makeLiveStore(
            projectionStore: projStore,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: prefsStore
        )
        XCTAssertEqual(liveStore1.appearancePreferences.language, .english)

        liveStore1.setAppLanguage(.zhHans)
        XCTAssertEqual(liveStore1.appearancePreferences.language, .zhHans)
        XCTAssertEqual(
            prefsStore.string(forKey: AntigravitySessionStore.appLanguageDefaultsKey),
            AppLanguage.zhHans.rawValue
        )

        // Overwrite disk JSON back to stale .english to test race protection on cold start
        await projStore.saveAppearancePreferences(AppAppearancePreferences(language: .english))

        let liveStore2 = AntigravitySessionStore.makeLiveStore(
            projectionStore: projStore,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: prefsStore
        )
        XCTAssertEqual(
            liveStore2.appearancePreferences.language,
            .zhHans,
            "Cold-start makeLiveStore must synchronously hydrate .zhHans on Frame 0 from preferencesStore"
        )

        await liveStore2.loadPersistedV233Preferences()
        XCTAssertEqual(
            liveStore2.appearancePreferences.language,
            .zhHans,
            "Stale disk JSON must not revert synchronously persisted language preference"
        )

        // Switching back to English updates store & preferencesStore synchronously
        liveStore2.setAppLanguage(.english)
        XCTAssertEqual(liveStore2.appearancePreferences.language, .english)
        XCTAssertEqual(
            prefsStore.string(forKey: AntigravitySessionStore.appLanguageDefaultsKey),
            AppLanguage.english.rawValue
        )
    }

    // MARK: - TC-30: Mid-Turn Steer (NEXT_INVOCATION), Queued Promotion, Draft Safety & Resilient Prefs

    @MainActor
    func testTC30_MidTurnSteerQueuePromotionDraftPreservationAndPreferenceMigration() throws {
        // 1. Legacy appearance_prefs.json without `queuedMessageDeliveryStrategy` defaults safely to `.whenIdle`
        let legacyJSON = Data("""
        {
          "interfaceLayout": "Software Engineering",
          "theme": "Matte Obsidian",
          "fontSizePt": 14,
          "collapsedProjectIds": []
        }
        """.utf8)
        let decodedLegacy = try JSONDecoder().decode(AppAppearancePreferences.self, from: legacyJSON)
        XCTAssertEqual(decodedLegacy.queuedMessageDeliveryStrategy, .whenIdle)

        // 2. ResilientStringEnum decoding for unknown future delivery strategies
        let unknownEnumJSON = Data("\"MESSAGE_DELIVERY_STRATEGY_FUTURE_V9\"".utf8)
        let decodedUnknown = try JSONDecoder().decode(MessageDeliveryStrategy.self, from: unknownEnumJSON)
        XCTAssertEqual(decodedUnknown, .unspecified)
        XCTAssertEqual(MessageDeliveryStrategy.fromProtoInt(1), .nextInvocation)
        XCTAssertEqual(MessageDeliveryStrategy.fromProtoInt(2), .whenIdle)

        // 3. Direct OnePlatform binary encoding puts field 5 = 1 for NEXT_INVOCATION
        let protoPayload = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId: "projects/p/conversations/c-1",
            messageText: "Use Go 1.24",
            deliveryStrategy: MessageDeliveryStrategy.nextInvocation.protoInt,
            clientMessageId: "msg-ios-steer-1",
            includeConfigOverrides: true
        )
        let bytes = [UInt8](protoPayload)
        var hasField5NextInvocation = false
        for i in 0..<(bytes.count - 1) where bytes[i] == 0x28 && bytes[i + 1] == 0x01 {
            hasField5NextInvocation = true
            break
        }
        XCTAssertTrue(hasField5NextInvocation, "DirectOnePlatform request must encode deliveryStrategy=1 in field 5")

        // 4. Mid-turn Queue vs Steer in store & draft preservation on queued promotion / flush
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("AntigravitySteerTest-\(UUID().uuidString)", isDirectory: true)
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        let cid = "cas-live-steer"
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost.isOnline = true
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Steer test",
                projectSlug: "PocketAntigravity",
                workspaceUri: "file:///Users/dev/PocketAntigravity",
                branchName: "main",
                status: .inProgress,
                stepCount: 2,
                currentStepIndex: 2,
                totalSteps: 2,
                updatedAt: Date(),
                relativeTimeLabel: "now",
                statusSubtitle: "Running",
                isPinned: false,
                isArchived: false,
                isUnread: false,
                modelLabel: "Gemini 4 Neon",
                lastMessagePreview: "Running"
            )
        ]
        store.stepsByCascadeId[cid] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Start task"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .runCommand, status: .inProgress)
        ]
        store.activeCascadeId = cid
        XCTAssertTrue(store.isMidTurnStreamingForComposer)

        // Default is `.whenIdle`: normal send queues instead of dispatching immediately
        store.composerDraftText = "预期"
        store.sendCurrentDraft()
        XCTAssertEqual(store.queuedMessages.count, 1)
        XCTAssertEqual(store.queuedMessages[0].text, "预期")
        XCTAssertEqual(store.composerDraftText, "")

        // User starts typing a new draft, then taps Steer on queued item -> promotes to NEXT_INVOCATION without clobbering draft!
        let queuedId = store.queuedMessages[0].id
        store.composerDraftText = "草稿保留"
        store.steerOrSendQueuedMessage(id: queuedId)
        XCTAssertTrue(store.queuedMessages.isEmpty)
        XCTAssertEqual(store.composerDraftText, "草稿保留", "Steering a queued message must NEVER clobber active draft")
        let steeredStep = store.stepsByCascadeId[cid]?.last(where: { $0.userInput == "预期" })
        XCTAssertEqual(steeredStep?.deliveryStrategy, .nextInvocation)

        // Switching default preference to `.nextInvocation`: normal send while streaming directly Steers!
        store.appearancePreferences.queuedMessageDeliveryStrategy = .nextInvocation
        store.composerDraftText = "直接引导"
        store.sendCurrentDraft()
        XCTAssertTrue(store.queuedMessages.isEmpty)
        let directSteeredStep = store.stepsByCascadeId[cid]?.last(where: { $0.userInput == "直接引导" })
        XCTAssertEqual(directSteeredStep?.deliveryStrategy, .nextInvocation)

        // Optimistic steered step stays visible during mid-tool step sync before server catches up
        let mergedDuringTool = AntigravitySessionStore.mergeIncomingStepsPreservingCachedPrefix(
            existing: store.stepsByCascadeId[cid] ?? [],
            incoming: [
                CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "Start task"),
                CascadeStep(cascadeId: cid, stepIndex: 1, type: .runCommand, status: .inProgress)
            ]
        )
        XCTAssertTrue(
            mergedDuringTool.contains(where: { $0.userInput == "直接引导" && $0.deliveryStrategy == .nextInvocation }),
            "Optimistic mid-turn Steer bubble must not flicker/disappear before server materializes it"
        )
    }

    @MainActor
    func testLiveCustomizationsNeverSeedFakeDefaultCatalogAndParseGetAllPlugins() async {
        // 1. Fresh live store MUST start empty/idle with zero demo Firebase/Datadog/go-testing data
        let liveStore = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: "host-live-test",
                hostname: "Dev MacBook",
                channel: .cloudRelay,
                endpointURL: URL(string: "https://antigravity.google.com/r/host-live-test")!,
                isOnline: false
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            createInitialRPCClient: false
        )
        XCTAssertTrue(liveStore.customizations.isEmpty)
        XCTAssertEqual(liveStore.customizationsLoadPhase, .idle)
        XCTAssertEqual(liveStore.customizations.loadedTokensLabel, "")
        XCTAssertFalse(liveStore.customizations.plugins.contains(where: { $0.name == "Firebase" || $0.name == "Datadog" }))

        // 2. Unpaired live refresh reports `.disconnected` and stays empty
        liveStore.openGlobalCustomizations()
        XCTAssertEqual(liveStore.customizationsPresentationScope, .global)
        await liveStore.refreshCustomizations()
        XCTAssertEqual(liveStore.customizationsLoadPhase, .disconnected)
        XCTAssertTrue(liveStore.customizations.isEmpty)
        XCTAssertNotNil(liveStore.customizationsErrorMessage)

        // 3. Real `GetAllPlugins` parser handles built-in, global, disabled workspace plugins + strips empty fallback
        let realPayload: [String: JSONValue] = [
            "plugins": .array([
                .object([
                    "name": .string("github-tools"),
                    "displayName": .string("GitHub"),
                    "description": .string("PRs, Issues & Actions"),
                    "path": .string("/Users/dev/.gemini/config/plugins/github-tools"),
                    "disabled": .bool(false),
                    "isGlobal": .bool(true),
                    "skills": .array([
                        .object([
                            "name": .string("github:review-pr"),
                            "description": .string("Review pull requests"),
                            "content": .string("# Massive SKILL.md content")
                        ])
                    ]),
                    "mcpServers": .array([
                        .object(["name": .string("github"), "state": .string("connected")])
                    ])
                ]),
                .object([
                    "name": .string("antigravity-core"),
                    "displayName": .string("Antigravity Core"),
                    "path": .string("/Users/dev/.gemini/antigravity/builtin/plugins/antigravity-core"),
                    "disabled": .bool(false),
                    "isGlobal": .bool(true)
                ]),
                .object([
                    "name": .string("perf-audit"),
                    "displayName": .string("Perf Audit"),
                    "path": .string("/Users/dev/code/ledger-svc/.agents/plugins/perf-audit"),
                    "disabled": .bool(true),
                    "isGlobal": .bool(false),
                    "rules": .array([
                        .object(["absolutePath": .string("/Users/dev/code/ledger-svc/.agents/plugins/perf-audit/rules/AGENTS.md")])
                    ])
                ])
            ])
        ]
        let parsed = AntigravityRPCClient.parseGetAllPluginsResponse(realPayload, extraCustomAgents: ["Default", "demo-reviewer"])
        XCTAssertEqual(parsed.plugins.count, 3)
        XCTAssertFalse(parsed.supportsPluginToggle)
        XCTAssertEqual(parsed.loadedTokensLabel, "")
        XCTAssertEqual(parsed.plugins[0].name, "GitHub")
        XCTAssertEqual(parsed.plugins[0].scope, "Global")
        XCTAssertTrue(parsed.plugins[0].isEnabled)
        XCTAssertFalse(parsed.plugins[0].isBuiltIn)
        XCTAssertEqual(parsed.plugins[0].skillCount, 1)
        XCTAssertEqual(parsed.plugins[0].mcpServerCount, 1)
        XCTAssertTrue(parsed.plugins[1].isBuiltIn)
        XCTAssertEqual(parsed.plugins[1].scope, "Built-in")
        XCTAssertFalse(parsed.plugins[2].isEnabled)
        XCTAssertEqual(parsed.plugins[2].scope, "Workspace")
        XCTAssertEqual(parsed.skills.map(\.name), ["github:review-pr"])
        XCTAssertTrue(parsed.rules.isEmpty, "Disabled plugin rules must not be shown as active")
        XCTAssertEqual(parsed.customAgents, ["demo-reviewer"])

        // 4. Empty responses NEVER fall back to fake `defaultCatalog`
        XCTAssertTrue(AntigravityRPCClient.parseGetAllPluginsResponse([:]).isEmpty)
        XCTAssertTrue(AntigravityRPCClient.parseCustomizationsCatalogResponse([:]).isEmpty)
    }

    // MARK: - TC-31: Starter Account Model Catalog Sync, Disabled Paid Pro Models & Third-Party Store Links

    func testTC31_StarterAccountModelCatalogPreservesDisabledPaidModelsAndStoreLinks() async throws {
        let rawPayload: [String: JSONValue] = [
            "userStatus": .object([
                "userTier": .object([
                    "id": .string("g1-free-tier"),
                    "name": .string("Antigravity Starter"),
                    "upgradeSubscriptionUri": .string("https://one.google.com/about/google-ai-plans/")
                ]),
                "planStatus": .object([
                    "planInfo": .object([
                        "teamsTier": .string("TEAMS_TIER_FREE"),
                        "planName": .string("Antigravity Starter")
                    ])
                ]),
                "cascadeModelConfigData": .object([
                    "clientModelSorts": .array([
                        .object([
                            "groups": .array([
                                .object([
                                    "modelLabels": .array([
                                        .string("Gemini 4 Hydrogen High"),
                                        .string("Gemini 4 Hydrogen Medium"),
                                        .string("Gemini 4 Carbon"),
                                        .string("Gemini 4 Neon"),
                                        .string("Claude Opus 5.5"),
                                        .string("Claude Sonnet 5.5")
                                    ])
                                ])
                            ])
                        ])
                    ]),
                    "clientModelConfigs": .array([
                        .object([
                            "label": .string("Gemini 4 Carbon"),
                            "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M44")]),
                            "disabled": .bool(true),
                            "tagTitle": .string("Paid Pro")
                        ]),
                        .object([
                            "label": .string("Gemini 4 Neon"),
                            "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M41")]),
                            "allowedTiers": .array([.string("TEAMS_TIER_PRO"), .string("TEAMS_TIER_ULTRA")])
                        ]),
                        .object([
                            "label": .string("Claude Opus 5.5"),
                            "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M52")]),
                            "requiresUpgrade": .bool(true),
                            "tagTitle": .string("Paid Pro")
                        ]),
                        .object([
                            "label": .string("Claude Sonnet 5.5"),
                            "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M55")]),
                            "modelStatus": .string("MODEL_STATUS_DISABLED"),
                            "requiresPaidPlan": .bool(true)
                        ]),
                        .object([
                            "label": .string("Gemini 4 Hydrogen High"),
                            "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M49")]),
                            "tagTitle": .string("New"),
                            "isRecommended": .bool(true),
                            "quotaInfo": .object(["remainingFraction": .double(0.85)])
                        ]),
                        .object([
                            "label": .string("Gemini 4 Hydrogen Medium"),
                            "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M48")]),
                            "tagTitle": .string("New")
                        ]),
                        .object([
                            "label": .string("Internal Hidden"),
                            "modelOrAlias": .object(["model": .string("MODEL_INTERNAL")]),
                            "isInternal": .bool(true)
                        ])
                    ]),
                    "defaultOverrideModelConfig": .object([
                        "modelOrAlias": .object(["model": .string("MODEL_PLACEHOLDER_M41")])
                    ])
                ])
            ])
        ]

        let tierInfo = try XCTUnwrap(AntigravityRPCClient.parseUserAccountTierInfo(rawPayload))
        XCTAssertEqual(tierInfo.planDisplayName, "Antigravity Starter")
        XCTAssertTrue(tierInfo.isStarterOrFreeTier)
        XCTAssertFalse(tierInfo.isTierAllowed(["TEAMS_TIER_PRO"]))

        let slice = try XCTUnwrap(
            AntigravityRPCClient.parseClientModelConfigsResponse(rawPayload, accountTier: tierInfo)
        )
        XCTAssertEqual(
            slice.models.map(\.displayName),
            ["Gemini 4 Hydrogen", "Gemini 4 Carbon", "Gemini 4 Neon", "Claude Opus 5.5", "Claude Sonnet 5.5"]
        )

        let hydrogen = try XCTUnwrap(slice.models.first(where: { $0.displayName == "Gemini 4 Hydrogen" }))
        XCTAssertFalse(hydrogen.isDisabled)
        XCTAssertTrue(hydrogen.isNewBadge)
        XCTAssertEqual(hydrogen.supportedEfforts, [.medium, .high])
        XCTAssertEqual(hydrogen.resolvedModelId(for: .high), "MODEL_PLACEHOLDER_M49")

        let disabled = CascadeModelConfig.disabledModels(slice.models)
        XCTAssertEqual(disabled.map(\.displayName), ["Gemini 4 Carbon", "Gemini 4 Neon", "Claude Opus 5.5", "Claude Sonnet 5.5"])
        XCTAssertTrue(disabled.allSatisfy { $0.isDisabled && $0.requiresPaidPlan && $0.supportedEfforts.isEmpty && !$0.isNewBadge })
        XCTAssertEqual(disabled[0].resolvedDisabledBadge(language: .english), "Unavailable")
        XCTAssertEqual(disabled[0].resolvedDisabledBadge(language: .zhHans), "不可用")

        XCTAssertEqual(slice.validIds, Set(["MODEL_PLACEHOLDER_M49", "MODEL_PLACEHOLDER_M48"]))
        XCTAssertEqual(slice.defaultModelId, "MODEL_PLACEHOLDER_M49")
        XCTAssertEqual(slice.usageQuota?.planDisplayName, "Antigravity Starter")
        XCTAssertEqual(slice.usageQuota?.geminiFiveHourPercent, 85)

        // Official App Store & disclosure links
        XCTAssertTrue(OfficialGoogleSubscriptionLinks.iosGoogleAppStoreURLString.contains("id284815942"))
        let zhNotice = OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(language: .zhHans)
        let enNotice = OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(language: .english)
        XCTAssertTrue(zhNotice.contains("第三方"))
        XCTAssertFalse(zhNotice.contains("Google One"))
        XCTAssertTrue(enNotice.lowercased().contains("third-party"))
        XCTAssertFalse(enNotice.contains("Google One"))

        // LocalProjectionStore persists and clears live model catalog cleanly
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityModelCatalogStoreTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let catalogResult = AntigravityRPCClient.LiveModelCatalogResult(
            models: slice.models,
            defaultModelId: slice.defaultModelId,
            usageQuota: slice.usageQuota,
            isFromLiveServer: true,
            accountPlanDisplayName: tierInfo.planDisplayName,
            isStarterOrFreeTier: tierInfo.isStarterOrFreeTier,
            upgradeSubscriptionUri: tierInfo.upgradeSubscriptionUri
        )
        await projection.saveModelCatalog(catalogResult)
        let loaded = await projection.loadModelCatalog()
        XCTAssertEqual(loaded?.models.map(\.displayName), catalogResult.models.map(\.displayName))
        XCTAssertEqual(loaded?.accountPlanDisplayName, "Antigravity Starter")
        await projection.clearCachedProjections()
        let cleared = await projection.loadModelCatalog()
        XCTAssertNil(cleared)
    }

    @MainActor
    func testTC35_SidebarContextMenuPinProjectUnreadArchiveAndStopParity() async throws {
        // 1. Legacy AppAppearancePreferences without `pinnedProjectIds` decodes safely to empty set
        let legacyJSON = Data("""
        {
          "interfaceLayout": "Software Engineering",
          "theme": "Matte Obsidian",
          "fontSizePt": 14,
          "collapsedProjectIds": ["sample-svc"]
        }
        """.utf8)
        let decodedLegacy = try JSONDecoder().decode(AppAppearancePreferences.self, from: legacyJSON)
        XCTAssertEqual(decodedLegacy.collapsedProjectIds, ["sample-svc"])
        XCTAssertTrue(decodedLegacy.pinnedProjectIds.isEmpty)

        // 2. toggleProjectPinnedPersisted persists & reloads across fresh store launch
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityPinProjectTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let prefsStore = InMemoryPreferencesStore()
        let liveStore = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: prefsStore
        )
        XCTAssertFalse(liveStore.isProjectPinned("sample-svc"))
        liveStore.toggleProjectPinnedPersisted("sample-svc")
        XCTAssertTrue(liveStore.isProjectPinned("sample-svc"))
        XCTAssertFalse(liveStore.isPinnedSectionCollapsed, "Pinned section must default to expanded")
        liveStore.togglePinnedSectionCollapsedPersisted()
        XCTAssertTrue(liveStore.isPinnedSectionCollapsed)
        try await Task.sleep(nanoseconds: 120_000_000)

        let reloadedStore = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: prefsStore
        )
        await reloadedStore.loadPersistedV233Preferences()
        XCTAssertTrue(reloadedStore.isProjectPinned("sample-svc"))
        XCTAssertTrue(reloadedStore.isPinnedSectionCollapsed)
        reloadedStore.togglePinnedSectionCollapsedPersisted()
        XCTAssertFalse(reloadedStore.isPinnedSectionCollapsed)

        // 3. JSON decoder recognizes `annotations.markedAsUnread = true`
        let decodedUnread = try XCTUnwrap(
            AntigravityRPCClient.decodeTrajectorySummaryEntry(
                cascadeId: "33333333-4444-5555-6666-777777777777",
                value: .object([
                    "summary": .string("Unread Sync Task"),
                    "stepCount": .int(2),
                    "status": .string("CASCADE_RUN_STATUS_IDLE"),
                    "annotations": .object(["markedAsUnread": .bool(true)])
                ])
            )
        )
        XCTAssertTrue(decodedUnread.isUnread)

        // 4. Archive / Unarchive & Stop any non-active running conversation by ID
        let verifyStore = AntigravitySessionStore.makeESDDVerificationStore()
        verifyStore.setCascadeArchived("cas-upgrade-go", isArchived: true)
        XCTAssertTrue(verifyStore.summaries.first(where: { $0.cascadeId == "cas-upgrade-go" })?.isArchived == true)
        verifyStore.setCascadeArchived("cas-upgrade-go", isArchived: false)
        XCTAssertTrue(verifyStore.summaries.first(where: { $0.cascadeId == "cas-upgrade-go" })?.isArchived == false)

        verifyStore.activeCascadeId = "cas-rate-limiter"
        verifyStore.stopCascadeStreaming("cas-dark-mode-cloud")
        XCTAssertEqual(
            verifyStore.summaries.first(where: { $0.cascadeId == "cas-dark-mode-cloud" })?.status,
            .cancelled
        )
    }

    @MainActor
    func testTC36_LiveActivityOfflineHostExclusionDiskHydrationDemotionAndActiveSyncCadence() async throws {
        // 1. Disk shard hydration demotes persisted transient `.inProgress` / `.pending` statuses
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityLiveActivityHydration-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let staleHostShard = HostProjectionSnapshot(
            hostKey: "host:offline-mac-uuid",
            instanceId: "offline-mac-uuid",
            hostname: "Offline-Mac",
            isCloud: false,
            summaries: [
                CascadeSummary(
                    cascadeId: "cas-disk-running",
                    title: "Disk stale running",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/code/sample-svc",
                    status: .inProgress,
                    stepCount: 4,
                    originInstanceUuid: "offline-mac-uuid",
                    originHostName: "Offline-Mac"
                ),
                CascadeSummary(
                    cascadeId: "cas-disk-pending",
                    title: "Disk stale pending",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/code/sample-svc",
                    status: .pending,
                    stepCount: 1,
                    originInstanceUuid: "offline-mac-uuid",
                    originHostName: "Offline-Mac"
                ),
                CascadeSummary(
                    cascadeId: "cas-disk-done",
                    title: "Disk settled done",
                    projectSlug: "sample-svc",
                    workspaceUri: "file:///Users/dev/code/sample-svc",
                    status: .done,
                    stepCount: 7,
                    originInstanceUuid: "offline-mac-uuid",
                    originHostName: "Offline-Mac"
                )
            ]
        )
        await projection.saveHostProjection(staleHostShard)

        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        await store.hydratePersistedHostProjectionsIfNeeded(deferStepWarmup: true)
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == "cas-disk-running" })?.status, .unspecified)
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == "cas-disk-pending" })?.status, .unspecified)
        XCTAssertEqual(store.summaries.first(where: { $0.cascadeId == "cas-disk-done" })?.status, .done)

        // 2. Live reachability gating excludes offline local hosts and offline/reauth Cloud runs
        let onlineHost = RemoteHostInstance(
            instanceId: "online-mac-1",
            hostname: "Dev-MacBook",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/online-mac-1")!,
            isOnline: true
        )
        let offlineHost = RemoteHostInstance(
            instanceId: "offline-mac-2",
            hostname: "Sleeping-Mini",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/offline-mac-2")!,
            isOnline: false
        )
        store.hosts = [onlineHost, offlineHost]
        store.activeHost = onlineHost
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.isCloudOnline = false
        store.isCloudReauthRequired = false
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: onlineHost.instanceId, name: onlineHost.hostname, status: .connected),
            RelayInstanceInfo(uuid: offlineHost.instanceId, name: offlineHost.hostname, status: .disconnected)
        ]

        let offlinePhantom = CascadeSummary(
            cascadeId: "cas-offline-run",
            title: "Offline phantom run",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/code/sample-svc",
            status: .inProgress,
            stepCount: 5,
            originInstanceUuid: offlineHost.instanceId,
            originHostName: offlineHost.hostname
        )
        let offlineCloudRun = CascadeSummary(
            cascadeId: "v1/default/jetski/cloud-run",
            title: "Cloud run while offline",
            projectSlug: "cloud-repo",
            workspaceUri: "cloud://cloud-repo",
            status: .inProgress,
            stepCount: 2,
            isCloud: true,
            originHostName: "Antigravity"
        )
        let onlineRun = CascadeSummary(
            cascadeId: "cas-online-run",
            title: "Real online run",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/code/sample-svc",
            status: .inProgress,
            stepCount: 3,
            originInstanceUuid: onlineHost.instanceId,
            originHostName: onlineHost.hostname
        )

        store.summaries = [offlinePhantom, offlineCloudRun]
        XCTAssertFalse(store.isHostOnline(for: offlinePhantom))
        XCTAssertFalse(store.isHostOnline(for: offlineCloudRun))
        XCTAssertFalse(store.hasActiveLiveTasks, "Offline host and offline Cloud phantoms must never trigger Live Activity")

        // Watch projector also zeros runningCount on offline hosts
        let watchSnap = WatchCompanionProjector.project(from: store)
        XCTAssertEqual(watchSnap.devices.first(where: { $0.id == offlineHost.instanceId })?.runningCount, 0)
        XCTAssertEqual(watchSnap.devices.first(where: { $0.id == "cloud" })?.runningCount, 0)

        // Adding a real online run immediately flips hasActiveLiveTasks to true
        store.summaries = [onlineRun, offlinePhantom, offlineCloudRun]
        XCTAssertTrue(store.isHostOnline(for: onlineRun))
        XCTAssertTrue(store.hasActiveLiveTasks)

        // Cloud online + no reauth makes Cloud runs eligible; reauth required revokes eligibility
        store.summaries = [offlineCloudRun]
        store.isCloudOnline = true
        XCTAssertTrue(store.isHostOnline(for: offlineCloudRun))
        XCTAssertTrue(store.hasActiveLiveTasks)
        store.isCloudReauthRequired = true
        XCTAssertFalse(store.isHostOnline(for: offlineCloudRun))
        XCTAssertFalse(store.hasActiveLiveTasks)

        // 3. Active live sync cadence matches KMP policy (10s/20s Cloud Relay, 5s/10s Direct LAN)
        XCTAssertEqual(
            ConnectionPowerPolicy.activeLiveSyncInterval(channel: .cloudRelay, isLowPowerMode: false),
            10.0
        )
        XCTAssertEqual(
            ConnectionPowerPolicy.activeLiveSyncInterval(channel: .cloudRelay, isLowPowerMode: true),
            20.0
        )
        XCTAssertEqual(
            ConnectionPowerPolicy.activeLiveSyncInterval(channel: .directHost, isLowPowerMode: false),
            5.0
        )
        XCTAssertEqual(
            ConnectionPowerPolicy.activeLiveSyncInterval(channel: .directHost, isLowPowerMode: true),
            10.0
        )
    }

    // MARK: - Waiting Flag Decoder Parity & Multi-Transition Local Notification Delivery

    @MainActor
    func testSwiftSummaryWaitingFlagPrecedenceAndNotificationDelivery() {
        // 1. waitingForUser / requestedInteraction promotes CASCADE_RUN_STATUS_RUNNING -> .waiting
        let runningWaitingObj: [String: JSONValue] = [
            "cascadeId": .string("cas-swift-wait-1"),
            "summary": .string("Merge release branch"),
            "status": .string("CASCADE_RUN_STATUS_RUNNING"),
            "waitingForUser": .bool(true),
            "stepCount": .int(8),
            "requestedInteraction": .object([
                "runCommand": .object([
                    "proposedCommandLine": .string("git push origin release"),
                    "cwd": .string("/Users/dev/sample-svc")
                ])
            ])
        ]
        let decodedWaiting = AntigravityRPCClient.decodeTrajectorySummaryEntry(
            cascadeId: "cas-swift-wait-1",
            value: .object(runningWaitingObj)
        )
        XCTAssertEqual(decodedWaiting?.status, .waiting)
        XCTAssertEqual(decodedWaiting?.pendingInteractionTitle, "git push origin release")

        // Terminal ERROR must NOT be overridden back to .waiting by a stale waitingForUser flag
        let errorObj: [String: JSONValue] = [
            "cascadeId": .string("cas-swift-err-2"),
            "summary": .string("Failed build"),
            "status": .string("CORTEX_STEP_STATUS_ERROR"),
            "waitingForUser": .bool(true),
            "stepCount": .int(2)
        ]
        let decodedError = AntigravityRPCClient.decodeTrajectorySummaryEntry(
            cascadeId: "cas-swift-err-2",
            value: .object(errorObj)
        )
        XCTAssertEqual(decodedError?.status, .error)

        // 2. NotificationPolicy clears both bare and conversations/-prefixed Cloud identifiers
        let cloudDelivered: [NotificationPolicy.DeliveredNotificationMeta] = [
            .init(identifier: "n-cloud-1", threadIdentifier: "conversations/abc-12345678", userInfoCascadeId: "conversations/abc-12345678"),
            .init(identifier: "n-other", threadIdentifier: "conversations/xyz-99999999", userInfoCascadeId: "conversations/xyz-99999999")
        ]
        let cleared = NotificationPolicy.matchingIdentifiersToClear(
            forCascadeId: "abc-12345678",
            delivered: cloudDelivered
        )
        XCTAssertEqual(cleared, ["n-cloud-1"])

        // 3. Direct callback fires for every sibling transition in a batch & delivers in background for open chat
        let store = AntigravitySessionStore.makeLiveStore()
        var received: [LocalNotificationEvent] = []
        store.onLocalNotificationEvent = { event in
            received.append(event)
        }
        let sumA = CascadeSummary(
            cascadeId: "cas-batch-a",
            title: "Task A",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .inProgress,
            stepCount: 2
        )
        let sumB = CascadeSummary(
            cascadeId: "cas-batch-b",
            title: "Task B",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/sample-svc",
            status: .inProgress,
            stepCount: 3
        )
        store.summaries = [sumA, sumB]
        store.activeCascadeId = "cas-batch-a"
        store.activeRoute = .cascadeChat("cas-batch-a")
        store.isAppInForeground = true

        // In foreground, open chat A is suppressed while sibling chat B fires
        store.processSummaryNotificationTransitions([
            (previous: sumA, updated: CascadeSummary(
                cascadeId: sumA.cascadeId,
                title: sumA.title,
                projectSlug: sumA.projectSlug,
                workspaceUri: sumA.workspaceUri,
                status: .waiting,
                stepCount: 3,
                pendingInteractionTitle: "git push"
            )),
            (previous: sumB, updated: CascadeSummary(
                cascadeId: sumB.cascadeId,
                title: sumB.title,
                projectSlug: sumB.projectSlug,
                workspaceUri: sumB.workspaceUri,
                status: .waiting,
                stepCount: 4,
                pendingInteractionTitle: "gh pr merge 42"
            ))
        ])
        XCTAssertEqual(received.map(\.cascadeId), ["cas-batch-b"])
        XCTAssertEqual(received.first?.isApproval, true)
        XCTAssertEqual(received.first?.pendingActionPreview, "gh pr merge 42")

        // When backgrounded, open chat A MUST deliver its approval alert
        store.isAppInForeground = false
        store.processSummaryNotificationTransitions([
            (previous: sumA, updated: CascadeSummary(
                cascadeId: sumA.cascadeId,
                title: sumA.title,
                projectSlug: sumA.projectSlug,
                workspaceUri: sumA.workspaceUri,
                status: .waiting,
                stepCount: 3,
                pendingInteractionTitle: "git push"
            ))
        ])
        XCTAssertEqual(received.map(\.cascadeId), ["cas-batch-b", "cas-batch-a"])
        XCTAssertEqual(received.last?.isApproval, true)
    }

    @MainActor
    func testSendDuringHistoryLoadingPreservesDiskProjectionAndBackfillLoadingState() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityLoadingSendTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let cid = "server-conv-loading-send-ios"

        let historicalSteps: [CascadeStep] = [
            CascadeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, userInput: "First prompt"),
            CascadeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "First reply")),
            CascadeStep(cascadeId: cid, stepIndex: 2, type: .userInput, status: .done, userInput: "Second prompt"),
            CascadeStep(cascadeId: cid, stepIndex: 3, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Second reply"))
        ]
        await projection.saveProjectedSteps(historicalSteps, for: cid)

        let host = RemoteHostInstance(
            instanceId: "inst-loading-send-ios",
            hostname: "dev-mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:42100")!,
            isOnline: true
        )
        let summary = CascadeSummary(
            cascadeId: cid,
            title: "Existing long session",
            projectSlug: "sample-svc",
            workspaceUri: "file:///Users/dev/code/sample-svc",
            branchName: "main",
            status: .done,
            stepCount: 4,
            currentStepIndex: 4,
            totalSteps: 4,
            updatedAt: Date(),
            relativeTimeLabel: "now",
            statusSubtitle: "Idle · 4 steps",
            isCloud: false,
            originInstanceUuid: host.instanceId,
            originHostName: host.hostname
        )
        let store = AntigravitySessionStore.makeLiveStore(projectionStore: projection)
        store.hosts = [host]
        store.activeHost = host
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.summaries = [summary]
        store.activeCascadeId = cid
        store.activeRoute = .cascadeChat(cid)
        store.isLoadingSteps = true
        store.composerDraftText = "Follow-up sent while history is still loading"

        // Send before stepsByCascadeId[cid] has loaded from disk/server
        store.sendCurrentDraft()

        // Allow the background Task to enqueue outbox without overwriting historical disk steps
        try await Task.sleep(nanoseconds: 60_000_000)

        XCTAssertEqual(store.stepsByCascadeId[cid]?.map(\.stepIndex), [4])
        let persistedAfterSend = await projection.loadProjectedSteps(cascadeId: cid)
        XCTAssertEqual(
            persistedAfterSend.count,
            4,
            "Sending during loading must not overwrite disk-cached historical steps with only the optimistic step"
        )
        XCTAssertEqual(persistedAfterSend.map(\.stepIndex), [0, 1, 2, 3])
    }

    @MainActor
    func testSteerRepeatedPhraseSurvivesKmpLiveChatUpdatesAndBlocksPrematureRevert() async {
        let store = AntigravitySessionStore(
            activeHost: RemoteHostInstance(
                instanceId: "host-steer-test",
                hostname: "Dev MacBook",
                channel: .directHost,
                endpointURL: URL(string: "http://127.0.0.1:42424")!,
                isOnline: true
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        let cid = "cas-ios-steer-live-persist"
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Steer Persistence Test",
                projectSlug: "demo-repo",
                workspaceUri: "file:///Users/dev/demo-repo",
                branchName: "main",
                status: .inProgress,
                stepCount: 2,
                currentStepIndex: 2,
                totalSteps: 2,
                updatedAt: Date(),
                relativeTimeLabel: "now",
                statusSubtitle: "Running",
                isPinned: false,
                isArchived: false,
                isUnread: false,
                modelLabel: "Gemini 3.1 Pro",
                lastMessagePreview: "好的"
            )
        ]
        let existingStep0 = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .userInput,
            status: .done,
            createdAt: Date().addingTimeInterval(-30),
            userInput: "好的"
        )
        let runningTool = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .runCommand,
            status: .inProgress,
            createdAt: Date().addingTimeInterval(-5)
        )
        store.stepsByCascadeId[cid] = [existingStep0, runningTool]
        store.activeCascadeId = cid

        // 1. User sends a repeated short phrase ("好的") via mid-turn Steer
        store.composerDraftText = "好的"
        store.steerCurrentDraft()

        let afterSteer = store.stepsByCascadeId[cid] ?? []
        let optimisticSteer = afterSteer.last(where: { $0.type == .userInput })
        XCTAssertEqual(optimisticSteer?.userInput, "好的")
        XCTAssertEqual(optimisticSteer?.deliveryStrategy, .nextInvocation)
        XCTAssertFalse(
            store.isStepRevertible(optimisticSteer!, isCloudConversation: false),
            "Unconfirmed optimistic step must NOT show Undo before server commits it"
        )
        XCTAssertTrue(
            store.isStepRevertible(existingStep0, isCloudConversation: false),
            "Previously confirmed server step remains revertible"
        )

        // 2. KMP live stream emits an intermediate tool step past baseline (index 2):
        //    the optimistic repeated-phrase Steer MUST survive without vanishing!
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [
                    existingStep0,
                    CascadeStep(cascadeId: cid, stepIndex: 1, type: .runCommand, status: .done),
                    CascadeStep(cascadeId: cid, stepIndex: 2, type: .runCommand, status: .inProgress)
                ],
                totalLength: 3,
                runStatus: "CASCADE_RUN_STATUS_RUNNING",
                isSnapshotComplete: true
            )
        )
        let afterLiveTick: [CascadeStep] = store.stepsByCascadeId[cid] ?? []
        let okStepsDuringTool: [CascadeStep] = afterLiveTick.filter { step in
            step.type == .userInput && step.userInput == "好的"
        }
        XCTAssertEqual(okStepsDuringTool.count, 2, "Repeated short phrase Steer must survive applyKmpLiveChatUpdate")
        XCTAssertEqual(okStepsDuringTool[0].deliveryStrategy, MessageDeliveryStrategy.unspecified)
        XCTAssertEqual(okStepsDuringTool[1].deliveryStrategy, MessageDeliveryStrategy.nextInvocation)
        XCTAssertFalse(
            store.isStepRevertible(okStepsDuringTool[1], isCloudConversation: false),
            "Re-indexed optimistic Steer must remain non-revertible until server commits it"
        )

        // 3. Once the server materializes step 3 ("好的"), it deduplicates cleanly, preserves NEXT_INVOCATION,
        //    and becomes revertible.
        store.applyKmpLiveChatUpdate(
            KmpLiveChatUpdate(
                cascadeId: cid,
                steps: [
                    existingStep0,
                    CascadeStep(cascadeId: cid, stepIndex: 1, type: .runCommand, status: .done),
                    CascadeStep(cascadeId: cid, stepIndex: 2, type: .runCommand, status: .done),
                    CascadeStep(cascadeId: cid, stepIndex: 3, type: .userInput, status: .done, userInput: "好的")
                ],
                totalLength: 4,
                runStatus: "CASCADE_RUN_STATUS_IDLE",
                isSnapshotComplete: true
            )
        )
        let afterServerCommit: [CascadeStep] = store.stepsByCascadeId[cid] ?? []
        let committedOkSteps: [CascadeStep] = afterServerCommit.filter { step in
            step.type == .userInput && step.userInput == "好的"
        }
        XCTAssertEqual(committedOkSteps.count, 2)
        XCTAssertEqual(committedOkSteps[0].deliveryStrategy, MessageDeliveryStrategy.unspecified)
        XCTAssertEqual(committedOkSteps[1].deliveryStrategy, MessageDeliveryStrategy.nextInvocation)
        XCTAssertTrue(
            store.isStepRevertible(committedOkSteps[1], isCloudConversation: false),
            "Server-committed Steer step becomes revertible on Desktop"
        )
    }

    @MainActor
    func testPluginsRefreshSyncsWithConnectingStateRotatedHostFamilyAndRetryProbe() async throws {
        final class Recorder: @unchecked Sendable {
            private let lock = NSLock()
            private var _listInstancesCalls = 0
            private var _pluginTargetUuids: [String] = []
            func recordList() { lock.lock(); defer { lock.unlock() }; _listInstancesCalls += 1 }
            func recordPluginTarget(_ uuid: String) { lock.lock(); defer { lock.unlock() }; _pluginTargetUuids.append(uuid) }
            var listInstancesCalls: Int { lock.lock(); defer { lock.unlock() }; return _listInstancesCalls }
            var pluginTargetUuids: [String] { lock.lock(); defer { lock.unlock() }; return _pluginTargetUuids }
        }

        let oldUuid = "uuid-dark-ray-old"
        let rotatedUuid = "uuid-bright-sky-new"
        let recorder = Recorder()

        PluginSyncMockURLProtocol.storage.set { req in
            let urlStr = req.url?.absoluteString ?? ""
            let body = PluginSyncMockURLProtocol.readBody(req)
            if urlStr.contains("ApiService/ListInstances") {
                recorder.recordList()
                let json = """
                [[["\(oldUuid)",["mbp01a2b3c-dark-ray","2.36.0",true],2,[1740000000,0]],["\(rotatedUuid)",["mbp01a2b3c-bright-sky","2.36.0",true],1,[1740000010,0]]],5]
                """
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: nil,
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (resp, Data(json.utf8))
            }
            if urlStr.contains("ApiService/ProxyCommand") {
                let inner: String
                if body.contains("GetAllPlugins") {
                    if body.contains(rotatedUuid) { recorder.recordPluginTarget(rotatedUuid) }
                    if body.contains(oldUuid) { recorder.recordPluginTarget(oldUuid) }
                    inner = """
                    {"plugins":[{"name":"github-sync","displayName":"GitHub","description":"Repo tools","path":"/Users/dev/.antigravity/plugins/github-sync","isGlobal":true,"disabled":false}]}
                    """
                } else if body.contains("GetAllCustomAgentConfigs") {
                    inner = #"{"configs":[]}"#
                } else if body.contains("GetWorkspaceInfos") {
                    inner = #"{"workspaceInfos":[]}"#
                } else if body.contains("GetAllCascadeTrajectories") {
                    inner = #"{"trajectorySummaries":{}}"#
                } else {
                    inner = "{}"
                }
                let b64 = Data(inner.utf8).base64EncodedString()
                let wrapped = #"["\#(b64)",[["content-type","application/json"]]]"#
                let resp = HTTPURLResponse(
                    url: req.url!,
                    statusCode: 200,
                    httpVersion: nil,
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (resp, Data(wrapped.utf8))
            }
            let resp = HTTPURLResponse(
                url: req.url!,
                statusCode: 200,
                httpVersion: nil,
                headerFields: ["Content-Type": "application/x-protobuf"]
            )!
            return (resp, Data())
        }
        defer { PluginSyncMockURLProtocol.storage.set(nil) }

        let sessionConfig = URLSessionConfiguration.ephemeral
        sessionConfig.protocolClasses = [PluginSyncMockURLProtocol.self]
        let mockSession = URLSession(configuration: sessionConfig)

        let staleHost = RemoteHostInstance(
            instanceId: oldUuid,
            hostname: "mbp01a2b3c-dark-ray",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/\(oldUuid)")!,
            isOnline: false
        )
        let rpcClient = AntigravityRPCClient(
            host: staleHost,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            authUser: "0",
            resolvedInstanceUuid: oldUuid,
            relayApiKey: "AI" + "zaSyIOSPLUGINSYNC000000000000000000",
            urlSession: mockSession
        )

        let store = AntigravitySessionStore(
            activeHost: staleHost,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore(),
            createInitialRPCClient: false
        )
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.hosts = [staleHost]
        store.rpcClient = rpcClient
        store.selectedHostScope = .localHost(id: oldUuid, name: "mbp01a2b3c-dark-ray")
        store.availableRelayInstances = [
            RelayInstanceInfo(uuid: oldUuid, name: "mbp01a2b3c-dark-ray", version: "2.36.0", status: .disconnected)
        ]

        // 1. While handshaking/connecting, refreshCustomizations shows .loading (never premature .disconnected)
        store.isLiveBackendConnected = false
        store.isConnectingToBackend = true
        let connectingKey = store.customizationsConnectivityKey(for: .global)
        XCTAssertTrue(connectingKey.contains("connecting:"), "Unexpected connecting key: \(connectingKey)")
        await store.refreshCustomizations(scope: .global)
        XCTAssertEqual(store.customizationsLoadPhase, .loading)
        XCTAssertTrue(store.isRefreshingCustomizations)

        // 2. Once connecting finishes with stale offline cache, Retry (`probeIfOffline: true`) probes
        //    live ListInstances, resolves rotated same-host-family online host, and loads plugins!
        store.isConnectingToBackend = false
        store.connectionLifecyclePhase = .offlineBackoff(attempt: 0, nextRetrySeconds: 5)
        await store.refreshCustomizations(scope: .global, probeIfOffline: true)

        XCTAssertGreaterThan(recorder.listInstancesCalls, 0, "Retry must probe live ListInstances when cached host is offline")
        XCTAssertTrue(store.isLocalHostOnline(instanceId: oldUuid, hostname: "mbp01a2b3c-dark-ray"))
        XCTAssertEqual(store.customizationsLoadPhase, .loaded)
        XCTAssertEqual(store.customizations.plugins.map(\.name), ["GitHub"])
        XCTAssertEqual(recorder.pluginTargetUuids, [rotatedUuid])
        XCTAssertEqual(store.customizationsHostName, "mbp01a2b3c-bright-sky")

        let onlineKey = store.customizationsConnectivityKey(for: .global)
        XCTAssertEqual(onlineKey, "global|online:\(rotatedUuid)")
        XCTAssertNotEqual(connectingKey, onlineKey)
    }

    // MARK: - Artifact Preview File Types

    func testEmbedPreviewTextDecodeRejectsBinaryPayloads() {
        XCTAssertEqual(ResolvedEmbedResource.decodePreviewText(Data("héllo ✓".utf8)), "héllo ✓")
        XCTAssertEqual(ResolvedEmbedResource.decodePreviewText(Data()), "")
        // `.docx` / `.zip` local file header and invalid UTF-8 must never be shown as garbled text.
        let zipHeader = Data([0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00, 0x08, 0x00])
        XCTAssertNil(ResolvedEmbedResource.decodePreviewText(zipHeader))
        XCTAssertNil(ResolvedEmbedResource.decodePreviewText(Data([0xC3, 0x28])))
        let binaryDataURI = ResolvedEmbedResource.decodeDataURI("data:text/plain;base64,UEsDBBQABgAIAA==")
        XCTAssertNotNil(binaryDataURI)
        XCTAssertNil(binaryDataURI?.textContent)
    }

    func testEmbedDisplayPathIsWorkspaceRelativeAndNeverAbsolute() {
        let ws = "file:///Users/dev/demo-agent"
        func path(_ src: String, _ root: String? = "file:///Users/dev/demo-agent") -> String {
            ResolvedEmbedResource.displayPath(for: src, workspaceURI: root)
        }

        XCTAssertEqual(path("file:///Users/dev/demo-agent/docs/specs/report.docx"), "docs/specs/report.docx")
        XCTAssertEqual(path("/Users/dev/demo-agent/docs/specs/report.docx", "\(ws)/"), "docs/specs/report.docx")
        XCTAssertEqual(path("/Users/dev/demo-agent/widget.html?v=2#top"), "widget.html")
        XCTAssertEqual(path("file:///Users/dev/My%20Project/notes.md", "file:///Users/dev/My%20Project"), "notes.md")
        XCTAssertEqual(path("file:///Users/dev/My%20Project/notes.md", "/Users/dev/My Project"), "notes.md")
        XCTAssertEqual(path("file:///C:/Users/dev/sample-svc/src/main.py", "file:///C:/Users/dev/sample-svc"), "src/main.py")
        XCTAssertEqual(path("C:\\Users\\dev\\sample-svc\\README.md", "C:\\Users\\dev\\sample-svc"), "README.md")

        // Outside the workspace, unknown or cloud roots, and sibling folders fall back to `parent/file`.
        XCTAssertEqual(path("/Users/dev/demo-agent-2/a.txt"), "demo-agent-2/a.txt")
        XCTAssertEqual(path("/Users/dev/demo-agent/docs/report.docx", nil), "docs/report.docx")
        XCTAssertEqual(path("/Users/dev/demo-agent/docs/report.docx", "cloud://demo-repo"), "docs/report.docx")
        XCTAssertEqual(path("/Users/dev/demo-agent/"), "demo-agent")
        XCTAssertEqual(path("report.md", nil), "report.md")

        // Non-local sources keep the last segment, and data URIs show nothing.
        XCTAssertEqual(path("https://example.com/assets/chart.png?w=2"), "chart.png")
        XCTAssertEqual(path("sidecar://panel.png"), "panel.png")
        XCTAssertEqual(path("data:image/png;base64,AAAA"), "")
        XCTAssertEqual(path("  "), "")
    }

    func testEmbedFileTypeTableDrivesPreviewMimeAndLimits() {
        XCTAssertEqual(ResolvedEmbedResource.fileCategory(for: "file:///Users/dev/demo-agent/main.py"), .text)
        XCTAssertEqual(ResolvedEmbedResource.fileCategory(for: "/Users/dev/sample-svc/build.log?line=4#L4"), .text)
        XCTAssertEqual(ResolvedEmbedResource.fileCategory(for: "/Users/dev/voice-note.M4A"), .audio)
        XCTAssertEqual(ResolvedEmbedResource.fileCategory(for: "/Users/dev/flow.mmd"), .mermaid)
        XCTAssertNil(ResolvedEmbedResource.fileCategory(for: "data:text/plain;base64,aGk="))
        XCTAssertNil(ResolvedEmbedResource.fileCategory(for: "/Users/dev/Makefile"))
        XCTAssertTrue(ResolvedEmbedResource.isPreviewableArtifactPath("/Users/dev/sample-svc/config.yaml"))
        XCTAssertTrue(ResolvedEmbedResource.isPreviewableArtifactPath("/Users/dev/voice-note.mp3"))
        // Secret-bearing files must never become previewable.
        for secret in ["/Users/dev/.env", "/Users/dev/server.key", "/Users/dev/cert.pem", "/Users/dev/id.p12"] {
            XCTAssertFalse(ResolvedEmbedResource.isPreviewableArtifactPath(secret), secret)
        }
        XCTAssertEqual(ResolvedEmbedResource.inferredMimeType(for: "/Users/dev/report.csv"), "text/csv")
        XCTAssertEqual(ResolvedEmbedResource.inferredMimeType(for: "/Users/dev/voice-note.mp3"), "audio/mpeg")
        XCTAssertEqual(ResolvedEmbedResource.inferredMimeType(for: "/Users/dev/unknown.bin"), "text/plain")
        XCTAssertEqual(ResolvedEmbedResource.maxPreviewBytes(for: "/Users/dev/voice-note.mp3"), 16 * 1024 * 1024)
        XCTAssertEqual(ResolvedEmbedResource.maxPreviewBytes(for: "/Users/dev/main.py"), 2 * 1024 * 1024)
        // UTF-8 trailing boundary trimming on truncated 2 MB chunks
        XCTAssertEqual(ResolvedEmbedResource.trimIncompleteTrailingUTF8Count(Data("hello".utf8)), 0)
        XCTAssertEqual(ResolvedEmbedResource.trimIncompleteTrailingUTF8Count(Data("你好世界".utf8)), 0)
        let cjkData = Data("你好".utf8) // 6 bytes (3 + 3)
        XCTAssertEqual(ResolvedEmbedResource.trimIncompleteTrailingUTF8Count(cjkData.prefix(4)), 1)
        XCTAssertEqual(ResolvedEmbedResource.trimIncompleteTrailingUTF8Count(cjkData.prefix(5)), 2)
        let emojiData = Data("A🚀".utf8) // 1 + 4 bytes
        XCTAssertEqual(ResolvedEmbedResource.trimIncompleteTrailingUTF8Count(emojiData.prefix(4)), 3)
        let audio = ResolvedEmbedResource(uri: "file:///Users/dev/voice-note.wav", mimeType: "text/plain", source: .remoteHost)
        XCTAssertTrue(audio.isAudio)
        XCTAssertFalse(audio.isVideo)
        let icon = ResolvedEmbedResource(uri: "/Users/dev/favicon.ico", mimeType: "text/plain", source: .remoteHost)
        XCTAssertTrue(icon.isImage)
        let diagram = ResolvedEmbedResource(uri: "file:///Users/dev/flow.mermaid", mimeType: "text/plain", source: .remoteHost)
        XCTAssertTrue(diagram.isMermaid)
        XCTAssertFalse(icon.isMermaid)
        for doc in ["report.docx", "budget.xlsx", "deck.pptx", "notes.rtf", "plan.pages", "sheet.numbers"] {
            XCTAssertEqual(ResolvedEmbedResource.fileCategory(for: "/Users/dev/\(doc)"), .document, doc)
            XCTAssertEqual(ResolvedEmbedResource.maxPreviewBytes(for: "/Users/dev/\(doc)"), 16 * 1024 * 1024, doc)
        }
        XCTAssertEqual(
            ResolvedEmbedResource.inferredMimeType(for: "file:///Users/dev/report.docx"),
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
        let doc = ResolvedEmbedResource(uri: "/Users/dev/report.docx", mimeType: "application/msword", source: .remoteHost)
        XCTAssertTrue(doc.isDocument)
        XCTAssertFalse(doc.isImage)

        XCTAssertEqual(MarkdownEmbedKind.detect(from: "file:///Users/dev/voice-note.mp3"), .audio)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "data:audio/mpeg;base64,AAAA"), .audio)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "data:image/svg+xml;base64,AAAA"), .image)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "/Users/dev/widget.html?v=2#top"), .htmlWidget)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "file:///Users/dev/walkthrough.md"), .markdown)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "file:///Users/dev/demo-agent/main.py"), .generic)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "https://example.com/demo-agent/main.py"), .webURL)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "https://example.com"), .webURL)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "sidecar://panel.png"), .sidecar)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "file:///Users/dev/report.docx"), .document)
        XCTAssertEqual(MarkdownEmbedKind.detect(from: "https://example.com/report.docx"), .webURL)
    }

    func testDesktopOnlyLinkKindDetectionForSwarmAndSidecarPanels() {
        XCTAssertEqual(
            MarkdownDesktopOnlyLinkKind.detect(destination: "sidecar://swarm/?auto_open=false", label: "Open the Swarm UI"),
            .swarmUI
        )
        XCTAssertEqual(
            MarkdownDesktopOnlyLinkKind.detect(destination: "sidecar://native-swarm/?auto_open=false"),
            .swarmUI
        )
        XCTAssertEqual(
            MarkdownDesktopOnlyLinkKind.detect(destination: "?auto_open=false", label: "Open the Swarm UI"),
            .swarmUI
        )
        XCTAssertEqual(
            MarkdownDesktopOnlyLinkKind.detect(destination: "/?auto_open=false", label: "Open the Swarm UI"),
            .swarmUI
        )
        XCTAssertEqual(
            MarkdownDesktopOnlyLinkKind.detect(destination: "swarm://board/active"),
            .swarmUI
        )
        XCTAssertEqual(
            MarkdownDesktopOnlyLinkKind.detect(destination: "antigravity://swarm/?auto_open=false"),
            .swarmUI
        )
        XCTAssertEqual(
            MarkdownDesktopOnlyLinkKind.detect(destination: "sidecar://design-inspector/host.html?view=auxpane", label: "Design Inspector"),
            .desktopPanel
        )
        XCTAssertEqual(
            MarkdownDesktopOnlyLinkKind.detect(destination: "vscode://file/Users/dev/app/Main.swift", label: "Open in VS Code"),
            .desktopPanel
        )
        XCTAssertEqual(MarkdownDesktopOnlyLinkKind.fromQueryToken("swarm_ui"), .swarmUI)
        XCTAssertEqual(MarkdownDesktopOnlyLinkKind.fromQueryToken("desktop_panel"), .desktopPanel)

        // Standard web, mail, mobile deep links, and local files must never be classified as desktop-only.
        XCTAssertNil(MarkdownDesktopOnlyLinkKind.detect(destination: "https://docs.example.com/swarm?auto_open=false", label: "Swarm Docs"))
        XCTAssertNil(MarkdownDesktopOnlyLinkKind.detect(destination: "http://example.com/swarm"))
        XCTAssertNil(MarkdownDesktopOnlyLinkKind.detect(destination: "file:///Users/dev/swarm/notes.md", label: "notes.md"))
        XCTAssertNil(MarkdownDesktopOnlyLinkKind.detect(destination: "/Users/dev/swarm/notes.md", label: "notes.md"))
        XCTAssertNil(MarkdownDesktopOnlyLinkKind.detect(destination: "pocketion://verify/chat", label: "Open Chat"))
        XCTAssertNil(MarkdownDesktopOnlyLinkKind.detect(destination: "mailto:dev@example.com"))
        XCTAssertNil(MarkdownDesktopOnlyLinkKind.detect(destination: "#overview"))

        XCTAssertTrue(MarkdownDesktopOnlyLinkKind.swarmUI.alertTitle(language: .english).contains("Desktop"))
        XCTAssertTrue(MarkdownDesktopOnlyLinkKind.swarmUI.alertTitle(language: .zhHans).contains("电脑端"))
        XCTAssertTrue(MarkdownDesktopOnlyLinkKind.swarmUI.alertMessage(language: .zhHans).contains("电脑端"))
    }

    // MARK: - Persistent Composer Drafts (Home + Per-Conversation Across Restarts)

    @MainActor
    func testComposerDraftsPersistAcrossColdRestartAndConversationSwitches() async {
        func makeProjectionDir(_ label: String) -> URL {
            FileManager.default.temporaryDirectory.appendingPathComponent("\(label)-\(UUID().uuidString)")
        }

        let sharedPrefs = InMemoryPreferencesStore()
        let store1 = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: makeProjectionDir("drafts-persist-1")),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: sharedPrefs
        )
        store1.hasPairedBackend = true
        store1.isLiveBackendConnected = false

        // 1. Save Home draft and per-conversation drafts independently
        store1.homeDraftText = "Investigate checkout latency "
        store1.selectCascade("cas-alpha")
        store1.composerDraftText = "Add retry backoff for alpha"
        store1.selectCascade("v1/6b2f9e0a-1234-5678")
        XCTAssertEqual(store1.composerDraftText, "", "Switching to another conversation must not bleed prior draft")
        store1.composerDraftText = "Audit cloud run"
        store1.selectCascade("cas-alpha")
        XCTAssertEqual(store1.composerDraftText, "Add retry backoff for alpha")

        // 2. Cold restart with a fresh live store sharing preferencesStore restores Home & per-conversation drafts
        let store2 = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: makeProjectionDir("drafts-persist-2")),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: sharedPrefs
        )
        XCTAssertEqual(store2.homeDraftText, "Investigate checkout latency ")
        store2.selectCascade("cas-alpha")
        XCTAssertEqual(store2.composerDraftText, "Add retry backoff for alpha")
        // Bare UUID resolves saved `v1/<uuid>` Cloud draft
        store2.selectCascade("6b2f9e0a-1234-5678")
        XCTAssertEqual(store2.composerDraftText, "Audit cloud run")

        // 3. Reconnect / handshake on cold start must NOT wipe persisted drafts
        let liveHost = RemoteHostInstance(
            instanceId: "host-draft-test",
            hostname: "Dev MacBook",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:8787")!,
            isOnline: true
        )
        store2.hasPairedBackend = true
        store2.selectCascade("cas-alpha")
        let summaryAlpha = CascadeSummary(
            cascadeId: "cas-alpha",
            title: "Alpha",
            projectSlug: "demo-svc",
            workspaceUri: "file:///Users/dev/demo-svc",
            status: .done,
            stepCount: 1,
            statusSubtitle: "Done"
        )
        let summaryCloud = CascadeSummary(
            cascadeId: "v1/6b2f9e0a-1234-5678",
            title: "Cloud Run",
            projectSlug: "demo-svc",
            workspaceUri: "cloud://demo-svc",
            status: .done,
            stepCount: 1,
            statusSubtitle: "Done",
            isCloud: true
        )
        store2.summaries = [summaryAlpha, summaryCloud]
        let handshake = BackendHandshakeResult(
            latencyMs: 12,
            workspaces: [],
            summaries: [summaryAlpha, summaryCloud]
        )
        store2.applyVerifiedLiveConnection(
            host: liveHost,
            client: AntigravityRPCClient(host: liveHost, csrfToken: "csrf-test"),
            handshake: handshake
        )
        XCTAssertEqual(store2.homeDraftText, "Investigate checkout latency ")
        XCTAssertEqual(store2.composerDraftText, "Add retry backoff for alpha")

        // 4. Sending clears only that conversation's persisted draft
        store2.sendCurrentDraft()
        XCTAssertEqual(store2.composerDraftText, "")
        XCTAssertEqual(store2.savedDraft(forCascadeId: "cas-alpha"), "")
        XCTAssertEqual(store2.savedDraft(forCascadeId: "6b2f9e0a-1234-5678"), "Audit cloud run")

        // 5. Optimistic ID migration carries saved draft to canonical server ID
        store2.selectCascade("cas-11223344")
        store2.composerDraftText = "Carry me to canonical id"
        store2.migrateDraft(from: "cas-11223344", to: "srv-canonical-99")
        store2.activeCascadeId = "srv-canonical-99"
        XCTAssertEqual(store2.activeCascadeId, "srv-canonical-99")
        XCTAssertEqual(store2.composerDraftText, "Carry me to canonical id")
        XCTAssertEqual(store2.savedDraft(forCascadeId: "srv-canonical-99"), "Carry me to canonical id")

        // 6. Deleting a conversation removes its persisted draft
        store2.deleteCascade("v1/6b2f9e0a-1234-5678")
        XCTAssertEqual(store2.savedDraft(forCascadeId: "6b2f9e0a-1234-5678"), "")

        // 7. Entering Demo Mode never overwrites persisted user drafts
        store2.enterInteractiveDemoMode()
        store2.homeDraftText = "Demo draft"
        store2.composerDraftText = "Demo chat draft"

        let store3 = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: makeProjectionDir("drafts-persist-3")),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: sharedPrefs
        )
        XCTAssertEqual(store3.homeDraftText, "Investigate checkout latency ")
        store3.selectCascade("srv-canonical-99")
        XCTAssertEqual(store3.composerDraftText, "Carry me to canonical id")

        // 8. LRU cap bounds conversation drafts to 50 without evicting Home draft
        for i in 1...60 {
            store3.selectCascade("cas-lru-\(i)")
            store3.composerDraftText = "Draft #\(i)"
        }
        XCTAssertEqual(store3.draftsByCascadeId.count, AntigravitySessionStore.maxPersistedDraftConversations)
        XCTAssertEqual(store3.savedDraft(forCascadeId: "cas-lru-1"), "")
        XCTAssertEqual(store3.savedDraft(forCascadeId: "cas-lru-60"), "Draft #60")
        XCTAssertEqual(store3.homeDraftText, "Investigate checkout latency ")

        // 9. Disconnect / sign-out clears all persisted drafts
        await store3.disconnectBackendAndClearKeychain()
        XCTAssertEqual(store3.homeDraftText, "")
        XCTAssertEqual(store3.composerDraftText, "")
        XCTAssertTrue(store3.draftsByCascadeId.isEmpty)
        XCTAssertNil(sharedPrefs.string(forKey: AntigravitySessionStore.composerDraftsDefaultsKey))

        // 10. Corrupt JSON degrades safely to empty
        sharedPrefs.set("{invalid-json", forKey: AntigravitySessionStore.composerDraftsDefaultsKey)
        let store4 = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: makeProjectionDir("drafts-persist-4")),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: sharedPrefs
        )
        XCTAssertEqual(store4.homeDraftText, "")
        XCTAssertTrue(store4.draftsByCascadeId.isEmpty)
    }

    func testUserMediaProtoField569JsonImagesAndStrictOneToOneSyncAndDiskCompaction() async throws {
        // 1. JSON decoding: userInput.media (displayName + sourceUri + omitted mime) + userInput.images
        let jsonStepVal: JSONValue = .object([
            "stepIndex": .int(0),
            "type": .string("CORTEX_STEP_TYPE_USER_INPUT"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "userInput": .object([
                "userResponse": .string("Inspect shots"),
                "media": .array([
                    .object([
                        "inlineData": .string("iVBORw0KGgo="),
                        "displayName": .string("photo-1.png"),
                        "sourceUri": .string("file:///Users/dev/.gemini/brain/cas-media/.user_uploaded/photo-1.png"),
                    ]),
                ]),
                "images": .array([
                    .object([
                        "base64Data": .string("R0lGODlh"),
                        "caption": .string("photo-2.gif"),
                    ]),
                ]),
            ]),
        ])
        let decodedJson = try XCTUnwrap(
            AntigravityRPCClient.decodeJSONStep(jsonStepVal, cascadeId: "cas-media", fallbackIndex: 0)
        )
        XCTAssertEqual(decodedJson.attachedMedia.count, 2)
        XCTAssertEqual(decodedJson.attachedMedia[0].label, "photo-1.png")
        XCTAssertEqual(decodedJson.attachedMedia[0].mimeType, "image/png")
        XCTAssertEqual(decodedJson.attachedMedia[0].uri, "file:///Users/dev/.gemini/brain/cas-media/.user_uploaded/photo-1.png")
        XCTAssertEqual(decodedJson.attachedMedia[1].label, "photo-2.gif")
        XCTAssertEqual(decodedJson.attachedMedia[1].mimeType, "image/gif")
        XCTAssertEqual(decodedJson.attachedMedia[1].inlineBase64Data, "R0lGODlh")

        // 2. Protobuf decoding: field 5 ImageData (no mime + >32 ext), field 6 Media (>40 ext + URI mime), field 9 Media (PNG magic bytes)
        func pbVarint(_ value: UInt64) -> Data {
            var v = value
            var out = Data()
            repeat {
                var byte = UInt8(v & 0x7F)
                v >>= 7
                if v != 0 { byte |= 0x80 }
                out.append(byte)
            } while v != 0
            return out
        }
        func pbTag(_ field: UInt64, _ wire: UInt64) -> Data { pbVarint((field << 3) | wire) }
        func pbLd(_ field: UInt64, _ payload: Data) -> Data { pbTag(field, 2) + pbVarint(UInt64(payload.count)) + payload }
        func pbStr(_ field: UInt64, _ text: String) -> Data { pbLd(field, Data(text.utf8)) }

        let pngBytes = Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A])
        let imageField5 = pbStr(1, "iVBORw0KGgo=") + pbStr(3, "photo-1.png") + pbTag(45, 0) + pbVarint(1)
        let mediaField6 = pbStr(5, "file:///Users/dev/.gemini/brain/cas-proto/.user_uploaded/photo-2.png")
            + pbStr(9, "photo-2.png")
            + pbTag(55, 0) + pbVarint(1)
        let mediaField9 = pbLd(2, pngBytes) + pbStr(4, "photo-3.png")
        let uiMsg = pbStr(2, "Inspect proto shots")
            + pbLd(5, imageField5)
            + pbLd(6, mediaField6)
            + pbLd(9, mediaField9)
        let stepMsg = pbTag(1, 0) + pbVarint(14) + pbTag(4, 0) + pbVarint(3) + pbLd(19, uiMsg)
        let decodedProto = ProtobufStepCodec.decodeStepsResponse(pbLd(1, stepMsg), cascadeId: "cas-proto")
        XCTAssertEqual(decodedProto.count, 1)
        XCTAssertEqual(decodedProto[0].attachedMedia.map(\.label), ["photo-1.png", "photo-2.png", "photo-3.png"])
        XCTAssertEqual(decodedProto[0].attachedMedia.map(\.mimeType), ["image/png", "image/png", "image/png"])
        XCTAssertEqual(decodedProto[0].attachedMedia[2].inlineBase64Data, "iVBORw0KGgo=")

        // 3. Strict 1-to-1 sync preservation across shifted index + partial remote media without bleeding onto duplicate-text Turn 2
        let localTurn1 = CascadeStep(
            cascadeId: "cas-sync",
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Check again",
            attachedMentions: ["photo-1.jpg", "photo-2.jpg"],
            attachedMedia: [
                StepMediaAttachment(id: "p1", label: "photo-1.jpg", mimeType: "image/jpeg", inlineBase64Data: "AAA="),
                StepMediaAttachment(id: "p2", label: "photo-2.jpg", mimeType: "image/jpeg", inlineBase64Data: "BBB="),
            ]
        )
        let localTurn2 = CascadeStep(
            cascadeId: "cas-sync",
            stepIndex: 2,
            type: .userInput,
            status: .done,
            userInput: "Check again"
        )
        let remoteShifted = [
            CascadeStep(cascadeId: "cas-sync", stepIndex: 0, type: .checkpoint, status: .done),
            CascadeStep(
                cascadeId: "cas-sync",
                stepIndex: 1,
                type: .userInput,
                status: .done,
                userInput: "Check again",
                attachedMedia: [
                    StepMediaAttachment(id: "srv-1", label: "image-1", mimeType: "image/jpeg", uri: "file:///Users/dev/media_1.jpg"),
                ]
            ),
            CascadeStep(
                cascadeId: "cas-sync",
                stepIndex: 3,
                type: .userInput,
                status: .done,
                userInput: "Check again"
            ),
        ]
        let preserved = StepMediaAttachment.preserveLocalMediaAcrossSync(
            previous: [localTurn1, localTurn2],
            incoming: remoteShifted
        )
        XCTAssertEqual(preserved[1].attachedMedia.map(\.label), ["photo-1.jpg", "photo-2.jpg"])
        XCTAssertEqual(preserved[1].attachedMedia[0].uri, "file:///Users/dev/media_1.jpg")
        XCTAssertEqual(preserved[1].attachedMedia.map(\.inlineBase64Data), ["AAA=", "BBB="])
        XCTAssertTrue(preserved[2].attachedMedia.isEmpty, "Turn 2 with identical text must not inherit Turn 1's photos")

        // 4. LocalProjectionStore disk compaction keeps in-memory inline payload while compacting oversized remote-backed media on disk
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ag-media-compact-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let store1 = LocalProjectionStore(storageDirectory: dir)
        let hugeInline = String(repeating: "A", count: 150_000)
        let stepToPersist = CascadeStep(
            cascadeId: "cas-disk",
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Disk test",
            attachedMedia: [
                StepMediaAttachment(
                    id: "m1",
                    label: "photo-1.jpg",
                    mimeType: "image/jpeg",
                    inlineBase64Data: hugeInline,
                    thumbnailBase64Data: "thumb1=",
                    uri: "file:///Users/dev/photo-1.jpg"
                ),
                StepMediaAttachment(
                    id: "m2",
                    label: "photo-2.jpg",
                    mimeType: "image/jpeg",
                    inlineBase64Data: "R0lGODlh",
                    thumbnailBase64Data: nil,
                    uri: nil
                ),
            ]
        )
        await store1.saveProjectedSteps([stepToPersist], for: "cas-disk")
        let inMemLoaded = await store1.loadProjectedSteps(cascadeId: "cas-disk")
        XCTAssertEqual(inMemLoaded.first?.attachedMedia[0].inlineBase64Data?.count, 150_000)

        let coldStore = LocalProjectionStore(storageDirectory: dir)
        let loadedFromDisk = await coldStore.loadProjectedSteps(cascadeId: "cas-disk")
        XCTAssertNil(loadedFromDisk.first?.attachedMedia[0].inlineBase64Data)
        XCTAssertEqual(loadedFromDisk.first?.attachedMedia[0].thumbnailBase64Data, "thumb1=")
        XCTAssertEqual(loadedFromDisk.first?.attachedMedia[1].inlineBase64Data, "R0lGODlh")
    }

    @MainActor
    func testContextualNotificationPermissionCallbackFiresOnTaskDispatchNotLaunchOrSlashClientAction() {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AntigravityV233ContextualNotif-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        var dispatchCount = 0
        store.onUserTaskDispatched = {
            dispatchCount += 1
        }

        // 1. Pairing alone (cold launch / restore) must NOT trigger contextual notification prompt.
        store.hasPairedBackend = true
        XCTAssertEqual(dispatchCount, 0)

        // 2. Local-only client slash actions (e.g. /model) must NOT trigger notification prompt.
        store.composerDraftText = "/model"
        XCTAssertTrue(store.sendCurrentDraft())
        XCTAssertEqual(dispatchCount, 0)

        // 3. Sending a real user prompt in a paired session MUST trigger contextual notification prompt.
        store.activeCascadeId = "cas-contextual-notif"
        store.composerDraftText = "Run the unit test suite"
        XCTAssertTrue(store.sendCurrentDraft())
        XCTAssertEqual(dispatchCount, 1)

        // 4. Enqueueing a follow-up prompt also emits task dispatch.
        store.enqueueFollowUpMessage("Then summarize failures")
        XCTAssertEqual(dispatchCount, 2)

        // 5. Verification mode suppresses contextual notification prompts.
        store.isVerificationMode = true
        store.enqueueFollowUpMessage("Should be suppressed in verify mode")
        XCTAssertEqual(dispatchCount, 2)
    }

    // MARK: - Waiting Summary Decoding, Preload Hydration & Approval Display Formatting

    @MainActor
    func testWaitingStepsSummaryDecodingAndPreloadHydrationProtection() {
        // 1. JSON summary decoder recognizes proto field 8 (`waitingSteps`) & `needsInput` even when primary runStatus is IDLE
        let waitingStepsPayload: JSONValue = .object([
            "cascadeId": .string("cas-sidecar-wait"),
            "summary": .string("Daily water reminder"),
            "status": .string("CASCADE_RUN_STATUS_IDLE"),
            "stepCount": .int(6),
            "waitingSteps": .array([
                .object([
                    "stepIndex": .int(5),
                    "requestedInteraction": .object([
                        "permission": .object([
                            "action": .string("write_file"),
                            "target": .string("/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json")
                        ])
                    ])
                ])
            ])
        ])
        let decoded = AntigravityRPCClient.decodeTrajectorySummaryEntry(
            cascadeId: "cas-sidecar-wait",
            value: waitingStepsPayload
        )
        XCTAssertEqual(decoded?.status, .waiting)
        XCTAssertEqual(
            decoded?.pendingInteractionTitle,
            "write_file(/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json)"
        )

        // 2. ApprovalDisplayFormatter formats Antigravity-Browser-aligned question titles and clean `~/` paths
        XCTAssertEqual(
            ApprovalDisplayFormatter.abbreviateHomePath("/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json"),
            "~/.gemini/config/sidecars/daily-reminder/sidecar.json"
        )
        XCTAssertEqual(
            ApprovalDisplayFormatter.permissionQuestionTitle(
                action: "write_file",
                fallbackDescription: "Writing sidecar.json",
                language: .english
            ),
            "Allow write access to this path?"
        )
        XCTAssertEqual(
            ApprovalDisplayFormatter.formattedPermissionTarget(
                action: "write_file",
                target: "/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json"
            ),
            "~/.gemini/config/sidecars/daily-reminder/sidecar.json"
        )

        // 3. Background step hydration promotes `.waiting` on summary and protects it from stale IDLE Jetbox events
        let store = AntigravitySessionStore.makeLiveStore()
        let baseDate = Date(timeIntervalSince1970: 1_700_000_000)
        let idleSummary = CascadeSummary(
            cascadeId: "cas-preload-wait",
            title: "Daily water reminder",
            projectSlug: "Recents",
            workspaceUri: "",
            status: .unspecified,
            stepCount: 4,
            updatedAt: baseDate,
            isUnread: false,
            hasResolvedTitle: true
        )
        store.summaries = [idleSummary]
        let steps = [
            CascadeStep(
                cascadeId: "cas-preload-wait",
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "/automation remind me at 9pm"
            ),
            CascadeStep(
                cascadeId: "cas-preload-wait",
                stepIndex: 1,
                type: .generic,
                status: .waiting,
                requestedInteraction: RequestedInteraction(
                    kind: .permission,
                    permission: PermissionInteractionSpec(
                        action: "write_file",
                        target: "/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json",
                        actionDescription: "Writing sidecar.json"
                    )
                )
            )
        ]
        store.applyHydratedMetadataIfNeeded(cascadeId: "cas-preload-wait", steps: steps, persist: false)
        XCTAssertEqual(store.summaries.first?.status, .waiting)
        XCTAssertEqual(store.summaries.first?.pendingInteractionTitle, "Writing sidecar.json")
        XCTAssertTrue(store.summaries.first?.isUnread == true)

        // Stale IDLE push at same stepCount & timestamp must preserve `.waiting`
        let staleJetboxEvent: [String: JSONValue] = [
            "updates": .object([
                "cas-preload-wait": .object([
                    "summary": .string("Daily water reminder"),
                    "status": .string("CASCADE_RUN_STATUS_IDLE"),
                    "stepCount": .int(4),
                    "lastModifiedTime": .string(ISO8601DateFormatter().string(from: baseDate))
                ])
            ])
        ]
        store.applyJetboxSummaryEvent(staleJetboxEvent)
        XCTAssertEqual(store.summaries.first?.status, .waiting)

        // Advancing stepCount clears `.waiting` cleanly
        let advancedEvent: [String: JSONValue] = [
            "updates": .object([
                "cas-preload-wait": .object([
                    "summary": .string("Daily water reminder"),
                    "status": .string("CASCADE_RUN_STATUS_DONE"),
                    "stepCount": .int(5),
                    "lastModifiedTime": .string(ISO8601DateFormatter().string(from: baseDate.addingTimeInterval(10)))
                ])
            ])
        ]
        store.applyJetboxSummaryEvent(advancedEvent)
        XCTAssertEqual(store.summaries.first?.status, .done)
        XCTAssertNil(store.summaries.first?.pendingInteractionTitle)
    }

    @MainActor
    func testApplyKmpChatDeliveryStateIsIdempotentOnUnchangedSnapshots() {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("delivery-idempotent-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: dir),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        let retryInfo = KmpOutboxRetryInfo(
            cascadeId: "cas-retry-1",
            stepIndex: 0,
            attemptCount: 1,
            maxAttempts: 4,
            nextRetryAt: Date(timeIntervalSince1970: 1_750_000_100),
            isRetryingNow: false,
            lastErrorMessage: "Temporary timeout"
        )
        let snapshot = KmpChatDeliveryStateSnapshot(
            pendingOutboxCount: 1,
            failedSendsByCascadeId: [:],
            retryingByCascadeId: ["cas-retry-1": retryInfo],
            migratedCascadeIds: [:]
        )

        store.applyKmpChatDeliveryState(snapshot)
        XCTAssertEqual(store.pendingOutboxCount, 1)
        XCTAssertEqual(store.retryingOutboxByCascadeId["cas-retry-1"], retryInfo)

        // Applying an identical snapshot keeps state stable without clobbering or mutating
        store.applyKmpChatDeliveryState(snapshot)
        XCTAssertEqual(store.pendingOutboxCount, 1)
        XCTAssertEqual(store.retryingOutboxByCascadeId["cas-retry-1"], retryInfo)

        // Clearing transitions cleanly back to 0
        store.applyKmpChatDeliveryState(KmpChatDeliveryStateSnapshot())
        XCTAssertEqual(store.pendingOutboxCount, 0)
        XCTAssertTrue(store.retryingOutboxByCascadeId.isEmpty)
    }

    func testParseAndMergeLiveSlashCommandsExcludesDisabledWorkflowsAndUnverifiedHardcodedEntries() {
        let slashResp: [String: JSONValue] = [
            "commands": .array([
                .object([
                    "info": .object([
                        "name": .string("plan"),
                        "type": .string("SLASH_COMMAND_TYPE_SYSTEM"),
                        "displayName": .string("Implementation Plan")
                    ]),
                    "description": .string("Server plan description")
                ]),
                .object([
                    "info": .object([
                        "name": .string("custom-lint"),
                        "type": .string("SLASH_COMMAND_TYPE_SKILL"),
                        "definitionPath": .string("/workspace/.agents/skills/custom-lint/SKILL.md")
                    ]),
                    "description": .string("Run custom linter")
                ])
            ])
        ]
        let workflowsResp: [String: JSONValue] = [
            "workflows": .array([
                .object([
                    "name": .string("deploy-check"),
                    "description": .string("Verify release checklist"),
                    "disableSlashCommand": .bool(false)
                ]),
                .object([
                    "name": .string("hidden-workflow"),
                    "description": .string("Should not appear"),
                    "disableSlashCommand": .bool(true)
                ])
            ])
        ]
        let mcpResp: [String: JSONValue] = [
            "prompts": .array([
                .object([
                    "serverName": .string("github"),
                    "name": .string("pr-summary"),
                    "title": .string("PR Summary"),
                    "description": .string("Summarize open PR")
                ])
            ])
        ]

        let liveMerged = AntigravityRPCClient.mergeLiveSlashCommands(
            slashCommands: AntigravityRPCClient.parseGetSlashCommandsResponse(slashResp),
            workflows: AntigravityRPCClient.parseGetAllWorkflowsResponse(workflowsResp),
            mcpPrompts: AntigravityRPCClient.parseListMcpPromptsResponse(mcpResp)
        )
        XCTAssertEqual(liveMerged.map(\.command), ["/plan", "/custom-lint", "/deploy-check", "/pr-summary"])

        let filtered = SlashCommandItem.filterForDraft(
            "/",
            isRemoteAgent: false,
            customSkills: [],
            isNewConversation: false,
            liveCommands: liveMerged
        )
        let commands = filtered.map(\.command)
        XCTAssertTrue(commands.contains("/plan"))
        XCTAssertTrue(commands.contains("/custom-lint"))
        XCTAssertTrue(commands.contains("/deploy-check"))
        XCTAssertTrue(commands.contains("/pr-summary"))
        XCTAssertTrue(commands.contains("/new"))
        XCTAssertTrue(commands.contains("/model"))
        XCTAssertTrue(commands.contains("/permissions"))
        // Unverified hardcoded commands must NOT be injected when live Desktop commands are hydrated.
        XCTAssertFalse(commands.contains("/boost"))
        XCTAssertFalse(commands.contains("/swarm"))
        XCTAssertFalse(commands.contains("/teamwork"))
    }

    func testParseUpstreamSearchFilesPathScopeItem() {
        let searchFilesResp: [String: JSONValue] = [
            "results": .array([
                .object([
                    "absoluteUri": .string("file:///workspace/app/Sources/App.swift"),
                    "workspaceUrisToRelativePaths": .object([
                        "file:///workspace/app": .string("Sources/App.swift")
                    ]),
                    "numFiles": .int(0)
                ]),
                .object([
                    "absoluteUri": .string("file:///workspace/app/Sources/UI"),
                    "workspaceUrisToRelativePaths": .object([
                        "file:///workspace/app": .string("Sources/UI")
                    ]),
                    "numFiles": .int(3)
                ])
            ])
        ]
        let files = AntigravityRPCClient.parseSearchWorkspaceFilesResponse(
            searchFilesResp,
            workspaceUri: "file:///workspace/app"
        )
        XCTAssertEqual(files.count, 2)
        XCTAssertEqual(files[0].path, "Sources/App.swift")
        XCTAssertFalse(files[0].isDirectory)
        XCTAssertEqual(files[1].path, "Sources/UI")
        XCTAssertTrue(files[1].isDirectory)
    }
}

private final class PluginSyncMockURLProtocol: URLProtocol {
    final class Box: @unchecked Sendable {
        private let lock = NSLock()
        var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?
        func set(_ h: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
            lock.lock(); defer { lock.unlock() }
            handler = h
        }
        func get() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
            lock.lock(); defer { lock.unlock() }
            return handler
        }
    }
    static let storage = Box()
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() {
        guard let handler = Self.storage.get() else {
            client?.urlProtocol(self, didFailWithError: URLError(.cancelled))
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
    static func readBody(_ req: URLRequest) -> String {
        if let body = req.httpBody {
            return String(data: body, encoding: .utf8) ?? ""
        }
        guard let stream = req.httpBodyStream else { return "" }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buf = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let n = stream.read(&buf, maxLength: buf.count)
            if n <= 0 { break }
            data.append(buf, count: n)
        }
        return String(data: data, encoding: .utf8) ?? ""
    }
}
