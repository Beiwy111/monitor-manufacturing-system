-- Add only metadata provable from the exact event already consumed; no title/text inference.
UPDATE notification_inbox i
JOIN notification_event e ON e.event_id=i.event_id
JOIN mes_training.mes_event_outbox o ON o.event_id=i.event_id
SET i.notification_metadata=JSON_OBJECT(
  'level',JSON_EXTRACT(o.payload,'$.data.level'),
  'businessType',JSON_EXTRACT(o.payload,'$.data.businessType'),
  'businessId',JSON_EXTRACT(o.payload,'$.data.businessId'),
  'dispatchNo',JSON_EXTRACT(o.payload,'$.data.dispatchNo'),
  'workOrderNo',JSON_EXTRACT(o.payload,'$.data.workOrderNo'))
WHERE i.notification_metadata IS NULL AND JSON_VALID(o.payload)
  AND SHA2(o.payload,256)=e.payload_sha256;
