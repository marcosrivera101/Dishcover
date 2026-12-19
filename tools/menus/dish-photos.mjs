// Restaurant photos of dishes, shown in the app instead of the generic food picture.
//
//   GOOGLE_APPLICATION_CREDENTIALS=sa.json node dish-photos.mjs
//
// 1. Chains: ../photos/chain-photos.tsv (chain, dish, official photo URL, from Marcos's chain photo
//    manifest) gives every location of that chain the photo on its matching dish.
// 2. Every dish with a photoSrc (the town sheets' Photo URL column, or step 1) whose photo isn't
//    copied yet is downloaded, shrunk to a 720 px JPEG and saved to Storage at dishes/<dishId>.jpg;
//    the dish then gets photoUrl, which the app shows. A source that fails is remembered in
//    photoFail and skipped next time (RETRY=1 tries those again).

import admin from "firebase-admin";
import fs from "node:fs";
import crypto from "node:crypto";
import sharp from "sharp";

const BUCKET = process.env.BUCKET ?? "godishcover.firebasestorage.app";
const RETRY = process.env.RETRY === "1";
const LIMIT = Number(process.env.MAX_PHOTOS ?? 20000);
// libvips crashed the whole run once ("double free or corruption") with many images decoding at
// once, so it gets one thread and no cache; downloads still run side by side.
sharp.concurrency(1);
sharp.cache(false);
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);

admin.initializeApp({ storageBucket: BUCKET });
const db = admin.firestore();
const bucket = admin.storage().bucket();

async function commitAll(ops) {
  for (let i = 0; i < ops.length; i += 400) {
    const batch = db.batch();
    ops.slice(i, i + 400).forEach((op) => op(batch));
    await batch.commit();
  }
}

