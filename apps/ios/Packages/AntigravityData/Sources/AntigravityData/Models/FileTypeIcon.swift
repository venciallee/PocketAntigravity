import Foundation

/// Platform-neutral semantic file type icon classification mirrored 1:1 with KMP `FileTypeIconKind`.
///
/// Pure Swift 6 (zero UIKit/SwiftUI/AntigravityShared imports) so it remains safe inside
/// WidgetKit, Live Activity, and Share extensions.
public enum FileTypeIconKind: String, ResilientStringEnum, Equatable, Hashable, CaseIterable, Sendable {
    // Mainstream Programming Languages
    case swift
    case kotlin
    case typescript
    case tsx
    case javascript
    case jsx
    case python
    case go
    case rust
    case java
    case c
    case cpp
    case cHeader
    case objectiveC
    case csharp
    case ruby
    case php
    case dart
    case scala
    case lua
    case perl
    case rLang
    case elixir
    case haskell
    case zig

    // Web & Frontend Frameworks
    case html
    case css
    case sass
    case vue
    case svelte
    case astro

    // Data, Markup, Schemas & Docs
    case json
    case yaml
    case toml
    case xml
    case markdown
    case graphql
    case protobuf
    case jupyter
    case latex

    // Shell, Infra, Build & DevOps
    case shell
    case sql
    case docker
    case git
    case gradle
    case build
    case terraform
    case nix
    case env
    case lockfile
    case config

    // Media, Documents & Assets
    case csv
    case image
    case svg
    case video
    case audio
    case pdf
    case archive
    case font
    case diff
    case license

    // Structural & Fallback
    case folder
    case generic

    public static var unknownFallback: FileTypeIconKind { .generic }

    /// Concise typographic monogram (`Sw`, `Kt`, `TS`, `{}`, `<>`, `>_`, …) or `nil` when rendered via SF Symbol.
    public var badgeLabel: String? {
        switch self {
        case .swift: return "Sw"
        case .kotlin: return "Kt"
        case .typescript: return "TS"
        case .tsx: return "TSX"
        case .javascript: return "JS"
        case .jsx: return "JSX"
        case .python: return "Py"
        case .go: return "Go"
        case .rust: return "Rs"
        case .java: return "Jv"
        case .c: return "C"
        case .cpp: return "C++"
        case .cHeader: return "H"
        case .objectiveC: return "Oc"
        case .csharp: return "C#"
        case .ruby: return "Rb"
        case .php: return "PHP"
        case .dart: return "Dt"
        case .scala: return "Sc"
        case .lua: return "Lua"
        case .perl: return "Pl"
        case .rLang: return "R"
        case .elixir: return "Ex"
        case .haskell: return "λ"
        case .zig: return "Zig"
        case .html: return "<>"
        case .css: return "#"
        case .sass: return "S#"
        case .vue: return "V"
        case .svelte: return "Sv"
        case .astro: return "As"
        case .json: return "{}"
        case .yaml: return "YML"
        case .toml: return "TML"
        case .xml: return "XML"
        case .markdown: return "M↓"
        case .graphql: return "GQL"
        case .protobuf: return "Pb"
        case .jupyter: return "Nb"
        case .latex: return "TeX"
        case .shell: return ">_"
        case .gradle: return "Gr"
        case .terraform: return "Tf"
        case .nix: return "Nix"
        case .svg: return "SVG"
        case .pdf: return "PDF"
        case .font: return "Aa"
        case .sql, .docker, .git, .build, .env, .lockfile, .config,
             .csv, .image, .video, .audio, .archive, .diff, .license,
             .folder, .generic:
            return nil
        }
    }

