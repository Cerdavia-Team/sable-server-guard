# Changelog

All notable changes to **Sable Server Guard** are documented in this file.

## [1.3.8] - Candidate

- Resolve explicit retrieval of a held sub-level after a chunk crossing and before the next save. Only use a unique, already resident holder matching the requested UUID, old pointer and object identity on the server thread. Preserve Sable's dependency, dirty flag and serialization logic.
- Added a save, unload to a different chunk, retrieve and re-save regression. This guards a transient lookup miss and cannot restore a deleted ship.

## [1.3.7] - 2027-01-02

- Bound per-projection game event scans after Sable rewrites section coordinates. Reject inverted and excessive ranges with rate-limited diagnostics before entering the nested section loops.
- Avoid creating empty listener registries when dispatching events to vanilla LevelChunk instances. Listener registration, removal and custom chunk implementations retain their own lookup behavior.
- Added boundary, listener delivery and repeated sub-level assembly/removal coverage. 44 unit tests and 37 GameTests passed in isolation. This mitigates the observed failure path without claiming reproduction of a specific out-of-memory incident.

## [1.3.6] - 2027-01-01

- Reserve body slots still referenced by a holding index, including references from other chunks in the same region. Scan occupied index entries on demand and discard the reservation cache on index updates and flush. No historical records are rewritten by this check.
- Added a negative-coordinate regression for stale references, reuse after index updates and isolation across regions. Reproduced the faulty allocation on 1.3.5. All 35 required GameTests and 76 integration tests passed with Sable 2.0.6.

## [1.3.5] - 2027-01-01

- Check the UUID of a saved slot before reusing a pointer when serializing active or held sub-levels. A stale pointer causes Sable to allocate a fresh record without unlinking the foreign owner.
- Verify ownership before removing an index entry and again when a queued deletion is committed. Cache UUIDs per open file and invalidate before writes and clears.
- Added four regression tests covering overwrite, unlink, delayed clear after slot reuse and a held transfer across regions. All 34 required GameTests passed with Sable 2.0.6. This prevents a specific data-loss path. It does not reconstruct damaged files or repair historical aliases.

## [1.3.4] - 2026-12-31

### Fixed
- **Fixed `Create: Aeroworks` gyroscope permanent stall under single-substep / capped-substep physics (`AeroworksGyroscopeGuardMixin`, `PhysicsSubstepTracker`, `SubLevelPhysicsSystemGuardMixin`)**:
  - Upstream `GyroscopeController#step` deduplicates multiple gyroscopes on the same sub-level via `if (partial == this.lastTickedPartial) return;`, where `partial = (currentSubstep + 1) / substepsPerTick`. Whenever `substepsPerTick == 1` (during `PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED` or user configuration) or after a single-substep cap skips remaining substeps, `partial` repeats the exact same value (`1.0` or `0.5`) across consecutive ticks, causing `GyroscopeController#step` to return early forever and leaving airship gyroscopes permanently stuck at `Unstable / 0%` even after re-placing or re-assembling.
  - Added a monotonic `PhysicsSubstepTracker` sequence incremented at `SubLevelPhysicsSystem#tickPipelinePhysics` and an optional `@Pseudo` mixin on `GyroscopeController#step` (automatically skipped when `aeroworks` is absent; zero compile-time dependency) that resets `lastTickedPartial = -1.0` on each new physics tick, preserving exact multi-gyroscope per-substep deduplication while restoring full stabilization at any substep count.

### Added
- **Unmanned powered jammed sub-level auto soft-freeze (`PhysicsOverloadPolicy`, `PhysicsOverloadGuard`, `PhysicsFrozenSubLevelAccess`, `ServerSubLevelGuardMixin`)**:
  - Detects unmanned sub-levels with active force groups left running while wedged against terrain or another body (`v < 0.05`, `w < 0.05`, `forceGroups > 0`, `col >= 32`, no player within `48 m` for `120` consecutive ticks = `6 s`) and applies a non-destructive `600`-tick (`30 s`) soft-freeze before the ship can push dimension-wide physics into Tier 2.
  - Instantly and losslessly unfreezes the sub-level whenever any player approaches within `unmannedPoweredJamPlayerRadius` (`48 m`) or when any block inside the sub-level's plot changes (configurable & hot-reloadable under `[physicsWatchdog]`).
  - Added `无人带动力冻结/唤醒` and `陀螺仪卡死修复` counters to `/sableguard status` and unmanned powered jam parameters to `/sableguard physics`.

