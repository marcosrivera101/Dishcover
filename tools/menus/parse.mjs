// Pulls menu items out of the plain text of a restaurant's menu page, without an AI model.
// Handles the common layouts: "Name ..... $12", "Name $12" with a description below, and
// "Name / description / $12" stacked on separate lines.

const PRICE_ONLY = /^\$?\s?(\d{1,3}(?:[.,]\d{2})?)(?:\s*[\/|]\s*\$?\d{1,3}(?:[.,]\d{2})?)*\s*\+?$/;
const INLINE = /^(.{2,80}?)\s*(?:\.{2,}|…+|\s-\s|\s–\s|\s\|\s|\s{2,}|\s)\s*\$\s?(\d{1,3}(?:[.,]\d{2})?)(?:\s*[\/|]\s*\$?\d{1,3}(?:[.,]\d{2})?)*\s*\+?$/;
const INLINE_NO_DOLLAR = /^(.{2,60}?)\s*(?:\.{2,}|…+|\s-\s|\s–\s|\s\|\s|\s{2,})\s*(\d{1,3}[.,]\d{2})\s*$/;
const JUNK = /copyright|©|all rights|reserved|\bhours\b|\bcall\b|phone|address|order (now|online|here)|delivery|gift ?card|catering|follow us|subscribe|cookie|privacy|terms|sign ?in|log ?in|cart|checkout|newsletter|reservations?|\bjobs\b|careers|directions|^menu$|^menus$|^home$|^about|^contact|gratuity|\btax\b|surcharge|consuming raw|undercooked|please (inform|notify|let)|allergies|prices (are )?subject|^add\b|^extra\b|^substitute|^sub\b|^choice of|^choose|^served with|^comes with|^includes?\b|^with\b|^w\/|^\+|^side of|^upgrade|monday|tuesday|wednesday|thursday|friday|saturday|sunday|\b(am|pm)\b|http|www\.|\.com|@/i;

const clean = (s) => s.replace(/\s+/g, " ").replace(/^[•·*\-–—\s]+/, "").replace(/[\s:–—-]+$/, "").trim();

function looksLikeName(s) {
  if (s.length < 3 || s.length > 64) return false;
  if (JUNK.test(s)) return false;
  if (!/[a-zA-Z]{2}/.test(s)) return false;
  if (s.split(" ").length > 10) return false;
  if (/[.!?]$/.test(s) && s.split(" ").length > 5) return false; // a sentence, not a dish name
  return true;
}

function looksLikeHeading(s) {
  return s.length <= 32 && s === s.toUpperCase() && /[A-Z]{3}/.test(s) && !/\d/.test(s);
}

const titleCase = (s) =>
  s === s.toUpperCase() ? s.toLowerCase().replace(/\b([a-z])/g, (m) => m.toUpperCase()).replace(/\b(And|Or|Of|With|The|In|On|A)\b/g, (m) => m.toLowerCase()).replace(/^./, (m) => m.toUpperCase()) : s;

const fmtPrice = (p) => {
  const n = Number(p.replace(",", "."));
  if (!isFinite(n) || n <= 0 || n > 300) return null;
  return "$" + (Number.isInteger(n) ? n : n.toFixed(2));
};

export function parseMenuText(text) {
  const lines = text.split(/\r?\n/).map(clean).filter((l) => l.length > 0);
  const items = [];
  let buffer = [];
  let section = "";
  let last = null; // the item a following description line belongs to

  const push = (name, price, description, sec) => {
    name = titleCase(clean(name));
    if (!looksLikeName(name)) return null;
    const it = { name, price: price ?? "", description: clean(description ?? "").slice(0, 240), section: sec };
    items.push(it);
    return it;
  };

  for (const line of lines) {
    let m;
    if (PRICE_ONLY.test(line)) {
      const price = fmtPrice(line.match(PRICE_ONLY)[1]);
      if (price && buffer.length > 0 && buffer.length <= 4) {
        const [name, ...rest] = buffer;
        if (last && !last.price && last.name === name) last.price = price;
        else last = push(name, price, rest.join(" "), section);
      }
      buffer = [];
      continue;
    }
    if ((m = line.match(INLINE)) || (m = line.match(INLINE_NO_DOLLAR))) {
      const price = fmtPrice(m[2]);
      if (price) {
        last = push(m[1], price, "", section);
        buffer = [];
        continue;
      }
    }
    if (looksLikeHeading(line)) {
      section = titleCase(line);
      buffer = [];
      last = null;
      continue;
    }
    // A longer line straight after an inline-priced item is that item's description.
    if (last && last.price && buffer.length === 0 && line.length > 25 && !last.description && /[a-z]/.test(line)) {
      last.description = line.slice(0, 240);
      continue;
    }
    buffer.push(line);
    if (buffer.length > 6) buffer.shift();
  }

  // Keep one of each dish, and give up on pages that clearly aren't menus.
  const seen = new Set();
  const out = items.filter((it) => {
    const k = it.name.toLowerCase();
    if (seen.has(k)) return false;
    seen.add(k);
    return true;
  });
  return out.length >= 5 ? out.slice(0, 200) : [];
}

