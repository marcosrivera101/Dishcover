// Turns a hand-gathered town sheet (Muse's / Grok's format) into the menu check's seed format,
// so sync-firestore.mjs can load it into the live app.
//
//   node import-sheet.mjs handoffs/manchester.jsonl area-manchester.json
//
// Input: one JSON array per line: Restaurant, Address, Phone, Cuisine/Type, Category, Dish,
// Description, Price, Photo URL, Source (first line is the header).
// Each restaurant is matched to its OpenStreetMap place (same ids as the automatic job, so the
// two never double up); places OSM doesn't know are placed by their address.

import fs from "node:fs";
import { cleanItem } from "./parse.mjs";
import { categorize, tagsFor, allergensFor } from "./taxonomy.mjs";

const [inp, out] = process.argv.slice(2);
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const slug = (s) => s.toLowerCase().normalize("NFKD").replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "").slice(0, 60);
const norm = (s) => s.toLowerCase().replace(/['’`]/g, "").replace(/\b(the|restaurant|cafe|café|bar|grill|and|&|llc|inc)\b/g, "").replace(/[^a-z0-9]+/g, "");
const UA = { "User-Agent": "Dishcover menu import (godishcover.com)" };

const lines = fs.readFileSync(inp, "utf8").split("\n").filter(Boolean).map((l) => JSON.parse(l));
const head = lines.shift().map((h) => String(h).toLowerCase());
const col = (name) => head.findIndex((h) => h.startsWith(name));
// Gatherers sometimes add sourcing notes to the Description column ("AGGREGATOR (DoorDash) - price may be
// marked up", "On own Toast ordering menu; price not extractable"). Those are for us, not diners, so the
// note and everything after it is dropped; a real description before it stays.
const SOURCE_NOTE = /\s*\b(aggregator\b|on own \S+ ordering menu\b|partial: no own\b).*$/is;
const C = { r: col("restaurant"), a: col("address"), cu: col("cuisine"), cat: col("category"), d: col("dish"), desc: col("description"), p: col("price"), ph: col("photo"), src: col("source") };

// Group rows by restaurant + address.
const byPlace = new Map();
for (const row of lines) {
  const name = String(row[C.r] ?? "").trim(), dish = String(row[C.d] ?? "").trim();
  if (!name || !dish) continue;
  const key = name + "|" + String(row[C.a] ?? "").trim();
  if (!byPlace.has(key)) byPlace.set(key, { name, address: String(row[C.a] ?? "").trim(), cuisine: String(row[C.cu] ?? "").trim(), rows: [] });
  byPlace.get(key).rows.push(row);
}
log(`${lines.length} rows, ${byPlace.size} restaurants`);

// Town from the file name (handoffs/west-hartford.jsonl -> West Hartford); addresses can name a village.
const town = inp.split("/").pop().replace(/\.jsonl$/, "").split("-").map((w) => w[0].toUpperCase() + w.slice(1)).join(" ");

async function overpassTown() {
  const q = `[out:json][timeout:90];area["name"="${town}"]["boundary"="administrative"]["is_in:state_code"!="NH"]->.t;
(nwr["amenity"~"^(restaurant|fast_food|cafe|ice_cream|food_court|pub|bar)$"]["name"](area.t);
 nwr["shop"~"^(bakery|deli|pastry|coffee)$"]["name"](area.t););out center tags;`;
  // Overpass is often busy for a few minutes at a time, so go round the mirrors twice.
  const hosts = ["https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter", "https://overpass.private.coffee/api/interpreter"];
  for (const host of [...hosts, ...hosts]) {
    try {
      const r = await fetch(host, { method: "POST", body: new URLSearchParams({ data: q }), headers: UA });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      const els = (await r.json()).elements ?? [];
      if (els.length === 0) throw new Error("no places (Overpass timed out?)");
      return els;
    } catch (e) { log(`overpass ${host}: ${e.message}`); await new Promise((r) => setTimeout(r, 30000)); }
  }
  // Without OpenStreetMap the places would get new ids and double up with the automatic job's.
  throw new Error("OpenStreetMap is unreachable; try again later");
}

async function geocode(address) {
  await new Promise((r) => setTimeout(r, 1100)); // Nominatim allows one request a second.
  const u = `https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=us&q=${encodeURIComponent(address)}`;
  try {
    const j = await (await fetch(u, { headers: UA })).json();
    return j[0] ? { lat: Number(j[0].lat), lng: Number(j[0].lon) } : null;
  } catch { return null; }
}

// The town search also finds same-named towns elsewhere (Manchester, England), so keep Connecticut only.
const inCT = (o) => o.lat > 40.9 && o.lat < 42.1 && o.lng > -73.8 && o.lng < -71.7;
const osmAll = (await overpassTown()).filter((e) => e.tags?.name).map((e) => ({
  id: `osm-${e.type[0]}${e.id}`, n: norm(e.tags.name), lat: e.lat ?? e.center?.lat, lng: e.lon ?? e.center?.lon,
  street: (e.tags["addr:housenumber"] ?? "") + " " + (e.tags["addr:street"] ?? ""), website: e.tags.website ?? "",
}));
const osm = osmAll.filter(inCT);
log(`${town}: ${osm.length} places in OpenStreetMap`);

// Places the automatic job already knows by hand (extra-places.json) keep that job's id.
const EXTRA = JSON.parse(fs.readFileSync(new URL("./extra-places.json", import.meta.url)));
const places = [], dishes = [], retire = [];
let matched = 0, geocoded = 0, missed = 0;
for (const p of byPlace.values()) {
  const n = norm(p.name);
  const num = p.address.match(/^\d+/)?.[0];
  const cands = osm.filter((o) => o.n && (o.n === n || o.n.includes(n) || n.includes(o.n)));
  const hit = cands.find((o) => num && o.street.trim().startsWith(num)) ?? (cands.length === 1 ? cands[0] : null);
  let place;
  // Earlier imports searched without the Connecticut filter and could pick a same-named place in
  // another Manchester; retire whatever that old match would have been.
  const oldCands = osmAll.filter((o) => o.n && (o.n === n || o.n.includes(n) || n.includes(o.n)));
  const oldHit = oldCands.find((o) => num && o.street.trim().startsWith(num)) ?? (oldCands.length === 1 ? oldCands[0] : null);
  if (oldHit && !inCT(oldHit)) retire.push(oldHit.id);
  const extra = EXTRA.find((x) => norm(x.name) === n);
  if (extra && !hit) { matched++; place = { id: `x-${slug(extra.name)}`, lat: extra.lat, lng: extra.lng, website: extra.website ?? "" }; }
  else if (hit) { matched++; place = { id: hit.id, lat: hit.lat, lng: hit.lng, website: hit.website }; retire.push(`x-${slug(p.name)}-${slug(town)}`); }
  else {
    // Suites trip the geocoder ("1540 Pleasant Valley Rd Ste E"), so try without them too.
    const bare = p.address.replace(/,?\s*(\b(ste|suite|unit|space)\b\.?|#)\s*#?\s*[\w-]+/i, "");
    // Last try: number and street up to its suffix ("265 Ellington Rd e530" -> "265 Ellington Rd"), plus town.
    const street = p.address.split(",")[0].match(/^.*?\b(rd|road|ave|avenue|st|street|blvd|dr|drive|tpke|turnpike|ln|lane|way|pl|place|ct|hwy|pike|plz|plaza|sq|pkwy)\b\.?/i)?.[0];
    const short = street ? `${street}, ${town}, CT` : null;
    const g = p.address && ((await geocode(p.address)) ?? (bare !== p.address ? await geocode(bare) : null) ?? (short && short !== bare ? await geocode(short) : null));
    if (!g) { missed++; log(`no location for ${p.name} (${p.address})`); continue; }
    geocoded++;
    place = { id: `x-${slug(p.name)}-${slug(town)}`, ...g, website: "" };
  }
  const own = p.rows.map((r) => String(r[C.src] ?? "")).find((s) => /^https?:/.test(s) && !/doordash|ubereats|grubhub|allmenus|postmates|seamless|menupix|yelp|slicelife|toasttab|order\./.test(s));
  places.push({
    id: place.id, name: p.name, address: p.address.replace(/\s+\d{5}(-\d{4})?$/, ""), lat: place.lat, lng: place.lng,
    cuisine: p.cuisine.toLowerCase().replace(/\s*\/\s*/g, ";"), website: place.website || own || "", menuSource: "hand-gathered",
  });
  const seen = new Set();
  for (const r of p.rows) {
    const c = cleanItem({ name: String(r[C.d]).trim(), description: String(r[C.desc] ?? "").replace(/\b(view options|learn more|regular price|view product|ayce item, no individual price|buffet item, no individual price)\b/gi, "").replace(/^\s*from\s*$/i, "").replace(SOURCE_NOTE, "").replace(/\s+/g, " ").trim(), price: String(r[C.p] ?? "").trim(), section: String(r[C.cat] ?? "").trim() });
    if (!c) continue;
    const price = c.price && /\d/.test(c.price) && Number(String(c.price).replace(/[^0-9.]/g, "")) > 0 ? `$${Number(String(c.price).replace(/[^0-9.]/g, "")).toFixed(2)}` : "";
    const id = `${place.id}-${slug(c.name)}`;
    if (seen.has(id)) continue;
    seen.add(id);
    // The restaurant's own photo of the dish; photos/mirror.mjs copies it to our storage.
    const photo = String(r[C.ph] ?? "").trim();
    dishes.push({
      ...(/^https?:\/\//.test(photo) ? { photoSrc: photo } : {}),
      id, placeId: place.id, name: c.name, description: c.description ?? "", price, section: c.section ?? "",
      categories: categorize(c.name, c.description, p.cuisine + " " + p.name, c.section),
      tags: tagsFor(c.name, c.description, p.cuisine), allergens: allergensFor(c.name, c.description),
    });
  }
}
for (const p of places) p.dishCount = dishes.filter((d) => d.placeId === p.id).length;
fs.writeFileSync(out, JSON.stringify({ area: `${town}, CT (hand-gathered)`, generatedAt: new Date().toISOString(), places, dishes, retire, replaceMenus: true }));
log(`wrote ${out}: ${places.length} places (${matched} matched, ${geocoded} by address, ${missed} skipped), ${dishes.length} dishes`);
