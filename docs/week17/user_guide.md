# Week 17 user guide - HR catalogue

This guide is for the two kinds of people who use the release:

- a **reader** who looks up employees and salary history;
- a **manager** who also maintains records and salary changes.

The release seed is fictional. The examples use an employee called
`W17A / Release Candidate` from the UAT run.

---

## 1. Sign in

1. Open <http://127.0.0.1:8083/>.
2. Enter the username and password provided by the release owner
   (`reader` or `manager` in a local rehearsal).
3. Select **Sign in**.

A wrong password shows "Invalid username or password." and keeps you on the
sign-in form. After 30 minutes of inactivity the session expires; the next save
shows the sign-in form again rather than a confusing error.

The name and role chip in the top-right corner show who is signed in.

---

## 2. Find an employee

The list shows five employees per page, oldest employee id first.

- **Next / Previous** move between pages. A page such as "Page 1 of 2" tells
  you where you are.
- **Department** filters the list. Choose **All departments** to clear it.
- A department with no employees (for example Marketing in the seed) shows
  "No employees match this department." and hides the table.

The list is read-only for readers. Managers see the management forms below it.

---

## 3. Open a detail view

Select **View** on a row. The detail panel shows:

- full name, employee code and department;
- job title, current salary and hire date;
- status and the internal employee id.

The salary history is loaded below the detail. It is newest first. Each row
shows the amount, reason and the salary after that change.

If a record is missing, the panel says so instead of showing an empty form.

---

## 4. Create an employee (manager)

1. In **New employee**, fill in code, names, job title, salary, hire date,
   status and department.
2. Select **Create employee**.

Rules:

- code: 3-5 characters, unique;
- names and job title: required;
- salary: greater than zero, at most 8 digits before the decimal point and 2
  after it;
- hire date: today or earlier;
- department: must be selected.

A successful create reports `Employee W17A created with ID 9.` and puts the new
row in the list. The application also writes the opening **HIRE** salary row, so
the ledger and the salary agree from the first moment.

Invalid values are highlighted under each field with the server's message. No
row is added until the whole request is valid.

---

## 5. Edit an employee (manager)

1. Open the employee.
2. Select **Edit employee**.
3. Change names, job title, hire date, status or department.
4. Select **Save changes**.

The salary field is hidden while editing on purpose. A salary change is a
ledger entry, not a typo fix, so it uses the separate form in section 6.

---

## 6. Change a salary (manager)

1. Open the employee.
2. In **Salary change**, enter an amount and choose a reason:
   - `RAISE` - increase;
   - `BONUS` - one-off addition;
   - `DEDUCTION` - use a negative amount;
   - `ADJUSTMENT` - correction.
3. Select **Apply**.

The detail reports, for example, `RAISE applied. Salary is now $4,421.00.`

Rules:

- the amount cannot be zero;
- a deduction may not take the salary below zero;
- `HIRE` is not selectable; it is written automatically when the employee is
  created.

The salary update and the ledger row are saved together. If either write fails,
neither is kept.

---

## 7. Delete an employee (manager)

1. Open the employee.
2. Select **Edit employee**.
3. Select **Delete** and confirm.

- An employee with only the opening HIRE row is deleted, and that HIRE row is
  removed in the same transaction.
- An employee with later salary history is refused with a message about salary
  history. The record stays.
- Deleting the only row on the last page moves the pager back to the last valid
  page instead of showing a blank table.

Departments work the same way: a department that still has employees cannot be
deleted.

---

## 8. Departments (manager)

Use **New department** to create one, or select a department in the list to
rename or delete it. Department names are required and unique.

Renaming a department updates the employee list immediately because employees
store the department id, not the name.

---

## 9. Sign out

Select **Sign out** in the top-right corner. The server session ends and later
requests are rejected until you sign in again.

Closing the browser tab does not necessarily end the session; use **Sign out**
on a shared machine.

---

## 10. Common messages

| Message | What it means |
| --- | --- |
| "Invalid username or password." | credentials do not match an enabled user |
| "Your session has expired. Please sign in again." | session gone; sign in and retry the save |
| "Please fix the highlighted fields." | one or more validation rules failed |
| "employee ... has salary history after hiring and cannot be deleted" | delete guard; keep the record |
| "You do not have permission to perform this action" | the account is a reader, or the CSRF token is missing |
| "The database rejected this change; nothing was saved. Reference ..." | a database rule refused the write; the transaction rolled back |

If the last message appears, quote the reference id to the release owner. The
server log has the technical cause; the page deliberately does not.
