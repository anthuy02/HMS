package com.team12.hms.web.controller;

import com.team12.hms.application.port.in.ReportUseCase;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
@RequestMapping("/reports")
public class ReportController {
    private final ReportUseCase reports;
    public ReportController(ReportUseCase reports) { this.reports = reports; }

    @GetMapping("/room-status")
    public Map<String, Long> roomStatus() { return reports.getRoomStatusCounts(); }
    @GetMapping("/today-operations")
    public Map<String, Object> today() { return reports.getTodayOperations(); }
    @GetMapping("/revenue")
    public Map<String, Object> revenue(@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        return reports.getRevenueReport(from, to);
    }
    @GetMapping("/bookings")
    public Map<String, Object> bookings(@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        return reports.getBookingReport(from, to);
    }
}
