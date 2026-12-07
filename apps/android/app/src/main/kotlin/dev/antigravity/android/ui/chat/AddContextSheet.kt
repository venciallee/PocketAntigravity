package dev.antigravity.android.ui.chat

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityMaterialElevatedPopupSurface
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ContextCandidateCategory
import dev.antigravity.shared.model.ContextCandidateItem
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.WorkspaceFileSearchResult
import dev.antigravity.shared.model.localizedTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * UE08_ADD_CONTEXT (`and-add-context.png`): Anchored Material 3 Add Context menu above the `+` button,
 * aligned with Antigravity Web across both Cloud (`Remote Conversations`) and Remote Control (`Desktop`):
 *
 * - **ESDD Verification mode** (`coordinator.isVerificationMode == true`): preserves canonical screenshot
 *   parity (`Files`, `Folder`, `Mentions`, `Actions`, `Drive [Set up]`) and verification drill-down picker.
 * - **Live mode** (`!coordinator.isVerificationMode`):
 *   - `Photos` (`PickMultipleVisualMedia`) + `Device Files` (`OpenMultipleDocuments`) on both Cloud & Desktop
 *   - `Files` & `Folder` (Desktop/Remote Control only) drill into live `SearchWorkspaceFiles` + `indexedFiles`
 *   - `Mentions` (`@`) & `Actions` (`/`) directly trigger the composer's live floating autocomplete popups
 *   - `Browser` activates the `/browser` workflow pill
 *   - `Drive` (Desktop/Remote Control only): shown only when the Google Drive plugin is enabled
 *     (triggers `@drive:` directly); hidden when unconfigured and on Cloud sessions.
 */
