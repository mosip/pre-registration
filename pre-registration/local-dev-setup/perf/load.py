#!/usr/bin/env python3
"""HTTP load for local Pre-Registration on :9090. Stdlib only.

  python load.py mix --count 40 --workers 8
  python load.py login --count 100 --workers 16
"""
from __future__ import annotations

import argparse
import json
import os
import random
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone
from http.cookiejar import CookieJar
from typing import Any
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import HTTPCookieProcessor, OpenerDirector, Request, build_opener

BASE = os.environ.get("BASE", "http://127.0.0.1:9090/preregistration/v1")
IAM = os.environ.get("IAM", "http://127.0.0.1:8082")
LANG = os.environ.get("LANG", "eng")
CENTER = os.environ.get("CENTER", "10003")
OTP = os.environ.get("OTP", "111111")
MACHINE = os.environ.get("MACHINE", "1001")

PDF = (
    b"%PDF-1.1\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n"
    b"2 0 obj<</Type/Pages/Count 1/Kids[3 0 R]>>endobj\n"
    b"3 0 obj<</Type/Page/MediaBox[0 0 3 3]/Parent 2 0 R>>endobj\n"
    b"trailer<</Root 1 0 R>>\n%%EOF"
)

WEIGHTS = (
    ("login", 5),
    ("create", 28),
    ("book", 28),
    ("edit", 12),
    ("rebook", 12),
    ("cancel", 3),
    ("discard", 2),
    ("sync", 10),
)


def utc_now() -> str:
    d = datetime.now(timezone.utc)
    return d.strftime("%Y-%m-%dT%H:%M:%S.") + f"{int(d.microsecond / 1000):03d}Z"


def envelope(req_id: str, request: Any) -> bytes:
    return json.dumps(
        {"id": req_id, "version": "1.0", "requesttime": utc_now(), "request": request},
        separators=(",", ":"),
    ).encode("utf-8")


def unique_user() -> str:
    return f"perf.{uuid.uuid4().hex}@mosip.net"


def loc(value: str) -> list[dict[str, str]]:
    return [{"language": LANG, "value": value}]


def identity(user: str, full_name: str = "Perf Test User") -> dict[str, Any]:
    return {
        "IDSchemaVersion": 0.1,
        "fullName": loc(full_name),
        "dateOfBirth": "1996/01/01",
        "gender": loc("MLE"),
        "residenceStatus": loc("NFR"),
        "addressLine1": loc("Line 1"),
        "addressLine2": loc("Line 2"),
        "region": loc("RSK"),
        "province": loc("KTA"),
        "city": loc("BNMR"),
        "zone": loc("BNMR"),
        "postalCode": "14022",
        "phone": "8249742850",
        "email": user,
    }


def opener() -> OpenerDirector:
    return build_opener(HTTPCookieProcessor(CookieJar()))


def read_json(resp) -> dict[str, Any]:
    raw = resp.read().decode("utf-8")
    if not raw:
        return {}
    try:
        body = json.loads(raw)
    except json.JSONDecodeError:
        return {}
    return body if isinstance(body, dict) else {}


def mosip_ok(status: int, body: dict[str, Any] | None) -> bool:
    if status < 200 or status > 299:
        return False
    if not body:
        return True
    errors = body.get("errors")
    return errors is None or errors == []


def auth_from_headers(headers: Any) -> str:
    if headers is None:
        return ""
    raw = headers.get_all("Set-Cookie") if hasattr(headers, "get_all") else None
    if not raw:
        one = headers.get("Set-Cookie")
        raw = [one] if one else []
    for value in raw:
        match = None
        text = str(value)
        start = text.lower().find("authorization=")
        if start >= 0:
            rest = text[start + len("authorization=") :]
            match = rest.split(";", 1)[0]
        if match:
            return match
    return ""


def call(
    op: OpenerDirector,
    method: str,
    path: str,
    *,
    token: str | None = None,
    data: bytes | None = None,
    content_type: str | None = "application/json",
    timeout: int = 30,
    base: str | None = None,
) -> tuple[int, dict[str, Any], str]:
    headers: dict[str, str] = {}
    if content_type:
        headers["Content-Type"] = content_type
    if token:
        headers["Authorization"] = token
        headers["Cookie"] = f"Authorization={token}"
    req = Request((base or BASE) + path, data=data, headers=headers, method=method)
    try:
        with op.open(req, timeout=timeout) as resp:
            return resp.status, read_json(resp), auth_from_headers(resp.headers)
    except HTTPError as exc:
        try:
            body = json.loads(exc.read().decode("utf-8"))
        except (json.JSONDecodeError, OSError, UnicodeDecodeError):
            body = {}
        return exc.code, body if isinstance(body, dict) else {}, auth_from_headers(exc.headers)
    except (URLError, TimeoutError, OSError):
        return 0, {}, ""


