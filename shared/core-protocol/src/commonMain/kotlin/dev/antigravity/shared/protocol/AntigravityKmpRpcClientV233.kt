package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.BackgroundTaskItem
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeModelConfig
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationGoalItem
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CustomizationsCatalog
import dev.antigravity.shared.model.DiffCompareMode
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.DiffLineComment
import dev.antigravity.shared.model.EmbedFileCategory
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.GitCommitDraft
import dev.antigravity.shared.model.GitCommitResult
import dev.antigravity.shared.model.GitFileStatusLetter
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.GitHubRepoItem
import dev.antigravity.shared.model.LifecycleHookItem
import dev.antigravity.shared.model.LiveUserProfile
import dev.antigravity.shared.model.McpServerStatusItem
import dev.antigravity.shared.model.ModelUsageQuota
import dev.antigravity.shared.model.PlanInlineComment
import dev.antigravity.shared.model.PluginCatalogItem
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.RuleSummary
import dev.antigravity.shared.model.SemanticIcon
import dev.antigravity.shared.model.SkillSummary
import dev.antigravity.shared.model.SlashCommandCategory
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.SubagentPayload
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.UserGreetingFormatter
import dev.antigravity.shared.model.decodeResilientEnumOrDefault
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * Pure Kotlin Multiplatform JSON codecs & payload builders backing Antigravity 2.0 (v2.33)
 * RPCs on [AntigravityKmpRpcClient] (Model catalog, Artifacts, Plan/Turn Diff Review, Git VCS,
 * Conversation Overview, Side Questions, Customizations, Search, Cloud Projects & Automations).
 */
internal object V233RpcPayloadCodec {

    internal data class UserAccountTierInfo(
        val tierId: String? = null,
        val teamsTier: String? = null,
        val planDisplayName: String? = null,
        val isStarterOrFreeTier: Boolean = false,
        val upgradeSubscriptionUri: String? = null,
    ) {
        fun isTierAllowed(allowedTiers: List<String>): Boolean {
            if (allowedTiers.isEmpty()) return true
            val normalizedAllowed = allowedTiers.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (normalizedAllowed.isEmpty()) return true
            val myTokens = listOfNotNull(tierId, teamsTier, planDisplayName)
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
            if (myTokens.isEmpty()) return true

            // Exact match against tier ID or teamsTier enum name
            if (myTokens.any { token -> token in normalizedAllowed }) return true

            val allowsFree = normalizedAllowed.any {
                it.contains("free") || it.contains("starter") || it.contains("basic") || it.contains("unspecified")
            }
            if (isStarterOrFreeTier) {
                return allowsFree
            }
            val isUltra = myTokens.any { it.contains("ultra") || it.contains("ultimate") }
            val isPro = myTokens.any { it.contains("pro") }
            val isEnterprise = myTokens.any { it.contains("enterprise") || it.contains("teams") }
            if (isUltra) {
                return normalizedAllowed.any {
                    it.contains("ultra") || it.contains("ultimate") || it.contains("pro") || allowsFree
                }
            }
            if (isPro) {
                return normalizedAllowed.any {
                    (it.contains("pro") && !it.contains("ultimate") && !it.contains("ultra")) ||
                        it == "teams_tier_pro" ||
                        allowsFree
                }
            }
            if (isEnterprise) {
                return normalizedAllowed.any {
                    it.contains("enterprise") || it.contains("teams") || it.contains("pro") || allowsFree
                }
            }
            return true
        }
    }

    internal data class DecodedModelCatalogSlice(
        val models: List<CascadeModelConfig>,
        val validIds: Set<String>,
        val defaultModelId: String?,
        val quota: ModelUsageQuota?,
        val inlineAgents: List<String>,
        val accountTier: UserAccountTierInfo? = null,
    )

    // MARK: - Models, Account Tier & Dual-Pool Usage Quota

    fun parseUserAccountTierInfo(resp: JsonObject): UserAccountTierInfo? {
        val statusObj = resp.obj("userStatus") ?: resp.obj("user_status")
        val tierObj = statusObj?.obj("userTier")
            ?: statusObj?.obj("user_tier")
            ?: resp.obj("userTier")
            ?: resp.obj("user_tier")
        val planStatusObj = statusObj?.obj("planStatus")
            ?: statusObj?.obj("plan_status")
            ?: resp.obj("planStatus")
            ?: resp.obj("plan_status")
        val planInfoObj = planStatusObj?.obj("planInfo") ?: planStatusObj?.obj("plan_info")

        val tierId = nonEmpty(tierObj?.str("id"))
        val teamsTier = nonEmpty(planInfoObj?.str("teamsTier")) ?: nonEmpty(planInfoObj?.str("teams_tier"))
        val planName = nonEmpty(tierObj?.str("name"))
            ?: nonEmpty(planInfoObj?.str("planDisplayName"))
            ?: nonEmpty(planInfoObj?.str("plan_display_name"))
            ?: nonEmpty(planInfoObj?.str("planName"))
            ?: nonEmpty(planInfoObj?.str("plan_name"))
        val upgradeUri = nonEmpty(tierObj?.str("upgradeSubscriptionUri"))
            ?: nonEmpty(tierObj?.str("upgrade_subscription_uri"))
            ?: nonEmpty(tierObj?.str("upgradeUri"))
            ?: nonEmpty(planInfoObj?.str("upgradeUri"))

        if (tierId == null && teamsTier == null && planName == null && upgradeUri == null) {
            return null
        }

        val combined = listOfNotNull(tierId, teamsTier, planName).joinToString(" ").lowercase()
        val isTrial = combined.contains("trial")
        val isPaid = !isTrial && (
            combined.contains("pro") ||
                combined.contains("ultra") ||
                combined.contains("ultimate") ||
                combined.contains("enterprise") ||
                combined.contains("teams_tier_teams")
            )
        val isStarterOrFree = !isPaid && (
            isTrial ||
                combined.contains("free") ||
                combined.contains("starter") ||
                combined.contains("basic") ||
                combined.contains("plus")
            )

        return UserAccountTierInfo(
            tierId = tierId,
            teamsTier = teamsTier,
            planDisplayName = planName,
            isStarterOrFreeTier = isStarterOrFree,
            upgradeSubscriptionUri = upgradeUri,
        )
    }

    fun parseClientModelConfigsResponse(
        obj: JsonObject,
        accountTier: UserAccountTierInfo? = null,
    ): DecodedModelCatalogSlice? {
        val statusObj = obj.obj("userStatus") ?: obj.obj("user_status")
        val configRoot = statusObj?.obj("cascadeModelConfigData")
            ?: statusObj?.obj("cascade_model_config_data")
            ?: obj.obj("cascadeModelConfigData")
            ?: obj.obj("cascade_model_config_data")
            ?: obj

        val configs = configRoot.arr("clientModelConfigs")
            ?: configRoot.arr("client_model_configs")
            ?: return null
        if (configs.isEmpty()) return null

        val embeddedTier = parseUserAccountTierInfo(obj)
        val effectiveTier = mergeAccountTier(primary = accountTier, fallback = embeddedTier)

        val explicitQuotaObj = configRoot.obj("usageQuota")
            ?: configRoot.obj("quotaSummary")
            ?: obj.obj("usageQuota")
            ?: obj.obj("quotaSummary")
        val explicitQuota = explicitQuotaObj?.let { parseUsageQuota(it, fallbackPlanName = effectiveTier?.planDisplayName) }
        val inlineAgents = (configRoot.arr("agents") ?: obj.arr("agents"))
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?: emptyList()

        // Honor upstream `clientModelSorts` order when present so mobile matches Desktop's exact grouping/order
        val orderedConfigObjects = orderClientModelConfigsBySorts(
            configs = configs,
            sorts = configRoot.arr("clientModelSorts") ?: configRoot.arr("client_model_sorts"),
        )

        val rawEntries = mutableListOf<CascadeModelConfig.RawModelVariantEntry>()
        val seenIds = linkedSetOf<String>()
        val validIds = linkedSetOf<String>()
        var defaultModelId: String? = (nonEmpty(configRoot.str("defaultModel")) ?: nonEmpty(obj.str("defaultModel")))
            ?.takeIf { it != "MODEL_UNSPECIFIED" }

        val enabledGeminiFractions = mutableListOf<Double>()
        val enabledPartnerFractions = mutableListOf<Double>()
        var hasAnyPartnerModel = false
        var earliestResetTime: String? = null

        for (cfg in orderedConfigObjects) {
            if (cfg.bool("isInternal") == true || cfg.bool("is_internal") == true || cfg.bool("hidden") == true) {
                continue
            }
            val label = nonEmpty(cfg.str("label")) ?: nonEmpty(cfg.str("displayName")) ?: continue
            val moa = cfg.obj("modelOrAlias") ?: cfg.obj("model_or_alias")
            val rawModel = nonEmpty(moa?.str("model")) ?: nonEmpty(cfg.str("model"))
            val rawAlias = nonEmpty(moa?.str("alias")) ?: nonEmpty(cfg.str("alias"))
            val isAlias = (rawModel == null || rawModel == "MODEL_UNSPECIFIED") && rawAlias != null
            val modelId = (if (isAlias) rawAlias else rawModel) ?: continue
            if (modelId == "MODEL_UNSPECIFIED" || !seenIds.add(modelId)) continue

            val lowerLabel = label.lowercase()
            val isOrchestrator = (cfg.bool("isOrchestrator") == true) ||
                (cfg.bool("is_orchestrator") == true) ||
                lowerLabel.contains("orchestrator")
            val supportsThinking = (cfg.bool("supportsThoughtCirculation") == true) ||
                (cfg.bool("supportsThinking") == true) ||
                (cfg.bool("supports_thinking") == true) ||
                lowerLabel.contains("thinking") ||
                lowerLabel.contains("neon") ||
                lowerLabel.contains("carbon") ||
                lowerLabel.contains("argon") ||
                lowerLabel.contains("hydrogen") ||
                lowerLabel.contains("pro") ||
                lowerLabel.contains("opus")

            val rawTag = nonEmpty(cfg.str("tagTitle"))
                ?: nonEmpty(cfg.str("tag_title"))
                ?: nonEmpty(cfg.str("badge"))
                ?: nonEmpty(cfg.str("tierBadge"))
                ?: nonEmpty(cfg.str("planBadge"))
            val rawDesc = nonEmpty(cfg.str("description"))
            val cleanDesc = rawDesc?.takeUnless { CascadeModelConfig.isGenericBadgeLabel(it) }
            val badgeTitle = rawTag ?: if (rawDesc != null && cleanDesc == null) rawDesc else null

            val allowedTiers = (cfg.arr("allowedTiers") ?: cfg.arr("allowed_tiers"))
                ?.mapNotNull { nonEmpty((it as? JsonPrimitive)?.contentOrNull) }
                ?: emptyList()
            val tierBlocked = allowedTiers.isNotEmpty() && effectiveTier != null && !effectiveTier.isTierAllowed(allowedTiers)

            val rawStatusStr = (nonEmpty(cfg.str("modelStatus"))
                ?: nonEmpty(cfg.str("accessStatus"))
                ?: nonEmpty(cfg.str("availability")))
                ?.uppercase()
                .orEmpty()
            val statusDisabled = rawStatusStr.contains("DISABLED") ||
                rawStatusStr.contains("LOCKED") ||
                rawStatusStr.contains("UNAVAILABLE") ||
                rawStatusStr.contains("UPGRADE") ||
                rawStatusStr.contains("PAID_ONLY") ||
                rawStatusStr.contains("NOT_INCLUDED") ||
                rawStatusStr.contains("TIER_RESTRICTED")

            val explicitDisabled = (cfg.bool("disabled") == true) ||
                (cfg.bool("isDisabled") == true) ||
                (cfg.bool("is_disabled") == true) ||
                (cfg.bool("locked") == true) ||
                (cfg.bool("isLocked") == true) ||
                (cfg.bool("unavailable") == true) ||
                (cfg.bool("requiresUpgrade") == true) ||
                (cfg.bool("requires_upgrade") == true) ||
                (cfg.bool("requiresPaidPlan") == true) ||
                (cfg.bool("requires_paid_plan") == true) ||
                modelId.endsWith("-disabled", ignoreCase = true) ||
                modelId.endsWith("_disabled", ignoreCase = true)

            val paidTagLocked = CascadeModelConfig.isPaidOrLockedBadgeLabel(badgeTitle)
            val isDisabled = explicitDisabled || tierBlocked || statusDisabled || paidTagLocked

            val rawUpgradeNote = nonEmpty(cfg.str("upgradeNote"))
                ?: nonEmpty(cfg.str("upgrade_note"))
                ?: nonEmpty(cfg.str("tagDescription"))
                ?: nonEmpty(cfg.str("tag_description"))
            val rawDisabledReason = nonEmpty(cfg.str("disabledReason"))
                ?: nonEmpty(cfg.str("disabled_reason"))
                ?: nonEmpty(cfg.str("unavailableReason"))
                ?: nonEmpty(cfg.str("lockReason"))
                ?: rawUpgradeNote

            val paidHintCombined = listOfNotNull(badgeTitle, rawUpgradeNote, rawDisabledReason, rawStatusStr)
                .joinToString(" ")
                .lowercase()
            val requiresPaidPlan = isDisabled && (
                tierBlocked ||
                    (cfg.bool("requiresUpgrade") == true) ||
                    (cfg.bool("requires_upgrade") == true) ||
                    (cfg.bool("requiresPaidPlan") == true) ||
                    (cfg.bool("requires_paid_plan") == true) ||
                    paidHintCombined.contains("paid") ||
                    paidHintCombined.contains("pro") ||
                    paidHintCombined.contains("ultra") ||
                    paidHintCombined.contains("upgrade") ||
                    paidHintCombined.contains("plan") ||
                    paidHintCombined.contains("subscription") ||
                    (effectiveTier?.isStarterOrFreeTier == true)
                )

            val resolvedBadgeTitle: String? = when {
                isDisabled -> badgeTitle?.takeUnless { it.equals("New", ignoreCase = true) }
                    ?: if (requiresPaidPlan) inferPaidTierBadge(allowedTiers, paidHintCombined) else "Unavailable"
                else -> badgeTitle
            }
            val resolvedDisabledReason: String? = if (isDisabled) {
                rawDisabledReason ?: if (requiresPaidPlan) {
                    "Available on paid Google AI Pro and Ultra plans. Not included with your current plan."
                } else {
                    "Unavailable on your current account."
                }
            } else {
                null
            }

            if (!isDisabled) {
                validIds.add(modelId)
            }

            val explicitEfforts = parseExplicitSupportedEfforts(cfg.arr("supportedEfforts"))
            val supportedEfforts = if (isDisabled) {
                emptyList()
            } else {
                parseSupportedEfforts(
                    explicitEfforts = explicitEfforts,
                    isOrchestrator = isOrchestrator,
                    lowerLabel = lowerLabel,
                )
            }
            val effort = inferDefaultEffort(label)
            val baseSubtitle = cleanDesc ?: CascadeModelConfig.descriptiveSubtitle(label)
            val quotaObj = cfg.obj("quotaInfo") ?: cfg.obj("quota_info")
            val remFrac = quotaObj?.dbl("remainingFraction") ?: quotaObj?.dbl("remaining_fraction")
            val resetTime = nonEmpty(quotaObj?.str("resetTime")) ?: nonEmpty(quotaObj?.str("reset_time"))

            val isPartnerModel = lowerLabel.contains("claude") || lowerLabel.contains("gpt") ||
                lowerLabel.contains("openai") || lowerLabel.contains("anthropic")
            if (isPartnerModel) hasAnyPartnerModel = true
            if (!isDisabled && remFrac != null) {
                val clamped = remFrac.coerceIn(0.0, 1.0)
                if (isPartnerModel) enabledPartnerFractions.add(clamped) else enabledGeminiFractions.add(clamped)
                if (resetTime != null && (earliestResetTime == null || resetTime < earliestResetTime)) {
                    earliestResetTime = resetTime
                }
            }

            val quotaSuffix = if (!isDisabled && remFrac != null && remFrac < 0.99) {
                val pct = (remFrac * 100.0).roundToInt().coerceIn(0, 100)
                if (pct == 0) "Quota exhausted" else "$pct% quota left"
            } else {
                null
            }
            val desc = quotaSuffix?.let { "$baseSubtitle · $it" } ?: baseSubtitle
            val hasNonNewTag = resolvedBadgeTitle != null && !resolvedBadgeTitle.equals("New", ignoreCase = true)
            val isNew = !isDisabled && !hasNonNewTag && (
                (cfg.bool("isNew") == true) ||
                    (cfg.bool("is_new") == true) ||
                    resolvedBadgeTitle.equals("New", ignoreCase = true)
                )
            val isRecommended = !isDisabled && (cfg.bool("isRecommended") == true || cfg.bool("is_recommended") == true)
            if (isRecommended && defaultModelId == null) {
                defaultModelId = modelId
            }

            val config = CascadeModelConfig(
                modelId = modelId,
                displayName = label,
                subtitle = desc,
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = supportsThinking,
                isThinkingEnabled = supportsThinking,
                thinkingEffort = effort,
                badgeTag = resolvedBadgeTitle ?: if (isNew) "New" else null,
                agentPersona = "Default",
                isDefault = !isDisabled && (isRecommended || modelId == defaultModelId),
                isOrchestrator = isOrchestrator,
                plannerModelName = nonEmpty(cfg.str("plannerModelName")),
                executorModelName = nonEmpty(cfg.str("executorModelName")),
                supportedEfforts = supportedEfforts,
                isNewBadge = isNew,
                requiresUpgradeNote = rawUpgradeNote ?: if (requiresPaidPlan) "Google AI Pro or Ultra" else null,
                isModelAlias = isAlias,
                isDisabled = isDisabled,
                disabledReason = resolvedDisabledReason,
                requiresPaidPlan = requiresPaidPlan,
            )
            rawEntries.add(
                CascadeModelConfig.RawModelVariantEntry(
                    config = config,
                    explicitSupportedEfforts = explicitEfforts,
                    isRecommended = isRecommended,
                    rawDescription = cleanDesc,
                    quotaSuffix = quotaSuffix,
                ),
            )
        }

        val overrideMoa = (configRoot.obj("defaultOverrideModelConfig")
            ?: configRoot.obj("default_override_model_config")
            ?: obj.obj("defaultOverrideModelConfig"))
            ?.let { it.obj("modelOrAlias") ?: it.obj("model_or_alias") }
        val overrideModel = nonEmpty(overrideMoa?.str("model"))?.takeIf { it != "MODEL_UNSPECIFIED" }
        val overrideAlias = nonEmpty(overrideMoa?.str("alias"))
        val overrideCandidate = overrideModel ?: overrideAlias
        if (overrideCandidate != null && overrideCandidate in validIds) {
            defaultModelId = overrideCandidate
        } else if (defaultModelId != null && defaultModelId !in validIds) {
            defaultModelId = null
        }

        val groupedModels = CascadeModelConfig.groupEffortVariants(
            entries = rawEntries,
            defaultModelId = defaultModelId,
        )
        if (defaultModelId == null) {
            defaultModelId = groupedModels.firstOrNull { !it.isDisabled }?.modelId
        }

        val resolvedQuota = explicitQuota ?: run {
            val detailed = synthesizeUsageQuotaFromClientModelConfigs(configs)
            val base = synthesizeQuotaFromModels(
                geminiFractions = enabledGeminiFractions,
                partnerFractions = enabledPartnerFractions,
                hasAnyPartnerModel = hasAnyPartnerModel,
                earliestResetTime = earliestResetTime,
                accountTier = effectiveTier,
            )
            when {
                base != null && detailed != null -> detailed.copy(
                    planTierLabel = base.planTierLabel.ifBlank { detailed.planTierLabel },
                    refreshCountdownLabel = detailed.refreshCountdownLabel.ifEmpty { base.refreshCountdownLabel },
                    geminiWeeklyResetLabel = detailed.geminiWeeklyResetLabel.ifEmpty { base.geminiWeeklyResetLabel },
                    geminiFiveHourResetLabel = detailed.geminiFiveHourResetLabel.ifEmpty { base.geminiFiveHourResetLabel },
                    partnerWeeklyResetLabel = detailed.partnerWeeklyResetLabel.ifEmpty { base.partnerWeeklyResetLabel },
                    partnerFiveHourResetLabel = detailed.partnerFiveHourResetLabel.ifEmpty { base.partnerFiveHourResetLabel },
                )
                detailed != null -> detailed
                else -> base
            }
        }

        return DecodedModelCatalogSlice(
            models = groupedModels,
            validIds = validIds,
            defaultModelId = defaultModelId,
            quota = resolvedQuota,
            inlineAgents = inlineAgents,
            accountTier = effectiveTier,
        )
    }

