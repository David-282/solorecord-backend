package com.solorecord.solorecord_backend.outbreak.listener;

import com.solorecord.solorecord_backend.events.model.TestResultCompletedEvent;
import com.solorecord.solorecord_backend.outbreak.service.OutbreakDetectionService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Runs after the result is committed (so it is counted) and on its own thread (so a detection
 * problem can never block or roll back a lab tech completing a result).
 */
@Component
@RequiredArgsConstructor
public class OutbreakListener {

    private static final Logger log = LoggerFactory.getLogger(OutbreakListener.class);

    private final OutbreakDetectionService detectionService;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(TestResultCompletedEvent event) {
        try {
            detectionService.evaluate(event);
        } catch (RuntimeException ex) {
            log.error("Outbreak detection failed for result {}: {}", event.resultId(), ex.getMessage());
        }
    }
}
