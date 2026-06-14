/*
 * RotaHue — SchedulerConfig repository (internal to the Org module).
 */
package com.rotahue.org.domain;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for {@link SchedulerConfig} (one row per store, keyed by store id). */
public interface SchedulerConfigRepository extends JpaRepository<SchedulerConfig, UUID> {
}