    fun parseAvailableModelsResponse(
        wrapper: JsonObject,
        accountTier: UserAccountTierInfo? = null,
    ): DecodedModelCatalogSlice {
        val resp = wrapper.obj("response") ?: wrapper
        val embeddedTier = parseUserAccountTierInfo(resp) ?: parseUserAccountTierInfo(wrapper)
        val effectiveTier = mergeAccountTier(primary = accountTier, fallback = embeddedTier)
        val explicitQuota = resp.obj("usageQuota")?.let { parseUsageQuota(it, fallbackPlanName = effectiveTier?.planDisplayName) }
        val modelsMap = resp.obj("models")
        if (modelsMap == null || modelsMap.isEmpty()) {
            return DecodedModelCatalogSlice(emptyList(), emptySet(), null, explicitQuota, emptyList(), effectiveTier)
        }

        val orderedKeys = mutableListOf<String>()
        val sorts = resp.arr("agentModelSorts") ?: resp.arr("battleModeModelSorts") ?: JsonArray(emptyList())
        for (sortEl in sorts) {
            val sortObj = sortEl as? JsonObject ?: continue
            for (grpEl in sortObj.arr("groups") ?: JsonArray(emptyList())) {
                val grpObj = grpEl as? JsonObject ?: continue
                for (midEl in grpObj.arr("modelIds") ?: JsonArray(emptyList())) {
                    val mid = nonEmpty((midEl as? JsonPrimitive)?.contentOrNull) ?: continue
                    if (mid !in orderedKeys) orderedKeys.add(mid)
                }
            }
        }
        if (orderedKeys.isEmpty()) {
            orderedKeys.addAll(modelsMap.keys.sorted())
        }

        val rawEntries = mutableListOf<CascadeModelConfig.RawModelVariantEntry>()
        val seenIds = linkedSetOf<String>()
        val validIds = linkedSetOf<String>()
        for (key in orderedKeys) {
            val details = modelsMap.obj(key) ?: continue
            if (details.bool("isInternal") == true || details.bool("is_internal") == true || details.bool("hidden") == true) {
                continue
            }
            val displayName = nonEmpty(details.str("displayName")) ?: key
            val protoEnum = nonEmpty(details.str("model"))
            val modelId = if (protoEnum != null && protoEnum != "MODEL_UNSPECIFIED") protoEnum else key
            if (!seenIds.add(modelId)) continue

            val rawTag = nonEmpty(details.str("tagTitle")) ?: nonEmpty(details.str("badge"))
            val rawDesc = nonEmpty(details.str("description"))
            val cleanDesc = rawDesc?.takeUnless { CascadeModelConfig.isGenericBadgeLabel(it) }
            val badgeTitle = rawTag ?: if (rawDesc != null && cleanDesc == null) rawDesc else null
            val allowedTiers = (details.arr("allowedTiers") ?: details.arr("allowed_tiers"))
                ?.mapNotNull { nonEmpty((it as? JsonPrimitive)?.contentOrNull) }
                ?: emptyList()
            val tierBlocked = allowedTiers.isNotEmpty() && effectiveTier != null && !effectiveTier.isTierAllowed(allowedTiers)
            val isDisabled = (details.bool("disabled") == true) ||
                (details.bool("isDisabled") == true) ||
                (details.bool("locked") == true) ||
                (details.bool("unavailable") == true) ||
                (details.bool("requiresUpgrade") == true) ||
                (details.bool("requiresPaidPlan") == true) ||
                modelId.endsWith("-disabled", ignoreCase = true) ||
                tierBlocked ||
                CascadeModelConfig.isPaidOrLockedBadgeLabel(badgeTitle)

            val rawUpgradeNote = nonEmpty(details.str("upgradeNote")) ?: nonEmpty(details.str("tagDescription"))
            val rawDisabledReason = nonEmpty(details.str("disabledReason")) ?: rawUpgradeNote
            val paidHint = listOfNotNull(badgeTitle, rawUpgradeNote, rawDisabledReason).joinToString(" ").lowercase()
            val requiresPaidPlan = isDisabled && (
                tierBlocked ||
                    paidHint.contains("paid") ||
                    paidHint.contains("pro") ||
                    paidHint.contains("ultra") ||
                    paidHint.contains("upgrade") ||
                    (effectiveTier?.isStarterOrFreeTier == true)
                )
            val resolvedBadgeTitle = if (isDisabled) {
                badgeTitle?.takeUnless { it.equals("New", ignoreCase = true) }
                    ?: if (requiresPaidPlan) inferPaidTierBadge(allowedTiers, paidHint) else "Unavailable"
            } else {
                badgeTitle
            }
            if (!isDisabled) {
                validIds.add(modelId)
            }

            val lowerLabel = displayName.lowercase()
            val isOrchestrator = (details.bool("isOrchestrator") == true) || lowerLabel.contains("orchestrator")
            val supportsThinking = (details.bool("supportsThinking") == true) ||
                lowerLabel.contains("thinking") ||
                lowerLabel.contains("neon") ||
                lowerLabel.contains("carbon") ||
                lowerLabel.contains("argon") ||
                lowerLabel.contains("hydrogen") ||
                lowerLabel.contains("opus")
            val explicitEfforts = parseExplicitSupportedEfforts(details.arr("supportedEfforts"))
            val supportedEfforts = if (isDisabled) {
                emptyList()
            } else {
                parseSupportedEfforts(
                    explicitEfforts = explicitEfforts,
                    isOrchestrator = isOrchestrator,
                    lowerLabel = lowerLabel,
                )
            }
            val effort = inferDefaultEffort(displayName)
            val subtitle = cleanDesc ?: CascadeModelConfig.descriptiveSubtitle(displayName)
            val hasNonNewTag = resolvedBadgeTitle != null && !resolvedBadgeTitle.equals("New", ignoreCase = true)
            val isNew = !isDisabled && !hasNonNewTag && (
                (details.bool("isNew") == true) || resolvedBadgeTitle.equals("New", ignoreCase = true)
                )

            val config = CascadeModelConfig(
                modelId = modelId,
                displayName = displayName,
                subtitle = subtitle,
                mode = CascadeExecutionMode.PLANNING,
                supportsThinking = supportsThinking,
                isThinkingEnabled = supportsThinking,
                thinkingEffort = effort,
                badgeTag = resolvedBadgeTitle ?: if (isNew) "New" else null,
                agentPersona = "Default",
                isDefault = !isDisabled && validIds.size == 1,
                isOrchestrator = isOrchestrator,
                supportedEfforts = supportedEfforts,
                isNewBadge = isNew,
                requiresUpgradeNote = rawUpgradeNote ?: if (requiresPaidPlan) "Google AI Pro or Ultra" else null,
                isModelAlias = !modelId.startsWith("MODEL_"),
                isDisabled = isDisabled,
                disabledReason = if (isDisabled) {
                    rawDisabledReason ?: if (requiresPaidPlan) {
                        "Available on paid Google AI Pro and Ultra plans. Not included with your current plan."
                    } else {
                        "Unavailable on your current account."
                    }
                } else {
                    null
                },
                requiresPaidPlan = requiresPaidPlan,
            )
            rawEntries.add(
                CascadeModelConfig.RawModelVariantEntry(
                    config = config,
                    explicitSupportedEfforts = explicitEfforts,
                    isRecommended = !isDisabled && validIds.size == 1,
                    rawDescription = cleanDesc,
                ),
            )
        }
        val groupedModels = CascadeModelConfig.groupEffortVariants(entries = rawEntries, defaultModelId = null)
        return DecodedModelCatalogSlice(
            models = groupedModels,
            validIds = validIds,
            defaultModelId = groupedModels.firstOrNull { !it.isDisabled }?.modelId,
            quota = explicitQuota,
            inlineAgents = emptyList(),
            accountTier = effectiveTier,
        )
    }

