/*
 * RotaHue — profile-photo storage (UI/UX redesign Step 3c).
 *
 * Filesystem-backed store for avatar images. An upload is never trusted as-is: it is decoded with
 * ImageIO (anything unreadable is rejected), centre-cropped to a square, downscaled to a small
 * bound, and RE-ENCODED as a baseline JPEG before being written. So whatever a user submits, only
 * a small, sanitised image is ever persisted — no original bytes, no metadata, no SVG/scripts.
 *
 * Each photo is stored as "{ref}.jpg" where {ref} is an opaque UUID (also held in app_user.
 * photo_ref and used in the public /media/avatar/{ref} URL). Reads sanitise the ref against a
 * strict pattern and confirm the resolved path stays inside the storage directory, so a crafted
 * reference can never escape it (path-traversal defence).
 */
package com.rotahue.identity.infrastructure;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Validates, downscales and persists avatar images on the local filesystem.
 */
@Component
public class PhotoStore {

	/** Longest edge of a stored avatar, in pixels — small is plenty for a round avatar. */
	private static final int MAX_DIM = 512;

	/** A stored reference is exactly a UUID; nothing else may address a file. */
	private static final Pattern REF = Pattern.compile("[a-f0-9\\-]{36}");

	private final Path dir;

	public PhotoStore(@Value("${rotahue.media.avatars-dir:uploads/avatars}") String dir) {
		this.dir = Path.of(dir).toAbsolutePath().normalize();
		try {
			Files.createDirectories(this.dir);
		} catch (IOException e) {
			throw new UncheckedIOException("Could not create the avatar storage directory " + this.dir, e);
		}
	}

	/**
	 * Decodes, squares, downscales and re-encodes the image, then writes it.
	 *
	 * @param data the raw uploaded bytes
	 * @return the opaque reference (a UUID) under which it was stored
	 * @throws IllegalArgumentException if the bytes are not a decodable image
	 */
	public String store(byte[] data) {
		BufferedImage src = decode(data);
		if (src == null) {
			throw new IllegalArgumentException("Not a readable image.");
		}
		BufferedImage out = squareDownscale(src);
		String ref = UUID.randomUUID().toString();
		try {
			ByteArrayOutputStream buf = new ByteArrayOutputStream();
			if (!ImageIO.write(out, "jpg", buf)) {
				throw new IllegalArgumentException("Could not encode the image.");
			}
			Files.write(dir.resolve(ref + ".jpg"), buf.toByteArray());
		} catch (IOException e) {
			throw new UncheckedIOException("Could not store the avatar image.", e);
		}
		return ref;
	}

	/** @return the stored JPEG bytes for a reference, or empty if the ref is invalid/missing */
	public Optional<byte[]> load(String ref) {
		Path file = resolve(ref);
		if (file == null || !Files.isRegularFile(file)) {
			return Optional.empty();
		}
		try {
			return Optional.of(Files.readAllBytes(file));
		} catch (IOException e) {
			return Optional.empty();
		}
	}

	/** Best-effort delete of a stored photo (e.g. when it is replaced or cleared). */
	public void delete(String ref) {
		Path file = resolve(ref);
		if (file != null) {
			try {
				Files.deleteIfExists(file);
			} catch (IOException ignored) {
				// best-effort cleanup; a stray file is harmless
			}
		}
	}

	private static BufferedImage decode(byte[] data) {
		try {
			return ImageIO.read(new ByteArrayInputStream(data));
		} catch (IOException e) {
			return null;
		}
	}

	/** Resolve a reference to a path inside the store, or {@code null} if it is invalid/escapes. */
	private Path resolve(String ref) {
		if (ref == null || !REF.matcher(ref).matches()) {
			return null;
		}
		Path file = dir.resolve(ref + ".jpg").normalize();
		return file.startsWith(dir) ? file : null;
	}

	private static BufferedImage squareDownscale(BufferedImage src) {
		int side = Math.min(src.getWidth(), src.getHeight());
		int x = (src.getWidth() - side) / 2;
		int y = (src.getHeight() - side) / 2;
		BufferedImage square = src.getSubimage(x, y, side, side);
		int target = Math.min(MAX_DIM, side);
		// TYPE_INT_RGB + a white fill: JPEG has no alpha, so flatten any transparency onto white.
		BufferedImage out = new BufferedImage(target, target, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, target, target);
		g.drawImage(square, 0, 0, target, target, null);
		g.dispose();
		return out;
	}
}