def token_from(body: dict[str, Any], set_cookie: str) -> str:
    if set_cookie:
        return set_cookie
    resp = body.get("response") or {}
    if isinstance(resp, dict):
        return str(resp.get("token") or resp.get("jwtToken") or "")
    return ""


def encode_multipart(fields: dict[str, str], files: dict[str, tuple[str, bytes, str]]) -> tuple[bytes, str]:
    boundary = "----PerfBoundary" + uuid.uuid4().hex
    chunks: list[bytes] = []
    for name, value in fields.items():
        chunks.append(f"--{boundary}".encode())
        chunks.append(f'Content-Disposition: form-data; name="{name}"'.encode())
        chunks.append(b"")
        chunks.append(value.encode("utf-8"))
    for name, (filename, content, ctype) in files.items():
        chunks.append(f"--{boundary}".encode())
        chunks.append(
            f'Content-Disposition: form-data; name="{name}"; filename="{filename}"'.encode()
        )
        chunks.append(f"Content-Type: {ctype}".encode())
        chunks.append(b"")
        chunks.append(content)
    chunks.append(f"--{boundary}--".encode())
    chunks.append(b"")
    return b"\r\n".join(chunks), boundary


def login(op: OpenerDirector, user: str) -> tuple[bool, str]:
    s1, b1, _ = call(op, "GET", "/login/config")
    s2, b2, _ = call(
        op,
        "POST",
        "/login/sendOtp/langcode",
        data=envelope("mosip.pre-registration.login.sendotp", {"langCode": LANG, "userId": user}),
    )
    s3, b3, cookie = call(
        op,
        "POST",
        "/login/validateOtp",
        data=envelope("mosip.pre-registration.login.useridotp", {"otp": OTP, "userId": user}),
    )
    token = token_from(b3, cookie)
    if not token:
        return False, ""
    s4, b4, _ = call(op, "GET", "/uispec/latest", token=token)
    s5, b5, _ = call(op, "GET", "/applications/prereg", token=token)
    ok = all(mosip_ok(s, b) for s, b in ((s1, b1), (s2, b2), (s3, b3), (s4, b4), (s5, b5)))
    return ok and bool(token), token


def logout(op: OpenerDirector, token: str) -> None:
    if token:
        call(op, "POST", "/login/invalidateToken", token=token, data=None, content_type="application/json")


def upload_poa(op: OpenerDirector, token: str, prid: str) -> tuple[bool, str]:
    fields = {
        "Document request": envelope(
            "mosip.pre-registration.document.upload",
            {"docCatCode": "POA", "docTypCode": "RNC", "langCode": LANG},
        ).decode("utf-8")
    }
    body, boundary = encode_multipart(fields, {"file": ("IDProof.pdf", PDF, "application/pdf")})
    status, resp, _ = call(
        op,
        "POST",
        f"/documents/{prid}",
        token=token,
        data=body,
        content_type=f"multipart/form-data; boundary={boundary}",
        timeout=60,
    )
    doc_id = ""
    if isinstance(resp.get("response"), dict):
        doc_id = str(resp["response"].get("docId") or "")
    return mosip_ok(status, resp) and bool(doc_id), doc_id


