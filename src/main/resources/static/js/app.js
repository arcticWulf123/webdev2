(() => {
  const { getJson, ApiError } = window.api;

  const PAGE_SIZE = 5;

  const state = {
    page: 0,
    totalPages: 1,
    departmentId: "",
  };

  const els = {
    departmentFilter: document.querySelector("#department-filter"),
    status: document.querySelector("#list-status"),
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
  };

  const salaryFormatter = new Intl.NumberFormat("en-US", {
    style: "currency",
    currency: "USD",
  });

  function formatSalary(value) {
    return salaryFormatter.format(Number(value));
  }

  function setListStatus(message, kind = "info") {
    els.status.textContent = message;
    els.status.dataset.kind = kind;
    els.retry.hidden = kind !== "error";
  }

  function setDetailStatus(message, kind = "info") {
    els.detailStatus.textContent = message;
    els.detailStatus.dataset.kind = kind;
  }

  function describe(error) {
    if (error instanceof ApiError) return error.message;
    return `Unexpected response: ${error.message}`;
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

      state.totalPages = Number(page.totalPages) || 0;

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

      for (const department of departments) {
        const option = document.createElement("option");
        option.value = String(department.id);
        option.textContent = department.name;
        els.departmentFilter.append(option);
      }
    } catch (error) {
      els.departmentFilter.disabled = true;
      setListStatus(`Department filter unavailable. ${describe(error)}`, "error");
    }
  }

  /* ---------- detail ---------- */

  async function loadEmployee(id) {
    setDetailStatus("Loading…", "loading");
    els.detailFields.hidden = true;

    try {
      const employee = await getJson(`/api/employees/${encodeURIComponent(id)}`);
      renderDetail(employee);
      setDetailStatus("", "info");
    } catch (error) {
      if (error instanceof ApiError && error.status === 404) {
        setDetailStatus(`No employee exists with ID ${id}.`, "not-found");
      } else {
        setDetailStatus(describe(error), "error");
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

  loadEmployees();
  loadDepartments();
})();
