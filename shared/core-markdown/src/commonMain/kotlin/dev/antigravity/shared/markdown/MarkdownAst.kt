package dev.antigravity.shared.markdown

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EmbedFileCategory
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.SemanticIcon

public enum class MarkdownAlertKind(
    public val tag: String,
    public val displayTitle: String,
    public val semanticIcon: SemanticIcon,
) {
    NOTE("NOTE", "Note", SemanticIcon.ALERT_INFO),
    TIP("TIP", "Tip", SemanticIcon.ALERT_TIP),
    IMPORTANT("IMPORTANT", "Important", SemanticIcon.ALERT_IMPORTANT),
    WARNING("WARNING", "Warning", SemanticIcon.ALERT_WARNING),
    CAUTION("CAUTION", "Caution", SemanticIcon.ALERT_CAUTION);

    public companion object {
        public fun fromTag(raw: String): MarkdownAlertKind? =
            entries.firstOrNull { it.tag.equals(raw.trim(), ignoreCase = true) }
    }
}

public sealed interface MarkdownListMarker {
    public data object Bullet : MarkdownListMarker
    public data class Ordered(public val number: Int) : MarkdownListMarker
    public data class Task(public val checked: Boolean) : MarkdownListMarker
}

public enum class MarkdownTableAlignment {
    LEADING,
    CENTER,
    TRAILING,
}

public enum class MarkdownEmbedKind(
    public val displayBadge: String,
    public val semanticIcon: SemanticIcon,
) {
    HTML_WIDGET("Interactive Widget", SemanticIcon.EMBED_HTML_WIDGET),
    IMAGE("Image", SemanticIcon.EMBED_IMAGE),
    SVG("SVG Graphic", SemanticIcon.EMBED_SVG),
    VIDEO("Video", SemanticIcon.EMBED_VIDEO),
    AUDIO("Audio", SemanticIcon.EMBED_AUDIO),
    PDF("PDF Document", SemanticIcon.EMBED_PDF),
    DOCUMENT("Office Document", SemanticIcon.EMBED_DOCUMENT),
    MARKDOWN("Document", SemanticIcon.EMBED_MARKDOWN),
    WEB_URL("Web Preview", SemanticIcon.EMBED_WEB_LINK),
    SIDECAR("UI Extension", SemanticIcon.EMBED_SIDECAR),
    GENERIC("Artifact Embed", SemanticIcon.EMBED_ARTIFACT);

    public companion object {
        public fun detect(rawSrc: String): MarkdownEmbedKind {
            val lower = rawSrc.trim().lowercase()
            when {
                lower.startsWith("sidecar://") -> return SIDECAR
                lower.startsWith("data:image/") -> return IMAGE
                lower.startsWith("data:video/") -> return VIDEO
                lower.startsWith("data:audio/") -> return AUDIO
                lower.startsWith("data:application/pdf") -> return PDF
            }
            return when (ResolvedEmbedResource.fileCategory(rawSrc)) {
                EmbedFileCategory.HTML -> HTML_WIDGET
                EmbedFileCategory.SVG -> SVG
                EmbedFileCategory.IMAGE -> IMAGE
                EmbedFileCategory.VIDEO -> VIDEO
                EmbedFileCategory.AUDIO -> AUDIO
                EmbedFileCategory.PDF -> PDF
                EmbedFileCategory.MARKDOWN -> MARKDOWN
                // Remote Office links keep opening as web pages; host files get the document preview.
                EmbedFileCategory.DOCUMENT -> if (isWebUrl(lower)) WEB_URL else DOCUMENT
                EmbedFileCategory.MERMAID,
                EmbedFileCategory.TEXT,
                null,
                -> if (isWebUrl(lower)) WEB_URL else GENERIC
            }
        }

        private fun isWebUrl(lowerSrc: String): Boolean =
            lowerSrc.startsWith("https://") || lowerSrc.startsWith("http://")
    }
}

/**
 * Classifies markdown link destinations that target Antigravity Desktop-only UI panels
 * (such as the Swarm UI sidecar or auxiliary plugin panes) so mobile clients can prompt
 * the user to open the conversation on Desktop instead of silently failing or copying
 * opaque query fragments like `?auto_open=false`.
 */
