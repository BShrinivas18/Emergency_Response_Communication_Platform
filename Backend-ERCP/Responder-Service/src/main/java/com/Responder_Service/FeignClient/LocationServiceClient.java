package com.Responder_Service.FeignClient;

import com.Responder_Service.DTO.LocationDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;
import java.util.Set;

@FeignClient(name = "LOCATION-SERVICE",path = "/locations")
public interface LocationServiceClient {

    @GetMapping("/{id}")
    LocationDTO getLocationById(@PathVariable int id);

    @PostMapping("/lookup")
    List<LocationDTO> findByIds(@RequestBody Set<Integer> ids);
}
