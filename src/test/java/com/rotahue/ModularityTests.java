/*
 * RotaHue — module-boundary verification.
 *
 * Turns the bounded-context boundaries from HLD §1.5 from a convention into a
 * build-enforced rule: this test fails if one module reaches into another module's
 * internals (e.g. holiday importing scheduling.infrastructure). It is pure static
 * analysis — no Spring context and no Docker required — so it runs everywhere.
 */
package com.rotahue;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Verifies the application's modular structure.
 *
 * <p>Each direct sub-package of {@code com.rotahue} (identity, org, availability,
 * holiday, scheduling, sickcoverage, notifications, audit, shared) is a Spring
 * Modulith module. The check is effectively vacuous today and gains teeth as the
 * modules fill in through Steps 3–12.
 */
class ModularityTests {

	/** Fails the build on any illegal cross-module dependency (HLD §3.1). */
	@Test
	void verifiesModularStructure() {
		ApplicationModules.of(RotahueApplication.class).verify();
	}

}