public enum class MarkdownDesktopOnlyLinkKind(
    public val queryToken: String,
) {
    SWARM_UI("swarm_ui"),
    DESKTOP_PANEL("desktop_panel");

    public fun alertTitle(language: AppLanguage): String = when (this) {
        SWARM_UI -> language.t(
            "View Swarm UI on Desktop",
            "请在电脑端查看 Swarm UI",
        )
        DESKTOP_PANEL -> language.t(
            "View on Desktop",
            "请在电脑端查看",
        )
    }

    public fun alertMessage(language: AppLanguage): String = when (this) {
        SWARM_UI -> language.t(
            "Swarm UI is only available in Antigravity on your computer. Open this conversation on Desktop to view it.",
            "Swarm UI 仅支持在电脑端打开，请前往电脑端 Antigravity 查看此对话。",
        )
        DESKTOP_PANEL -> language.t(
            "This UI panel is only available in Antigravity on your computer. Open this conversation on Desktop to view it.",
            "此界面面板仅支持在电脑端打开，请前往电脑端 Antigravity 查看此对话。",
        )
    }

    public companion object {
        private val DESKTOP_PANEL_SCHEMES = listOf(
            "sidecar://",
            "plugin://",
            "ui-plugin://",
            "mcp-app://",
            "panel://",
            "auxpane://",
            "vscode://",
            "vscode-insiders://",
            "cursor://",
        )

        private val SWARM_SCHEMES = listOf(
            "swarm://",
            "swarm-ui://",
        )

        private val ANTIGRAVITY_DESKTOP_PREFIXES = listOf(
            "antigravity://swarm",
            "antigravity://sidecar",
            "antigravity://panel",
            "antigravity://plugin",
            "antigravity://ui-plugin",
            "antigravity://mcp-app",
            "antigravity://auxpane",
        )

        private val NON_DESKTOP_CUSTOM_SCHEMES = setOf(
            "http",
            "https",
            "mailto",
            "tel",
            "sms",
            "file",
            "pocketion",
            "pocketagy",
            "antigravity",
            "data",
            "cloud",
            "conversation",
        )

        public fun fromQueryToken(token: String?): MarkdownDesktopOnlyLinkKind =
            entries.firstOrNull { it.queryToken.equals(token?.trim(), ignoreCase = true) }
                ?: DESKTOP_PANEL

        public fun detect(destination: String, label: String? = null): MarkdownDesktopOnlyLinkKind? {
            val trimmed = destination.trim()
            if (trimmed.isEmpty()) return null
            val lowerDest = trimmed.lowercase()
            val lowerLabel = label?.trim()?.lowercase().orEmpty()

            // Never hijack regular web, mail, phone, mobile-app, file, or data links.
            if (
                lowerDest.startsWith("https://") ||
                lowerDest.startsWith("http://") ||
                lowerDest.startsWith("mailto:") ||
                lowerDest.startsWith("tel:") ||
                lowerDest.startsWith("sms:") ||
                lowerDest.startsWith("pocketion://") ||
                lowerDest.startsWith("pocketagy://") ||
                lowerDest.startsWith("file://") ||
                lowerDest.startsWith("data:")
            ) {
                return null
            }

            val isSwarmHint = lowerDest.contains("swarm") || lowerLabel.contains("swarm")

            if (SWARM_SCHEMES.any { lowerDest.startsWith(it) }) {
                return SWARM_UI
            }

            if (
                DESKTOP_PANEL_SCHEMES.any { lowerDest.startsWith(it) } ||
                ANTIGRAVITY_DESKTOP_PREFIXES.any { lowerDest.startsWith(it) }
            ) {
                return if (isSwarmHint) SWARM_UI else DESKTOP_PANEL
            }

            // Desktop auxiliary-pane query triggers (e.g. `?auto_open=false`, `/?auto_open=false`,
            // or any non-web custom URI carrying `auto_open=`).
            if (
                lowerDest.startsWith("?auto_open=") ||
                lowerDest.startsWith("/?auto_open=") ||
                lowerDest.contains("?auto_open=") ||
                lowerDest.contains("&auto_open=")
            ) {
                return if (isSwarmHint) SWARM_UI else DESKTOP_PANEL
            }

            // Catch any future custom desktop swarm scheme (`<scheme>://...`) outside standard schemes.
            val schemeSep = lowerDest.indexOf("://")
            if (schemeSep > 0) {
                val scheme = lowerDest.substring(0, schemeSep)
                if (scheme !in NON_DESKTOP_CUSTOM_SCHEMES && isSwarmHint) {
                    return SWARM_UI
                }
            }

            return null
        }
    }
}

public data class MarkdownFootnoteItem(
    public val label: String,
    public val inlines: List<MarkdownInline>,
) {
    public val id: String get() = label
}

public data class MarkdownFrontmatterEntry(
    public val key: String,
    public val value: String,
) {
    public val id: String get() = key
}

public sealed interface MarkdownInline {
    public val plainText: String

    public data class Text(public val value: String) : MarkdownInline {
        override val plainText: String get() = value
    }

    public data object SoftBreak : MarkdownInline {
        override val plainText: String get() = "\n"
    }

