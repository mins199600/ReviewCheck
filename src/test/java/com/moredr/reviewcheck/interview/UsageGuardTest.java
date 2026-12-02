package com.moredr.reviewcheck.interview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UsageGuardTest {

    @Test
    void limitsStartsPerIp() {
        UsageGuard guard = new UsageGuard(2, 20);
        guard.checkAndCountStart("1.1.1.1");
        guard.checkAndCountStart("1.1.1.1");
        assertThrows(InterviewException.class, () -> guard.checkAndCountStart("1.1.1.1"));
        assertDoesNotThrow(() -> guard.checkAndCountStart("2.2.2.2"));
    }

    @Test
    void limitsStartsPerDayAcrossAllIps() {
        UsageGuard guard = new UsageGuard(5, 2);
        guard.checkAndCountStart("1.1.1.1");
        guard.checkAndCountStart("2.2.2.2");
        assertThrows(InterviewException.class, () -> guard.checkAndCountStart("3.3.3.3"));
    }
}
