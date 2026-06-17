/*
 * RotaHue — Identity public API: profile-photo upload + retrieval (UI/UX redesign Step 3c).
 *
 * The validate-store-record orchestrator for avatars. It checks the upload (present, within size,
 * an image content-type), hands the bytes to {@link PhotoStore} to be sanitised/downscaled/stored,
 * records the new reference on the user (store-scoped via {@link UserAdmin}), and deletes the file
 * it replaced. This owns app_user.photo_ref only; it never touches Org or Audit, so the dependency
 * graph stays acyclic — a manager-side upload is audited by the Org personnel orchestrator, and a
 * self-service upload (My Account) goes straight through here.
 */
package com.rotahue.identity;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.identity.infrastructure.PhotoStore;
import com.rotahue.shared.error.BusinessRuleException;

/**
 * Validates and stores profile photos, and loads them back for serving.
 */
@Service
public class ProfilePhotos {

	/** Coarse guard mirroring the multipart limit; uploads are re-encoded smaller regardless. */
	private static final long MAX_BYTES = 10L * 1024 * 1024;

	private final PhotoStore store;
	private final UserAdmin users;

	public ProfilePhotos(PhotoStore store, UserAdmin users) {
		this.store = store;
		this.users = users;
	}

	/**
	 * Stores a new photo for a user (replacing any existing one), scoped to the store.
	 *
	 * @throws BusinessRuleException if nothing was chosen, it is too large, or it is not an image
	 */
	@Transactional
	public void upload(UUID storeId, UUID userId, byte[] data, String contentType) {
		if (data == null || data.length == 0) {
			throw new BusinessRuleException("Please choose an image to upload.");
		}
		if (data.length > MAX_BYTES) {
			throw new BusinessRuleException("That image is too large — please use one under 10 MB.");
		}
		if (contentType == null || !contentType.toLowerCase().startsWith("image/")) {
			throw new BusinessRuleException("Please upload an image file (JPEG, PNG or WebP).");
		}
		String ref;
		try {
			ref = store.store(data);
		} catch (IllegalArgumentException e) {
			throw new BusinessRuleException("That file isn't a readable image — please try a JPEG or PNG.");
		}
		String previous = users.setPhoto(storeId, userId, ref);
		if (previous != null) {
			store.delete(previous);
		}
	}

	/** Clears a user's photo (back to initials) and removes the stored file. */
	@Transactional
	public void clear(UUID storeId, UUID userId) {
		String previous = users.setPhoto(storeId, userId, null);
		if (previous != null) {
			store.delete(previous);
		}
	}

	/** @return the stored JPEG bytes for a reference, or empty if unknown — used by the serving controller */
	public Optional<byte[]> load(String ref) {
		return store.load(ref);
	}
}
