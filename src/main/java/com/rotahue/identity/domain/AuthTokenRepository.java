/*
 * RotaHue — AuthToken repository port (Account spec Parts 1, 3, 6).
 *
 * Internal to the identity module. Beyond the lookup-by-hash that the validate/consume path needs,
 * it carries two guarded bulk updates that give the token its security guarantees without a
 * read-modify-write race: {@link #markUsed} (single use — only the caller who flips used_at from
 * NULL "wins") and {@link #supersedeLive} (issuing a new token invalidates outstanding ones of the
 * same purpose). Both are driven by the partial index idx_auth_token_live.
 */
package com.rotahue.identity.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence access for {@link AuthToken}.
 */
public interface AuthTokenRepository extends JpaRepository<AuthToken, UUID> {

	/**
	 * @param tokenHash the SHA-256 hex of a presented raw token
	 * @return the matching token, if one exists (live or not)
	 */
	Optional<AuthToken> findByTokenHash(String tokenHash);

	/**
	 * Atomically marks one token spent, but only if it has not already been spent — the guard that
	 * makes consumption single-use even under concurrent submits.
	 *
	 * @param id  the token id
	 * @param now the consume instant
	 * @return {@code 1} if this call spent the token; {@code 0} if it was already used
	 */
	@Modifying
	@Query("update AuthToken t set t.usedAt = :now where t.id = :id and t.usedAt is null")
	int markUsed(@Param("id") UUID id, @Param("now") Instant now);

	/**
	 * Invalidates every still-live token a user holds for a purpose — called before issuing a fresh
	 * one so only the newest link works (Part 6: tokens are invalidated when superseded).
	 *
	 * @param userId  the account
	 * @param purpose the purpose whose outstanding tokens should be retired
	 * @param now     the supersede instant
	 * @return how many tokens were retired
	 */
	@Modifying
	@Query("update AuthToken t set t.usedAt = :now where t.userId = :userId and t.purpose = :purpose "
			+ "and t.usedAt is null")
	int supersedeLive(@Param("userId") UUID userId, @Param("purpose") TokenPurpose purpose, @Param("now") Instant now);
}
