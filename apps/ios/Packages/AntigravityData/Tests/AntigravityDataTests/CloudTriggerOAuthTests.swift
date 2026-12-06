import Foundation
import XCTest
@testable import AntigravityData

final class CloudTriggerOAuthTests: XCTestCase {

    override func tearDown() {
        CloudTriggerOAuthMockProtocol.storage.setHandler(nil)
        super.tearDown()
    }

    private static func pbVarint(_ v: UInt64) -> Data {
        var n = v
        var out = Data()
        while true {
            var b = UInt8(n & 0x7F)
            n >>= 7
            if n != 0 { b |= 0x80 }
            out.append(b)
            if n == 0 { break }
        }
        return out
    }

    private static func pbTag(_ field: Int, _ wire: Int) -> Data {
        pbVarint(UInt64((field << 3) | wire))
    }

    private static func pbStr(_ field: Int, _ value: String) -> Data {
        let bytes = Data(value.utf8)
        return pbTag(field, 2) + pbVarint(UInt64(bytes.count)) + bytes
    }

    private static func pbLen(_ field: Int, _ payload: Data) -> Data {
        pbTag(field, 2) + pbVarint(UInt64(payload.count)) + payload
    }

    private static func pbInt(_ field: Int, _ value: Int64) -> Data {
        pbTag(field, 0) + pbVarint(UInt64(bitPattern: value))
    }

    private static func pbBool(_ field: Int, _ value: Bool) -> Data {
        pbTag(field, 0) + Data([value ? 1 : 0])
    }

    private static func pbTimestamp(_ field: Int, epochSec: Int64) -> Data {
        pbLen(field, pbInt(1, epochSec))
    }

