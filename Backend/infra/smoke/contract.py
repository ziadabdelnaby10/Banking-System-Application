"""Cross-service JWT contract check (gap X11) against a running compose stack.

Logs in through the Gateway as seeded dev users and proves every service accepts the Identity-issued token and
enforces the expected permissions. Exits non-zero on any mismatch.
Dev only: MFA codes are read from the Identity container log (LoggingEmailMfaCodeDelivery).
Usage: python Backend/infra/smoke/contract.py [baseUrl]
"""
import re
import subprocess
import sys
import time

from smoke import BASE, PASSWORD, call

# (user, method, path, expected status). Permissions follow the Identity migrations (V1-V11).
CHECKS = [
    ("manager1", "GET", "/api/v1/customers", 200),
    ("manager1", "GET", "/api/v1/accounts", 200),
    ("manager1", "GET", "/api/v1/transactions", 200),
    ("manager1", "GET", "/api/v1/approvals/tasks", 200),
    ("manager1", "PUT", "/api/v1/admin/users/00000000-0000-7000-8000-000000000000/roles/1", 403),
    ("auditor1", "GET", "/api/v1/audit/events", 200),
    ("auditor1", "GET", "/api/v1/customers", 200),
    ("teller1", "GET", "/api/v1/customers", 200),
    ("teller1", "GET", "/api/v1/accounts", 200),
    ("teller1", "GET", "/api/v1/audit/events", 403),
    ("teller1", "PUT", "/api/v1/admin/users/00000000-0000-7000-8000-000000000000/roles/1", 403),
    (None, "GET", "/api/v1/customers", 401),
]


def mfa_code(username):
    pattern = r"MFA code for " + re.escape(username) + r" <[^>]*>: (\d+)"
    for _ in range(10):
        logs = subprocess.run(["docker", "logs", "--tail", "200", "banking-identity"], capture_output=True, text=True)
        found = re.findall(pattern, logs.stdout + logs.stderr)
        if found:
            return found[-1]
        time.sleep(1)
    print(f"no MFA code found in log for {username}")
    sys.exit(2)


def login(username):
    status, body = call("POST", "/api/v1/auth/login", {"username": username, "password": PASSWORD})
    if status == 200 and body.get("status") == "MFA_REQUIRED":
        status, body = call("POST", "/api/v1/auth/mfa/verify", {
            "challengeToken": body["mfaChallenge"]["challengeToken"], "code": mfa_code(username)})
        if status == 200 and "accessToken" in body:
            return body["accessToken"]
    if status != 200 or body.get("status") != "AUTHENTICATED":
        print(f"login {username} failed: {status} {body}")
        sys.exit(2)
    return body["tokens"]["accessToken"]


def main():
    tokens = {}
    failures = 0
    for user, method, path, expected in CHECKS:
        if user and user not in tokens:
            tokens[user] = login(user)
        status, _ = call(method, path, None, tokens.get(user))
        ok = status == expected
        failures += 0 if ok else 1
        print(f"{'ok  ' if ok else 'FAIL'} {user or 'anonymous':9} {method} {path} -> {status} (expected {expected})")
    print(f"{len(CHECKS) - failures}/{len(CHECKS)} contract checks passed against {BASE}")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