    fun parseUsageQuota(
        obj: JsonObject,
        fallbackPlanName: String? = null,
        nowEpochMs: Long = currentTimeMillis(),
    ): ModelUsageQuota {
        val geminiObj = obj.obj("gemini") ?: obj.obj("geminiModels")
        val partnerObj = obj.obj("partner") ?: obj.obj("claudeAndGpt") ?: obj.obj("claudeGpt")
        val geminiWeekly = (
            obj.dbl("geminiWeeklyRemaining")
                ?: geminiObj?.obj("weekly")?.dbl("remainingFraction")
                ?: 0.85
            ).coerceIn(0.0, 1.0)
        val geminiFiveHour = (
            obj.dbl("geminiFiveHourRemaining")
                ?: geminiObj?.obj("fiveHour")?.dbl("remainingFraction")
                ?: 0.92
            ).coerceIn(0.0, 1.0)
        val partnerWeekly = (
            obj.dbl("partnerWeeklyRemaining")
                ?: obj.dbl("claudeWeeklyRemaining")
                ?: partnerObj?.obj("weekly")?.dbl("remainingFraction")
                ?: 0.70
            ).coerceIn(0.0, 1.0)
        val partnerFiveHour = (
            obj.dbl("partnerFiveHourRemaining")
                ?: obj.dbl("claudeFiveHourRemaining")
                ?: partnerObj?.obj("fiveHour")?.dbl("remainingFraction")
                ?: 0.80
            ).coerceIn(0.0, 1.0)
        val overages = obj.bool("aiCreditOveragesEnabled") ?: obj.bool("hasExtraCredits") ?: false
        val planName = nonEmpty(obj.str("planDisplayName"))
            ?: nonEmpty(obj.str("planTier"))
            ?: fallbackPlanName
            ?: "Google AI Ultra"
        val usedPct = ((1.0 - geminiWeekly) * 100.0).coerceIn(0.0, 100.0)
        val refreshLabel = nonEmpty(obj.str("refreshCountdownLabel")) ?: ""
        val geminiWeeklyReset = parseResetLabelField(
            directLabel = nonEmpty(obj.str("geminiWeeklyResetLabel"))
                ?: nonEmpty(obj.str("geminiWeeklyResetIn"))
                ?: nonEmpty(geminiObj?.obj("weekly")?.str("resetLabel")),
            timestampValue = obj["geminiWeeklyResetTime"]
                ?: obj["geminiWeeklyResetAt"]
                ?: geminiObj?.obj("weekly")?.get("resetTime"),
            nowEpochMs = nowEpochMs,
        )
        val geminiFiveHourReset = parseResetLabelField(
            directLabel = nonEmpty(obj.str("geminiFiveHourResetLabel"))
                ?: nonEmpty(obj.str("geminiFiveHourResetIn"))
                ?: nonEmpty(geminiObj?.obj("fiveHour")?.str("resetLabel")),
            timestampValue = obj["geminiFiveHourResetTime"]
                ?: obj["geminiFiveHourResetAt"]
                ?: geminiObj?.obj("fiveHour")?.get("resetTime"),
            nowEpochMs = nowEpochMs,
        ).ifEmpty { refreshLabel }
        val partnerWeeklyReset = parseResetLabelField(
            directLabel = nonEmpty(obj.str("partnerWeeklyResetLabel"))
                ?: nonEmpty(obj.str("partnerWeeklyResetIn"))
                ?: nonEmpty(obj.str("claudeWeeklyResetLabel"))
                ?: nonEmpty(partnerObj?.obj("weekly")?.str("resetLabel")),
            timestampValue = obj["partnerWeeklyResetTime"]
                ?: obj["partnerWeeklyResetAt"]
                ?: obj["claudeWeeklyResetTime"]
                ?: partnerObj?.obj("weekly")?.get("resetTime"),
            nowEpochMs = nowEpochMs,
        )
        val partnerFiveHourReset = parseResetLabelField(
            directLabel = nonEmpty(obj.str("partnerFiveHourResetLabel"))
                ?: nonEmpty(obj.str("partnerFiveHourResetIn"))
                ?: nonEmpty(obj.str("claudeFiveHourResetLabel"))
                ?: nonEmpty(partnerObj?.obj("fiveHour")?.str("resetLabel")),
            timestampValue = obj["partnerFiveHourResetTime"]
                ?: obj["partnerFiveHourResetAt"]
                ?: obj["claudeFiveHourResetTime"]
                ?: partnerObj?.obj("fiveHour")?.get("resetTime"),
            nowEpochMs = nowEpochMs,
        )
        return ModelUsageQuota(
            planTierLabel = planName,
            usedPercent = usedPct,
            refreshCountdownLabel = refreshLabel,
            creditsRemaining = obj.int("creditsRemaining"),
            isQuotaWarning = geminiWeekly < 0.15 || geminiFiveHour < 0.15,
            updatedAtEpochMs = nowEpochMs,
            geminiWeeklyRemaining = geminiWeekly,
            geminiFiveHourRemaining = geminiFiveHour,
            partnerWeeklyRemaining = partnerWeekly,
            partnerFiveHourRemaining = partnerFiveHour,
            aiCreditOveragesEnabled = overages,
            geminiWeeklyResetLabel = geminiWeeklyReset,
            geminiFiveHourResetLabel = geminiFiveHourReset,
            partnerWeeklyResetLabel = partnerWeeklyReset,
            partnerFiveHourResetLabel = partnerFiveHourReset,
        )
    }

    /**
     * Parses upstream `exa.language_server_pb.LanguageServerService/RetrieveUserQuotaSummary`
     * (`google.internal.cloud.code.v1internal.RetrieveUserQuotaSummaryResponse`), extracting
     * authoritative dual-pool (`Gemini Models` / `Claude and GPT models`) weekly and 5h quotas
     * and reset countdowns.
     */
    fun parseRetrieveUserQuotaSummaryResponse(
        resp: JsonObject,
        fallbackPlanName: String? = null,
        nowEpochMs: Long = currentTimeMillis(),
    ): ModelUsageQuota? {
        val root = resp.obj("response") ?: resp.obj("quotaSummary") ?: resp.obj("quota_summary") ?: resp
        var geminiWeekly: Double? = null
        var geminiFiveHour: Double? = null
        var partnerWeekly: Double? = null
        var partnerFiveHour: Double? = null
        var geminiWeeklyReset = ""
        var geminiFiveHourReset = ""
        var partnerWeeklyReset = ""
        var partnerFiveHourReset = ""
        var foundAny = false

        fun isPartnerToken(text: String): Boolean {
            val l = text.lowercase()
            return l.contains("claude") ||
                l.contains("gpt") ||
                l.contains("openai") ||
                l.contains("anthropic") ||
                l.contains("partner") ||
                l.contains("opus") ||
                l.contains("sonnet")
        }

        fun isGeminiToken(text: String): Boolean {
            val l = text.lowercase()
            return l.contains("gemini") ||
                l.contains("neon") ||
                l.contains("carbon") ||
                l.contains("argon") ||
                l.contains("hydrogen") ||
                l.contains("google")
        }

        fun isWeeklyBucket(window: String, displayName: String, bucketId: String): Boolean {
            val w = window.trim().lowercase()
            if (w == "weekly" || w == "7d" || w == "1w") return true
            val combined = "$displayName $bucketId".lowercase()
            return combined.contains("weekly") || combined.contains("7d") || combined.contains("week")
        }

        fun isFiveHourOrShortBucket(window: String, displayName: String, bucketId: String): Boolean {
            val w = window.trim().lowercase()
            if (w == "5h" || w == "daily") return true
            if (w.length >= 2) {
                val amount = w.dropLast(1)
                val unit = w.last()
                if (amount.all { it.isDigit() } && (unit == 's' || unit == 'm' || unit == 'h' || unit == 'd')) {
                    return w != "7d"
                }
            }
            val combined = "$displayName $bucketId".lowercase()
            return combined.contains("5h") || combined.contains("hour") || combined.contains("daily")
        }

        fun ingestBucket(bucket: JsonObject, groupDisplayName: String) {
            if (bucket.bool("disabled") == true) return
            val bucketId = nonEmpty(bucket.str("bucketId")) ?: nonEmpty(bucket.str("bucket_id")) ?: ""
            val displayName = nonEmpty(bucket.str("displayName")) ?: nonEmpty(bucket.str("display_name")) ?: ""
            val window = nonEmpty(bucket.str("window")) ?: ""

            val isPartner = when {
                groupDisplayName.isNotEmpty() && isPartnerToken(groupDisplayName) -> true
                groupDisplayName.isNotEmpty() && isGeminiToken(groupDisplayName) -> false
                isPartnerToken(displayName) || isPartnerToken(bucketId) -> true
                else -> false
            }
            val isGemini = !isPartner && (
                isGeminiToken(groupDisplayName) ||
                    isGeminiToken(displayName) ||
                    isGeminiToken(bucketId) ||
                    groupDisplayName.isEmpty()
                )
            if (!isGemini && !isPartner) return

            val remainingObj = bucket.obj("remaining")
            val remFrac = bucket.dbl("remainingFraction")
                ?: bucket.dbl("remaining_fraction")
                ?: remainingObj?.dbl("remainingFraction")
                ?: remainingObj?.dbl("remaining_fraction")
                ?: remainingObj?.dbl("value")

            val resetLabel = parseResetLabelField(
                directLabel = nonEmpty(bucket.str("resetLabel")) ?: nonEmpty(bucket.str("reset_label")),
                timestampValue = bucket["resetTime"] ?: bucket["reset_time"] ?: bucket["resetTimeMs"] ?: bucket["reset_time_ms"],
                nowEpochMs = nowEpochMs,
            )
            if (remFrac == null && resetLabel.isEmpty()) return
            val clamped = remFrac?.coerceIn(0.0, 1.0)
            foundAny = true

            val weekly = isWeeklyBucket(window, displayName, bucketId)
            val fiveHour = !weekly && isFiveHourOrShortBucket(window, displayName, bucketId)
            if (isGemini) {
                if (weekly) {
                    if (clamped != null) geminiWeekly = geminiWeekly?.let { minOf(it, clamped) } ?: clamped
                    if (geminiWeeklyReset.isEmpty() && resetLabel.isNotEmpty()) geminiWeeklyReset = resetLabel
                } else if (fiveHour || geminiFiveHour == null) {
                    if (clamped != null) geminiFiveHour = geminiFiveHour?.let { minOf(it, clamped) } ?: clamped
                    if (geminiFiveHourReset.isEmpty() && resetLabel.isNotEmpty()) geminiFiveHourReset = resetLabel
                }
            } else {
                if (weekly) {
                    if (clamped != null) partnerWeekly = partnerWeekly?.let { minOf(it, clamped) } ?: clamped
                    if (partnerWeeklyReset.isEmpty() && resetLabel.isNotEmpty()) partnerWeeklyReset = resetLabel
                } else if (fiveHour || partnerFiveHour == null) {
                    if (clamped != null) partnerFiveHour = partnerFiveHour?.let { minOf(it, clamped) } ?: clamped
                    if (partnerFiveHourReset.isEmpty() && resetLabel.isNotEmpty()) partnerFiveHourReset = resetLabel
                }
            }
        }

        val groups = root.arr("groups")
        if (groups != null) {
            for (grpEl in groups) {
                val grpObj = grpEl as? JsonObject ?: continue
                val grpName = nonEmpty(grpObj.str("displayName")) ?: nonEmpty(grpObj.str("display_name")) ?: ""
                for (bucketEl in grpObj.arr("buckets") ?: JsonArray(emptyList())) {
                    val bucketObj = bucketEl as? JsonObject ?: continue
                    ingestBucket(bucketObj, grpName)
                }
            }
        }
        val topBuckets = root.arr("buckets")
        if (topBuckets != null) {
            for (bucketEl in topBuckets) {
                val bucketObj = bucketEl as? JsonObject ?: continue
                ingestBucket(bucketObj, "")
            }
        }
        if (!foundAny) return null

        val gw = (geminiWeekly ?: geminiFiveHour ?: 1.0).coerceIn(0.0, 1.0)
        val g5 = (geminiFiveHour ?: geminiWeekly ?: 1.0).coerceIn(0.0, 1.0)
        val pw = (partnerWeekly ?: partnerFiveHour ?: 1.0).coerceIn(0.0, 1.0)
        val p5 = (partnerFiveHour ?: partnerWeekly ?: 1.0).coerceIn(0.0, 1.0)
        val planName = nonEmpty(fallbackPlanName) ?: "Google AI"
        return ModelUsageQuota(
            planTierLabel = planName,
            usedPercent = ((1.0 - gw) * 100.0).coerceIn(0.0, 100.0),
            refreshCountdownLabel = geminiFiveHourReset.ifEmpty { geminiWeeklyReset },
            creditsRemaining = null,
            isQuotaWarning = gw < 0.15 || g5 < 0.15 || pw < 0.15 || p5 < 0.15,
            updatedAtEpochMs = nowEpochMs,
            geminiWeeklyRemaining = gw,
            geminiFiveHourRemaining = g5,
            partnerWeeklyRemaining = pw,
            partnerFiveHourRemaining = p5,
            aiCreditOveragesEnabled = false,
            geminiWeeklyResetLabel = geminiWeeklyReset,
            geminiFiveHourResetLabel = geminiFiveHourReset,
            partnerWeeklyResetLabel = partnerWeeklyReset,
            partnerFiveHourResetLabel = partnerFiveHourReset,
        )
    }

