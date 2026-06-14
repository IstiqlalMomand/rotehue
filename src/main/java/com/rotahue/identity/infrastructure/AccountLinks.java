/*
 * RotaHue — builds the absolute account links that go into emails (Account spec Parts 1 & 3).
 *
 * One place owns the set-password URL format, shared by invitation (UserAdmin) and reset
 * (PasswordReset). The host comes from {@code rotahue.base-url} so links point at the real
 * deployment; a trailing slash is tolerated. The raw token is appended as a query parameter —
 * it is a single-use secret, never persisted (§Part 6), only ever placed in the outbound link.
 */
package com.rotahue.identity.infrastructure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Constructs absolute URLs for account emails.
 */
@Component
public class AccountLinks {

	private final String baseUrl;

	public AccountLinks(@Value("${rotahue.base-url:http://localhost:8080}") String baseUrl) {
		this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
	}

	/**
	 * @param rawToken the one-time token (invite or reset)
	 * @return the absolute set-password URL carrying the token
	 */
	public String setPassword(String rawToken) {
		return baseUrl + "/set-password?token=" + rawToken;
	}
}
