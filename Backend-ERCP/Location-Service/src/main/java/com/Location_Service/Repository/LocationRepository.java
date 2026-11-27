package com.Location_Service.Repository;

import com.Location_Service.Model.Location;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface LocationRepository extends JpaRepository<Location, Integer> {
    record ProximityPoint(int locationId, double latitude, double longitude) {}

    List<Location> findByAddress(String address);
    Optional<Location> findFirstByLatitudeAndLongitudeOrderByLocationIdAsc(Double latitude, Double longitude);
    List<ProximityPoint> findByLocationIdIn(Set<Integer> ids);
}
