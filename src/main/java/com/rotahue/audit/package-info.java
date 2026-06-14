/**
 * <b>Audit</b> — the append-only {@code audit_log} (HLD §2.3, §3.2.8; NFR "Auditability").
 *
 * <p><b>Public API</b>: {@link com.rotahue.audit.AuditService} — modules call
 * {@code record(...)} from within their command transactions so each key action is logged
 * atomically with the action itself.
 *
 * <p>The read side ({@link com.rotahue.audit.application.AuditTrail}) backs the manager
 * Activity feed ({@code web.AuditController}, {@code /audit}) and the per-entity dispute
 * lookup. It resolves actor names with a read-only SQL join to {@code app_user} (the same
 * cross-table read pattern the schedule read model uses), so this module keeps no compile-time
 * dependency on identity — which in turn lets identity depend on Audit to log its own security
 * events (Account spec Part 6). Coverage of the audited event classes — approval, finalisation,
 * sick creation, coverage decision — is verified by {@code AuditCoverageTest}.
 */
package com.rotahue.audit;
