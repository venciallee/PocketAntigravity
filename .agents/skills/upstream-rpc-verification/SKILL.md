---
name: upstream-rpc-verification
description: Verify Antigravity Desktop (LanguageServerService) and Cloud Direct (JetskiRemoteAgentProxyService) RPC method names, request/response schemas, and Protobuf field numbers against live Antigravity Browser/Desktop descriptors before adding, modifying, or debugging RPC calls in PocketAntigravity, maintaining specs/upstream-rpc-catalog.json and HostCapabilityRegistry parity.
---

# Upstream RPC Verification & Catalog Skill

Use this skill whenever adding, changing, migrating, or debugging Desktop (`LanguageServerService`) or Cloud Direct (`JetskiRemoteAgentProxyService`) RPCs in `shared/core-protocol/`, `apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol/`, or `scripts/mac-companion-bridge.py`.

## Workflow

1. **Never Guess RPC Names or Protobuf Field Numbers**:
   - Never invent RPC method names, service paths, or Protobuf field numbers from prose docs, changelogs, or UI labels.
   - Check `specs/upstream-rpc-catalog.json` first to verify whether the method exists on the target service (`exa.language_server_pb.LanguageServerService` for Desktop/Relay vs `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService` for Cloud Direct vs `devtools_jetski_boq_api_proto.ApiService` for Relay/Mesh control).
2. **Verify Against Live Upstream Descriptors**:
   - If a needed RPC is missing from `specs/upstream-rpc-catalog.json` or its payload/field numbers are uncertain, inspect the live Antigravity Browser web bundle (`antigravity.google.com`) or Desktop binary descriptors to confirm the exact service, method name, JSON/Protobuf schema, and minimum host version behavior.
   - Update `specs/upstream-rpc-catalog.json` (and `capturedFrom` version metadata when refreshing the catalog) before wiring client code.
3. **Register & Keep Dual-Platform Parity**:
   - Register every Desktop Connect-RPC method in both `shared/core-protocol/src/commonMain/kotlin/dev/antigravity/shared/protocol/HostCapabilityRegistry.kt` and `apps/ios/Packages/AntigravityData/Sources/AntigravityData/Protocol/HostCapabilityRegistry.swift` with matching capability mapping.
   - Keep `scripts/mac-companion-bridge.py` enum downgrades in sync with Swift and KMP, make all serializable enums forward-compatible (`ResilientStringEnum` / resilient KMP serializers), and preserve safe failure semantics on mutating RPCs (zero silent `try?` / `runCatching`, never silently strip safety flags such as `conversationOnly=true` when an older host rejects an unknown field).
4. **Shrink Legacy Quarantines Monotonically**:
   - Never add entries to `legacyUnverifiedQuarantine` or `legacyCloudOnlyOnDesktopQuarantine` in `specs/upstream-rpc-catalog.json`.
   - Whenever touching a quarantined or `companionBridgeOnlyMethods` feature, prefer migrating it to the verified upstream RPC and deleting the now-unused quarantine entry (the CI guardrail flags stale quarantine entries too).
5. **Run Static Guardrails**:
   - Run `python3 verification/verify_compat_guardrails.py` and confirm all checks pass (including Swift ↔ KMP `HostCapabilityRegistry` parity, Desktop `LanguageServerService` catalog verification, Direct Cloud `JetskiRemoteAgentProxyService` verification, and `companionBridgeOnlyMethods` handler checks).
