package com.Responder_Service.Config;

import com.Location_Service.Controller.PlaceDirectoryController;
import com.Location_Service.Service.LocationService;
import com.Responder_Service.DTO.LocationDTO;
import com.Responder_Service.FeignClient.LocationServiceClient;
import java.util.List;
import java.util.Set;

/** Dispatch uses the same location operations as the HTTP endpoints, in process. */
final class DispatchLocations implements LocationServiceClient {
    private final LocationService locations;
    private final PlaceDirectoryController directory;

    DispatchLocations(LocationService locations, PlaceDirectoryController directory) {
        this.locations = locations;
        this.directory = directory;
    }

    @Override
    public List<Distance> distances(DistanceRequest request) {
        var query = new PlaceDirectoryController.DistanceRequest(request.latitude(), request.longitude(), List.copyOf(request.ids()));
        return directory.distances(query).stream().map(d -> new Distance(d.locationId(), d.metres())).toList();
    }

    @Override
    public LocationDTO savePoint(LocationDTO point) {
        var input = new com.Location_Service.DTO.LocationDTO(null, point.getLatitude(), point.getLongitude(), point.getAddress());
        return toDispatch(locations.createLocation(input));
    }

    @Override
    public LocationDTO getLocationById(int id) {
        return toDispatch(locations.getLocationById(id));
    }

    @Override
    public List<LocationDTO> findByIds(Set<Integer> ids) {
        return locations.findByIds(ids).stream()
                .map(p -> new LocationDTO(p.locationId(), p.latitude(), p.longitude(), null)).toList();
    }

    private LocationDTO toDispatch(com.Location_Service.DTO.LocationDTO point) {
        return new LocationDTO(point.getLocationId(), point.getLatitude(), point.getLongitude(), point.getAddress());
    }
}
