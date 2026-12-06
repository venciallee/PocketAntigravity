package dev.antigravity.android.ui.projects

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.antigravityDesignProfile
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.RemoteFolderPathUtils
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * UE05_CREATE_PROJECT: Simplified, Antigravity-Web-aligned Material 3 Full-Screen Dialog.
 *
 * Device targeting rules (powered by shared KMP `ConnectionState.resolveNewProjectTargets`):
 * - 0 online desktop hosts -> never shows a fake "MacBook Pro"; selects Cloud if available,
 *   otherwise displays an explicit offline notice and disables submission.
 * - 1 online desktop host  -> shows the actual device hostname and selects it by default
 *   (unless opened while scoped to Cloud).
 * - N online desktop hosts -> defaults to one online host (honoring active scope) and provides
 *   a switcher menu among online desktop hosts and Cloud.
 *
 * Form fields dynamically adapt to the selected runtime:
 * - Cloud mode: Project Name + optional Resource attachment (GitHub or Google Drive).
 * - Desktop mode: Project Name + optional Folder path on the selected online device.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateProjectScreen(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onCreated: () -> Unit = onDismiss,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val designProfile = MaterialTheme.antigravityDesignProfile
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val targetResolution = remember(connectionState, coordinator.isVerificationMode) {
        connectionState.resolveNewProjectTargets(isVerificationMode = coordinator.isVerificationMode)
    }

    val repos = remember(workspaceState.availableRepos, coordinator.isVerificationMode) {
        if (coordinator.isVerificationMode) {
            workspaceState.availableRepos.ifEmpty { defaultFallbackRepos }
        } else {
            workspaceState.availableRepos
        }
    }

    var runsOn by remember {
        mutableStateOf(targetResolution.defaultRuntime ?: ProjectRuntimeTarget.CLOUD)
    }
    var selectedHostId by remember {
        mutableStateOf(targetResolution.defaultHost?.instanceId)
    }
    var hostMenuExpanded by remember { mutableStateOf(false) }
    var deviceRowMenuExpanded by remember { mutableStateOf(false) }

    var sourceKind by remember { mutableStateOf(ProjectSourceKind.NONE) }
    var repoSearchQuery by remember { mutableStateOf("") }
    var selectedRepo by remember { mutableStateOf<GitHubRepoItem?>(null) }
    var projectName by remember {
        mutableStateOf(if (coordinator.isVerificationMode) "ledger-svc" else "")
    }
    var lastAutoFilledName by remember {
        mutableStateOf(if (coordinator.isVerificationMode) "ledger-svc" else "")
    }
    var localFolderPath by remember { mutableStateOf("") }
    var showFolderPicker by remember { mutableStateOf(false) }
    var driveFolderUrl by remember { mutableStateOf("") }

    LaunchedEffect(targetResolution) {
        val currentValidHost = selectedHostId?.let { id ->
            targetResolution.onlineHosts.firstOrNull { it.instanceId == id }
        }
        if (currentValidHost == null) {
            selectedHostId = targetResolution.defaultHost?.instanceId
        }
        if (runsOn == ProjectRuntimeTarget.MAC_BOOK_PRO &&
            targetResolution.onlineHosts.isEmpty() &&
            targetResolution.isCloudAvailable
        ) {
            runsOn = ProjectRuntimeTarget.CLOUD
        } else if (runsOn == ProjectRuntimeTarget.CLOUD &&
            !targetResolution.isCloudAvailable &&
            targetResolution.onlineHosts.isNotEmpty()
        ) {
            runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO
        }
    }

    val selectedOnlineHost = remember(selectedHostId, targetResolution) {
        targetResolution.onlineHosts.firstOrNull { it.instanceId == selectedHostId }
            ?: targetResolution.defaultHost
            ?: targetResolution.onlineHosts.firstOrNull()
    }

    val effectiveRunsOn: ProjectRuntimeTarget? = remember(runsOn, targetResolution) {
        if (!targetResolution.hasAnyAvailableTarget) {
            null
        } else if (runsOn == ProjectRuntimeTarget.CLOUD) {
            if (targetResolution.isCloudAvailable) ProjectRuntimeTarget.CLOUD else ProjectRuntimeTarget.MAC_BOOK_PRO
        } else if (targetResolution.onlineHosts.isNotEmpty()) {
            ProjectRuntimeTarget.MAC_BOOK_PRO
        } else if (targetResolution.isCloudAvailable) {
            ProjectRuntimeTarget.CLOUD
        } else {
            null
        }
    }

    val derivedNameFromFolderPath = remember(localFolderPath) {
        localFolderPath.trim()
            .trimEnd('/', '\\')
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
    }

    val effectiveSubmittedName = remember(projectName, effectiveRunsOn, derivedNameFromFolderPath) {
        val trimmed = projectName.trim()
        when {
            trimmed.isNotEmpty() -> trimmed
            effectiveRunsOn == ProjectRuntimeTarget.MAC_BOOK_PRO -> derivedNameFromFolderPath
            else -> ""
        }
    }

    val canSubmit = targetResolution.hasAnyAvailableTarget &&
        (coordinator.isVerificationMode || effectiveSubmittedName.isNotEmpty())

    val filteredRepos = remember(repos, repoSearchQuery) {
        val q = repoSearchQuery.trim().lowercase()
        if (q.isEmpty()) repos else repos.filter { it.fullName.lowercase().contains(q) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // 1. Top Full-Screen Dialog Header: X | New project | [Create]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(AntigravityDesignTokens.MinTouchTarget)
                    .testTag("btn-cancel-create-project"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = tr("Close", "关闭"),
                    tint = colors.inkReading,
                )
            }

            Text(
                text = tr("New project", "新建项目"),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = colors.inkReading,
                modifier = Modifier.weight(1f),
            )

            Button(
                onClick = {
                    val activeTarget = effectiveRunsOn ?: return@Button
                    val isCloud = activeTarget == ProjectRuntimeTarget.CLOUD
                    val trimmedName = effectiveSubmittedName.ifBlank { "new-project" }
                    val trimmedDrive = driveFolderUrl.trim()
                    val draft = NewProjectDraft(
                        runsOn = activeTarget,
                        source = if (isCloud) sourceKind else ProjectSourceKind.NONE,
                        repoSearchQuery = repoSearchQuery,
                        selectedRepo = if (isCloud && sourceKind == ProjectSourceKind.GITHUB_REPO) selectedRepo else null,
                        branchWorktree = "",
                        projectName = trimmedName,
                        driveResourceLinks = if (isCloud && sourceKind == ProjectSourceKind.DRIVE_FOLDER && trimmedDrive.isNotEmpty()) {
                            listOf(trimmedDrive)
                        } else {
                            emptyList()
                        },
                        envSetupScript = "",
                        targetHostId = if (isCloud) null else selectedOnlineHost?.instanceId,
                        targetHostName = if (isCloud) "" else selectedOnlineHost?.displayName.orEmpty(),
                        localFolderPath = if (isCloud) "" else localFolderPath.trim(),
                    )
                    coordinator.workspaceStore.updateNewProjectDraft { draft }
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        val rpcClient = if (coordinator.isVerificationMode) null else coordinator.connectionStore.activeClient()
                        coordinator.workspaceStore.createProject(client = rpcClient, draft = draft)
                    }
                    onCreated()
                },
                enabled = canSubmit,
                modifier = Modifier
                    .defaultMinSize(minHeight = 42.dp)
                    .testTag("btn-create-project-submit"),
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentPeriwinkle,
                    contentColor = colors.inkOnPrimaryCta,
                    disabledContainerColor = colors.accentPeriwinkle.copy(alpha = 0.35f),
                    disabledContentColor = colors.inkOnPrimaryCta.copy(alpha = 0.65f),
                ),
            ) {
                Text(
                    text = tr("Create", "创建"),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 2. Runs on (Online Devices & Cloud)
            Text(
                text = tr("Runs on", "运行环境"),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = colors.accentPeriwinkle,
            )

            if (!targetResolution.hasAnyAvailableTarget) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("banner-no-online-targets"),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiOff,
                            contentDescription = null,
                            tint = colors.statusError,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = tr("No online devices or Cloud connection", "暂无在线设备或云端连接"),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                            )
                            Text(
                                text = tr(
                                    "Connect a desktop device or sign in to Antigravity Cloud before creating a project.",
                                    "请先连接一台在线桌面设备，或登录 Antigravity 云端后再创建项目。",
                                ),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                                color = colors.inkSecondary,
                            )
                        }
                    }
                }
            } else if (targetResolution.onlineHosts.isEmpty()) {
                // 0 online desktop hosts + Cloud online -> show Cloud directly, never a fake device name
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("runtime-cloud"),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cloud,
                            contentDescription = null,
                            tint = colors.accentPeriwinkle,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = tr("Cloud", "云端"),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkReading,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentPeriwinkle),
                            )
                            Text(
                                text = tr("Online", "在线"),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.inkSecondary,
                            )
                        }
                    }
                }

                Text(
                    text = tr(
                        "No desktop devices are online. This project will run in Antigravity Cloud.",
                        "当前没有在线的桌面设备，该项目将在云端运行。",
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = colors.inkSecondary,
                )
            } else {
                val activeDesktopName = selectedOnlineHost?.displayName ?: tr("Desktop", "桌面设备")
                val desktopSubtitle = if (targetResolution.canSwitchLocalHosts) {
                    tr(
                        "${targetResolution.onlineHosts.size} online",
                        "${targetResolution.onlineHosts.size} 台在线",
                    )
                } else {
                    activeDesktopName
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                            .testTag("runtime-segmented-row"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val isLocalSelected = effectiveRunsOn == ProjectRuntimeTarget.MAC_BOOK_PRO
                        RuntimeOptionCard(
                            icon = Icons.Rounded.Computer,
                            title = tr("Desktop", "桌面设备"),
                            subtitle = desktopSubtitle,
                            statusDotColor = colors.statusDone,
                            isSelected = isLocalSelected,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (isLocalSelected && targetResolution.canSwitchLocalHosts) {
                                    hostMenuExpanded = true
                                } else {
                                    runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO
                                    if (selectedHostId == null) {
                                        selectedHostId = targetResolution.defaultHost?.instanceId
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("runtime-local"),
                        )

                        if (targetResolution.isCloudAvailable) {
                            val isCloudSelected = effectiveRunsOn == ProjectRuntimeTarget.CLOUD
                            RuntimeOptionCard(
                                icon = Icons.Rounded.Cloud,
                                title = tr("Cloud", "云端"),
                                subtitle = tr("Always online", "随时在线"),
                                statusDotColor = null,
                                isSelected = isCloudSelected,
                                onClick = {
                                    if (!isCloudSelected) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    hostMenuExpanded = false
                                    deviceRowMenuExpanded = false
                                    runsOn = ProjectRuntimeTarget.CLOUD
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .testTag("runtime-cloud"),
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = hostMenuExpanded,
                        onDismissRequest = { hostMenuExpanded = false },
                        containerColor = colors.surfacePopover,
                    ) {
                        targetResolution.onlineHosts.forEach { host ->
                            val isChosen = host.instanceId == selectedOnlineHost?.instanceId
                            DropdownMenuItem(
                                modifier = Modifier.testTag("host-option-${host.instanceId}"),
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(colors.statusDone),
                                    )
                                },
                                text = {
                                    Text(
                                        text = host.displayName,
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingIcon = if (isChosen) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.accentPeriwinkle,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                } else null,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (selectedHostId != host.instanceId) {
                                        localFolderPath = ""
                                        val curName = projectName.trim()
                                        if (lastAutoFilledName.isNotEmpty() && curName == lastAutoFilledName) {
                                            projectName = ""
                                            lastAutoFilledName = ""
                                        }
                                    }
                                    selectedHostId = host.instanceId
                                    runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO
                                    hostMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            // 3. Target-Specific Minimal Form Fields
            AnimatedContent(
                targetState = effectiveRunsOn,
                transitionSpec = { AntigravityMotion.routeTransition(designProfile) },
                label = "createProjectRuntimeForm",
            ) { activeTarget ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (activeTarget) {
                        ProjectRuntimeTarget.CLOUD -> {
                    OutlinedTextField(
                        value = projectName,
                        onValueChange = { projectName = it },
                        label = { Text(tr("Project name", "项目名称")) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-project-name"),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkReading),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accentPeriwinkle,
                            unfocusedBorderColor = colors.cardBorder,
                            focusedLabelColor = colors.accentPeriwinkle,
                            unfocusedLabelColor = colors.inkSecondary,
                            focusedContainerColor = colors.canvasObsidian,
                            unfocusedContainerColor = colors.canvasObsidian,
                        ),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr("Resources · Optional", "资源 · 可选"),
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier.weight(1f),
                        )
                        if (sourceKind != ProjectSourceKind.NONE) {
                            Text(
                                text = tr("Clear", "清除"),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.inkSecondary,
                                modifier = Modifier
                                    .clickable {
                                        sourceKind = ProjectSourceKind.NONE
                                        selectedRepo = null
                                        driveFolderUrl = ""
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                    .testTag("btn-clear-resource"),
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val isGithub = sourceKind == ProjectSourceKind.GITHUB_REPO
                        FilterChip(
                            selected = isGithub,
                            onClick = {
                                sourceKind = if (isGithub) ProjectSourceKind.NONE else ProjectSourceKind.GITHUB_REPO
                            },
                            label = { Text(tr("GitHub", "GitHub")) },
                            leadingIcon = if (isGithub) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.surfaceSelectionTint,
                                selectedLabelColor = colors.inkReading,
                                selectedLeadingIconColor = colors.accentPeriwinkle,
                                containerColor = colors.surfaceCard,
                                labelColor = colors.inkReading,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isGithub,
                                borderColor = colors.cardBorder,
                                selectedBorderColor = colors.accentPeriwinkle,
                            ),
                            modifier = Modifier.testTag("source-github"),
                        )

                        val isDrive = sourceKind == ProjectSourceKind.DRIVE_FOLDER
                        FilterChip(
                            selected = isDrive,
                            onClick = {
                                sourceKind = if (isDrive) ProjectSourceKind.NONE else ProjectSourceKind.DRIVE_FOLDER
                            },
                            label = { Text(tr("Google Drive", "Google Drive")) },
                            leadingIcon = if (isDrive) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.surfaceSelectionTint,
                                selectedLabelColor = colors.inkReading,
                                selectedLeadingIconColor = colors.accentPeriwinkle,
                                containerColor = colors.surfaceCard,
                                labelColor = colors.inkReading,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isDrive,
                                borderColor = colors.cardBorder,
                                selectedBorderColor = colors.accentPeriwinkle,
                            ),
                            modifier = Modifier.testTag("source-drive"),
                        )
                    }

                    if (sourceKind == ProjectSourceKind.GITHUB_REPO) {
                        if (repos.isEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceCard,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = tr("No GitHub repositories connected.", "暂未连接 GitHub 仓库。"),
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                        color = colors.inkSecondary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = tr("Configure", "去配置"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.accentPeriwinkle,
                                        modifier = Modifier.clickable {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/installations")),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        } else {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(100.dp),
                                color = colors.surfaceCard,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    val searchReposHint = tr("Search repositories", "搜索仓库")
                                    BasicTextField(
                                        value = repoSearchQuery,
                                        onValueChange = { repoSearchQuery = it },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("input-repo-search"),
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkReading),
                                        cursorBrush = SolidColor(colors.accentPeriwinkle),
                                        decorationBox = { inner ->
                                            if (repoSearchQuery.isEmpty()) {
                                                Text(
                                                    text = searchReposHint,
                                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                                                    color = colors.inkMuted,
                                                )
                                            }
                                            inner()
                                        },
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                filteredRepos.forEach { repo ->
                                    val isSelected = selectedRepo?.id == repo.id
                                    val onSelectRepo = {
                                        if (isSelected) {
                                            selectedRepo = null
                                        } else {
                                            selectedRepo = repo
                                            val slug = repo.fullName.substringAfter("/")
                                            val cur = projectName.trim()
                                            if (cur.isEmpty() || cur == lastAutoFilledName) {
                                                projectName = slug
                                                lastAutoFilledName = slug
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(onClick = onSelectRepo)
                                            .padding(vertical = 8.dp)
                                            .testTag("repo-row-${repo.id}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = onSelectRepo,
                                            colors = RadioButtonDefaults.colors(
                                                selectedColor = colors.accentPeriwinkle,
                                                unselectedColor = colors.inkSecondary,
                                            ),
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = repo.fullName,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 15.5.sp,
                                                ),
                                                color = colors.inkReading,
                                            )
                                            Text(
                                                text = repo.visibilityLabel,
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                                color = colors.inkSecondary,
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = tr("Missing a repo? Configure on GitHub", "找不到仓库？前往 GitHub 配置"),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = colors.accentPeriwinkle,
                                modifier = Modifier.clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/installations")),
                                        )
                                    }
                                },
                            )
                        }
                    } else if (sourceKind == ProjectSourceKind.DRIVE_FOLDER) {
                        OutlinedTextField(
                            value = driveFolderUrl,
                            onValueChange = { driveFolderUrl = it },
                            label = { Text(tr("Google Drive folder link", "Google Drive 文件夹链接")) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input-drive-url"),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkReading),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accentPeriwinkle,
                                unfocusedBorderColor = colors.cardBorder,
                                focusedLabelColor = colors.accentPeriwinkle,
                                unfocusedLabelColor = colors.inkSecondary,
                                focusedContainerColor = colors.canvasObsidian,
                                unfocusedContainerColor = colors.canvasObsidian,
                            ),
                        )
                    }

                    Text(
                        text = tr(
                            "Connected resources are mounted in your cloud environment. You can skip this and add resources later.",
                            "关联的资源将挂载到云端环境中，也可以直接留空跳过。",
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                        color = colors.inkMuted,
                    )
                }

                ProjectRuntimeTarget.MAC_BOOK_PRO -> {
                    val hostName = selectedOnlineHost?.displayName ?: tr("Desktop", "桌面设备")
                    val trimmedFolder = localFolderPath.trim()
                    Text(
                        text = tr("Workspace", "本地工作区"),
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        color = colors.accentPeriwinkle,
                    )

                    if (targetResolution.canSwitchLocalHosts) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        deviceRowMenuExpanded = true
                                    }
                                    .testTag("btn-switch-desktop-host"),
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceCard,
                                border = BorderStroke(1.dp, colors.cardBorder),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = tr("Device", "设备"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.inkSecondary,
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(colors.statusDone),
                                    )
                                    Text(
                                        text = hostName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDropDown,
                                        contentDescription = tr("Switch online device", "切换在线设备"),
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = deviceRowMenuExpanded,
                                onDismissRequest = { deviceRowMenuExpanded = false },
                                containerColor = colors.surfacePopover,
                            ) {
                                targetResolution.onlineHosts.forEach { host ->
                                    val isChosen = host.instanceId == selectedOnlineHost?.instanceId
                                    DropdownMenuItem(
                                        modifier = Modifier.testTag("host-option-${host.instanceId}"),
                                        leadingIcon = {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.statusDone),
                                            )
                                        },
                                        text = {
                                            Text(
                                                text = host.displayName,
                                                color = colors.inkReading,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        trailingIcon = if (isChosen) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.accentPeriwinkle,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (selectedHostId != host.instanceId) {
                                                localFolderPath = ""
                                                val curName = projectName.trim()
                                                if (lastAutoFilledName.isNotEmpty() && curName == lastAutoFilledName) {
                                                    projectName = ""
                                                    lastAutoFilledName = ""
                                                }
                                            }
                                            selectedHostId = host.instanceId
                                            runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO
                                            deviceRowMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showFolderPicker = true }
                            .testTag("btn-browse-folder"),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceCard,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = colors.accentPeriwinkle,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = if (trimmedFolder.isEmpty()) {
                                        tr("Choose folder on $hostName", "在 $hostName 上选择目录")
                                    } else {
                                        RemoteFolderPathUtils.basename(trimmedFolder)
                                    },
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = colors.inkReading,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (trimmedFolder.isEmpty()) {
                                        tr("Browse directories or create a new folder", "浏览远程目录或新建文件夹")
                                    } else {
                                        trimmedFolder
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = if (trimmedFolder.isEmpty()) FontFamily.Default else FontFamily.Monospace,
                                    ),
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = colors.surfaceActiveTab,
                            ) {
                                Text(
                                    text = tr("Browse", "浏览"),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.pillActiveForeground,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = colors.inkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = localFolderPath,
                        onValueChange = { localFolderPath = it },
                        label = { Text(tr("Folder path (optional)", "文件夹路径（可选）")) },
                        placeholder = {
                            Text(
                                text = tr("/path/to/folder on $hostName", "$hostName 上的目录绝对路径"),
                                color = colors.inkMuted,
                                fontFamily = FontFamily.Monospace,
                            )
                        },
                        trailingIcon = if (trimmedFolder.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = { localFolderPath = "" },
                                    modifier = Modifier.testTag("btn-clear-local-folder-path"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = tr("Clear folder path", "清除目录路径"),
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        } else null,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-local-folder-path"),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = colors.inkReading,
                            fontFamily = FontFamily.Monospace,
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accentPeriwinkle,
                            unfocusedBorderColor = colors.cardBorder,
                            focusedLabelColor = colors.accentPeriwinkle,
                            unfocusedLabelColor = colors.inkSecondary,
                            focusedContainerColor = colors.canvasObsidian,
                            unfocusedContainerColor = colors.canvasObsidian,
                        ),
                    )

                    OutlinedTextField(
                        value = projectName,
                        onValueChange = { projectName = it },
                        label = { Text(tr("Name", "项目名称")) },
                        placeholder = if (derivedNameFromFolderPath.isNotEmpty()) {
                            { Text(derivedNameFromFolderPath, color = colors.inkMuted) }
                        } else null,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input-project-name"),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.inkReading),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accentPeriwinkle,
                            unfocusedBorderColor = colors.cardBorder,
                            focusedLabelColor = colors.accentPeriwinkle,
                            unfocusedLabelColor = colors.inkSecondary,
                            focusedContainerColor = colors.canvasObsidian,
                            unfocusedContainerColor = colors.canvasObsidian,
                        ),
                    )
                }

                null -> {
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
                }
            }
        }
    }

    if (showFolderPicker && effectiveRunsOn == ProjectRuntimeTarget.MAC_BOOK_PRO) {
        RemoteFolderPickerDialog(
            coordinator = coordinator,
            targetHostId = selectedOnlineHost?.instanceId,
            targetHostName = selectedOnlineHost?.displayName ?: tr("Desktop", "桌面设备"),
            initialPath = localFolderPath,
            onSelectFolder = { pickedPath ->
                localFolderPath = pickedPath
                val derived = RemoteFolderPathUtils.basename(pickedPath)
                val currentTrimmed = projectName.trim()
                if (derived.isNotEmpty() && derived != "/" && (currentTrimmed.isEmpty() || currentTrimmed == lastAutoFilledName)) {
                    projectName = derived
                    lastAutoFilledName = derived
                }
                showFolderPicker = false
            },
            onDismiss = { showFolderPicker = false },
        )
    }
}

@Composable
private fun RuntimeOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    statusDotColor: Color?,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val interactionSource = remember { MutableInteractionSource() }
    val unselectedBorder = if (colors.isDark) colors.cardBorder else Color.Black.copy(alpha = 0.13f)
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) colors.surfaceSelectionTint else colors.surfaceCard,
        animationSpec = tween(durationMillis = 160),
        label = "runtimeCardContainer",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) colors.accentPeriwinkle else unselectedBorder,
        animationSpec = tween(durationMillis = 160),
        label = "runtimeCardBorder",
    )

    Surface(
        modifier = modifier
            .antigravityTactilePress(interactionSource = interactionSource, pressedScale = 0.97f)
            .clip(RoundedCornerShape(14.dp))
            .selectable(
                selected = isSelected,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isSelected) colors.accentPeriwinkle else colors.inkSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(colors.accentPeriwinkle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = colors.inkOnPrimaryCta,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .border(
                                width = 1.5.dp,
                                color = colors.inkMuted.copy(alpha = 0.65f),
                                shape = CircleShape,
                            ),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (statusDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = if (isSelected) colors.inkLabel else colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val defaultFallbackRepos = listOf(
    GitHubRepoItem(
        id = "repo-ledger-svc",
        fullName = "acme/ledger-svc",
        visibilityLabel = "Private · Go · updated 2h ago",
        defaultBranch = "main",
    ),
    GitHubRepoItem(
        id = "repo-web-console",
        fullName = "acme/web-console",
        visibilityLabel = "Private · TypeScript · updated 1d ago",
        defaultBranch = "main",
    ),
    GitHubRepoItem(
        id = "repo-design-tokens",
        fullName = "acme/design-tokens",
        visibilityLabel = "Public · updated 5d ago",
        defaultBranch = "main",
    ),
)
