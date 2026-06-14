/*
 * RotaHue — a teammate on the same day, for the employee's read-only schedule (Feature 4).
 *
 * Who the signed-in employee is working with on a given day, in their own store. Resolved in the
 * web layer (name via identity's Employees; time formatted from the published shift) so the read
 * model stays name-free and the module boundary holds (§1.5).
 */
package com.rotahue.scheduling.web;

/**
 * @param name the coworker's display name
 * @param time their shift time as "HH:mm–HH:mm", or "Time not set" if not finalised
 */
public record Coworker(String name, String time) {
}
