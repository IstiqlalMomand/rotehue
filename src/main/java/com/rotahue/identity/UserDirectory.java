/*
 * RotaHue — Identity public API: resolve user ids to display names.
 *
 * The roster ({@link Employees}) is intentionally EMPLOYEE-only, but some consumers need to
 * label *any* actor — a manager who approved a request, or the system actor — most notably
 * the audit trail (HLD §3.2.8). This is that lookup: a small, role-agnostic id→name resolver
 * other modules call instead of reaching into the {@code app_user} table themselves (§1.5).
 */
package com.rotahue.identity;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;

/**
 * Resolves user ids to display names, across all roles.
 */
@Service
@Transactional(readOnly = true)
public class UserDirectory {

	private final UserRepository users;

	public UserDirectory(UserRepository users) {
		this.users = users;
	}

	/**
	 * Looks up display names for a set of user ids in one query.
	 *
	 * @param ids the user ids (any role); may be empty
	 * @return a map of id → full name, omitting ids that no longer resolve to a user
	 */
	public Map<UUID, String> namesByIds(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return users.findAllById(ids).stream()
				.collect(Collectors.toMap(User::getId, User::getFullName));
	}
}
