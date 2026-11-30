# Project Status

**Last updated:** 2026-12-01  
**Repository:** `Miaadzp/convert-opt`  
**Working branch:** `lewis`  
**Baseline commit checked:** `09b1c3b432735a59aa6c64424d9a16d7315e4367`

This is a point-in-time status record. Re-check the branch and source before relying on it for later implementation.

## 1. Current stage

**Stage 2: design and preparation only. Implementation has not been approved.**

The project owner has approved creation of these three root-level documents:

- `AGENTS.md`
- `DECISIONS.md`
- `STATUS.md`

The proposed Stage 2 implementation file list is only an initial plan. It is not authorization to create or modify those files, Gradle configuration, dependencies, or modules.

No Stage 2 code, Room database, KSP configuration, new module, or Stage 2 UI is authorized by the documentation approval.

## 2. Existing project structure observed during the latest review

The project is a native Kotlin + Jetpack Compose Android application. The reviewed modules were:

- `app`
- `core`
- `feature-monitor-option`
- `feature-flow-smart`

The proposed `domain` and `data` modules have not been created as part of Stage 2.

During the review, Flow/Smart screen source files were not found at the expected paths in `feature-flow-smart`. Re-inspect the module before implementation rather than assuming a screen or contract exists.

## 3. Stage 1 baseline and diagnostic state

The Stage 1 shared market-data receiver is the intended common source for Queue, Flow, and Smart market snapshots. It fetches BestLimits, ClosingPrice, and Instrument information per symbol.

The existing Queue L1 model/behavior must remain compatible.

**Important temporary diagnostic condition:** the market-hours gates were removed in commit `09b1c3b432735a59aa6c64424d9a16d7315e4367` from:

- `core/src/main/java/ir/miaad/optionheatmap/core/service/DataSyncService.kt`
- `core/src/main/java/ir/miaad/optionheatmap/core/monitor/MonitorDataStore.kt`

This was done temporarily to diagnose whether market-hours gating explained the absence of requests outside trading hours. It is not the approved final behavior. The final rule remains 08:44 inclusive through 12:31 Tehran time, Saturday–Wednesday, excluding official holidays. Restore the gate before Stage 2 is considered final. Do not change this diagnostic state during Stage 2 implementation without separate approval.

## 4. Stage 2 decisions already settled

- Flow and Smart are independent short-term engines with independent refresh intervals.
- Queue remains on its fixed 10-second interval.
- The shared receiver supplies one common snapshot per symbol per receiver turn; Flow and Smart do not duplicate BestLimits or ClosingPrice requests.
- ClientType is requested only when Smart is due and does not invalidate the shared snapshot or Queue on failure.
- Keep Queue's existing `BestLimit1` contract unchanged; add a separate five-level model for analytical use.
- Flow and Smart write to separate minute-bucket tables, each owned by its respective module.
- Each engine records its own price sample on every valid invocation, including when both engines process the same shared snapshot.
- Preserve version 2.9 short-term scoring and bucket semantics.
- Persist short-term buckets now; archive and minute-block UI are later-stage work.
- Retain the latest 20 trading dates that contain data.
- No middle-term engines, archive UI, final table, display switches, or automatic checkbox in Stage 2.
- No automated tests or test dependencies unless explicitly requested.
- `monitoringEnabled` controls the shared receiver and all three consumers.

See `DECISIONS.md` for the detailed approved rules.

## 5. Dependency and build verification notes

The earlier project review identified these candidate compatibility points:

- The existing Gradle/Android/Kotlin baseline had a reported successful `assembleDebug` workflow run (`46457960296`).
- That historical report is not a fresh verification of the current branch. During this documentation update, the GitHub status lookup returned no status entries for the baseline commit.
- Room/KSP has not been verified by running the Room annotation processor in this repository.
- The reviewed Kotlin Gradle Plugin / AGP / Gradle combination was outside the published fully-supported compatibility matrix cited in the earlier review. This is a compatibility risk to verify, not proof that the current build is broken.
- Room 2.8.5 and KSP 2.3.14 were considered candidate versions, not validated project dependencies.

Before adding Room/KSP, verify the exact versions against the actual project and run Gradle sync, the KSP task, and `assembleDebug`. Do not claim compatibility based only on version research.

## 6. Known implementation boundaries

The initial Stage 2 file list is a planning artifact only. It may change after a fresh source inspection and explicit owner approval.

Do not modify these protected areas without separate approval:

- `QueueLogic.kt`
- `AlertEngine.kt`
- `AlertCenter.kt`
- `MarketCycleStore.kt`
- `WorkCalendarRepository.kt`
- Watchlist logic
- SSL configuration

No implementation or verification beyond the documented baseline should be inferred from this file.
