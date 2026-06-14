/*
 * RotaHue — global view-model advice for the app shell.
 *
 * The shell layout (sidebar nav, the persistent legend, the user chip) needs the
 * signed-in user on every page. Rather than each controller repeating that, this
 * advice injects it into the model for all view-rendering requests. It is guarded by
 * CurrentUser.isAuthenticated() so it stays inert on public pages like /login.
 */
package com.rotahue.identity.web;

import java.time.ZoneId;

import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import com.rotahue.identity.CurrentUser;
import com.rotahue.shared.time.StoreTime;

/**
 * Adds the current user's name, role, manager flag, and a default month to every model.
 */
@ControllerAdvice
public class CurrentUserModelAdvice {

	private final CurrentUser currentUser;
	private final StoreTime storeTime;

	public CurrentUserModelAdvice(CurrentUser currentUser, StoreTime storeTime) {
		this.currentUser = currentUser;
		this.storeTime = storeTime;
	}

	/**
	 * Populates the shell attributes for authenticated requests.
	 *
	 * @param model the view model to enrich
	 */
	@ModelAttribute
	public void shellAttributes(Model model) {
		if (!currentUser.isAuthenticated()) {
			return;
		}
		model.addAttribute("currentUserName", currentUser.fullName());
		model.addAttribute("currentUserRole", currentUser.role());
		model.addAttribute("isManager", currentUser.isManager());          // personnel-admin surfaces (People)
		model.addAttribute("isOperational", currentUser.isOperational());  // operational nav (manager + assistant)
		model.addAttribute("isSchedulable", currentUser.isSchedulable());  // self-service nav (any working staff)
		// A convenience default for the "Build & publish" nav link; the target page
		// resolves the real store-timezone month itself (store zone arrives with the
		// Org module in Step 6, so the system zone is a fine default for a link).
		model.addAttribute("currentMonth", storeTime.currentMonth(ZoneId.systemDefault()).toString());
	}
}
