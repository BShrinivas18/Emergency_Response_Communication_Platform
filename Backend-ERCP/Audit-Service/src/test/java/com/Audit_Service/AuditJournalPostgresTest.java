package com.Audit_Service;

import com.Audit_Service.audit.AuditJournal;
import com.Audit_Service.audit.AuditStage;
import org.ercp.audit.AuditPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;
import java.time.Instant;
import java.util.*;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="AUDIT_TEST_POSTGRES", matches="true")
class AuditJournalPostgresTest {
    @Test void retriesSourceIdsAndEqualTimesProduceStableHistory() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:postgresql://127.0.0.1:55432/ercp_proximitytest_log",
                "ercp_dev", System.getenv("SPRING_DATASOURCE_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                var schema = "audit_test_" + UUID.randomUUID().toString().replace("-", "");
                try (var statement = connection.createStatement()) {
                    statement.execute("CREATE SCHEMA " + schema);
                    statement.execute("SET LOCAL search_path TO " + schema);
                }
                ScriptUtils.executeSqlScript(connection, new ClassPathResource("schema.sql"));
                var journal = new AuditJournal(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
                Instant at = Instant.parse("2026-01-10T06:00:00Z");
                var dispatch = IntStream.rangeClosed(1, 42).mapToObj(n -> new AuditPoint("DISPATCH", n, 7,
                        at, "OFFERED", "WAITING", "dispatcher", "DISPATCHER", "Training drill", n, (long)n, UUID.randomUUID())).toList();
                journal.append(dispatch);
                journal.append(dispatch);
                journal.append(List.of(new AuditPoint("INTAKE", 1, 8, at, "REPORT_FILED", null,
                        "SYSTEM", "INTAKE", "Receipt", null, null, null)));
                var page = journal.browse(7, AuditStage.ASSIGNMENT, null);
                assertEquals(40, page.events().size());
                assertEquals(42L, page.stages().stream().mapToLong(AuditJournal.StageTotal::count).sum());
                var rest = journal.browse(7, AuditStage.ASSIGNMENT, page.nextCursor());
                assertNull(rest.nextCursor());
                assertEquals(2, rest.events().size());
                assertTrue(rest.events().getFirst().id() < page.events().getLast().id());
                assertEquals(1, journal.browse(null, AuditStage.INTAKE, null).events().size());
            } finally {
                connection.rollback();
            }
        }
    }
}
