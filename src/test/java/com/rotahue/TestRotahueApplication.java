/*
 * RotaHue — local development launcher.
 *
 * Runs the real application but with the Testcontainers PostgreSQL bean attached, so
 * a developer can start RotaHue with zero local database setup: no install, no manual
 * schema bootstrap — Flyway migrates the throwaway container on boot. It also activates
 * the 'dev' profile, which loads the demo "Maple St." seed (see db/seed). Convenience
 * only; production always starts from RotahueApplication.
 */
package com.rotahue;

import org.springframework.boot.SpringApplication;

/**
 * Development entry point: {@link RotahueApplication} plus a throwaway PostgreSQL and
 * the demo seed.
 *
 * <p>Run this class (instead of {@link RotahueApplication}) from your IDE, or use
 * {@code ./mvnw spring-boot:test-run}, to get a fully working, pre-seeded app backed by
 * an ephemeral, auto-migrated database. Requires a running Docker daemon.
 */
public class TestRotahueApplication {

	/**
	 * Boots the app with {@link TestcontainersConfiguration} layered on top and the
	 * {@code dev} profile active (unless the caller already chose a profile).
	 *
	 * @param args standard JVM command-line arguments forwarded to Spring Boot
	 */
	public static void main(String[] args) {
		// Default to the 'dev' profile so the demo seed loads, but never override an
		// explicit choice from the command line or environment.
		if (System.getProperty("spring.profiles.active") == null
				&& System.getenv("SPRING_PROFILES_ACTIVE") == null) {
			System.setProperty("spring.profiles.active", "dev");
		}
		SpringApplication.from(RotahueApplication::main)
				.with(TestcontainersConfiguration.class)
				.run(args);
	}

}