/** Final check on one item, whether it came from the text parser or Gemini. Returns null for junk. */
/** Descriptions that are only a site's link labels ("Order Online View"). */
export const LINK_ONLY = /^(\s*(order online|order now|order|view menu|view|learn more|menu|visit website|website|more info)\s*)+$/i;

export function cleanItem(it) {
  let name = (it.name ?? "").replace(/\s+/g, " ").trim();
  if (!name) return null;
  if (/[$|]/.test(name)) return null; // price or column debris
  if (/^[a-z]/.test(name) && !/^(e|i)[A-Z]/.test(name)) return null; // a sentence fragment
  if ((name.match(/,/g) ?? []).length >= 3) return null; // ingredient list, not a dish name
  if (/\b(total|minimum|tax|gratuity|served with|choice of|please|ask your|available|consuming|upgrade)\b/i.test(name)) return null;
  if (/^(cup|bowl|small|medium|large|regular|classic|premium|garden|half|full|single|double|add)\b[^a-z]*$/i.test(name)) return null; // a size or option, not a dish
  if (/\b(vodka|tequila|whiskey|bourbon|gin|rum|scotch|brandy|liqueur|vermouth|bitters|kahlua|cr[eè]me de)\b/i.test(name) && name.includes(",")) return null;
  if (name.length > 70) return null;
  if (/^(view|see|order|download|visit|back to|other)\b.*\b(menus?|online|website|pdf)\b/i.test(name)) return null; // a link, not a dish
  const price = (it.price ?? "").trim();
  const description = LINK_ONLY.test(it.description ?? "") ? "" : it.description;
  return { ...it, name, description, price: /^\$\d/.test(price) ? price : "" };
}

// Ordering platforms (Menufy, Toast, ...) sometimes serve their own sales page instead of the menu.
// That copy reads as sentences about guests, orders and marketing, never as dishes.
const AD_WORDS = /\b(our guests|your guests|guests (order|search|are looking)|marketing|your (brand|site|website|menu|business|restaurant|checkout)|online (presence|sales|ordering)|delivery apps?|checkout|sign up|subscribe|newsletter|privacy policy|cookie (policy|settings)|accept (all )?cookies|terms of (use|service)|careers|franchis\w*|commissions?|ordering platform|testimonials?|free trial|book a demo|repeat business|orders a month|direct orders|flat[- ]rate|% of sales|online sales|restaurant owners?|grow your|we help|powered by|chargebacks|refunds|log in|sign up or log in|no registration required|franchise opportunities|join our team|what our guests are saying)\b/i;
export function isAdCopy(it) {
  const name = (it.name ?? "").trim();
  const text = `${name} ${it.description ?? ""} ${it.section ?? ""}`;
  return AD_WORDS.test(text);
}
/** Drops ad copy: single items that read like it, and whole sections that are mostly it. */
export function dropAdCopy(items) {
  const bySection = new Map();
  for (const it of items) { const k = it.section ?? ""; const s = bySection.get(k) ?? { n: 0, ad: 0 }; s.n++; if (isAdCopy(it)) s.ad++; bySection.set(k, s); }
  const kept = items.filter((it) => { const s = bySection.get(it.section ?? ""); return !isAdCopy(it) && !(it.section && s.n >= 3 && s.ad * 2 >= s.n); });
  // Mostly ads overall: the page wasn't a menu at all.
  return kept.length < 3 || (items.length - kept.length) * 2 >= items.length ? [] : kept;
}
