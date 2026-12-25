package io.quarkusdroneshop.production.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** 製造指図。state: PLANNED, RELEASED, RUNNING, GOOD, DEFECT, FAILED (判断待ち), REJECTED (隔離), CANCELLED。 */
@Entity
@Table(name = "work_orders")
public class WorkOrder extends PanacheEntityBase {
    @Id
    @Column(name = "work_order_id")
    public String workOrderId;
    public long seq;
    @Column(name = "order_id")
    public String orderId;
    @Column(name = "line_item_id")
    public String lineItemId;
    public String color;
    @Column(name = "extra_seconds")
    public int extraSeconds;
    public int attempt;
    public String state;
    public boolean allocated;
    /** 模擬の製造ラインで作る (棚のワークを使わない)。 */
    public boolean simulated;
    @Column(name = "steps_done")
    public int stepsDone;
    @Column(name = "plan_version")
    public long planVersion;
    @Column(name = "planned_start_at")
    public Instant plannedStartAt;
    @Column(name = "planned_end_at")
    public Instant plannedEndAt;
    @Column(name = "published_state")
    public String publishedState;
    @Column(name = "published_end_at")
    public Instant publishedEndAt;
    @Column(name = "started_at")
    public Instant startedAt;
    @Column(name = "step_started_at")
    public Instant stepStartedAt;
    /** 指示した時点の計画から決める期限。過ぎても終わらなければ、判断待ちにする。 */
    public boolean express;
    /** 取り寄せの部品が届く時刻。なければ null */
    @Column(name = "ready_at")
    public Instant readyAt;
    /** 使うオプション部品 (カンマ区切り) */
    @Column(name = "part_ids")
    public String partIds = "";
    /** 製造で使う部品。標準構成とオプションを、個数の分だけ並べる。なければ part_ids を使う */
    @Column(name = "consume_part_ids")
    public String consumeParts;
    /** 機材の品目 */
    public String item;
    /** 部品を引き当てている */
    @Column(name = "holds_parts")
    public boolean holdsParts;
    /** 確定納期の限度。特急が追い越すときも、これより遅らせない */
    @Column(name = "due_by")
    public Instant dueBy;
    @Column(name = "deadline_at")
    public Instant deadlineAt;
    @Column(name = "sent_at")
    public Instant sentAt;
    public boolean replied;
    @Column(name = "delay_approved")
    public boolean delayApproved;
}
