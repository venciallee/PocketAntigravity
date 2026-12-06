package dev.antigravity.android.ui.projects

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityBackButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.PluginCatalogItem
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * UE14_RULES_AND_SKILLS (`and-customizations.png`) + Global `Customizations` installed-plugins viewer.
 *
 * - Global mode (`isGlobalCustomizations = true`, entered from Sidebar `Customizations`):
 *   Antigravity-Web-inspired lightweight installed plugins list with search, `(i)` callout,
 *   Installed / Built-in groups, optional Custom Agents, and read-only `On`/`Off` status badges
 *   (or interactive Switch when the host supports `TogglePlugin`).
 * - Project mode (`isGlobalCustomizations = false`, entered from Project menu or ESDD `UE14_RULES_AND_SKILLS`):
 *   Project `Rules & skills` screen backed by live `GetAllPlugins(workspaceUris)` + `GetAllCustomAgentConfigs`
 *   with zero fake default data in live mode, and 1:1 UE parity in ESDD verification mode.
 */
@Composable
fun ProjectRulesAndSkillsScreen(
    coordinator: AntigravityCoreCoordinator,
    projectName: String = "ledger-svc",
    workspaceUri: String? = null,
    originInstanceUuid: String? = null,
    isCloudProject: Boolean = false,
    isGlobalCustomizations: Boolean = false,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val catalog = settingsState.customizations
    val loadPhase = settingsState.customizationsLoadPhase
    val scope = rememberCoroutineScope()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val effectiveWorkspaceUri = if (isGlobalCustomizations) null else workspaceUri
    val effectiveInstanceUuid = if (isGlobalCustomizations) null else originInstanceUuid
    val scopeKey = if (isGlobalCustomizations) "global" else "project:${workspaceUri ?: projectName}"
    val connectivitySyncKey = connectionState.customizationsConnectivityKey(
        scopeKey = scopeKey,
        explicitInstanceUuid = effectiveInstanceUuid,
    )

    LaunchedEffect(connectivitySyncKey, coordinator.isVerificationMode) {
        if (!coordinator.isVerificationMode) {
            try {
                coordinator.refreshCustomizations(
                    workspaceUri = effectiveWorkspaceUri,
                    instanceUuidOverride = effectiveInstanceUuid,
                    isCloudProject = if (isGlobalCustomizations) false else isCloudProject,
                )
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Error state is surfaced via settingsState.customizationsLoadPhase.
            }
        }
    }

    val activeHostLabel = settingsState.customizationsHostName?.takeIf { it.isNotBlank() }
        ?: if (loadPhase == CustomizationsLoadPhase.DISCONNECTED) {
            null
        } else {
            connectionState.activeHost?.hostname?.takeIf {
                it.isNotBlank() && (connectionState.hasPairedBackend || connectionState.isConnected)
            }
        }

    val showLiveStateCard = !coordinator.isVerificationMode && when (loadPhase) {
        CustomizationsLoadPhase.IDLE,
        CustomizationsLoadPhase.LOADING,
        -> catalog.isEmpty
        CustomizationsLoadPhase.DISCONNECTED,
        CustomizationsLoadPhase.UNSUPPORTED,
        CustomizationsLoadPhase.ERROR,
        -> true
        CustomizationsLoadPhase.LOADED -> catalog.isEmpty
    }

    val normalizedQuery = searchQuery.trim().lowercase()
    val filteredPlugins = if (normalizedQuery.isEmpty()) {
        catalog.plugins
    } else {
        catalog.plugins.filter { plugin ->
            plugin.name.lowercase().contains(normalizedQuery) ||
                plugin.summary.lowercase().contains(normalizedQuery) ||
                plugin.scope.lowercase().contains(normalizedQuery) ||
                plugin.directoryName.lowercase().contains(normalizedQuery)
        }
    }
    val filteredAgents = if (normalizedQuery.isEmpty()) {
        catalog.customAgents
    } else {
        catalog.customAgents.filter { it.lowercase().contains(normalizedQuery) }
    }

    val triggerRefresh: () -> Unit = {
        scope.launch {
            try {
                coordinator.refreshCustomizations(
                    workspaceUri = effectiveWorkspaceUri,
                    instanceUuidOverride = effectiveInstanceUuid,
                    isCloudProject = if (isGlobalCustomizations) false else isCloudProject,
                    probeIfOffline = true,
                )
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Throwable) {
                // Error state is surfaced via settingsState.customizationsLoadPhase.
            }
        }
    }

    val tabs = listOf(
        tr("Skills ${catalog.skills.size}", "技能 ${catalog.skills.size}"),
        tr("Rules ${catalog.rules.size}", "规则 ${catalog.rules.size}"),
        tr("Plugins ${catalog.plugins.size}", "插件 ${catalog.plugins.size}"),
        tr("Agents ${catalog.customAgents.size}", "代理 ${catalog.customAgents.size}"),
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
            .testTag("rules-skills-screen"),
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AntigravityBackButton(
                onClick = onBack,
                modifier = Modifier.testTag("btn-back"),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = if (isGlobalCustomizations) tr("Plugins", "插件") else tr("Rules & skills", "规则与技能"),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Normal),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("customizations-title"),
                )
                if (!isGlobalCustomizations) {
                    Text(
                        text = projectName.ifBlank { "ledger-svc" },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!coordinator.isVerificationMode) {
                IconButton(
                    onClick = triggerRefresh,
                    enabled = !settingsState.isRefreshingCustomizations,
                    modifier = Modifier
                        .size(AntigravityDesignTokens.MinTouchTarget)
                        .testTag("btn-refresh-customizations"),
                ) {
                    if (settingsState.isRefreshingCustomizations) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = colors.accentPeriwinkle,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = tr("Refresh plugins", "刷新插件列表"),
                            tint = colors.accentPeriwinkle,
                        )
                    }
                }
            }
        }

        if (isGlobalCustomizations) {
            // Search bar (Antigravity Web-inspired)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceCard,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = tr("Search plugins...", "搜索已安装插件…"),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                                color = colors.inkMuted,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.5.sp,
                                color = colors.inkReading,
                            ),
                            cursorBrush = SolidColor(colors.accentPeriwinkle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("customizations-search-field"),
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = tr("Clear search", "清除搜索"),
                                tint = colors.inkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            // Compact info row mirroring Antigravity Web
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(15.dp),
                )
                Text(
                    text = if (activeHostLabel != null) {
                        tr(
                            "Showing installed plugins on $activeHostLabel. Installing from Marketplace stays in Antigravity Desktop.",
                            "展示 $activeHostLabel 已安装的插件；从市场安装或编辑请在 Antigravity 桌面端操作。",
                        )
                    } else {
                        tr(
                            "Showing remote installed plugins. Installing from Marketplace stays in Antigravity Desktop.",
                            "展示远程桌面已安装的插件；从市场安装或编辑请在 Antigravity 桌面端操作。",
                        )
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                    color = colors.inkSecondary,
                )
            }

            if (showLiveStateCard) {
                LiveCustomizationsStateCard(
                    loadPhase = loadPhase,
                    hostName = activeHostLabel,
                    errorMessage = settingsState.customizationsErrorMessage,
                    isGlobalMode = true,
                    onRetry = triggerRefresh,
                )
            } else {
                val installedPlugins = filteredPlugins.filterNot { it.isBuiltIn }
                val builtInPlugins = filteredPlugins.filter { it.isBuiltIn }

                if (installedPlugins.isEmpty() && builtInPlugins.isEmpty() && filteredAgents.isEmpty()) {
                    StatusCard(
                        icon = Icons.Rounded.Search,
                        iconTint = colors.inkSecondary,
                        title = tr("No matching plugins", "没有匹配的插件"),
                        message = tr(
                            "No installed plugins match \"$searchQuery\".",
                            "没有已安装插件匹配“$searchQuery”。",
                        ),
                        showRetry = false,
                        onRetry = triggerRefresh,
                        tag = "customizations-empty-card",
                    )
                } else {
                    if (installedPlugins.isNotEmpty()) {
                        Text(
                            text = tr("Installed plugins", "已安装插件"),
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp),
                        )
                        installedPlugins.forEach { plugin ->
                            PluginCatalogRow(
                                plugin = plugin,
                                supportsToggle = catalog.supportsPluginToggle,
                                showComponentSummary = true,
                                onToggle = { enabled ->
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        runCatching {
                                            coordinator.togglePlugin(pluginId = plugin.id, isEnabled = enabled)
                                        }
                                    }
                                },
                            )
                        }
                    }

                    if (builtInPlugins.isNotEmpty()) {
                        Text(
                            text = tr("Built-in plugins", "内置插件"),
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp),
                        )
                        builtInPlugins.forEach { plugin ->
                            PluginCatalogRow(
                                plugin = plugin,
                                supportsToggle = catalog.supportsPluginToggle,
                                showComponentSummary = true,
                                onToggle = { enabled ->
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        runCatching {
                                            coordinator.togglePlugin(pluginId = plugin.id, isEnabled = enabled)
                                        }
                                    }
                                },
                            )
                        }
                    }

                    if (filteredAgents.isNotEmpty()) {
                        Text(
                            text = tr("Custom agents", "自定义智能体"),
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            color = colors.accentPeriwinkle,
                            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp),
                        )
                        filteredAgents.forEach { agent ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                                    .testTag("agent-row-$agent"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Icon(Icons.Rounded.Person, contentDescription = null, tint = colors.inkLabel, modifier = Modifier.size(19.dp))
                                Text(
                                    text = agent,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace, fontSize = 15.5.sp),
                                    color = colors.inkReading,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Project Rules & Skills mode (`UE14_RULES_AND_SKILLS`)
            if (catalog.loadedTokensLabel.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("rules-token-budget-card"),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceCard,
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("Loaded every turn", "每轮自动加载"),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                                color = colors.inkReading,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = catalog.loadedTokensLabel,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = colors.inkSecondary,
                            )
                        }

                        // Segmented 3-color bar: Rules (blue) + Skills (mint) + Plugins (amber) + remainder track
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(colors.ringTrack),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box(modifier = Modifier.weight(0.31f).fillMaxHeight().background(colors.accentPeriwinkle))
                            Box(modifier = Modifier.weight(0.14f).fillMaxHeight().background(colors.statusDone))
                            Box(modifier = Modifier.weight(0.17f).fillMaxHeight().background(colors.statusWaiting))
                            Spacer(modifier = Modifier.weight(0.38f))
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TokenLegendItem(color = colors.accentPeriwinkle, label = tr("Rules", "规则"))
                            TokenLegendItem(color = colors.statusDone, label = tr("Skills", "技能"))
                            TokenLegendItem(color = colors.statusWaiting, label = tr("Plugins", "插件"))
                        }
                    }
                }
            }

            if (showLiveStateCard) {
                LiveCustomizationsStateCard(
                    loadPhase = loadPhase,
                    hostName = activeHostLabel,
                    errorMessage = settingsState.customizationsErrorMessage,
                    isGlobalMode = false,
                    onRetry = triggerRefresh,
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))

                // 4 Underline Tabs: Skills | Rules | Plugins | Agents
                PrimaryTabRow(
                    selectedTabIndex = selectedTabIndex,
                    containerColor = colors.canvasObsidian,
                    contentColor = colors.accentPeriwinkle,
                    indicator = {
                        TabRowDefaults.PrimaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(selectedTabIndex, matchContentSize = true),
                            width = 48.dp,
                            height = 3.dp,
                            color = colors.accentPeriwinkle,
                        )
                    },
                    divider = { HorizontalDivider(color = colors.subtleDivider) },
                ) {
                    tabs.forEachIndexed { idx, label ->
                        val selected = selectedTabIndex == idx
                        Tab(
                            selected = selected,
                            onClick = { selectedTabIndex = idx },
                            modifier = Modifier.testTag("customizations-tab-$idx"),
                            text = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (selected) colors.accentPeriwinkle else colors.inkSecondary,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                when (selectedTabIndex) {
                    0 -> {
                        val visibleSkills = if (coordinator.isVerificationMode) catalog.skills.take(4) else catalog.skills
                        if (visibleSkills.isEmpty()) {
                            TabEmptyHint(tr("No plugin skills reported for this project.", "当前项目暂无插件技能。"))
                        } else {
                            visibleSkills.forEach { skill ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 12.dp)
                                        .testTag("skill-row-${skill.name}"),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = colors.inkLabel,
                                        modifier = Modifier.padding(top = 2.dp).size(19.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = skill.name,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 15.5.sp,
                                                ),
                                                color = colors.inkReading,
                                            )
                                            if (skill.scope.equals("Global", ignoreCase = true) || skill.scope.equals("Plugin", ignoreCase = true)) {
                                                ScopePill(
                                                    label = localizedScopeLabel(skill.scope),
                                                    isAccent = skill.scope.equals("Global", ignoreCase = true),
                                                )
                                            }
                                        }
                                        Text(
                                            text = skill.description,
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                            color = colors.inkSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        if (catalog.rules.isEmpty()) {
                            TabEmptyHint(tr("No plugin rules reported for this project.", "当前项目暂无插件规则。"))
                        } else {
                            catalog.rules.forEach { rule ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 12.dp)
                                        .testTag("rule-row-${rule.name}"),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = colors.inkLabel,
                                        modifier = Modifier.padding(top = 2.dp).size(19.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = rule.name,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 15.5.sp,
                                                ),
                                                color = colors.inkReading,
                                            )
                                            ScopePill(
                                                label = localizedScopeLabel(rule.scope),
                                                isAccent = rule.scope.equals("Global", ignoreCase = true),
                                            )
                                        }
                                        Text(
                                            text = rule.preview,
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                            color = colors.inkSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        if (catalog.plugins.isEmpty()) {
                            TabEmptyHint(tr("No plugins reported for this project.", "当前项目暂无已安装的插件。"))
                        }
                    }

                    else -> {
                        if (catalog.customAgents.isEmpty()) {
                            TabEmptyHint(tr("No custom agents configured on this host.", "当前主机暂未配置自定义智能体。"))
                        } else {
                            catalog.customAgents.forEach { agent ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 12.dp)
                                        .testTag("agent-row-$agent"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    Icon(Icons.Rounded.Person, contentDescription = null, tint = colors.inkLabel, modifier = Modifier.size(19.dp))
                                    Text(
                                        text = agent,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace, fontSize = 15.5.sp),
                                        color = colors.inkReading,
                                    )
                                }
                            }
                        }
                    }
                }

                // Plugins in this project section (shown below Skills and as primary content on Plugins tab)
                if ((selectedTabIndex == 0 || selectedTabIndex == 2) && catalog.plugins.isNotEmpty()) {
                    Text(
                        text = tr("Plugins in this project", "此项目中的插件"),
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.accentPeriwinkle,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp),
                    )

                    catalog.plugins.forEach { plugin ->
                        PluginCatalogRow(
                            plugin = plugin,
                            supportsToggle = catalog.supportsPluginToggle,
                            showComponentSummary = false,
                            onToggle = { enabled ->
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    runCatching {
                                        coordinator.togglePlugin(pluginId = plugin.id, isEnabled = enabled)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        Text(
            text = if (catalog.supportsPluginToggle) {
                tr(
                    "Phone can view and switch plugins on or off. Marketplace installs, editing rules / SKILL.md and API keys stay in Antigravity Desktop → Plugins.",
                    "移动端支持查看及开关插件；插件市场安装、编辑规则 / SKILL.md 与 API 密钥请在 Antigravity 桌面端 → 插件中操作。",
                )
            } else {
                tr(
                    "Read-only view of plugins installed on Antigravity Desktop. Switching plugins, Marketplace installs, editing rules / SKILL.md and API keys stay in Antigravity Desktop → Plugins.",
                    "当前为只读视图，展示 Antigravity 桌面端已安装的插件。启停插件、插件市场安装、编辑规则 / SKILL.md 与 API 密钥请在 Antigravity 桌面端 → 插件中操作。",
                )
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
            color = colors.inkSecondary,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
    }
}

@Composable
private fun LiveCustomizationsStateCard(
    loadPhase: CustomizationsLoadPhase,
    hostName: String?,
    errorMessage: String?,
    isGlobalMode: Boolean,
    onRetry: () -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    when (loadPhase) {
        CustomizationsLoadPhase.IDLE,
        CustomizationsLoadPhase.LOADING,
        -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("customizations-loading-card"),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceCard,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.accentPeriwinkle,
                    )
                    Text(
                        text = if (hostName != null) {
                            tr("Loading installed plugins from $hostName…", "正在从 $hostName 读取已安装插件…")
                        } else {
                            tr("Loading installed plugins…", "正在读取已安装插件…")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        CustomizationsLoadPhase.DISCONNECTED -> {
            StatusCard(
                icon = Icons.Rounded.WifiOff,
                iconTint = colors.statusWaiting,
                title = tr("Desktop Host Unavailable", "桌面端主机不可用"),
                message = errorMessage ?: tr(
                    "Connect to Antigravity Desktop to view installed plugins.",
                    "连接 Antigravity 桌面端后即可查看已安装的插件。",
                ),
                showRetry = true,
                onRetry = onRetry,
                tag = "customizations-status-card",
            )
        }

        CustomizationsLoadPhase.UNSUPPORTED -> {
            StatusCard(
                icon = Icons.Rounded.Extension,
                iconTint = colors.inkSecondary,
                title = tr("Not Supported by This Host", "当前主机暂不支持"),
                message = errorMessage ?: tr(
                    "This Antigravity Desktop host does not expose remote plugin inventory.",
                    "当前连接的 Antigravity 桌面端主机暂不支持远程查询插件列表。",
                ),
                showRetry = true,
                onRetry = onRetry,
                tag = "customizations-status-card",
            )
        }

        CustomizationsLoadPhase.ERROR -> {
            StatusCard(
                icon = Icons.Rounded.ErrorOutline,
                iconTint = colors.statusError,
                title = tr("Failed to Load Plugins", "加载插件失败"),
                message = errorMessage ?: tr(
                    "Unable to fetch installed plugins from Antigravity Desktop.",
                    "无法从 Antigravity 桌面端读取已安装的插件。",
                ),
                showRetry = true,
                onRetry = onRetry,
                tag = "customizations-status-card",
            )
        }

        CustomizationsLoadPhase.LOADED -> {
            StatusCard(
                icon = Icons.Rounded.Extension,
                iconTint = colors.inkSecondary,
                title = if (isGlobalMode) {
                    tr("No Plugins Installed", "暂未安装任何插件")
                } else {
                    tr("No Rules or Plugins Found", "未发现规则或插件")
                },
                message = if (hostName != null) {
                    tr(
                        "No installed plugins were reported by $hostName. Install plugins in Antigravity Desktop → Plugins.",
                        "$hostName 未返回已安装的插件。请在 Antigravity 桌面端 → 插件中安装。",
                    )
                } else {
                    tr(
                        "Install plugins in Antigravity Desktop → Plugins.",
                        "请在 Antigravity 桌面端 → 插件中安装。",
                    )
                },
                showRetry = false,
                onRetry = onRetry,
                tag = "customizations-empty-card",
            )
        }
    }
}

@Composable
private fun StatusCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    message: String,
    showRetry: Boolean,
    onRetry: () -> Unit,
    tag: String,
) {
    val colors = MaterialTheme.antigravityColors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(26.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = colors.inkReading,
                textAlign = TextAlign.Center,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
                color = colors.inkSecondary,
                textAlign = TextAlign.Center,
            )
            if (showRetry) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.testTag("btn-retry-customizations"),
                ) {
                    Text(
                        text = tr("Retry", "重试"),
                        color = colors.accentPeriwinkle,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun TabEmptyHint(message: String) {
    val colors = MaterialTheme.antigravityColors
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
        color = colors.inkSecondary,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
    )
}

@Composable
private fun PluginCatalogRow(
    plugin: PluginCatalogItem,
    supportsToggle: Boolean,
    showComponentSummary: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.antigravityColors
    val hasError = !plugin.mcpStartupError.isNullOrBlank() || plugin.summary.contains("API key", ignoreCase = true)
    val componentSummary = buildPluginComponentSummary(plugin)
    val secondaryText = plugin.mcpStartupError?.takeIf { it.isNotBlank() }
        ?: plugin.summary.takeIf { it.isNotBlank() }
        ?: componentSummary.ifBlank { tr("Installed plugin", "已安装插件") }
    val shouldShowMetaLine = showComponentSummary &&
        !hasError &&
        componentSummary.isNotBlank() &&
        plugin.summary.isNotBlank() &&
        !plugin.summary.contains(componentSummary, ignoreCase = true)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag("plugin-row-${plugin.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Extension,
            contentDescription = null,
            tint = if (plugin.isEnabled) colors.inkLabel else colors.inkMuted,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = plugin.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Medium),
                    color = if (plugin.isEnabled) colors.inkReading else colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                ScopePill(
                    label = localizedScopeLabel(plugin.scope),
                    isAccent = plugin.scope.equals("Global", ignoreCase = true),
                )
            }
            Text(
                text = secondaryText,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = if (hasError) colors.statusError else colors.inkSecondary,
                maxLines = if (showComponentSummary) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (shouldShowMetaLine) {
                Text(
                    text = componentSummary,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (supportsToggle) {
            Switch(
                checked = plugin.isEnabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("switch-plugin-${plugin.id}"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.inkOnPrimaryCta,
                    checkedTrackColor = colors.accentPeriwinkle,
                    uncheckedThumbColor = colors.inkSecondary,
                    uncheckedTrackColor = colors.surfaceElevated,
                    uncheckedBorderColor = colors.inkMuted,
                ),
            )
        } else {
            Surface(
                shape = RoundedCornerShape(100.dp),
                color = if (plugin.isEnabled) colors.statusDone.copy(alpha = 0.14f) else colors.surfaceElevated,
                modifier = Modifier.testTag("status-plugin-${plugin.id}"),
            ) {
                Text(
                    text = if (plugin.isEnabled) tr("On", "已启用") else tr("Off", "已停用"),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = if (plugin.isEnabled) colors.statusDone else colors.inkMuted,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun buildPluginComponentSummary(plugin: PluginCatalogItem): String {
    val parts = buildList {
        if (plugin.skillCount > 0) {
            add(tr("${plugin.skillCount} ${if (plugin.skillCount == 1) "skill" else "skills"}", "${plugin.skillCount} 个技能"))
        }
        if (plugin.mcpServerCount > 0) {
            add(tr("${plugin.mcpServerCount} ${if (plugin.mcpServerCount == 1) "MCP" else "MCPs"}", "${plugin.mcpServerCount} 个 MCP"))
        }
        if (plugin.ruleCount > 0) {
            add(tr("${plugin.ruleCount} ${if (plugin.ruleCount == 1) "rule" else "rules"}", "${plugin.ruleCount} 条规则"))
        }
        if (plugin.agentCount > 0) {
            add(tr("${plugin.agentCount} ${if (plugin.agentCount == 1) "agent" else "agents"}", "${plugin.agentCount} 个智能体"))
        }
        if (plugin.hasHooks) {
            add(tr("hooks", "钩子"))
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun localizedScopeLabel(scope: String): String = when (scope.lowercase()) {
    "global" -> tr("Global", "全局")
    "plugin" -> tr("Plugin", "插件")
    "built-in", "builtin" -> tr("Built-in", "内置")
    "workspace", "project" -> tr(scope, "工作区")
    else -> scope
}

@Composable
private fun TokenLegendItem(color: Color, label: String) {
    val colors = MaterialTheme.antigravityColors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        StatusDot(color = color, size = 8.dp, glow = false)
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
            color = colors.inkSecondary,
        )
    }
}

@Composable
private fun ScopePill(label: String, isAccent: Boolean) {
    val colors = MaterialTheme.antigravityColors
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isAccent) colors.surfaceActiveTab else colors.surfaceElevated,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
            color = if (isAccent) colors.pillActiveForeground else colors.inkSecondary,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}
