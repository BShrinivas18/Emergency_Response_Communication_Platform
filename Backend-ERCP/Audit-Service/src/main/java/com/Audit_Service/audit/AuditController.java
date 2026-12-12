package com.Audit_Service.audit;

import org.ercp.audit.AuditPoint;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController
@RequestMapping("/audit")
public class AuditController {
    private final AuditJournal journal;
    public AuditController(AuditJournal journal) { this.journal = journal; }

    @GetMapping("/events")
    public ResponseEntity<AuditJournal.Page> events(@RequestParam(required = false) Integer incidentId,
            @RequestParam(required = false) AuditStage stage, @RequestParam(required = false) Long before) {
        if (incidentId != null && incidentId <= 0 || before != null && before <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a positive incident ID or cursor");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(journal.browse(incidentId, stage, before));
    }

    @PostMapping("/internal/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void append(@RequestBody List<AuditPoint> points) {
        try {
            journal.append(points);
        } catch (IllegalArgumentException badEvent) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid audit event", badEvent);
        }
    }
}
