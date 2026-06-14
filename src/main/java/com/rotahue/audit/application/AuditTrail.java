/*
 * RotaHue — Audit read API (HLD §3.2.8; the "read views" the write-side AuditService promised).
 *
 * The append-only log exists "for disputes" (the Auditability NFR, Part 6). Disputes are
 * answered two ways, and both are backed by the indexes on audit_log (§2.3): a chronological
 * activity feed ({@link #recent}, served by created_at), and the full history of one entity —
 * "show me everything that happened to this request" ({@link #forEntity}, served by
 * idx_audit_entity). Read-only; the write path stays in {@link com.rotahue.audit.AuditService}.
 */
package com.rotahue.audit.application;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Read access to the append-only {@code audit_log}.
 */
@Service
@Transactional(readOnly = true)
public class AuditTrail {

	// Self-contained mapper (Boot 4's web starter registers no ObjectMapper bean), matching
	// the write side in AuditService.
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	private final JdbcClient jdbc;

	public AuditTrail(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * The most recent actions, newest first — the manager's activity feed.
	 *
	 * @param limit the maximum number of entries to return
	 * @return recent audit entries, newest first
	 */
	public List<AuditEntryView> recent(int limit) {
		return jdbc.sql("""
				SELECT a.id, a.actor_id, u.full_name AS actor_name, a.action, a.entity_type, a.entity_id,
				       a.details::text AS details_json, a.created_at
				FROM audit_log a
				LEFT JOIN app_user u ON u.id = a.actor_id
				ORDER BY a.created_at DESC
				LIMIT :limit
				""")
				.param("limit", limit)
				.query((rs, rowNum) -> map(rs))
				.list();
	}

	/**
	 * The full history of one entity, newest first — the dispute-resolution lookup (uses
	 * {@code idx_audit_entity}).
	 *
	 * @param entityType the entity's type name (e.g. {@code "HolidayRequest"})
	 * @param entityId   the entity's id
	 * @return every audit entry for that entity, newest first
	 */
	public List<AuditEntryView> forEntity(String entityType, UUID entityId) {
		return jdbc.sql("""
				SELECT a.id, a.actor_id, u.full_name AS actor_name, a.action, a.entity_type, a.entity_id,
				       a.details::text AS details_json, a.created_at
				FROM audit_log a
				LEFT JOIN app_user u ON u.id = a.actor_id
				WHERE a.entity_type = :type AND a.entity_id = :id
				ORDER BY a.created_at DESC
				""")
				.param("type", entityType)
				.param("id", entityId)
				.query((rs, rowNum) -> map(rs))
				.list();
	}

	private AuditEntryView map(java.sql.ResultSet rs) throws java.sql.SQLException {
		OffsetDateTime when = rs.getObject("created_at", OffsetDateTime.class);
		return new AuditEntryView(
				rs.getObject("id", UUID.class),
				rs.getObject("actor_id", UUID.class),
				rs.getString("actor_name"),
				rs.getString("action"),
				rs.getString("entity_type"),
				rs.getObject("entity_id", UUID.class),
				parseDetails(rs.getString("details_json")),
				when == null ? "" : when.format(DISPLAY));
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> parseDetails(String json) {
		if (json == null || json.isBlank()) {
			return Map.of();
		}
		try {
			return JSON.readValue(json, Map.class);
		} catch (JsonProcessingException e) {
			// Never let a malformed detail blob hide an audit entry from a dispute.
			return Map.of("raw", json);
		}
	}
}
