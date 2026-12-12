package com.Location_Service.Service;

import com.Location_Service.DTO.LocationDTO;
import com.Location_Service.Model.Location;
import com.Location_Service.Repository.LocationRepository;
import com.Location_Service.Repository.LocationRepository.ProximityPoint;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class LocationService {

    private final LocationRepository locationRepository;
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;

    public LocationService(LocationRepository locationRepository, JdbcTemplate db,
                           PlatformTransactionManager manager) {
        this.locationRepository = locationRepository;
        this.db = db;
        this.transactions = new TransactionTemplate(manager);
    }

    public LocationDTO resolvePoint(LocationDTO point) {
        return transactions.execute(status -> resolveLocked(point));
    }

    private LocationDTO resolveLocked(LocationDTO point) {
        double lat = point.getLatitude() == 0 ? 0 : point.getLatitude();
        double lon = point.getLongitude() == 0 ? 0 : point.getLongitude();
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, lat + "," + lon);
        return findByLatitudeAndLongitude(lat, lon).orElseGet(() -> createLocation(point));
    }

    public LocationDTO createLocation(LocationDTO locationDTO) {
        Location location = convertToEntity(locationDTO);
        Location savedLocation = locationRepository.save(location);

        return convertToDTO(savedLocation);
    }

    public List<LocationDTO> getAllLocations() {
        return locationRepository.findAll().stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    public List<ProximityPoint> findByIds(Set<Integer> ids) {
        return locationRepository.findByLocationIdIn(ids);
    }

    public LocationDTO getLocationById(Integer id) {
        return convertToDTO(locationRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Location not found with id " + id)));
    }

    public List<LocationDTO> findByAddress(String address) {
        return locationRepository.findByAddress(address).stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    public LocationDTO updateLocation(Integer id, LocationDTO locationDTO) {
        Location existingLocation = locationRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Location Not Found"));

        existingLocation.setLatitude(locationDTO.getLatitude());
        existingLocation.setLongitude(locationDTO.getLongitude());
        existingLocation.setAddress(locationDTO.getAddress());

        Location updatedLocation = locationRepository.save(existingLocation);
        return convertToDTO(updatedLocation);
    }

    public void deleteLocation(Integer id) {
        if (!locationRepository.existsById(id)) {
            throw new RuntimeException("Location Not Found");
        }
        locationRepository.deleteById(id);
    }
    public Optional<LocationDTO> findByLatitudeAndLongitude(Double latitude, Double longitude) {
        return locationRepository.findFirstByLatitudeAndLongitudeOrderByLocationIdAsc(latitude, longitude)
                .map(this::convertToDTO);
    }


    private LocationDTO convertToDTO(Location location) {
        LocationDTO dto = new LocationDTO();
        dto.setLocationId(location.getLocationId());
        dto.setLatitude(location.getLatitude());
        dto.setLongitude(location.getLongitude());
        dto.setAddress(location.getAddress());
        return dto;
    }

    private Location convertToEntity(LocationDTO dto) {

        Location location = new Location();
        location.setLatitude(dto.getLatitude());
        location.setLongitude(dto.getLongitude());
        location.setAddress(dto.getAddress());
        return location;
    }

}

