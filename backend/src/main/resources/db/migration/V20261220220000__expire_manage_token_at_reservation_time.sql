-- Manage links from confirmation emails expire at the reservation time,
-- not 24 hours after it. Shorten any previously issued longer expiry.
UPDATE table_reservations
SET manage_token_expires_at = reservation_time
WHERE manage_token_expires_at IS NOT NULL
  AND manage_token_expires_at > reservation_time;
