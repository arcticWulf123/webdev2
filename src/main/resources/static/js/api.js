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

async function getJson(path) {
  let response;

  try {
    response = await fetch(`${API_BASE}${path}`, {
      headers: { Accept: "application/json" },
    });
  } catch {
    // fetch only rejects when the request could not be made at all
    throw networkError();
  }

  if (!response.ok) {
    const body = await readJson(response);
    throw new ApiError(body?.message || `Request failed (${response.status})`, response.status);
  }

  return response.json();
}

// One helper for every mutation: same error shape, same 204 handling.
async function sendJson(method, path, body) {
  let response;

  try {
    response = await fetch(`${API_BASE}${path}`, {
      method,
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json",
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw networkError();
  }

  if (response.status === 204) return null;

  const payload = await readJson(response);

  if (!response.ok) {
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
