/**
 * Shared kernel: base exceptions, identifiers, the organization (tenant) context and cross-cutting web concerns that
 * every module may use.
 *
 * <p>It is laid out by layer where a module would be ({@code domain}, {@code infrastructure}, {@code web}) and by
 * capability for what application services call directly: {@code tenancy}, {@code storage} (the port; its S3 and
 * in-memory adapters are in {@code infrastructure.storage}), {@code crypto}, {@code tabular} and {@code security}.
 * Those capabilities stay outside {@code infrastructure} so the application layer may use them without breaking
 * {@code CleanArchitectureTests}.
 */
@ApplicationModule(displayName = "Shared", type = ApplicationModule.Type.OPEN)
package com.irvinsegura.routeplanner.shared;

import org.springframework.modulith.ApplicationModule;
