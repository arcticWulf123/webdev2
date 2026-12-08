package com.midterm.controller;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.midterm.dto.EmployeeRequestDTO;
import com.midterm.dto.EmployeeResponseDTO;
import com.midterm.dto.EmployeeUpdateDTO;
import com.midterm.dto.SalaryChangeRequestDTO;
import com.midterm.dto.SalaryChangeResponseDTO;
import com.midterm.service.EmployeeService;

@RestController
@RequestMapping("/api/employees")
public class EmployeeController {

    private static final int MAX_PAGE_SIZE = 100;

    private final EmployeeService employeeService;

    public EmployeeController(EmployeeService employeeService) {
        this.employeeService = employeeService;
    }

    @GetMapping
    public Page<EmployeeResponseDTO> getAll(
            @RequestParam(required = false) Long departmentId,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {

        Pageable capped = PageRequest.of(
                pageable.getPageNumber(),
                Math.min(pageable.getPageSize(), MAX_PAGE_SIZE),
                pageable.getSort());

        return employeeService.findAll(departmentId, capped);
    }

    @GetMapping("/{id}")
    public EmployeeResponseDTO getById(@PathVariable Long id) {
        return employeeService.findById(id);
    }

    @PreAuthorize("hasRole('MANAGER')")
    @PostMapping
    public ResponseEntity<EmployeeResponseDTO> create(@Valid @RequestBody EmployeeRequestDTO request) {
        EmployeeResponseDTO created = employeeService.create(request);

        return ResponseEntity
                .created(URI.create("/api/employees/" + created.id()))
                .body(created);
    }

    @PreAuthorize("hasRole('MANAGER')")
    @PutMapping("/{id}")
    public EmployeeResponseDTO update(@PathVariable Long id,
                                      @Valid @RequestBody EmployeeUpdateDTO request) {
        return employeeService.update(id, request);
    }

    @PreAuthorize("hasRole('MANAGER')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        employeeService.delete(id);
        return ResponseEntity.noContent().build();
    }

    /* ---------- salary ledger ---------- */

    @GetMapping("/{id}/salary-changes")
    public List<SalaryChangeResponseDTO> getSalaryChanges(@PathVariable Long id) {
        return employeeService.findSalaryChanges(id);
    }

    @PreAuthorize("hasRole('MANAGER')")
    @PostMapping("/{id}/salary-changes")
    public ResponseEntity<SalaryChangeResponseDTO> addSalaryChange(
            @PathVariable Long id,
            @Valid @RequestBody SalaryChangeRequestDTO request) {

        SalaryChangeResponseDTO created = employeeService.applySalaryChange(id, request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .location(URI.create("/api/employees/" + id + "/salary-changes"))
                .body(created);
    }
}