    func testOAuthAuthorizeURLStrictValidationAndRedaction() {
        let valid = "https://accounts.google.com/o/oauth2/v2/auth?client_id=demo&state=secret_123"
        XCTAssertEqual(CloudTriggerOAuthValidator.validateAuthorizeURL(valid)?.absoluteString, valid)
        XCTAssertEqual(
            CloudTriggerOAuthValidator.redactedForLogs(valid),
            "https://accounts.google.com/o/oauth2/v2/auth"
        )
        XCTAssertNotNil(CloudTriggerOAuthValidator.validateAuthorizeURL("https://accounts.google.com:443/o/oauth2/auth"))

        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL(nil))
        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL(""))
        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL("http://accounts.google.com/o/oauth2/auth"))
        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL("https://evil.example.com/o/oauth2/auth"))
        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL("https://accounts.google.com.evil.example/auth"))
        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL("https://accounts.google.com@evil.example/auth"))
        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL("https://user:pass@accounts.google.com/auth"))
        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL("https://accounts.google.com:8443/auth"))
        XCTAssertNil(CloudTriggerOAuthValidator.validateAuthorizeURL("javascript:alert(1)"))
    }

    func testDirectOnePlatformListTriggerOptionsRenewAndExpiryDecoding() {
        let cronOption = Self.pbStr(1, "cron") + Self.pbStr(2, "Schedule") + Self.pbInt(4, 1) + Self.pbBool(6, false)
        let response = Self.pbLen(1, cronOption)
            + Self.pbBool(2, true)
            + Self.pbStr(3, "https://accounts.google.com/o/oauth2/v2/auth?state=swift_1")

        let state = DirectOnePlatformCodec.decodeListTriggerOptionsResponse(response)
        XCTAssertEqual(state.options.count, 1)
        XCTAssertTrue(state.isGlobalOAuthConsentRequired)
        XCTAssertEqual(state.oauthAuthorizeUri, "https://accounts.google.com/o/oauth2/v2/auth?state=swift_1")

        let scrubbed = state.clearingOneTimeAuthorizeUri()
        XCTAssertTrue(scrubbed.oauthConsentRequired)
        XCTAssertNil(scrubbed.oauthAuthorizeUri)

        let renewReq = DirectOnePlatformCodec.encodeRenewTriggerCredentialsRequest(triggerIds: ["cloud:t1", "t2"])
        XCTAssertFalse(renewReq.isEmpty)
        let renewResp = DirectOnePlatformCodec.decodeRenewTriggerCredentialsResponse(
            Self.pbInt(1, 2) + Self.pbInt(2, 2) + Self.pbTimestamp(3, epochSec: 1_800_000_000) + Self.pbBool(4, false)
        )
        XCTAssertEqual(renewResp.renewedCount, 2)
        XCTAssertEqual(renewResp.triggerCount, 2)
        XCTAssertEqual(renewResp.agentCredentialExpireTimeEpochMs, 1_800_000_000_000)

        let now = Date(timeIntervalSince1970: 1_750_000_000)
        let expSec: Int64 = 1_750_000_000 + 3 * 86_400
        let trigProto = Self.pbStr(1, "trig-nightly")
            + Self.pbInt(3, 1)
            + Self.pbStr(4, "Nightly Review")
            + Self.pbStr(5, "Review bugs")
            + Self.pbStr(11, "cron")
            + Self.pbTimestamp(14, epochSec: expSec)
        let page = DirectOnePlatformCodec.decodeListTriggersResponse(Self.pbLen(1, trigProto), now: now)
        XCTAssertEqual(page.automations.count, 1)
        XCTAssertEqual(page.automations.first?.optionId, "cron")
        XCTAssertEqual(page.automations.first?.credentialExpirationTimeEpochMs, expSec * 1000)
        XCTAssertEqual(
            CloudTriggerAuthState.credentialExpiryStatus(for: page.automations, now: now),
            .expiringSoon
        )
        XCTAssertEqual(
            CloudTriggerAuthState.credentialExpiryStatus(
                for: page.automations,
                now: Date(timeIntervalSince1970: Double(expSec + 60))
            ),
            .expired
        )
    }

    @MainActor
    func testSessionStoreOAuthConsentFlowScrubsUriPollsAndRenewsCredentials() async throws {
        final class FlowState: @unchecked Sendable {
            private let lock = NSLock()
            var consentRequired = true
            var authorizeUri: String? = "https://accounts.google.com/o/oauth2/v2/auth?state=ios_demo"
            var renewCount = 0
            func snapshot() -> (Bool, String?) {
                lock.lock(); defer { lock.unlock() }
                return (consentRequired, authorizeUri)
            }
            func setConsent(_ req: Bool, uri: String?) {
                lock.lock(); consentRequired = req; authorizeUri = uri; lock.unlock()
            }
            func incRenew() -> Int {
                lock.lock(); defer { lock.unlock() }; renewCount += 1; return renewCount
            }
        }

        let flow = FlowState()
        let cronOption = Self.pbStr(1, "cron") + Self.pbStr(2, "Schedule") + Self.pbInt(4, 1)
        let trigProto = Self.pbStr(1, "trig-1") + Self.pbInt(3, 1) + Self.pbStr(4, "Daily Review") + Self.pbStr(5, "Review") + Self.pbStr(11, "cron")
        let trigListResp = Self.pbLen(1, trigProto)
        let renewResp = Self.pbInt(1, 1) + Self.pbInt(2, 1)

        CloudTriggerOAuthMockProtocol.storage.setHandler { req in
            let url = req.url!
            let method = url.lastPathComponent
            if url.host == "aicode.clients6.google.com" {
                switch method {
                case "ListTriggerOptions":
                    let (reqConsent, uri) = flow.snapshot()
                    var body = Self.pbLen(1, cronOption) + Self.pbBool(2, reqConsent)
                    if let uri { body += Self.pbStr(3, uri) }
                    return (
                        HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!,
                        body
                    )
                case "ListTriggers":
                    return (
                        HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!,
                        trigListResp
                    )
                case "RenewTriggerCredentials":
                    _ = flow.incRenew()
                    return (
                        HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": "application/x-protobuf"])!,
                        renewResp
                    )
                default:
                    return (HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)!, Data())
                }
            }
            return (HTTPURLResponse(url: url, statusCode: 503, httpVersion: nil, headerFields: nil)!, Data("offline".utf8))
        }

        let cfg = URLSessionConfiguration.ephemeral
        cfg.protocolClasses = [CloudTriggerOAuthMockProtocol.self]
        let session = URLSession(configuration: cfg)

        let host = RemoteHostInstance(
            instanceId: "mac-dev-01",
            hostname: "dev-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/mac-dev-01")!,
            isOnline: false
        )
        let client = AntigravityRPCClient(
            host: host,
            sessionCookie: "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey: "AI" + "zaSyVALIDKEY0000000000000000000000000",
            urlSession: session
        )

        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isCloudOnline = true
        store.rpcClient = client

        await store.refreshAutomations()
        XCTAssertEqual(store.automations.count, 1)
        XCTAssertTrue(store.cloudTriggerAuthState.needsOAuthConsent(for: store.automations))

        let launchURL = await store.beginCloudTriggerOAuthAuthorization()
        XCTAssertEqual(launchURL?.absoluteString, "https://accounts.google.com/o/oauth2/v2/auth?state=ios_demo")
        XCTAssertNil(store.cloudTriggerAuthState.oauthAuthorizeUri, "One-time URI must be scrubbed immediately")
        XCTAssertTrue(store.isAwaitingCloudTriggerOAuthReturn)

        flow.setConsent(false, uri: nil)
        let completed = await store.pollCloudTriggerOAuthCompletion(backoffDelaysSeconds: [0.01])
        XCTAssertTrue(completed)
        XCTAssertFalse(store.cloudTriggerAuthState.needsOAuthConsent(for: store.automations))
        XCTAssertFalse(store.isAwaitingCloudTriggerOAuthReturn)
        XCTAssertEqual(store.cloudTriggerAuthNotice, "Refreshed credentials for all automations.")
        XCTAssertFalse(store.cloudTriggerAuthNoticeIsError)

        await store.renewAllCloudTriggerCredentials()
        XCTAssertEqual(flow.renewCount, 1)
        XCTAssertEqual(store.cloudTriggerAuthNotice, "Refreshed credentials for all automations.")
    }
}

private final class CloudTriggerOAuthMockProtocol: URLProtocol {
    final class Box: @unchecked Sendable {
        private let lock = NSLock()
        private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?
        func setHandler(_ h: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
            lock.lock(); handler = h; lock.unlock()
        }
        func getHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
            lock.lock(); defer { lock.unlock() }; return handler
        }
    }

    static let storage = Box()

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
