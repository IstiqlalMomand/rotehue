/*
 * RotaHue — Scheduling application service (UC6, UC7).
 *
 * Orchestrates the three commands the module owns (§3.2.5): GenerateDraft builds the engine's
 * input from the read model + Org config and persists the result as DRAFT shifts (never
 * auto-published, UC6); FinalizeShiftTimes sets exact times validated against the configured
 * shift-length band (UC7 ext 4a); Publish flips the whole month DRAFT → PUBLISHED atomically
 * (UC7 minimal guarantee), guarded by the optimistic-lock version (§2.4.4). Every command is
 * audited in the same transaction.
 */
package com.rotahue.scheduling.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.audit.AuditService;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.notifications.NotificationOutbox;
import com.rotahue.org.EmployeeContracts;
import com.rotahue.org.SchedulerConfigView;
import com.rotahue.org.SchedulerSettings;
import com.rotahue.org.StaffingTargets;
import com.rotahue.org.StoreClosures;
import com.rotahue.scheduling.application.BuildScheduleView.DeviationRow;
import com.rotahue.scheduling.application.BuildScheduleView.ShiftRow;
import com.rotahue.scheduling.application.BuildScheduleView.UnderstaffedRow;
import com.rotahue.scheduling.domain.Schedule;
import com.rotahue.scheduling.domain.ScheduleRepository;
import com.rotahue.scheduling.domain.SchedulingEnginePort;
import com.rotahue.scheduling.domain.SchedulingInput;
import com.rotahue.scheduling.domain.SchedulingInput.EmployeeInput;
import com.rotahue.scheduling.domain.SchedulingResult;
import com.rotahue.scheduling.domain.Shift;
import com.rotahue.scheduling.domain.ShiftRepository;
import com.rotahue.scheduling.domain.ShiftStatus;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.error.ConflictException;
import com.rotahue.shared.error.ForbiddenException;
import com.rotahue.shared.error.NotFoundException;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.ScheduleReadModel;

/**
 * Generates, finalises, and publishes monthly schedules.
 */
@Service
@Transactional(readOnly = true)
public class SchedulingService {

	private final ScheduleRepository schedules;
	private final ShiftRepository shifts;
	private final SchedulingEnginePort engine;
	private final SchedulerSettings settings;
	private final StaffingTargets staffingTargets;
	private final StoreClosures storeClosures;
	private final EmployeeContracts contracts;
	private final Employees employees;
	private final ScheduleReadModel readModel;
	private final NotificationOutbox outbox;
	private final AuditService audit;
	private final Clock clock;

	public SchedulingService(ScheduleRepository schedules, ShiftRepository shifts, SchedulingEnginePort engine,
			SchedulerSettings settings, StaffingTargets staffingTargets, StoreClosures storeClosures,
			EmployeeContracts contracts, Employees employees, ScheduleReadModel readModel, NotificationOutbox outbox,
			AuditService audit, Clock clock) {
		this.schedules = schedules;
		this.shifts = shifts;
		this.engine = engine;
		this.settings = settings;
		this.staffingTargets = staffingTargets;
		this.storeClosures = storeClosures;
		this.contracts = contracts;
		this.employees = employees;
		this.readModel = readModel;
		this.outbox = outbox;
		this.audit = audit;
		this.clock = clock;
	}

