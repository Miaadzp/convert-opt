package ir.miaad.optionheatmap.core.monitor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tanh

internal data class MidWindowStats(val sum:Double,val n:Int,val avg:Double)

/** Exact v2.9 pushMidSample/sumMid history behavior. */
internal class MidSampleHistory<T>(private val timestampOf:(T)->Long,private val withTimestamp:(T,Long)->T) {
    private val history=ArrayList<T>()
    var lastMidSample:Long=0L
        private set
    val size:Int get()=history.size
    fun push(sample:T,timestampMs:Long,refreshSeconds:Int):Boolean {
        val configured=if(refreshSeconds==0)60 else refreshSeconds
        val gapMs=configured.coerceIn(30,300)*1_000L
        if(lastMidSample!=0L && timestampMs-lastMidSample<gapMs && history.isNotEmpty()){
            history[history.lastIndex]=withTimestamp(sample,timestampMs)
            return false
        }
        lastMidSample=timestampMs
        history.add(withTimestamp(sample,timestampMs))
        while(history.isNotEmpty() && timestampMs-timestampOf(history.first())>4L*3_600_000L)history.removeAt(0)
        return true
    }
    fun sum(windowMs:Long,valueOf:(T)->Double):MidWindowStats {
        if(history.isEmpty())return MidWindowStats(0.0,0,0.0)
        val anchor=timestampOf(history.last())
        var sum=0.0;var count=0
        for(index in history.indices.reversed()){
            val sample=history[index]
            if(anchor-timestampOf(sample)>windowMs)break
            val value=valueOf(sample)
            if(value.isFinite()){sum+=value;count++}
        }
        return MidWindowStats(sum,count,if(count>0)sum/count else 0.0)
    }
    fun sampleAt(index:Int):T=history[index]
}

data class FlowMidMetrics(val score:Double,val bias:String,val ofi15:Double,val ofi60:Double,val ofi15n:Int,val ofi60n:Int,val voi30:Double,val samples:Int)
data class FlowMidResult(val symbol:String,val insCode:String,val timestampMs:Long,val price:Double,val metrics:FlowMidMetrics)
data class SmartMoneyMidMetrics(val score:Double,val bias:String,val ind60:Double,val leg60:Double,val power30:Double,val voi30:Double,val samples:Int)
data class SmartMoneyMidResult(val symbol:String,val insCode:String,val timestampMs:Long,val price:Double,val metrics:SmartMoneyMidMetrics)

private data class FlowMidSample(val t:Long,val ofiN:Double,val voi:Double,val price:Double,val traded:Double)
private data class SmartMidSample(val t:Long,val indNet:Double,val legNet:Double,val power:Double,val voi:Double,val price:Double)

/** Consumes only successful FlowEngine results; no network dependency. */
class FlowMidEngine {
    private class State { val history=MidSampleHistory<FlowMidSample>({it.t}){s,t->s.copy(t=t)} }
    private val states=HashMap<String,State>()
    private val mutableResults=MutableStateFlow<Map<String,FlowMidResult>>(emptyMap())
    val results:StateFlow<Map<String,FlowMidResult>> = mutableResults.asStateFlow()

    @Synchronized internal fun resetDailyState() {
        states.clear()
        mutableResults.value = emptyMap()
    }

    @Synchronized internal fun process(source:FlowEngineResult,refreshSeconds:Int):FlowMidResult {
        require(refreshSeconds in 30..300)
        val state=states.getOrPut(source.insCode){State()}
        state.history.push(FlowMidSample(source.timestampMs,source.metrics.ofiN,source.metrics.voi,source.price,source.metrics.traded),source.timestampMs,refreshSeconds)
        val a15=state.history.sum(15L*60L*1000L){it.ofiN}
        val a60=state.history.sum(60L*60L*1000L){it.ofiN}
        val v30=state.history.sum(30L*60L*1000L){it.voi}
        val p60=state.history.sum(60L*60L*1000L){it.price}
        val ofi15=if(a15.n>0)a15.sum/sqrt(a15.n.toDouble()) else 0.0
        val ofi60=if(a60.n>0)a60.sum/sqrt(a60.n.toDouble()) else 0.0
        var score=0.0
        score+=(ofi15*6.0).coerceIn(-3.5,3.5)
        score+=(ofi60*3.0).coerceIn(-3.0,3.0)
        val voiAverage=if(v30.avg==0.0||v30.avg.isNaN())0.0 else v30.avg
        score+=(voiAverage*2.0).coerceIn(-1.5,1.5)
        if(p60.n>=2){
            val p0=state.history.sampleAt(max(0,state.history.size-p60.n)).price
            val p1=state.history.sampleAt(state.history.size-1).price
            if(p0>0.0&&p1>0.0){
                val direction=sign(p1-p0);val flowDirection=sign(ofi60)
                if(direction!=0.0&&flowDirection!=0.0&&direction==flowDirection)score+=1.0
                else if(direction!=0.0&&flowDirection!=0.0&&direction!=flowDirection)score-=0.8
            }
        }
        if(a15.n<2&&a60.n<3)score*=0.5
        score=score.coerceIn(-10.0,10.0)
        val bias=if(score>=3.0)"خرید میانی" else if(score<=-3.0)"فروش میانی" else "خنثی"
        val result=FlowMidResult(source.symbol,source.insCode,source.timestampMs,source.price,FlowMidMetrics(score,bias,a15.sum,a60.sum,a15.n,a60.n,v30.avg,state.history.size))
        mutableResults.value=mutableResults.value+(source.insCode to result)
        return result
    }
}

