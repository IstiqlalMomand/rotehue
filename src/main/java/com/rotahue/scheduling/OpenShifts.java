/*
 * RotaHue — Scheduling public API for coverage (UC8, UC11).
 *
 * The Sick & Coverage module owns the coverage WORKFLOW (sick leave, eligibility, volunteers,
 * notifications) but the shift is the Scheduling module's aggregate, so shift mutations live
 * here: vacate an employee's shifts to OPEN when they go sick, and fill an open shift with an
 * approved volunteer. Filling acquires a SELECT … FOR UPDATE lock and re-checks eligibility
 * inside it, so two managers (or a now-ineligible volunteer) can't race (HLD §3.7).
 */
package com.rotahue.scheduling;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.scheduling.domain.Schedule;
import com.rotahue.scheduling.domain.ScheduleRepository;
import com.rotahue.scheduling.domain.Shift;
import com.rotahue.scheduling.domain.ShiftRepository;
import com.rotahue.scheduling.domain.ShiftStatus;
import com.rotahue.shared.error.ConflictException;
import com.rotahue.shared.error.NotFoundException;
import com.rotahue.shared.readmodel.EligibilityQuery;

/**
 * Open-shift operations: vacate on sick leave, list, and fill.
 */
@Service
@Transactional(readOnly = true)
public class OpenShifts {

	private final ShiftRepository shifts;
	private final ScheduleRepository schedules;
	private final EligibilityQuery eligibility;
	private final JdbcClient jdbc;

	public OpenShifts(ShiftRepository shifts, ScheduleRepository schedules, EligibilityQuery eligibility,
			JdbcClient jdbc) {
		this.shifts = shifts;
		this.schedules = schedules;
		this.eligibility = eligibility;
		this.jdbc = jdbc;
	}

	/**
	 * Vacates the employee's published/filled shifts in {@code [from, to]} to OPEN (UC8) and
	 * returns them. Flushed so the read model immediately reflects the OPEN state in the same
	 * transaction (the caller then computes eligibility off it).
	 */
	@Transactional
	public List<OpenShiftInfo> vacateForSickLeave(UUID employeeId, LocalDate from, LocalDate to) {
		List<Shift> affected = shifts.findByEmployeeIdAndStatusInAndDayBetween(employeeId,
				List.of(ShiftStatus.PUBLISHED, ShiftStatus.FILLED), from, to);
		List<OpenShiftInfo> vacated = new ArrayList<>();
		for (Shift shift : affected) {
			UUID storeId = storeIdOf(shift);
			shift.vacateToOpen();
			vacated.add(toInfo(shift, storeId));
		}
		shifts.saveAll(affected);
		shifts.flush();
		return vacated;
	}

	/** @return the store's currently-open shifts (for the coverage boards) */
	public List<OpenShiftInfo> openShiftsInStore(UUID storeId) {
		return jdbc.sql("""
				SELECT sh.id, sh.day, sh.start_time, sh.end_time, sc.store_id, sh.original_employee_id
				FROM shift sh
				JOIN schedule sc ON sc.id = sh.schedule_id
				WHERE sc.store_id = :storeId AND sh.status = 'OPEN'
				ORDER BY sh.day, sh.start_time
				""")
				.param("storeId", storeId)
				.query(OpenShifts::mapInfo)
				.list();
	}

	/**
	 * @param shiftId the shift
	 * @return its details (regardless of status; callers check {@code status} as needed)
	 */
	public OpenShiftInfo openShift(UUID shiftId) {
		Shift shift = shifts.findById(shiftId)
				.orElseThrow(() -> new NotFoundException("Shift " + shiftId + " not found"));
		return toInfo(shift, storeIdOf(shift));
	}