	/**
	 * Generates (or regenerates) a DRAFT schedule for the month — never auto-published (UC6).
	 */
	@Transactional
	public void generateDraft(UUID storeId, UUID managerId, YearMonth month) {
		LocalDate monthStart = month.atDay(1);
		LocalDate monthEnd = month.atEndOfMonth();

		Schedule schedule = schedules.findByStoreIdAndPeriodMonth(storeId, monthStart).orElse(null);
		if (schedule != null && !schedule.isDraft()) {
			throw new BusinessRuleException(
					"This month has published shifts — regenerate isn't available; edit by hand or clear the draft.");
		}
		if (schedule == null) {
			schedule = Schedule.draft(UUID.randomUUID(), storeId, monthStart);
		}

		SchedulerConfigView cfg = settings.forStore(storeId);
		List<EmployeeSummary> roster = employees.activeEmployees(storeId);
		Map<UUID, Integer> contractHours = contracts.monthlyContractHours(idsOf(roster));
		Map<UUID, Set<LocalDate>> blocked = blockedDays(storeId, monthStart, monthEnd);

		List<EmployeeInput> employeeInputs = roster.stream()
				.map(e -> new EmployeeInput(e.id(),
						targetShifts(contractHours.getOrDefault(e.id(), 0), cfg.nominalShiftHours()),
						blocked.getOrDefault(e.id(), Set.of())))
				.toList();
		SchedulingInput input = new SchedulingInput(month,
				requiredHeadcountsRespectingClosures(storeId, monthStart, monthEnd),
				employeeInputs, cfg.fairnessTolerancePct().doubleValue());

		SchedulingResult result = engine.generate(input);

		// Persist as a DRAFT: replace any prior draft shifts (delete-then-insert in one tx).
		schedules.save(schedule);
		List<Shift> existing = shifts.findByScheduleId(schedule.getId());
		if (!existing.isEmpty()) {
			shifts.deleteAll(existing);
			shifts.flush(); // force the deletes before the inserts so the unique key is free
		}
		UUID scheduleId = schedule.getId();
		BigDecimal nominal = cfg.nominalShiftHours();
		// Default the suggestion's times to a sensible store-day window (09:00 + the nominal length) so a
		// freshly generated month reads "09:00–17:00", not "time not set" — the manager tweaks any cell
		// from the grid. A finalise (UC7) still overrides these per shift.
		LocalTime defaultStart = LocalTime.of(9, 0);
		long shiftMinutes = nominal.multiply(BigDecimal.valueOf(60)).setScale(0, RoundingMode.HALF_UP).longValueExact();
		LocalTime defaultEnd = (shiftMinutes > 0) ? defaultStart.plusMinutes(shiftMinutes) : null;
		shifts.saveAll(result.assignments().stream()
				.map(a -> {
					Shift s = Shift.draftAssignment(UUID.randomUUID(), scheduleId, a.employeeId(), a.day(), nominal);
					if (defaultEnd != null) {
						s.finalizeTimes(defaultStart, defaultEnd, nominal);
					}
					return s;
				})
				.toList());
		schedule.markGenerated(Instant.now(clock));
		schedules.save(schedule);

		audit.record(managerId, "SCHEDULE_DRAFT_GENERATED", "Schedule", scheduleId,
				Map.of("month", month.toString(),
						"shifts", String.valueOf(result.assignments().size()),
						"understaffedDays", String.valueOf(result.understaffedDays().size())));
	}

	/**
	 * Sets a shift's exact times after validating the configured shift-length band (UC7 ext 4a).
	 *
	 * @return the re-rendered row for the finalise editor
	 */
	@Transactional
	public ShiftRow finalizeShiftTimes(UUID shiftId, UUID managerId, UUID storeId, LocalTime start, LocalTime end) {
		Shift shift = shifts.findById(shiftId)
				.orElseThrow(() -> new NotFoundException("Shift " + shiftId + " not found"));
		Schedule schedule = schedules.findById(shift.getScheduleId())
				.orElseThrow(() -> new NotFoundException("Schedule not found"));
		if (!schedule.getStoreId().equals(storeId)) {
			throw new ForbiddenException("That shift is not in your store.");
		}
		if (start == null || end == null || !end.isAfter(start)) {
			throw new BusinessRuleException("The end time must be after the start time.");
		}
		SchedulerConfigView cfg = settings.forStore(storeId);
		BigDecimal hours = hoursBetween(start, end);
		if (hours.compareTo(cfg.minShiftHours()) < 0 || hours.compareTo(cfg.maxShiftHours()) > 0) {
			throw new BusinessRuleException(
					"A shift must be between " + cfg.minShiftHours() + " and " + cfg.maxShiftHours() + " hours.");
		}
		// A change to an ALREADY-PUBLISHED shift is live: record before/after for disputes and notify
		// the affected employee. A draft edit stays silent until its range is published (Part 1).
		boolean wasPublished = shift.getStatus() == ShiftStatus.PUBLISHED;
		String before = (shift.getStartTime() == null) ? "not set"
				: shift.getStartTime() + "–" + shift.getEndTime();
		shift.finalizeTimes(start, end, hours);
		shifts.save(shift);
		if (wasPublished) {
			audit.record(managerId, "SHIFT_TIME_CHANGED", "Shift", shiftId, Map.of(
					"day", shift.getDay().toString(), "before", before, "after", start + "–" + end));
			if (shift.getEmployeeId() != null) {
				outbox.enqueue(shift.getEmployeeId(), "SHIFT_CHANGED", "IN_APP", shiftId,
						"shiftchanged:" + shiftId + ":" + start + "-" + end,
						Map.of("day", shift.getDay().toString(), "time", start + "–" + end));
			}
		} else {
			audit.record(managerId, "SHIFT_TIME_FINALIZED", "Shift", shiftId,
					Map.of("day", shift.getDay().toString(), "start", start.toString(), "end", end.toString()));
		}
		return toShiftRow(shift, names(storeId));
	}

