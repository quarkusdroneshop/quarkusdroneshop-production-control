-- バックオフィスからの補充の依頼。生産管理が承認か却下をする
create table restock_orders (
  request_id        varchar(64) primary key,
  kind              varchar(8) not null,
  item_id           varchar(64) not null,
  quantity          int not null,
  note              varchar(200),
  requested_at      timestamp with time zone not null,
  state             varchar(16) not null,
  approved_quantity int,
  decided_at        timestamp with time zone
);
