/*
 * RotaHue — Org public API: required headcount per day (UC5), and its resolution.
 *
 * The key business rule this module owns: "weekday pattern + date overrides resolve to one
 * effective headcount per date" (§3.2.2). A date override wins; otherwise the weekday
 * pattern applies; otherwise the day needs nobody (0). The Scheduling module reads
 * requiredHeadcounts(...) to know each day's demand; the settings screen reads/writes the
 * pattern and overrides.
 */
package com.rotahue.org;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.org.domain.StaffingTarget;
import com.rotahue.org.domain.StaffingTargetRepository;
import com.rotahue.org.domain.TargetScope;
import com.rotahue.shared.error.BusinessRuleException;

/**
 * Reads, resolves, and updates a store's staffing targets.
 */
@Service
@Transactional(readOnly = true)
public class StaffingTargets {

	private final StaffingTargetRepository targets;

	public StaffingTargets(StaffingTargetRepository targets) {
		this.targets = targets;
	}

	// ---- Reads ----------------------------------------------------------------------

	/**
	 * @return the weekday pattern as {@code dayOfWeek (0=Mon..6=Sun) -> headcount}
	 */
	public Map<Integer, Integer> weekdayPattern(UUID storeId) {
		Map<Integer, Integer> pattern = new TreeMap<>();
		for (StaffingTarget t : targets.findByStoreIdAndScope(storeId, TargetScope.WEEKDAY_PATTERN)) {
			pattern.put(t.getDayOfWeek(), t.getRequiredHeadcount());
		}
		return pattern;
	}

	/**
	 * @return the store's date overrides, ordered by date
	 */
	public List<DateOverrideView> overrides(UUID storeId) {
		return targets.findByStoreIdAndScope(storeId, TargetScope.DATE_OVERRIDE).stream()
				.sorted(Comparator.comparing(StaffingTarget::getSpecificDate))
				.map(t -> new DateOverrideView(t.getId(), t.getSpecificDate(), t.getRequiredHeadcount()))
				.toList();
	}

	/**
	 * Resolves the effective required headcount for one day (override &gt; pattern &gt; 0).
	 */
	public int requiredHeadcount(UUID storeId, LocalDate date) {
		return targets.findByStoreIdAndScopeAndSpecificDate(storeId, TargetScope.DATE_OVERRIDE, date)
				.map(StaffingTarget::getRequiredHeadcount)
				.orElseGet(() -> targets
						.findByStoreIdAndScopeAndDayOfWeek(storeId, TargetScope.WEEKDAY_PATTERN, dayOfWeek(date))
						.map(StaffingTarget::getRequiredHeadcount)
						.orElse(0));
	}

	/**
	 * Resolves required headcount for every day in {@code [from, to]} — the demand curve
	 * the draft generator consumes. Fetches the pattern and the range's overrides once,
	 * then resolves each day in memory.
	 */
	public Map<LocalDate, Integer> requiredHeadcounts(UUID storeId, LocalDate from, LocalDate to) {
		Map<Integer, Integer> pattern = weekdayPattern(storeId);
		Map<LocalDate, Integer> overrides = new HashMap<>();
		for (StaffingTarget t : targets.findByStoreIdAndScopeAndSpecificDateBetween(
				storeId, TargetScope.DATE_OVERRIDE, from, to)) {
			overrides.put(t.getSpecificDate(), t.getRequiredHeadcount());
		}
		Map<LocalDate, Integer> resolved = new LinkedHashMap<>();
		for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
			Integer headcount = overrides.get(d);
			if (headcount == null) {
				headcount = pattern.getOrDefault(dayOfWeek(d), 0);
			}
			resolved.put(d, headcount);
		}
		return resolved;
	}

	// ---- Writes ---------------------------------------------------------------------

	/**
	 * Upserts the weekday pattern: updates existing rows in place, creates any missing day.
	 *
	 * @param dowToHeadcount {@code dayOfWeek (0=Mon..6=Sun) -> headcount}
	 */
	@Transactional
	public void saveWeekdayPattern(UUID storeId, Map<Integer, Integer> dowToHeadcount) {
		Map<Integer, StaffingTarget> existing = new HashMap<>();
		for (StaffingTarget t : targets.findByStoreIdAndScope(storeId, TargetScope.WEEKDAY_PATTERN)) {
			existing.put(t.getDayOfWeek(), t);
		}
		dowToHeadcount.forEach((dow, headcount) -> {
			int hc = requireNonNegative(headcount);
			StaffingTarget current = existing.get(dow);
			if (current != null) {
				current.setRequiredHeadcount(hc); // dirty-checked on commit
			} else {
				targets.save(StaffingTarget.weekdayPattern(UUID.randomUUID(), storeId, dow, hc));
			}
		});
	}

	/**
	 * Adds (or, if one already exists for that date, updates) a date override.
	 */
	@Transactional
	public DateOverrideView addOverride(UUID storeId, LocalDate date, int headcount) {
		int hc = requireNonNegative(headcount);
		StaffingTarget t = targets.findByStoreIdAndScopeAndSpecificDate(storeId, TargetScope.DATE_OVERRIDE, date)
				.map(existing -> {
					existing.setRequiredHeadcount(hc);
					return existing;
				})
				.orElseGet(() -> targets.save(StaffingTarget.dateOverride(UUID.randomUUID(), storeId, date, hc)));
		return new DateOverrideView(t.getId(), t.getSpecificDate(), t.getRequiredHeadcount());
	}

	/**
	 * Removes a date override by id.
	 */
	@Transactional
	public void removeOverride(UUID overrideId) {
		targets.deleteById(overrideId);
	}

	/** 0=Monday .. 6=Sunday (matches the schema's day_of_week convention). */
	private static int dayOfWeek(LocalDate date) {
		return date.getDayOfWeek().getValue() - 1;
	}

	private static int requireNonNegative(int headcount) {
		// UC5 ext 4a: reject negative targets.
		if (headcount < 0) {
			throw new BusinessRuleException("Required headcount must be zero or more.");
		}
		return headcount;
	}
}