def create_application(op: OpenerDirector, token: str, user: str) -> tuple[bool, str, str]:
    call(op, "GET", "/uispec/latest", token=token)
    call(op, "GET", "/proxy/masterdata/templates/templatetypecodes/consent", token=token)
    call(
        op,
        "POST",
        "/logAudit",
        token=token,
        data=envelope(
            "mosip.pre-registration.ui.audit",
            {
                "actionTimeStamp": utc_now(),
                "description": "perf consent",
                "eventId": "PREREG_PERF",
                "eventName": "Perf",
                "eventType": "SYSTEM",
                "id": user,
                "idType": "USER_ID",
                "moduleId": "PREREG",
                "moduleName": "pre-registration",
                "sessionUserId": user,
                "sessionUserName": user,
            },
        ),
    )
    call(op, "GET", f"/proxy/masterdata/dynamicfields?{urlencode({'pageNumber': 0, 'pageSize': 10})}", token=token)
    call(op, "GET", f"/proxy/masterdata/locations/immediatechildren/RSK/{LANG}", token=token)
    call(
        op,
        "POST",
        "/transliteration/transliterate",
        token=token,
        data=envelope(
            "mosip.pre-registration.transliteration.transliterate",
            {"from_field_value": "Perf Test User", "from_field_lang": "eng", "to_field_lang": "ara"},
        ),
    )
    status, body, _ = call(
        op,
        "POST",
        "/applications/prereg",
        token=token,
        data=envelope(
            "mosip.pre-registration.demographic.create",
            {
                "langCode": LANG,
                "requiredFields": [
                    "fullName",
                    "dateOfBirth",
                    "gender",
                    "residenceStatus",
                    "addressLine1",
                    "region",
                    "province",
                    "city",
                    "zone",
                    "postalCode",
                    "phone",
                    "email",
                ],
                "demographicDetails": {"identity": identity(user)},
            },
        ),
    )
    resp = body.get("response") if isinstance(body.get("response"), dict) else {}
    prid = str(resp.get("preRegistrationId") or resp.get("applicationId") or "")
    if not prid:
        return False, "", ""
    call(op, "GET", f"/applications/prereg/{prid}", token=token)
    call(
        op,
        "POST",
        "/proxy/masterdata/getApplicantType",
        token=token,
        data=envelope(
            "mosip.applicanttype.getApplicantType",
            {
                "attributes": [
                    {"attribute": "dateOfBirth", "value": "1996/01/01"},
                    {"attribute": "genderCode", "value": "MLE"},
                    {"attribute": "residenceStatus", "value": "NFR"},
                ]
            },
        ),
    )
    call(op, "GET", f"/proxy/masterdata/applicanttype/001/languages?languages={LANG}", token=token)
    call(op, "GET", f"/documents/preregistration/{prid}", token=token)
    up_ok, doc_id = upload_poa(op, token, prid)
    call(op, "GET", f"/applications/prereg/status/{prid}", token=token)
    st, sb, _ = call(
        op,
        "PUT",
        f"/applications/prereg/status/{prid}?statusCode=Pending_Appointment",
        token=token,
    )
    call(op, "GET", f"/applications/prereg/{prid}", token=token)
    call(op, "GET", f"/documents/preregistration/{prid}", token=token)
    call(op, "GET", f"/proxy/masterdata/locations/info/BNMR/{LANG}", token=token)
    return mosip_ok(status, body) and up_ok and mosip_ok(st, sb), prid, doc_id


def as_time(value: Any) -> str:
    if value is None:
        return ""
    if isinstance(value, str):
        return value if len(value) > 5 else f"{value}:00" if len(value) == 5 else value
    if isinstance(value, (list, tuple)) and len(value) >= 2:
        return f"{int(value[0]):02d}:{int(value[1]):02d}:00"
    return str(value)


def first_slot(op: OpenerDirector, token: str) -> dict[str, str] | None:
    call(op, "GET", f"/proxy/masterdata/locationHierarchyLevels/{LANG}", token=token)
    call(op, "GET", f"/proxy/masterdata/locations/info/BNMR/{LANG}", token=token)
    call(op, "GET", f"/proxy/masterdata/registrationcenters/{LANG}/5/names?name=BNMR", token=token)
    call(op, "GET", f"/proxy/masterdata/workingdays/{CENTER}/{LANG}", token=token)
    call(op, "GET", f"/proxy/masterdata/registrationcenters/{CENTER}/{LANG}", token=token)
    status, body, _ = call(op, "GET", f"/applications/appointment/slots/availability/{CENTER}", token=token)
    if not mosip_ok(status, body):
        return None
    days = (body.get("response") or {}).get("centerDetails") if isinstance(body.get("response"), dict) else None
    if not isinstance(days, list):
        return None
    for day in days:
        if not isinstance(day, dict) or day.get("holiday") is True or day.get("isHoliday") is True:
            continue
        for slot in day.get("timeSlots") or []:
            if not isinstance(slot, dict):
                continue
            remaining = slot.get("availability", 1)
            try:
                if int(remaining) <= 0:
                    continue
            except (TypeError, ValueError):
                pass
            date = day.get("date")
            frm = as_time(slot.get("fromTime"))
            to = as_time(slot.get("toTime"))
            if date and frm:
                return {"date": str(date), "from": frm, "to": to}
    return None


