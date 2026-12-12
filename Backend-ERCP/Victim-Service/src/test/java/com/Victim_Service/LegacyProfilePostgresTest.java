package com.Victim_Service;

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
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="CONSOLIDATION_TEST_POSTGRES", matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "eureka.client.enabled=false", "ercp.directory.enabled=true",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/ercp_fivetest_victim",
        "spring.datasource.username=ercp_dev",
        "ercp.directory.pool.jdbc-url=jdbc:postgresql://127.0.0.1:55432/ercp_fivetest_user",
        "ercp.directory.pool.username=ercp_dev", "ercp.directory.pool.password=${spring.datasource.password}"
})
class LegacyProfilePostgresTest {
    @LocalServerPort int port;
    @Autowired @Qualifier("directoryPool") DataSource directory;
    @Autowired JdbcTemplate victimDb;
    @Autowired ObjectMapper json;

    @Test void originalFormCreatesAProfileInTheExistingDirectory() throws Exception {
        assertEquals("ercp_fivetest_victim", victimDb.queryForObject("select current_database()", String.class));
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/user/create"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("name=Regression&contactInfo=synthetic&role=RESPONDER")).build();
        var response = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        var profile = json.readTree(response.body());
        int id = profile.get("userId").asInt();
        var db = new JdbcTemplate(directory);
        try {
            assertEquals("RESPONDER", profile.get("role").asString());
            assertEquals("synthetic", db.queryForObject("select contact_info from users where user_id=?", String.class, id));
        } finally {
            db.update("delete from users where user_id=?", id);
        }
    }
}
