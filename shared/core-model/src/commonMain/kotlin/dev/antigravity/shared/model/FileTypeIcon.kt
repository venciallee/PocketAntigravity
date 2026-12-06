package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Platform-neutral semantic file type icon classification shared across KMP, Android, and iOS.
 *
 * Every entry defines:
 * - [badgeLabel]: optional concise typographic monogram (`Sw`, `Kt`, `TS`, `JS`, `{}`, `<>`, `>_`, …)
 *   for languages/formats whose canonical icon is a monogram/symbol. When `null`, native UI renders
 *   the platform semantic symbol for [FileTypeIconKind] (SF Symbol on iOS, Material Rounded on Android).
 * - [darkColorRgb]: luminous 24-bit RGB hex accent tuned for Matte OLED Obsidian dark surfaces
 *   (WCAG AA >= 4.5:1 on tinted dark tiles).
 * - [lightColorRgb]: rich 24-bit RGB hex accent tuned for Apple HIG Porcelain / Material 3 light
 *   surfaces (WCAG AA >= 4.5:1 on tinted light tiles).
 */
@Serializable(with = FileTypeIconKindSerializer::class)
public enum class FileTypeIconKind(
    public val badgeLabel: String?,
    public val darkColorRgb: Long,
    public val lightColorRgb: Long,
    public val accessibleLabel: String,
) {
    // Mainstream Programming Languages
    SWIFT(badgeLabel = "Sw", darkColorRgb = 0xFF7A59, lightColorRgb = 0xC23B17, accessibleLabel = "Swift"),
    KOTLIN(badgeLabel = "Kt", darkColorRgb = 0xBC8CFF, lightColorRgb = 0x6D28D9, accessibleLabel = "Kotlin"),
    TYPESCRIPT(badgeLabel = "TS", darkColorRgb = 0x63A9FA, lightColorRgb = 0x1D4ED8, accessibleLabel = "TypeScript"),
    TSX(badgeLabel = "TSX", darkColorRgb = 0x4DD2F0, lightColorRgb = 0x0369A1, accessibleLabel = "TypeScript React"),
    JAVASCRIPT(badgeLabel = "JS", darkColorRgb = 0xF2CA52, lightColorRgb = 0x925E00, accessibleLabel = "JavaScript"),
    JSX(badgeLabel = "JSX", darkColorRgb = 0xF4B740, lightColorRgb = 0x9A5B00, accessibleLabel = "JavaScript React"),
    PYTHON(badgeLabel = "Py", darkColorRgb = 0x66B2F5, lightColorRgb = 0x1E56A0, accessibleLabel = "Python"),
    GO(badgeLabel = "Go", darkColorRgb = 0x4FD6EA, lightColorRgb = 0x0E7490, accessibleLabel = "Go"),
    RUST(badgeLabel = "Rs", darkColorRgb = 0xF09462, lightColorRgb = 0xA64212, accessibleLabel = "Rust"),
    JAVA(badgeLabel = "Jv", darkColorRgb = 0xF57B63, lightColorRgb = 0xB83227, accessibleLabel = "Java"),
    C(badgeLabel = "C", darkColorRgb = 0x78ACE8, lightColorRgb = 0x25539E, accessibleLabel = "C"),
    CPP(badgeLabel = "C++", darkColorRgb = 0x6B9FF5, lightColorRgb = 0x1D4ED8, accessibleLabel = "C++"),
    C_HEADER(badgeLabel = "H", darkColorRgb = 0xB794F6, lightColorRgb = 0x6D28D9, accessibleLabel = "Header"),
    OBJECTIVE_C(badgeLabel = "Oc", darkColorRgb = 0x74AEF8, lightColorRgb = 0x1E4FA8, accessibleLabel = "Objective-C"),
    CSHARP(badgeLabel = "C#", darkColorRgb = 0xA882F5, lightColorRgb = 0x6B21A8, accessibleLabel = "C#"),
    RUBY(badgeLabel = "Rb", darkColorRgb = 0xF77474, lightColorRgb = 0xB91C1C, accessibleLabel = "Ruby"),
    PHP(badgeLabel = "PHP", darkColorRgb = 0x99A0F5, lightColorRgb = 0x4338CA, accessibleLabel = "PHP"),
    DART(badgeLabel = "Dt", darkColorRgb = 0x4DC8F5, lightColorRgb = 0x0369A1, accessibleLabel = "Dart"),
    SCALA(badgeLabel = "Sc", darkColorRgb = 0xF57171, lightColorRgb = 0xB91C1C, accessibleLabel = "Scala"),
    LUA(badgeLabel = "Lua", darkColorRgb = 0x7BA6F7, lightColorRgb = 0x1E40AF, accessibleLabel = "Lua"),
    PERL(badgeLabel = "Pl", darkColorRgb = 0x62C8DE, lightColorRgb = 0x0E7490, accessibleLabel = "Perl"),
    R_LANG(badgeLabel = "R", darkColorRgb = 0x75A8F5, lightColorRgb = 0x1D4ED8, accessibleLabel = "R"),
    ELIXIR(badgeLabel = "Ex", darkColorRgb = 0xC78BF7, lightColorRgb = 0x7E22CE, accessibleLabel = "Elixir"),
    HASKELL(badgeLabel = "λ", darkColorRgb = 0xB394F7, lightColorRgb = 0x6D28D9, accessibleLabel = "Haskell"),
    ZIG(badgeLabel = "Zig", darkColorRgb = 0xF5B547, lightColorRgb = 0x9A5800, accessibleLabel = "Zig"),

    // Web & Frontend Frameworks
    HTML(badgeLabel = "<>", darkColorRgb = 0xF5845B, lightColorRgb = 0xBF3B17, accessibleLabel = "HTML"),
    CSS(badgeLabel = "#", darkColorRgb = 0x68A8F8, lightColorRgb = 0x1D4ED8, accessibleLabel = "CSS"),
    SASS(badgeLabel = "S#", darkColorRgb = 0xF47CB8, lightColorRgb = 0xAE1757, accessibleLabel = "Sass"),
    VUE(badgeLabel = "V", darkColorRgb = 0x52D68A, lightColorRgb = 0x157347, accessibleLabel = "Vue"),
    SVELTE(badgeLabel = "Sv", darkColorRgb = 0xFA7E52, lightColorRgb = 0xC23B17, accessibleLabel = "Svelte"),
    ASTRO(badgeLabel = "As", darkColorRgb = 0xF78754, lightColorRgb = 0xB83D14, accessibleLabel = "Astro"),

    // Data, Markup, Schemas & Docs
    JSON(badgeLabel = "{}", darkColorRgb = 0xEBC246, lightColorRgb = 0x8F5E00, accessibleLabel = "JSON"),
    YAML(badgeLabel = "YML", darkColorRgb = 0xF77B92, lightColorRgb = 0xB5163B, accessibleLabel = "YAML"),
    TOML(badgeLabel = "TML", darkColorRgb = 0xA4B2C4, lightColorRgb = 0x475569, accessibleLabel = "TOML"),
    XML(badgeLabel = "XML", darkColorRgb = 0xF2AD49, lightColorRgb = 0x9A5600, accessibleLabel = "XML"),
    MARKDOWN(badgeLabel = "M↓", darkColorRgb = 0x72C2F5, lightColorRgb = 0x0B63A3, accessibleLabel = "Markdown"),
    GRAPHQL(badgeLabel = "GQL", darkColorRgb = 0xF47AB8, lightColorRgb = 0xAE1757, accessibleLabel = "GraphQL"),
    PROTOBUF(badgeLabel = "Pb", darkColorRgb = 0x929DF7, lightColorRgb = 0x4338CA, accessibleLabel = "Protobuf"),
    JUPYTER(badgeLabel = "Nb", darkColorRgb = 0xF7934C, lightColorRgb = 0xAD430A, accessibleLabel = "Jupyter Notebook"),
    LATEX(badgeLabel = "TeX", darkColorRgb = 0x4FD1B8, lightColorRgb = 0x0F766E, accessibleLabel = "LaTeX"),

    // Shell, Infra, Build & DevOps
    SHELL(badgeLabel = ">_", darkColorRgb = 0x58D68D, lightColorRgb = 0x157347, accessibleLabel = "Shell Script"),
    SQL(badgeLabel = null, darkColorRgb = 0x6DAEF8, lightColorRgb = 0x1D4ED8, accessibleLabel = "SQL Database"),
    DOCKER(badgeLabel = null, darkColorRgb = 0x4EC3F5, lightColorRgb = 0x0369A1, accessibleLabel = "Docker"),
    GIT(badgeLabel = null, darkColorRgb = 0xF77F52, lightColorRgb = 0xBF3D14, accessibleLabel = "Git"),
    GRADLE(badgeLabel = "Gr", darkColorRgb = 0x45D4C0, lightColorRgb = 0x0F766E, accessibleLabel = "Gradle"),
    BUILD(badgeLabel = null, darkColorRgb = 0xF2B249, lightColorRgb = 0x9A5600, accessibleLabel = "Build File"),
    TERRAFORM(badgeLabel = "Tf", darkColorRgb = 0xB292F7, lightColorRgb = 0x6D28D9, accessibleLabel = "Terraform"),
    NIX(badgeLabel = "Nix", darkColorRgb = 0x74B4F5, lightColorRgb = 0x1E56A0, accessibleLabel = "Nix"),
    ENV(badgeLabel = null, darkColorRgb = 0xF2BD4B, lightColorRgb = 0x945B00, accessibleLabel = "Environment"),
    LOCKFILE(badgeLabel = null, darkColorRgb = 0x9EAAB8, lightColorRgb = 0x475569, accessibleLabel = "Lockfile"),
    CONFIG(badgeLabel = null, darkColorRgb = 0x9EABB8, lightColorRgb = 0x475569, accessibleLabel = "Configuration"),

    // Media, Documents & Assets
    CSV(badgeLabel = null, darkColorRgb = 0x52D48E, lightColorRgb = 0x157347, accessibleLabel = "Spreadsheet"),
    IMAGE(badgeLabel = null, darkColorRgb = 0xC68EF7, lightColorRgb = 0x7E22CE, accessibleLabel = "Image"),
    SVG(badgeLabel = "SVG", darkColorRgb = 0xF2B544, lightColorRgb = 0x9A5800, accessibleLabel = "SVG Vector"),
    VIDEO(badgeLabel = null, darkColorRgb = 0x8F9AF7, lightColorRgb = 0x4338CA, accessibleLabel = "Video"),
    AUDIO(badgeLabel = null, darkColorRgb = 0xF77C96, lightColorRgb = 0xB81842, accessibleLabel = "Audio"),
    PDF(badgeLabel = "PDF", darkColorRgb = 0xF77474, lightColorRgb = 0xB91C1C, accessibleLabel = "PDF Document"),
    ARCHIVE(badgeLabel = null, darkColorRgb = 0xEDAF4A, lightColorRgb = 0x965800, accessibleLabel = "Archive"),
    FONT(badgeLabel = "Aa", darkColorRgb = 0xA2AEFA, lightColorRgb = 0x4338CA, accessibleLabel = "Font"),
    DIFF(badgeLabel = null, darkColorRgb = 0x5AD492, lightColorRgb = 0x157347, accessibleLabel = "Diff Patch"),
    LICENSE(badgeLabel = null, darkColorRgb = 0xF0BC4D, lightColorRgb = 0x945B00, accessibleLabel = "License"),

    // Structural & Fallback
    FOLDER(badgeLabel = null, darkColorRgb = 0x6DAEF8, lightColorRgb = 0x1D55D6, accessibleLabel = "Folder"),
    GENERIC(badgeLabel = null, darkColorRgb = 0x9A9EA8, lightColorRgb = 0x5B6170, accessibleLabel = "File"),
}