def book_appointment(op: OpenerDirector, token: str, user: str, prid: str) -> tuple[bool, dict[str, str] | None]:
    call(op, "GET", f"/applications/prereg/{prid}", token=token)
    slot = first_slot(op, token)
    if not slot:
        return False, None
    status, body, _ = call(
        op,
        "POST",
        f"/applications/appointment/{prid}",
        token=token,
        data=envelope(
            "mosip.pre-registration.booking.book",
            {
                "registration_center_id": CENTER,
                "appointment_date": slot["date"],
                "time_slot_from": slot["from"],
                "time_slot_to": slot["to"],
            },
        ),
    )
    call(op, "GET", f"/applications/appointment/{prid}", token=token)
    call(op, "GET", "/proxy/masterdata/templates/templatetypecodes/Onscreen-Acknowledgement", token=token)
    call(
        op,
        "POST",
        "/qrCode/generate",
        token=token,
        data=envelope("mosip.pre-registration.qrcode.generate", prid),
    )
    fields = {
        "NotificationRequestDTO": envelope(
            "mosip.pre-registration.notification.notify",
            {
                "eng": {
                    "name": "Perf Test User",
                    "preRegistrationId": prid,
                    "appointmentDate": slot["date"],
                    "appointmentTime": slot["from"],
                    "mobNum": "9090872300",
                    "emailID": user,
                    "additionalRecipient": False,
                    "isBatch": False,
                }
            },
        ).decode("utf-8"),
        "langCode": LANG,
    }
    payload, boundary = encode_multipart(fields, {})
    call(
        op,
        "POST",
        "/notification",
        token=token,
        data=payload,
        content_type=f"multipart/form-data; boundary={boundary}",
    )
    return mosip_ok(status, body), slot


def edit_application(op: OpenerDirector, token: str, user: str, prid: str, doc_id: str) -> bool:
    call(op, "GET", "/uispec/latest", token=token)
    call(op, "GET", f"/applications/prereg/{prid}", token=token)
    call(op, "GET", f"/proxy/masterdata/dynamicfields?{urlencode({'pageNumber': 0, 'pageSize': 10})}", token=token)
    call(op, "GET", f"/proxy/masterdata/locations/immediatechildren/RSK/{LANG}", token=token)
    call(
        op,
        "POST",
        "/transliteration/transliterate",
        token=token,
        data=envelope(
            "mosip.pre-registration.transliteration.transliterate",
            {"from_field_value": "Perf Test User Updated", "from_field_lang": "eng", "to_field_lang": "ara"},
        ),
    )
    status, body, _ = call(
        op,
        "PUT",
        f"/applications/prereg/{prid}",
        token=token,
        data=envelope(
            "mosip.pre-registration.demographic.update",
            {"langCode": LANG, "demographicDetails": {"identity": identity(user, "Perf Test User Updated")}},
        ),
    )
    call(
        op,
        "POST",
        "/proxy/masterdata/getApplicantType",
        token=token,
        data=envelope(
            "mosip.applicanttype.getApplicantType",
            {
                "attributes": [
                    {"attribute": "dateOfBirth", "value": "1996/01/01"},
                    {"attribute": "genderCode", "value": "MLE"},
                    {"attribute": "residenceStatus", "value": "NFR"},
                ]
            },
        ),
    )
    call(op, "GET", f"/proxy/masterdata/applicanttype/001/languages?languages={LANG}", token=token)
    call(op, "GET", f"/documents/preregistration/{prid}", token=token)
    if doc_id:
        call(op, "DELETE", f"/documents/{doc_id}?preRegistrationId={prid}", token=token, timeout=60)
    up_ok, _ = upload_poa(op, token, prid)
    call(op, "GET", f"/applications/prereg/status/{prid}", token=token)
    call(op, "PUT", f"/applications/prereg/status/{prid}?statusCode=Pending_Appointment", token=token)
    return mosip_ok(status, body) and up_ok


def cancel_appointment(op: OpenerDirector, token: str, user: str, prid: str, slot: dict[str, str] | None) -> bool:
    call(op, "GET", "/applications/prereg", token=token)
    status, body, _ = call(op, "PUT", f"/applications/appointment/{prid}", token=token)
    fields = {
        "NotificationRequestDTO": json.dumps(
            {
                "name": "Perf Test User",
                "preRegistrationId": prid,
                "appointmentDate": (slot or {}).get("date", ""),
                "appointmentTime": (slot or {}).get("from", ""),
                "mobNum": "9090872300",
                "emailID": user,
                "isBatch": True,
            },
            separators=(",", ":"),
        ),
        "langCode": LANG,
    }
    payload, boundary = encode_multipart(fields, {})
    call(
        op,
        "POST",
        "/notification/notify",
        token=token,
        data=payload,
        content_type=f"multipart/form-data; boundary={boundary}",
    )
    return mosip_ok(status, body)


