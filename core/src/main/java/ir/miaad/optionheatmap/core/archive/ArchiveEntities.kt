package ir.miaad.optionheatmap.core.archive

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "archive_days",
    indices = [Index(value = ["gregorian_epoch_day"])]
)
data class ArchiveDayEntity(
    @PrimaryKey
    @ColumnInfo(name = "day_key")
    val dayKey: String,
    @ColumnInfo(name = "gregorian_epoch_day")
    val gregorianEpochDay: Long,
    @ColumnInfo(name = "day_state")
    val state: String,
    @ColumnInfo(name = "first_data_at_ms")
    val firstDataAtMs: Long,
    @ColumnInfo(name = "last_data_at_ms")
    val lastDataAtMs: Long,
    @ColumnInfo(name = "block_format_version")
    val blockFormatVersion: Int = 1
)

@Entity(
    tableName = "archive_symbols",
    primaryKeys = ["day_key", "ins_code"],
    foreignKeys = [
        ForeignKey(
            entity = ArchiveDayEntity::class,
            parentColumns = ["day_key"],
            childColumns = ["day_key"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["ins_code"])]
)
data class ArchiveSymbolEntity(
    @ColumnInfo(name = "day_key")
    val dayKey: String,
    @ColumnInfo(name = "ins_code")
    val insCode: String,
    val symbol: String,
    @ColumnInfo(name = "full_name")
    val fullName: String?,
    @ColumnInfo(name = "order_index")
    val orderIndex: Int?
)

@Entity(
    tableName = "archive_engine_minutes",
    primaryKeys = ["day_key", "ins_code", "engine_type", "minute_index"],
    foreignKeys = [
        ForeignKey(
            entity = ArchiveSymbolEntity::class,
            parentColumns = ["day_key", "ins_code"],
            childColumns = ["day_key", "ins_code"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["day_key", "engine_type"])]
)
data class ArchiveEngineMinuteEntity(
    @ColumnInfo(name = "day_key")
    val dayKey: String,
    @ColumnInfo(name = "ins_code")
    val insCode: String,
    @ColumnInfo(name = "engine_type")
    val engineType: String,
    @ColumnInfo(name = "minute_index")
    val minuteIndex: Int,
    @ColumnInfo(name = "buy_max_score")
    val buyMaxScore: Double,
    @ColumnInfo(name = "sell_max_abs_score")
    val sellMaxAbsScore: Double,
    @ColumnInfo(name = "buy_count")
    val buyCount: Long,
    @ColumnInfo(name = "sell_count")
    val sellCount: Long,
    @ColumnInfo(name = "first_buy_at_ms")
    val firstBuyAtMs: Long?,
    @ColumnInfo(name = "first_sell_at_ms")
    val firstSellAtMs: Long?,
    @ColumnInfo(name = "price_sum")
    val priceSum: Double,
    @ColumnInfo(name = "price_count")
    val priceCount: Long,
    @ColumnInfo(name = "first_price")
    val firstPrice: Double?,
    @ColumnInfo(name = "first_price_at_ms")
    val firstPriceAtMs: Long?,
    @ColumnInfo(name = "last_price")
    val lastPrice: Double?,
    @ColumnInfo(name = "last_price_at_ms")
    val lastPriceAtMs: Long?,
    @ColumnInfo(name = "min_price")
    val minPrice: Double?,
    @ColumnInfo(name = "max_price")
    val maxPrice: Double?
)

@Entity(
    tableName = "archive_observation_receipts",
    foreignKeys = [
        ForeignKey(
            entity = ArchiveDayEntity::class,
            parentColumns = ["day_key"],
            childColumns = ["day_key"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["day_key", "ins_code", "engine_type", "minute_index"])
    ]
)
data class ArchiveObservationReceiptEntity(
    @PrimaryKey
    @ColumnInfo(name = "observation_id")
    val observationId: String,
    @ColumnInfo(name = "day_key")
    val dayKey: String,
    @ColumnInfo(name = "ins_code")
    val insCode: String,
    @ColumnInfo(name = "engine_type")
    val engineType: String,
    @ColumnInfo(name = "minute_index")
    val minuteIndex: Int,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long,
    val score: Double,
    val bias: String,
    val price: Double,
    val symbol: String
)

/**
 * One physical table, partitioned by engine_type into four independent durable queues.
 * A queue row is removed only in the same transaction that commits its receipt and aggregate.
 */
@Entity(
    tableName = "archive_outbox",
    indices = [
        Index(value = ["observation_id"], unique = true),
        Index(value = ["engine_type", "queue_id"])
    ]
)
data class ArchiveOutboxEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "queue_id")
    val queueId: Long = 0,
    @ColumnInfo(name = "observation_id")
    val observationId: String,
    @ColumnInfo(name = "engine_type")
    val engineType: String,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long,
    val score: Double,
    val bias: String,
    val price: Double,
    val symbol: String,
    @ColumnInfo(name = "ins_code")
    val insCode: String,
    @ColumnInfo(name = "day_key")
    val dayKey: String,
    @ColumnInfo(name = "gregorian_epoch_day")
    val gregorianEpochDay: Long,
    @ColumnInfo(name = "minute_index")
    val minuteIndex: Int,
    @ColumnInfo(name = "full_name")
    val fullName: String?,
    @ColumnInfo(name = "order_index")
    val orderIndex: Int?,
    @ColumnInfo(name = "queued_at_ms")
    val queuedAtMs: Long,
    @ColumnInfo(name = "payload_size_bytes", defaultValue = "0")
    val payloadSizeBytes: Long
)

/**
 * Durable loss ledger for capacity-driven Outbox eviction.
 * One row is written per EngineType represented in a deleted batch.
 */
@Entity(
    tableName = "archive_outbox_eviction_audit",
    primaryKeys = ["batch_id", "engine_type"],
    indices = [Index(value = ["deleted_at_ms"])]
)
data class ArchiveOutboxEvictionAuditEntity(
    @ColumnInfo(name = "batch_id")
    val batchId: String,
    @ColumnInfo(name = "engine_type")
    val engineType: String,
    @ColumnInfo(name = "deleted_count")
    val deletedCount: Int,
    /** Distinct symbols separated by newline. */
    val symbols: String,
    @ColumnInfo(name = "ins_codes")
    val insCodes: String,
    @ColumnInfo(name = "first_timestamp_ms")
    val firstTimestampMs: Long,
    @ColumnInfo(name = "last_timestamp_ms")
    val lastTimestampMs: Long,
    @ColumnInfo(name = "deleted_bytes")
    val deletedBytes: Long,
    @ColumnInfo(name = "deleted_at_ms")
    val deletedAtMs: Long
)


/**
 * Latest durable market snapshot for one instrument. Scalar market and analysis
 * values are deliberately stored in typed columns for filtering and querying.
 */
@Entity(
    tableName = "monitor_symbol_snapshots",
    indices = [Index(value = ["symbol"])]
)
data class MonitorSymbolSnapshotEntity(
    @PrimaryKey
    @ColumnInfo(name = "ins_code")
    val insCode: String,
    val symbol: String,
    @ColumnInfo(name = "price_last_trade")
    val priceLastTrade: Double?,
    @ColumnInfo(name = "price_yesterday")
    val priceYesterday: Double?,
    @ColumnInfo(name = "price_total_volume")
    val priceTotalVolume: Double?,
    @ColumnInfo(name = "price_c_etaval")
    val priceCEtaval: String?,
    @ColumnInfo(name = "price_last_trade_at_ms")
    val priceLastTradeAtMs: Long?,
    @ColumnInfo(name = "best_bid_price")
    val bestBidPrice: Double?,
    @ColumnInfo(name = "best_bid_qty")
    val bestBidQty: Double?,
    @ColumnInfo(name = "best_ask_price")
    val bestAskPrice: Double?,
    @ColumnInfo(name = "best_ask_qty")
    val bestAskQty: Double?,
    @ColumnInfo(name = "limits_max_price")
    val limitsMaxPrice: Double?,
    @ColumnInfo(name = "limits_min_price")
    val limitsMinPrice: Double?,
    @ColumnInfo(name = "result_side")
    val resultSide: String?,
    @ColumnInfo(name = "result_queue_volume")
    val resultQueueVolume: Double?,
    @ColumnInfo(name = "result_queue_change_pct")
    val resultQueueChangePct: Double?,
    @ColumnInfo(name = "result_volume_multiple")
    val resultVolumeMultiple: Double?,
    @ColumnInfo(name = "search_health_status")
    val searchHealthStatus: String,
    @ColumnInfo(name = "search_health_last_success_ms")
    val searchHealthLastSuccessMs: Long?,
    @ColumnInfo(name = "search_health_message")
    val searchHealthMessage: String?,
    @ColumnInfo(name = "info_health_status")
    val infoHealthStatus: String,
    @ColumnInfo(name = "info_health_last_success_ms")
    val infoHealthLastSuccessMs: Long?,
    @ColumnInfo(name = "info_health_message")
    val infoHealthMessage: String?,
    @ColumnInfo(name = "price_health_status")
    val priceHealthStatus: String,
    @ColumnInfo(name = "price_health_last_success_ms")
    val priceHealthLastSuccessMs: Long?,
    @ColumnInfo(name = "price_health_message")
    val priceHealthMessage: String?,
    @ColumnInfo(name = "best_health_status")
    val bestHealthStatus: String,
    @ColumnInfo(name = "best_health_last_success_ms")
    val bestHealthLastSuccessMs: Long?,
    @ColumnInfo(name = "best_health_message")
    val bestHealthMessage: String?,
    @ColumnInfo(name = "last_complete_cycle_ms")
    val lastCompleteCycleMs: Long?,
    @ColumnInfo(name = "level_1_present")
    val level1Present: Boolean,
    @ColumnInfo(name = "level_1_number")
    val level1Number: Int?,
    @ColumnInfo(name = "level_1_bid_price")
    val level1BidPrice: Double?,
    @ColumnInfo(name = "level_1_bid_qty")
    val level1BidQty: Double?,
    @ColumnInfo(name = "level_1_bid_order_count")
    val level1BidOrderCount: Double?,
    @ColumnInfo(name = "level_1_ask_price")
    val level1AskPrice: Double?,
    @ColumnInfo(name = "level_1_ask_qty")
    val level1AskQty: Double?,
    @ColumnInfo(name = "level_1_ask_order_count")
    val level1AskOrderCount: Double?,
    @ColumnInfo(name = "level_2_present")
    val level2Present: Boolean,
    @ColumnInfo(name = "level_2_number")
    val level2Number: Int?,
    @ColumnInfo(name = "level_2_bid_price")
    val level2BidPrice: Double?,
    @ColumnInfo(name = "level_2_bid_qty")
    val level2BidQty: Double?,
    @ColumnInfo(name = "level_2_bid_order_count")
    val level2BidOrderCount: Double?,
    @ColumnInfo(name = "level_2_ask_price")
    val level2AskPrice: Double?,
    @ColumnInfo(name = "level_2_ask_qty")
    val level2AskQty: Double?,
    @ColumnInfo(name = "level_2_ask_order_count")
    val level2AskOrderCount: Double?,
    @ColumnInfo(name = "level_3_present")
    val level3Present: Boolean,
    @ColumnInfo(name = "level_3_number")
    val level3Number: Int?,
    @ColumnInfo(name = "level_3_bid_price")
    val level3BidPrice: Double?,
    @ColumnInfo(name = "level_3_bid_qty")
    val level3BidQty: Double?,
    @ColumnInfo(name = "level_3_bid_order_count")
    val level3BidOrderCount: Double?,
    @ColumnInfo(name = "level_3_ask_price")
    val level3AskPrice: Double?,
    @ColumnInfo(name = "level_3_ask_qty")
    val level3AskQty: Double?,
    @ColumnInfo(name = "level_3_ask_order_count")
    val level3AskOrderCount: Double?,
    @ColumnInfo(name = "level_4_present")
    val level4Present: Boolean,
    @ColumnInfo(name = "level_4_number")
    val level4Number: Int?,
    @ColumnInfo(name = "level_4_bid_price")
    val level4BidPrice: Double?,
    @ColumnInfo(name = "level_4_bid_qty")
    val level4BidQty: Double?,
    @ColumnInfo(name = "level_4_bid_order_count")
    val level4BidOrderCount: Double?,
    @ColumnInfo(name = "level_4_ask_price")
    val level4AskPrice: Double?,
    @ColumnInfo(name = "level_4_ask_qty")
    val level4AskQty: Double?,
    @ColumnInfo(name = "level_4_ask_order_count")
    val level4AskOrderCount: Double?,
    @ColumnInfo(name = "level_5_present")
    val level5Present: Boolean,
    @ColumnInfo(name = "level_5_number")
    val level5Number: Int?,
    @ColumnInfo(name = "level_5_bid_price")
    val level5BidPrice: Double?,
    @ColumnInfo(name = "level_5_bid_qty")
    val level5BidQty: Double?,
    @ColumnInfo(name = "level_5_bid_order_count")
    val level5BidOrderCount: Double?,
    @ColumnInfo(name = "level_5_ask_price")
    val level5AskPrice: Double?,
    @ColumnInfo(name = "level_5_ask_qty")
    val level5AskQty: Double?,
    @ColumnInfo(name = "level_5_ask_order_count")
    val level5AskOrderCount: Double?
)

@Entity(
    tableName = "monitor_symbol_spark_points",
    primaryKeys = ["ins_code", "timestamp_ms"],
    foreignKeys = [
        ForeignKey(
            entity = MonitorSymbolSnapshotEntity::class,
            parentColumns = ["ins_code"],
            childColumns = ["ins_code"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["ins_code", "timestamp_ms"])]
)
data class MonitorSymbolSparkPointEntity(
    @ColumnInfo(name = "ins_code")
    val insCode: String,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long,
    @ColumnInfo(name = "queue_volume")
    val queueVolume: Double
)

@Entity(
    tableName = "monitor_symbol_alerts",
    primaryKeys = ["ins_code", "alert_time_ms", "alert_kind"],
    foreignKeys = [
        ForeignKey(
            entity = MonitorSymbolSnapshotEntity::class,
            parentColumns = ["ins_code"],
            childColumns = ["ins_code"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["ins_code", "alert_time_ms"])]
)
data class MonitorSymbolAlertEntity(
    @ColumnInfo(name = "ins_code")
    val insCode: String,
    @ColumnInfo(name = "alert_time_ms")
    val alertTimeMs: Long,
    @ColumnInfo(name = "alert_kind")
    val alertKind: String,
    @ColumnInfo(name = "alert_text")
    val alertText: String,
    @ColumnInfo(name = "alert_code")
    val alertCode: String
)

@Entity(
    tableName = "monitor_alert_history",
    indices = [Index(value = ["gregorian_epoch_day"]), Index(value = ["timestamp_ms"])]
)
data class MonitorAlertHistoryEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "gregorian_epoch_day") val gregorianEpochDay: Long,
    @ColumnInfo(name = "symbol") val symbol: String,
    @ColumnInfo(name = "alert_kind") val alertKind: String,
    @ColumnInfo(name = "alert_text") val alertText: String,
    @ColumnInfo(name = "alert_code") val alertCode: String
)

data class AlertHistoryDay(
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "gregorian_epoch_day") val gregorianEpochDay: Long
)

