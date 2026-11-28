package com.Responder_Service.Repository;

import com.Responder_Service.Enums.ResponderStatus;
import com.Responder_Service.Enums.ResponderType;
import com.Responder_Service.Model.Responder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface ResponderRepository extends JpaRepository<Responder,Integer> {
    public List<Responder> findByStatus(ResponderStatus status);
    public List<Responder> findByType(ResponderType type);
    public List<Responder> findByIncidentId(Integer incidentId);
    @Query("select r from Responder r where coalesce(r.loginName,r.name)=:name and coalesce(r.archived,false)=false")
    Responder findByName(String name);
    @Query("select count(r) from Responder r where coalesce(r.loginName,r.name)=:name")
    long countLogins(String name);

    interface AssignmentCandidate {
        int getResponderId();
        Integer getLocationId();
        ResponderType getType();
    }

    List<AssignmentCandidate> findByStatusAndIncidentIdIsNullAndTypeIn(ResponderStatus status, Set<ResponderType> types);
    boolean existsByIncidentId(Integer incidentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Responder r where r.responderId = :id")
    Optional<Responder> findForUpdate(int id);

    @Modifying
    @Query("""
            update Responder r
            set r.status = :assigned, r.incidentId = :incidentId, r.lastUpdate = :assignedAt
            where r.responderId = :id and r.status = :available and r.incidentId is null
              and r.type = :type and coalesce(r.locationId, 0) = :locationId
            """)
    int claim(int id, int incidentId, LocalDateTime assignedAt, ResponderStatus assigned, ResponderStatus available,
              ResponderType type, int locationId);
}
