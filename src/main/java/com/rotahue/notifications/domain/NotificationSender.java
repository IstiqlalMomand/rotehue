/*
 * RotaHue — notification delivery port (HLD §3.6).
 *
 * The seam between the durable outbox and the actual channel (email / in-app). A failing
 * send is signalled by throwing, so the worker can retry. Swapping the dev logging adapter
 * for real SMTP / a transactional email API is implementing this one interface.
 */
package com.rotahue.notifications.domain;

/**
 * Delivers a single notification over its channel.
 */
public interface NotificationSender {

	/**
	 * @param message the notification to deliver
	 * @throws RuntimeException if delivery fails (the worker will retry with back-off)
	 */
	void send(NotificationMessage message);
}
