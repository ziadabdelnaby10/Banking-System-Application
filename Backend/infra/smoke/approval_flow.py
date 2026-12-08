"""
Live maker-checker scenarios (A2 / T2 / AP1). Needs the compose stack with bank.account.approval.enabled=true and
bank.transaction.approval.enabled=true (the dev config defaults) and the dev users: manager1 and teller1 are makers,
admin is the checker.

Usage: python Backend/infra/smoke/approval_flow.py
"""
import random
import sys
import time
import uuid

from contract import login
from smoke import call


def expect(label, ok, detail=""):
    print(f"{'ok  ' if ok else 'FAIL'} {label} {detail}")
    if not ok:
        sys.exit(1)


def open_account(token):
    national_id = "".join(str(random.randint(0, 9)) for _ in range(14))
    status, customer = call("POST", "/api/v1/customers", {
        "fullName": "Flow Tester", "dateOfBirth": "1990-05-14", "nationalId": national_id, "branchCode": "BR001",
        "email": f"flow{national_id}@bank.test"}, token)
    expect("create customer", status == 201, status)
    status, account = call("POST", "/api/v1/accounts", {
        "customerId": customer["id"], "productCode": "SAVINGS_STD", "currency": "EGP", "branchCode": "BR001"}, token)
    expect("open account", status == 201, status)
    return account["id"]


def pending_task(checker, entity_id):
    status, tasks = call("GET", "/api/v1/approvals/tasks?status=PENDING&size=100", None, checker)
    content = tasks.get("content", tasks) if isinstance(tasks, dict) else tasks
    return next((t for t in content if t.get("entityId") == entity_id), None)


def approve_as_checker(maker, checker, task):
    status, _ = call("POST", f"/api/v1/approvals/tasks/{task['id']}/approve", {"reason": "Maker approving self"}, maker)
    expect("maker cannot approve own task", status in (403, 409, 422), status)
    status, _ = call("POST", f"/api/v1/approvals/tasks/{task['id']}/approve", {"reason": "Verified by checker"}, checker)
    expect("checker approves", status == 200, status)


def wait_for(path, token, field, wanted):
    body = {}
    for _ in range(30):
        _, body = call("GET", path, None, token)
        if body.get(field) == wanted:
            break
        time.sleep(1)
    return body


def account_flow(maker, checker):
    account_id = open_account(maker)
    status, body = call("POST", f"/api/v1/accounts/{account_id}/freeze", {"reason": "Compose approval flow"}, maker)
    expect("freeze is accepted, not applied", status == 202 and body["status"] == "ACTIVE", f"{status} {body.get('status')}")
    task = pending_task(checker, account_id)
    expect("account task is pending in Approval", task is not None)
    approve_as_checker(maker, checker, task)
    body = wait_for(f"/api/v1/accounts/{account_id}", maker, "status", "FROZEN")
    expect("account becomes FROZEN via event", body.get("status") == "FROZEN", body.get("status"))


def transaction_flow(maker, checker):
    account_id = open_account(maker)
    status, txn = call("POST", "/api/v1/transactions/deposits",
                       {"accountId": account_id, "amount": 60000, "currency": "EGP", "description": "approval flow"},
                       maker, {"Idempotency-Key": f"flow-{uuid.uuid4()}"})
    expect("high-value deposit waits for approval", status == 201 and txn["status"] == "PENDING_APPROVAL",
           f"{status} {txn.get('status')}")
    status, _ = call("POST", f"/api/v1/transactions/{txn['id']}/approve", {"reason": "local approve"}, checker)
    expect("local approve is refused", status in (400, 409, 422), status)
    task = pending_task(checker, txn["id"])
    expect("transaction task is pending in Approval", task is not None)
    approve_as_checker(maker, checker, task)
    body = wait_for(f"/api/v1/transactions/{txn['id']}", maker, "status", "POSTED")
    expect("transaction is POSTED via event", body.get("status") == "POSTED", body.get("status"))
    _, account = call("GET", f"/api/v1/accounts/{account_id}", None, maker)
    for _ in range(20):
        if float(account.get("ledgerBalance", 0)) == 60000.0:
            break
        time.sleep(1)
        _, account = call("GET", f"/api/v1/accounts/{account_id}", None, maker)
    expect("account balance reflects the posting", float(account.get("ledgerBalance", 0)) == 60000.0,
           account.get("ledgerBalance"))


def main():
    checker = login("admin")
    account_flow(login("manager1"), checker)
    transaction_flow(login("teller1"), checker)
    print("approval flow passed")


if __name__ == "__main__":
    main()
