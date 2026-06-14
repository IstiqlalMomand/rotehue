/*
 * RotaHue — coverage eligibility query (the second consumer of the read model).
 *
 * Computes who may be offered an open shift. Because Yellow is the absence of any
 * blocking row, eligibility is a clean set difference expressed as a NOT EXISTS
 * against the employee_day_status view (HLD §2.5): eligible = active store employees
 * who are 🟨 Not-scheduled that day, i.e. not assigned 🟩, unavailable 🟥, on holiday
 * 🟦 or sick 🟪. This keeps coverage notifications targeted (UC9, Notification NFR).
 */
package com.rotahue.shared.readmodel;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Read-only eligibility checks for open-shift coverage.
 */
@Repository
public class EligibilityQuery {

	private final JdbcClient jdbc;

	public EligibilityQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * The coverage pool for a given day: active employees of the store whose effective
	 * colour is Yellow (no blocking row in the view) — UC9.
	 *
	 * @param storeId the store needing coverage
	 * @param day     the day the open shift falls on
	 * @return ids of every eligible employee (possibly empty → notify the manager only, UC9 ext 2a)
	 */
	public List<UUID> eligibleEmployees(UUID storeId, LocalDate day) {
		return jdbc.sql("""
				SELECT u.id
				FROM app_user u
				WHERE u.store_id = :storeId
				  AND u.schedulable = true
				  AND u.active = true
				  AND NOT EXISTS (SELECT 1 FROM employee_day_status e
				                  WHERE e.employee_id = u.id AND e.day = :day)
				ORDER BY u.id
				""")
				.param("storeId", storeId)
				.param("day", day)
				.query((rs, rowNum) -> rs.getObject("id", UUID.class))
				.list();
	}

	/**
	 * Single-employee re-check used when a volunteer applies (UC10 ext 3a) and again,
	 * under a row lock, when the manager approves cover (UC11 ext 3a).
	 *
	 * @param employeeId the candidate
	 * @param day        the open shift's day
	 * @return {@code true} iff the employee is still 🟨 Yellow (eligible) on that day
	 */
	public boolean isAvailable(UUID employeeId, LocalDate day) {
		Boolean available = jdbc.sql("""
				SELECT NOT EXISTS (SELECT 1 FROM employee_day_status e
				                   WHERE e.employee_id = :employeeId AND e.day = :day)
				""")
				.param("employeeId", employeeId)
				.param("day", day)
				.query(Boolean.class)
				.single();
		return Boolean.TRUE.equals(available);
	}
}
