const API_BASE = window.API_BASE ?? "";

// Carries the HTTP status so callers can tell 404 apart from a network failure.
// `errors` holds the field messages from a 400 validation response, if any.
class ApiError extends Error {
  constructor(message, status) {
    super(message);
    this.name = "ApiError";
    this.status = status; // 0 means "the request never reached the server"
    this.errors = null;
  }
}

async function readJson(response) {
  try {
    return await response.json();
  } catch {
    return null; // body was not JSON
  }
}

function networkError() {
  return new ApiError("Cannot reach the server. Is the Spring Boot app running?", 0);
}

// A 401 means the session is gone or expired. Tell app.js so it can show the
// sign-in form instead of leaving the user staring at an error.
function notifyUnauthorized(status) {
  if (status === 401) {
    window.dispatchEvent(new Event("auth:expired"));
  }
}

function csrfHeaders() {
  return window.auth?.csrfHeaders?.() ?? {};
}

async function getJson(path) {
  let response;

  try {
    response = await fetch(`${API_BASE}${path}`, {
      credentials: "same-origin",
      headers: { Accept: "application/json" },
    });
  } catch {
    // fetch only rejects when the request could not be made at all
    throw networkError();
  }

  if (!response.ok) {
    const body = await readJson(response);
    notifyUnauthorized(response.status);
    throw new ApiError(body?.message || `Request failed (${response.status})`, response.status);
  }

  return response.json();
}

// One helper for every mutation: same error shape, same 204 handling, and the
// CSRF header on every non-GET request.
async function sendJson(method, path, body) {
  let response;

  try {
    response = await fetch(`${API_BASE}${path}`, {
      method,
      credentials: "same-origin",
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json",
        ...csrfHeaders(),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw networkError();
  }

  if (response.status === 204) return null;

  const payload = await readJson(response);

  if (!response.ok) {
    notifyUnauthorized(response.status);
    const error = new ApiError(
      payload?.message || `Request failed (${response.status})`,
      response.status,
    );
    error.errors = Array.isArray(payload?.errors) ? payload.errors : null;
    throw error;
  }

  return payload;
}

window.api = { getJson, sendJson, ApiError };
