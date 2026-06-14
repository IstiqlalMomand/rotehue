/*
 * RotaHue — a read-side projection of one audit_log entry (HLD §3.2.8).
 *
 * The shape the Activity page renders: who did what to which entity, when, with the
 * before/after detail map already parsed out of jsonb. The actor's name is resolved by the
 * read query's join to {@code app_user} (the same cross-table read pattern the schedule read
 * model uses), so the audit module needs no compile-time dependency on the identity module.
 */
package com.rotahue.audit.application;

import java.util.Map;
import java.util.UUID;

/**
 * One audit entry, ready for display.
 *
 * @param id         the audit row id
 * @param actorId    who acted; {@code null} for a system action (§3.4)
 * @param actorName  the actor's display name; {@code null} for a system action
 * @param action     the stable verb, e.g. {@code "COVERAGE_APPROVED"}
 * @param entityType the affected entity's type name
 * @param entityId   the affected entity's id
 * @param details    the before/after snapshot, parsed from jsonb
 * @param occurredAt the timestamp, pre-formatted for display (yyyy-MM-dd HH:mm)
 */
public record AuditEntryView(
		UUID id,
		UUID actorId,
		String actorName,
		String action,
		String entityType,
		UUID entityId,
		Map<String, Object> details,
		String occurredAt) {
}
