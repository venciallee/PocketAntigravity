import Foundation

/// Pure-Swift live GitHub Pull Request status resolver used as fallback when KMP engine
/// is unavailable (e.g. unit tests, SwiftUI previews, or extension targets).
///
/// Mirrors `GitHubPullRequestStatusClient` in `shared/core-protocol` with identical TTL,
/// rate-limit backoff, and in-flight deduplication semantics.
public actor GitHubPullRequestStatusResolver {
    public static let shared = GitHubPullRequestStatusResolver()

    public static let mutableStateTTL: TimeInterval = 30
    public static let terminalStateTTL: TimeInterval = 600
    public static let negativeCacheTTL: TimeInterval = 180
    public static let rateLimitFallbackBackoff: TimeInterval = 300

    private struct CacheEntry: Sendable {
        let info: GitHubPullRequestInfo?
        let fetchedAt: Date
        let ttl: TimeInterval

        func isFresh(at now: Date) -> Bool {
            now.timeIntervalSince(fetchedAt) < ttl
        }
    }

    private let session: URLSession
    private let baseAPIURL: String
    private let nowProvider: @Sendable () -> Date
    private var cache: [String: CacheEntry] = [:]
    private var inFlight: [String: Task<GitHubPullRequestInfo?, Never>] = [:]
    private var rateLimitedUntil: Date = .distantPast

    public init(
        session: URLSession? = nil,
        baseAPIURL: String = "https://api.github.com",
        nowProvider: @escaping @Sendable () -> Date = { Date() }
    ) {
        if let session {
            self.session = session
        } else {
            let config = URLSessionConfiguration.ephemeral
            config.timeoutIntervalForRequest = 8
            config.timeoutIntervalForResource = 12
            config.httpShouldSetCookies = false
            config.httpCookieStorage = nil
            config.urlCache = nil
            self.session = URLSession(configuration: config)
        }
        self.baseAPIURL = baseAPIURL
        self.nowProvider = nowProvider
    }

    public func invalidateMutableEntries(extraKeys: Set<String> = []) {
        let normalizedExtras = Set(extraKeys.map { $0.lowercased() })
        for (key, entry) in cache {
            let state = entry.info?.state
            let isMutable = state == nil || state == .open || state == .draft || state == .unknown
            if isMutable || normalizedExtras.contains(key) {
                cache.removeValue(forKey: key)
            }
        }
    }

    public func resolve(
        _ pullRequests: [GitHubPullRequestInfo],
        forceRefresh: Bool = false
    ) async -> [GitHubPullRequestInfo] {
        guard !pullRequests.isEmpty else { return [] }
        return await withTaskGroup(of: (Int, GitHubPullRequestInfo).self) { group in
            for (idx, pr) in pullRequests.enumerated() {
                group.addTask {
                    let resolved = await self.resolveSingle(pr, forceRefresh: forceRefresh) ?? pr
                    return (idx, resolved)
                }
            }
            var ordered = pullRequests
            for await (idx, resolved) in group {
                ordered[idx] = resolved
            }
            return ordered
        }
    }

    public func resolveSingle(
        _ pr: GitHubPullRequestInfo,
        forceRefresh: Bool = false
    ) async -> GitHubPullRequestInfo? {
        let ownerRepo = pr.ownerRepo.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !ownerRepo.isEmpty, ownerRepo.contains("/"), pr.number > 0 else { return nil }

        let key = pr.canonicalKey
        let now = nowProvider()

        if !forceRefresh, let entry = cache[key], entry.isFresh(at: now) {
            return entry.info
        }
        if now < rateLimitedUntil {
            return cache[key]?.info
        }
        if let existingTask = inFlight[key] {
            return await existingTask.value
        }

        let task = Task<GitHubPullRequestInfo?, Never> {
            await self.fetchFromGitHubAPI(ownerRepo: ownerRepo, fallback: pr)
        }
        inFlight[key] = task
        let result = await task.value
        inFlight.removeValue(forKey: key)

        let completedAt = nowProvider()
        if let result {
            let ttl = Self.ttl(for: result.state)
            cache[key] = CacheEntry(info: result, fetchedAt: completedAt, ttl: ttl)
            return result
        }
        if completedAt >= rateLimitedUntil {
            let existingKnown = cache[key]?.info
            cache[key] = CacheEntry(info: existingKnown, fetchedAt: completedAt, ttl: Self.negativeCacheTTL)
        }
        return cache[key]?.info
    }

    private func fetchFromGitHubAPI(
        ownerRepo: String,
        fallback: GitHubPullRequestInfo
    ) async -> GitHubPullRequestInfo? {
        let trimmedBase = baseAPIURL.hasSuffix("/") ? String(baseAPIURL.dropLast()) : baseAPIURL
        guard let url = URL(string: "\(trimmedBase)/repos/\(ownerRepo)/pulls/\(fallback.number)") else {
            return nil
        }

        var req = URLRequest(url: url)
        req.httpMethod = "GET"
        req.cachePolicy = .reloadIgnoringLocalCacheData
        req.timeoutInterval = 8
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("PocketAntigravity", forHTTPHeaderField: "User-Agent")
        req.setValue("2022-11-28", forHTTPHeaderField: "X-GitHub-Api-Version")

        guard let (data, response) = try? await session.data(for: req),
              let http = response as? HTTPURLResponse else {
            return nil
        }

        if http.statusCode == 403 || http.statusCode == 429 {
            let remaining = http.value(forHTTPHeaderField: "X-RateLimit-Remaining")?
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if http.statusCode == 429 || remaining == "0" {
                let resetSec = http.value(forHTTPHeaderField: "X-RateLimit-Reset")
                    .flatMap { TimeInterval($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
                let resetDate = resetSec.map { Date(timeIntervalSince1970: $0) }
                    ?? nowProvider().addingTimeInterval(Self.rateLimitFallbackBackoff)
                if resetDate > rateLimitedUntil {
                    rateLimitedUntil = resetDate
                }
            }
            return nil
        }

        guard (200...299).contains(http.statusCode) else {
            return nil
        }

        return Self.parseGitHubPullRequestJSON(data: data, ownerRepo: ownerRepo, fallback: fallback)
    }

    public static func parseGitHubPullRequestJSON(
        data: Data,
        ownerRepo: String,
        fallback: GitHubPullRequestInfo
    ) -> GitHubPullRequestInfo? {
        guard let raw = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return nil
        }
        let rawState = raw["state"] as? String
        let mergedFlag = (raw["merged"] as? Bool) ?? false
        let mergedAt = (raw["merged_at"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let draftFlag = (raw["draft"] as? Bool) ?? false
        let resolvedState = GitHubPullRequestInfo.PRState.normalized(
            rawState: rawState,
            merged: mergedFlag || !(mergedAt ?? "").isEmpty,
            draft: draftFlag
        )

        let title = (raw["title"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let htmlURL = (raw["html_url"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let additions = (raw["additions"] as? Int) ?? fallback.additions
        let deletions = (raw["deletions"] as? Int) ?? fallback.deletions

        return GitHubPullRequestInfo(
            ownerRepo: ownerRepo,
            number: fallback.number,
            title: (title?.isEmpty == false ? title! : fallback.title),
            state: resolvedState,
            checksSummary: fallback.checksSummary,
            url: (htmlURL?.isEmpty == false ? htmlURL! : fallback.url),
            additions: additions,
            deletions: deletions
        )
    }

    public static func ttl(for state: GitHubPullRequestInfo.PRState) -> TimeInterval {
        switch state {
        case .merged, .closed:
            return terminalStateTTL
        case .open, .draft, .unknown:
            return mutableStateTTL
        }
    }
}
