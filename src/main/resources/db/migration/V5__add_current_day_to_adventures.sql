-- Which day of the plan the user is on while playing it.
-- current_day moves forward by one at every midnight after day_started_on (counted from the user's own date),
-- and earlier if the user chooses "continue with the next day today". Only stops up to the current day can be checked in.

ALTER TABLE adventures ADD COLUMN current_day INT NOT NULL DEFAULT 1;
ALTER TABLE adventures ADD COLUMN day_started_on DATE;

UPDATE adventures SET day_started_on = CAST(started_at AS DATE) WHERE day_started_on IS NULL;
ALTER TABLE adventures ALTER COLUMN day_started_on SET NOT NULL;
