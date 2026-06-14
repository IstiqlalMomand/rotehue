/*
 * RotaHue — outbox-draining worker (HLD §1.4.4, §3.6).
 *
 * A @Scheduled poller that drains PENDING notifications and delivers them via the
 * NotificationSender, marking each SENT on success or, on failure, incrementing attempts and
 * retrying — dead-lettering (FAILED) after MAX_ATTEMPTS. This is what makes delivery durable
 * and decoupled from the request: the open shift survives a provider outage (UC9 ext 3a).
 * Each notification is marked independently, so one failure doesn't block the rest.
 */
package com.rotahue.notifications.infrastructure;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.rotahue.notifications.domain.NotificationMessage;
import com.rotahue.notifications.domain.NotificationSender;

/**
 * Polls the outbox and delivers pending notifications.
 */
@Component
public class OutboxWorker {

	private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);
	private static final int MAX_ATTEMPTS = 5;
	private static final int BATCH = 50;

	private final JdbcClient jdbc;
	private final NotificationSender sender;

	public OutboxWorker(JdbcClient jdbc, NotificationSender sender) {
		this.jdbc = jdbc;
		this.sender = sender;
	}

	/**
	 * Sends every pending notification once. Driven on a timer in production; tests call it
	 * directly. The poll interval is {@code rotahue.notifications.poll-ms} (default 15s).
	 *
	 * @return the number of notifications successfully sent this pass
	 */
	@Scheduled(fixedDelayString = "${rotahue.notifications.poll-ms:15000}")
	public int drainPending() {
		List<NotificationMessage> pending = jdbc.sql("""
				SELECT id, recipient_id, type, channel, payload::text AS payload_json
				FROM notification
				WHERE status = 'PENDING'
				ORDER BY created_at
				LIMIT %d
				""".formatted(BATCH))
				.query((rs, rowNum) -> new NotificationMessage(
						rs.getObject("id", UUID.class),
						rs.getObject("recipient_id", UUID.class),
						rs.getString("type"),
						rs.getString("channel"),
						rs.getString("payload_json")))
				.list();

		int sent = 0;
		for (NotificationMessage message : pending) {
			try {
				sender.send(message);
				jdbc.sql("UPDATE notification SET status = 'SENT', sent_at = now() WHERE id = :id")
						.param("id", message.id()).update();
				sent++;
			} catch (RuntimeException e) {
				// Retry; dead-letter (FAILED) once attempts reach the cap. RETURNING tells us which
				// outcome occurred, so a genuine dead-letter is logged at ERROR for monitoring
				// (§1.7 Phase 5) while a transient failure stays at WARN.
				String newStatus = jdbc.sql("""
						UPDATE notification
						SET attempts = attempts + 1,
						    status = CASE WHEN attempts + 1 >= :max THEN 'FAILED' ELSE 'PENDING' END
						WHERE id = :id
						RETURNING status
						""")
						.param("max", MAX_ATTEMPTS).param("id", message.id())
						.query(String.class).single();
				if ("FAILED".equals(newStatus)) {
					log.error("Notification {} dead-lettered after {} failed attempts", message.id(), MAX_ATTEMPTS, e);
				} else {
					log.warn("Notification {} delivery failed; will retry", message.id(), e);
				}
			}
		}
		return sent;
	}
}
