package com.Location_Service.Controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/locations")
public class PlaceDirectoryController {
    private final NamedParameterJdbcTemplate jdbc;
    private final boolean enabled;
    public PlaceDirectoryController(NamedParameterJdbcTemplate jdbc,
            @Value("${ercp.spatial.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.enabled = enabled;
    }

    public record Place(int id, String address, double latitude, double longitude) {}
    public record DistanceRequest(double latitude, double longitude, List<Integer> ids) {}
    public record Distance(int locationId, double metres) {}

    @GetMapping("/places")
    public List<Place> search(@RequestParam String q) {
        if (q.isBlank() || q.strip().length() < 3 || q.length() > 255)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter 3 to 255 characters");
        if (!enabled) return List.of();
        return jdbc.query("""
            SELECT id, display_address, ST_Y(point::geometry), ST_X(point::geometry)
            FROM verified_places
            WHERE (search_vector <=> address_features(:q)) < 0.70
            ORDER BY search_vector <=> address_features(:q), display_address LIMIT 5
            """, Map.of("q", q.strip()), (rs, n) -> new Place(rs.getInt(1), rs.getString(2), rs.getDouble(3), rs.getDouble(4)));
    }

    @GetMapping("/places/{id}")
    public Place getPlace(@PathVariable int id) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return jdbc.query("SELECT id,display_address,ST_Y(point::geometry),ST_X(point::geometry) FROM verified_places WHERE id=:id",
                Map.of("id",id), (rs,n) -> new Place(rs.getInt(1),rs.getString(2),rs.getDouble(3),rs.getDouble(4)))
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping("/distances")
    public List<Distance> distances(@RequestBody DistanceRequest input) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if (input.ids() == null || input.ids().isEmpty()) return List.of();
        if (!Double.isFinite(input.latitude()) || !Double.isFinite(input.longitude()) ||
                Math.abs(input.latitude()) > 90 || Math.abs(input.longitude()) > 180)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return jdbc.query("""
            SELECT location_id, ST_Distance(
              ST_SetSRID(ST_MakePoint(longitude,latitude),4326)::geography,
              ST_SetSRID(ST_MakePoint(:lon,:lat),4326)::geography)
            FROM locations WHERE location_id IN (:ids) AND latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180
            """, Map.of("lat",input.latitude(),"lon",input.longitude(),"ids",input.ids()),
            (rs,n) -> new Distance(rs.getInt(1),rs.getDouble(2)));
    }
}
