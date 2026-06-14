/*
 * RotaHue — Spring Security principal adapter.
 *
 * Bridges our domain User to Spring Security's UserDetails so the framework can
 * authenticate and authorize against it. Internal to the identity module: it is created
 * by AppUserDetailsService and read back (only) by CurrentUser, which re-exposes plain
 * values so no other module ever touches a Spring Security type.
 */
package com.rotahue.identity.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import com.rotahue.identity.AccountStatus;
import com.rotahue.identity.Role;
import com.rotahue.identity.domain.User;

/**
 * An authenticated RotaHue user, carrying the identifiers (id, store id, role) the rest
 * of the app needs in addition to the credentials Spring Security checks.
 */
public class AppUserPrincipal implements UserDetails {

	private final UUID id;
	private final UUID storeId;
	private final String email;
	private final String passwordHash;
	private final Role role;
	private final String fullName;
	private final boolean active;
	private final AccountStatus status;
	private final boolean schedulable;

	public AppUserPrincipal(User user) {
		this.id = user.getId();
		this.storeId = user.getStoreId();
		this.email = user.getEmail();
		this.passwordHash = user.getPasswordHash();
		this.role = user.getRole();
		this.fullName = user.getFullName();
		this.active = user.isActive();
		this.status = user.getStatus();
		this.schedulable = user.isSchedulable();
	}

	public UUID id() {
		return id;
	}

	public UUID storeId() {
		return storeId;
	}

	public Role role() {
		return role;
	}

	public boolean schedulable() {
		return schedulable;
	}

	public String fullName() {
		return fullName;
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		// Spring Security's hasRole("MANAGER") matches the authority "ROLE_MANAGER". A schedulable
		// user of ANY role also carries SCHEDULABLE, which gates the /me/** self-service flows
		// (rotahue-roles-final §A) — so working managers/assistants can self-serve too.
		GrantedAuthority roleAuthority = new SimpleGrantedAuthority("ROLE_" + role.name());
		return schedulable
				? List.of(roleAuthority, new SimpleGrantedAuthority("SCHEDULABLE"))
				: List.of(roleAuthority);
	}

	@Override
	public String getPassword() {
		return passwordHash;
	}

	@Override
	public String getUsername() {
		return email;
	}

	@Override
	public boolean isAccountNonExpired() {
		return true;
	}

	@Override
	public boolean isAccountNonLocked() {
		return true;
	}

	@Override
	public boolean isCredentialsNonExpired() {
		return true;
	}

	@Override
	public boolean isEnabled() {
		// Sign-in needs BOTH: the account is enabled (not deactivated by a manager, Functional
		// Requirement A) AND it has completed onboarding (status ACTIVE) — an outstanding invitation
		// or a password-less account can never authenticate (Account spec Part 1).
		return active && status == AccountStatus.ACTIVE;
	}
}
