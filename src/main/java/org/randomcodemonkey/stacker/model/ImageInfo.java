package org.randomcodemonkey.stacker.model;

import java.util.List;

/** One image as reported by {@code docker images}, with the stacks that use it. */
public record ImageInfo(
    String id,
    String repository,
    String tag,
    String ref,
    String size,
    String createdAt,
    List<String> stacks) {}
