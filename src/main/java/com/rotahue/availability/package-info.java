/**
 * <b>Availability</b> — the monthly unavailability draft → approval lifecycle producing 🟥
 * <em>Red</em> hard blocks (HLD §3.2.3; UC1–UC2).
 *
 * <p>Enforces the "neutral state" rule (§2.1): only explicitly selected days are stored, so
 * a day a worker leaves blank is never treated as "available". The submission window is
 * open only for upcoming months (UC1 ext 4a); approval (full or partial, UC2 ext 4a) turns
 * the kept days into blocks, audited in the same transaction.
 *
 * <p>Layers: {@code domain} (the AvailabilitySubmission aggregate + its days),
 * {@code application} (AvailabilityService), {@code web} (the employee editor at
 * {@code /me/availability} and the manager queue at {@code /approvals}).
 */
package com.rotahue.availability;
