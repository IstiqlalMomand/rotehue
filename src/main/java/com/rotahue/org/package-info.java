/**
 * <b>Store &amp; Staffing</b> — stores, employee contract hours, daily staffing targets,
 * and the per-store scheduler/holiday config (HLD §3.2.2; UC5).
 *
 * <p>Owns the key rule that "weekday pattern + date overrides resolve to one effective
 * headcount per date", and produces the configuration the scheduler consumes.
 *
 * <p><b>Public API</b> (this package) — what other modules may use:
 * <ul>
 *   <li>{@link com.rotahue.org.Stores} → {@link com.rotahue.org.StoreView} (name, timezone)</li>
 *   <li>{@link com.rotahue.org.SchedulerSettings} → {@link com.rotahue.org.SchedulerConfigView}</li>
 *   <li>{@link com.rotahue.org.StaffingTargets} — headcount resolution + {@link com.rotahue.org.DateOverrideView}</li>
 *   <li>{@link com.rotahue.org.StoreClosures} — store-wide closed days + {@link com.rotahue.org.ClosureView} (Feature 2)</li>
 *   <li>{@link com.rotahue.org.EmployeeContracts} — read/write monthly contract hours by user id</li>
 *   <li>{@link com.rotahue.org.Personnel} → {@link com.rotahue.org.PeopleRow} — personnel administration:
 *       composes identity (accounts) + Org (contract hours) + audit in one transaction (rotahue-roles-final §B)</li>
 * </ul>
 *
 * <p><b>Internals</b> (not visible to other modules): {@code domain} (the Store,
 * EmployeeProfile, SchedulerConfig, StaffingTarget entities + repositories) and
 * {@code web} (the staffing settings screen, UC5 / Screen 4).
 */
package com.rotahue.org;