	/**
	 * Reads a single shift as a row — used to re-render it (e.g. after a validation error).
	 *
	 * @param shiftId the shift
	 * @param storeId the acting manager's store (for the ownership check)
	 * @return the row view
	 */
	public ShiftRow shiftRow(UUID shiftId, UUID storeId) {
		Shift shift = shifts.findById(shiftId)
				.orElseThrow(() -> new NotFoundException("Shift " + shiftId + " not found"));
		Schedule schedule = schedules.findById(shift.getScheduleId())
				.orElseThrow(() -> new NotFoundException("Schedule not found"));
		if (!schedule.getStoreId().equals(storeId)) {
			throw new ForbiddenException("That shift is not in your store.");
		}
		return toShiftRow(shift, names(storeId));
	}

	/**
	 * Publishes the month atomically: schedule + all its draft shifts flip to PUBLISHED, or
	 * nothing does (UC7 minimal guarantee). The optimistic-lock version catches stale writes.
	 */
	@Transactional
	public void publish(UUID storeId, UUID managerId, YearMonth month) {
		publishRange(storeId, managerId, month.atDay(1), month.atEndOfMonth());
	}

	/**
	 * Commits the month's draft to the weekly grid (spec "Send to Weekly Grid"): a manager-internal
	 * checkpoint — it does NOT release to employees and sends no notifications. Audited so the moment
	 * the build workspace handed off to the operational grid is on record (acceptance criteria).
	 */
	@Transactional
	public void sendToGrid(UUID storeId, UUID managerId, YearMonth month) {
		Schedule schedule = schedules.findByStoreIdAndPeriodMonth(storeId, month.atDay(1))
				.orElseThrow(() -> new BusinessRuleException("Generate or build a draft before sending it to the grid."));
		schedule.sendToGrid(Instant.now(clock)); // tracked commit gate — distinguishes workspace from on-grid
		schedules.save(schedule);
		audit.record(managerId, "SCHEDULE_SENT_TO_GRID", "Schedule", schedule.getId(),
				Map.of("month", month.toString()));
	}

	/**
	 * Publishes the DRAFT shifts whose day falls in [from, to], atomically — all-or-nothing within
	 * the chosen scope (the unit is the range, not the whole month; scoped publishing). Partial
	 * publish is supported: a month can have early weeks PUBLISHED (live to staff) while later weeks
	 * stay DRAFT (hidden by the employee read model). Each affected employee is notified ONCE per
	 * publish about their newly-released range (batched). The per-shift optimistic-lock version
	 * catches a concurrent edit — no lost updates — and the assignment trigger backstops a now-blocked
	 * employee, rolling the whole publish back (atomic).
	 */
	@Transactional
	public void publishRange(UUID storeId, UUID managerId, LocalDate from, LocalDate to) {
		if (from == null || to == null || to.isBefore(from)) {
			throw new BusinessRuleException("Choose a valid range to publish.");
		}
		List<Shift> toPublish = new ArrayList<>();
		UUID auditScheduleId = null;
		for (YearMonth ym = YearMonth.from(from); !ym.isAfter(YearMonth.from(to)); ym = ym.plusMonths(1)) {
			Schedule schedule = schedules.findByStoreIdAndPeriodMonth(storeId, ym.atDay(1)).orElse(null);
			if (schedule == null) {
				continue;
			}
			List<Shift> drafts = shifts.findByScheduleId(schedule.getId()).stream()
					.filter(s -> s.getStatus() == ShiftStatus.DRAFT
							&& !s.getDay().isBefore(from) && !s.getDay().isAfter(to))
					.toList();
			if (drafts.isEmpty()) {
				continue;
			}
			drafts.forEach(Shift::publish);
			if (schedule.isDraft()) {
				schedule.publish(Instant.now(clock)); // first publish marks the month as having live content
				schedules.save(schedule);
			}
			toPublish.addAll(drafts);
			auditScheduleId = schedule.getId();
		}
		if (toPublish.isEmpty()) {
			throw new BusinessRuleException("There are no draft shifts to publish in that range.");
		}
		try {
			shifts.saveAll(toPublish);
			shifts.flush(); // surface the trigger (e.g. a now-sick employee) before we notify anyone
		} catch (DataIntegrityViolationException e) {
			throw new ConflictException("Can't publish — someone is now unavailable on a day in this range. "
					+ "Fix the affected cell and try again.");
		}
		audit.record(managerId, "SCHEDULE_PUBLISHED", "Schedule", auditScheduleId,
				Map.of("from", from.toString(), "to", to.toString(), "shifts", String.valueOf(toPublish.size())));
		// Batched: one notification per affected employee for their newly-published range.
		toPublish.stream().map(Shift::getEmployeeId).filter(Objects::nonNull).distinct().forEach(empId ->
				outbox.enqueue(empId, "SCHEDULE_PUBLISHED", "IN_APP", null,
						"published:" + from + ":" + to + ":" + empId,
						Map.of("from", from.toString(), "to", to.toString())));
	}

