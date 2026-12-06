import Foundation
import XCTest
@testable import AntigravityData

final class FileTypeIconTests: XCTestCase {

    func testResolvesMainstreamProgrammingLanguages() {
        let cases: [(String, FileTypeIconKind)] = [
            ("AgentsHomeViewController.swift", .swift),
            ("CascadeChatScreen.kt", .kotlin),
            ("settings.kts", .kotlin),
            ("index.ts", .typescript),
            ("types.d.ts", .typescript),
            ("App.tsx", .tsx),
            ("server.mjs", .javascript),
            ("Widget.jsx", .jsx),
            ("scripts/verify.py", .python),
            ("internal/middleware/ratelimit.go", .go),
            ("go.mod", .go),
            ("src/main.rs", .rust),
            ("Cargo.toml", .rust),
            ("Main.java", .java),
            ("kernel.c", .c),
            ("engine.cpp", .cpp),
            ("bridge.mm", .cpp),
            ("engine.hpp", .cHeader),
            ("LegacyView.m", .objectiveC),
            ("Program.cs", .csharp),
            ("app.rb", .ruby),
            ("Podfile", .ruby),
            ("Gemfile", .ruby),
            ("index.php", .php),
            ("welcome.blade.php", .php),
            ("main.dart", .dart),
            ("Actor.scala", .scala),
            ("init.lua", .lua),
            ("script.pl", .perl),
            ("analysis.R", .rLang),
            ("worker.ex", .elixir),
            ("Main.hs", .haskell),
            ("build.zig", .zig),
        ]
        for (path, expected) in cases {
            XCTAssertEqual(FileTypeIconResolver.resolve(path), expected, "Failed for path: \(path)")
        }
    }

    func testResolvesWebDataInfraAndMediaFiles() {
        let cases: [(String, FileTypeIconKind)] = [
            ("index.html", .html),
            ("styles.css", .css),
            ("theme.scss", .sass),
            ("App.vue", .vue),
            ("Counter.svelte", .svelte),
            ("Landing.astro", .astro),
            ("package.json", .json),
            ("config/limits.yaml", .yaml),
            ("pyproject.toml", .toml),
            ("Info.plist", .xml),
            ("README.md", .markdown),
            ("README", .markdown),
            ("schema.graphql", .graphql),
            ("service.proto", .protobuf),
            ("experiment.ipynb", .jupyter),
            ("paper.tex", .latex),
            ("deploy.sh", .shell),
            (".zshrc", .shell),
            ("schema.sql", .sql),
            ("Dockerfile", .docker),
            ("Dockerfile.prod", .docker),
            ("docker-compose.yml", .docker),
            (".gitignore", .git),
            ("build.gradle.kts", .gradle),
            ("gradlew", .gradle),
            ("Makefile", .build),
            ("CMakeLists.txt", .build),
            ("main.tf", .terraform),
            ("flake.nix", .nix),
            (".env.local", .env),
            ("package-lock.json", .lockfile),
            ("Cargo.lock", .lockfile),
            ("Package.resolved", .lockfile),
            (".editorconfig", .config),
            ("LocalSigning.xcconfig", .config),
            ("metrics.csv", .csv),
            ("preview.png", .image),
            ("logo.svg", .svg),
            ("demo.mp4", .video),
            ("voice.m4a", .audio),
            ("spec.pdf", .pdf),
            ("bundle.tar.gz", .archive),
            ("Inter.woff2", .font),
            ("fix.patch", .diff),
            ("LICENSE", .license),
            ("NOTICE", .license),
            ("apps/ios/", .folder),
            ("PocketAntigravity.xcodeproj", .folder),
            ("unknown.xyz123", .generic),
            ("", .generic),
        ]
        for (path, expected) in cases {
            XCTAssertEqual(FileTypeIconResolver.resolve(path), expected, "Failed for path: \(path)")
        }
    }

    func testSanitizesUrisFragmentsQueriesAndMentionPrefix() {
        XCTAssertEqual(
            FileTypeIconResolver.resolve("file:///Users/dev/App/ViewController.swift#L1-120"),
            .swift
        )
        XCTAssertEqual(
            FileTypeIconResolver.resolve("@internal/middleware/ratelimit.go?ref=main"),
            .go
        )
        XCTAssertEqual(
            FileTypeIconResolver.resolve("apps/ios/App", isDirectory: true),
            .folder
        )
        XCTAssertEqual(
            FileTypeIconResolver.resolve("C:\\dev\\project\\Main.kt"),
            .kotlin
        )
    }

    func testAllLightAndDarkAccentsPassWcagContrastOnTintedTiles() {
        let lightSurface: UInt32 = 0xFFFFFF
        let darkSurface: UInt32 = 0x1B1B1E

        for kind in FileTypeIconKind.allCases {
            let blendedLight = alphaBlend(fg: kind.lightColorRgb, alpha: 0.11, bg: lightSurface)
            let lightRatio = contrastRatio(kind.lightColorRgb, blendedLight)
            XCTAssertGreaterThanOrEqual(
                lightRatio,
                4.5,
                "\(kind.rawValue) lightColorRgb=0x\(String(kind.lightColorRgb, radix: 16)) failed WCAG AA (\(lightRatio))"
            )

            let blendedDark = alphaBlend(fg: kind.darkColorRgb, alpha: 0.16, bg: darkSurface)
            let darkRatio = contrastRatio(kind.darkColorRgb, blendedDark)
            XCTAssertGreaterThanOrEqual(
                darkRatio,
                4.5,
                "\(kind.rawValue) darkColorRgb=0x\(String(kind.darkColorRgb, radix: 16)) failed WCAG AA (\(darkRatio))"
            )
        }
    }

    private func alphaBlend(fg: UInt32, alpha: Double, bg: UInt32) -> UInt32 {
        let r = UInt32(max(0, min(255, Double((fg >> 16) & 0xFF) * alpha + Double((bg >> 16) & 0xFF) * (1.0 - alpha))))
        let g = UInt32(max(0, min(255, Double((fg >> 8) & 0xFF) * alpha + Double((bg >> 8) & 0xFF) * (1.0 - alpha))))
        let b = UInt32(max(0, min(255, Double(fg & 0xFF) * alpha + Double(bg & 0xFF) * (1.0 - alpha))))
        return (r << 16) | (g << 8) | b
    }

    private func relativeLuminance(_ rgb: UInt32) -> Double {
        func channel(_ c: UInt32) -> Double {
            let s = Double(c) / 255.0
            return s <= 0.03928 ? s / 12.92 : pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel((rgb >> 16) & 0xFF)
            + 0.7152 * channel((rgb >> 8) & 0xFF)
            + 0.0722 * channel(rgb & 0xFF)
    }

    private func contrastRatio(_ rgb1: UInt32, _ rgb2: UInt32) -> Double {
        let l1 = relativeLuminance(rgb1)
        let l2 = relativeLuminance(rgb2)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}
