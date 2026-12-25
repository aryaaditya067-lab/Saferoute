package com.saferoute.gov;

import com.saferoute.community.CommunityService;
import com.saferoute.ingest.BackfillService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Government Portal. Everything except the sign-in needs {@code Authorization: Bearer <token>}. */
@RestController
@RequestMapping("/api/v1/gov")
public class GovController {

    public record ReportsResponse(List<CommunityService.ManagedSpot> reports) {}

    public record StatusChange(String status, String note) {}

    private final GovAuth auth;
    private final GovDashboardService dashboards;
    private final CommunityService community;
    private final BackfillService backfill;

    public GovController(GovAuth auth, GovDashboardService dashboards, CommunityService community, BackfillService backfill) {
        this.auth = auth;
        this.dashboards = dashboards;
        this.community = community;
        this.backfill = backfill;
    }

    @PostMapping("/login")
    public GovAuth.Session login(@RequestBody GovAuth.Login body, HttpServletRequest request) {
        return auth.login(body, request.getRemoteAddr());
    }

    @GetMapping("/dashboard")
    public GovDashboardService.Dashboard dashboard(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "13w") String period) {
        auth.require(authorization);
        return dashboards.dashboard(period, "running".equals(backfill.status().state()));
    }

    /** {@code complaints} is null when the BBMP data isn't available. */
    @GetMapping("/complaints")
    public Map<String, GovDashboardService.Complaints> complaints(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        auth.require(authorization);
        return Collections.singletonMap("complaints", dashboards.complaints());
    }

    @GetMapping("/reports")
    public ReportsResponse reports(@RequestHeader(value = "Authorization", required = false) String authorization) {
        auth.require(authorization);
        return new ReportsResponse(community.managedSpots().stream().map(this::withArea).toList());
    }

    @PostMapping("/reports/{id}/status")
    public CommunityService.ManagedSpot changeStatus(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable long id, @RequestBody StatusChange body) {
        GovAuth.Officer officer = auth.require(authorization);
        return withArea(community.act(id, body.status(), body.note(), officer.name(), officer.email()));
    }

    private CommunityService.ManagedSpot withArea(CommunityService.ManagedSpot spot) {
        return spot.inArea(dashboards.areaName(spot.lat(), spot.lng()));
    }
}
