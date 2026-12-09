/*
 * Week 16 browser acceptance suite.
 *
 * Runs the real page in Chrome against the real Spring Boot app and the real
 * MySQL test database. Nothing is mocked and no request is skipped.
 *
 * Prerequisites (see docs/week16/test_report.md):
 *   1. docs/week16/test_db_setup.ps1 has just been run (fresh seed data)
 *   2. the app is running on http://127.0.0.1:8082 against that database
 *   3. playwright-core is installed outside the repo
 *
 * Run:
 *   $env:NODE_PATH = "$env:TEMP\opencode\w15-browser\node_modules"
 *   node docs/week16/browser/acceptance.js
 */
const { chromium } = require("playwright-core");
const fs = require("fs");
const path = require("path");

const BASE = process.env.APP_URL || "http://127.0.0.1:8082";
const CHROME = process.env.CHROME_PATH || "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe";
const EVIDENCE = path.join(__dirname, "..", "evidence", "browser");

const READER = { username: "reader", password: process.env.READER_PW };
const MANAGER = { username: "manager", password: process.env.MANAGER_PW };

if (!READER.password || !MANAGER.password) {
  console.error("Set READER_PW and MANAGER_PW. Passwords are never stored in this file.");
  process.exit(2);
}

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

// The form status is written before the list is refetched, so a status check
// alone can win the race. These wait on the list itself.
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

