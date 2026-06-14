/**
 * <b>Holiday</b> — annual leave requests, the 33-day/14-consecutive-day policy, approval,
 * and 🟦 <em>Blue</em> global blocks across all future schedules (HLD §3.2.4; UC3–UC4).
 *
 * <p>Each request is one contiguous {@code daterange}; overlaps are rejected at submit and
 * backstopped by the §2.4.2 exclusion constraint. Planning is open only in the last two
 * months of the year, for the following year (UC3 ext 4b). Approval makes the dates global
 * blocks (the read model's Blue branch surfaces any approved request on every future month).
 *
 * <p>Layers: {@code domain} (the JdbcClient-backed repository — period is a Postgres
 * daterange Hibernate can't map), {@code application} (HolidayService + the live 33/14
 * preview), {@code web} (the planner at {@code /me/holidays} and the holiday approvals tab).
 */
package com.rotahue.holiday;
