/*
 * RotaHue — Org public API: a store as other modules see it.
 *
 * The timezone is exposed as a parsed ZoneId so callers can resolve store-local time
 * (§1.6) without re-parsing the raw IANA string.
 */
package com.rotahue.org;

import java.time.ZoneId;
import java.util.UUID;

/**
 * @param id       the store id
 * @param name     display name (e.g. "Maple St. Store")
 * @param timezone the store's IANA timezone
 */
public record StoreView(UUID id, String name, ZoneId timezone) {
}
