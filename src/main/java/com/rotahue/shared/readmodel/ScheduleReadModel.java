/*
 * RotaHue — schedule read model (the grid/calendar query side).
 *
 * One of the two consumers of the employee_day_status view (HLD §1.5, §2.5). It resolves the
 * effective colour of every (employee, day) in a date range with a single indexed read — the
 * path that must render the weekly grid in under 2 seconds (Performance NFR). Reads come from
 * the view, never the source tables, so the precedence rules live in exactly one place.
 *
 * Implemented with JdbcClient rather than a JPA @Entity (both are sanctioned by HLD §3.1.1)
 * because the view has no natural primary key; a thin SQL projection is the cleaner fit and
 * keeps Hibernate's `validate` mode free of a key-less view mapping.
 */
package com.rotahue.shared.readmodel;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Read-only access to resolved day statuses for rendering schedule views.
 */
@Repository
public class ScheduleReadModel {

	private final JdbcClient jdbc;

	public ScheduleReadModel(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Resolves the single effective status for each (employee, day) in a store over a date
	 * range — the data behind the manager's weekly grid. {@code DISTINCT ON (...) ORDER BY ...,
	 * precedence} collapses a contested day to its highest-priority status (§2.6); cells with
	 * no row are 🟨 Yellow and filled in by the caller (§2.1).
	 *
	 * @param storeId the store whose employees to include
	 * @param from    first day of the range (inclusive)
	 * @param to      last day of the range (inclusive)
	 * @return one {@link DayStatusView} per (employee, day) that carries a blocking status
	 */
	public List<DayStatusView> effectiveStatuses(UUID storeId, LocalDate from, LocalDate to) {
		return jdbc.sql("""
				SELECT DISTINCT ON (eds.employee_id, eds.day)
				       eds.employee_id, eds.day, eds.status, eds.shift_id, eds.start_time, eds.end_time
				FROM employee_day_status eds
				JOIN app_user u ON u.id = eds.employee_id
				WHERE u.store_id = :storeId
				  AND eds.day BETWEEN :from AND :to
				ORDER BY eds.employee_id, eds.day, eds.precedence
				""")
				.param("storeId", storeId)
				.param("from", from)
				.param("to", to)
				.query(ScheduleReadModel::map)
				.list();
	}

	/**
	 * Resolves one employee's own statuses for their personal calendar — like
	 * {@link #effectiveStatuses} but showing only <em>published</em> assignments. The view
	 * counts a DRAFT shift as Green (so the manager sees their work-in-progress), but an
	 * employee must not see an unpublished rota, so Green here comes only from
	 * {@code PUBLISHED}/{@code FILLED} shifts; the publication-independent blocks (🟪/🟦/🟥)
	 * still come straight from the read model.
	 *
	 * @param employeeId the employee
	 * @param from       first day (inclusive)
	 * @param to         last day (inclusive)
	 * @return one {@link DayStatusView} per day that carries a status (others are Yellow)
	 */
	public List<DayStatusView> publishedStatusesForEmployee(UUID employeeId, LocalDate from, LocalDate to) {
		return jdbc.sql("""
				SELECT DISTINCT ON (day) day, status, shift_id, start_time, end_time FROM (
				    SELECT e.day, e.status, e.shift_id, e.precedence, e.start_time, e.end_time
				    FROM employee_day_status e
				    WHERE e.employee_id = :employeeId AND e.day BETWEEN :from AND :to
				      AND e.status <> 'GREEN'
				    UNION ALL
				    SELECT sh.day, 'GREEN'::varchar(8), sh.id, 4, sh.start_time, sh.end_time
				    FROM shift sh
				    WHERE sh.employee_id = :employeeId AND sh.status IN ('PUBLISHED', 'FILLED')
				      AND sh.day BETWEEN :from AND :to
				) rows
				ORDER BY day, precedence
				""")
				.param("employeeId", employeeId)
				.param("from", from)
				.param("to", to)
				.query((rs, rowNum) -> new DayStatusView(employeeId,
						rs.getObject("day", LocalDate.class),
						DayStatus.valueOf(rs.getString("status")),
						rs.getObject("shift_id", UUID.class),
						rs.getObject("start_time", LocalTime.class),
						rs.getObject("end_time", LocalTime.class)))
				.list();
	}

