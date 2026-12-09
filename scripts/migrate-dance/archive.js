// Archive format for the dance migration (T129; research R15 step 2: archive first, then delete).
//
// An archive is a new folder outside the repository:
//   manifest.json     format version, project, source script, bucket, time, counts, sha256 of
//                     firestore.jsonl, one entry per file
//   firestore.jsonl   one line per document: {"path": "...", "data": {...}} with Firestore types tagged
//   storage/<n>.bin   file contents; names are numbers so no object name can escape the folder
//
// The archive holds user content (dance metadata, comments, practice scores). Keep it private and
// delete it once the owner decides rollback is no longer needed (README.md).
const fs = require("node:fs");
const path = require("node:path");
const crypto = require("node:crypto");
const { firestoreTypes } = require("./safety");

const FORMAT = "physiolens-dance-archive";
const VERSION = 1;

const sha256 = (buf) => crypto.createHash("sha256").update(buf).digest("hex");

/** Firestore value -> JSON-safe value. Types JSON cannot hold are tagged with `__fs`. */
function encode(value) {
  const { Timestamp, GeoPoint, DocumentReference } = firestoreTypes();
  if (value === null || value === undefined) return null;
  if (typeof value === "number") {
    return Number.isFinite(value) ? value : { __fs: "number", value: String(value) };
  }
  if (typeof value !== "object") return value;
  if (value instanceof Timestamp) return { __fs: "timestamp", seconds: value.seconds, nanoseconds: value.nanoseconds };
  if (value instanceof GeoPoint) return { __fs: "geopoint", latitude: value.latitude, longitude: value.longitude };
  if (value instanceof DocumentReference) return { __fs: "ref", path: value.path };
  if (Buffer.isBuffer(value) || value instanceof Uint8Array) return { __fs: "bytes", base64: Buffer.from(value).toString("base64") };
  if (Array.isArray(value)) return value.map(encode);
  const out = {};
  for (const [k, v] of Object.entries(value)) out[k] = encode(v);
  // A real map that happens to have an `__fs` key is wrapped so decode cannot mistake it.
  return Object.prototype.hasOwnProperty.call(value, "__fs") ? { __fs: "map", value: out } : out;
}

/** The inverse of encode, for a given Firestore instance (references need one). */
function decode(value, db) {
  const { Timestamp, GeoPoint } = firestoreTypes();
  if (value === null || typeof value !== "object") return value;
  if (Array.isArray(value)) return value.map((v) => decode(v, db));
  switch (value.__fs) {
    case "number": return Number(value.value);
    case "timestamp": return new Timestamp(value.seconds, value.nanoseconds);
    case "geopoint": return new GeoPoint(value.latitude, value.longitude);
    case "ref": return db.doc(value.path);
    case "bytes": return Buffer.from(value.base64, "base64");
    case "map": return Object.fromEntries(Object.entries(value.value).map(([k, v]) => [k, decode(v, db)]));
    case undefined: return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, decode(v, db)]));
    default: throw new Error(`Unknown archived type: ${value.__fs}`);
  }
}

/** Refuses a folder inside the repository (it could be committed) or one that already has files. */
function prepareArchiveDir(dir, repoRoot) {
  if (!dir) throw new Error("--archive-dir <new folder> is required for a real run");
  const abs = path.resolve(dir);
  const rel = path.relative(path.resolve(repoRoot), abs);
  if (rel === "" || (!rel.startsWith("..") && !path.isAbsolute(rel))) {
    throw new Error("The archive folder must be outside the repository (it holds user data and must never be committed).");
  }
  if (fs.existsSync(abs)) {
    if (!fs.statSync(abs).isDirectory()) throw new Error("The archive path exists and is not a folder.");
    if (fs.readdirSync(abs).length > 0) throw new Error("The archive folder is not empty; use a new folder for every run.");
  }
  fs.mkdirSync(path.join(abs, "storage"), { recursive: true });
  return abs;
}

/**
 * Writes the archive: documents ({ path, data } with SDK values) and Storage files (bucket File objects).
 * Downloads each file and records its size, MD5 and SHA-256. [source] names the script that wrote it
 * (restore.js restores only archives from migrate.js) and [bucket] the bucket the files came from.
 * Returns the manifest.
 */
