/*
 * RotaHue — time-off approval routing (rotahue-roles-final Part C).
 *
 * The single rule for WHO may decide WHOSE availability/holiday request, enforced server-side:
 *   • an EMPLOYEE's request          → a MANAGER or an ASSISTANT_MANAGER may decide;
 *   • an ASSISTANT_MANAGER's request → a MANAGER only (so an assistant can't approve a peer, and
 *                                       can't self-approve);
 *   • a MANAGER's request            → a MANAGER only (self-approval is valid, or a peer manager).
 *
 * Part of the identity module's public API (it depends only on the user's role, which identity
 * owns). Sick leave is NEVER routed through here — it is never approval-gated.
 */
package com.rotahue.identity;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;
import com.rotahue.shared.error.ForbiddenException;
import com.rotahue.shared.error.NotFoundException;

/**
 * Decides whether one user may approve/reject another's time off, per the Part C chain.
 */
@Service
@Transactional(readOnly = true)
public class ApprovalAuthority {

	private final UserRepository users;

	public ApprovalAuthority(UserRepository users) {
		this.users = users;
	}

	/**
	 * @param deciderRole the role of the user making the decision
	 * @param requesterId the user whose time-off request is being decided
	 * @return whether the chain permits this decision (non-throwing; used to scope the queue)
	 */
	public boolean canApproveTimeOff(Role deciderRole, UUID requesterId) {
		Role requesterRole = roleOf(requesterId);
		// An employee's request: either operational role. Anyone else's (assistant or manager):
		// a manager only — which lets a manager self-approve, but never an assistant.
		return requesterRole == Role.EMPLOYEE
				? deciderRole == Role.MANAGER || deciderRole == Role.ASSISTANT_MANAGER
				: deciderRole == Role.MANAGER;
	}

	/**
	 * Enforces {@link #canApproveTimeOff}, throwing 403 when the chain forbids the decision.
	 *
	 * @param deciderRole the role of the user making the decision
	 * @param requesterId the user whose request is being decided
	 * @throws ForbiddenException if {@code deciderRole} may not decide that requester's time off
	 */
	public void requireCanApproveTimeOff(Role deciderRole, UUID requesterId) {
		if (!canApproveTimeOff(deciderRole, requesterId)) {
			throw new ForbiddenException("You aren't allowed to decide this person's time off.");
		}
	}

	private Role roleOf(UUID userId) {
		return users.findById(userId).map(User::getRole)
				.orElseThrow(() -> new NotFoundException("User " + userId + " not found"));
	}
}