    internal fun synthesizeUsageQuotaFromClientModelConfigs(
        configs: JsonArray,
        nowEpochMs: Long = currentTimeMillis(),
    ): ModelUsageQuota? {
        var geminiWeekly: Double? = null
        var geminiFiveHour: Double? = null
        var partnerWeekly: Double? = null
        var partnerFiveHour: Double? = null
        var geminiWeeklyReset = ""
        var geminiFiveHourReset = ""
        var partnerWeeklyReset = ""
        var partnerFiveHourReset = ""
        var foundAny = false

        for (el in configs) {
            val cfg = el as? JsonObject ?: continue
            val label = nonEmpty(cfg.str("label"))?.lowercase().orEmpty()
            val modelId = nonEmpty(cfg.obj("modelOrAlias")?.str("model"))?.lowercase().orEmpty()
            val isPartner = label.contains("claude") ||
                label.contains("opus") ||
                label.contains("sonnet") ||
                label.contains("gpt") ||
                label.contains("openai") ||
                modelId.contains("claude") ||
                modelId.contains("gpt")
            val isGemini = !isPartner && (
                label.contains("gemini") ||
                    label.contains("neon") ||
                    label.contains("carbon") ||
                    label.contains("argon") ||
                    label.contains("hydrogen") ||
                    modelId.contains("gemini")
                )
            if (!isGemini && !isPartner) continue

            val quotaInfo = cfg.obj("quotaInfo")
            val weeklyObj = cfg.obj("weeklyQuotaInfo") ?: quotaInfo?.obj("weekly")
            val fiveHourObj = cfg.obj("fiveHourQuotaInfo") ?: quotaInfo?.obj("fiveHour")

            val weeklyFrac = weeklyObj?.dbl("remainingFraction")
            val fiveHourFrac = fiveHourObj?.dbl("remainingFraction")
            val genericFrac = quotaInfo?.dbl("remainingFraction")

            val weeklyReset = parseResetLabelField(
                directLabel = nonEmpty(weeklyObj?.str("resetLabel")),
                timestampValue = weeklyObj?.get("resetTime"),
                nowEpochMs = nowEpochMs,
            )
            val fiveHourReset = parseResetLabelField(
                directLabel = nonEmpty(fiveHourObj?.str("resetLabel")),
                timestampValue = fiveHourObj?.get("resetTime"),
                nowEpochMs = nowEpochMs,
            )
            val genericReset = parseResetLabelField(
                directLabel = nonEmpty(quotaInfo?.str("resetLabel")),
                timestampValue = quotaInfo?.get("resetTime"),
                nowEpochMs = nowEpochMs,
            )

            if (weeklyFrac == null && fiveHourFrac == null && genericFrac == null &&
                weeklyReset.isEmpty() && fiveHourReset.isEmpty() && genericReset.isEmpty()
            ) {
                continue
            }
            foundAny = true

            if (isGemini) {
                if (weeklyFrac != null) {
                    geminiWeekly = geminiWeekly?.let { minOf(it, weeklyFrac) } ?: weeklyFrac
                }
                val effFiveHour = fiveHourFrac ?: genericFrac
                if (effFiveHour != null) {
                    geminiFiveHour = geminiFiveHour?.let { minOf(it, effFiveHour) } ?: effFiveHour
                }
                if (geminiWeeklyReset.isEmpty() && weeklyReset.isNotEmpty()) geminiWeeklyReset = weeklyReset
                val effFiveHourReset = fiveHourReset.ifEmpty { genericReset }
                if (geminiFiveHourReset.isEmpty() && effFiveHourReset.isNotEmpty()) {
                    geminiFiveHourReset = effFiveHourReset
                }
            } else {
                if (weeklyFrac != null) {
                    partnerWeekly = partnerWeekly?.let { minOf(it, weeklyFrac) } ?: weeklyFrac
                }
                val effFiveHour = fiveHourFrac ?: genericFrac
                if (effFiveHour != null) {
                    partnerFiveHour = partnerFiveHour?.let { minOf(it, effFiveHour) } ?: effFiveHour
                }
                if (partnerWeeklyReset.isEmpty() && weeklyReset.isNotEmpty()) partnerWeeklyReset = weeklyReset
                val effFiveHourReset = fiveHourReset.ifEmpty { genericReset }
                if (partnerFiveHourReset.isEmpty() && effFiveHourReset.isNotEmpty()) {
                    partnerFiveHourReset = effFiveHourReset
                }
            }
        }

        if (!foundAny) return null
        val gw = (geminiWeekly ?: geminiFiveHour ?: 1.0).coerceIn(0.0, 1.0)
        val g5 = (geminiFiveHour ?: geminiWeekly ?: 1.0).coerceIn(0.0, 1.0)
        val pw = (partnerWeekly ?: partnerFiveHour ?: 1.0).coerceIn(0.0, 1.0)
        val p5 = (partnerFiveHour ?: partnerWeekly ?: 1.0).coerceIn(0.0, 1.0)
        return ModelUsageQuota(
            planTierLabel = "Google AI",
            usedPercent = ((1.0 - gw) * 100.0).coerceIn(0.0, 100.0),
            refreshCountdownLabel = geminiFiveHourReset,
            isQuotaWarning = gw < 0.15 || g5 < 0.15,
            updatedAtEpochMs = nowEpochMs,
            geminiWeeklyRemaining = gw,
            geminiFiveHourRemaining = g5,
            partnerWeeklyRemaining = pw,
            partnerFiveHourRemaining = p5,
            geminiWeeklyResetLabel = geminiWeeklyReset,
            geminiFiveHourResetLabel = geminiFiveHourReset,
            partnerWeeklyResetLabel = partnerWeeklyReset,
            partnerFiveHourResetLabel = partnerFiveHourReset,
        )
    }

    private fun parseResetLabelField(
        directLabel: String?,
        timestampValue: JsonElement?,
        nowEpochMs: Long,
    ): String {
        if (!directLabel.isNullOrBlank()) return directLabel.trim()
        when (timestampValue) {
            is JsonPrimitive -> {
                val raw = nonEmpty(timestampValue.contentOrNull) ?: return ""
                ModelUsageQuota.formatResetCountdownFromIso(raw, nowEpochMs)?.let { return it }
                return raw
            }
            is JsonObject -> {
                val sec = timestampValue.str("seconds")?.toLongOrNull()
                    ?: (timestampValue["seconds"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                if (sec != null && sec > 0L) {
                    return ModelUsageQuota.formatResetCountdownMillis(sec * 1000L, nowEpochMs)
                }
            }
            else -> Unit
        }
        return ""
    }

    private fun mergeAccountTier(
        primary: UserAccountTierInfo?,
        fallback: UserAccountTierInfo?,
    ): UserAccountTierInfo? {
        if (primary == null) return fallback
        if (fallback == null) return primary
        return UserAccountTierInfo(
            tierId = primary.tierId ?: fallback.tierId,
            teamsTier = primary.teamsTier ?: fallback.teamsTier,
            planDisplayName = primary.planDisplayName ?: fallback.planDisplayName,
            isStarterOrFreeTier = primary.isStarterOrFreeTier || (primary.tierId == null && primary.teamsTier == null && fallback.isStarterOrFreeTier),
            upgradeSubscriptionUri = primary.upgradeSubscriptionUri ?: fallback.upgradeSubscriptionUri,
        )
    }

    private fun inferPaidTierBadge(allowedTiers: List<String>, hintLower: String): String {
        val allowsPro = allowedTiers.any { t ->
            val l = t.trim().lowercase()
            l == "teams_tier_pro" || l == "g1-pro-tier" || (l.contains("pro") && !l.contains("ultra") && !l.contains("ultimate"))
        }
        val mentionsUltra = allowedTiers.any { t ->
            val l = t.trim().lowercase()
            l.contains("ultra") || l.contains("ultimate")
        } || hintLower.contains("ultra")
        val onlyUltra = mentionsUltra && !allowsPro && !hintLower.contains("pro")
        return if (onlyUltra) "Paid Ultra" else "Paid Pro"
    }

    private fun orderClientModelConfigsBySorts(
        configs: JsonArray,
        sorts: JsonArray?,
    ): List<JsonObject> {
        val objects = configs.mapNotNull { it as? JsonObject }
        if (sorts == null || sorts.isEmpty()) return objects
        val sortRankByLabel = linkedMapOf<String, Int>()
        var rank = 0
        for (sortEl in sorts) {
            val sortObj = sortEl as? JsonObject ?: continue
            for (grpEl in sortObj.arr("groups") ?: JsonArray(emptyList())) {
                val grpObj = grpEl as? JsonObject ?: continue
                val labels = grpObj.arr("modelLabels") ?: grpObj.arr("model_labels") ?: JsonArray(emptyList())
                for (lblEl in labels) {
                    val lbl = nonEmpty((lblEl as? JsonPrimitive)?.contentOrNull)?.lowercase() ?: continue
                    if (lbl !in sortRankByLabel) {
                        sortRankByLabel[lbl] = rank++
                    }
                }
            }
        }
        if (sortRankByLabel.isEmpty()) return objects
        return objects.withIndex()
            .sortedWith(
                compareBy<IndexedValue<JsonObject>> { indexed ->
                    val lbl = (nonEmpty(indexed.value.str("label")) ?: nonEmpty(indexed.value.str("displayName")))
                        ?.lowercase()
                        .orEmpty()
                    sortRankByLabel[lbl] ?: Int.MAX_VALUE
                }.thenBy { it.index },
            )
            .map { it.value }
    }

    private fun synthesizeQuotaFromModels(
        geminiFractions: List<Double>,
        partnerFractions: List<Double>,
        hasAnyPartnerModel: Boolean,
        earliestResetTime: String?,
        accountTier: UserAccountTierInfo?,
    ): ModelUsageQuota? {
        if (geminiFractions.isEmpty() && partnerFractions.isEmpty() && accountTier?.planDisplayName == null) {
            return null
        }
        val geminiRemaining = geminiFractions.minOrNull()?.coerceIn(0.0, 1.0) ?: 1.0
        val partnerRemaining = when {
            partnerFractions.isNotEmpty() -> partnerFractions.minOrNull()!!.coerceIn(0.0, 1.0)
            hasAnyPartnerModel -> 0.0
            else -> geminiRemaining
        }
        val planName = accountTier?.planDisplayName
            ?: if (accountTier?.isStarterOrFreeTier == true) "Antigravity Starter" else "Google AI Pro"
        val resetLabel = earliestResetTime?.let { formatShortResetTimestamp(it) }.orEmpty()
        return ModelUsageQuota(
            planTierLabel = planName,
            usedPercent = ((1.0 - geminiRemaining) * 100.0).coerceIn(0.0, 100.0),
            refreshCountdownLabel = resetLabel,
            creditsRemaining = null,
            isQuotaWarning = geminiRemaining < 0.15,
            updatedAtEpochMs = currentTimeMillis(),
            geminiWeeklyRemaining = geminiRemaining,
            geminiFiveHourRemaining = geminiRemaining,
            partnerWeeklyRemaining = partnerRemaining,
            partnerFiveHourRemaining = partnerRemaining,
            aiCreditOveragesEnabled = false,
        )
    }

    private fun formatShortResetTimestamp(iso: String): String {
        val tIdx = iso.indexOf('T')
        if (tIdx < 0 || tIdx + 5 >= iso.length) return ""
        val hhmm = iso.substring(tIdx + 1, minOf(iso.length, tIdx + 6))
        return if (hhmm.length == 5 && hhmm[2] == ':') "resets $hhmm UTC" else ""
    }

    fun parseCustomAgentNames(obj: JsonObject): List<String> {
        val rawAgents = obj.arr("customAgentConfigs")
            ?: obj.arr("agents")
            ?: obj.arr("configs")
            ?: return emptyList()
        val names = mutableListOf<String>()
        for (item in rawAgents) {
            val name = when (item) {
                is JsonPrimitive -> nonEmpty(item.contentOrNull)
                is JsonObject -> nonEmpty(item.str("name"))
                    ?: nonEmpty(item.str("displayName"))
                    ?: nonEmpty(item.obj("agent")?.str("name"))
                    ?: nonEmpty(item.obj("agent")?.str("displayName"))
                    ?: nonEmpty(item.str("id"))
                else -> null
            }
            if (name != null && name !in names) {
                names.add(name)
            }
        }
        return names
    }

    private fun parseExplicitSupportedEfforts(rawEfforts: JsonArray?): List<ThinkingEffortLevel>? {
        if (rawEfforts == null || rawEfforts.isEmpty()) return null
        val mapped = rawEfforts.mapNotNull { el ->
            val raw = (el as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            CascadeModelConfig.parseEffortToken(raw)
        }.toSet()
        if (mapped.isEmpty()) return null
        return listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH,
            ThinkingEffortLevel.EXTRA,
        ).filter { it in mapped }
    }

    private fun parseSupportedEfforts(
        explicitEfforts: List<ThinkingEffortLevel>?,
        isOrchestrator: Boolean,
        lowerLabel: String,
    ): List<ThinkingEffortLevel> {
        if (isOrchestrator) return emptyList()
        if (!explicitEfforts.isNullOrEmpty()) return explicitEfforts
        return if (lowerLabel.contains("neon") || lowerLabel.contains("hydrogen")) {
            listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
                ThinkingEffortLevel.EXTRA,
            )
        } else {
            listOf(ThinkingEffortLevel.LOW, ThinkingEffortLevel.MEDIUM, ThinkingEffortLevel.HIGH)
        }
    }

    private fun inferDefaultEffort(label: String): ThinkingEffortLevel {
        CascadeModelConfig.stripEffortSuffix(label)?.let { return it.effort }
        val lowerLabel = label.lowercase()
        return when {
            lowerLabel.contains("(xhigh)") || lowerLabel.contains("(x-high)") ||
                lowerLabel.contains("(extra") || lowerLabel.contains("(max)") ->
                ThinkingEffortLevel.EXTRA
            lowerLabel.contains("(low)") || lowerLabel.contains("(minimal)") -> ThinkingEffortLevel.LOW
            lowerLabel.contains("(medium)") || lowerLabel.contains("(med)") || lowerLabel.contains("flash") ->
                ThinkingEffortLevel.MEDIUM
            else -> ThinkingEffortLevel.HIGH
        }
    }

    // MARK: - Artifacts & Plan Review

    fun parseArtifactSnapshots(res: JsonObject, nowEpochMs: Long = currentTimeMillis()): List<ArtifactSnapshot> {
        val arr = res.arr("artifacts")
            ?: res.arr("artifactSnapshots")
            ?: res.arr("snapshots")
            ?: return emptyList()

        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val path = nonEmpty(obj.str("artifactAbsoluteUri"))
                ?: nonEmpty(obj.str("artifactPath"))
                ?: nonEmpty(obj.str("path"))
                ?: nonEmpty(obj.str("fileUri"))
                ?: nonEmpty(obj.str("uri"))
                ?: nonEmpty(obj.str("artifactName"))
                ?: return@mapNotNull null

            val metadata = obj["artifactMetadata"] as? JsonObject
            val urlPayload = obj["urlArtifactPayload"] as? JsonObject
            val rawKindStr = nonEmpty(obj.str("kind"))
            val (kind, rawKindName) = if (rawKindStr == null && urlPayload != null) {
                ArtifactKind.URL_BOOKMARK to null
            } else {
                resolveArtifactKind(rawKindStr, path)
            }
            val content = obj.str("content")
                ?: obj.str("textContent")
                ?: obj.str("body")
                ?: urlPayload?.str("url")
                ?: ""
            val title = nonEmpty(obj.str("title"))
                ?: nonEmpty(urlPayload?.str("title"))
                ?: nonEmpty(obj.str("artifactName"))
                ?: pathBaseName(path)
            val summary = nonEmpty(obj.str("summary"))
                ?: nonEmpty(metadata?.str("summary"))
                ?: ""
            val requestFeedback = obj.bool("requestFeedback")
                ?: metadata?.bool("requestFeedback")
                ?: false
            val rawUserFacing = obj.bool("userFacing")
                ?: metadata?.bool("userFacing")
                ?: true
            val userFacing = rawUserFacing && !ArtifactSnapshot.isInternalOrUploadedPath(path)
            val version = obj.int("version")
                ?: metadata?.int("version")
                ?: 1

            ArtifactSnapshot(
                artifactPath = path,
                title = title,
                summary = summary,
                kind = kind,
                content = content,
                requestFeedback = requestFeedback,
                userFacing = userFacing,
                version = version,
                updatedAtEpochMs = nowEpochMs,
                rawKindName = rawKindName,
            )
        }
    }

