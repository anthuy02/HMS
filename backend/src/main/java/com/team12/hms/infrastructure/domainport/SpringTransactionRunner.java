package com.team12.hms.infrastructure.domainport;

import com.hms.domain.port.TransactionRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/** Ranh giới giao dịch cho {@code ReservationService} (BR-91, OPEN-46). */
@Component
public class SpringTransactionRunner implements TransactionRunner {
    private final TransactionTemplate requiresNew;
    private final TransactionTemplate required;

    public SpringTransactionRunner(PlatformTransactionManager transactionManager) {
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.required = new TransactionTemplate(transactionManager);
        this.required.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    @Override
    public <T> T runInNewTx(Supplier<T> action) {
        return requiresNew.execute(status -> action.get());
    }

    @Override
    public <T> T runInCurrentTx(Supplier<T> action) {
        return required.execute(status -> action.get());
    }
}
