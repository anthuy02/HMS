package com.team12.hms.infrastructure.transaction;

import com.hms.domain.port.TransactionRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Spring implementation của {@link TransactionRunner} sử dụng {@link TransactionTemplate}
 * để đảm bảo ranh giới {@code REQUIRES_NEW} và {@code REQUIRED} (BR-91, OPEN-46).
 */
@Component
public class SpringTransactionRunner implements TransactionRunner {

    private final TransactionTemplate newTxTemplate;
    private final TransactionTemplate currentTxTemplate;

    public SpringTransactionRunner(PlatformTransactionManager transactionManager) {
        Objects.requireNonNull(transactionManager, "transactionManager must not be null");

        this.newTxTemplate = new TransactionTemplate(transactionManager);
        this.newTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        this.currentTxTemplate = new TransactionTemplate(transactionManager);
        this.currentTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    @Override
    public <T> T runInNewTx(Supplier<T> action) {
        Objects.requireNonNull(action, "action must not be null");
        return newTxTemplate.execute(status -> action.get());
    }

    @Override
    public <T> T runInCurrentTx(Supplier<T> action) {
        Objects.requireNonNull(action, "action must not be null");
        return currentTxTemplate.execute(status -> action.get());
    }
}