    private fun resolveArtifactKind(rawKindStr: String?, path: String): Pair<ArtifactKind, String?> {
        if (rawKindStr != null) {
            val parsed = decodeResilientEnumOrDefault(
                raw = rawKindStr,
                values = ArtifactKind.entries,
                fallback = ArtifactKind.UNKNOWN,
            )
            return parsed to (if (parsed == ArtifactKind.UNKNOWN) rawKindStr else null)
        }
        return ArtifactSnapshot.inferKindFromPath(path)
    }

    fun parseReadArtifactFileResponse(
        uri: String,
        normalizedTarget: String,
        res: JsonObject,
    ): ResolvedEmbedResource? {
        if (res.bool("ok") == false) return null
        val rawContent = nonEmpty(res.str("content")) ?: return null
        val mime = nonEmpty(res.str("mimeType")) ?: ResolvedEmbedResource.inferredMimeType(uri)
        val encoding = (res.str("encoding") ?: "utf-8").lowercase()
        return if (encoding == "base64") {
            val bytes = CloudRelayJspbCodec.decodeBase64Flexible(rawContent) ?: return null
            val text = if (mime.lowercase().startsWith("text/") || mime.lowercase().contains("svg")) {
                ResolvedEmbedResource.decodePreviewTextOrNull(bytes)
            } else {
                null
            }
            ResolvedEmbedResource(
                uri = uri,
                normalizedPath = normalizedTarget,
                mimeType = mime,
                textContent = text,
                binaryData = bytes,
                source = EmbedResourceSource.REMOTE_HOST,
            )
        } else {
            ResolvedEmbedResource(
                uri = uri,
                normalizedPath = normalizedTarget,
                mimeType = mime,
                textContent = rawContent,
                binaryData = rawContent.encodeToByteArray(),
                source = EmbedResourceSource.REMOTE_HOST,
            )
        }
    }

    fun encodePlanReviewCommentsBody(cascadeId: String, comments: List<PlanInlineComment>): JsonObject =
        buildJsonObject {
            put("cascadeId", cascadeId)
            put(
                "comments",
                buildJsonArray {
                    for (c in comments) {
                        add(
                            buildJsonObject {
                                put("id", c.id)
                                put("targetFilePath", c.targetFilePath)
                                put("quotedSpan", c.quotedSpan)
                                put("body", c.body)
                            }
                        )
                    }
                },
            )
        }

    // MARK: - Turn Diff Review & Git VCS

