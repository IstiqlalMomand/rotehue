/*
 * RotaHue — Store repository (internal to the Org module).
 */
package com.rotahue.org.domain;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for {@link Store}. */
public interface StoreRepository extends JpaRepository<Store, UUID> {
}
