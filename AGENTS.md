# Create: Fieldwork — Developer Guide

## Project status and authority

- Mod ID: `create_fieldwork`; Java package: `dev.tassis.createfieldwork`.
- [`docs/design/behavior-contract.md`](docs/design/behavior-contract.md) is the behavior contract. Current technical design: [`docs/design/redstone-link-isolator-v1.md`](docs/design/redstone-link-isolator-v1.md).
- Production main implements the isolator/BE, the verified-membership cache as the sole scope authority, narrow Create/Simulated hooks, per-receiver refresh, session-aware event-driven controllers and the fixed-WORLD train adapter. Strict mixins are active.
- **D01:** upstream block/data-loss recovery and an exceptional journal are optional/deferred. Fieldwork's membership, verification and refresh correctness remain required.
- **D02:** every train condition observes public WORLD sources only. Private train consumers and Train ownership research are deferred. Source visibility, high/low, PENDING and cache/session behavior remain required.
- **D03:** ordinary shaped 3×3 crafting, `OBO/ELE/BPB`, output one. Implemented and headlessly tested; client crafting/unlock interaction remains part of player acceptance.
- Version `0.1.0` is available for player testing. Client/GUI/multiplayer/explosion acceptance is incomplete. Use the [production acceptance record](docs/testing/redstone-link-isolator-acceptance.md), not historical prototype pass counts.
- The current worktree also implements the planned 0.3.0 [schematic scribing table](docs/design/schematic-scribing-table.md): native Create material lists, persistent inputs/output and a Print-only menu with fixed default policy. Three [Ponder chapters](docs/design/ponder-teaching.md) share the airship opening and split ordinary lectern/smart binding operation. The owner removed table stories and Settings. Current executed checks belong in the production acceptance record. The default version is unchanged; full client/player acceptance is not complete.
- The [vertical workstation UI](docs/design/schematic-scribing-table-ui.md) implements a wider left blueprint area, right-side top-to-bottom media/progress/output, runtime input-only hints and a sole Print button. A captured server job consumes only on successful tick21 completion and validates clean-save progress before resuming. Legacy customized jobs cancel without consumption; default-policy jobs can resume. C-01 material appearance has an owner-reported pass; full GUI/font/hint/interaction acceptance remains pending.
- Normal container removal keeps the old footprint's claim fail-closed and publishes
  only after active UUID absence. Detached serialized markers are not validated through
  live plot block state; this does not expand deferred D01 data recovery.
- The project uses GNU GPL v3.0 only (`GPL-3.0-only`); see [LICENSE](LICENSE). Keep main and test-driver metadata consistent and include the license text in the packaged JAR.

## Pinned toolchain

| Component | Version |
|---|---|
| Minecraft / NeoForge | 1.21.1 / 21.1.257 |
| Java / Gradle / ModDev | 21 / 9.2.1 / 2.0.141 |
| Create / Sable / Aeronautics bundled | 6.0.10 / 2.0.5 / 1.3.2 |

This table pins the build/verification environment, not an exact NeoForge load
gate. Runtime metadata follows Create 6.0.10's `[21.1.219,)` requirement; installed
Sable/Aeronautics separately require at least `21.1.228`. Keep `neo_version=21.1.257`
as the build pin. See [runtime-range evidence/limits](docs/testing/neoforge-runtime-range.md)
before claiming a lower-version runtime pass.

Metadata requires Create 6.0.10+ and makes Sable 2.0.5+ and
Aeronautics/Simulated 1.3.2+ one optional integration bundle. Newer mod versions
are allowed by metadata, not runtime-verified by the pinned build. Gradle compares the three audited mod JARs with
`smoke/artifacts.lock` on each verification/extraction.
`gradle/verification-metadata.xml` pins other build inputs; it is not an
independent audit of every third-party source/supply chain. Do not install
duplicate nested mods from Aeronautics bundled.

## Docker builds (default)

The host needs Docker Engine, Docker Compose v2+ and a POSIX shell, not Java/Gradle. Run from the root as a normal user; first-time dependency downloads require network access.

