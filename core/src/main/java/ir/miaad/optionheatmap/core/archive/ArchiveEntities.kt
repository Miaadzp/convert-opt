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
