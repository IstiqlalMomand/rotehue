/*
 * RotaHue — one week-column in the Build & Publish "publish state" band.
 *
 * Lets the grid show, at a glance, which weeks of the month are PUBLISHED (live to staff) and which
 * are still DRAFT (hidden) — the partial-publish state the per-shift status alone couldn't surface
 * on the screen. Derived per render from the published shifts in each week (scoped publishing keeps
 * the two in lock-step: a range can only be published if it has draft shifts, so a published week
 * always has published shifts).
 */
package com.rotahue.scheduling.web;

import java.time.LocalDate;

/**
 * @param weekStart Monday of the week
 * @param weekEnd   Sunday of the week
 * @param index     1-based position of the week within the shown month (for the "Wk N" label)
 * @param published whether the week's in-month days have any PUBLISHED (live) shift
 * @param current   whether this is the week currently open in the grid editor
 */
public record WeekBand(LocalDate weekStart, LocalDate weekEnd, int index, boolean published, boolean current) {
}
