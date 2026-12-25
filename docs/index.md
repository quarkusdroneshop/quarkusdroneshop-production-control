# quarkusdroneshop-production-control (生産管理)

生産指示を受けて在庫を引き当て、受付順に計画し、製造指示を工場へ送ります。

| 向き | トピック |
| --- | --- |
| 受信 | `request-production-order`、`response-work-order`、`dataproduct-process-progress`、`dataproduct-equipment-status`、`dataproduct-warehouse-stock` (それぞれ `.dlq` に退避) |
| 送信 | `response-production-order`、`request-work-order`、`dataproduct-delivery-estimate`、`dataproduct-parts-catalog`、`dataproduct-production-plan`、`dataproduct-production-result` |

- スキーマは `src/main/resources/avro/`。アプリは登録しません。先に Apicurio に登録してください。
- DB は PostgreSQL です。表と部品カタログの初期値は、起動時に Flyway が作ります。
- 画面 `/admin` (判断待ち、部品カタログ) と API `/api/parts` は、Keycloak の `operator` ロールが必要です。`OIDC_ENABLED=true` にしないと、すべて拒否します。
- レプリカは 1 の前提です。
- 在庫は、工場が公開する `dataproduct-warehouse-stock` で分かります。届くまでは、すべて在庫切れになります。
- 段階 1 の範囲: 通常納期だけ。模擬の製造ライン (F-19) と `dataproduct-order-events` の取り込みは、まだありません。

```bash
./mvnw test
```
