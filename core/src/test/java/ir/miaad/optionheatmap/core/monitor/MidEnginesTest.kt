package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.network.BestLimit1
import ir.miaad.optionheatmap.core.network.BestLimits5
import ir.miaad.optionheatmap.core.network.BestLimitsResult
import ir.miaad.optionheatmap.core.network.OrderBookLevel
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sqrt
import kotlin.math.tanh

class MidEnginesTest {
    private data class H(val t:Long,val v:Double)
    private fun history()=MidSampleHistory<H>({it.t}){s,t->s.copy(t=t)}
    private fun flow(t:Long,ofi:Double=0.2,voi:Double=0.2,price:Double=100.0)=FlowEngineResult(
        "نماد","flow",t,price,1000.0,FlowEngineMetrics(0.0,ofi,0.0,voi,0.0,0.0,0.0,0.0,0.0,"خنثی",100.0,100.0,200.0,200.0))
    private fun smart(t:Long,ind:Double=2e6,leg:Double=1e6,power:Double=2.0,voi:Double=0.2,price:Double=100.0)=SmartMoneyEngineResult(
        "نماد","smart",t,price,1000.0,SmartMoneyEngineMetrics(0.0,power,leg,ind,"خنثی",false,false,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,"خنثی",voi))

    @Test fun replacementUpdatesTButKeepsLastMidSampleClock(){
        val h=history();assertTrue(h.push(H(1000,1.0),1000,60))
        assertFalse(h.push(H(30000,2.0),30000,60));assertEquals(30000,h.sampleAt(0).t);assertEquals(1000,h.lastMidSample)
        assertFalse(h.push(H(60999,3.0),60999,60));assertEquals(60999,h.sampleAt(0).t);assertEquals(1000,h.lastMidSample)
        assertTrue(h.push(H(61000,4.0),61000,60));assertEquals(2,h.size);assertEquals(61000,h.lastMidSample)
    }
    @Test fun exactGapBoundaryCreatesNewSample(){
        val h=history();h.push(H(1000,1.0),1000,60)
        assertFalse(h.push(H(60999,2.0),60999,60));assertTrue(h.push(H(61000,3.0),61000,60));assertEquals(2,h.size)
    }
    @Test fun historyCleanupUsesStrictlyMoreThanFourHours(){
        val h=history();h.push(H(1000,1.0),1000,30);h.push(H(14401000,2.0),14401000,30);assertEquals(2,h.size)
        h.push(H(14431000,3.0),14431000,30);assertEquals(2,h.size);assertEquals(14401000,h.sampleAt(0).t)
    }
    @Test fun sumMidAnchorsOnLatestTimestampAndSkipsNonFiniteValues(){
        val h=history();h.push(H(1000,1.0),1000,30);h.push(H(31000,Double.NaN),31000,30);h.push(H(61000,3.0),61000,30)
        val s=h.sum(60000){it.v};assertEquals(4.0,s.sum,1e-12);assertEquals(2,s.n);assertEquals(2.0,s.avg,1e-12)
    }
    @Test fun flowMidMatchesReferenceFormulaAndPriceAgreement(){
        val e=FlowMidEngine();e.process(flow(1000,price=100.0),60);e.process(flow(61000,price=101.0),60);val r=e.process(flow(121000,price=102.0),60)
        val n=0.6/sqrt(3.0);val expected=(n*6).coerceIn(-3.5,3.5)+(n*3).coerceIn(-3.0,3.0)+0.4+1.0
        assertEquals(0.6,r.metrics.ofi15,1e-12);assertEquals(0.6,r.metrics.ofi60,1e-12);assertEquals(3,r.metrics.ofi15n);assertEquals(3,r.metrics.ofi60n)
        assertEquals(0.2,r.metrics.voi30,1e-12);assertEquals(expected,r.metrics.score,1e-12);assertEquals("خرید میانی",r.metrics.bias)
    }
    @Test fun flowMidUsesFifteenThirtyAndSixtyMinuteWindows(){
        val e=FlowMidEngine();e.process(flow(1000,0.1,0.1),60);e.process(flow(3000000,0.2,0.2),60);val r=e.process(flow(3601001,0.3,0.3),60)
        assertEquals(0.5,r.metrics.ofi15,1e-12);assertEquals(0.5,r.metrics.ofi60,1e-12);assertEquals(2,r.metrics.ofi15n);assertEquals(2,r.metrics.ofi60n);assertEquals(0.25,r.metrics.voi30,1e-12)
    }
    @Test fun smartMidMatchesReferenceFormulaAndThresholds(){
        val e=SmartMoneyMidEngine();e.process(smart(1000),60);val r=e.process(smart(61000),60)
        val expected=(tanh(2e6/5e6)*4).coerceIn(-3.0,3.0)+1.4+1.0+0.4
        assertEquals(2e6,r.metrics.ind60,1e-9);assertEquals(1e6,r.metrics.leg60,1e-9);assertEquals(2.0,r.metrics.power30,1e-12)
        assertEquals(0.2,r.metrics.voi30,1e-12);assertEquals(expected,r.metrics.score,1e-12);assertEquals("خرید میانی",r.metrics.bias)
    }
    @Test fun zeroPowerUsesReferenceFallbackOfOne(){
        val r=SmartMoneyMidEngine().process(smart(1000,0.0,0.0,0.0,0.0),60);assertEquals(0.0,r.metrics.score,1e-12);assertEquals("خنثی",r.metrics.bias)
    }
    @Test fun repeatedTimestampDoesNotAddSampleWithoutFreshShortData(){
        val e=FlowMidEngine();val src=flow(10000);assertEquals(1,e.process(src,60).metrics.samples);assertEquals(1,e.process(src,60).metrics.samples)
    }
    @Test fun aThirtySecondMidGapCannotCreateSamplesWithoutNewSixtySecondShortReads(){
        val e=FlowMidEngine();e.process(flow(1000),30);e.process(flow(61000),30)
        assertEquals(2,e.results.value.getValue("flow").metrics.samples)
    }
    @Test fun flowAndSmartMidKeepIndependentSamplingClocks(){
        val f=FlowMidEngine();val s=SmartMoneyMidEngine();f.process(flow(1000),30);s.process(smart(1000),60);f.process(flow(31000),30);s.process(smart(31000),60)
        assertEquals(2,f.results.value.getValue("flow").metrics.samples);assertEquals(1,s.results.value.getValue("smart").metrics.samples)
    }
    @Test fun successfulShortEngineResultFeedsMidWithoutNetworkDependency(){
        val short=FlowEngine();val level=OrderBookLevel(1,100.0,100.0,1.0,101.0,100.0,1.0)
        val best=BestLimitsResult(BestLimit1(100.0,100.0,101.0,100.0),BestLimits5(listOf(level,null,null,null,null)))
        val sr=short.process("نماد","flow",best,PriceInfo(100.0,100.0,1000.0),1000);val mr=FlowMidEngine().process(sr,60)
        assertEquals(sr.insCode,mr.insCode);assertEquals(sr.timestampMs,mr.timestampMs);assertEquals(1,mr.metrics.samples)
    }
    @Test fun oneMidEngineFailureDoesNotPreventTheOther(){
        val errors=mutableListOf<String>();val c=MidEngineCoordinator(errorLogger={m,_->errors+=m})
        assertNull(c.onFlowShortResult(flow(1000),29));assertNotNull(c.onSmartMoneyShortResult(smart(1000),60))
        assertEquals(1,errors.size);assertTrue(errors.single().startsWith("FLOW_MID_FAILED"))
    }
}
