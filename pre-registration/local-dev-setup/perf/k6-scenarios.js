import { check } from "k6";
import {
  bookAppointment,
  cancelAppointment,
  createApplication,
  discardApplication,
  editApplication,
  login,
  logout,
  syncApplication,
  uniqueUser,
} from "./k6-lib.js";

const P95 = __ENV.P95 || "5000";

export const options = {
  vus: Number(__ENV.VUS || 8),
  iterations: Number(__ENV.COUNT || 40),
  thresholds: {
    http_req_failed: ["rate<0.05"],
    http_req_duration: ["p(95)<" + P95],
    checks: ["rate>0.95"],
  },
};

function pickScenario() {
  const named = (__ENV.SCENARIO || "mix").toLowerCase();
  if (named !== "mix") {
    return named;
  }
  const n = Math.random() * 100;
  if (n < 5) return "login";
  if (n < 33) return "create";
  if (n < 61) return "book";
  if (n < 73) return "edit";
  if (n < 85) return "rebook";
  if (n < 88) return "cancel";
  if (n < 90) return "discard";
  return "sync";
}

export default function () {
  const scenario = pickScenario();
  const user = uniqueUser();
  const session = login(user);
  let ok = session.ok;
  let prid = "";
  let docId = "";
  let slot = null;

  if (scenario === "login") {
    logout(session.token);
    check(null, { [scenario]: () => ok });
    return;
  }

  if (ok) {
    const created = createApplication(session.token, user);
    ok = ok && created.ok;
    prid = created.prid;
    docId = created.docId;
  }

  if (ok && (scenario === "book" || scenario === "rebook" || scenario === "cancel" || scenario === "sync")) {
    const booked = bookAppointment(session.token, user, prid);
    ok = ok && booked.ok;
    slot = booked.slot;
  }

  if (ok && scenario === "edit") {
    ok = editApplication(session.token, user, prid, docId);
  }

  if (ok && scenario === "rebook") {
    const booked = bookAppointment(session.token, user, prid);
    ok = ok && booked.ok;
  }

  if (ok && scenario === "cancel") {
    ok = cancelAppointment(session.token, user, prid, slot);
  }

  if (ok && scenario === "discard") {
    ok = discardApplication(session.token, prid);
  }

  if (ok && scenario === "sync") {
    ok = syncApplication(prid);
  }

  logout(session.token);
  check(null, { [scenario]: () => ok });
}
