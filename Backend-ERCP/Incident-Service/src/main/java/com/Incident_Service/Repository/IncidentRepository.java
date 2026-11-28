package com.Incident_Service.Repository;

import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Model.Incident;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident,Integer> {
    List<Incident> findByStatus(IncidentStatus status);
    List<Incident> findByVictimId(int victimId);
    Optional<Incident> findByErssHandoffRequestId(UUID requestId);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query("update Incident i set i.locationId = :location where i.incidentId = :id and i.locationId = 0 and i.status = :status and i.erssHandoff.state is null")
    int confirmPending(int id, int location, IncidentStatus status);

    @Query(value = """
            SELECT * FROM incidents
            WHERE erss_next_attempt_at <= CURRENT_TIMESTAMP
            ORDER BY erss_next_attempt_at, incident_id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Incident> lockNextErssHandoff();
}
