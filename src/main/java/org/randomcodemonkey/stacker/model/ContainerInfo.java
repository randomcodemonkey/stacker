package org.randomcodemonkey.stacker.model;

/** One container as reported by {@code docker ps} plus its current usage. */
public record ContainerInfo(
    String id,
    String name,
    String image,
    String imageId,
    String state,
    String status,
    String createdAt,
    String ports,
    String project,
    String service,
    double cpuPercent,
    long memoryBytes,
    long memoryLimitBytes,
    double memoryPercent) {}
