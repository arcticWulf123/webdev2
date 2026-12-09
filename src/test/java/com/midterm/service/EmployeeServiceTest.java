package com.midterm.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.midterm.dto.EmployeeRequestDTO;
import com.midterm.dto.EmployeeResponseDTO;
import com.midterm.dto.SalaryChangeRequestDTO;
import com.midterm.dto.SalaryChangeResponseDTO;
import com.midterm.exception.EmployeeHasSalaryChangesException;
import com.midterm.exception.InvalidSalaryChangeException;
import com.midterm.exception.ResourceNotFoundException;
import com.midterm.exception.SalaryConflictException;
import com.midterm.model.Department;
import com.midterm.model.Employee;
import com.midterm.model.EmploymentStatus;
import com.midterm.model.SalaryChange;
import com.midterm.model.SalaryChangeReason;
import com.midterm.repository.DepartmentRepository;
import com.midterm.repository.EmployeeRepository;
import com.midterm.repository.SalaryChangeRepository;

/**
 * Business-rule tests with all repositories mocked.
 *
 * These prove the decisions the service makes: what it writes, what it refuses
 * and in which order. They deliberately do not prove database behaviour; the
 * MySQL integration test covers commit and rollback.
 */
@ExtendWith(MockitoExtension.class)
class EmployeeServiceTest {

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private DepartmentRepository departmentRepository;

    @Mock
    private SalaryChangeRepository salaryChangeRepository;

    @InjectMocks
    private EmployeeService employeeService;

