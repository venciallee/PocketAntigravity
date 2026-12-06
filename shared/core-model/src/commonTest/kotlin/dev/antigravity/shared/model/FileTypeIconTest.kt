package dev.antigravity.shared.model

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileTypeIconTest {

    @Test
    fun resolvesMainstreamProgrammingLanguages() {
        val cases = listOf(
            "AgentsHomeViewController.swift" to FileTypeIconKind.SWIFT,
            "CascadeChatScreen.kt" to FileTypeIconKind.KOTLIN,
            "settings.kts" to FileTypeIconKind.KOTLIN,
            "index.ts" to FileTypeIconKind.TYPESCRIPT,
            "types.d.ts" to FileTypeIconKind.TYPESCRIPT,
            "App.tsx" to FileTypeIconKind.TSX,
            "server.mjs" to FileTypeIconKind.JAVASCRIPT,
            "Widget.jsx" to FileTypeIconKind.JSX,
            "scripts/verify.py" to FileTypeIconKind.PYTHON,
            "internal/middleware/ratelimit.go" to FileTypeIconKind.GO,
            "go.mod" to FileTypeIconKind.GO,
            "src/main.rs" to FileTypeIconKind.RUST,
            "Cargo.toml" to FileTypeIconKind.RUST,
            "Main.java" to FileTypeIconKind.JAVA,
            "kernel.c" to FileTypeIconKind.C,
            "engine.cpp" to FileTypeIconKind.CPP,
            "bridge.mm" to FileTypeIconKind.CPP,
            "engine.hpp" to FileTypeIconKind.C_HEADER,
            "LegacyView.m" to FileTypeIconKind.OBJECTIVE_C,
            "Program.cs" to FileTypeIconKind.CSHARP,
            "app.rb" to FileTypeIconKind.RUBY,
            "Podfile" to FileTypeIconKind.RUBY,
            "Gemfile" to FileTypeIconKind.RUBY,
            "index.php" to FileTypeIconKind.PHP,
            "welcome.blade.php" to FileTypeIconKind.PHP,
            "main.dart" to FileTypeIconKind.DART,
            "Actor.scala" to FileTypeIconKind.SCALA,
            "init.lua" to FileTypeIconKind.LUA,
            "script.pl" to FileTypeIconKind.PERL,
            "analysis.R" to FileTypeIconKind.R_LANG,
            "worker.ex" to FileTypeIconKind.ELIXIR,
            "Main.hs" to FileTypeIconKind.HASKELL,
            "build.zig" to FileTypeIconKind.ZIG,
        )
        cases.forEach { (path, expected) ->
            assertEquals(expected, FileTypeIconResolver.resolve(path), "Failed for path: $path")
        }
    }

    @Test
    fun resolvesWebDataInfraAndMediaFiles() {
        val cases = listOf(
            "index.html" to FileTypeIconKind.HTML,
            "styles.css" to FileTypeIconKind.CSS,
            "theme.scss" to FileTypeIconKind.SASS,
            "App.vue" to FileTypeIconKind.VUE,
            "Counter.svelte" to FileTypeIconKind.SVELTE,
            "Landing.astro" to FileTypeIconKind.ASTRO,
            "package.json" to FileTypeIconKind.JSON,
            "config/limits.yaml" to FileTypeIconKind.YAML,
            "pyproject.toml" to FileTypeIconKind.TOML,
            "Info.plist" to FileTypeIconKind.XML,
            "README.md" to FileTypeIconKind.MARKDOWN,
            "README" to FileTypeIconKind.MARKDOWN,
            "schema.graphql" to FileTypeIconKind.GRAPHQL,
            "service.proto" to FileTypeIconKind.PROTOBUF,
            "experiment.ipynb" to FileTypeIconKind.JUPYTER,
            "paper.tex" to FileTypeIconKind.LATEX,
            "deploy.sh" to FileTypeIconKind.SHELL,
            ".zshrc" to FileTypeIconKind.SHELL,
            "schema.sql" to FileTypeIconKind.SQL,
            "Dockerfile" to FileTypeIconKind.DOCKER,
            "Dockerfile.prod" to FileTypeIconKind.DOCKER,
            "docker-compose.yml" to FileTypeIconKind.DOCKER,
            ".gitignore" to FileTypeIconKind.GIT,
            "build.gradle.kts" to FileTypeIconKind.GRADLE,
            "gradlew" to FileTypeIconKind.GRADLE,
            "Makefile" to FileTypeIconKind.BUILD,
            "CMakeLists.txt" to FileTypeIconKind.BUILD,
            "main.tf" to FileTypeIconKind.TERRAFORM,
            "flake.nix" to FileTypeIconKind.NIX,
            ".env.local" to FileTypeIconKind.ENV,
            "package-lock.json" to FileTypeIconKind.LOCKFILE,
            "Cargo.lock" to FileTypeIconKind.LOCKFILE,
            "Package.resolved" to FileTypeIconKind.LOCKFILE,
            ".editorconfig" to FileTypeIconKind.CONFIG,
            "LocalSigning.xcconfig" to FileTypeIconKind.CONFIG,
            "metrics.csv" to FileTypeIconKind.CSV,
            "preview.png" to FileTypeIconKind.IMAGE,
            "logo.svg" to FileTypeIconKind.SVG,
            "demo.mp4" to FileTypeIconKind.VIDEO,
            "voice.m4a" to FileTypeIconKind.AUDIO,
            "spec.pdf" to FileTypeIconKind.PDF,
            "bundle.tar.gz" to FileTypeIconKind.ARCHIVE,
            "Inter.woff2" to FileTypeIconKind.FONT,
            "fix.patch" to FileTypeIconKind.DIFF,
            "LICENSE" to FileTypeIconKind.LICENSE,
            "NOTICE" to FileTypeIconKind.LICENSE,
            "apps/ios/" to FileTypeIconKind.FOLDER,
            "PocketAntigravity.xcodeproj" to FileTypeIconKind.FOLDER,
            "unknown.xyz123" to FileTypeIconKind.GENERIC,
            "" to FileTypeIconKind.GENERIC,
        )
        cases.forEach { (path, expected) ->
            assertEquals(expected, FileTypeIconResolver.resolve(path), "Failed for path: $path")
        }
    }

    @Test
    fun sanitizesUrisFragmentsQueriesAndMentionPrefix() {
        assertEquals(
            FileTypeIconKind.SWIFT,
            FileTypeIconResolver.resolve("file:///Users/dev/App/ViewController.swift#L1-120"),
        )
        assertEquals(
            FileTypeIconKind.GO,
            FileTypeIconResolver.resolve("@internal/middleware/ratelimit.go?ref=main"),
        )
        assertEquals(
            FileTypeIconKind.FOLDER,
            FileTypeIconResolver.resolve("apps/ios/App", isDirectory = true),
        )
        assertEquals(
            FileTypeIconKind.KOTLIN,
            FileTypeIconResolver.resolve("C:\\dev\\project\\Main.kt"),
        )
    }

    @Test
    fun allLightAndDarkAccentsPassWcagContrastOnTintedTiles() {
        val lightSurface = 0xFFFFFFL
        val darkSurface = 0x1B1B1EL

        FileTypeIconKind.entries.forEach { kind ->
            val blendedLightBg = alphaBlend(fg = kind.lightColorRgb, alpha = 0.11, bg = lightSurface)
            val lightContrast = contrastRatio(kind.lightColorRgb, blendedLightBg)
            assertTrue(
                lightContrast >= 4.5,
                "${kind.name} lightColorRgb=0x${kind.lightColorRgb.toString(16)} has low contrast ($lightContrast) on light tile",
            )

            val blendedDarkBg = alphaBlend(fg = kind.darkColorRgb, alpha = 0.16, bg = darkSurface)
            val darkContrast = contrastRatio(kind.darkColorRgb, blendedDarkBg)
            assertTrue(
                darkContrast >= 4.5,
                "${kind.name} darkColorRgb=0x${kind.darkColorRgb.toString(16)} has low contrast ($darkContrast) on dark tile",
            )
        }
    }

    private fun alphaBlend(fg: Long, alpha: Double, bg: Long): Long {
        val r = (((fg shr 16) and 0xFF) * alpha + ((bg shr 16) and 0xFF) * (1.0 - alpha)).toLong().coerceIn(0, 255)
        val g = (((fg shr 8) and 0xFF) * alpha + ((bg shr 8) and 0xFF) * (1.0 - alpha)).toLong().coerceIn(0, 255)
        val b = ((fg and 0xFF) * alpha + (bg and 0xFF) * (1.0 - alpha)).toLong().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    private fun relativeLuminance(rgb: Long): Double {
        fun channel(c: Long): Double {
            val s = c.toDouble() / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel((rgb shr 16) and 0xFF)
        val g = channel((rgb shr 8) and 0xFF)
        val b = channel(rgb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(rgb1: Long, rgb2: Long): Double {
        val l1 = relativeLuminance(rgb1)
        val l2 = relativeLuminance(rgb2)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }
}
