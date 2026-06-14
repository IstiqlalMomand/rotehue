/*
 * RotaHue — a store closure as the settings screen renders it (Feature 2).
 *
 * One specific-date closure: its id (for removal), the date, and an optional label such as
 * "Feiertag". Recurring weekday closures are surfaced separately as a set of weekday indexes.
 */
package com.rotahue.org;

import java.time.LocalDate;
import java.util.UUID;

/**
 * @param id    the closure id (for delete)
 * @param date  the closed date
 * @param label an optional human label (e.g. "Feiertag"), or {@code null}
 */
public record ClosureView(UUID id, LocalDate date, String label) {
}
