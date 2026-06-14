/*
 * RotaHue — Org public API: read access to stores.
 */
package com.rotahue.org;

import java.time.ZoneId;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.org.domain.Store;
import com.rotahue.org.domain.StoreRepository;
import com.rotahue.shared.error.NotFoundException;

/**
 * Looks up stores for other modules (the grid header, time resolution).
 */
@Service
@Transactional(readOnly = true)
public class Stores {

	private final StoreRepository stores;

	public Stores(StoreRepository stores) {
		this.stores = stores;
	}

	/**
	 * @param storeId the store id
	 * @return the store as a {@link StoreView} with its timezone parsed
	 * @throws NotFoundException if no such store exists
	 */
	public StoreView require(UUID storeId) {
		Store store = stores.findById(storeId)
				.orElseThrow(() -> new NotFoundException("Store " + storeId + " not found"));
		return new StoreView(store.getId(), store.getName(), ZoneId.of(store.getTimezone()));
	}
}