    public data class Code(public val value: String) : MarkdownInline {
        override val plainText: String get() = value
    }

    public data class Strong(public val children: List<MarkdownInline>) : MarkdownInline {
        override val plainText: String get() = children.joinToString("") { it.plainText }
    }

    public data class Emphasis(public val children: List<MarkdownInline>) : MarkdownInline {
        override val plainText: String get() = children.joinToString("") { it.plainText }
    }

    public data class Strikethrough(public val children: List<MarkdownInline>) : MarkdownInline {
        override val plainText: String get() = children.joinToString("") { it.plainText }
    }

    public data class Underline(public val children: List<MarkdownInline>) : MarkdownInline {
        override val plainText: String get() = children.joinToString("") { it.plainText }
    }

    public data class Highlight(public val children: List<MarkdownInline>) : MarkdownInline {
        override val plainText: String get() = children.joinToString("") { it.plainText }
    }

    public data class Superscript(public val value: String) : MarkdownInline {
        override val plainText: String get() = value
    }

    public data class SubscriptText(public val value: String) : MarkdownInline {
        override val plainText: String get() = value
    }

    public data class KeyboardKey(public val value: String) : MarkdownInline {
        override val plainText: String get() = value
    }

    public data class Link(
        public val label: List<MarkdownInline>,
        public val destination: String,
    ) : MarkdownInline {
        override val plainText: String get() = label.joinToString("") { it.plainText }
    }

    public data class InlineMath(public val latex: String) : MarkdownInline {
        override val plainText: String get() = latex
    }

    public data class InlineImage(
        public val alt: String,
        public val src: String,
    ) : MarkdownInline {
        override val plainText: String get() = alt.ifEmpty { src }
    }

    public data class FootnoteRef(public val label: String) : MarkdownInline {
        override val plainText: String get() = "[$label]"
    }
}

public sealed interface MarkdownBlock {
    public val id: Int

    public data class Frontmatter(
        override val id: Int,
        public val entries: List<MarkdownFrontmatterEntry>,
    ) : MarkdownBlock

    public data class Heading(
        override val id: Int,
        public val level: Int,
        public val inlines: List<MarkdownInline>,
    ) : MarkdownBlock

    public data class Paragraph(
        override val id: Int,
        public val inlines: List<MarkdownInline>,
    ) : MarkdownBlock

    public data class CodeBlock(
        override val id: Int,
        public val language: String?,
        public val code: String,
    ) : MarkdownBlock

    public data class ListItem(
        override val id: Int,
        public val indentLevel: Int,
        public val marker: MarkdownListMarker,
        public val inlines: List<MarkdownInline>,
    ) : MarkdownBlock

    public data class Blockquote(
        override val id: Int,
        public val alert: MarkdownAlertKind?,
        public val blocks: List<MarkdownBlock>,
    ) : MarkdownBlock

    public data class Table(
        override val id: Int,
        public val headers: List<List<MarkdownInline>>,
        public val alignments: List<MarkdownTableAlignment>,
        public val rows: List<List<List<MarkdownInline>>>,
    ) : MarkdownBlock

    public data class ThematicBreak(
        override val id: Int,
    ) : MarkdownBlock

    public data class MathBlock(
        override val id: Int,
        public val latex: String,
    ) : MarkdownBlock

    public data class AgentEmbed(
        override val id: Int,
        public val src: String,
        public val title: String?,
        public val kind: MarkdownEmbedKind,
        public val attributes: Map<String, String>,
        public val isStreamingIncomplete: Boolean,
    ) : MarkdownBlock

    public data class PluginCard(
        override val id: Int,
        public val catalogId: String,
        public val title: String?,
    ) : MarkdownBlock

    public data class Image(
        override val id: Int,
        public val alt: String,
        public val src: String,
        public val title: String?,
    ) : MarkdownBlock

    public data class Details(
        override val id: Int,
        public val summary: List<MarkdownInline>,
        public val blocks: List<MarkdownBlock>,
        public val isOpenByDefault: Boolean,
    ) : MarkdownBlock

    public data class Carousel(
        override val id: Int,
        public val slides: List<List<MarkdownBlock>>,
    ) : MarkdownBlock

    public data class Mermaid(
        override val id: Int,
        public val source: String,
    ) : MarkdownBlock

    public data class FootnoteSection(
        override val id: Int,
        public val items: List<MarkdownFootnoteItem>,
    ) : MarkdownBlock

    public val isMermaidDiagram: Boolean
        get() = this is Mermaid || (this is CodeBlock && language?.lowercase() == "mermaid")

    public val isSvgDiagram: Boolean
        get() = this is CodeBlock && (
            language?.lowercase() == "svg" ||
                (language?.lowercase() == "xml" && code.contains("<svg"))
            )
}
