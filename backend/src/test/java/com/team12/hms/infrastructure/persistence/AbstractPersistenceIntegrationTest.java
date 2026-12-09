package com.team12.hms.infrastructure.persistence;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Shared base class for PostgreSQL Testcontainers persistence integration tests.
 * All subclasses share the same Spring TestContext and single PostgreSQL container
 * configured in application-test.yml (jdbc:tc:postgresql:17-alpine:///hms_test_db).
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class AbstractPersistenceIntegrationTest {
}
