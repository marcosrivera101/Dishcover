// "New at the chains": finds new and limited-time menu items at the biggest US chains from the
// last couple of weeks of food news, and keeps Firestore drops/{id} current for the Today screen.
//
//   node drops.mjs            fetch, extract, write to Firestore, alert phones about big new ones
//   DRY=1 node drops.mjs      print what it found, write nothing
//
// Sources: Google News search (RSS) per chain. Gemini (GEMINI_API_KEY) turns headlines into clean
// items ("Holiday Pie, back for a limited time"); without it, strong headlines are used as they are.
// Only facts from headlines are kept, with a link to the article. No chain photos are copied.

import admin from "firebase-admin";
import crypto from "node:crypto";

const DRY = !!process.env.DRY;
const KEY = process.env.GEMINI_API_KEY;
const MODEL = process.env.GEMINI_MODEL || "gemini-3.5-flash-lite";
const FALLBACK = process.env.GEMINI_FALLBACK || "gemini-3.5-flash";
const DAYS = Number(process.env.DAYS || 14);
const MAX_ALERTS = Number(process.env.MAX_ALERTS || 2);

// Biggest US chains first (rank decides order among same-day news and which ones send alerts).
// [name shown, search names, food kind for the picture]
const CHAINS = [
  ["McDonald's", ["McDonald's", "McDonalds"], "burger"],
  ["Starbucks", ["Starbucks"], "coffee"],
  ["Chick-fil-A", ["Chick-fil-A"], "chicken"],
  ["Taco Bell", ["Taco Bell"], "tacos"],
  ["Wendy's", ["Wendy's"], "burger"],
  ["Dunkin'", ["Dunkin'", "Dunkin"], "donuts"],
  ["Burger King", ["Burger King"], "burger"],
  ["Subway", ["Subway"], "sandwich"],
  ["Chipotle", ["Chipotle"], "burrito"],
  ["Domino's", ["Domino's"], "pizza"],
  ["Sonic", ["Sonic Drive-In", "Sonic"], "burger"],
  ["Popeyes", ["Popeyes"], "chicken"],
  ["Panera", ["Panera"], "sandwich"],
  ["Pizza Hut", ["Pizza Hut"], "pizza"],
  ["Dairy Queen", ["Dairy Queen"], "ice cream"],
  ["Raising Cane's", ["Raising Cane's"], "chicken"],
  ["Arby's", ["Arby's"], "sandwich"],
  ["KFC", ["KFC"], "chicken"],
  ["Jack in the Box", ["Jack in the Box"], "burger"],
  ["Panda Express", ["Panda Express"], "chinese"],
  ["Whataburger", ["Whataburger"], "burger"],
  ["Wingstop", ["Wingstop"], "wings"],
  ["Little Caesars", ["Little Caesars"], "pizza"],
  ["Papa Johns", ["Papa Johns", "Papa John's"], "pizza"],
  ["Jersey Mike's", ["Jersey Mike's"], "sandwich"],
  ["Five Guys", ["Five Guys"], "burger"],
  ["Culver's", ["Culver's"], "burger"],
  ["Krispy Kreme", ["Krispy Kreme"], "donuts"],
  ["Dutch Bros", ["Dutch Bros"], "coffee"],
  ["Shake Shack", ["Shake Shack"], "burger"],
  ["Del Taco", ["Del Taco"], "tacos"],
  ["Carl's Jr.", ["Carl's Jr"], "burger"],
  ["White Castle", ["White Castle"], "burger"],
  ["Crumbl", ["Crumbl"], "dessert"],
  ["Bojangles", ["Bojangles"], "chicken"],
  ["Zaxby's", ["Zaxby's"], "chicken"],
  ["Jimmy John's", ["Jimmy John's"], "sandwich"],
  ["Firehouse Subs", ["Firehouse Subs"], "sandwich"],
  ["Tim Hortons", ["Tim Hortons"], "coffee"],
  ["Baskin-Robbins", ["Baskin-Robbins", "Baskin Robbins"], "ice cream"],
  ["Applebee's", ["Applebee's"], "american"],
  ["Chili's", ["Chili's"], "american"],
  ["Olive Garden", ["Olive Garden"], "italian"],
  ["IHOP", ["IHOP"], "breakfast"],
  ["Denny's", ["Denny's"], "breakfast"],
];

