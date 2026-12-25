-- 機材ごとの標準構成 (部品表)。version を上げて、カタログを配り直す
alter table work_orders add column consume_part_ids varchar(2000);
update parts set attributes = replace(attributes, '{', '{"bom": "FRAME_S:1,MOTOR_LIGHT:4,PROP_SMALL:4,BATTERY_2S:1,FC_BASIC:1,CANOPY_LITE:1", '), version = version + 1
 where part_id in ('QDC_A101', 'QDC_A102');
update parts set attributes = replace(attributes, '{', '{"bom": "FRAME_M:1,MOTOR_STD:4,PROP_MID:4,BATTERY_4S:1,FC_BASIC:1,ESC_40A:1,CANOPY_LITE:1", '), version = version + 1
 where part_id in ('QDC_A103', 'QDC_A104_AC', 'QDC_A104_AT', 'QDC_A105_Pro01');
update parts set attributes = replace(attributes, '{', '{"bom": "FRAME_L:1,MOTOR_HEAVY:4,PROP_LARGE:4,BATTERY_6S:1,FC_PRO:1,ESC_40A:1,CANOPY_MOUNT:1", '), version = version + 1
 where part_id in ('QDC_A105_Pro02', 'QDC_A105_Pro03', 'QDC_A105_Pro04');
