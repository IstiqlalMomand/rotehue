/*
 * RotaHue — application smoke test.
 *
 * Verifies the whole Phase 0 foundation wires together: the Spring context boots,
 * the Testcontainers PostgreSQL connection is injected, and Flyway migrations apply
 * against a real database. This is the integration baseline every later module test
 * builds on.
 */
package com.rotahue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Boots the full application context against a Testcontainers PostgreSQL instance.
 *
 * <p>Requires a running Docker daemon (see {@link TestcontainersConfiguration}).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RotahueApplicationTests {

	/** Fails if any bean, migration, or schema-validation step is misconfigured. */
	@Test
	void contextLoads() {
	}

}
