/*
 * RotaHue — Audit public API (HLD §2.3, §3.2.8).
 *
 * Writes an append-only audit entry for the key actions the NFR names (approvals/
 * rejections, schedule finalisation, sick creation, coverage decisions). The write uses
 * the caller's transaction (propagation MANDATORY) so "the action happened" and "the
 * action was logged" commit or fail together — the log can never drift from reality.
 *
 * Implemented with JdbcClient + an explicit CAST(... AS jsonb): no JPA entity is needed
 * for the write path, which keeps the jsonb column out of Hibernate's `validate` step.
 * The audit read views are added in Step 12.
 */
package com.rotahue.audit;

import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Records key actions to the append-only {@code audit_log}.
 */
@Service
public class AuditService {

	// A plain, thread-safe mapper for the small string-keyed detail maps we store — kept
	// self-contained rather than depending on a context ObjectMapper bean (Boot 4 does not
	// register one from the web starter alone).
	private static final ObjectMapper JSON = new ObjectMapper();

	private final JdbcClient jdbc;

	public AuditService(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Appends one audit entry, in the caller's transaction.
	 *
	 * @param actorId    who performed the action; {@code null} for a system action (§3.4)
	 * @param action     a stable verb, e.g. {@code "AVAILABILITY_APPROVED"}
	 * @param entityType the affected entity's type name
	 * @param entityId   the affected entity's id
	 * @param details    a before/after snapshot, stored as jsonb
	 * @throws org.springframework.transaction.IllegalTransactionStateException if no transaction is active
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void record(UUID actorId, String action, String entityType, UUID entityId, Map<String, Object> details) {
		jdbc.sql("""
				INSERT INTO audit_log (id, actor_id, action, entity_type, entity_id, details, created_at)
				VALUES (:id, :actorId, :action, :entityType, :entityId, CAST(:details AS jsonb), now())
				""")
				.param("id", UUID.randomUUID())
				.param("actorId", actorId)
				.param("action", action)
				.param("entityType", entityType)
				.param("entityId", entityId)
				.param("details", toJson(details))
				.update();
	}

	private static String toJson(Map<String, Object> details) {
		try {
			return JSON.writeValueAsString(details == null ? Map.of() : details);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Failed to serialise audit details", e);
		}
	}
}
