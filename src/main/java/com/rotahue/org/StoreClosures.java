/*
 * RotaHue — Org public API: store-wide closures and their resolution (Feature 2).
 *
 * The rule this owns: "a day is closed if a recurring weekday closure OR a specific-date
 * closure says so." Closures are additive (a union), not a precedence chain — unlike staffing
 * targets, where a date override replaces the pattern's headcount. The Scheduling module reads
 * closedDays(...) to drop demand to zero on closed days; the grid/calendar read it to mark the
 * day distinctly; the settings screen reads/writes the recurring set and the date overrides.
 */
package com.rotahue.org;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.org.domain.StoreClosure;
import com.rotahue.org.domain.StoreClosureRepository;
import com.rotahue.org.domain.TargetScope;

/**
 * Reads, resolves, and updates a store's closures.
 */
@Service
@Transactional(readOnly = true)
public class StoreClosures {

	private final StoreClosureRepository closures;

	public StoreClosures(StoreClosureRepository closures) {
		this.closures = closures;
	}

	// ---- Reads ----------------------------------------------------------------------

	/**
	 * @return the recurring closed weekdays as a set of {@code dayOfWeek} (0=Mon..6=Sun)
	 */
	public Set<Integer> closedWeekdays(UUID storeId) {
		return closures.findByStoreIdAndScope(storeId, TargetScope.WEEKDAY_PATTERN).stream()
				.map(StoreClosure::getDayOfWeek)
				.collect(Collectors.toCollection(TreeSet::new));
	}

	/**
	 * @return the store's specific-date closures, ordered by date
	 */
	public List<ClosureView> overrides(UUID storeId) {
		return closures.findByStoreIdAndScope(storeId, TargetScope.DATE_OVERRIDE).stream()
				.sorted(Comparator.comparing(StoreClosure::getSpecificDate))
				.map(c -> new ClosureView(c.getId(), c.getSpecificDate(), c.getLabel()))
				.toList();
	}

	/**
	 * @return whether the store is closed on {@code date} (recurring weekday or specific date)
	 */
	public boolean isClosed(UUID storeId, LocalDate date) {
		if (closures.findByStoreIdAndScopeAndSpecificDate(storeId, TargetScope.DATE_OVERRIDE, date).isPresent()) {
			return true;
		}
		return closures
				.findByStoreIdAndScopeAndDayOfWeek(storeId, TargetScope.WEEKDAY_PATTERN, dayOfWeek(date))
				.isPresent();
	}

	/**
	 * Resolves every closed day in {@code [from, to]} — the set the scheduler zeroes out and the
	 * grid/calendar mark. Fetches the recurring weekdays and the range's date closures once, then
	 * unions them across the range.
	 */
	public Set<LocalDate> closedDays(UUID storeId, LocalDate from, LocalDate to) {
		Set<Integer> weekdays = closedWeekdays(storeId);
		Set<LocalDate> closed = closures
				.findByStoreIdAndScopeAndSpecificDateBetween(storeId, TargetScope.DATE_OVERRIDE, from, to).stream()
				.map(StoreClosure::getSpecificDate)
				.collect(Collectors.toCollection(HashSet::new));
		for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
			if (weekdays.contains(dayOfWeek(d))) {
				closed.add(d);
			}
		}
		return closed;
	}

	// ---- Writes ---------------------------------------------------------------------

	/**
	 * Replaces the recurring weekday closures with exactly {@code weekdays} (0=Mon..6=Sun) —
	 * checked boxes become closures, unchecked ones are removed.
	 */
	@Transactional
	public void setClosedWeekdays(UUID storeId, Set<Integer> weekdays) {
		closures.deleteAll(closures.findByStoreIdAndScope(storeId, TargetScope.WEEKDAY_PATTERN));
		closures.flush(); // free the unique key before re-inserting
		for (Integer dow : weekdays) {
			if (dow != null && dow >= 0 && dow <= 6) {
				closures.save(StoreClosure.weekdayPattern(UUID.randomUUID(), storeId, dow));
			}
		}
	}

	/**
	 * Adds (or, if one already exists for that date, relabels) a specific-date closure.
	 */
	@Transactional
	public ClosureView addOverride(UUID storeId, LocalDate date, String label) {
		String trimmed = (label == null || label.isBlank()) ? null : label.strip();
		StoreClosure c = closures.findByStoreIdAndScopeAndSpecificDate(storeId, TargetScope.DATE_OVERRIDE, date)
				.map(existing -> {
					existing.setLabel(trimmed);
					return existing;
				})
				.orElseGet(() -> closures.save(StoreClosure.dateOverride(UUID.randomUUID(), storeId, date, trimmed)));
		return new ClosureView(c.getId(), c.getSpecificDate(), c.getLabel());
	}

	/**
	 * Removes a specific-date closure by id.
	 */
	@Transactional
	public void removeOverride(UUID closureId) {
		closures.deleteById(closureId);
	}

	/** 0=Monday .. 6=Sunday (matches the schema's day_of_week convention). */
	private static int dayOfWeek(LocalDate date) {
		return date.getDayOfWeek().getValue() - 1;
	}
}