async function writeArchive(dir, { projectId, docs, files, now = new Date(), source = null, bucket = null }) {
  const lines = docs.map((d) => JSON.stringify({ path: d.path, data: encode(d.data) }));
  const jsonl = Buffer.from(lines.length ? `${lines.join("\n")}\n` : "", "utf8");
  fs.writeFileSync(path.join(dir, "firestore.jsonl"), jsonl);

  const storage = [];
  for (const [i, file] of files.entries()) {
    const [meta] = await file.getMetadata();
    const [buf] = await file.download();
    const local = `storage/${i}.bin`;
    fs.writeFileSync(path.join(dir, local), buf);
    storage.push({
      name: file.name,
      file: local,
      size: buf.length,
      expectedSize: Number(meta.size),
      md5Hash: meta.md5Hash || null,
      sha256: sha256(buf),
      contentType: meta.contentType || null,
      metadata: meta.metadata || null,
    });
  }

  const manifest = {
    format: FORMAT,
    version: VERSION,
    projectId,
    source,
    bucket,
    createdAt: now.toISOString(),
    firestore: { file: "firestore.jsonl", documents: docs.length, sha256: sha256(jsonl) },
    storage,
  };
  fs.writeFileSync(path.join(dir, "manifest.json"), `${JSON.stringify(manifest, null, 2)}\n`);
  return manifest;
}

/** Reads an archive back and checks it is complete and unchanged. Returns { manifest, docs }. */
function readArchive(dir) {
  const manifest = JSON.parse(fs.readFileSync(path.join(dir, "manifest.json"), "utf8"));
  if (manifest.format !== FORMAT || manifest.version !== VERSION) throw new Error("Not a dance archive this script understands.");
  const jsonl = fs.readFileSync(path.join(dir, manifest.firestore.file));
  if (sha256(jsonl) !== manifest.firestore.sha256) throw new Error("firestore.jsonl does not match its checksum.");
  const docs = jsonl.toString("utf8").split("\n").filter(Boolean).map((l) => JSON.parse(l));
  if (docs.length !== manifest.firestore.documents) throw new Error("The archive holds a different number of documents than its manifest says.");
  for (const f of manifest.storage) {
    const buf = fs.readFileSync(path.join(dir, f.file));
    if (buf.length !== f.size || buf.length !== f.expectedSize || sha256(buf) !== f.sha256) {
      throw new Error(`Archived file ${f.file} is incomplete or changed.`);
    }
    if (f.md5Hash && crypto.createHash("md5").update(buf).digest("base64") !== f.md5Hash) {
      throw new Error(`Archived file ${f.file} does not match the MD5 the bucket reported.`);
    }
  }
  return { manifest, docs };
}

/** Puts an archive back (rollback). Existing documents and files at the same paths are overwritten. */
async function restoreArchive({ db, bucket }, dir) {
  const { manifest, docs } = readArchive(dir);
  const writer = db.bulkWriter();
  for (const d of docs) writer.set(db.doc(d.path), decode(d.data, db));
  await writer.close();
  for (const f of manifest.storage) {
    const buf = fs.readFileSync(path.join(dir, f.file));
    const options = { resumable: false };
    if (f.contentType) options.contentType = f.contentType;
    if (f.metadata) options.metadata = { metadata: f.metadata };
    await bucket.file(f.name).save(buf, options);
  }
  return { documents: docs.length, files: manifest.storage.length };
}

/**
 * Puts an already read and checked archive back without overwriting anything (T158): each document is
 * created (fails if it exists); each file is skipped if an object with that name exists just before the
 * save, and saved with a generation-0 precondition, which Cloud Storage enforces (the Storage emulator
 * ignores it, so the existence check is what the emulator tests exercise). Returns
 * { documents, files, failedDocuments, failedFiles } (counts only).
 */
async function restoreArchiveNoOverwrite({ db, bucket }, dir, { manifest, docs }) {
  let failedDocuments = 0;
  const writer = db.bulkWriter();
  writer.onWriteError(() => false); // a create that fails (already exists) is not retried
  const pending = docs.map((d) => writer.create(db.doc(d.path), decode(d.data, db)).catch(() => { failedDocuments += 1; }));
  await writer.close();
  await Promise.all(pending);
  let failedFiles = 0;
  for (const f of manifest.storage) {
    const buf = fs.readFileSync(path.join(dir, f.file));
    const options = { resumable: false, preconditionOpts: { ifGenerationMatch: 0 } };
    if (f.contentType) options.contentType = f.contentType;
    if (f.metadata) options.metadata = { metadata: f.metadata };
    try {
      const target = bucket.file(f.name);
      if ((await target.exists())[0]) { failedFiles += 1; continue; }
      await target.save(buf, options);
    } catch {
      failedFiles += 1;
    }
  }
  return { documents: docs.length - failedDocuments, files: manifest.storage.length - failedFiles, failedDocuments, failedFiles };
}

module.exports = {
  encode, decode, prepareArchiveDir, writeArchive, readArchive, restoreArchive, restoreArchiveNoOverwrite, FORMAT, VERSION,
};
