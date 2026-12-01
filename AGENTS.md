# AI Contributor Instructions

These rules apply to all AI-assisted work in this repository.

## 1. Canonical project instructions — read first

**The current project-owner instruction document is the Dropbox file `/Claud.md`:**

[Open the canonical Claud.md in Dropbox](https://www.dropbox.com/scl/fi/5ute4iqpxsrj0cz7beq5m)

Before planning, reviewing, or implementing any project task:

1. Retrieve and read the latest `/Claud.md` from the connected Dropbox account. Do not rely on an old local copy or a remembered version.
2. Read `DECISIONS.md` and `STATUS.md` as supporting repository records.
3. Inspect the actual source on the target branch before relying on any status statement.

Authority and precedence:

- `Claud.md` is the authoritative source for the project owner's role, product requirements, current stage and task scope, stage sequence, approval boundaries, execution responsibilities, and reporting expectations.
- This `AGENTS.md` supplies repository-level engineering safeguards and workflow rules. Where it conflicts with `Claud.md` on the topics above, `Claud.md` takes precedence.
- `DECISIONS.md` records approved technical and architectural decisions. Continue to follow those decisions unless `Claud.md` or a later explicit project-owner decision changes them.
- `STATUS.md` is a dated snapshot, not an authority for current scope or permission. Its stage and approval statements may be stale; verify against `Claud.md` and the current branch.
- If the Dropbox canonical document cannot be accessed, report that limitation and do not fall back to conflicting older approval instructions in repository documents.

## 2. Architecture constraints

- Keep feature modules independent of one another. A feature must not depend directly on another feature.
- Engines must not call network APIs, Room/database implementations, or UI code directly.
- Keep domain logic independent of Android and of the concrete storage technology.
- Repository contracts belong at the domain boundary; Room is an Android data-layer implementation. A future desktop target must be able to provide its own storage implementation.
- Use one central database where appropriate, while preserving independent logical ownership: each table has exactly one owning module.
- Keep raw market data, derived data, and analytical outputs as distinct data categories.
- Separate receiving market data, persisting raw data, and sampling analytical engines; they are not one operation.

## 3. Market monitoring and compatibility safeguards

- The shared market-data receiver is the single source of the common market snapshot. Do not add duplicate BestLimits or ClosingPrice requests in Flow or Smart.
- Preserve the existing queue model and its `BestLimit1` contract. Extend the data model separately for five-level depth; do not break or repurpose the queue's L1 fields.
- Queue refresh remains fixed at 10 seconds unless separately approved.
- Do not introduce an 18-symbol or 14-symbol cap.
- `monitoringEnabled` controls the shared receiver and all three consumers (Queue, Flow, Smart). When disabled, receiving and all three consumers stop. When enabled, Flow and Smart processing must not depend on which tab is visible or on display switches.
- Flow and Smart use independent refresh intervals. Do not add an automatic checkbox.
- ClientType is an additional Smart input only when Smart is due; its failure must not invalidate the shared market snapshot or Queue processing.
- Do not modify the existing queue, alert, market-cycle, calendar, watchlist, or SSL behavior outside the currently approved task scope.

## 4. Stage and scope control

- Follow the current stage sequence and exact task scope in the latest `Claud.md`. Do not infer the active stage from an old `STATUS.md` entry.
- The detailed Stage 2 technical boundaries in `DECISIONS.md` remain applicable if and when Stage 2 is the active approved task.
- Unless a later explicit project-owner approval changes them, Stage 2 excludes middle-term engines and functions such as `pushMidSample`, `scoreFlowMid`, and `scoreSmartMid`; minute-block/archive/final-table/switch/time-block UI; and automated tests or test dependencies.
- Persist short-term Flow and Smart bucket outputs according to their approved ownership and retention rules. Each engine owns and updates only its own table.
- Do not delete bucket history merely because a symbol is removed from the watchlist or a tab/display switch changes.
- Retain the latest 20 trading dates that contain data, not merely the latest 20 calendar days.

## 5. Protected files and behaviors

Do not modify the following without separate explicit approval:

- `QueueLogic.kt`
- `AlertEngine.kt`
- `AlertCenter.kt`
- `MarketCycleStore.kt`
- `WorkCalendarRepository.kt`
- Existing watchlist logic
- SSL configuration

The market-hours gate was temporarily removed for diagnosis in `DataSyncService.kt` and `MonitorDataStore.kt`. This is a temporary diagnostic state, not the final product rule. The approved final market window is 08:44 inclusive to before 12:32 Tehran time, Saturday through Wednesday, excluding official holidays. Restore the approved market-hours behavior before the relevant monitoring stage is considered final. Do not alter the diagnostic state outside the approved task scope.

## 6. Implementation and verification

- Follow the execution and approval rules in `Claud.md`. Routine implementation choices within the approved scope do not require repeated per-file approval.
- Inspect the current branch, working state, and relevant files before editing. Change only what is needed for the approved task.
- Review the actual Diff after editing and run the relevant available checks.
- Distinguish source inspection, implementation, compilation/build, CI, and real-device testing. They are different levels of evidence.
- Never claim a task, test, build, migration, or device check succeeded unless the corresponding result was observed.
- Report the exact branch and commit used for verification.
- If a check was not run or its result is unavailable, say so plainly.
- Do not add automated tests or test dependencies unless the project owner explicitly approves them.
- Commit, push, create PRs, and merge only in accordance with the explicit permissions and repository rules described in `Claud.md`. Do not infer permission for one Git operation from permission for another.

## 7. Project team structure and responsibilities

The project uses the following role separation. This is the required operating model for every implementation stage:

### ATLAS — Technical Lead / Project Manager
- Owns technical management and oversight of the whole project.
- Converts the approved product scope into bounded, actionable work packages.
- Selects task ownership, sequences dependencies, coordinates the agents, and prevents conflicting edits.
- Makes routine technical decisions within the approved architecture and scope.
- Reviews integration, architecture, compatibility, risks, and agent deliverables.
- Tracks verification evidence and reports progress, blockers, and decisions to the project owner.
- **Must not implement product code or directly edit application/source-code files.** ATLAS may inspect code, review diffs, define interfaces, write task instructions, and update project-management documentation such as this file.
- Must never claim an agent was assigned, work was performed, or a test was run unless the corresponding tool/session/result actually confirms it.

### Agent 1 — Primary Feature Developer
- Implements the main capability assigned for the active stage.
- Works only within the assigned scope and agreed interfaces.
- Reports changed files, implementation decisions, known limitations, and verification performed.

### Agent 2 — Independent Feature Developer
- Implements a separate, independently bounded feature or subsystem.
- Does not duplicate Agent 1's work or edit overlapping files unless ATLAS explicitly coordinates the integration.
- Uses agreed contracts/interfaces and reports changed files, decisions, limitations, and verification performed.

### Agent 3 — Test, Review, and Defect-Fix Engineer
- Independently examines the work of Agents 1 and 2.
- Runs the relevant available checks and performs functional, regression, integration, and compatibility review appropriate to the task.
- Records reproducible defects with evidence and severity.
- Fixes confirmed defects in a controlled, isolated change set, then reruns the affected checks.
- Must not simply approve work based on the developer's claims; verify the actual diff and results.

### Coordination and quality gates
- ATLAS assigns work packages and explicit file/scope boundaries before implementation. Agents do not self-expand scope.
- Agent 1 and Agent 2 should work in separate branches or otherwise isolated change sets when their work can proceed independently. ATLAS coordinates shared contracts and integration.
- Agent 3 reviews the integrated candidate independently; the original implementer is not the sole reviewer of their own work.
- No agent may change product requirements, approved architecture, protected behavior, or scope without ATLAS escalating the decision to the project owner where approval is required.
- A stage is not complete merely because code has been written or committed. ATLAS closes it only after the required independent review and verification evidence are available; unavailable device/API checks must be reported as outstanding.
- These roles describe responsibilities, not proof that separate agent sessions are available. ATLAS must use only agents/tools that are actually available in the current environment. If one or more agents cannot be launched or accessed, ATLAS must disclose the limitation and must not pretend to have delegated the work.