```sh
# Defaults to build
./scripts/gradle-docker.sh
# Recompile and run checks, including JUnit
./scripts/gradle-docker.sh clean build
./scripts/gradle-docker.sh check
./scripts/gradle-docker.sh --version
./scripts/gradle-docker.sh tasks --all
```

Output: `build/libs/create_fieldwork-neoforge-1.21.1-0.1.0.jar`; `gradle.properties` defines the version. Absolute-path invocation works from other directories. Arguments pass to Gradle. Each invocation uses a disposable `--rm` container; no `docker compose up` is needed.

### UID/GID and caches

- The wrapper derives `LOCAL_UID`/`LOCAL_GID` from `id -u`/`id -g`, including non-1000 accounts. Do not use `sudo`: UID 0 is rejected. Configure host Docker access first.
- The checkout mounts at `/workspace`; output, `.gradle/`, run directories and caches remain host-user-owned.
- `HOME=/workspace/.docker/home`; `GRADLE_USER_HOME=/workspace/.docker/gradle`. The host creates both before startup to avoid root-owned initialization.
- `.docker/` and `.gradle/` are ignored. `clean` removes output, not download caches. Stop project containers before removing the project's `.docker/gradle/` to reset it.
- Direct Compose calls require UID/GID. After running the wrapper once:

```sh
LOCAL_UID="$(id -u)" LOCAL_GID="$(id -g)" \
  docker compose run --rm --entrypoint sh build
```

Check `id`, `java -version`, `gradle --version` inside. A numeric UID need not have an `/etc/passwd` entry.

## Development runs

`runClient` uses `run-client/`. Default Docker has no display/GPU forwarding. On a desktop with Java21/Gradle9.2.1 use `gradle runClient` or import the project in an IDE. There is no Gradle Wrapper; a host build uses `gradle --no-daemon build`.

The only bundled server run is the acceptance-only `runFieldworkAcceptanceServer` behind `verifyFieldworkAcceptance`; there is no general-purpose development server or packaged-JAR smoke server.

## Verification layers

### Production main-only acceptance

```sh
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=network
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=refresh
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=movement
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=lifecycle
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=split
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=packed
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=schematic
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=s0
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=revalidate
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=transitions
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=retry
# Consecutive independent JVMs; do not reset the world between them
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=scribing
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=scribing-reload -PacceptanceKeepWorld
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=binding
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=binding-reset
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=controller-index
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=controller-work
# Consecutive independent JVMs; do not reset the world between them
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=seed
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=reload -PacceptanceKeepWorld
# Consecutive independent JVMs; do not reset the world between them
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=binding-seed
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=binding-reload -PacceptanceKeepWorld
```

`src/tools/acceptance/` is the production acceptance tool source set. It supplies
fixtures and fault/work-counter mixins, but no scope/membership answers, and is absent
from shipping JARs and ordinary runs. Scratch: `run-fieldwork-acceptance/`. The
verifier checks phase/results, complete saves and state close.

Current phase counts, artifact hashes and installer evidence live only in the
[production acceptance record](docs/testing/redstone-link-isolator-acceptance.md).
Performance boundaries are documented in [scoped refresh](docs/testing/scoped-refresh.md)
and [controller movement](docs/testing/controller-movement-refresh.md); do not claim
measured speedups or remove Simulated bookkeeping/source iteration.

Edit game PNGs directly in
`src/main/resources/assets/create_fieldwork/textures/block/redstone_link_isolator/`.
See [texture integration history](docs/testing/placeholder-textures.md).

### Ponder client verification

`integration/ponder/` registers client-only stories using Create's existing Ponder
library. Isolator stories require active complete integration. The table has no
Ponder stories. Scenes are client presentation, separate from server authority.

```sh
python3 scripts/generate-ponder-schematics.py --check
./scripts/verify-ponder-docker.sh -PponderRadioSmoke
./scripts/verify-ponder-docker.sh -PponderVisualSmoke
./scripts/verify-ponder-docker.sh -PponderCreateOnly -PponderVisualSmoke -PponderLanguage=zh_tw
```

