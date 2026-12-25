package io.quarkusdroneshop.production;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.runtime.StartupEvent;
import io.quarkusdroneshop.production.domain.Approval;
import io.quarkusdroneshop.production.domain.Equipment;
import io.quarkusdroneshop.production.domain.Part;
import io.quarkusdroneshop.production.domain.Plan;
import io.quarkusdroneshop.production.domain.ProcessedEvent;
import io.quarkusdroneshop.production.domain.ProductionOrder;
import io.quarkusdroneshop.production.domain.Stock;
import io.quarkusdroneshop.production.domain.WorkOrder;
import io.quarkusdroneshop.production.plan.Planner;
import io.quarkusdroneshop.production.publish.Publisher;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 在庫の引き当て、計画、製造指示、公開。
 * すべての操作は 1 件ずつ順に行う (レプリカは 1)。各操作は 1 つのトランザクションで、
 * 状態の更新と送信予定を一緒に確定する。
 */
@ApplicationScoped
public class ProductionEngine {

    private static final List<String> OPEN = List.of("PLANNED", "RELEASED", "RUNNING");
    private static final List<String> PROCESSES = List.of("RETRIEVE", "TRANSPORT", "PROCESS", "SORT");
    /** 完了予定がこれ以上ずれたら、生産計画を出し直す。 */
    private static final long REPUBLISH_MS = 2000;

    @Inject
    Publisher publisher;

    @Inject
    ObjectMapper mapper;

    @Inject
    StockBoard stockBoard;

    /** 機材の在庫がないときの、補充の目安。 */
    @ConfigProperty(name = "production.machine-restock", defaultValue = "180s")
    Duration machineRestock;

    @ConfigProperty(name = "production.durations-ms")
    List<Long> durations;

    /** 取り付けも取り寄せもない明細は、ラインを通さず、完成品の在庫からすぐ発送する。 */
    @ConfigProperty(name = "production.ship-without-line", defaultValue = "true")
    boolean shipWithoutLine;

    /** 通常の注文の確定納期に持たせる余裕。特急はこの範囲で追い越せる。 */
    @ConfigProperty(name = "production.promise-margin")
    Duration promiseMargin;

    @ConfigProperty(name = "production.resend-after")
    Duration resendAfter;

    void onStart(@Observes StartupEvent event) {
        tx(() -> Part.<Part>listAll().forEach(this::publishPart));
    }

    // ---- 生産指示 ----

