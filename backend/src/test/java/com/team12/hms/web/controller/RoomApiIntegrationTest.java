package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.domain.common.ClockProvider;
import com.team12.hms.infrastructure.persistence.entity.CleaningTaskEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import com.team12.hms.infrastructure.persistence.repository.CleaningTaskRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_room_test")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RoomApiIntegrationTest {

    // 2026-12-11 10:00:00 Asia/Ho_Chi_Minh = 2026-12-11T03:00:00Z
    private static final Instant NOW = Instant.parse("2026-12-11T03:00:00Z");
    private static final String PASSWORD = "Hotel@2026";
    private static final AtomicInteger SEQ = new AtomicInteger(1);

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private RoomRepository roomRepository;
    @Autowired private RoomTypeRepository roomTypeRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private CleaningTaskRepository cleaningTaskRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private TransactionTemplate txTemplate;
    @MockBean private ClockProvider clock;

    private final AtomicReference<Instant> currentInstant = new AtomicReference<>();

    private String adminToken;
    private String managerToken;
    private String receptionistToken;
    private String housekeeperToken;
    private UserEntity receptionistUser;
    private UserEntity housekeeperUser;

    @BeforeEach
    void setUp() throws Exception {
        currentInstant.set(NOW);
        when(clock.now()).thenAnswer(call -> currentInstant.get());
        when(clock.today()).thenAnswer(call -> currentInstant.get().atZone(ClockProvider.ZONE_VN).toLocalDate());

        adminToken = login("admin01");
        managerToken = login("quanly01");
        receptionistToken = login("letan01");
        housekeeperToken = login("donphong01");
        receptionistUser = userRepository.findByUsername("letan01").orElseThrow();
        housekeeperUser = userRepository.findByUsername("donphong01").orElseThrow();
    }

    // -------------------------------------------------------------------------
    // BR-100: Room creation & validation
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("TS05-BR100-01: Số phòng 0, 1, 10, 11 ký tự và A-1")
    void ts05_br100_01_roomNumberBoundaries() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10001-" + nextSeq(), 2, 600_000);
        long before = roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId);

        // 0 ký tự -> 422
        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", "", "roomTypeId", typeId))))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId)).isEqualTo(before);

        // 1 ký tự -> 201, AVAILABLE
        String oneChar = "Z";
        MvcResult r1 = mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", oneChar, "roomTypeId", typeId, "floor", 2))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.roomNumber").value(oneChar))
                .andReturn();
        UUID r1Id = UUID.fromString(readField(r1, "id"));
        assertThat(roomRepository.findById(r1Id).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        // 10 ký tự -> 201, AVAILABLE
        String tenChars = "RM12345678";
        MvcResult r10 = mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", tenChars, "roomTypeId", typeId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.roomNumber").value(tenChars))
                .andReturn();
        UUID r10Id = UUID.fromString(readField(r10, "id"));
        assertThat(roomRepository.findById(r10Id).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        long afterValid = roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId);
        assertThat(afterValid).isEqualTo(before + 2);

        // 11 ký tự -> 422
        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", "RM123456789", "roomTypeId", typeId))))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId)).isEqualTo(afterValid);

        // A-1 -> 422
        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", "A-1", "roomTypeId", typeId))))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId)).isEqualTo(afterValid);
    }

    @Test
    @DisplayName("TS05-BR100-02: Trùng số phòng khác hoa thường trả 409; loại phòng không tồn tại trả 404")
    void ts05_br100_02_duplicateRoomNumberAndMissingRoomType() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10002-" + nextSeq(), 2, 600_000);
        createRoomViaApi("A101", typeId);
        long countBefore = roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId);

        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", "a101", "roomTypeId", typeId))))
                .andExpect(status().isConflict());
        assertThat(roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId)).isEqualTo(countBefore);

        long totalBefore = roomRepository.count();
        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", "A102", "roomTypeId", UUID.randomUUID()))))
                .andExpect(status().isNotFound());
        assertThat(roomRepository.count()).isEqualTo(totalBefore);
    }

    @Test
    @DisplayName("TS05-BR100-03: Tạo và sửa phòng có trường status (có giá trị và null) đều trả 422")
    void ts05_br100_03_statusFieldRejectedOnCreateAndUpdate() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10003-" + nextSeq(), 2, 600_000);
        String existingNumber = "S1003" + nextSeq();
        UUID roomId = createRoomViaApi(existingNumber, typeId);
        long countBefore = roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId);

        // POST with status = "AVAILABLE"
        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roomNumber":"S1003A","roomTypeId":"%s","status":"AVAILABLE"}
                                """.formatted(typeId)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId)).isEqualTo(countBefore);

        // POST with status = null
        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roomNumber":"S1003B","roomTypeId":"%s","status":null}
                                """.formatted(typeId)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId)).isEqualTo(countBefore);

        // PUT with status = "AVAILABLE"
        mvc.perform(put("/rooms/{id}", roomId).header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roomNumber":"S1003C","roomTypeId":"%s","status":"AVAILABLE"}
                                """.formatted(typeId)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.findById(roomId).orElseThrow().getRoomNumber()).isEqualTo(existingNumber);

        // PUT with status = null
        mvc.perform(put("/rooms/{id}", roomId).header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roomNumber":"S1003D","roomTypeId":"%s","status":null}
                                """.formatted(typeId)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.findById(roomId).orElseThrow().getRoomNumber()).isEqualTo(existingNumber);

        // POST with status + statusProvided=false (BE04-F03: không thể lách qua @JsonIgnore)
        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roomNumber":"S1003E","roomTypeId":"%s","status":"OCCUPIED","statusProvided":false}
                                """.formatted(typeId)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.countByRoomType_RoomTypeIdAndDeletedFalse(typeId)).isEqualTo(countBefore);

        // PUT with status + statusProvided=false (BE04-F03)
        mvc.perform(put("/rooms/{id}", roomId).header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"roomNumber":"S1003F","roomTypeId":"%s","status":"OCCUPIED","statusProvided":false}
                                """.formatted(typeId)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.findById(roomId).orElseThrow().getRoomNumber()).isEqualTo(existingNumber);
    }

    // -------------------------------------------------------------------------
    // BR-101: RoomType validation & pricing permission
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("TS05-BR101-01: Manager sửa loại phòng kiểm biên sức chứa, đơn giá, số thập phân và thiếu giá")
    void ts05_br101_01_roomTypeValidationBoundaries() throws Exception {
        String name = "RT10101-" + nextSeq();
        UUID typeId = createRoomTypeViaApi(name, 2, 500_000);

        // maxCapacity = 0 -> 422
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":0,"baseNightlyRate":500000}
                """.formatted(name)).andExpect(status().isUnprocessableEntity());
        assertRoomTypeInDb(typeId, name, 2, 500_000);

        // maxCapacity = 1 -> 200
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":1,"baseNightlyRate":500000}
                """.formatted(name)).andExpect(status().isOk());
        assertRoomTypeInDb(typeId, name, 1, 500_000);

        // maxCapacity = 6 -> 200
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":6,"baseNightlyRate":500000}
                """.formatted(name)).andExpect(status().isOk());
        assertRoomTypeInDb(typeId, name, 6, 500_000);

        // maxCapacity = 7 -> 422
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":7,"baseNightlyRate":500000}
                """.formatted(name)).andExpect(status().isUnprocessableEntity());
        assertRoomTypeInDb(typeId, name, 6, 500_000);

        // baseNightlyRate = 0 -> 422
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":6,"baseNightlyRate":0}
                """.formatted(name)).andExpect(status().isUnprocessableEntity());
        assertRoomTypeInDb(typeId, name, 6, 500_000);

        // baseNightlyRate = 1 -> 200
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":6,"baseNightlyRate":1}
                """.formatted(name)).andExpect(status().isOk());
        assertRoomTypeInDb(typeId, name, 6, 1);

        // baseNightlyRate = 100.000.000 -> 200
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":6,"baseNightlyRate":100000000}
                """.formatted(name)).andExpect(status().isOk());
        assertRoomTypeInDb(typeId, name, 6, 100_000_000);

        // baseNightlyRate = 100.000.001 -> 422
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":6,"baseNightlyRate":100000001}
                """.formatted(name)).andExpect(status().isUnprocessableEntity());
        assertRoomTypeInDb(typeId, name, 6, 100_000_000);

        // maxCapacity = 2.5 -> 422 (không tự cắt thành 2)
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":2.5,"baseNightlyRate":100000000}
                """.formatted(name)).andExpect(status().isUnprocessableEntity());
        assertRoomTypeInDb(typeId, name, 6, 100_000_000);

        // thiếu baseNightlyRate -> 422
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":3}
                """.formatted(name)).andExpect(status().isUnprocessableEntity());
        assertRoomTypeInDb(typeId, name, 6, 100_000_000);
    }

    @Test
    @DisplayName("TS05-BR101-02: Phân quyền đổi giá giữa ADMIN và MANAGER, kiểm quyền giá trước miền giá trị")
    void ts05_br101_02_adminAndManagerPricePermissions() throws Exception {
        String name = "RT10102-" + nextSeq();
        UUID typeId = createRoomTypeViaApi(name, 2, 800_000);

        // Admin đổi giá -> 403, không đổi trường nào
        putRoomTypeRaw(adminToken, typeId, """
                {"name":"ChangedByAdmin","maxCapacity":4,"baseNightlyRate":900000}
                """).andExpect(status().isForbidden());
        assertRoomTypeInDb(typeId, name, 2, 800_000);

        // Admin đổi sức chứa & tên, giữ nguyên giá -> 200
        String updatedName = name + "-ADM";
        putRoomTypeRaw(adminToken, typeId, """
                {"name":"%s","maxCapacity":4,"baseNightlyRate":800000}
                """.formatted(updatedName)).andExpect(status().isOk());
        assertRoomTypeInDb(typeId, updatedName, 4, 800_000);

        // Manager đổi giá -> 200
        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":4,"baseNightlyRate":950000}
                """.formatted(updatedName)).andExpect(status().isOk());
        assertRoomTypeInDb(typeId, updatedName, 4, 950_000);

        // Admin đổi giá kèm sức chứa 0 -> 403 (BR-77: kiểm quyền trước miền giá trị)
        putRoomTypeRaw(adminToken, typeId, """
                {"name":"%s","maxCapacity":0,"baseNightlyRate":1200000}
                """.formatted(updatedName)).andExpect(status().isForbidden());
        assertRoomTypeInDb(typeId, updatedName, 4, 950_000);
    }

    @Test
    @DisplayName("TS05-BR101-03: Tạo loại phòng trùng tên khác hoa thường và có khoảng trắng hai đầu trả 409")
    void ts05_br101_03_duplicateRoomTypeNameCaseAndWhitespace() throws Exception {
        String name = "RoyalSuite" + nextSeq();
        createRoomTypeViaApi(name, 3, 1_200_000);
        long countBefore = roomTypeRepository.count();

        mvc.perform(post("/room-types").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", "  " + name.toLowerCase() + "  ",
                                "maxCapacity", 2,
                                "baseNightlyRate", 1_000_000
                        ))))
                .andExpect(status().isConflict());
        assertThat(roomTypeRepository.count()).isEqualTo(countBefore);
    }

    // -------------------------------------------------------------------------
    // BR-102: Soft delete room, reuse number, delete room type, change room type
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("TS05-BR102-01: Xóa phòng mới, phòng đã dùng CHECKED_OUT, phòng RESERVED, và phòng cuối còn đơn tương lai")
    void ts05_br102_01_deleteRoomRules() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10201-" + nextSeq(), 2, 700_000);
        UUID newRoomId = createRoomViaApi("D102A" + nextSeq(), typeId);
        UUID usedRoomId = createRoomViaApi("D102B" + nextSeq(), typeId);
        UUID reservedRoomId = createRoomViaApi("D102C" + nextSeq(), typeId);

        // Xóa phòng mới -> 204 (xóa mềm)
        mvc.perform(delete("/rooms/{id}", newRoomId).header("Authorization", managerToken))
                .andExpect(status().isNoContent());
        assertThat(roomRepository.findById(newRoomId).orElseThrow().isDeleted()).isTrue();
        // Phòng đã xóa mềm coi như không tồn tại (404 khi gọi lại)
        mvc.perform(delete("/rooms/{id}", newRoomId).header("Authorization", managerToken))
                .andExpect(status().isNotFound());

        // Phòng từng có đơn CHECKED_OUT (ever_used = true) -> 409
        saveCheckedOutReservation(typeId, usedRoomId, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 6));
        assertThat(roomRepository.findById(usedRoomId).orElseThrow().isEverUsed()).isTrue();
        mvc.perform(delete("/rooms/{id}", usedRoomId).header("Authorization", managerToken))
                .andExpect(status().isConflict());
        assertThat(roomRepository.findById(usedRoomId).orElseThrow().isDeleted()).isFalse();

        // Phòng RESERVED -> 409
        setRoomStatus(reservedRoomId, "RESERVED", null);
        mvc.perform(delete("/rooms/{id}", reservedRoomId).header("Authorization", managerToken))
                .andExpect(status().isConflict());
        assertThat(roomRepository.findById(reservedRoomId).orElseThrow().isDeleted()).isFalse();

        // Phòng mới nhưng là suất cuối của loại còn đơn tương lai chưa gán -> 409
        UUID singleTypeId = createRoomTypeViaApi("RT10201S-" + nextSeq(), 2, 700_000);
        UUID lastRoomId = createRoomViaApi("D102L" + nextSeq(), singleTypeId);
        saveNightlyReservation(singleTypeId, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), 2, 0, 0);

        mvc.perform(delete("/rooms/{id}", lastRoomId).header("Authorization", managerToken))
                .andExpect(status().isConflict());
        assertThat(roomRepository.findById(lastRoomId).orElseThrow().isDeleted()).isFalse();
    }

    @Test
    @DisplayName("TS05-BR102-01b: Tạo lại phòng với số của phòng đã xóa mềm thành công 201")
    void ts05_br102_01b_reuseSoftDeletedRoomNumber() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10201B-" + nextSeq(), 2, 650_000);
        String roomNumber = "REUSE" + nextSeq();
        UUID firstId = createRoomViaApi(roomNumber, typeId);

        mvc.perform(delete("/rooms/{id}", firstId).header("Authorization", managerToken))
                .andExpect(status().isNoContent());

        MvcResult created = mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", roomNumber, "roomTypeId", typeId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roomNumber").value(roomNumber))
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andReturn();
        UUID secondId = UUID.fromString(readField(created, "id"));
        assertThat(secondId).isNotEqualTo(firstId);
    }

    @Test
    @DisplayName("TS05-BR102-01c: Xóa phòng AVAILABLE đang được gán trước cho đơn CONFIRMED trả 409, phòng giữ nguyên")
    void ts05_br102_01c_deleteRoomAssignedToConfirmedReservation() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10201C-" + nextSeq(), 2, 650_000);
        UUID assignedRoomId = createRoomViaApi("ASG" + nextSeq(), typeId);
        createRoomViaApi("ASG" + nextSeq(), typeId);
        saveNightlyReservation(typeId, assignedRoomId, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), 2, 0, 0);
        assertThat(roomRepository.findById(assignedRoomId).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        mvc.perform(delete("/rooms/{id}", assignedRoomId).header("Authorization", managerToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_RESERVATIONS_EXIST"));
        assertThat(roomRepository.findById(assignedRoomId).orElseThrow().isDeleted()).isFalse();
    }

    @Test
    @DisplayName("TS05-BR102-02: Xóa loại phòng còn phòng, loại rỗng, chỉ còn phòng xóa mềm, và loại có đơn cũ")
    void ts05_br102_02_deleteRoomTypeRules() throws Exception {
        // Loại còn 1 phòng chưa xóa -> 409
        UUID typeWithRoom = createRoomTypeViaApi("RT10202A-" + nextSeq(), 2, 600_000);
        createRoomViaApi("DT2A" + nextSeq(), typeWithRoom);
        mvc.perform(delete("/room-types/{id}", typeWithRoom).header("Authorization", managerToken))
                .andExpect(status().isConflict());
        assertThat(roomTypeRepository.findById(typeWithRoom)).isPresent();

        // Loại rỗng -> 204
        UUID emptyType = createRoomTypeViaApi("RT10202B-" + nextSeq(), 2, 600_000);
        mvc.perform(delete("/room-types/{id}", emptyType).header("Authorization", adminToken))
                .andExpect(status().isNoContent());
        assertThat(roomTypeRepository.findById(emptyType)).isEmpty();

        // Loại chỉ còn phòng đã xóa mềm -> 204 (xóa cứng phòng xóa mềm rồi xóa loại)
        UUID typeWithSoftDeleted = createRoomTypeViaApi("RT10202C-" + nextSeq(), 2, 600_000);
        UUID softDeletedRoom = createRoomViaApi("DT2C" + nextSeq(), typeWithSoftDeleted);
        mvc.perform(delete("/rooms/{id}", softDeletedRoom).header("Authorization", managerToken))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/room-types/{id}", typeWithSoftDeleted).header("Authorization", managerToken))
                .andExpect(status().isNoContent());
        assertThat(roomRepository.findById(softDeletedRoom)).isEmpty();
        assertThat(roomTypeRepository.findById(typeWithSoftDeleted)).isEmpty();

        // Loại không còn phòng nhưng có đơn cũ tham chiếu -> 409
        UUID typeWithOldRes = createRoomTypeViaApi("RT10202D-" + nextSeq(), 2, 600_000);
        saveCancelledReservation(typeWithOldRes, LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 16));
        mvc.perform(delete("/room-types/{id}", typeWithOldRes).header("Authorization", managerToken))
                .andExpect(status().isConflict());
        assertThat(roomTypeRepository.findById(typeWithOldRes)).isPresent();
    }

    @Test
    @DisplayName("TS05-BR102-03: Đổi loại phòng: phòng cuối còn đơn tương lai (409), còn dư nguồn cung (200), phòng RESERVED (409)")
    void ts05_br102_03_changeRoomTypeRules() throws Exception {
        UUID sourceType = createRoomTypeViaApi("RT10203S-" + nextSeq(), 2, 700_000);
        UUID targetType = createRoomTypeViaApi("RT10203T-" + nextSeq(), 3, 900_000);

        // 1 phòng cuối còn đơn tương lai -> 409
        String num1 = "CH1A" + nextSeq();
        UUID room1 = createRoomViaApi(num1, sourceType);
        saveNightlyReservation(sourceType, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), 2, 0, 0);

        mvc.perform(put("/rooms/{id}", room1).header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", num1, "roomTypeId", targetType))))
                .andExpect(status().isConflict());
        assertThat(roomRepository.findById(room1).orElseThrow().getRoomType().getRoomTypeId()).isEqualTo(sourceType);

        // Thêm phòng thứ 2 vào sourceType -> room1 (AVAILABLE) còn dư nguồn cung -> đổi loại 200
        String num2 = "CH2A" + nextSeq();
        UUID room2 = createRoomViaApi(num2, sourceType);
        mvc.perform(put("/rooms/{id}", room1).header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", num1, "roomTypeId", targetType))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomTypeId").value(targetType.toString()));
        assertThat(roomRepository.findById(room1).orElseThrow().getRoomType().getRoomTypeId()).isEqualTo(targetType);

        // Phòng RESERVED -> 409
        UUID sourceType2 = createRoomTypeViaApi("RT10203R-" + nextSeq(), 2, 700_000);
        String num3 = "CH3A" + nextSeq();
        UUID reservedRoom = createRoomViaApi(num3, sourceType2);
        createRoomViaApi("CH4A" + nextSeq(), sourceType2);
        setRoomStatus(reservedRoom, "RESERVED", null);

        mvc.perform(put("/rooms/{id}", reservedRoom).header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("roomNumber", num3, "roomTypeId", targetType))))
                .andExpect(status().isConflict());
        assertThat(roomRepository.findById(reservedRoom).orElseThrow().getRoomType().getRoomTypeId()).isEqualTo(sourceType2);
        assertThat(room2).isNotNull();
    }

    // -------------------------------------------------------------------------
    // BR-103 & BR-55: Capacity reduction & rate snapshot immutability
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("TS05-BR103-01: Giảm sức chứa 3->2 khi có đơn 3 khách (409), đơn 2 người lớn + 1 trẻ dưới 6 (200), tăng sức chứa (200)")
    void ts05_br103_01_capacityChangeChecksActiveReservations() throws Exception {
        // Có đơn 3 khách (2 người lớn + 1 trẻ 6-11) -> giảm 3 xuống 2 bị 409
        String name1 = "RT10301A-" + nextSeq();
        UUID type1 = createRoomTypeViaApi(name1, 3, 900_000);
        saveNightlyReservation(type1, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), 2, 1, 0);

        putRoomTypeRaw(managerToken, type1, """
                {"name":"%s","maxCapacity":2,"baseNightlyRate":900000}
                """.formatted(name1)).andExpect(status().isConflict());
        assertRoomTypeInDb(type1, name1, 3, 900_000);

        // Chỉ có đơn 2 người lớn + 1 trẻ dưới 6 -> giảm 3 xuống 2 được 200
        String name2 = "RT10301B-" + nextSeq();
        UUID type2 = createRoomTypeViaApi(name2, 3, 900_000);
        saveNightlyReservation(type2, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), 2, 0, 1);

        putRoomTypeRaw(managerToken, type2, """
                {"name":"%s","maxCapacity":2,"baseNightlyRate":900000}
                """.formatted(name2)).andExpect(status().isOk());
        assertRoomTypeInDb(type2, name2, 2, 900_000);

        // Tăng sức chứa -> 200
        putRoomTypeRaw(managerToken, type2, """
                {"name":"%s","maxCapacity":5,"baseNightlyRate":900000}
                """.formatted(name2)).andExpect(status().isOk());
        assertRoomTypeInDb(type2, name2, 5, 900_000);
    }

    @Test
    @DisplayName("TS05-BR103-01b: Đổi giá loại phòng không làm thay đổi snap_nightly_rate của đơn đã tạo")
    void ts05_br103_01b_rateUpdateDoesNotTouchReservationSnapshot() throws Exception {
        String name = "RT10301S-" + nextSeq();
        UUID typeId = createRoomTypeViaApi(name, 2, 750_000);
        UUID resId = saveNightlyReservation(typeId, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), 2, 0, 0);

        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":2,"baseNightlyRate":1250000}
                """.formatted(name)).andExpect(status().isOk());

        assertRoomTypeInDb(typeId, name, 2, 1_250_000);
        assertThat(reservationRepository.findById(resId).orElseThrow().getSnapNightlyRate())
                .isEqualByComparingTo("750000");
    }

    @Test
    @DisplayName("TS05-BR103-01c: Giảm sức chứa 3->2 khi chỉ có đơn CHECKED_IN 2 người lớn + 1 trẻ 6–11 trả 409")
    void ts05_br103_01c_reduceCapacityBlockedByCheckedInReservation() throws Exception {
        String name = "RT10301C-" + nextSeq();
        UUID typeId = createRoomTypeViaApi(name, 3, 900_000);
        UUID roomId = createRoomViaApi("C103" + nextSeq(), typeId);
        setRoomStatus(roomId, "OCCUPIED", null);
        saveCheckedInReservation(typeId, roomId,
                LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 15), 2, 1, 0);

        putRoomTypeRaw(managerToken, typeId, """
                {"name":"%s","maxCapacity":2,"baseNightlyRate":900000}
                """.formatted(name)).andExpect(status().isConflict());
        assertRoomTypeInDb(typeId, name, 3, 900_000);
    }

    // -------------------------------------------------------------------------
    // BR-104, BR-69, BR-65: Maintenance & return-to-service
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("TS05-BR104-01: Lý do bảo trì rỗng, toàn khoảng trắng, 200, 201 ký tự và 200 ký tự kèm khoảng trắng hai đầu")
    void ts05_br104_01_maintenanceReasonBoundaries() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10401-" + nextSeq(), 2, 600_000);
        UUID roomId = createRoomViaApi("M104" + nextSeq(), typeId);

        // rỗng -> 422
        postOutOfService(managerToken, roomId, "").andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        // toàn khoảng trắng -> 422
        postOutOfService(managerToken, roomId, "     ").andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        // 200 ký tự -> 200
        String reason200 = "a".repeat(200);
        postOutOfService(managerToken, roomId, reason200)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OUT_OF_SERVICE"))
                .andExpect(jsonPath("$.maintenanceReason").value(reason200));
        assertThat(roomRepository.findById(roomId).orElseThrow().getMaintenanceReason()).isEqualTo(reason200);

        // Đưa về AVAILABLE để test tiếp
        mvc.perform(post("/rooms/{id}/return-to-service", roomId).header("Authorization", managerToken))
                .andExpect(status().isOk());

        // 201 ký tự -> 422
        postOutOfService(managerToken, roomId, "b".repeat(201)).andExpect(status().isUnprocessableEntity());
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        // 200 ký tự kèm khoảng trắng hai đầu -> 200, lưu giá trị đã trim
        String reason200Padded = "   " + "c".repeat(200) + "   ";
        postOutOfService(managerToken, roomId, reason200Padded)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maintenanceReason").value("c".repeat(200)));
        assertThat(roomRepository.findById(roomId).orElseThrow().getMaintenanceReason()).isEqualTo("c".repeat(200));
    }

    @Test
    @DisplayName("TS05-BR104-02: 4 vai trò gọi bảo trì và đưa phòng về hoạt động")
    void ts05_br104_02_rolesForMaintenanceEndpoints() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10402-" + nextSeq(), 2, 600_000);
        UUID roomId = createRoomViaApi("R104" + nextSeq(), typeId);

        // RECEPTIONIST & HOUSEKEEPER -> 403 trên out-of-service
        postOutOfService(receptionistToken, roomId, "Sửa đèn").andExpect(status().isForbidden());
        postOutOfService(housekeeperToken, roomId, "Sửa đèn").andExpect(status().isForbidden());
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        // ADMIN -> 200 out-of-service
        postOutOfService(adminToken, roomId, "Sửa đèn").andExpect(status().isOk());
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");

        // RECEPTIONIST & HOUSEKEEPER -> 403 trên return-to-service
        mvc.perform(post("/rooms/{id}/return-to-service", roomId).header("Authorization", receptionistToken))
                .andExpect(status().isForbidden());
        mvc.perform(post("/rooms/{id}/return-to-service", roomId).header("Authorization", housekeeperToken))
                .andExpect(status().isForbidden());
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");

        // ADMIN -> 200 return-to-service
        mvc.perform(post("/rooms/{id}/return-to-service", roomId).header("Authorization", adminToken))
                .andExpect(status().isOk());
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        // MANAGER -> 200 cả hai
        postOutOfService(managerToken, roomId, "Bảo trì điều hòa").andExpect(status().isOk());
        mvc.perform(post("/rooms/{id}/return-to-service", roomId).header("Authorization", managerToken))
                .andExpect(status().isOk());
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("TS05-BR69-01: Bảo trì phòng ở 5 trạng thái AVAILABLE, RESERVED, OCCUPIED, CLEANING, OUT_OF_SERVICE")
    void ts05_br69_01_maintenanceFromAllFiveRoomStatuses() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT6901-" + nextSeq(), 2, 600_000);
        UUID availRoom = createRoomViaApi("S69A" + nextSeq(), typeId);
        UUID resRoom = createRoomViaApi("S69B" + nextSeq(), typeId);
        UUID occRoom = createRoomViaApi("S69C" + nextSeq(), typeId);
        UUID cleanRoom = createRoomViaApi("S69D" + nextSeq(), typeId);
        UUID oosRoom = createRoomViaApi("S69E" + nextSeq(), typeId);

        setRoomStatus(resRoom, "RESERVED", null);
        setRoomStatus(occRoom, "OCCUPIED", null);
        setRoomStatus(cleanRoom, "CLEANING", null);
        setRoomStatus(oosRoom, "OUT_OF_SERVICE", "Đang sửa");

        postOutOfService(managerToken, availRoom, "Bảo trì định kỳ").andExpect(status().isOk());
        assertThat(roomRepository.findById(availRoom).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");

        postOutOfService(managerToken, resRoom, "Bảo trì").andExpect(status().isConflict());
        assertThat(roomRepository.findById(resRoom).orElseThrow().getStatus()).isEqualTo("RESERVED");

        postOutOfService(managerToken, occRoom, "Bảo trì").andExpect(status().isConflict());
        assertThat(roomRepository.findById(occRoom).orElseThrow().getStatus()).isEqualTo("OCCUPIED");

        postOutOfService(managerToken, cleanRoom, "Sửa ống nước").andExpect(status().isOk());
        assertThat(roomRepository.findById(cleanRoom).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");

        postOutOfService(managerToken, oosRoom, "Sửa thêm").andExpect(status().isConflict());
        assertThat(roomRepository.findById(oosRoom).orElseThrow().getMaintenanceReason()).isEqualTo("Đang sửa");
    }

    @Test
    @DisplayName("TS05-BR69-02: Kiểm nguồn cung khi bảo trì: 1 phòng có đơn (409), 2 phòng 2 đơn không chồng (200), 2 phòng 2 đơn chồng (409)")
    void ts05_br69_02_supplyCheckWithNonOverlappingAndOverlappingReservations() throws Exception {
        // Loại 1 phòng còn đơn tương lai -> 409
        UUID type1 = createRoomTypeViaApi("RT6902A-" + nextSeq(), 2, 600_000);
        UUID r1 = createRoomViaApi("P69A" + nextSeq(), type1);
        saveNightlyReservation(type1, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), 2, 0, 0);

        postOutOfService(managerToken, r1, "Bảo trì").andExpect(status().isConflict());
        assertThat(roomRepository.findById(r1).orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        // Loại 2 phòng có 2 đơn không chồng nhau -> 200
        UUID type2 = createRoomTypeViaApi("RT6902B-" + nextSeq(), 2, 600_000);
        UUID r2a = createRoomViaApi("P69B" + nextSeq(), type2);
        createRoomViaApi("P69C" + nextSeq(), type2);
        saveNightlyReservation(type2, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), 2, 0, 0);
        saveNightlyReservation(type2, null, "CONFIRMED",
                LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 24), 2, 0, 0);

        postOutOfService(managerToken, r2a, "Bảo trì").andExpect(status().isOk());
        assertThat(roomRepository.findById(r2a).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");

        // Loại 2 phòng có 2 đơn chồng nhau -> 409
        UUID type3 = createRoomTypeViaApi("RT6902C-" + nextSeq(), 2, 600_000);
        UUID r3a = createRoomViaApi("P69D" + nextSeq(), type3);
        createRoomViaApi("P69E" + nextSeq(), type3);
        saveNightlyReservation(type3, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 23), 2, 0, 0);
        saveNightlyReservation(type3, null, "CONFIRMED",
                LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 25), 2, 0, 0);

        postOutOfService(managerToken, r3a, "Bảo trì").andExpect(status().isConflict());
        assertThat(roomRepository.findById(r3a).orElseThrow().getStatus()).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("TS05-BR69-02b: Đơn HOURLY 12:00–14:00 nằm giữa 2 đơn NIGHTLY (200); đổi thành 11:00–13:00 (409)")
    void ts05_br69_02b_hourlySlotBetweenNightlyCheckOutAndCheckIn() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT6902H-" + nextSeq(), 2, 600_000);
        UUID room1 = createRoomViaApi("H69A" + nextSeq(), typeId);
        createRoomViaApi("H69B" + nextSeq(), typeId);

        // NIGHTLY trả 2026-12-20 12:00
        saveNightlyReservation(typeId, null, "CONFIRMED",
                LocalDate.of(2026, 12, 19), LocalDate.of(2026, 12, 20), 2, 0, 0);
        // NIGHTLY nhận 2026-12-20 14:00
        saveNightlyReservation(typeId, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 21), 2, 0, 0);
        // HOURLY 12:00–14:00 ngày 2026-12-20 -> không chồng ai
        UUID hourlyId = saveHourlyReservation(typeId, null, "CONFIRMED",
                LocalDate.of(2026, 12, 20), LocalTime.of(12, 0), 2);

        postOutOfService(managerToken, room1, "Bảo trì").andExpect(status().isOk());
        assertThat(roomRepository.findById(room1).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");

        // Đưa về AVAILABLE và đổi HOURLY thành 11:00–13:00 (chồng với NIGHTLY trả 12:00)
        mvc.perform(post("/rooms/{id}/return-to-service", room1).header("Authorization", managerToken))
                .andExpect(status().isOk());
        ReservationEntity hourly = reservationRepository.findById(hourlyId).orElseThrow();
        hourly.setHourlyStartTime(LocalTime.of(11, 0));
        hourly.setHourlyDurationHours((short) 2);
        reservationRepository.saveAndFlush(hourly);

        postOutOfService(managerToken, room1, "Bảo trì").andExpect(status().isConflict());
        assertThat(roomRepository.findById(room1).orElseThrow().getStatus()).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("TS05-BR69-02c: Loại 1 phòng chỉ có đơn CANCELLED, NO_SHOW, CHECKED_OUT hoặc đã kết thúc trước hiện tại vẫn bảo trì được (200)")
    void ts05_br69_02c_inactiveOrPastReservationsDoNotBlockMaintenance() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT6902P-" + nextSeq(), 2, 600_000);
        UUID roomId = createRoomViaApi("P69X" + nextSeq(), typeId);

        saveCancelledReservation(typeId, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22));
        saveNoShowReservation(typeId, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22));
        saveCheckedOutReservation(typeId, roomId, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 6));
        // Đơn CONFIRMED nhưng đã kết thúc trước NOW (2026-12-11 10:00 VN): HOURLY 07:00-09:00 ngày 2026-12-11
        saveHourlyReservation(typeId, null, "CONFIRMED",
                LocalDate.of(2026, 12, 11), LocalTime.of(7, 0), 2);

        postOutOfService(managerToken, roomId, "Bảo trì khi không còn nhu cầu tương lai")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OUT_OF_SERVICE"));
        assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");
    }

    @Test
    @DisplayName("TS05-BR69-02d: Loại 2 phòng có đơn CHECKED_IN ở phòng 1 và đơn CONFIRMED chồng giờ -> bảo trì phòng 2 trả 409")
    void ts05_br69_02d_checkedInReservationCountsTowardSupplyDemand() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT6902D-" + nextSeq(), 2, 600_000);
        UUID room1 = createRoomViaApi("D69A" + nextSeq(), typeId);
        UUID room2 = createRoomViaApi("D69B" + nextSeq(), typeId);

        setRoomStatus(room1, "OCCUPIED", null);
        saveCheckedInReservation(typeId, room1,
                LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 15), 2, 0, 0);
        saveNightlyReservation(typeId, null, "CONFIRMED",
                LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 14), 2, 0, 0);

        postOutOfService(managerToken, room2, "Bảo trì phòng 2").andExpect(status().isConflict());
        assertThat(roomRepository.findById(room2).orElseThrow().getStatus()).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("TS05-BR69-03: Bảo trì phòng CLEANING hủy nhiệm vụ dọn PENDING và IN_PROGRESS trong cùng giao dịch")
    void ts05_br69_03_maintenanceCancelsOpenCleaningTasks() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT6903-" + nextSeq(), 2, 600_000);
        UUID roomPending = createRoomViaApi("C69P" + nextSeq(), typeId);
        UUID roomInProgress = createRoomViaApi("C69I" + nextSeq(), typeId);

        UUID res1 = saveCheckedOutReservation(typeId, roomPending, LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10));
        setRoomStatus(roomPending, "CLEANING", null);
        UUID taskPendingId = saveCleaningTask(roomPending, res1, "PENDING", null);

        UUID res2 = saveCheckedOutReservation(typeId, roomInProgress, LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10));
        setRoomStatus(roomInProgress, "CLEANING", null);
        UUID taskInProgressId = saveCleaningTask(roomInProgress, res2, "IN_PROGRESS", housekeeperUser);

        postOutOfService(managerToken, roomPending, "Sửa vòi sen").andExpect(status().isOk());
        assertThat(roomRepository.findById(roomPending).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");
        assertThat(cleaningTaskRepository.findById(taskPendingId).orElseThrow().getStatus()).isEqualTo("CANCELLED");

        postOutOfService(managerToken, roomInProgress, "Sửa điều hòa").andExpect(status().isOk());
        assertThat(roomRepository.findById(roomInProgress).orElseThrow().getStatus()).isEqualTo("OUT_OF_SERVICE");
        assertThat(cleaningTaskRepository.findById(taskInProgressId).orElseThrow().getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("TS05-BR65-02: return-to-service chỉ cho OUT_OF_SERVICE (200 & xóa lý do), từ chối CLEANING (409 & giữ task) và AVAILABLE (409)")
    void ts05_br65_02_returnToServiceOnlyFromOutOfService() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT6502-" + nextSeq(), 2, 600_000);
        UUID oosRoom = createRoomViaApi("R65A" + nextSeq(), typeId);
        UUID cleaningRoom = createRoomViaApi("R65B" + nextSeq(), typeId);
        UUID availableRoom = createRoomViaApi("R65C" + nextSeq(), typeId);

        postOutOfService(managerToken, oosRoom, "Thay khóa cửa").andExpect(status().isOk());

        UUID resId = saveCheckedOutReservation(typeId, cleaningRoom, LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10));
        setRoomStatus(cleaningRoom, "CLEANING", null);
        UUID taskId = saveCleaningTask(cleaningRoom, resId, "PENDING", null);

        // OUT_OF_SERVICE -> 200, xóa maintenanceReason
        mvc.perform(post("/rooms/{id}/return-to-service", oosRoom).header("Authorization", managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.maintenanceReason").doesNotExist());
        RoomEntity restored = roomRepository.findById(oosRoom).orElseThrow();
        assertThat(restored.getStatus()).isEqualTo("AVAILABLE");
        assertThat(restored.getMaintenanceReason()).isNull();

        // CLEANING -> 409, nhiệm vụ dọn giữ nguyên
        mvc.perform(post("/rooms/{id}/return-to-service", cleaningRoom).header("Authorization", managerToken))
                .andExpect(status().isConflict());
        assertThat(roomRepository.findById(cleaningRoom).orElseThrow().getStatus()).isEqualTo("CLEANING");
        assertThat(cleaningTaskRepository.findById(taskId).orElseThrow().getStatus()).isEqualTo("PENDING");

        // AVAILABLE -> 409
        mvc.perform(post("/rooms/{id}/return-to-service", availableRoom).header("Authorization", managerToken))
                .andExpect(status().isConflict());
        assertThat(roomRepository.findById(availableRoom).orElseThrow().getStatus()).isEqualTo("AVAILABLE");
    }

    // -------------------------------------------------------------------------
    // BR-77: Processing order 401 -> 403 -> 400
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("TS01-BR77-01: Thứ tự xử lý POST /rooms: không token + body sai (401), Lễ tân + body sai (403), Manager + JSON hỏng (400)")
    void ts01_br77_01_authBeforeBodyParsingOrder() throws Exception {
        long countBefore = roomRepository.count();

        mvc.perform(post("/rooms")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/rooms").header("Authorization", receptionistToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest());

        assertThat(roomRepository.count()).isEqualTo(countBefore);
    }

    // -------------------------------------------------------------------------
    // Concurrency tests: TS05-BR69-04, TS05-BR114-02, TS05-BR100-04
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("TS05-BR69-04: 100 vòng đồng thời bảo trì phòng duy nhất và giả lập đặt phòng khóa room_types")
    void ts05_br69_04_concurrentMaintenanceVsBooking100Iterations() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT6904-" + nextSeq(), 2, 600_000);
        UUID roomId = createRoomViaApi("C694" + nextSeq(), typeId);

        var executor = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 100; i++) {
                var barrier = new CyclicBarrier(2);
                int iteration = i;

                Future<Integer> oosFuture = executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return postOutOfService(managerToken, roomId, "Bảo trì vòng " + iteration)
                            .andReturn().getResponse().getStatus();
                });

                Future<Boolean> bookFuture = executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return Boolean.TRUE.equals(txTemplate.execute(status -> {
                        roomTypeRepository.lockById(typeId).orElseThrow();
                        long supply = roomRepository.countByRoomType_RoomTypeIdAndDeletedFalseAndStatusNot(
                                typeId, "OUT_OF_SERVICE");
                        if (supply <= 0) {
                            return false;
                        }
                        RoomTypeEntity rt = roomTypeRepository.findById(typeId).orElseThrow();
                        ReservationEntity res = buildBaseReservation(rt, null, "NIGHTLY", "CONFIRMED",
                                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 21), null, null, 2, 0, 0);
                        reservationRepository.saveAndFlush(res);
                        return true;
                    }));
                });

                int oosStatus = oosFuture.get(20, TimeUnit.SECONDS);
                boolean booked = bookFuture.get(20, TimeUnit.SECONDS);

                assertThat(oosStatus).isIn(200, 409);
                boolean oosSucceeded = (oosStatus == 200);
                assertThat(oosSucceeded ^ booked)
                        .as("Vòng %d: đúng một bên thành công (oosStatus=%d, booked=%s)", iteration, oosStatus, booked)
                        .isTrue();

                long activeSupply = roomRepository.countByRoomType_RoomTypeIdAndDeletedFalseAndStatusNot(
                        typeId, "OUT_OF_SERVICE");
                int activeResCount = reservationRepository.findByRoomType_RoomTypeIdAndStatusIn(
                        typeId, List.of("CONFIRMED", "CHECKED_IN")).size();
                assertThat(activeResCount > 0 && activeSupply == 0)
                        .as("Vòng %d: không bao giờ có đơn hiệu lực mà nguồn cung bằng 0", iteration)
                        .isFalse();

                // Reset trạng thái cho vòng tiếp theo
                txTemplate.executeWithoutResult(status -> {
                    List<ReservationEntity> created = reservationRepository.findByRoomType_RoomTypeIdAndStatusIn(
                            typeId, List.of("CONFIRMED", "CHECKED_IN"));
                    if (!created.isEmpty()) {
                        reservationRepository.deleteAll(created);
                        reservationRepository.flush();
                    }
                    RoomEntity r = roomRepository.findById(roomId).orElseThrow();
                    r.setStatus("AVAILABLE");
                    r.setMaintenanceReason(null);
                    roomRepository.saveAndFlush(r);
                });
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("TS05-BR69-04b: Khóa bi quan room_types chặn bảo trì cho đến khi giao dịch đặt phòng commit (409)")
    void ts05_br69_04b_deterministicPessimisticLockBlocksMaintenanceUntilBookingCommits() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT6904B-" + nextSeq(), 2, 600_000);
        UUID roomId = createRoomViaApi("L694" + nextSeq(), typeId);

        var executor = Executors.newFixedThreadPool(2);
        var locked = new CountDownLatch(1);
        var bSubmitted = new CountDownLatch(1);
        var bFutureRef = new AtomicReference<Future<Integer>>();
        var bDoneBeforeSave = new AtomicBoolean(true);

        try {
            Future<UUID> aFuture = executor.submit(() -> txTemplate.execute(status -> {
                roomTypeRepository.lockById(typeId).orElseThrow();
                locked.countDown();
                try {
                    assertThat(bSubmitted.await(10, TimeUnit.SECONDS)).isTrue();
                    Thread.sleep(1_500L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                }
                Future<Integer> bf = bFutureRef.get();
                bDoneBeforeSave.set(bf == null || bf.isDone());
                RoomTypeEntity rt = roomTypeRepository.findById(typeId).orElseThrow();
                ReservationEntity res = buildBaseReservation(rt, null, "NIGHTLY", "CONFIRMED",
                        LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), null, null, 2, 0, 0);
                return reservationRepository.saveAndFlush(res).getReservationId();
            }));

            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            Future<Integer> bFuture = executor.submit(() ->
                    postOutOfService(managerToken, roomId, "Bảo trì khi loại phòng đang bị khóa")
                            .andReturn().getResponse().getStatus());
            bFutureRef.set(bFuture);
            bSubmitted.countDown();

            UUID savedResId = aFuture.get(20, TimeUnit.SECONDS);
            int bStatus = bFuture.get(20, TimeUnit.SECONDS);

            assertThat(bDoneBeforeSave.get())
                    .as("Luồng B không được hoàn tất trước khi luồng A nhả khóa và commit")
                    .isFalse();
            assertThat(bStatus).isEqualTo(409);
            assertThat(roomRepository.findById(roomId).orElseThrow().getStatus()).isEqualTo("AVAILABLE");
            assertThat(reservationRepository.findById(savedResId)).isPresent();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("TS05-BR114-02: 100 vòng đồng thời bảo trì phòng CLEANING và nhân viên bấm DONE qua API")
    void ts05_br114_02_concurrentMaintenanceVsCleaningDone100Iterations() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT11402-" + nextSeq(), 2, 600_000);
        UUID roomId = createRoomViaApi("C114" + nextSeq(), typeId);

        var executor = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 100; i++) {
                int iteration = i;
                UUID resId = saveCheckedOutReservation(typeId, roomId,
                        LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2));
                setRoomStatus(roomId, "CLEANING", null);
                UUID taskId = saveCleaningTask(roomId, resId, "IN_PROGRESS", housekeeperUser);

                var barrier = new CyclicBarrier(2);

                Future<Integer> oosFuture = executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return postOutOfService(managerToken, roomId, "Bảo trì HK vòng " + iteration)
                            .andReturn().getResponse().getStatus();
                });

                Future<Integer> doneFuture = executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return mvc.perform(patch("/cleaning-tasks/{id}/status", taskId)
                                    .header("Authorization", housekeeperToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"status":"DONE"}
                                            """))
                            .andReturn().getResponse().getStatus();
                });

                int oosStatus = oosFuture.get(20, TimeUnit.SECONDS);
                int doneStatus = doneFuture.get(20, TimeUnit.SECONDS);

                assertThat(oosStatus).as("Vòng %d: oosStatus không được là 500", iteration).isIn(200, 409);
                assertThat(doneStatus).as("Vòng %d: doneStatus không được là 500", iteration).isIn(200, 409);

                String finalTaskStatus = cleaningTaskRepository.findById(taskId).orElseThrow().getStatus();
                String finalRoomStatus = roomRepository.findById(roomId).orElseThrow().getStatus();

                boolean validState =
                        ("DONE".equals(finalTaskStatus) && ("AVAILABLE".equals(finalRoomStatus) || "OUT_OF_SERVICE".equals(finalRoomStatus)))
                                || ("CANCELLED".equals(finalTaskStatus) && "OUT_OF_SERVICE".equals(finalRoomStatus));
                assertThat(validState)
                        .as("Vòng %d: trạng thái cuối không nhất quán: task=%s, room=%s (oos=%d, done=%d)",
                                iteration, finalTaskStatus, finalRoomStatus, oosStatus, doneStatus)
                        .isTrue();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("TS05-BR100-04: 2 luồng tạo cùng số phòng và 2 luồng tạo cùng tên loại: mỗi cặp một 201, một 409")
    void ts05_br100_04_concurrentDuplicateRoomNumberAndRoomTypeName() throws Exception {
        UUID typeId = createRoomTypeViaApi("RT10004-" + nextSeq(), 2, 600_000);
        var executor = Executors.newFixedThreadPool(2);
        try {
            // 2 luồng tạo cùng số phòng
            String dupRoomNumber = "CONC" + nextSeq();
            var roomBarrier = new CyclicBarrier(2);
            Future<Integer> r1 = executor.submit(() -> {
                roomBarrier.await(10, TimeUnit.SECONDS);
                return mvc.perform(post("/rooms").header("Authorization", managerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomNumber", dupRoomNumber, "roomTypeId", typeId))))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> r2 = executor.submit(() -> {
                roomBarrier.await(10, TimeUnit.SECONDS);
                return mvc.perform(post("/rooms").header("Authorization", managerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of("roomNumber", dupRoomNumber.toLowerCase(), "roomTypeId", typeId))))
                        .andReturn().getResponse().getStatus();
            });
            List<Integer> roomStatuses = List.of(r1.get(20, TimeUnit.SECONDS), r2.get(20, TimeUnit.SECONDS))
                    .stream().sorted().toList();
            assertThat(roomStatuses).containsExactly(201, 409);
            assertThat(roomRepository.findByRoomNumberIgnoreCaseAndDeletedFalse(dupRoomNumber)).isPresent();

            // 2 luồng tạo cùng tên loại phòng
            String dupTypeName = "ConcType-" + nextSeq();
            var typeBarrier = new CyclicBarrier(2);
            Future<Integer> t1 = executor.submit(() -> {
                typeBarrier.await(10, TimeUnit.SECONDS);
                return mvc.perform(post("/room-types").header("Authorization", managerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of(
                                        "name", dupTypeName, "maxCapacity", 2, "baseNightlyRate", 700_000))))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> t2 = executor.submit(() -> {
                typeBarrier.await(10, TimeUnit.SECONDS);
                return mvc.perform(post("/room-types").header("Authorization", managerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json.writeValueAsString(Map.of(
                                        "name", " " + dupTypeName.toLowerCase() + " ", "maxCapacity", 2, "baseNightlyRate", 700_000))))
                        .andReturn().getResponse().getStatus();
            });
            List<Integer> typeStatuses = List.of(t1.get(20, TimeUnit.SECONDS), t2.get(20, TimeUnit.SECONDS))
                    .stream().sorted().toList();
            assertThat(typeStatuses).containsExactly(201, 409);
            assertThat(roomTypeRepository.findByTrimmedNameIgnoreCase(dupTypeName)).isPresent();
        } finally {
            executor.shutdownNow();
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static int nextSeq() {
        return SEQ.getAndIncrement();
    }

    private String login(String username) throws Exception {
        MvcResult res = mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + readField(res, "token");
    }

    private UUID createRoomTypeViaApi(String name, int maxCapacity, long rate) throws Exception {
        MvcResult res = mvc.perform(post("/room-types").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", name,
                                "maxCapacity", maxCapacity,
                                "baseNightlyRate", rate
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readField(res, "id"));
    }

    private UUID createRoomViaApi(String roomNumber, UUID roomTypeId) throws Exception {
        MvcResult res = mvc.perform(post("/rooms").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "roomNumber", roomNumber,
                                "roomTypeId", roomTypeId
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readField(res, "id"));
    }

    private org.springframework.test.web.servlet.ResultActions putRoomTypeRaw(String token, UUID id, String body) throws Exception {
        return mvc.perform(put("/room-types/{id}", id)
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private org.springframework.test.web.servlet.ResultActions postOutOfService(String token, UUID roomId, String reason) throws Exception {
        return mvc.perform(post("/rooms/{id}/out-of-service", roomId)
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", reason))));
    }

    private void assertRoomTypeInDb(UUID id, String expectedName, int expectedCapacity, long expectedRate) {
        RoomTypeEntity entity = roomTypeRepository.findById(id).orElseThrow();
        assertThat(entity.getRoomTypeName()).isEqualTo(expectedName);
        assertThat(entity.getMaxCapacity()).isEqualTo((short) expectedCapacity);
        assertThat(entity.getBaseNightlyRate()).isEqualByComparingTo(BigDecimal.valueOf(expectedRate));
    }

    private void setRoomStatus(UUID roomId, String status, String reason) {
        RoomEntity entity = roomRepository.findById(roomId).orElseThrow();
        entity.setStatus(status);
        entity.setMaintenanceReason(reason);
        roomRepository.saveAndFlush(entity);
    }

    private UUID saveNightlyReservation(
            UUID roomTypeId,
            UUID assignedRoomId,
            String status,
            LocalDate checkIn,
            LocalDate checkOut,
            int adults,
            int child6to11,
            int childUnder6
    ) {
        RoomTypeEntity rt = roomTypeRepository.findById(roomTypeId).orElseThrow();
        RoomEntity room = assignedRoomId != null ? roomRepository.findById(assignedRoomId).orElseThrow() : null;
        ReservationEntity res = buildBaseReservation(rt, room, "NIGHTLY", status,
                checkIn, checkOut, null, null, adults, child6to11, childUnder6);
        return reservationRepository.saveAndFlush(res).getReservationId();
    }

    private UUID saveHourlyReservation(
            UUID roomTypeId,
            UUID assignedRoomId,
            String status,
            LocalDate date,
            LocalTime startTime,
            int durationHours
    ) {
        RoomTypeEntity rt = roomTypeRepository.findById(roomTypeId).orElseThrow();
        RoomEntity room = assignedRoomId != null ? roomRepository.findById(assignedRoomId).orElseThrow() : null;
        ReservationEntity res = buildBaseReservation(rt, room, "HOURLY", status,
                date, date, startTime, (short) durationHours, 1, 0, 0);
        return reservationRepository.saveAndFlush(res).getReservationId();
    }

    private UUID saveCheckedInReservation(
            UUID roomTypeId,
            UUID assignedRoomId,
            LocalDate checkIn,
            LocalDate checkOut,
            int adults,
            int child6to11,
            int childUnder6
    ) {
        RoomTypeEntity rt = roomTypeRepository.findById(roomTypeId).orElseThrow();
        RoomEntity room = roomRepository.findById(assignedRoomId).orElseThrow();
        ReservationEntity res = buildBaseReservation(rt, room, "NIGHTLY", "CHECKED_IN",
                checkIn, checkOut, null, null, adults, child6to11, childUnder6);
        res.setActualCheckInTime(Instant.parse("2026-12-10T07:00:00Z"));
        return reservationRepository.saveAndFlush(res).getReservationId();
    }

    private UUID saveCheckedOutReservation(UUID roomTypeId, UUID assignedRoomId, LocalDate checkIn, LocalDate checkOut) {
        RoomTypeEntity rt = roomTypeRepository.findById(roomTypeId).orElseThrow();
        RoomEntity room = roomRepository.findById(assignedRoomId).orElseThrow();
        ReservationEntity res = buildBaseReservation(rt, room, "NIGHTLY", "CHECKED_OUT",
                checkIn, checkOut, null, null, 1, 0, 0);
        res.setActualCheckInTime(Instant.parse("2026-12-01T07:00:00Z"));
        res.setActualCheckOutTime(Instant.parse("2026-12-02T05:00:00Z"));
        return reservationRepository.saveAndFlush(res).getReservationId();
    }

    private UUID saveCancelledReservation(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut) {
        RoomTypeEntity rt = roomTypeRepository.findById(roomTypeId).orElseThrow();
        ReservationEntity res = buildBaseReservation(rt, null, "NIGHTLY", "CANCELLED",
                checkIn, checkOut, null, null, 1, 0, 0);
        res.setCancelledAt(NOW.minusSeconds(3600));
        return reservationRepository.saveAndFlush(res).getReservationId();
    }

    private UUID saveNoShowReservation(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut) {
        RoomTypeEntity rt = roomTypeRepository.findById(roomTypeId).orElseThrow();
        ReservationEntity res = buildBaseReservation(rt, null, "NIGHTLY", "NO_SHOW",
                checkIn, checkOut, null, null, 1, 0, 0);
        res.setNoShowAt(NOW.minusSeconds(3600));
        res.setDepositForfeited(true);
        return reservationRepository.saveAndFlush(res).getReservationId();
    }

    private ReservationEntity buildBaseReservation(
            RoomTypeEntity rt,
            RoomEntity assignedRoom,
            String bookingType,
            String status,
            LocalDate checkIn,
            LocalDate checkOut,
            LocalTime hourlyStart,
            Short hourlyDuration,
            int adults,
            int child6to11,
            int childUnder6
    ) {
        ReservationEntity res = new ReservationEntity();
        res.setBookingType(bookingType);
        res.setRoomType(rt);
        res.setAssignedRoom(assignedRoom);
        res.setCreatedByUserId(receptionistUser.getUserId());
        res.setStatus(status);
        res.setGuestName("Khach Test");
        res.setGuestPhone("0901234567");
        res.setAdultCount((short) adults);
        res.setChild6to11Count((short) child6to11);
        res.setChildUnder6Count((short) childUnder6);
        res.setCheckInDate(checkIn);
        res.setCheckOutDate(checkOut);
        res.setHourlyStartTime(hourlyStart);
        res.setHourlyDurationHours(hourlyDuration);
        res.setDepositRequired(new BigDecimal("200000"));
        res.setDepositPaid(new BigDecimal("200000"));
        res.setSnapNightlyRate(rt.getBaseNightlyRate());
        res.setSnapDepositRatePercent(new BigDecimal("30.00"));
        res.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        res.setSnapVatRatePercent(new BigDecimal("10.00"));
        res.setCreatedAt(NOW.minusSeconds(7200));
        return res;
    }

    private UUID saveCleaningTask(UUID roomId, UUID reservationId, String status, UserEntity assignee) {
        CleaningTaskEntity task = new CleaningTaskEntity();
        task.setRoom(roomRepository.findById(roomId).orElseThrow());
        task.setReservationId(reservationId);
        task.setStatus(status);
        task.setAssignedHousekeeper(assignee);
        task.setCreatedAt(NOW.minusSeconds(600));
        return cleaningTaskRepository.saveAndFlush(task).getTaskId();
    }

    private String readField(MvcResult result, String field) throws Exception {
        JsonNode root = json.readTree(result.getResponse().getContentAsString());
        return root.path(field).asText();
    }
}
