package com.midterm.service;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.midterm.dto.EmployeeRequestDTO;
import com.midterm.dto.EmployeeResponseDTO;
import com.midterm.dto.EmployeeUpdateDTO;
import com.midterm.dto.SalaryChangeRequestDTO;
import com.midterm.dto.SalaryChangeResponseDTO;
import com.midterm.exception.EmployeeHasSalaryChangesException;
import com.midterm.exception.InvalidSalaryChangeException;
import com.midterm.exception.ResourceNotFoundException;
import com.midterm.exception.SalaryConflictException;
import com.midterm.model.Department;
import com.midterm.model.Employee;
import com.midterm.model.SalaryChange;
import com.midterm.model.SalaryChangeReason;
import com.midterm.repository.DepartmentRepository;
import com.midterm.repository.EmployeeRepository;
import com.midterm.repository.SalaryChangeRepository;

@Service
public class EmployeeService {

    private final EmployeeRepository employeeRepository;
    private final DepartmentRepository departmentRepository;
    private final SalaryChangeRepository salaryChangeRepository;

    public EmployeeService(EmployeeRepository employeeRepository,
                           DepartmentRepository departmentRepository,
                           SalaryChangeRepository salaryChangeRepository) {
        this.employeeRepository = employeeRepository;
        this.departmentRepository = departmentRepository;
        this.salaryChangeRepository = salaryChangeRepository;
    }

    @Transactional(readOnly = true)
    public Page<EmployeeResponseDTO> findAll(Long departmentId, Pageable pageable) {
        Page<Employee> page = (departmentId == null)
                ? employeeRepository.findAll(pageable)
                : employeeRepository.findByDepartmentId(departmentId, pageable);

        return page.map(EmployeeService::toResponse);
    }

    @Transactional(readOnly = true)
    public EmployeeResponseDTO findById(Long id) {
        return toResponse(getEmployee(id));
    }

    /**
     * Two writes, one transaction: the employee row and the opening HIRE ledger
     * entry that explains the starting salary.
     */
    @Transactional
    public EmployeeResponseDTO create(EmployeeRequestDTO request) {
        Department department = getDepartment(request.departmentId());

        Employee employee = new Employee(
                request.empCode(),
                request.firstName(),
                request.lastName(),
                request.jobTitle(),
                request.salary(),
                request.hireDate(),
                department);

        if (request.status() != null) {
            employee.setStatus(request.status());
        }

        Employee saved = employeeRepository.save(employee);
        salaryChangeRepository.save(
                new SalaryChange(saved, saved.getSalary(), SalaryChangeReason.HIRE));

        return toResponse(saved);
    }

    /**
     * Salary is not part of this request on purpose: it only moves through the
     * ledger endpoint, so a plain edit can never silently change pay.
     */
    @Transactional
    public EmployeeResponseDTO update(Long id, EmployeeUpdateDTO request) {
        Employee employee = getEmployee(id);
        Department department = getDepartment(request.departmentId());

        employee.setEmpCode(request.empCode());
        employee.setFirstName(request.firstName());
        employee.setLastName(request.lastName());
        employee.setJobTitle(request.jobTitle());
        employee.setHireDate(request.hireDate());
        employee.setDepartment(department);

        if (request.status() != null) {
            employee.setStatus(request.status());
        }

        return toResponse(employee);
    }

    @Transactional
    public void delete(Long id) {
        // Same lock as the salary workflow: a concurrent salary change must
        // not commit history between the guard check and this delete.
        Employee employee = getEmployeeForUpdate(id);

        if (salaryChangeRepository.existsByEmployeeIdAndReasonNot(id, SalaryChangeReason.HIRE)) {
            throw new EmployeeHasSalaryChangesException(
                    "Employee " + id + " has salary history after hiring and cannot be deleted");
        }

        // Only the opening HIRE row can exist here; remove it so the foreign key
        // does not block the employee delete.
        salaryChangeRepository.deleteByEmployeeId(id);
        employeeRepository.delete(employee);
    }

    /* ---------- salary ledger ---------- */

    @Transactional(readOnly = true)
    public List<SalaryChangeResponseDTO> findSalaryChanges(Long employeeId) {
        Employee employee = getEmployee(employeeId);

        return salaryChangeRepository.findByEmployeeIdOrderByChangedAtDesc(employeeId).stream()
                .map(change -> toResponse(change, employee.getSalary()))
                .toList();
    }

    /**
     * The atomic two-record workflow: update the cached salary on the employee
     * and append the ledger row that explains it. Both writes share one
     * transaction, so a failure between them leaves neither applied.
     */
    @Transactional
    public SalaryChangeResponseDTO applySalaryChange(Long employeeId, SalaryChangeRequestDTO request) {
        // Row lock, not a plain read: two managers submitting at once would
        // otherwise both read the old salary and the later write would win,
        // while both ledger rows survive and `drift` turns non-zero.
        Employee employee = getEmployeeForUpdate(employeeId);

        if (request.reason() == SalaryChangeReason.HIRE) {
            throw new InvalidSalaryChangeException(
                    "HIRE is recorded automatically when the employee is created and cannot be posted");
        }

        BigDecimal amount = request.amountChange();
        if (amount.signum() == 0) {
            throw new InvalidSalaryChangeException("amountChange must not be zero");
        }

        BigDecimal nextSalary = employee.getSalary().add(amount);
        if (nextSalary.signum() < 0) {
            throw new SalaryConflictException(
                    "Salary would drop below 0. Current salary is " + employee.getSalary());
        }

        employee.setSalary(nextSalary);

        SalaryChange saved = salaryChangeRepository.save(
                new SalaryChange(employee, amount, request.reason()));

        return toResponse(saved, nextSalary);
    }

    /* ---------- helpers ---------- */

    private Employee getEmployee(Long id) {
        return employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found with id: " + id));
    }

    /**
     * Used by the two write paths that must not race: salary changes and
     * delete. The lock is released when the surrounding transaction ends.
     */
    private Employee getEmployeeForUpdate(Long id) {
        return employeeRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found with id: " + id));
    }

    private Department getDepartment(Long id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found with id: " + id));
    }

    private static EmployeeResponseDTO toResponse(Employee employee) {
        return new EmployeeResponseDTO(
                employee.getId(),
                employee.getEmpCode(),
                employee.getFirstName(),
                employee.getLastName(),
                employee.getFullName(),
                employee.getJobTitle(),
                employee.getSalary(),
                employee.getHireDate(),
                employee.getStatus(),
                employee.getDepartment().getId(),
                employee.getDepartment().getName());
    }

    private static SalaryChangeResponseDTO toResponse(SalaryChange change, BigDecimal currentSalary) {
        return new SalaryChangeResponseDTO(
                change.getId(),
                change.getEmployee().getId(),
                change.getAmountChange(),
                change.getReason(),
                change.getChangedAt(),
                currentSalary);
    }
}
