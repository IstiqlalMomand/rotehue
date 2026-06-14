/*
 * RotaHue — sick_leave persistence (internal to the Sick & Coverage module).
 *
 * JdbcClient, because the period is a Postgres daterange (no native Hibernate mapping). The
 * no_overlapping_sick exclusion constraint (now status-aware, §V12/V13) guards overlaps at the
 * database — a conflicting insert raises a DataIntegrityViolation the service turns into a clean
 * 409. Reads expose the period as an inclusive [start, end] pair plus the lifecycle status.
 */
package com.rotahue.sickcoverage.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads and writes sick-leave records. */
@Repository
public class SickLeaveRepository {

	private static final String SELECT = """
			SELECT id, employee_id, lower(period) AS start_day, upper(period) - 1 AS end_day, status, decided_at
			FROM sick_leave
			""";

	private final JdbcClient jdbc;

	public SickLeaveRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Records sick leave over the inclusive [start, end] period as PENDING (reported, awaiting
	 * review — effect is applied immediately by the service, Option B).
	 *
	 * @return the new sick-leave id
	 */
	public UUID insert(UUID employeeId, LocalDate start, LocalDate end) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO sick_leave (id, employee_id, period, status, reported_at)
				VALUES (:id, :employeeId, daterange(:start, :end, '[]'), 'PENDING', now())
				""")
				.param("id", id)
				.param("employeeId", employeeId)
				.param("start", start)
				.param("end", end)
				.update();
		return id;
	}

	/**
	 * @param id the sick-leave id
	 * @return the leave (period as inclusive [start, end] + status), if it exists
	 */
	public Optional<SickLeaveRow> findById(UUID id) {
		return jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(SickLeaveRepository::map).optional();
	}

	/**
	 * @param employeeId the employee
	 * @return that employee's recent leaves (any status), newest first — for their status view
	 */
	public List<SickLeaveRow> findRecentByEmployeeId(UUID employeeId) {
		return jdbc.sql(SELECT + " WHERE employee_id = :employeeId ORDER BY lower(period) DESC LIMIT 12")
				.param("employeeId", employeeId)
				.query(SickLeaveRepository::map)
				.list();
	}

	/**
	 * @param employeeIds the store's employees
	 * @return their PENDING leaves, earliest first — the manager review queue
	 */
	public List<SickLeaveRow> findPendingByEmployees(Collection<UUID> employeeIds) {
		if (employeeIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql(SELECT + " WHERE employee_id IN (:ids) AND status = 'PENDING' ORDER BY lower(period)")
				.param("ids", employeeIds)
				.query(SickLeaveRepository::map)
				.list();
	}

	/** Shortens (or otherwise amends) a leave to the new inclusive [start, end] period. */
	public void amendPeriod(UUID id, LocalDate start, LocalDate end) {
		jdbc.sql("UPDATE sick_leave SET period = daterange(:start, :end, '[]') WHERE id = :id")
				.param("start", start)
				.param("end", end)
				.param("id", id)
				.update();
	}

	/** Sets the status without a review decision — e.g. an employee/manager correction → CANCELLED. */
	public void setStatus(UUID id, SickLeaveStatus status) {
		jdbc.sql("UPDATE sick_leave SET status = :status WHERE id = :id")
				.param("status", status.name())
				.param("id", id)
				.update();
	}

	/** Records a review decision (APPROVED / REJECTED) with who decided and when. */
	public void recordDecision(UUID id, SickLeaveStatus status, UUID deciderId, Instant at) {
		jdbc.sql("UPDATE sick_leave SET status = :status, decided_by = :by, decided_at = :at WHERE id = :id")
				.param("status", status.name())
				.param("by", deciderId)
				// The pg driver can't bind a bare Instant to timestamptz — hand it an OffsetDateTime.
				.param("at", at.atOffset(ZoneOffset.UTC))
				.param("id", id)
				.update();
	}

	private static SickLeaveRow map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
		// timestamptz reads as OffsetDateTime via the pg driver, not Instant directly.
		OffsetDateTime decidedAt = rs.getObject("decided_at", OffsetDateTime.class);
		return new SickLeaveRow(
				rs.getObject("id", UUID.class),
				rs.getObject("employee_id", UUID.class),
				rs.getObject("start_day", LocalDate.class),
				rs.getObject("end_day", LocalDate.class),
				SickLeaveStatus.valueOf(rs.getString("status")),
				decidedAt == null ? null : decidedAt.toInstant());
	}
}
