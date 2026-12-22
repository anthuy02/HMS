package com.team12.hms.qa;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Đọc số vòng chạy concurrency cho bộ QA-02 từ system property {@code qa.rounds} (mặc định 10, CI chạy 100).
 */
public final class QaRounds {

    private static final Logger log = LoggerFactory.getLogger(QaRounds.class);
    private static final int DEFAULT_ROUNDS = 10;
    private static final AtomicBoolean LOGGED = new AtomicBoolean(false);

    private QaRounds() {
    }

    public static int get() {
        String raw = System.getProperty("qa.rounds");
        int rounds = DEFAULT_ROUNDS;
        if (raw != null && !raw.isBlank()) {
            try {
                int parsed = Integer.parseInt(raw.trim());
                if (parsed > 0) {
                    rounds = parsed;
                }
            } catch (NumberFormatException ignored) {
                rounds = DEFAULT_ROUNDS;
            }
        }
        if (LOGGED.compareAndSet(false, true)) {
            String msg = "[QA-02] qa.rounds=" + rounds + " (property=" + raw + ")";
            log.info(msg);
            System.out.println(msg);
        }
        return rounds;
    }

    /**
     * Ghi số vòng đã chạy hết mọi assert. Dòng này là minh chứng số vòng mà {@code qa01.py --surefire} đọc;
     * test fail giữa chừng thì không in dòng này.
     */
    public static void logCompleted(String scenarioId, int completedRounds) {
        String msg = "[QA-02] " + scenarioId + " completed rounds=" + completedRounds;
        log.info(msg);
        System.out.println(msg);
    }

    public static void logForTest(String scenarioId, int rounds) {
        String msg = "[QA-02] " + scenarioId + " executing rounds=" + rounds;
        log.info(msg);
        System.out.println(msg);
    }
}