	/**
	 * Fills an open shift with a volunteer, race-free (UC11): locks the row, re-checks the shift
	 * is still OPEN and the volunteer still eligible (UC11 ext 3a), then assigns → FILLED (🟩).
	 * Must run inside the caller's transaction so the lock is held until commit.
	 */
	@Transactional
	public void fillOpenShift(UUID shiftId, UUID volunteerId) {
		Shift shift = shifts.findByIdForUpdate(shiftId)
				.orElseThrow(() -> new NotFoundException("Shift " + shiftId + " not found"));
		if (shift.getStatus() != ShiftStatus.OPEN) {
			throw new ConflictException("This shift is no longer open.");
		}
		if (!eligibility.isAvailable(volunteerId, shift.getDay())) {
			throw new ConflictException("The volunteer is no longer eligible for that day.");
		}
		shift.assignTo(volunteerId);
		shifts.save(shift);
	}

	/**
	 * Reverts the shift vacated for one employee on one day, when that day is removed from their
	 * sick leave (sick-leave correction). Race-safe: locks the shift {@code FOR UPDATE} and acts on
	 * its CURRENT status, so a coverage approval landing at the same instant can't be lost —
	 *   • OPEN, unfilled → restored to the original employee (→ PUBLISHED, 🟩);
	 *   • FILLED         → left with the approved volunteer (never auto-reversed);
	 *   • CANCELLED      → left cancelled;
	 *   • no such shift  → nothing to do.
	 * The shift is found by {@code original_employee_id} (set when it was vacated), scoped to the
	 * store. Must run inside the caller's transaction so the lock is held until commit.
	 *
	 * @param employeeId the recovering employee (who vacated the shift)
	 * @param storeId    their store (cross-store isolation)
	 * @param day        the day being removed from the sick period
	 * @return what happened, for the caller to finish (withdraw volunteers, notify, audit)
	 */
	@Transactional
	public SickDayRevert revertVacatedDay(UUID employeeId, UUID storeId, LocalDate day) {
		Optional<UUID> vacated = jdbc.sql("""
				SELECT sh.id
				FROM shift sh
				JOIN schedule sc ON sc.id = sh.schedule_id
				WHERE sc.store_id = :storeId AND sh.original_employee_id = :employeeId AND sh.day = :day
				ORDER BY sh.id
				LIMIT 1
				""")
				.param("storeId", storeId)
				.param("employeeId", employeeId)
				.param("day", day)
				.query(UUID.class)
				.optional();
		if (vacated.isEmpty()) {
			return SickDayRevert.none(day); // the employee had no shift that day
		}
		Shift shift = shifts.findByIdForUpdate(vacated.get())
				.orElseThrow(() -> new NotFoundException("Shift " + vacated.get() + " not found"));
		return switch (shift.getStatus()) {
			case OPEN -> {
				shift.restoreToOriginal();
				shifts.save(shift);
				yield SickDayRevert.restored(shift.getId(), day);
			}
			case FILLED -> SickDayRevert.staysFilled(shift.getId(), day, shift.getEmployeeId());
			case CANCELLED -> SickDayRevert.staysCancelled(shift.getId(), day);
			default -> SickDayRevert.none(day); // already restored / never vacated — nothing to do
		};
	}

	private UUID storeIdOf(Shift shift) {
		return schedules.findById(shift.getScheduleId())
				.map(Schedule::getStoreId)
				.orElseThrow(() -> new NotFoundException("Schedule not found for shift " + shift.getId()));
	}

	private static OpenShiftInfo toInfo(Shift shift, UUID storeId) {
		return new OpenShiftInfo(shift.getId(), shift.getDay(), shift.getStartTime(), shift.getEndTime(), storeId,
				shift.getOriginalEmployeeId());
	}

	private static OpenShiftInfo mapInfo(ResultSet rs, int rowNum) throws SQLException {
		return new OpenShiftInfo(
				rs.getObject("id", UUID.class),
				rs.getObject("day", LocalDate.class),
				rs.getObject("start_time", LocalTime.class),
				rs.getObject("end_time", LocalTime.class),
				rs.getObject("store_id", UUID.class),
				rs.getObject("original_employee_id", UUID.class));
	}
}
