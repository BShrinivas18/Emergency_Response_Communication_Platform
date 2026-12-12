package com.Incident_Service.Repository;

import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Model.Incident;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident,Integer> {
    @Query(value="select * from incidents where coalesce(dispatch_synced,false)=false and erss_request_id is null order by incident_id limit 50",nativeQuery=true)
    List<Incident> pendingDispatch();
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query("update Incident i set i.dispatchSynced=true where i.incidentId=:id and i.locationId=:location")
    int synced(int id,int location);

    List<Incident> findByStatus(IncidentStatus status);
    List<Incident> findByVictimId(int victimId);
    Optional<Incident> findByErssHandoffRequestId(UUID requestId);

    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @Query("update Incident i set i.locationId=:location, i.dispatchSynced=false, i.placeVerifiedAt=:at, i.placeVerifiedBy=:actor where i.incidentId=:id and i.locationId=0 and i.status=:status and i.erssHandoff.state is null")
    int confirmPending(int id, int location, IncidentStatus status, java.time.Instant at, String actor);

    @Query(value = """
            SELECT * FROM incidents
            WHERE erss_next_attempt_at <= CURRENT_TIMESTAMP
            ORDER BY erss_next_attempt_at, incident_id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Incident> lockNextErssHandoff();
}
