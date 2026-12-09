// exerciseShare: the link-preview page for a public exercise or program (spec FR-117;
// contracts/cloud-functions.md). It replaces danceShare.
//
// Only a public, published, visible item shows its name. A private, draft, hidden or missing item gets
// the same neutral page, so a link reveals nothing and cannot be used to find out whether an id exists.
// The page carries no health data and no author identity beyond what the author published.
const fs = require("fs");
const path = require("path");

const TEMPLATE = fs.readFileSync(path.join(__dirname, "exercise.html"), "utf8");

const DEFAULT_TITLE = "PhysioLens";
const DEFAULT_DESCRIPTION = "Guided home exercises for recovery. This item is not available.";
const DEFAULT_IMAGE = "https://chorevo-dea05.web.app/og-default.png";

const ID = /^[A-Za-z0-9_-]{1,128}$/;

const AREA_LABELS = Object.freeze({
  KNEE: "Knee", HIP: "Hip", ANKLE_FOOT: "Ankle and foot", SHOULDER: "Shoulder",
  ELBOW_WRIST: "Elbow and wrist", BACK: "Back", NECK: "Neck", OTHER: "General",
});

function escapeHtml(value) {
  return String(value)
    .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;").replace(/'/g, "&#39;");
}

/** `/exercise/<id>` or `/program/<id>` (trailing slash allowed) -> { kind, id }, or null. */
function parseShareTarget(urlPath) {
  const match = /^\/(exercise|program)\/([^/?#]+)\/?$/.exec(urlPath || "");
  if (!match) return null;
  try {
    const id = decodeURIComponent(match[2]).trim();
    return ID.test(id) ? { kind: match[1], id } : null;
  } catch (_) {
    return null;
  }
}

const collectionFor = (kind) => (kind === "exercise" ? "exercises" : "programs");

/** True when anyone may see the item: public, published and not hidden. */
function isShareable(item) {
  return !!item && item.visibility === "public" && item.status === "published" && item.hidden === false
    && typeof item.title === "string" && item.title.trim() !== "";
}

const clip = (text, max) => {
  const t = String(text || "").replace(/\s+/g, " ").trim();
  return t.length > max ? `${t.slice(0, max - 1).trimEnd()}…` : t;
};

/** The description line: what and for which area, never a health claim. */
function describe(kind, item) {
  const area = AREA_LABELS[item.bodyArea] || AREA_LABELS.OTHER;
  if (kind === "exercise") {
    const purpose = clip(item.purpose, 160);
    return purpose ? `${area} exercise · ${purpose}` : `${area} exercise with step-by-step guidance.`;
  }
  const weeks = Number.isInteger(item.durationWeeks) && item.durationWeeks > 0 ? `${item.durationWeeks}-week ` : "";
  const who = clip(item.targetAudience, 120);
  return who ? `${area} ${weeks}programme · ${who}` : `${area} ${weeks}programme.`;
}

/** Renders the page. [item] is the Firestore document data, or null when it is missing. */
function renderSharePage(kind, item, url) {
  const available = isShareable(item);
  const title = available ? clip(item.title, 100) : DEFAULT_TITLE;
  const description = available ? describe(kind, item) : DEFAULT_DESCRIPTION;
  const image = DEFAULT_IMAGE;
  const imageTags =
    `    <meta property="og:image" content="${escapeHtml(image)}">\n` +
    `    <meta property="og:image:secure_url" content="${escapeHtml(image)}">\n` +
    `    <meta property="og:image:alt" content="${escapeHtml(title)}">\n` +
    `    <meta property="og:image:width" content="1200">\n    <meta property="og:image:height" content="630">\n` +
    `    <meta name="twitter:image" content="${escapeHtml(image)}">\n`;
  const values = {
    PAGE_TITLE: escapeHtml(available ? `${title} | PhysioLens` : "PhysioLens"),
    TITLE: escapeHtml(title),
    DESCRIPTION: escapeHtml(description),
    // The link is only offered when the item can be opened.
    URL: escapeHtml(available ? url : "https://chorevo-dea05.web.app/"),
    IMAGE_TAGS: imageTags,
    OPEN_BUTTON: available ? '<a id="open" class="btn primary" href="#">Open in PhysioLens</a>\n      <button id="copy" class="btn secondary" type="button">Copy link</button>\n' : "",
  };
  return TEMPLATE.replace(/\{\{(\w+)\}\}/g, (whole, key) => (key in values ? values[key] : whole));
}

/**
 * Express handler (`req.path`), given the database. Responds 200 with the item's page, or 404 with the
 * neutral page for anything that cannot be shown. Reads one document; a read failure is neutral too.
 */
async function handleShare(db, req, res, { log, host }) {
  const target = parseShareTarget(req.path);
  let item = null;
  if (target) {
    try {
      const snap = await db.collection(collectionFor(target.kind)).doc(target.id).get();
      if (snap.exists) item = snap.data();
    } catch (err) {
      log && log.error("Failed to load item for share page", { kind: target.kind });
    }
  }
  const available = isShareable(item);
  res.set("Cache-Control", available ? "public, max-age=120, s-maxage=300" : "public, max-age=60");
  res.set("X-Content-Type-Options", "nosniff");
  res.set("X-Frame-Options", "DENY");
  res.set("Referrer-Policy", "strict-origin-when-cross-origin");
  res.status(available ? 200 : 404).send(renderSharePage(target && target.kind, item, `https://${host}${req.path}`));
}

module.exports = { parseShareTarget, isShareable, describe, renderSharePage, handleShare, escapeHtml, AREA_LABELS };
