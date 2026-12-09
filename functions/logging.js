// Logging guard (spec FR-062, constitution II): Cloud Function logs carry ids,
// counts, codes and short enum-like strings only. Health data (pain, notes,
// conditions, exercise-session details), free text and error messages are
// dropped before anything reaches Cloud Logging.
//
// Use `logger` from this file instead of firebase-functions/logger. The message
// argument must be a fixed phrase; put variable data in the metadata object.

const FORBIDDEN_FRAGMENTS = [
  "pain", "note", "condition", "diagnos", "injur", "surg", "symptom", "medic",
  "reps", "formscore", "romdegrees", "exerciseid", "sessionid", "enrollment",
  "programid", "bodyarea", "email", "phone", "address",
  "licen", "password", "token", "secret", "authorization",
];

// Keys that may hold free text: only counts and flags are kept under them, so a
// count such as `comments: 3` is logged but comment text never is.
const TEXT_FRAGMENTS = ["comment", "message", "text", "body", "title", "name"];

// Ids, codes, paths of ids and enum values: no spaces, no free text, no addresses.
const SAFE_STRING = /^[A-Za-z0-9_.:/-]{1,128}$/;
const MAX_MESSAGE = 200;

// Health words that must not appear in a log message either (T160). Matched case-insensitively
// as substrings, so "notes", "PAIN" and "pain_level" are caught. Multi-word terms are also
// matched with spaces, underscores and hyphens removed ("form score", "body_area").
const HEALTH_MESSAGE_FRAGMENTS = ["pain", "note", "condition", "diagnos", "injur", "surg", "symptom", "medic", "reps"];
const HEALTH_MESSAGE_COMPOUNDS = ["formscore", "romdegrees", "bodyarea"];
const WITHHELD_MESSAGE = "Log message withheld (health term)";

function mentionsHealth(text) {
  const lower = text.toLowerCase();
  if (HEALTH_MESSAGE_FRAGMENTS.some((f) => lower.includes(f))) return true;
  const compact = lower.replace(/[\s_-]/g, "");
  return HEALTH_MESSAGE_COMPOUNDS.some((f) => compact.includes(f));
}

function normalizeKey(key) {
  return String(key).toLowerCase().replace(/[_-]/g, "");
}

function isForbiddenKey(key) {
  const lower = normalizeKey(key);
  return FORBIDDEN_FRAGMENTS.some((f) => lower.includes(f));
}

function isTextKey(key) {
  const lower = normalizeKey(key);
  return TEXT_FRAGMENTS.some((f) => lower.includes(f));
}

/** Returns a copy of meta with only safe keys and plain safe values. */
function sanitizeMeta(meta) {
  const out = {};
  if (!meta || typeof meta !== "object" || Array.isArray(meta)) return out;
  for (const [key, value] of Object.entries(meta)) {
    if (isForbiddenKey(key)) continue;
    if (typeof value === "number" && Number.isFinite(value)) out[key] = value;
    else if (typeof value === "boolean") out[key] = value;
    else if (typeof value === "string" && !isTextKey(key) && SAFE_STRING.test(value)) out[key] = value;
  }
  return out;
}

/** The loggable facts of an error: its type name and code, never its message or stack text. */
function describeError(err) {
  const out = {};
  if (err && typeof err.name === "string" && SAFE_STRING.test(err.name)) out.errorName = err.name;
  if (err && (typeof err.code === "string" || typeof err.code === "number") && SAFE_STRING.test(String(err.code))) {
    out.errorCode = err.code;
  }
  return out;
}

function cleanMessage(message) {
  if (message instanceof Error) return "Error";
  // eslint-disable-next-line no-control-regex
  const text = String(message).replace(/[\u0000-\u001f\u007f]/g, " ").slice(0, MAX_MESSAGE);
  return mentionsHealth(text) ? WITHHELD_MESSAGE : text;
}

/** Wraps a firebase-functions style logger so every call passes through the guard. */
function createLogger(base) {
  const wrap = (level) => (message, meta) => {
    const extra = message instanceof Error ? { ...describeError(message), ...sanitizeMeta(meta) } : sanitizeMeta(meta);
    return base[level](cleanMessage(message), extra);
  };
  return { debug: wrap("debug"), info: wrap("info"), warn: wrap("warn"), error: wrap("error") };
}

let cached;
module.exports = {
  FORBIDDEN_FRAGMENTS,
  isForbiddenKey,
  isTextKey,
  sanitizeMeta,
  describeError,
  createLogger,
  /** The guarded logger for production code. */
  get logger() {
    if (!cached) cached = createLogger(require("firebase-functions/logger"));
    return cached;
  },
};
