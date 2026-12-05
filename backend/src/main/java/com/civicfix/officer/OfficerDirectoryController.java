package com.civicfix.officer;

import com.civicfix.common.ApiResponse;
import com.civicfix.security.UserPrincipal;
import com.civicfix.supervisor.SupervisorService;
import com.civicfix.supervisor.dto.SupervisorWorkerResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * OfficerDirectoryController — Exposes live active field worker directory
 * to municipal officers, supervisors, and administrators so assignment dropdowns
 * reflect authoritative PostgreSQL account status and workload.
 */
@RestController
@RequestMapping("/api/officer")
@PreAuthorize("hasAnyRole('OFFICER', 'SUPERVISOR', 'ADMIN')")
public class OfficerDirectoryController {

    private final SupervisorService supervisorService;

    public OfficerDirectoryController(SupervisorService supervisorService) {
        this.supervisorService = supervisorService;
    }

    @GetMapping("/workers")
    public ResponseEntity<ApiResponse<List<SupervisorWorkerResponse>>> getActiveWorkers(
            @RequestParam(required = false) String department,
            @AuthenticationPrincipal UserPrincipal principal) {
        List<SupervisorWorkerResponse> workers = supervisorService.getActiveWorkers(principal, department);
        return ResponseEntity.ok(ApiResponse.success(workers));
    }
}
