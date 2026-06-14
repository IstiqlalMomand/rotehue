/*
 * RotaHue — Testcontainers wiring for integration tests and local development.
 *
 * Supplies a real PostgreSQL instance so tests exercise the same database engine as
 * production. @ServiceConnection lets Spring Boot derive the datasource URL, username
 * and password from the container automatically — no manual property plumbing.
 * Imported by RotahueApplicationTests and by TestRotahueApplication.
 */
package com.rotahue;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Declares the PostgreSQL test container as a Spring bean.
 *
 * <p>The {@code postgres:16} image ships the {@code btree_gist} contrib module that
 * the holiday/sick overlap exclusion constraints depend on (HLD §2.4.2); the Step 2
 * migrations enable it with {@code CREATE EXTENSION btree_gist}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	/**
	 * @return a managed PostgreSQL container whose lifecycle and connection details
	 *         Spring Boot binds into the application context via {@link ServiceConnection}
	 */
	@Bean
	@ServiceConnection
	PostgreSQLContainer<?> postgresContainer() {
		return new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
	}

}
