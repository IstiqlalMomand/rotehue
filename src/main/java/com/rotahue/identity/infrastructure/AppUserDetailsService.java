/*
 * RotaHue — UserDetailsService adapter.
 *
 * The bridge Spring Security calls during authentication: it loads a User by email and
 * wraps it as an AppUserPrincipal. Combined with the PasswordEncoder bean, Spring Boot
 * auto-configures a DaoAuthenticationProvider from this — so form login authenticates
 * against our app_user table with BCrypt, with no further wiring (§1.6).
 */
package com.rotahue.identity.infrastructure;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.identity.domain.UserRepository;

/**
 * Loads users for authentication, keyed by email.
 */
@Service
public class AppUserDetailsService implements UserDetailsService {

	private final UserRepository users;

	public AppUserDetailsService(UserRepository users) {
		this.users = users;
	}

	/**
	 * @param email the submitted login email
	 * @return the matching principal
	 * @throws UsernameNotFoundException if no user has that email
	 */
	@Override
	@Transactional(readOnly = true)
	public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
		return users.findByEmail(email)
				.map(AppUserPrincipal::new)
				.orElseThrow(() -> new UsernameNotFoundException("No user with email " + email));
	}
}
