/*
 * RotaHue — application entry point.
 *
 * Boots the modular-monolith backend (Docs/HLD.md §1.2). A single Spring Boot
 * process hosts every bounded-context module from §1.5; the same image also runs
 * the background worker (§1.3, §1.7), which is why scheduling and async execution
 * are enabled here at the composition root.
 */
package com.rotahue;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Spring Boot composition root for RotaHue.
 *
 * <p>{@code @EnableScheduling} powers the transactional-outbox drain worker
 * (HLD §1.4.4 / §3.6) and {@code @EnableAsync} powers the non-blocking notification
 * send (§3.4). Both are switched on now as part of the Phase&nbsp;0 skeleton; the
 * {@code @Scheduled}/{@code @Async} methods they drive arrive with the Notifications
 * module (Step&nbsp;11) and are harmless no-ops until then.
 */
@SpringBootApplication
@EnableScheduling
@EnableAsync
public class RotahueApplication {

	/**
	 * Launches the application.
	 *
	 * @param args standard JVM command-line arguments forwarded to Spring Boot
	 */
	public static void main(String[] args) {
		SpringApplication.run(RotahueApplication.class, args);
	}

}
