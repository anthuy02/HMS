package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.util.Map;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_report_be12")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReportApiIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void eventDatesUseVietnamTimeAndMoneyStreamsAreIndependent() throws Exception {
        String manager = login("quanly01");
        UUID user = jdbc.queryForObject("select user_id from users where username='quanly01'", UUID.class);
        UUID type = jdbc.queryForObject("select room_type_id from room_types where room_type_name='STANDARD'", UUID.class);
        UUID room = UUID.randomUUID();
        jdbc.update("insert into rooms(room_id,room_number,room_type_id,status) values (?,? ,?,'CLEANING')", room, room.toString().substring(0,8), type);
        UUID cancelled = reservation(user,type,null,"CANCELLED","2025-12-31T17:00:00Z","2026-01-01T17:00:00Z",null,null,120);
        UUID noShow = reservation(user,type,null,"NO_SHOW","2026-01-01T16:59:59Z",null,"2026-01-01T16:59:59Z",null,180);
        UUID checkedOut = reservation(user,type,room,"CHECKED_OUT","2026-01-01T17:00:00Z",null,null,"2026-01-01T17:00:00Z",0);
        reservation(user,type,null,"CONFIRMED","2025-12-31T16:59:59Z",null,null,null,0);
        jdbc.update("""
            insert into invoices(reservation_id,issued_by_user_id,room_charge,service_fee_base,service_fee,
              taxable_amount,vat_amount,total_amount,deposit_paid,amount_due)
            values (?,?,500,500,0,500,0,500,0,500)
            """,checkedOut,user);
        payment(user,cancelled,"DEPOSIT_REFUND","SUCCEEDED",100,"2026-01-01T16:59:59Z");
        payment(user,checkedOut,"CHECKOUT_REFUND","SUCCEEDED",200,"2026-01-01T17:00:00Z");
        payment(user,noShow,"DEPOSIT_REFUND","FAILED",999,"2026-01-01T17:00:00Z");
        mvc.perform(get("/reports/bookings").header("Authorization",manager).param("from","2026-01-01").param("to","2026-01-02"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bookings").value(3))
                .andExpect(jsonPath("$.cancellations").value(1)).andExpect(jsonPath("$.noShows").value(1))
                .andExpect(jsonPath("$.cancellationRate").value(33.3))
                .andExpect(jsonPath("$.daily[0].bookings").value(2)).andExpect(jsonPath("$.daily[0].noShows").value(1))
                .andExpect(jsonPath("$.daily[1].bookings").value(1)).andExpect(jsonPath("$.daily[1].cancellations").value(1));
        mvc.perform(get("/reports/revenue").header("Authorization",manager).param("from","2026-01-01").param("to","2026-01-02"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalRevenue").value(500))
                .andExpect(jsonPath("$.totalRefunds").value(300)).andExpect(jsonPath("$.totalForfeitedDeposits").value(300))
                .andExpect(jsonPath("$.daily[0].revenue").value(0)).andExpect(jsonPath("$.daily[0].refunds").value(100))
                .andExpect(jsonPath("$.daily[1].revenue").value(500)).andExpect(jsonPath("$.daily[1].refunds").value(200));
    }

    @Test
    void invalidAndEmptyPeriodsAndRoles() throws Exception {
        String manager = login("quanly01"), reception = login("letan01"), housekeeper = login("donphong01");
        for (String path : new String[]{"/reports/revenue", "/reports/bookings"}) {
            mvc.perform(get(path).header("Authorization",manager)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REPORT_PERIOD"));
            mvc.perform(get(path).header("Authorization",manager).param("from","2026-02-30").param("to","2026-03-01")).andExpect(status().isBadRequest());
            mvc.perform(get(path).header("Authorization",manager).param("from","2026-03-02").param("to","2026-03-01")).andExpect(status().isBadRequest());
            mvc.perform(get(path).header("Authorization",manager).param("from","2028-01-01").param("to","2029-01-01")).andExpect(status().isBadRequest());
            mvc.perform(get(path).header("Authorization",manager).param("from","2028-01-01").param("to","2028-12-31")).andExpect(status().isOk()).andExpect(jsonPath("$.daily.length()").value(366));
            mvc.perform(get(path).header("Authorization",reception).param("from","2026-01-01").param("to","2026-01-01")).andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization",housekeeper)).andExpect(status().isForbidden());
        }
        mvc.perform(get("/reports/bookings").header("Authorization",manager).param("from","2034-01-01").param("to","2034-01-01"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bookings").value(0)).andExpect(jsonPath("$.cancellationRate").value(0));
        mvc.perform(get("/reports/revenue").header("Authorization",manager).param("from","2034-01-01").param("to","2034-01-01"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalRevenue").value(0)).andExpect(jsonPath("$.totalRefunds").value(0));
        mvc.perform(get("/reports/today-operations").header("Authorization",reception)).andExpect(status().isOk());
        mvc.perform(get("/reports/room-status").header("Authorization",reception)).andExpect(status().isOk());
        mvc.perform(get("/reports/today-operations").header("Authorization",housekeeper)).andExpect(status().isForbidden());
        mvc.perform(get("/reports/room-status").header("Authorization",housekeeper)).andExpect(status().isForbidden());
    }

    @Test
    void liveRoomCountsExcludeDeletedAndTodayOperationsMatchAcrossRoles() throws Exception {
        String manager = login("quanly01"), reception = login("letan01");
        var beforeRoom = json.readTree(mvc.perform(get("/reports/room-status").header("Authorization",manager))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var beforeToday = json.readTree(mvc.perform(get("/reports/today-operations").header("Authorization",manager))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        UUID type = jdbc.queryForObject("select room_type_id from room_types where room_type_name='STANDARD'", UUID.class);
        UUID user = jdbc.queryForObject("select user_id from users where username='quanly01'", UUID.class);
        for (String state : new String[]{"AVAILABLE", "RESERVED", "OCCUPIED", "CLEANING", "OUT_OF_SERVICE"}) {
            UUID id = UUID.randomUUID();
            jdbc.update("insert into rooms(room_id,room_number,room_type_id,status,maintenance_reason) values (?,?,?,?,?)",
                    id,id.toString().substring(0,8),type,state,state.equals("OUT_OF_SERVICE") ? "Maintenance" : null);
        }
        UUID deleted = UUID.randomUUID();
        jdbc.update("insert into rooms(room_id,room_number,room_type_id,status,deleted) values (?,?,?,'AVAILABLE',true)",
                deleted,deleted.toString().substring(0,8),type);
        var afterRoom = json.readTree(mvc.perform(get("/reports/room-status").header("Authorization",reception))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (String key : new String[]{"available", "reserved", "occupied", "cleaning", "outOfService"})
            org.assertj.core.api.Assertions.assertThat(afterRoom.get(key).asLong()).isEqualTo(beforeRoom.get(key).asLong() + 1);
        org.assertj.core.api.Assertions.assertThat(afterRoom.get("total").asLong()).isEqualTo(beforeRoom.get("total").asLong() + 5);
        for (String state : new String[]{"CONFIRMED", "CANCELLED"}) {
            jdbc.update("""
                insert into reservations(booking_type,room_type_id,created_by_user_id,status,guest_name,guest_phone,
                    adult_count,check_in_date,check_out_date,deposit_required,deposit_paid,snap_nightly_rate,
                    snap_deposit_rate_percent,snap_service_fee_rate_percent,snap_vat_rate_percent,cancelled_at)
                values ('NIGHTLY',?,?,?,'Khach Today','0901234567',1,?, ?,0,0,500,30,5,10,
                    case when ? = 'CANCELLED' then now() else null end)
                """,type,user,state,java.time.LocalDate.now(com.team12.hms.domain.common.ClockProvider.ZONE_VN),
                    java.time.LocalDate.now(com.team12.hms.domain.common.ClockProvider.ZONE_VN).plusDays(1),state);
        }
        var afterToday = json.readTree(mvc.perform(get("/reports/today-operations").header("Authorization",reception))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(afterToday.get("expectedCheckIn").asLong()).isEqualTo(beforeToday.get("expectedCheckIn").asLong() + 1);
        org.assertj.core.api.Assertions.assertThat(afterToday.get("cancelledToday").asLong()).isEqualTo(beforeToday.get("cancelledToday").asLong() + 1);
        var managerToday = json.readTree(mvc.perform(get("/reports/today-operations").header("Authorization",manager))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(managerToday).isEqualTo(afterToday);
    }

    private String login(String name) throws Exception {
        var result = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username",name,"password","Hotel@2026"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }
    private UUID reservation(UUID user, UUID type, UUID room, String status, String created,
                             String cancelled, String noShow, String checkout, int deposit) {
        return jdbc.queryForObject("""
            insert into reservations(booking_type,room_type_id,assigned_room_id,created_by_user_id,status,guest_name,guest_phone,
              adult_count,check_in_date,check_out_date,deposit_required,deposit_paid,deposit_forfeited,snap_nightly_rate,
              snap_deposit_rate_percent,snap_service_fee_rate_percent,snap_vat_rate_percent,created_at,cancelled_at,no_show_at,
              actual_check_in_time,actual_check_out_time)
            values ('NIGHTLY',?,?,?,?,'Khach Test','0901234567',1,'2025-12-30','2025-12-31',0,?,?,500,30,5,10,
              ?::timestamptz,?::timestamptz,?::timestamptz,?::timestamptz,?::timestamptz) returning reservation_id
            """, UUID.class,type,room,user,status,deposit,deposit>0,created,cancelled,noShow,
                checkout == null ? null : "2025-12-30T10:00:00Z",checkout);
    }
    private void payment(UUID user, UUID reservation, String type, String status, int amount, String created) {
        String id = UUID.randomUUID().toString();
        jdbc.update("insert into payment_transactions(transaction_id,reservation_id,created_by_user_id,type,amount,status,idempotency_key,created_at) values (?,?,?,?,?,?,?,?::timestamptz)",
                id,reservation,user,type,amount,status,id,created);
    }
}