## [1.3.3] - 2026-12-31

### Fixed
- **Eliminated single-thread native Rust self-deadlock inside `Rapier3D.step` (`RapierStepReentrancyGuard`, `RapierPhysicsPipelineGuardMixin`)**:
  - Upstream Sable invokes JNI collision callbacks (`FragileBlockCallback#onHit`, `ExplosiveBlockCallback#onHit`, etc.) while native `sable_rapier`'s `Rapier3D.step` still holds non-reentrant Rust locks on the active scene and global voxel collider registry. When `Level#destroyBlock` / `setBlock` synchronously re-enters `RapierPhysicsPipeline#handleBlockChange` -> `RapierVoxelColliderBakery` -> `Rapier3D.newVoxelCollider` / `changeBlock`, the server thread permanently self-deadlocks until `ServerHangWatchdog` terminates the JVM.
  - Wraps `Rapier3D.step(long, double)` in `RapierPhysicsPipeline#physicsTick` with a thread-local native-step guard and defers any re-entrant `handleBlockChange`, `handleChunkSectionAddition`, `handleChunkSectionRemoval`, and `onStatsChanged` calls into a bounded FIFO queue (`4,096` cap), flushing them immediately in the `finally` block once `Rapier3D.step` returns and releases its native locks (within the same tick, before the next physics substep runs).
  - Added `重入延迟防死锁` diagnostic counter to `/sableguard status`, unit tests (`RapierStepReentrancyGuardTest`), and live NeoForge GameTest coverage.

## [1.3.2] - 2026-12-31

### Performance & Fixed
- **Non-loading neighbor chunk guards for Sable voxel physics (`LevelAcceleratorChunkGuardMixin`, `VoxelNeighborhoodStateChunkGuardMixin`, `RapierPhysicsPipelineGuardMixin`, `SableNonLoadingScope`)**:
  - Prevents `VoxelNeighborhoodState#getState`, `RapierPhysicsPipeline#handleChunkSectionAddition`, and `RapierPhysicsPipeline#handleBlockChange` from synchronously loading or generating unready neighbor chunks via `LevelAccelerator#grabChunkFast` or `ServerLevel#getBlockState`, returning safe `AIR` / `EMPTY` fallbacks instead to eliminate chunk-border `managedBlock` stalls and `Ticket[unknown 33]` leaks.
- **O(1) untracked & no-op block-change fast-skip (`SubLevelPhysicsSystemGuardMixin`, `PhysicsChunkTicketManagerGuardMixin`, `BlockChangePhysicsFilter`)**:
  - Short-circuits `SubLevelPhysicsSystem#handleBlockChange` for normal world chunks whose section (and adjacent boundary sections when `lx/ly/lz == 0 || 15`) are not tracked in `PhysicsChunkTicketManager.physicsChunks`, eliminating 7x `VoxelNeighborhoodState#getState` + 6x `ServerLevel#getBlockState` + 7x `Rapier3D.changeBlock` JNI calls on every unrelated world block update.
  - Also skips same-block transitions in tracked world sections when `isLiquid`, `hasCallback`, `isSolid`, `isFullBlock`, friction/restitution/volume, and `SableCollisionContext` collision shape are unchanged.
