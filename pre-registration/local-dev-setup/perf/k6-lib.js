import http from "k6/http";
import encoding from "k6/encoding";

export const BASE = __ENV.BASE || "http://127.0.0.1:9090/preregistration/v1";
export const IAM = __ENV.IAM || "http://127.0.0.1:8082";
export const LANG = __ENV.LANG || "eng";
export const CENTER = __ENV.CENTER || "10003";
export const OTP = __ENV.OTP || "111111";
export const MACHINE = __ENV.MACHINE || "1001";

const PDF = http.file(
  encoding.b64decode(
    "JVBERi0xLjENCjEgMCBvYmo8PC9UeXBlL0NhdGFsb2cvUGFnZXMgMiAwIFI+PmVuZG9iag0KMiAwIG9iajw8L1R5cGUvUGFnZXMvQ291bnQgMS9LaWRzWzMgMCBSXT4+ZW5kb2JqDQozIDAgb2JqPDwvVHlwZS9QYWdlL01lZGlhQm94WzAgMCAzIDNdL1BhcmVudCAyIDAgUj4+ZW5kb2JqDQp0cmFpbGVyPDwvUm9vdCAxIDAgUj4+DQolJUVPRg=="
  ),
  "IDProof.pdf",
  "application/pdf"
);

export function utcNow() {
  const d = new Date();
  return (
    d.toISOString().replace("Z", "").split(".")[0] +
    "." +
    String(d.getUTCMilliseconds()).padStart(3, "0") +
    "Z"
  );
}

export function uniqueUser() {
  return "perf." + __VU + "." + __ITER + "." + Date.now() + "@mosip.net";
}

export function envelope(id, request) {
  return JSON.stringify({ id: id, version: "1.0", requesttime: utcNow(), request: request });
}

export function authHeaders(token) {
  return {
    "Content-Type": "application/json",
    Authorization: token,
    Cookie: "Authorization=" + token,
  };
}

export function mosipOk(res) {
  if (res.status < 200 || res.status > 299) {
    return false;
  }
  try {
    const body = res.json();
    const errors = body && body.errors;
    return errors == null || (Array.isArray(errors) && errors.length === 0);
  } catch (e) {
    return true;
  }
}

function tokenFrom(res) {
  const set = res.headers["Set-Cookie"] || res.headers["set-cookie"] || "";
  const parts = Array.isArray(set) ? set : [set];
  for (const c of parts) {
    const m = String(c).match(/Authorization=([^;]+)/i);
    if (m) {
      return decodeURIComponent(m[1]);
    }
  }
  try {
    const body = res.json();
    return (body && body.response && (body.response.token || body.response.jwtToken)) || "";
  } catch (e) {
    return "";
  }
}

export function identity(user, fullName) {
  return {
    IDSchemaVersion: 0.1,
    fullName: [{ language: LANG, value: fullName || "Perf Test User" }],
    dateOfBirth: "1996/01/01",
    gender: [{ language: LANG, value: "MLE" }],
    residenceStatus: [{ language: LANG, value: "NFR" }],
    addressLine1: [{ language: LANG, value: "Line 1" }],
    addressLine2: [{ language: LANG, value: "Line 2" }],
    region: [{ language: LANG, value: "RSK" }],
    province: [{ language: LANG, value: "KTA" }],
    city: [{ language: LANG, value: "BNMR" }],
    zone: [{ language: LANG, value: "BNMR" }],
    postalCode: "14022",
    phone: "8249742850",
    email: user,
  };
}

