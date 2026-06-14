/*
 * RotaHue — marker for in-process domain events.
 *
 * Modules emit domain events for fan-out side effects rather than calling each other
 * for every reaction (HLD §3.3) — e.g. SickLeaveReported, SchedulePublished,
 * OpenShiftCreated. Implementing this marker documents intent and lets the publisher
 * present a typed API. Events themselves live in the module that owns them.
 */
package com.rotahue.shared.events;

/**
 * Marker interface implemented by every domain event (typically an immutable record).
 *
 * <p>Consumers react with {@code @org.springframework.modulith.events.ApplicationModuleListener}
 * (transactional, after-commit, async) or {@code @TransactionalEventListener}. Note the
 * exception: the notification outbox row is written <em>synchronously, in the same
 * transaction</em> as the triggering change (§3.4, §3.6), not after commit — only the
 * email send is deferred.
 */
public interface DomainEvent {
}