- **Targeted stationary-jam soft-freeze & quiet velocity zeroing (`PhysicsOverloadPolicy`, `PhysicsOverloadGuard`, `ServerSubLevelGuardMixin`, `RapierPhysicsPipelineGuardMixin`)**:
  - Tracks per-sublevel stationary high-collision streaks (`v < 0.05`, `w < 0.05`, `forceGroups == 0`, `col >= 32` for `60` consecutive ticks) and applies a targeted non-destructive soft-freeze (`200` ticks) even when dimension-wide EMA remains below `alertMs`, immediately unfreezing whenever any block in the sub-level's plot changes (configurable & hot-reloadable under `[physicsWatchdog]`).
  - Zeroes soft-frozen body velocity using `Rapier3D.addLinearAngularVelocities(..., wakeUp = false)` before setting the freeze flag so soft-frozen bodies settle cleanly into native Rapier sleep instead of being re-woken each tick.

## [1.3.1] - 2026-12-30

### Fixed
- **Eliminated `SUBSTEP_REDUCED` <-> `NORMAL` physics watchdog ping-pong oscillation (`PhysicsOverloadPolicy`, `PhysicsOverloadGuard`, `SubLevelPhysicsSystemGuardMixin`)**:
  - Tracked a substep-normalized rolling EMA (`normalizedEmaMs`, scaling measured step time by `configuredSubsteps / appliedSubsteps`) alongside wall-clock `emaMs`, and gated `SUBSTEP_REDUCED -> NORMAL` recovery on `max(emaMs, normalizedEmaMs) < alertMs * RECOVERY_RATIO` with full `sustainTicks` recovery streak and minimum tier dwell time so halving substeps (`2 -> 1`) no longer causes false recovery and 4-second oscillation loops.
  - Enforced cooldown rate-limiting on repeated same-tier watchdog alerts (`10 s`) and OP chat notifications (`30 s`) while preserving immediate alerts on genuine upward escalations (`PROTECT_HALF` / `PROTECT_QUARTER`).
  - Added `norm=<ms>` to `/sableguard physics` and watchdog log lines, plus regression unit tests covering substep-normalized anti-oscillation and alert cooldown behavior.

## [1.3.0] - 2026-12-29

- Move seven server hooks from Cerdavia Perf Hotfix into Guard, with per-hook fallback for old installations.
- Guard asynchronous Sable ticket requests and damp motion near missing chunks.
- Add optional Simulated magnet, portable engine, rope, laser and ExtraKinetics fixes using string targets.
- Add eight server GameTests. Compile and unit-test with public Maven dependencies only. Full integration tests use Sable 2.0.6, Create 6.0.10 and Create Aeronautics bundled 1.3.0 at runtime.

## [1.2.9] - 2026-12-28

### Added
- **Real-time Sable physics overload watchdog (`[physicsWatchdog]`, `PhysicsOverloadGuard`, `PhysicsOverloadPolicy`, `PhysicsFrozenSubLevelAccess`)**:
  - Measures per-dimension `Rapier3D.step` wall-clock EMA in `SubLevelPhysicsSystemGuardMixin`, truncates runaway single substeps exceeding `singleSubstepCapMs` (default `25.0 ms`), and applies progressive non-destructive mitigation: Tier 1 (`alertMs = 12.0 ms`, `sustainTicks = 40`) drops substeps to `1` and alerts OPs + nearby players; Tier 2 (`protectMs = 18.0 ms`) softly freezes top colliding/wedged suspect sub-levels (velocity zero + force/wake suppression without ever calling `pipeline.remove`) and halves step rate; Tier 3 caps step divisor up to `maxStepDivisor` (`4`), automatically recovering once load subsides.
  - Reuses `Rapier3D.clearCollisions` arrays in `RapierPhysicsPipelineGuardMixin` for zero extra JNI overhead when scoring suspect sub-levels.
  - Added `/sableguard physics`, `/sableguard freeze <uuidPrefix>`, and `/sableguard unfreeze <uuidPrefix|all>` commands plus watchdog counters in `/sableguard status`.
- **Maven build cleanup**: Switched `sable-sable_rapier` compile dependency to RyanHCode's public Maven (`dev.ryanhcode.sable:sable-sable_rapier-1.21.1:2.0.6`) and gitignored local `compile_libs/`.

## [1.2.8] - 2026-12-27

