/*
 * RotaHue — one notification to deliver, as read from the outbox.
 */
package com.rotahue.notifications.domain;

import java.util.UUID;

/**
 * @param id          the notification row id
 * @param recipientId who to notify
 * @param type        the notification type
 * @param channel     EMAIL or IN_APP
 * @param payloadJson the context payload as a JSON string
 */
public record NotificationMessage(UUID id, UUID recipientId, String type, String channel, String payloadJson) {
}