The wrapper requires an existing Java21/Gradle9.2.1 Xvfb/Mesa image. It defaults to
the local `draconic-insight-tutorial-smoke` image; override
`FIELDWORK_PONDER_IMAGE` for an equivalent environment. It resolves the image ID
before running and preserves host UID/GID and project caches. It does not install
display packages. Ordinary `runClient` and the shipping JAR exclude the
`src/tools/ponder-smoke/` driver. Client reports/screenshots are scratch evidence;
keep conclusions and exact artifact identity in the production acceptance record.
`-PponderRadioSmoke` needs the full integration. It checks two assembled circuits
and a WORLD circuit in a fresh creative world. Inspect `radioFrames` in the
report and the `radio/` screenshots for temporary gaps even when the final
states pass. See the [client evidence](docs/testing/redstone-link-isolator-acceptance.md#integrated-client-radio-and-block-visibility-2026-12-27).

## Source layout

| Path | Purpose |
|---|---|
| `build.gradle`, `settings.gradle`, `gradle.properties` | Toolchain, dependencies, runs, version |
| `src/main/java/` | Production Java |
| `src/main/resources/` | Mixins, assets, localization, data |
| `src/main/templates/META-INF/neoforge.mods.toml` | Metadata source |
| `src/test/` | JUnit |
| `src/tools/acceptance/` | Production-main acceptance tooling and fault/counter fixtures |
| `src/tools/ponder-smoke/` | Client-only Ponder verification driver, excluded from shipping JARs |
| `build/generated/sources/modMetadata/` | Generated metadata; do not edit |
| `Dockerfile`, `compose.yaml`, `scripts/` | Build container and verification/Ponder helper scripts |

## Architecture and documentation policy

- All agents and contributors **must follow** the
  [project architecture policy](docs/design/project-architecture-policy.md) and
  [code organization policy](docs/design/code-organization-policy.md).
- Treat the behavior contract, V1 design, and architecture policies under
  `docs/design/` as durable authority. Ignored workflow artifacts, scratch logs,
  build outputs, and local run directories must not replace or override them.
- Keep durable design, architecture, decision, and engineering-policy documents
  under `docs/` and write their prose in English. Localization resources may
  contain their target language, but durable documentation should describe those
  values in English rather than embedding untranslated discussion.
- Update `docs/README.md` whenever a canonical design or policy document is added,
  moved, superseded, or removed. Production documentation must not link to
  `.ramblings/`, `.slim/`, `.audit/`, or other ignored local artifacts as authority.
- Architecture exceptions must be explicit in durable documentation, narrowly
  scoped, and supported by verification evidence.

CI uses native Java21/Gradle9.2.1 runners. Branch/PR/manual CI runs checks/build
without uploading artifacts or publishing. Releases are started only through the
manual Release workflow on `main`; its required `release_version` input overrides
the project default via `-Pmod_version`. After a successful clean build, Release
creates the matching `v<release_version>` tag and GitHub Release from the same
commit and artifact, without rewriting the default or creating a version commit.
Hyphenated versions are prereleases. See [CI and release](docs/testing/github-actions.md).

## Change and verification rules

- Keep strict mixins: `required=true`, `defaultRequire=1`; audit actual injections against exact artifacts.
- Pair queries use constant-time scope/membership lookup. Never scan craft blocks in queries or intercept broad methods such as `Level#getSignal`.
- State belongs to one logical server, never a cross-server static map. Initialization fails closed; an unknown or unverified set is never published as WORLD.
- Preserve Sable projection and upstream frequency/range/power. Do not add controller gateway exceptions or trust client-reported craft IDs.
- Code changes require `./scripts/gradle-docker.sh build`; version/build/resource-generation changes require `clean build`. Add behavior-appropriate runtime checks. Compilation alone does not establish isolation or lifecycle correctness.
- Do not fix source problems by editing generated files in `build/`, `.gradle/`, `.docker/` or run directories.
- Documentation-only changes need link/content checks; do not present historical runtime results as newly executed tests.

## Cloned Dependency Source

Read-only dependency source repositories are available under
`.slim/clonedeps/repos/` for inspection. Do not edit these clones.

- `.slim/clonedeps/repos/RCXcrafter__Absolute-Kinematics/` — `RCXcrafter/Absolute-Kinematics` at `6ee46924d31b549c62b68879831d50d04dc2de61`; exact 1.0.1 source for auditing its direct Sable allocation and joint lifecycle.
