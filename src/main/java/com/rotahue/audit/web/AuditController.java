/*
 * RotaHue — Activity log (/audit, HLD §3.2.8 + the Auditability NFR, Part 6).
 *
 * The manager-facing read window onto the append-only audit_log: who did what, when. There is
 * no audit screen in the UI prototype (auditing is a cross-cutting build-note there), so this
 * is a deliberately minimal, read-only feed — the visible proof that "key actions are logged
 * for disputes". Actor names come pre-resolved on the read view (joined to app_user in the
 * query), so the audit module has no compile-time dependency on identity (§1.5). Manager +
 * assistant manager only.
 */
package com.rotahue.audit.web;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import com.rotahue.audit.application.AuditTrail;

/**
 * Serves the manager activity feed.
 */
@Controller
@PreAuthorize("hasAnyRole('MANAGER', 'ASSISTANT_MANAGER')")
public class AuditController {

	/** A sensible page size for an activity feed; the full history of one entity is unbounded. */
	private static final int RECENT_LIMIT = 100;

	private final AuditTrail trail;

	public AuditController(AuditTrail trail) {
		this.trail = trail;
	}

	@GetMapping("/audit")
	public String activity(Model model) {
		model.addAttribute("entries", trail.recent(RECENT_LIMIT));
		return "audit/log";
	}
}
