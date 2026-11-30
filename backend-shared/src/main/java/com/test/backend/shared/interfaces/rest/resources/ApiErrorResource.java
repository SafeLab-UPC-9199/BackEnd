package com.test.backend.shared.interfaces.rest.resources;

import java.time.Instant;

public record ApiErrorResource(int status, String error, String message, String path, Instant timestamp) {}
