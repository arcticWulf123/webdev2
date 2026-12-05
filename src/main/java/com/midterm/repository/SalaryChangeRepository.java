package com.midterm.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.midterm.model.SalaryChange;
import com.midterm.model.SalaryChangeReason;

@Repository
public interface SalaryChangeRepository extends JpaRepository<SalaryChange, Long> {

    List<SalaryChange> findByEmployeeIdOrderByChangedAtDesc(Long employeeId);

    /**
     * True when the employee has any ledger row other than the opening HIRE
     * entry. The HIRE row is part of the employee record; a post-hire change is
     * audit history, and an employee with history is kept instead of deleted.
     */
    boolean existsByEmployeeIdAndReasonNot(Long employeeId, SalaryChangeReason reason);

    /**
     * Bulk delete in one statement, so the child rows are gone before the
     * employee row is removed. Used only when the delete guard allows it.
     */
    @Modifying
    @Query("delete from SalaryChange s where s.employee.id = :employeeId")
    void deleteByEmployeeId(@Param("employeeId") Long employeeId);
}
