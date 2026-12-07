package org.randomcodemonkey.stacker.model;

import java.util.List;

/** A docker network, the stacks that declare it and the containers attached to it. */
public record NetworkInfo(
    String id,
    String name,
    String driver,
    String scope,
    String subnet,
    boolean internal,
    List<String> stacks,
    List<String> containers) {}
