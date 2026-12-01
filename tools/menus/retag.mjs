// Recomputes the automatic food types and diet tags (healthy, vegetarian, spicy...) on every Dishcover-added dish,
// so a fix to the rules in taxonomy.mjs reaches dishes loaded before it.
//
//   GOOGLE_APPLICATION_CREDENTIALS=sa.json node retag.mjs

import admin from "firebase-admin";
import { tagsFor, categorize } from "./taxonomy.mjs";

admin.initializeApp();
const db = admin.firestore();
const cuisine = new Map((await db.collection("places").select("cuisine").get()).docs.map((d) => [d.id, d.get("cuisine") ?? ""]));
const dishes = await db.collection("dishes").where("createdBy", "==", "dishcover-menu-check").select("name", "description", "placeId", "placeName", "section", "tags", "categories").get();
const changed = [];
for (const d of dishes.docs) {
  const tags = tagsFor(d.get("name") ?? "", d.get("description") ?? "", cuisine.get(d.get("placeId")) ?? "");
  const old = d.get("tags") ?? [];
  const cats = categorize(d.get("name") ?? "", d.get("description") ?? "", (cuisine.get(d.get("placeId")) ?? "") + " " + (d.get("placeName") ?? ""), d.get("section") ?? "");
  const oldCats = d.get("categories") ?? [];
  const same = (a, b) => a.length === b.length && a.every((t) => b.includes(t));
  if (!same(tags, old) || !same(cats, oldCats)) changed.push([d.ref, tags, cats]);
}
for (let i = 0; i < changed.length; i += 400) {
  const b = db.batch();
  changed.slice(i, i + 400).forEach(([ref, tags, categories]) => b.update(ref, { tags, categories }));
  await b.commit();
}
console.log(`${dishes.size} dishes checked, ${changed.length} retagged`);
