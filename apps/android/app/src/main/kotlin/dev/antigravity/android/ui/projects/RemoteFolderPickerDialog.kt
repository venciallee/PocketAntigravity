package dev.antigravity.android.ui.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.RemoteDirectoryEntry
import dev.antigravity.shared.model.RemoteFolderPathUtils
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Native Material 3 full-screen Remote Folder Picker dialog for `CreateProjectScreen` (`UE05`).
 *
 * Mirrors Antigravity Browser's `InteractiveFolderPicker` (`GetLocalUserInfo` -> `ReadDir` ->
 * `StatUri` -> `CreateDirectory`) with full parity alongside iOS `RemoteFolderPickerSheetView`.
 */
@Composable
fun RemoteFolderPickerDialog(
    coordinator: AntigravityCoreCoordinator,
    targetHostId: String?,
    targetHostName: String,
    initialPath: String = "",
    onSelectFolder: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    val scope = rememberCoroutineScope()

    var currentPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<RemoteDirectoryEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isReadDirUnsupported by remember { mutableStateOf(false) }
    var showHiddenFolders by remember { mutableStateOf(false) }

    var isEditingPathManually by remember { mutableStateOf(false) }
    var manualPathInput by remember { mutableStateOf("") }
    var isResolvingManualPath by remember { mutableStateOf(false) }

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderNameInput by remember { mutableStateOf("") }
    var inlineError by remember { mutableStateOf<String?>(null) }
    var isCreatingFolder by remember { mutableStateOf(false) }
    var pendingMissingPathToCreate by remember { mutableStateOf<String?>(null) }

    val unsupportedBrowseCopy = tr(
        "Folder browsing is not supported on this host version. Enter a folder path manually above.",
        "当前桌面主机版本暂不支持目录浏览，请在上方手动输入目录路径。",
    )
    val fileExistsPrefix = tr("A file already exists at ", "该路径已存在同名文件：")

    suspend fun loadDirectory(path: String) {
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(path)
        currentPath = normalized
        manualPathInput = normalized
        isLoading = true
        errorMessage = null
        inlineError = null
        try {
            val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            val loaded = coordinator.workspaceStore.readRemoteDirectory(
                client = rpcClient,
                path = normalized,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            entries = loaded
            isReadDirUnsupported = false
            isLoading = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            entries = emptyList()
            isLoading = false
            if (ProtocolCompatibilityEngine.isMethodUnimplementedError(e)) {
                isReadDirUnsupported = true
                isEditingPathManually = true
                errorMessage = unsupportedBrowseCopy
            } else {
                errorMessage = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            }
        }
    }

    suspend fun navigateOrValidateManualPath(selectOnValid: Boolean) {
        val trimmed = manualPathInput.trim()
        if (trimmed.isEmpty()) return
        val normalized = RemoteFolderPathUtils.normalizeDisplayPath(trimmed)
        if (isReadDirUnsupported) {
            onSelectFolder(normalized)
            return
        }
        isResolvingManualPath = true
        inlineError = null
        try {
            val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            val stat = coordinator.workspaceStore.resolveRemotePathStat(
                client = rpcClient,
                path = normalized,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            if (stat.exists) {
                if (stat.isDirectory) {
                    if (selectOnValid) {
                        onSelectFolder(stat.path)
                    } else {
                        isEditingPathManually = false
                        loadDirectory(stat.path)
                    }
                } else {
                    inlineError = "$fileExistsPrefix${stat.path}"
                }
            } else {
                pendingMissingPathToCreate = normalized
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (selectOnValid) {
                inlineError = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
            } else {
                isEditingPathManually = false
                loadDirectory(normalized)
            }
        } finally {
            isResolvingManualPath = false
        }
    }

    suspend fun createSubfolder(rawName: String) {
        val validationError = RemoteFolderPathUtils.validateFolderName(rawName)
        if (validationError != null) {
            inlineError = validationError
            return
        }
        val targetPath = RemoteFolderPathUtils.joinChildPath(
            parentRawPath = currentPath.ifEmpty { "/" },
            childName = rawName,
        )
        isCreatingFolder = true
        inlineError = null
        try {
            val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            val created = coordinator.workspaceStore.createRemoteDirectory(
                client = rpcClient,
                path = targetPath,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            loadDirectory(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            inlineError = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
        } finally {
            isCreatingFolder = false
        }
    }

    suspend fun createAndSelectPath(targetPath: String) {
        isCreatingFolder = true
        inlineError = null
        try {
            val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
            val created = coordinator.workspaceStore.createRemoteDirectory(
                client = rpcClient,
                path = targetPath,
                targetHostId = targetHostId,
                isVerificationMode = coordinator.isVerificationMode,
            )
            onSelectFolder(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            inlineError = ProtocolCompatibilityEngine.formatUserFacingRpcError(e)
        } finally {
            isCreatingFolder = false
        }
    }

    LaunchedEffect(targetHostId, initialPath) {
        val trimmedInitial = initialPath.trim()
        val startPath = if (trimmedInitial.isNotEmpty()) {
            RemoteFolderPathUtils.normalizeDisplayPath(trimmedInitial)
        } else {
            try {
                val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                coordinator.workspaceStore.fetchRemoteHomeDirectory(
                    client = rpcClient,
                    targetHostId = targetHostId,
                    isVerificationMode = coordinator.isVerificationMode,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                "/"
            }
        }
        loadDirectory(startPath)
    }

    val visibleEntries = remember(entries, showHiddenFolders) {
        if (showHiddenFolders) entries else entries.filterNot { it.isHidden }
    }
    val hiddenCount = remember(entries) { entries.count { it.isHidden } }
    val parentPath = remember(currentPath) {
        if (currentPath.isEmpty()) null else RemoteFolderPathUtils.parentPath(currentPath)
    }
    val breadcrumbs = remember(currentPath) {
        if (currentPath.isEmpty()) emptyList() else RemoteFolderPathUtils.breadcrumbs(currentPath)
    }
    val currentFolderName = remember(currentPath) {
        if (currentPath.isEmpty()) "/" else RemoteFolderPathUtils.basename(currentPath)
    }
    val breadcrumbScrollState = rememberScrollState()

    LaunchedEffect(currentPath) {
        breadcrumbScrollState.animateScrollTo(breadcrumbScrollState.maxValue)
    }

    Dialog(
        onDismissRequest = {
            when {
                pendingMissingPathToCreate != null -> pendingMissingPathToCreate = null
                showCreateFolderDialog -> showCreateFolderDialog = false
                else -> onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("remote-folder-picker-dialog"),
            color = colors.canvasObsidian,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                // 1. Header Bar: Close | Choose folder + host subtitle | New Folder
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(AntigravityDesignTokens.MinTouchTarget)
                            .testTag("btn-cancel-folder-picker"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = tr("Cancel", "取消"),
                            tint = colors.inkReading,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                    ) {
                        Text(
                            text = tr("Choose folder", "选择目录"),
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                            color = colors.inkReading,
                            maxLines = 1,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.statusDone),
                            )
                            Text(
                                text = targetHostName.ifBlank { tr("Desktop", "桌面设备") },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            newFolderNameInput = ""
                            inlineError = null
                            showCreateFolderDialog = true
                        },
                        enabled = currentPath.isNotEmpty() && !isReadDirUnsupported && !isCreatingFolder,
                        modifier = Modifier
                            .size(AntigravityDesignTokens.MinTouchTarget)
                            .testTag("btn-new-folder"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = tr("New folder", "新建文件夹"),
                            tint = if (currentPath.isNotEmpty() && !isReadDirUnsupported && !isCreatingFolder) {
                                colors.accentPeriwinkle
                            } else {
                                colors.inkMuted
                            },
                        )
                    }
                }

                // 2. Breadcrumbs or Manual Path Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isEditingPathManually) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = manualPathInput,
                                onValueChange = { manualPathInput = it },
                                placeholder = {
                                    Text(
                                        text = tr("/path/to/folder", "输入目录绝对路径"),
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.inkMuted,
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = { scope.launch { navigateOrValidateManualPath(selectOnValid = false) } },
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("input-folder-picker-manual-path"),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = colors.inkReading,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = colors.accentPeriwinkle,
                                    unfocusedBorderColor = colors.cardBorder,
                                    focusedContainerColor = colors.surfaceCard,
                                    unfocusedContainerColor = colors.surfaceCard,
                                ),
                            )

                            TextButton(
                                onClick = { scope.launch { navigateOrValidateManualPath(selectOnValid = false) } },
                                enabled = manualPathInput.trim().isNotEmpty() && !isResolvingManualPath,
                                modifier = Modifier.testTag("btn-folder-picker-go"),
                            ) {
                                Text(tr("Go", "前往"), color = colors.accentPeriwinkle)
                            }

                            if (!isReadDirUnsupported) {
                                IconButton(
                                    onClick = { isEditingPathManually = false },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = tr("Cancel manual path", "关闭手动输入"),
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(breadcrumbScrollState),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                breadcrumbs.forEachIndexed { idx, crumb ->
                                    if (idx > 0) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.inkMuted,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    val isLast = idx == breadcrumbs.lastIndex
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isLast) colors.surfaceActiveTab else colors.surfaceCard,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = !isLast) {
                                                scope.launch { loadDirectory(crumb.path) }
                                            }
                                            .testTag("breadcrumb-$idx"),
                                    ) {
                                        Text(
                                            text = crumb.label,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium,
                                            ),
                                            color = if (isLast) colors.pillActiveForeground else colors.inkSecondary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = {
                                    manualPathInput = currentPath
                                    isEditingPathManually = true
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("btn-manual-path-toggle"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = tr("Enter path manually", "手动输入路径"),
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }

                            IconButton(
                                onClick = { showHiddenFolders = !showHiddenFolders },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("btn-toggle-hidden-folders"),
                            ) {
                                Icon(
                                    imageVector = if (showHiddenFolders) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                    contentDescription = tr("Toggle hidden folders", "显示或隐藏隐藏目录"),
                                    tint = if (showHiddenFolders) colors.accentPeriwinkle else colors.inkSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    inlineError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.statusError,
                            modifier = Modifier.testTag("folder-picker-inline-error"),
                        )
                    }
                }

                HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.7f))

                // 3. Directory Listing Content
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    when {
                        isLoading -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(
                                    color = colors.accentPeriwinkle,
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 2.5.dp,
                                )
                                Text(
                                    text = tr("Loading folders…", "正在读取目录…"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.inkSecondary,
                                )
                            }
                        }

                        errorMessage != null -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 24.dp)
                                    .testTag("folder-picker-error-state"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (isReadDirUnsupported) colors.inkSecondary else colors.statusError,
                                    modifier = Modifier.size(32.dp),
                                )
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.inkSecondary,
                                    textAlign = TextAlign.Center,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (!isReadDirUnsupported) {
                                        OutlinedButton(
                                            onClick = { scope.launch { loadDirectory(currentPath.ifEmpty { "/" }) } },
                                            modifier = Modifier.testTag("btn-retry-folder-picker"),
                                        ) {
                                            Text(tr("Retry", "重试"), color = colors.accentPeriwinkle)
                                        }
                                    }
                                    if (!isEditingPathManually) {
                                        OutlinedButton(
                                            onClick = {
                                                manualPathInput = currentPath
                                                isEditingPathManually = true
                                            },
                                        ) {
                                            Text(tr("Enter path manually", "手动输入路径"), color = colors.inkReading)
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                if (parentPath != null) {
                                    item(key = "parent-folder") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { scope.launch { loadDirectory(parentPath) } }
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                                .testTag("row-parent-folder"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowUpward,
                                                contentDescription = null,
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Text(
                                                text = "..",
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                                color = colors.inkReading,
                                            )
                                            Text(
                                                text = tr("Parent folder", "上一级目录"),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.inkMuted,
                                            )
                                        }
                                        HorizontalDivider(
                                            color = colors.cardBorder.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(start = 48.dp),
                                        )
                                    }
                                }

                                if (visibleEntries.isEmpty()) {
                                    item(key = "empty-folder") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 44.dp, horizontal = 24.dp)
                                                .testTag("folder-picker-empty-state"),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Folder,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(30.dp),
                                            )
                                            Text(
                                                text = tr("No subfolders in this directory", "此目录下没有子文件夹"),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.inkSecondary,
                                            )
                                            if (hiddenCount > 0 && !showHiddenFolders) {
                                                TextButton(onClick = { showHiddenFolders = true }) {
                                                    Text(
                                                        text = tr(
                                                            "Show $hiddenCount hidden folder(s)",
                                                            "显示 $hiddenCount 个隐藏目录",
                                                        ),
                                                        color = colors.accentPeriwinkle,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        items = visibleEntries,
                                        key = { _, item -> item.path },
                                    ) { index, entry ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { scope.launch { loadDirectory(entry.path) } }
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                                .testTag("folder-row-${entry.name}"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Folder,
                                                contentDescription = null,
                                                tint = if (entry.isHidden) colors.inkMuted else colors.accentPeriwinkle,
                                                modifier = Modifier.size(22.dp),
                                            )
                                            Text(
                                                text = entry.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = if (entry.isHidden) colors.inkSecondary else colors.inkReading,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        if (index < visibleEntries.lastIndex) {
                                            HorizontalDivider(
                                                color = colors.cardBorder.copy(alpha = 0.5f),
                                                modifier = Modifier.padding(start = 50.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Sticky Bottom Selection Bar
                HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.7f))
                val manualTrimmed = manualPathInput.trim()
                val canConfirmCurrent = currentPath.isNotEmpty() && !isLoading && errorMessage == null
                val canConfirmManual = isEditingPathManually && manualTrimmed.isNotEmpty() && !isResolvingManualPath
                val confirmEnabled = canConfirmCurrent || canConfirmManual
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (isEditingPathManually && manualTrimmed.isNotEmpty()) {
                            manualTrimmed
                        } else {
                            currentPath.ifEmpty { "/" }
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Button(
                        onClick = {
                            if (isEditingPathManually && manualTrimmed.isNotEmpty() && manualTrimmed != currentPath) {
                                scope.launch { navigateOrValidateManualPath(selectOnValid = true) }
                            } else if (currentPath.isNotEmpty()) {
                                onSelectFolder(currentPath)
                            }
                        },
                        enabled = confirmEnabled,
                        shape = RoundedCornerShape(100.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentPeriwinkle,
                            contentColor = colors.inkOnPrimaryCta,
                            disabledContainerColor = colors.accentPeriwinkle.copy(alpha = 0.35f),
                            disabledContentColor = colors.inkOnPrimaryCta.copy(alpha = 0.65f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("btn-confirm-select-folder"),
                    ) {
                        Text(
                            text = tr("Select \"$currentFolderName\"", "选择「$currentFolderName」"),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }

                if (showCreateFolderDialog) {
                    val submitNewFolder = {
                        val name = newFolderNameInput.trim()
                        if (name.isNotEmpty()) {
                            showCreateFolderDialog = false
                            scope.launch { createSubfolder(name) }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.52f))
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                                onClick = { showCreateFolderDialog = false },
                            )
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = colors.surfacePopover,
                            tonalElevation = 6.dp,
                            shadowElevation = 12.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 420.dp)
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                    onClick = {},
                                ),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = tr("New folder", "新建文件夹"),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.inkReading,
                                )
                                Text(
                                    text = tr(
                                        "Create a new folder inside ${currentPath.ifEmpty { "/" }}.",
                                        "将在 ${currentPath.ifEmpty { "/" }} 下创建新文件夹。",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.inkSecondary,
                                )
                                OutlinedTextField(
                                    value = newFolderNameInput,
                                    onValueChange = { newFolderNameInput = it },
                                    label = { Text(tr("Folder name", "文件夹名称")) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { submitNewFolder() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("input-new-folder-name"),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                ) {
                                    TextButton(onClick = { showCreateFolderDialog = false }) {
                                        Text(tr("Cancel", "取消"), color = colors.inkSecondary)
                                    }
                                    TextButton(
                                        onClick = submitNewFolder,
                                        enabled = newFolderNameInput.trim().isNotEmpty(),
                                        modifier = Modifier.testTag("btn-confirm-create-folder"),
                                    ) {
                                        Text(tr("Create", "创建"), color = colors.accentPeriwinkle)
                                    }
                                }
                            }
                        }
                    }
                }

                pendingMissingPathToCreate?.let { missingPath ->
                    val folderName = RemoteFolderPathUtils.basename(missingPath)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.52f))
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                                onClick = { pendingMissingPathToCreate = null },
                            )
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = colors.surfacePopover,
                            tonalElevation = 6.dp,
                            shadowElevation = 12.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 420.dp)
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                    onClick = {},
                                ),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = tr("Create folder?", "创建该目录？"),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.inkReading,
                                )
                                Text(
                                    text = tr(
                                        "The folder \"$folderName\" does not exist at $missingPath. Create it now?",
                                        "目录「$folderName」不存在（$missingPath），是否立即创建？",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.inkSecondary,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                ) {
                                    TextButton(onClick = { pendingMissingPathToCreate = null }) {
                                        Text(tr("Cancel", "取消"), color = colors.inkSecondary)
                                    }
                                    TextButton(
                                        onClick = {
                                            pendingMissingPathToCreate = null
                                            scope.launch { createAndSelectPath(missingPath) }
                                        },
                                    ) {
                                        Text(tr("Create & Select", "创建并选择"), color = colors.accentPeriwinkle)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
