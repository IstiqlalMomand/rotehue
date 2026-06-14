/**
 * <b>Identity &amp; Access (IAM)</b> — authentication, the three-role model
 * ({@code MANAGER} / {@code ASSISTANT_MANAGER} / {@code EMPLOYEE}) plus a per-user schedulable
 * opt-in, and the RBAC + ownership guard every other module relies on (HLD §3.2.1, §3.9;
 * rotahue-roles-final).
 *
 * <p><b>Public API</b> (this package) — what other modules may use:
 * <ul>
 *   <li>{@link com.rotahue.identity.Role} — the role vocabulary</li>
 *   <li>{@link com.rotahue.identity.CurrentUser} — the acting user's id / store id / role / isOperational / isSchedulable</li>
 *   <li>{@link com.rotahue.identity.AccessPolicy} — the resource-ownership guard (§3.9)</li>
 *   <li>{@link com.rotahue.identity.ApprovalAuthority} — the time-off approval chain (Part C)</li>
 *   <li>{@link com.rotahue.identity.Employees} / {@link com.rotahue.identity.EmployeeSummary} — the schedulable roster</li>
 *   <li>{@link com.rotahue.identity.UserDirectory} — resolve user ids to names (any role)</li>
 *   <li>{@link com.rotahue.identity.UserAdmin} → {@link com.rotahue.identity.StaffView} — account provisioning/lifecycle (manager-only via callers)</li>
 *   <li>{@link com.rotahue.identity.AccountStatus} — the credential lifecycle (INVITED / ACTIVE)</li>
 *   <li>{@link com.rotahue.identity.AuthTokens} — issue/verify single-use invite &amp; reset tokens (Account Parts 1, 3, 6)</li>
 *   <li>{@link com.rotahue.identity.Credentials} — set a password from a token (invite/reset)</li>
 *   <li>{@link com.rotahue.identity.ChangePassword} — change your own password while signed in (Part 2)</li>
 *   <li>{@link com.rotahue.identity.PasswordPolicy} — validate a candidate password (decision #4)</li>
 *   <li>{@link com.rotahue.identity.SessionManager} — sign a user out of some/all sessions (Part 5)</li>
 * </ul>
 *
 * <p>This module depends on <b>Audit</b> ({@code AuditService}) to record its own security events
 * (e.g. {@code PASSWORD_SET}); Audit resolves actor names by SQL join, so there is no cycle.
 *
 * <p><b>Internals</b> (not visible to other modules):
 * <ul>
 *   <li>{@code domain} — the {@code User} entity (maps {@code app_user}), the {@code AuthToken} entity, and their repositories</li>
 *   <li>{@code infrastructure} — Spring Security wiring (principal, UserDetailsService, filter chain) and the account mailer (invitation / reset emails)</li>
 *   <li>{@code web} — the login page, the post-login home landing, and the public set-password page</li>
 * </ul>
 */
package com.rotahue.identity;
