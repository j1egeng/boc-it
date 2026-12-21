package com.bocit.bdap.service;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
@EnableScheduling
@ConditionalOnProperty(name = "bocit.recovery.enabled", matchIfMissing = true)
@RequiredArgsConstructor
public class ApprovalRecoveryWorker {
    private static final Logger LOG = LoggerFactory.getLogger(ApprovalRecoveryWorker.class);
    private final ApprovalService service;
    private final RecoveryStore store;

    @Scheduled(fixedDelay = 1000)
    public void recover() {
        for (String id : store.due()) {
            try {
                service.attempt(id);
            } catch (RuntimeException ex) {
                LOG.error("Could not process recovery job {}", id, ex);
            }
        }
    }
}
