package dev.antigravity.android.core.ui.components

import android.content.Context
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/**
 * Scoped [FileProvider] for handing host artifact documents (`.docx`, `.xlsx`, `.pptx`, ...) to another app.
 * Exposes only `cacheDir/artifact-previews/` with read-only, per-intent grants, and keeps at most one
 * document there: the directory is cleared before every new hand-off.
 */
class ArtifactPreviewFileProvider : FileProvider() {
    companion object {
        private const val DIRECTORY = "artifact-previews"

        fun authority(context: Context): String = "${context.packageName}.artifactpreview"

        /** Writes [bytes] under a fresh subdirectory, keeping the file name so viewers can detect the type. */
        fun writeShareableFile(context: Context, fileName: String, bytes: ByteArray): File {
            val root = File(context.cacheDir, DIRECTORY)
            root.deleteRecursively()
            val dir = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
            val baseName = fileName.substringAfterLast('/').substringAfterLast('\\').filter { it >= ' ' }
            val safeName = if (baseName.isBlank() || baseName == "." || baseName == "..") "document" else baseName
            return File(dir, safeName).apply { writeBytes(bytes) }
        }
    }
}
