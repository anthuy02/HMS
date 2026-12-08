package com.hms.application.fake;

import com.hms.domain.port.TransactionRunner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;

/**
 * Fake TransactionRunner hỗ trợ giao dịch lồng REQUIRES_NEW, phát hiện ghi chồng (P8P-F03, P8P-F08),
 * theo dõi trạng thái giao dịch đang chạy (P8-V04) và fault injection theo bước (BR-91).
 */
public final class InMemoryTransactionRunner implements TransactionRunner {

    private static final class TxFrame {
        final List<Object> snapshots;
        final long[] entryMutationCounts;

        TxFrame(List<Object> snapshots, long[] entryMutationCounts) {
            this.snapshots = snapshots;
            this.entryMutationCounts = entryMutationCounts;
        }
    }

    private final List<Snapshotable> participants = new ArrayList<>();
    private final Deque<TxFrame> frameStack = new ArrayDeque<>();
    private int activeTxDepth = 0;
    private int txCount = 0;
    private boolean failNextTx = false;
    private Integer failAtTxNumber = null;

    public InMemoryTransactionRunner(Snapshotable... stores) {
        for (Snapshotable store : stores) {
            participants.add(store);
        }
    }

    public boolean isInTransaction() {
        return activeTxDepth > 0;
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
        long[] entryCounts = new long[participants.size()];
        for (int i = 0; i < participants.size(); i++) {
            Snapshotable p = participants.get(i);
            snapshots.add(p.takeSnapshot());
            entryCounts[i] = p.getMutationCount();
        }
        TxFrame frame = new TxFrame(snapshots, entryCounts);
        frameStack.push(frame);
        activeTxDepth++;

        boolean completedNormally = false;
        try {
            T result = action.get();
            if (failNextTx || (failAtTxNumber != null && failAtTxNumber.intValue() == currentTx)) {
                failNextTx = false;
                if (failAtTxNumber != null && failAtTxNumber.intValue() == currentTx) {
                    failAtTxNumber = null;
                }
                throw new IllegalStateException("Mô phỏng lỗi lưu trữ tại giao dịch #" + currentTx);
            }
            frameStack.pop();
            activeTxDepth--;
            completedNormally = true;

            if (!frameStack.isEmpty()) {
                TxFrame parentFrame = frameStack.peek();
                // P8P-F03: Kiểm tra ghi chồng trước khi cập nhật frame cha
                for (int i = 0; i < participants.size(); i++) {
                    long currentCount = participants.get(i).getMutationCount();
                    if (currentCount != frame.entryMutationCounts[i]
                        && frame.entryMutationCounts[i] != parentFrame.entryMutationCounts[i]) {
                        for (int j = 0; j < participants.size(); j++) {
                            participants.get(j).restoreSnapshot(frame.snapshots.get(j));
                        }
                        throw new IllegalStateException(
                            "Ghi chồng không hợp lệ: participant #" + i
                                + " đã bị giao dịch ngoài ghi trước khi giao dịch lồng ghi"
                        );
                    }
                }
                // Cập nhật snapshot và entryMutationCounts của frame cha cho các participant giao dịch lồng đã commit
                for (int i = 0; i < participants.size(); i++) {
                    long currentCount = participants.get(i).getMutationCount();
                    if (currentCount != frame.entryMutationCounts[i]) {
                        parentFrame.snapshots.set(i, participants.get(i).takeSnapshot());
                        // P8P-F08: đồng bộ bộ đếm để giao dịch lồng tiếp theo cùng participant không bị báo ghi chồng sai
                        parentFrame.entryMutationCounts[i] = currentCount;
                    }
                }
            }
            return result;
        } catch (RuntimeException ex) {
            if (!completedNormally) {
                frameStack.pop();
                activeTxDepth--;
                for (int i = 0; i < participants.size(); i++) {
                    participants.get(i).restoreSnapshot(frame.snapshots.get(i));
                }
                if (!frameStack.isEmpty()) {
                    TxFrame parentFrame = frameStack.peek();
                    for (int i = 0; i < participants.size(); i++) {
                        if (frame.entryMutationCounts[i] == parentFrame.entryMutationCounts[i]) {
                            parentFrame.entryMutationCounts[i] = participants.get(i).getMutationCount();
                        }
                    }
                }
            }
            throw ex;
        }
    }

    @Override
    public <T> T runInCurrentTx(Supplier<T> action) {
        return action.get();
    }
}
