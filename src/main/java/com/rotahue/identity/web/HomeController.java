/*
 * RotaHue — post-login landing controller.
 *
 * Per §4.1 the root path is the single sign-in destination that sends managers and
 * employees to their different home screens. Until those screens exist (manager grid &
 * employee calendar = Step 7) this renders an interim landing inside the app shell; once
 * the role homes are built, "/" becomes a pure role-based redirect.
 *
 * The signed-in user's name/role/manager-flag are supplied to the view by
 * CurrentUserModelAdvice, so this controller needs no model wiring of its own.
 */
package com.rotahue.identity.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the role-aware home landing at {@code /}.
 */
@Controller
public class HomeController {

	/**
	 * @return the interim home view, rendered within the app shell
	 */
	@GetMapping("/")
	public String home() {
		return "home";
	}
}
