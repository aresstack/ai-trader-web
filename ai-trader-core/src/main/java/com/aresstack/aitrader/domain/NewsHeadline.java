package com.aresstack.aitrader.domain;

import java.time.Instant;

public record NewsHeadline(String id, Instant time, String headline, String source) {}
