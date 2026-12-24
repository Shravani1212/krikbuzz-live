package com.krikbuzz.live.ai.quota;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class LlmBudgetTest {

    @Test
    void enforcesTotalNineReservedFiveForPriorityAndMaxFourCommentary() {
        AtomicLong clock = new AtomicLong(1_000L);
        LlmBudget budget = new LlmBudget(9, 5, 4, clock::get);

        // Commentary gets at most 4/min
        assertTrue(budget.tryAcquire(LlmBudget.Category.COMMENTARY));
        assertTrue(budget.tryAcquire(LlmBudget.Category.COMMENTARY));
        assertTrue(budget.tryAcquire(LlmBudget.Category.COMMENTARY));
        assertTrue(budget.tryAcquire(LlmBudget.Category.COMMENTARY));
        assertFalse(budget.tryAcquire(LlmBudget.Category.COMMENTARY)); // capped at 4
        assertFalse(budget.tryAcquire(LlmBudget.Category.SUMMARY));    // remaining 5 reserved for mod/ask

        // Moderation + Ask still have all 5 reserved calls
        assertTrue(budget.tryAcquire(LlmBudget.Category.MODERATION));
        assertTrue(budget.tryAcquire(LlmBudget.Category.MODERATION));
        assertTrue(budget.tryAcquire(LlmBudget.Category.ASK));
        assertTrue(budget.tryAcquire(LlmBudget.Category.ASK));
        assertTrue(budget.tryAcquire(LlmBudget.Category.ASK));
        assertFalse(budget.tryAcquire(LlmBudget.Category.ASK));        // total 9 exhausted
        assertFalse(budget.tryAcquire(LlmBudget.Category.MODERATION));

        LlmBudget.Snapshot s = budget.snapshot();
        assertEquals(2, s.moderation());
        assertEquals(3, s.ask());
        assertEquals(4, s.commentary());
        assertEquals(0, s.summary());
        assertEquals(0, s.remaining());

        // Rolling 60s expiry restores capacity
        clock.addAndGet(60_001L);
        LlmBudget.Snapshot after = budget.snapshot();
        assertEquals(0, after.totalUsed());
        assertEquals(9, after.remaining());
        assertTrue(budget.tryAcquire(LlmBudget.Category.COMMENTARY));
    }

    @Test
    void priorityCallsCanUseFullNineBudgetAndBlockCommentaryWhenRemainingDropsBelowFive() {
        AtomicLong clock = new AtomicLong(10_000L);
        LlmBudget budget = new LlmBudget(9, 5, 4, clock::get);

        // 3 Ask calls leaves 6 total; 2 more reserved for priority -> commentary can still take 4
        for (int i = 0; i < 3; i++) assertTrue(budget.tryAcquire(LlmBudget.Category.ASK));
        for (int i = 0; i < 4; i++) assertTrue(budget.tryAcquire(LlmBudget.Category.COMMENTARY));
        assertFalse(budget.tryAcquire(LlmBudget.Category.COMMENTARY));
        assertTrue(budget.tryAcquire(LlmBudget.Category.MODERATION));
        assertTrue(budget.tryAcquire(LlmBudget.Category.ASK));
        assertFalse(budget.tryAcquire(LlmBudget.Category.MODERATION));
    }

    @Test
    void logsOneLineSummaryInExactFormat() {
        AtomicLong clock = new AtomicLong(5_000L);
        LlmBudget budget = new LlmBudget(9, 5, 4, clock::get);
        assertTrue(budget.tryAcquire(LlmBudget.Category.MODERATION));
        assertTrue(budget.tryAcquire(LlmBudget.Category.ASK));
        assertTrue(budget.tryAcquire(LlmBudget.Category.ASK));
        assertTrue(budget.tryAcquire(LlmBudget.Category.COMMENTARY));
        assertTrue(budget.tryAcquire(LlmBudget.Category.SUMMARY));

        Logger logger = (Logger) LoggerFactory.getLogger(LlmBudget.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            budget.logLastMinuteUsage();
            assertTrue(appender.list.stream().anyMatch(e ->
                    e.getFormattedMessage().equals(
                            "LLM calls last minute: moderation=1 ask=2 commentary=1 summary=1 remaining=4")));
        } finally {
            logger.detachAppender(appender);
        }
    }
}
