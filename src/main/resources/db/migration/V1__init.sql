create table production_orders (
  order_id        varchar(128) primary key,
  requested_at    timestamp with time zone not null,
  promised_due_at timestamp with time zone,
  delivery_option varchar(16) not null,
  result          varchar(16) not null,
  reason          varchar(32),
  rejected_lines  varchar(2000) not null
);
create table work_orders (
  work_order_id     varchar(128) primary key,
  seq               bigint not null,
  order_id          varchar(128) not null,
  line_item_id      varchar(128) not null,
  color             varchar(8) not null,
  extra_seconds     int not null,
  attempt           int not null,
  state             varchar(16) not null,
  allocated         boolean not null,
  steps_done        int not null,
  plan_version      bigint not null,
  planned_start_at  timestamp with time zone,
  planned_end_at    timestamp with time zone,
  published_state   varchar(16),
  published_end_at  timestamp with time zone,
  started_at        timestamp with time zone,
  step_started_at   timestamp with time zone,
  deadline_at       timestamp with time zone,
  sent_at           timestamp with time zone,
  replied           boolean not null,
  delay_approved    boolean not null
);
create table stock (slot varchar(8) primary key, color varchar(8), updated_at timestamp with time zone not null);
create table equipment (station varchar(16) primary key, state varchar(16) not null, error_code varchar(64));
create table plans (id int primary key, version bigint not null);
insert into plans values (1, 0);
create table parts (
  part_id       varchar(64) primary key,
  name          varchar(128) not null,
  category      varchar(32) not null,
  series        varchar(16) not null,
  price         decimal(10,2) not null,
  extra_seconds int not null,
  active        boolean not null,
  version       bigint not null
);
insert into parts values ('QDC_A101', 'QDC_A101', 'BASE', 'A10', 135.50, 0, true, 1);
insert into parts values ('QDC_A102', 'QDC_A102', 'BASE', 'A10', 155.50, 0, true, 1);
insert into parts values ('QDC_A103', 'QDC_A103', 'BASE', 'A10', 144.00, 0, true, 1);
insert into parts values ('QDC_A104_AC', 'QDC_A104_AC', 'BASE', 'A10', 256.25, 0, true, 1);
insert into parts values ('QDC_A104_AT', 'QDC_A104_AT', 'BASE', 'A10', 305.75, 0, true, 1);
insert into parts values ('QDC_A105_Pro01', 'QDC_A105_Pro01', 'BASE', 'A10PRO', 553.00, 0, true, 1);
insert into parts values ('QDC_A105_Pro02', 'QDC_A105_Pro02', 'BASE', 'A10PRO', 633.25, 0, true, 1);
insert into parts values ('QDC_A105_Pro03', 'QDC_A105_Pro03', 'BASE', 'A10PRO', 735.50, 0, true, 1);
insert into parts values ('QDC_A105_Pro04', 'QDC_A105_Pro04', 'BASE', 'A10PRO', 955.50, 0, true, 1);
create table approvals (
  id            uuid primary key,
  type          varchar(16) not null,
  work_order_id varchar(128) not null,
  detail        varchar(2000),
  created_at    timestamp with time zone not null,
  decision      varchar(16)
);
create table processed_events (event_id varchar(128) primary key);
create table outbox (
  id uuid primary key, seq bigint not null, topic varchar(128) not null, msg_key varchar(128) not null,
  format varchar(8) not null, payload varchar(8000) not null, sent boolean not null
);
