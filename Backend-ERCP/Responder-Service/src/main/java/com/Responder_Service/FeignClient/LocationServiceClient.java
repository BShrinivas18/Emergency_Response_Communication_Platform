package com.Responder_Service.FeignClient;

import com.Responder_Service.DTO.LocationDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;
import java.util.Set;

@FeignClient(name = "LOCATION-SERVICE", url = "${ercp.services.location-url:}",path = "/locations")
public interface LocationServiceClient {

    record DistanceRequest(double latitude, double longitude, Set<Integer> ids) {}
    record Distance(int locationId, double metres) {}

    @PostMapping("/distances")
    List<Distance> distances(@RequestBody DistanceRequest input);

    @PostMapping
    LocationDTO savePoint(@RequestBody LocationDTO point);

    @GetMapping("/{id}")
    LocationDTO getLocationById(@PathVariable int id);

    @PostMapping("/lookup")
    List<LocationDTO> findByIds(@RequestBody Set<Integer> ids);
}
