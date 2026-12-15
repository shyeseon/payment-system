#!/usr/bin/env python3
"""전체 흐름 스모크 테스트.

사용: docker compose up -d 후  python3 scripts/smoke.py
검증: 예약→결제→확정, 멱등성, 방문 확정 전액 환불, 노쇼 위약금, 늦은 취소 부분 환불,
      동시 예약(초과 예약 방지), 대사, 지급, 잔액 대사
"""
import concurrent.futures
import datetime
import http.cookiejar
import json
import sys
import urllib.request
import uuid
from zoneinfo import ZoneInfo

BASE = "http://localhost:8080"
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

    def login(self, email):
        status, body = self.call("POST", "/api/v1/auth/login", {"email": email, "password": PW})
        assert status == 200, f"login failed {email}: {body}"
        return body


def main():
    customer, owner1, owner2, admin = Client(), Client(), Client(), Client()
    customer.login("customer@demo.io")
    owner1.login("owner1@demo.io")
    owner2.login("owner2@demo.io")
    admin.login("admin@demo.io")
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
    _, confirm = customer.call("POST", f"/api/v1/orders/{order['orderId']}/confirm-payment")
    check("결제 확정 → 예약 확정", confirm["orderStatus"] == "CONFIRMED", confirm)
    _, confirm2 = customer.call("POST", f"/api/v1/orders/{order['orderId']}/confirm-payment")
    check("확정 재요청 멱등", confirm2["orderStatus"] == "CONFIRMED")

    print("== 방문 확정 → 전액 환불 ==")
    status, visit = owner1.call("POST", f"/api/v1/owner/orders/{order['orderId']}/visit")
    check("방문 확정", status == 200 and visit["status"] == "VISITED", visit)
    check("전액 환불 완료", visit.get("refundStatus") == "DONE", visit)
    _, detail = customer.call("GET", f"/api/v1/orders/{order['orderId']}")
    check("고객 환불 내역 확인", any(r["status"] == "DONE" and r["amount"] == deposit for r in detail["refunds"]))

    print("== 노쇼 → 위약금 정산 ==")
    _, o2 = customer.call("POST", "/api/v1/orders",
                          {"slotId": slot["slotId"], "headcount": 1, "idempotencyKey": str(uuid.uuid4()), "method": "CARD"})
    customer.call("POST", "/fakepg/checkout", {"paymentKey": o2["paymentKey"], "amount": o2["depositAmount"]})
    customer.call("POST", f"/api/v1/orders/{o2['orderId']}/confirm-payment")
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
    customer.call("POST", f"/api/v1/orders/{o3['orderId']}/confirm-payment")
    _, cancel = customer.call("POST", f"/api/v1/orders/{o3['orderId']}/cancel", {"refundKey": "c-" + str(o3["orderId"])})
    check("50% 환불", cancel["refundAmount"] == o3["depositAmount"] // 2, cancel)
    check("나머지는 위약금", cancel["penalty"] == o3["depositAmount"] - cancel["refundAmount"], cancel)
    _, cancel_dup = customer.call("POST", f"/api/v1/orders/{o3['orderId']}/cancel",
                                  {"refundKey": "c2-" + str(o3["orderId"])}, expect_error=True)
    check("취소 재요청은 거절(상태 전이 차단)", cancel_dup.get("code") == "RSV-2004", cancel_dup)

    print("== 결제창 실패/타인 접근 ==")
    _, o4 = customer.call("POST", "/api/v1/orders",
                          {"slotId": slot["slotId"], "headcount": 1, "idempotencyKey": str(uuid.uuid4()), "method": "CARD"})
    status, conf_fail = customer.call("POST", f"/api/v1/orders/{o4['orderId']}/confirm-payment", expect_error=True)
    check("미결제 확정 요청 → 확인 중(202)", status == 202 and conf_fail.get("code") == "PAY-3003", conf_fail)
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

    print("== 대사 / 지급 / 잔액 ==")
    _, recon = admin.call("POST", f"/api/v1/admin/batch/recon?date={today}")
    check("대사 실행: 불일치 0", recon["mismatches"] == 0, recon)
    _, inject = admin.call("POST", f"/api/v1/admin/demo/inject-discrepancies?date={today}")
    _, recon2 = admin.call("POST", f"/api/v1/admin/batch/recon?date={today}")
    check("불일치 주입 후 대사가 잡아냄", recon2["mismatches"] >= 3, recon2)
    _, payout = admin.call("POST", f"/api/v1/admin/batch/payout?date={today}")
    check("지급 실행(당일 지급분 없음)", payout["done"] == 0 and payout["failed"] == 0, payout)
    due = today + datetime.timedelta(days=5)
    _, payout2 = admin.call("POST", f"/api/v1/admin/batch/payout?date={due}")
    check("기한 도래분 지급 실행", payout2["done"] + payout2["failed"] >= 1, payout2)
    _, balance = admin.call("POST", f"/api/v1/admin/batch/balance?date={today}")
    check("잔액 대사 식 일치", balance["matched"] is True, balance)
    _, monthly = admin.call("GET", f"/api/v1/admin/settlements/monthly?month={today.strftime('%Y-%m')}")
    check("월 집계 조회", any(m["entryType"] == "NOSHOW_PENALTY" for m in monthly), monthly)
    _, reviews = admin.call("GET", "/api/v1/admin/manual-reviews?status=OPEN")
    check("불일치가 수동 확인 큐에 적재", len(reviews) >= 3, len(reviews))

    print(f"\n결과: {passed} 통과, {failed} 실패")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