// ---- 1. Chain photos ----
const norm = (s) => String(s).toLowerCase().normalize("NFKD").replace(/[®™©]/g, "").replace(/['’`]/g, "")
  .replace(/\b(the|restaurant|cafe|café|bar|grill|and|llc|inc|co)\b/g, "").replace(/&/g, "").replace(/[^a-z0-9]+/g, "");
const tsv = new URL("../photos/chain-photos.tsv", import.meta.url);
if (fs.existsSync(tsv)) {
  const chains = new Map(); // chain norm -> Map(dish norm -> url)
  for (const line of fs.readFileSync(tsv, "utf8").split("\n").slice(1)) {
    const [chain, dish, url] = line.split("\t");
    if (!chain || !dish || !/^https?:\/\//.test(url ?? "")) continue;
    const c = norm(chain.replace(/-/g, " "));
    if (!chains.has(c)) chains.set(c, new Map());
    chains.get(c).set(norm(dish), url.trim());
  }
  const chainOf = (name) => {
    const n = norm(name);
    if (n.length < 4) return null;
    for (const c of chains.keys()) if (n === c || n.startsWith(c) || (n.length >= 5 && c.startsWith(n))) return c;
    return null;
  };
  let places = 0, set = 0;
  const ops = [];
  for (const doc of (await db.collection("places").select("name").get()).docs) {
    const c = chainOf(doc.get("name") ?? "");
    if (!c) continue;
    places++;
    const photos = chains.get(c);
    const keys = [...photos.keys()];
    for (const d of (await db.collection("dishes").where("placeId", "==", doc.id).select("name", "photoSrc").get()).docs) {
      if (d.get("photoSrc")) continue; // the restaurant's own sheet photo wins
      const n = norm(d.get("name") ?? "");
      if (n.length < 3) continue;
      // Exact name, else the longest manifest name that one contains the other ("Whopper Meal" ~ "Whopper").
      const url = photos.get(n) ?? photos.get(keys.filter((k) => k.length >= 6 && (n.includes(k) || k.includes(n))).sort((a, b) => b.length - a.length)[0]);
      if (!url) continue;
      ops.push((b) => b.update(d.ref, { photoSrc: url }));
      set++;
    }
  }
  await commitAll(ops);
  log(`chains: ${places} chain places, ${set} dishes given an official photo`);
}

// ---- 2. Copy photos to our storage ----
const todo = [];
for (const d of (await db.collection("dishes").where("photoSrc", ">", "").select("photoSrc", "photoFrom", "photoFail").get()).docs) {
  const src = d.get("photoSrc");
  if (d.get("photoFrom") === src) continue;
  if (!RETRY && d.get("photoFail") === src) continue;
  todo.push({ ref: d.ref, id: d.id, src });
}
log(`${todo.length} photos to copy`);

const UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";
const cache = new Map(); // same source URL on many dishes (chains): download once
async function shrink(src) {
  if (!cache.has(src)) {
    cache.set(src, (async () => {
      const r = await fetch(src, { headers: { "User-Agent": UA, Accept: "image/jpeg,image/png,image/webp;q=0.9,image/*;q=0.5" }, signal: AbortSignal.timeout(30000) });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      const buf = Buffer.from(await r.arrayBuffer());
      if (buf.length < 1500) throw new Error("too small");
      // Only real image bytes go to libvips: error pages and odd formats have crashed it before.
      const head = buf.subarray(0, 12).toString("latin1");
      const isImage = head.startsWith("\xff\xd8\xff") || head.startsWith("\x89PNG") || head.startsWith("GIF8")
        || (head.startsWith("RIFF") && head.slice(8, 12) === "WEBP") || head.slice(4, 12) === "ftypavif";
      if (!isImage) throw new Error("not an image");
      const img = sharp(buf, { failOn: "none" }).rotate();
      const meta = await img.metadata();
      if ((meta.width ?? 0) < 120 || (meta.height ?? 0) < 120) throw new Error("tiny image");
      // See-through PNGs (chain cut-outs) go on white so they don't turn black as JPEG.
      return img.resize(720, 720, { fit: "inside", withoutEnlargement: true }).flatten({ background: "#ffffff" }).jpeg({ quality: 76, mozjpeg: true }).toBuffer();
    })());
  }
  return cache.get(src);
}

let ok = 0, failed = 0;
const reasons = new Map();
async function work(item) {
  try {
    const jpg = await shrink(item.src);
    const path = `dishes/${item.id}.jpg`;
    const token = crypto.randomUUID();
    await bucket.file(path).save(jpg, {
      resumable: false, contentType: "image/jpeg",
      metadata: { cacheControl: "public, max-age=2592000", metadata: { firebaseStorageDownloadTokens: token } },
    });
    const url = `https://firebasestorage.googleapis.com/v0/b/${BUCKET}/o/${encodeURIComponent(path)}?alt=media&token=${token}`;
    await item.ref.update({ photoUrl: url, photoFrom: item.src, photoFail: admin.firestore.FieldValue.delete() });
    ok++;
  } catch (e) {
    failed++;
    const host = (() => { try { return new URL(item.src).host; } catch { return "?"; } })();
    const k = `${host}: ${String(e.message ?? e).slice(0, 60)}`;
    reasons.set(k, (reasons.get(k) ?? 0) + 1);
    await item.ref.update({ photoFail: item.src }).catch(() => {});
  }
  if ((ok + failed) % 500 === 0) {
    log(`${ok + failed}/${todo.length} (${failed} failed)`);
    for (const [k, n] of [...reasons].sort((a, b) => b[1] - a[1]).slice(0, 8)) log(`  ${n} × ${k}`);
  }
}

const queue = todo.slice(0, LIMIT);
await Promise.all(Array.from({ length: 8 }, async () => { while (queue.length) await work(queue.shift()); }));
log(`copied ${ok} photos, ${failed} failed`);
for (const [k, n] of [...reasons].sort((a, b) => b[1] - a[1]).slice(0, 25)) log(`  ${n} × ${k}`);