def discard_application(op: OpenerDirector, token: str, prid: str) -> bool:
    call(op, "GET", "/applications/prereg", token=token)
    status, body, _ = call(op, "DELETE", f"/applications/prereg/{prid}", token=token)
    return mosip_ok(status, body)


def service_token(op: OpenerDirector) -> str:
    status, body, _ = call(
        op,
        "POST",
        "/v1/authmanager/authenticate/clientidsecretkey",
        data=envelope(
            "string",
            {"clientId": "mosip-prereg-client", "secretKey": "local-dev-testrig-secret", "appId": "preregistration"},
        ),
        base=IAM,
    )
    if not mosip_ok(status, body):
        return ""
    resp = body.get("response") if isinstance(body.get("response"), dict) else {}
    return str(resp.get("token") or "")


def sync_application(prid: str) -> bool:
    op = opener()
    token = service_token(op)
    if not token:
        return False
    s1, b1, _ = call(
        op,
        "POST",
        "/sync",
        token=token,
        data=envelope(
            "mosip.pre-registration.datasync.fetch.ids",
            {"registrationCenterId": CENTER, "fromDate": "2020-05-09", "toDate": "2030-10-11"},
        ),
    )
    s2, b2, _ = call(op, "GET", f"/sync/{prid}/{MACHINE}", token=token, timeout=60)
    s3, b3, _ = call(
        op,
        "POST",
        "/sync/consumedPreRegIds",
        token=token,
        data=envelope("mosip.pre-registration.datasync.store", {"preRegistrationIds": [prid]}),
    )
    return mosip_ok(s1, b1) and mosip_ok(s2, b2) and mosip_ok(s3, b3)


def pick_scenario(named: str) -> str:
    if named != "mix":
        return named
    n = random.randrange(100)
    acc = 0
    for name, weight in WEIGHTS:
        acc += weight
        if n < acc:
            return name
    return "sync"


def run_one(scenario: str) -> bool:
    op = opener()
    user = unique_user()
    ok, token = login(op, user)
    prid = ""
    doc_id = ""
    slot = None
    try:
        if scenario == "login":
            return ok
        if not ok:
            return False
        ok, prid, doc_id = create_application(op, token, user)
        if not ok:
            return False
        if scenario == "create":
            return True
        if scenario in ("book", "rebook", "cancel", "sync"):
            ok, slot = book_appointment(op, token, user, prid)
            if not ok:
                return False
        if scenario == "book":
            return True
        if scenario == "edit":
            return edit_application(op, token, user, prid, doc_id)
        if scenario == "rebook":
            ok, _ = book_appointment(op, token, user, prid)
            return ok
        if scenario == "cancel":
            return cancel_appointment(op, token, user, prid, slot)
        if scenario == "discard":
            return discard_application(op, token, prid)
        if scenario == "sync":
            return sync_application(prid)
        return False
    finally:
        logout(op, token)


def cmd_run(scenario: str, count: int, workers: int) -> int:
    ok = 0
    fail = 0
    lock = threading.Lock()
    started = time.perf_counter()
    print(f"==> {scenario}  count={count}  workers={workers}  {BASE}")

    def one(_: int) -> bool:
        return run_one(pick_scenario(scenario))

    done = 0
    chunk = max(workers * 4, 16)
    with ThreadPoolExecutor(max_workers=workers) as pool:
        i = 0
        while i < count:
            n = min(chunk, count - i)
            futures = [pool.submit(one, i + j) for j in range(n)]
            for fut in as_completed(futures):
                success = fut.result()
                with lock:
                    if success:
                        ok += 1
                    else:
                        fail += 1
                    done += 1
                    if done % 10 == 0 or done == count:
                        elapsed = time.perf_counter() - started
                        rps = done / elapsed if elapsed else 0
                        print(f"    {done}/{count}  ok={ok} fail={fail}  {rps:.1f} journeys/s")
            i += n
    elapsed = time.perf_counter() - started
    print(f"done  ok={ok} fail={fail}  {elapsed:.1f}s  {ok / elapsed if elapsed else 0:.1f} ok/s")
    return 0 if fail == 0 else 1


def main() -> int:
    names = [n for n, _ in WEIGHTS] + ["mix"]
    p = argparse.ArgumentParser(description="Pre-Registration local load")
    p.add_argument("scenario", choices=names, nargs="?", default="mix")
    p.add_argument("--count", type=int, default=40)
    p.add_argument("--workers", type=int, default=8)
    args = p.parse_args()
    return cmd_run(args.scenario, args.count, args.workers)


if __name__ == "__main__":
    raise SystemExit(main())
