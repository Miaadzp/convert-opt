package ir.miaad.optionheatmap.core.monitor

enum class AlertCode(val value: String) {
    Q1("Q1"),
    Q3("Q3"),
    Q5("Q5"),
    S2("S2"),
    S4("S4"),
    S5("S5"),
    V5("V5");

    companion object {
        fun fromValue(value: String?): AlertCode? =
            values().firstOrNull { it.value == value }
    }
}
