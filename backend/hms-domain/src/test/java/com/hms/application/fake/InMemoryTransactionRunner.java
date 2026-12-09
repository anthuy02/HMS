package com.hms.application.fake;

import com.hms.domain.port.TransactionRunner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Fake TransactionRunner hỗ trợ giao dịch lồng REQUIRES_NEW, phát hiện ghi chồng (P8P-F03, P8P-F08),
 * định danh chủ khóa rootTxId, nhả khóa khi commit/rollback, chạy yêu cầu đồng thời độc lập
 * runAsConcurrentRequest (P9-V01, P9P-F02) và fault injection theo bước (BR-91).
 */
public final class InMemoryTransactionRunner implements TransactionRunner {

    private static final class TxFrame {
        final int txId;
        final int rootTxId;
        final List<Object> snapshots;
        final long[] entryMutationCounts;

        TxFrame(int txId, int rootTxId, List<Object> snapshots, long[] entryMutationCounts) {
            this.txId = txId;
            this.rootTxId = rootTxId;
            this.snapshots = snapshots;
            this.entryMutationCounts = entryMutationCounts;
        }
    }

    private final List<Snapshotable> participants = new ArrayList<>();
    private final List<IntConsumer> rootTxFinishedListeners = new ArrayList<>();
    private Deque<TxFrame> frameStack = new ArrayDeque<>();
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

    public Integer getCurrentRootTxId() {
        TxFrame top = frameStack.peek();
        return top == null ? null : Integer.valueOf(top.rootTxId);
    }

    public void addRootTxFinishedListener(IntConsumer listener) {
        rootTxFinishedListeners.add(listener);
    }

    /**
     * Chạy một yêu cầu đồng thời B trên ngăn xếp giao dịch độc lập với yêu cầu A (P9-V01, T1, P9P-F02).
     * Các thay đổi đã commit của B được đồng bộ vào mọi frame đang mở của A để không bị xóa nếu A rollback sau đó.
     */
    public void runAsConcurrentRequest(Runnable action) {
        long[] beforeCounts = new long[participants.size()];
        for (int i = 0; i < participants.size(); i++) {
            beforeCounts[i] = participants.get(i).getMutationCount();
        }
        Deque<TxFrame> savedStack = this.frameStack;
        int savedDepth = this.activeTxDepth;
        this.frameStack = new ArrayDeque<>();
        this.activeTxDepth = 0;
        try {
            action.run();
        } finally {
            this.frameStack = savedStack;
            this.activeTxDepth = savedDepth;
            // P9P-F02: Bảo toàn thay đổi đã commit của B trên mọi frame đang mở của A
            for (int i = 0; i < participants.size(); i++) {
                long currentCount = participants.get(i).getMutationCount();
                if (currentCount != beforeCounts[i]) {
                    Object latestSnapshot = participants.get(i).takeSnapshot();
                    for (TxFrame openFrame : this.frameStack) {
                        openFrame.snapshots.set(i, latestSnapshot);
                        openFrame.entryMutationCounts[i] = currentCount;
                    }
                }
            }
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
        int rootTxId = frameStack.isEmpty() ? currentTx : frameStack.peek().rootTxId;
        List<Object> snapshots = new ArrayList<>(participants.size());
        long[] entryCounts = new long[participants.size()];
        for (int i = 0; i < participants.size(); i++) {
            Snapshotable p = participants.get(i);
            snapshots.add(p.takeSnapshot());
            entryCounts[i] = p.getMutationCount();
        }
        TxFrame frame = new TxFrame(currentTx, rootTxId, snapshots, entryCounts);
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
            } else {
                notifyRootTxFinished(frame.rootTxId);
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
                } else {
                    notifyRootTxFinished(frame.rootTxId);
                }
            }
            throw ex;
        }
    }

    private void notifyRootTxFinished(int rootTxId) {
        for (IntConsumer listener : rootTxFinishedListeners) {
            listener.accept(rootTxId);
        }
    }

    @Override
    public <T> T runInCurrentTx(Supplier<T> action) {
        return action.get();
    }
}
