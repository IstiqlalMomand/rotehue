/*
 * RotaHue — set-password flow + auth-token spine integration test (Account spec Parts 1, 3, 6).
 *
 * Exercises the whole Step 1 spine against a real PostgreSQL (Testcontainers): an INVITED account
 * created with no password, an INVITE token issued, and the public /set-password page. It pins the
 * security-relevant behaviours the spec calls out:
 *   • an invited account cannot sign in until a password is set (status gate);
 *   • a live link renders the form, a bad link renders the dead-link state;
 *   • a weak password or a mismatch re-renders WITHOUT spending the link (it can be retried);
 *   • a strong password activates the account, lets the user sign in, and the link is single-use;
 *   • issuing a new token supersedes the old link, and an expired link is rejected.
 *
 * Shared-DB hygiene: each test gets a freshly-created invitee with a unique email, and @AfterEach
 * removes the user along with the audit + token rows it produced (audit_log has no cascade FK).
 */
package com.rotahue.identity;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.rotahue.TestcontainersConfiguration;
import com.rotahue.identity.domain.TokenPurpose;
import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev") // seeds the demo Maple St. store we attach the invitee to
@Import(TestcontainersConfiguration.class)
class SetPasswordFlowTest {

	private static final UUID MAPLE_STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final String STRONG_PASSWORD = "Maple-Street-42"; // ≥8 chars, not on the blocklist

	@Autowired
	private MockMvc mvc;
	@Autowired
	private UserRepository users;
	@Autowired
	private AuthTokens authTokens;
	@Autowired
	private JdbcClient jdbc;

	private UUID userId;
	private String email;
	private String inviteToken;

	@BeforeEach
	void invite() {
		userId = UUID.randomUUID();
		email = "invitee-" + userId + "@maple.example";
		users.save(User.invited(userId, MAPLE_STORE, email, Role.EMPLOYEE, "Invitee Test", true));
		inviteToken = authTokens.issue(userId, TokenPurpose.INVITE);
	}

	@AfterEach
	void cleanup() {
		// audit_log.actor_id is a no-cascade FK, so remove those rows before the user; auth_token
		// would cascade, but we delete it explicitly for clarity.
		jdbc.sql("DELETE FROM audit_log WHERE actor_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM auth_token WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM app_user WHERE id = :id").param("id", userId).update();
	}

	@Test
	void invitedUserCannotSignInUntilPasswordSet() throws Exception {
		// No password hash + INVITED status: authentication must fail regardless of what is typed.
		mvc.perform(formLogin().user(email).password("demo1234")).andExpect(unauthenticated());
	}

	@Test
	void liveInviteLinkShowsTheForm() throws Exception {
		mvc.perform(get("/set-password").param("token", inviteToken))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Set your password")));
	}

	@Test
	void unknownTokenShowsDeadLink() throws Exception {
		mvc.perform(get("/set-password").param("token", "not-a-real-token"))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Link expired")));
	}

	@Test
	void mismatchedConfirmationReRendersFormAndKeepsLink() throws Exception {
		mvc.perform(post("/set-password").with(csrf())
				.param("token", inviteToken)
				.param("password", STRONG_PASSWORD)
				.param("confirmPassword", "Different-Pass-9"))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("do not match")));
		// The link was never spent — it still validates.
		assertTrue(authTokens.validate(inviteToken).isPresent(), "a mismatch must not consume the link");
	}

	@Test
	void weakPasswordReRendersFormAndKeepsLink() throws Exception {
		mvc.perform(post("/set-password").with(csrf())
				.param("token", inviteToken)
				.param("password", "aB3$x")        // too short
				.param("confirmPassword", "aB3$x"))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("8 characters")));
		assertTrue(authTokens.validate(inviteToken).isPresent(), "a weak password must not consume the link");
	}

	@Test
	void strongPasswordActivatesAccountAndIsSingleUse() throws Exception {
		// 1. Setting a strong password redirects to the login page with a confirmation flag.
		mvc.perform(post("/set-password").with(csrf())
				.param("token", inviteToken)
				.param("password", STRONG_PASSWORD)
				.param("confirmPassword", STRONG_PASSWORD))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/login?passwordSet"));

		// 2. The account is now ACTIVE and can sign in with the new password.
		User saved = users.findById(userId).orElseThrow();
		assertEquals(AccountStatus.ACTIVE, saved.getStatus());
		mvc.perform(formLogin().user(email).password(STRONG_PASSWORD))
				.andExpect(authenticated().withRoles("EMPLOYEE"));

		// 3. The link is single-use: the same token no longer works.
		assertFalse(authTokens.validate(inviteToken).isPresent(), "a consumed link must not validate");
		mvc.perform(get("/set-password").param("token", inviteToken))
				.andExpect(content().string(containsString("Link expired")));
	}

	@Test
	void issuingANewInviteSupersedesTheOldLink() {
		String newer = authTokens.issue(userId, TokenPurpose.INVITE);
		assertFalse(authTokens.validate(inviteToken).isPresent(), "the superseded link must die");
		assertTrue(authTokens.validate(newer).isPresent(), "the newest link must work");
	}

	@Test
	void expiredLinkIsRejected() throws Exception {
		// Age every outstanding token for this user into the past, then it must no longer validate.
		jdbc.sql("UPDATE auth_token SET expires_at = now() - interval '1 hour' WHERE user_id = :id")
				.param("id", userId).update();
		assertFalse(authTokens.validate(inviteToken).isPresent(), "an expired link must not validate");
		mvc.perform(get("/set-password").param("token", inviteToken))
				.andExpect(content().string(containsString("Link expired")));
	}
}
