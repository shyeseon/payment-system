#!/usr/bin/env python3
"""전체 흐름 스모크 테스트.

사용: PG_CHANNELS=FAKE_A CONFIRM_BEFORE_SLOT=true docker compose up -d 후  python3 scripts/smoke.py  (가짜 PG 전용)
검증(1단계): 예약→결제→확정, 멱등성, 방문 확정 전액 환불, 노쇼 위약금, 늦은 취소 부분 환불,
      동시 예약(초과 예약 방지), 대사, 지급, 잔액 대사
검증(2단계): 결제 비밀번호·일회용 인증 토큰, 카드(빌링키) 등록, 매장 자동결제 승인/거절/실패/환불,
      포인트 적립·혼합 결제·복구, 5회 실패 잠금과 해제
검증(설정·정산서): 식당 등록과 정책 변경, 좌석 설정, 할부 제한, 공휴일에 따른 지급일, 정산서, 패스키 거절
"""
import concurrent.futures
import datetime
import http.cookiejar
import json
import os
import sys
import urllib.request
import uuid
from zoneinfo import ZoneInfo

BASE = os.environ.get("BASE_URL", "http://localhost:8080")
PW = "password123!"
KST = ZoneInfo("Asia/Seoul")

passed = 0
failed = 0


def check(name, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
        print(f"  ok   {name}")
    else:
        failed += 1
        print(f"  FAIL {name} {detail}")


class Client:
    def __init__(self):
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))

    def call(self, method, path, body=None, expect_error=False):
        req = urllib.request.Request(BASE + path, method=method)
        data = None
        if body is not None:
            req.add_header("Content-Type", "application/json")
            data = json.dumps(body).encode()
        try:
            with self.opener.open(req, data) as res:
                return res.status, json.loads(res.read() or b"null")
        except urllib.error.HTTPError as e:
            payload = e.read()
            parsed = json.loads(payload) if payload else None
            if not expect_error and e.code >= 500:
                print(f"  !! {method} {path} -> {e.code} {parsed}")
            return e.code, parsed

    def download(self, path):
        with self.opener.open(BASE + path) as res:
            return res.headers, res.read().decode()

    def login(self, email):
        status, body = self.call("POST", "/api/v1/auth/login", {"email": email, "password": PW})
        assert status == 200, f"login failed {email}: {body}"
        return body


def auth_token(client, target_type, target_id, amount):
    """결제 인증: 결제 비밀번호로 일회용 확인 토큰 발급 (13.5)"""
    st, r = client.call("POST", "/api/v1/payment-auth/confirmations",
                        {"password": "123456", "targetType": target_type,
                         "targetId": target_id, "amount": amount})
    assert st == 200, f"payment auth failed: {r}"
    return r["confirmationToken"]


def confirm_payment(client, order_id, amount):
    tok = auth_token(client, "ORDER", order_id, amount)
    return client.call("POST", f"/api/v1/orders/{order_id}/confirm-payment", {"confirmationToken": tok})


