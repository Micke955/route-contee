package com.routecontee.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class QwenMemoryTest {
    private static final long M=1024L*1024;
    @Test public void lessThanOld24GiBIsAllowedWithoutSystemPressure(){assertFalse(QwenMemory.pressured(1400*M,250*M,false));assertFalse(QwenMemory.pressured(1000*M,250*M,false));}
    @Test public void systemLowMemoryAlwaysStopsGeneration(){assertTrue(QwenMemory.pressured(3000*M,250*M,true));}
    @Test public void reservesSpaceAboveSystemThreshold(){assertTrue(QwenMemory.pressured(300*M,250*M,false));assertFalse(QwenMemory.pressured(378*M,250*M,false));}
    @Test public void thresholdIsDeviceSpecific(){assertTrue(QwenMemory.pressured(900*M,800*M,false));assertFalse(QwenMemory.pressured(900*M,200*M,false));}
    @Test public void unavailableMetricsAreNotAssumedSafe(){assertTrue(QwenMemory.pressured(-1,200*M,false));assertTrue(QwenMemory.pressured(900*M,-1,false));}
    @Test public void extremeSystemThresholdDoesNotOverflow(){assertTrue(QwenMemory.pressured(Long.MAX_VALUE,Long.MAX_VALUE-1,false));}
}