const CATEGORIES = ["burger", "pizza", "tacos", "burrito", "sandwich", "wings", "chicken", "bbq", "steak", "seafood",
  "sushi", "ramen", "noodles", "dumplings", "rice bowl", "salad", "soup", "pasta", "hot dogs", "breakfast", "bagels",
  "fries and sides", "dessert", "bakery", "donuts", "ice cream", "coffee", "bubble tea", "smoothies and juice", "chinese", "american", "italian"];

// Menu news, not business news.
const MENU_WORDS = /\b(new|limited|returns?|returning|back|launch(es|ed|ing)?|debuts?|introduc(es|ing)|unveils?|rolls? out|drops?|adds?|menu|lineup|line-up|flavou?rs?|seasonal|holiday|box|meal|combo|collab|collaboration|nationwide|tests?|testing)\b/i;
const FOOD_WORDS = /\b(burger|whopper|big mac|nugget|sandwich|chicken|taco|burrito|chalupa|crunchwrap|quesadilla|nacho|fries|pie|shake|mcflurry|blizzard|frosty|latte|coffee|drink|beverage|refresher|frappuccino|donut|doughnut|pizza|wings?|sauce|dip|meal|box|menu|flavou?r|dessert|cookie|cake|sub|wrap|bowl|biscuit|breakfast|lemonade|tea|cold brew|espresso|ice cream|sundae|pretzel|melt|slider|bacon|cheese|spicy)\b/i;
const NOT_MENU = /\b(stock|shares|earnings|revenue|profit|lawsuit|sued|sues|court|ceo|executive|layoffs?|franchisee|closing|closes|closures?|bankrupt|union|strike|shooting|police|arrest|robbery|crash|fire\b|recall|investor|analyst|dividend|quarter|q[1-4]\b|lawsuit|settlement|boycott|price hike|wage)\b/i;

const log = (...a) => console.log(...a);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function decode(s) {
  return s.replace(/<!\[CDATA\[(.*?)\]\]>/gs, "$1")
    .replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'").replace(/&#(\d+);/g, (_, n) => String.fromCharCode(Number(n))).trim();
}

