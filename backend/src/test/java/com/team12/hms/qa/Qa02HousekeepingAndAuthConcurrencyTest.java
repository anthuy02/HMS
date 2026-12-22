package com.team12.hms.qa;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * QA-02 Concurrency Suite 3: Dọn phòng (C13, C14, C15) và Xác thực/Admin (C16, C17, C18, C19).
 * Truy vết BR-114, BR-78, BR-94.
 */
class Qa02HousekeepingAndAuthConcurrencyTest extends Qa02IntegrationBase {

    private static final LocalDate BASE_DAY = LocalDate.of(2026, 8, 1);

    @Test
    @DisplayName("C13 [TS05-BR114-01 (a)] Hai nhân viên dọn cùng đọc nhiệm vụ PENDING chưa giao rồi cùng nhận -> [200, 409], người nhận 200 là người được giao")
    void c13_ts05Br114_01a_concurrentClaimUnassignedTask() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C13 (TS05-BR114-01a)", rounds);
        setClock(BASE_DAY, LocalTime.of(10, 0));
        String hk1 = login("donphong01");
        String hk2 = login("donphong02");
        UUID hk1Id = userId("donphong01");
        UUID hk2Id = userId("donphong02");
        UUID clerkId = userId("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                UUID rt = createRoomTypeSql("C13", 600000, 2);
                UUID room = createRoomSql(rt, "CLEANING");
                UUID taskId = createPendingTaskSql(rt, room, clerkId);

                // bothLoaded: mỗi request đọc nhiệm vụ PENDING chưa giao rồi chờ request kia cũng đọc xong mới được cập nhật.
                // Nếu không, request đến sau có thể đọc nhiệm vụ đã giao cho người kia và nhận 403 (BR-113), không còn là ca BR-114.
                int currentRound = round;
                CountDownLatch bothLoaded = new CountDownLatch(2);
                doAnswer(invocation -> {
                    Object snapshot = invocation.callRealMethod();
                    bothLoaded.countDown();
                    assertThat(bothLoaded.await(10, TimeUnit.SECONDS)).as("C13 vòng %d: cả hai request đã đọc nhiệm vụ", currentRound).isTrue();
                    return snapshot;
                }).when(cleaningTaskPort).findById(taskId);

                CyclicBarrier barrier = new CyclicBarrier(2);
                String body = json.writeValueAsString(Map.of("status", "IN_PROGRESS"));
                Future<MvcResult> f1 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(patch("/cleaning-tasks/{id}/status", taskId)
                                    .header("Authorization", hk1)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });
                Future<MvcResult> f2 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(patch("/cleaning-tasks/{id}/status", taskId)
                                    .header("Authorization", hk2)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });

                MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                int s1 = r1.getResponse().getStatus();
                int s2 = r2.getResponse().getStatus();
                assertThat(List.of(s1, s2))
                        .as("C13 vòng %d: đa tập mã HTTP", round)
                        .containsExactlyInAnyOrder(200, 409);
                assertThat(bothLoaded.getCount()).as("C13 vòng %d: cả hai request đọc nhiệm vụ trước khi cập nhật", round).isZero();
                assertThat(jdbc.queryForObject("SELECT status FROM cleaning_tasks WHERE task_id = ?", String.class, taskId))
                        .isEqualTo("IN_PROGRESS");
                assertThat(jdbc.queryForObject("SELECT assigned_housekeeper_id FROM cleaning_tasks WHERE task_id = ?", UUID.class, taskId))
                        .as("C13 vòng %d: người được giao là người nhận 200", round)
                        .isEqualTo(s1 == 200 ? hk1Id : hk2Id);

                DbInvariants.assertNone(jdbc, "C13 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C13 (TS05-BR114-01a)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C13b [TS05-BR113-02] (BR-113) Nhận nhiệm vụ người khác đã nhận xong -> 403, nhiệm vụ giữ nguyên người được giao")
    void c13b_ts05Br113_02_claimTaskAlreadyClaimedByOtherReturns403() throws Exception {
        setClock(BASE_DAY, LocalTime.of(10, 0));
        UUID hk1Id = userId("donphong01");
        UUID rt = createRoomTypeSql("C13B", 600000, 2);
        UUID room = createRoomSql(rt, "CLEANING");
        UUID taskId = createPendingTaskSql(rt, room, userId("letan01"));
        String body = json.writeValueAsString(Map.of("status", "IN_PROGRESS"));

        mvc.perform(patch("/cleaning-tasks/{id}/status", taskId).header("Authorization", login("donphong01"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(patch("/cleaning-tasks/{id}/status", taskId).header("Authorization", login("donphong02"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT assigned_housekeeper_id FROM cleaning_tasks WHERE task_id = ?", UUID.class, taskId))
                .isEqualTo(hk1Id);
        assertThat(jdbc.queryForObject("SELECT status FROM cleaning_tasks WHERE task_id = ?", String.class, taskId))
                .isEqualTo("IN_PROGRESS");
        DbInvariants.assertNone(jdbc, "C13b");
    }

    @Test
    @DisplayName("C14 [TS05-BR114-01 (b)] Hai lần DONE đồng thời trên nhiệm vụ IN_PROGRESS -> [200, 409]")
    void c14_ts05Br114_01b_concurrentCompleteTask() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C14 (TS05-BR114-01b)", rounds);
        setClock(BASE_DAY, LocalTime.of(10, 0));
        String hk1 = login("donphong01");
        UUID clerkId = userId("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                UUID rt = createRoomTypeSql("C14", 600000, 2);
                UUID room = createRoomSql(rt, "CLEANING");
                UUID taskId = createPendingTaskSql(rt, room, clerkId);
                mvc.perform(patch("/cleaning-tasks/{id}/status", taskId)
                                .header("Authorization", hk1)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("status", "IN_PROGRESS"))))
                        .andExpect(status().isOk());

                CyclicBarrier barrier = new CyclicBarrier(2);
                String body = json.writeValueAsString(Map.of("status", "DONE"));
                Future<MvcResult> f1 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(patch("/cleaning-tasks/{id}/status", taskId)
                                    .header("Authorization", hk1)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });
                Future<MvcResult> f2 = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(patch("/cleaning-tasks/{id}/status", taskId)
                                    .header("Authorization", hk1)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                });

                MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                assertThat(List.of(r1.getResponse().getStatus(), r2.getResponse().getStatus()))
                        .as("C14 vòng %d: đa tập mã HTTP", round)
                        .containsExactlyInAnyOrder(200, 409);
                assertThat(jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room))
                        .isEqualTo("AVAILABLE");
                assertThat(jdbc.queryForObject("SELECT version FROM cleaning_tasks WHERE task_id = ?", Long.class, taskId))
                        .isEqualTo(2L);

                DbInvariants.assertNone(jdbc, "C14 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C14 (TS05-BR114-01b)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C15 [TS05-BR114-02] Quản lý đặt OUT_OF_SERVICE đồng thời với DONE -> không lẫn lộn trạng thái")
    void c15_ts05Br114_02_outOfServiceVsDone() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C15 (TS05-BR114-02)", rounds);
        setClock(BASE_DAY, LocalTime.of(10, 0));
        String hk1 = login("donphong01");
        String manager = login("quanly01");
        UUID clerkId = userId("letan01");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                UUID rt = createRoomTypeSql("C15", 600000, 2);
                UUID room = createRoomSql(rt, "CLEANING");
                UUID taskId = createPendingTaskSql(rt, room, clerkId);
                mvc.perform(patch("/cleaning-tasks/{id}/status", taskId)
                                .header("Authorization", hk1)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("status", "IN_PROGRESS"))))
                        .andExpect(status().isOk());

                CyclicBarrier barrier = new CyclicBarrier(2);
                String doneBody = json.writeValueAsString(Map.of("status", "DONE"));
                String oosBody = json.writeValueAsString(Map.of("reason", "Sua dieu hoa " + round));

                Future<MvcResult> doneFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(patch("/cleaning-tasks/{id}/status", taskId)
                                    .header("Authorization", hk1)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(doneBody))
                            .andReturn();
                });
                Future<MvcResult> oosFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/rooms/{id}/out-of-service", room)
                                    .header("Authorization", manager)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(oosBody))
                            .andReturn();
                });

                MvcResult doneRes = doneFuture.get(30, TimeUnit.SECONDS);
                MvcResult oosRes = oosFuture.get(30, TimeUnit.SECONDS);
                assertThat(doneRes.getResponse().getStatus()).as("C15 vòng %d: DONE không 500", round).isLessThan(500);
                assertThat(oosRes.getResponse().getStatus()).as("C15 vòng %d: OOS không 500", round).isLessThan(500);

                String taskStatus = jdbc.queryForObject("SELECT status FROM cleaning_tasks WHERE task_id = ?", String.class, taskId);
                String roomStatus = jdbc.queryForObject("SELECT status FROM rooms WHERE room_id = ?", String.class, room);

                boolean pairDone = "DONE".equals(taskStatus) && !"CLEANING".equals(roomStatus);
                boolean pairCancelled = "CANCELLED".equals(taskStatus) && "OUT_OF_SERVICE".equals(roomStatus);
                assertThat(pairDone || pairCancelled)
                        .as("C15 vòng %d: trạng thái lẫn lộn task=%s room=%s (done=%d, oos=%d)",
                                round, taskStatus, roomStatus,
                                doneRes.getResponse().getStatus(), oosRes.getResponse().getStatus())
                        .isTrue();

                DbInvariants.assertNone(jdbc, "C15 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C15 (TS05-BR114-02)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C16 [TS01-BR78-01] 4 luồng sai mật khẩu song song -> bộ đếm = 4, chưa khóa")
    void c16_ts01Br78_01_fourConcurrentWrongPasswords() throws Exception {
        // BR-78: bộ đếm sai mật khẩu cập nhật nguyên tử dưới tải song song
        int rounds = QaRounds.get();
        QaRounds.logForTest("C16 (TS01-BR78-01)", rounds);
        setClock(BASE_DAY, LocalTime.of(10, 0));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                String username = createFreshUserSql("c16", "RECEPTIONIST");
                CyclicBarrier barrier = new CyclicBarrier(4);
                String badBody = json.writeValueAsString(Map.of("username", username, "password", "Wrong@9999"));

                List<Future<MvcResult>> futures = new ArrayList<>();
                for (int t = 0; t < 4; t++) {
                    futures.add(pool.submit(() -> {
                        barrier.await(15, TimeUnit.SECONDS);
                        return mvc.perform(post("/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(badBody))
                                .andReturn();
                    }));
                }

                for (Future<MvcResult> f : futures) {
                    MvcResult r = f.get(30, TimeUnit.SECONDS);
                    assertThat(r.getResponse().getStatus()).as("C16 vòng %d", round).isEqualTo(401);
                }

                Integer attempts = jdbc.queryForObject(
                        "SELECT failed_login_attempts FROM users WHERE username = ?", Integer.class, username);
                Object lockedUntil = jdbc.queryForObject(
                        "SELECT locked_until FROM users WHERE username = ?", Object.class, username);
                assertThat(attempts).as("C16 vòng %d: bộ đếm phải đúng bằng 4", round).isEqualTo(4);
                assertThat(lockedUntil).as("C16 vòng %d: chưa bị khóa", round).isNull();

                DbInvariants.assertNone(jdbc, "C16 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C16 (TS01-BR78-01)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C17 [TS01-BR78-02] Bộ đếm 4: lần sai thứ 5 song song với đăng nhập đúng -> 1 trong 2 kết quả tuần tự")
    void c17_ts01Br78_02_fifthFailureVsCorrectLogin() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C17 (TS01-BR78-02)", rounds);
        setClock(BASE_DAY, LocalTime.of(10, 0));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                String username = createFreshUserSql("c17", "RECEPTIONIST");
                jdbc.update("UPDATE users SET failed_login_attempts = 4, locked_until = NULL WHERE username = ?", username);

                CyclicBarrier barrier = new CyclicBarrier(2);
                String wrongBody = json.writeValueAsString(Map.of("username", username, "password", "Wrong@9999"));
                String okBody = json.writeValueAsString(Map.of("username", username, "password", SEED_PASSWORD));

                Future<MvcResult> wrongFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(wrongBody))
                            .andReturn();
                });
                Future<MvcResult> okFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(okBody))
                            .andReturn();
                });

                MvcResult wrongRes = wrongFuture.get(30, TimeUnit.SECONDS);
                MvcResult okRes = okFuture.get(30, TimeUnit.SECONDS);
                int wrongSt = wrongRes.getResponse().getStatus();
                int okSt = okRes.getResponse().getStatus();

                int attempts = jdbc.queryForObject(
                        "SELECT failed_login_attempts FROM users WHERE username = ?", Integer.class, username);
                Object lockedUntil = jdbc.queryForObject(
                        "SELECT locked_until FROM users WHERE username = ?", Object.class, username);

                assertThat(wrongSt).as("C17 vòng %d: lần sai phải 401", round).isEqualTo(401);
                if (okSt == 200) {
                    // Đúng trước, sai sau -> bộ đếm về 0 rồi tăng lên 1, không khóa
                    assertThat(attempts).as("C17 vòng %d: đúng trước thì bộ đếm = 1", round).isEqualTo(1);
                    assertThat(lockedUntil).as("C17 vòng %d: đúng trước thì không khóa", round).isNull();
                } else {
                    // Sai thứ 5 trước -> khóa, lần đúng bị 401 AUTH_ACCOUNT_LOCKED
                    assertThat(okSt).as("C17 vòng %d: sai trước thì lần đúng bị 401", round).isEqualTo(401);
                    assertThat(extractErrorCode(okRes)).as("C17 vòng %d", round).isEqualTo("AUTH_ACCOUNT_LOCKED");
                    assertThat(attempts).as("C17 vòng %d: sai trước thì bộ đếm = 5", round).isEqualTo(5);
                    assertThat(lockedUntil).as("C17 vòng %d: sai trước thì có locked_until", round).isNotNull();
                }

                DbInvariants.assertNone(jdbc, "C17 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C17 (TS01-BR78-02)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C18 [QA02-C18] Logout song song với 4 GET cùng token -> không 500, sau đó mọi yêu cầu nhận 401")
    void c18_qa02C18_logoutConcurrentWithFourGets() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C18 (QA02-C18)", rounds);
        setClock(BASE_DAY, LocalTime.of(10, 0));
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                String token = login("letan01");
                CyclicBarrier barrier = new CyclicBarrier(5);

                Future<MvcResult> logoutFuture = pool.submit(() -> {
                    barrier.await(15, TimeUnit.SECONDS);
                    return mvc.perform(post("/auth/logout").header("Authorization", token)).andReturn();
                });
                List<Future<MvcResult>> getFutures = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    getFutures.add(pool.submit(() -> {
                        barrier.await(15, TimeUnit.SECONDS);
                        return mvc.perform(get("/auth/me").header("Authorization", token)).andReturn();
                    }));
                }

                MvcResult logoutRes = logoutFuture.get(30, TimeUnit.SECONDS);
                assertThat(logoutRes.getResponse().getStatus()).as("C18 vòng %d: logout 200", round).isEqualTo(200);
                for (Future<MvcResult> gf : getFutures) {
                    int st = gf.get(30, TimeUnit.SECONDS).getResponse().getStatus();
                    assertThat(st).as("C18 vòng %d: GET song song phải 200 hoặc 401, không 500", round).isIn(200, 401);
                }

                // Sau khi logout đã commit, mọi yêu cầu xác thực với token đó phải nhận 401
                mvc.perform(get("/auth/me").header("Authorization", token))
                        .andExpect(status().isUnauthorized());
                mvc.perform(get("/rooms").header("Authorization", token))
                        .andExpect(status().isUnauthorized());

                DbInvariants.assertNone(jdbc, "C18 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C18 (QA02-C18)", completedRounds);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("C19 [TS01-BR94-02] Hai Admin hạ vai trò nhau đồng thời -> đúng 1 thành công, luôn còn >= 1 Admin")
    void c19_ts01Br94_02_twoAdminsDemoteEachOther() throws Exception {
        int rounds = QaRounds.get();
        QaRounds.logForTest("C19 (TS01-BR94-02)", rounds);
        setClock(BASE_DAY, LocalTime.of(10, 0));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<UUID> originalAdmins = jdbc.queryForList(
                "SELECT user_id FROM users WHERE role = 'ADMIN' AND active = TRUE", UUID.class);
        Map<Integer, Integer> loserStatusCounts = new java.util.TreeMap<>();
        try {
            int completedRounds = 0;
            for (int round = 1; round <= rounds; round++) {
                String u1 = createFreshUserSql("c19a", "ADMIN");
                String u2 = createFreshUserSql("c19b", "ADMIN");
                UUID id1 = userId(u1);
                UUID id2 = userId(u2);
                String t1 = login(u1);
                String t2 = login(u2);

                // Tạm tắt các admin gốc để chỉ còn đúng 2 Admin hoạt động
                jdbc.update("UPDATE users SET active = FALSE WHERE role = 'ADMIN' AND user_id NOT IN (?, ?)", id1, id2);
                assertThat(count("SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND active = TRUE")).isEqualTo(2);

                try {
                    CyclicBarrier barrier = new CyclicBarrier(2);
                    String body = json.writeValueAsString(Map.of("role", "MANAGER"));
                    Future<MvcResult> f1 = pool.submit(() -> {
                        barrier.await(15, TimeUnit.SECONDS);
                        return mvc.perform(put("/auth/users/{id}", id2)
                                        .header("Authorization", t1)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                .andReturn();
                    });
                    Future<MvcResult> f2 = pool.submit(() -> {
                        barrier.await(15, TimeUnit.SECONDS);
                        return mvc.perform(put("/auth/users/{id}", id1)
                                        .header("Authorization", t2)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                .andReturn();
                    });

                    MvcResult r1 = f1.get(30, TimeUnit.SECONDS);
                    MvcResult r2 = f2.get(30, TimeUnit.SECONDS);
                    int s1 = r1.getResponse().getStatus();
                    int s2 = r2.getResponse().getStatus();

                    int successes = (s1 == 200 ? 1 : 0) + (s2 == 200 ? 1 : 0);
                    assertThat(successes).as("C19 vòng %d: đúng 1 thành công, thực tế [%d, %d]", round, s1, s2).isEqualTo(1);
                    int loserSt = s1 == 200 ? s2 : s1;
                    // BR-78 & BR-93: khi Admin thắng commit đổi vai trò trước, token của Admin kia bị thu hồi ngay
                    // nên request của Admin kia nhận 401 (ở TokenAuthFilter) hoặc 403/409 tùy thời điểm tuần tự hóa.
                    assertThat(loserSt).as("C19 vòng %d: bên thua phải 401, 403 hoặc 409 (PL-01)", round).isIn(401, 403, 409);
                    loserStatusCounts.merge(loserSt, 1, Integer::sum);
                    assertThat(count("SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND active = TRUE"))
                            .as("C19 vòng %d: luôn còn ít nhất 1 Admin hoạt động", round)
                            .isEqualTo(1);
                } finally {
                    jdbc.update("UPDATE users SET active = FALSE WHERE user_id IN (?, ?)", id1, id2);
                    for (UUID orig : originalAdmins) {
                        jdbc.update("UPDATE users SET active = TRUE WHERE user_id = ?", orig);
                    }
                }

                DbInvariants.assertNone(jdbc, "C19 round " + round);
                completedRounds++;
            }
            QaRounds.logCompleted("C19 (TS01-BR94-02)", completedRounds);
        } finally {
            System.out.println("[QA-02][C19] loser status distribution over " + rounds + " rounds: " + loserStatusCounts);
            for (UUID orig : originalAdmins) {
                jdbc.update("UPDATE users SET active = TRUE WHERE user_id = ?", orig);
            }
            pool.shutdownNow();
        }
    }

    private UUID createPendingTaskSql(UUID roomTypeId, UUID roomId, UUID clerkId) {
        UUID resId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO reservations (
                    reservation_id, booking_type, room_type_id, assigned_room_id, created_by_user_id,
                    status, guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                    actual_check_in_time, actual_check_out_time, deposit_required, deposit_paid,
                    snap_nightly_rate, snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                ) VALUES (?, 'NIGHTLY', ?, ?, ?, 'CHECKED_OUT', 'HK Guest', '0901234567', 1,
                          DATE '2026-07-30', DATE '2026-07-31',
                          TIMESTAMPTZ '2026-07-30 14:00:00+07', TIMESTAMPTZ '2026-07-31 12:00:00+07',
                          0, 0, 600000, 30, 5, 10)
                """, resId, roomTypeId, roomId, clerkId);
        // Thêm hóa đơn ISSUED + giao dịch CHECKOUT_CHARGE SUCCEEDED để giữ bất biến I6 và I7
        UUID invId = jdbc.queryForObject("""
                INSERT INTO invoices (
                    reservation_id, issued_by_user_id, status, room_charge, service_fee_base,
                    service_fee, taxable_amount, vat_amount, total_amount, deposit_paid, amount_due
                ) VALUES (?, ?, 'ISSUED', 600000, 600000, 30000, 630000, 63000, 693000, 0, 693000)
                RETURNING invoice_id
                """, UUID.class, resId, clerkId);
        String txKey = newKey();
        jdbc.update("""
                INSERT INTO payment_transactions (
                    transaction_id, reservation_id, invoice_id, created_by_user_id,
                    type, amount, status, idempotency_key
                ) VALUES (?, ?, ?, ?, 'CHECKOUT_CHARGE', 693000, 'SUCCEEDED', ?)
                """, "TX-" + txKey, resId, invId, clerkId, txKey);
        return jdbc.queryForObject(
                "INSERT INTO cleaning_tasks (room_id, reservation_id, status) VALUES (?, ?, 'PENDING') RETURNING task_id",
                UUID.class, roomId, resId
        );
    }

    private String createFreshUserSql(String prefix, String role) {
        String username = prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("""
                INSERT INTO users (username, password_hash, role, active)
                SELECT ?, password_hash, ?, TRUE FROM users WHERE username = 'letan01'
                """, username, role);
        return username;
    }
}