### Fixed
- **Stripped hardcoded `StandardOpenOption.DSYNC`/`SYNC` in `SubLevelStorageFile` (`SubLevelStorageFileNoDsyncMixin`)**: Eliminates 2.7–5.0 s main-thread save/unload stalls on shared storage when `sync-chunk-writes=false` (configurable via `stripHardcodedDsync = true`).
- **Auto-pruned zombie plungers in `LaunchedPlungerServerHandler` (`LaunchedPlungerServerHandlerGuardMixin`)**: Removes already-discarded plunger entries before `physicsTickAllPlungers`, stopping hundreds of thousands of dead-entity guard hits and log spam.

## [1.2.7] - 2026-12-20

### Added & Fixed
- **Non-destructive soft altitude ceiling (`BoundsSyncGuard`, `ServerSubLevelGuardMixin`)**: Gently arrests upward velocity and restores sub-levels above `softAltitudeCeilingY` (default `768.0`, configurable via `softAltitudeCeilingEnabled`), replacing destructive hard deletion at low heights.
- **Zero-bounds assembly/split guard (`SubLevelAssemblyHelperGuardMixin`, `PhysicsChunkTicketManagerGuardMixin`, `SubLevelBoundsHelper`)**: Immediately synchronizes bounding boxes on newly assembled or heat-map split sub-levels and repairs uninitialized `(0,0,0..0,0,0)` bounds prior to `PhysicsChunkTicketManager.update`, preventing instant mis-unloads into world-origin holding chunk `[-1, -1]`.

## [1.2.6] - 2026-12-17

