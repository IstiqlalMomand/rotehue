/*
 * RotaHue — login page controller.
 *
 * Serves the GET /login view. The POST /login that actually authenticates is handled by
 * Spring Security's filter chain (SecurityConfig), not by a controller method.
 */
package com.rotahue.identity.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Renders the sign-in page.
 */
@Controller
public class LoginController {

	/**
	 * @return the login view; Spring Security adds {@code ?error} / {@code ?logout} query
	 *         params that the template surfaces as messages
	 */
	@GetMapping("/login")
	public String login() {
		return "login";
	}
}
