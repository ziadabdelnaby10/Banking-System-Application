"""Smoke test for the compose stack (docker compose --profile apps up -d).

Walks the event chain through the Gateway as the seeded dev users and prints each step.
Standard library only.  Usage: python Backend/infra/smoke/smoke.py [baseUrl]
"""
import json
import random
import sys
import time
import urllib.error
import urllib.request
import uuid

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:9000"
MAILHOG = "http://localhost:8025"
PASSWORD = "Dev@Passw0rd!2026"  # dev seed password (Identity migration-dev)


def call(method, path, body=None, token=None, headers=None, base=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request((base or BASE) + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    for key, value in (headers or {}).items():
        req.add_header(key, value)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            text = resp.read().decode()
            return resp.status, (json.loads(text) if text else None)
    except urllib.error.HTTPError as err:
        text = err.read().decode()
        try:
            return err.code, json.loads(text)
        except ValueError:
            return err.code, text


def step(name, status, body):
    print(f"[{status}] {name}: {json.dumps(body)[:300] if body is not None else ''}")


def main():
    status, body = call("POST", "/api/v1/auth/login", {"username": "teller1", "password": PASSWORD})
    if status != 200 or body.get("status") != "AUTHENTICATED":
        step("login teller1", status, body)
        sys.exit(1)
    teller = body["tokens"]["accessToken"]
    step("login teller1", status, "ok")

    national_id = "".join(str(random.randint(0, 9)) for _ in range(14))
    status, customer = call("POST", "/api/v1/customers", {
        "fullName": "Smoke Test", "dateOfBirth": "1990-05-14", "nationalId": national_id, "branchCode": "BR001",
        "email": f"smoke{national_id}@bank.test",
    }, teller)
    step("create customer", status, customer)
    if status >= 300:
        return
    status, account = call("POST", "/api/v1/accounts", {
        "customerId": customer["id"], "productCode": "SAVINGS_STD", "currency": "EGP", "branchCode": "BR001",
    }, teller)
    step("open account", status, account)
    if status >= 300:
        return
    account_id = account["id"]

    # The first call after startup can time out against a cold Ledger (gap X13): retry with a new key.
    for attempt in range(3):
        status, deposit = call("POST", "/api/v1/transactions/deposits", {
            "accountId": account_id, "amount": 500.0, "currency": "EGP", "description": "smoke deposit",
        }, teller, {"Idempotency-Key": "smoke-" + uuid.uuid4().hex})
        step(f"deposit (attempt {attempt + 1})", status, deposit)
        if status < 300 and deposit.get("status") == "POSTED":
            break

    time.sleep(10)  # outbox relay poll + consumers
    status, acct = call("GET", f"/api/v1/accounts/{account_id}", None, teller)
    step("account after deposit (balance should be 500)", status, acct)
    status, mail = call("GET", "/api/v2/messages?limit=5", base=MAILHOG)
    step("mailhog messages", status, {"total": mail.get("total") if isinstance(mail, dict) else mail})


if __name__ == "__main__":
    main()
