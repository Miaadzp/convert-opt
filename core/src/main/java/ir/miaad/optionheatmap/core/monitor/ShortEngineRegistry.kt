package ir.miaad.optionheatmap.core.monitor

/** Shared engine instances expose the latest in-memory results to future presentation modules. */
object ShortEngineRegistry {
    val flow = FlowEngine()
    val smartMoney = SmartMoneyEngine()
    val flowMid = FlowMidEngine()
    val smartMoneyMid = SmartMoneyMidEngine()
}