/** Consumes only successful SmartMoneyEngine results; no network dependency. */
class SmartMoneyMidEngine {
    private class State { val history=MidSampleHistory<SmartMidSample>({it.t}){s,t->s.copy(t=t)} }
    private val states=HashMap<String,State>()
    private val mutableResults=MutableStateFlow<Map<String,SmartMoneyMidResult>>(emptyMap())
    val results:StateFlow<Map<String,SmartMoneyMidResult>> = mutableResults.asStateFlow()

    @Synchronized internal fun resetDailyState() {
        states.clear()
        mutableResults.value = emptyMap()
    }

    @Synchronized internal fun process(source:SmartMoneyEngineResult,refreshSeconds:Int):SmartMoneyMidResult {
        require(refreshSeconds in 30..300)
        val state=states.getOrPut(source.insCode){State()}
        state.history.push(SmartMidSample(source.timestampMs,source.metrics.indNet,source.metrics.legNet,source.metrics.power,source.metrics.voi,source.price),source.timestampMs,refreshSeconds)
        val ind60=state.history.sum(60L*60L*1000L){it.indNet}
        val leg60=state.history.sum(60L*60L*1000L){it.legNet}
        val pow30=state.history.sum(30L*60L*1000L){it.power}
        val voi30=state.history.sum(30L*60L*1000L){it.voi}
        var score=0.0
        val indAverage=if(ind60.avg==0.0||ind60.avg.isNaN())0.0 else ind60.avg
        score+=(tanh(indAverage/5e6)*4.0).coerceIn(-3.0,3.0)
        val powerAverage=if(pow30.avg==0.0||pow30.avg.isNaN())1.0 else pow30.avg
        if(powerAverage>=1.5)score+=1.4 else if(powerAverage<=0.7)score-=1.4
        if(leg60.avg>0.0&&indAverage>0.0)score+=1.0
        if(leg60.avg<0.0&&indAverage<0.0)score-=1.0
        val voiAverage=if(voi30.avg==0.0||voi30.avg.isNaN())0.0 else voi30.avg
        score+=(voiAverage*2.0).coerceIn(-1.2,1.2)
        if(ind60.n<2)score*=0.55
        score=score.coerceIn(-10.0,10.0)
        val bias=if(score>=3.0)"خرید میانی" else if(score<=-3.0)"فروش میانی" else "خنثی"
        val result=SmartMoneyMidResult(source.symbol,source.insCode,source.timestampMs,source.price,SmartMoneyMidMetrics(score,bias,indAverage,leg60.avg,pow30.avg,voi30.avg,state.history.size))
        mutableResults.value=mutableResults.value+(source.insCode to result)
        return result
    }
}

/** Keeps each mid-engine failure local to that engine. */
class MidEngineCoordinator(
    private val flowMidEngine:FlowMidEngine=ShortEngineRegistry.flowMid,
    private val smartMoneyMidEngine:SmartMoneyMidEngine=ShortEngineRegistry.smartMoneyMid,
    private val errorLogger:(String,Exception)->Unit={_,_->}
) {
    fun onFlowShortResult(source:FlowEngineResult,refreshSeconds:Int):FlowMidResult?=try{
        flowMidEngine.process(source,refreshSeconds)
    }catch(error:Exception){errorLogger("FLOW_MID_FAILED symbol=${source.symbol} insCode=${source.insCode}",error);null}
    fun onSmartMoneyShortResult(source:SmartMoneyEngineResult,refreshSeconds:Int):SmartMoneyMidResult?=try{
        smartMoneyMidEngine.process(source,refreshSeconds)
    }catch(error:Exception){errorLogger("SMART_MID_FAILED symbol=${source.symbol} insCode=${source.insCode}",error);null}
}
