package com.midterm.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.midterm.model.Employee;

@Repository
public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    Optional<Employee> findByEmpCode(String empCode);

    Page<Employee> findByDepartmentId(Long departmentId, Pageable pageable);

    boolean existsByDepartmentId(Long departmentId);

    boolean existsByEmpCode(String empCode);

    /**
     * Locks the employee row for the rest of the transaction (SQL:
     * {@code SELECT ... FOR UPDATE}). The salary workflow reads the cached
     * total, adds an amount and writes it back; without the lock two requests
     * can read the same salary and the second write overwrites the first,
     * leaving the ledger and the cached total out of step.
     *
     * Plain reads deliberately do not use this method: a lock on every list
     * and detail request would serialize the whole application for no benefit.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Employee e where e.id = :id")
    Optional<Employee> findByIdForUpdate(@Param("id") Long id);
}
