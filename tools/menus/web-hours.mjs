// Loads hand-checked opening hours (tools/menus/web-hours.json) into the live places.
//
//   GOOGLE_APPLICATION_CREDENTIALS=sa.json node web-hours.mjs [web-hours.json]
//
// Each entry was read off the restaurant's own website (or its own listing) by hand, so it is ours
// to keep: stored with hoursSource "web", and hours.mjs leaves those places alone.
// Entry: { id, name, tz?, hours: { Sun: "11:00-22:00", Mon: "closed", Tue: "07:00-14:00,17:00-02:00", ... },
//          source, checkedAt }. A day left null or missing counts as closed only when at least one
// other day has hours. "24h" means open all day. Ranges that end at or before they start run past midnight.
// DRY=1 only prints what it would write.

import fs from "node:fs";

const DAYS = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
const WEEK = 7 * 1440;
const file = process.argv[2] ?? "web-hours.json";
const DRY = process.env.DRY === "1";

const mins = (t) => {
  const m = /^(\d{1,2}):(\d{2})$/.exec(t.trim());
  if (!m || +m[1] > 24 || +m[2] > 59) throw new Error(`bad time "${t}"`);
  return +m[1] * 60 + +m[2];
};

/** Weekday strings to the flat [start, end, ...] minute list the app reads (Sunday 00:00 = 0). */
export function toWeek(hours) {
  const out = [];
  DAYS.forEach((d, i) => {
    const v = (hours[d] ?? "").trim().toLowerCase();
    if (!v || v === "closed") return;
    if (v === "24h") { out.push(i * 1440, (i + 1) * 1440); return; }
    for (const range of v.split(",")) {
      const [a, b] = range.split("-");
      const s = i * 1440 + mins(a);
      let e = i * 1440 + mins(b);
      if (e <= s) e += 1440;
      out.push(s, e);
    }
  });
  // Merge back-to-back days (Sat 24h + Sun 24h) so "open 24 hours" reads right.
  const merged = [];
  for (let k = 0; k < out.length; k += 2) {
    const last = merged.length - 1;
    if (last > 0 && merged[last] === out[k]) merged[last] = out[k + 1];
    else merged.push(out[k], out[k + 1]);
  }
  if (merged.length === 2 && merged[0] === 0 && merged[1] >= WEEK) return [0, WEEK];
  return merged;
}

const { places = [] } = JSON.parse(fs.readFileSync(file, "utf8"));
const rows = [];
for (const p of places) {
  if (!p.id || !p.hours) continue;
  try {
    const h = toWeek(p.hours);
    if (!h.length) continue;
    rows.push([p.id, { hours: h, tz: p.tz ?? "America/New_York", hoursSource: "web", hoursUrl: p.source ?? "", hoursCheckedAt: Date.parse(p.checkedAt) || Date.now() }]);
  } catch (e) { console.log(`skip ${p.name}: ${e.message}`); }
}
console.log(`${rows.length} of ${places.length} entries have hours`);
if (DRY) { rows.slice(0, 5).forEach((r) => console.log(JSON.stringify(r))); process.exit(0); }

const { default: admin } = await import("firebase-admin");
admin.initializeApp();
const db = admin.firestore();
let written = 0, missing = 0;
const later = [];
for (let i = 0; i < rows.length; i += 300) {
  const chunk = rows.slice(i, i + 300);
  const snaps = await db.getAll(...chunk.map(([id]) => db.collection("places").doc(id)));
  const b = db.batch();
  chunk.forEach(([id, data], k) => {
    if (snaps[k].exists) { b.set(snaps[k].ref, data, { merge: true }); written++; } else later.push([id, data]);
  });
  await b.commit();
}
// Ids can change when a town sheet re-imports a place; fall back to the same name within 400 m.
const byId = new Map(places.map((p) => [p.id, p]));
const meters = (a, b) => {
  const R = 6371000, r = Math.PI / 180;
  const x = Math.sin(((b.lat - a.lat) * r) / 2) ** 2 + Math.cos(a.lat * r) * Math.cos(b.lat * r) * Math.sin(((b.lng - a.lng) * r) / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(x));
};
for (const [id, data] of later) {
  const p = byId.get(id);
  const hits = (await db.collection("places").where("name", "==", p.name).get()).docs
    .filter((d) => !p.lat || meters(p, d.data()) < 400);
  if (hits.length !== 1) { missing++; console.log(`not in the app: ${p.name} (${id})`); continue; }
  await hits[0].ref.set(data, { merge: true });
  written++;
}
console.log(JSON.stringify({ written, missing }));
