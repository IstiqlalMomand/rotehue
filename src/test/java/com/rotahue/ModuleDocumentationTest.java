/*
 * RotaHue — module documentation generator (HLD §1.5, §3.1; maintainability NFR, §1.7 Phase 5).
 *
 * Spring Modulith's Documenter turns the live module model into C4/PlantUML component diagrams
 * and a per-module "canvas" (its public API, events, dependencies), written under
 * target/spring-modulith-docs. Running it as a test means the architecture diagram can never
 * drift from the code — it is regenerated from the actual modules on every build. Pure static
 * analysis (no Spring context, no Docker), like ModularityTests.
 */
package com.rotahue;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * Generates living architecture documentation for the modular monolith.
 */
class ModuleDocumentationTest {

	/** Writes component diagrams + module canvases to {@code target/spring-modulith-docs}. */
	@Test
	void writesModuleDocumentation() {
		ApplicationModules modules = ApplicationModules.of(RotahueApplication.class);
		new Documenter(modules).writeDocumentation();
	}
}
