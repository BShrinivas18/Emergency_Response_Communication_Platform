package com.Victim_Service;

import com.Victim_Service.DTO.VictimDTO;
import com.Victim_Service.Service.VictimService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledIfEnvironmentVariable(named="ERSS_TEST_POSTGRES", matches="true")
@SpringBootTest(properties={
        "eureka.client.enabled=false",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/ercp_ersstest_incident",
        "spring.datasource.username=ercp_dev"
})
@Transactional
class ContactDeliveryPostgresTest {
    @Autowired VictimService victims;
    @Autowired JdbcTemplate db;

    @Test void repeatedContactDeliveryUsesOneProfileAndPreservesStaffEdits() {
        var contact = new VictimDTO();
        contact.setContactInfo("Demo callback");
        int id = victims.attachContact(121212, contact);
        db.update("UPDATE victims SET contact_info='staff correction' WHERE victim_id=?", id);
        assertEquals(id, victims.attachContact(121212, contact));
        assertEquals("staff correction", db.queryForObject("SELECT contact_info FROM victims WHERE source_incident_id=121212", String.class));
    }
}
