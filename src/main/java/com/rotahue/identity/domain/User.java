/*
 * RotaHue — the User entity (maps the app_user table).
 *
 * The identity module owns this table (HLD §1.5). It references its store by raw
 * store_id UUID rather than a JPA association, so the identity module never reaches
 * into the Store & Staffing module's tables — module boundaries stay clean (§1.5).
 */
package com.rotahue.identity.domain;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

import com.rotahue.identity.AccountStatus;
import com.rotahue.identity.Role;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A person who can log in: a {@link Role#MANAGER} or {@link Role#EMPLOYEE} of one store.
 */
@Entity
@Table(name = "app_user")
public class User {

	@Id
	private UUID id;

	/** The store this user belongs to (raw FK; the Store entity lives in another module). */
	@Column(name = "store_id", nullable = false)
	private UUID storeId;

	@Column(nullable = false, unique = true)
	private String email;

	/**
	 * BCrypt hash; never the plaintext password (§1.6). Nullable: an {@link AccountStatus#INVITED}
	 * account has no password until the invite link is completed (Account spec Part 1).
	 */
	@Column(name = "password_hash")
	private String passwordHash;

	// Stored as text + CHECK in the schema, so map as a STRING enum, not an ordinal.
	// length 32 matches V8's widened column ("ASSISTANT_MANAGER" is 17 chars).
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private Role role;

	@Column(name = "full_name", nullable = false)
	private String fullName;

	@Column(nullable = false)
	private boolean active;

	/**
	 * The credential lifecycle: INVITED (no password yet) vs ACTIVE (Account spec Part 1). Stored as
	 * text + CHECK, so mapped as a STRING enum. Sign-in requires ACTIVE in addition to {@code active}.
	 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private AccountStatus status;

	/**
	 * Whether this user works shifts: has contract hours, joins the roster/grid, can be assigned,
	 * and is eligible for coverage. A per-user opt-in independent of role (rotahue-roles-final §A).
	 */
	@Column(nullable = false)
	private boolean schedulable;

	// --- Optional HR profile fields (UI/UX redesign Step 3) ------------------------------------
	// All nullable and never required: surfaced on the per-person profile page. Adding them leaves
	// the constructors and onboarding flow untouched (new accounts simply have them null), so no
	// existing behaviour changes. The photo is self-service (My Account); the rest are
	// manager-maintained. Column names/types mirror V16 exactly so Hibernate validate passes.

	/** Stored filename/key of an uploaded profile photo, or {@code null} to fall back to initials. */
	@Column(name = "photo_ref")
	private String photoRef;

	@Column(name = "date_of_birth")
	private LocalDate dateOfBirth;

	@Column(name = "contract_type", length = 32)
	private String contractType;

	@Column(name = "contract_start")
	private LocalDate contractStart;

	@Column(name = "contract_end")
	private LocalDate contractEnd;

	/** Required by JPA. */
	protected User() {
	}

	/**
	 * Creates a user. Used when an account is provisioned (Step 6); reads are hydrated by JPA.
	 *
	 * @param id           the primary key (assigned by the app)
	 * @param storeId      the owning store
	 * @param email        unique login email
	 * @param passwordHash the BCrypt password hash
	 * @param role         manager or employee
	 * @param fullName     display name
	 * @param active       whether the account may log in / be scheduled
	 */
	public User(UUID id, UUID storeId, String email, String passwordHash, Role role, String fullName, boolean active) {
		this.id = id;
		this.storeId = storeId;
		this.email = email;
		this.passwordHash = passwordHash;
		this.role = role;
		this.fullName = fullName;
		this.active = active;
		// This constructor is given a password hash, so the account is ready to sign in.
		this.status = AccountStatus.ACTIVE;
	}

	/**
	 * Creates an {@link AccountStatus#INVITED} account: enabled but password-less, so it cannot sign
	 * in until the person follows their invite link and sets a password (Account spec Part 1). The
	 * caller pairs this with an {@code INVITE} auth token.
	 *
	 * @param id          the primary key (assigned by the app)
	 * @param storeId     the owning store
	 * @param email       unique login email
	 * @param role        manager, assistant manager, or employee
	 * @param fullName    display name
	 * @param schedulable whether the account should work shifts once active (rotahue-roles-final §A)
	 * @return a new invited user with no password
	 */
	public static User invited(UUID id, UUID storeId, String email, Role role, String fullName, boolean schedulable) {
		User u = new User();
		u.id = id;
		u.storeId = storeId;
		u.email = email;
		u.passwordHash = null; // set when the invite is completed
		u.role = role;
		u.fullName = fullName;
		u.active = true; // enabled, but blocked from sign-in by status until a password is set
		u.status = AccountStatus.INVITED;
		u.schedulable = schedulable;
		return u;
	}

	public UUID getId() {
		return id;
	}

	public UUID getStoreId() {
		return storeId;
	}

	public String getEmail() {
		return email;
	}

	/** Change the login email — a manager-initiated action (Account spec decision #3). Must stay unique. */
	public void setEmail(String email) {
		this.email = email;
	}

	public String getPasswordHash() {
		return passwordHash;
	}

	/** Replace the stored hash. The caller is responsible for hashing the plaintext first (§1.6). */
	public void setPasswordHash(String passwordHash) {
		this.passwordHash = passwordHash;
	}

	/** @return where this account sits in its credential lifecycle (Account spec Part 1) */
	public AccountStatus getStatus() {
		return status;
	}

	/** Advance the credential lifecycle — e.g. INVITED → ACTIVE once a password is set. */
	public void setStatus(AccountStatus status) {
		this.status = status;
	}

	public Role getRole() {
		return role;
	}

	public String getFullName() {
		return fullName;
	}

	public boolean isActive() {
		return active;
	}

	/** @return whether this user is a working/schedulable staff member (rotahue-roles-final §A) */
	public boolean isSchedulable() {
		return schedulable;
	}

	/** Toggled by a manager from the People screen (Role Step 4). */
	public void setSchedulable(boolean schedulable) {
		this.schedulable = schedulable;
	}

	/** @return the stored profile-photo reference, or {@code null} when none was uploaded (Step 3). */
	public String getPhotoRef() {
		return photoRef;
	}

	/** Set or clear the profile photo — self-service from My Account (Step 3). */
	public void setPhotoRef(String photoRef) {
		this.photoRef = photoRef;
	}

	public LocalDate getDateOfBirth() {
		return dateOfBirth;
	}

	public String getContractType() {
		return contractType;
	}

	public LocalDate getContractStart() {
		return contractStart;
	}

	public LocalDate getContractEnd() {
		return contractEnd;
	}

	/**
	 * Update the optional HR profile fields — manager-maintained from the profile page (Step 3).
	 * Any argument may be {@code null} to clear that field; none of them is required.
	 */
	public void updateProfile(LocalDate dateOfBirth, String contractType, LocalDate contractStart, LocalDate contractEnd) {
		this.dateOfBirth = dateOfBirth;
		this.contractType = contractType;
		this.contractStart = contractStart;
		this.contractEnd = contractEnd;
	}

	/** Changed by a manager from the People screen — e.g. promote EMPLOYEE → ASSISTANT_MANAGER. */
	public void setRole(Role role) {
		this.role = role;
	}

	/** Deactivate/reactivate from the People screen (soft delete; preserves history). */
	public void setActive(boolean active) {
		this.active = active;
	}

	// Identity equality on the primary key — the standard JPA approach.
	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		return o instanceof User other && id != null && id.equals(other.id);
	}

	@Override
	public int hashCode() {
		return Objects.hashCode(id);
	}
}
