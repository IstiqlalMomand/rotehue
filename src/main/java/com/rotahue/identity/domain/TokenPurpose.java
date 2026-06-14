/*
 * RotaHue — what an auth token authorises (Account spec Parts 1 & 3).
 *
 * Both purposes lead to the same place — the set-password page — but they originate differently
 * and carry different lifetimes (an invite is generous; a reset is short-lived). Persisted as
 * text + CHECK in auth_token.purpose (V10).
 */
package com.rotahue.identity.domain;

/**
 * The reason an {@link AuthToken} was issued.
 */
public enum TokenPurpose {

	/** Onboarding: lets a newly-invited account set its first password (Part 1). */
	INVITE,

	/** Recovery: lets an existing account replace a forgotten password (Part 3). */
	RESET
}
