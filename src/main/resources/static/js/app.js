(() => {
  const { getJson, sendJson, ApiError } = window.api;

  const PAGE_SIZE = 5;

  const state = {
    user: null,
    page: 0,
    totalPages: 1,
    departmentId: "",
    departments: [],
    detailEmployeeId: null,
    selectedEmployee: null,
    editingEmployeeId: null,
    editingDepartmentId: null,
    highlightId: null,
  };

  const els = {
    departmentFilter: document.querySelector("#department-filter"),
    listStatus: document.querySelector("#list-status"),
    retry: document.querySelector("#retry"),
    table: document.querySelector("#employee-table"),
    rows: document.querySelector("#employee-rows"),
    prev: document.querySelector("#prev-page"),
    next: document.querySelector("#next-page"),
    pageIndicator: document.querySelector("#page-indicator"),

    detailForm: document.querySelector("#detail-form"),
    detailId: document.querySelector("#detail-id"),
    detailStatus: document.querySelector("#detail-status"),
    detailFields: document.querySelector("#detail-fields"),
    editEmployee: document.querySelector("#edit-employee"),

    salaryForm: document.querySelector("#salary-form"),
    salarySubmit: document.querySelector("#salary-form button"),
    salaryAmount: document.querySelector("#salary-amount"),
    salaryReason: document.querySelector("#salary-reason"),
    salaryStatus: document.querySelector("#salary-status"),

    employeeForm: document.querySelector("#employee-form"),
    employeeFormTitle: document.querySelector("#employee-form-title"),
    employeeFormStatus: document.querySelector("#employee-form-status"),
    empCode: document.querySelector("#employee-emp-code"),
    firstName: document.querySelector("#employee-first-name"),
    lastName: document.querySelector("#employee-last-name"),
    jobTitle: document.querySelector("#employee-job-title"),
    salary: document.querySelector("#employee-salary"),
    salaryField: document.querySelector("#salary-field"),
    hireDate: document.querySelector("#employee-hire-date"),
    employmentStatus: document.querySelector("#employee-status"),
    department: document.querySelector("#employee-department"),
    employeeSubmit: document.querySelector("#employee-submit"),
    employeeCancel: document.querySelector("#employee-cancel"),
    employeeDelete: document.querySelector("#employee-delete"),

    departmentForm: document.querySelector("#department-form"),
    departmentFormTitle: document.querySelector("#department-form-title"),
    departmentFormStatus: document.querySelector("#department-form-status"),
    departmentName: document.querySelector("#department-name"),
    departmentSubmit: document.querySelector("#department-submit"),
    departmentCancel: document.querySelector("#department-cancel"),
    departmentList: document.querySelector("#department-list"),

    loginView: document.querySelector("#login-view"),
    appView: document.querySelector("#app-view"),
    userBar: document.querySelector("#user-bar"),
    currentUser: document.querySelector("#current-user"),
    logout: document.querySelector("#logout"),
    loginForm: document.querySelector("#login-form"),
    loginUsername: document.querySelector("#login-username"),
    loginPassword: document.querySelector("#login-password"),
    loginSubmit: document.querySelector("#login-submit"),
    loginStatus: document.querySelector("#login-status"),
  };

  // Field name in the API response -> the element that shows the message.
  const EMPLOYEE_ERROR_IDS = {
    empCode: "#error-empCode",
    firstName: "#error-firstName",
    lastName: "#error-lastName",
    jobTitle: "#error-jobTitle",
    salary: "#error-salary",
    hireDate: "#error-hireDate",
    status: "#error-status",
    departmentId: "#error-departmentId",
  };

  const EMPLOYEE_INPUT_IDS = {
    empCode: "#employee-emp-code",
    firstName: "#employee-first-name",
    lastName: "#employee-last-name",
    jobTitle: "#employee-job-title",
    salary: "#employee-salary",
    hireDate: "#employee-hire-date",
    status: "#employee-status",
    departmentId: "#employee-department",
  };

  const DEPARTMENT_ERROR_IDS = { name: "#error-name" };
  const DEPARTMENT_INPUT_IDS = { name: "#department-name" };

  const salaryFormatter = new Intl.NumberFormat("en-US", {
    style: "currency",
    currency: "USD",
  });

  function formatSalary(value) {
    return salaryFormatter.format(Number(value));
  }

  function setStatus(element, message, kind = "info") {
    element.textContent = message;
    element.dataset.kind = kind;
  }

  function setListStatus(message, kind = "info") {
    setStatus(els.listStatus, message, kind);
    els.retry.hidden = kind !== "error";
  }

  function describe(error) {
    if (error instanceof ApiError) return error.message;
    return `Unexpected response: ${error.message}`;
  }

  function isManager() {
    return state.user?.role === "MANAGER";
  }

  // Hiding controls is UX, not security. A reader calling the same endpoint
  // directly still receives 403 from the backend.
  function applyRole() {
    document.querySelectorAll("[data-manager-only]").forEach((element) => {
      element.hidden = !isManager();
    });
  }

  function showLogin(message) {
    state.user = null;
    els.appView.hidden = true;
    els.loginView.hidden = false;
    els.userBar.hidden = true;
    els.loginPassword.value = "";
    if (message) setStatus(els.loginStatus, message, "error");
  }

  function showApp(user) {
    state.user = user;
    els.loginView.hidden = true;
    els.appView.hidden = false;
    els.userBar.hidden = false;
    els.currentUser.textContent = `${user.username} · ${user.role}`;
    setStatus(els.loginStatus, "", "info");
    applyRole();
  }

  async function loadWorkspace() {
    await loadDepartments();
    await loadEmployees();
  }

  /**
   * Runs one mutation at a time per button. `await` pauses this function but
   * not the page, so a second click can enter the handler while the first
   * request is still in flight. Disabling the button and checking it first
   * makes the second click a no-op; `finally` re-enables it on success, 4xx
   * and network failure alike.
   *
   * `return await task()` matters: `return task()` would run `finally` as soon
   * as the promise is returned, before the request finishes.
   */
  async function withPending(button, task) {
    if (button.disabled) return undefined;

    button.disabled = true;
    try {
      return await task();
    } finally {
      button.disabled = false;
    }
  }

  /* ---------- list ---------- */

  async function loadEmployees() {
    setListStatus("Loading…", "loading");
    els.table.hidden = true;
    els.rows.replaceChildren();
    els.prev.disabled = true;
    els.next.disabled = true;

    const params = new URLSearchParams({
      page: String(state.page),
      size: String(PAGE_SIZE),
    });
    if (state.departmentId) params.set("departmentId", state.departmentId);

    try {
      const page = await getJson(`/api/employees?${params}`);
      const rows = page.content;

      // The list endpoint returns a Page object, not an array. Guard against
      // a changed contract instead of silently rendering nothing.
      if (!Array.isArray(rows)) throw new Error("Unexpected list response");

      const totalPages = Number(page.totalPages) || 0;
      state.totalPages = totalPages;

      // Deleting the only row on the last page leaves `page` past the end.
      // Move to the last valid page and refetch instead of showing a blank
      // list with a pager pointing nowhere. One retry is enough.
      const maxPage = Math.max(0, totalPages - 1);
      if (state.page > maxPage) {
        state.page = maxPage;
        return loadEmployees();
      }

      renderRows(rows);
      renderPager(page);

      if (rows.length === 0) {
        setListStatus(
          state.departmentId
            ? "No employees match this department."
            : "No employees yet.",
          "empty",
        );
      } else {
        setListStatus(
          `Showing ${rows.length} of ${page.totalElements} employees.`,
          "info",
        );
      }
    } catch (error) {
      setListStatus(describe(error), "error");
      els.pageIndicator.textContent = "Page –";
    }
  }

  function renderRows(rows) {
    els.rows.replaceChildren();

    if (rows.length === 0) {
      els.table.hidden = true;
      return;
    }

    for (const employee of rows) {
      const tr = document.createElement("tr");
      tr.dataset.employeeId = String(employee.id);
      if (state.highlightId === employee.id) tr.classList.add("is-new");
      tr.append(
        cell(employee.fullName),
        cell(employee.empCode),
        cell(employee.departmentName),
        cell(employee.jobTitle),
        cell(formatSalary(employee.salary), "num"),
        statusCell(employee.status),
        detailCell(employee.id),
      );
      els.rows.append(tr);
    }

    els.table.hidden = false;
    state.highlightId = null;
  }

  function cell(text, className) {
    const td = document.createElement("td");
    td.textContent = text;
    if (className) td.className = className;
    return td;
  }

  function statusCell(status) {
    const td = document.createElement("td");
    const badge = document.createElement("span");
    badge.className = `badge badge-${String(status).toLowerCase()}`;
    badge.textContent = status;
    td.append(badge);
    return td;
  }

  function detailCell(id) {
    const td = document.createElement("td");
    const button = document.createElement("button");
    button.type = "button";
    button.className = "link-button";
    button.textContent = "View";
    button.addEventListener("click", () => loadEmployee(id));
    td.append(button);
    return td;
  }

  function renderPager(page) {
    const number = Number(page.number) || 0;
    const totalPages = state.totalPages;

    els.pageIndicator.textContent = totalPages === 0
      ? "Page 0 of 0"
      : `Page ${number + 1} of ${totalPages}`;

    els.prev.disabled = number <= 0;
    els.next.disabled = number >= totalPages - 1;
  }

  /* ---------- departments ---------- */

  async function loadDepartments() {
    try {
      const departments = await getJson("/api/departments");

      // Raw array here, not a Page. Different shape from the employee list.
      if (!Array.isArray(departments)) throw new Error("Unexpected department response");

      state.departments = departments;
      renderDepartmentOptions(departments);
      renderDepartmentList(departments);
    } catch (error) {
      els.departmentFilter.disabled = true;
      setListStatus(`Department filter unavailable. ${describe(error)}`, "error");
    }
  }

  function renderDepartmentOptions(departments) {
    const filterValue = els.departmentFilter.value;
    const formValue = els.department.value;

    els.departmentFilter.replaceChildren(new Option("All departments", ""));
    els.department.replaceChildren();

    for (const department of departments) {
      const id = String(department.id);
      els.departmentFilter.append(new Option(department.name, id));
      els.department.append(new Option(department.name, id));
    }

    if (filterValue) els.departmentFilter.value = filterValue;
    if (formValue) els.department.value = formValue;
  }

  function renderDepartmentList(departments) {
    els.departmentList.replaceChildren();

    for (const department of departments) {
      const li = document.createElement("li");

      const name = document.createElement("span");
      name.textContent = department.name;

      const actions = document.createElement("div");
      actions.className = "row-actions";

      const edit = document.createElement("button");
      edit.type = "button";
      edit.className = "link-button";
      edit.textContent = "Edit";
      edit.addEventListener("click", () => startDepartmentEdit(department));

      const remove = document.createElement("button");
      remove.type = "button";
      remove.className = "link-button danger-text";
      remove.textContent = "Delete";
      remove.addEventListener("click", () => deleteDepartment(department, remove));

      actions.append(edit, remove);
      li.append(name, actions);
      els.departmentList.append(li);
    }
  }

  /* ---------- detail ---------- */

  async function loadEmployee(id) {
    setStatus(els.detailStatus, "Loading…", "loading");
    els.detailFields.hidden = true;
    els.editEmployee.hidden = true;
    els.salaryForm.hidden = true;
    state.detailEmployeeId = null;
    state.selectedEmployee = null;

    try {
      const employee = await getJson(`/api/employees/${encodeURIComponent(id)}`);
      renderDetail(employee);
      state.detailEmployeeId = employee.id;
      state.selectedEmployee = employee;
      els.editEmployee.hidden = !isManager();
      els.salaryForm.hidden = !isManager();
      setStatus(els.detailStatus, "", "info");
    } catch (error) {
      if (error instanceof ApiError && error.status === 404) {
        setStatus(els.detailStatus, `No employee exists with ID ${id}.`, "not-found");
      } else {
        setStatus(els.detailStatus, describe(error), "error");
      }
    }
  }

  function renderDetail(employee) {
    document.querySelector("#detail-name").textContent = employee.fullName;
    document.querySelector("#detail-code").textContent = employee.empCode;
    document.querySelector("#detail-department").textContent = employee.departmentName;
    document.querySelector("#detail-job-title").textContent = employee.jobTitle;
    document.querySelector("#detail-salary").textContent = formatSalary(employee.salary);
    document.querySelector("#detail-hire-date").textContent = employee.hireDate;
    document.querySelector("#detail-status-value").textContent = employee.status;
    document.querySelector("#detail-id-value").textContent = String(employee.id);

    els.detailFields.hidden = false;
  }

  function clearDetail() {
    els.detailFields.hidden = true;
    els.editEmployee.hidden = true;
    els.salaryForm.hidden = true;
    state.detailEmployeeId = null;
    state.selectedEmployee = null;
    setStatus(els.detailStatus, "Select an employee to see their details.", "info");
  }

  /* ---------- employee form ---------- */

  /**
   * The list is sorted by id ascending, so a new employee lands on the last
   * page. Jump there and flag the row, otherwise "created" looks like nothing
   * happened on a list of 15+ records.
   */
  async function revealEmployee(id) {
    const firstPage = await getJson(`/api/employees?page=0&size=1`);
    const total = Number(firstPage.totalElements) || 0;

    state.page = Math.max(0, Math.ceil(total / PAGE_SIZE) - 1);
    state.highlightId = id;
    await loadEmployees();

    const row = els.rows.querySelector(`tr[data-employee-id="${id}"]`);
    row?.scrollIntoView({ behavior: "smooth", block: "center" });
  }

  function clearFieldErrors(errorIds, inputIds) {
    for (const selector of Object.values(errorIds)) {
      document.querySelector(selector).textContent = "";
    }
    for (const selector of Object.values(inputIds)) {
      document.querySelector(selector).removeAttribute("aria-invalid");
    }
  }

  function showFieldErrors(errors, errorIds, inputIds) {
    for (const error of errors) {
      const message = document.querySelector(errorIds[error.field]);
      if (message) message.textContent = error.message;

      const input = document.querySelector(inputIds[error.field]);
      if (input) input.setAttribute("aria-invalid", "true");
    }
  }

  function handleFormError(error, statusElement, errorIds, inputIds) {
    if (error instanceof ApiError) {
      if (error.status === 400 && error.errors) {
        showFieldErrors(error.errors, errorIds, inputIds);
        setStatus(statusElement, "Please fix the highlighted fields.", "error");
        return;
      }
      setStatus(statusElement, error.message, "error");
      return;
    }
    setStatus(statusElement, describe(error), "error");
  }

  function employeePayload() {
    return {
      empCode: els.empCode.value.trim(),
      firstName: els.firstName.value.trim(),
      lastName: els.lastName.value.trim(),
      jobTitle: els.jobTitle.value.trim(),
      hireDate: els.hireDate.value,
      status: els.employmentStatus.value,
      departmentId: Number(els.department.value),
    };
  }

  function resetEmployeeForm() {
    state.editingEmployeeId = null;
    els.employeeForm.reset();
    els.employeeFormTitle.textContent = "New employee";
    els.employeeSubmit.textContent = "Create employee";
    els.employeeCancel.hidden = true;
    els.employeeDelete.hidden = true;
    els.salaryField.hidden = false;
    // The input is required again only when it is visible: a hidden required
    // control blocks native form submission with "not focusable".
    els.salary.required = true;
    clearFieldErrors(EMPLOYEE_ERROR_IDS, EMPLOYEE_INPUT_IDS);
    setStatus(els.employeeFormStatus, "", "info");
  }

  function startEmployeeEdit(employee) {
    state.editingEmployeeId = employee.id;

    els.empCode.value = employee.empCode;
    els.firstName.value = employee.firstName;
    els.lastName.value = employee.lastName;
    els.jobTitle.value = employee.jobTitle;
    els.hireDate.value = employee.hireDate;
    els.employmentStatus.value = employee.status;
    els.department.value = String(employee.departmentId);

    // Salary is not part of the update payload: money only moves through the
    // salary-change form, which writes the ledger row as well.
    els.salaryField.hidden = true;
    els.salary.required = false;

    els.employeeFormTitle.textContent = `Editing ${employee.fullName}`;
    els.employeeSubmit.textContent = "Save changes";
    els.employeeCancel.hidden = false;
    els.employeeDelete.hidden = false;

    clearFieldErrors(EMPLOYEE_ERROR_IDS, EMPLOYEE_INPUT_IDS);
    setStatus(els.employeeFormStatus, "", "info");
    els.employeeForm.scrollIntoView({ behavior: "smooth", block: "start" });
  }

  els.employeeForm.addEventListener("submit", (event) => {
    event.preventDefault();
    withPending(els.employeeSubmit, async () => {
      clearFieldErrors(EMPLOYEE_ERROR_IDS, EMPLOYEE_INPUT_IDS);
      setStatus(els.employeeFormStatus, "", "info");

      const editingId = state.editingEmployeeId;
      const payload = employeePayload();

      try {
        if (editingId) {
          await sendJson("PUT", `/api/employees/${editingId}`, payload);
          resetEmployeeForm();
          setStatus(els.employeeFormStatus, "Employee updated.", "ok");
          await loadEmployees();
          if (state.detailEmployeeId === editingId) await loadEmployee(editingId);
        } else {
          payload.salary = Number(els.salary.value);
          const created = await sendJson("POST", "/api/employees", payload);
          resetEmployeeForm();
          setStatus(
            els.employeeFormStatus,
            `Employee ${created.empCode} created with ID ${created.id}.`,
            "ok",
          );

          // A department filter would hide a record created in another
          // department, so drop it before revealing the new row.
          if (state.departmentId && state.departmentId !== String(created.departmentId)) {
            state.departmentId = "";
            els.departmentFilter.value = "";
          }

          await revealEmployee(created.id);
        }
      } catch (error) {
        handleFormError(error, els.employeeFormStatus, EMPLOYEE_ERROR_IDS, EMPLOYEE_INPUT_IDS);
      }
    });
  });

  els.employeeCancel.addEventListener("click", resetEmployeeForm);

  els.employeeDelete.addEventListener("click", () => {
    const id = state.editingEmployeeId;
    if (!id) return;

    const selected = state.selectedEmployee;
    const label = selected
      ? `${selected.fullName} (${selected.empCode})`
      : `employee ${id}`;

    if (!window.confirm(`Delete ${label}? This cannot be undone.`)) return;

    withPending(els.employeeDelete, async () => {
      try {
        await sendJson("DELETE", `/api/employees/${id}`);
        resetEmployeeForm();
        clearDetail();
        setStatus(els.employeeFormStatus, `Employee ${label} deleted.`, "ok");
        await loadEmployees();
      } catch (error) {
        handleFormError(error, els.employeeFormStatus, EMPLOYEE_ERROR_IDS, EMPLOYEE_INPUT_IDS);
      }
    });
  });

  els.editEmployee.addEventListener("click", () => {
    if (state.selectedEmployee) startEmployeeEdit(state.selectedEmployee);
  });

  /* ---------- salary change ---------- */

  els.salaryForm.addEventListener("submit", (event) => {
    event.preventDefault();
    const id = state.detailEmployeeId;
    if (!id) return;

    withPending(els.salarySubmit, async () => {
      setStatus(els.salaryStatus, "", "info");

      try {
        const result = await sendJson("POST", `/api/employees/${id}/salary-changes`, {
          amountChange: Number(els.salaryAmount.value),
          reason: els.salaryReason.value,
        });

        setStatus(
          els.salaryStatus,
          `${result.reason} applied. Salary is now ${formatSalary(result.currentSalary)}.`,
          "ok",
        );
        els.salaryAmount.value = "";
        await loadEmployee(id);
        await loadEmployees();
      } catch (error) {
        setStatus(els.salaryStatus, describe(error), "error");
      }
    });
  });

  /* ---------- department form ---------- */

  function resetDepartmentForm() {
    state.editingDepartmentId = null;
    els.departmentForm.reset();
    els.departmentFormTitle.textContent = "New department";
    els.departmentSubmit.textContent = "Create department";
    els.departmentCancel.hidden = true;
    clearFieldErrors(DEPARTMENT_ERROR_IDS, DEPARTMENT_INPUT_IDS);
    setStatus(els.departmentFormStatus, "", "info");
  }

  function startDepartmentEdit(department) {
    state.editingDepartmentId = department.id;
    els.departmentName.value = department.name;
    els.departmentFormTitle.textContent = `Editing ${department.name}`;
    els.departmentSubmit.textContent = "Save name";
    els.departmentCancel.hidden = false;
    clearFieldErrors(DEPARTMENT_ERROR_IDS, DEPARTMENT_INPUT_IDS);
    setStatus(els.departmentFormStatus, "", "info");
    els.departmentForm.scrollIntoView({ behavior: "smooth", block: "start" });
  }

  els.departmentForm.addEventListener("submit", (event) => {
    event.preventDefault();
    withPending(els.departmentSubmit, async () => {
      clearFieldErrors(DEPARTMENT_ERROR_IDS, DEPARTMENT_INPUT_IDS);
      setStatus(els.departmentFormStatus, "", "info");

      const editingId = state.editingDepartmentId;
      const name = els.departmentName.value.trim();

      try {
        if (editingId) {
          await sendJson("PUT", `/api/departments/${editingId}`, { name });
          resetDepartmentForm();
          setStatus(els.departmentFormStatus, "Department renamed.", "ok");
        } else {
          const created = await sendJson("POST", "/api/departments", { name });
          resetDepartmentForm();
          setStatus(
            els.departmentFormStatus,
            `Department ${created.name} created with ID ${created.id}.`,
            "ok",
          );
        }
        await loadDepartments();
        await loadEmployees();
      } catch (error) {
        handleFormError(error, els.departmentFormStatus, DEPARTMENT_ERROR_IDS, DEPARTMENT_INPUT_IDS);
      }
    });
  });

  els.departmentCancel.addEventListener("click", resetDepartmentForm);

  function deleteDepartment(department, button) {
    if (!window.confirm(`Delete department "${department.name}"?`)) return;

    withPending(button, async () => {
      try {
        await sendJson("DELETE", `/api/departments/${department.id}`);
        setStatus(els.departmentFormStatus, `Department ${department.name} deleted.`, "ok");
        if (state.departmentId === String(department.id)) {
          state.departmentId = "";
          state.page = 0;
        }
        await loadDepartments();
        await loadEmployees();
      } catch (error) {
        setStatus(els.departmentFormStatus, describe(error), "error");
      }
    });
  }

  /* ---------- wiring ---------- */

  els.departmentFilter.addEventListener("change", () => {
    state.departmentId = els.departmentFilter.value;
    state.page = 0; // a filter change can leave the old page out of range
    loadEmployees();
  });

  els.prev.addEventListener("click", () => {
    if (state.page > 0) {
      state.page -= 1;
      loadEmployees();
    }
  });

  els.next.addEventListener("click", () => {
    if (state.page < state.totalPages - 1) {
      state.page += 1;
      loadEmployees();
    }
  });

  els.retry.addEventListener("click", loadEmployees);

  els.detailForm.addEventListener("submit", (event) => {
    event.preventDefault();
    const raw = els.detailId.value.trim();
    if (!raw) return;
    loadEmployee(raw);
  });

  /* ---------- authentication ---------- */

  els.loginForm.addEventListener("submit", (event) => {
    event.preventDefault();

    withPending(els.loginSubmit, async () => {
      setStatus(els.loginStatus, "Signing in…", "loading");

      try {
        const user = await window.auth.login(
          els.loginUsername.value.trim(),
          els.loginPassword.value,
        );

        els.loginPassword.value = "";
        showApp(user);
        await loadWorkspace();
      } catch (error) {
        const message = error.status === 401
          ? "Invalid username or password."
          : describe(error);
        setStatus(els.loginStatus, message, "error");
        els.loginPassword.value = "";
        els.loginPassword.focus();
      }
    });
  });

  els.logout.addEventListener("click", () => {
    withPending(els.logout, async () => {
      try {
        await window.auth.logout();
      } catch {
        // Even if the request fails, fall back to the signed-out screen.
      }

      clearDetail();
      els.rows.replaceChildren();
      els.table.hidden = true;
      setListStatus("", "info");
      showLogin("You have been signed out.");
    });
  });

  // Any API call that returns 401 (for example after the 30-minute timeout)
  // lands here, so the user sees a sign-in prompt instead of a JSON parse error.
  window.addEventListener("auth:expired", () => {
    if (els.appView.hidden) return;
    clearDetail();
    showLogin("Your session has expired. Please sign in again.");
  });

  /* ---------- bootstrap ---------- */

  async function init() {
    try {
      await window.auth.loadCsrf();
      const user = await window.auth.me();

      if (!user) {
        showLogin();
        return;
      }

      showApp(user);
      await loadWorkspace();
    } catch (error) {
      showLogin(describe(error));
    }
  }

  init();
})();
