-- A short AI-written description of each stop ("what you are looking at"), shown when you arrive there.
-- Generated once (Gemini) the first time someone needs it, then reused, so the AI is asked only once per stop.
-- ai_description_model records which model wrote it (e.g. "gemini-3.5-flash-lite", or "demo" without an API key).

ALTER TABLE plan_items ADD COLUMN ai_description VARCHAR(2000);
ALTER TABLE plan_items ADD COLUMN ai_description_model VARCHAR(60);
ALTER TABLE plan_items ADD COLUMN ai_description_created_at TIMESTAMP;
