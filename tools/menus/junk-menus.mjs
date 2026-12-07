// Takes ad copy out of menus already in the app: lines an ordering platform's sales page put there
// ("Be found where guests are looking.") instead of dishes. Uses the same rule as the menu reader
// (dropAdCopy in parse.mjs). Rated dishes are always kept. DRY=1 only reports.
//
//   GOOGLE_APPLICATION_CREDENTIALS=sa.json node junk-menus.mjs [report.json]

import admin from "firebase-admin";
import fs from "node:fs";
import { dropAdCopy } from "./parse.mjs";

const DRY = process.env.DRY === "1";
admin.initializeApp();
const db = admin.firestore();

const docs = (await db.collection("dishes").where("createdBy", "==", "dishcover-menu-check").get()).docs;
const byPlace = new Map();
for (const d of docs) {
  const x = { ref: d.ref, id: d.id, ...d.data() };
  (byPlace.get(x.placeId) ?? byPlace.set(x.placeId, []).get(x.placeId)).push(x);
}
const report = { at: new Date().toISOString(), places: [] };
const del = [];
const placeUpdates = [];
for (const [placeId, list] of byPlace) {
  list.sort((a, b) => (a.menuIndex ?? 0) - (b.menuIndex ?? 0));
  const kept = new Set(dropAdCopy(list).map((x) => x.id));
  const out = list.filter((x) => !kept.has(x.id) && !(x.ratingCount > 0) && !(x.crownCount > 0));
  if (out.length < 3) continue;
  report.places.push({ placeId, place: list[0].placeName, dishes: list.length, removed: out.length, sample: out.slice(0, 6).map((x) => x.name) });
  out.forEach((x) => del.push(x.ref));
  placeUpdates.push([placeId, list.length - out.length]);
}
report.places.sort((a, b) => b.removed - a.removed);
report.removed = del.length;
fs.writeFileSync(process.argv[2] ?? "junk-report.json", JSON.stringify(report, null, 1));
for (const p of report.places) console.log(`${p.place}: removing ${p.removed} of ${p.dishes}, e.g. ${p.sample.slice(0, 3).join(" / ")}`);
console.log(`${report.places.length} places, ${del.length} lines${DRY ? " (dry run)" : ""}`);

if (!DRY) {
  for (let i = 0; i < del.length; i += 400) {
    const b = db.batch();
    del.slice(i, i + 400).forEach((r) => b.delete(r));
    await b.commit();
  }
  for (const [id, n] of placeUpdates) await db.collection("places").doc(id).set({ dishCount: n }, { merge: true });
  // "New on the menu" posts that announced the junk lines go too when the whole menu was junk.
  for (const [id, n] of placeUpdates.filter(([, n]) => n === 0)) {
    const feed = await db.collection("feed").where("placeId", "==", id).where("type", "==", "menu").get();
    for (const f of feed.docs) await f.ref.delete();
  }
}
