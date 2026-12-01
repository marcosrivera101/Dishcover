// Fills in opening hours for every restaurant so suggestions only show places that are open.
//
//   GOOGLE_APPLICATION_CREDENTIALS=sa.json MAPS_API_KEY=... node hours.mjs [report.json]
//
// Hours are stored on each place as `hours`: a flat list of [start, end, start, end, ...] in minutes
// from Sunday 00:00 local time (an overnight period ends past 10080), plus `tz` (IANA time zone),
// `hoursSource` ("osm" or "google") and `hoursCheckedAt`.
//
// 1. OpenStreetMap first (free, kept): places that came from OSM get their opening_hours tag.
// 2. Google Places for the rest, places with menus first. Google's terms only allow caching for
//    30 days, so Google hours are refreshed (or cleared) after GOOGLE_DAYS. MAX_GOOGLE caps the
//    lookups per run to stay inside the free monthly allowance. Stored Google place IDs make later
//    refreshes a single Place Details call.
// Hand-checked hours (hoursSource "web", written from web-hours.json by another step) are never touched here.
// DRY=1 only reports.

import admin from "firebase-admin";
import fs from "node:fs";
import OpeningHours from "opening_hours";
import { find as findTz } from "geo-tz";

const KEY = process.env.MAPS_API_KEY;
const MAX_GOOGLE = Number(process.env.MAX_GOOGLE ?? 900);
const GOOGLE_DAYS = Number(process.env.GOOGLE_DAYS ?? 28);
const OSM_DAYS = Number(process.env.OSM_DAYS ?? 60);
const MISS_DAYS = Number(process.env.MISS_DAYS ?? 60);
const DRY = process.env.DRY === "1";
const reportPath = process.argv[2] ?? "hours-report.json";
const WEEK = 7 * 1440;
const DAY = 864e5;

admin.initializeApp();
const db = admin.firestore();
const now = Date.now();

const tzOf = (p) => (p.lat || p.lng ? findTz(p.lat, p.lng)[0] : null) ?? "America/New_York";

// ---------- OpenStreetMap ----------

// A Sunday with no US holidays nearby; the parser runs in UTC (TZ=UTC) so wall-clock times map 1:1.
const REF = new Date("2026-01-04T00:00:00Z");
function fromOsm(value, p) {
  try {
    const oh = new OpeningHours(value, { lat: p.lat || 41.76, lon: p.lng || -72.68, address: { country_code: "us", state: "" } }, { mode: 0 });
    const iv = oh.getOpenIntervals(REF, new Date(REF.getTime() + 8 * DAY))
      .filter((x) => !x[2])
      .map(([a, b]) => [Math.round((a - REF) / 6e4), Math.round((b - REF) / 6e4)])
      .filter(([s]) => s < WEEK)
      .map(([s, e]) => [s, Math.min(e, s === 0 && e >= WEEK ? WEEK : WEEK + 1440)]);
    return iv.length ? iv.flat() : null;
  } catch { return null; }
}

async function overpass(q) {
  for (const host of ["https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter", "https://overpass.private.coffee/api/interpreter", "https://overpass-api.de/api/interpreter"]) {
    try {
      const res = await fetch(host, { method: "POST", body: "data=" + encodeURIComponent(q), headers: { "Content-Type": "application/x-www-form-urlencoded", Accept: "application/json", "User-Agent": "Dishcover-hours/1.0 (+https://godishcover.web.app)" } });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      return (await res.json()).elements ?? [];
    } catch (e) { console.log(`overpass ${host}: ${e.message}`); await new Promise((r) => setTimeout(r, 15000)); }
  }
  return null;
}

// ---------- Google ----------