	/**
	 * Manually assigns a shift to an empty (🟨) cell from the grid — the human editing the draft
	 * (UC6: the engine only suggests). The first manual assignment in a month creates its DRAFT
	 * schedule, so a manager can build the month entirely by hand without ever running the engine.
	 * The shift is created with the store's nominal hours and no exact times yet ("time not set"),
	 * to be finalised later. Blocked days (🟥/🟦/🟪 or a store closure) and double-booking are
	 * rejected with a clear message; the DB trigger + UNIQUE key are the backstop against races.
	 */
	@Transactional
	public void assignShift(UUID storeId, UUID managerId, UUID employeeId, LocalDate day) {
		YearMonth month = YearMonth.from(day);
		// Find or open the month's schedule. A NEW shift is always DRAFT (silent) — even on an
		// already-published month — and goes live to staff only when its range is next published.
		Schedule schedule = schedules.findByStoreIdAndPeriodMonth(storeId, month.atDay(1))
				.orElseGet(() -> schedules.save(Schedule.draft(UUID.randomUUID(), storeId, month.atDay(1))));
		if (storeClosures.closedDays(storeId, day, day).contains(day)) {
			throw new BusinessRuleException("The store is closed that day, so no one can be assigned.");
		}
		DayStatus blocking = blockingStatusFor(storeId, employeeId, day);
		if (blocking != null) {
			throw new BusinessRuleException("Can't assign — the employee is " + reasonFor(blocking) + " that day.");
		}
		BigDecimal nominal = settings.forStore(storeId).nominalShiftHours();
		try {
			shifts.saveAndFlush(Shift.draftAssignment(UUID.randomUUID(), schedule.getId(), employeeId, day, nominal));
		} catch (DataIntegrityViolationException e) {
			// The trigger/UNIQUE caught a block or a double-book that slipped past the pre-check (a race).
			throw new ConflictException("That cell is no longer free to assign.");
		}
		audit.record(managerId, "SHIFT_ASSIGNED", "Schedule", schedule.getId(),
				Map.of("employee", employeeId.toString(), "day", day.toString()));
	}

	/** Removes a manually- or engine-placed shift from a DRAFT, returning the cell to 🟨. */
	@Transactional
	public void unassignShift(UUID shiftId, UUID managerId, UUID storeId) {
		Shift shift = shifts.findById(shiftId)
				.orElseThrow(() -> new NotFoundException("Shift " + shiftId + " not found"));
		Schedule schedule = schedules.findById(shift.getScheduleId())
				.orElseThrow(() -> new NotFoundException("Schedule not found"));
		if (!schedule.getStoreId().equals(storeId)) {
			throw new ForbiddenException("That shift is not in your store.");
		}
		// Published shifts are editable too (Part 1): removing a LIVE shift notifies the employee and
		// is audited with the fact it was already communicated. A draft removal stays silent.
		boolean wasPublished = shift.getStatus() == ShiftStatus.PUBLISHED;
		UUID employeeId = shift.getEmployeeId();
		LocalDate day = shift.getDay();
		shifts.delete(shift);
		audit.record(managerId, "SHIFT_UNASSIGNED", "Schedule", schedule.getId(),
				Map.of("employee", String.valueOf(employeeId), "day", day.toString(),
						"wasPublished", String.valueOf(wasPublished)));
		if (wasPublished && employeeId != null) {
			// related_shift_id stays NULL — the shift is being deleted (its FK would cascade the row away).
			outbox.enqueue(employeeId, "SHIFT_REMOVED", "IN_APP", null,
					"shiftremoved:" + shift.getId() + ":" + employeeId, Map.of("day", day.toString()));
		}
	}

