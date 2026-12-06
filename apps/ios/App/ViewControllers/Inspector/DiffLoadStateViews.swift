import SwiftUI
import AntigravityData

// Loading, refresh and failure states shared by `TurnDiffReviewViewController` and
// `SingleFileDiffSheetView`, so a slow or failed load never reads as "no changes".
// Android parity: `ui/review/DiffLoadStates.kt`.

/// Placeholder code rows shown while a diff is loading; keeps the final layout so nothing jumps.
struct DiffSkeletonRows: View {
    var rowCount: Int = 12
    var seed: Int = 0

    private static let widthFractions: [CGFloat] = [0.62, 0.38, 0.74, 0.55, 0.81, 0.46, 0.69, 0.33, 0.77, 0.58, 0.5, 0.72]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(0..<rowCount, id: \.self) { idx in
                HStack(spacing: 14) {
                    bar.frame(width: 16)
                    GeometryReader { geo in
                        bar.frame(width: geo.size.width * Self.widthFractions[(idx + seed) % Self.widthFractions.count])
                    }
                    .frame(height: 9)
                }
                .frame(height: 23)
                .padding(.leading, 18)
                .padding(.trailing, 14)
            }
        }
        .accessibilityHidden(true)
    }

    private var bar: some View {
        RoundedRectangle(cornerRadius: 4.5, style: .continuous)
            .fill(AntigravityTheme.surfaceSubtleBox)
            .frame(height: 9)
    }
}

/// Slim "still syncing" strip shown while fresher changes load behind content that is already visible.
struct DiffSyncStrip: View {
    let lang: AppLanguage

    var body: some View {
        HStack(spacing: 6) {
            ProgressView()
                .controlSize(.mini)
                .tint(AntigravityTheme.inkSecondary)
            Text(lang.t("Syncing latest changes from host…", "正在从主机同步最新变更…"))
                .font(.system(size: 11.5))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 6)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("diff-sync-strip")
    }
}

/// Full-area failure state with the reason and a retry, used when there is nothing else to show.
struct DiffLoadFailureView: View {
    let failure: DiffLoadFailure
    let lang: AppLanguage
    var title: String? = nil
    let onRetry: () -> Void

    var body: some View {
        VStack(spacing: 10) {
            Image(systemName: "exclamationmark.triangle")
                .font(.system(size: 21, weight: .semibold))
                .foregroundStyle(AntigravityTheme.statusError)
                .frame(width: 52, height: 52)
                .background(AntigravityTheme.statusError.opacity(0.12), in: Circle())

            Text(title ?? Self.defaultTitle(for: failure, lang: lang))
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .multilineTextAlignment(.center)

            Text(Self.message(for: failure, lang: lang))
                .font(.system(size: 13))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .lineLimit(4)

            if failure.kind == .auth {
                Text(failure.detail)
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
            }

            if failure.kind != .unsupported {
                Button(action: onRetry) {
                    Text(lang.t("Retry", "重试"))
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .padding(.horizontal, 26)
                        .frame(minHeight: 40)
                        .background(AntigravityTheme.accentPeriwinkle, in: Capsule())
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.top, 4)
                .accessibilityIdentifier("btn-diff-retry")
            }
        }
        .padding(.horizontal, 30)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-load-failed")
    }

    static func defaultTitle(for failure: DiffLoadFailure, lang: AppLanguage) -> String {
        switch failure.kind {
        case .auth: return lang.t("The host rejected access", "主机拒绝了访问")
        case .unsupported: return lang.t("This host can't load changes", "此主机不支持加载变更")
        case .other: return lang.t("Couldn't load changes", "变更加载失败")
        }
    }

    static func message(for failure: DiffLoadFailure, lang: AppLanguage) -> String {
        switch failure.kind {
        case .auth: return lang.t("Sign in again on the host, then retry.", "请在主机端重新登录后再重试。")
        case .unsupported, .other: return failure.detail
        }
    }
}

/// Banner shown above content that is still visible after a refresh failed (e.g. step fallback).
struct DiffRefreshFailedBanner: View {
    let failure: DiffLoadFailure
    let lang: AppLanguage
    let onRetry: () -> Void

    private var text: String {
        switch failure.kind {
        case .auth:
            return lang.t("Host rejected access · these may not be the latest changes", "主机拒绝了访问，当前显示的可能不是最新变更")
        case .unsupported:
            return lang.t("Full diff unavailable · showing edits recorded in this conversation", "主机不支持完整对比，以下是对话中记录的编辑")
        case .other:
            return lang.t("Couldn't refresh · these may not be the latest changes", "未能刷新，当前显示的可能不是最新变更")
        }
    }

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(AntigravityTheme.statusWaiting)
            Text(text)
                .font(.system(size: 12.5))
                .foregroundStyle(AntigravityTheme.inkLabel)
                .lineLimit(2)
                .frame(maxWidth: .infinity, alignment: .leading)
            if failure.kind != .unsupported {
                Button(lang.t("Retry", "重试"), action: onRetry)
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    .accessibilityIdentifier("btn-diff-banner-retry")
            }
        }
        .padding(.leading, 12)
        .padding(.trailing, 10)
        .background(
            AntigravityTheme.statusWaiting.opacity(0.09),
            in: RoundedRectangle(cornerRadius: 12, style: .continuous)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(AntigravityTheme.statusWaiting.opacity(0.22), lineWidth: 1)
        )
        .padding(.horizontal, 14)
        .padding(.bottom, 8)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-refresh-failed-banner")
    }
}

/// Separator between hunks: "N unchanged lines" when the ranges parse, the raw `@@` header otherwise,
/// and nothing when no lines are hidden.
struct DiffHunkGapRow: View {
    let header: String
    let hiddenLineCount: Int?
    let lang: AppLanguage

    var body: some View {
        if let count = hiddenLineCount {
            if count > 0 {
                HStack(spacing: 10) {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: 24)
                    Text(count == 1 ? lang.t("1 unchanged line", "1 行未改动") : lang.t("\(count) unchanged lines", "\(count) 行未改动"))
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer(minLength: 0)
                }
                .padding(.leading, 12)
                .padding(.vertical, 7)
                .background(AntigravityTheme.surfaceObsidian)
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("diff-hunk-gap")
            }
        } else {
            HStack {
                Text(header)
                    .font(.system(size: 11.5, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                    .truncationMode(.tail)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 6)
            .background(AntigravityTheme.surfaceObsidian)
        }
    }
}
