/*
 * RotaHue — holiday_request persistence (internal to the Holiday module).
 *
 * Uses JdbcClient rather than JPA because the period is a Postgres daterange (no native
 * Hibernate mapping). Inclusive [start, end] dates are converted to the canonical half-open
 * daterange with daterange(:start, :end, '[]'); reads expose them back as start = lower,
 * end = upper - 1. Overlap detection uses the && range operator (the same the §2.4.2
 * exclusion constraint enforces for approved holidays).
 */
package com.rotahue.holiday.domain;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes holiday requests.
 */
@Repository
public class HolidayRequestRepository {

	private static final String SELECT = """
			SELECT id, employee_id, year, lower(period) AS start_date, (upper(period) - 1) AS end_date,
			       status, decided_at
			FROM holiday_request
			""";

	private final JdbcClient jdbc;

	public HolidayRequestRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Inserts a request for the inclusive [start, end] period, returning its id. */
	public UUID insert(UUID employeeId, int year, LocalDate start, LocalDate end, HolidayStatus status) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO holiday_request (id, employee_id, year, period, status, submitted_at)
				VALUES (:id, :employeeId, :year, daterange(:start, :end, '[]'), :status, now())
				""")
				.param("id", id)
				.param("employeeId", employeeId)
				.param("year", year)
				.param("start", start)
				.param("end", end)
				.param("status", status.name())
				.update();
		return id;
	}

	public Optional<HolidayRequestRow> findById(UUID id) {
		return jdbc.sql(SELECT + " WHERE id = :id").param("id", id)
				.query(HolidayRequestRepository::map).optional();
	}

	/** All requests for an employee in a year, ordered by start date (the planner list). */
	public List<HolidayRequestRow> findByEmployeeAndYear(UUID employeeId, int year) {
		return jdbc.sql(SELECT + " WHERE employee_id = :employeeId AND year = :year ORDER BY lower(period)")
				.param("employeeId", employeeId).param("year", year)
				.query(HolidayRequestRepository::map).list();
	}

	/** Requests in a year with any of the given statuses — used for the annual-days aggregate. */
	public List<HolidayRequestRow> findByEmployeeYearAndStatuses(UUID employeeId, int year, Collection<String> statuses) {
		return jdbc.sql(SELECT + " WHERE employee_id = :employeeId AND year = :year AND status IN (:statuses)")
				.param("employeeId", employeeId).param("year", year).param("statuses", statuses)
				.query(HolidayRequestRepository::map).list();
	}

	/** Pending requests for a set of employees — the manager's holiday queue, oldest first. */
	public List<HolidayRequestRow> findPendingByEmployees(Collection<UUID> employeeIds) {
		if (employeeIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql(SELECT + " WHERE employee_id IN (:employeeIds) AND status = 'PENDING' ORDER BY submitted_at")
				.param("employeeIds", employeeIds)
				.query(HolidayRequestRepository::map).list();
	}

	public void updateStatus(UUID id, HolidayStatus status, UUID decidedBy) {
		jdbc.sql("UPDATE holiday_request SET status = :status, decided_by = :decidedBy, decided_at = now() WHERE id = :id")
				.param("status", status.name()).param("decidedBy", decidedBy).param("id", id)
				.update();
	}

	/** Deletes a request — used when an employee withdraws a still-pending one (Feature 3). */
	public void delete(UUID id) {
		jdbc.sql("DELETE FROM holiday_request WHERE id = :id").param("id", id).update();
	}

	/** True if the inclusive [start, end] period overlaps any non-rejected request for the employee. */
	public boolean overlapsExisting(UUID employeeId, LocalDate start, LocalDate end) {
		Long count = jdbc.sql("""
				SELECT count(*) FROM holiday_request
				WHERE employee_id = :employeeId AND status <> 'REJECTED'
				  AND period && daterange(:start, :end, '[]')
				""")
				.param("employeeId", employeeId).param("start", start).param("end", end)
				.query(Long.class).single();
		return count != null && count > 0;
	}

	private static HolidayRequestRow map(ResultSet rs, int rowNum) throws SQLException {
		// timestamptz → OffsetDateTime (the pg driver doesn't convert it straight to Instant),
		// then to the Instant the row carries; null while still PENDING.
		OffsetDateTime decidedAt = rs.getObject("decided_at", OffsetDateTime.class);
		return new HolidayRequestRow(
				rs.getObject("id", UUID.class),
				rs.getObject("employee_id", UUID.class),
				rs.getInt("year"),
				rs.getObject("start_date", LocalDate.class),
				rs.getObject("end_date", LocalDate.class),
				HolidayStatus.valueOf(rs.getString("status")),
				decidedAt == null ? null : decidedAt.toInstant());
	}
}
