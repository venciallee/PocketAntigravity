# Auto-Generated PRD & Gap Analysis — Antigravity v2.37.0

# Antigravity Upstream Documentation Delta (v2.33.0 → v2.37.0)

- **Checked (UTC)**: `2026-12-03T09:39:10.641204+00:00`
- **App Version**: `v2.33.0` → `v2.37.0`
- **CLI Version**: `v1.5.11` → `v1.5.23`
- **Stale CDN Guard Triggered**: `False`
- **Meaningful Delta**: `True` (max tier: `tier3`)
- **Changed Sources**: `changelog`, `cli_changelog`, `cli_releases_atom`, `sdk_releases_atom`, `docs/features`, `docs/models`, `docs/permissions`, `docs/remote-control`, `docs/remote-agents`, `docs/review-changes`, `docs/side-panel`, `docs/voice-mode`, `docs/browser`, `docs/ssh`, `docs/dynamic-workflows`, `docs/swarm`, `docs/teamwork`, `docs/plugins`, `docs/mcp`, `docs/sidecars`

## Classified Requirements Delta

| Tier | Source | Summary | Rationale |
| :--- | :--- | :--- | :--- |
| `TIER1` | `changelog` | Changelog2-0Antigravity AppDocumentationChangelog Antigravity App DocumentationAntigravity App | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Track new features, improvements, and bug fixes across Google Antigravity surfaces, including the Antigravity App, Antigravity CLI, the Antigravity SDK, and Antigravity IDE. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | New versions roll out gradually and may take a few days to reach all users. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | November 30, 2026 | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | This release adds plan upgrade prompts to the model selector and resolves links and conversations you drag into the message box. It includes 4 improvements and 7 fixes. | Matched client/catalog/UI keyword `model` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Updated the model selector to group models that are not included in your current plan under an upgrade prompt and show your current plan with an upgrade button in its footer. This appears only on plans that have an upgrade available. | Matched client/catalog/UI keyword `model` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Updated the View Usage panel in the model selector to highlight any quota with 20% or less remaining, and to show an upgrade option when a quota is running low on plans that have an upgrade available. | Matched client/catalog/UI keyword `model` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Updated dragged links in the message box to show their titles the same way pasted links do, and added support for dragging a conversation from the sidebar into the message box to mention it. | Matched client/catalog/UI keyword `sidebar` (Auto-implementable Ready PR) |
| `TIER2` | `changelog` | Stopped suggesting plugins on the home screen or offering to add them from chat when an organization administrator disables the Marketplace, and updated plugin suggestions in chat to explain why they are unavailable. | Matched protocol/RPC/orchestration keyword `plugin` (Draft PR + Protocol Probe) |
| `TIER1` | `changelog` | Fixed an issue where conversations with a very large number of artifact files could stall for several seconds before every turn. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where pressing Send or Stop right after speaking quickly could cut the last word or two from your dictated prompt. | General Antigravity 2.0 capability or UX update |
| `TIER2` | `changelog` | Fixed an issue where the agent's reply could stay hidden inside the collapsed Worked for section when an MCP App appeared at the end of the same turn. | Matched protocol/RPC/orchestration keyword `mcp` (Draft PR + Protocol Probe) |
| `TIER1` | `changelog` | Fixed an issue where some emoji and words in Persian, Urdu, Hindi, and Malayalam in your prompts were altered before they reached the agent. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where an Always allow rule that your organization's administrator had blocked could be restored during a turn and approve an action without asking. | General Antigravity 2.0 capability or UX update |
| `TIER2` | `changelog` | Fixed an issue where a plugin that needs sign-in showed no sign-in button and no explanation when its authorization link was missing. The plugin page now shows a notice with a Try again button. | Matched protocol/RPC/orchestration keyword `plugin` (Draft PR + Protocol Probe) |
| `TIER1` | `changelog` | Fixed an issue where the Swarm panel could get stuck on Reconnecting in long-running swarms with hundreds of members. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | November 27, 2026 | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | This release adds a floating composer with live status inside maximized side panels, expands Auto mode to approve safe file edits outside your current project, and carries spoken context from ended voice calls into local conversations. It includes 13 improveme | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Improvements(13) | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Added a floating composer pill at the bottom of maximized side panels with a live status bar showing agent progress, unread replies, and saved drafts; expand it to send follow-ups or start dictation without leaving the maximized view. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Expanded Auto mode to automatically approve safe file edits in other version-controlled repositories and non-replacing file additions outside your current project without prompting for confirmation. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Carried spoken context from live voice calls that end before handoff into the local conversation so the agent remembers what you discussed. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Added discovery for custom skills stored in ~/.agents/skills, with skills in ~/.gemini taking precedence if two skills share the same name. | General Antigravity 2.0 capability or UX update |
| `TIER2` | `changelog` | Kept disabled plugin and Marketplace controls visible in Customizations as grayed-out options with an explanation tooltip when an organization administrator turns them off, while built-in plugins continue to work. | Matched protocol/RPC/orchestration keyword `plugin` (Draft PR + Protocol Probe) |
| `TIER2` | `changelog` | Enabled authorizing cloud automations for remote agents directly from the desktop app using a Google sign-in prompt that opens in your system browser. | Matched protocol/RPC/orchestration keyword `remote agent` (Draft PR + Protocol Probe) |
| `TIER2` | `changelog` | Updated the Installed tab in Customizations to display up to 16 plugins initially and reveal all remaining installed plugins at once when you select See more. | Matched protocol/RPC/orchestration keyword `plugin` (Draft PR + Protocol Probe) |
| `TIER2` | `changelog` | Rendered LaTeX mathematical equations in subagent replies inside the main conversation thread instead of displaying raw TeX markup. | Matched protocol/RPC/orchestration keyword `subagent` (Draft PR + Protocol Probe) |
| `TIER2` | `changelog` | Requested offline access during OAuth sign-in for MCP servers that support it, allowing refresh tokens to be issued automatically and reducing repeated sign-in prompts. | Matched protocol/RPC/orchestration keyword `mcp` (Draft PR + Protocol Probe) |
| `TIER1` | `changelog` | Added a dashed circle icon alongside strikethrough text for skipped steps in task checklists so they stand out clearly from pending steps. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Displayed a standalone info icon with a hover tooltip for models with descriptions in the model selector even when they do not have a status badge. | Matched client/catalog/UI keyword `model` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Reduced disk reads and memory usage when updating conversation summaries during active turns. | Matched client/catalog/UI keyword `usage` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Fixed an issue where typing localhost or a local port into the built-in browser address bar defaulted to HTTPS and failed to load local HTTP development servers. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where the default Open Keyboard Shortcuts binding did not work on macOS by changing it to Option+Cmd+/ and removing the unreachable ? shortcut. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where selecting the same model for both Orchestrator planner and executor fell back to a different default model instead of running as a single agent on the chosen model. | Matched client/catalog/UI keyword `model` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Fixed an issue where selecting System default as your microphone could open a previously used physical microphone instead of following your operating system's default input device. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where LaTeX equations containing \label commands failed to render and displayed an error banner. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where unformatted shell variables in chat messages were mistakenly rendered as LaTeX math. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where copying text from raw markdown and code viewers collapsed blank lines. | Matched client/catalog/UI keyword `markdown` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Fixed an issue where an empty organization prepaid wallet was misreported as a temporary model quota limit with retry prompts instead of showing a clear notice. | Matched client/catalog/UI keyword `model` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Fixed an issue where attaching a truncated or corrupt image could cause subsequent turns in the conversation to fail repeatedly. | General Antigravity 2.0 capability or UX update |
| `TIER2` | `changelog` | Fixed an issue where long-running turns could fail with an authentication error when an OAuth token expired mid-session by preserving early token refresh and retrying once on expired credentials. | Matched protocol/RPC/orchestration keyword `oauth` (Draft PR + Protocol Probe) |
| `TIER2` | `changelog` | Fixed an issue where failed plugin or skill actions showed error messages across other Customizations pages without a dismiss button and rendered in plain gray text. | Matched protocol/RPC/orchestration keyword `plugin` (Draft PR + Protocol Probe) |
| `TIER1` | `changelog` | Fixed an issue where hovering over a running conversation in the sidebar showed a Stop button instead of the Archive action, and restored hover Archive on sidebar conversations outside Inbox Mode. | Matched client/catalog/UI keyword `sidebar` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Fixed an issue where an unsent message draft deleted in one tab or window could reappear when switching or closing another open tab. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where sending an immediate follow-up or using Send Now behind an in-flight message could fail to cancel the active generation. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where closing a maximized side panel or resizing the window could leave the conversation area blank. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where Enterprise accounts saw an empty agent selector and could not open the in-app Give Feedback screen from the command palette. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where allowing non-project file access under legacy permissions could bypass protections on sensitive configuration files. | General Antigravity 2.0 capability or UX update |
| `TIER2` | `changelog` | Fixed an issue where typing quickly in the Add MCP Server search box could display stale results from an earlier query or clear the loading spinner early. | Matched protocol/RPC/orchestration keyword `mcp` (Draft PR + Protocol Probe) |
| `TIER2` | `changelog` | Fixed an issue where interrupted remote agent turns did not display an error card with a retry button. | Matched protocol/RPC/orchestration keyword `remote agent` (Draft PR + Protocol Probe) |
| `TIER1` | `changelog` | Fixed an issue where Markdown tables repeatedly re-measured their columns during sidebar resize animations. | Matched client/catalog/UI keyword `markdown` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Fixed an issue where the collapsed Update Available icon in narrow windows had no tooltip on hover or keyboard focus. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where the empty middle area of the New Conversation title bar could not be dragged to move the window. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where opening a deep link to a specific setting failed to scroll to and highlight that row. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | Fixed an issue where switching between conversations caused the conversation navigator rail to briefly flash. | Matched client/catalog/UI keyword `navigator` (Auto-implementable Ready PR) |
| `TIER1` | `changelog` | Fixed an issue where dismissed onboarding suggestions containing commas could reappear after reloading the app. | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | November 25, 2026 | General Antigravity 2.0 capability or UX update |
| `TIER1` | `changelog` | This release lets you change the selected model while a conversation turn is running, with a tooltip clarifying when the change takes effect. It includes 1 fix. | Matched client/catalog/UI keyword `model` (Auto-implementable Ready PR) |
| `TIER2` | `changelog` | Fixed an issue where the model selector was locked while a turn was running, preventing you from switching models before sending a /btw side question or follow-up message. The selector now stays interactive with a tooltip noting when the change takes effect. | Matched protocol/RPC/orchestration keyword `/btw` (Draft PR + Protocol Probe) |
| `TIER1` | `changelog` | November 24, 2026 | General Antigravity 2.0 capability or UX update |

## Delivery Triage Summary
- **Tier 1 (Auto Ready PR)**: 4122 item(s)
- **Tier 2 (Draft PR + Protocol Probe)**: 1476 item(s)
- **Tier 3 (RFC Issue Only)**: 98 item(s)