async function waitForText(page, selector, text) {
  await page.waitForFunction(
    ({ selector, text }) => document.querySelector(selector)?.textContent.includes(text),
    { selector, text },
    { timeout: 20000 },
  );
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

  // The delete buttons use window.confirm.
  page.on("dialog", (dialog) => dialog.accept());
  page.on("pageerror", (error) => console.log("PAGE ERROR: " + error.message));
  page.on("requestfailed", (request) => {
    const reason = request.failure()?.errorText || "";
    // page.reload() cancels a bootstrap fetch that is still in flight.
    if (reason.includes("ERR_ABORTED")) return;
    console.log("REQUEST FAILED: " + request.url() + " " + reason);
  });

  await page.goto(BASE, { waitUntil: "domcontentloaded", timeout: 30000 });
  await page.waitForSelector("#login-view:not([hidden]), #app-view:not([hidden])", { timeout: 30000 });

  /* 1. Anonymous visitor */
  check("anonymous sees only the sign-in form",
    await page.isVisible("#login-view") && !(await page.isVisible("#app-view")),
    "login panel visible, app view hidden");
  await screenshot(page, "anonymous");

  /* 2. Manager list */
  await signIn(page, MANAGER);
  check("manager signs in and sees the first page",
    (await page.textContent("#current-user")).includes("MANAGER"),
    await page.textContent("#current-user"));
  check("page 1 shows five of eight seeded employees",
    (await rowCount(page)) === 5 &&
      (await page.textContent("#list-status")).includes("Showing 5 of 8 employees"),
    `${await rowCount(page)} rows, "${await page.textContent("#list-status")}"`);
  check("pager reports two pages with Previous disabled",
    (await page.textContent("#page-indicator")).trim() === "Page 1 of 2" &&
      (await page.isDisabled("#prev-page")),
    (await page.textContent("#page-indicator")).trim());
  await screenshot(page, "manager-page-1");

  /* 3. Pagination */
  await page.click("#next-page");
  await page.waitForFunction(() => document.querySelector("#page-indicator")?.textContent.includes("2 of 2"), null, { timeout: 20000 });
  check("Next shows the remaining three employees",
    (await rowCount(page)) === 3 && (await page.isDisabled("#next-page")),
    `${await rowCount(page)} rows, Next disabled`);
  await page.click("#prev-page");
  await page.waitForFunction(() => document.querySelector("#page-indicator")?.textContent.includes("1 of 2"), null, { timeout: 20000 });
  check("Previous returns to page 1", (await rowCount(page)) === 5, `${await rowCount(page)} rows`);
  await screenshot(page, "pagination");

  /* 4. Empty filter state */
  await page.selectOption("#department-filter", { label: "Marketing" });
  await waitForStatus(page, "#list-status", "No employees match this department.");
  check("Marketing filter shows the empty state and hides the table",
    (await page.isHidden("#employee-table")) &&
      (await page.textContent("#page-indicator")).trim() === "Page 0 of 0",
    (await page.textContent("#list-status")).trim());
  await screenshot(page, "empty-filter");
  await page.selectOption("#department-filter", { label: "All departments" });
  await page.waitForSelector("#employee-table:not([hidden])", { timeout: 20000 });

  /* 5. Rejected create: server-side validation, not just HTML */
  await fillEmployee(page, {
    empCode: "E1",
    firstName: "Nope",
    lastName: "Nope",
    jobTitle: "Tester",
    salary: 1000,
    hireDate: "2099-01-01",
    department: "Engineering",
  });
  await page.click("#employee-submit");
  await waitForStatus(page, "#employee-form-status", "Please fix the highlighted fields.");
  const codeError = (await page.textContent("#error-empCode")).trim();
  const dateError = (await page.textContent("#error-hireDate")).trim();
  check("invalid create shows per-field server messages and adds no row",
    codeError.includes("3 to 5") && dateError.length > 0 && (await rowCount(page)) === 5,
    `empCode="${codeError}" hireDate="${dateError}"`);
  await screenshot(page, "invalid-create");

  /* 6. Create through the UI */
  const marker = "W16UI";
  await fillEmployee(page, {
    empCode: marker,
    firstName: "Browser",
    lastName: "Check",
    jobTitle: "Verifier",
    salary: 4321,
    hireDate: "2024-02-29",
    department: "Engineering",
  });
  await page.click("#employee-submit");
  await waitForStatus(page, "#employee-form-status", "created with ID");
  await waitForRowText(page, marker);
  const createdRow = page.locator(`#employee-rows tr:has-text("${marker}")`);
  check("valid create commits the employee and reveals its row",
    (await createdRow.count()) === 1,
    (await page.textContent("#employee-form-status")).trim());
  await screenshot(page, "created-employee");
  const createdId = await createdRow.getAttribute("data-employee-id");

  /* 7. Detail view of the created employee */
  await openDetail(page, createdId);
  check("detail shows the committed values",
    (await page.textContent("#detail-code")).trim() === marker &&
      (await page.textContent("#detail-department")).trim() === "Engineering" &&
      (await page.textContent("#detail-salary")).trim() === "$4,321.00",
    `${marker} / Engineering / ${(await page.textContent("#detail-salary")).trim()}`);
  await screenshot(page, "detail-view");

  /* 8. Delete an employee that only has the opening HIRE row */
  await page.click("#edit-employee");
  await page.click("#employee-delete");
  await waitForStatus(page, "#employee-form-status", "deleted");
  await waitForRowGone(page, createdId);
  check("delete removes the employee and its opening HIRE row",
    (await page.locator(`#employee-rows tr[data-employee-id="${createdId}"]`).count()) === 0 &&
      (await page.isHidden("#detail-fields")),
    (await page.textContent("#employee-form-status")).trim());
  await screenshot(page, "deleted-employee");

  /* 9. Salary change on a seeded employee */
  // The delete above left the list on page 2; a reload starts on page 1 again.
  await page.reload({ waitUntil: "domcontentloaded" });
  await page.waitForSelector("#employee-table:not([hidden])", { timeout: 20000 });
  await openDetail(page, "1");
  await page.fill("#salary-amount", "100");
  await page.selectOption("#salary-reason", "RAISE");
  await page.click("#salary-form button[type=submit]");
  await waitForStatus(page, "#salary-status", "Salary is now $7,600.00");
  await waitForText(page, "#detail-salary", "$7,600.00");
  check("salary change updates the detail and reports the new salary",
    (await page.textContent("#detail-salary")).trim() === "$7,600.00",
    (await page.textContent("#salary-status")).trim());
  await screenshot(page, "salary-change");

  /* 10. Delete guard for an employee with post-hire history */
  await page.click("#edit-employee");
  await page.click("#employee-delete");
  await waitForStatus(page, "#employee-form-status", "salary history");
  await page.reload({ waitUntil: "domcontentloaded" });
  await page.waitForSelector("#employee-table:not([hidden])", { timeout: 20000 });
  check("employee with post-hire history survives the delete attempt",
    (await page.locator('#employee-rows tr[data-employee-id="1"]').count()) === 1,
    (await page.textContent("#employee-form-status")).trim() ||
      "row 1 still present after reload");
  await screenshot(page, "delete-guard");

  /* 11. Reader sees no mutation controls */
  await signOut(page);
  await signIn(page, READER);
  await openDetail(page, "1");
  check("reader can read but sees no mutation controls",
    (await page.isHidden("section.manage")) &&
      (await page.isHidden("#edit-employee")) &&
      (await page.isHidden("#salary-form")),
    "manage section, edit button and salary form are hidden");
  await screenshot(page, "reader-restricted");

  /* 12. Expired session on a write (regression for D17) */
  await signOut(page);
  await signIn(page, MANAGER);
  await fillEmployee(page, {
    empCode: "W16EXP",
    firstName: "Expired",
    lastName: "Session",
    jobTitle: "Tester",
    salary: 1234,
    hireDate: "2024-03-01",
    department: "Finance",
  });
  await context.clearCookies(); // browser still holds the old CSRF token in memory
  await page.click("#employee-submit");
  await page.waitForSelector("#login-view:not([hidden])", { timeout: 20000 });
  const loginMessage = (await page.textContent("#login-status")).trim();
  check("expired session on a write shows the sign-in form, not a CSRF error",
    loginMessage.includes("session has expired") && !(await page.isVisible("#app-view")),
    loginMessage);
  await screenshot(page, "expired-session");

  await browser.close();

  fs.writeFileSync(path.join(EVIDENCE, "results.json"), JSON.stringify(results, null, 2));
  console.log(`\n${results.length} browser cases passed. Evidence: ${EVIDENCE}`);
})().catch((error) => {
  fs.mkdirSync(EVIDENCE, { recursive: true });
  fs.writeFileSync(path.join(EVIDENCE, "results.json"), JSON.stringify(results, null, 2));
  console.error(error.stack || error.message);
  process.exit(1);
});
