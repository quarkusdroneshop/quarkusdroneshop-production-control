-- 発送までの重み。同梱だけは 0 秒 (すぐ発送)、取り付けは秒、取り寄せは属性 leadSeconds
alter table work_orders add column ready_at timestamp with time zone;
update parts set extra_seconds = 0 where category in ('STORAGE', 'CASE', 'CHARGER', 'SPARE', 'CARE', 'PAD', 'CONTROLLER', 'GOGGLES');
update parts set extra_seconds = 10 where category in ('BUZZER', 'LED', 'PROP', 'BATTERY', 'CANOPY');
update parts set extra_seconds = 30 where category = 'GUARD' or part_id in ('CAMERA_HD', 'SENSOR_GPS');
update parts set extra_seconds = 40 where category in ('MOTOR', 'ESC', 'COLOR') and extra_seconds > 0;
update parts set extra_seconds = 40 where category in ('MOTOR', 'ESC') or part_id in ('CAMERA_4K', 'SENSOR_LIDAR');
update parts set extra_seconds = 60 where category in ('FRAME', 'FC');
update parts set attributes = replace(attributes, '{', '{"leadSeconds": "180", ') where part_id = 'SENSOR_LIDAR';
update parts set attributes = replace(attributes, '{', '{"leadSeconds": "120", ') where part_id = 'FRAME_L';
update parts set attributes = replace(attributes, '{', '{"leadSeconds": "90", ') where part_id = 'GOGGLES';
update parts set attributes = replace(attributes, '{', '{"leadSeconds": "60", ') where part_id = 'CAMERA_4K';
update parts set version = version + 1 where category not in ('BASE', 'FEE');
