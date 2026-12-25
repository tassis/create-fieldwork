# Project Architecture Policy

This document defines the mandatory architecture boundaries for Create: Fieldwork.
It is normative for production code, tests, integration hooks, and durable project
documentation. The [behavior contract](behavior-contract.md) defines product
requirements; the [V1 technical design](redstone-link-isolator-v1.md) defines the
current implementation model; this policy defines how changes must preserve those
requirements.

Authority precedence is: behavior contract, V1 technical design, mandatory
policies, then supporting feature contracts. Dated research and design history
provide context only and cannot override current requirements.

## Architectural principles

1. **Server authority:** all isolation, binding, publication, and controller
   authorization decisions are derived from server-owned state. Client reports
   are input requests, never authority.
2. **Logical-server ownership:** mutable runtime state belongs to one
   `MinecraftServer` through `FieldworkServerState`. Process-wide mutable server
   maps are prohibited.
3. **Fail closed:** unknown, initializing, conflicted, or failed state must not be
   interpreted as WORLD or as an empty private network.
4. **Narrow integration:** mixins adapt audited upstream seams. Broad interception,
   replacement network handlers, and unrelated vanilla redstone hooks are
   prohibited.
5. **Preserve upstream semantics:** Fieldwork supplements Create and Sable scope
   decisions without replacing frequency, range, strength, projection, timeout,
   or native lifecycle behavior.
6. **Constant-time queries:** hot scope and pair checks use indexed ownership and
   registry state. They must never scan craft blocks.

## Production package ownership

| Package | Architectural responsibility |
|---|---|
| `platform` | Bootstrap, registration, commands, events, and logical-server lifetime |
| `isolator` | Blocks, block entities, binding authority, craft state, and the verified-membership cache |
| `controller` | Endpoint provenance, routing, sessions, lecterns, and reset behavior |
| `wireless` | Scope policy, receiver refresh, source publication, and train visibility |
| `schematic` | Comparison, masks, inputs, server-owned material-list workstation, and client-only rendering assistance |
| `mixin` | Feature-grouped adapters for exact upstream injection points |

Packages follow feature ownership rather than generic technical categories. New
`util`, `common`, or `misc` packages are not allowed. Detailed class-shape and
formatting rules are in the [code organization policy](code-organization-policy.md).

## State and dependency boundaries

- `FieldworkServerState` is the composition root and owns membership, binding,
  controller, refresh, publication, train, and visual services.
- Isolation state and lifecycle code must not depend on Minecraft client classes.
- Binding authority is separate from controller endpoint routing. A managed
  controller stores a device identity, not a trusted target craft identity.
- Receiver refresh and source publication remain separate responsibilities.
- The verified-membership cache stores stable craft keys and positions, not
  long-lived loaded-craft references.
- Schematic client code may consume synchronized or local presentation state but
  must not decide server authorization.
- `integration.ponder` contains client-only teaching adapters and scene animation.
  It may illustrate feature behavior but must not call server authority, mutate
  real gameplay state or depend on Sable/Simulated types. Required Create provides
  its Ponder API; teaching does not introduce a second wireless implementation.
- Non-shipping executable tooling lives under `src/tools/`: production acceptance
  fixtures under `acceptance`, and the historical binding experiment under
  `binding-probe`. Research and acceptance tools remain separate source sets and
  must not be packaged in the shipping JAR.

## Lifecycle and publication ordering

Lifecycle is event-driven; the eager transaction protocol (barriers, tokens,
candidate views, quarantine) is removed. The
[verified-membership model](verified-membership.md) §§4–6 is the authority:

1. Sable performs the physical mutation; Fieldwork installs no pre-write fence
   or barrier. Physical edits do not require clearing old receiver cache first.
2. Public seams (container observers, vanilla marker callbacks, chunk events)
   invalidate or repair the affected craft's verified-membership claim.
3. The post-tick loop re-derives the claim from cold-path block scans under the
   coverage/guard rules, then batches one scoped refresh (Create before
   Simulated).
4. Scope-affecting state changes re-key the D02 visibility epoch and re-derive
   the affected crafts' binding grants from blocks before refreshing.

Split has no separate root; use native reassembly. Completed changes and newly
trustworthy ownership at T settle on the post-tick loop with a cadence backstop,
not a fixed T+1 deadline (N6 soft). Coalesce reentrant work. Retry affected
crafts only; never poll all plots or grant access by timeout.
Failure keeps the affected claim fail-closed (PENDING) with diagnostics. Visual
synchronization is post-commit and must not turn a committed claim into a leak.

## Integration and mixin policy

- `create_fieldwork.base.mixins.json` and
  `create_fieldwork.integration.mixins.json` both remain strict with
  `required=true` and `defaultRequire=1`.
- The base configuration may reference only Minecraft, NeoForge, Create and
  Fieldwork base-safe classes. The integration configuration is declared with
  `requiredMods=["sable", "aeronautics", "simulated"]`; optional API types must
  not leak into base entry points, stable content classes or base mixins.
- Each mixin class targets one upstream class or one coherent injection seam.
- Package movement and injection-logic changes must be reviewed and verified as
  separate changes.
- Exact descriptors, ordinals, slices, and operation counts must be recorded in
  the [mixin audit](../testing/main-mixin-audit.md).
- Client mixins must remain in the client array; dedicated-server startup proves
  server-side safety but does not prove client runtime behavior.

## Documentation policy

- Durable design, architecture, decision, and engineering-policy documents live
  under `docs/` and are written in English.
- `docs/README.md` is the documentation authority map. Production documents must
  not depend on ignored planning artifacts or local scratch logs.
- `.ramblings/`, `.slim/`, `.audit/`, build outputs, and run directories are local
  workflow or evidence artifacts, not product authority.
- Historical research and old test counts must be clearly labeled and must not be
  presented as current acceptance.
- Current runtime evidence belongs in the production acceptance record; README and
  developer guidance should link to it instead of duplicating a second ledger.
- Superseded plans must be removed or explicitly fenced as history; imperative
  backlog wording must not remain in canonical documents after implementation.

## Change gates

- Documentation-only changes require link checks, English-content checks, and
  `git diff --check`.
- Production code changes require `./scripts/gradle-docker.sh build`; package,
  mixin, generated-resource, or version changes require `clean build`.
- Changes to lifecycle, binding, persistence, or server-state composition require
  the relevant production acceptance phases and persistence pairs.
- Shipping archive isolation, license inclusion, and strict mixin configuration
  must remain verified.
- Client, GUI, multiplayer, and real-explosion acceptance must be stated as pending
  until executed by an appropriate client/player environment.

## Exceptions

An exception to this policy must be explicit in the durable design document,
narrowly scoped, and supported by verification evidence. Convenience, shorter
diffs, or compatibility with ignored workflow artifacts are not sufficient
reasons to violate an architecture boundary.
