package com.Responder_Service.FeignClient;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.openfeign.FeignClient;

@ConditionalOnProperty(name = "ercp.location.enabled", havingValue = "false", matchIfMissing = true)
@FeignClient(name = "LOCATION-SERVICE", url = "${ercp.services.location-url:}", path = "/locations")
public interface RemoteLocations extends LocationServiceClient {
}