	/**
	 * Every published (PUBLISHED/FILLED) assignment in a store over a date range, with shift times
	 * — the data behind "who is working with me" on the employee's read-only schedule (Feature 4).
	 * All rows are 🟩 Green; the caller resolves employee names and groups by day. Store-scoped, so
	 * an employee only ever sees coworkers from their own store.
	 *
	 * @param storeId the store
	 * @param from    first day (inclusive)
	 * @param to      last day (inclusive)
	 * @return one {@link DayStatusView} per published assignment in range
	 */
	public List<DayStatusView> publishedAssignmentsForStore(UUID storeId, LocalDate from, LocalDate to) {
		return jdbc.sql("""
				SELECT sh.employee_id, sh.day, sh.id AS shift_id, sh.start_time, sh.end_time
				FROM shift sh
				JOIN schedule sc ON sc.id = sh.schedule_id
				WHERE sc.store_id = :storeId
				  AND sh.status IN ('PUBLISHED', 'FILLED')
				  AND sh.employee_id IS NOT NULL
				  AND sh.day BETWEEN :from AND :to
				ORDER BY sh.day, sh.start_time
				""")
				.param("storeId", storeId)
				.param("from", from)
				.param("to", to)
				.query((rs, rowNum) -> new DayStatusView(
						rs.getObject("employee_id", UUID.class),
						rs.getObject("day", LocalDate.class),
						DayStatus.GREEN,
						rs.getObject("shift_id", UUID.class),
						rs.getObject("start_time", LocalTime.class),
						rs.getObject("end_time", LocalTime.class)))
				.list();
	}

	/**
	 * Store-wide effective statuses for the employee-facing weekly team grid (Feature 4): the same
	 * colours the manager sees — 🟪 sick / 🟦 holiday / 🟥 unavailable blocks plus 🟩 assignments —
	 * EXCEPT Green here comes only from PUBLISHED/FILLED shifts, never a manager's unpublished DRAFT
	 * (employees must never see a draft rota). One row per (employee, day) that carries a status; the
	 * rest are Yellow, filled in by the caller. Store-scoped, so an employee only sees their own store.
	 *
	 * @param storeId the store whose employees to include
	 * @param from    first day of the range (inclusive)
	 * @param to      last day of the range (inclusive)
	 * @return one {@link DayStatusView} per (employee, day) that carries a status
	 */
	public List<DayStatusView> publishedStatusesForStore(UUID storeId, LocalDate from, LocalDate to) {
		return jdbc.sql("""
				SELECT DISTINCT ON (employee_id, day) employee_id, day, status, shift_id, start_time, end_time FROM (
				    SELECT e.employee_id, e.day, e.status, e.shift_id, e.precedence, e.start_time, e.end_time
				    FROM employee_day_status e
				    JOIN app_user u ON u.id = e.employee_id
				    WHERE u.store_id = :storeId AND e.day BETWEEN :from AND :to
				      AND e.status <> 'GREEN'
				    UNION ALL
				    SELECT sh.employee_id, sh.day, 'GREEN'::varchar(8), sh.id, 4, sh.start_time, sh.end_time
				    FROM shift sh
				    JOIN schedule sc ON sc.id = sh.schedule_id
				    WHERE sc.store_id = :storeId AND sh.status IN ('PUBLISHED', 'FILLED')
				      AND sh.employee_id IS NOT NULL AND sh.day BETWEEN :from AND :to
				) rows
				ORDER BY employee_id, day, precedence
				""")
				.param("storeId", storeId)
				.param("from", from)
				.param("to", to)
				.query(ScheduleReadModel::map)
				.list();
	}

	private static DayStatusView map(ResultSet rs, int rowNum) throws SQLException {
		return new DayStatusView(
				rs.getObject("employee_id", UUID.class),
				rs.getObject("day", LocalDate.class),
				DayStatus.valueOf(rs.getString("status")),
				rs.getObject("shift_id", UUID.class),
				rs.getObject("start_time", LocalTime.class),
				rs.getObject("end_time", LocalTime.class));
	}
}
