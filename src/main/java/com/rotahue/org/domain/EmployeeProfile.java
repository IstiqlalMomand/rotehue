/*
 * RotaHue — EmployeeProfile entity (maps the employee_profile table).
 *
 * The employment detail the Org module owns: an employee's monthly contract-hour target
 * (e.g. 60/85/120/140). Keyed by the user's id; the person's name/role live in the
 * Identity module's app_user, so the modules stay decoupled (§1.5).
 */
package com.rotahue.org.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One employee's contract-hours target. The auto-scheduler balances each employee toward
 * this figure (§3.5.3).
 */
@Entity
@Table(name = "employee_profile")
public class EmployeeProfile {

	@Id
	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "monthly_contract_hours", nullable = false)
	private int monthlyContractHours;

	protected EmployeeProfile() {
	}

	public EmployeeProfile(UUID userId, int monthlyContractHours) {
		this.userId = userId;
		this.monthlyContractHours = monthlyContractHours;
	}

	public UUID getUserId() {
		return userId;
	}

	public int getMonthlyContractHours() {
		return monthlyContractHours;
	}

	public void setMonthlyContractHours(int monthlyContractHours) {
		this.monthlyContractHours = monthlyContractHours;
	}
}
