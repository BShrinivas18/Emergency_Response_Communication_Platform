package com.Responder_Service;

import com.Responder_Service.FeignClient.LocationServiceClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.*;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="CONSOLIDATION_TEST_POSTGRES", matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "eureka.client.enabled=false", "ercp.location.enabled=true",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/ercp_fivetest_responder",
        "spring.datasource.username=ercp_dev",
        "ercp.location.pool.jdbc-url=jdbc:postgresql://127.0.0.1:55432/ercp_fivetest_location",
        "ercp.location.pool.username=ercp_dev", "ercp.location.pool.password=${spring.datasource.password}"
})
class EmbeddedLocationPostgresTest {
    @LocalServerPort int port;
    @Autowired LocationServiceClient dispatch;
    @Autowired @Qualifier("locationPool") DataSource geo;
    @Autowired JdbcTemplate responderDb;
    @Autowired ObjectMapper json;

    @Test void httpAndDispatchUseTheSamePersistedCoordinatesInTheLocationDatabase() throws Exception {
        var locations = new JdbcTemplate(geo);
        assertEquals("ercp_fivetest_responder", responderDb.queryForObject("select current_database()", String.class));
        var http = HttpClient.newHttpClient();
        var root = "http://127.0.0.1:" + port + "/locations";
        var request = HttpRequest.newBuilder(URI.create(root)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"latitude\":12.32,\"longitude\":77.29,\"address\":\"Regression point\"}")).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(201, response.statusCode());
        int id = json.readTree(response.body()).get("locationId").asInt();
        try {
            assertEquals("Regression point", locations.queryForObject("select address from locations where location_id=?", String.class, id));
            assertEquals(12.32, dispatch.getLocationById(id).getLatitude());
            assertEquals(id, dispatch.findByIds(Set.of(id)).getFirst().getLocationId());
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(root + "/" + id)).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
        } finally {
            locations.update("delete from locations where location_id=?", id);
        }
    }
}
