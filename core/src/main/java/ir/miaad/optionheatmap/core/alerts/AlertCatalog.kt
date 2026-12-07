package ir.miaad.optionheatmap.core.alerts

import ir.miaad.optionheatmap.core.monitor.Alert
import ir.miaad.optionheatmap.core.monitor.AlertCode
import ir.miaad.optionheatmap.core.monitor.AlertKind

data class AlertDefinition(
    val code: AlertCode,
    val type: String,
    val description: String
)

/** Single source of truth for alert identifiers and their user-facing meanings. */
object AlertCatalog {
    val definitions: List<AlertDefinition> = listOf(
        AlertDefinition(AlertCode.Q1, "صف خرید", "کاهش سریع حجم صف خرید"),
        AlertDefinition(AlertCode.Q3, "صف خرید", "کاهش حجم صف خرید نسبت به اوج یک دقیقه اخیر"),
        AlertDefinition(AlertCode.Q5, "صف خرید", "پایان صف خرید"),
        AlertDefinition(AlertCode.S2, "صف فروش", "کاهش سریع حجم صف فروش"),
        AlertDefinition(AlertCode.S4, "صف فروش", "کاهش حجم صف فروش نسبت به اوج یک دقیقه اخیر"),
        AlertDefinition(AlertCode.S5, "صف فروش", "پایان صف فروش"),
        AlertDefinition(AlertCode.V5, "حجم معاملات", "افزایش سرعت حجم معاملات نسبت به میانگین قبلی")
    )

    fun definition(code: AlertCode): AlertDefinition =
        definitions.first { it.code == code }

    fun notificationText(alert: Alert): String =
        "[${alert.code.value}] ${alert.text}"

    /** Older saved history has no code field; infer the closest matching legacy code. */
    fun legacyCode(kind: AlertKind, text: String): AlertCode = when (kind) {
        AlertKind.QUEUE_BUY_DROP ->
            if (text.contains("از اوج")) AlertCode.Q3 else AlertCode.Q1
        AlertKind.QUEUE_SELL_DROP ->
            if (text.contains("از اوج")) AlertCode.S4 else AlertCode.S2
        AlertKind.QUEUE_GONE ->
            if (text.contains("صف خرید")) AlertCode.Q5 else AlertCode.S5
        AlertKind.VOLUME_SPIKE -> AlertCode.V5
    }
}