    /// 24-bit RGB hex accent tuned for Matte OLED Obsidian dark mode (WCAG AA >= 4.5:1 on dark tiles).
    public var darkColorRgb: UInt32 {
        switch self {
        case .swift: return 0xFF7A59
        case .kotlin: return 0xBC8CFF
        case .typescript: return 0x63A9FA
        case .tsx: return 0x4DD2F0
        case .javascript: return 0xF2CA52
        case .jsx: return 0xF4B740
        case .python: return 0x66B2F5
        case .go: return 0x4FD6EA
        case .rust: return 0xF09462
        case .java: return 0xF57B63
        case .c: return 0x78ACE8
        case .cpp: return 0x6B9FF5
        case .cHeader: return 0xB794F6
        case .objectiveC: return 0x74AEF8
        case .csharp: return 0xA882F5
        case .ruby: return 0xF77474
        case .php: return 0x99A0F5
        case .dart: return 0x4DC8F5
        case .scala: return 0xF57171
        case .lua: return 0x7BA6F7
        case .perl: return 0x62C8DE
        case .rLang: return 0x75A8F5
        case .elixir: return 0xC78BF7
        case .haskell: return 0xB394F7
        case .zig: return 0xF5B547
        case .html: return 0xF5845B
        case .css: return 0x68A8F8
        case .sass: return 0xF47CB8
        case .vue: return 0x52D68A
        case .svelte: return 0xFA7E52
        case .astro: return 0xF78754
        case .json: return 0xEBC246
        case .yaml: return 0xF77B92
        case .toml: return 0xA4B2C4
        case .xml: return 0xF2AD49
        case .markdown: return 0x72C2F5
        case .graphql: return 0xF47AB8
        case .protobuf: return 0x929DF7
        case .jupyter: return 0xF7934C
        case .latex: return 0x4FD1B8
        case .shell: return 0x58D68D
        case .sql: return 0x6DAEF8
        case .docker: return 0x4EC3F5
        case .git: return 0xF77F52
        case .gradle: return 0x45D4C0
        case .build: return 0xF2B249
        case .terraform: return 0xB292F7
        case .nix: return 0x74B4F5
        case .env: return 0xF2BD4B
        case .lockfile: return 0x9EAAB8
        case .config: return 0x9EABB8
        case .csv: return 0x52D48E
        case .image: return 0xC68EF7
        case .svg: return 0xF2B544
        case .video: return 0x8F9AF7
        case .audio: return 0xF77C96
        case .pdf: return 0xF77474
        case .archive: return 0xEDAF4A
        case .font: return 0xA2AEFA
        case .diff: return 0x5AD492
        case .license: return 0xF0BC4D
        case .folder: return 0x6DAEF8
        case .generic: return 0x9A9EA8
        }
    }

    /// 24-bit RGB hex accent tuned for Apple HIG Porcelain light mode (WCAG AA >= 4.5:1 on light tiles).
    public var lightColorRgb: UInt32 {
        switch self {
        case .swift: return 0xC23B17
        case .kotlin: return 0x6D28D9
        case .typescript: return 0x1D4ED8
        case .tsx: return 0x0369A1
        case .javascript: return 0x925E00
        case .jsx: return 0x9A5B00
        case .python: return 0x1E56A0
        case .go: return 0x0E7490
        case .rust: return 0xA64212
        case .java: return 0xB83227
        case .c: return 0x25539E
        case .cpp: return 0x1D4ED8
        case .cHeader: return 0x6D28D9
        case .objectiveC: return 0x1E4FA8
        case .csharp: return 0x6B21A8
        case .ruby: return 0xB91C1C
        case .php: return 0x4338CA
        case .dart: return 0x0369A1
        case .scala: return 0xB91C1C
        case .lua: return 0x1E40AF
        case .perl: return 0x0E7490
        case .rLang: return 0x1D4ED8
        case .elixir: return 0x7E22CE
        case .haskell: return 0x6D28D9
        case .zig: return 0x9A5800
        case .html: return 0xBF3B17
        case .css: return 0x1D4ED8
        case .sass: return 0xAE1757
        case .vue: return 0x157347
        case .svelte: return 0xC23B17
        case .astro: return 0xB83D14
        case .json: return 0x8F5E00
        case .yaml: return 0xB5163B
        case .toml: return 0x475569
        case .xml: return 0x9A5600
        case .markdown: return 0x0B63A3
        case .graphql: return 0xAE1757
        case .protobuf: return 0x4338CA
        case .jupyter: return 0xAD430A
        case .latex: return 0x0F766E
        case .shell: return 0x157347
        case .sql: return 0x1D4ED8
        case .docker: return 0x0369A1
        case .git: return 0xBF3D14
        case .gradle: return 0x0F766E
        case .build: return 0x9A5600
        case .terraform: return 0x6D28D9
        case .nix: return 0x1E56A0
        case .env: return 0x945B00
        case .lockfile: return 0x475569
        case .config: return 0x475569
        case .csv: return 0x157347
        case .image: return 0x7E22CE
        case .svg: return 0x9A5800
        case .video: return 0x4338CA
        case .audio: return 0xB81842
        case .pdf: return 0xB91C1C
        case .archive: return 0x965800
        case .font: return 0x4338CA
        case .diff: return 0x157347
        case .license: return 0x945B00
        case .folder: return 0x1D55D6
        case .generic: return 0x5B6170
        }
    }

