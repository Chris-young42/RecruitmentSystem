package cn.resumei.dto;

import java.time.Instant;

public record AccountEvent(String action, Instant occurredAt) {}