public object FileTypeIconKindSerializer : ResilientEnumSerializer<FileTypeIconKind>(
    serialName = "dev.antigravity.shared.model.FileTypeIconKind",
    entriesProvider = { FileTypeIconKind.entries },
    fallbackProvider = { FileTypeIconKind.GENERIC },
)

/**
 * Deterministic cross-platform resolver mapping any file path, URI, or filename to its [FileTypeIconKind].
 */
public object FileTypeIconResolver {

    public fun resolve(pathOrName: String, isDirectory: Boolean = false): FileTypeIconKind {
        if (isDirectory) return FileTypeIconKind.FOLDER

        val cleaned = sanitizePath(pathOrName)
        if (cleaned.isEmpty()) return FileTypeIconKind.GENERIC
        if (cleaned.endsWith("/")) return FileTypeIconKind.FOLDER

        val fileName = cleaned.substringAfterLast('/').ifEmpty { cleaned }
        val lowerName = fileName.lowercase()

        // 1. Exact filenames & well-known prefix/suffix patterns
        resolveExactOrPatternName(lowerName)?.let { return it }

        // 2. Compound extensions (evaluated before single extension)
        resolveCompoundExtension(lowerName)?.let { return it }

        // 3. Single file extension
        val dotIndex = lowerName.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex == lowerName.lastIndex) {
            return FileTypeIconKind.GENERIC
        }
        val ext = lowerName.substring(dotIndex + 1)
        return resolveExtension(ext)
    }

    private fun sanitizePath(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("@")) {
            s = s.substring(1).trim()
        }
        if (s.startsWith("file://", ignoreCase = true)) {
            s = s.substring("file://".length)
        }
        val fragmentIdx = s.indexOf('#')
        if (fragmentIdx >= 0) {
            s = s.substring(0, fragmentIdx)
        }
        val queryIdx = s.indexOf('?')
        if (queryIdx >= 0) {
            s = s.substring(0, queryIdx)
        }
        return s.replace('\\', '/').trim()
    }

    private fun resolveExactOrPatternName(lowerName: String): FileTypeIconKind? {
        // Lockfiles (checked before .json / .yaml / .toml)
        if (
            lowerName in LOCKFILE_EXACT_NAMES ||
            lowerName.endsWith(".lock") ||
            lowerName.endsWith(".lockfile")
        ) {
            return FileTypeIconKind.LOCKFILE
        }

        // Docker
        if (
            lowerName == "dockerfile" ||
            lowerName.startsWith("dockerfile.") ||
            lowerName.endsWith(".dockerfile") ||
            lowerName == ".dockerignore" ||
            lowerName == "docker-compose.yml" ||
            lowerName == "docker-compose.yaml" ||
            lowerName == "compose.yml" ||
            lowerName == "compose.yaml" ||
            (lowerName.startsWith("docker-compose.") && (lowerName.endsWith(".yml") || lowerName.endsWith(".yaml")))
        ) {
            return FileTypeIconKind.DOCKER
        }

        // Git
        if (
            lowerName == ".gitignore" ||
            lowerName == ".gitattributes" ||
            lowerName == ".gitmodules" ||
            lowerName == ".gitconfig" ||
            lowerName == ".gitkeep" ||
            lowerName == ".git-blame-ignore-revs"
        ) {
            return FileTypeIconKind.GIT
        }

        // Environment / secrets
        if (lowerName == ".env" || lowerName.startsWith(".env.")) {
            return FileTypeIconKind.ENV
        }

        // Go modules
        if (lowerName == "go.mod" || lowerName == "go.sum" || lowerName == "go.work" || lowerName == "go.work.sum") {
            return FileTypeIconKind.GO
        }

        // Rust Cargo
        if (lowerName == "cargo.toml") {
            return FileTypeIconKind.RUST
        }

        // Ruby ecosystem extensionless files
        if (lowerName in RUBY_EXACT_NAMES) {
            return FileTypeIconKind.RUBY
        }

        // Build systems
        if (lowerName in BUILD_EXACT_NAMES) {
            return FileTypeIconKind.BUILD
        }

        // Gradle wrappers / scripts
        if (lowerName == "gradlew" || lowerName == "gradlew.bat") {
            return FileTypeIconKind.GRADLE
        }

        // Shell dotfiles & Procfile
        if (lowerName in SHELL_EXACT_NAMES) {
            return FileTypeIconKind.SHELL
        }

        // License / legal
        if (
            lowerName == "license" ||
            lowerName.startsWith("license.") ||
            lowerName == "licence" ||
            lowerName.startsWith("licence.") ||
            lowerName == "notice" ||
            lowerName.startsWith("notice.") ||
            lowerName == "copying" ||
            lowerName.startsWith("copying.")
        ) {
            return FileTypeIconKind.LICENSE
        }

        // Extensionless README
        if (lowerName == "readme") {
            return FileTypeIconKind.MARKDOWN
        }

        // Common dot-config files
        if (
            lowerName in CONFIG_EXACT_NAMES ||
            lowerName.startsWith(".eslintrc") ||
            lowerName.startsWith(".prettierrc") ||
            lowerName.startsWith(".babelrc") ||
            lowerName.startsWith(".stylelintrc")
        ) {
            return FileTypeIconKind.CONFIG
        }

        // Xcode bundle directories referenced as paths
        if (lowerName.endsWith(".xcodeproj") || lowerName.endsWith(".xcworkspace") || lowerName.endsWith(".xcassets")) {
            return FileTypeIconKind.FOLDER
        }

        return null
    }

    private fun resolveCompoundExtension(lowerName: String): FileTypeIconKind? = when {
        lowerName.endsWith(".gradle.kts") -> FileTypeIconKind.GRADLE
        lowerName.endsWith(".d.ts") || lowerName.endsWith(".d.mts") || lowerName.endsWith(".d.cts") -> FileTypeIconKind.TYPESCRIPT
        lowerName.endsWith(".blade.php") -> FileTypeIconKind.PHP
        lowerName.endsWith(".tar.gz") ||
            lowerName.endsWith(".tar.bz2") ||
            lowerName.endsWith(".tar.xz") ||
            lowerName.endsWith(".tar.zst") -> FileTypeIconKind.ARCHIVE
        else -> null
    }

    private fun resolveExtension(ext: String): FileTypeIconKind = when (ext) {
        // Mainstream Languages
        "swift" -> FileTypeIconKind.SWIFT
        "kt", "kts" -> FileTypeIconKind.KOTLIN
        "ts", "mts", "cts" -> FileTypeIconKind.TYPESCRIPT
        "tsx" -> FileTypeIconKind.TSX
        "js", "mjs", "cjs" -> FileTypeIconKind.JAVASCRIPT
        "jsx" -> FileTypeIconKind.JSX
        "py", "pyw", "pyi", "pyx" -> FileTypeIconKind.PYTHON
        "go" -> FileTypeIconKind.GO
        "rs" -> FileTypeIconKind.RUST
        "java" -> FileTypeIconKind.JAVA
        "c" -> FileTypeIconKind.C
        "cpp", "cc", "cxx", "c++", "mm" -> FileTypeIconKind.CPP
        "h", "hpp", "hh", "hxx", "h++" -> FileTypeIconKind.C_HEADER
        "m" -> FileTypeIconKind.OBJECTIVE_C
        "cs", "csx" -> FileTypeIconKind.CSHARP
        "rb", "erb", "rake", "gemspec" -> FileTypeIconKind.RUBY
        "php", "phtml" -> FileTypeIconKind.PHP
        "dart" -> FileTypeIconKind.DART
        "scala", "sc" -> FileTypeIconKind.SCALA
        "lua" -> FileTypeIconKind.LUA
        "pl", "pm", "t" -> FileTypeIconKind.PERL
        "r", "rmd" -> FileTypeIconKind.R_LANG
        "ex", "exs" -> FileTypeIconKind.ELIXIR
        "hs", "lhs" -> FileTypeIconKind.HASKELL
        "zig", "zon" -> FileTypeIconKind.ZIG

        // Web & Frontend
        "html", "htm", "xhtml" -> FileTypeIconKind.HTML
        "css" -> FileTypeIconKind.CSS
        "scss", "sass", "less", "styl" -> FileTypeIconKind.SASS
        "vue" -> FileTypeIconKind.VUE
        "svelte" -> FileTypeIconKind.SVELTE
        "astro" -> FileTypeIconKind.ASTRO

        // Data, Markup & Schemas
        "json", "jsonc", "json5", "jsonl", "ndjson", "geojson", "arb" -> FileTypeIconKind.JSON
        "yml", "yaml" -> FileTypeIconKind.YAML
        "toml" -> FileTypeIconKind.TOML
        "xml", "plist", "xaml", "xsd", "xsl", "xslt", "storyboard", "xib", "entitlements", "csproj", "fsproj" -> FileTypeIconKind.XML
        "md", "markdown", "mdx", "rst" -> FileTypeIconKind.MARKDOWN
        "graphql", "gql" -> FileTypeIconKind.GRAPHQL
        "proto" -> FileTypeIconKind.PROTOBUF
        "ipynb" -> FileTypeIconKind.JUPYTER
        "tex", "latex", "bib", "sty", "cls" -> FileTypeIconKind.LATEX

        // Shell, Infra & Build
        "sh", "bash", "zsh", "fish", "ksh", "ps1", "psm1", "bat", "cmd" -> FileTypeIconKind.SHELL
        "sql", "sqlite", "sqlite3", "db", "prisma" -> FileTypeIconKind.SQL
        "gradle", "groovy" -> FileTypeIconKind.GRADLE
        "cmake", "mk", "bzl", "bazel", "ninja", "podspec" -> FileTypeIconKind.BUILD
        "tf", "tfvars", "hcl" -> FileTypeIconKind.TERRAFORM
        "nix" -> FileTypeIconKind.NIX
        "env", "pem", "key", "crt", "cer", "p12", "jks", "keystore" -> FileTypeIconKind.ENV
        "ini", "cfg", "conf", "properties", "xcconfig", "pbxproj", "editorconfig", "rc" -> FileTypeIconKind.CONFIG

        // Media, Documents & Assets
        "csv", "tsv", "xls", "xlsx", "ods" -> FileTypeIconKind.CSV
        "png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "ico", "bmp", "tif", "tiff", "avif" -> FileTypeIconKind.IMAGE
        "svg" -> FileTypeIconKind.SVG
        "mp4", "mov", "m4v", "webm", "mkv", "avi", "wmv" -> FileTypeIconKind.VIDEO
        "mp3", "wav", "m4a", "aac", "flac", "ogg", "opus", "caf" -> FileTypeIconKind.AUDIO
        "pdf" -> FileTypeIconKind.PDF
        "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "jar", "war", "ipa", "apk", "aab", "dmg", "whl" -> FileTypeIconKind.ARCHIVE
        "ttf", "otf", "woff", "woff2", "eot" -> FileTypeIconKind.FONT
        "diff", "patch" -> FileTypeIconKind.DIFF

        else -> FileTypeIconKind.GENERIC
    }

    private val LOCKFILE_EXACT_NAMES = setOf(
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
    )

    private val RUBY_EXACT_NAMES = setOf(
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
    )

    private val BUILD_EXACT_NAMES = setOf(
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
    )

    private val SHELL_EXACT_NAMES = setOf(
        ".bashrc",
        ".bash_profile",
        ".bash_logout",
        ".zshrc",
        ".zprofile",
        ".zshenv",
        ".profile",
        ".kshrc",
        "procfile",
    )

    private val CONFIG_EXACT_NAMES = setOf(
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
    )
}
