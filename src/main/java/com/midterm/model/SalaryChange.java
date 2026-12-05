package com.midterm.model;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "salary_changes")
public class SalaryChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "amount_change", nullable = false, precision = 10, scale = 2)
    private BigDecimal amountChange;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SalaryChangeReason reason;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt = Instant.now();

    public SalaryChange() {
    }

    public SalaryChange(Employee employee, BigDecimal amountChange, SalaryChangeReason reason) {
        this.employee = employee;
        this.amountChange = amountChange;
        this.reason = reason;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public void setEmployee(Employee employee) {
        this.employee = employee;
    }

    public BigDecimal getAmountChange() {
        return amountChange;
    }

    public void setAmountChange(BigDecimal amountChange) {
        this.amountChange = amountChange;
    }

    public SalaryChangeReason getReason() {
        return reason;
    }

    public void setReason(SalaryChangeReason reason) {
        this.reason = reason;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
