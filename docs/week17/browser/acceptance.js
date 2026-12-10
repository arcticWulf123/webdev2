/*
 * Week 17 release acceptance suite (WEBDEV2).
 *
 * Runs the packaged application in Chrome against the disposable release
 * database. It covers the six required UAT scenarios:
 *
 *   1. anonymous protection + real login
 *   2. authorized CRUD (create, read, update, salary change, delete)
 *   3. read-only denial (UI controls AND direct API call)
 *   4. report/filter/pagination
 *   5. business transaction with a forced database failure (rollback)
 *   6. logout, plus the data left for the restart-persistence check
 *
 * Prerequisites:
 *   1. docs/week17/release_setup.ps1 has been run
 *   2. the app is running on http://127.0.0.1:8083 with wk17_runtime
 *   3. docs/week17/uat_rollback_trigger.sql is installed on the source DB
 *   4. playwright-core is installed outside the repo
 *
 * Run:
 *   $env:NODE_PATH = "$env:TEMP\opencode\w15-browser\node_modules"
 *   $env:READER_PW  = $env:WK17_READER_PASSWORD
 *   $env:MANAGER_PW = $env:WK17_MANAGER_PASSWORD
 *   node docs/week17/browser/acceptance.js
 */
const { chromium } = require("playwright-core");
const fs = require("fs");
const path = require("path");

const BASE = process.env.APP_URL || "http://127.0.0.1:8083";
const CHROME = process.env.CHROME_PATH || "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe";
const EVIDENCE = path.join(__dirname, "..", "evidence", "browser");

const READER = { username: "reader", password: process.env.READER_PW };
const MANAGER = { username: "manager", password: process.env.MANAGER_PW };

if (!READER.password || !MANAGER.password) {
  console.error("Set READER_PW and MANAGER_PW. Passwords are never stored in this file.");
  process.exit(2);
}

const MARKER = "W17A";        // survives to the restart check
const TEMP_MARKER = "W17B";   // created then deleted
const ROLLBACK_MARKER = "W17C";
const ROLLBACK_SALARY = 999999.99; // matches uat_rollback_trigger.sql

const results = [];
let shot = 0;

function check(name, condition, detail) {
  results.push({ case: name, passed: Boolean(condition), detail });
  if (!condition) throw new Error(`FAILED: ${name} :: ${detail}`);
  console.log(`PASS  ${name} :: ${detail}`);
}

async function screenshot(page, name) {
  shot += 1;
  const file = path.join(EVIDENCE, `${String(shot).padStart(2, "0")}-${name}.png`);
  await page.screenshot({ path: file, fullPage: true });
  return path.basename(file);
}

async function signIn(page, user) {
  await page.fill("#login-username", user.username);
  await page.fill("#login-password", user.password);
  await page.click("#login-submit");
  await page.waitForSelector("#app-view:not([hidden])", { timeout: 20000 });
  await page.waitForSelector("#employee-table:not([hidden])", { timeout: 20000 });
}

async function signOut(page) {
  await page.click("#logout");
  await page.waitForSelector("#login-view:not([hidden])", { timeout: 20000 });
}

async function rowCount(page) {
  return page.locator("#employee-rows tr").count();
}

async function openDetail(page, employeeId) {
  await page.click(`#employee-rows tr[data-employee-id="${employeeId}"] button`);
  await page.waitForSelector("#detail-fields:not([hidden])", { timeout: 20000 });
}

async function fillEmployee(page, values) {
  await page.fill("#employee-emp-code", values.empCode);
  await page.fill("#employee-first-name", values.firstName);
  await page.fill("#employee-last-name", values.lastName);
  await page.fill("#employee-job-title", values.jobTitle);
  await page.fill("#employee-salary", String(values.salary));
  await page.fill("#employee-hire-date", values.hireDate);
  await page.selectOption("#employee-department", { label: values.department });
}

async function waitForStatus(page, selector, text) {
  await page.waitForFunction(
    ({ selector, text }) => document.querySelector(selector)?.textContent.includes(text),
    { selector, text },
    { timeout: 20000 },
  );
}