	/** Empties a DRAFT (e.g. before building by hand); published months are untouched. */
	@Transactional
	public void clearDraft(UUID storeId, UUID managerId, YearMonth month) {
		Schedule schedule = schedules.findByStoreIdAndPeriodMonth(storeId, month.atDay(1)).orElse(null);
		if (schedule == null) {
			return; // nothing to clear
		}
		// Clear only the DRAFT shifts; already-published (live) shifts are left in place.
		List<Shift> drafts = shifts.findByScheduleId(schedule.getId()).stream()
				.filter(s -> s.getStatus() == ShiftStatus.DRAFT)
				.toList();
		shifts.deleteAll(drafts);
		audit.record(managerId, "SCHEDULE_DRAFT_CLEARED", "Schedule", schedule.getId(),
				Map.of("month", month.toString(), "removed", String.valueOf(drafts.size())));
	}

	/** @return the month's schedule status, or empty if no schedule exists yet (for the grid banner) */
	public Optional<com.rotahue.scheduling.domain.ScheduleStatus> scheduleStatus(UUID storeId, YearMonth month) {
		return schedules.findByStoreIdAndPeriodMonth(storeId, month.atDay(1)).map(Schedule::getStatus);
	}

	/** @return the ids of PUBLISHED (live, staff-visible) shifts in [from, to] — may span months */
	public Set<UUID> publishedShiftIdsInRange(UUID storeId, LocalDate from, LocalDate to) {
		Set<UUID> ids = new HashSet<>();
		for (YearMonth ym = YearMonth.from(from); !ym.isAfter(YearMonth.from(to)); ym = ym.plusMonths(1)) {
			Schedule schedule = schedules.findByStoreIdAndPeriodMonth(storeId, ym.atDay(1)).orElse(null);
			if (schedule == null) {
				continue;
			}
			shifts.findByScheduleId(schedule.getId()).stream()
					.filter(s -> s.getStatus() == ShiftStatus.PUBLISHED
							&& !s.getDay().isBefore(from) && !s.getDay().isAfter(to))
					.forEach(s -> ids.add(s.getId()));
		}
		return ids;
	}

	/** The Build &amp; Publish view: status + recomputed understaffed/deviation panels + shifts. */
	public BuildScheduleView buildView(UUID storeId, YearMonth month) {
		LocalDate monthStart = month.atDay(1);
		LocalDate monthEnd = month.atEndOfMonth();
		Schedule schedule = schedules.findByStoreIdAndPeriodMonth(storeId, monthStart).orElse(null);
		if (schedule == null) {
			return BuildScheduleView.notGenerated(month);
		}
		Map<UUID, String> names = names(storeId);
		List<Shift> assigned = shifts.findByScheduleId(schedule.getId()).stream()
				.filter(s -> s.getEmployeeId() != null && s.getStatus() != ShiftStatus.CANCELLED)
				.toList();

		Map<LocalDate, Long> assignedPerDay = assigned.stream()
				.collect(Collectors.groupingBy(Shift::getDay, Collectors.counting()));
		List<UnderstaffedRow> understaffed = requiredHeadcountsRespectingClosures(storeId, monthStart, monthEnd)
				.entrySet().stream()
				.map(e -> new UnderstaffedRow(e.getKey(), e.getValue(),
						assignedPerDay.getOrDefault(e.getKey(), 0L).intValue()))
				.filter(r -> r.required() > r.assigned())
				.sorted(Comparator.comparing(UnderstaffedRow::date))
				.toList();

		SchedulerConfigView cfg = settings.forStore(storeId);
		Map<UUID, Integer> contractHours = contracts.monthlyContractHours(names.keySet());
		Map<UUID, Long> shiftsPerEmployee = assigned.stream()
				.collect(Collectors.groupingBy(Shift::getEmployeeId, Collectors.counting()));
		List<DeviationRow> deviations = names.entrySet().stream()
				.map(en -> {
					int target = targetShifts(contractHours.getOrDefault(en.getKey(), 0), cfg.nominalShiftHours());
					int count = shiftsPerEmployee.getOrDefault(en.getKey(), 0L).intValue();
					return new DeviationRow(en.getValue(), target, count,
							withinTolerance(target, count, cfg.fairnessTolerancePct()));
				})
				.sorted(Comparator.comparing(DeviationRow::employeeName))
				.toList();

		List<ShiftRow> shiftRows = assigned.stream()
				.map(s -> toShiftRow(s, names))
				.sorted(Comparator.comparing(ShiftRow::day).thenComparing(ShiftRow::employeeName))
				.toList();
		return new BuildScheduleView(month, true, schedule.getStatus(), schedule.isSentToGrid(),
				understaffed, deviations, shiftRows);
	}

