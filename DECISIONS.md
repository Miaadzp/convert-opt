# Approved Architecture and Engineering Decisions

This document records project-owner-approved decisions. Proposals and unresolved compatibility questions are explicitly identified as such.

## 1. Architecture principles

1. Use a central database while preserving independent logical ownership.
2. Every database table has exactly one owning module.
3. Feature modules must not depend on other feature modules.
4. Engines do not call APIs, Room, or UI directly.
5. Domain logic is independent of Android and of the storage technology.
6. Repository contracts are defined independently of Room. Room is the Android storage implementation; a desktop target will provide its own storage implementation.
7. Receiving market data, persisting raw data, and sampling analytical engines are separate operations.
8. Keep Raw, Derived, and Analytics data categories distinct.
9. Prefer replaceable modules and explicit contracts/adapters over feature-to-feature coupling.

The proposed future `domain` and `data` modules are an architectural plan, not yet an implementation authorization. Their creation and any Gradle/module changes require separate approval.

## 2. Data ownership

| Data | Logical owner |
|---|---|
| Instruments and base market data | Market Data |
| Live snapshots and order-book data | Market Data |
| Closing prices and ClientType data | Market Data |
| Flow analytical outputs and history | Flow |
| Smart analytical outputs and history | Smart |
| Dataset and archive management | History / Archive |

Flow and Smart must not write into one shared analytical table:

- `FlowMinuteBucket` is owned by Flow.
- `SmartMinuteBucket` is owned by Smart.

A repository/DAO operation for one engine must not overwrite the other engine's records or columns.

## 3. Persistence policy

- Keep the live market snapshot in memory.
- Do not permanently store complete raw API JSON responses or a full persistent market-snapshot archive at this stage.
- Keep the design open to future selective raw-data storage.
- Persist Flow and Smart analytical minute-bucket outputs.
- Retain the latest 20 trading dates that actually contain data.
- Archive data must be versioned and validated.
- Removing a symbol from the watchlist must not delete its already-recorded analytical history.
- Tab visibility or display switches must not delete or suppress engine sampling.

## 4. Shared market-data receiving

The shared receiver supplies one common market snapshot per symbol per receiver turn. Flow and Smart consume that shared snapshot; they must not independently request BestLimits or ClosingPrice.

The Stage 1 shared receiver obtains:

- `BestLimits/{insCode}`
- `ClosingPrice/GetClosingPriceInfo/{insCode}`
- `Instrument/GetInstrumentInfo/{insCode}`

The Smart engine additionally needs ClientType when a Smart cycle is due:

- `ClientType/GetClientType/{insCode}/1/0`

ClientType is optional to the shared snapshot: a ClientType failure must not invalidate the three-request shared snapshot or stop Queue processing.

### Five-level order-book model

Keep the existing `BestLimit1` model and its L1 contract unchanged for Queue:

- `bidPrice`
- `bidQty`
- `askPrice`
- `askQty`

Add a separate five-level representation for the analytical engines. Parse a BestLimits response once and derive both the existing L1 value and the five-level representation from it.

The five-level response uses the `bestLimits` array, ordered by `number` (with array order as fallback). Relevant fields:

- Bid quantity: `qTitMeDem`
- Bid order count: `zOrdMeDem`
- Bid price: `pMeDem`
- Ask price: `pMeOf`
- Ask order count: `zOrdMeOf`
- Ask quantity: `qTitMeOf`

Depth totals are the sum of the five bid quantities and the five ask quantities.

The ClosingPrice parser uses `closingPriceInfo`, including `qTotTran5J` for traded volume and `pDrCotVal` for price, falling back to `pClosing` when needed.

ClientType fields used by the Smart calculation include:

- `buy_I_Volume`, `sell_I_Volume`
- `buy_N_Volume`, `sell_N_Volume`
- `buy_CountI`, `sell_CountI`
- `buy_CountN`, `sell_CountN`
- `buy_DDD_Volume`, `sell_DDD_Volume`
- `buy_CountDDD`, `sell_CountDDD`

## 5. Monitoring lifecycle and scheduling

