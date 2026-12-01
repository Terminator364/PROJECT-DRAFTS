package org.pcrc.mobile;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class ResourcePolicyTest {
    @Test public void thresholdsAreOrdered() {
        assertTrue(ResourcePolicy.STOP_BYTES < ResourcePolicy.WAIT_BYTES);
        assertTrue(ResourcePolicy.WAIT_BYTES < ResourcePolicy.RESUME_BYTES);
    }

    @Test public void memoryDecisionsMatchContract() {
        assertEquals(ResourcePolicy.Decision.STOP,
                ResourcePolicy.decide(ResourcePolicy.STOP_BYTES - 1));
        assertEquals(ResourcePolicy.Decision.WAIT,
                ResourcePolicy.decide(ResourcePolicy.WAIT_BYTES - 1));
        assertEquals(ResourcePolicy.Decision.RUN,
                ResourcePolicy.decide(ResourcePolicy.WAIT_BYTES));
        assertTrue(ResourcePolicy.mayResume(ResourcePolicy.RESUME_BYTES));
    }
}