	// ---- internals ------------------------------------------------------------------

	/**
	 * The day-by-day required headcount, with closed days forced to zero so the engine never
	 * staffs them (Feature 2). A closed day needs nobody, whatever the staffing pattern says.
	 */
	private Map<LocalDate, Integer> requiredHeadcountsRespectingClosures(UUID storeId, LocalDate from, LocalDate to) {
		Map<LocalDate, Integer> targets = staffingTargets.requiredHeadcounts(storeId, from, to);
		for (LocalDate closed : storeClosures.closedDays(storeId, from, to)) {
			targets.put(closed, 0);
		}
		return targets;
	}

	private Map<UUID, Set<LocalDate>> blockedDays(UUID storeId, LocalDate from, LocalDate to) {
		Map<UUID, Set<LocalDate>> blocked = new HashMap<>();
		for (DayStatusView v : readModel.effectiveStatuses(storeId, from, to)) {
			if (v.status() == DayStatus.RED || v.status() == DayStatus.BLUE || v.status() == DayStatus.PURPLE) {
				blocked.computeIfAbsent(v.employeeId(), k -> new java.util.HashSet<>()).add(v.day());
			}
		}
		return blocked;
	}

	/** The status blocking a manual assignment for one (employee, day), or {@code null} if 🟨 free. */
	private DayStatus blockingStatusFor(UUID storeId, UUID employeeId, LocalDate day) {
		for (DayStatusView v : readModel.effectiveStatuses(storeId, day, day)) {
			if (v.employeeId().equals(employeeId) && v.status() != DayStatus.YELLOW) {
				return v.status();
			}
		}
		return null;
	}

	/** A human reason why a day is not assignable, for the in-cell message. */
	private static String reasonFor(DayStatus status) {
		return switch (status) {
			case RED -> "marked unavailable";
			case BLUE -> "on approved holiday";
			case PURPLE -> "off sick";
			case GREEN -> "already assigned";
			case YELLOW -> "unavailable"; // not reached (Yellow is assignable)
		};
	}

	private Map<UUID, String> names(UUID storeId) {
		return employees.activeEmployees(storeId).stream()
				.collect(Collectors.toMap(EmployeeSummary::id, EmployeeSummary::fullName));
	}

	private static List<UUID> idsOf(List<EmployeeSummary> roster) {
		return roster.stream().map(EmployeeSummary::id).toList();
	}

	/** The hours↔days bridge: round(contractHours / nominalShiftHours) (§3.5.3). */
	private static int targetShifts(int contractHours, BigDecimal nominalShiftHours) {
		if (nominalShiftHours.signum() <= 0) {
			return 0;
		}
		return Math.round(contractHours / nominalShiftHours.floatValue());
	}

	private static boolean withinTolerance(int target, int assigned, BigDecimal tolerancePct) {
		int band = (int) Math.ceil(target * tolerancePct.doubleValue() / 100.0);
		return Math.abs(assigned - target) <= band;
	}

	private static BigDecimal hoursBetween(LocalTime start, LocalTime end) {
		return BigDecimal.valueOf(Duration.between(start, end).toMinutes())
				.divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
	}

	private static ShiftRow toShiftRow(Shift shift, Map<UUID, String> names) {
		return new ShiftRow(shift.getId(), names.getOrDefault(shift.getEmployeeId(), "Unknown"),
				shift.getDay(), shift.getStartTime(), shift.getEndTime());
	}
}