- `monitoringEnabled` controls the shared receiver and all three consumers: Queue, Flow, and Smart.
- When monitoring is off, receiving and all three consumers stop.
- When monitoring is on, Flow and Smart engines run according to their own intervals, regardless of active tabs or display switches.
- Do not add an automatic checkbox.
- Queue refresh remains fixed at 10 seconds.
- Flow short-term interval: default 10 seconds; configurable from 5 to 120 seconds.
- Smart short-term interval: default 15 seconds; configurable from 10 to 120 seconds.
- Use a monotonic clock such as `SystemClock.elapsedRealtime()` for interval scheduling.
- Use one serial polling/scheduling loop and prevent overlapping cycles.
- For each due turn, determine which consumers are due, receive the shared market snapshot once per symbol, and deliver it to the due consumers.
- Request ClientType only when Smart is due.
- Coalesce missed intervals into one next cycle; do not launch a catch-up burst.
- Actual cadence cannot be faster than the duration of a complete network/persistence cycle.
- Preserve the existing failed-symbol retry policy unless separately approved: 10-second retry during the first five minutes of an outage, then 30 seconds. A configured 5-second healthy-symbol interval does not override this failure backoff.
- The existing Semaphore(15) is a concurrency limit, not a symbol-count limit. Do not introduce an 18- or 14-symbol cap.

## 6. Version 2.9 short-term algorithm compatibility

Stage 2 must preserve the short-term behavior of `option-chain-smart-v2.9.html`. This includes the following sampling and bucket rules:

- Flow and Smart have separate computational state and separate output buckets.
- Each engine records its own valid price sample on every engine invocation, not only when a signal crosses its threshold.
- If both engines run for a shared market turn, both record a sample. Equal prices or identical snapshot contents are not grounds for deduplication.
- Each engine's `pSum` and `pN` are updated for every valid sample.
- `pLast` is updated only when the observation timestamp is not older than the currently stored `pLastAtMs`. Capture the observation timestamp before persistence so out-of-order database transaction completion cannot move the last price backward in time.
- Positive and negative signals are counted on every qualifying sample, not deduplicated as unique events.
- The selling-side strength is stored as an absolute positive value.
- Preserve the first timestamp recorded for each direction in a minute bucket.
- Flow and Smart each retain their own price-sample fields in their own table. When both run, the combined sample count across the two tables reflects two engine samples.
- The Flow calculation retains its 2.9 short-term logic, including the 15-second, 70-second, and 320-second windows and its existing score/bias thresholds. The multi-level OFI value is calculated as in 2.9; it must not be newly inserted into the score where 2.9 did not use it.
- The Smart calculation retains its 2.9 short-term inputs and scoring behavior, including ClientType-derived values and its existing score/bias thresholds.
- Engine computational memory resets at the start of each trading day; persisted minute buckets remain available for history.

Do not silently change sample counts, averages, signal counts, timestamps, score composition, or thresholds. Any such change requires separate approval.

## 7. Minute buckets and archive boundary

- Stage 2 persists short-term Flow and Smart minute-bucket outputs.
- Stage 2 does not build the minute-block UI, archive UI, final table, switches, or time-block UI.
- Do not implement the middle-term functions `pushMidSample`, `scoreFlowMid`, or `scoreSmartMid` in Stage 2.
- The later archive stage is expected to read the persisted buckets rather than rerun the engines.
- Keep the latest 20 trading dates with data, not the latest 20 calendar dates.
- Use Jalali trading dates for the archive.
- A later archive must retain symbols recorded on a date even if those symbols are subsequently removed from the watchlist.
- Each new trading day's engine computational memory starts from zero.

## 8. Market-hours rule

The approved final market window for the current monitoring implementation is Tehran time:

- Start: 08:44 inclusive.
- End: before 12:32 (that is, through 12:31).
- Trading days: Saturday through Wednesday, subject to official holidays.

The market-hours gate was temporarily removed from `DataSyncService.kt` and `MonitorDataStore.kt` for diagnosis. That is a temporary test state. Do not treat it as the final rule. Restore the approved market-hours behavior before Stage 2 is declared final; do not alter this diagnostic state during Stage 2 work unless separately approved.

## 9. Stage 2 scope exclusions

Unless separately approved, Stage 2 must not:

- Change Queue, alert, watchlist, market-cycle, official-calendar, or SSL behavior.
- Add a second BestLimits or ClosingPrice request path for Flow or Smart.
- Add an 18-symbol or 14-symbol cap.
- Add an automatic checkbox.
- Implement middle-term engines.
- Build archive, minute-block, final-table, switch, or time-block UI.
- Add automated tests or test dependencies.