    public var accessibleLabel: String {
        switch self {
        case .swift: return "Swift"
        case .kotlin: return "Kotlin"
        case .typescript: return "TypeScript"
        case .tsx: return "TypeScript React"
        case .javascript: return "JavaScript"
        case .jsx: return "JavaScript React"
        case .python: return "Python"
        case .go: return "Go"
        case .rust: return "Rust"
        case .java: return "Java"
        case .c: return "C"
        case .cpp: return "C++"
        case .cHeader: return "Header"
        case .objectiveC: return "Objective-C"
        case .csharp: return "C#"
        case .ruby: return "Ruby"
        case .php: return "PHP"
        case .dart: return "Dart"
        case .scala: return "Scala"
        case .lua: return "Lua"
        case .perl: return "Perl"
        case .rLang: return "R"
        case .elixir: return "Elixir"
        case .haskell: return "Haskell"
        case .zig: return "Zig"
        case .html: return "HTML"
        case .css: return "CSS"
        case .sass: return "Sass"
        case .vue: return "Vue"
        case .svelte: return "Svelte"
        case .astro: return "Astro"
        case .json: return "JSON"
        case .yaml: return "YAML"
        case .toml: return "TOML"
        case .xml: return "XML"
        case .markdown: return "Markdown"
        case .graphql: return "GraphQL"
        case .protobuf: return "Protobuf"
        case .jupyter: return "Jupyter Notebook"
        case .latex: return "LaTeX"
        case .shell: return "Shell Script"
        case .sql: return "SQL Database"
        case .docker: return "Docker"
        case .git: return "Git"
        case .gradle: return "Gradle"
        case .build: return "Build File"
        case .terraform: return "Terraform"
        case .nix: return "Nix"
        case .env: return "Environment"
        case .lockfile: return "Lockfile"
        case .config: return "Configuration"
        case .csv: return "Spreadsheet"
        case .image: return "Image"
        case .svg: return "SVG Vector"
        case .video: return "Video"
        case .audio: return "Audio"
        case .pdf: return "PDF Document"
        case .archive: return "Archive"
        case .font: return "Font"
        case .diff: return "Diff Patch"
        case .license: return "License"
        case .folder: return "Folder"
        case .generic: return "File"
        }
    }
}

/// Deterministic cross-platform resolver mapping any file path, URI, or filename to its `FileTypeIconKind`.
public enum FileTypeIconResolver {

    public static func resolve(_ pathOrName: String, isDirectory: Bool = false) -> FileTypeIconKind {
        if isDirectory { return .folder }

        let cleaned = sanitizePath(pathOrName)
        if cleaned.isEmpty { return .generic }
        if cleaned.hasSuffix("/") { return .folder }

        let fileName = cleaned.split(separator: "/").last.map(String.init) ?? cleaned
        let lowerName = fileName.lowercased()

        // 1. Exact filenames & well-known prefix/suffix patterns
        if let exact = resolveExactOrPatternName(lowerName) {
            return exact
        }

        // 2. Compound extensions (evaluated before single extension)
        if let compound = resolveCompoundExtension(lowerName) {
            return compound
        }

        // 3. Single file extension
        guard let dotIndex = lowerName.lastIndex(of: "."),
              dotIndex > lowerName.startIndex,
              lowerName.index(after: dotIndex) < lowerName.endIndex else {
            return .generic
        }
        let ext = String(lowerName[lowerName.index(after: dotIndex)...])
        return resolveExtension(ext)
    }

