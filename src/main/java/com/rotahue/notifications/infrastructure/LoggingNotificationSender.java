/*
 * RotaHue — dev notification sender.
 *
 * The default NotificationSender adapter: it logs the message instead of contacting a real
 * provider. In-app notifications are simply the persisted row marked SENT. Real SMTP / a
 * transactional email API drops in behind the same port without touching the worker (§3.6).
 */
package com.rotahue.notifications.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.rotahue.notifications.domain.NotificationMessage;
import com.rotahue.notifications.domain.NotificationSender;

/**
 * Logs notifications (no external provider).
 */
@Component
public class LoggingNotificationSender implements NotificationSender {

	private static final Logger log = LoggerFactory.getLogger(LoggingNotificationSender.class);

	@Override
	public void send(NotificationMessage message) {
		log.info("[notification] → recipient={} type={} channel={} payload={}",
				message.recipientId(), message.type(), message.channel(), message.payloadJson());
	}
}
