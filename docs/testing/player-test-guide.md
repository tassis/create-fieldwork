# Player Testing Guide

Default build version: **0.1.0**. The current worktree also contains planned 0.3.0 scribing-table development; this is not a release declaration. Client/GUI, multiplayer, real explosions and the complete lifecycle matrix still need validation. Prefer a new or backed-up world. The project is licensed under GNU GPL v3.0 only (`GPL-3.0-only`); see [LICENSE](../../LICENSE).

## Obtain and identify the build

- Local build: `build/libs/create_fieldwork-neoforge-1.21.1-0.1.0.jar`.
- Mod ID: `create_fieldwork`.
- Block/item ID: `create_fieldwork:redstone_link_isolator`.
- CI runs checks without uploading artifacts. A manually dispatched Release
  workflow builds using its explicitly entered version, then creates the matching
  tag and GitHub Release from that exact commit and JAR. The project default
  version does not need to be changed for publication.
  See [CI/release documentation](github-actions.md).

Record the hash of the exact JAR you install. **Fully close the game/server before replacing a mod JAR**; leaving a world does not reload mod code.

### Current local scribing-table and Ponder candidate

Use the exact current hash in the
[production acceptance record](redstone-link-isolator-acceptance.md#two-airship-teaching-and-print-only-table--2026-11-14),
not a historical hash below. Client and server must use the same build. The new
workstation has headless development-server evidence. The current local artifact
is built with `-Pmod_version=0.3.0-dev`; production's default remains0.1.0.
Ponder has development-client playback/render checks, but the final JAR still needs
packaged/client-player acceptance.

### Historical local controller/schematic candidate

Historical SHA-256: `c69b8bb59e098f96027a8d3a8050d7be77cbaa9812d2d88183e382733340886c`.

This exact build also passed packaged dedicated-server startup/status/save with
exit0. That does not replace the client interaction checks below.

- Main-hand controller, crouch-use the smart isolator to bind.
- Crouch-use air opens the native channel menu and keeps the binding.
- Craft one bound controller alone in2x2 or3x3 to unbind it; channels and custom
  name stay unchanged. An ordinary unbound controller has no unbind recipe.
- Right-click activation and native lectern use take priority over an active
  offhand blueprint. Test with the blueprint present and absent.
- Verify outside control on ground and while flying/leaving the structure, then
  put the controller in a lectern on that structure and check its real output.
- Fresh input is required after binding/unbinding. Passive unavailability keeps
  the device managed/blocked, never silently turns it into a public controller.

Those actual client interactions remain player-retest items; headless native
menu/packet/receiver tests do not establish every GUI/input path. Offhand visual
assistance and its limits are documented [separately](schematic-client-v02.md).

### Historical local controller optimization

An earlier private-controller movement optimization used local0.1.0 SHA-256
`a7769b40ca8a7f1bee15a6c21929f724e1748eb009e614ab34d312c6408e0000`.
It limited stable private position updates to that craft's receivers while
preserving range and full transition handling. It is historical, not the current
JAR above; see [movement refresh evidence](controller-movement-refresh.md).

This is a **local worktree build after version preparation**, not proof that the existing `v0.1.0` tag or GitHub Release includes these uncommitted changes. No tag/Release was replaced. Use the hash to identify the installed build, not the shared version string alone.

### Historical candidates

These hashes belong to specific **0.1.0-dev** candidates, not the versioned `0.1.0` build:

| Candidate | SHA-256 |
|---|---|
| Initial installer candidate | `aa67eebec9c0f5c3ab1819cf9540250650314a2a8e60021608ef254eb8824077` |
| Scoped-refresh logic revision | `765e89e884d8118369825b084ae4e3acfd6048266e39b4ab86e0947dca012266` |
| Subsequent six-face texture revision | `c6536ce872e8acf97b1253f6304c09c7a1fa7b305ef1afb9912077477381ab4a` |

The texture revision retained identical bytes for all 58 Java classes from the scoped-refresh revision; its build/installed hashes matched. See [texture evidence](placeholder-textures.md) and [logic regression](scoped-refresh.md). Renaming/versioning or rebuilding can change the artifact hash, so do not identify a build by filename alone.

## Installation

Create is required. Choose one matching mode on both sides:

| Component | Version/file |
|---|---|
| Java | 21 |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.257 |
| Create | 6.0.10, `create-1.21.1-6.0.10.jar` |
| Sable | Optional integration: 2.0.5, `sable-neoforge-1.21.1-2.0.5.jar` |
| Aeronautics bundled | Optional integration: 1.3.2, `create-aeronautics-bundled-1.21.1-1.3.2.jar` |
| Fieldwork | 0.1.0, the selected build above |

Create-only mode provides offhand schematic assistance and the scribing table but hides and disables the
isolator. Integration mode requires Sable, Aeronautics and its bundled Simulated
mod together. A client/server mismatch is rejected during connection setup. If a
previously integrated world is opened without the bundle, Fieldwork warns but does
not block startup; make a backup first because missing optional-mod content may be
removed when the world is saved. External download URLs/hashes are in
[`smoke/artifacts.lock`](../../smoke/artifacts.lock). Use Aeronautics **bundled**
without installing duplicate nested mods. Other versions are unverified.

Place Fieldwork in the instance's `mods/` directory and move out the old Fieldwork JAR to avoid duplicate mod IDs. Do not install `fieldwork_probe` or `fieldwork_acceptance`; these development drivers are not part of the shipping JAR.

### Repository smoke server

For a fresh installation, use the [developer guide](../../AGENTS.md#packaged-jar-smoke-server). Setup rebuilds/installs the current JAR; it does not accept the EULA for you.

```sh
./scripts/smoke-server.sh setup
# Read https://aka.ms/MinecraftEULA; if you agree, set eula=true manually
# in .smoke/server/eula.txt
./scripts/smoke-server.sh start
./scripts/smoke-server.sh logs
# Wait for Done (...)! and check errors before connecting
```

For a separate packaged Create-only server on TCP port `25566`, use
`./scripts/base-smoke-server.sh` with the same `setup`, `start`, `logs`, `console`
and `status` commands. It has an independent world and EULA file under
`.smoke/base-server/`.

On the same host, connect to `127.0.0.1:25565`. Both TCP and UDP bind only to localhost; another computer cannot connect through its own localhost. Remote access needs separate network configuration, including Sable's UDP traffic.

To save and stop:

```sh
./scripts/smoke-server.sh console
# Enter stop, then confirm All dimensions are saved
```

`smoke-server.sh stop` is a Docker termination command; its observed SIGTERM path did not establish complete saving. For important worlds use console `stop`. After source changes, stop normally, then `setup`/`start` and record the new hash. Historical installer success does not establish which JAR is currently installed in a reused local directory.

## Ponder teaching player checks

Hover the ordinary or smart isolator item and hold the
configured Ponder key (default `W`). Create provides Ponder; no separate duplicate
Ponder/Flywheel installation is needed. Complete integration offers the two
isolator stories. The scribing table has no Ponder entry.

- Play and replay each story. Check text, controls and framing in English and
  Traditional Chinese at the GUI scales/fonts you use.
- Start with two assembled ships on matching channels. The blue ship's lever
  should operate both before isolation, then only blue after placing its isolator.
  An ordinary handheld can still operate the public orange ship; the blue ship's
  lectern operates its private network.
- Follow the smart story's crouch-use binding, then test handheld control aboard
  and outside the craft, without a lectern. Verify actual outputs separately from
  the animation; native channel configuration and standalone-crafting unbind still
  follow the managed-controller contract.
- Check the real table separately: only Print is available, and its three work
  slots remain usable throughout the screen's lifetime.

These remain player checks even though automated client registration/playback and
sampled render captures have passed.

## Scribing-table operation checks

The block/item ID is `create_fieldwork:schematic_scribing_table`. Find it in
Functional Blocks or the optional Fieldwork tab, or craft one using a book,
two golden sheets, one andesite casing and two iron ingots (` B /PAP/I I`).

1. Deploy an asymmetric Create schematic nearby and put that schematic in the
   left blueprint-area slot. Open the table with an empty hand if the active schematic
   tool intercepts your click.
2. Add a book or clipboard to the upper-right input, then press Print. Written books
   and existing clipboards are overwritten; paper/writable books are not inputs.
3. Progress should fill downward for about21 active ticks before one medium is
   consumed and the native checklist appears in the lower-right output, with the schematic unchanged.
   Build a matching portion and print again: remaining placement requirements
   should reflect it. No target block or entity should be constructed by the desk.
4. Check rotation and mirrors. Compare with a cannon using mode2 and existing-BE
   protection, keeping targets outside the cannon's two-block firing gap.
5. Put building materials in an adjacent chest. Availability should mark native
   entries complete without removing materials. The player's inventory is not
   counted as adjacent storage.
6. Check clipboard/written-book replacement, output-full rejection, rapid-click
   behavior and shift-click. Confirm all items remain after closing the menu and
   after a normal save/restart; breaking the table should drop its contents.
7. Inspect all four orientations, empty/populated models, inventory icon, open
   desk collision, localized labels, slot alignment and the overwrite tooltip.
8. Repeat with another real player. Missing files must not consume media;
   unloaded target chunks must produce a partial warning rather than a complete
   empty result. The table does not force-load the target.

### Vertical scribing UI-specific player pass

- Confirm the iron frame, wood backing, paper banner/cards and lighter blue grid;
  title/labels/items must be live rendering, not baked lettering or icon images.
- Test English and Traditional Chinese, multiple GUI scales and any font/resource
  packs you normally use. Long labels/buttons should fit/ellipsis appropriately
  with full status/Print tooltips. Paper-button labels must not have the old
  dark text-shadow/doubled edge. Hover the short status for
  its full explanation and Print for the overwrite warning.
- Empty input slots should have faint native-model guide icons; output must stay
  blank. Guides should vanish when occupied, never add fake stacks/counts, and
  schematic text should have clear space from its locator and sheet edge.
- Confirm Print is the only button and all three work slots remain visible and
  usable. Escape closes the ordinary screen.
- Start work and click Print repeatedly: progress must not restart and no item is
   consumed early. Move an input during work and confirm cancellation
  without extra consumption. Clean-save a running job and reload: only remaining
  loaded ticks should be needed, with no wall-clock catch-up or duplicate result.
- Test shift-click and cursor-stack transfers, then close/reopen and verify all contents.
- Check keyboard focus, disabled/hover tooltips, narrator output and close/reopen.
  Native packet tests and bytecode inspection are not a pass for these client paths.

These are pending player checks, not a claimed pass. See the
[gameplay contract](../design/schematic-scribing-table.md) for current performance
and native-inventory boundaries. The table has no Ponder stories.

## Suggested first test pass

### 1. Item and recipe

- Find **Redstone Link Isolator** in the dedicated **Create: Fieldwork** creative tab (isolator icon), the vanilla Redstone tab or creative search. You can also use `/give @s create_fieldwork:redstone_link_isolator`.
- Check block/item models, English and Traditional Chinese names, and both tooltip sections. Original placeholder art has black/purple sides, a gold inactive top and a red ACTIVE top.
- The game reads the seven PNGs under `src/main/resources/assets/create_fieldwork/textures/block/redstone_link_isolator/`; ACTIVE changes only `up_active.png`.
- Craft one with the ordinary shaped 3×3 recipe:

```text
O B O
E L E
B P B
```

O = Obsidian, B = Andesite Alloy, E = Electron Tube, L = Redstone Link, P = Precision Mechanism. Obtaining a Link unlocks the recipe. In survival, use a diamond-tier or better pickaxe for the drop. Upgrade one ordinary isolator plus three Brass Sheets shapelessly to obtain one Smart Redstone Link Isolator.

### 2. Minimal isolation scene

1. Establish normal same-frequency Create transmitter/receiver behavior in the world; input15 should be received.
2. Put a transmitter, receiver and isolator on one continuously supported structure. Assemble through Sable/Aeronautics. An ordinary moving Create contraption is not necessarily a Sable craft. Disconnected parts can legitimately split into separate SubLevels.
3. The isolator should become ACTIVE. Same-craft reception remains15; WORLD/other-craft receivers must not receive that source. WORLD transmitters must not control the private craft either.
4. Test different frequencies and range boundaries: same craft does not mean unlimited range. Add a legal weaker public source and confirm forbidden private15 does not override it.
5. Add a second isolator. Removing one keeps privacy; removing the last restores public behavior. Replacing it should immediately retract the old cross-boundary contribution.

ACTIVE is a visual state, not a power source; the isolator emits no ordinary redstone.

### 3. Controllers and trains

- Use actual Linked Controller keys aboard a craft. Confirm same-craft control and no WORLD/other-craft leakage. Hold input through boarding/departure/rotation; test release and the approximately 30-tick upstream timeout.
- Test a Lectern Controller separately: its scope follows the source block's craft, not its WORLD operator. Range still follows upstream player-world coordinates.
- Test teleport, disconnect/rejoin/new session and dimension changes. Uncertain private transitions may pause control; they must not become public.
- **Every train condition observes public WORLD signals only**, with upstream global cross-dimension/no-range behavior. A private source must not complete High; PRIVATE-only permits Low. Potentially visible sources still loading/unregistered may defer both polarities. Trains aboard craft do not read private craft networks in V1.

### 4. Lifecycle

Test disassembly/reassembly/split, final-marker break/replacement/explosion, leaving and returning to loaded range, then console-save/restart. Observe both inside/outside receivers for stale power and ACTIVE for consistency with actual craft state.

## Known boundaries and reports

- Headless success does not replace client rendering, GUI/codec, multiplayer, real-explosion or performance testing.
- A long-lived unregistered WORLD transmitter with unknown frequency can conservatively defer unrelated Low conditions until registration/removal/unload. This is a liveness limitation, not private-signal leakage.
- Strong recovery after upstream block/data loss and a durable recovery journal are deferred. Receiver/circuit side effects are not rollbackable.
- Failed operations fail closed (PENDING) and are logged with diagnostics; an incomplete removal or an uncertain claim is never published as authorized. Permission-level2 operators can use `/fieldwork status`, which reports the verified-membership entry count, begun state and visual backlog. Recovery is event-driven re-derivation on the post-tick loop, not a manual repair command.
- Visual synchronization failures retry without reversing committed privacy.

Include the exact JAR hash, full mod versions, `latest.log`, scene coordinates/assembly method, frequencies, input/output strengths, operation sequence and any SubLevel UUID. Back up an anomalous world before experimenting; do not hide a failure by deleting state or repeatedly overwriting the world.

See [production acceptance](redstone-link-isolator-acceptance.md) for automated coverage and outstanding checks.