    public synchronized void order(Map<String, Object> command, Instant now) {
        tx(() -> {
            String orderId = text(command, "orderId");
            ProductionOrder order = ProductionOrder.findById(orderId);
            if (order == null) {
                order = accept(orderId, command, now);
                reply(order);
                shipImmediately(orderId, now);
                if ("EXPRESS".equals(order.deliveryOption)) {
                    expedite(orderId, now);
                }
                replan(now);
                publishEstimates(now);
            } else {
                reply(order);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private ProductionOrder accept(String orderId, Map<String, Object> command, Instant now) {
        ProductionOrder order = new ProductionOrder();
        order.orderId = orderId;
        order.requestedAt = Instant.ofEpochMilli((Long) command.get("requestedAt"));
        Long promised = (Long) command.get("promisedDueAt");
        order.promisedDueAt = promised == null ? null : Instant.ofEpochMilli(promised);
        order.deliveryOption = String.valueOf(command.get("deliveryOption"));
        order.result = "ACCEPTED";
        order.rejectedLines = "";
        order.persist();
        List<String> rejected = new ArrayList<>();
        for (Map<String, Object> line : (List<Map<String, Object>>) command.get("lines")) {
            String lineItemId = text(line, "lineItemId");
            Part part = Part.findById(text(line, "item"));
            if (part == null || !part.active) {
                rejected.add(lineItemId);
                order.reason = "INVALID";
                continue;
            }
            String color = "A10PRO".equals(part.series) ? "RED" : "WHITE";
            List<String> partIds = line.get("partIds") instanceof List<?> list
                    ? list.stream().map(Object::toString).toList() : List.of();
            int extraSeconds = (Integer) line.get("extraSeconds");
            Duration lead = leadTime(partIds);
            // すぐ発送する明細は、棚のワークを使わない
            boolean immediate = shipWithoutLine && extraSeconds == 0 && lead.isZero();
            // 観客の注文は、棚の数を超えた分を模擬の製造ラインに回す (F-19)
            boolean simulated = !immediate && available(color) < 1 && Boolean.TRUE.equals(command.get("audience"));
            if (!immediate && !simulated && available(color) < 1) {
                rejected.add(lineItemId);
                order.reason = order.reason == null ? "OUT_OF_STOCK" : order.reason;
                continue;
            }
            WorkOrder work = newWorkOrder(orderId, lineItemId, color, extraSeconds, 1);
            if (immediate) {
                work.allocated = false;
            }
            if (simulated) {
                work.simulated = true;
                work.allocated = false;
            }
            work.partIds = String.join(",", partIds);
            work.item = part.attributes == null ? part.partId
                    : String.valueOf(mapper.readValue(part.attributes, Map.class).getOrDefault("item", part.partId));
            if (!lead.isZero()) {
                work.readyAt = now.plus(lead);
            }
            // 完成品を棚から発送する明細は、標準部品を使わない
            if (!immediate) {
                Object bom = part.attributes == null ? null : mapper.readValue(part.attributes, Map.class).get("bom");
                work.consumeParts = String.join(",", Bom.expand((String) bom, partIds, ProductionEngine::category));
            }
            Duration wait = max(shortage(work), lead);
            if (wait.isZero()) {
                work.holdsParts = true;
                if (immediate) {
                    work.state = "READY";
                }
            } else {
                // 補充待ち。在庫が届いたら tick で列の末尾に入れる
                work.state = "WAITING";
                work.plannedStartAt = now.plus(wait);
                work.plannedEndAt = work.plannedStartAt.plusMillis(immediate ? 0 : total(work));
                work.planVersion = Plan.<Plan>findById(1).version;
                publishPlan(work, now);
            }
        }
        order.result = rejected.isEmpty() ? "ACCEPTED" : "REJECTED";
        order.rejectedLines = String.join(",", rejected);
        return order;
    }

    /** 取り寄せの部品のうち、いちばん長い時間。 */
    private Duration leadTime(List<String> partIds) {
        Duration lead = Duration.ZERO;
        for (String partId : partIds) {
            Part part = Part.findById(partId);
            if (part != null && part.attributes != null) {
                Object seconds = mapper.readValue(part.attributes, Map.class).get("leadSeconds");
                if (seconds != null) {
                    lead = max(lead, Duration.ofSeconds(Long.parseLong(seconds.toString())));
                }
            }
        }
        return lead;
    }

    /** READY の指図を、ラインを通さずに完了にする。 */
    private void shipImmediately(String orderId, Instant now) {
        for (WorkOrder work : WorkOrder.<WorkOrder>list("state = 'READY' and orderId = ?1 order by seq", orderId)) {
            ship(work, now);
        }
    }

    private void ship(WorkOrder work, Instant now) {
        work.state = "GOOD";
        work.plannedStartAt = now;
        work.plannedEndAt = now;
        work.planVersion = Plan.<Plan>findById(1).version;
        if (!parts(work).isEmpty()) {
            consume(work, now);
        }
        publishResult(work, true, false, null, now);
        publishPlan(work, now);
    }

    /** 足りない部品や機材があれば、補充にかかる目安。なければ 0。届いていない在庫は、あるものとする。 */
    private Duration shortage(WorkOrder work) {
        Duration wait = Duration.ZERO;
        for (Map.Entry<String, Long> need : counts(parts(work)).entrySet()) {
            String partId = need.getKey();
            Long stock = stockBoard.part(partId);
            if (stock != null && stock - reserved(partId) < need.getValue()) {
                wait = max(wait, Duration.ofSeconds(stockBoard.restockSeconds(partId)));
            }
        }
        Long machines = work.item == null ? null : stockBoard.machine(work.item);
        if (machines != null && machines < 1) {
            wait = max(wait, machineRestock);
        }
        return wait;
    }

    /** 引き当てていて、在庫数にまだ反映されていない数。 */
    private long reserved(String partId) {
        return WorkOrder.<WorkOrder>list("holdsParts = true").stream()
                .filter(w -> parts(w).contains(partId) && !stockBoard.applied(partId, w.workOrderId))
                .mapToLong(w -> counts(parts(w)).get(partId))
                .sum();
    }

    private static List<String> parts(WorkOrder work) {
        String ids = work.consumeParts != null ? work.consumeParts : work.partIds;
        return ids == null || ids.isEmpty() ? List.of() : List.of(ids.split(","));
    }

    private static Map<String, Long> counts(List<String> partIds) {
        Map<String, Long> counts = new LinkedHashMap<>();
        partIds.forEach(id -> counts.merge(id, 1L, Long::sum));
        return counts;
    }

    private static String category(String partId) {
        Part part = Part.findById(partId);
        return part == null ? partId : part.category;
    }

    private static Duration max(Duration a, Duration b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    /** 補充待ちの指図のうち、在庫がそろったものを受付順で列に入れる。 */
    private boolean releaseWaiting(Instant now) {
        boolean released = false;
        for (WorkOrder work : WorkOrder.<WorkOrder>list("state = 'WAITING' order by seq")) {
            if ((work.readyAt == null || !work.readyAt.isAfter(now)) && shortage(work).isZero()) {
                work.holdsParts = true;
                if (shipWithoutLine && work.extraSeconds == 0) {
                    ship(work, now);
                    continue;
                }
                work.state = "PLANNED";
                work.seq = WorkOrder.<WorkOrder>listAll().stream().mapToLong(w -> w.seq).max().orElse(0) + 1;
                work.plannedStartAt = null;
                released = true;
            }
        }
        return released;
    }

    /** この注文の指図を、他の確定納期を超えない範囲で前に入れる。順番は seq の入れ替えで表す。 */
    private void expedite(String orderId, Instant now) {
        List<WorkOrder> open = open(false);
        List<WorkOrder> waiting = open.stream()
                .filter(w -> "PLANNED".equals(w.state) && !w.orderId.equals(orderId)).toList();
        List<WorkOrder> group = open.stream().filter(w -> w.orderId.equals(orderId)).toList();
        List<WorkOrder> movable = new ArrayList<>(waiting);
        movable.addAll(group);
        List<Long> numbers = movable.stream().map(w -> w.seq).sorted().toList();
        List<Planner.Job> ordered = Planner.insertExpress(
                open.stream().filter(w -> !"PLANNED".equals(w.state)).map(ProductionEngine::job).toList(),
                waiting.stream().map(ProductionEngine::job).toList(),
                (int) waiting.stream().takeWhile(w -> w.express).count(),
                group.stream().map(ProductionEngine::job).toList(),
                limits(open), durationsMs(), now);
        for (int i = 0; i < ordered.size(); i++) {
            WorkOrder work = WorkOrder.findById(ordered.get(i).id());
            work.seq = numbers.get(i);
        }
    }

    private static Planner.Job job(WorkOrder w) {
        return new Planner.Job(w.workOrderId, w.extraSeconds, w.stepsDone, w.stepStartedAt);
    }

    private static Map<String, Instant> limits(List<WorkOrder> works) {
        Map<String, Instant> limits = new LinkedHashMap<>();
        works.stream().filter(w -> w.dueBy != null).forEach(w -> limits.put(w.workOrderId, w.dueBy));
        return limits;
    }

    private long[] durationsMs() {
        return durations.stream().mapToLong(Long::longValue).toArray();
    }

    private void reply(ProductionOrder order) {
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("orderId", order.orderId);
        reply.put("result", order.result);
        reply.put("reason", order.reason);
        reply.put("rejectedLineItemIds",
                order.rejectedLines.isEmpty() ? List.of() : List.of(order.rejectedLines.split(",")));
        publisher.avro("response-production-order", order.orderId,
                "response-po|" + order.orderId + "|" + order.result, reply);
    }

    /** 引き当て可能数 = 棚の数 − 出庫前の引き当て数。 */
    private long available(String color) {
        return Stock.count("color = ?1", color) - WorkOrder.count("allocated = true and color = ?1", color);
    }

    private WorkOrder newWorkOrder(String orderId, String lineItemId, String color, int extraSeconds, int attempt) {
        WorkOrder work = new WorkOrder();
        work.workOrderId = "WO-" + UUID.randomUUID();
        work.seq = WorkOrder.count() + 1;
        work.orderId = orderId;
        work.lineItemId = lineItemId;
        work.color = color;
        work.extraSeconds = extraSeconds;
        work.attempt = attempt;
        work.state = "PLANNED";
        work.allocated = true;
        ProductionOrder order = ProductionOrder.findById(orderId);
        work.express = order != null && "EXPRESS".equals(order.deliveryOption);
        work.persist();
        return work;
    }

    // ---- 工場からの受信 ----

    public synchronized void workOrderReply(Map<String, Object> reply, Instant now) {
        tx(() -> {
            WorkOrder work = WorkOrder.findById(text(reply, "workOrderId"));
            if (work == null || !first(reply)) {
                return;
            }
            work.replied = true;
            if ("REJECTED".equals(text(reply, "result")) && "RELEASED".equals(work.state)) {
                work.state = "REJECTED";
                requestApproval("QUARANTINE", work, "製造指示が拒否されました: " + reply.get("reason"), now);
                replan(now);
            }
        });
    }

    public synchronized void progress(Map<String, Object> progress, Instant now) {
        tx(() -> {
            WorkOrder work = WorkOrder.findById(text(progress, "workOrderId"));
            if (work == null || !first(progress) || !OPEN.contains(work.state)) {
                return;
            }
            int step = PROCESSES.indexOf(text(progress, "process"));
            Instant occurredAt = Instant.ofEpochMilli((Long) progress.get("occurredAt"));
            work.replied = true;
            if (work.startedAt == null) {
                work.startedAt = occurredAt;
            }
            switch (text(progress, "phase")) {
                case "STARTED" -> {
                    work.state = "RUNNING";
                    work.stepsDone = step;
                    work.stepStartedAt = occurredAt;
                }
                case "COMPLETED" -> {
                    work.state = "RUNNING";
                    work.stepsDone = step + 1;
                    work.stepStartedAt = null;
                    if (step == 0) {
                        work.allocated = false;
                    }
                    if (step == Planner.STEPS - 1) {
                        finish(work, progress.get("detectedColor"), occurredAt, now);
                    }
                }
                default -> fail(work, text(progress, "process") + " の工程が失敗しました", now);
            }
            replan(now);
            publishEstimates(now);
        });
    }

    /** 仕分けの結果。色が違えば不良で、在庫があれば 1 回だけ作り直す。 */
    private void finish(WorkOrder work, Object detectedColor, Instant at, Instant now) {
        boolean good = work.color.equals(detectedColor);
        work.state = good ? "GOOD" : "DEFECT";
        boolean rework = !good && work.attempt == 1 && (work.simulated || available(work.color) >= 1);
        if (rework) {
            carry(work, newWorkOrder(work.orderId, work.lineItemId, work.color, work.extraSeconds, work.attempt + 1));
        }
        if (good && work.holdsParts && !parts(work).isEmpty()) {
            consume(work, at);
        }
        publishResult(work, good, rework, good ? null : "COLOR_MISMATCH", at);
        publishPlan(work, now);
    }

    /** 作り直しの指図に、部品と引き当てを移す。 */
    private static void carry(WorkOrder from, WorkOrder to) {
        to.partIds = from.partIds;
        to.consumeParts = from.consumeParts;
        to.simulated = from.simulated;
        if (to.simulated) {
            to.allocated = false;
        }
        to.item = from.item;
        to.holdsParts = from.holdsParts;
        from.holdsParts = false;
    }

    private void consume(WorkOrder work, Instant at) {
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("orderId", work.orderId);
        command.put("lineItemId", work.lineItemId);
        command.put("workOrderId", work.workOrderId);
        command.put("partIds", parts(work));
        command.put("occurredAt", at.toEpochMilli());
        publisher.avro("request-parts-consume", work.workOrderId, "request-parts|" + work.workOrderId, command);
    }

    private void fail(WorkOrder work, String reason, Instant now) {
        work.state = "FAILED";
        work.allocated = false;
        work.stepStartedAt = null;
        requestApproval("FAILURE", work, reason, now);
        publishPlan(work, now);
    }

    public synchronized void equipment(Map<String, Object> status) {
        tx(() -> {
            Equipment equipment = Equipment.findById(text(status, "equipmentId"));
            boolean added = equipment == null;
            if (added) {
                equipment = new Equipment();
                equipment.station = text(status, "equipmentId");
            }
            equipment.state = text(status, "state");
            equipment.errorCode = text(status, "errorCode");
            if (added) {
                // persist の時点の値で insert されるので、値を入れてから呼ぶ
                equipment.persist();
            }
        });
    }

    public synchronized void stock(Map<String, Object> message, Instant now) {
        tx(() -> {
            Instant updatedAt = Instant.ofEpochMilli((Long) message.get("updatedAt"));
            Stock stock = Stock.findById(text(message, "slot"));
            if (stock == null) {
                stock = new Stock();
                stock.slot = text(message, "slot");
                stock.updatedAt = updatedAt;
                stock.persist();
            } else if (updatedAt.isBefore(stock.updatedAt)) {
                return;
            }
            stock.updatedAt = updatedAt;
            stock.color = text(message, "color");
        });
    }

    // ---- 定期処理 ----

    /** 開始予定の指図の指示、再送、時間超過の検出。 */
    public synchronized void tick(Instant now) {
        tx(() -> {
            boolean changed = releaseWaiting(now);
            for (WorkOrder work : WorkOrder.<WorkOrder>list("state in ?1 order by seq", OPEN)) {
                if ("PLANNED".equals(work.state) && work.plannedStartAt != null
                        && !work.plannedStartAt.isAfter(now.plusSeconds(1))) {
                    work.state = "RELEASED";
                    // 期限は、前の指図を待つ時間を含む予定の 2 倍
                    work.deadlineAt = now.plusMillis(2 * Math.max(total(work),
                            Duration.between(now, work.plannedEndAt).toMillis()));
                    send(work, now);
                    publishPlan(work, now);
                } else if ("RELEASED".equals(work.state) && !work.replied
                        && work.sentAt.plus(resendAfter).isBefore(now)) {
                    send(work, now);
                } else if ("RUNNING".equals(work.state) && work.deadlineAt.isBefore(now)) {
                    fail(work, "予定の 2 倍の時間を超えました", now);
                    changed = true;
                }
            }
            if (changed) {
                replan(now);
            }
        });
    }

    private long total(WorkOrder work) {
        return durations.stream().mapToLong(Long::longValue).sum() + work.extraSeconds * 1000L;
    }

    private void send(WorkOrder work, Instant now) {
        work.sentAt = now;
        ProductionOrder order = ProductionOrder.findById(work.orderId);
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("workOrderId", work.workOrderId);
        command.put("orderId", work.orderId);
        command.put("lineItemId", work.lineItemId);
        command.put("color", work.color);
        command.put("model", work.item == null ? "" : work.item);
        command.put("attempt", work.attempt);
        command.put("planVersion", work.planVersion);
        command.put("deliveryOption", order.deliveryOption);
        command.put("extraSeconds", work.extraSeconds);
        command.put("simulated", work.simulated);
        publisher.avro("request-work-order", work.workOrderId, "request-wo|" + work.workOrderId, command);
    }

    // ---- 担当者の判断 ----

    /** RETRY は作り直し (または再送)、CANCEL は取消、APPROVE は遅延の承認。 */
    public synchronized void decide(UUID approvalId, String decision, Instant now) {
        tx(() -> {
            Approval approval = Approval.findById(approvalId);
            if (approval == null || approval.decision != null) {
                throw new IllegalStateException("判断待ちではありません");
            }
            WorkOrder work = WorkOrder.findById(approval.workOrderId);
            if ("DELAY".equals(approval.type) && "APPROVE".equals(decision)) {
                work.delayApproved = true;
                publishPlan(work, now);
            } else if (!"DELAY".equals(approval.type) && "CANCEL".equals(decision)) {
                work.state = "CANCELLED";
                work.allocated = false;
                work.holdsParts = false;
                publishResult(work, false, false, "CANCELLED_BY_OPERATOR", now);
                publishPlan(work, now);
            } else if (!"DELAY".equals(approval.type) && "RETRY".equals(decision)) {
                work.allocated = false;
                if (!work.simulated && available(work.color) < 1) {
                    throw new IllegalStateException("在庫がありません");
                }
                // 同じ番号を送り直すと工場は同じ応答を返すので、新しい指図にする
                carry(work, newWorkOrder(work.orderId, work.lineItemId, work.color, work.extraSeconds,
                        work.attempt + 1));
                publishResult(work, false, true, "RETRY_BY_OPERATOR", now);
                work.state = "CANCELLED";
            } else {
                throw new IllegalStateException("この判断はできません: " + decision);
            }
            approval.decision = decision;
            replan(now);
            publishEstimates(now);
        });
    }

    private void requestApproval(String type, WorkOrder work, String detail, Instant now) {
        if (Approval.count("type = ?1 and workOrderId = ?2", type, work.workOrderId) > 0) {
            return;
        }
        Approval approval = new Approval();
        approval.id = UUID.randomUUID();
        approval.type = type;
        approval.workOrderId = work.workOrderId;
        approval.detail = detail;
        approval.createdAt = now;
        approval.persist();
    }

    // ---- 部品カタログ ----

    public synchronized void updatePart(String partId, PartChange change, Instant now) {
        tx(() -> {
            Part part = Part.findById(partId);
            boolean added = part == null;
            if (added) {
                if (change.name() == null || change.category() == null || change.series() == null) {
                    throw new IllegalArgumentException("新しい部品には name、category、series が必要です: " + partId);
                }
                part = new Part();
                part.partId = partId;
            }
            if (change.price() == null || change.price().signum() < 0 || change.extraSeconds() < 0
                    || change.extraSeconds() > 590) {
                throw new IllegalArgumentException("価格は 0 以上、追加時間は 0 から 590 秒です");
            }
            part.name = change.name() == null ? part.name : change.name();
            part.category = change.category() == null ? part.category : change.category();
            part.series = change.series() == null ? part.series : change.series();
            part.price = change.price();
            part.extraSeconds = change.extraSeconds();
            part.active = change.active();
            part.attributes = change.attributes() == null ? part.attributes
                    : mapper.writeValueAsString(change.attributes());
            part.requires = change.requires() == null ? part.requires : mapper.writeValueAsString(change.requires());
            part.version++;
            if (added) {
                part.persist();
            }
            publishPart(part);
        });
    }

    private void publishPart(Part part) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("partId", part.partId);
        message.put("name", part.name);
        message.put("category", part.category);
        message.put("series", part.series);
        message.put("price", part.price.toPlainString());
        message.put("extraSeconds", part.extraSeconds);
        message.put("attributes", mapper.readValue(part.attributes, Map.class));
        message.put("requires", mapper.readValue(part.requires, List.class));
        message.put("active", part.active);
        message.put("version", part.version);
        publisher.avro("dataproduct-parts-catalog", part.partId, "part|" + part.partId + "|" + part.version, message);
    }

    // ---- 計画と公開 ----

    private Planner.Result plan(List<Planner.Job> extra, Instant now) {
        List<Planner.Job> jobs = new ArrayList<>(open(false).stream()
                .map(ProductionEngine::job)
                .toList());
        jobs.addAll(extra);
        return Planner.plan(jobs, durationsMs(), now);
    }

    /** 実機 (false) か模擬 (true) のラインの、終わっていない指図。受付順。 */
    private static List<WorkOrder> open(boolean simulated) {
        return WorkOrder.list("state in ?1 and simulated = ?2 order by seq", OPEN, simulated);
    }

    private void replan(Instant now) {
        Plan plan = Plan.findById(1);
        plan.version++;
        List<Planner.Planned> schedule = new ArrayList<>(plan(List.of(), now).jobs());
        schedule.addAll(Planner.plan(open(true).stream().map(ProductionEngine::job).toList(), durationsMs(), now)
                .jobs());
        for (Planner.Planned planned : schedule) {
            WorkOrder work = WorkOrder.findById(planned.id());
            work.plannedStartAt = planned.start();
            work.plannedEndAt = planned.end();
            work.planVersion = plan.version;
            if (work.dueBy == null) {
                ProductionOrder order = ProductionOrder.findById(work.orderId);
                work.dueBy = order.promisedDueAt != null ? order.promisedDueAt : planned.end().plus(promiseMargin);
            }
            publishPlan(work, now);
        }
    }

    /** 状態か完了予定が変わった指図だけを公開する。回答納期を超える予定は、承認を待つ。 */
    private void publishPlan(WorkOrder work, Instant now) {
        if (work.plannedEndAt == null) {
            return;
        }
        boolean sameState = work.state.equals(work.publishedState);
        if (sameState && work.publishedEndAt != null && Math.abs(
                Duration.between(work.publishedEndAt, work.plannedEndAt).toMillis()) < REPUBLISH_MS) {
            return;
        }
        ProductionOrder order = ProductionOrder.findById(work.orderId);
        if (OPEN.contains(work.state) && !work.delayApproved && order.promisedDueAt != null
                && work.plannedEndAt.isAfter(order.promisedDueAt)) {
            requestApproval("DELAY", work, "回答納期 " + order.promisedDueAt + " → 予定 " + work.plannedEndAt, now);
            return;
        }
        work.publishedState = work.state;
        work.publishedEndAt = work.plannedEndAt;
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("workOrderId", work.workOrderId);
        message.put("orderId", work.orderId);
        message.put("lineItemId", work.lineItemId);
        message.put("plannedStartAt", work.plannedStartAt.toEpochMilli());
        message.put("plannedEndAt", work.plannedEndAt.toEpochMilli());
        message.put("planVersion", work.planVersion);
        message.put("attempt", work.attempt);
        message.put("status", work.state);
        publisher.avro("dataproduct-production-plan", work.workOrderId,
                "plan|" + work.workOrderId + "|" + work.planVersion + "|" + work.state, message);
    }

    private void publishResult(WorkOrder work, boolean good, boolean rework, String reason, Instant at) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("workOrderId", work.workOrderId);
        message.put("orderId", work.orderId);
        message.put("lineItemId", work.lineItemId);
        message.put("goodQty", good ? 1 : 0);
        message.put("defectQty", good ? 0 : 1);
        message.put("completedAt", at.toEpochMilli());
        message.put("reworkPlanned", rework);
        message.put("failureReason", reason);
        publisher.avro("dataproduct-production-result", work.workOrderId, "result|" + work.workOrderId, message);
    }

    /** 白と赤の数の組み合わせ (合計 9 個まで、54 通り) の納期見込み。 */
    public synchronized void estimates(Instant now) {
        tx(() -> publishEstimates(now));
    }

    private void publishEstimates(Instant now) {
        long white = available("WHITE");
        long red = available("RED");
        long version = Plan.<Plan>findById(1).version;
        // 追加時間のない指図は区別がないので、1 回の計画で 9 個分の完了予定が分かる
        List<Planner.Job> extra = new ArrayList<>();
        for (int i = 1; i <= 9; i++) {
            extra.add(new Planner.Job("estimate-" + i, 0, 0, null));
        }
        Map<String, Instant> ends = new LinkedHashMap<>();
        plan(extra, now).jobs().forEach(p -> ends.put(p.id(), p.end()));
        Map<Integer, Instant> expressEnds = new LinkedHashMap<>();
        List<WorkOrder> open = open(false);
        List<WorkOrder> waiting = open.stream().filter(w -> "PLANNED".equals(w.state)).toList();
        List<Planner.Job> fixed = open.stream().filter(w -> !"PLANNED".equals(w.state))
                .map(ProductionEngine::job).toList();
        for (int n = 1; n <= 9; n++) {
            List<Planner.Job> group = extra.subList(0, n);
            List<Planner.Job> ordered = new ArrayList<>(fixed);
            ordered.addAll(Planner.insertExpress(fixed, waiting.stream().map(ProductionEngine::job).toList(),
                    (int) waiting.stream().takeWhile(w -> w.express).count(), group, limits(open),
                    durationsMs(), now));
            expressEnds.put(n, Planner.plan(ordered, durationsMs(), now).jobs().stream()
                    .filter(p -> p.id().startsWith("estimate-"))
                    .map(Planner.Planned::end).max(Instant::compareTo).orElseThrow());
        }
        for (int w = 0; w <= 9; w++) {
            for (int r = 0; w + r <= 9; r++) {
                if (w + r == 0) {
                    continue;
                }
                boolean acceptable = w <= white && r <= red;
                String key = "w" + w + "-r" + r;
                Map<String, Object> message = new LinkedHashMap<>();
                message.put("whiteQty", w);
                message.put("redQty", r);
                message.put("acceptable", acceptable);
                message.put("earliestDueAt", acceptable ? ends.get("estimate-" + (w + r)).toEpochMilli() : null);
                // 通常より早くならないなら、特急は選べない
                boolean express = acceptable && expressEnds.get(w + r).isBefore(ends.get("estimate-" + (w + r)));
                message.put("expressAvailable", express);
                message.put("expressDueAt", express ? expressEnds.get(w + r).toEpochMilli() : null);
                message.put("calculatedAt", now.toEpochMilli());
                message.put("expiresAt", now.plusSeconds(60).toEpochMilli());
                message.put("planVersion", version);
                publisher.avro("dataproduct-delivery-estimate", key,
                        "estimate|" + key + "|" + version + "|" + now.toEpochMilli(), message);
            }
        }
    }

    /** eventId を初めて受け取ったら true。 */
    private static boolean first(Map<String, Object> message) {
        String id = text(message, "eventId");
        if (ProcessedEvent.findById(id) != null) {
            return false;
        }
        ProcessedEvent event = new ProcessedEvent();
        event.eventId = id;
        event.persist();
        return true;
    }

    private static String text(Map<String, Object> map, String field) {
        Object value = map.get(field);
        return value == null ? null : value.toString();
    }

    private static void tx(Runnable work) {
        QuarkusTransaction.requiringNew().run(work);
    }
}
