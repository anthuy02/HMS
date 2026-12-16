package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.domain.common.ClockProvider;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_auth_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthApiIntegrationTest {
    private static final Instant START = Instant.parse("2026-12-11T03:00:00Z");
    private static final String PASSWORD = "Hotel@2026";
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @MockBean private ClockProvider clock;
    private final AtomicReference<Instant> now = new AtomicReference<>();

    @BeforeEach
    void resetClock() {
        now.set(START);
        when(clock.now()).thenAnswer(call -> now.get());
        when(clock.today()).thenAnswer(call -> now.get().atZone(ClockProvider.ZONE_VN).toLocalDate());
    }

    @Test
    void recordsConcurrentFailuresAndUnlocksAtExactBoundary() throws Exception {
        String username = username();
        create(adminToken(), username, "RECEPTIONIST", PASSWORD);
        var executor = Executors.newFixedThreadPool(5);
        try {
            var start = new CountDownLatch(1);
            var results = new ArrayList<Future<MvcResult>>();
            for (int i = 0; i < 5; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return login(username, "wrong123").andExpect(status().isUnauthorized()).andReturn();
                }));
            }
            start.countDown();
            int lockedResponses = 0;
            for (var result : results) {
                if (read(result.get(20, TimeUnit.SECONDS), "code").equals("AUTH_ACCOUNT_LOCKED")) lockedResponses++;
            }
            assertThat(lockedResponses).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
        var locked = users.findByUsername(username).orElseThrow();
        assertThat(locked.getFailedLoginAttempts()).isEqualTo((short) 5);
        assertThat(locked.getLockedUntil()).isEqualTo(START.plusSeconds(900));
        now.set(START.plusSeconds(899));
        login(username, PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_LOCKED"));
        now.set(START.plusSeconds(900));
        login(username, "wrong123").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"));
        assertThat(users.findByUsername(username).orElseThrow().getFailedLoginAttempts()).isEqualTo((short) 1);
        login(username.toUpperCase(java.util.Locale.ROOT), PASSWORD).andExpect(status().isOk());
        assertThat(users.findByUsername(username).orElseThrow().getFailedLoginAttempts()).isZero();
    }

    @Test
    void tokenExpiresAtThirtyMinutesAndLogoutRevokesIt() throws Exception {
        String token = adminToken();
        now.set(START.plusSeconds(1799));
        mvc.perform(get("/auth/me").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("admin01"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        now.set(START.plusSeconds(1800));
        mvc.perform(get("/auth/me").header("Authorization", token)).andExpect(status().isUnauthorized());
        String newToken = adminToken();
        mvc.perform(post("/auth/logout").header("Authorization", newToken)).andExpect(status().isOk());
        mvc.perform(get("/auth/me").header("Authorization", newToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsUnauthorizedRequestsBeforeParsingBodyAndProtectsAdmin() throws Exception {
        String admin = adminToken();
        String receptionist = tokenFrom(login("letan01", PASSWORD));
        mvc.perform(post("/auth/users").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/users").header("Authorization", receptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/config").header("Authorization", receptionist)).andExpect(status().isOk());
        mvc.perform(get("/reports/revenue").header("Authorization", receptionist)).andExpect(status().isForbidden());
        mvc.perform(get("/reservations").header("Authorization", admin)).andExpect(status().isForbidden());
        var adminId = users.findByUsername("admin01").orElseThrow().getUserId();
        mvc.perform(patch("/auth/users/{id}/toggle-active", adminId).header("Authorization", admin))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_PROTECTION_VIOLATION"));
        mvc.perform(put("/auth/users/{id}", adminId).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("role", "MANAGER"))))
                .andExpect(status().isConflict());
        assertThat(users.findByUsername("admin01").orElseThrow().isActive()).isTrue();
    }

    @Test
    void roleChangeResetAndDisableRevokeSessions() throws Exception {
        String admin = adminToken();
        String username = username();
        String password = "é".repeat(63) + "a";
        UUID id = create(admin, username, "RECEPTIONIST", password);
        String first = tokenFrom(login(username, "e\u0301".repeat(63) + "a"));
        login(username, "é".repeat(63) + "b").andExpect(status().isUnauthorized());
        mvc.perform(put("/auth/users/{id}", id).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("role", "MANAGER"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MANAGER"));
        mvc.perform(get("/auth/me").header("Authorization", first)).andExpect(status().isUnauthorized());
        String second = tokenFrom(login(username, password));
        mvc.perform(put("/auth/users/{id}/password", id).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("password", PASSWORD))))
                .andExpect(status().isNoContent());
        mvc.perform(get("/auth/me").header("Authorization", second)).andExpect(status().isUnauthorized());
        String third = tokenFrom(login(username, PASSWORD));
        mvc.perform(patch("/auth/users/{id}/toggle-active", id).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/auth/me").header("Authorization", third)).andExpect(status().isUnauthorized());
        login(username, PASSWORD).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_DISABLED"));
    }

    @Test
    void twoAdminsCannotDowngradeEachOtherInParallel() throws Exception {
        String firstName = username();
        String secondName = username();
        String seed = adminToken();
        var previousAdmins = users.findAll().stream()
                .filter(user -> user.isActive() && user.getRole().equals("ADMIN"))
                .toList();
        UUID first = create(seed, firstName, "ADMIN", PASSWORD);
        UUID second = create(seed, secondName, "ADMIN", PASSWORD);
        String firstToken = tokenFrom(login(firstName, PASSWORD));
        String secondToken = tokenFrom(login(secondName, PASSWORD));
        var executor = Executors.newFixedThreadPool(2);
        try {
            previousAdmins.forEach(user -> user.setActive(false));
            users.saveAllAndFlush(previousAdmins);
            assertThat(users.countByRoleAndActiveTrue("ADMIN")).isEqualTo(2);

            var start = new CountDownLatch(1);
            var a = executor.submit(() -> {
                start.await();
                return demote(firstToken, second);
            });
            var b = executor.submit(() -> {
                start.await();
                return demote(secondToken, first);
            });
            start.countDown();
            int resultA = a.get(20, TimeUnit.SECONDS);
            int resultB = b.get(20, TimeUnit.SECONDS);
            assertThat((resultA == 200 ? 1 : 0) + (resultB == 200 ? 1 : 0)).isEqualTo(1);
            assertThat(resultA == 200 ? resultB : resultA).isIn(401, 403);
            assertThat(users.countByRoleAndActiveTrue("ADMIN")).isEqualTo(1);
            assertThat(List.of(first, second).stream()
                    .map(id -> users.findById(id).orElseThrow().getRole())
                    .toList()).containsExactlyInAnyOrder("ADMIN", "MANAGER");
        } finally {
            executor.shutdownNow();
            var accountsToRestore = users.findAllById(previousAdmins.stream().map(user -> user.getUserId()).toList());
            accountsToRestore.forEach(user -> user.setActive(true));
            var createdAccounts = users.findAllById(List.of(first, second));
            createdAccounts.forEach(user -> user.setActive(false));
            users.saveAllAndFlush(accountsToRestore);
            users.saveAllAndFlush(createdAccounts);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "letan01, PUT, /room-types/da0ac76e-cb12-4444-8af0-3750bd0b4a92/price, 403",
            "donphong01, POST, /reservations, 403",
            "quanly01, PATCH, /cleaning-tasks/da0ac76e-cb12-4444-8af0-3750bd0b4a92/status, 403",
            "donphong01, GET, /reports/room-status, 403",
            "donphong01, GET, /reports/revenue, 403",
            "letan01, GET, /reports/today-operations, 200",
            "donphong01, GET, /rooms, 200"
    })
    void enforcesPermissionsByMethod(String username, String method, String path, int expectedStatus) throws Exception {
        String token = tokenFrom(login(username, PASSWORD));
        mvc.perform(request(org.springframework.http.HttpMethod.valueOf(method), path)
                        .header("Authorization", token))
                .andExpect(status().is(expectedStatus));
    }

    @ParameterizedTest
    @CsvSource({"3,422", "4,201", "30,201", "31,422"})
    void enforcesUsernameLength(int length, int expectedStatus) throws Exception {
        String name = "b" + UUID.randomUUID().toString().replace("-", "").substring(0, length - 1);
        requestCreate(adminToken(), name, "RECEPTIONIST", PASSWORD).andExpect(status().is(expectedStatus));
    }

    @Test
    void profileSurvivesLoginAndRoleChangeAndIsReturnedByUserQueries() throws Exception {
        String admin = adminToken();
        String name = username();
        var created = requestCreate(admin, Map.of("username", name, "role", "RECEPTIONIST", "password", PASSWORD,
                "fullName", "  Nguyễn An  ", "email", " an@example.org ", "phone", " 0901234567 "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fullName").value("Nguyễn An"))
                .andExpect(jsonPath("$.email").value("an@example.org"))
                .andExpect(jsonPath("$.phone").value("0901234567"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist()).andReturn();
        String token = tokenFrom(login(name, PASSWORD).andExpect(jsonPath("$.user.email").value("an@example.org")));
        mvc.perform(get("/auth/me").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Nguyễn An"))
                .andExpect(jsonPath("$.phone").value("0901234567"));
        mvc.perform(put("/auth/users/{id}", read(created, "id")).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("role", "MANAGER"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value("an@example.org"));
        UUID userId = UUID.fromString(read(created, "id"));
        for (int attempt = 0; attempt < 5; attempt++) {
            login(name, "wrong123").andExpect(status().isUnauthorized());
        }
        mvc.perform(patch("/auth/users/{id}/toggle-active", userId).header("Authorization", admin))
                .andExpect(status().isOk());
        mvc.perform(patch("/auth/users/{id}/toggle-active", userId).header("Authorization", admin))
                .andExpect(status().isOk());
        mvc.perform(put("/auth/users/{id}/password", userId).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("password", PASSWORD))))
                .andExpect(status().isNoContent());
        var stored = users.findByUsername(name).orElseThrow();
        assertThat(stored.getFullName()).isEqualTo("Nguyễn An");
        assertThat(stored.getEmail()).isEqualTo("an@example.org");
        assertThat(stored.getPhone()).isEqualTo("0901234567");
        mvc.perform(get("/auth/users").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username == '" + name + "')].phone", contains("0901234567")));
    }

    @Test
    void missingProfileUsesUsernameWithoutOverwritingStoredName() throws Exception {
        String admin = adminToken();
        String name = username();
        requestCreate(admin, Map.of("username", name, "role", "RECEPTIONIST", "password", PASSWORD,
                        "fullName", "  ", "email", " ", "phone", ""))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.fullName").value(name))
                .andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.phone").doesNotExist());
        login(name, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.user.fullName").value(name));
        assertThat(users.findByUsername(name).orElseThrow().getFullName()).isNull();
        mvc.perform(get("/auth/me").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("admin01"));
    }

    @ParameterizedTest
    @CsvSource({"fullName,101", "phone,31", "email,8"})
    void rejectsInvalidProfileBeforeInsert(String field, int length) throws Exception {
        String name = username();
        requestCreate(adminToken(), Map.of("username", name, "role", "RECEPTIONIST", "password", PASSWORD,
                        field, "x".repeat(length)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_USER_DATA"));
        assertThat(users.findByUsername(name)).isEmpty();
    }

    @Test
    void acceptsMaximumProfileLengthsAndRejectsAnOverlengthValidEmail() throws Exception {
        String admin = adminToken();
        String domain = "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(57) + ".com";
        String email = "a".repeat(64) + "@" + domain;
        assertThat(email).hasSize(254);
        requestCreate(admin, Map.of("username", username(), "role", "RECEPTIONIST", "password", PASSWORD,
                        "fullName", "n".repeat(100), "phone", "1".repeat(30), "email", email))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fullName").value("n".repeat(100)))
                .andExpect(jsonPath("$.phone").value("1".repeat(30)))
                .andExpect(jsonPath("$.email").value(email));

        String tooLongEmail = "a".repeat(64) + "@" + "a".repeat(63) + "." + "b".repeat(63)
                + "." + "c".repeat(58) + ".com";
        assertThat(tooLongEmail).hasSize(255);
        String rejectedName = username();
        requestCreate(admin, Map.of("username", rejectedName, "role", "RECEPTIONIST", "password", PASSWORD,
                        "email", tooLongEmail))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_USER_DATA"));
        assertThat(users.findByUsername(rejectedName)).isEmpty();
    }

    @Test
    void invalidProfileResponseIdentifiesTheInvalidField() throws Exception {
        requestCreate(adminToken(), Map.of("username", username(), "role", "RECEPTIONIST", "password", PASSWORD,
                        "email", "not-an-email"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_USER_DATA"))
                .andExpect(jsonPath("$.message").value("Email không hợp lệ."));
    }

    @Test
    void rejectsCaseInsensitiveDuplicateAndUnknownRole() throws Exception {
        String admin = adminToken();
        String name = username();
        create(admin, name, "RECEPTIONIST", PASSWORD);
        requestCreate(admin, name.toUpperCase(Locale.ROOT), "RECEPTIONIST", PASSWORD)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_USER_DATA"));
        requestCreate(admin, username(), "UNKNOWN", PASSWORD)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_USER_DATA"));
    }

    @ParameterizedTest
    @CsvSource({"7,422,422", "8,201,204", "64,201,204", "65,422,422"})
    void countsNormalizedPasswordCodePointsOnCreateAndReset(int length, int createStatus, int resetStatus) throws Exception {
        String admin = adminToken();
        String normalized = "e\u0301".repeat(length);
        requestCreate(admin, username(), "RECEPTIONIST", normalized).andExpect(status().is(createStatus));
        UUID existingUser = create(admin, username(), "RECEPTIONIST", PASSWORD);
        mvc.perform(put("/auth/users/{id}/password", existingUser).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("password", normalized))))
                .andExpect(status().is(resetStatus));
    }

    private int demote(String token, UUID id) throws Exception {
        return mvc.perform(put("/auth/users/{id}", id).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body(Map.of("role", "MANAGER"))))
                .andReturn().getResponse().getStatus();
    }

    private String username() {
        return "auth_" + UUID.randomUUID().toString().substring(0, 12).replace("-", "");
    }

    private UUID create(String admin, String username, String role, String password) throws Exception {
        return UUID.fromString(read(requestCreate(admin, username, role, password)
                .andExpect(status().isCreated()).andReturn(), "id"));
    }

    private ResultActions requestCreate(String admin, String username, String role, String password) throws Exception {
        return requestCreate(admin, Map.of("username", username, "role", role, "password", password));
    }

    private ResultActions requestCreate(String admin, Map<String, String> fields) throws Exception {
        return mvc.perform(post("/auth/users").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(fields)));
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("username", username, "password", password))));
    }

    private String adminToken() throws Exception { return tokenFrom(login("admin01", PASSWORD)); }
    private String tokenFrom(ResultActions response) throws Exception {
        return "Bearer " + read(response.andExpect(status().isOk()).andReturn(), "token");
    }
    private String body(Map<String, String> value) throws Exception { return json.writeValueAsString(value); }
    private String read(MvcResult result, String field) throws Exception {
        return json.readTree(result.getResponse().getContentAsByteArray()).get(field).asText();
    }
}