    fun parseFilePatchDiffs(
        response: JsonObject,
        defaultTurn: Int = 1,
        defaultScope: DiffCompareMode = DiffCompareMode.TURN,
    ): List<FilePatchDiff> {
        // 1. Upstream `GetTurnDiffResponse`: `fileDiffs` map (`{ "<uri>": FileDiffData }`)
        val fileDiffsMap = response.obj("fileDiffs")
        if (fileDiffsMap != null) {
            return fileDiffsMap.entries.mapNotNull { (uriKey, rawValue) ->
                val obj = rawValue as? JsonObject ?: return@mapNotNull null
                if (obj.bool("isArtifactFile") == true) return@mapNotNull null
                val path = nonEmpty(uriKey) ?: return@mapNotNull null
                buildFilePatchDiffFromContents(
                    path = path,
                    originalContents = obj.str("originalContents") ?: obj.str("originalContent") ?: "",
                    modifiedContents = obj.str("modifiedContents") ?: obj.str("modifiedContent") ?: "",
                    explicitAdditions = obj.int("additions"),
                    explicitDeletions = obj.int("deletions"),
                    defaultTurn = defaultTurn,
                    defaultScope = defaultScope,
                )
            }
        }

        // 2. Upstream `GetTrajectoryFileDiffsResponse` (`diffs[]` with `uri` + `originalContent`/`modifiedContent`)
        //    and Companion Bridge / legacy format (`files[]` or `diffs[]` with `filePath`/`path` + `lines`/`hunks`/`patch`)
        val rawFiles = response.arr("files") ?: response.arr("diffs") ?: return emptyList()
        return rawFiles.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            if (obj.bool("isArtifactFile") == true ||
                obj.bool("isKnowledgeFile") == true ||
                obj.bool("isNoop") == true
            ) {
                return@mapNotNull null
            }
            val path = nonEmpty(obj.str("filePath"))
                ?: nonEmpty(obj.str("path"))
                ?: nonEmpty(obj.str("uri"))
                ?: return@mapNotNull null
            val turn = obj.int("turnNumber") ?: defaultTurn
            val hasRawContents = obj.containsKey("originalContent") ||
                obj.containsKey("modifiedContent") ||
                obj.containsKey("originalContents") ||
                obj.containsKey("modifiedContents")
            val rawLines = obj.arr("lines")
            val rawHunks = obj.arr("hunks")
            val rawPatch = obj.str("patch") ?: obj.str("unifiedDiff")

            if (rawLines == null && rawHunks == null && rawPatch == null && hasRawContents) {
                val orig = obj.str("originalContent") ?: obj.str("originalContents") ?: ""
                val mod = obj.str("modifiedContent") ?: obj.str("modifiedContents") ?: ""
                return@mapNotNull buildFilePatchDiffFromContents(
                    path = path,
                    originalContents = orig,
                    modifiedContents = mod,
                    explicitAdditions = obj.int("additions"),
                    explicitDeletions = obj.int("deletions"),
                    defaultTurn = turn,
                    defaultScope = defaultScope,
                )
            }

            val rawStatus = (obj.str("statusLetter") ?: obj.str("status") ?: "M").trim().uppercase()
            val statusLetter = GitFileStatusLetter.entries.firstOrNull {
                it.code == rawStatus || it.name.equals(rawStatus, ignoreCase = true)
            } ?: GitFileStatusLetter.MODIFIED
            val isStaged = obj.bool("isStaged") ?: false
            val isReviewed = obj.bool("isReviewed") ?: false
            val rawScope = obj.str("compareScope")
            val scope = if (!rawScope.isNullOrBlank()) {
                decodeResilientEnumOrDefault(
                    raw = rawScope,
                    values = DiffCompareMode.entries,
                    fallback = defaultScope,
                    extraMatcher = { r ->
                        when (r.trim().lowercase()) {
                            "per turn", "this turn", "turn" -> DiffCompareMode.TURN
                            "uncommitted", "working tree" -> DiffCompareMode.WORKING_TREE
                            "staged", "agent edits" -> DiffCompareMode.STAGED
                            "branch", "vs base branch" -> DiffCompareMode.BRANCH_BASE
                            else -> null
                        }
                    },
                )
            } else {
                defaultScope
            }
            val hunkHeader = obj.str("hunkHeader") ?: "@@ -1,1 +1,1 @@"

            val parsedLines = mutableListOf<DiffLine>()

            when {
                rawLines != null -> {
                    rawLines.forEachIndexed { idx, lineVal ->
                        val lObj = lineVal as? JsonObject ?: return@forEachIndexed
                        val lineKind = parseDiffLineKind(lObj.str("kind"))
                        parsedLines.add(
                            DiffLine(
                                id = lObj.int("id") ?: idx,
                                kind = lineKind,
                                oldLineNumber = lObj.int("oldLineNumber"),
                                newLineNumber = lObj.int("newLineNumber"),
                                text = lObj.str("text") ?: "",
                                wordHighlightRange = lObj.str("wordHighlightRange"),
                            )
                        )
                    }
                }
                rawHunks != null -> {
                    var runningId = 0
                    for (hVal in rawHunks) {
                        val hObj = hVal as? JsonObject ?: continue
                        nonEmpty(hObj.str("header"))?.let { hdr ->
                            parsedLines.add(DiffLine(id = runningId++, kind = DiffLine.Kind.HUNK_HEADER, text = hdr))
                        }
                        for (lineVal in hObj.arr("lines") ?: JsonArray(emptyList())) {
                            val lObj = lineVal as? JsonObject ?: continue
                            val lineKind = parseDiffLineKind(lObj.str("kind"))
                            parsedLines.add(
                                DiffLine(
                                    id = runningId++,
                                    kind = lineKind,
                                    oldLineNumber = lObj.int("oldLineNumber"),
                                    newLineNumber = lObj.int("newLineNumber"),
                                    text = lObj.str("text") ?: "",
                                )
                            )
                        }
                    }
                }
                rawPatch != null -> {
                    parsedLines.addAll(parseUnifiedDiffText(rawPatch))
                }
            }

            val additions = obj.int("additions") ?: parsedLines.count { it.kind == DiffLine.Kind.ADDITION }
            val deletions = obj.int("deletions") ?: parsedLines.count { it.kind == DiffLine.Kind.DELETION }

            FilePatchDiff(
                turnNumber = turn,
                filePath = path,
                additions = additions,
                deletions = deletions,
                hunkHeader = hunkHeader,
                isReviewed = isReviewed,
                statusLetter = statusLetter,
                isStaged = isStaged,
                compareScope = scope,
                lines = parsedLines,
            )
        }
    }

    fun buildFilePatchDiffFromContents(
        path: String,
        originalContents: String,
        modifiedContents: String,
        explicitAdditions: Int? = null,
        explicitDeletions: Int? = null,
        defaultTurn: Int = 1,
        defaultScope: DiffCompareMode = DiffCompareMode.TURN,
    ): FilePatchDiff? {
        val built = FilePatchDiff.buildDiffLinesFromContents(
            original = originalContents,
            modified = modifiedContents,
        )
        val additions = explicitAdditions?.takeIf { it > 0 || built.additions == 0 } ?: built.additions
        val deletions = explicitDeletions?.takeIf { it > 0 || built.deletions == 0 } ?: built.deletions
        if (built.lines.isEmpty() && additions == 0 && deletions == 0) {
            return null
        }
        return FilePatchDiff(
            turnNumber = defaultTurn,
            filePath = path,
            additions = additions,
            deletions = deletions,
            hunkHeader = built.firstHunkHeader.ifEmpty { "@@ -1,1 +1,1 @@" },
            isReviewed = false,
            statusLetter = built.statusLetter,
            isStaged = false,
            compareScope = defaultScope,
            lines = built.lines,
        )
    }

    fun parseUnifiedDiffText(unifiedDiff: String): List<DiffLine> =
        FilePatchDiff.parseUnifiedDiffText(unifiedDiff)

    private fun parseDiffLineKind(raw: String?): DiffLine.Kind = when (raw?.trim()?.lowercase()) {
        "addition", "add", "+" -> DiffLine.Kind.ADDITION
        "deletion", "del", "-" -> DiffLine.Kind.DELETION
        "hunkheader", "hunk_header", "hunk" -> DiffLine.Kind.HUNK_HEADER
        else -> DiffLine.Kind.CONTEXT
    }

    fun encodeDiffReviewCommentsBody(cascadeId: String, comments: List<DiffLineComment>): JsonObject =
        buildJsonObject {
            put("cascadeId", cascadeId)
            put(
                "comments",
                buildJsonArray {
                    for (c in comments) {
                        add(
                            buildJsonObject {
                                put("id", c.id)
                                put("filePath", c.filePath)
                                put("lineNumber", c.lineNumber)
                                put("body", c.body)
                            }
                        )
                    }
                },
            )
        }

    fun parseGitCommitResult(res: JsonObject, draft: GitCommitDraft): GitCommitResult {
        val sha = nonEmpty(res.str("commitId"))
            ?: nonEmpty(res.str("commit_id"))
            ?: nonEmpty(res.str("commitSha"))
            ?: nonEmpty(res.str("commitHash"))
            ?: AntigravityKmpRpcClient.randomUuidV4().take(7)
        val message = nonEmpty(res.str("commitMessage"))
            ?: nonEmpty(res.str("summary"))
            ?: draft.message
        val branch = nonEmpty(res.str("branchName")) ?: "main"
        val pushed = res.bool("pushed") ?: false
        return GitCommitResult(
            commitHash = sha,
            summary = message,
            pushed = pushed,
            branchName = branch,
        )
    }

    // MARK: - Conversation Overview & Customizations & Search

    fun parseConversationOverview(res: JsonObject): ConversationOverviewSnapshot {
        val subagents = (res.arr("subagents") ?: res.arr("activeSubagents") ?: JsonArray(emptyList()))
            .mapIndexedNotNull { idx, el ->
                val obj = el as? JsonObject ?: return@mapIndexedNotNull null
                SubagentPayload(
                    subagentId = nonEmpty(obj.str("subagentId")) ?: nonEmpty(obj.str("id")) ?: "sub-$idx",
                    role = nonEmpty(obj.str("role")) ?: "Subagent",
                    typeName = nonEmpty(obj.str("typeName")) ?: "self",
                    modelLabel = nonEmpty(obj.str("modelLabel")) ?: "Gemini 4 Hydrogen",
                    status = CortexStepStatus.fromJsonName(obj.str("status") ?: "IN_PROGRESS"),
                    summary = obj.str("summary") ?: "",
                    waitingApprovalTitle = nonEmpty(obj.str("waitingApprovalTitle")),
                )
            }

        val bgTasks = (res.arr("backgroundTasks") ?: JsonArray(emptyList()))
            .mapIndexedNotNull { idx, el ->
                val obj = el as? JsonObject ?: return@mapIndexedNotNull null
                BackgroundTaskItem(
                    id = nonEmpty(obj.str("id")) ?: "bg-$idx",
                    title = nonEmpty(obj.str("title")) ?: "Background Task",
                    commandOrKind = nonEmpty(obj.str("commandSummary")) ?: nonEmpty(obj.str("commandOrKind")) ?: "",
                    status = CortexStepStatus.fromJsonName(obj.str("status") ?: "IN_PROGRESS"),
                    elapsedLabel = obj.str("elapsedLabel") ?: "running",
                )
            }

        val goals = (res.arr("goals") ?: JsonArray(emptyList()))
            .mapIndexedNotNull { idx, el ->
                val obj = el as? JsonObject ?: return@mapIndexedNotNull null
                val status = CortexStepStatus.fromJsonName(obj.str("status") ?: "IN_PROGRESS")
                ConversationGoalItem(
                    id = nonEmpty(obj.str("id")) ?: "goal-$idx",
                    title = nonEmpty(obj.str("title")) ?: "Goal",
                    isCompleted = obj.bool("isCompleted") ?: (status == CortexStepStatus.DONE),
                )
            }

        val prs = (res.arr("pullRequests") ?: res.arr("linkedPullRequests") ?: JsonArray(emptyList()))
            .mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val number = obj.int("number") ?: return@mapNotNull null
                val repo = nonEmpty(obj.str("ownerRepo"))
                val url = nonEmpty(obj.str("url"))
                    ?: if (repo != null) "https://github.com/$repo/pull/$number" else return@mapNotNull null
                val resolvedRepo = repo ?: GitHubPullRequestInfo.extractOwnerRepoFromUrl(url)
                val normalizedState = GitHubPullRequestInfo.normalizeState(
                    rawState = obj.str("state"),
                    merged = obj.bool("merged") == true || !obj.str("mergedAt").isNullOrBlank() || !obj.str("merged_at").isNullOrBlank(),
                    draft = obj.bool("draft") == true,
                )
                GitHubPullRequestInfo(
                    number = number,
                    title = nonEmpty(obj.str("title")) ?: "PR #$number",
                    url = url,
                    state = normalizedState,
                    checksStatus = nonEmpty(obj.str("checksSummary")) ?: nonEmpty(obj.str("checksStatus")) ?: "",
                    ownerRepo = resolvedRepo,
                    additions = obj.int("additions") ?: 0,
                    deletions = obj.int("deletions") ?: 0,
                )
            }

        val modifiedFiles = (res.arr("modifiedFiles") ?: JsonArray(emptyList()))
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotEmpty() } }
        val docLinks = (res.arr("documentLinks") ?: JsonArray(emptyList()))
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotEmpty() } }
        val changedCount = res.int("changedFilesCount") ?: modifiedFiles.size
        val additions = res.int("reviewAdditions") ?: res.int("totalAdditions") ?: 0
        val deletions = res.int("reviewDeletions") ?: res.int("totalDeletions") ?: 0

        return ConversationOverviewSnapshot(
            goals = goals,
            activeSubagents = subagents,
            backgroundTasks = bgTasks,
            linkedPullRequests = prs,
            changedFilesCount = changedCount,
            totalAdditions = additions,
            totalDeletions = deletions,
            modifiedFiles = modifiedFiles,
            artifacts = emptyList(),
            documentLinks = docLinks,
        )
    }

    fun parseGetAllPluginsResponse(
        res: JsonObject,
        extraCustomAgents: List<String> = emptyList(),
    ): CustomizationsCatalog {
        val rawPlugins = res.arr("plugins") ?: JsonArray(emptyList())
        val plugins = mutableListOf<PluginCatalogItem>()
        val skills = mutableListOf<SkillSummary>()
        val rules = mutableListOf<RuleSummary>()
        val mcpServers = mutableListOf<McpServerStatusItem>()
        val hooks = mutableListOf<LifecycleHookItem>()
        val customAgents = mutableListOf<String>()
        val seenPluginIds = mutableSetOf<String>()
        val seenSkillNames = mutableSetOf<String>()
        val seenRuleNames = mutableSetOf<String>()
        val seenServerNames = mutableSetOf<String>()
        val seenAgentNames = mutableSetOf<String>()

        for (el in rawPlugins) {
            val obj = el as? JsonObject ?: continue
            val path = obj.str("path") ?: ""
            val dirName = path.trimEnd('/').substringAfterLast('/').trim()
            val rawName = nonEmpty(obj.str("name")) ?: dirName
            val displayName = nonEmpty(obj.str("displayName")) ?: rawName
            val pluginId = nonEmpty(obj.str("id")) ?: dirName.ifEmpty { rawName }
            if (pluginId.isEmpty() || displayName.isEmpty() || !seenPluginIds.add(pluginId)) continue

            val disabled = obj.bool("disabled") ?: false
            val isEnabled = obj.bool("isEnabled") ?: !disabled
            val isBuiltIn = path.contains("/builtin/plugins/", ignoreCase = true) ||
                (obj.bool("isBuiltIn") == true) ||
                (obj.bool("isBuiltin") == true)
            val isGlobal = obj.bool("isGlobal") ?: false
            val explicitScope = nonEmpty(obj.str("scope"))
            val scope = explicitScope ?: when {
                isBuiltIn -> "Built-in"
                isGlobal -> "Global"
                else -> "Workspace"
            }

            // Parse bundled components without retaining large inline SKILL.md / rule contents
            val rawSkills = obj.arr("skills") ?: JsonArray(emptyList())
            val rawRules = obj.arr("rules") ?: JsonArray(emptyList())
            val rawAgents = obj.arr("agents") ?: JsonArray(emptyList())
            val rawMcpServers = obj.arr("mcpServers") ?: JsonArray(emptyList())
            val hasHooks = !obj.str("hooksJson").isNullOrBlank() || !(obj.arr("hooks").isNullOrEmpty())

            var firstMcpError: String? = nonEmpty(obj.str("mcpStartupError"))
            for (srvEl in rawMcpServers) {
                val srvObj = srvEl as? JsonObject ?: continue
                val srvName = nonEmpty(srvObj.str("name")) ?: continue
                val srvErr = nonEmpty(srvObj.str("errorMessage")) ?: nonEmpty(srvObj.str("error"))
                if (firstMcpError == null && srvErr != null) {
                    firstMcpError = srvErr
                }
                if (isEnabled && seenServerNames.add(srvName)) {
                    val stateStr = (srvObj.str("state") ?: if (srvErr != null) "error" else "connected").lowercase()
                    mcpServers.add(
                        McpServerStatusItem(
                            name = srvName,
                            transport = nonEmpty(srvObj.str("transport")) ?: "stdio",
                            isConnected = srvObj.bool("isConnected") ?: (srvErr == null && stateStr == "connected"),
                            toolCount = srvObj.int("toolCount") ?: 0,
                            errorMessage = srvErr,
                            missingCommandHint = nonEmpty(srvObj.str("missingCommandHint")),
                            oauthConnected = srvObj.bool("oauthConnected") ?: true,
                        ),
                    )
                }
            }

            if (isEnabled) {
                for (skillEl in rawSkills) {
                    val skillObj = skillEl as? JsonObject ?: continue
                    val skillName = nonEmpty(skillObj.str("name")) ?: continue
                    if (!seenSkillNames.add(skillName)) continue
                    val skillDesc = nonEmpty(skillObj.str("description"))
                        ?.lineSequence()?.firstOrNull()?.trim()?.take(140)
                        ?: "From plugin $displayName"
                    skills.add(
                        SkillSummary(
                            name = skillName,
                            description = skillDesc,
                            scope = "Plugin",
                            isEnabled = true,
                        ),
                    )
                }

                for (ruleEl in rawRules) {
                    val ruleObj = ruleEl as? JsonObject ?: continue
                    val absPath = nonEmpty(ruleObj.str("absolutePath")) ?: nonEmpty(ruleObj.str("path")) ?: ""
                    val ruleName = nonEmpty(ruleObj.str("name"))
                        ?: absPath.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() }
                        ?: continue
                    if (!seenRuleNames.add(ruleName)) continue
                    val preview = nonEmpty(ruleObj.str("description"))
                        ?: nonEmpty(ruleObj.str("preview"))
                        ?: "From plugin $displayName"
                    rules.add(
                        RuleSummary(
                            name = ruleName,
                            scope = if (isGlobal || isBuiltIn) "Global" else "Workspace",
                            preview = preview.take(160),
                            isActive = true,
                        ),
                    )
                }

                for (agentEl in rawAgents) {
                    val agentName = when (agentEl) {
                        is JsonPrimitive -> nonEmpty(agentEl.contentOrNull)
                        is JsonObject -> nonEmpty(agentEl.obj("agent")?.str("name"))
                            ?: nonEmpty(agentEl.obj("agent")?.str("displayName"))
                            ?: nonEmpty(agentEl.str("name"))
                            ?: nonEmpty(agentEl.str("displayName"))
                        else -> null
                    }
                    if (agentName != null && seenAgentNames.add(agentName)) {
                        customAgents.add(agentName)
                    }
                }

                if (hasHooks) {
                    hooks.add(
                        LifecycleHookItem(
                            id = "hook-$pluginId",
                            event = "PluginHook",
                            command = displayName,
                            isEnabled = true,
                        ),
                    )
                }
            }

            val componentSummary = buildList {
                if (rawSkills.isNotEmpty()) add("${rawSkills.size} ${if (rawSkills.size == 1) "skill" else "skills"}")
                if (rawMcpServers.isNotEmpty()) add("${rawMcpServers.size} ${if (rawMcpServers.size == 1) "MCP server" else "MCP servers"}")
                if (rawRules.isNotEmpty()) add("${rawRules.size} ${if (rawRules.size == 1) "rule" else "rules"}")
                if (rawAgents.isNotEmpty()) add("${rawAgents.size} ${if (rawAgents.size == 1) "agent" else "agents"}")
                if (hasHooks) add("hooks")
            }.joinToString(" · ")

            val manifestDescription = nonEmpty(obj.str("description"))
                ?.lineSequence()?.firstOrNull()?.trim()?.take(160)
            val summary = manifestDescription
                ?: componentSummary.ifEmpty { if (isBuiltIn) "Built-in plugin" else "Installed plugin" }

            val authorName = when (val authorEl = obj["author"]) {
                is JsonPrimitive -> nonEmpty(authorEl.contentOrNull)
                is JsonObject -> nonEmpty(authorEl.str("name"))
                else -> null
            }

            plugins.add(
                PluginCatalogItem(
                    id = pluginId,
                    name = displayName,
                    summary = summary,
                    isInstalled = true,
                    isEnabled = isEnabled,
                    provider = authorName ?: nonEmpty(obj.str("provider")) ?: displayName,
                    isFeaturedPartner = obj.bool("isFeaturedPartner") ?: false,
                    accountSignedIn = obj.bool("accountSignedIn") ?: false,
                    mcpStartupError = firstMcpError,
                    suggestedPrompts = (obj.arr("suggestedPrompts") ?: JsonArray(emptyList()))
                        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
                        .take(3),
                    scope = scope,
                    directoryName = dirName,
                    isBuiltIn = isBuiltIn,
                    skillCount = rawSkills.size,
                    ruleCount = rawRules.size,
                    agentCount = rawAgents.size,
                    mcpServerCount = rawMcpServers.size,
                    hasHooks = hasHooks,
                ),
            )
        }

        for (agent in extraCustomAgents) {
            val cleaned = agent.trim()
            if (cleaned.isNotEmpty() && !cleaned.equals("Default", ignoreCase = true) && seenAgentNames.add(cleaned)) {
                customAgents.add(cleaned)
            }
        }

        return CustomizationsCatalog(
            skills = skills,
            rules = rules,
            mcpServers = mcpServers,
            plugins = plugins,
            hooks = hooks,
            customAgents = customAgents,
            loadedTokensLabel = nonEmpty(res.str("loadedTokensLabel")) ?: "",
            supportsPluginToggle = res.bool("supportsToggle") == true,
        )
    }

    fun parseCustomizationsCatalog(
        res: JsonObject,
        extraCustomAgents: List<String> = emptyList(),
    ): CustomizationsCatalog {
        val skills = (res.arr("skills") ?: JsonArray(emptyList())).mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = nonEmpty(obj.str("name")) ?: return@mapNotNull null
            SkillSummary(
                name = name,
                description = obj.str("description") ?: "",
                scope = nonEmpty(obj.str("scope")) ?: "Workspace",
                isEnabled = obj.bool("isEnabled") ?: true,
            )
        }
        val rules = (res.arr("rules") ?: JsonArray(emptyList())).mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = nonEmpty(obj.str("name")) ?: return@mapNotNull null
            RuleSummary(
                name = name,
                scope = nonEmpty(obj.str("scope")) ?: "Workspace",
                preview = obj.str("preview") ?: "",
                isActive = obj.bool("isActive") ?: true,
            )
        }
        val agents = buildList {
            val seen = mutableSetOf<String>()
            for (el in (res.arr("customAgents") ?: JsonArray(emptyList()))) {
                val name = (el as? JsonPrimitive)?.contentOrNull?.trim()
                if (!name.isNullOrEmpty() && !name.equals("Default", ignoreCase = true) && seen.add(name)) {
                    add(name)
                }
            }
            for (name in extraCustomAgents) {
                val cleaned = name.trim()
                if (cleaned.isNotEmpty() && !cleaned.equals("Default", ignoreCase = true) && seen.add(cleaned)) {
                    add(cleaned)
                }
            }
        }
        val servers = (res.arr("mcpServers") ?: JsonArray(emptyList())).mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = nonEmpty(obj.str("name")) ?: return@mapNotNull null
            val stateStr = (obj.str("state") ?: "connected").lowercase()
            val isConnected = obj.bool("isConnected") ?: (stateStr == "connected")
            McpServerStatusItem(
                name = name,
                transport = nonEmpty(obj.str("transport")) ?: "stdio",
                isConnected = isConnected,
                toolCount = obj.int("toolCount") ?: 0,
                errorMessage = nonEmpty(obj.str("errorMessage")),
                missingCommandHint = nonEmpty(obj.str("missingCommandHint")),
                oauthConnected = obj.bool("oauthConnected") ?: true,
            )
        }
        val plugins = (res.arr("plugins") ?: JsonArray(emptyList())).mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = nonEmpty(obj.str("id")) ?: return@mapNotNull null
            val name = nonEmpty(obj.str("name")) ?: return@mapNotNull null
            val isBuiltIn = (obj.bool("isBuiltIn") == true) || (obj.bool("isBuiltin") == true)
            PluginCatalogItem(
                id = id,
                name = name,
                summary = obj.str("summary") ?: obj.str("description") ?: "",
                isInstalled = obj.bool("isInstalled") ?: true,
                isEnabled = obj.bool("isEnabled") ?: true,
                provider = nonEmpty(obj.str("provider")) ?: name,
                isFeaturedPartner = obj.bool("isFeaturedPartner") ?: false,
                accountSignedIn = obj.bool("accountSignedIn") ?: false,
                mcpStartupError = nonEmpty(obj.str("mcpStartupError")),
                suggestedPrompts = (obj.arr("suggestedPrompts") ?: JsonArray(emptyList()))
                    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                scope = nonEmpty(obj.str("scope")) ?: if (isBuiltIn) "Built-in" else "Global",
                directoryName = nonEmpty(obj.str("directoryName")) ?: "",
                isBuiltIn = isBuiltIn,
            )
        }
        val hooks = (res.arr("hooks") ?: JsonArray(emptyList())).mapIndexedNotNull { idx, el ->
            val obj = el as? JsonObject ?: return@mapIndexedNotNull null
            val event = nonEmpty(obj.str("eventName")) ?: nonEmpty(obj.str("event")) ?: return@mapIndexedNotNull null
            val command = nonEmpty(obj.str("command")) ?: return@mapIndexedNotNull null
            LifecycleHookItem(
                id = nonEmpty(obj.str("id")) ?: "hook-$idx",
                event = event,
                command = command,
                isEnabled = obj.bool("isEnabled") ?: obj.bool("isValid") ?: true,
                matcher = nonEmpty(obj.str("matcher")) ?: "*",
                timeoutSeconds = obj.int("timeoutSeconds") ?: 60,
            )
        }

        return CustomizationsCatalog(
            skills = skills,
            rules = rules,
            mcpServers = servers,
            plugins = plugins,
            hooks = hooks,
            customAgents = agents,
            loadedTokensLabel = nonEmpty(res.str("loadedTokensLabel")) ?: "",
            supportsPluginToggle = res.bool("supportsToggle") ?: true,
        )
    }

    fun parseSearchConversations(
        res: JsonObject,
        nowEpochMs: Long = currentTimeMillis(),
        originInstanceUuid: String? = null,
        originHostName: String? = null,
    ): List<CascadeSummary> {
        val list = res.arr("results") ?: res.arr("trajectories") ?: return emptyList()
        return list.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = nonEmpty(obj.str("cascadeId")) ?: nonEmpty(obj.str("cascade_id")) ?: return@mapNotNull null
            val title = nonEmpty(obj.str("title")) ?: return@mapNotNull null
            CascadeSummary(
                cascadeId = id,
                title = title,
                projectSlug = nonEmpty(obj.str("projectSlug")) ?: nonEmpty(obj.str("workspaceName")) ?: nonEmpty(obj.str("workspace_name")) ?: "workspace",
                workspaceUri = obj.str("workspaceUri") ?: obj.str("workspace_uri") ?: "",
                branchName = nonEmpty(obj.str("branchName")) ?: "main",
                status = CortexStepStatus.fromJsonName(obj.str("status") ?: "DONE"),
                stepCount = obj.int("stepCount") ?: 0,
                updatedAtEpochMs = nowEpochMs,
                relativeTimeLabel = nonEmpty(obj.str("relativeTimeLabel")) ?: "now",
                statusSubtitle = nonEmpty(obj.str("snippet")) ?: nonEmpty(obj.str("statusSubtitle")) ?: "",
                isArchived = obj.bool("archived") ?: false,
                originInstanceUuid = originInstanceUuid,
                originHostName = originHostName,
            )
        }
    }

    // MARK: - Cloud Projects & GitHub Repositories

    fun decodeCloudProjectObject(
        projObj: JsonObject,
        fallbackId: String,
        originInstanceUuid: String? = null,
    ): ProjectWorkspace? {
        val pid = nonEmpty(projObj.str("id")) ?: fallbackId
        if (pid.isEmpty() || AntigravityCloudDetector.isNoProjectSlug(pid)) return null
        val name = nonEmpty(projObj.str("name")) ?: "Antigravity Cloud"
        val resources = projObj.obj("projectResources")?.arr("resources") ?: JsonArray(emptyList())
        var repoDisplay: String? = null

        for (resEntry in resources) {
            val resObj = resEntry as? JsonObject ?: continue
            val rr = resObj.obj("remoteResource")
                ?: resObj.obj("githubRepo")
                ?: resObj.obj("githubRepository")
                ?: resObj.obj("gitFolder")
                ?: continue
            val dn = listOf(
                rr.str("displayName"),
                rr.str("fullName"),
                rr.str("name"),
                rr.str("uri"),
                rr.str("folderUri"),
            ).firstNotNullOfOrNull { nonEmpty(it) }
            if (dn != null) {
                var normalized = dn
                    .removePrefix("https://github.com/")
                    .removePrefix("http://github.com/")
                    .removePrefix("cloud://")
                    .trim('/')
                if (normalized.endsWith(".git")) normalized = normalized.dropLast(4)
                if (normalized.isNotEmpty()) {
                    repoDisplay = normalized
                    break
                }
            }
        }
        if (repoDisplay == null) {
            val fallbackRepo = nonEmpty(projObj.str("repository")) ?: nonEmpty(projObj.str("repo"))
            if (fallbackRepo != null) {
                repoDisplay = fallbackRepo
                    .removePrefix("https://github.com/")
                    .removePrefix("http://github.com/")
                    .trim('/')
            }
        }
        if (repoDisplay.isNullOrEmpty() && AntigravityCloudDetector.isNoProjectSlug(name)) {
            return null
        }
        val cloudSlug = repoDisplay ?: name
        val workspaceUri = "cloud://$cloudSlug"
        return ProjectWorkspace(
            id = pid,
            name = name,
            pathDisplay = workspaceUri,
            workspaceUri = workspaceUri,
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
            activeBranch = "main",
            cloudProjectId = pid,
            originInstanceUuid = originInstanceUuid,
        )
    }

    fun parseCloudGitHubRepos(resp: JsonObject): List<GitHubRepoItem> {
        val resources = resp.arr("resources") ?: return emptyList()
        return resources.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val fullName = nonEmpty(obj.str("displayName")) ?: nonEmpty(obj.str("name")) ?: return@mapNotNull null
            val branch = nonEmpty(obj.str("defaultBranch")) ?: "main"
            GitHubRepoItem(
                id = "repo-$fullName",
                fullName = fullName,
                visibilityLabel = if (obj.bool("isPrivate") == true) "Private" else "GitHub",
                defaultBranch = branch,
            )
        }
    }

    // MARK: - Automations & Sidecar Helpers

    fun makeSidecarId(rawTitle: String): String {
        val parts = mutableListOf<String>()
        val cur = StringBuilder()
        for (ch in rawTitle.lowercase()) {
            if (ch in 'a'..'z' || ch in '0'..'9') {
                cur.append(ch)
            } else if (cur.isNotEmpty()) {
                parts.add(cur.toString())
                cur.clear()
            }
        }
        if (cur.isNotEmpty()) parts.add(cur.toString())
        val joined = parts.take(5).joinToString("-").take(36).trim('-')
        val suffix = AntigravityKmpRpcClient.randomUuidV4().take(6)
        return if (joined.isEmpty()) "auto-$suffix" else "$joined-$suffix"
    }

    fun inferCronAndScheduleLabel(prompt: String): Pair<String, String> {
        val lower = prompt.lowercase()
        return when {
            lower.contains("weekday") || lower.contains("mon-fri") -> "0 9 * * 1-5" to "Weekdays at 09:00"
            lower.contains("weekend") -> "0 9 * * 0,6" to "Weekends at 09:00"
            lower.contains("hourly") || lower.contains("every hour") -> "0 * * * *" to "Hourly"
            lower.contains("monday") -> "0 9 * * 1" to "Mondays at 09:00"
            else -> "0 9 * * *" to "Daily at 09:00"
        }
    }

    fun parseCreatedAutomation(
        res: JsonObject,
        prompt: String,
        projectSlug: String,
        fallbackId: String,
        originInstanceUuid: String? = null,
    ): AutomationItem {
        val autoObj = res.obj("automation") ?: res
        val id = nonEmpty(autoObj.str("id"))
            ?: nonEmpty(res.str("sidecarId"))
            ?: nonEmpty(res.str("sidecar_id"))
            ?: fallbackId
        val title = nonEmpty(autoObj.str("title")) ?: prompt.trim().take(64).ifEmpty { "Scheduled Automation" }
        val slug = nonEmpty(autoObj.str("project"))
            ?: nonEmpty(autoObj.str("projectSlug"))
            ?: projectSlug.ifBlank { "All projects" }
        val (cronExpr, defaultSchedule) = inferCronAndScheduleLabel(prompt)
        val schedule = nonEmpty(autoObj.str("schedule"))
            ?: nonEmpty(autoObj.str("scheduleSummary"))
            ?: defaultSchedule
        val state = (autoObj.str("state") ?: "scheduled").lowercase()
        val section = when {
            state.contains("pause") -> AutomationSectionKind.PAUSED
            state.contains("always") -> AutomationSectionKind.ALWAYS_ON
            else -> AutomationSectionKind.SCHEDULED
        }
        return AutomationItem(
            id = id,
            title = title,
            projectSlug = slug,
            scheduleSummary = schedule,
            section = section,
            nextRunText = nonEmpty(autoObj.str("nextRun")) ?: "Tomorrow, 09:00",
            lastRunText = nonEmpty(autoObj.str("lastRun")) ?: "Created just now",
            prompt = prompt,
            cronExpression = cronExpr,
            modelLabel = nonEmpty(autoObj.str("model")) ?: "Flash",
            originInstanceUuid = originInstanceUuid,
        )
    }

    // MARK: - Signed-In User Profile (`GetUserStatus`)

    fun parseUserProfileResponse(resp: JsonObject): LiveUserProfile? {
        val statusObj = resp.obj("userStatus") ?: resp.obj("user_status")
        val containers = buildList {
            if (statusObj != null) {
                add(statusObj)
                statusObj.obj("user")?.let { add(it) }
                statusObj.obj("profile")?.let { add(it) }
                statusObj.obj("account")?.let { add(it) }
            }
            resp.obj("user")?.let { add(it) }
            resp.obj("profile")?.let { add(it) }
            resp.obj("account")?.let { add(it) }
            add(resp)
        }

        val givenNameKeys = listOf("givenName", "given_name", "firstName", "first_name")
        val fullNameKeys = listOf(
            "name",
            "displayName",
            "display_name",
            "fullName",
            "full_name",
            "userName",
            "user_name",
            "accountName",
            "account_name",
        )
        val emailKeys = listOf("email", "userEmail", "user_email", "accountEmail", "account_email")

        fun firstString(keys: List<String>): String? {
            for (container in containers) {
                for (key in keys) {
                    val value = nonEmpty(container.str(key))
                    if (value != null) return value
                }
            }
            return null
        }

        val rawName = firstString(givenNameKeys) ?: firstString(fullNameKeys)
        val rawEmail = firstString(emailKeys)
        val tierObj = statusObj?.obj("userTier") ?: statusObj?.obj("user_tier") ?: resp.obj("userTier")
        val planInfoObj = statusObj?.obj("planStatus")?.obj("planInfo")
            ?: statusObj?.obj("plan_status")?.obj("plan_info")
            ?: resp.obj("planStatus")?.obj("planInfo")
        val planDisplayName = nonEmpty(tierObj?.str("name"))
            ?: nonEmpty(planInfoObj?.str("planName"))
            ?: nonEmpty(planInfoObj?.str("plan_name"))

        val displayName = UserGreetingFormatter.formatGreetingName(
            rawName = rawName,
            fallbackEmail = rawEmail,
        )
        if (displayName == null && rawEmail == null && planDisplayName == null) {
            return null
        }
        return LiveUserProfile(
            displayName = displayName,
            email = rawEmail,
            planDisplayName = planDisplayName,
        )
    }

    fun parseSearchWorkspaceFilesResponse(
        resp: JsonObject,
        workspaceUri: String = "",
    ): List<dev.antigravity.shared.model.WorkspaceFileSearchItem> {
        val out = mutableListOf<dev.antigravity.shared.model.WorkspaceFileSearchItem>()
        val seen = linkedSetOf<String>()

        fun appendEntry(el: JsonElement, forceRecent: Boolean) {
            when (el) {
                is JsonPrimitive -> {
                    val rawPath = el.contentOrNull?.trim().orEmpty()
                    if (rawPath.isEmpty() || !seen.add(rawPath.lowercase())) return
                    val isDir = rawPath.endsWith("/")
                    val trimmed = rawPath.trimEnd('/')
                    val displayName = if (isDir) "${trimmed.substringAfterLast('/')}/" else trimmed.substringAfterLast('/')
                    val uri = if (rawPath.startsWith("file://") || rawPath.startsWith("cloud://")) {
                        rawPath
                    } else if (rawPath.startsWith("/")) {
                        "file://$rawPath"
                    } else if (workspaceUri.isNotBlank() && !workspaceUri.startsWith("cloud://")) {
                        "file://${workspaceUri.removePrefix("file://").trimEnd('/')}/$rawPath"
                    } else {
                        "antigravity://file/$rawPath"
                    }
                    out.add(
                        dev.antigravity.shared.model.WorkspaceFileSearchItem(
                            path = rawPath,
                            displayName = displayName.ifBlank { rawPath },
                            uri = uri,
                            isDirectory = isDir,
                            isRecent = forceRecent,
                        ),
                    )
                }
                is JsonObject -> {
                    val relMap = el.obj("workspaceUrisToRelativePaths") ?: el.obj("workspace_uris_to_relative_paths")
                    val mappedRelPath = relMap?.let { map ->
                        (if (workspaceUri.isNotBlank()) nonEmpty(map.str(workspaceUri)) else null)
                            ?: map.values.firstNotNullOfOrNull { v -> nonEmpty((v as? JsonPrimitive)?.contentOrNull) }
                    }
                    val absUri = nonEmpty(el.str("absoluteUri")) ?: nonEmpty(el.str("absolute_uri"))
                    val absPath = nonEmpty(el.str("absolutePathMigrateMeToUri")) ?: nonEmpty(el.str("absolute_path_migrate_me_to_uri"))
                    val rawPath = mappedRelPath
                        ?: nonEmpty(el.str("path"))
                        ?: nonEmpty(el.str("relativePath"))
                        ?: nonEmpty(el.str("filePath"))
                        ?: nonEmpty(el.str("uri"))
                        ?: absPath
                        ?: absUri?.removePrefix("file://")
                        ?: return
                    if (!seen.add(rawPath.lowercase())) return
                    val numFiles = el.int("numFiles") ?: el.int("num_files") ?: 0
                    val isDir = el.bool("isDirectory") ?: el.bool("isDir") ?: (numFiles > 0 || rawPath.endsWith("/"))
                    val isRecent = forceRecent || (el.bool("isRecent") == true) || (el.bool("recentlyOpened") == true)
                    val trimmed = rawPath.trimEnd('/')
                    val displayName = nonEmpty(el.str("displayName"))
                        ?: nonEmpty(el.str("name"))
                        ?: if (isDir) "${trimmed.substringAfterLast('/')}/" else trimmed.substringAfterLast('/')
                    val uri = absUri
                        ?: nonEmpty(el.str("uri"))
                        ?: if (rawPath.startsWith("file://") || rawPath.startsWith("cloud://")) {
                            rawPath
                        } else if (rawPath.startsWith("/")) {
                            "file://$rawPath"
                        } else if (workspaceUri.isNotBlank() && !workspaceUri.startsWith("cloud://")) {
                            "file://${workspaceUri.removePrefix("file://").trimEnd('/')}/$rawPath"
                        } else {
                            "antigravity://file/$rawPath"
                        }
                    out.add(
                        dev.antigravity.shared.model.WorkspaceFileSearchItem(
                            path = rawPath,
                            displayName = displayName.ifBlank { rawPath },
                            uri = uri,
                            isDirectory = isDir,
                            isRecent = isRecent,
                        ),
                    )
                }
                else -> Unit
            }
        }

        val recentArr = resp.arr("recentFiles") ?: resp.arr("recentlyOpened") ?: resp.arr("recent")
        if (recentArr != null) {
            for (el in recentArr) appendEntry(el, forceRecent = true)
        }
        val filesArr = resp.arr("results") ?: resp.arr("files") ?: resp.arr("items") ?: resp.arr("matches")
        if (filesArr != null) {
            for (el in filesArr) appendEntry(el, forceRecent = false)
        }
        return out
    }

    // MARK: - Live Slash Commands (`GetSlashCommands`, `GetAllWorkflows`, `ListMcpPrompts`)

    private val knownCommandsByLowercase: Map<String, SlashCommandItem> by lazy {
        SlashCommandItem.allCommands.associateBy { it.command.lowercase() }
    }

    public fun parseGetSlashCommandsResponse(res: JsonObject): List<SlashCommandItem> {
        val rawCommands = res.arr("commands") ?: return emptyList()
        val out = mutableListOf<SlashCommandItem>()
        val seen = mutableSetOf<String>()
        for (entry in rawCommands) {
            val obj = entry as? JsonObject ?: continue
            val info = obj.obj("info") ?: obj
            val rawName = nonEmpty(info.str("name")) ?: nonEmpty(obj.str("name")) ?: continue
            val cleanName = rawName.removePrefix("/").trim()
            if (cleanName.isEmpty()) continue
            val cmd = "/$cleanName"
            if (!seen.add(cmd.lowercase())) continue

            val known = knownCommandsByLowercase[cmd.lowercase()]
            val typeStr = info.str("type")?.uppercase().orEmpty()
            val typeInt = info.int("type")
            val isSkill = typeStr.contains("SKILL") || typeInt == 2
            val defPath = nonEmpty(info.str("definitionPath")) ?: nonEmpty(info.str("definition_path")).orEmpty()
            val isBuiltInPath = defPath.contains("/builtin/", ignoreCase = true)
            val pluginName = nonEmpty(info.obj("plugin")?.str("name"))
                ?: nonEmpty(info.obj("plugin")?.str("displayName"))
                ?: nonEmpty(info.obj("plugin")?.str("display_name"))
            val displayTitle = nonEmpty(info.str("displayName"))
                ?: nonEmpty(info.str("display_name"))
                ?: nonEmpty(obj.str("title"))
                ?: known?.title
                ?: cleanName
            val summary = nonEmpty(obj.str("description"))
                ?: known?.summary
                ?: (if (isSkill) "Skill" else "Slash command")
            val scopeLabel = when {
                pluginName != null -> pluginName
                isBuiltInPath -> "Built-in"
                isSkill -> known?.scopeLabel ?: "Skill"
                else -> known?.scopeLabel
            }
            val icon = known?.icon ?: if (isSkill) SemanticIcon.COMMAND_CUSTOM_SKILL else SemanticIcon.COMMAND_WORKFLOW
            val category = when {
                isSkill -> SlashCommandCategory.CUSTOM_SKILL
                known != null -> known.category
                else -> SlashCommandCategory.APP_AND_CLI
            }
            out.add(
                SlashCommandItem(
                    command = cmd,
                    title = displayTitle,
                    summary = summary,
                    icon = icon,
                    category = category,
                    availableInRemoteAgent = known?.availableInRemoteAgent ?: true,
                    requiresPaidPlan = known?.requiresPaidPlan ?: false,
                    aliases = known?.aliases ?: emptyList(),
                    executionKind = known?.executionKind ?: SlashCommandExecutionKind.PROMPT_PREFIX,
                    availableInNewConversation = known?.availableInNewConversation ?: true,
                    scopeLabel = scopeLabel,
                    isBuiltInSkill = isSkill && (isBuiltInPath || known?.isBuiltInSkill == true),
                ),
            )
        }
        return out
    }

    public fun parseGetAllWorkflowsResponse(res: JsonObject): List<SlashCommandItem> {
        val rawWorkflows = res.arr("workflows") ?: return emptyList()
        val out = mutableListOf<SlashCommandItem>()
        val seen = mutableSetOf<String>()
        for (entry in rawWorkflows) {
            val obj = entry as? JsonObject ?: continue
            val disabled = obj.bool("disableSlashCommand") ?: obj.bool("disable_slash_command") ?: false
            if (disabled) continue
            val rawName = nonEmpty(obj.str("name")) ?: continue
            val cleanName = rawName.removePrefix("/").trim()
            if (cleanName.isEmpty()) continue
            val cmd = "/$cleanName"
            if (!seen.add(cmd.lowercase())) continue

            val known = knownCommandsByLowercase[cmd.lowercase()]
            val isBuiltin = obj.bool("isBuiltin") ?: obj.bool("is_builtin") ?: false
            val pluginName = nonEmpty(obj.str("pluginName")) ?: nonEmpty(obj.str("plugin_name"))
            val displayTitle = nonEmpty(obj.str("displayName"))
                ?: nonEmpty(obj.str("display_name"))
                ?: known?.title
                ?: cleanName
            val summary = nonEmpty(obj.str("description"))
                ?: known?.summary
                ?: "Workflow"
            val scopeLabel = pluginName ?: if (isBuiltin) "Built-in" else "Workflow"
            out.add(
                SlashCommandItem(
                    command = cmd,
                    title = displayTitle,
                    summary = summary,
                    icon = known?.icon ?: SemanticIcon.COMMAND_WORKFLOW,
                    category = known?.category ?: SlashCommandCategory.APP_AND_CLI,
                    availableInRemoteAgent = known?.availableInRemoteAgent ?: true,
                    requiresPaidPlan = known?.requiresPaidPlan ?: false,
                    aliases = known?.aliases ?: emptyList(),
                    executionKind = SlashCommandExecutionKind.PROMPT_PREFIX,
                    availableInNewConversation = known?.availableInNewConversation ?: true,
                    scopeLabel = scopeLabel,
                    isBuiltInSkill = false,
                ),
            )
        }
        return out
    }

    public fun parseListMcpPromptsResponse(res: JsonObject): List<SlashCommandItem> {
        val rawPrompts = res.arr("prompts") ?: return emptyList()
        val out = mutableListOf<SlashCommandItem>()
        val seen = mutableSetOf<String>()
        for (entry in rawPrompts) {
            val obj = entry as? JsonObject ?: continue
            val rawName = nonEmpty(obj.str("name")) ?: continue
            val cleanName = rawName.removePrefix("/").trim()
            if (cleanName.isEmpty()) continue
            val serverName = nonEmpty(obj.str("serverName")) ?: nonEmpty(obj.str("server_name")).orEmpty()
            val primaryCmd = "/$cleanName"
            val cmd = if (seen.add(primaryCmd.lowercase())) {
                primaryCmd
            } else if (serverName.isNotEmpty() && seen.add("/$serverName:$cleanName".lowercase())) {
                "/$serverName:$cleanName"
            } else {
                continue
            }
            val displayTitle = nonEmpty(obj.str("title")) ?: cleanName
            val summary = nonEmpty(obj.str("description"))
                ?: if (serverName.isNotEmpty()) "MCP prompt from $serverName" else "MCP prompt"
            out.add(
                SlashCommandItem(
                    command = cmd,
                    title = displayTitle,
                    summary = summary,
                    icon = SemanticIcon.COMMAND_PLUGIN,
                    category = SlashCommandCategory.APP_AND_CLI,
                    availableInRemoteAgent = true,
                    executionKind = SlashCommandExecutionKind.PROMPT_PREFIX,
                    availableInNewConversation = true,
                    scopeLabel = serverName.ifEmpty { "MCP" },
                    isBuiltInSkill = false,
                ),
            )
        }
        return out
    }

    public fun mergeLiveSlashCommands(
        slashCommands: List<SlashCommandItem>,
        workflows: List<SlashCommandItem>,
        mcpPrompts: List<SlashCommandItem>,
    ): List<SlashCommandItem> {
        val merged = mutableListOf<SlashCommandItem>()
        val seen = mutableSetOf<String>()
        for (item in slashCommands + workflows + mcpPrompts) {
            if (seen.add(item.command.lowercase())) {
                merged.add(item)
            }
        }
        return merged
    }

    // MARK: - Internal JSON & Path Helpers

    private fun pathBaseName(rawPath: String): String {
        val clean = ResolvedEmbedResource.normalizePath(rawPath).trimEnd('/')
        return clean.substringAfterLast('/').ifEmpty { clean }
    }

    private fun pathExtension(rawPath: String): String {
        val base = pathBaseName(rawPath)
        val dot = base.lastIndexOf('.')
        return if (dot > 0 && dot < base.length - 1) base.substring(dot + 1) else ""
    }

    private fun nonEmpty(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
    private fun JsonObject.dbl(key: String): Double? =
        (this[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
}
