package com.midterm.model;

/**
 * Application-level role. This is a person's role inside this app, not a
 * database grant: hr_app may DELETE an employee at the MySQL level, but only a
 * MANAGER may reach the endpoint that does it.
 */
public enum AppRole {
    READER,
    MANAGER
}
