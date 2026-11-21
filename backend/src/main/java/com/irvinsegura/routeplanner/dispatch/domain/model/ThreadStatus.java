package com.irvinsegura.routeplanner.dispatch.domain.model;

import java.time.Instant;

/**
 * How an incident's thread stands: how many messages and the last one (author, text, time).
 */
public record ThreadStatus(int messages, MessageAuthor lastAuthor, String lastBody, Instant lastAt) {

    public static final ThreadStatus EMPTY = new ThreadStatus(0, null, null, null);
}