def main():
    customer, owner1, owner2, admin = Client(), Client(), Client(), Client()
    customer.login("customer@demo.io")
    owner1.login("owner1@demo.io")
    owner2.login("owner2@demo.io")
    admin.login("admin@demo.io")

    # 결제 비밀번호 준비 (이미 있으면 같은 값으로 변경)
    st, r = customer.call("PUT", "/api/v1/members/pay-password",
                          {"password": "123456", "currentPassword": "123456"})
    assert st == 200, f"pay-password setup failed: {r}"
    today = datetime.datetime.now(KST).date()
    tomorrow = (today + datetime.timedelta(days=1)).isoformat()

    _, restaurants = customer.call("GET", "/api/v1/restaurants")
    paid_rest = next(r for r in restaurants if r["depositPerPerson"] > 0)
    free_rest = next(r for r in restaurants if r["depositPerPerson"] == 0)
    _, slots = customer.call("GET", f"/api/v1/restaurants/{paid_rest['id']}/slots?date={tomorrow}")
    slot = slots[0]

    print("== 예약 + 결제 확정 ==")
    idem = str(uuid.uuid4())
    _, order = customer.call("POST", "/api/v1/orders",
                             {"slotId": slot["slotId"], "headcount": 2, "idempotencyKey": idem, "method": "CARD"})
    check("주문 생성(결제 대기)", order["status"] == "PENDING_PAYMENT", order)
    deposit = order["depositAmount"]
    check("예약금 = 1인 예약금 × 인원", deposit == paid_rest["depositPerPerson"] * 2)

    _, dup = customer.call("POST", "/api/v1/orders",
                           {"slotId": slot["slotId"], "headcount": 2, "idempotencyKey": idem, "method": "CARD"})
    check("멱등성: 같은 키는 같은 주문", dup["orderId"] == order["orderId"], dup)

    customer.call("POST", "/fakepg/checkout", {"paymentKey": order["paymentKey"], "amount": deposit})
    st, noauth = customer.call("POST", f"/api/v1/orders/{order['orderId']}/confirm-payment", expect_error=True)
    check("인증 토큰 없는 확정 차단", st == 401 and noauth.get("code") == "PAY-3006", noauth)
    _, confirm = confirm_payment(customer, order["orderId"], deposit)
    check("결제 확정 → 예약 확정", confirm["orderStatus"] == "CONFIRMED", confirm)
    _, confirm2 = customer.call("POST", f"/api/v1/orders/{order['orderId']}/confirm-payment")
    check("확정 재요청 멱등(재인증 불필요)", confirm2["orderStatus"] == "CONFIRMED")

    print("== 방문 확정 → 전액 환불 ==")
    status, visit = owner1.call("POST", f"/api/v1/owner/orders/{order['orderId']}/visit")
    if visit.get("code") == "RSV-2007":
        sys.exit("내일 예약으로 확정을 시험하므로 CONFIRM_BEFORE_SLOT=true로 실행해야 합니다")
    check("방문 확정", status == 200 and visit["status"] == "VISITED", visit)
    check("전액 환불 완료", visit.get("refundStatus") == "DONE", visit)
    _, detail = customer.call("GET", f"/api/v1/orders/{order['orderId']}")
    check("고객 환불 내역 확인", any(r["status"] == "DONE" and r["amount"] == deposit for r in detail["refunds"]))

    print("== 노쇼 → 위약금 정산 ==")
    _, o2 = customer.call("POST", "/api/v1/orders",
                          {"slotId": slot["slotId"], "headcount": 1, "idempotencyKey": str(uuid.uuid4()), "method": "CARD"})
    customer.call("POST", "/fakepg/checkout", {"paymentKey": o2["paymentKey"], "amount": o2["depositAmount"]})
    confirm_payment(customer, o2["orderId"], o2["depositAmount"])
    status, noshow = owner1.call("POST", f"/api/v1/owner/orders/{o2['orderId']}/noshow")
    check("노쇼 확정", status == 200 and noshow["status"] == "NO_SHOW", noshow)
    _, stl = owner1.call("GET", f"/api/v1/owner/settlements?from={today}&to={today}")
    entry = next((l for l in stl["ledgers"] if l["orderId"] == o2["orderId"]), None)
    fee = o2["depositAmount"] * 300 // 10000
    check("노쇼 원장: 예약금 − 수수료 3%", entry and entry["net"] == o2["depositAmount"] - fee, entry)

    print("== 늦은 취소(1일 전) → 50% 환불 + 위약금 ==")
    _, o3 = customer.call("POST", "/api/v1/orders",
                          {"slotId": slot["slotId"], "headcount": 2, "idempotencyKey": str(uuid.uuid4()), "method": "CARD"})
    customer.call("POST", "/fakepg/checkout", {"paymentKey": o3["paymentKey"], "amount": o3["depositAmount"]})
    confirm_payment(customer, o3["orderId"], o3["depositAmount"])
    _, cancel = customer.call("POST", f"/api/v1/orders/{o3['orderId']}/cancel", {"refundKey": "c-" + str(o3["orderId"])})
    check("50% 환불", cancel["refundAmount"] == o3["depositAmount"] // 2, cancel)
    check("나머지는 위약금", cancel["penalty"] == o3["depositAmount"] - cancel["refundAmount"], cancel)
    _, cancel_dup = customer.call("POST", f"/api/v1/orders/{o3['orderId']}/cancel",
                                  {"refundKey": "c2-" + str(o3["orderId"])}, expect_error=True)
    check("취소 재요청은 거절(상태 전이 차단)", cancel_dup.get("code") == "RSV-2004", cancel_dup)

    print("== 결제창 실패/타인 접근 ==")
    _, o4 = customer.call("POST", "/api/v1/orders",
                          {"slotId": slot["slotId"], "headcount": 1, "idempotencyKey": str(uuid.uuid4()), "method": "CARD"})
    tok4 = auth_token(customer, "ORDER", o4["orderId"], o4["depositAmount"])
    status, conf_fail = customer.call("POST", f"/api/v1/orders/{o4['orderId']}/confirm-payment",
                                      {"confirmationToken": tok4}, expect_error=True)
    check("미결제 확정 요청 → 확인 중(202)", status == 202 and conf_fail.get("code") == "PAY-3003", conf_fail)
    status, reuse = customer.call("POST", f"/api/v1/orders/{o4['orderId']}/confirm-payment",
                                  {"confirmationToken": tok4}, expect_error=True)
    check("확인 중 재확인은 토큰 불필요(202 유지)", status == 202 and reuse.get("code") == "PAY-3003", reuse)
    status, _ = owner2.call("POST", f"/api/v1/owner/orders/{o2['orderId']}/visit", expect_error=True)
    check("남의 식당 주문 확정 차단", status == 404)
    status, _ = Client().call("GET", "/api/v1/orders/my", expect_error=True)
    check("비로그인 차단", status == 401)

    print("== 예약금 0원 예약 + 동시 보유 제한 ==")
    _, fslots = customer.call("GET", f"/api/v1/restaurants/{free_rest['id']}/slots?date={tomorrow}")
    results = []
    for i in range(4):
        st, r = customer.call("POST", "/api/v1/orders",
                              {"slotId": fslots[0]["slotId"], "headcount": 1,
                               "idempotencyKey": str(uuid.uuid4()), "method": "CARD"}, expect_error=True)
        results.append((st, r))
    check("예약금 0원은 즉시 확정", results[0][1]["status"] == "CONFIRMED", results[0])
    check("동시 보유 3건 제한", results[3][0] == 409 and results[3][1].get("code") == "RSV-2005", results[3])

    print("== 동시 예약: 좌석 초과 방지 ==")
    _, slots2 = customer.call("GET", f"/api/v1/restaurants/{paid_rest['id']}/slots?date={tomorrow}")
    slot2 = slots2[1]
    remaining = slot2["remainingSeats"]

    def try_reserve(_):
        c = Client()
        c.login("customer@demo.io")
        st, r = c.call("POST", "/api/v1/orders",
                       {"slotId": slot2["slotId"], "headcount": 1,
                        "idempotencyKey": str(uuid.uuid4()), "method": "CARD"}, expect_error=True)
        return st == 200

    with concurrent.futures.ThreadPoolExecutor(max_workers=30) as pool:
        outcomes = list(pool.map(try_reserve, range(remaining + 10)))
    success = sum(outcomes)
    _, slots3 = customer.call("GET", f"/api/v1/restaurants/{paid_rest['id']}/slots?date={tomorrow}")
    left = next(s for s in slots3 if s["slotId"] == slot2["slotId"])["remainingSeats"]
    check(f"성공 수 = 잔여 좌석 수 ({success}/{remaining})", success == remaining and left == 0,
          f"success={success} remaining_before={remaining} after={left}")

    print("== 매장 자동결제: 카드 등록 + 승인 ==")
    _, bk = customer.call("POST", "/fakepg/issue-billing-key", {"cardLabel": "스모크카드"})
    _, reg = customer.call("POST", "/api/v1/billing-keys",
                           {"authKey": bk["billingKey"]})
    check("카드(빌링키) 등록", "billingKeyId" in reg, reg)
    customer.call("POST", "/api/v1/push/subscriptions",
                  {"endpoint": "smoke-" + str(uuid.uuid4()), "subscriptionJson": "{}"})

    def autopay_order():
        _, o = customer.call("POST", "/api/v1/orders",
                             {"slotId": slot["slotId"], "headcount": 1,
                              "idempotencyKey": str(uuid.uuid4()), "method": "CARD", "autoPay": True})
        customer.call("POST", "/fakepg/checkout", {"paymentKey": o["paymentKey"], "amount": o["depositAmount"]})
        confirm_payment(customer, o["orderId"], o["depositAmount"])
        return o["orderId"]

    ao1 = autopay_order()
    _, apr1 = owner1.call("POST", "/api/v1/owner/auto-payments", {"orderId": ao1, "amount": 30000})
    check("결제 요청 생성(승인 대기)", apr1["status"] == "PENDING_APPROVAL", apr1)
    st, dup_req = owner1.call("POST", "/api/v1/owner/auto-payments",
                              {"orderId": ao1, "amount": 30000}, expect_error=True)
    check("같은 주문 중복 요청 차단", st == 409 and dup_req.get("code") == "RSV-2002", dup_req)
    _, my_reqs = customer.call("GET", "/api/v1/auto-payments")
    check("승인 대기가 고객 화면에 표시", any(r["id"] == apr1["requestId"]
                                   and r["status"] == "PENDING_APPROVAL" for r in my_reqs))
    st, bad_pw = customer.call("POST", "/api/v1/payment-auth/confirmations",
                               {"password": "000000", "targetType": "AUTO_PAY",
                                "targetId": apr1["requestId"], "amount": 30000}, expect_error=True)
    check("결제 비밀번호 오류", st == 401 and bad_pw.get("code") == "MEM-1003", bad_pw)
    st, no_tok = customer.call("POST", f"/api/v1/auto-payments/{apr1['requestId']}/approve",
                               {"pointAmount": 0}, expect_error=True)
    check("인증 없는 승인 차단", st == 401 and no_tok.get("code") == "PAY-3006", no_tok)
    tok = auth_token(customer, "AUTO_PAY", apr1["requestId"], 30000)
    _, ap1 = customer.call("POST", f"/api/v1/auto-payments/{apr1['requestId']}/approve",
                           {"pointAmount": 0, "confirmationToken": tok})
    check("자동결제 승인 → 결제 완료", ap1["status"] == "PAID" and ap1["cardAmount"] == 30000, ap1)
    _, pts = customer.call("GET", "/api/v1/points")
    check("포인트 1% 적립", pts["available"] == 300, pts)
    _, stl2 = owner1.call("GET", f"/api/v1/owner/settlements?from={today}&to={today}")
    ap_entry = next((l for l in stl2["ledgers"] if l["orderId"] == ao1 and l["entryType"] == "AUTO_PAYMENT"), None)
    check("자동결제 원장: 금액 − 수수료 3%", ap_entry and ap_entry["net"] == 30000 - 900, ap_entry)

    owner1.call("POST", f"/api/v1/owner/orders/{ao1}/noshow")
    _, rv = admin.call("POST", f"/api/v1/admin/orders/{ao1}/revert-confirm")
    _, stl3 = owner1.call("GET", f"/api/v1/owner/settlements?from={today}&to={today}")
    check("노쇼 정정: 위약금만 회수하고 식사비 원장은 유지",
          rv.get("reverted") is True
          and [l["entryType"] for l in stl3["ledgers"] if l["orderId"] == ao1] == ["AUTO_PAYMENT"], stl3)

    _, v1 = owner1.call("POST", f"/api/v1/owner/orders/{ao1}/visit")
    _, ao1_detail = customer.call("GET", f"/api/v1/orders/{ao1}")
    check("자동결제 후 방문 확정: 식사비가 아니라 예약금만 환불",
          [r["amount"] for r in ao1_detail["refunds"]] == [paid_rest["depositPerPerson"]], ao1_detail["refunds"])
    st, _ = customer.call("GET", "/api/v1/%61dmin/manual-reviews", expect_error=True)
    check("인코딩한 주소로 운영자 권한 우회 차단", st == 403, st)

    print("== 혼합 결제(포인트+카드) + 환불 ==")
    ao2 = autopay_order()
    _, apr2 = owner1.call("POST", "/api/v1/owner/auto-payments", {"orderId": ao2, "amount": 10000})
    tok = auth_token(customer, "AUTO_PAY", apr2["requestId"], 10000)
    _, ap2 = customer.call("POST", f"/api/v1/auto-payments/{apr2['requestId']}/approve",
                           {"pointAmount": 300, "confirmationToken": tok})
    check("혼합 결제: 포인트 300 + 카드 9700", ap2["pointAmount"] == 300 and ap2["cardAmount"] == 9700, ap2)
    _, pts2 = customer.call("GET", "/api/v1/points")
    check("포인트 차감 후 적립(1%)", pts2["available"] == 100, pts2)
    _, rf = owner1.call("POST", f"/api/v1/owner/auto-payments/{apr2['requestId']}/refund")
    check("자동결제 전액 환불", rf["status"] == "REFUNDED", rf)
    _, pts3 = customer.call("GET", "/api/v1/points")
    check("환불 시 포인트 복구 + 적립 회수", pts3["available"] == 300, pts3)
    _, ao2_detail = customer.call("GET", f"/api/v1/orders/{ao2}")
    check("카드분 9700원 환불 완료", any(r["amount"] == 9700 and r["status"] == "DONE"
                                 for r in ao2_detail["refunds"]), ao2_detail["refunds"])

    print("== 카드 거절 / 고객 거절 ==")
    _, bad_bk = customer.call("POST", "/fakepg/issue-billing-key",
                              {"cardLabel": "한도초과카드", "simulate": "DECLINE"})
    customer.call("POST", "/api/v1/billing-keys", {"authKey": bad_bk["billingKey"]})
    _, apr3 = owner1.call("POST", "/api/v1/owner/auto-payments", {"orderId": ao2, "amount": 5000})
    tok = auth_token(customer, "AUTO_PAY", apr3["requestId"], 5000)
    st, ap3 = customer.call("POST", f"/api/v1/auto-payments/{apr3['requestId']}/approve",
                            {"pointAmount": 100, "confirmationToken": tok}, expect_error=True)
    check("카드 거절 → 결제 실패", st == 402 and ap3.get("code") == "PAY-3008", ap3)
    _, pts4 = customer.call("GET", "/api/v1/points")
    check("실패 시 예약 포인트 해제", pts4["available"] == 300, pts4)
    _, cards = customer.call("GET", "/api/v1/billing-keys")
    check("실패 카드 차단 표시", any(c["status"] == "BLOCKED" for c in cards), cards)
    st, blocked = owner1.call("POST", "/api/v1/owner/auto-payments",
                              {"orderId": ao2, "amount": 5000}, expect_error=True)
    check("카드 교체 전 자동결제 차단", st == 409 and blocked.get("code") == "RSV-2006", blocked)
    _, bk2 = customer.call("POST", "/fakepg/issue-billing-key", {"cardLabel": "새카드"})
    customer.call("POST", "/api/v1/billing-keys", {"authKey": bk2["billingKey"]})
    _, apr4 = owner1.call("POST", "/api/v1/owner/auto-payments", {"orderId": ao2, "amount": 7000})
    _, dec = customer.call("POST", f"/api/v1/auto-payments/{apr4['requestId']}/decline")
    check("고객 거절 → 요청 취소", dec["status"] == "DECLINED", dec)

    print("== 결제 비밀번호 5회 실패 잠금 ==")
    last = None
    for _ in range(5):
        st, last = customer.call("POST", "/api/v1/payment-auth/confirmations",
                                 {"password": "999999", "targetType": "ORDER",
                                  "targetId": 1, "amount": 1}, expect_error=True)
    check("5회 실패 → 잠금", last.get("code") == "MEM-1004", last)
    st, locked = customer.call("POST", "/api/v1/payment-auth/confirmations",
                               {"password": "123456", "targetType": "ORDER",
                                "targetId": 1, "amount": 1}, expect_error=True)
    check("잠긴 뒤에는 올바른 비밀번호도 거절", st == 403 and locked.get("code") == "MEM-1004", locked)
    _, unlock = admin.call("POST", "/api/v1/admin/members/2/pay-password/unlock")  # 시드 순서상 고객 ID = 2
    check("운영자 잠금 해제", unlock.get("result") == "OK", unlock)
    st, _ = customer.call("POST", "/api/v1/payment-auth/confirmations",
                          {"password": "123456", "targetType": "ORDER", "targetId": 1, "amount": 1})
    check("해제 후 인증 성공", st == 200)

    print("== 식당 설정 + 할부 ==")
    owner3 = Client()
    email = f"owner-{uuid.uuid4().hex[:8]}@demo.io"
    owner3.call("POST", "/api/v1/members/signup", {"email": email, "password": PW, "name": "최사장", "role": "OWNER"})
    owner3.login(email)
    policy = {"depositPerPerson": 30000, "autoPayEnabled": False}
    st, bad = owner3.call("POST", "/api/v1/owner/restaurant",
                          {"name": "새 식당", "policy": {**policy, "depositPerPerson": 4500}}, expect_error=True)
    check("허용 범위를 벗어난 예약금 거절", st == 400 and "depositPerPerson" in bad["details"], bad)
    _, mine = owner3.call("POST", "/api/v1/owner/restaurant", {"name": "새 식당", "policy": policy})
    check("식당 등록", mine.get("depositPerPerson") == 30000, mine)
    st, bad = owner3.call("POST", "/api/v1/owner/restaurant", {"name": "둘째 식당", "policy": policy}, expect_error=True)
    check("계정 하나에 식당 하나", st == 409 and bad.get("code") == "RSV-2008", bad)
    slots_req = {"from": tomorrow, "to": (today + datetime.timedelta(days=2)).isoformat(),
                 "times": ["12:00", "18:30"], "totalSeats": 10}
    _, made = owner3.call("POST", "/api/v1/owner/slots", slots_req)
    _, again = owner3.call("POST", "/api/v1/owner/slots", slots_req)
    check("좌석 일괄 등록, 있는 시간대는 건너뜀", made.get("created") == 4 and again.get("created") == 0, (made, again))
    _, new_slots = customer.call("GET", f"/api/v1/restaurants/{mine['restaurantId']}/slots?date={tomorrow}")
    new_slot = new_slots[0]["slotId"]

    def reserve(headcount, months, **extra):
        st, o = customer.call("POST", "/api/v1/orders", {"slotId": new_slot, "headcount": headcount,
                              "idempotencyKey": str(uuid.uuid4()), "method": "CARD", **extra}, expect_error=True)
        if st != 200:
            return o
        customer.call("POST", "/fakepg/checkout", {"paymentKey": o["paymentKey"], "amount": o["depositAmount"],
                                                   "installmentMonths": months})
        confirm_payment(customer, o["orderId"], o["depositAmount"])
        return o

    big = reserve(2, 3)
    _, big_detail = customer.call("GET", f"/api/v1/orders/{big['orderId']}")
    check("5만원 이상은 6개월까지, 실제 개월 수 저장",
          big["maxInstallmentMonths"] == 6 and big_detail["payments"][0]["installmentMonths"] == 3, big_detail)
    check("5만원 미만은 일시불만", reserve(1, 0)["maxInstallmentMonths"] == 0)
    over = reserve(2, 12)
    _, queue = admin.call("GET", "/api/v1/admin/manual-reviews?status=OPEN")
    check("허용한 개월을 넘긴 할부는 수동 확인 큐로",
          over["maxInstallmentMonths"] == 6 and any(q["kind"] == "INSTALLMENT_OVER_LIMIT" for q in queue), queue)
    no_auto = reserve(1, 0, autoPay=True)
    check("자동결제를 쓰지 않는 식당은 신청 거절", no_auto.get("code") == "RSV-2010", no_auto)
    st, bad = owner3.call("PUT", f"/api/v1/owner/slots/{new_slot}", {"totalSeats": 4}, expect_error=True)
    check("예약된 좌석보다 적게 줄일 수 없음", st == 409 and bad.get("code") == "RSV-2009", bad)
    owner3.call("PUT", f"/api/v1/owner/slots/{new_slots[1]['slotId']}", {"totalSeats": 0})
    st, full = customer.call("POST", "/api/v1/orders", {"slotId": new_slots[1]["slotId"], "headcount": 1,
                             "idempotencyKey": str(uuid.uuid4())}, expect_error=True)
    check("좌석을 0으로 닫은 시간대는 예약 불가", full.get("code") == "RSV-2001", full)
    st, _ = owner2.call("PUT", f"/api/v1/owner/slots/{new_slot}", {"totalSeats": 20}, expect_error=True)
    check("남의 식당 좌석 변경 차단", st == 404, st)
    _, changed = owner3.call("PUT", "/api/v1/owner/restaurant/policy", {**policy, "depositPerPerson": 10000})
    _, big_after = customer.call("GET", f"/api/v1/orders/{big['orderId']}")
    check("정책을 바꿔도 기존 예약금은 그대로",
          changed["depositPerPerson"] == 10000 and big_after["depositAmount"] == 60000, big_after)

    print("== 패스키 / 푸시 ==")
    st, bad = customer.call("POST", "/api/v1/members/passkeys/options", {"password": "000000"}, expect_error=True)
    check("패스키 등록에는 결제 비밀번호 필요", st == 401 and bad.get("code") == "MEM-1003", bad)
    st, opts = customer.call("POST", "/api/v1/members/passkeys/options", {"password": "123456"})
    check("패스키 등록 값 발급", st == 200 and opts["authenticatorSelection"]["userVerification"] == "required", opts)
    st, bad = customer.call("POST", "/api/v1/members/passkeys",
                            {"credentialId": "AQID", "clientDataJson": "e30", "authenticatorData": "AAAA",
                             "publicKey": "AAAA", "algorithm": -7, "label": "위조"}, expect_error=True)
    check("위조한 패스키 등록 거절", st == 401 and bad.get("code") == "MEM-1006", bad)
    st, bad = customer.call("POST", "/api/v1/payment-auth/passkey/options",
                            {"targetType": "ORDER", "targetId": 1, "amount": 1}, expect_error=True)
    check("등록한 패스키가 없으면 안내", st == 409 and bad.get("code") == "MEM-1007", bad)
    st, key = customer.call("GET", "/api/v1/push/public-key")
    check("푸시 공개 키 조회", st == 200 and "publicKey" in key, key)

    print("== 공휴일에 따른 지급일 ==")
    _, holidays = admin.call("GET", f"/api/v1/admin/holidays?year={today.year}")
    check("올해 공휴일이 등록돼 있음", len(holidays) > 0, holidays)

    def due_date():
        _, s = owner1.call("GET", f"/api/v1/owner/settlements?from={today}&to={today}")
        return next(l for l in s["ledgers"] if l["orderId"] == o2["orderId"])["dueDate"]

    before = due_date()
    _, added = admin.call("PUT", f"/api/v1/admin/holidays/{before}", {"name": "임시공휴일"})
    moved = due_date()
    admin.call("DELETE", f"/api/v1/admin/holidays/{before}")
    check("임시공휴일을 등록하면 지급일이 밀리고 지우면 돌아옴",
          added["rescheduled"] >= 1 and moved > before and due_date() == before, (before, moved))

    print("== 대사 / 지급 / 잔액 ==")
    _, recon = admin.call("POST", f"/api/v1/admin/batch/recon?date={today}")
    check("대사 실행: 불일치 0", recon["mismatches"] == 0, recon)
    _, balance = admin.call("POST", f"/api/v1/admin/batch/balance?date={today}")
    check("잔액 대사: 내부 기록과 PG 내역 일치", balance["matched"] is True, balance)
    _, inject = admin.call("POST", f"/api/v1/admin/demo/inject-discrepancies?date={today}")
    _, recon2 = admin.call("POST", f"/api/v1/admin/batch/recon?date={today}")
    check("불일치 주입 후 대사가 잡아냄", recon2["mismatches"] >= 3, recon2)
    _, payout = admin.call("POST", f"/api/v1/admin/batch/payout?date={today}")
    check("지급 실행(당일 지급분 없음)", payout["done"] == 0 and payout["failed"] == 0, payout)
    due = today + datetime.timedelta(days=14)  # 긴 연휴가 끼어도 2영업일이 지나는 날짜
    _, payout2 = admin.call("POST", f"/api/v1/admin/batch/payout?date={due}")
    check("기한 도래분 지급 실행", payout2["done"] + payout2["failed"] >= 1, payout2)
    for _ in range(10):  # 가짜 이체는 5% 확률로 실패하므로 성공할 때까지 다시 실행
        _, stl4 = owner1.call("GET", f"/api/v1/owner/settlements?from={today}&to={today}")
        paid = next((p for p in stl4["payouts"] if p["status"] == "DONE"), None)
        if paid:
            break
        admin.call("POST", f"/api/v1/admin/batch/payout?date={due}")
    path = f"payouts/{paid['payoutId']}/statement"
    _, statement = owner1.call("GET", f"/api/v1/owner/{path}")
    check("정산서: 내역 합계 = 지급액", statement["payoutAmount"] == paid["amount"]
          == sum(l["net"] for l in statement["lines"]) == statement["grossTotal"] - statement["feeTotal"], statement)
    headers, csv = owner1.download(f"/api/v1/owner/{path}.csv")
    check("정산서 CSV 내려받기", "attachment" in headers["Content-Disposition"]
          and csv.startswith("\ufeff정산서 번호") and f",{paid['amount']}" in csv.splitlines()[-1], csv)
    st, _ = owner2.call("GET", f"/api/v1/owner/{path}", expect_error=True)
    st2, _ = admin.call("GET", f"/api/v1/admin/{path}")
    check("남의 정산서는 404, 운영자는 조회 가능", st == 404 and st2 == 200, (st, st2))
    _, balance2 = admin.call("POST", f"/api/v1/admin/batch/balance?date={today}")
    check("불일치 주입 후 잔액 차이를 잡아냄", balance2["matched"] is False, balance2)
    st, _ = admin.call("GET", "/api/v1/admin/settlements/held")
    st2, _ = admin.call("POST", "/api/v1/admin/settlements/999999/release", {"note": "확인"}, expect_error=True)
    check("보류 목록 조회, 없는 보류 해제는 404", st == 200 and st2 == 404, (st, st2))
    _, monthly = admin.call("GET", f"/api/v1/admin/settlements/monthly?month={today.strftime('%Y-%m')}")
    check("월 집계 조회", any(m["entryType"] == "NOSHOW_PENALTY" for m in monthly), monthly)
    month = today.strftime('%Y-%m')
    _, mine = owner1.call("GET", f"/api/v1/owner/settlements/monthly?month={month}")
    total = sum(m["netSum"] for m in monthly if m["restaurantId"] == mine["restaurantId"])
    check("월별 정산서: 월 집계와 같고 지급 상태별 합 = 지급액", mine["paidAmount"] > 0 and mine["netTotal"] == total
          == mine["paidAmount"] + mine["pendingAmount"] + mine["heldAmount"] == sum(l["net"] for l in mine["lines"]), mine)
    headers, csv = owner1.download(f"/api/v1/owner/settlements/monthly.csv?month={month}")
    check("월별 정산서 CSV 내려받기", f"settlement-{mine['restaurantId']}-{month}.csv" in headers["Content-Disposition"]
          and csv.startswith(f"\ufeff정산 월,{month}"), csv)
    _, same = admin.call("GET", f"/api/v1/admin/restaurants/{mine['restaurantId']}/settlements/monthly?month={month}")
    st, _ = owner1.call("GET", f"/api/v1/admin/restaurants/1/settlements/monthly?month={month}", expect_error=True)
    st2, _ = admin.call("GET", f"/api/v1/admin/restaurants/999999/settlements/monthly?month={month}", expect_error=True)
    check("운영자는 모든 식당, 사장님은 운영자 주소 차단", same == mine and st == 403 and st2 == 404, (st, st2))
    st, _ = owner1.call("GET", "/api/v1/owner/settlements/monthly?month=2026-13", expect_error=True)
    st2, _ = admin.call("GET", "/api/v1/admin/settlements/monthly?month=abc", expect_error=True)
    check("잘못된 월은 400", st == 400 and st2 == 400, (st, st2))
    _, reviews = admin.call("GET", "/api/v1/admin/manual-reviews?status=OPEN")
    check("불일치가 수동 확인 큐에 적재", len(reviews) >= 3, len(reviews))

    print("== 잘못된 요청 ==")
    st, bad = customer.call("POST", "/api/v1/orders", {"slotId": slot["slotId"]}, expect_error=True)
    check("인원 없는 주문 → 400", st == 400 and bad.get("code") == "COM-0001", bad)
    st, bad = Client().call("POST", "/api/v1/auth/refresh", expect_error=True)
    check("갱신 토큰 없이 갱신 → 401", st == 401 and bad.get("code") == "COM-0002", bad)

    print(f"\n결과: {passed} 통과, {failed} 실패")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