const words = (s) => new Set(s.toLowerCase().replace(/['’`]/g, "").replace(/&/g, " and ").split(/[^a-z0-9]+/).filter((w) => w.length > 1 && !["the", "and", "of", "restaurant", "cafe", "bar", "grill", "llc", "inc"].includes(w)));
function sameName(a, b) {
  const A = words(a), B = words(b);
  if (!A.size || !B.size) return false;
  return [...A].filter((w) => B.has(w)).length / Math.min(A.size, B.size) >= 0.5;
}
function meters(a, b) {
  const R = 6371000, r = Math.PI / 180;
  const x = Math.sin(((b.lat - a.lat) * r) / 2) ** 2 + Math.cos(a.lat * r) * Math.cos(b.lat * r) * Math.sin(((b.lng - a.lng) * r) / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(x));
}
function fromGoogle(h) {
  const periods = h?.periods ?? [];
  if (!periods.length) return null;
  if (periods.length === 1 && !periods[0].close) return [0, WEEK]; // open 24/7
  const out = [];
  for (const { open, close } of periods) {
    if (!open || !close) continue;
    const s = open.day * 1440 + (open.hour ?? 0) * 60 + (open.minute ?? 0);
    let e = close.day * 1440 + (close.hour ?? 0) * 60 + (close.minute ?? 0);
    if (e <= s) e += WEEK;
    out.push(s, e);
  }
  return out.length ? out : null;
}

async function call(url, init) {
  for (let attempt = 1; attempt <= 3; attempt++) {
    const res = await fetch(url, init);
    if (res.status === 429 || res.status >= 500) { await new Promise((r) => setTimeout(r, 5000 * attempt)); continue; }
    const json = await res.json();
    if (!res.ok) throw Object.assign(new Error(json.error?.message ?? `HTTP ${res.status}`), { fatal: res.status === 403 || res.status === 400, gone: res.status === 404 });
    return json;
  }
  throw new Error("Places kept failing");
}

// Returns { id, hours } or null when Google has no matching listing.
async function google(p) {
  const mask = "regularOpeningHours,utcOffsetMinutes";
  if (p.googlePlaceId) {
    try {
      const g = await call(`https://places.googleapis.com/v1/places/${encodeURIComponent(p.googlePlaceId)}`, { headers: { "X-Goog-Api-Key": KEY, "X-Goog-FieldMask": mask } });
      return { id: p.googlePlaceId, hours: fromGoogle(g.regularOpeningHours) };
    } catch (e) { if (!e.gone) throw e; }
  }
  const json = await call("https://places.googleapis.com/v1/places:searchText", {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Goog-Api-Key": KEY, "X-Goog-FieldMask": "places.id,places.displayName,places.location,places.businessStatus,places.regularOpeningHours" },
    body: JSON.stringify({
      textQuery: [p.name, p.address].filter(Boolean).join(", "),
      maxResultCount: 3,
      ...(p.lat || p.lng ? { locationBias: { circle: { center: { latitude: p.lat, longitude: p.lng }, radius: 500 } } } : {}),
    }),
  });
  const near = (json.places ?? []).filter((g) => g.location && sameName(p.name, g.displayName?.text ?? "") &&
    (!(p.lat || p.lng) || meters(p, { lat: g.location.latitude, lng: g.location.longitude }) < 300));
  const g = near.find((x) => x.businessStatus === "OPERATIONAL") ?? near[0];
  return g ? { id: g.id, hours: fromGoogle(g.regularOpeningHours) } : null;
}

// ---------- run ----------

const all = (await db.collection("places").get()).docs.map((d) => ({ id: d.id, ...d.data() })).filter((p) => !p.closed);
const report = { at: new Date().toISOString(), places: all.length, osm: 0, google: 0, googleNoHours: 0, notFound: 0, cleared: 0, errors: 0 };
const writes = [];
const save = (p, data) => { writes.push([p.id, data]); Object.assign(p, data); };
const del = admin.firestore.FieldValue.delete();

// 1. OSM
const osmDue = all.filter((p) => /^osm-[nwr]\d+$/.test(p.id) && !["google", "web"].includes(p.hoursSource) && now - (p.osmHoursCheckedAt ?? 0) > OSM_DAYS * DAY);
console.log(`${all.length} places; ${osmDue.length} to check on OpenStreetMap`);
for (let i = 0; i < osmDue.length; i += 400) {
  const chunk = osmDue.slice(i, i + 400);
  const ids = { n: [], w: [], r: [] };
  chunk.forEach((p) => ids[p.id[4]].push(p.id.slice(5)));
  const q = `[out:json][timeout:90];(${["n", "w", "r"].filter((k) => ids[k].length).map((k) => `${{ n: "node", w: "way", r: "relation" }[k]}(id:${ids[k].join(",")});`).join("")});out tags;`;
  const els = await overpass(q);
  if (!els) { console.log("OpenStreetMap unreachable; skipping this chunk"); continue; }
  await new Promise((r) => setTimeout(r, 10000)); // be polite to the shared Overpass servers
  const tags = new Map(els.map((e) => [`osm-${e.type[0]}${e.id}`, e.tags ?? {}]));
  for (const p of chunk) {
    const v = tags.get(p.id)?.opening_hours;
    const h = v ? fromOsm(v, p) : null;
    if (h) { save(p, { hours: h, tz: tzOf(p), hoursSource: "osm", hoursCheckedAt: now, osmHoursCheckedAt: now }); report.osm++; }
    else save(p, { osmHoursCheckedAt: now });
  }
}

// 2. Google: places with no OSM hours whose Google hours are missing or older than GOOGLE_DAYS.
const stale = (p) => p.hoursSource === "google" && now - (p.hoursCheckedAt ?? 0) > GOOGLE_DAYS * DAY;
const googleDue = KEY ? all
  .filter((p) => p.hoursSource !== "osm" && (stale(p) || (!p.hoursSource && now - (p.googleHoursTriedAt ?? 0) > MISS_DAYS * DAY)))
  .sort((a, b) => (b.dishCount ?? 0) - (a.dishCount ?? 0))
  : [];
const capped = googleDue.slice(0, MAX_GOOGLE);
// Google hours we can't refresh this run are cleared, so nothing is kept past Google's cache limit.
for (const p of googleDue.slice(MAX_GOOGLE)) if (stale(p)) { save(p, { hours: del, hoursSource: del, hoursCheckedAt: del }); report.cleared++; }
console.log(`${googleDue.length} to look up on Google, doing ${capped.length}${DRY ? " (dry run)" : ""}`);

let fatal = null;
const queue = [...capped];
async function worker() {
  while (queue.length && !fatal) {
    const p = queue.shift();
    try {
      const g = await google(p);
      if (!g) { report.notFound++; save(p, { googleHoursTriedAt: now }); continue; }
      if (g.hours) { save(p, { hours: g.hours, tz: tzOf(p), hoursSource: "google", hoursCheckedAt: now, googlePlaceId: g.id }); report.google++; }
      else { report.googleNoHours++; save(p, { googlePlaceId: g.id, googleHoursTriedAt: now, ...(p.hoursSource === "google" ? { hours: del, hoursSource: del, hoursCheckedAt: del } : {}) }); }
    } catch (e) { report.errors++; if (e.fatal) fatal = e; else console.log(`skip ${p.name}: ${e.message}`); }
  }
}
await Promise.all(Array.from({ length: 5 }, worker));

if (!DRY) {
  for (let i = 0; i < writes.length; i += 400) {
    const b = db.batch();
    writes.slice(i, i + 400).forEach(([id, data]) => b.set(db.collection("places").doc(id), data, { merge: true }));
    await b.commit();
  }
}
const withHours = all.filter((p) => Array.isArray(p.hours) && p.hours.length);
report.withHours = withHours.length;
report.withMenusAndHours = withHours.filter((p) => (p.dishCount ?? 0) > 0).length;
report.withMenus = all.filter((p) => (p.dishCount ?? 0) > 0).length;
report.googleLeft = Math.max(0, googleDue.length - capped.length);
fs.writeFileSync(reportPath, JSON.stringify(report, null, 1));
console.log(JSON.stringify(report));
if (fatal) { console.error(`Places API refused: ${fatal.message}`); process.exit(1); }
