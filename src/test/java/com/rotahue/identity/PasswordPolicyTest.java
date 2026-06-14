/*
 * RotaHue — password policy unit test (Account spec, decision #4).
 *
 * Pins the two rules the team agreed on — minimum length and the common-password blocklist — and
 * the case-insensitive matching of the blocklist. Pure JUnit: the policy only needs its bundled
 * resource, so there is no Spring context or database here (fast feedback on the rule itself).
 */
package com.rotahue.identity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class PasswordPolicyTest {

	private final PasswordPolicy policy = newPolicy();

	@Test
	void rejectsTooShort() {
		// 5 characters — under the floor — and not on the blocklist, so length is the sole problem.
		assertFalse(policy.isAcceptable("aB3$x"));
		assertTrue(policy.violations("aB3$x").stream().anyMatch(p -> p.contains("8 characters")));
	}

	@Test
	void rejectsCommonPassword() {
		// Long enough, but a notorious choice — the blocklist must catch it.
		assertFalse(policy.isAcceptable("password123"));
	}

	@Test
	void blocklistIsCaseInsensitive() {
		assertFalse(policy.isAcceptable("PassWord123"));
	}

	@Test
	void rejectsNull() {
		assertFalse(policy.isAcceptable(null));
	}

	@Test
	void acceptsAStrongPassword() {
		// Long, not on the list — the only thing the policy asks for.
		assertTrue(policy.isAcceptable("Maple-Street-42"));
		assertTrue(policy.violations("Maple-Street-42").isEmpty());
	}

	private static PasswordPolicy newPolicy() {
		try {
			return new PasswordPolicy(new ClassPathResource("identity/common-passwords.txt"));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
