/*
 * RotaHue — the People admin screen (/settings/people, rotahue-roles-final §B).
 *
 * Personnel administration: list the store's staff, onboard a new account, change a role, toggle
 * schedulable + contract hours, and deactivate/reactivate. MANAGER-ONLY — gated by the
 * /settings/people/** matcher in SecurityConfig AND this class-level @PreAuthorize, so an
 * assistant manager is blocked in the UI and at the API (a 403). Each action posts then
 * redirects (PRG); domain failures (duplicate email, missing hours) become an inline flash.
 */
package com.rotahue.org.web;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.rotahue.identity.CurrentUser;
import com.rotahue.identity.Role;
import com.rotahue.identity.SessionManager;
import com.rotahue.org.Personnel;
import com.rotahue.org.Stores;
import com.rotahue.shared.error.DomainException;

/**
 * Serves and drives the manager-only personnel-admin screen.
 */
@Controller
@RequestMapping("/settings/people")
@PreAuthorize("hasRole('MANAGER')")
public class PeopleController {

	private final Personnel personnel;
	private final Stores stores;
	private final CurrentUser currentUser;
	private final SessionManager sessionManager;

	public PeopleController(Personnel personnel, Stores stores, CurrentUser currentUser,
			SessionManager sessionManager) {
		this.personnel = personnel;
		this.stores = stores;
		this.currentUser = currentUser;
		this.sessionManager = sessionManager;
	}

	@GetMapping
	public String list(Model model) {
		UUID storeId = currentUser.storeId();
		model.addAttribute("store", stores.require(storeId));
		model.addAttribute("people", personnel.roster(storeId));
		model.addAttribute("roles", Role.values());
		model.addAttribute("meId", currentUser.id());
		return "settings/people";
	}

	@PostMapping
	public String add(@RequestParam String fullName, @RequestParam String email, @RequestParam Role role,
			@RequestParam(defaultValue = "false") boolean schedulable,
			@RequestParam(required = false) Integer contractHours, RedirectAttributes ra) {
		try {
			personnel.add(currentUser.storeId(), currentUser.id(), fullName, email, role, schedulable, contractHours);
			ra.addFlashAttribute("saved", "Invitation sent to " + email + ".");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/settings/people";
	}

	@PostMapping("/{id}/resend")
	public String resend(@PathVariable UUID id, RedirectAttributes ra) {
		try {
			personnel.resendInvitation(currentUser.storeId(), currentUser.id(), id);
			ra.addFlashAttribute("saved", "Invitation re-sent.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/settings/people";
	}

	@PostMapping("/{id}/role")
	public String changeRole(@PathVariable UUID id, @RequestParam Role role, RedirectAttributes ra) {
		try {
			personnel.changeRole(currentUser.storeId(), currentUser.id(), id, role);
			ra.addFlashAttribute("saved", "Role updated.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/settings/people";
	}

	@PostMapping("/{id}/email")
	public String changeEmail(@PathVariable UUID id, @RequestParam String email, RedirectAttributes ra) {
		try {
			personnel.changeEmail(currentUser.storeId(), currentUser.id(), id, email);
			// The email IS the login username, so end the user's sessions — they sign in afresh with it.
			sessionManager.signOutAll(id);
			ra.addFlashAttribute("saved", "Email updated. They'll sign in with the new address.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/settings/people";
	}

	@PostMapping("/{id}/active")
	public String setActive(@PathVariable UUID id, @RequestParam boolean active, RedirectAttributes ra) {
		try {
			personnel.setActive(currentUser.storeId(), currentUser.id(), id, active);
			ra.addFlashAttribute("saved", active ? "Reactivated." : "Deactivated.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/settings/people";
	}

	@PostMapping("/{id}/schedulable")
	public String setSchedulable(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean schedulable,
			@RequestParam(required = false) Integer contractHours, RedirectAttributes ra) {
		try {
			personnel.setSchedulable(currentUser.storeId(), currentUser.id(), id, schedulable, contractHours);
			ra.addFlashAttribute("saved", "Updated.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/settings/people";
	}
}
