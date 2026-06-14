/*
 * RotaHue — global exception translation.
 *
 * The one place that maps exceptions to a uniform error shape with the correct HTTP
 * status (HLD §1.6 — distinguishes validation, conflict, not-found, forbidden). It is
 * the application-wide SAFETY NET: it returns an RFC 7807 ProblemDetail for known
 * failures and lets unexpected ones fall through to Spring Boot's default error page.
 *
 * Note on the rich HTMX UX: the per-action experience the design calls for — re-render
 * the affected fragment from current server state on an optimistic-lock conflict, show
 * inline field errors on a form (§3.8, §4.3) — is implemented in the individual
 * controllers (Steps 8–11). This handler is the consistent fallback beneath them.
 */
package com.rotahue.shared.error;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates expected exceptions into {@link ProblemDetail} responses.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	/**
	 * Maps a domain failure to its HTTP status via the semantic {@link DomainException.Type},
	 * keeping HTTP knowledge out of the modules themselves.
	 */
	@ExceptionHandler(DomainException.class)
	public ResponseEntity<ProblemDetail> handleDomain(DomainException ex) {
		HttpStatus status = switch (ex.type()) {
			case NOT_FOUND -> HttpStatus.NOT_FOUND;
			case CONFLICT -> HttpStatus.CONFLICT;
			case FORBIDDEN -> HttpStatus.FORBIDDEN;
			case BUSINESS_RULE -> HttpStatus.UNPROCESSABLE_ENTITY;
		};
		return problem(status, ex.getMessage());
	}

	/**
	 * A stale write lost the optimistic-lock race (§2.4.4). The user should reload and
	 * retry; controllers that serve fragments re-render from current state instead (§4.3).
	 */
	@ExceptionHandler(OptimisticLockingFailureException.class)
	public ResponseEntity<ProblemDetail> handleOptimisticLock(OptimisticLockingFailureException ex) {
		log.debug("Optimistic-lock conflict", ex);
		return problem(HttpStatus.CONFLICT, "This record was changed by someone else. Reload and try again.");
	}

	/**
	 * A database integrity rule fired — a unique key, a range exclusion constraint, or
	 * the shift-assignment guard trigger (§2.4). These are genuine state conflicts.
	 */
	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ProblemDetail> handleDataIntegrity(DataIntegrityViolationException ex) {
		log.debug("Data-integrity violation", ex);
		return problem(HttpStatus.CONFLICT, "That action conflicts with an existing record.");
	}

	/** Bean Validation failures on an {@code @Valid} request body / form object. */
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
		ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, "Validation failed.");
		pd.setTitle("Validation failed");
		Map<String, String> errors = new LinkedHashMap<>();
		for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
			errors.put(fe.getField(), fe.getDefaultMessage());
		}
		// Field-level detail so a form can show messages next to each input (§4.3).
		pd.setProperty("errors", errors);
		return ResponseEntity.unprocessableEntity().body(pd);
	}

	/** Bean Validation failures on {@code @Validated} method parameters. */
	@ExceptionHandler(ConstraintViolationException.class)
	public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
		return problem(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
	}

	private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
		ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
		pd.setTitle(status.getReasonPhrase());
		return ResponseEntity.status(status).body(pd);
	}
}
