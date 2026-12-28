# quarkusdroneshop-production-control (生産管理)

生産指示を受けて在庫を引き当て、受付順に計画し、製造指示を工場へ送ります。

| 向き | トピック |
| --- | --- |
| 受信 | `request-production-order`、`response-work-order`、`dataproduct-process-progress`、`dataproduct-equipment-status`、`dataproduct-warehouse-stock` (それぞれ `.dlq` に退避)、`dataproduct-parts-stock`、`dataproduct-component-stock-quantity` (表示用) |
| 送信 | `response-production-order`、`request-work-order`、`dataproduct-delivery-estimate`、`dataproduct-parts-catalog`、`dataproduct-production-plan`、`dataproduct-production-result` |

## 画面

| 画面 | パス | 概要 |
| --- | --- | --- |
| 部品 | `/admin` | 判断待ち (遅延の承認、作り直し・取消)、設備の状態、部品カタログの編集 (価格、追加秒、取り寄せ秒、有効、条件) と公開 |
| 対応表 | `/admin/matrix` | 機材と部品の対応 (○ 付けられる / △ ほかの部品しだい / × 付けられない)。標準構成の部品は「標準 N」(1 台の個数)。部品と機材の残数、標準部品で作れる台数を表示します |

3 つ目のタブ「在庫」では、在庫と補充の依頼を扱います (初期表示は機材。本社からの補充の依頼は、ここで承認します)。対応表の部品の残数を選ぶと、補充の画面が開きます。部品と機材の詳細は、商品画像付きのポップアップで表示します。

残数はバックオフィス (inventory) が公開する値で、届くまでは「―」です。標準構成 (部品表) は、ベース製品の属性 `bom` に `部品ID:個数` をカンマで並べて持ちます。

## 動きと設定

- スキーマは `src/main/resources/avro/`。アプリは登録しません。先に Apicurio に登録してください。
- DB は PostgreSQL です。表と部品カタログの初期値は、起動時に Flyway が作ります。
- 画面 (`/admin`、`/admin/matrix`) と API `/api/parts` は、Keycloak の `operator` ロールが必要です。`OIDC_ENABLED=true` にしないと、すべて拒否します。
- レプリカは 1 の前提です。
- 在庫は、工場が公開する `dataproduct-warehouse-stock` で分かります。届くまでは、すべて在庫切れになります。
- 特急: 通常の注文には、計画の終了に余裕 (`production.promise-margin`、既定 60 秒) を足した回答納期を付けます。特急は、どの注文も回答納期を超えない範囲で、前に割り込みます。通常より早くならないときは、特急を選べません。
- 部品カタログ: ベースの製品とオプション部品を持ちます。付けられるかどうかは、部品ごとの条件 (`requires`) で表します。`BASE.size=M|L`、`BASE.item=QDC_A105_Pro02`、`sum(CAMERA,SENSOR).weight<=BASE.payload`、`has(CAMERA)` の形です。画面 `/admin` で 1 行に 1 条件で編集できます。
- 注文の部品は引き当て、足りなければ「補充待ち」にします。良品の完了で `request-parts-consume` を送ります。機材の補充の目安は `production.machine-restock` (既定 180 秒) です。
- 外装色は区分 `COLOR` の部品です。仕上げだけを変え、工場のワークの色は系列で決まります。
- 環境変数: `KAFKA_BOOTSTRAP_URLS`、`APICURIO_REGISTRY_URL`、`PGSQL_URL`、`PGSQL_USER`、`PGSQL_PASS`、`OIDC_ENABLED`、`OIDC_AUTH_SERVER_URL`、`OIDC_CLIENT_ID`、`OIDC_CLIENT_SECRET`。
- 模擬の製造ライン (F-19) と `dataproduct-order-events` の取り込みは、まだありません。

```bash
./mvnw test
```
