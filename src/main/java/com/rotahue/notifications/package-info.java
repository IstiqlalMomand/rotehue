/**
 * <b>Notifications</b> — targeted, deduplicated, durable delivery over email / in-app
 * (HLD §3.2.7, §3.6).
 *
 * <p>Built on the transactional-outbox pattern: callers enqueue intent in their own
 * transaction via {@link com.rotahue.notifications.NotificationOutbox} (the public API), a
 * {@code UNIQUE(dedup_key)} makes a duplicate impossible, and the {@code OutboxWorker} drains
 * and delivers with retry/back-off + dead-lettering — so an open shift survives a provider
 * outage (UC9).
 *
 * <p>Layers: top-level {@code NotificationOutbox} (enqueue API); {@code domain} (the
 * {@code NotificationSender} port + message); {@code infrastructure} (the polling worker and
 * the dev logging sender — real SMTP drops in behind the port).
 */
package com.rotahue.notifications;