    @Test
    @DisplayName("create writes the employee and one HIRE row for the starting salary")
    void createWritesEmployeeAndOneOpeningHireRow() {
        when(departmentRepository.findById(1L)).thenReturn(Optional.of(department(1L, "Engineering")));
        when(employeeRepository.save(any(Employee.class))).thenAnswer(invocation -> {
            Employee saved = invocation.getArgument(0);
            saved.setId(42L);
            return saved;
        });
        when(salaryChangeRepository.save(any(SalaryChange.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        EmployeeResponseDTO response = employeeService.create(request("E1001", 1L));

        assertThat(response.id()).isEqualTo(42L);
        assertThat(response.status()).isEqualTo(EmploymentStatus.ACTIVE);
        assertThat(response.departmentName()).isEqualTo("Engineering");

        ArgumentCaptor<SalaryChange> ledger = ArgumentCaptor.forClass(SalaryChange.class);
        verify(salaryChangeRepository).save(ledger.capture());
        assertThat(ledger.getValue().getEmployee().getId()).isEqualTo(42L);
        assertThat(ledger.getValue().getReason()).isEqualTo(SalaryChangeReason.HIRE);
        assertThat(ledger.getValue().getAmountChange()).isEqualByComparingTo("7500.00");
    }

    @Test
    @DisplayName("create refuses a department that does not exist and writes nothing")
    void createRefusesMissingDepartment() {
        when(departmentRepository.findById(9L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> employeeService.create(request("E1001", 9L)));

        verify(employeeRepository, never()).save(any(Employee.class));
        verify(salaryChangeRepository, never()).save(any(SalaryChange.class));
    }

    @Test
    @DisplayName("applySalaryChange refuses a manually posted HIRE row")
    void applySalaryChangeRefusesHireReason() {
        Employee employee = employee(1L, "100.00");
        when(employeeRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(employee));

        InvalidSalaryChangeException error = assertThrows(InvalidSalaryChangeException.class,
                () -> employeeService.applySalaryChange(1L,
                        new SalaryChangeRequestDTO(new BigDecimal("10.00"), SalaryChangeReason.HIRE)));

        assertThat(error.getMessage()).contains("HIRE");
        assertThat(employee.getSalary()).isEqualByComparingTo("100.00");
        verify(salaryChangeRepository, never()).save(any(SalaryChange.class));
    }

    @Test
    @DisplayName("applySalaryChange refuses a zero amount")
    void applySalaryChangeRefusesZeroAmount() {
        Employee employee = employee(1L, "100.00");
        when(employeeRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(employee));

        InvalidSalaryChangeException error = assertThrows(InvalidSalaryChangeException.class,
                () -> employeeService.applySalaryChange(1L,
                        new SalaryChangeRequestDTO(new BigDecimal("0.00"), SalaryChangeReason.RAISE)));

        assertThat(error.getMessage()).contains("must not be zero");
        assertThat(employee.getSalary()).isEqualByComparingTo("100.00");
        verify(salaryChangeRepository, never()).save(any(SalaryChange.class));
    }

    @Test
    @DisplayName("applySalaryChange refuses a deduction below zero and keeps the old salary")
    void applySalaryChangeRefusesDeductionBelowZero() {
        Employee employee = employee(1L, "100.00");
        when(employeeRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(employee));

        SalaryConflictException error = assertThrows(SalaryConflictException.class,
                () -> employeeService.applySalaryChange(1L,
                        new SalaryChangeRequestDTO(new BigDecimal("-150.00"), SalaryChangeReason.DEDUCTION)));

        assertThat(error.getMessage()).contains("below 0");
        assertThat(employee.getSalary()).isEqualByComparingTo("100.00");
        verify(salaryChangeRepository, never()).save(any(SalaryChange.class));
    }

    @Test
    @DisplayName("applySalaryChange updates the cached salary and appends one ledger row")
    void applySalaryChangeUpdatesSalaryAndAppendsLedger() {
        Employee employee = employee(1L, "7000.00");
        when(employeeRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(employee));
        when(salaryChangeRepository.save(any(SalaryChange.class))).thenAnswer(invocation -> {
            SalaryChange saved = invocation.getArgument(0);
            saved.setId(99L);
            return saved;
        });

        SalaryChangeResponseDTO response = employeeService.applySalaryChange(1L,
                new SalaryChangeRequestDTO(new BigDecimal("500.00"), SalaryChangeReason.RAISE));

        assertThat(employee.getSalary()).isEqualByComparingTo("7500.00");
        assertThat(response.id()).isEqualTo(99L);
        assertThat(response.amountChange()).isEqualByComparingTo("500.00");
        assertThat(response.currentSalary()).isEqualByComparingTo("7500.00");
        assertThat(response.reason()).isEqualTo(SalaryChangeReason.RAISE);

        ArgumentCaptor<SalaryChange> ledger = ArgumentCaptor.forClass(SalaryChange.class);
        verify(salaryChangeRepository).save(ledger.capture());
        assertThat(ledger.getValue().getEmployee()).isSameAs(employee);
    }

    @Test
    @DisplayName("delete refuses an employee with post-hire history")
    void deleteRefusesEmployeeWithPostHireHistory() {
        Employee employee = employee(1L, "7500.00");
        when(employeeRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(employee));
        when(salaryChangeRepository.existsByEmployeeIdAndReasonNot(1L, SalaryChangeReason.HIRE))
                .thenReturn(true);

        assertThrows(EmployeeHasSalaryChangesException.class, () -> employeeService.delete(1L));

        verify(salaryChangeRepository, never()).deleteByEmployeeId(anyLong());
        verify(employeeRepository, never()).delete(any(Employee.class));
    }

    @Test
    @DisplayName("delete removes the opening HIRE row before the employee row")
    void deleteRemovesOpeningHireRowBeforeEmployee() {
        Employee employee = employee(1L, "7500.00");
        when(employeeRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(employee));
        when(salaryChangeRepository.existsByEmployeeIdAndReasonNot(1L, SalaryChangeReason.HIRE))
                .thenReturn(false);

        employeeService.delete(1L);

        InOrder order = inOrder(salaryChangeRepository, employeeRepository);
        order.verify(salaryChangeRepository).deleteByEmployeeId(1L);
        order.verify(employeeRepository).delete(employee);
    }

    /* ---------- small builders keep each test's intent visible ---------- */

    private static EmployeeRequestDTO request(String empCode, Long departmentId) {
        return new EmployeeRequestDTO(
                empCode,
                "Ada",
                "Lovelace",
                "Programmer",
                new BigDecimal("7500.00"),
                LocalDate.of(2020, 1, 15),
                null,
                departmentId);
    }

    private static Employee employee(Long id, String salary) {
        Employee employee = new Employee(
                "E1001",
                "Ada",
                "Lovelace",
                "Programmer",
                new BigDecimal(salary),
                LocalDate.of(2020, 1, 15),
                department(1L, "Engineering"));
        employee.setId(id);
        return employee;
    }

    private static Department department(Long id, String name) {
        Department department = new Department(name);
        department.setId(id);
        return department;
    }
}
