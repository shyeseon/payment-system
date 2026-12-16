-- 1단계 스키마 (설계서 10장). 상태 값: 문자열 + CHECK (10.1)
-- 시각은 UTC(timestamptz), 정산 기준일은 KST로 계산한 date 컬럼 (10.1)

CREATE TABLE IF NOT EXISTS member (
    id              bigserial PRIMARY KEY,
    email           varchar(200) NOT NULL UNIQUE,
    password_hash   varchar(100) NOT NULL,
    name            varchar(100) NOT NULL,
    role            varchar(20)  NOT NULL CHECK (role IN ('CUSTOMER','OWNER','ADMIN')),
    created_at      timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS auth_token (
    id              bigserial PRIMARY KEY,
    member_id       bigint NOT NULL REFERENCES member(id),
    token_hash      varchar(64) NOT NULL UNIQUE,
    kind            varchar(10) NOT NULL CHECK (kind IN ('ACCESS','REFRESH')),
    expires_at      timestamptz NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_token_member ON auth_token(member_id);

CREATE TABLE IF NOT EXISTS restaurant (
    id               bigserial PRIMARY KEY,
    owner_member_id  bigint NOT NULL UNIQUE REFERENCES member(id),  -- 사장님 계정 하나에 식당 하나 (2장 [안])
    name             varchar(200) NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS restaurant_policy (
    id                  bigserial PRIMARY KEY,
    restaurant_id       bigint NOT NULL REFERENCES restaurant(id),
    deposit_per_person  integer NOT NULL CHECK (deposit_per_person >= 0),
    created_at          timestamptz NOT NULL DEFAULT now()          -- 최신 행이 현재 정책 (6.4)
);
CREATE INDEX IF NOT EXISTS idx_policy_restaurant ON restaurant_policy(restaurant_id, created_at DESC);

CREATE TABLE IF NOT EXISTS seat_slot (
    id              bigserial PRIMARY KEY,
    restaurant_id   bigint NOT NULL REFERENCES restaurant(id),
    slot_at         timestamptz NOT NULL,
    total_seats     integer NOT NULL CHECK (total_seats > 0),
    reserved_count  integer NOT NULL DEFAULT 0 CHECK (reserved_count >= 0 AND reserved_count <= total_seats),
    UNIQUE (restaurant_id, slot_at)                                  -- 좌석 조회와 선점 (10.3)
);

CREATE TABLE IF NOT EXISTS orders (
    id               bigserial PRIMARY KEY,
    member_id        bigint NOT NULL REFERENCES member(id),
    restaurant_id    bigint NOT NULL REFERENCES restaurant(id),
    seat_slot_id     bigint NOT NULL REFERENCES seat_slot(id),
    slot_at          timestamptz NOT NULL,                           -- 주문에 복사 (10.2)
    headcount        integer NOT NULL CHECK (headcount > 0),
    deposit_amount   bigint  NOT NULL CHECK (deposit_amount >= 0),   -- 예약 시점 정책 복사
    fee_rate_bps     integer NOT NULL,
    refund_rule      jsonb   NOT NULL,                               -- 환불 규정 복사
    status           varchar(20) NOT NULL CHECK (status IN
        ('PENDING_PAYMENT','CONFIRMED','CANCELED','EXPIRED','PAYMENT_FAILED','AWAITING_CONFIRM','VISITED','NO_SHOW')),
    idempotency_key  varchar(64) NOT NULL,
    hold_expires_at  timestamptz,
    confirmed_by     varchar(10) CHECK (confirmed_by IN ('OWNER','SYSTEM','ADMIN')), -- 처리 주체 (4.3)
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    UNIQUE (member_id, idempotency_key)                              -- 중복 주문 방지 (6.7)
);
CREATE INDEX IF NOT EXISTS idx_orders_member ON orders(member_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_orders_restaurant_slot ON orders(restaurant_id, slot_at);
CREATE INDEX IF NOT EXISTS idx_orders_awaiting ON orders(slot_at) WHERE status = 'AWAITING_CONFIRM';
CREATE INDEX IF NOT EXISTS idx_orders_pending ON orders(hold_expires_at) WHERE status = 'PENDING_PAYMENT';

CREATE TABLE IF NOT EXISTS payment (
    id                   bigserial PRIMARY KEY,
    payment_key          varchar(32) NOT NULL UNIQUE,                -- 결제 ID: UUID 32자 (6.6)
    order_id             bigint NOT NULL REFERENCES orders(id),
    kind                 varchar(20) NOT NULL CHECK (kind IN ('DEPOSIT','MEAL')),
    method               varchar(20) NOT NULL CHECK (method IN ('CARD','EASY_PAY')),
    amount               bigint NOT NULL CHECK (amount > 0),
    remaining_cancelable bigint NOT NULL,
    status               varchar(20) NOT NULL CHECK (status IN
        ('PENDING','CONFIRMING','APPROVED','PARTIAL_CANCELED','CANCELED','FAILED')),
    pg_channel           varchar(20) NOT NULL,
    pg_tx_id             varchar(64) UNIQUE,                         -- 중복 반영 방지, 대사 매칭 (10.3)
    approved_at          timestamptz,
    capture_date         date,                                       -- 매입 기준일 (6.5)
    confirming_reason    varchar(200),
    confirm_deadline     timestamptz,                                -- 확인 중 기한 30분 (4.5)
    next_requery_at      timestamptz,
    requery_count        integer NOT NULL DEFAULT 0,
    raw_response         jsonb,
    created_at           timestamptz NOT NULL DEFAULT now(),
    updated_at           timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_payment_order ON payment(order_id);
CREATE INDEX IF NOT EXISTS idx_payment_confirming ON payment(next_requery_at) WHERE status = 'CONFIRMING';

CREATE TABLE IF NOT EXISTS payment_event (
    id                  bigserial PRIMARY KEY,
    webhook_message_id  varchar(100) NOT NULL UNIQUE,                -- 한 번만 처리 (6.7)
    payment_key         varchar(32),
    event_type          varchar(50),
    body                jsonb,
    processed           boolean NOT NULL DEFAULT false,
    received_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_payment_event_unprocessed ON payment_event(received_at) WHERE processed = false;

CREATE TABLE IF NOT EXISTS refund_request (
    id             bigserial PRIMARY KEY,
    order_id       bigint NOT NULL REFERENCES orders(id),
    payment_id     bigint NOT NULL REFERENCES payment(id),
    refund_key     varchar(64) NOT NULL,
    amount         bigint NOT NULL CHECK (amount > 0),
    reason         varchar(50) NOT NULL,                             -- VISIT / CANCEL / AUTO_VISIT / ADMIN
    status         varchar(20) NOT NULL CHECK (status IN ('REQUESTED','RETRY_WAIT','DONE','FAILED')),
    retry_count    integer NOT NULL DEFAULT 0,
    next_retry_at  timestamptz,
    done_at        timestamptz,
    created_at     timestamptz NOT NULL DEFAULT now(),
    UNIQUE (order_id, refund_key)                                    -- 환불 멱등성 (6.7)
);
CREATE INDEX IF NOT EXISTS idx_refund_retry ON refund_request(next_retry_at) WHERE status = 'RETRY_WAIT';

CREATE TABLE IF NOT EXISTS settlement_ledger (
    id             bigserial PRIMARY KEY,
    restaurant_id  bigint NOT NULL REFERENCES restaurant(id),
    order_id       bigint NOT NULL REFERENCES orders(id),
    payment_id     bigint REFERENCES payment(id),                    -- 전액 포인트 결제는 NULL
    entry_type     varchar(30) NOT NULL CHECK (entry_type IN ('NOSHOW_PENALTY','LATE_CANCEL_PENALTY','AUTO_PAYMENT')),
    gross_amount   bigint NOT NULL,
    fee_amount     bigint NOT NULL,                                  -- 3.0% 건별, 원 미만 절사 (16.2)
    net_amount     bigint NOT NULL,
    event_date     date NOT NULL,                                    -- KST 기준
    due_date       date NOT NULL,                                    -- 2영업일 뒤 (16.2)
    status         varchar(10) NOT NULL CHECK (status IN ('PENDING','HOLD','PAID')),
    payout_id      bigint,
    created_at     timestamptz NOT NULL DEFAULT now(),
    UNIQUE (order_id, entry_type)
);
CREATE INDEX IF NOT EXISTS idx_ledger_restaurant ON settlement_ledger(restaurant_id, event_date);
CREATE INDEX IF NOT EXISTS idx_ledger_due ON settlement_ledger(due_date) WHERE status = 'PENDING';

CREATE TABLE IF NOT EXISTS payout (
    id             bigserial PRIMARY KEY,
    restaurant_id  bigint NOT NULL REFERENCES restaurant(id),
    payout_date    date NOT NULL,
    amount         bigint NOT NULL,
    status         varchar(10) NOT NULL CHECK (status IN ('DONE','FAILED')),
    fail_reason    varchar(200),
    created_at     timestamptz NOT NULL DEFAULT now()
);

-- 가짜 PG가 만든 정산 내역 (9.4, 16.3)
CREATE TABLE IF NOT EXISTS pg_settlement_record (
    id           bigserial PRIMARY KEY,
    pg_channel   varchar(20) NOT NULL,
    record_type  varchar(10) NOT NULL CHECK (record_type IN ('PAYMENT','CANCEL')),
    pg_tx_id     varchar(64) NOT NULL,
    payment_key  varchar(32),
    amount       bigint NOT NULL,
    settled_date date NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_pg_settle_date ON pg_settlement_record(settled_date);

CREATE TABLE IF NOT EXISTS recon_result (
    id           bigserial PRIMARY KEY,
    recon_date   date NOT NULL,
    record_type  varchar(10) NOT NULL,
    payment_key  varchar(32),
    pg_tx_id     varchar(64),
    status       varchar(20) NOT NULL CHECK (status IN
        ('MATCHED','AMOUNT_MISMATCH','ONLY_INTERNAL','ONLY_PG','CANCEL_MISSING','DUPLICATE')),
    detail       varchar(500),
    resolved     boolean NOT NULL DEFAULT false,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_recon_date ON recon_result(recon_date, status);

CREATE TABLE IF NOT EXISTS daily_balance (
    id               bigserial PRIMARY KEY,
    balance_date     date NOT NULL UNIQUE,
    prev_balance     bigint NOT NULL,
    paid_in          bigint NOT NULL,
    refunded         bigint NOT NULL,
    point_in         bigint NOT NULL DEFAULT 0,                      -- 포인트 사용분 충당 (2단계)
    paid_out         bigint NOT NULL,
    fee_out          bigint NOT NULL,                                -- 수수료 대체 (16.5)
    expected_balance bigint NOT NULL,
    actual_balance   bigint NOT NULL,
    matched          boolean NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS manual_review_queue (
    id           bigserial PRIMARY KEY,
    kind         varchar(30) NOT NULL,                               -- PAYMENT_UNRESOLVED / AMOUNT_MISMATCH / REFUND_EXHAUSTED / RECON
    ref_type     varchar(20) NOT NULL,
    ref_id       bigint NOT NULL,
    reason       varchar(500) NOT NULL,
    status       varchar(10) NOT NULL CHECK (status IN ('OPEN','RESOLVED')),
    action_note  varchar(500),
    resolved_by  bigint,
    created_at   timestamptz NOT NULL DEFAULT now(),
    resolved_at  timestamptz
);
CREATE INDEX IF NOT EXISTS idx_mrq_open ON manual_review_queue(created_at) WHERE status = 'OPEN';

CREATE TABLE IF NOT EXISTS notification_outbox (
    id          bigserial PRIMARY KEY,
    member_id   bigint NOT NULL,
    channel     varchar(20) NOT NULL DEFAULT 'WEBPUSH',              -- 앱 푸시로 교체 가능 (12.3)
    title       varchar(200) NOT NULL,
    body        varchar(500) NOT NULL,
    status      varchar(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SENT')),
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS transaction_history (                      -- 거래 이력: 삭제하지 않음 (15장)
    id          bigserial PRIMARY KEY,
    order_id    bigint,
    payment_id  bigint,
    event       varchar(50) NOT NULL,
    from_status varchar(20),
    to_status   varchar(20),
    actor       varchar(50) NOT NULL,
    detail      varchar(500),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_history_order ON transaction_history(order_id);

CREATE TABLE IF NOT EXISTS audit_log (                                -- 감사 기록: 수정·삭제 불가 (15장)
    id               bigserial PRIMARY KEY,
    actor_member_id  bigint,
    action           varchar(50) NOT NULL,
    target_type      varchar(30) NOT NULL,
    target_id        varchar(60) NOT NULL,
    detail           varchar(1000),
    created_at       timestamptz NOT NULL DEFAULT now()
);

-- ===== 2단계 (설계서 5장, 13.5) =====

-- 기존 DB 반영: 재기동마다 실행돼도 안전한 멱등 변경
ALTER TABLE orders ADD COLUMN IF NOT EXISTS auto_pay boolean NOT NULL DEFAULT false;
ALTER TABLE payment DROP CONSTRAINT IF EXISTS payment_kind_check;
ALTER TABLE payment ADD CONSTRAINT payment_kind_check CHECK (kind IN ('DEPOSIT','MEAL'));
ALTER TABLE settlement_ledger DROP CONSTRAINT IF EXISTS settlement_ledger_entry_type_check;
ALTER TABLE settlement_ledger ADD CONSTRAINT settlement_ledger_entry_type_check
    CHECK (entry_type IN ('NOSHOW_PENALTY','LATE_CANCEL_PENALTY','AUTO_PAYMENT'));
ALTER TABLE settlement_ledger ALTER COLUMN payment_id DROP NOT NULL;  -- 전액 포인트 결제는 PG 결제 행이 없음
ALTER TABLE daily_balance ADD COLUMN IF NOT EXISTS point_in bigint NOT NULL DEFAULT 0; -- 포인트 사용분 충당 (16.5 확장)
ALTER TABLE notification_outbox ADD COLUMN IF NOT EXISTS link varchar(300);            -- 승인 화면 링크 (5.3)

-- 결제 비밀번호: 로그인 비밀번호와 별개, 5회 실패 잠금 (13.5)
CREATE TABLE IF NOT EXISTS pay_password (
    member_id      bigint PRIMARY KEY REFERENCES member(id),
    password_hash  varchar(100) NOT NULL,
    fail_count     integer NOT NULL DEFAULT 0,
    locked         boolean NOT NULL DEFAULT false,
    updated_at     timestamptz NOT NULL DEFAULT now()
);

-- 일회용 결제 인증 값: 대상·금액에 묶이고 5분 유효, 한 번 쓰면 소멸 (13.5)
CREATE TABLE IF NOT EXISTS payment_confirmation (
    id           bigserial PRIMARY KEY,
    member_id    bigint NOT NULL REFERENCES member(id),
    target_type  varchar(20) NOT NULL,              -- ORDER | AUTO_PAY
    target_id    bigint NOT NULL,
    amount       bigint NOT NULL,
    token_hash   varchar(64) NOT NULL UNIQUE,
    method       varchar(20) NOT NULL,              -- PASSWORD (패스키는 클라이언트 구현체 추가 시)
    used         boolean NOT NULL DEFAULT false,
    expires_at   timestamptz NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now()
);

-- 빌링키: 발급은 PG 직접 전달 방식, 본문은 암호화 저장 (5.2)
CREATE TABLE IF NOT EXISTS billing_key (
    id               bigserial PRIMARY KEY,
    member_id        bigint NOT NULL REFERENCES member(id),
    pg_channel       varchar(20) NOT NULL,
    billing_key_enc  text NOT NULL,
    card_label       varchar(50) NOT NULL,
    status           varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','BLOCKED','DELETED')),
    block_reason     varchar(200),
    created_at       timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_billing_key_active ON billing_key(member_id) WHERE status = 'ACTIVE';

-- 푸시 구독 기기 테이블 (5.5, 12.3)
CREATE TABLE IF NOT EXISTS push_subscription (
    id          bigserial PRIMARY KEY,
    member_id   bigint NOT NULL REFERENCES member(id),
    endpoint    varchar(500) NOT NULL UNIQUE,
    sub_json    jsonb NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_push_member ON push_subscription(member_id);

-- 포인트: 보유와 예약 중 분리, 사용 가능 = 보유 − 예약 중 (5.4)
CREATE TABLE IF NOT EXISTS point_balance (
    member_id  bigint PRIMARY KEY REFERENCES member(id),
    balance    bigint NOT NULL DEFAULT 0 CHECK (balance >= 0),
    reserved   bigint NOT NULL DEFAULT 0 CHECK (reserved >= 0 AND reserved <= balance)
);

CREATE TABLE IF NOT EXISTS point_ledger (
    id          bigserial PRIMARY KEY,
    member_id   bigint NOT NULL REFERENCES member(id),
    kind        varchar(12) NOT NULL CHECK (kind IN ('EARN','USE','RESTORE','EARN_REVERT')),
    amount      bigint NOT NULL CHECK (amount > 0),
    ref_type    varchar(20),
    ref_id      bigint,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_point_ledger_member ON point_ledger(member_id, created_at DESC);

-- 자동결제 요청: 승인 대기 5분 만료 (5.1, 5.3)
CREATE TABLE IF NOT EXISTS auto_payment_request (
    id              bigserial PRIMARY KEY,
    order_id        bigint NOT NULL REFERENCES orders(id),
    restaurant_id   bigint NOT NULL REFERENCES restaurant(id),
    member_id       bigint NOT NULL REFERENCES member(id),
    amount          bigint NOT NULL CHECK (amount > 0),
    point_amount    bigint NOT NULL DEFAULT 0 CHECK (point_amount >= 0),
    card_amount     bigint NOT NULL CHECK (card_amount >= 0),
    status          varchar(20) NOT NULL CHECK (status IN
        ('PENDING_APPROVAL','CHARGING','PAID','DECLINED','EXPIRED','CANCELED','FAILED','REFUNDED')),
    payment_id      bigint,
    billing_key_id  bigint,
    fail_reason     varchar(200),
    expires_at      timestamptz NOT NULL,
    decided_at      timestamptz,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_autopay_pending ON auto_payment_request(order_id)
    WHERE status IN ('PENDING_APPROVAL','CHARGING');
CREATE INDEX IF NOT EXISTS idx_autopay_expire ON auto_payment_request(expires_at) WHERE status = 'PENDING_APPROVAL';
CREATE INDEX IF NOT EXISTS idx_autopay_member ON auto_payment_request(member_id, created_at DESC);

-- 가짜 PG의 빌링키 장부 (외부 시스템 흉내)
CREATE TABLE IF NOT EXISTS fake_pg_billing_key (
    id              bigserial PRIMARY KEY,
    billing_key     varchar(64) NOT NULL UNIQUE,
    card_label      varchar(50) NOT NULL,
    always_decline  boolean NOT NULL DEFAULT false,   -- 한도 초과 카드 흉내
    status          varchar(10) NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED','DELETED'))
);

-- 가짜 PG의 자체 장부 (외부 시스템 흉내)
CREATE TABLE IF NOT EXISTS fake_pg_payment (
    id              bigserial PRIMARY KEY,
    pg_channel      varchar(20) NOT NULL,
    pg_tx_id        varchar(64) NOT NULL UNIQUE,
    payment_key     varchar(32) NOT NULL UNIQUE,
    amount          bigint NOT NULL,
    canceled_amount bigint NOT NULL DEFAULT 0,
    status          varchar(20) NOT NULL CHECK (status IN ('APPROVED','PARTIAL_CANCELED','CANCELED')),
    approved_at     timestamptz NOT NULL DEFAULT now()
);

-- ===== PG 라우팅·토스페이먼츠 =====
ALTER TABLE payment ADD COLUMN IF NOT EXISTS pg_payment_key varchar(200);   -- PG가 발급한 결제 키 (토스 paymentKey)
-- 구매자 식별 키: 유추할 수 없는 값이어야 해서 회원 ID와 별도로 둔다
ALTER TABLE member ADD COLUMN IF NOT EXISTS customer_key varchar(64) NOT NULL DEFAULT gen_random_uuid()::text;
ALTER TABLE fake_pg_payment DROP CONSTRAINT IF EXISTS fake_pg_payment_status_check;
ALTER TABLE fake_pg_payment ADD CONSTRAINT fake_pg_payment_status_check
    CHECK (status IN ('IN_PROGRESS','APPROVED','PARTIAL_CANCELED','CANCELED'));