async function news(chain, names) {
  const who = names.map((n) => `"${n}"`).join(" OR ");
  const q = `(${who}) (new OR "limited time" OR returns OR launches OR debuts OR menu) when:${DAYS}d`;
  const url = `https://news.google.com/rss/search?q=${encodeURIComponent(q)}&hl=en-US&gl=US&ceid=US:en`;
  for (let attempt = 0; attempt < 3; attempt++) {
    try {
      const r = await fetch(url, { headers: { "User-Agent": "Mozilla/5.0 (compatible; DishcoverBot/1.0; +https://godishcover.web.app)" } });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      const xml = await r.text();
      const items = [...xml.matchAll(/<item>([\s\S]*?)<\/item>/g)].map((m) => {
        const get = (tag) => decode((m[1].match(new RegExp(`<${tag}[^>]*>([\\s\\S]*?)</${tag}>`)) || [])[1] || "");
        const source = get("source");
        let title = get("title");
        if (source && title.endsWith(` - ${source}`)) title = title.slice(0, -(source.length + 3));
        return { chain, title, url: get("link"), source, publishedAt: Date.parse(get("pubDate")) || Date.now() };
      });
      const lower = names.map((n) => n.toLowerCase().replace(/[’']/g, ""));
      return items.filter((i) => {
        const t = i.title.toLowerCase().replace(/[’']/g, "");
        return lower.some((n) => t.includes(n)) && MENU_WORDS.test(i.title) && FOOD_WORDS.test(i.title) && !NOT_MENU.test(i.title);
      });
    } catch (e) {
      log(`  ${chain}: ${e.message}`);
      await sleep(3000 * (attempt + 1));
    }
  }
  return [];
}

async function gemini(headlines) {
  if (!KEY || !headlines.length) return null;
  const lines = headlines.map((h, i) => `${i}. [${h.chain}] ${h.title} (${h.source}, ${new Date(h.publishedAt).toISOString().slice(0, 10)})`).join("\n");
  const prompt = `These are recent US news headlines about fast-food and restaurant chains. Today is ${new Date().toISOString().slice(0, 10)}.
Pick out only real menu news: a new item, a new lineup or box, a limited-time item, a returning favorite, or a new food deal, at that chain in the US.
Skip business news, rumors about other countries only, recipes, reviews of old items, and anything not about food or drink on the menu.
Group headlines that are about the same item or lineup into one entry.
For each entry give:
- chain: exactly as in the brackets
- title: the item or lineup name, short, in title case, without the chain name (for example "Holiday Pie" or "Cantina Chicken Menu")
- summary: one or two plain sentences on what it is and when, using only facts from the headlines
- kind: "new", "limited", "returning" or "deal"
- category: one of ${CATEGORIES.join(", ")}
- starts: YYYY-MM-DD if a start date is stated, else ""
- ends: YYYY-MM-DD if an end date is stated, else ""
- headlines: the numbers of the headlines it came from
Headlines:
${lines}`;
  const body = {
    contents: [{ parts: [{ text: prompt }] }],
    generationConfig: {
      temperature: 0.1,
      responseMimeType: "application/json",
      responseSchema: {
        type: "ARRAY",
        items: {
          type: "OBJECT",
          properties: {
            chain: { type: "STRING" }, title: { type: "STRING" }, summary: { type: "STRING" },
            kind: { type: "STRING" }, category: { type: "STRING" }, starts: { type: "STRING" }, ends: { type: "STRING" },
            headlines: { type: "ARRAY", items: { type: "INTEGER" } },
          },
          required: ["chain", "title", "kind", "headlines"],
        },
      },
    },
  };
  // Busy or rate-limited answers are retried with a pause, then once more on a second model.
  for (const model of [MODEL, FALLBACK]) {
    for (let attempt = 0; attempt < 5; attempt++) {
      try {
        const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${KEY}`, {
          method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body),
        });
        const j = await r.json();
        if (r.status === 429 || r.status >= 500) {
          log(`gemini ${model}: ${r.status} ${j.error?.message ?? ""}`.trim());
          await sleep(15000 * (attempt + 1));
          continue;
        }
        if (j.error || !j.candidates?.[0]?.content) { log(`gemini ${model}: ${j.error?.message ?? j.candidates?.[0]?.finishReason ?? "no answer"}`); break; }
        return JSON.parse(j.candidates[0].content.parts[0].text);
      } catch (e) {
        log(`gemini ${model} failed: ${e.message}`);
        await sleep(5000);
      }
    }
  }
  return null;
}

const kindOf = (t) => /\b(limited|holiday|seasonal|while supplies)\b/i.test(t) ? "limited"
  : /\b(returns?|returning|is back|are back|comes back|brings back)\b/i.test(t) ? "returning"
  : /\b(deal|\$\d|free|bogo|discount|value)\b/i.test(t) ? "deal" : "new";

const slug = (s) => s.toLowerCase().normalize("NFKD").replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "");
const day = (s) => { const t = Date.parse(s); return Number.isFinite(t) ? t : 0; };

async function main() {
  const heads = [];
  for (const [chain, names] of CHAINS) {
    const found = await news(chain, names);
    log(`${chain}: ${found.length} menu headlines`);
    heads.push(...found.slice(0, 12));
    await sleep(800);
  }
  // Same headline syndicated by many sites: keep one.
  const seen = new Set();
  const unique = heads.filter((h) => { const k = h.chain + "|" + slug(h.title).slice(0, 60); if (seen.has(k)) return false; seen.add(k); return true; });
  log(`${unique.length} headlines in all`);

  let items = [];
  const rank = new Map(CHAINS.map(([c], i) => [c, i]));
  const kindFor = new Map(CHAINS.map(([c, , k]) => [c, k]));
  // Gemini in slices, so one answer never gets too long.
  let viaGemini = !!KEY;
  for (let i = 0; i < unique.length && viaGemini; i += 80) {
    const slice = unique.slice(i, i + 80);
    const out = await gemini(slice);
    if (!out) { viaGemini = false; break; }
    for (const e of out) {
      const src = (e.headlines || []).map((n) => slice[n]).filter(Boolean);
      if (!src.length || !rank.has(e.chain) || !e.title) continue;
      items.push({
        chain: e.chain, title: e.title.trim().slice(0, 80), summary: (e.summary || "").trim().slice(0, 300),
        kind: ["new", "limited", "returning", "deal"].includes(e.kind) ? e.kind : "new",
        category: CATEGORIES.includes(e.category) ? e.category : kindFor.get(e.chain),
        startsAt: day(e.starts), endsAt: day(e.ends),
        publishedAt: Math.max(...src.map((h) => h.publishedAt)),
        url: src[0].url, source: src[0].source, sources: src.length,
      });
    }
    await sleep(4000);
  }
  if (!viaGemini) {
    log("Using headlines as they are (no Gemini answer).");
    items = unique.map((h) => ({
      chain: h.chain, title: h.title.slice(0, 120), summary: "", kind: kindOf(h.title), category: kindFor.get(h.chain),
      startsAt: 0, endsAt: 0, publishedAt: h.publishedAt, url: h.url, source: h.source, sources: 1,
    }));
  }
  log(`${items.length} drops (${viaGemini ? "Gemini" : "headlines"})`);
  for (const d of items) log(`  [${d.kind}] ${d.chain}: ${d.title}${d.summary ? " — " + d.summary : ""}`);
  if (DRY) return;

  admin.initializeApp();
  const db = admin.firestore();
  const now = Date.now();
  // Raw headlines are only a stand-in for a first run. Once clean entries exist, a run where
  // Gemini didn't answer changes nothing and the next run tries again.
  if (!viaGemini) {
    const clean = await db.collection("drops").where("quality", "==", "ai").limit(1).get();
    if (!clean.empty) { log("Keeping the current entries until Gemini answers."); return; }
  }
  const fresh = [];
  for (const d of items) {
    const id = slug(`${d.chain}-${d.title}`).slice(0, 120) || crypto.randomUUID();
    const ref = db.collection("drops").doc(id);
    const old = await ref.get();
    const doc = {
      ...d, rank: rank.get(d.chain), lastSeen: now, hidden: false,
      quality: viaGemini ? "ai" : "headline",
      firstSeen: old.exists ? old.get("firstSeen") ?? now : now,
      publishedAt: old.exists ? Math.min(old.get("publishedAt") || d.publishedAt, d.publishedAt) : d.publishedAt,
    };
    // A clean Gemini entry replaces a raw headline entry for the same thing, never the other way round.
    if (old.exists && old.get("quality") === "ai" && !viaGemini) continue;
    await ref.set(doc, { merge: true });
    if (!old.exists) fresh.push(doc);
  }
  // Old raw-headline entries are hidden once Gemini has written clean ones, and anything stale goes away.
  const all = await db.collection("drops").get();
  const batch = db.batch();
  let hidden = 0;
  for (const doc of all.docs) {
    const d = doc.data();
    const ended = d.endsAt && d.endsAt < now - 86400000;
    const stale = now - (d.lastSeen || 0) > 21 * 86400000 || now - (d.publishedAt || 0) > 45 * 86400000;
    const superseded = viaGemini && d.quality === "headline";
    if (!d.hidden && (ended || stale || superseded)) { batch.update(doc.ref, { hidden: true }); hidden++; }
  }
  if (hidden) await batch.commit();
  log(`${fresh.length} new, ${hidden} hidden`);

  // A push for the biggest news only: clean entries at the top chains, a couple per run at most.
  if (viaGemini) {
    const big = fresh.filter((d) => d.rank < 15 && now - d.publishedAt < 2 * 86400000).sort((a, b) => a.rank - b.rank).slice(0, MAX_ALERTS);
    for (const d of big) {
      const verb = d.kind === "returning" ? "brought back" : d.kind === "limited" ? "has a limited-time" : "just dropped";
      await admin.messaging().send({
        topic: "chain_drops",
        notification: { title: `${d.chain} ${verb} ${d.title}`, body: d.summary || "New on the menu. Tap to see what's new at the chains." },
        android: { notification: { channelId: "whats_new" } },
        data: { open: "today" },
      }).catch((e) => log(`alert failed: ${e.message}`));
      log(`alerted: ${d.chain} ${d.title}`);
    }
  }
}

main().catch((e) => { console.error(e); process.exit(1); });
