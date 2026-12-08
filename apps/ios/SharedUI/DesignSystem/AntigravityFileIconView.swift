import AntigravityData
import SwiftUI

/// Adaptive Light & Dark file/language icon badge shared across all iOS surfaces
/// (tool call lists, diff review, file pickers, mention autocomplete, and overview sheets).
///
/// Extension-safe (zero `UIApplication.shared` usage) so it compiles cleanly in `PocketIon`,
/// `PocketIonLiveActivity`, and `PocketIonShare`.
public struct AntigravityFileIconView: View {
    public let kind: FileTypeIconKind
    public let size: CGFloat

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.colorSchemeContrast) private var colorSchemeContrast

    public init(kind: FileTypeIconKind, size: CGFloat = 18) {
        self.kind = kind
        self.size = size
    }

    public init(path: String, isDirectory: Bool = false, size: CGFloat = 18) {
        self.kind = FileTypeIconResolver.resolve(path, isDirectory: isDirectory)
        self.size = size
    }

    private var accentColor: Color {
        let hex = colorScheme == .dark ? kind.darkColorRgb : kind.lightColorRgb
        return AntigravityTheme.RGB(hex).swiftUIColor
    }

    private var fillOpacity: Double {
        let base: Double = if colorScheme == .dark {
            kind == .generic ? 0.12 : 0.16
        } else {
            kind == .generic ? 0.08 : 0.11
        }
        return colorSchemeContrast == .increased ? min(base + 0.06, 0.28) : base
    }

    private var borderOpacity: Double {
        let base: Double = if colorScheme == .dark {
            kind == .generic ? 0.22 : 0.28
        } else {
            kind == .generic ? 0.18 : 0.24
        }
        return colorSchemeContrast == .increased ? min(base + 0.14, 0.55) : base
    }

    private var cornerRadius: CGFloat {
        max(3.5, size * 0.25)
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        ZStack {
            shape.fill(accentColor.opacity(fillOpacity))
            shape.strokeBorder(accentColor.opacity(borderOpacity), lineWidth: 0.75)

            if let label = kind.badgeLabel {
                Text(label)
                    .font(badgeFont(for: label))
                    .tracking(label.count >= 3 ? -0.45 : (label.count == 2 ? -0.15 : 0))
                    .foregroundStyle(accentColor)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .allowsTightening(true)
                    .padding(.horizontal, 1.5)
                    .dynamicTypeSize(.medium)
            } else {
                Image(systemName: symbolName(for: kind))
                    .font(.system(size: max(9, size * 0.54), weight: .semibold))
                    .foregroundStyle(accentColor)
                    .dynamicTypeSize(.medium)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private func badgeFont(for label: String) -> Font {
        let scale: CGFloat = switch label.count {
        case 1: 0.56
        case 2: 0.44
        default: 0.34
        }
        return .system(size: max(6, size * scale), weight: .bold, design: .rounded)
    }

    private func symbolName(for kind: FileTypeIconKind) -> String {
        switch kind {
        case .sql: return "cylinder.split.1x2"
        case .docker: return "shippingbox.fill"
        case .git: return "arrow.triangle.branch"
        case .build: return "hammer.fill"
        case .env: return "key.fill"
        case .lockfile: return "lock.fill"
        case .config: return "gearshape.fill"
        case .csv: return "tablecells"
        case .image: return "photo"
        case .video: return "film"
        case .audio: return "waveform"
        case .archive: return "archivebox.fill"
        case .diff: return "plus.forwardslash.minus"
        case .license: return "checkmark.seal.fill"
        case .folder: return "folder.fill"
        default: return "doc.text"
        }
    }
}
