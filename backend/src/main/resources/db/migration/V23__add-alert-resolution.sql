-- An alert about something that stopped mattering closes by itself: a late stop once it is delivered, failed or
-- cancelled, a detour once the truck reaches the stop it was heading to, and both once the route ends. Closed alerts
-- stay in the day's list for the record but no longer wait on anyone.
ALTER TABLE dispatch_alerts ADD COLUMN resolved_at TIMESTAMPTZ;
