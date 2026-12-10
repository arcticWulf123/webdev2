package com.midterm.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.midterm.model.AppRole;
import com.midterm.model.AppUser;
import com.midterm.model.Department;
import com.midterm.model.Employee;
import com.midterm.repository.AppUserRepository;
import com.midterm.repository.DepartmentRepository;
import com.midterm.repository.EmployeeRepository;
import com.midterm.repository.SalaryChangeRepository;

/**
 * API and security tests through the real filter chain.
 *
 * Nothing here disables filters: anonymous denial, CSRF rejection and method
 * security are the behaviour under test. H2 is only storage; the real MySQL
 * rules are covered by EmployeeTransactionMySqlTest.
 *
 * Role tests attach the Authentication to the request with user(...) instead
 * of @WithMockUser: Spring Security 7 loads the SecurityContext from the
 * request/session, so the request-level helper is the reliable hook.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EmployeeApiSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DepartmentRepository departments;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private SalaryChangeRepository salaryChanges;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Long engineeringId;

    @BeforeEach
    void resetDatabase() {
        // Child rows first: salary_changes references employee, employee
        // references department. No test transaction wraps these requests, so
        // each setup produces the same committed starting state.
        salaryChanges.deleteAll();
        employees.deleteAll();
        departments.deleteAll();
        users.deleteAll();

        Department engineering = departments.save(new Department("Engineering"));
        engineeringId = engineering.getId();

        employees.save(new Employee(
                "E1001", "Ada", "Lovelace", "Programmer",
                new BigDecimal("7500.00"), LocalDate.of(2020, 1, 15), engineering));

        users.save(new AppUser("reader", passwordEncoder.encode("reader-pass"), AppRole.READER));
        users.save(new AppUser("manager", passwordEncoder.encode("manager-pass"), AppRole.MANAGER));
    }

    /* ---------- authentication and roles ---------- */

    @Test
    @DisplayName("anonymous request to the employee API gets a JSON 401")
    void anonymousCannotReadEmployees() throws Exception {
        mockMvc.perform(get("/api/employees"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    @DisplayName("READER can read the employee list")
    void readerCanReadEmployeeList() throws Exception {
        mockMvc.perform(get("/api/employees").with(user("reader").roles("READER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].empCode").value("E1001"));
    }

    @Test
    @DisplayName("READER cannot create a department even with a valid CSRF token")
    void readerCannotCreateDepartmentWithValidCsrf() throws Exception {
        mockMvc.perform(post("/api/departments")
                        .with(user("reader").roles("READER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Logistics\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message")
                        .value("You do not have permission to perform this action"));

        assertThat(departments.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("MANAGER can create a department with a valid CSRF token")
    void managerCanCreateDepartmentWithValidCsrf() throws Exception {
        mockMvc.perform(post("/api/departments")
                        .with(user("manager").roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Logistics\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Logistics"));

        assertThat(departments.findAll()).hasSize(2);
    }

    /* ---------- validation and resource errors ---------- */

    @Test
    @DisplayName("invalid employee input returns 400 with per-field messages")
    void managerGetsValidationErrorsForBadEmployee() throws Exception {
        String body = """
                {
                  "empCode": "E1",
                  "firstName": "Ada",
                  "lastName": "Lovelace",
                  "jobTitle": "Programmer",
                  "salary": 7500.00,
                  "hireDate": "2999-01-01",
                  "departmentId": %d
                }
                """.formatted(engineeringId);

        mockMvc.perform(post("/api/employees")
                        .with(user("manager").roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'empCode')]").isNotEmpty())
                .andExpect(jsonPath("$.errors[?(@.field == 'hireDate')]").isNotEmpty());
    }

    @Test
    @DisplayName("a missing employee returns 404, not 500")
    void readerGets404ForMissingEmployee() throws Exception {
        mockMvc.perform(get("/api/employees/999999").with(user("reader").roles("READER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString("Employee not found")));
    }

    @Test
    @DisplayName("a mutation without a CSRF token is rejected with a CSRF message")
    void managerWithoutCsrfGets403CsrfMessage() throws Exception {
        mockMvc.perform(post("/api/departments")
                        .with(user("manager").roles("MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Logistics\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Missing or invalid CSRF token"));

        assertThat(departments.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("a duplicate employee code returns 409 and keeps the original row")
    void duplicateEmployeeCodeReturns409() throws Exception {
        String body = """
                {
                  "empCode": "E1001",
                  "firstName": "Grace",
                  "lastName": "Hopper",
                  "jobTitle": "Analyst",
                  "salary": 6800.00,
                  "hireDate": "2019-03-01",
                  "departmentId": %d
                }
                """.formatted(engineeringId);

        mockMvc.perform(post("/api/employees")
                        .with(user("manager").roles("MANAGER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("Duplicate value")));

        assertThat(employees.findByEmpCode("E1001")).isPresent();
        assertThat(employees.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("an anonymous mutation is reported as 401, not a CSRF 403")
    void anonymousMutationGets401NotCsrf403() throws Exception {
        // Reproduces the expired-session path: the CSRF filter runs before the
        // authentication check, so this request has no session and no token.
        // It must say "signed out" (401), which is what the page reacts to.
        mockMvc.perform(post("/api/employees")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"empCode\":\"E2002\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    @DisplayName("an unknown sort field returns 400 with a readable message")
    void unknownSortFieldReturns400() throws Exception {
        mockMvc.perform(get("/api/employees").param("sort", "notacolumn")
                        .with(user("reader").roles("READER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid sort field 'notacolumn'"));
    }

    @Test
    @DisplayName("a negative page number is clamped to the first page")
    void negativePageIsClampedToFirstPage() throws Exception {
        // Investigated as a possible 500: Spring's pageable resolver clamps a
        // negative page to 0 instead, so this is documented behaviour, not a
        // defect. The test keeps that finding from being re-guessed later.
        mockMvc.perform(get("/api/employees").param("page", "-1")
                        .with(user("reader").roles("READER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value(0));
    }

    /* ---------- release health check ---------- */

    @Test
    @DisplayName("health is public and reports the database dependency")
    void healthIsPublicAndChecksTheDatabase() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database").value("UP"));
    }

    /* ---------- real login ---------- */

    @Test
    @DisplayName("valid credentials log in and invalid credentials return 401")
    void loginReturns200ForValidCredentialsAnd401ForInvalid() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"reader\",\"password\":\"reader-pass\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("reader"))
                .andExpect(jsonPath("$.role").value("READER"));

        mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"reader\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid username or password"));
    }
}
