/*
 * RotaHue — the password strength policy (Account spec, decision #4).
 *
 * The team settled on a deliberately small rule set: at least 8 characters, and not one of the
 * well-known breached passwords. That is it — no forced symbol/case/digit composition, which
 * research shows pushes people toward predictable patterns ("Password1!") without adding real
 * entropy. The blocklist is loaded once from a classpath resource and matched case-insensitively.
 *
 * Returns the list of human-readable problems (empty == acceptable) rather than throwing, so the
 * set-password / change-password pages can re-render the form with guidance instead of an error
 * page. Every flow that sets a password runs a candidate through here before it is hashed.
 */
package com.rotahue.identity;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * Validates a candidate plaintext password against RotaHue's policy.
 */
@Component
public class PasswordPolicy {

	/** The single length rule (decision #4). */
	public static final int MIN_LENGTH = 8;

	private final Set<String> blocked;

	/**
	 * @param blocklist the common-password resource (one entry per line; '#' lines ignored)
	 * @throws IOException if the bundled blocklist cannot be read at startup
	 */
	public PasswordPolicy(@Value("classpath:identity/common-passwords.txt") Resource blocklist) throws IOException {
		this.blocked = load(blocklist);
	}

	/**
	 * @param raw the candidate plaintext password
	 * @return the problems with it, in display order; an empty list means it is acceptable
	 */
	public List<String> violations(String raw) {
		List<String> problems = new ArrayList<>();
		if (raw == null || raw.length() < MIN_LENGTH) {
			problems.add("Use at least " + MIN_LENGTH + " characters.");
		}
		if (raw != null && blocked.contains(raw.toLowerCase(Locale.ROOT))) {
			problems.add("That password is too common — please choose something less guessable.");
		}
		return problems;
	}

	/**
	 * @param raw the candidate plaintext password
	 * @return whether it satisfies the policy
	 */
	public boolean isAcceptable(String raw) {
		return violations(raw).isEmpty();
	}

	private static Set<String> load(Resource resource) throws IOException {
		Set<String> entries = new HashSet<>();
		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				String trimmed = line.strip();
				if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
					entries.add(trimmed.toLowerCase(Locale.ROOT));
				}
			}
		}
		return entries;
	}
}