### Fixed
- **Eliminated native `sable_rapier` Rust panic (`SIGABRT`) triggered by void-sublevel detachment**:
  - Removed destructive `pipeline.remove(self)` detachment from `ServerSubLevelGuardMixin`. Native `Rapier3D_removeSubLevel` deletes octrees/bodies/ImpulseJoints without cleaning Sable's Rust `scene.joints` / `scene.ropes` tables, causing immediate FFI aborts on coupled sub-levels or subsequent plot chunk uploads.
  - Changed `freezeVoidSubLevels` default to `false` (deferring to Sable's native `sub_level_remove_min` cleanup); when explicitly enabled, it now performs a non-destructive soft freeze (velocity reset + actor skip) while keeping the Rapier rigid body registered and valid.
  - Hardened `RapierPhysicsPipelineGuardMixin` with 4 previously unguarded JNI entry points (`handleChunkSectionAddition`, `handleBlockChange`, `addConstraint`, `add(KinematicContraption)`) and added `RapierRopeHandleGuardMixin` for `RapierRopeHandle#setAttachment`.
  - Updated `/sableguard status` and `/sableguard reload` to report `freezeVoidSubLevels`, `voidFreezeDepthBelowMinY`, and `holdingThrashBackoffEnabled`.

## [1.2.2] - 2026-12-13

### Added
- **Void-fallen SubLevel physics freeze (`ServerSubLevelGuardMixin`)**: Automatically resets velocity (`pipeline.resetVelocity`) and skips `prePhysicsTick` once a `ServerSubLevel`'s bounding box falls below `level.getMinBuildHeight() - voidFreezeDepthBelowMinY` (default `32.0`, i.e., `Y < -96` in the Overworld), stopping perpetual void physics thrashing with zero SubLevel data loss. Hot-reloadable via `freezeVoidSubLevels` and `voidFreezeDepthBelowMinY` in `[lifecycleGuard]`.
- **SubLevel holding-chunk load/unload thrash backoff (`HoldingThrashGuard`, `SubLevelHoldingChunkGuardMixin`, `SubLevelHoldingChunkMapGuardMixin`)**: Tracks per-SubLevel rapid unload cycles (`>= 3` unloads within 30 seconds) and consecutive holding-load failures in a bounded-LRU (1,024 entries), applying exponential reload cooldown (`10s → 20s → 40s → 80s → 120s`) directly at `SubLevelHoldingChunk#canLoadSubLevel` so deferred SubLevels remain safely preserved in `loadedHoldingSubLevels` with zero data loss. Hot-reloadable via `holdingThrashBackoffEnabled` in `[lifecycleGuard]`.
- **Diagnostics & command counters**: Added `voidSubLevelFreezes` and `holdingThrashDefers` counters to `GuardDiagnostics` and `/sableguard status`.

## [1.2.1] - 2026-12-11

### Performance
- **`BoundTickingBlockEntityGuardMixin` O(1) non-plot fast-path**: Caches a single-byte `plotRegionState` on `LevelChunk$BoundTickingBlockEntity` (`SubLevelContainer`'s plot bounds are immutable `final` fields and a `BoundTickingBlockEntity`'s owning chunk never moves). Normal overworld/nether/end BlockEntities skip `SubLevelContainer.getContainer()` + `inBounds()` after their first tick, reducing guard overhead on ~20,000+ active BlockEntities by ~98% (`0.725 ms/t` → `0.015 ms/t` in live production Spark profiling) while keeping identical per-tick plot lifecycle protection for all Sable sub-level BlockEntities.

## [1.2.0] - 2026-12-10

### Changed
- Prepared initial public open-source release under **GNU GPL-3.0** (`GPL-3.0-only`) maintained by **Cerdavia Team**.
- Migrated Java package namespace to `dev.cerdavia.sableserverguard` (keeping `modId = "sable_server_guard"`, `/sableguard` commands, and `config/sable_server_guard.toml` fully backward-compatible).
- Reorganized Mixins into clear feature subpackages (`lifecycle`, `chunk`, `item`, `collision`, `optional`).
- Switched `compileOnly` dependencies to RyanHCode's public Maven repository (`https://maven.ryanhcode.dev/releases`) so standard `./gradlew test build` works out of the box with no bundled third-party JARs.
- Added dedicated `[chunkLeakGuard]` configuration section (default `enabled = true`).
- Moved non-Sable safeguards (`Art of Forging` `DragonMistEffectGuardMixin` and per-chunk `AreaEffectCloudGuard`) into a dedicated `[optionalGuards]` section with opt-in defaults (`false`) and configurable `maxAreaEffectCloudsPerChunk` (`[4..1024]`, default `32`).
- Added English & Chinese READMEs, `.gitignore`, official `LICENSE`, and GitHub Actions CI workflow.

## [1.1.3] - 2026-12-09

### Added
- Added optional `DragonMistEffectGuardMixin` to prevent indirect/cloud-damage recursion in `Art of Forging`.
- Added `AreaEffectCloudGuard` with an O(1) per-chunk live/disk-load ceiling.

## [1.1.2] - 2026-12-08

### Added
- Added `NonLoadingChunkAccess` zero-ticket chunk read helpers using main-thread `ServerChunkCache.getChunkNow`.
- Added `SimulatedLodestoneChunkGuardMixin`, `CreateControlledContraptionChunkGuardMixin`, and `AeronauticsPropellerChunkGuardMixin` to eliminate perpetual `Ticket[unknown 33]` (`23x23 = 529`-chunk) leaks and off-thread physics-to-main-thread stalls.

## [1.1.1] - 2026-12-04

### Added
- Added `RigidBodyHandleGuardMixin`, `ActiveSableCompanionGuardMixin`, and `LaunchedPlungerEntityGuardMixin` to prevent mid-tick crashes on removed SubLevel rigid bodies.

## [1.1.0] - 2026-12-03

### Added
- Added `SubLevelCollisionPruneMixin` (exact `LevelPlot` / `PlotChunkHolder` swept-box pruning + `maxLocalBlockScanVolume` cap, auto-yielding to `SableBetterTPS`).
- Added `SubLevelCollisionEntryGuardMixin` (`NaN`/`Infinity` motion sanitization, `maxMotionSpeed` circuit breaker, and hot-reloadable `skipPrimedTntSubLevelCollision` toggle).

## [1.0.0] - 2026-11

### Added
- Initial consolidated server-side Sable 2.0.x lifecycle crash guard and `ItemEntity` collision isolation with zero `@Overwrite`/`@Redirect`, bounded diagnostics, `/sableguard` commands, and `SableBetterTPS` coexistence.
