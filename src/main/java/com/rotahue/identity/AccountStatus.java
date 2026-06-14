/*
 * RotaHue — the credential lifecycle of an account (Account spec Part 1).
 *
 * Distinct from the manager's on/off switch (`active`): status tracks whether the account has
 * yet established a password. A manager creates an account as INVITED; it becomes ACTIVE only
 * when the person follows their invite link and sets a password. Sign-in requires BOTH an
 * enabled account (active) AND an ACTIVE status, so an outstanding invitation can never be used
 * to log in. Persisted as text + CHECK in app_user.status (V10).
 */
package com.rotahue.identity;

/**
 * Where an account sits in its credential lifecycle.
 */
public enum AccountStatus {

	/** Created by a manager but has no password yet; cannot sign in until the invite is completed. */
	INVITED,

	/** Has a password set; the normal, sign-in-able state. */
	ACTIVE
}
