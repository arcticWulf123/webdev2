(() => {
  const API_BASE = window.API_BASE ?? "";

  // The token lives in this closure (memory) only: not localStorage, not a
  // second cookie. A page reload asks the server for the current one again.
  let csrf = null;
  let currentUser = null;

  async function loadCsrf() {
    const response = await fetch(`${API_BASE}/api/auth/csrf`, {
      credentials: "same-origin",
      headers: { Accept: "application/json" },
    });

    if (!response.ok) {
      throw new Error(`Could not get a CSRF token (${response.status})`);
    }

    csrf = await response.json();
    return csrf;
  }

  // api.js spreads this into every state-changing request.
  function csrfHeaders() {
    return csrf ? { [csrf.headerName]: csrf.token } : {};
  }

  async function login(username, password) {
    const response = await fetch(`${API_BASE}/api/auth/login`, {
      method: "POST",
      credentials: "same-origin",
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json",
        ...csrfHeaders(),
      },
      body: JSON.stringify({ username, password }),
    });

    if (!response.ok) {
      const body = await response.json().catch(() => null);
      const error = new Error(body?.message || `Sign-in failed (${response.status})`);
      error.status = response.status;
      throw error;
    }

    currentUser = await response.json();
    // Authentication rotates the CSRF token, so fetch a fresh one before the
    // first mutation. The old token is no longer valid.
    await loadCsrf();
    return currentUser;
  }

  async function me() {
    const response = await fetch(`${API_BASE}/api/auth/me`, {
      credentials: "same-origin",
      headers: { Accept: "application/json" },
    });

    if (response.status === 401) {
      currentUser = null;
      return null;
    }
    if (!response.ok) {
      throw new Error(`Could not load the session (${response.status})`);
    }

    currentUser = await response.json();
    return currentUser;
  }

  async function logout() {
    const response = await fetch(`${API_BASE}/api/auth/logout`, {
      method: "POST",
      credentials: "same-origin",
      headers: { Accept: "application/json", ...csrfHeaders() },
    });

    currentUser = null;
    csrf = null;

    // The old session is gone; start a clean anonymous session with a new
    // token so the login form itself can be submitted.
    await loadCsrf();
    return response.ok;
  }

  window.auth = {
    loadCsrf,
    csrfHeaders,
    login,
    me,
    logout,
    get current() {
      return currentUser;
    },
  };
})();