async function waitForRowText(page, text) {
  await page.waitForFunction(
    (text) => [...document.querySelectorAll("#employee-rows tr")]
      .some((row) => row.textContent.includes(text)),
    text,
    { timeout: 20000 },
  );
}

async function waitForRowGone(page, employeeId) {
  await page.waitForFunction(
    (id) => !document.querySelector(`#employee-rows tr[data-employee-id="${id}"]`),
    employeeId,
    { timeout: 20000 },
  );
}

async function apiStatus(page, method, url, body, withCsrf) {
  return page.evaluate(async ({ method, url, body, withCsrf }) => {
    const headers = { Accept: "application/json" };
    if (body !== undefined) headers["Content-Type"] = "application/json";
    if (withCsrf) {
      const csrf = await (await fetch("/api/auth/csrf")).json();
      headers[csrf.headerName] = csrf.token;
    }
    const response = await fetch(url, {
      method,
      credentials: "same-origin",
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    let json = null;
    try { json = await response.json(); } catch { /* 204 */ }
    return { status: response.status, body: json };
  }, { method, url, body, withCsrf });
}

(async () => {
  fs.mkdirSync(EVIDENCE, { recursive: true });

  const browser = await chromium.launch({
    executablePath: CHROME,
    headless: true,
    args: ["--no-proxy-server", "--disable-dev-shm-usage"],
  });
  const context = await browser.newContext({ viewport: { width: 1360, height: 950 } });
  const page = await context.newPage();

  page.on("dialog", (dialog) => dialog.accept());
  page.on("pageerror", (error) => console.log("PAGE ERROR: " + error.message));
  page.on("requestfailed", (request) => {
    const reason = request.failure()?.errorText || "";
    if (reason.includes("ERR_ABORTED")) return;
    console.log("REQUEST FAILED: " + request.url() + " " + reason);
  });

  await page.goto(BASE, { waitUntil: "domcontentloaded", timeout: 30000 });
  await page.waitForSelector("#login-view:not([hidden]), #app-view:not([hidden])", { timeout: 30000 });

  /* Scenario 1 — anonymous protection and real login ---------------------- */
  const anonymousApi = await apiStatus(page, "GET", "/api/employees", undefined, false);
  check("anonymous API call is rejected with 401",
    anonymousApi.status === 401,
    `GET /api/employees -> ${anonymousApi.status}`);

  const health = await apiStatus(page, "GET", "/health", undefined, false);
  check("public health check reports process and database UP",
    health.status === 200 && health.body?.status === "UP" && health.body?.database === "UP",
    `GET /health -> ${health.status} ${JSON.stringify(health.body)}`);

  check("anonymous visitor sees only the sign-in form",
    await page.isVisible("#login-view") && !(await page.isVisible("#app-view")),
    "login panel visible, app view hidden");
  await screenshot(page, "anonymous");

  await page.fill("#login-username", MANAGER.username);
  await page.fill("#login-password", "definitely-not-the-password");
  await page.click("#login-submit");
  await waitForStatus(page, "#login-status", "Invalid username or password");
  check("wrong password is rejected without opening the app",
    (await page.isVisible("#login-view")) && !(await page.isVisible("#app-view")),
    (await page.textContent("#login-status")).trim());
  await screenshot(page, "bad-login");

  await signIn(page, MANAGER);
  check("manager signs in and sees the release seed",
    (await page.textContent("#current-user")).includes("MANAGER") &&
      (await page.textContent("#list-status")).includes("Showing 5 of 8 employees"),
    `${(await page.textContent("#current-user")).trim()} / ${(await page.textContent("#list-status")).trim()}`);
  await screenshot(page, "manager-page-1");

  /* Scenario 4 — reporting, filter and pagination ------------------------- */
  await page.click("#next-page");
  await page.waitForFunction(
    () => document.querySelector("#page-indicator")?.textContent.includes("2 of 2"),
    null, { timeout: 20000 });
  check("pagination shows 5 + 3 across two pages",
    (await rowCount(page)) === 3 && (await page.isDisabled("#next-page")),
    `${await rowCount(page)} rows on page 2, Next disabled`);
  await page.click("#prev-page");
  await page.waitForFunction(
    () => document.querySelector("#page-indicator")?.textContent.includes("1 of 2"),
    null, { timeout: 20000 });

  await page.selectOption("#department-filter", { label: "Engineering" });
  await waitForStatus(page, "#list-status", "Showing 3 of 3 employees");
  check("department report filter narrows the list to Engineering",
    (await rowCount(page)) === 3,
    (await page.textContent("#list-status")).trim());
  await screenshot(page, "filter-engineering");

  await page.selectOption("#department-filter", { label: "Marketing" });
  await waitForStatus(page, "#list-status", "No employees match this department.");
  check("empty department shows the empty report state",
    (await page.isHidden("#employee-table") &&
      (await page.textContent("#page-indicator")).trim() === "Page 0 of 0"),
    (await page.textContent("#list-status")).trim());
  await screenshot(page, "filter-empty");
  await page.selectOption("#department-filter", { label: "All departments" });
  await page.waitForSelector("#employee-table:not([hidden])", { timeout: 20000 });

  /* Scenario 2 — authorized CRUD ------------------------------------------ */
  await fillEmployee(page, {
    empCode: MARKER,
    firstName: "Release",
    lastName: "Candidate",
    jobTitle: "Verifier",
    salary: 4321,
    hireDate: "2024-02-29",
    department: "Engineering",
  });
  await page.click("#employee-submit");
  await waitForStatus(page, "#employee-form-status", "created with ID");
  await waitForRowText(page, MARKER);
  const createdRow = page.locator(`#employee-rows tr:has-text("${MARKER}")`);
  const createdId = await createdRow.getAttribute("data-employee-id");
  check("authorized create commits a new employee",
    (await createdRow.count()) === 1,
    (await page.textContent("#employee-form-status")).trim());

  await openDetail(page, createdId);
  check("read shows the committed release-safe values",
    (await page.textContent("#detail-code")).trim() === MARKER &&
      (await page.textContent("#detail-department")).trim() === "Engineering" &&
      (await page.textContent("#detail-salary")).trim() === "$4,321.00",
    `${MARKER} / Engineering / ${(await page.textContent("#detail-salary")).trim()}`);
  await screenshot(page, "created-detail");

  await page.click("#edit-employee");
  await page.fill("#employee-first-name", "ReleaseUpdated");
  await page.fill("#employee-job-title", "Verifier II");
  await page.click("#employee-submit");
  await waitForStatus(page, "#employee-form-status", "Employee updated.");
  await page.waitForFunction(
    () => document.querySelector("#detail-name")?.textContent.includes("ReleaseUpdated"),
    null, { timeout: 20000 });
  check("authorized update changes the employee and the detail view",
    (await page.textContent("#detail-name")).includes("ReleaseUpdated") &&
      (await page.textContent("#detail-job-title")).trim() === "Verifier II",
    `${(await page.textContent("#detail-name")).trim()} / ${(await page.textContent("#detail-job-title")).trim()}`);

  await page.fill("#salary-amount", "100");
  await page.selectOption("#salary-reason", "RAISE");
  await page.click("#salary-form button[type=submit]");
  await waitForStatus(page, "#salary-status", "Salary is now $4,421.00");
  check("salary change writes the ledger and updates the cached salary",
    (await page.textContent("#detail-salary")).trim() === "$4,421.00",
    (await page.textContent("#salary-status")).trim());
  await screenshot(page, "updated-with-raise");

  // A second employee proves delete removes the employee and its HIRE row.
  await fillEmployee(page, {
    empCode: TEMP_MARKER,
    firstName: "Delete",
    lastName: "Me",
    jobTitle: "Temp",
    salary: 1234,
    hireDate: "2024-03-01",
    department: "Finance",
  });
  await page.click("#employee-submit");
  await waitForStatus(page, "#employee-form-status", "created with ID");
  await waitForRowText(page, TEMP_MARKER);
  const tempId = await page.locator(`#employee-rows tr:has-text("${TEMP_MARKER}")`)
    .getAttribute("data-employee-id");
  await openDetail(page, tempId);
  await page.click("#edit-employee");
  await page.click("#employee-delete");
  await waitForStatus(page, "#employee-form-status", "deleted");
  await waitForRowGone(page, tempId);
  check("authorized delete removes the employee with only a HIRE row",
    (await page.locator(`#employee-rows tr[data-employee-id="${tempId}"]`).count()) === 0,
    (await page.textContent("#employee-form-status")).trim());
  await screenshot(page, "deleted-temp-employee");

  /* Scenario 5 — atomic workflow with a forced failure --------------------- */
  // The trigger fires on the ledger insert AFTER the employee insert. Spring
  // must roll the whole transaction back and answer 409, not 500.
  const rollback = await apiStatus(page, "POST", "/api/employees", {
    empCode: ROLLBACK_MARKER,
    firstName: "Should",
    lastName: "Vanish",
    jobTitle: "Rollback",
    salary: ROLLBACK_SALARY,
    hireDate: "2024-04-01",
    status: "ACTIVE",
    departmentId: 1,
  }, true);
  check("forced post-write failure answers 409 with a support reference",
    rollback.status === 409 &&
      String(rollback.body?.message || "").includes("nothing was saved") &&
      String(rollback.body?.message || "").includes("Reference"),
    `POST /api/employees -> ${rollback.status} ${JSON.stringify(rollback.body)}`);
  await screenshot(page, "rollback-api-response");

  await page.reload({ waitUntil: "domcontentloaded" });
  await page.waitForSelector("#employee-table:not([hidden])", { timeout: 20000 });
  const namesAfterRollback = await page.locator("#employee-rows tr").allTextContents();
  check("rollback leaves no partial employee row behind",
    namesAfterRollback.every((text) => !text.includes(ROLLBACK_MARKER)) &&
      (await page.textContent("#list-status")).includes("Showing 5 of 9 employees"),
    `list status: ${(await page.textContent("#list-status")).trim()}`);
  await screenshot(page, "after-rollback");

  /* Scenario 3 — read-only denial ----------------------------------------- */
  await signOut(page);
  await signIn(page, READER);
  await openDetail(page, "1");
  check("reader sees no mutation controls in the UI",
    (await page.isHidden("section.manage")) &&
      (await page.isHidden("#edit-employee")) &&
      (await page.isHidden("#salary-form")),
    "manage section, edit button and salary form are hidden");

  const readerWrite = await apiStatus(page, "POST", "/api/employees", {
    empCode: "W17D",
    firstName: "Not",
    lastName: "Allowed",
    jobTitle: "Denied",
    salary: 1000,
    hireDate: "2024-05-01",
    status: "ACTIVE",
    departmentId: 1,
  }, true);
  check("reader's direct write is denied with 403",
    readerWrite.status === 403,
    `POST /api/employees as reader -> ${readerWrite.status} ${JSON.stringify(readerWrite.body)}`);
  await screenshot(page, "reader-denied");

  /* Scenario 6 — logout ---------------------------------------------------- */
  await signOut(page);
  const afterLogout = await apiStatus(page, "GET", "/api/employees", undefined, false);
  check("logout ends the session and later reads are 401",
    afterLogout.status === 401,
    `GET /api/employees after logout -> ${afterLogout.status}`);
  await screenshot(page, "after-logout");

  await browser.close();

  fs.writeFileSync(path.join(EVIDENCE, "results.json"), JSON.stringify(results, null, 2));
  console.log(`\n${results.length} browser cases passed. Evidence: ${EVIDENCE}`);
})().catch((error) => {
  fs.mkdirSync(EVIDENCE, { recursive: true });
  fs.writeFileSync(path.join(EVIDENCE, "results.json"), JSON.stringify(results, null, 2));
  console.error(error.stack || error.message);
  process.exit(1);
});
