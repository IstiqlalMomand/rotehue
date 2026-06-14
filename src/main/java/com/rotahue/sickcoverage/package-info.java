/**
 * <b>Sick &amp; Coverage</b> — sick reporting (🟪), open-shift conversion, eligibility,
 * volunteering, and manager approval of cover (HLD §3.2.6, §3.4, §3.7; UC8–UC11).
 *
 * <p>Owns the coverage workflow but delegates shift mutation to the Scheduling module
 * ({@link com.rotahue.scheduling.OpenShifts}). Coverage requests reach only the eligible 🟨
 * staff via the {@link com.rotahue.notifications.NotificationOutbox} (no spam, UC9); approval
 * fills the shift under a {@code FOR UPDATE} lock with an in-lock eligibility re-check (§3.7).
 *
 * <p>Layers: {@code domain} (SickLeave + CoverageVolunteer), {@code application}
 * ({@code SickCoverageService}), {@code web} (the employee board / report-sick and the
 * coverage approvals tab).
 */
package com.rotahue.sickcoverage;
