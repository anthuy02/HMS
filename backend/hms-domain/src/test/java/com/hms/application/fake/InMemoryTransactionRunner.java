package com.hms.application.fake;

import com.hms.domain.port.TransactionRunner;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Fake TransactionRunner hỗ trợ chụp snapshot, rollback độc lập từng runInNewTx và fault injection theo bước (BR-91).
 */
public final class InMemoryTransactionRunner implements TransactionRunner {

    private final List<Snapshotable> participants = new ArrayList<>();
    private int txCount = 0;
    private boolean failNextTx = false;
    private Integer failAtTxNumber = null;

    public InMemoryTransactionRunner(Snapshotable... stores) {
        for (Snapshotable store : stores) {
            participants.add(store);
        }
    }

    public void failOnNextTx() {
        this.failNextTx = true;
    }

    public void failOnTxNumber(int txNumber) {
        this.failAtTxNumber = Integer.valueOf(txNumber);
    }

    public void clearFaults() {
        this.failNextTx = false;
        this.failAtTxNumber = null;
    }

    public int getTxCount() {
        return txCount;
    }

    @Override
    public <T> T runInNewTx(Supplier<T> action) {
        txCount++;
        int currentTx = txCount;
        List<Object> snapshots = new ArrayList<>(participants.size());
        for (Snapshotable p : participants) {
            snapshots.add(p.takeSnapshot());
        }
        try {
            T result = action.get();
            if (failNextTx || (failAtTxNumber != null && failAtTxNumber.intValue() == currentTx)) {
                failNextTx = false;
                if (failAtTxNumber != null && failAtTxNumber.intValue() == currentTx) {
                    failAtTxNumber = null;
                }
                throw new IllegalStateException("Mô phỏng lỗi lưu trữ tại giao dịch #" + currentTx);
            }
            return result;
        } catch (RuntimeException ex) {
            for (int i = 0; i < participants.size(); i++) {
                participants.get(i).restoreSnapshot(snapshots.get(i));
            }
            throw ex;
        }
    }

    @Override
    public <T> T runInCurrentTx(Supplier<T> action) {
        return action.get();
    }
}
