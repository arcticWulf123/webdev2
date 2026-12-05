package com.midterm.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.midterm.dto.DepartmentRequestDTO;
import com.midterm.dto.DepartmentResponseDTO;
import com.midterm.exception.DepartmentHasEmployeesException;
import com.midterm.exception.ResourceNotFoundException;
import com.midterm.model.Department;
import com.midterm.repository.DepartmentRepository;
import com.midterm.repository.EmployeeRepository;

@Service
public class DepartmentService {

    private final DepartmentRepository departmentRepository;
    private final EmployeeRepository employeeRepository;

    public DepartmentService(DepartmentRepository departmentRepository,
                             EmployeeRepository employeeRepository) {
        this.departmentRepository = departmentRepository;
        this.employeeRepository = employeeRepository;
    }

    @Transactional(readOnly = true)
    public List<DepartmentResponseDTO> findAll() {
        return departmentRepository.findAll().stream()
                .map(DepartmentService::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public DepartmentResponseDTO findById(Long id) {
        return toResponse(getDepartment(id));
    }

    @Transactional
    public DepartmentResponseDTO create(DepartmentRequestDTO request) {
        return toResponse(departmentRepository.save(new Department(request.name())));
    }

    @Transactional
    public DepartmentResponseDTO update(Long id, DepartmentRequestDTO request) {
        Department department = getDepartment(id);
        department.setName(request.name());
        return toResponse(department);
    }

    @Transactional
    public void delete(Long id) {
        Department department = getDepartment(id);

        if (employeeRepository.existsByDepartmentId(id)) {
            throw new DepartmentHasEmployeesException(
                    "Department " + id + " still has employees and cannot be deleted");
        }

        departmentRepository.delete(department);
    }

    private Department getDepartment(Long id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found with id: " + id));
    }

    private static DepartmentResponseDTO toResponse(Department department) {
        return new DepartmentResponseDTO(department.getId(), department.getName());
    }
}
