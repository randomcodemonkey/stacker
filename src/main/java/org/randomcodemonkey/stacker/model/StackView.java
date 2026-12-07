package org.randomcodemonkey.stacker.model;

import java.util.List;
import java.util.Map;

/** A stack plus its live state, as shown on the stacks page and the detail page. */
public record StackView(
    String name,
    String project,
    String status,
    boolean deployed,
    boolean yamlModified,
    boolean newImageAvailable,
    int running,
    int total,
    List<String> services,
    List<String> imageRefs,
    Map<String, String> env,
    List<ContainerInfo> containers,
    String createdAt,
    String updatedAt,
    String deployedAt,
    String error) {}
