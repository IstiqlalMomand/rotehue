/*
 * RotaHue — login throttle test (Account spec Part 6: rate-limit login).
 *
 * Verifies the LoginRateLimitFilter bounces a client to /login?throttled once it exceeds the
 * configured number of login POSTs. It runs in its own context (a @TestPropertySource limit of 3,
 * which also gives this class a distinct context cache key) so the low limit can't bleed into other
 * tests — and so the default high test limit can't mask it here. All MockMvc requests share the
 * 127.0.0.1 client address, which is exactly the per-IP key the filter throttles on.
 */
package com.rotahue.identity;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.rotahue.TestcontainersConfiguration;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "rotahue.security.throttle.max-attempts=3")
class LoginThrottleTest {

	@Autowired
	private MockMvc mvc;

	@Test
	void tooManyLoginAttemptsFromOneClientAreThrottled() throws Exception {
		// The first three attempts (bad credentials) reach authentication and fail back to ?error.
		for (int i = 0; i < 3; i++) {
			mvc.perform(post("/login").with(csrf()).param("username", "nobody@maple.example").param("password", "wrong"))
					.andExpect(status().is3xxRedirection())
					.andExpect(redirectedUrl("/login?error"));
		}
		// The fourth is blocked by the throttle before authentication even runs.
		mvc.perform(post("/login").with(csrf()).param("username", "nobody@maple.example").param("password", "wrong"))
				.andExpect(redirectedUrl("/login?throttled"));
	}
}
