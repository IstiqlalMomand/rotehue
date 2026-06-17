/*
 * RotaHue — Identity public API: provisioning + lifecycle of user accounts (rotahue-roles-final §B;
 * Account spec Part 1).
 *
 * The write side of identity that the manager-only People screen drives: list the store's staff,
 * INVITE a new account (no password is set here — the person receives an emailed link and chooses
 * their own, Part 1), re-send a pending invitation, change a role, toggle schedulable, and
 * deactivate/reactivate. Every mutator is store-scoped — a manager can only touch users in their
 * own store. This owns app_user only; contract hours (Org) and the audit entry are composed by
 * the personnel orchestrator, so identity stays free of dependencies on those modules. The invite
 * link is built and sent synchronously here (via {@link AccountMailer}) so the raw token never
 * leaves the identity module nor reaches the notification outbox (§Part 6).
 */
package com.rotahue.identity;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.identity.domain.TokenPurpose;
import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;
import com.rotahue.identity.infrastructure.AccountLinks;
import com.rotahue.identity.infrastructure.AccountMailer;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.error.ForbiddenException;
import com.rotahue.shared.error.NotFoundException;

/**
 * Creates and maintains user accounts, scoped to a store.
 */
@Service
@Transactional
public class UserAdmin {

	private final UserRepository users;
	private final AuthTokens authTokens;
	private final AccountMailer mailer;
	private final AccountLinks links;

	public UserAdmin(UserRepository users, AuthTokens authTokens, AccountMailer mailer, AccountLinks links) {
		this.users = users;
		this.authTokens = authTokens;
		this.mailer = mailer;
		this.links = links;
	}

	/** @return every user in the store (any role, active and inactive), ordered by name */
	@Transactional(readOnly = true)
	public List<StaffView> staff(UUID storeId) {
		return users.findByStoreIdOrderByFullNameAsc(storeId).stream()
				.map(u -> new StaffView(u.getId(), u.getFullName(), u.getEmail(), u.getRole(),
						u.isSchedulable(), u.isActive(), u.getStatus(), u.getPhotoRef()))
				.toList();
	}

	/**
	 * @return the detailed profile of one user in the store (for the profile page, Step 3)
	 * @throws NotFoundException  if no such user
	 * @throws ForbiddenException if the user is not in this store
	 */
	@Transactional(readOnly = true)
	public UserProfileView profile(UUID storeId, UUID userId) {
		User u = requireInStore(storeId, userId);
		return new UserProfileView(u.getId(), u.getFullName(), u.getEmail(), u.getRole(), u.isSchedulable(),
				u.isActive(), u.getStatus(), u.getDateOfBirth(), u.getContractType(), u.getContractStart(),
				u.getContractEnd(), u.getPhotoRef());
	}

	/**
	 * Sets the optional HR profile fields (Step 3). Every argument is optional; passing {@code null}
	 * clears that field. Nothing here is required, so this never rejects an otherwise valid account.
	 */
	public void updateProfile(UUID storeId, UUID userId, LocalDate dateOfBirth, String contractType,
			LocalDate contractStart, LocalDate contractEnd) {
		String type = (contractType == null || contractType.isBlank()) ? null : contractType.strip();
		requireInStore(storeId, userId).updateProfile(dateOfBirth, type, contractStart, contractEnd);
	}

	/**
	 * Invites a new account into the store: it is created INVITED (password-less, cannot sign in)
	 * and the person is emailed a one-time link to set their own password (Part 1).
	 *
	 * @return the new user's id
	 * @throws BusinessRuleException if the name/email is blank or the email is already in use
	 */
	public UUID invite(UUID storeId, String fullName, String email, Role role, boolean schedulable) {
		if (email == null || email.isBlank()) {
			throw new BusinessRuleException("An email is required.");
		}
		if (fullName == null || fullName.isBlank()) {
			throw new BusinessRuleException("A name is required.");
		}
		String cleanEmail = email.strip();
		if (users.findByEmail(cleanEmail).isPresent()) {
			throw new BusinessRuleException("A user with that email already exists.");
		}
		UUID id = UUID.randomUUID();
		User user = User.invited(id, storeId, cleanEmail, role, fullName.strip(), schedulable);
		// Flush the account before issuing its token: auth_token has an FK to app_user.
		users.saveAndFlush(user);
		sendInvite(user);
		return id;
	}

	/**
	 * Re-sends the invitation to a still-pending account, superseding any earlier link.
	 *
	 * @return the recipient's email (for the manager's confirmation message)
	 * @throws BusinessRuleException if the account has already completed onboarding
	 */
	public String resendInvite(UUID storeId, UUID userId) {
		User user = requireInStore(storeId, userId);
		if (user.getStatus() != AccountStatus.INVITED) {
			throw new BusinessRuleException("That account has already been set up — no invitation to re-send.");
		}
		sendInvite(user);
		return user.getEmail();
	}

	/** Changes a user's role (e.g. promote EMPLOYEE → ASSISTANT_MANAGER). */
	public void changeRole(UUID storeId, UUID userId, Role role) {
		requireInStore(storeId, userId).setRole(role);
	}

	/**
	 * Changes a user's login email — manager-initiated (Account spec decision #3). The new address
	 * must be non-blank and not already used by a different account.
	 *
	 * @throws BusinessRuleException if the email is blank or already in use by someone else
	 */
	public void changeEmail(UUID storeId, UUID userId, String newEmail) {
		if (newEmail == null || newEmail.isBlank()) {
			throw new BusinessRuleException("An email is required.");
		}
		String cleanEmail = newEmail.strip();
		User user = requireInStore(storeId, userId);
		users.findByEmail(cleanEmail)
				.filter(other -> !other.getId().equals(userId))
				.ifPresent(other -> {
					throw new BusinessRuleException("A user with that email already exists.");
				});
		user.setEmail(cleanEmail);
	}

	/** Deactivates or reactivates an account (soft delete; preserves their history). */
	public void setActive(UUID storeId, UUID userId, boolean active) {
		requireInStore(storeId, userId).setActive(active);
	}

	/** Opts a user in/out of being a working/schedulable staff member (rotahue-roles-final §A). */
	public void setSchedulable(UUID storeId, UUID userId, boolean schedulable) {
		requireInStore(storeId, userId).setSchedulable(schedulable);
	}

	/**
	 * Sets (or clears, with {@code null}) a user's stored profile-photo reference (Step 3c).
	 *
	 * @return the PREVIOUS reference, or {@code null} if none — so the caller can delete the file it
	 *         replaced once the new one is safely stored
	 */
	public String setPhoto(UUID storeId, UUID userId, String ref) {
		User u = requireInStore(storeId, userId);
		String previous = u.getPhotoRef();
		u.setPhotoRef(ref);
		return previous;
	}

	/** Issues a fresh INVITE token and emails the set-password link. */
	private void sendInvite(User user) {
		String rawToken = authTokens.issue(user.getId(), TokenPurpose.INVITE);
		mailer.sendInvitation(user.getEmail(), user.getFullName(), links.setPassword(rawToken));
	}

	private User requireInStore(UUID storeId, UUID userId) {
		User user = users.findById(userId)
				.orElseThrow(() -> new NotFoundException("User " + userId + " not found"));
		// Cross-store isolation: a manager may only administer users in their own store (§3.9).
		if (!user.getStoreId().equals(storeId)) {
			throw new ForbiddenException("That user is not in your store.");
		}
		return user;
	}
}