export function login(user) {
  const cfg = http.get(BASE + "/login/config", { timeout: "30s" });
  const send = http.post(
    BASE + "/login/sendOtp/langcode",
    envelope("mosip.pre-registration.login.sendotp", { langCode: LANG, userId: user }),
    { headers: { "Content-Type": "application/json" }, timeout: "30s" }
  );
  const val = http.post(
    BASE + "/login/validateOtp",
    envelope("mosip.pre-registration.login.useridotp", { otp: OTP, userId: user }),
    { headers: { "Content-Type": "application/json" }, timeout: "30s" }
  );
  const token = tokenFrom(val);
  const spec = token
    ? http.get(BASE + "/uispec/latest", { headers: authHeaders(token), timeout: "30s" })
    : { status: 0 };
  const dash = token
    ? http.get(BASE + "/applications/prereg", { headers: authHeaders(token), timeout: "30s" })
    : { status: 0 };
  return {
    token: token,
    ok: mosipOk(cfg) && mosipOk(send) && mosipOk(val) && !!token && mosipOk(spec) && mosipOk(dash),
  };
}

export function logout(token) {
  if (!token) {
    return { status: 0 };
  }
  return http.post(BASE + "/login/invalidateToken", null, {
    headers: authHeaders(token),
    timeout: "30s",
  });
}

