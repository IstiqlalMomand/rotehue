/*
 * RotaHue — My Account (/me/account, Account spec Parts 2 & 4): self-service profile + change password.
 *
 * Every signed-in staff member's own account page (self-service, so it lives under /me/**). It shows
 * the person their profile — name, email, role, whether they work shifts, and their contract hours —
 * all READ-ONLY: those fields are managed from the People screen by a manager (display name + email
 * are manager-controlled, decisions #1 & #3; contract hours are set with the schedulable opt-in).
 * Read-only is enforced structurally — this controller exposes NO endpoint to change them, only the
 * password. It lives in Org because the page combines identity's profile with Org's contract hours;
 * the password change itself is delegated to identity's {@link ChangePassword}.
 *
 * The notifications section is informational: the only notifications RotaHue sends — coverage
 * requests and schedule-published — are always-on and cannot be disabled, so there is nothing to
 * toggle (a deliberate product rule, not a missing feature).
 */
package com.rotahue.org.web;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.rotahue.identity.ChangePassword;
import com.rotahue.identity.ChangePassword.ChangeOutcome;
import com.rotahue.identity.CurrentUser;
import com.rotahue.identity.ProfilePhotos;
import com.rotahue.identity.SessionManager;
import com.rotahue.identity.UserAdmin;
import com.rotahue.org.EmployeeContracts;
import com.rotahue.shared.error.DomainException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Serves the self-service account page and processes the change-password form.
 */
@Controller
@RequestMapping("/me/account")
public class MyAccountController {

	private final CurrentUser currentUser;
	private final EmployeeContracts contracts;
	private final ChangePassword changePassword;
	private final SessionManager sessionManager;
	private final ProfilePhotos photos;
	private final UserAdmin userAdmin;

	public MyAccountController(CurrentUser currentUser, EmployeeContracts contracts, ChangePassword changePassword,
			SessionManager sessionManager, ProfilePhotos photos, UserAdmin userAdmin) {
		this.currentUser = currentUser;
		this.contracts = contracts;
		this.changePassword = changePassword;
		this.sessionManager = sessionManager;
		this.photos = photos;
		this.userAdmin = userAdmin;
	}

	@GetMapping
	public String account(Model model) {
		UUID id = currentUser.id();
		model.addAttribute("fullName", currentUser.fullName());
		model.addAttribute("email", currentUser.email());
		model.addAttribute("role", currentUser.role());
		model.addAttribute("schedulable", currentUser.isSchedulable());
		// Contract hours only exist for schedulable staff; absent otherwise (rendered as "—").
		model.addAttribute("contractHours", contracts.monthlyContractHours(Set.of(id)).get(id));
		// Current photo (fresh, so it reflects an upload immediately); null = initials.
		model.addAttribute("photoRef", userAdmin.profile(currentUser.storeId(), id).photoRef());
		return "me/account";
	}

	/** Uploads the signed-in user's own profile photo (self-service; validated + downscaled). */
	@PostMapping("/photo")
	public String uploadPhoto(@RequestParam("photo") MultipartFile photo, RedirectAttributes ra) {
		try {
			photos.upload(currentUser.storeId(), currentUser.id(), photo.getBytes(), photo.getContentType());
			ra.addFlashAttribute("saved", "Your photo has been updated.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		} catch (IOException e) {
			ra.addFlashAttribute("error", "Could not read the uploaded file — please try again.");
		}
		return "redirect:/me/account";
	}

	/** Removes the signed-in user's own profile photo (back to initials). */
	@PostMapping("/photo/remove")
	public String removePhoto(RedirectAttributes ra) {
		photos.clear(currentUser.storeId(), currentUser.id());
		ra.addFlashAttribute("saved", "Your photo has been removed.");
		return "redirect:/me/account";
	}

	@PostMapping("/password")
	public String changePassword(@RequestParam(required = false) String currentPassword,
			@RequestParam(required = false) String newPassword,
			@RequestParam(required = false) String confirmPassword, HttpServletRequest request, RedirectAttributes ra) {
		if (newPassword == null || !newPassword.equals(confirmPassword)) {
			ra.addFlashAttribute("error", "The new passwords do not match.");
			return "redirect:/me/account";
		}
		ChangeOutcome outcome = changePassword.change(currentUser.id(), currentPassword, newPassword);
		switch (outcome.status()) {
			case SUCCESS -> {
				// A password change signs out the user's OTHER sessions, keeping this one (decision #2).
				sessionManager.signOutOthers(currentUser.id(), request.getSession().getId());
				ra.addFlashAttribute("saved", "Your password has been changed. Your other devices have been signed out.");
			}
			case WRONG_CURRENT -> ra.addFlashAttribute("error", "Your current password is incorrect.");
			case INVALID_NEW -> ra.addFlashAttribute("error", String.join(" ", outcome.problems()));
		}
		return "redirect:/me/account";
	}

	@PostMapping("/sign-out-others")
	public String signOutOtherDevices(HttpServletRequest request, RedirectAttributes ra) {
		sessionManager.signOutOthers(currentUser.id(), request.getSession().getId());
		ra.addFlashAttribute("saved", "Signed out of your other devices.");
		return "redirect:/me/account";
	}
}
