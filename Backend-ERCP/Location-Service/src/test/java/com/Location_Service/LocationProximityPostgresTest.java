package com.Location_Service;

import com.Location_Service.Model.Location;
import com.Location_Service.Repository.LocationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "PROXIMITY_TEST_POSTGRES", matches = "true")
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/ercp_proximitytest_location",
        "spring.datasource.username=ercp_dev"
})
@AutoConfigureMockMvc
@Transactional
class LocationProximityPostgresTest {
    @Autowired MockMvc mvc;
    @Autowired LocationRepository locations;

    @Test void staffCanCreateAResponderPointWithoutSupplyingAnId() throws Exception {
        mvc.perform(post("/locations").contentType("application/json")
                        .content("{\"latitude\":12.5,\"longitude\":77.5,\"address\":\"Test station\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.locationId").isNumber())
                .andExpect(jsonPath("$.latitude").value(12.5));
    }

    @Test void replayedPointDeliveryUsesOneLocation() throws Exception {
        String body = "{\"latitude\":-19.281,\"longitude\":119.153,\"address\":\"Demo point\"}";
        var first = mvc.perform(post("/locations/internal/point").contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var second = mvc.perform(post("/locations/internal/point").contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(first, second);
    }

    @Test void exactLookupHandlesLegacyDuplicatesAndBatchReturnsOnlyRequestedCoordinates() throws Exception {
        Location first = locations.save(new Location(0, -32.43, 120.15, "First station"));
        Location duplicate = locations.save(new Location(0, -32.43, 120.15, "Second station"));
        mvc.perform(get("/locations/coordinates").param("latitude", "-32.43").param("longitude", "120.15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.locationId").value(first.getLocationId()));
        mvc.perform(post("/locations/lookup").contentType("application/json")
                        .content("[%d,2147483647]".formatted(duplicate.getLocationId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].locationId").value(duplicate.getLocationId()))
                .andExpect(jsonPath("$[0].latitude").value(-32.43))
                .andExpect(jsonPath("$[0].longitude").value(120.15))
                .andExpect(jsonPath("$[0].address").doesNotExist());
    }
}
