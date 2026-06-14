/*
 * RotaHue — Notifications public API: the transactional outbox (HLD §3.6).
 *
 * Callers enqueue notification INTENT inside their own transaction (propagation MANDATORY),
 * so the state change and the intent commit together — if delivery later fails, the open
 * shift still exists with its pending request (UC9 minimal guarantee). A deterministic
 * dedup_key + ON CONFLICT DO NOTHING makes a duplicate enqueue a database-level no-op (no
 * spam, §2.3). A background worker drains and actually sends (OutboxWorker).
 */
package com.rotahue.notifications;

import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Writes notification intent to the outbox table.
 */
@Service
public class NotificationOutbox {

	// Self-contained mapper for the small payload maps (Boot 4 doesn't register an ObjectMapper bean).
	private static final ObjectMapper JSON = new ObjectMapper();

	private final JdbcClient jdbc;

	public NotificationOutbox(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Enqueues one notification, in the caller's transaction.
	 *
	 * @param recipientId    who to notify
	 * @param type           a stable type, e.g. {@code "COVERAGE_REQUEST"}
	 * @param channel        {@code "EMAIL"} or {@code "IN_APP"}
	 * @param relatedShiftId the shift this concerns, or {@code null}
	 * @param dedupKey       deterministic key (e.g. {@code coverage:{shift}:{recipient}}) — duplicates are ignored
	 * @param payload        context for the message (date, time, store, how to volunteer)
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void enqueue(UUID recipientId, String type, String channel, UUID relatedShiftId, String dedupKey,
			Map<String, Object> payload) {
		jdbc.sql("""
				INSERT INTO notification (id, recipient_id, type, channel, related_shift_id, dedup_key,
				                          payload, status, attempts, created_at)
				VALUES (:id, :recipientId, :type, :channel, :relatedShiftId, :dedupKey,
				        CAST(:payload AS jsonb), 'PENDING', 0, now())
				ON CONFLICT (dedup_key) DO NOTHING
				""")
				.param("id", UUID.randomUUID())
				.param("recipientId", recipientId)
				.param("type", type)
				.param("channel", channel)
				.param("relatedShiftId", relatedShiftId)
				.param("dedupKey", dedupKey)
				.param("payload", toJson(payload))
				.update();
	}

	private static String toJson(Map<String, Object> payload) {
		try {
			return JSON.writeValueAsString(payload == null ? Map.of() : payload);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Failed to serialise notification payload", e);
		}
	}
}
