/*
 * RotaHue — serves stored profile photos (UI/UX redesign Step 3c).
 *
 * GET /media/avatar/{ref} streams a stored avatar JPEG. The {ref} is the opaque UUID held in
 * app_user.photo_ref; PhotoStore validates it and confines reads to the storage directory, so this
 * endpoint cannot be used to read arbitrary files. It requires an authenticated user (the default
 * rule in SecurityConfig) because avatars appear across the app's authenticated screens, and the
 * Content-Security-Policy allows same-origin images. Unknown/invalid refs return 404.
 */
package com.rotahue.identity.web;

import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.rotahue.identity.ProfilePhotos;

/**
 * Read-only endpoint that returns a stored avatar image by reference.
 */
@RestController
public class AvatarController {

	private final ProfilePhotos photos;

	public AvatarController(ProfilePhotos photos) {
		this.photos = photos;
	}

	@GetMapping("/media/avatar/{ref}")
	public ResponseEntity<byte[]> avatar(@PathVariable String ref) {
		return photos.load(ref)
				.map(bytes -> ResponseEntity.ok()
						.contentType(MediaType.IMAGE_JPEG)
						.cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate())
						.body(bytes))
				.orElseGet(() -> ResponseEntity.notFound().build());
	}
}
