package com.midterm.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.midterm.dto.EmployeeRequestDTO;
import com.midterm.dto.EmployeeResponseDTO;
import com.midterm.exception.ResourceNotFoundException;
import com.midterm.model.Department;
import com.midterm.model.Employee;
import com.midterm.repository.DepartmentRepository;
import com.midterm.repository.EmployeeRepository;

@Service
public class EmployeeService {

    private final EmployeeRepository employeeRepository;
    private final DepartmentRepository departmentRepository;

    public EmployeeService(EmployeeRepository employeeRepository,
                           DepartmentRepository departmentRepository) {
        this.employeeRepository = employeeRepository;
        this.departmentRepository = departmentRepository;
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

        return toResponse(employeeRepository.save(employee));
    }

    @Transactional
    public EmployeeResponseDTO update(Long id, EmployeeRequestDTO request) {
        Employee employee = getEmployee(id);
        Department department = getDepartment(request.departmentId());

        employee.setEmpCode(request.empCode());
        employee.setFirstName(request.firstName());
        employee.setLastName(request.lastName());
        employee.setJobTitle(request.jobTitle());
        employee.setSalary(request.salary());
        employee.setHireDate(request.hireDate());
        employee.setDepartment(department);

        if (request.status() != null) {
            employee.setStatus(request.status());
        }

        return toResponse(employee);
    }

    @Transactional
    public void delete(Long id) {
        employeeRepository.delete(getEmployee(id));
    }

    private Employee getEmployee(Long id) {
        return employeeRepository.findById(id)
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
}