    private static func sanitizePath(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.hasPrefix("@") {
            s = String(s.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if s.lowercased().hasPrefix("file://") {
            s = String(s.dropFirst("file://".count))
        }
        if let fragmentIdx = s.firstIndex(of: "#") {
            s = String(s[..<fragmentIdx])
        }
        if let queryIdx = s.firstIndex(of: "?") {
            s = String(s[..<queryIdx])
        }
        return s.replacingOccurrences(of: "\\", with: "/").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func resolveExactOrPatternName(_ lowerName: String) -> FileTypeIconKind? {
        if lockfileExactNames.contains(lowerName) ||
            lowerName.hasSuffix(".lock") ||
            lowerName.hasSuffix(".lockfile") {
            return .lockfile
        }

        if lowerName == "dockerfile" ||
            lowerName.hasPrefix("dockerfile.") ||
            lowerName.hasSuffix(".dockerfile") ||
            lowerName == ".dockerignore" ||
            lowerName == "docker-compose.yml" ||
            lowerName == "docker-compose.yaml" ||
            lowerName == "compose.yml" ||
            lowerName == "compose.yaml" ||
            (lowerName.hasPrefix("docker-compose.") && (lowerName.hasSuffix(".yml") || lowerName.hasSuffix(".yaml"))) {
            return .docker
        }

        if lowerName == ".gitignore" ||
            lowerName == ".gitattributes" ||
            lowerName == ".gitmodules" ||
            lowerName == ".gitconfig" ||
            lowerName == ".gitkeep" ||
            lowerName == ".git-blame-ignore-revs" {
            return .git
        }

        if lowerName == ".env" || lowerName.hasPrefix(".env.") {
            return .env
        }

        if lowerName == "go.mod" || lowerName == "go.sum" || lowerName == "go.work" || lowerName == "go.work.sum" {
            return .go
        }

        if lowerName == "cargo.toml" {
            return .rust
        }

        if rubyExactNames.contains(lowerName) {
            return .ruby
        }

        if buildExactNames.contains(lowerName) {
            return .build
        }

        if lowerName == "gradlew" || lowerName == "gradlew.bat" {
            return .gradle
        }

        if shellExactNames.contains(lowerName) {
            return .shell
        }

        if lowerName == "license" ||
            lowerName.hasPrefix("license.") ||
            lowerName == "licence" ||
            lowerName.hasPrefix("licence.") ||
            lowerName == "notice" ||
            lowerName.hasPrefix("notice.") ||
            lowerName == "copying" ||
            lowerName.hasPrefix("copying.") {
            return .license
        }

        if lowerName == "readme" {
            return .markdown
        }

        if configExactNames.contains(lowerName) ||
            lowerName.hasPrefix(".eslintrc") ||
            lowerName.hasPrefix(".prettierrc") ||
            lowerName.hasPrefix(".babelrc") ||
            lowerName.hasPrefix(".stylelintrc") {
            return .config
        }

        if lowerName.hasSuffix(".xcodeproj") ||
            lowerName.hasSuffix(".xcworkspace") ||
            lowerName.hasSuffix(".xcassets") {
            return .folder
        }

        return nil
    }

    private static func resolveCompoundExtension(_ lowerName: String) -> FileTypeIconKind? {
        if lowerName.hasSuffix(".gradle.kts") { return .gradle }
        if lowerName.hasSuffix(".d.ts") || lowerName.hasSuffix(".d.mts") || lowerName.hasSuffix(".d.cts") {
            return .typescript
        }
        if lowerName.hasSuffix(".blade.php") { return .php }
        if lowerName.hasSuffix(".tar.gz") ||
            lowerName.hasSuffix(".tar.bz2") ||
            lowerName.hasSuffix(".tar.xz") ||
            lowerName.hasSuffix(".tar.zst") {
            return .archive
        }
        return nil
    }

    private static func resolveExtension(_ ext: String) -> FileTypeIconKind {
        switch ext {
        // Mainstream Languages
        case "swift": return .swift
        case "kt", "kts": return .kotlin
        case "ts", "mts", "cts": return .typescript
        case "tsx": return .tsx
        case "js", "mjs", "cjs": return .javascript
        case "jsx": return .jsx
        case "py", "pyw", "pyi", "pyx": return .python
        case "go": return .go
        case "rs": return .rust
        case "java": return .java
        case "c": return .c
        case "cpp", "cc", "cxx", "c++", "mm": return .cpp
        case "h", "hpp", "hh", "hxx", "h++": return .cHeader
        case "m": return .objectiveC
        case "cs", "csx": return .csharp
        case "rb", "erb", "rake", "gemspec": return .ruby
        case "php", "phtml": return .php
        case "dart": return .dart
        case "scala", "sc": return .scala
        case "lua": return .lua
        case "pl", "pm", "t": return .perl
        case "r", "rmd": return .rLang
        case "ex", "exs": return .elixir
        case "hs", "lhs": return .haskell
        case "zig", "zon": return .zig

        // Web & Frontend
        case "html", "htm", "xhtml": return .html
        case "css": return .css
        case "scss", "sass", "less", "styl": return .sass
        case "vue": return .vue
        case "svelte": return .svelte
        case "astro": return .astro

        // Data, Markup & Schemas
        case "json", "jsonc", "json5", "jsonl", "ndjson", "geojson", "arb": return .json
        case "yml", "yaml": return .yaml
        case "toml": return .toml
        case "xml", "plist", "xaml", "xsd", "xsl", "xslt", "storyboard", "xib", "entitlements", "csproj", "fsproj":
            return .xml
        case "md", "markdown", "mdx", "rst": return .markdown
        case "graphql", "gql": return .graphql
        case "proto": return .protobuf
        case "ipynb": return .jupyter
        case "tex", "latex", "bib", "sty", "cls": return .latex

        // Shell, Infra & Build
        case "sh", "bash", "zsh", "fish", "ksh", "ps1", "psm1", "bat", "cmd": return .shell
        case "sql", "sqlite", "sqlite3", "db", "prisma": return .sql
        case "gradle", "groovy": return .gradle
        case "cmake", "mk", "bzl", "bazel", "ninja", "podspec": return .build
        case "tf", "tfvars", "hcl": return .terraform
        case "nix": return .nix
        case "env", "pem", "key", "crt", "cer", "p12", "jks", "keystore": return .env
        case "ini", "cfg", "conf", "properties", "xcconfig", "pbxproj", "editorconfig", "rc": return .config

        // Media, Documents & Assets
        case "csv", "tsv", "xls", "xlsx", "ods": return .csv
        case "png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "ico", "bmp", "tif", "tiff", "avif": return .image
        case "svg": return .svg
        case "mp4", "mov", "m4v", "webm", "mkv", "avi", "wmv": return .video
        case "mp3", "wav", "m4a", "aac", "flac", "ogg", "opus", "caf": return .audio
        case "pdf": return .pdf
        case "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "jar", "war", "ipa", "apk", "aab", "dmg", "whl":
            return .archive
        case "ttf", "otf", "woff", "woff2", "eot": return .font
        case "diff", "patch": return .diff

        default: return .generic
        }
    }

    private static let lockfileExactNames: Set<String> = [
        "package-lock.json",
        "pnpm-lock.yaml",
        "yarn.lock",
        "bun.lockb",
        "bun.lock",
        "cargo.lock",
        "podfile.lock",
        "gemfile.lock",
        "poetry.lock",
        "uv.lock",
        "pipfile.lock",
        "composer.lock",
        "flake.lock",
        "package.resolved",
        "gradle.lockfile",
        "pubspec.lock",
        "mix.lock",
    ]

    private static let rubyExactNames: Set<String> = [
        "gemfile",
        "podfile",
        "fastfile",
        "appfile",
        "matchfile",
        "gymfile",
        "deliverfile",
        "snapfile",
        "brewfile",
        "vagrantfile",
        "berksfile",
        "capfile",
        "guardfile",
        "rakefile",
    ]

    private static let buildExactNames: Set<String> = [
        "makefile",
        "gnumakefile",
        "bsdmakefile",
        "cmakelists.txt",
        "justfile",
        "build",
        "build.bazel",
        "workspace",
        "workspace.bazel",
        "module.bazel",
        "meson.build",
        "jenkinsfile",
        "buck",
    ]

    private static let shellExactNames: Set<String> = [
        ".bashrc",
        ".bash_profile",
        ".bash_logout",
        ".zshrc",
        ".zprofile",
        ".zshenv",
        ".profile",
        ".kshrc",
        "procfile",
    ]

    private static let configExactNames: Set<String> = [
        ".editorconfig",
        ".npmrc",
        ".nvmrc",
        ".yarnrc",
        ".yarnrc.yml",
        ".browserslistrc",
        ".clang-format",
        ".clang-tidy",
        ".swiftformat",
        ".swiftlint.yml",
        ".ktlint",
        ".mailmap",
        ".watchmanconfig",
        "project.pbxproj",
    ]
}
