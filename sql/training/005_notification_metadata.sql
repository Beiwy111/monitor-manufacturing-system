-- Applied only when this column is absent, by migrate-stack.py on mes_notifications.
ALTER TABLE notification_inbox ADD COLUMN notification_metadata VARCHAR(4096) NULL;
