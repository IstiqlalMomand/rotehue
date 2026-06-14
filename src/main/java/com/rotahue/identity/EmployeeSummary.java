/*
 * RotaHue — Identity public API: a minimal employee descriptor for rosters.
 *
 * Just enough for other modules to label a person (the grid rows, an approval queue).
 * Employment details (contract hours) live in the Org module; statuses in the read model.
 */
package com.rotahue.identity;

import java.util.UUID;

/**
 * @param id       the employee's user id
 * @param fullName their display name
 */
public record EmployeeSummary(UUID id, String fullName) {
}
