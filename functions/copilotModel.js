// Gemini client for the therapist copilot (specs/002-therapist-copilot, research C1-C3, C5).
//
// Calls Gemini on Vertex AI through Google's Gen AI SDK with the Functions service account
// (no API key in the app or in this code, spec FR-030). The model and the endpoint location
// are Functions parameters so they can change without a code change. Location `us` or `eu`
// uses the multi-region host (aiplatform.us.rep.googleapis.com), which the SDK picks itself;
// the global endpoint is not used because it gives no data residency (research C2).
//
// Nothing here logs or keeps the prompt or the answer (spec FR-031, FR-033).
const { defineString } = require("firebase-functions/params");

const COPILOT_MODEL = defineString("COPILOT_MODEL", { default: "gemini-3.8-flash" });
const COPILOT_LOCATION = defineString("COPILOT_LOCATION", { default: "us" });

const DEFAULT_TIMEOUT_MS = 14000;
const TEMPERATURE = 0.2;

/**
 * A model failure with a kind: "timeout", "error" or "bad-output". Never carries model text.
 * `cause` keeps the SDK error (for example "API not enabled") for the owner's smoke test; the
 * functions never log it (they log the outcome code only).
 */
class ModelError extends Error {
  constructor(kind, cause) {
    super(`Model ${kind}`);
    this.name = "ModelError";
    this.kind = kind;
    if (cause) this.cause = cause;
  }
}

/**
 * Creates the model wrapper used by functions/copilot.js.
 *
 * @param {object} opts
 * @param {string} opts.model Model id, e.g. gemini-3.8-flash.
 * @param {string} opts.location Vertex AI location, e.g. us.
 * @param {string} [opts.project] Google Cloud project; defaults to the Functions environment.
 * @param {object} [opts.client] A ready Gen AI client (tests pass a fake with models.generateContent).
 * @returns {{name: string, generateJson: Function}}
 */
function createModel({ model, location, project, client } = {}) {
  let ai = client || null;
  const getClient = () => {
    if (!ai) {
      const { GoogleGenAI } = require("@google/genai");
      ai = new GoogleGenAI({
        vertexai: true,
        project: project || process.env.GCLOUD_PROJECT || process.env.GOOGLE_CLOUD_PROJECT,
        location,
      });
    }
    return ai;
  };

  return {
    name: model,
    /**
     * Asks for JSON that matches `schema`. Resolves to the parsed object.
     * Rejects with ModelError("timeout" | "error" | "bad-output").
     * No grounding, tools or stored sessions are used (research C4).
     */
    async generateJson({ system, prompt, schema, timeoutMs = DEFAULT_TIMEOUT_MS }) {
      const controller = new AbortController();
      let timer;
      const timeout = new Promise((_, reject) => {
        timer = setTimeout(() => {
          controller.abort();
          reject(new ModelError("timeout"));
        }, timeoutMs);
      });
      let response;
      try {
        const call = getClient().models.generateContent({
          model,
          contents: prompt,
          config: {
            systemInstruction: system,
            temperature: TEMPERATURE,
            responseMimeType: "application/json",
            responseJsonSchema: schema,
            abortSignal: controller.signal,
          },
        });
        response = await Promise.race([call, timeout]);
      } catch (err) {
        if (err instanceof ModelError) throw err;
        if (controller.signal.aborted) throw new ModelError("timeout", err);
        throw new ModelError("error", err);
      } finally {
        clearTimeout(timer);
      }
      const text = response && typeof response.text === "string" ? response.text : null;
      if (text === null) throw new ModelError("bad-output");
      try {
        return JSON.parse(text);
      } catch {
        throw new ModelError("bad-output");
      }
    },
  };
}

module.exports = { COPILOT_MODEL, COPILOT_LOCATION, DEFAULT_TIMEOUT_MS, TEMPERATURE, ModelError, createModel };