export function createApplication(token, user) {
  http.get(BASE + "/uispec/latest", { headers: authHeaders(token), timeout: "30s" });
  http.get(BASE + "/proxy/masterdata/templates/templatetypecodes/consent", {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.post(
    BASE + "/logAudit",
    envelope("mosip.pre-registration.ui.audit", {
      actionTimeStamp: utcNow(),
      description: "perf consent",
      eventId: "PREREG_PERF",
      eventName: "Perf",
      eventType: "SYSTEM",
      id: user,
      idType: "USER_ID",
      moduleId: "PREREG",
      moduleName: "pre-registration",
      sessionUserId: user,
      sessionUserName: user,
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  http.get(BASE + "/proxy/masterdata/dynamicfields?pageNumber=0&pageSize=10", {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/proxy/masterdata/locations/immediatechildren/RSK/" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.post(
    BASE + "/transliteration/transliterate",
    envelope("mosip.pre-registration.transliteration.transliterate", {
      from_field_value: "Perf Test User",
      from_field_lang: "eng",
      to_field_lang: "ara",
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  const created = http.post(
    BASE + "/applications/prereg",
    envelope("mosip.pre-registration.demographic.create", {
      langCode: LANG,
      requiredFields: [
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
      demographicDetails: { identity: identity(user) },
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  let prid = "";
  try {
    const body = created.json();
    prid = (body && body.response && (body.response.preRegistrationId || body.response.applicationId)) || "";
  } catch (e) {
    prid = "";
  }
  if (!prid) {
    return { prid: "", ok: false, docId: "" };
  }
  http.get(BASE + "/applications/prereg/" + prid, { headers: authHeaders(token), timeout: "30s" });
  http.post(
    BASE + "/proxy/masterdata/getApplicantType",
    envelope("mosip.applicanttype.getApplicantType", {
      attributes: [
        { attribute: "dateOfBirth", value: "1996/01/01" },
        { attribute: "genderCode", value: "MLE" },
        { attribute: "residenceStatus", value: "NFR" },
      ],
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  http.get(BASE + "/proxy/masterdata/applicanttype/001/languages?languages=" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/documents/preregistration/" + prid, { headers: authHeaders(token), timeout: "30s" });
  const upload = http.post(
    BASE + "/documents/" + prid,
    {
      "Document request": envelope("mosip.pre-registration.document.upload", {
        docCatCode: "POA",
        docTypCode: "RNC",
        langCode: LANG,
      }),
      file: PDF,
    },
    { headers: { Authorization: token, Cookie: "Authorization=" + token }, timeout: "60s" }
  );
  let docId = "";
  try {
    const body = upload.json();
    docId = (body && body.response && body.response.docId) || "";
  } catch (e) {
    docId = "";
  }
  http.get(BASE + "/applications/prereg/status/" + prid, { headers: authHeaders(token), timeout: "30s" });
  const status = http.put(BASE + "/applications/prereg/status/" + prid + "?statusCode=Pending_Appointment", null, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/applications/prereg/" + prid, { headers: authHeaders(token), timeout: "30s" });
  http.get(BASE + "/documents/preregistration/" + prid, { headers: authHeaders(token), timeout: "30s" });
  http.get(BASE + "/proxy/masterdata/locations/info/BNMR/" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  return { prid: prid, docId: docId, ok: mosipOk(created) && mosipOk(upload) && mosipOk(status) && !!prid };
}

function asTime(v) {
  if (v == null) {
    return "";
  }
  if (typeof v === "string") {
    return v.length === 5 ? v + ":00" : v;
  }
  if (Array.isArray(v) && v.length >= 2) {
    return String(v[0]).padStart(2, "0") + ":" + String(v[1]).padStart(2, "0") + ":00";
  }
  return String(v);
}

export function firstSlot(token) {
  http.get(BASE + "/proxy/masterdata/locationHierarchyLevels/" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/proxy/masterdata/locations/info/BNMR/" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/proxy/masterdata/registrationcenters/" + LANG + "/5/names?name=BNMR", {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/proxy/masterdata/workingdays/" + CENTER + "/" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/proxy/masterdata/registrationcenters/" + CENTER + "/" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  const avail = http.get(BASE + "/applications/appointment/slots/availability/" + CENTER, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  try {
    const days = avail.json("response.centerDetails");
    if (!Array.isArray(days)) {
      return null;
    }
    for (const day of days) {
      if (day.holiday === true || day.isHoliday === true) {
        continue;
      }
      const slots = day.timeSlots || [];
      for (const slot of slots) {
        const remaining = slot.availability != null ? slot.availability : 1;
        if (remaining <= 0) {
          continue;
        }
        return {
          date: day.date,
          from: asTime(slot.fromTime),
          to: asTime(slot.toTime),
        };
      }
    }
  } catch (e) {
    return null;
  }
  return null;
}

export function bookAppointment(token, user, prid) {
  http.get(BASE + "/applications/prereg/" + prid, { headers: authHeaders(token), timeout: "30s" });
  const slot = firstSlot(token);
  if (!slot) {
    return { ok: false, slot: null };
  }
  const booked = http.post(
    BASE + "/applications/appointment/" + prid,
    envelope("mosip.pre-registration.booking.book", {
      registration_center_id: CENTER,
      appointment_date: slot.date,
      time_slot_from: slot.from,
      time_slot_to: slot.to,
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  http.get(BASE + "/applications/appointment/" + prid, { headers: authHeaders(token), timeout: "30s" });
  http.get(BASE + "/proxy/masterdata/templates/templatetypecodes/Onscreen-Acknowledgement", {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.post(
    BASE + "/qrCode/generate",
    envelope("mosip.pre-registration.qrcode.generate", prid),
    { headers: authHeaders(token), timeout: "30s" }
  );
  http.post(
    BASE + "/notification",
    {
      NotificationRequestDTO: envelope("mosip.pre-registration.notification.notify", {
        eng: {
          name: "Perf Test User",
          preRegistrationId: prid,
          appointmentDate: slot.date,
          appointmentTime: slot.from,
          mobNum: "9090872300",
          emailID: user,
          additionalRecipient: false,
          isBatch: false,
        },
      }),
      langCode: LANG,
    },
    { headers: { Authorization: token, Cookie: "Authorization=" + token }, timeout: "30s" }
  );
  return { ok: mosipOk(booked), slot: slot };
}

export function editApplication(token, user, prid, docId) {
  http.get(BASE + "/uispec/latest", { headers: authHeaders(token), timeout: "30s" });
  http.get(BASE + "/applications/prereg/" + prid, { headers: authHeaders(token), timeout: "30s" });
  http.get(BASE + "/proxy/masterdata/dynamicfields?pageNumber=0&pageSize=10", {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/proxy/masterdata/locations/immediatechildren/RSK/" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.post(
    BASE + "/transliteration/transliterate",
    envelope("mosip.pre-registration.transliteration.transliterate", {
      from_field_value: "Perf Test User Updated",
      from_field_lang: "eng",
      to_field_lang: "ara",
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  const updated = http.put(
    BASE + "/applications/prereg/" + prid,
    envelope("mosip.pre-registration.demographic.update", {
      langCode: LANG,
      demographicDetails: { identity: identity(user, "Perf Test User Updated") },
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  http.post(
    BASE + "/proxy/masterdata/getApplicantType",
    envelope("mosip.applicanttype.getApplicantType", {
      attributes: [
        { attribute: "dateOfBirth", value: "1996/01/01" },
        { attribute: "genderCode", value: "MLE" },
        { attribute: "residenceStatus", value: "NFR" },
      ],
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  http.get(BASE + "/proxy/masterdata/applicanttype/001/languages?languages=" + LANG, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.get(BASE + "/documents/preregistration/" + prid, { headers: authHeaders(token), timeout: "30s" });
  if (docId) {
    http.del(BASE + "/documents/" + docId + "?preRegistrationId=" + prid, null, {
      headers: authHeaders(token),
      timeout: "60s",
    });
  }
  const upload = http.post(
    BASE + "/documents/" + prid,
    {
      "Document request": envelope("mosip.pre-registration.document.upload", {
        docCatCode: "POA",
        docTypCode: "RNC",
        langCode: LANG,
      }),
      file: PDF,
    },
    { headers: { Authorization: token, Cookie: "Authorization=" + token }, timeout: "60s" }
  );
  http.get(BASE + "/applications/prereg/status/" + prid, { headers: authHeaders(token), timeout: "30s" });
  http.put(BASE + "/applications/prereg/status/" + prid + "?statusCode=Pending_Appointment", null, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  return mosipOk(updated) && mosipOk(upload);
}

export function cancelAppointment(token, user, prid, slot) {
  http.get(BASE + "/applications/prereg", { headers: authHeaders(token), timeout: "30s" });
  const cancelled = http.put(BASE + "/applications/appointment/" + prid, null, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  http.post(
    BASE + "/notification/notify",
    {
      NotificationRequestDTO: JSON.stringify({
        name: "Perf Test User",
        preRegistrationId: prid,
        appointmentDate: slot ? slot.date : "",
        appointmentTime: slot ? slot.from : "",
        mobNum: "9090872300",
        emailID: user,
        isBatch: true,
      }),
      langCode: LANG,
    },
    { headers: { Authorization: token, Cookie: "Authorization=" + token }, timeout: "30s" }
  );
  return mosipOk(cancelled);
}

export function discardApplication(token, prid) {
  http.get(BASE + "/applications/prereg", { headers: authHeaders(token), timeout: "30s" });
  const deleted = http.del(BASE + "/applications/prereg/" + prid, null, {
    headers: authHeaders(token),
    timeout: "30s",
  });
  return mosipOk(deleted);
}

export function serviceToken() {
  const res = http.post(
    IAM + "/v1/authmanager/authenticate/clientidsecretkey",
    envelope("string", {
      clientId: "mosip-prereg-client",
      secretKey: "local-dev-testrig-secret",
      appId: "preregistration",
    }),
    { headers: { "Content-Type": "application/json" }, timeout: "30s" }
  );
  try {
    const body = res.json();
    return (body && body.response && body.response.token) || "";
  } catch (e) {
    return "";
  }
}

export function syncApplication(prid) {
  const token = serviceToken();
  if (!token) {
    return false;
  }
  const listed = http.post(
    BASE + "/sync",
    envelope("mosip.pre-registration.datasync.fetch.ids", {
      registrationCenterId: CENTER,
      fromDate: "2020-05-09",
      toDate: "2030-10-11",
    }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  const archive = http.get(BASE + "/sync/" + prid + "/" + MACHINE, {
    headers: authHeaders(token),
    timeout: "60s",
  });
  const consumed = http.post(
    BASE + "/sync/consumedPreRegIds",
    envelope("mosip.pre-registration.datasync.store", { preRegistrationIds: [prid] }),
    { headers: authHeaders(token), timeout: "30s" }
  );
  return mosipOk(listed) && mosipOk(archive) && mosipOk(consumed);
}
