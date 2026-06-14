/*
 * RotaHue — V14: a notification must not pin its shift in place (post-publish editing).
 *
 * notification.related_shift_id referenced shift(id) with no delete action, so once a notification
 * pointed at a shift (e.g. a "your shift changed" notice on a published shift), that shift could no
 * longer be deleted — unassigning it raised a foreign-key violation. Post-publish editing makes
 * exactly this happen: a live shift is re-timed (notification created) and later removed.
 *
 * Switch the FK to ON DELETE SET NULL: deleting a shift simply detaches it from any notification,
 * keeping the notification as history (its payload already carries the day/time). This mirrors how
 * the service already passes a NULL related_shift_id for "you were removed" notices.
 */
ALTER TABLE notification DROP CONSTRAINT notification_related_shift_id_fkey;

ALTER TABLE notification
    ADD CONSTRAINT notification_related_shift_id_fkey
    FOREIGN KEY (related_shift_id) REFERENCES shift(id) ON DELETE SET NULL;
