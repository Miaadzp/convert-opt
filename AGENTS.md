# AI Contributor Instructions

These rules apply to all AI-assisted work in this repository.

## Read before changing anything

1. Read `AGENTS.md`, `DECISIONS.md`, and `STATUS.md` before planning or editing.
2. Treat `DECISIONS.md` as the record of decisions explicitly approved by the project owner.
3. Treat `STATUS.md` as a dated snapshot, not as proof that an implementation or verification still exists on the current branch. Inspect the repository before relying on it.

## Approval and scope control

- A proposed file list, architecture sketch, review, or plan is not permission to implement it.
- Implement only the exact stage and scope explicitly approved by the project owner.
- Before creating or modifying files, state the exact paths and responsibilities and obtain approval unless those exact file operations have already been explicitly approved.
- Approval to create or update documentation does not authorize code, Gradle, dependency, module, workflow, or project-structure changes.
- Do not silently expand scope, refactor adjacent code, or start a later stage.
- If an implementation decision is unresolved or conflicts with an approved decision, stop and ask. Do not guess.

## Architecture constraints

- Keep feature modules independent of one another. A feature must not depend directly on another feature.
- Engines must not call network APIs, Room/database implementations, or UI code directly.
- Keep domain logic independent of Android and of the concrete storage technology.
- Repository contracts belong at the domain boundary; Room is an Android data-layer implementation. A future desktop target must be able to provide its own storage implementation.
- Use one central database where appropriate, while preserving independent logical ownership: each table has exactly one owning module.
- Keep raw market data, derived data, and analytical outputs as distinct data categories.
- Separate receiving market data, persisting raw data, and sampling analytical engines; they are not one operation.

## Market monitoring and compatibility safeguards

- The shared market-data receiver is the single source of the common market snapshot. Do not add duplicate BestLimits or ClosingPrice requests in Flow or Smart.
- Preserve the existing queue model and its `BestLimit1` contract. Extend the data model separately for five-level depth; do not break or repurpose the queue's L1 fields.
- Queue refresh remains fixed at 10 seconds unless separately approved.
- Do not introduce an 18-symbol or 14-symbol cap.
- `monitoringEnabled` controls the shared receiver and all three consumers (Queue, Flow, Smart). When disabled, receiving and all three consumers stop. When enabled, Flow and Smart processing must not depend on which tab is visible or on display switches.
- Flow and Smart use independent refresh intervals. Do not add an automatic checkbox.
- ClientType is an additional Smart input only when Smart is due; its failure must not invalidate the shared market snapshot or Queue processing.
- Do not modify the existing queue, alert, market-cycle, calendar, watchlist, or SSL behavior outside an explicitly approved scope.

## Stage 2 boundaries

Stage 2 is limited to the short-term Flow and Smart engines, their independent scheduling/settings, and persistence of their short-term minute-bucket outputs.

- Preserve the short-term behavior of version 2.9.
- Do not implement middle-term engines or functions such as `pushMidSample`, `scoreFlowMid`, or `scoreSmartMid`.
- Do not build minute-block, archive, final-table, switch, or time-block UI in Stage 2.
- Persist the short-term bucket outputs now so a later archive/UI stage can read them without recalculating the engines.
- Keep Flow and Smart minute-bucket storage separate. Each engine owns and updates only its own table.
- Do not delete bucket history merely because a symbol is removed from the watchlist or a tab/display switch changes.
- Retain the latest 20 trading dates that contain data, not merely the latest 20 calendar days.
- Do not add automated tests or test dependencies unless explicitly requested.

## Protected files and behaviors

Do not modify the following without separate explicit approval:

- `QueueLogic.kt`
- `AlertEngine.kt`
- `AlertCenter.kt`
- `MarketCycleStore.kt`
- `WorkCalendarRepository.kt`
- Existing watchlist logic
- SSL configuration

The market-hours gate was temporarily removed for diagnosis in `DataSyncService.kt` and `MonitorDataStore.kt`. This is a temporary diagnostic state, not the final product rule. Do not change it during Stage 2 implementation; restore the approved market-hours behavior before Stage 2 is considered final.

## Verification and reporting

- Distinguish source inspection, implementation, compilation/build, CI, and real-device testing. They are different levels of evidence.
- Never claim a task, test, build, migration, or device check succeeded unless the corresponding result was observed.
- Report the exact branch and commit used for verification.
- If a check was not run or its result is unavailable, say so plainly.
- Do not describe a proposed or planned file as implemented.