@Composable
fun AddContextSheetScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    showHomeBackdrop: Boolean = true,
    isCloudSessionOverride: Boolean? = null,
    workspaceUriOverride: String? = null,
    instanceUuidOverride: String? = null,
    onTriggerMentions: ((String) -> Unit)? = null,
    onTriggerActions: (() -> Unit)? = null,
    onActivateBrowserWorkflow: (() -> Unit)? = null,
    onOpenDriveSetup: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val colorScheme = MaterialTheme.colorScheme
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val activeCascadeId by remember(coordinator) {
        coordinator.chatState.map { it.activeCascadeId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.activeCascadeId },
    )
    val activeSummary = syncState.summaries.firstOrNull { it.cascadeId == activeCascadeId }
    val selectedNamedProject = if (dev.antigravity.shared.model.AntigravityCloudDetector.isNoProjectSlug(workspaceState.selectedProjectId)) {
        null
    } else {
        workspaceState.projects.firstOrNull { !it.isNoProject && it.id == workspaceState.selectedProjectId }
    }
    val activeWorkspaceUri = workspaceUriOverride?.takeIf { it.isNotBlank() }
        ?: activeSummary?.workspaceUri?.takeIf { it.isNotBlank() }
        ?: selectedNamedProject?.workspaceUri
        ?: ""
    val isCloudSession = isCloudSessionOverride
        ?: activeSummary?.isCloud
        ?: selectedNamedProject?.let { it.runtime == ProjectRuntimeTarget.CLOUD }
        ?: (connectionState.selectedHostScope is dev.antigravity.shared.model.AgentsHostFilterScope.AntigravityCloud)
    val resolvedInstanceUuid = instanceUuidOverride
        ?: activeSummary?.originInstanceUuid
        ?: selectedNamedProject?.originInstanceUuid
    val hostName = connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: lang.t("Desktop", "桌面设备")
    val isGoogleDriveEnabled = remember(settingsState.customizations.plugins) {
        MentionContextEngine.hasGoogleDrivePluginEnabled(settingsState.customizations.plugins)
    }

    var drilldownCategory by remember { mutableStateOf<ContextCandidateCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val existingChips = coordinator.workspaceStore.state.value.attachedComposerChips
                val existingImageCount = existingChips.count {
                    it.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !it.inlinePayload.isNullOrEmpty()
                }
                val expectedTotalImages = existingImageCount + uris.size
                val existingLabels = existingChips.mapTo(mutableSetOf()) { it.label }
                for (uri in uris) {
                    val chip = runCatching {
                        loadMediaAttachmentFromUri(
                            context = context,
                            uri = uri,
                            existingLabels = existingLabels,
                            preferImageKind = true,
                            expectedTotalImages = expectedTotalImages,
                        )
                    }.getOrNull()
                    if (chip != null) {
                        existingLabels.add(chip.label)
                        coordinator.workspaceStore.addComposerChip(chip)
                    }
                }
                val rebalanced = rebalanceInlineImageChipsIfNeeded(
                    coordinator.workspaceStore.state.value.attachedComposerChips,
                )
                coordinator.workspaceStore.setComposerChips(rebalanced)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
            onDismiss()
        }
    }

    val deviceFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val existingChips = coordinator.workspaceStore.state.value.attachedComposerChips
                val existingImageCount = existingChips.count {
                    it.kind == ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT && !it.inlinePayload.isNullOrEmpty()
                }
                val expectedTotalImages = existingImageCount + uris.size
                val existingLabels = existingChips.mapTo(mutableSetOf()) { it.label }
                for (uri in uris) {
                    val chip = runCatching {
                        loadMediaAttachmentFromUri(
                            context = context,
                            uri = uri,
                            existingLabels = existingLabels,
                            preferImageKind = false,
                            expectedTotalImages = expectedTotalImages,
                        )
                    }.getOrNull()
                    if (chip != null) {
                        existingLabels.add(chip.label)
                        coordinator.workspaceStore.addComposerChip(chip)
                    }
                }
                val rebalanced = rebalanceInlineImageChipsIfNeeded(
                    coordinator.workspaceStore.state.value.attachedComposerChips,
                )
                coordinator.workspaceStore.setComposerChips(rebalanced)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
            onDismiss()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (showHomeBackdrop) colors.canvasObsidian else Color.Transparent),
    ) {
        if (showHomeBackdrop) {
            AgentsHomeScreen(
                coordinator = coordinator,
                onOpenSidebar = {},
                onOpenConversation = {},
                highlightAddContextButton = true,
                showNeedsApprovalBanner = false,
                showSearchAction = false,
                showHostChevron = false,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (drilldownCategory == null) {
            BackHandler(onBack = onDismiss)

            // Scrim to dismiss anchored popover
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (colors.isDark) 0.34f else 0.18f))
                    .clickable(onClick = onDismiss),
            )

            // Material 3 Elevated Popover Menu (`and-add-context.png`)
            AntigravityMaterialElevatedPopupSurface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, bottom = 140.dp)
                    .width(268.dp)
                    .testTag("add-context-popover"),
                cornerRadius = 24.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                ) {
                    Text(
                        text = tr("Add Context", "添加上下文"),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                    )

                    if (!coordinator.isVerificationMode) {
                        AddContextMenuRow(
                            icon = Icons.Rounded.PhotoLibrary,
                            label = tr("Photos", "相册照片"),
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            modifier = Modifier.testTag("ctx-menu-photos"),
                        )
                        AddContextMenuRow(
                            icon = Icons.Rounded.AttachFile,
                            label = tr("Device Files", "本地文件"),
                            onClick = {
                                deviceFilePickerLauncher.launch(arrayOf("image/*", "application/pdf", "*/*"))
                            },
                            modifier = Modifier.testTag("ctx-menu-device-file"),
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = colors.subtleDivider,
                        )
                    }

                    if (coordinator.isVerificationMode || !isCloudSession) {
                        AddContextMenuRow(
                            icon = Icons.Rounded.Description,
                            label = tr("Files", "文件"),
                            onClick = {
                                searchQuery = ""
                                drilldownCategory = ContextCandidateCategory.FILES
                            },
                            modifier = Modifier.testTag("ctx-menu-files"),
                        )
                        AddContextMenuRow(
                            icon = Icons.Rounded.Folder,
                            label = tr("Folder", "文件夹"),
                            onClick = {
                                searchQuery = ""
                                drilldownCategory = ContextCandidateCategory.FOLDER
                            },
                            modifier = Modifier.testTag("ctx-menu-folder"),
                        )
                    }

                    AddContextMenuRow(
                        icon = Icons.Rounded.AlternateEmail,
                        label = tr("Mentions", "引用"),
                        onClick = {
                            if (coordinator.isVerificationMode) {
                                drilldownCategory = ContextCandidateCategory.MENTIONS
                            } else {
                                if (onTriggerMentions != null) {
                                    onTriggerMentions("@")
                                } else {
                                    coordinator.chatStore.setDraftInputText(
                                        MentionContextEngine.appendMentionTrigger(
                                            coordinator.chatState.value.draftInputText,
                                            token = "@",
                                        ),
                                    )
                                }
                                onDismiss()
                            }
                        },
                        modifier = Modifier.testTag("ctx-menu-mentions"),
                    )
                    AddContextMenuRow(
                        icon = Icons.Rounded.Terminal,
                        label = tr("Actions", "操作"),
                        onClick = {
                            if (coordinator.isVerificationMode) {
                                drilldownCategory = ContextCandidateCategory.ACTIONS
                            } else {
                                if (onTriggerActions != null) {
                                    onTriggerActions()
                                } else {
                                    val prepared = MentionContextEngine.prepareSlashTriggerDraft(
                                        coordinator.chatState.value.draftInputText,
                                    )
                                    if (prepared != null) {
                                        coordinator.chatStore.setDraftInputText(prepared)
                                    }
                                }
                                onDismiss()
                            }
                        },
                        modifier = Modifier.testTag("ctx-menu-actions"),
                    )

                    if (!coordinator.isVerificationMode) {
                        AddContextMenuRow(
                            icon = Icons.Rounded.Public,
                            label = tr("Browser", "浏览器"),
                            showsChevron = false,
                            onClick = {
                                if (onActivateBrowserWorkflow != null) {
                                    onActivateBrowserWorkflow()
                                } else {
                                    coordinator.chatStore.setComposerWorkflowCommand("/browser")
                                }
                                onDismiss()
                            },
                            modifier = Modifier.testTag("ctx-menu-browser"),
                        )
                    }

                    if (coordinator.isVerificationMode || (!isCloudSession && isGoogleDriveEnabled)) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = colors.subtleDivider,
                        )

                        // Drive row: verification parity or live `@drive:` shortcut when the Google Drive plugin is enabled
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (coordinator.isVerificationMode) {
                                        if (onOpenDriveSetup != null) {
                                            onOpenDriveSetup()
                                            onDismiss()
                                        } else {
                                            drilldownCategory = ContextCandidateCategory.DRIVE
                                        }
                                    } else {
                                        if (onTriggerMentions != null) {
                                            onTriggerMentions("@drive:")
                                        } else {
                                            coordinator.chatStore.setDraftInputText(
                                                MentionContextEngine.appendMentionTrigger(
                                                    coordinator.chatState.value.draftInputText,
                                                    token = "@drive:",
                                                ),
                                            )
                                        }
                                        onDismiss()
                                    }
                                }
                                .padding(horizontal = 18.dp, vertical = 12.dp)
                                .testTag("ctx-menu-drive"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudQueue,
                                contentDescription = null,
                                tint = colors.inkLabel,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = tr("Drive", "云端硬盘"),
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                                color = colors.inkReading,
                                modifier = Modifier.weight(1f),
                            )
                            if (coordinator.isVerificationMode) {
                                Text(
                                    text = tr("Set up", "去配置"),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.accentPeriwinkle,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    if (coordinator.isVerificationMode || !isCloudSession) {
                        Text(
                            text = tr(
                                "Files and folders come from $hostName",
                                "文件和文件夹来自 $hostName",
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                            color = colors.inkMuted,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        } else {
            // Material 3 Modal Bottom Sheet multi-select drilldown picker (Live Files/Folder or ESDD Verification)
            var liveSearchResult by remember(drilldownCategory, activeWorkspaceUri) {
                mutableStateOf(WorkspaceFileSearchResult.empty)
            }
            var isSearchingLiveFiles by remember(drilldownCategory, activeWorkspaceUri) {
                mutableStateOf(false)
            }
            var liveSelectedIds by remember(drilldownCategory) { mutableStateOf(emptySet<String>()) }
            var liveSelectedCandidatesById by remember(drilldownCategory) {
                mutableStateOf<Map<String, ContextCandidateItem>>(emptyMap())
            }

            LaunchedEffect(drilldownCategory, searchQuery, activeWorkspaceUri, isCloudSession, resolvedInstanceUuid) {
                if (coordinator.isVerificationMode || isCloudSession) {
                    isSearchingLiveFiles = false
                    return@LaunchedEffect
                }
                if (drilldownCategory != ContextCandidateCategory.FILES && drilldownCategory != ContextCandidateCategory.FOLDER) {
                    isSearchingLiveFiles = false
                    return@LaunchedEffect
                }
                isSearchingLiveFiles = true
                if (searchQuery.isNotBlank()) delay(180L)
                liveSearchResult = try {
                    coordinator.searchWorkspaceFilesForMention(
                        query = searchQuery,
                        workspaceUri = activeWorkspaceUri,
                        isCloudSession = false,
                        instanceUuidOverride = resolvedInstanceUuid,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Throwable) {
                    WorkspaceFileSearchResult(
                        errorMessage = dev.antigravity.shared.protocol.ProtocolCompatibilityEngine.formatUserFacingRpcError(err),
                    )
                }
                isSearchingLiveFiles = false
            }

            val effectiveCandidates = remember(
                coordinator.isVerificationMode,
                workspaceState.contextCandidates,
                drilldownCategory,
                searchQuery,
                liveSearchResult,
                syncState.summaries,
                syncState.workspaces,
                settingsState.customizations,
                isCloudSession,
                activeWorkspaceUri,
            ) {
                if (coordinator.isVerificationMode) {
                    val q = searchQuery.trim().lowercase()
                    workspaceState.contextCandidates
                        .distinctBy { it.id }
                        .filter { item ->
                            val catMatch = drilldownCategory == null || item.category == drilldownCategory
                            val qMatch = q.isEmpty() || item.title.lowercase().contains(q) || item.subtitle.lowercase().contains(q)
                            catMatch && qMatch
                        }
                } else {
                    coordinator.filteredMentionCandidates(
                        query = searchQuery,
                        isCloudSession = isCloudSession,
                        workspaceUri = activeWorkspaceUri,
                        hostSearchFiles = liveSearchResult.files,
                        activeCascadeId = activeCascadeId,
                    ).filter { item ->
                        when (drilldownCategory) {
                            null -> true
                            ContextCandidateCategory.MENTIONS ->
                                item.category == ContextCandidateCategory.MENTIONS ||
                                    item.category == ContextCandidateCategory.RULES ||
                                    item.category == ContextCandidateCategory.PLUGINS
                            else -> item.category == drilldownCategory
                        }
                    }
                }
            }
            val selectedCount = if (coordinator.isVerificationMode) {
                workspaceState.contextCandidates.count { it.isSelected }
            } else {
                liveSelectedIds.size
            }

            AntigravityMaterialSheetContainer(
                onDismiss = onDismiss,
                sheetModifier = Modifier.testTag("add-context-picker-sheet"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = drilldownCategory?.localizedTitle(lang) ?: tr("Add Context", "添加上下文"),
                            style = MaterialTheme.typography.titleLarge,
                            color = colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { drilldownCategory = null },
                            modifier = Modifier.testTag("btn-add-context-back"),
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = tr("Back to categories", "返回分类"),
                                tint = colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    AntigravityMaterialSearchBarPill(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = tr("Search...", "搜索…"),
                        inputTestTag = "input-context-search",
                    )

                    if (!liveSearchResult.unsupportedMessage.isNullOrBlank()) {
                        Text(
                            text = liveSearchResult.unsupportedMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.statusWaiting,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .testTag("ctx-workspace-unsupported-banner"),
                        )
                    } else if (!liveSearchResult.errorMessage.isNullOrBlank()) {
                        Text(
                            text = liveSearchResult.errorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.statusError,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .testTag("ctx-workspace-error-banner"),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                    ) {
                        if (!coordinator.isVerificationMode && isSearchingLiveFiles && effectiveCandidates.isEmpty()) {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accentPeriwinkle,
                                )
                                Text(
                                    text = if (drilldownCategory == ContextCandidateCategory.FOLDER) {
                                        tr("Searching workspace folders…", "正在搜索主机文件夹…")
                                    } else {
                                        tr("Searching workspace files…", "正在搜索主机文件…")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        } else if (effectiveCandidates.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 20.dp)
                                    .testTag("ctx-workspace-empty-state"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (drilldownCategory == ContextCandidateCategory.FOLDER) {
                                        tr("No matching folders found", "未找到匹配的文件夹")
                                    } else {
                                        tr("No matching files found", "未找到匹配的文件")
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.onSurface,
                                )
                                Text(
                                    text = tr(
                                        "Try another keyword or make sure $hostName is online.",
                                        "请更换搜索关键词，或确认 $hostName 已在线连接。",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                effectiveCandidates.forEach { item ->
                                    val isChecked = if (coordinator.isVerificationMode) {
                                        item.isSelected
                                    } else {
                                        item.id in liveSelectedIds
                                    }
                                    val onToggle = {
                                        if (coordinator.isVerificationMode) {
                                            coordinator.workspaceStore.toggleContextCandidate(item.id)
                                        } else if (item.id in liveSelectedIds) {
                                            liveSelectedIds = liveSelectedIds - item.id
                                            liveSelectedCandidatesById = liveSelectedCandidatesById - item.id
                                        } else {
                                            liveSelectedIds = liveSelectedIds + item.id
                                            liveSelectedCandidatesById = liveSelectedCandidatesById + (item.id to item)
                                        }
                                    }
                                    ListItem(
                                        headlineContent = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                if (item.category == ContextCandidateCategory.FILES || item.category == ContextCandidateCategory.FOLDER) {
                                                    AntigravityFileIcon(
                                                        path = item.subtitle.ifBlank { item.title },
                                                        isDirectory = item.category == ContextCandidateCategory.FOLDER,
                                                        size = 18.dp,
                                                    )
                                                }
                                                Text(
                                                    text = item.title,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 14.sp,
                                                    ),
                                                    color = colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        },
                                        supportingContent = {
                                            Text(
                                                text = item.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        leadingContent = {
                                            Checkbox(
                                                checked = isChecked,
                                                onCheckedChange = { onToggle() },
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = colorScheme.primary,
                                                    checkmarkColor = colorScheme.onPrimary,
                                                ),
                                            )
                                        },
                                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("context-candidate-${item.id}")
                                            .clickable(onClick = onToggle),
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            if (coordinator.isVerificationMode) {
                                coordinator.workspaceStore.applySelectedContextToComposer()
                            } else {
                                liveSelectedIds
                                    .mapNotNull { liveSelectedCandidatesById[it] }
                                    .forEach { item ->
                                        coordinator.workspaceStore.addComposerChip(
                                            MentionContextEngine.toAttachmentChip(
                                                candidate = item,
                                                workspaceUri = activeWorkspaceUri,
                                            ),
                                        )
                                    }
                            }
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("btn-add-context-apply"),
                        shape = RoundedCornerShape(100.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = colorScheme.onPrimary,
                        ),
                    ) {
                        Text(
                            text = if (selectedCount > 0) {
                                tr("Add to message ($selectedCount)", "添加到消息（$selectedCount）")
                            } else {
                                tr("Done", "完成")
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddContextMenuRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    showsChevron: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.inkLabel,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
            color = colors.inkReading,
            modifier = Modifier.weight(1f),
        )
        if (showsChevron) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
