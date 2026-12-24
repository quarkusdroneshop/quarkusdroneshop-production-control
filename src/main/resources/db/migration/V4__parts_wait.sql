alter table work_orders add column part_ids varchar(2000) default '' not null;
alter table work_orders add column item varchar(64);
alter table work_orders add column holds_parts boolean default false not null;
