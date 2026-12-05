package com.midterm.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.midterm.model.Employee;

@Repository
public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    Optional<Employee> findByEmpCode(String empCode);

    Page<Employee> findByDepartmentId(Long departmentId, Pageable pageable);

    boolean existsByDepartmentId(Long departmentId);

    boolean existsByEmpCode(String empCode);
}
