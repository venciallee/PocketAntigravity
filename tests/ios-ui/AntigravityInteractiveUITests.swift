import Darwin
import Foundation
import XCTest

/// Embedded Connect-RPC HTTP server simulating a live Antigravity Desktop `language_server`
/// inside the `XCUITest` runner process so `PocketIon.app` exercises real network + real UI touch events.
private final class EmbeddedDesktopMockServer: @unchecked Sendable {
    let port: UInt16
    private let listenFD: Int32
    private let lock = NSLock()
    private let handshakeCondition = NSCondition()
    private var handshakePaused = false
    private var isStopped = false
    private var simulatedOffline = false
    private var trajectoriesByCascadeId: [String: [[String: Any]]] = [:]
    private var summariesMap: [String: [String: Any]] = [:]
    private var createdCounter = 0
    private var recordedFeedbackEvents: [[String: String]] = []
    private var automationsRefreshCount = 0
    private var searchWorkspaceFilesRequests: [[String: String]] = []
    private var searchWorkspaceFilesServerError = false
    private var searchWorkspaceFilesUnsupported = false
    private var recordedSentMessageBodies: [String] = []

    func searchWorkspaceFilesCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return searchWorkspaceFilesRequests.count
    }

    func searchWorkspaceFilesRequestsSnapshot() -> [[String: String]] {
        lock.lock()
        defer { lock.unlock() }
        return searchWorkspaceFilesRequests
    }

    func setSearchWorkspaceFilesServerError(_ failed: Bool) {
        lock.lock()
        searchWorkspaceFilesServerError = failed
        lock.unlock()
    }

    func setSearchWorkspaceFilesUnsupported(_ unsupported: Bool) {
        lock.lock()
        searchWorkspaceFilesUnsupported = unsupported
        lock.unlock()
    }

    func sentMessageBodiesSnapshot() -> [String] {
        lock.lock()
        defer { lock.unlock() }
        return recordedSentMessageBodies
    }

    func automationsRefreshRequestCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return automationsRefreshCount
    }

    func feedbackEventsSnapshot() -> [[String: String]] {
        lock.lock()
        defer { lock.unlock() }
        return recordedFeedbackEvents
    }

    func setSimulatedOffline(_ offline: Bool) {
        lock.lock()
        simulatedOffline = offline
        lock.unlock()
    }

    func setHandshakePaused(_ paused: Bool) {
        handshakeCondition.lock()
        handshakePaused = paused
        if !paused {
            handshakeCondition.broadcast()
        }
        handshakeCondition.unlock()
    }

    private func waitWhileHandshakePaused() {
        let deadline = Date().addingTimeInterval(18.0)
        handshakeCondition.lock()
        while handshakePaused && Date() < deadline {
            handshakeCondition.wait(until: deadline)
        }
        handshakeCondition.unlock()
    }

    init() throws {
        let fd = Darwin.socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else {
            throw NSError(domain: "EmbeddedDesktopMockServer", code: 1, userInfo: [NSLocalizedDescriptionKey: "socket() failed"])
        }

        var yes: Int32 = 1
        _ = Darwin.setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))
        _ = Darwin.setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &yes, socklen_t(MemoryLayout<Int32>.size))

        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = 0
        addr.sin_addr = in_addr(s_addr: inet_addr("127.0.0.1"))

        let bindResult = withUnsafePointer(to: &addr) { ptr in
            ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                Darwin.bind(fd, sockPtr, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        guard bindResult == 0, Darwin.listen(fd, 128) == 0 else {
            Darwin.close(fd)
            throw NSError(domain: "EmbeddedDesktopMockServer", code: 2, userInfo: [NSLocalizedDescriptionKey: "bind/listen failed"])
        }

        var boundAddr = sockaddr_in()
        var boundLen = socklen_t(MemoryLayout<sockaddr_in>.size)
        _ = withUnsafeMutablePointer(to: &boundAddr) { ptr in
            ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                Darwin.getsockname(fd, sockPtr, &boundLen)
            }
        }

        self.listenFD = fd
        self.port = UInt16(bigEndian: boundAddr.sin_port)
        seedRealisticDesktopFixtures()

        DispatchQueue.global(qos: .userInteractive).async { [weak self] in
            self?.acceptLoop()
        }
    }

    func stop() {
        setHandshakePaused(false)
        lock.lock()
        let alreadyStopped = isStopped
        isStopped = true
        lock.unlock()
        if !alreadyStopped {
            Darwin.shutdown(listenFD, SHUT_RDWR)
            Darwin.close(listenFD)
        }
    }

    private func seedRealisticDesktopFixtures() {
        summariesMap = [
            // Blank 0-step Desktop tab placeholder that MUST be filtered out on iOS
            "cid-blank-placeholder": [
                "stepCount": 0,
                "status": "CASCADE_RUN_STATUS_IDLE",
                "workspaces": [
                    ["workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai"]
                ]
            ],
            // Synthetic probe session that MUST be filtered out on iOS
            "cid-synthetic-probe": [
                "summary": "iOS Connect-RPC Handshake Confirmation",
                "stepCount": 1,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": "2026-11-11T08:59:00.000000000Z",
                "workspaces": [
                    ["workspaceFolderAbsoluteUri": "file:///Users/dev/iOSAntigravity"]
                ]
            ],
            // Running Cloud VM session (`iOSAntigravity` -> `Cloud · venciallee/iOSAntigravity · main` with 2x2 four-dot loading indicator)
            "cid-arch-research": [
                "summary": "Antigravity iOS App Architecture Research",
                "stepCount": 3,
                "status": "CASCADE_RUN_STATUS_RUNNING",
                "lastModifiedTime": "2026-11-11T08:58:00.000000000Z",
                "workspaces": [
                    ["workspaceFolderAbsoluteUri": "file:///home/antigravity"],
                    [
                        "workspaceFolderAbsoluteUri": "file:///home/antigravity/venciallee/iOSAntigravity",
                        "gitBranch": "main"
                    ]
                ]
            ],
            // Unread completed Desktop session
            "cid-sample-review": [
                "summary": "Sample Tag Code Review",
                "stepCount": 5,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": "2026-11-11T08:50:12.481920114Z",
                "annotations": [
                    "lastUserViewTime": "2026-11-11T08:30:00.000000Z"
                ],
                "workspaces": [
                    [
                        "workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai",
                        "gitBranch": "main"
                    ]
                ]
            ],
            // Previously viewed idle Desktop session
            "cid-sample-tracking": [
                "summary": "Sample App AI 事件梳理",
                "stepCount": 2,
                "status": "CASCADE_RUN_STATUS_IDLE",
                "lastModifiedTime": "2026-11-11T07:10:00.000000000Z",
                "annotations": [
                    "lastUserViewTime": "2026-11-11T07:25:00.000000Z"
                ],
                "workspaces": [
                    [
                        "workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai",
                        "gitBranch": "main"
                    ]
                ]
            ],
            // Standalone conversations (`outside-of-project` and `No Project`) that MUST unify under `Conversations`
            "cid-standalone-outside": [
                "summary": "AI Providers Connection Issues",
                "stepCount": 2,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": "2026-11-11T06:50:00.000000000Z",
                "projectId": "outside-of-project",
                "workspaces": []
            ],
            "cid-standalone-noproj": [
                "summary": "Autojump Installation And Zsh Configuration",
                "stepCount": 2,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": "2026-11-11T06:40:00.000000000Z",
                "annotations": [
                    "lastUserViewTime": "2026-11-11T07:00:00.000000Z"
                ],
                "workspaces": []
            ]
        ]

        trajectoriesByCascadeId["cid-arch-research"] = [
            [
                "stepIndex": 0,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": [
                    "items": [
                        ["text": "调研 Antigravity iOS App 与 PC language_server 的实时同步架构"]
                    ]
                ]
            ],
            [
                "stepIndex": 1,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": "CORTEX_STEP_STATUS_IN_PROGRESS",
                "plannerResponse": [
                    "response": "正在通过 JetboxSubscribeToSummaries 与 ProjectUpdatesStream 同步全部项目会话..."
                ]
            ]
        ]

        trajectoriesByCascadeId["cid-sample-review"] = [
            [
                "stepIndex": 0,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": [
                    "userResponse": "",
                    "items": [
                        ["text": "请帮我 Review Sample Tag 核心代码逻辑"],
                        [
                            "item": [
                                "file": [
                                    "absoluteUri": "file:///Users/dev/sample_app_ai/internal/tag/manager.go"
                                ]
                            ]
                        ]
                    ]
                ]
            ],
            [
                "stepIndex": 1,
                "type": "CORTEX_STEP_TYPE_CHECKPOINT",
                "status": "CORTEX_STEP_STATUS_DONE"
            ],
            [
                "stepIndex": 2,
                "type": "CORTEX_STEP_TYPE_VIEW_FILE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "viewFile": [
                    "absolutePathUri": "file:///Users/dev/sample_app_ai/internal/tag/manager.go",
                    "startLine": 1,
                    "endLine": 88
                ]
            ],
            [
                "stepIndex": 3,
                "type": "CORTEX_STEP_TYPE_GREP_SEARCH",
                "status": "CORTEX_STEP_STATUS_DONE",
                "grepSearch": [
                    "query": "ValidateTagPayload",
                    "searchPath": "internal/tag"
                ]
            ],
            [
                "stepIndex": 4,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "plannerResponse": [
                    "modifiedResponse": "",
                    "response": "已完成 Sample Tag 模块审查：建议在 ValidateTagPayload 增加空值保护。",
                    "thinking": "Checked manager.go and validator chain.",
                    "thinkingDuration": "5.2s"
                ]
            ]
        ]

        trajectoriesByCascadeId["cid-sample-tracking"] = [
            [
                "stepIndex": 0,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": [
                    "items": [
                        ["text": "梳理 Sample App AI 全链路事件上报时机"]
                    ]
                ]
            ],
            [
                "stepIndex": 1,
                "type": "CORTEX_STEP_TYPE_NOTIFY_USER",
                "status": "CORTEX_STEP_STATUS_DONE",
                "notifyUser": [
                    "notificationContent": "已整理完冷启动、会话切换与异常捕获三处核心埋点。"
                ]
            ]
        ]
    }

    /// Simulates a new message sent from Antigravity Desktop (PC) while iOS is viewing the conversation.
    func injectPCMessage(cascadeId: String, userText: String, assistantReply: String) {
        lock.lock()
        defer { lock.unlock() }
        var steps = trajectoriesByCascadeId[cascadeId] ?? []
        let baseIdx = steps.count
        steps.append([
            "stepIndex": baseIdx,
            "type": "CORTEX_STEP_TYPE_USER_INPUT",
            "status": "CORTEX_STEP_STATUS_DONE",
            "userInput": [
                "items": [["text": userText]]
            ]
        ])
        steps.append([
            "stepIndex": baseIdx + 1,
            "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
            "status": "CORTEX_STEP_STATUS_DONE",
            "plannerResponse": [
                "modifiedResponse": "",
                "response": assistantReply
            ]
        ])
        trajectoriesByCascadeId[cascadeId] = steps
        if var summary = summariesMap[cascadeId] {
            summary["stepCount"] = steps.count
            summary["status"] = "CASCADE_RUN_STATUS_DONE"
            summary["lastModifiedTime"] = "2026-11-11T09:05:00.000000000Z"
            summariesMap[cascadeId] = summary
        }
    }

    /// Simulates an outside-workspace permission waiting gate (e.g. listDirectory + requestedInteraction.permission).
    func injectWaitingPermissionStep(cascadeId: String) -> Int {
        lock.lock()
        defer { lock.unlock() }
        var steps = trajectoriesByCascadeId[cascadeId] ?? []
        let waitingIdx = steps.count
        steps.append([
            "stepIndex": waitingIdx,
            "type": "CORTEX_STEP_TYPE_LIST_DIRECTORY",
            "status": "CORTEX_STEP_STATUS_WAITING",
            "listDirectory": [
                "directoryPathUri": "file:///Users/dev/external-workspace"
            ],
            "requestedInteraction": [
                "permission": [
                    "action": "list_dir",
                    "target": "/Users/dev/external-workspace",
                    "suggestedPersistPattern": "/Users/dev/external-workspace/*",
                    "reason": "Outside current workspace"
                ]
            ]
        ])
        trajectoriesByCascadeId[cascadeId] = steps
        if var summary = summariesMap[cascadeId] {
            summary["stepCount"] = steps.count
            summary["status"] = "CASCADE_RUN_STATUS_WAITING_FOR_USER"
            summary["lastModifiedTime"] = "2026-11-11T09:06:00.000000000Z"
            summariesMap[cascadeId] = summary
        }
        return waitingIdx
    }

    private func acceptLoop() {
        while true {
            var clientAddr = sockaddr_in()
            var clientLen = socklen_t(MemoryLayout<sockaddr_in>.size)
            let clientFD = withUnsafeMutablePointer(to: &clientAddr) { ptr in
                ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                    Darwin.accept(listenFD, sockPtr, &clientLen)
                }
            }
            if clientFD < 0 {
                lock.lock()
                let stopped = isStopped
                lock.unlock()
                if stopped { break }
                continue
            }
            var yes: Int32 = 1
            _ = Darwin.setsockopt(clientFD, SOL_SOCKET, SO_NOSIGPIPE, &yes, socklen_t(MemoryLayout<Int32>.size))
            var recvTimeout = timeval(tv_sec: 5, tv_usec: 0)
            _ = Darwin.setsockopt(clientFD, SOL_SOCKET, SO_RCVTIMEO, &recvTimeout, socklen_t(MemoryLayout<timeval>.size))
            DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                self?.handleClient(clientFD)
            }
        }
    }

    private func handleClient(_ fd: Int32) {
        defer { Darwin.close(fd) }

        var rawData = Data()
        var buffer = [UInt8](repeating: 0, count: 8192)
        let headerSeparator = Data("\r\n\r\n".utf8)
        var headerEndIndex: Int?
        var expectedBodyBytes = 0

        while true {
            let n = Darwin.recv(fd, &buffer, buffer.count, 0)
            if n <= 0 { break }
            rawData.append(contentsOf: buffer.prefix(n))

            if headerEndIndex == nil, let range = rawData.range(of: headerSeparator) {
                headerEndIndex = range.upperBound
                let headerString = String(decoding: rawData[..<range.lowerBound], as: UTF8.self)
                for line in headerString.split(separator: "\r\n") {
                    if line.lowercased().hasPrefix("content-length:") {
                        let val = line.dropFirst("content-length:".count).trimmingCharacters(in: .whitespaces)
                        expectedBodyBytes = Int(val) ?? 0
                    }
                }
            }

            if let endIdx = headerEndIndex, rawData.count >= endIdx + expectedBodyBytes {
                break
            }
        }

        guard let bodyStart = headerEndIndex else { return }
        let headerText = String(decoding: rawData[..<(bodyStart - 4)], as: UTF8.self)
        let firstLine = headerText.split(separator: "\r\n").first ?? ""
        let parts = firstLine.split(separator: " ")
        let path = parts.count >= 2 ? String(parts[1]) : "/"
        let bodyData = rawData.subdata(in: bodyStart..<min(rawData.count, bodyStart + expectedBodyBytes))

        let (statusCode, contentType, responseBody) = routeRequest(path: path, bodyData: bodyData)
        var headerLines = "HTTP/1.1 \(statusCode) OK\r\n"
        headerLines += "Content-Type: \(contentType)\r\n"
        headerLines += "Content-Length: \(responseBody.count)\r\n"
        headerLines += "Connection: close\r\n\r\n"

        var out = Data(headerLines.utf8)
        out.append(responseBody)
        out.withUnsafeBytes { rawBuf in
            guard let base = rawBuf.baseAddress else { return }
            var sent = 0
            while sent < out.count {
                let written = Darwin.send(fd, base.advanced(by: sent), out.count - sent, 0)
                if written <= 0 { break }
                sent += written
            }
        }
    }

    private func routeRequest(path: String, bodyData: Data) -> (Int, String, Data) {
        if path.hasSuffix("/GetWorkspaceInfos") || path.hasSuffix("/GetAllCascadeTrajectories") {
            waitWhileHandshakePaused()
        }
        lock.lock()
        let isOffline = simulatedOffline
        lock.unlock()
        if isOffline {
            return (503, "application/json", Data("{\"error\":\"Antigravity Desktop is offline\"}".utf8))
        }

        let jsonBody = (try? JSONSerialization.jsonObject(with: bodyData) as? [String: Any]) ?? [:]

        if path.hasSuffix("/JetboxSubscribeToSummaries") {
            lock.lock()
            let payloadDict: [String: Any] = ["updates": summariesMap, "deletes": []]
            lock.unlock()
            let jsonBytes = (try? JSONSerialization.data(withJSONObject: payloadDict)) ?? Data("{}".utf8)
            var frame = Data([0x00])
            var lenBE = UInt32(jsonBytes.count).bigEndian
            withUnsafeBytes(of: &lenBE) { frame.append(contentsOf: $0) }
            frame.append(jsonBytes)
            frame.append(contentsOf: [0x02, 0x00, 0x00, 0x00, 0x02])
            frame.append(contentsOf: "{}".utf8)
            return (200, "application/connect+json", frame)
        }

        lock.lock()
        defer { lock.unlock() }

        let responseDict: [String: Any]
        if path.hasSuffix("/GetWorkspaceInfos") {
            responseDict = [
                "workspaceInfos": [
                    [
                        "workspaceUri": "file:///Users/dev/iOSAntigravity",
                        "gitBranch": "main"
                    ],
                    [
                        "workspaceUri": "file:///Users/dev/sample_app_ai",
                        "gitBranch": "main"
                    ]
                ]
            ]
        } else if path.hasSuffix("/GetUserStatus") {
            responseDict = [
                "serverInfo": ["version": "v2.33.0"],
                "userStatus": [
                    "name": "Vencial Lee",
                    "email": "venciallee@gmail.com",
                    "userTier": ["name": "Google AI Ultra"]
                ]
            ]
        } else if path.hasSuffix("/GetAllCascadeTrajectories") {
            responseDict = ["trajectorySummaries": summariesMap]
        } else if path.hasSuffix("/GetCascadeTrajectorySteps") {
            let cid = (jsonBody["cascadeId"] as? String) ?? ""
            let allSteps = trajectoriesByCascadeId[cid] ?? []
            let startIdx = max(0, (jsonBody["startIndex"] as? Int) ?? 0)
            let endIdx = min(allSteps.count, max(startIdx, (jsonBody["endIndex"] as? Int) ?? allSteps.count))
            let slice = startIdx < endIdx ? Array(allSteps[startIdx..<endIdx]) : []
            responseDict = ["steps": slice]
        } else if path.hasSuffix("/GetAllPlugins") {
            let errData = Data("{\"code\":\"unimplemented\",\"message\":\"GetAllPlugins not implemented\"}".utf8)
            return (404, "application/json", errData)
        } else if path.hasSuffix("/GetCustomizationsCatalog") {
            responseDict = [
                "skills": [
                    [
                        "name": "go-testing",
                        "description": "Table-driven Go tests",
                        "scope": "Workspace",
                        "isEnabled": true
                    ],
                    [
                        "name": "hidden-skill",
                        "description": "Disabled skill",
                        "scope": "Workspace",
                        "isEnabled": false
                    ]
                ],
                "rules": [
                    [
                        "name": "AGENTS.md",
                        "scope": "Workspace",
                        "preview": "Simple and safe rules",
                        "isActive": true
                    ]
                ],
                "plugins": [
                    [
                        "id": "plugin-github",
                        "name": "GitHub",
                        "provider": "GitHub",
                        "description": "PRs & Issues",
                        "isInstalled": true,
                        "isEnabled": true
                    ]
                ]
            ]
        } else if path.hasSuffix("/SearchFiles") {
            let errData = Data("{\"code\":\"unimplemented\",\"message\":\"SearchFiles not implemented\"}".utf8)
            return (404, "application/json", errData)
        } else if path.hasSuffix("/SearchWorkspaceFiles") {
            let query = ((jsonBody["query"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let wsUri = ((jsonBody["workspaceUri"] as? String) ?? "file:///Users/dev/sample_app_ai").trimmingCharacters(in: .whitespacesAndNewlines)
            searchWorkspaceFilesRequests.append(["query": query, "workspaceUri": wsUri])
            if searchWorkspaceFilesServerError {
                let errData = Data("{\"code\":\"internal\",\"message\":\"workspace index unavailable\"}".utf8)
                return (500, "application/json", errData)
            }
            if searchWorkspaceFilesUnsupported {
                let errData = Data("{\"code\":\"unimplemented\",\"message\":\"SearchWorkspaceFiles not implemented\"}".utf8)
                return (404, "application/json", errData)
            }
            if wsUri.hasPrefix("cloud://") {
                responseDict = ["recentFiles": [], "files": []]
            } else {
                let baseWs = wsUri.isEmpty ? "file:///Users/dev/sample_app_ai" : wsUri.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                let allFiles: [[String: Any]] = [
                    [
                        "path": "internal/tag/manager.go",
                        "displayName": "manager.go",
                        "uri": "\(baseWs)/internal/tag/manager.go",
                        "isDirectory": false,
                        "isRecent": true
                    ],
                    [
                        "path": "README.md",
                        "displayName": "README.md",
                        "uri": "\(baseWs)/README.md",
                        "isDirectory": false,
                        "isRecent": false
                    ],
                    [
                        "path": "internal/tag/",
                        "displayName": "tag/",
                        "uri": "\(baseWs)/internal/tag/",
                        "isDirectory": true,
                        "isRecent": false
                    ]
                ]
                let qLower = query.lowercased()
                let matched = allFiles.filter { entry in
                    guard !qLower.isEmpty else { return true }
                    let p = (entry["path"] as? String ?? "").lowercased()
                    let d = (entry["displayName"] as? String ?? "").lowercased()
                    return p.contains(qLower) || d.contains(qLower)
                }
                responseDict = [
                    "recentFiles": matched.filter { ($0["isRecent"] as? Bool) == true },
                    "files": matched.filter { ($0["isRecent"] as? Bool) != true }
                ]
            }
        } else if path.hasSuffix("/ListAutomations") {
            automationsRefreshCount += 1
            responseDict = ["automations": []]
        } else if path.hasSuffix("/GetSidecars") {
            automationsRefreshCount += 1
            responseDict = ["sidecars": []]
        } else if path.hasSuffix("/GetSidecarEvents") {
            responseDict = ["events": []]
        } else if path.hasSuffix("/ManageSidecar") {
            let sid = (jsonBody["sidecarId"] as? String) ?? "auto-mock"
            responseDict = ["sidecarId": sid, "ok": true]
        } else if path.hasSuffix("/StartCascade") {
            createdCounter += 1
            let newId = "cid-live-created-\(createdCounter)"
            let wsUris = (jsonBody["workspaceUris"] as? [String]) ?? ["file:///Users/dev/sample_app_ai"]
            let wsUri = wsUris.first ?? "file:///Users/dev/sample_app_ai"
            summariesMap[newId] = [
                "summary": "New Conversation",
                "stepCount": 0,
                "status": "CASCADE_RUN_STATUS_IDLE",
                "lastModifiedTime": "2026-11-11T09:00:00.000000000Z",
                "workspaces": [
                    ["workspaceFolderAbsoluteUri": wsUri, "gitBranch": "main"]
                ]
            ]
            trajectoriesByCascadeId[newId] = []
            responseDict = ["cascadeId": newId]
        } else if path.hasSuffix("/SendUserCascadeMessage") {
            let cid = (jsonBody["cascadeId"] as? String) ?? ""
            if let rawStr = String(data: bodyData, encoding: .utf8) {
                recordedSentMessageBodies.append(rawStr)
            }
            let incomingItems = (jsonBody["items"] as? [[String: Any]]) ?? []
            var promptText = (jsonBody["userResponse"] as? String) ?? ""
            if promptText.isEmpty,
               let firstText = incomingItems.first?["text"] as? String {
                promptText = firstText
            }
            let storedItems: [[String: Any]] = incomingItems.isEmpty ? [["text": promptText]] : incomingItems
            var steps = trajectoriesByCascadeId[cid] ?? []
            let baseIdx = steps.count
            steps.append([
                "stepIndex": baseIdx,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": [
                    "userResponse": promptText,
                    "items": storedItems
                ]
            ])
            steps.append([
                "stepIndex": baseIdx + 1,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "plannerResponse": [
                    "modifiedResponse": "",
                    "response": "收到来自 iOS 真模拟器的实时指令，已同步至 Desktop。"
                ]
            ])
            trajectoriesByCascadeId[cid] = steps
            if var summary = summariesMap[cid] {
                summary["summary"] = String(promptText.prefix(40))
                summary["stepCount"] = steps.count
                summary["status"] = "CASCADE_RUN_STATUS_DONE"
                summariesMap[cid] = summary
            }
            responseDict = ["ok": true]
        } else if path.hasSuffix("/RecordAnalyticsEvent") {
            let eventName = (jsonBody["eventName"] as? String) ?? ""
            let extra = (jsonBody["extra"] as? [String: String]) ?? [:]
            var entry = extra
            entry["eventName"] = eventName
            recordedFeedbackEvents.append(entry)
            responseDict = ["ok": true]
        } else if path.hasSuffix("/HandleCascadeUserInteraction") {
            let interaction = (jsonBody["interaction"] as? [String: Any]) ?? [:]
            let cid = (interaction["trajectoryId"] as? String) ?? ""
            let targetIdx = (interaction["stepIndex"] as? Int) ?? -1
            var steps = trajectoriesByCascadeId[cid] ?? []
            if targetIdx >= 0 && targetIdx < steps.count {
                steps[targetIdx]["status"] = "CORTEX_STEP_STATUS_DONE"
            }
            steps.append([
                "stepIndex": steps.count,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "plannerResponse": [
                    "response": "权限已批准，继续执行目录扫描。"
                ]
            ])
            trajectoriesByCascadeId[cid] = steps
            if var summary = summariesMap[cid] {
                summary["stepCount"] = steps.count
                summary["status"] = "CASCADE_RUN_STATUS_DONE"
                summary["lastModifiedTime"] = "2026-11-11T09:07:00.000000000Z"
                summariesMap[cid] = summary
            }
            responseDict = ["accepted": true]
        } else {
            responseDict = ["ok": true]
        }

        let data = (try? JSONSerialization.data(withJSONObject: responseDict)) ?? Data("{}".utf8)
        return (200, "application/json", data)
    }
}

@MainActor
final class AntigravityInteractiveUITests: XCTestCase {

    private func launchLiveApp(serverPort: UInt16, hostName: String = "MacBook-Pro-Live") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["ANTIGRAVITY_BACKEND_URL"] = "http://127.0.0.1:\(serverPort)"
        app.launchEnvironment["ANTIGRAVITY_CSRF_TOKEN"] = "uitest-csrf-token"
        app.launchEnvironment["ANTIGRAVITY_HOST_NAME"] = hostName
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launchEnvironment["ANTIGRAVITY_UITEST_RESET_STATE"] = "1"
        app.launchEnvironment["NO_PROXY"] = "127.0.0.1,localhost,::1"
        app.launchEnvironment["no_proxy"] = "127.0.0.1,localhost,::1"
        app.launch()
        return app
    }

    private func switchHomeHostScope(
        in app: XCUIApplication,
        toMenuItemTitle menuTitle: String,
        expectedProjectScopeValue: String? = nil
    ) {
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(hostPill.waitForExistence(timeout: 6), "Home host-switcher-pill must exist")
        hostPill.tap()
        let option = app.buttons[menuTitle].firstMatch
        XCTAssertTrue(option.waitForExistence(timeout: 5), "Host switcher menu must expose '\(menuTitle)'")
        option.tap()
        if let expectedProjectScopeValue {
            let projectSelector = app.descendants(matching: .any)["home-project-selector"].firstMatch
            XCTAssertTrue(
                waitUntilCondition(timeout: 6) {
                    (projectSelector.value as? String) == expectedProjectScopeValue
                },
                "Home project selector must settle to scope '\(expectedProjectScopeValue)' after selecting '\(menuTitle)'"
            )
        } else {
            RunLoop.current.run(until: Date().addingTimeInterval(0.45))
        }
    }

    private func focusComposerInput(_ input: XCUIElement, in app: XCUIApplication) {
        for _ in 0..<3 {
            input.tap()
            if waitUntilCondition(timeout: 1.5, predicate: {
                app.keyboards.firstMatch.exists && app.keyboards.firstMatch.frame.height > 40
            }) {
                return
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        }
    }

    private func dismissSpringboardAlerts(
        maxRounds: Int = 3,
        firstAlertTimeout: TimeInterval = 10.0,
        subsequentTimeout: TimeInterval = 6.0
    ) {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for round in 0..<maxRounds {
            let timeout = round == 0 ? firstAlertTimeout : subsequentTimeout
            let alert = springboard.alerts.firstMatch
            guard alert.waitForExistence(timeout: timeout) else { break }
            let allowButton = alert.buttons["Allow"].firstMatch
            let okButton = alert.buttons["OK"].firstMatch
            if allowButton.exists {
                allowButton.tap()
            } else if okButton.exists {
                okButton.tap()
            } else if alert.buttons.count > 0 {
                alert.buttons.element(boundBy: alert.buttons.count - 1).tap()
            }
            // Wait until SpringBoard finishes dismissing the alert animation before continuing.
            let dismissDeadline = Date().addingTimeInterval(4.0)
            while alert.exists && Date() < dismissDeadline {
                RunLoop.current.run(until: Date().addingTimeInterval(0.2))
            }
        }
    }

    /// Domain: Agents Home (`UE01`) + Cascade Chat (`UE07`) + Real-Time PC Sync + Inline/Status Permission Gate.
    func testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        // 0. Verify cold launch enters the Conversations screen immediately with a single inline
        //    connecting indicator in the top host switcher pill (no duplicate connecting banner below it)
        //    instead of stalling on the Welcome screen.
        server.setHandshakePaused(true)
        defer { server.setHandshakePaused(false) }
        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"]
        XCTAssertTrue(
            hostPill.waitForExistence(timeout: 6),
            "Cold launch must enter the Conversations screen immediately without blocking on the Welcome screen"
        )
        let connectingValuePredicate = NSPredicate(format: "value == %@", "Connecting")
        let connectingExpectation = XCTNSPredicateExpectation(predicate: connectingValuePredicate, object: hostPill)
        XCTAssertEqual(
            XCTWaiter.wait(for: [connectingExpectation], timeout: 6),
            .completed,
            "Host switcher pill must display the single inline connecting state while backend handshake is in progress (saw value: \(String(describing: hostPill.value)))"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["agents-loading-conversations"].firstMatch.exists,
            "Home screen must not render a second duplicate connecting banner beneath the host switcher pill"
        )
        XCTAssertFalse(
            app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Connecting to ")).firstMatch.exists,
            "Home screen must not display a duplicate 'Connecting to ...' pill while host switcher pill is already spinning"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["welcome-screen"].firstMatch.exists,
            "Launch/Welcome screen must not block the user while connecting"
        )
        server.setHandshakePaused(false)
        let onlineValuePredicate = NSPredicate(format: "value == %@", "Online")
        let onlineExpectation = XCTNSPredicateExpectation(predicate: onlineValuePredicate, object: hostPill)
        XCTAssertEqual(
            XCTWaiter.wait(for: [onlineExpectation], timeout: 10),
            .completed,
            "Host switcher pill must transition from Connecting to Online once handshake finishes (saw value: \(String(describing: hostPill.value)))"
        )

        // 1. Open Sidebar Drawer (`UE01B`) and verify live Desktop + Cloud sessions load, running indicator is present, and synthetic probe / 0-step placeholder are filtered out
        let sidebarButton = app.buttons["btn-sidebar"]
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 8),
            "New Conversation Home must render left sidebar trigger btn-sidebar"
        )
        let heroGreeting = app.descendants(matching: .any)["home-hero-greeting"].firstMatch
        XCTAssertTrue(
            heroGreeting.waitForExistence(timeout: 5),
            "New Conversation Home must render hero greeting"
        )
        let resolvedNamePredicate = NSPredicate(format: "label CONTAINS[c] %@", "Vencial")
        let resolvedNameExpectation = XCTNSPredicateExpectation(predicate: resolvedNamePredicate, object: heroGreeting)
        XCTAssertEqual(
            XCTWaiter.wait(for: [resolvedNameExpectation], timeout: 10),
            .completed,
            "Live hero greeting must display the signed-in user name from GetUserStatus (saw: \(heroGreeting.label))"
        )
        XCTAssertFalse(
            heroGreeting.label.contains("Alex"),
            "Live hero greeting must never show hardcoded mock name 'Alex' (saw: \(heroGreeting.label))"
        )
        attachScreenshot(named: "01_Live_Agents_Home")

        sidebarButton.tap()
        let reviewRow = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(
            reviewRow.waitForExistence(timeout: 12),
            "Live Desktop conversation row 'Sample Tag Code Review' must render inside Sidebar Drawer"
        )
        let archResearchRow = app.buttons["drawer-conv-cid-arch-research"]
        XCTAssertTrue(
            archResearchRow.waitForExistence(timeout: 6),
            "Cloud project conversation 'Antigravity iOS App Architecture Research' must render inside Sidebar Drawer"
        )
        let localProjectsSection = app.descendants(matching: .any)["sidebar-projects-section-local"].firstMatch
        let cloudProjectsSection = app.descendants(matching: .any)["sidebar-projects-section-cloud"].firstMatch
        // Default mode (`Group By: Project`) omits Local/Cloud headers and tags each project row with its runtime icon
        XCTAssertFalse(
            localProjectsSection.exists,
            "Default Sidebar Drawer (`Group By: Project`) must not display a 'Local' section header"
        )
        XCTAssertFalse(
            cloudProjectsSection.exists,
            "Default Sidebar Drawer (`Group By: Project`) must not display a 'Cloud' section header"
        )
        let sampleLocalHeader = app.buttons["project-header-sample_app_ai"]
        XCTAssertTrue(
            sampleLocalHeader.waitForExistence(timeout: 5),
            "Local project header 'sample_app_ai' must render inside Sidebar Drawer"
        )
        XCTAssertEqual(
            sampleLocalHeader.value as? String,
            "local",
            "Local project row must expose local runtime semantics"
        )
        let iosCloudHeader = app.buttons["project-header-iOSAntigravity"]
        XCTAssertTrue(
            iosCloudHeader.waitForExistence(timeout: 5),
            "Cloud VM project header 'iOSAntigravity' must render inside Sidebar Drawer"
        )
        XCTAssertEqual(
            iosCloudHeader.value as? String,
            "cloud",
            "Cloud project row must expose cloud runtime semantics"
        )

        // Switch `Group By` to `Local / Cloud` via Display Options and verify grouped headers + nested indentation
        let displayOptionsButton = app.buttons["btn-display-options"]
        XCTAssertTrue(displayOptionsButton.waitForExistence(timeout: 5))
        displayOptionsButton.tap()
        let groupByRow = app.buttons["row-group-by"]
        XCTAssertTrue(groupByRow.waitForExistence(timeout: 5))
        groupByRow.tap()
        let doneButton = app.buttons["sheet-done-btn"]
        XCTAssertTrue(doneButton.waitForExistence(timeout: 5))
        doneButton.tap()

        XCTAssertTrue(
            localProjectsSection.waitForExistence(timeout: 5),
            "Grouped Sidebar Drawer (`Group By: Local / Cloud`) must display a 'Local' runtime section header"
        )
        XCTAssertTrue(
            cloudProjectsSection.waitForExistence(timeout: 5),
            "Grouped Sidebar Drawer (`Group By: Local / Cloud`) must display a 'Cloud' runtime section header"
        )
        XCTAssertLessThan(
            localProjectsSection.frame.minY,
            sampleLocalHeader.frame.minY,
            "Local section header must appear above local project rows"
        )
        XCTAssertLessThan(
            sampleLocalHeader.frame.minY,
            cloudProjectsSection.frame.minY,
            "Local project rows must appear above Cloud section header"
        )
        XCTAssertLessThan(
            cloudProjectsSection.frame.minY,
            iosCloudHeader.frame.minY,
            "Cloud section header must appear above Cloud project rows"
        )
        XCTAssertGreaterThan(
            sampleLocalHeader.frame.minX,
            localProjectsSection.frame.minX,
            "Local project row must be visually indented under the Local section header"
        )
        XCTAssertGreaterThan(
            iosCloudHeader.frame.minX,
            cloudProjectsSection.frame.minX,
            "Cloud project row must be visually indented under the Cloud section header"
        )

        // Reset Display Options back to default `Project` grouping before continuing
        displayOptionsButton.tap()
        let resetButton = app.buttons["sheet-reset-btn"]
        XCTAssertTrue(resetButton.waitForExistence(timeout: 5))
        resetButton.tap()
        XCTAssertTrue(doneButton.waitForExistence(timeout: 5))
        doneButton.tap()
        XCTAssertFalse(
            localProjectsSection.exists,
            "Resetting Display Options must return Sidebar Drawer to flat default project list"
        )
        let recentsHeader = app.buttons["project-header-Recents"]
        XCTAssertTrue(
            recentsHeader.waitForExistence(timeout: 5),
            "Standalone outside-of-project and No Project sessions must unify under 'Recents' section"
        )
        XCTAssertFalse(
            app.buttons["project-header-Conversations"].exists,
            "Legacy 'Conversations' project folder header must not appear in Sidebar Drawer"
        )
        XCTAssertFalse(
            app.buttons["project-header-outside-of-project"].exists,
            "Legacy 'outside-of-project' header must not appear in Sidebar Drawer"
        )
        XCTAssertFalse(
            app.buttons["project-header-No Project"].exists,
            "Legacy 'No Project' header must not appear in Sidebar Drawer"
        )
        let fourDotIndicator = app.descendants(matching: .any)["loading-four-dots-cid-arch-research"].firstMatch
        XCTAssertTrue(
            fourDotIndicator.waitForExistence(timeout: 5),
            "Running conversation row MUST render the active running indicator"
        )
        XCTAssertFalse(
            app.buttons["drawer-conv-cid-blank-placeholder"].exists,
            "Unused 0-step Desktop tab placeholders must not appear in Sidebar Drawer"
        )
        XCTAssertFalse(
            app.buttons["drawer-conv-cid-synthetic-probe"].exists,
            "Synthetic 'iOS Connect-RPC Handshake' probe sessions must be filtered out"
        )
        attachScreenshot(named: "01b_Live_Sidebar_Drawer")

        // 2. REAL TAP on conversation row -> MUST open CascadeChatViewController and load steps
        reviewRow.tap()

        let navTitle = app.descendants(matching: .any)["chat-nav-title"].firstMatch
        XCTAssertTrue(
            navTitle.waitForExistence(timeout: 6),
            "Tapping a conversation row in Sidebar Drawer MUST navigate to CascadeChatViewController"
        )
        XCTAssertTrue(navTitle.label.contains("Sample Tag Code Review"))
        let localEnvBadge = app.descendants(matching: .any)["chat-env-badge"].firstMatch
        XCTAssertTrue(
            localEnvBadge.waitForExistence(timeout: 5),
            "CascadeChatViewController must render leading non-truncatable environment icon badge (chat-env-badge)"
        )
        XCTAssertEqual(
            localEnvBadge.value as? String,
            "local",
            "Local conversation header badge must advertise 'local' environment semantics"
        )
        XCTAssertGreaterThanOrEqual(localEnvBadge.frame.width, 20.0)
        XCTAssertLessThanOrEqual(localEnvBadge.frame.width, 36.0)
        XCTAssertFalse(
            app.descendants(matching: .any)["chat-header-cloud-divider"].exists,
            "Local conversation header must keep the default neutral divider rather than the Cloud Periwinkle divider"
        )
        XCTAssertTrue(
            app.buttons["btn-back-sessions"].waitForExistence(timeout: 5),
            "CascadeChatViewController must render top-left back button (btn-back-sessions)"
        )
        XCTAssertFalse(
            app.buttons["btn-sidebar"].exists,
            "CascadeChatViewController must not render sidebar drawer button (btn-sidebar)"
        )

        XCTAssertTrue(
            waitForTextContaining("请帮我 Review Sample Tag 核心代码逻辑", in: app, timeout: 6),
            "Real Desktop userInput items[].text must render inside CascadeChatViewController"
        )
        XCTAssertTrue(
            waitForTextContaining("已完成 Sample Tag 模块审查", in: app, timeout: 6),
            "Real Desktop plannerResponse must render even when modifiedResponse is empty"
        )

        // 2b. Simulate PC sending a new message while iOS is viewing this conversation -> verify iOS auto-updates in real time!
        server.injectPCMessage(
            cascadeId: "cid-sample-review",
            userText: "PC 端新增的实时追问消息：请补充单元测试",
            assistantReply: "已为您补充 ValidateTagPayload 的边界单元测试。"
        )
        XCTAssertTrue(
            waitForTextContaining("PC 端新增的实时追问消息：请补充单元测试", in: app, timeout: 12),
            "New message added on PC must automatically appear on iOS within seconds without touching the screen"
        )
        XCTAssertTrue(
            waitForTextContaining("已为您补充 ValidateTagPayload 的边界单元测试", in: app, timeout: 6),
            "New assistant reply from PC must automatically appear on iOS"
        )

        // 2c. Inject outside-workspace `list_dir` permission gate -> verify a single docked Antigravity-Browser-style
        //     approval card appears above the composer (no duplicate status strip Approve button), then tap Submit!
        let waitingStepIdx = server.injectWaitingPermissionStep(cascadeId: "cid-sample-review")
        let inlineApproveButton = app.buttons["btn-step-approve-\(waitingStepIdx)"]
        XCTAssertTrue(
            inlineApproveButton.waitForExistence(timeout: 12),
            "Waiting permission step must render its docked Submit approval button above the composer"
        )
        XCTAssertFalse(
            app.buttons["btn-status-review-approval"].exists,
            "Live approval must not render a duplicate Approve pill below the approval card"
        )
        inlineApproveButton.tap()
        XCTAssertTrue(
            waitForTextContaining("权限已批准，继续执行目录扫描", in: app, timeout: 10),
            "Tapping Allow Once must dispatch HandleCascadeUserInteraction and stream resumed steps"
        )

        // Verify zero offline ESDD mock artifacts leak into live conversation view
        XCTAssertFalse(app.buttons["composer-chip-ratelimit"].exists, "Offline @ratelimit.go mock chip must not appear in live mode")
        XCTAssertFalse(app.buttons["chat-diff-pill"].exists, "Offline +128/-14 mock diff pill must not appear when live diffs are zero")
        attachScreenshot(named: "02_Opened_Live_Conversation_Detail")

        // 2d. Verify Codex-style Liquid Glass scroll-to-bottom button appears when scrolled up (content covered by composer) and hides after tapping
        for turn in 1...4 {
            server.injectPCMessage(
                cascadeId: "cid-sample-review",
                userText: "第 \(turn) 轮补充验证：检查滚动超出输入框区域后的液态玻璃回到底部按钮表现",
                assistantReply: "第 \(turn) 轮回复完成：已确认长对话内容足够超过一屏高度，向上滑动时下方内容会被输入框遮住并触发悬浮向下箭头。"
            )
        }
        XCTAssertTrue(
            waitForTextContaining("第 4 轮回复完成", in: app, timeout: 12),
            "Injected long-thread replies must stream in and auto-scroll to the bottom"
        )
        let scrollToBottomButton = app.buttons["btn-scroll-to-bottom"]
        XCTAssertTrue(
            waitForNonExistence(scrollToBottomButton, timeout: 4),
            "Liquid Glass scroll-to-bottom button must remain hidden when already at the bottom"
        )

        // Drag finger downward in the middle of the chat ScrollView to scroll UP so newer messages slide beneath the composer
        let scrollStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
        let scrollEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
        for _ in 0..<2 {
            scrollStart.press(forDuration: 0.02, thenDragTo: scrollEnd)
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
            if scrollToBottomButton.exists { break }
        }
        XCTAssertTrue(
            scrollToBottomButton.waitForExistence(timeout: 5),
            "Scrolling up so content is covered by the composer MUST show btn-scroll-to-bottom"
        )
        attachScreenshot(named: "02b_LiquidGlass_ScrollToBottom")

        scrollToBottomButton.tap()
        XCTAssertTrue(
            waitForNonExistence(scrollToBottomButton, timeout: 5),
            "Tapping btn-scroll-to-bottom must scroll back to bottom and dismiss the floating button"
        )
        let latestReplyPredicate = NSPredicate(
            format: "label CONTAINS[c] %@ OR value CONTAINS[c] %@",
            "第 4 轮回复完成",
            "第 4 轮回复完成"
        )
        let latestReplyAfterTap = app.descendants(matching: .any)
            .matching(latestReplyPredicate)
            .firstMatch
        let existsAfterTap = latestReplyAfterTap.waitForExistence(timeout: 5)
        XCTAssertTrue(
            existsAfterTap,
            "Latest history reply MUST remain visibly rendered (no blank white screen) after tapping btn-scroll-to-bottom"
        )
        let replyFrame = existsAfterTap ? latestReplyAfterTap.frame : .zero
        XCTAssertTrue(
            existsAfterTap && replyFrame.height > 0 && replyFrame.maxY > 0 && replyFrame.minY < app.frame.height,
            "Latest reply must remain visibly rendered inside the viewport after scrolling to bottom (exists=\(existsAfterTap), got \(replyFrame))"
        )

        // Also reproduce scrolling up + tapping btn-scroll-to-bottom AND sending a message while scrolled up in history
        let composerInput = app.descendants(matching: .any)["composer-text-input"].firstMatch
        if composerInput.waitForExistence(timeout: 3) {
            composerInput.tap()
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
            let kbScrollStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.22))
            let kbScrollEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.48))
            for _ in 0..<2 {
                kbScrollStart.press(forDuration: 0.02, thenDragTo: kbScrollEnd)
                RunLoop.current.run(until: Date().addingTimeInterval(0.25))
                if scrollToBottomButton.exists { break }
            }
            if scrollToBottomButton.waitForExistence(timeout: 3) {
                scrollToBottomButton.tap()
                XCTAssertTrue(
                    waitForNonExistence(scrollToBottomButton, timeout: 5),
                    "Tapping btn-scroll-to-bottom with keyboard up must dismiss the floating button"
                )
                XCTAssertTrue(
                    waitForTextContaining("第 4 轮回复完成", in: app, timeout: 5),
                    "Latest history reply MUST remain visibly rendered with keyboard up after tapping btn-scroll-to-bottom"
                )
            }

            // Scroll up in history again, send a follow-up prompt, and verify optimistic bubble renders + auto-scrolls to bottom
            for _ in 0..<2 {
                kbScrollStart.press(forDuration: 0.02, thenDragTo: kbScrollEnd)
                RunLoop.current.run(until: Date().addingTimeInterval(0.25))
                if scrollToBottomButton.exists { break }
            }
            // Interactive timeline scroll dismisses the keyboard; re-focus composer before typing.
            composerInput.tap()
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
            composerInput.typeText("历史会话追问自动滚底验证")
            let chatSendBtn = app.buttons["composer-btn-send"]
            if chatSendBtn.waitForExistence(timeout: 3), chatSendBtn.isEnabled {
                chatSendBtn.tap()
                XCTAssertTrue(
                    waitForTextContaining("历史会话追问自动滚底验证", in: app, timeout: 6),
                    "Newly sent message in historical chat must appear immediately without manual pull-to-refresh"
                )
                XCTAssertTrue(
                    waitForNonExistence(scrollToBottomButton, timeout: 5),
                    "Sending a message in historical chat must automatically scroll to bottom and hide btn-scroll-to-bottom"
                )
            }
        }

        // 2e. Re-enter a long rich-Markdown historical conversation from Home -> MUST settle 100% flush at the bottom
        // without leaving trailing messages occluded below the composer or showing btn-scroll-to-bottom.
        let backToSessionsBtn = app.buttons["btn-back-sessions"]
        XCTAssertTrue(
            backToSessionsBtn.waitForExistence(timeout: 5),
            "Back button must be available to return to Agents Home before re-entering long conversation"
        )
        backToSessionsBtn.tap()
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 6),
            "Returning from chat must show Agents Home with btn-sidebar"
        )
        XCTAssertTrue(
            waitForNonExistence(app.keyboards.firstMatch, timeout: 4),
            "Exiting conversation back to Home must collapse the software keyboard"
        )

        let markdownTableTurnReply = """
        全部 6 个冲突 PR 已同步至最新提交 `8e4be30`（`./scripts/verify.py` 4/4 全绿，`0` 警告）。

        | 顺序 | PR | `main` Commit | 核心冲突解决说明 |
        | :--- | :--- | :--- | :--- |
        | 1 | #130 | `85371b5` | 在 `CascadeChatViewController` 与 `AntigravityInteractiveUITests` 中保留主机在线态同步与多行富文本行高收敛。 |
        | 2 | #135 | `1eeedae` | 保留 `ConversationSyncStore` 远端取消置顶收敛与 `AgentsHomeViewController` 排序一致性。 |
        | 3 | #136 | `8e4be30` | 在 `CascadeChatScreen.kt` 与 `CascadeChatDomainStore` 中保留历史会话乐观发送气泡与发送后自动滚底。 |

        最终冷进入滚底验证完成-END：`[Gate 3-5]` 已全部通过，进入会话页必须直接停在最底部且不显示悬浮向下箭头。
        """

        for turn in 1...8 {
            server.injectPCMessage(
                cascadeId: "cid-sample-review",
                userText: "冷进入长对话滚底回归测试第 \(turn) 轮：校验 `[Gate 1]`、`[Gate 2.5]` 与 `AntigravityShared.xcframework` 多行富文本行高展开。",
                assistantReply: turn == 8
                    ? markdownTableTurnReply
                    : "第 \(turn) 轮状态更新：`[Gate 1]` Swift 6 XCTest 与 `[Gate 2.5]` KMP XCFramework 均已通过，正在执行 `[Gate 3-5]` 模拟器端到端验证并生成截图报告。"
            )
        }

        sidebarButton.tap()
        let reviewRowReenter = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(
            reviewRowReenter.waitForExistence(timeout: 6),
            "Conversation row must appear in Sidebar Drawer for re-entry verification"
        )
        reviewRowReenter.tap()
        XCTAssertTrue(
            navTitle.waitForExistence(timeout: 6),
            "Re-entering long conversation must push CascadeChatViewController"
        )

        let finalReenterPredicate = NSPredicate(
            format: "label CONTAINS[c] %@ OR value CONTAINS[c] %@",
            "最终冷进入滚底验证完成-END",
            "最终冷进入滚底验证完成-END"
        )
        let finalReenterElement = app.descendants(matching: .any)
            .matching(finalReenterPredicate)
            .firstMatch
        let finalReenterExists = finalReenterElement.waitForExistence(timeout: 12)
        XCTAssertTrue(
            finalReenterExists,
            "Entering a long rich-Markdown conversation MUST automatically scroll down so the very last message is materialized and visible"
        )
        let finalReenterFrame = finalReenterExists ? finalReenterElement.frame : .zero
        XCTAssertTrue(
            finalReenterExists && finalReenterFrame.height > 0 && finalReenterFrame.maxY > 0 && finalReenterFrame.minY < app.frame.height,
            "Very last message must be rendered inside the visible viewport on conversation entry (exists=\(finalReenterExists), got \(finalReenterFrame))"
        )
        XCTAssertTrue(
            waitForNonExistence(scrollToBottomButton, timeout: 4),
            "btn-scroll-to-bottom MUST NOT remain visible after entering a long historical conversation"
        )

        // 2f. Verify multi-line Markdown table renders with true wrapped row heights and zero vertical row overlap!
        let tableCard = app.descendants(matching: .any)["markdown-table-card"].firstMatch
        let tableHeader = app.descendants(matching: .any)["markdown-table-header"].firstMatch
        let tableRow0 = app.descendants(matching: .any)["markdown-table-row-0"].firstMatch
        let tableRow1 = app.descendants(matching: .any)["markdown-table-row-1"].firstMatch
        let tableRow2 = app.descendants(matching: .any)["markdown-table-row-2"].firstMatch
        XCTAssertTrue(tableCard.waitForExistence(timeout: 6), "Rendered GFM Markdown table card must exist")
        XCTAssertTrue(tableHeader.waitForExistence(timeout: 4), "Rendered Markdown table header must exist")
        XCTAssertTrue(tableRow0.waitForExistence(timeout: 4), "Rendered Markdown table row 0 must exist")
        XCTAssertTrue(tableRow1.waitForExistence(timeout: 4), "Rendered Markdown table row 1 must exist")
        XCTAssertTrue(tableRow2.waitForExistence(timeout: 4), "Rendered Markdown table row 2 must exist")
        attachScreenshot(named: "02f_Live_Markdown_Table_NoOverlap")

        let cardFrame = tableCard.frame
        let headerFrame = tableHeader.frame
        let row0Frame = tableRow0.frame
        let row1Frame = tableRow1.frame
        let row2Frame = tableRow2.frame

        XCTAssertLessThanOrEqual(
            cardFrame.maxX,
            app.frame.width + 1.0,
            "Markdown table card (\(cardFrame)) must not overflow portrait viewport width (\(app.frame.width))"
        )
        XCTAssertLessThanOrEqual(
            headerFrame.maxY,
            row0Frame.minY + 1.5,
            "Markdown table header (\(headerFrame)) must not overlap body row 0 (\(row0Frame))"
        )
        XCTAssertLessThanOrEqual(
            row0Frame.maxY,
            row1Frame.minY + 1.5,
            "Markdown table row 0 (\(row0Frame)) must not overlap body row 1 (\(row1Frame))"
        )
        XCTAssertLessThanOrEqual(
            row1Frame.maxY,
            row2Frame.minY + 1.5,
            "Markdown table row 1 (\(row1Frame)) must not overlap body row 2 (\(row2Frame))"
        )
        XCTAssertGreaterThanOrEqual(
            row0Frame.height,
            52.0,
            "Multi-line description table row 0 must expand vertically to fit wrapped lines instead of collapsing to 1 line (got \(row0Frame))"
        )
        XCTAssertGreaterThanOrEqual(
            row1Frame.height,
            52.0,
            "Multi-line description table row 1 must expand vertically to fit wrapped lines (got \(row1Frame))"
        )
        XCTAssertGreaterThanOrEqual(
            row2Frame.height,
            52.0,
            "Multi-line description table row 2 must expand vertically to fit wrapped lines (got \(row2Frame))"
        )

        // 2g. Switch to a Cloud VM conversation -> verify leading chat-env-badge switches to icon-only 'cloud' semantics
        backToSessionsBtn.tap()
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 6),
            "Returning from chat before Cloud badge check must show Agents Home with btn-sidebar"
        )
        sidebarButton.tap()
        let cloudRowAfterBack = app.buttons["drawer-conv-cid-arch-research"]
        XCTAssertTrue(
            cloudRowAfterBack.waitForExistence(timeout: 6),
            "Cloud VM conversation row must appear in Sidebar Drawer"
        )
        cloudRowAfterBack.tap()
        XCTAssertTrue(
            navTitle.waitForExistence(timeout: 6),
            "Tapping Cloud conversation row must push CascadeChatViewController"
        )
        let cloudEnvBadge = app.descendants(matching: .any)["chat-env-badge"].firstMatch
        XCTAssertTrue(
            cloudEnvBadge.waitForExistence(timeout: 5),
            "Cloud conversation header must render leading non-truncatable environment icon badge (chat-env-badge)"
        )
        XCTAssertEqual(
            cloudEnvBadge.value as? String,
            "cloud",
            "Cloud conversation header badge must advertise 'cloud' environment semantics"
        )
        XCTAssertGreaterThanOrEqual(cloudEnvBadge.frame.width, 20.0)
        XCTAssertLessThanOrEqual(cloudEnvBadge.frame.width, 36.0)
        XCTAssertTrue(
            app.descendants(matching: .any)["chat-header-cloud-divider"].firstMatch.waitForExistence(timeout: 5),
            "Cloud conversation header must render the subtle 1pt Periwinkle divider (chat-header-cloud-divider)"
        )
    }

    /// Domain: Sidebar Drawer Swipe Open/Close (`UE01B`) + Direct Project Collapse/Expand + Conversation Navigation & Left-Edge Swipe-Back.
    func testSidebarProjectCollapseAndConversationNavigationBack() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(
            serverPort: server.port,
            hostName: "devstation-mac-mini-local-swift-vapor"
        )

        let sidebarButton = app.buttons["btn-sidebar"]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 10))
        let hostPill = app.buttons["host-switcher-pill"]
        XCTAssertTrue(hostPill.waitForExistence(timeout: 6))
        let searchButton = app.buttons["btn-global-search"]
        XCTAssertTrue(searchButton.waitForExistence(timeout: 6))
        let heroGreeting = app.descendants(matching: .any)["home-hero-greeting"].firstMatch
        XCTAssertTrue(heroGreeting.waitForExistence(timeout: 6))

        // Verify a very long device hostname truncates inside the pill and never overlaps the top-left/top-right buttons
        XCTAssertTrue(sidebarButton.isHittable, "Left sidebar button must stay unhindered and tappable with a long host name")
        XCTAssertTrue(searchButton.isHittable, "Right global search button must stay unhindered and tappable with a long host name")
        XCTAssertLessThanOrEqual(
            sidebarButton.frame.maxX,
            hostPill.frame.minX + 1.0,
            "Host pill (\(hostPill.frame)) must not overlap left sidebar button (\(sidebarButton.frame))"
        )
        XCTAssertLessThanOrEqual(
            hostPill.frame.maxX,
            searchButton.frame.minX + 1.0,
            "Host pill (\(hostPill.frame)) must not overlap right search button (\(searchButton.frame))"
        )

        // Tap top-right global search trigger -> Liquid Glass search sheet opens & dismisses cleanly
        searchButton.tap()
        let globalSearchInput = app.descendants(matching: .any)["global-search-input"].firstMatch
        XCTAssertTrue(
            globalSearchInput.waitForExistence(timeout: 5),
            "Tapping btn-global-search must present the Liquid Glass Global Search sheet"
        )
        attachScreenshot(named: "01b_Live_Global_Search_Liquid_Glass")
        let closeSearchButton = app.buttons["btn-close-global-search"].firstMatch
        XCTAssertTrue(
            closeSearchButton.waitForExistence(timeout: 5),
            "Global Search sheet must surface circular Liquid Glass close button"
        )
        closeSearchButton.tap()
        XCTAssertTrue(
            waitForNonExistence(globalSearchInput, timeout: 5),
            "Tapping Liquid Glass close button must dismiss the Global Search sheet cleanly"
        )

        // Tap top-left sidebar trigger -> must animate open Sidebar Drawer; tap scrim -> must close cleanly
        let drawerPanel = app.descendants(matching: .any)["sidebar-drawer-panel"].firstMatch
        sidebarButton.tap()
        XCTAssertTrue(
            drawerPanel.waitForExistence(timeout: 5),
            "Tapping btn-sidebar must open the Sidebar Drawer"
        )
        let scrim = app.descendants(matching: .any)["sidebar-drawer-scrim"].firstMatch
        if scrim.waitForExistence(timeout: 2) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.94, dy: 0.5)).tap()
        } else {
            performSwipeCloseDrawer(in: app)
        }
        XCTAssertTrue(
            waitForNonExistence(drawerPanel, timeout: 5),
            "Tapping scrim must dismiss the Sidebar Drawer cleanly back to Home"
        )

        // 0. Swipe left-to-right from the left edge on Home -> must slide open Sidebar Drawer; swipe right-to-left -> must close it
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            drawerPanel.waitForExistence(timeout: 5),
            "Swiping left-to-right from the left edge on Home must slide open the Sidebar Drawer"
        )
        let reviewRow = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(reviewRow.waitForExistence(timeout: 12))

        performSwipeCloseDrawer(in: app)
        XCTAssertTrue(
            waitForNonExistence(drawerPanel, timeout: 5),
            "Swiping right-to-left on the open Sidebar Drawer must dismiss it back to Home"
        )

        // 1. Re-open Sidebar via edge swipe -> open Conversation -> verify top-left Back button & edge-swipe back return to Home
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(reviewRow.waitForExistence(timeout: 5))
        reviewRow.tap()
        let chatNavTitle = app.descendants(matching: .any)["chat-nav-title"].firstMatch
        XCTAssertTrue(chatNavTitle.waitForExistence(timeout: 6))
        let backToSessionsFromHomeChat = app.buttons["btn-back-sessions"]
        XCTAssertTrue(
            backToSessionsFromHomeChat.waitForExistence(timeout: 5),
            "Conversation page must display top-left Back button instead of drawer button"
        )
        XCTAssertFalse(
            sidebarButton.exists,
            "Conversation page must not display top-left drawer button"
        )
        backToSessionsFromHomeChat.tap()
        XCTAssertTrue(
            heroGreeting.waitForExistence(timeout: 5),
            "Tapping top-left Back button on Conversation page must return to Home"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["composer-queued-messages-strip"].exists,
            "Home composer must never display queued follow-up messages strip from conversation"
        )

        sidebarButton.tap()
        XCTAssertTrue(reviewRow.waitForExistence(timeout: 5))
        reviewRow.tap()
        XCTAssertTrue(backToSessionsFromHomeChat.waitForExistence(timeout: 5))
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            heroGreeting.waitForExistence(timeout: 5),
            "Swiping left-to-right from the left edge on Conversation page must pop back to Home"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["composer-queued-messages-strip"].exists,
            "Home composer must never display queued follow-up messages strip after swipe back"
        )

        sidebarButton.tap()
        XCTAssertTrue(
            drawerPanel.waitForExistence(timeout: 5),
            "Tapping btn-sidebar on Home must re-open the Sidebar Drawer"
        )

        // 2. Both the chevron toggle AND tapping the project header directly collapse/expand conversations (no Project Detail page)
        let projectToggle = app.buttons["btn-toggle-project-sample_app_ai"]
        XCTAssertTrue(
            projectToggle.waitForExistence(timeout: 5),
            "Non-empty project group in sidebar must expose collapse/expand toggle button"
        )
        projectToggle.tap()
        XCTAssertTrue(
            waitForNonExistence(reviewRow, timeout: 4),
            "Tapping project collapse toggle must hide project conversation rows"
        )
        let collapsedBadge = app.descendants(matching: .any)["project-collapsed-count-sample_app_ai"].firstMatch
        XCTAssertTrue(
            collapsedBadge.waitForExistence(timeout: 4),
            "Collapsed project header must display muted conversation count badge"
        )
        projectToggle.tap()
        XCTAssertTrue(
            reviewRow.waitForExistence(timeout: 4),
            "Tapping project collapse toggle a second time must expand project conversation rows back"
        )

        let projectHeader = app.buttons["project-header-sample_app_ai"]
        XCTAssertTrue(projectHeader.waitForExistence(timeout: 5))
        projectHeader.tap()
        XCTAssertTrue(
            waitForNonExistence(reviewRow, timeout: 4),
            "Tapping project header directly must collapse project conversation rows instead of opening a detail screen"
        )
        XCTAssertTrue(
            collapsedBadge.waitForExistence(timeout: 4),
            "Collapsed project header must show count badge after tapping project row"
        )
        XCTAssertTrue(
            drawerPanel.exists,
            "Sidebar drawer must stay open when collapsing/expanding a project row"
        )
        projectHeader.tap()
        XCTAssertTrue(
            reviewRow.waitForExistence(timeout: 4),
            "Tapping project header a second time must expand project conversation rows back"
        )

        // 3. Open tracking conversation from sidebar -> verify NOTIFY_USER content -> edge-swipe back to Home
        let trackingRow = app.buttons["drawer-conv-cid-sample-tracking"]
        XCTAssertTrue(trackingRow.waitForExistence(timeout: 5))
        trackingRow.tap()

        let backToSessionsButton = app.buttons["btn-back-sessions"]
        XCTAssertTrue(
            backToSessionsButton.waitForExistence(timeout: 5),
            "Tapping a conversation row in Sidebar must open CascadeChatViewController with back button"
        )
        XCTAssertTrue(app.descendants(matching: .any)["chat-nav-title"].firstMatch.label.contains("Sample App AI 事件梳理"))
        XCTAssertTrue(
            waitForTextContaining("已整理完冷启动", in: app, timeout: 5),
            "CORTEX_STEP_TYPE_NOTIFY_USER content must render in CascadeChatViewController"
        )
        attachScreenshot(named: "03_Opened_Live_Conversation_From_Sidebar")

        // 4. Verify simplified Antigravity Browser-aligned chat `...` menu (no redundant legacy actions)
        let chatMoreButton = app.buttons["btn-chat-more"]
        XCTAssertTrue(
            chatMoreButton.waitForExistence(timeout: 5),
            "Chat header must expose top-right overflow menu button"
        )
        chatMoreButton.tap()
        let overviewMenuItem = app.buttons["Conversation Overview"]
        XCTAssertTrue(
            overviewMenuItem.waitForExistence(timeout: 4),
            "Chat overflow menu must include Conversation Overview"
        )
        XCTAssertTrue(app.buttons["Rename"].exists, "Chat overflow menu must include Rename")
        XCTAssertTrue(app.buttons["Pin"].exists || app.buttons["Unpin"].exists, "Chat overflow menu must include Pin/Unpin")
        XCTAssertTrue(app.buttons["Archive"].exists || app.buttons["Unarchive"].exists, "Chat overflow menu must include Archive/Unarchive")
        XCTAssertTrue(app.buttons["Copy Conversation ID"].exists, "Chat overflow menu must include Copy Conversation ID")
        for removedTitle in [
            "Start Voice Mode",
            "Open Implementation Plan",
            "Review Turn Changes",
            "Rules & Skills",
            "Permissions",
            "Refresh Trajectory Steps",
        ] {
            XCTAssertFalse(
                app.buttons[removedTitle].exists,
                "Simplified chat overflow menu must not contain legacy item '\(removedTitle)'"
            )
        }
        // Toggle Pin -> reopen menu and verify it flips to Unpin, then open Overview sheet and close cleanly
        if app.buttons["Pin"].exists {
            app.buttons["Pin"].tap()
            XCTAssertTrue(waitForNonExistence(overviewMenuItem, timeout: 3))
            chatMoreButton.tap()
            XCTAssertTrue(
                app.buttons["Unpin"].waitForExistence(timeout: 4),
                "Tapping Pin in chat overflow menu must flip the action to Unpin"
            )
        }
        app.buttons["Conversation Overview"].tap()
        let overviewSheet = app.descendants(matching: .any)["sheet_conversation_overview"].firstMatch
        XCTAssertTrue(
            overviewSheet.waitForExistence(timeout: 5),
            "Tapping Conversation Overview in chat overflow menu must present Conversation Overview sheet"
        )
        app.buttons["Done"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(overviewSheet, timeout: 4))

        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            heroGreeting.waitForExistence(timeout: 5),
            "Edge-swipe back from Conversation must pop directly back to Home"
        )
    }

    /// Domain: Sidebar Drawer (`UE01B`) — Pinned section defaults expanded and collapses/expands via both chevron and header tap.
    func testSidebarPinnedSectionDefaultsExpandedAndSupportsCollapse() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE01B_SIDEBAR_DRAWER"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()

        let pinnedHeader = app.buttons["sidebar-section-pinned"]
        let pinnedToggle = app.buttons["btn-toggle-pinned"]
        let pinnedConvRow = app.buttons["drawer-conv-cas-release-checklist"]
        let pinnedCollapsedBadge = app.descendants(matching: .any)["sidebar-pinned-collapsed-count"].firstMatch

        XCTAssertTrue(pinnedHeader.waitForExistence(timeout: 8), "Pinned section header must exist in sidebar drawer")
        XCTAssertTrue(pinnedToggle.waitForExistence(timeout: 4), "Pinned section must expose collapse/expand chevron toggle")
        XCTAssertTrue(pinnedConvRow.waitForExistence(timeout: 4), "Pinned section must default to expanded")
        XCTAssertFalse(pinnedCollapsedBadge.exists, "Collapsed count badge must be hidden while Pinned is expanded")

        // Tap chevron toggle -> collapses Pinned section and shows count badge
        pinnedToggle.tap()
        XCTAssertTrue(
            waitForNonExistence(pinnedConvRow, timeout: 4),
            "Tapping Pinned collapse toggle must hide pinned conversation rows"
        )
        XCTAssertTrue(
            pinnedCollapsedBadge.waitForExistence(timeout: 4),
            "Collapsed Pinned header must display entry count badge"
        )

        // Tap chevron toggle again -> expands Pinned section back
        pinnedToggle.tap()
        XCTAssertTrue(
            pinnedConvRow.waitForExistence(timeout: 4),
            "Tapping Pinned collapse toggle a second time must expand pinned conversation rows back"
        )
        XCTAssertTrue(
            waitForNonExistence(pinnedCollapsedBadge, timeout: 4),
            "Expanding Pinned section must hide the collapsed count badge"
        )

        // Tap Pinned section header directly -> also collapses and expands cleanly
        pinnedHeader.tap()
        XCTAssertTrue(
            waitForNonExistence(pinnedConvRow, timeout: 4),
            "Tapping Pinned section header directly must collapse pinned conversation rows"
        )
        XCTAssertTrue(
            pinnedCollapsedBadge.waitForExistence(timeout: 4),
            "Collapsed Pinned header must show count badge after tapping header"
        )

        pinnedHeader.tap()
        XCTAssertTrue(
            pinnedConvRow.waitForExistence(timeout: 4),
            "Tapping Pinned section header a second time must expand pinned conversation rows back"
        )
    }

    /// Domain: Host Reachability / Offline Recovery + Settings (`UE15`) Copyright & Language.
    func testOfflineHostRecoveryAndSettingsAttribution() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)

        let hostPill = app.buttons["host-switcher-pill"]
        XCTAssertTrue(hostPill.waitForExistence(timeout: 12))
        XCTAssertTrue(
            waitForTextContaining("MacBook-Pro-Live", in: app, timeout: 6),
            "Initial online host pill must display MacBook-Pro-Live"
        )

        // 1. Simulate Desktop / Bridge going offline -> verify top pill shows Offline, then auto-recover!
        server.setSimulatedOffline(true)
        XCTAssertTrue(
            waitForTextContaining("MacBook-Pro-Live · Offline", in: app, timeout: 18),
            "Top host switcher pill must transition to '<hostname> · Offline' when Desktop goes offline"
        )
        attachScreenshot(named: "03b_Offline_Host_And_Cloud_Project")

        server.setSimulatedOffline(false)
        XCTAssertTrue(
            waitForTextContaining("MacBook-Pro-Live", in: app, timeout: 18),
            "App must automatically reconnect and restore online status when Desktop returns"
        )

        // 1b. Verify Host Switcher menu shows "All Hosts (Cloud & Local)" and hides "Host & Pairing Settings" once paired
        hostPill.tap()
        let allHostsOption = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label == %@", "All Hosts (Cloud & Local)"))
            .firstMatch
        XCTAssertTrue(
            allHostsOption.waitForExistence(timeout: 5),
            "Host switcher menu must display 'All Hosts (Cloud & Local)'"
        )
        let pairingSettingsOption = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS[c] %@", "Host & Pairing Settings"))
            .firstMatch
        XCTAssertFalse(
            pairingSettingsOption.exists,
            "Host switcher menu must not display 'Host & Pairing Settings' once a backend is already paired"
        )
        allHostsOption.tap()
        _ = waitForNonExistence(allHostsOption, timeout: 3)
        RunLoop.current.run(until: Date().addingTimeInterval(0.35))

        // 2. Open Sidebar -> Settings (`UE15`) -> verify Copyright / Trademark attribution & Language switcher
        let sidebarButton = app.buttons["btn-sidebar"]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 5))
        let settingsNav = app.buttons["drawer-nav-settings"]
        for _ in 0..<2 {
            sidebarButton.tap()
            if settingsNav.waitForExistence(timeout: 4) { break }
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()

        let langZhButton = app.buttons["btn-lang-zh-Hans"]
        scrollUntilHittable(langZhButton, in: app, maxSwipes: 4)
        XCTAssertTrue(langZhButton.waitForExistence(timeout: 5), "Settings must render Language switcher")
        langZhButton.tap()
        XCTAssertTrue(
            waitForTextContaining("设置", in: app, timeout: 5),
            "Tapping 简体中文 must immediately update Settings title to 设置 without app restart"
        )
        XCTAssertTrue(
            waitForTextContaining("语言", in: app, timeout: 5),
            "Tapping 简体中文 must immediately update Language section label to 语言"
        )
        attachScreenshot(named: "03c_Settings_Chinese_Realtime")

        let copyrightCard = app.descendants(matching: .any)["card-about-copyright"].firstMatch
        scrollUntilHittable(copyrightCard, in: app, maxSwipes: 8)
        XCTAssertTrue(
            copyrightCard.waitForExistence(timeout: 5),
            "Settings screen must render card-about-copyright"
        )
        XCTAssertTrue(
            waitForTextContaining("PocketIon", in: app, timeout: 5),
            "Settings screen must display PocketIon display name in About & Copyright card"
        )
        XCTAssertTrue(
            waitForTextContaining("Google LLC", in: app, timeout: 5),
            "Settings screen must display Google LLC App Icon & Trademark copyright attribution"
        )

        // Restore English so subsequent tests start cleanly in the default English locale
        let langEnButton = app.buttons["btn-lang-en"]
        scrollUntilHittable(langEnButton, in: app, maxSwipes: 8)
        XCTAssertTrue(langEnButton.waitForExistence(timeout: 5), "Settings must render English language toggle")
        langEnButton.tap()
        XCTAssertTrue(
            waitForTextContaining("Settings", in: app, timeout: 5),
            "Tapping English must immediately restore Settings title"
        )
        XCTAssertTrue(
            waitForTextContaining("Language", in: app, timeout: 5),
            "Tapping English must immediately restore Language label"
        )
    }

    /// Domain: Automations (`UE06`) — 'Create with Prompt' unsent draft flow & '+ New' entry points via Sidebar Drawer.
    func testAutomationsCreateWithPromptDraftFlow() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)

        let sidebarButton = app.buttons["btn-sidebar"]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 12))
        sidebarButton.tap()

        let automationsNav = app.buttons["drawer-nav-automations"]
        XCTAssertTrue(automationsNav.waitForExistence(timeout: 5))
        automationsNav.tap()

        let createWithPromptButton = app.buttons["btn-empty-agent-automation"]
        XCTAssertTrue(
            createWithPromptButton.waitForExistence(timeout: 6),
            "Automations empty state must render 'Create with Prompt' button"
        )
        XCTAssertTrue(
            createWithPromptButton.label.contains("Create with Prompt"),
            "Create with Prompt button copy must match PC reference"
        )
        let newAutomationButton = app.buttons["btn-empty-new-automation"]
        XCTAssertTrue(
            newAutomationButton.waitForExistence(timeout: 5),
            "Automations empty state must render '+ New' button"
        )
        XCTAssertTrue(
            newAutomationButton.label.contains("New"),
            "New automation button copy must match PC reference"
        )
        XCTAssertFalse(
            app.buttons["btn-create-automation-inline"].exists,
            "Live Automations screen must not render the redundant inline Create bar alongside Create with Prompt and + New"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["automation-prompt-input"].exists,
            "Live Automations screen must not render the redundant inline prompt input bar"
        )

        let filterMenuButton = app.buttons["btn-automations-filter"]
        XCTAssertTrue(
            filterMenuButton.waitForExistence(timeout: 5),
            "Automations top-right filter menu button must exist"
        )
        filterMenuButton.tap()
        let scheduledMenuItem = app.buttons["Scheduled"]
        XCTAssertTrue(
            scheduledMenuItem.waitForExistence(timeout: 3),
            "Filter menu must display section filter options"
        )
        XCTAssertFalse(
            app.buttons["Refresh Automations"].exists,
            "Top-right Automations menu must not contain 'Refresh Automations' (pull-to-refresh replaces it)"
        )
        XCTAssertFalse(
            app.staticTexts["Refresh Automations"].exists,
            "Top-right Automations menu must not display 'Refresh Automations' label"
        )
        // Dismiss the filter menu and verify pull-to-refresh reloads automations even in the empty state.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.12, dy: 0.85)).tap()
        let menuDismissDeadline = Date().addingTimeInterval(2.0)
        while scheduledMenuItem.exists && Date() < menuDismissDeadline {
            Thread.sleep(forTimeInterval: 0.1)
        }
        let refreshCountBeforePull = server.automationsRefreshRequestCount()
        let pullStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55))
        let pullEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.92))
        pullStart.press(forDuration: 0.05, thenDragTo: pullEnd)
        let pullDeadline = Date().addingTimeInterval(6.0)
        while server.automationsRefreshRequestCount() <= refreshCountBeforePull && Date() < pullDeadline {
            Thread.sleep(forTimeInterval: 0.15)
        }
        XCTAssertGreaterThan(
            server.automationsRefreshRequestCount(),
            refreshCountBeforePull,
            "Pull-to-refresh on Automations must reload automations from the host"
        )

        createWithPromptButton.tap()
        let workflowChip = app.buttons["composer-workflow-chip"]
        XCTAssertTrue(
            workflowChip.waitForExistence(timeout: 5),
            "Draft composer must display the removable 'automation' workflow chip"
        )
        let draftCard = app.descendants(matching: .any)["chat-pending-draft-card"].firstMatch
        XCTAssertTrue(
            draftCard.waitForExistence(timeout: 5),
            "Create with Prompt must show the unsent draft card rather than immediately sending /automation"
        )
        XCTAssertFalse(
            app.buttons["btn-stop-turn"].exists,
            "Create with Prompt must NOT immediately start streaming before user taps Send"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["chat-inline-working-indicator"].firstMatch.exists,
            "Create with Prompt must NOT immediately start agent execution"
        )
        attachScreenshot(named: "03d_Automations_CreateWithPrompt_Draft")

        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            createWithPromptButton.waitForExistence(timeout: 5),
            "Navigating back from an unsent Create with Prompt draft must return cleanly to Automations"
        )
    }

    /// Domain: New Conversation Home (`UE01`) + Unified ChatComposerView (`UE07`) -> Live `StartCascade` + `SendUserCascadeMessage` round-trip.
    func testComposeFABStartCascadeAndStreamedReply() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)

        let heroGreeting = app.descendants(matching: .any)["home-hero-greeting"].firstMatch
        XCTAssertTrue(heroGreeting.waitForExistence(timeout: 12))

        // 1. Verify legacy Planning/Fast pill & /btw clutter are completely absent from the unified composer
        XCTAssertFalse(app.descendants(matching: .any)["composer-pill-mode"].firstMatch.exists, "Legacy Planning/Fast pill must not appear")
        XCTAssertFalse(app.descendants(matching: .any)["composer-btn-btw"].firstMatch.exists, "Legacy /btw pill must not appear above input")
        XCTAssertFalse(app.descendants(matching: .any)["composer-btn-attach-file"].firstMatch.exists, "Legacy Attach pill must not appear above input")

        // 2. Verify unified UE v2.1 composer controls: `+`, Model+Effort, `🛡 Default`, `mic`, `→`
        let addContextButton = app.descendants(matching: .any)["composer-btn-add-context"].firstMatch
        XCTAssertTrue(addContextButton.waitForExistence(timeout: 5))
        // Tap `+` to verify AddContextSheetView presents & dismisses cleanly without freezing iOS presentation host
        addContextButton.tap()
        let closeAddContextButton = app.buttons["btn-close-add-context"].firstMatch
        XCTAssertTrue(
            closeAddContextButton.waitForExistence(timeout: 5),
            "Tapping composer '+' button must present AddContextSheetView responsively without freezing"
        )
        closeAddContextButton.tap()
        XCTAssertTrue(app.buttons["composer-pill-model"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["composer-pill-permissions"].waitForExistence(timeout: 5))
        let micButton = app.buttons["composer-btn-mic"]
        XCTAssertTrue(micButton.waitForExistence(timeout: 5))
        // Tap composer mic button to exercise real VoiceInputManager (Speech/Mic TCC + AVAudioSession/AVAudioEngine)
        // and verify Swift 6 isolation & audio-format guards never crash on tap.
        defer {
            dismissSpringboardAlerts(maxRounds: 1, firstAlertTimeout: 0.5, subsequentTimeout: 0.5)
        }
        micButton.tap()
        dismissSpringboardAlerts(maxRounds: 2, firstAlertTimeout: 1.5, subsequentTimeout: 1.0)
        RunLoop.current.run(until: Date().addingTimeInterval(0.4))
        XCTAssertEqual(app.state, .runningForeground, "Tapping composer mic button must never crash PocketIon")
        let voiceStopButton = app.buttons["composer-btn-voice-stop"]
        let voiceCancelButton = app.buttons["composer-btn-voice-cancel"]
        XCTAssertTrue(
            micButton.waitForExistence(timeout: 5) || voiceStopButton.exists || voiceCancelButton.exists,
            "Composer voice controls must stay responsive after tapping voice"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["composer-voice-listening-bar"].firstMatch.exists,
            "Tapping mic must not show Listening / Auto language switcher bar above composer"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["composer-voice-language-menu"].firstMatch.exists,
            "Tapping mic must not display Auto language picker chip in composer"
        )
        if voiceCancelButton.exists {
            voiceCancelButton.tap()
            XCTAssertTrue(micButton.waitForExistence(timeout: 5), "Cancelling dictation must restore idle composer toolbar")
        } else if voiceStopButton.exists {
            voiceStopButton.tap()
            XCTAssertTrue(micButton.waitForExistence(timeout: 5), "Stopping dictation must restore idle composer toolbar")
        } else if micButton.label == "Stop dictation" {
            micButton.tap()
        }
        let voiceErrorBanner = app.descendants(matching: .any)["composer-voice-error"].firstMatch
        if voiceErrorBanner.exists {
            voiceErrorBanner.tap()
        }
        let sendButton = app.buttons["composer-btn-send"]
        XCTAssertTrue(sendButton.waitForExistence(timeout: 5))
        XCTAssertFalse(sendButton.isEnabled, "Send button must stay disabled when draft text is empty")
        XCTAssertFalse(
            app.buttons["home-runtime-toggle"].exists,
            "Redundant top-right cloud/local toggle button must not appear in Home composer"
        )

        // Initial cloud project (`venciallee/iOSAntigravity`) must open Remote Permissions without local-only Auto mode
        let homePermPill = app.buttons["composer-pill-permissions"]
        XCTAssertTrue(homePermPill.waitForExistence(timeout: 5))
        XCTAssertTrue(
            waitForAccessibilityValue(homePermPill, equals: "turbo", timeout: 4),
            "Initial cloud project composer permissions icon must reflect Turbo preset (got '\(String(describing: homePermPill.value))')"
        )
        homePermPill.tap()
        XCTAssertTrue(
            app.buttons["permission-row-turbo"].waitForExistence(timeout: 5),
            "Initial cloud project must display Remote Permissions presets"
        )
        XCTAssertFalse(
            app.buttons["permission-row-auto"].exists,
            "Cloud project Remote Permissions must not expose local-only Auto mode"
        )
        let homePermDone = app.buttons["btn-permissions-done"]
        XCTAssertTrue(homePermDone.waitForExistence(timeout: 5))
        homePermDone.tap()

        // Switching to "No Project" must hide branch selector, then switching to local project `sample_app_ai` restores it & exposes Auto permission mode
        let projectSelector = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(projectSelector.waitForExistence(timeout: 5))
        projectSelector.tap()
        let noProjectOption = app.buttons["No Project"].firstMatch
        XCTAssertTrue(noProjectOption.waitForExistence(timeout: 5), "'No Project' must appear in Home project selector menu")
        noProjectOption.tap()
        let homeBranchSelector = app.descendants(matching: .any)["home-branch-selector"].firstMatch
        XCTAssertTrue(
            waitForNonExistence(homeBranchSelector, timeout: 4),
            "Selecting 'No Project' must hide home-branch-selector"
        )

        projectSelector.tap()
        let localProjectOption = app.buttons["sample_app_ai"].firstMatch
        XCTAssertTrue(localProjectOption.waitForExistence(timeout: 5), "Local project sample_app_ai must appear in project selector menu")
        localProjectOption.tap()
        XCTAssertTrue(
            homeBranchSelector.waitForExistence(timeout: 4),
            "Selecting a named project must restore home-branch-selector"
        )

        XCTAssertTrue(homePermPill.waitForExistence(timeout: 5))
        XCTAssertTrue(
            waitForAccessibilityValue(homePermPill, equals: "default", timeout: 4),
            "Switching to a local project must update composer permissions icon state to Default (got '\(String(describing: homePermPill.value))')"
        )
        homePermPill.tap()
        let homeAutoRow = app.buttons["permission-row-auto"]
        XCTAssertTrue(
            homeAutoRow.waitForExistence(timeout: 5),
            "Selecting a local project on Home must expose permission-row-auto in PermissionsSheetView"
        )
        homeAutoRow.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(homeAutoRow, timeout: 4),
            "Tapping permission-row-auto on a local project must select Auto mode"
        )
        XCTAssertTrue(homePermDone.waitForExistence(timeout: 5))
        homePermDone.tap()
        XCTAssertTrue(
            homePermPill.waitForExistence(timeout: 5),
            "Composer permissions pill must remain visible after closing local Permissions sheet"
        )
        XCTAssertTrue(
            waitForAccessibilityValue(homePermPill, equals: "auto", timeout: 4),
            "Selecting Auto in PermissionsSheetView must immediately update composer permissions icon state (got '\(String(describing: homePermPill.value))')"
        )

        // 2b. Verify Claude-style native Model bottom sheet & in-sheet Usage sub-page drill-down
        let modelPill = app.buttons["composer-pill-model"]
        XCTAssertTrue(modelPill.waitForExistence(timeout: 5))
        modelPill.tap()
        let modelSheet = app.descendants(matching: .any)["model-picker-sheet"].firstMatch
        XCTAssertTrue(
            modelSheet.waitForExistence(timeout: 5),
            "Tapping composer-pill-model must open the Claude-style native Model bottom sheet"
        )
        attachScreenshot(named: "04a1_Live_Model_Sheet_Claude_Style")

        let viewUsageButton = app.buttons["btn-view-usage"].firstMatch
        XCTAssertTrue(viewUsageButton.waitForExistence(timeout: 5), "Model sheet must show View Usage trigger")
        if !viewUsageButton.isHittable {
            modelSheet.swipeUp()
        }
        viewUsageButton.tap()
        let usagePage = app.descendants(matching: .any)["model-usage-page"].firstMatch
        XCTAssertTrue(
            usagePage.waitForExistence(timeout: 5),
            "Tapping View Usage must drill into the spacious in-sheet Usage page with Gemini and Claude/GPT pools"
        )
        XCTAssertTrue(app.descendants(matching: .any)["usage-gemini-weekly"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(app.descendants(matching: .any)["usage-gemini-5h"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(app.descendants(matching: .any)["usage-partner-weekly"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(app.descendants(matching: .any)["usage-partner-5h"].firstMatch.waitForExistence(timeout: 4))
        attachScreenshot(named: "04a2_Live_Model_Usage_Subpage")

        let usageBackButton = app.buttons["btn-usage-back"].firstMatch
        XCTAssertTrue(usageBackButton.waitForExistence(timeout: 5))
        usageBackButton.tap()
        XCTAssertTrue(
            waitForNonExistence(usagePage, timeout: 4),
            "Tapping < Model must return cleanly from Usage sub-page to the Model list"
        )

        let highEffortChip = app.buttons["effort-chip-high"].firstMatch
        XCTAssertTrue(highEffortChip.waitForExistence(timeout: 5))
        highEffortChip.tap()

        let modelDoneButton = app.buttons["btn-model-done"].firstMatch
        XCTAssertTrue(modelDoneButton.waitForExistence(timeout: 5))
        modelDoneButton.tap()
        XCTAssertTrue(
            waitForNonExistence(modelSheet, timeout: 4),
            "Tapping Done on the Model bottom sheet must dismiss it cleanly"
        )

        attachScreenshot(named: "04a_Live_Composer_Idle_Claude_Style")

        // 3. Typing `@` on Home must float Mention Context ABOVE the project/branch header without pushing branch info upward
        let composerInput = app.descendants(matching: .any)["composer-text-input"].firstMatch
        XCTAssertTrue(composerInput.waitForExistence(timeout: 5))
        let branchSelector = app.descendants(matching: .any)["home-branch-selector"].firstMatch
        let hostSwitcherPill = app.descendants(matching: .any)["host-switcher-pill"].firstMatch
        XCTAssertTrue(branchSelector.waitForExistence(timeout: 5))
        XCTAssertTrue(hostSwitcherPill.waitForExistence(timeout: 5))

        composerInput.tap()
        RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        let branchMinYBeforeMention = branchSelector.frame.minY

        composerInput.typeText("@")
        let mentionPopup = app.descendants(matching: .any)["composer-mention-popup"].firstMatch
        XCTAssertTrue(
            mentionPopup.waitForExistence(timeout: 5),
            "Typing '@' in Home composer must present floating composer-mention-popup"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        let mentionFrame = mentionPopup.frame
        let branchFrameAfterMention = branchSelector.frame
        let topBarMaxY = hostSwitcherPill.frame.maxY
        attachScreenshot(named: "04a3_Live_Home_Mention_Popup_Above_Branch")

        XCTAssertLessThanOrEqual(
            mentionFrame.maxY,
            branchFrameAfterMention.minY + 4,
            "Floating @ mention popup (maxY=\(mentionFrame.maxY)) must sit above home-branch-selector (minY=\(branchFrameAfterMention.minY)) instead of pushing branch info upward"
        )
        XCTAssertLessThanOrEqual(
            abs(branchFrameAfterMention.minY - branchMinYBeforeMention),
            12,
            "Typing '@' must not push home-branch-selector upward (before=\(branchMinYBeforeMention), after=\(branchFrameAfterMention.minY))"
        )
        XCTAssertGreaterThanOrEqual(
            mentionFrame.minY,
            topBarMaxY - 4,
            "Floating @ mention popup (minY=\(mentionFrame.minY)) must stay below top navigation bar (maxY=\(topBarMaxY))"
        )

        let mentionDismiss = app.buttons["composer-mention-dismiss"].firstMatch
        XCTAssertTrue(mentionDismiss.waitForExistence(timeout: 4))
        mentionDismiss.tap()
        XCTAssertTrue(
            waitForNonExistence(mentionPopup, timeout: 4),
            "Tapping dismiss on @ mention popup must close it cleanly"
        )
        composerInput.typeText(XCUIKeyboardKey.delete.rawValue)

        // 4. Typing enables Send button and dispatches StartCascade + SendUserCascadeMessage
        composerInput.typeText("Verify live Simulator tap and send")

        XCTAssertTrue(
            sendButton.waitForExistence(timeout: 5) && sendButton.isEnabled,
            "Typing into the composer must enable the Send button"
        )
        attachScreenshot(named: "04b_Live_Composer_Typing_Send_Morph")
        sendButton.tap()

        XCTAssertTrue(
            waitForTextContaining("收到来自 iOS 真模拟器的实时指令", in: app, timeout: 20),
            "Sending a message in Composer must dispatch StartCascade + SendUserCascadeMessage and render streamed reply"
        )
        XCTAssertTrue(
            app.buttons["btn-user-copy-0"].waitForExistence(timeout: 5),
            "Live user prompt bubble must render Remote Control Copy footer action"
        )
        let revertButton = app.buttons["btn-user-revert-0"]
        XCTAssertTrue(
            revertButton.waitForExistence(timeout: 5),
            "Live user prompt bubble must render Remote Control Revert footer action"
        )
        XCTAssertTrue(
            app.buttons["btn-assistant-copy-1"].waitForExistence(timeout: 5),
            "Completed assistant reply must render Remote Control Copy footer action"
        )
        let thumbsUp = app.buttons["btn-assistant-thumbs-up-1"]
        let thumbsDown = app.buttons["btn-assistant-thumbs-down-1"]
        XCTAssertTrue(
            thumbsUp.waitForExistence(timeout: 5),
            "Completed assistant reply must render Remote Control Thumbs Up action"
        )
        XCTAssertTrue(
            thumbsDown.waitForExistence(timeout: 5),
            "Completed assistant reply must render Remote Control Thumbs Down action"
        )

        // Tap Thumbs Up -> selects positive, shows confirmation toast, dispatches RecordAnalyticsEvent
        thumbsUp.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["toast-assistant-feedback-1"].firstMatch.waitForExistence(timeout: 4),
            "Tapping Thumbs Up must show the confirmation toast"
        )
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) { (thumbsUp.value as? String) == "selected" },
            "Thumbs Up accessibility value must become selected"
        )
        let positiveDispatched = waitUntilCondition(timeout: 4.0) {
            server.feedbackEventsSnapshot().contains {
                $0["eventName"] == "agent_response_feedback_submitted" && $0["feedbackKind"] == "positive"
            }
        }
        XCTAssertTrue(positiveDispatched, "Thumbs Up must dispatch RecordAnalyticsEvent(feedbackKind: positive)")

        // Tap Thumbs Down -> switches selection & dispatches negative feedback
        thumbsDown.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) {
                (thumbsDown.value as? String) == "selected" && (thumbsUp.value as? String) == "unselected"
            },
            "Tapping Thumbs Down must switch selection from positive to negative"
        )
        let negativeDispatched = waitUntilCondition(timeout: 4.0) {
            server.feedbackEventsSnapshot().contains {
                $0["eventName"] == "agent_response_feedback_submitted" && $0["feedbackKind"] == "negative"
            }
        }
        XCTAssertTrue(negativeDispatched, "Thumbs Down must dispatch RecordAnalyticsEvent(feedbackKind: negative)")

        // Tap Thumbs Down again -> clears selection
        thumbsDown.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) { (thumbsDown.value as? String) == "unselected" },
            "Re-tapping Thumbs Down must clear selection"
        )
        attachScreenshot(named: "04_Live_Composed_And_Streamed_Reply")

        // Verify tapping Revert presents the native adaptive Confirm Undo sheet with file-changes toggle,
        // Cancel, and destructive Revert actions.
        revertButton.tap()
        let revertConfirmBtn = app.buttons["btn-confirm-user-revert"]
        XCTAssertTrue(
            revertConfirmBtn.waitForExistence(timeout: 5),
            "Tapping Revert must present the Confirm Undo sheet with destructive Revert action"
        )
        let revertCancelBtn = app.buttons["btn-cancel-user-revert"].firstMatch
        let revertFilesToggle = app.switches["toggle-revert-files"].firstMatch
        XCTAssertTrue(revertCancelBtn.exists, "Confirm Undo sheet must include Cancel action")
        XCTAssertTrue(revertFilesToggle.waitForExistence(timeout: 3), "Confirm Undo sheet must include Revert file changes toggle")
        attachScreenshot(named: "04c_Live_Revert_Confirmation_Sheet")
        revertCancelBtn.tap()
        XCTAssertTrue(
            waitForNonExistence(revertConfirmBtn, timeout: 5),
            "Tapping Cancel must dismiss the Confirm Undo sheet"
        )
    }

    /// Domain: Flattened Settings (`UE15`: Appearance `System`/`Dark`/`Light`, Default Permissions 4 presets,
    /// Notifications toggles), lightweight Chat Permissions sync, and Customizations (`UE14`).
    func testAppearanceModeSwitchingLightAndDarkInSettingsAndChat() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)

        let sidebarButton = app.buttons["btn-sidebar"]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 12))

        // 1. Open Sidebar -> Settings (`UE15`) and verify Appearance Mode controls exist
        sidebarButton.tap()
        let settingsNav = app.buttons["drawer-nav-settings"]
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()

        let appearanceCard = app.descendants(matching: .any)["card-appearance-mode"].firstMatch
        scrollUntilHittable(appearanceCard, in: app, avoidBottomInset: 40)
        XCTAssertTrue(
            appearanceCard.waitForExistence(timeout: 6),
            "Settings must render card-appearance-mode"
        )

        let systemButton = app.buttons["appearance-mode-system"]
        let darkButton = app.buttons["appearance-mode-dark"]
        let lightButton = app.buttons["appearance-mode-light"]
        XCTAssertTrue(systemButton.waitForExistence(timeout: 5), "appearance-mode-system must exist in Settings")
        XCTAssertTrue(darkButton.waitForExistence(timeout: 5), "appearance-mode-dark must exist in Settings")
        XCTAssertTrue(lightButton.waitForExistence(timeout: 5), "appearance-mode-light must exist in Settings")
        XCTAssertFalse(app.buttons["theme-preset-obsidian"].exists, "Theme swatch presets must not render in Settings")
        XCTAssertFalse(app.buttons["theme-preset-nord"].exists, "Theme swatch presets must not render in Settings")
        XCTAssertFalse(app.buttons["theme-preset-everforest"].exists, "Theme swatch presets must not render in Settings")

        // 2. Switch to Light Mode in Settings
        scrollUntilHittable(lightButton, in: app, avoidBottomInset: 40)
        lightButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(lightButton, timeout: 4),
            "Tapping appearance-mode-light must select Light Mode in Settings"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06a_Settings_Light_Mode")

        // 3. Verify Default Permissions (4 presets) and select Auto
        let permissionsAutoButton = app.buttons["settings-permission-auto"]
        scrollUntilHittable(permissionsAutoButton, in: app, maxSwipes: 6, avoidBottomInset: 40)
        XCTAssertTrue(
            permissionsAutoButton.waitForExistence(timeout: 5),
            "Settings must render settings-permission-auto row"
        )
        permissionsAutoButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(permissionsAutoButton, timeout: 4),
            "Tapping settings-permission-auto must select Auto in Settings"
        )

        // 4. Verify Notifications card renders both real switches
        let notificationsToggle = app.descendants(matching: .any)["toggle-notifications-enabled"].firstMatch
        scrollUntilHittable(notificationsToggle, in: app, maxSwipes: 6, avoidBottomInset: 40)
        XCTAssertTrue(
            notificationsToggle.waitForExistence(timeout: 5),
            "Settings must render toggle-notifications-enabled"
        )
        XCTAssertTrue(
            app.descendants(matching: .any)["toggle-notifications-suppress-manual-stop"].firstMatch.waitForExistence(timeout: 4),
            "Settings must render toggle-notifications-suppress-manual-stop"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06b_Settings_Permissions_And_Notifications")

        // 5. Switch to Dark Mode and back to Light Mode
        scrollUntilHittable(darkButton, in: app, maxSwipes: 6, avoidBottomInset: 40)
        darkButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(darkButton, timeout: 4),
            "Tapping appearance-mode-dark must select Dark Mode in Settings"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06c_Settings_Dark_Mode")

        scrollUntilHittable(lightButton, in: app, avoidBottomInset: 40)
        lightButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(lightButton, timeout: 4),
            "Tapping appearance-mode-light must switch back to Light Mode"
        )

        // 6. Navigate back from Settings via top-left Liquid Glass Back button (never X close) -> Open Sidebar -> Open Cascade Chat in Light Mode and verify Permissions sync
        let settingsBackBtn = app.buttons["btn-settings-back"]
        XCTAssertTrue(
            settingsBackBtn.waitForExistence(timeout: 5),
            "Pushed Settings screen must render floating top-left Liquid Glass back button (btn-settings-back)"
        )
        XCTAssertFalse(
            app.buttons["btn-settings-close"].exists,
            "Settings must use a secondary Back button rather than a top-right X close button"
        )
        XCTAssertTrue(
            settingsBackBtn.isHittable,
            "Pinned Liquid Glass back button in Settings must remain hittable without scrolling back to top"
        )
        settingsBackBtn.tap()

        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 5))
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06d_AgentsHome_Light_Mode")

        sidebarButton.tap()
        let reviewRow = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(reviewRow.waitForExistence(timeout: 6))
        reviewRow.tap()

        XCTAssertTrue(
            waitForTextContaining("已完成 Sample Tag 模块审查", in: app, timeout: 6),
            "Cascade Chat messages must render cleanly in Light Mode"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06e_CascadeChat_Light_Mode")

        // 7. Open Permissions sheet from composer permission icon and verify Auto synced from Settings, then switch to Turbo
        let composerPermPill = app.buttons["composer-pill-permissions"]
        XCTAssertTrue(composerPermPill.waitForExistence(timeout: 5), "Cascade Chat must render composer-pill-permissions")
        XCTAssertTrue(
            waitForAccessibilityValue(composerPermPill, equals: "auto", timeout: 4),
            "Cascade Chat composer permissions icon must reflect Auto synced from Settings (got '\(String(describing: composerPermPill.value))')"
        )
        composerPermPill.tap()

        let chatAutoRow = app.buttons["permission-row-auto"]
        XCTAssertTrue(
            chatAutoRow.waitForExistence(timeout: 5),
            "PermissionsSheetView must render permission-row-auto"
        )
        XCTAssertTrue(
            waitForAppearanceOptionSelected(chatAutoRow, timeout: 4),
            "Selecting Auto in Settings must sync directly to Chat PermissionsSheetView"
        )
        let chatTurboRow = app.buttons["permission-row-turbo"]
        XCTAssertTrue(chatTurboRow.waitForExistence(timeout: 5))
        chatTurboRow.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(chatTurboRow, timeout: 4),
            "Tapping permission-row-turbo in Chat must select Turbo mode"
        )
        let permissionsDoneButton = app.buttons["btn-permissions-done"]
        XCTAssertTrue(permissionsDoneButton.waitForExistence(timeout: 5))
        permissionsDoneButton.tap()
        XCTAssertTrue(composerPermPill.waitForExistence(timeout: 5))
        XCTAssertTrue(
            waitForAccessibilityValue(composerPermPill, equals: "turbo", timeout: 4),
            "Changing permissions to Turbo in Chat must immediately update composer permissions icon state (got '\(String(describing: composerPermPill.value))')"
        )

        // 8. Tap Back to return to Home -> open Sidebar -> Settings and restore Default permission & System appearance mode
        let chatBackButton = app.buttons["btn-back-sessions"]
        XCTAssertTrue(chatBackButton.waitForExistence(timeout: 5))
        chatBackButton.tap()
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 5))
        sidebarButton.tap()
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()

        let permissionsDefaultButton = app.buttons["settings-permission-default"]
        scrollUntilHittable(permissionsDefaultButton, in: app, maxSwipes: 6, avoidBottomInset: 40)
        XCTAssertTrue(permissionsDefaultButton.waitForExistence(timeout: 5))
        permissionsDefaultButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(permissionsDefaultButton, timeout: 4),
            "Restoring Default permission must mark settings-permission-default as selected"
        )

        scrollUntilHittable(systemButton, in: app, maxSwipes: 6, avoidBottomInset: 40)
        XCTAssertTrue(systemButton.waitForExistence(timeout: 5))
        systemButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(systemButton, timeout: 4),
            "Restoring System appearance mode must mark appearance-mode-system as selected"
        )

        // 9. Verify native iOS left-edge AND content-area right-swipe pop pushed Settings back to Home
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 5),
            "Left-edge interactive swipe-back on pushed Settings must pop cleanly back to Agents Home"
        )

        sidebarButton.tap()
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()
        XCTAssertTrue(
            settingsBackBtn.waitForExistence(timeout: 5),
            "Re-opening Settings from Sidebar must display pushed Settings screen"
        )
        // Wait for both the NavigationStack push and sidebar drawer close settle (520ms)
        // to finish before synthesizing the interactive content-area right-swipe pop.
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))
        performContentSwipeBack(in: app)
        if !sidebarButton.waitForExistence(timeout: 2.5) {
            performContentSwipeBack(in: app)
        }
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 5),
            "Content-area right-swipe on pushed Settings must pop cleanly back to Agents Home"
        )

        // 10. Verify Settings pushed from unpaired Welcome screen also supports both edge and content right-swipe back
        let welcomeApp = XCUIApplication()
        welcomeApp.launchArguments = ["--ui-showcase", "welcome"]
        welcomeApp.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        welcomeApp.launch()

        let welcomeSettingsBtn = welcomeApp.buttons["btn-welcome-settings"]
        XCTAssertTrue(
            welcomeSettingsBtn.waitForExistence(timeout: 8),
            "Welcome screen must render bottom-left Settings button"
        )
        welcomeSettingsBtn.tap()
        let welcomePushedSettingsBack = welcomeApp.buttons["btn-settings-back"]
        XCTAssertTrue(
            welcomePushedSettingsBack.waitForExistence(timeout: 5),
            "Tapping Welcome Settings button must push Settings screen"
        )
        performEdgeSwipeBack(in: welcomeApp)
        XCTAssertTrue(
            welcomeSettingsBtn.waitForExistence(timeout: 5),
            "Left-edge swipe-back on Settings pushed from Welcome must pop cleanly back to Welcome"
        )

        welcomeSettingsBtn.tap()
        XCTAssertTrue(welcomePushedSettingsBack.waitForExistence(timeout: 5))
        performContentSwipeBack(in: welcomeApp)
        XCTAssertTrue(
            welcomeSettingsBtn.waitForExistence(timeout: 5),
            "Content-area right-swipe on Settings pushed from Welcome must pop cleanly back to Welcome"
        )
    }

    /// Domain: Display Options (`UE02`) launched from Sidebar Drawer (`UE01B`) — Sort popover closed by default, dismissed on outside tap & option selection, and bound to live store state.
    func testDisplayOptionsPopoverDismissAndStoreSync() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let sidebarButton = app.buttons["btn-sidebar"]
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 12),
            "Live Agents Home must finish loading before opening Sidebar Drawer"
        )
        sidebarButton.tap()

        // 1. Open Display Options sheet from Sidebar Projects header -> Sort popover MUST start closed
        let displayOptionsButton = app.buttons["btn-display-options"]
        XCTAssertTrue(displayOptionsButton.waitForExistence(timeout: 5))
        displayOptionsButton.tap()

        let sortRow = app.buttons["row-sort-conversations"]
        XCTAssertTrue(
            sortRow.waitForExistence(timeout: 6),
            "Display Options sheet must present row-sort-conversations"
        )
        let sortMenu = app.descendants(matching: .any)["sort-popover-menu"].firstMatch
        XCTAssertFalse(
            sortMenu.exists,
            "Sort Conversations popover MUST NOT open by default when user opens Display Options"
        )

        // 2. Tap Sort Conversations row -> popover opens
        sortRow.tap()
        XCTAssertTrue(
            sortMenu.waitForExistence(timeout: 4),
            "Tapping Sort Conversations row must open sort-popover-menu"
        )

        // 3. Tap outside the popover on the sheet -> popover MUST dismiss while sheet stays open
        let dismissScrim = app.descendants(matching: .any)["sort-popover-dismiss-scrim"].firstMatch
        XCTAssertTrue(
            dismissScrim.waitForExistence(timeout: 3),
            "Open sort popover must present transparent outside-tap dismiss scrim"
        )
        dismissScrim.coordinate(withNormalizedOffset: CGVector(dx: 0.12, dy: 0.88)).tap()
        let dismissedAfterOutsideTap = waitUntilElementDisappears(sortMenu, timeout: 4)
        XCTAssertTrue(
            dismissedAfterOutsideTap,
            "Tapping outside sort-popover-menu must dismiss the popover"
        )
        XCTAssertTrue(
            sortRow.exists,
            "Dismissing sort-popover-menu via outside tap must keep Display Options sheet open"
        )

        // 4. Re-open Sort Conversations -> select 'Title' -> popover dismisses & row updates to Title
        sortRow.tap()
        XCTAssertTrue(sortMenu.waitForExistence(timeout: 4))
        let titleOption = app.buttons["sort-opt-title"]
        XCTAssertTrue(titleOption.waitForExistence(timeout: 4))
        titleOption.tap()
        XCTAssertTrue(
            waitUntilElementDisappears(sortMenu, timeout: 4),
            "Selecting a sort option must automatically dismiss sort-popover-menu"
        )
        XCTAssertTrue(
            waitForTextContaining("Title", in: app, timeout: 4),
            "Selecting Title must update Sort Conversations value from store.displayOptions"
        )

        // 5. Verify Mark All as Read uses live unread count (not hardcoded 3 unread) and drops to 0 unread
        let markAllReadButton = app.buttons["btn-mark-all-read"]
        XCTAssertTrue(markAllReadButton.waitForExistence(timeout: 4))
        XCTAssertFalse(
            markAllReadButton.label.contains("3 unread"),
            "Live Display Options must bind to real store.unreadCount instead of hardcoded 3 unread"
        )
        markAllReadButton.tap()
        XCTAssertTrue(
            waitForTextContaining("0 unread", in: app, timeout: 4),
            "Tapping Mark All as Read must drop live unread count to 0 unread"
        )

        // 6. Reset restores default 'Last Updated', and Done dismisses the sheet
        let resetButton = app.buttons["sheet-reset-btn"]
        XCTAssertTrue(resetButton.waitForExistence(timeout: 4))
        resetButton.tap()
        XCTAssertTrue(
            waitForTextContaining("Last Updated", in: app, timeout: 4),
            "Tapping Reset must restore default sort field 'Last Updated'"
        )

        let doneButton = app.buttons["sheet-done-btn"]
        XCTAssertTrue(doneButton.waitForExistence(timeout: 4))
        doneButton.tap()
        XCTAssertTrue(
            waitUntilElementDisappears(sortRow, timeout: 5),
            "Tapping Done must dismiss Display Options sheet back to Sidebar"
        )
    }

    /// Domain: Composer `/` Slash Commands & Skills + `@` Mention Context (Home, Chat, Cloud guard, Unsupported Host).
    func testComposerSlashAndMentionEndToEndOnHomeAndChat() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"]
        XCTAssertTrue(hostPill.waitForExistence(timeout: 8))
        let onlinePredicate = NSPredicate(format: "value == %@", "Online")
        let onlineExpectation = XCTNSPredicateExpectation(predicate: onlinePredicate, object: hostPill)
        XCTAssertEqual(XCTWaiter.wait(for: [onlineExpectation], timeout: 12), .completed)

        func clearComposerText(_ input: XCUIElement) {
            focusComposerInput(input, in: app)
            let placeholder = input.placeholderValue ?? ""
            for _ in 0..<3 {
                let current = (input.value as? String) ?? ""
                if current.isEmpty || current == placeholder {
                    return
                }
                input.coordinate(withNormalizedOffset: CGVector(dx: 0.96, dy: 0.5)).tap()
                let deleteCount = min(max(current.count + 6, 28), 96)
                let deleteSeq = String(repeating: XCUIKeyboardKey.delete.rawValue, count: deleteCount)
                input.typeText(deleteSeq)
                RunLoop.current.run(until: Date().addingTimeInterval(0.2))
                let after = (input.value as? String) ?? ""
                if after.isEmpty || after == placeholder {
                    return
                }
            }
        }

        let composerInput = app.descendants(matching: .any)["composer-text-input"].firstMatch
        let branchSelector = app.descendants(matching: .any)["home-branch-selector"].firstMatch
        let sendButton = app.buttons["composer-btn-send"].firstMatch
        let slashPopup = app.descendants(matching: .any)["composer-slash-popup"].firstMatch
        let mentionPopup = app.descendants(matching: .any)["composer-mention-popup"].firstMatch
        XCTAssertTrue(composerInput.waitForExistence(timeout: 6))
        XCTAssertTrue(branchSelector.waitForExistence(timeout: 6))

        // Wait for live GetCustomizationsCatalog hydration to populate workspace rules, skills & plugins
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))

        // 0. Switch Home host scope to Antigravity (Cloud) to verify Home Cloud Guard hides Plugins and
        //    skips SearchWorkspaceFiles, then return to All Hosts and select local Desktop project
        //    `sample_app_ai` for full Local `/` & `@` E2E verification.
        switchHomeHostScope(
            in: app,
            toMenuItemTitle: "Antigravity (Cloud)",
            expectedProjectScopeValue: "cloud"
        )
        let searchCountOnCloudHomeBefore = server.searchWorkspaceFilesCount()
        focusComposerInput(composerInput, in: app)
        composerInput.typeText("@")
        XCTAssertTrue(mentionPopup.waitForExistence(timeout: 5), "Typing '@' on Cloud Home must open mention popup")
        XCTAssertTrue(app.buttons["mention-filter-rules"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["mention-filter-conversations"].waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["mention-filter-plugins"].exists, "Cloud Home project must hide Plugins filter pill")
        XCTAssertEqual(
            server.searchWorkspaceFilesCount(),
            searchCountOnCloudHomeBefore,
            "Cloud Home project must make zero SearchWorkspaceFiles calls"
        )
        clearComposerText(composerInput)

        switchHomeHostScope(in: app, toMenuItemTitle: "All Hosts (Cloud & Local)")
        let projectSelector = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(projectSelector.waitForExistence(timeout: 5))
        projectSelector.tap()
        let localProjectOption = app.buttons["sample_app_ai"].firstMatch
        XCTAssertTrue(localProjectOption.waitForExistence(timeout: 5), "Local project sample_app_ai must appear in project selector menu")
        localProjectOption.tap()
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))

        // 1. Home bare `/` floats above branch selector, shows Actions + enabled custom Skill, hides disabled skill & /compact & /new
        focusComposerInput(composerInput, in: app)
        let softwareKeyboard = app.keyboards.firstMatch
        if softwareKeyboard.exists && softwareKeyboard.frame.height > 80 {
            XCTAssertLessThanOrEqual(
                composerInput.frame.maxY,
                softwareKeyboard.frame.minY + 4,
                "Home composer text input must stay visible above the software keyboard"
            )
            XCTAssertLessThanOrEqual(
                sendButton.frame.maxY,
                softwareKeyboard.frame.minY + 4,
                "Home composer toolbar must stay visible above the software keyboard"
            )
        }
        let branchMinYBeforeSlash = branchSelector.frame.minY
        composerInput.typeText("/")
        XCTAssertTrue(slashPopup.waitForExistence(timeout: 5), "Typing '/' on Home must open floating composer-slash-popup")
        RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        XCTAssertLessThanOrEqual(
            slashPopup.frame.maxY,
            branchSelector.frame.minY + 4,
            "Floating / slash popup must stay above home-branch-selector"
        )
        XCTAssertLessThanOrEqual(
            abs(branchSelector.frame.minY - branchMinYBeforeSlash),
            12,
            "Typing '/' must not shift home-branch-selector upward"
        )
        XCTAssertGreaterThanOrEqual(
            slashPopup.frame.minY,
            hostPill.frame.maxY - 4,
            "Floating / slash popup must stay below top nav bar"
        )
        XCTAssertTrue(app.buttons["composer-slash-item-plan"].waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["composer-slash-item-compact"].exists, "/compact must be hidden on Home new conversation")
        XCTAssertFalse(app.buttons["composer-slash-item-new"].exists, "/new must be hidden on Home new conversation")
        attachScreenshot(named: "07a_Live_Home_Slash_Popup")

        // Dismiss button closes slash popup cleanly
        let slashDismiss = app.buttons["composer-slash-dismiss"].firstMatch
        XCTAssertTrue(slashDismiss.waitForExistence(timeout: 4))
        slashDismiss.tap()
        XCTAssertTrue(waitForNonExistence(slashPopup, timeout: 4), "Dismiss button must close slash popup")

        // Enabled custom skill `/go-testing` is visible while disabled `/hidden-skill` is excluded
        clearComposerText(composerInput)
        composerInput.typeText("/go-t")
        XCTAssertTrue(app.buttons["composer-slash-item-go-testing"].waitForExistence(timeout: 4), "Live enabled custom skill /go-testing must appear in / popup")
        clearComposerText(composerInput)
        composerInput.typeText("/hidden")
        RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        XCTAssertFalse(slashPopup.exists, "Disabled custom skill /hidden-skill must not appear in / popup")

        // Path prose (`fix apps/ios/App`) must NOT trigger slash popup
        clearComposerText(composerInput)
        composerInput.typeText("fix apps/ios/App")
        RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        XCTAssertFalse(slashPopup.exists, "Mid-sentence file paths containing '/' must not trigger slash popup")

        // 2. Home immediate client slash actions: `/model` click, `/mode` + Send, `/permissions` click, `/voice` click
        clearComposerText(composerInput)
        composerInput.typeText("/mod")
        let modelSlashRow = app.buttons["composer-slash-item-model"].firstMatch
        XCTAssertTrue(modelSlashRow.waitForExistence(timeout: 4))
        modelSlashRow.tap()
        let modelSheet = app.descendants(matching: .any)["model-picker-sheet"].firstMatch
        XCTAssertTrue(modelSheet.waitForExistence(timeout: 5), "Selecting /model must open Model Picker sheet")
        app.buttons["btn-model-done"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(modelSheet, timeout: 4))

        // Typing `/mode` + Send must ALSO open Model Picker (never silently toggle legacy Planning/Fast)
        clearComposerText(composerInput)
        composerInput.typeText("/mode")
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()
        XCTAssertTrue(modelSheet.waitForExistence(timeout: 5), "Submitting /mode must open Model Picker sheet")
        app.buttons["btn-model-done"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(modelSheet, timeout: 4))

        // `/permissions` from popup opens Permissions sheet
        clearComposerText(composerInput)
        composerInput.typeText("/perm")
        let permSlashRow = app.buttons["composer-slash-item-permissions"].firstMatch
        XCTAssertTrue(permSlashRow.waitForExistence(timeout: 4))
        permSlashRow.tap()
        let permDone = app.buttons["btn-permissions-done"].firstMatch
        XCTAssertTrue(permDone.waitForExistence(timeout: 5), "Selecting /permissions must open Permissions sheet")
        permDone.tap()
        XCTAssertTrue(waitForNonExistence(permDone, timeout: 4))

        // Retired `/voice` shortcut must NOT appear in slash autocomplete (purged in PR #335)
        clearComposerText(composerInput)
        composerInput.typeText("/voi")
        RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        XCTAssertFalse(
            app.buttons["composer-slash-item-voice"].exists,
            "Retired /voice command must not appear in slash autocomplete"
        )

        // 3. Composable `/` chaining + combined `@` mention selection (Rule, File, Conversation, Plugin) + chip removal + Send
        clearComposerText(composerInput)
        composerInput.typeText("/plan /gr")
        XCTAssertTrue(slashPopup.waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["composer-slash-item-plan"].exists, "Chained slash menu must hide already-selected /plan")
        XCTAssertFalse(app.buttons["composer-slash-item-model"].exists, "Chained slash menu must hide client actions")
        let grillRow = app.buttons["composer-slash-item-grill-me"].firstMatch
        XCTAssertTrue(grillRow.waitForExistence(timeout: 4))
        grillRow.tap()
        XCTAssertTrue(waitForNonExistence(slashPopup, timeout: 4), "Selecting /grill-me must append trailing space and close slash popup")

        // Now type `@` right after `/plan /grill-me ` -> opens floating Mention Context above Home branch bar
        composerInput.typeText("@")
        XCTAssertTrue(mentionPopup.waitForExistence(timeout: 5), "Typing '@' after '/plan /grill-me ' must open floating mention popup")
        XCTAssertTrue(app.buttons["mention-filter-all"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["mention-filter-rules"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["mention-filter-conversations"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["mention-filter-plugins"].waitForExistence(timeout: 4))
        let fileRow = app.buttons["mention-row-file:internal/tag/manager.go"].firstMatch
        XCTAssertTrue(fileRow.waitForExistence(timeout: 6), "Bare '@' on Local Desktop must load Recently opened file via SearchWorkspaceFiles")
        attachScreenshot(named: "07b_Live_Home_Mention_Browse_And_Files")

        // Tap Rules filter pill -> select AGENTS.md -> attaches `@rule:AGENTS.md` chip
        app.buttons["mention-filter-rules"].firstMatch.tap()
        let ruleRow = app.buttons["mention-row-rule:AGENTS.md"].firstMatch
        XCTAssertTrue(ruleRow.waitForExistence(timeout: 4), "Filtering by Rules must display workspace rule AGENTS.md")
        ruleRow.tap()
        XCTAssertTrue(app.buttons["composer-chip-@rule:AGENTS.md"].waitForExistence(timeout: 4), "Selecting rule must attach @rule:AGENTS.md chip")

        // Attach Plugin via `@Git`, then tap chip to verify removal while immediately visible onscreen
        composerInput.typeText("@Git")
        let pluginRow = app.buttons["mention-row-plugin:plugin-github"].firstMatch
        XCTAssertTrue(pluginRow.waitForExistence(timeout: 4))
        pluginRow.tap()
        let pluginChip = app.buttons["composer-chip-@GitHub"].firstMatch
        XCTAssertTrue(pluginChip.waitForExistence(timeout: 4))
        pluginChip.tap()
        XCTAssertTrue(waitForNonExistence(pluginChip, timeout: 4), "Tapping an attached @ chip must remove it")

        // Attach File via `@man`
        composerInput.tap()
        composerInput.typeText("@man")
        XCTAssertTrue(fileRow.waitForExistence(timeout: 6), "Typing '@man' must return manager.go via SearchWorkspaceFiles")
        fileRow.tap()
        XCTAssertTrue(app.buttons["composer-chip-@manager.go"].waitForExistence(timeout: 4), "Selecting file must attach @manager.go chip")

        // Attach Conversation via `@Sam`
        composerInput.typeText("@Sam")
        let convRow = app.buttons["mention-row-conv:cid-sample-review"].firstMatch
        XCTAssertTrue(convRow.waitForExistence(timeout: 4))
        convRow.tap()
        XCTAssertTrue(app.buttons["composer-chip-@Sample Tag Code Review"].waitForExistence(timeout: 4))

        // Complete prompt & send -> verify server received `/plan /grill-me audit auth` + all 3 typed mention items
        composerInput.typeText("audit auth")
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()

        XCTAssertTrue(
            waitForTextContaining("收到来自 iOS 真模拟器的实时指令", in: app, timeout: 15),
            "Sending combined / + @ prompt must start cascade and render streamed reply"
        )
        let sentComboVerified = waitUntilCondition(timeout: 6.0) {
            server.sentMessageBodiesSnapshot().contains { body in
                body.contains("/plan /grill-me audit auth")
                    && body.contains("manager.go")
                    && (body.contains("\"rule\"") || body.contains("rule_mention") || body.contains("ruleMention"))
                    && (body.contains("\"conversation\"") || body.contains("conversation_mention") || body.contains("conversationMention"))
                    && !(body.contains("\"plugin\"") || body.contains("plugin_mention") || body.contains("pluginMention"))
            }
        }
        XCTAssertTrue(
            sentComboVerified,
            "SendUserCascadeMessage must transmit exact chained slash prompt and all remaining typed @ mention items (sent: \(server.sentMessageBodiesSnapshot()))"
        )
        attachScreenshot(named: "07c_Live_Chat_Sent_Slash_And_Mentions")

        // 4. Active Chat `/` & `@` E2E: `/compact`, `/clear` alias, email non-trigger, attachment-only send, and `/new`
        let chatInput = app.descendants(matching: .any)["composer-text-input"].firstMatch
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6))
        chatInput.tap()
        chatInput.typeText("/co")
        let compactRow = app.buttons["composer-slash-item-compact"].firstMatch
        XCTAssertTrue(compactRow.waitForExistence(timeout: 4), "Active Chat must expose /compact in floating slash popup")
        compactRow.tap()
        XCTAssertTrue(waitForNonExistence(slashPopup, timeout: 4))

        clearComposerText(chatInput)
        chatInput.typeText("/cl")
        XCTAssertTrue(app.buttons["composer-slash-item-new"].waitForExistence(timeout: 4), "Active Chat /clear alias must match /new")

        // Email address must NOT trigger mention popup
        clearComposerText(chatInput)
        chatInput.typeText("contact dev@example.com")
        RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        XCTAssertFalse(mentionPopup.exists, "Email addresses must never trigger @ mention popup")

        // Attachment-only send (empty text + `@README.md` chip)
        clearComposerText(chatInput)
        chatInput.typeText("@read")
        let readmeRow = app.buttons["mention-row-file:README.md"].firstMatch
        if !readmeRow.waitForExistence(timeout: 6) {
            clearComposerText(chatInput)
            focusComposerInput(chatInput, in: app)
            chatInput.typeText("@read")
        }
        let readmeFound = readmeRow.waitForExistence(timeout: 6)
        if !readmeFound {
            let inputVal = (chatInput.value as? String) ?? "<nil>"
            let hostErr = app.descendants(matching: .any)["mention-host-error-banner"].exists
            let hostUnsup = app.descendants(matching: .any)["mention-host-unsupported-banner"].exists
            let visibleMentionIds = app.buttons.allElementsBoundByIndex
                .map(\.identifier)
                .filter { $0.hasPrefix("mention-") }
            XCTFail(
                "Expected mention-row-file:README.md after typing '@read' in Active Chat "
                    + "(inputValue=\(inputVal), mentionPopupExists=\(mentionPopup.exists), "
                    + "hostError=\(hostErr), hostUnsupported=\(hostUnsup), "
                    + "visibleMentionButtons=\(visibleMentionIds), "
                    + "searchReqs=\(server.searchWorkspaceFilesRequestsSnapshot()))"
            )
        }
        readmeRow.tap()
        XCTAssertTrue(app.buttons["composer-chip-@README.md"].waitForExistence(timeout: 4))
        let countBeforeAttachOnly = server.sentMessageBodiesSnapshot().count
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()
        let attachOnlySent = waitUntilCondition(timeout: 8.0) {
            let bodies = server.sentMessageBodiesSnapshot()
            guard bodies.count > countBeforeAttachOnly else { return false }
            let latest = bodies.last ?? ""
            return latest.contains("Inspect attached context: @README.md") && latest.contains("README.md")
        }
        XCTAssertTrue(attachOnlySent, "Sending with only an attached @ mention chip must dispatch fallback context prompt + file item")

        // Folder mention (`@tag/` -> `Kind.folder`) attach + live send wire verification
        focusComposerInput(chatInput, in: app)
        chatInput.typeText("@tag/")
        let folderRow = app.buttons["mention-row-file:internal/tag/"].firstMatch
        XCTAssertTrue(folderRow.waitForExistence(timeout: 6), "Typing '@tag/' must list folder internal/tag/ via SearchWorkspaceFiles")
        folderRow.tap()
        XCTAssertTrue(app.buttons["composer-chip-@tag/"].waitForExistence(timeout: 4), "Selecting folder must attach @tag/ chip")
        chatInput.typeText("check folder")
        let countBeforeFolderSend = server.sentMessageBodiesSnapshot().count
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()
        let folderSent = waitUntilCondition(timeout: 8.0) {
            let bodies = server.sentMessageBodiesSnapshot()
            guard bodies.count > countBeforeFolderSend else { return false }
            let latest = bodies.last ?? ""
            return latest.contains("check folder") && latest.contains("internal/tag/")
        }
        XCTAssertTrue(folderSent, "Sending with attached @tag/ folder chip must transmit folder URI on wire")

        // Attach a chip then trigger `/new` in Chat -> must clear stale chips and start a fresh empty conversation
        focusComposerInput(chatInput, in: app)
        chatInput.typeText("@read")
        XCTAssertTrue(readmeRow.waitForExistence(timeout: 6))
        readmeRow.tap()
        let staleReadmeChip = app.buttons["composer-chip-@README.md"].firstMatch
        XCTAssertTrue(staleReadmeChip.waitForExistence(timeout: 4))
        chatInput.typeText("/new")
        let newSlashRow = app.buttons["composer-slash-item-new"].firstMatch
        XCTAssertTrue(newSlashRow.waitForExistence(timeout: 4))
        newSlashRow.tap()
        XCTAssertTrue(waitForNonExistence(staleReadmeChip, timeout: 4), "/new in Chat must clear stale @ mention chips")

        // 5. Cloud Session `@` & `/` Strict Guard (open `cid-arch-research` Cloud conversation via Sidebar)
        let backToHome = app.buttons["btn-back-sessions"].firstMatch
        XCTAssertTrue(backToHome.waitForExistence(timeout: 5), "Chat screen must render btn-back-sessions")
        backToHome.tap()
        let sidebarBtn = app.buttons["btn-sidebar"].firstMatch
        XCTAssertTrue(sidebarBtn.waitForExistence(timeout: 6))
        XCTAssertTrue(
            waitForNonExistence(app.keyboards.firstMatch, timeout: 4),
            "Exiting conversation back to Home after composer typing must collapse the software keyboard"
        )
        sidebarBtn.tap()
        let cloudConvRow = app.buttons["drawer-conv-cid-arch-research"].firstMatch
        XCTAssertTrue(cloudConvRow.waitForExistence(timeout: 6))
        cloudConvRow.tap()
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6))

        let searchCountBeforeCloud = server.searchWorkspaceFilesCount()
        focusComposerInput(chatInput, in: app)
        chatInput.typeText("/")
        XCTAssertTrue(slashPopup.waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["composer-slash-item-plan"].waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["composer-slash-item-browser"].exists, "Cloud session must hide local-only /browser command")

        clearComposerText(chatInput)
        chatInput.typeText("@")
        XCTAssertTrue(mentionPopup.waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["mention-filter-rules"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["mention-filter-conversations"].waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["mention-filter-plugins"].exists, "Cloud session must hide Plugins filter pill")
        XCTAssertFalse(app.buttons["mention-row-file:internal/tag/manager.go"].exists, "Cloud session must never display host files")
        RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        XCTAssertEqual(
            server.searchWorkspaceFilesCount(),
            searchCountBeforeCloud,
            "Cloud session must make zero SearchWorkspaceFiles RPC calls"
        )
        attachScreenshot(named: "07d_Live_Cloud_Mention_Guard")

        // Cloud live compose with `@rule` + `@conv` chips while `cid-arch-research` is streaming ->
        // Send queues follow-up into `composer-queued-messages-strip`, then Steer dispatches NEXT_INVOCATION + both chips
        let cloudRuleRow = app.buttons["mention-row-rule:AGENTS.md"].firstMatch
        XCTAssertTrue(cloudRuleRow.waitForExistence(timeout: 4), "Cloud mention popup must expose @rule:AGENTS.md")
        cloudRuleRow.tap()
        XCTAssertTrue(app.buttons["composer-chip-@rule:AGENTS.md"].waitForExistence(timeout: 4))

        chatInput.typeText("@Sam")
        let cloudConvRowItem = app.buttons["mention-row-conv:cid-sample-review"].firstMatch
        XCTAssertTrue(cloudConvRowItem.waitForExistence(timeout: 4), "Cloud mention popup must expose conversation mention")
        cloudConvRowItem.tap()
        XCTAssertTrue(app.buttons["composer-chip-@Sample Tag Code Review"].waitForExistence(timeout: 4))

        chatInput.typeText("cloud steer")
        let countBeforeCloudQueue = server.sentMessageBodiesSnapshot().count
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()

        let queuedStrip = app.descendants(matching: .any)["composer-queued-messages-strip"].firstMatch
        XCTAssertTrue(queuedStrip.waitForExistence(timeout: 5), "Mid-turn Send with default WHEN_IDLE must enqueue follow-up into dimmed queued bubble")
        XCTAssertEqual(
            server.sentMessageBodiesSnapshot().count,
            countBeforeCloudQueue,
            "Queued mid-turn follow-up must not dispatch SendUserCascadeMessage before Steer"
        )
        let queuedBubble = app.buttons["btn-queued-bubble"].firstMatch
        XCTAssertTrue(queuedBubble.waitForExistence(timeout: 4), "Queued follow-up must render dimmed btn-queued-bubble")
        // Dismiss software keyboard before opening the queued-bubble UIMenu so the menu popover
        // never overlaps the keyboard or fails hittable checks on iOS 26.
        if app.keyboards.firstMatch.exists {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25)).tap()
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
        queuedBubble.tap()
        let sendNowMenuBtn = app.buttons["btn-queued-menu-send-now"].firstMatch
        let sendNowFallbackBtn = app.buttons["Send now"].firstMatch
        if sendNowMenuBtn.waitForExistence(timeout: 3) {
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
            if sendNowMenuBtn.isHittable {
                sendNowMenuBtn.tap()
            } else {
                sendNowMenuBtn.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            }
        } else {
            XCTAssertTrue(sendNowFallbackBtn.waitForExistence(timeout: 3), "Queued bubble menu must expose Send now action")
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
            if sendNowFallbackBtn.isHittable {
                sendNowFallbackBtn.tap()
            } else {
                sendNowFallbackBtn.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            }
        }

        let cloudSteeredVerified = waitUntilCondition(timeout: 8.0) {
            let bodies = server.sentMessageBodiesSnapshot()
            guard bodies.count > countBeforeCloudQueue else { return false }
            let latest = bodies.last ?? ""
            return latest.contains("cloud steer")
                && (latest.contains("\"rule\"") || latest.contains("rule_mention") || latest.contains("ruleMention"))
                && (latest.contains("\"conversation\"") || latest.contains("conversation_mention") || latest.contains("conversationMention"))
                && latest.contains("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION")
        }
        XCTAssertTrue(
            cloudSteeredVerified,
            "Steering queued Cloud follow-up must transmit NEXT_INVOCATION + @rule + @conv mentions (sent: \(server.sentMessageBodiesSnapshot()))"
        )
        XCTAssertEqual(
            server.searchWorkspaceFilesCount(),
            searchCountBeforeCloud,
            "Cloud compose + queue + steer must still make zero SearchWorkspaceFiles RPC calls"
        )

        // 6. Local host `SearchWorkspaceFiles` error & unsupported degradation:
        // verify HTTP 500 (`mention-host-error-banner`) FIRST before 404 negative-cache (`mention-host-unsupported-banner`)
        server.setSearchWorkspaceFilesServerError(true)
        if backToHome.waitForExistence(timeout: 4) {
            backToHome.tap()
        }
        XCTAssertTrue(sidebarBtn.waitForExistence(timeout: 6))
        sidebarBtn.tap()
        let localConvRow = app.buttons["drawer-conv-cid-sample-review"].firstMatch
        XCTAssertTrue(localConvRow.waitForExistence(timeout: 6))
        localConvRow.tap()
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6))

        chatInput.tap()
        chatInput.typeText("@")
        let errorBanner = app.descendants(matching: .any)["mention-host-error-banner"].firstMatch
        XCTAssertTrue(
            errorBanner.waitForExistence(timeout: 6),
            "HTTP 500 on Desktop SearchWorkspaceFiles must display explicit mention-host-error-banner"
        )
        XCTAssertTrue(
            app.buttons["mention-row-rule:AGENTS.md"].waitForExistence(timeout: 4),
            "Rules must remain selectable when SearchWorkspaceFiles returns a transient HTTP 500"
        )
        attachScreenshot(named: "07e_Live_Mention_Host_Error_Banner")

        server.setSearchWorkspaceFilesServerError(false)
        server.setSearchWorkspaceFilesUnsupported(true)
        clearComposerText(chatInput)
        chatInput.typeText("@")
        let unsupportedBanner = app.descendants(matching: .any)["mention-host-unsupported-banner"].firstMatch
        XCTAssertTrue(
            unsupportedBanner.waitForExistence(timeout: 6),
            "Unsupported Desktop SearchWorkspaceFiles must display explicit mention-host-unsupported-banner"
        )
        XCTAssertTrue(
            app.buttons["mention-filter-rules"].waitForExistence(timeout: 4),
            "Bare '@' on unsupported host must preserve Rules browse filter pill (input=\(String(describing: chatInput.value)))"
        )
        XCTAssertTrue(
            app.buttons["mention-row-rule:AGENTS.md"].waitForExistence(timeout: 4),
            "Rules must remain selectable even when SearchWorkspaceFiles is unsupported (input=\(String(describing: chatInput.value)))"
        )
        attachScreenshot(named: "07f_Live_Mention_Host_Unsupported_Banner")
    }

    /// Regression test: pairing via modal `.sheet` on `AntigravityWelcomeView` must defer the root
    /// `Welcome -> pairedShellView` transition until UIKit finishes dismissing the modal sheet,
    /// ensuring zero orphaned touch-blocking overlay on Agents Home after first-time onboarding.
    func testWelcomeSheetDismissAndPairingTransitionKeepsHomeInteractive() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let sidebarButton = app.buttons["btn-sidebar"]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 8), "Initial live launch must reach Agents Home")

        // 1. Disconnect cleanly to enter the unpaired Welcome screen deterministically
        let settingsNav = app.buttons["drawer-nav-settings"]
        for _ in 0..<2 {
            sidebarButton.tap()
            if settingsNav.waitForExistence(timeout: 4) { break }
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5), "Sidebar must expose Settings nav")
        settingsNav.tap()

        let disconnectButton = app.buttons["btn-disconnect-host"]
        scrollUntilHittable(disconnectButton, in: app, maxSwipes: 8)
        XCTAssertTrue(disconnectButton.waitForExistence(timeout: 6), "Settings must expose Sign Out & Disconnect Host")
        disconnectButton.tap()

        let getStartedButton = app.buttons["btn-welcome-get-started"]
        XCTAssertTrue(getStartedButton.waitForExistence(timeout: 8), "Disconnecting must present AntigravityWelcomeView")

        // 2. Open and dismiss the QR scanner modal sheet on Welcome to verify single `.sheet(item:)` lifecycle
        getStartedButton.tap()
        let scanQRButton = app.buttons["btn-welcome-scan-qr"]
        XCTAssertTrue(scanQRButton.waitForExistence(timeout: 5), "Get Started must reveal Pair via QR Code")
        scanQRButton.tap()

        let qrCloseButton = app.buttons["btn-qr-close"]
        XCTAssertTrue(qrCloseButton.waitForExistence(timeout: 6), "Pair via QR Code must present QR scanner sheet")
        _ = waitUntilCondition(timeout: 3) { qrCloseButton.isHittable }
        for _ in 0..<2 {
            if !qrCloseButton.exists { break }
            qrCloseButton.tap()
            if waitForNonExistence(qrCloseButton, timeout: 3) { break }
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
        XCTAssertTrue(waitForNonExistence(qrCloseButton, timeout: 5), "QR scanner sheet must dismiss cleanly")
        XCTAssertTrue(getStartedButton.waitForExistence(timeout: 5) && getStartedButton.isHittable)

        // 3. Pair through the QR scanner modal sheet and verify `Welcome -> pairedShellView` leaves Home fully hittable
        getStartedButton.tap()
        XCTAssertTrue(scanQRButton.waitForExistence(timeout: 5))
        scanQRButton.tap()

        let manualInput = app.textFields["input-qr-manual-link"]
        XCTAssertTrue(manualInput.waitForExistence(timeout: 8), "Simulator QR scanner must show manual pairing link input")
        manualInput.tap()
        manualInput.typeText("antigravity://pair?url=http://127.0.0.1:\(server.port)&csrf=uitest-csrf-token&name=WelcomeSheetHost")

        let connectButton = app.buttons["btn-qr-manual-connect"]
        XCTAssertTrue(connectButton.waitForExistence(timeout: 4) && connectButton.isEnabled)
        connectButton.tap()

        // 4. Verify Agents Home is completely interactive (no orphaned UIKit modal layer swallowing touches)
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 10), "Pairing via Welcome sheet must transition to Agents Home")
        XCTAssertTrue(
            waitUntilCondition(timeout: 6) { sidebarButton.isHittable },
            "Agents Home btn-sidebar must be hittable immediately after Welcome sheet dismissal"
        )
        sidebarButton.tap()
        let drawerPanel = app.descendants(matching: .any)["sidebar-drawer-panel"].firstMatch
        XCTAssertTrue(
            drawerPanel.waitForExistence(timeout: 5),
            "Tapping btn-sidebar after Welcome modal transition must open Sidebar Drawer (no touch freeze)"
        )
        let drawerScrim = app.descendants(matching: .any)["sidebar-drawer-scrim"].firstMatch
        if drawerScrim.waitForExistence(timeout: 3) && drawerScrim.isHittable {
            drawerScrim.tap()
        } else {
            performSwipeCloseDrawer(in: app)
        }
        XCTAssertTrue(waitForNonExistence(drawerPanel, timeout: 5))

        let searchButton = app.buttons["btn-global-search"]
        XCTAssertTrue(searchButton.waitForExistence(timeout: 5) && searchButton.isHittable)
        searchButton.tap()
        let searchInput = app.descendants(matching: .any)["global-search-input"].firstMatch
        XCTAssertTrue(
            searchInput.waitForExistence(timeout: 5),
            "Tapping btn-global-search after Welcome modal transition must open Global Search cleanly"
        )
    }

    private func waitUntilCondition(timeout: TimeInterval = 4.0, predicate: () -> Bool) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if predicate() { return true }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return predicate()
    }

    private func waitUntilElementDisappears(_ element: XCUIElement, timeout: TimeInterval = 4) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if !element.exists {
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return !element.exists
    }

    private func isAppearanceOptionSelected(_ element: XCUIElement) -> Bool {
        if element.isSelected {
            return true
        }
        if let rawValue = element.value as? String, rawValue.lowercased() == "selected" {
            return true
        }
        return false
    }

    private func waitForAppearanceOptionSelected(_ element: XCUIElement, timeout: TimeInterval = 4) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.exists && isAppearanceOptionSelected(element) {
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return element.exists && isAppearanceOptionSelected(element)
    }

    private func waitForAccessibilityValue(
        _ element: XCUIElement,
        equals expected: String,
        timeout: TimeInterval = 4
    ) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.exists && (element.value as? String) == expected {
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return element.exists && (element.value as? String) == expected
    }

    /// Verifies that a single tap on blank space outside the composer immediately dismisses
    /// keyboard focus on both Home and Chat without interfering with navigation or controls.
    func testSingleTapBlankAreaDismissesKeyboardOnHomeAndChat() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(hostPill.waitForExistence(timeout: 8), "Home must appear on launch")

        func hasKeyboardFocus(_ element: XCUIElement) -> Bool {
            (element.value(forKey: "hasKeyboardFocus") as? Bool) ?? false
        }

        // 1. Home: focus composer, then single-tap blank hero area above composer -> focus/keyboard dismisses immediately
        let homeInput = app.descendants(matching: .any)["composer-text-input"].firstMatch
        XCTAssertTrue(homeInput.waitForExistence(timeout: 6), "Home composer input must exist")
        homeInput.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4.0) { hasKeyboardFocus(homeInput) || app.keyboards.count > 0 },
            "Tapping Home composer must focus text input"
        )
        let homeHadSoftwareKeyboard = app.keyboards.count > 0

        let homeBlankSpot = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.28))
        homeBlankSpot.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) {
                !hasKeyboardFocus(homeInput) && (!homeHadSoftwareKeyboard || app.keyboards.count == 0)
            },
            "A single tap on Home blank area must immediately dismiss keyboard focus"
        )

        // 2. Open a live conversation via Sidebar and verify single-tap dismissal in Chat
        let sidebarBtn = app.buttons["btn-sidebar"].firstMatch
        XCTAssertTrue(sidebarBtn.waitForExistence(timeout: 5))
        sidebarBtn.tap()
        let convRow = app.buttons["drawer-conv-cid-arch-research"].firstMatch
        XCTAssertTrue(convRow.waitForExistence(timeout: 6), "Sidebar must list conversation row")
        convRow.tap()

        let chatInput = app.descendants(matching: .any)["composer-text-input"].firstMatch
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6), "Chat composer input must exist")
        chatInput.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4.0) { hasKeyboardFocus(chatInput) || app.keyboards.count > 0 },
            "Tapping Chat composer must focus text input"
        )
        let chatHadSoftwareKeyboard = app.keyboards.count > 0

        let chatBlankSpot = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
        chatBlankSpot.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) {
                !hasKeyboardFocus(chatInput) && (!chatHadSoftwareKeyboard || app.keyboards.count == 0)
            },
            "A single tap on Chat blank transcript area must immediately dismiss keyboard focus"
        )

        // 3. Interactive controls in Chat remain immediately responsive on first tap
        let backBtn = app.buttons["btn-back-sessions"].firstMatch
        XCTAssertTrue(backBtn.waitForExistence(timeout: 4))
        backBtn.tap()
        XCTAssertTrue(hostPill.waitForExistence(timeout: 5), "Back button must navigate to Home on first tap")
    }

    private func scrollUntilHittable(
        _ element: XCUIElement,
        in app: XCUIApplication,
        maxSwipes: Int = 6,
        avoidBottomInset: CGFloat = 0,
        allowReverseSwipe: Bool = true
    ) {
        let appFrame = app.frame
        func isComfortablyVisible() -> Bool {
            guard element.exists && element.isHittable else { return false }
            let frame = element.frame
            guard !frame.isEmpty else { return false }
            return frame.minY >= appFrame.minY + 72 && frame.maxY <= appFrame.maxY - avoidBottomInset
        }
        if isComfortablyVisible() { return }

        let dragUpStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
        let dragUpEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.28))
        let dragDownStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
        let dragDownEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.74))

        for _ in 0..<maxSwipes {
            if isComfortablyVisible() { return }
            let frame = element.exists ? element.frame : .zero
            if allowReverseSwipe && !frame.isEmpty && frame.minY < appFrame.minY + 72 {
                dragDownStart.press(forDuration: 0.02, thenDragTo: dragDownEnd)
            } else {
                dragUpStart.press(forDuration: 0.02, thenDragTo: dragUpEnd)
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        }

        if allowReverseSwipe && !isComfortablyVisible() {
            for _ in 0..<maxSwipes {
                if isComfortablyVisible() { return }
                dragDownStart.press(forDuration: 0.02, thenDragTo: dragDownEnd)
                RunLoop.current.run(until: Date().addingTimeInterval(0.2))
            }
        }
    }

    private func performEdgeSwipeBack(in app: XCUIApplication) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.5))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: 0.5))
        start.press(forDuration: 0.02, thenDragTo: end)
    }

    private func performContentSwipeBack(in app: XCUIApplication) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.28, dy: 0.5))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.88, dy: 0.5))
        start.press(forDuration: 0.02, thenDragTo: end)
    }

    private func performSwipeCloseDrawer(in app: XCUIApplication) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.72, dy: 0.5))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.08, dy: 0.5))
        start.press(forDuration: 0.02, thenDragTo: end)
    }

    private func waitForNonExistence(_ element: XCUIElement, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if !element.exists {
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return !element.exists
    }

    private func waitForTextContaining(_ substring: String, in app: XCUIApplication, timeout: TimeInterval) -> Bool {
        let predicate = NSPredicate(format: "label CONTAINS[c] %@ OR value CONTAINS[c] %@", substring, substring)
        return app.descendants(matching: .any).matching(predicate).firstMatch.waitForExistence(timeout: timeout)
    }

    private func attachScreenshot(named name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    /// End-to-end simulator test verifying Antigravity-Web-aligned `+ Add Context` across
    /// Cloud (hides Files/Folder/Drive), Local Desktop Files (live `SearchWorkspaceFiles`), Folder,
    /// Mentions (`@` + Google Drive row), Actions (`/`), Browser (`/browser`), Drive (`Set up` ->
    /// Global Customizations), and real `SendUserCascadeMessage` wire payload.
    @MainActor
    func testLiveAddContextWebParityEndToEnd() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let heroGreeting = app.descendants(matching: .any)["home-hero-greeting"].firstMatch
        XCTAssertTrue(heroGreeting.waitForExistence(timeout: 12))
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))

        // 0. Switch Home host scope to Antigravity (Cloud) to verify Cloud Add Context shows
        //    Photos, Device Files, Mentions, Actions, Browser and HIDES Files/Folder/Drive.
        switchHomeHostScope(
            in: app,
            toMenuItemTitle: "Antigravity (Cloud)",
            expectedProjectScopeValue: "cloud"
        )
        let addContextButton = app.descendants(matching: .any)["composer-btn-add-context"].firstMatch
        XCTAssertTrue(addContextButton.waitForExistence(timeout: 5))
        addContextButton.tap()

        XCTAssertTrue(app.descendants(matching: .any)["add-context-live-menu"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["ctx-row-pick-photos"].exists)
        XCTAssertTrue(app.buttons["ctx-row-attach-device-file"].exists)
        XCTAssertTrue(app.buttons["ctx-menu-mentions"].exists)
        XCTAssertTrue(app.buttons["ctx-menu-actions"].exists)
        XCTAssertTrue(app.buttons["ctx-menu-browser"].exists)
        XCTAssertFalse(app.buttons["ctx-menu-files"].exists, "Cloud Add Context must hide Desktop Files")
        XCTAssertFalse(app.buttons["ctx-menu-folder"].exists, "Cloud Add Context must hide Desktop Folder")
        XCTAssertFalse(app.buttons["ctx-menu-drive"].exists, "Cloud Add Context must hide Desktop Drive")
        let closeAddContext = app.buttons["btn-close-add-context"].firstMatch
        XCTAssertTrue(closeAddContext.waitForExistence(timeout: 4))
        closeAddContext.tap()
        XCTAssertTrue(waitForNonExistence(app.descendants(matching: .any)["add-context-live-menu"].firstMatch, timeout: 4))

        // Switch Home back to All Hosts and select local Desktop project `sample_app_ai`
        switchHomeHostScope(in: app, toMenuItemTitle: "All Hosts (Cloud & Local)")
        let projectSelector = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(projectSelector.waitForExistence(timeout: 5))
        projectSelector.tap()
        let localProjectOption = app.buttons["sample_app_ai"].firstMatch
        XCTAssertTrue(localProjectOption.waitForExistence(timeout: 5), "Local project sample_app_ai must appear in project selector")
        localProjectOption.tap()
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))

        // 1. Open '+' Add Context live menu on Desktop and verify all Remote Control Web-parity items
        //    (Drive stays hidden while the Google Drive plugin is unconfigured on the host; PR #337)
        addContextButton.tap()
        XCTAssertTrue(app.descendants(matching: .any)["add-context-live-menu"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["ctx-row-pick-photos"].exists)
        XCTAssertTrue(app.buttons["ctx-row-attach-device-file"].exists)
        XCTAssertTrue(app.buttons["ctx-menu-files"].exists)
        XCTAssertTrue(app.buttons["ctx-menu-folder"].exists)
        XCTAssertTrue(app.buttons["ctx-menu-mentions"].exists)
        XCTAssertTrue(app.buttons["ctx-menu-actions"].exists)
        XCTAssertTrue(app.buttons["ctx-menu-browser"].exists)
        XCTAssertFalse(
            app.buttons["ctx-menu-drive"].exists,
            "Desktop Add Context must hide unconfigured Google Drive row when plugin is not enabled"
        )

        // 2. Drill into Files -> live SearchWorkspaceFiles -> select manager.go -> Add to message
        app.buttons["ctx-menu-files"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["add-context-workspace-picker"].waitForExistence(timeout: 5))
        let fileRow = app.buttons["ctx-row-file:internal/tag/manager.go"].firstMatch
        XCTAssertTrue(fileRow.waitForExistence(timeout: 6), "Live SearchWorkspaceFiles file row must appear in Files picker")
        fileRow.tap()
        app.buttons["btn-add-to-message"].tap()
        XCTAssertTrue(waitForNonExistence(app.descendants(matching: .any)["add-context-workspace-picker"].firstMatch, timeout: 4))
        XCTAssertGreaterThanOrEqual(server.searchWorkspaceFilesCount(), 1)

        // 3. Drill into Folder -> select internal/tag/ -> Add to message
        addContextButton.tap()
        XCTAssertTrue(app.buttons["ctx-menu-folder"].waitForExistence(timeout: 5))
        app.buttons["ctx-menu-folder"].tap()
        let folderRow = app.buttons["ctx-row-file:internal/tag/"].firstMatch
        XCTAssertTrue(folderRow.waitForExistence(timeout: 6), "Live SearchWorkspaceFiles directory row must appear in Folder picker")
        folderRow.tap()
        app.buttons["btn-add-to-message"].tap()
        XCTAssertTrue(waitForNonExistence(app.descendants(matching: .any)["add-context-workspace-picker"].firstMatch, timeout: 4))

        // 4. Tap Mentions -> closes sheet & opens floating composer-mention-popup with Google Drive row -> select Conversation
        addContextButton.tap()
        XCTAssertTrue(app.buttons["ctx-menu-mentions"].waitForExistence(timeout: 5))
        app.buttons["ctx-menu-mentions"].tap()
        let mentionPopup = app.descendants(matching: .any)["composer-mention-popup"].firstMatch
        XCTAssertTrue(mentionPopup.waitForExistence(timeout: 6), "Tapping Mentions must open live floating @ mention popup")
        app.buttons["mention-filter-plugins"].firstMatch.tap()
        RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        XCTAssertFalse(
            app.buttons["mention-row-google-drive"].exists,
            "Desktop @ mention popup must hide unconfigured Google Drive row when plugin is not enabled"
        )
        app.buttons["mention-filter-conversations"].firstMatch.tap()
        let convRow = app.buttons["mention-row-conv:cid-arch-research"].firstMatch
        XCTAssertTrue(convRow.waitForExistence(timeout: 5), "Live @ mention popup must list real conversation candidates")
        convRow.tap()
        XCTAssertTrue(waitForNonExistence(mentionPopup, timeout: 4))

        // 4b. Tap Actions -> closes sheet & opens floating composer-slash-popup -> select /plan
        addContextButton.tap()
        XCTAssertTrue(app.buttons["ctx-menu-actions"].waitForExistence(timeout: 5))
        app.buttons["ctx-menu-actions"].tap()
        let slashPopup = app.descendants(matching: .any)["composer-slash-popup"].firstMatch
        XCTAssertTrue(slashPopup.waitForExistence(timeout: 6), "Tapping Actions must open live floating / slash command popup")
        let planItem = app.buttons["composer-slash-item-plan"].firstMatch
        XCTAssertTrue(planItem.waitForExistence(timeout: 4))
        planItem.tap()
        XCTAssertTrue(waitForNonExistence(slashPopup, timeout: 4))

        // 5. Tap Browser -> attaches removable /browser workflow pill
        addContextButton.tap()
        XCTAssertTrue(app.buttons["ctx-menu-browser"].waitForExistence(timeout: 5))
        app.buttons["ctx-menu-browser"].tap()
        XCTAssertTrue(app.buttons["composer-workflow-chip"].waitForExistence(timeout: 5), "Tapping Browser must attach /browser workflow pill")

        // 6. Send message -> assert real SendUserCascadeMessage RPC received /browser + /plan + file + folder + conversation mention
        let sendButton = app.buttons["composer-btn-send"].firstMatch
        XCTAssertTrue(sendButton.waitForExistence(timeout: 5))
        sendButton.tap()

        let sentVerified = waitUntilCondition(timeout: 8.0) {
            server.sentMessageBodiesSnapshot().contains { body in
                body.contains("/browser")
                    && body.contains("/plan")
                    && body.contains("internal/tag/manager.go")
                    && body.contains("internal/tag/")
                    && body.contains("cid-arch-research")
                    && (body.contains("\"conversation\"")
                        || body.contains("conversation_mention")
                        || body.contains("conversationMention"))
            }
        }
        XCTAssertTrue(
            sentVerified,
            "Sending with Add Context chips must dispatch /browser + /plan + file + folder + conversation mention, got: \(server.sentMessageBodiesSnapshot())"
        )

        // 7. Inside Chat: Add Context live menu opens cleanly and keeps Drive hidden while unconfigured (PR #337)
        let chatAddContext = app.descendants(matching: .any)["composer-btn-add-context"].firstMatch
        XCTAssertTrue(chatAddContext.waitForExistence(timeout: 6))
        chatAddContext.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["add-context-live-menu"].waitForExistence(timeout: 5),
            "Tapping '+' in Chat must open Add Context live menu"
        )
        XCTAssertFalse(
            app.buttons["ctx-menu-drive"].exists,
            "Chat Add Context must keep Drive hidden while Google Drive plugin is unconfigured"
        )
        let closeChatAddContext = app.buttons["btn-close-add-context"].firstMatch
        XCTAssertTrue(closeChatAddContext.waitForExistence(timeout: 4))
        closeChatAddContext.tap()
        XCTAssertTrue(waitForNonExistence(app.descendants(matching: .any)["add-context-live-menu"].firstMatch, timeout: 4))
    }
}
